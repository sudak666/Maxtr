package ua.rytm.app.ui.screens.finance

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import ua.rytm.app.data.CategoriesSyncRepository
import androidx.annotation.StringRes
import ua.rytm.app.R
import ua.rytm.app.data.FinanceRepository
import ua.rytm.app.data.LocalWriteLock
import ua.rytm.app.data.local.CategoryEntity
import ua.rytm.app.data.subKey

// Mirrors js/settings-managers.js's categories-modal (addCategory/deleteCategory,
// scoped to a flat name list per type — no subcategories/icons/budgets, see
// CategoryEntity's doc comment).
class CategoriesManagerViewModel(
    private val repository: FinanceRepository,
    private val syncRepository: CategoriesSyncRepository,
    private val uid: String,
    private val profileId: String,
) : ViewModel() {

    companion object {
        fun factory(repository: FinanceRepository, syncRepository: CategoriesSyncRepository, uid: String, profileId: String) = viewModelFactory {
            initializer { CategoriesManagerViewModel(repository, syncRepository, uid, profileId) }
        }
    }

    var activeType by mutableStateOf(TxType.EXPENSE)
        private set
    /** (id, name) pairs for the active type. */
    var categories by mutableStateOf<List<Pair<String, String>>>(emptyList())
        private set
    @get:StringRes
    var errorMessageRes by mutableStateOf<Int?>(null)
        private set
    fun consumeError() { errorMessageRes = null }

    // Mirrors js/state.js's AppState.expandedCatIdx — which category row (by id,
    // not index — Android's list isn't positionally stable the way the PWA's
    // array is) currently shows its subcategory panel expanded. By name: a sync re-creates ids.
    var expandedCategoryName by mutableStateOf<String?>(null)
        private set
    var subcategoriesByKey by mutableStateOf<Map<String, List<String>>>(emptyMap())
        private set
    var categoryIcons by mutableStateOf<Map<String, String>>(emptyMap())
        private set
    // The category name currently showing the icon-picker sheet — null when
    // closed. Mirrors js/settings-managers.js's catIconPickIdx (an index
    // there; a name here, same reasoning as expandedCategoryName above for why
    // Android uses a stable key instead of a positional index).
    var iconPickerCategory by mutableStateOf<String?>(null)
        private set

    private var allByType: Map<TxType, List<Pair<String, String>>> = emptyMap()
    private val mutationMutex = Mutex()

    init {
        repository.categoryEntriesByType.onEach {
            allByType = it
            categories = it[activeType].orEmpty()
        }.launchIn(viewModelScope)
        repository.subcategoriesByKey.onEach { subcategoriesByKey = it }.launchIn(viewModelScope)
        repository.categoryIcons.onEach { categoryIcons = it }.launchIn(viewModelScope)
    }

    fun openIconPicker(categoryName: String) { iconPickerCategory = categoryName }
    fun closeIconPicker() { iconPickerCategory = null }

    fun selectIcon(iconName: String) {
        val categoryName = iconPickerCategory ?: return
        iconPickerCategory = null
        mutateAndSync(syncRepository::saveCategoryIconsSnapshot) {
            repository.setCategoryIcon(categoryName, iconName)
            true
        }
    }

    fun setType(type: TxType) {
        activeType = type
        categories = allByType[type].orEmpty()
        expandedCategoryName = null
    }

    fun toggleExpanded(name: String) {
        expandedCategoryName = if (expandedCategoryName == name) null else name
    }

    fun subcategoriesFor(categoryName: String): List<String> =
        subcategoriesByKey[subKey(activeType.name, categoryName)].orEmpty()

    fun addSubcategory(categoryName: String, name: String) {
        val clean = name.trim()
        when (validateCategoryName(clean)) {
            CategoryNameValidation.EMPTY -> return
            CategoryNameValidation.TOO_LONG -> { errorMessageRes = R.string.subcategory_too_long; return }
            CategoryNameValidation.VALID -> Unit
        }
        mutateAndSync(syncRepository::saveSubcategoriesSnapshot) {
            val added = repository.addSubcategory(activeType, categoryName, clean)
            if (!added) {
                errorMessageRes = R.string.subcategory_exists
            }
            added
        }
    }

    fun deleteSubcategory(categoryName: String, name: String) {
        val type = activeType
        mutateAndSync({ u, p -> syncRepository.saveCategoryChange(u, p, FinanceRepository.CategoryChange(budgets = type == TxType.EXPENSE)) }) {
            repository.deleteSubcategory(type, categoryName, name)
            true
        }
    }

    fun addCategory(name: String) {
        val clean = name.trim()
        when (validateCategoryName(clean)) {
            CategoryNameValidation.EMPTY -> return
            CategoryNameValidation.TOO_LONG -> { errorMessageRes = R.string.category_too_long; return }
            CategoryNameValidation.VALID -> Unit
        }
        mutateAndSync(syncRepository::saveCategoriesSnapshot) {
            val added = repository.addCategory(activeType, clean)
            if (!added) {
                errorMessageRes = R.string.category_exists
            }
            added
        }
    }

    fun renameCategory(id: String, newName: String) {
        val clean = newName.trim()
        val current = categories.firstOrNull { it.first == id }?.second ?: return
        when (validateCategoryName(clean)) {
            CategoryNameValidation.EMPTY -> return
            CategoryNameValidation.TOO_LONG -> { errorMessageRes = R.string.category_too_long; return }
            CategoryNameValidation.VALID -> Unit
        }
        if (clean == current) return
        if (categories.any { it.second == clean }) {
            errorMessageRes = R.string.category_exists
            return
        }
        var change = FinanceRepository.CategoryChange()
        val type = activeType
        mutateAndSync({ u, p -> syncRepository.saveCategoryChange(u, p, change) }) {
            change = repository.renameCategory(id, type, clean)
            true
        }
    }

    /** How many preset entries the last «add ready-made set» added; null until used. */
    var presetsAdded by mutableStateOf<Int?>(null)
        private set

    fun addPresets() {
        mutateAndSync(syncRepository::saveCategoriesAndSubcategoriesSnapshot) {
            val added = repository.mergePresetCategories()
            presetsAdded = added
            added > 0
        }
    }

    fun deleteCategory(id: String) {
        var change = FinanceRepository.CategoryChange()
        mutateAndSync({ u, p -> syncRepository.saveCategoryChange(u, p, change) }) {
            change = repository.deleteCategory(id)
            true
        }
    }

    private fun mutateAndSync(save: suspend (String, String) -> Unit, mutate: suspend () -> Boolean) {
        viewModelScope.launch {
            // Also keeps a realtime sync from landing between the edit and its write.
            mutationMutex.withLock { LocalWriteLock.mutex.withLock {
                val categoriesBefore = repository.categorySnapshot()
                val subcategoriesBefore = repository.subcategorySnapshot()
                val iconsBefore = repository.categoryIconSnapshot()
                val budgetsBefore = repository.categoryBudgetSnapshot()
                val recurringBefore = repository.categoryRecurringSnapshot()
                val transactionsBefore = repository.categoryTransactionSnapshot()
                if (!mutate()) return@launch
                runCatching { save(uid, profileId) }.onFailure {
                    repository.restoreCategoryMutationSnapshot(
                        categoriesBefore, subcategoriesBefore, iconsBefore, budgetsBefore, recurringBefore, transactionsBefore,
                    )
                    errorMessageRes = R.string.categories_sync_failed
                }
            } }
        }
    }
}
