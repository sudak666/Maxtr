package ua.rytm.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.util.zip.ZipInputStream

class XlsxWriterTest {
    private val header = csvDialect("uk").header

    private fun book() = XlsxWriter.write(listOf(
        XlsxWriter.Sheet("Операції", header, listOf(
            listOf(XlsxWriter.Day(LocalDate.of(2026, 12, 9)), XlsxWriter.Text("Витрата"), XlsxWriter.Text("Продукти"), XlsxWriter.Text(""),
                XlsxWriter.Text("ПУМБ"), XlsxWriter.Money(260.5), XlsxWriter.Text("UAH"), XlsxWriter.Text(""), XlsxWriter.Empty, XlsxWriter.Text(""), XlsxWriter.Text("Коло & <Ко>\u0001")),
        ), listOf(12, 10)),
        XlsxWriter.Sheet("По місяцях", listOf("Місяць"), listOf(listOf(XlsxWriter.Text("2026-12"))), emptyList()),
    ))

    @Test fun readsBackThroughStatementTable() {
        val rows = StatementTable.read(book())!!
        assertEquals(header, rows[0])
        assertEquals(LocalDate.of(2026, 12, 9), XlsxWriter.dateOf(rows[1][0]))
        assertEquals("260.5", rows[1][5])
        assertEquals("Коло & <Ко>", rows[1][10])
    }

    @Test fun isAWellFormedPackage() {
        val names = mutableListOf<String>()
        ZipInputStream(book().inputStream()).use { z -> while (true) { names += (z.nextEntry ?: break).name } }
        assertTrue(names.containsAll(listOf("[Content_Types].xml", "_rels/.rels", "xl/workbook.xml", "xl/styles.xml", "xl/worksheets/sheet1.xml", "xl/worksheets/sheet2.xml")))
        assertEquals("A", XlsxWriter.col(0)); assertEquals("Z", XlsxWriter.col(25)); assertEquals("AA", XlsxWriter.col(26))
        assertEquals(46000L, XlsxWriter.serial(LocalDate.of(2025, 12, 9)))
    }
}
