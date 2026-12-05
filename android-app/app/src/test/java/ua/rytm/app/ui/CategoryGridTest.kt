package ua.rytm.app.ui

import org.junit.Assert.assertEquals
import org.junit.Test
import ua.rytm.app.ui.screens.finance.categoryGridItems

class CategoryGridTest {
    private val frequent = listOf("Продукти", "Кафе", "Транспорт", "Дім", "Зв'язок", "Здоров'я", "Одяг", "Подарунки")

    @Test fun showsTheMostUsedUpToSeven() {
        assertEquals(frequent.take(7), categoryGridItems("Кафе", frequent))
    }

    @Test fun keepsARareChosenCategoryInTheLastTile() {
        val items = categoryGridItems("Тварини", frequent)
        assertEquals(7, items.size)
        assertEquals("Тварини", items.last())
        assertEquals(frequent.take(6), items.dropLast(1))
    }

    @Test fun shortListsStayShort() {
        assertEquals(listOf("A", "B"), categoryGridItems("A", listOf("A", "B")))
        assertEquals(listOf("A", "B", "C"), categoryGridItems("C", listOf("A", "B")))
    }
}
