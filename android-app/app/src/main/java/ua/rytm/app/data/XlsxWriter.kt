package ua.rytm.app.data

import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * A small xlsx writer: inline strings, numbers, dates, a bold header row that
 * stays put while scrolling and a filter on it. No dependency (Apache POI is
 * megabytes); Excel, Google Sheets and LibreOffice open it, and
 * StatementTable reads its first sheet back.
 */
object XlsxWriter {
    sealed interface Cell
    data class Text(val value: String) : Cell
    data class Money(val value: Double) : Cell
    data class Day(val value: LocalDate) : Cell
    data object Empty : Cell

    data class Sheet(val name: String, val header: List<String>, val rows: List<List<Cell>>, val widths: List<Int>)

    private const val STYLE_HEADER = 1
    private const val STYLE_DATE = 2
    private const val STYLE_MONEY = 3
    private val EPOCH: LocalDate = LocalDate.of(1899, 12, 30)

    /** Excel's day number for [date] (1900 date system). */
    fun serial(date: LocalDate): Long = ChronoUnit.DAYS.between(EPOCH, date)

    /** The date behind a day number read back from a cell, or null. */
    fun dateOf(serial: String): LocalDate? =
        serial.trim().toDoubleOrNull()?.takeIf { it in 1.0..2_958_465.0 }?.let { EPOCH.plusDays(it.toLong()) }

    fun write(sheets: List<Sheet>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            fun put(name: String, text: String) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            put("[Content_Types].xml", buildString {
                append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">""")
                append("""<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/>""")
                append("""<Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>""")
                append("""<Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>""")
                sheets.indices.forEach { append("""<Override PartName="/xl/worksheets/sheet${it + 1}.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>""") }
                append("</Types>")
            })
            put("_rels/.rels", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/></Relationships>""")
            put("xl/workbook.xml", buildString {
                append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?><workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets>""")
                sheets.forEachIndexed { i, s -> append("""<sheet name="${esc(sheetName(s.name))}" sheetId="${i + 1}" r:id="rId${i + 1}"/>""") }
                append("</sheets>")
                // The filter on the first sheet's header needs its defined name to work in Excel.
                sheets.firstOrNull()?.let { s ->
                    append("""<definedNames><definedName name="_xlnm._FilterDatabase" localSheetId="0" hidden="1">'${esc(sheetName(s.name)).replace("'", "''")}'!${'$'}A${'$'}1:${'$'}${col(s.header.size - 1)}${'$'}${s.rows.size + 1}</definedName></definedNames>""")
                }
                append("</workbook>")
            })
            put("xl/_rels/workbook.xml.rels", buildString {
                append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""")
                sheets.indices.forEach { append("""<Relationship Id="rId${it + 1}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet${it + 1}.xml"/>""") }
                append("""<Relationship Id="rId${sheets.size + 1}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/></Relationships>""")
            })
            put("xl/styles.xml", STYLES)
            sheets.forEachIndexed { i, s -> put("xl/worksheets/sheet${i + 1}.xml", sheetXml(s, filter = i == 0)) }
        }
        return out.toByteArray()
    }

    private fun sheetXml(s: Sheet, filter: Boolean): String = buildString {
        append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?><worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""")
        append("""<sheetViews><sheetView workbookViewId="0"><pane ySplit="1" topLeftCell="A2" activePane="bottomLeft" state="frozen"/></sheetView></sheetViews>""")
        if (s.widths.isNotEmpty()) {
            append("<cols>")
            s.widths.forEachIndexed { i, w -> append("""<col min="${i + 1}" max="${i + 1}" width="$w" customWidth="1"/>""") }
            append("</cols>")
        }
        append("<sheetData>")
        append("""<row r="1">""")
        s.header.forEachIndexed { c, h -> append("""<c r="${col(c)}1" t="inlineStr" s="$STYLE_HEADER"><is><t>${esc(h)}</t></is></c>""") }
        append("</row>")
        s.rows.forEachIndexed { r, row ->
            val n = r + 2
            append("""<row r="$n">""")
            row.forEachIndexed { c, cell ->
                val ref = "${col(c)}$n"
                when (cell) {
                    is Text -> if (cell.value.isNotEmpty()) append("""<c r="$ref" t="inlineStr"><is><t xml:space="preserve">${esc(cell.value)}</t></is></c>""")
                    is Money -> append("""<c r="$ref" s="$STYLE_MONEY"><v>${java.math.BigDecimal.valueOf(cell.value).stripTrailingZeros().toPlainString()}</v></c>""")
                    is Day -> append("""<c r="$ref" s="$STYLE_DATE"><v>${serial(cell.value)}</v></c>""")
                    Empty -> Unit
                }
            }
            append("</row>")
        }
        append("</sheetData>")
        if (filter && s.header.isNotEmpty()) append("""<autoFilter ref="A1:${col(s.header.size - 1)}${s.rows.size + 1}"/>""")
        append("</worksheet>")
    }

    /** A, B, … Z, AA … */
    internal fun col(index: Int): String {
        var i = index + 1
        val sb = StringBuilder()
        while (i > 0) { val m = (i - 1) % 26; sb.insert(0, ('A' + m)); i = (i - 1) / 26 }
        return sb.toString()
    }

    /** Excel refuses names over 31 characters or with []:*?/\ in them. */
    private fun sheetName(name: String) = name.replace(Regex("""[\[\]:*?/\\]"""), " ").take(31)

    // Characters XML 1.0 forbids (control codes in a pasted comment) would make the file unreadable.
    private fun esc(s: String) = buildString {
        s.forEach { ch ->
            when {
                ch == '&' -> append("&amp;")
                ch == '<' -> append("&lt;")
                ch == '>' -> append("&gt;")
                ch == '"' -> append("&quot;")
                ch < ' ' && ch != '\t' && ch != '\n' && ch != '\r' -> Unit
                else -> append(ch)
            }
        }
    }

    private val STYLES = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""" +
        """<numFmts count="1"><numFmt numFmtId="164" formatCode="dd.mm.yyyy"/></numFmts>""" +
        """<fonts count="2"><font><sz val="11"/><name val="Calibri"/></font><font><b/><sz val="11"/><name val="Calibri"/></font></fonts>""" +
        """<fills count="2"><fill><patternFill patternType="none"/></fill><fill><patternFill patternType="gray125"/></fill></fills>""" +
        """<borders count="1"><border><left/><right/><top/><bottom/><diagonal/></border></borders>""" +
        """<cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs>""" +
        """<cellXfs count="4"><xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/>""" +
        """<xf numFmtId="0" fontId="1" fillId="0" borderId="0" xfId="0" applyFont="1"/>""" +
        """<xf numFmtId="164" fontId="0" fillId="0" borderId="0" xfId="0" applyNumberFormat="1"/>""" +
        """<xf numFmtId="4" fontId="0" fillId="0" borderId="0" xfId="0" applyNumberFormat="1"/></cellXfs>""" +
        """<cellStyles count="1"><cellStyle name="Normal" xfId="0" builtinId="0"/></cellStyles></styleSheet>"""
}
