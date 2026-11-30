package ua.rytm.app.ui.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import ua.rytm.app.ui.icons.Check
import ua.rytm.app.ui.icons.RytmIcons
import ua.rytm.app.R
import androidx.compose.runtime.saveable.rememberSaveable

val SUPPORTED_CURRENCIES = listOf("UAH") + ua.rytm.app.data.SEED_RATES.keys

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CurrencyPickerField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val normalized = value.takeIf { it in SUPPORTED_CURRENCIES } ?: "UAH"
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }, modifier = modifier) {
        OutlinedTextField(
            value = normalized,
            onValueChange = {},
            readOnly = true,
            singleLine = true,
            label = { Text(label ?: stringResource(R.string.field_currency)) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
            modifier = Modifier.fillMaxWidth().menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable),
        )
        ExposedDropdownMenu(
            expanded = expanded, onDismissRequest = { expanded = false },
            modifier = Modifier.heightIn(max = 320.dp),
        ) {
            SUPPORTED_CURRENCIES.forEach { code ->
                val isSelected = code == normalized
                DropdownMenuItem(
                    text = { Text(code) },
                    onClick = { onValueChange(code); expanded = false },
                    modifier = Modifier.semantics { selected = isSelected },
                    trailingIcon = if (isSelected) ({ Icon(RytmIcons.Check, contentDescription = null) }) else null,
                )
            }
        }
    }
}
