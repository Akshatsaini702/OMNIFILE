package com.omnifile.engine

import org.apache.poi.hssf.usermodel.HSSFWorkbook
import org.apache.poi.ss.usermodel.*
import org.apache.poi.ss.usermodel.Cell
import org.apache.poi.ss.util.CellRangeAddress
import org.apache.poi.ss.util.CellReference
import org.apache.poi.xssf.usermodel.*
import java.io.File

data class CellLook(val bold: Boolean = false, val italic: Boolean = false, val color: Int? = null, val fill: Int? = null, val align: Align = Align.START, val border: Boolean = false, val size: Float = 11f, val wrap: Boolean = false)

/** Spreadsheets through Apache POI: real formulas, real workbooks. */
class Sheets private constructor(val book: Workbook, private val separator: Char?) : AutoCloseable {
    private val formatter = DataFormatter(java.util.Locale.getDefault())
    private var evaluator = book.creationHelper.createFormulaEvaluator()
    val names get() = (0 until book.numberOfSheets).map { book.getSheetName(it) }
    fun sheet(i: Int): Sheet = book.getSheetAt(i)
    fun rows(i: Int) = sheet(i).let { if (it.physicalNumberOfRows == 0) 0 else it.lastRowNum + 1 }
    fun cols(i: Int): Int { val s = sheet(i); var m = 0; val it = s.rowIterator(); var n = 0; while (it.hasNext() && n++ < 5000) m = maxOf(m, it.next().lastCellNum.toInt()); return m }

    /** What a cell shows. Formulas are calculated; one that can't be shows its saved value. */
    fun display(i: Int, r: Int, c: Int): String {
        val cell = sheet(i).getRow(r)?.getCell(c) ?: return ""
        return try { formatter.formatCellValue(cell, evaluator) } catch (e: Exception) {
            if (cell.cellType != CellType.FORMULA) "" else runCatching { when (cell.cachedFormulaResultType) { CellType.NUMERIC -> formatter.formatRawCellContents(cell.numericCellValue, cell.cellStyle.dataFormat.toInt(), cell.cellStyle.dataFormatString); CellType.STRING -> cell.stringCellValue; CellType.BOOLEAN -> cell.booleanCellValue.toString().uppercase(); else -> "#ERROR" } }.getOrDefault("#ERROR")
        }
    }
    /** What the formula bar shows. */
    fun input(i: Int, r: Int, c: Int): String {
        val cell = sheet(i).getRow(r)?.getCell(c) ?: return ""
        return when (cell.cellType) { CellType.FORMULA -> "=" + cell.cellFormula; CellType.NUMERIC -> if (DateUtil.isCellDateFormatted(cell)) display(i, r, c) else cell.numericCellValue.let { if (it == Math.rint(it) && Math.abs(it) < 1e15) it.toLong().toString() else it.toString() }; CellType.BOOLEAN -> cell.booleanCellValue.toString().uppercase(); CellType.STRING -> cell.stringCellValue; else -> "" }
    }
    fun isNumber(i: Int, r: Int, c: Int): Boolean { val x = sheet(i).getRow(r)?.getCell(c) ?: return false; val t = if (x.cellType == CellType.FORMULA) runCatching { x.cachedFormulaResultType }.getOrNull() else x.cellType; return t == CellType.NUMERIC }

    /** Writes a value, a date, TRUE/FALSE or, after "=", a formula. Throws with a plain reason when the formula is invalid. */
    fun set(i: Int, r: Int, c: Int, text: String) {
        val row = sheet(i).getRow(r) ?: sheet(i).createRow(r)
        if (text.isEmpty()) { row.getCell(c)?.let { val st = it.cellStyle; it.setBlank(); it.cellStyle = st } } else {
            val cell = row.getCell(c) ?: row.createCell(c)
            val num = text.replace(",", "").toDoubleOrNull()
            when {
                text.startsWith("=") && text.length > 1 -> try { cell.cellFormula = text.drop(1) } catch (e: Exception) { fail("That formula isn't valid: ${e.message?.take(120)}") }
                cell.cellType == CellType.FORMULA && num == null -> { cell.removeFormula(); cell.setCellValue(text) }
                num != null && !(text.length > 1 && text[0] == '0' && text[1].isDigit()) -> { if (cell.cellType == CellType.FORMULA) cell.removeFormula(); cell.setCellValue(num) }
                text.equals("true", true) || text.equals("false", true) -> cell.setCellValue(text.toBoolean())
                text.endsWith("%") && text.dropLast(1).toDoubleOrNull() != null -> { cell.setCellValue(text.dropLast(1).toDouble() / 100); restyle(cell) { it.dataFormat = book.createDataFormat().getFormat("0.##%") } }
                else -> cell.setCellValue(text)
            }
        }
        evaluator.clearAllCachedResultValues()
    }

    // POI's own colour tables need desktop Java's Color class, which Android doesn't have, so indexed colours are looked up here.
    private fun rgb(b: ByteArray?): Int? = b?.takeIf { it.size >= 3 }?.let { val o = it.size - 3; (0xFF shl 24) or ((it[o].toInt() and 255) shl 16) or ((it[o + 1].toInt() and 255) shl 8) or (it[o + 2].toInt() and 255) }
    private fun indexed(i: Int): Int? { val k = if (i in 0..7) i + 8 else i; if (k !in 8..63) return null; val b = book; return rgb((if (b is HSSFWorkbook) b.internalWorkbook.customPalette else defaults).getColor(k.toShort())) }
    private fun rgb(c: Color?): Int? = (c as? XSSFColor)?.let { if (it.isIndexed) indexed(it.index.toInt()) else rgb(it.rgbWithTint ?: it.rgb) }
    private fun fillOf(s: CellStyle): Int? = if (s.fillPattern == FillPatternType.NO_FILL) null else if (s is XSSFCellStyle) rgb(s.fillForegroundXSSFColor) else indexed(s.fillForegroundColor.toInt())
    private val looks = HashMap<Short, CellLook>()
    fun look(i: Int, r: Int, c: Int): CellLook { val s = sheet(i).getRow(r)?.getCell(c)?.cellStyle ?: return PLAIN; return looks.getOrPut(s.index) {
        val f = book.getFontAt(s.fontIndex)
        val fc = if (f is XSSFFont) rgb(f.xssfColor) else indexed(f.color.toInt())
        CellLook(f.bold, f.italic, fc, fillOf(s), when (s.alignment) { HorizontalAlignment.CENTER -> Align.CENTER; HorizontalAlignment.RIGHT -> Align.END; HorizontalAlignment.LEFT -> Align.JUSTIFY; else -> Align.START }, s.borderBottom != BorderStyle.NONE || s.borderTop != BorderStyle.NONE, f.fontHeightInPoints.toFloat(), s.wrapText)
    } }

    private fun restyle(cell: Cell, f: (CellStyle) -> Unit) { val s = book.createCellStyle(); s.cloneStyleFrom(cell.cellStyle); f(s); cell.cellStyle = s }
    /** Applies a change to every cell in the range, sharing one new style per old style so the file stays small. */
    fun style(i: Int, r0: Int, c0: Int, r1: Int, c1: Int, bold: Boolean? = null, italic: Boolean? = null, color: Int? = null, fill: Int? = null, clearFill: Boolean = false, align: HorizontalAlignment? = null, border: Boolean? = null, format: String? = null, wrap: Boolean? = null) {
        val made = HashMap<Short, CellStyle>()
        for (r in r0..r1) for (c in c0..c1) {
            val row = sheet(i).getRow(r) ?: sheet(i).createRow(r); val cell = row.getCell(c) ?: row.createCell(c)
            cell.cellStyle = made.getOrPut(cell.cellStyle.index) {
                val s = book.createCellStyle(); s.cloneStyleFrom(cell.cellStyle)
                if (bold != null || italic != null || color != null) {
                    val o = book.getFontAt(cell.cellStyle.fontIndex); val f = book.createFont()
                    f.fontName = o.fontName; f.fontHeightInPoints = o.fontHeightInPoints; f.underline = o.underline; f.strikeout = o.strikeout; f.bold = bold ?: o.bold; f.italic = italic ?: o.italic
                    if (color == null) { if (f is XSSFFont && o is XSSFFont) o.xssfColor?.let { f.setColor(it) } else f.color = o.color } else if (f is XSSFFont) f.setColor(xc(color)) else f.color = nearest(color)
                    s.setFont(f)
                }
                if (clearFill) s.fillPattern = FillPatternType.NO_FILL
                if (fill != null) { s.fillPattern = FillPatternType.SOLID_FOREGROUND; if (s is XSSFCellStyle) s.setFillForegroundColor(xc(fill)) else s.fillForegroundColor = nearest(fill) }
                align?.let { s.alignment = it }; wrap?.let { s.wrapText = it }
                border?.let { b -> val k = if (b) BorderStyle.THIN else BorderStyle.NONE; s.borderTop = k; s.borderBottom = k; s.borderLeft = k; s.borderRight = k }
                format?.let { s.dataFormat = book.createDataFormat().getFormat(it) }
                s
            }
        }
        looks.clear()
    }
    private fun xc(c: Int) = XSSFColor(byteArrayOf((c shr 16).toByte(), (c shr 8).toByte(), c.toByte()), null)
    private fun nearest(c: Int): Short = (8..63).minBy { k -> indexed(k)?.let { p -> val r = ((p shr 16) and 255) - ((c shr 16) and 255); val g = ((p shr 8) and 255) - ((c shr 8) and 255); val b = (p and 255) - (c and 255); r * r * 2 + g * g * 4 + b * b * 3 } ?: Int.MAX_VALUE }.toShort()

    fun addSheet(name: String) { book.createSheet(org.apache.poi.ss.util.WorkbookUtil.createSafeSheetName(name)) }
    fun renameSheet(i: Int, name: String) = book.setSheetName(i, org.apache.poi.ss.util.WorkbookUtil.createSafeSheetName(name))
    fun removeSheet(i: Int) { if (book.numberOfSheets < 2) fail("A workbook needs at least one sheet."); book.removeSheetAt(i) }
    fun merged(i: Int): List<CellRangeAddress> = sheet(i).mergedRegions
    fun merge(i: Int, r0: Int, c0: Int, r1: Int, c1: Int) { val a = CellRangeAddress(r0, r1, c0, c1); unmerge(i, r0, c0, r1, c1); if (a.numberOfCells > 1) sheet(i).addMergedRegion(a) }
    fun unmerge(i: Int, r0: Int, c0: Int, r1: Int, c1: Int) { val s = sheet(i); val a = CellRangeAddress(r0, r1, c0, c1); for (k in s.numMergedRegions - 1 downTo 0) if (s.getMergedRegion(k).intersects(a)) s.removeMergedRegion(k) }
    fun freeze(i: Int, rows: Int, cols: Int) = sheet(i).createFreezePane(cols, rows)
    fun frozen(i: Int): Pair<Int, Int> = sheet(i).paneInformation?.takeIf { it.isFreezePane }?.let { it.horizontalSplitPosition.toInt() to it.verticalSplitPosition.toInt() } ?: (0 to 0)
    fun widthPx(i: Int, c: Int): Float = if (sheet(i).isColumnHidden(c)) 0f else sheet(i).getColumnWidth(c) / 256f * 7f + 5f
    fun setWidthPx(i: Int, c: Int, px: Float) = sheet(i).setColumnWidth(c, ((px - 5f) / 7f * 256).toInt().coerceIn(256, 60000))
    fun insertRow(i: Int, at: Int) { val s = sheet(i); if (at <= s.lastRowNum) s.shiftRows(at, s.lastRowNum, 1); s.createRow(at); evaluator.clearAllCachedResultValues() }
    fun deleteRow(i: Int, at: Int) { val s = sheet(i); s.getRow(at)?.let { s.removeRow(it) }; if (at < s.lastRowNum) s.shiftRows(at + 1, s.lastRowNum, -1); evaluator.clearAllCachedResultValues() }
    fun insertCol(i: Int, at: Int) { val s = sheet(i); val n = cols(i); if (at < n) s.shiftColumns(at, n - 1, 1); evaluator.clearAllCachedResultValues() }
    fun deleteCol(i: Int, at: Int) { val s = sheet(i); val n = cols(i); s.forEach { r -> r.getCell(at)?.let { r.removeCell(it) } }; if (at < n - 1) s.shiftColumns(at + 1, n - 1, -1); evaluator.clearAllCachedResultValues() }

    /** Sorts whole rows by one column. Refuses when a formula or merge in the range would end up pointing at the wrong row. */
    fun sort(i: Int, col: Int, ascending: Boolean, header: Boolean) {
        val s = sheet(i); val from = if (header) 1 else 0; val last = s.lastRowNum; val w = cols(i)
        if (merged(i).any { it.lastRow >= from }) fail("Unmerge the cells in this sheet before sorting it.")
        class Val(val num: Double?, val str: String?, val bool: Boolean?, val style: CellStyle)
        val rows = (from..last).map { r -> val row = s.getRow(r); (0 until w).map { c -> row?.getCell(c)?.let { x -> when (x.cellType) { CellType.NUMERIC -> Val(x.numericCellValue, null, null, x.cellStyle); CellType.STRING -> Val(null, x.stringCellValue, null, x.cellStyle); CellType.BOOLEAN -> Val(null, null, x.booleanCellValue, x.cellStyle); CellType.FORMULA -> fail("This sheet has formulas in the rows being sorted. Sorting would break them, so nothing was changed."); else -> Val(null, null, null, x.cellStyle) } } } }
        val cmp = Comparator<List<Val?>> { a, b -> val x = a.getOrNull(col); val y = b.getOrNull(col); val ex = x == null || x.num == null && x.str == null && x.bool == null; val ey = y == null || y.num == null && y.str == null && y.bool == null
            if (ex || ey) (if (ex) 1 else 0) - (if (ey) 1 else 0) else { val k = if (x!!.num != null && y!!.num != null) x.num!!.compareTo(y.num!!) else if (x.num != null) -1 else if (y!!.num != null) 1 else (x.str ?: x.bool.toString()).compareTo(y.str ?: y.bool.toString(), true); if (ascending) k else -k } }
        rows.sortedWith(cmp).forEachIndexed { k, vs -> val r = from + k; s.getRow(r)?.let { o -> o.toList().forEach { o.removeCell(it) } }; val row = s.getRow(r) ?: s.createRow(r)
            vs.forEachIndexed { c, v -> if (v != null) { val x = row.createCell(c); x.cellStyle = v.style; v.num?.let { x.setCellValue(it) }; v.str?.let { x.setCellValue(it) }; v.bool?.let { x.setCellValue(it) } } } }
        evaluator.clearAllCachedResultValues()
    }
    fun find(i: Int, q: String): List<Pair<Int, Int>> { val o = ArrayList<Pair<Int, Int>>(); if (q.isBlank()) return o; for (row in sheet(i)) for (c in row) if (display(i, c.rowIndex, c.columnIndex).contains(q, true)) o.add(c.rowIndex to c.columnIndex); return o }
    fun replaceAll(i: Int, q: String, with: String): Int { var n = 0; if (q.isEmpty()) return 0; for (row in sheet(i)) for (c in row) if (c.cellType == CellType.STRING && c.stringCellValue.contains(q, true)) { c.setCellValue(c.stringCellValue.replace(q, with, true)); n++ }; return n }
    /** Highlights cells above or below a number with a real Excel rule. */
    fun highlightRule(i: Int, r0: Int, c0: Int, r1: Int, c1: Int, greater: Boolean, value: String, fill: Int) {
        val f = sheet(i).sheetConditionalFormatting; val rule = f.createConditionalFormattingRule(if (greater) ComparisonOperator.GT else ComparisonOperator.LT, value)
        rule.createPatternFormatting().let { p -> if (p is XSSFPatternFormatting) p.setFillBackgroundColor(xc(fill)) else p.fillBackgroundColor = nearest(fill); p.fillPattern = PatternFormatting.SOLID_FOREGROUND }
        f.addConditionalFormatting(arrayOf(CellRangeAddress(r0, r1, c0, c1)), rule)
    }
    private val cfEval by lazy { org.apache.poi.ss.formula.ConditionalFormattingEvaluator(book, evaluator as org.apache.poi.ss.formula.WorkbookEvaluatorProvider) }
    fun ruleFill(i: Int, r: Int, c: Int): Int? { if (sheet(i).sheetConditionalFormatting.numConditionalFormattings == 0) return null
        val cell = sheet(i).getRow(r)?.getCell(c) ?: return null
        return runCatching { cfEval.clearAllCachedValues(); cfEval.getConditionalFormattingForCell(cell).firstNotNullOfOrNull { it.rule.patternFormatting?.let { p -> if (p is XSSFPatternFormatting) rgb(p.fillBackgroundColorColor) else indexed(p.fillBackgroundColor.toInt()) } } }.getOrNull() }

    fun csv(i: Int, sep: Char): String { val n = cols(i); return (0 until rows(i)).joinToString("\n") { r -> (0 until n).joinToString(sep.toString()) { c -> Csv.quote(display(i, r, c), sep) } } }
    fun save(f: File) {
        if (separator != null) { f.writeText(csv(0, separator)); return }
        val tmp = File(f.parentFile, f.name + ".part"); tmp.outputStream().use { book.write(it) }
        if (f.exists()) f.delete(); if (!tmp.renameTo(f)) { tmp.copyTo(f, true); tmp.delete() }
    }
    override fun close() { runCatching { book.close() } }

    companion object {
        private val PLAIN = CellLook()
        init {
            // Android has no built-in StAX parser; POI is pointed at Aalto.
            System.setProperty("org.apache.poi.javax.xml.stream.XMLInputFactory", "com.fasterxml.aalto.stax.InputFactoryImpl")
            System.setProperty("org.apache.poi.javax.xml.stream.XMLOutputFactory", "com.fasterxml.aalto.stax.OutputFactoryImpl")
            System.setProperty("org.apache.poi.javax.xml.stream.XMLEventFactory", "com.fasterxml.aalto.stax.EventFactoryImpl")
            org.apache.poi.openxml4j.util.ZipSecureFile.setMinInflateRatio(0.005)
        }
        private val defaults = org.apache.poi.hssf.record.PaletteRecord()
        fun colName(c: Int): String = CellReference.convertNumToColString(c)
        fun open(f: File, format: String, password: String? = null): Sheets = when (format) {
            "csv", "tsv" -> { val t = TextFiles.read(f).text; val sep = if (format == "tsv") '\t' else Csv.sniff(t); fromRows(Csv.parse(t, sep), sep) }
            "ods" -> fromOds(f)
            else -> try { f.inputStream().use { Sheets(WorkbookFactory.create(it, password), null) } }
                catch (e: org.apache.poi.EncryptedDocumentException) { if (password == null) throw NeedsPassword() else fail("That password doesn't open this workbook.") }
                catch (e: EngineException) { throw e } catch (e: Exception) { fail("This workbook is damaged and can't be opened.", e) }
        }
        fun blank() = Sheets(XSSFWorkbook().apply { createSheet("Sheet1") }, null)
        fun fromRows(rows: List<List<String>>, sep: Char? = null, name: String = "Sheet1"): Sheets { val s = Sheets(XSSFWorkbook().apply { createSheet(org.apache.poi.ss.util.WorkbookUtil.createSafeSheetName(name)) }, sep); s.fill(0, rows); return s }
        private fun fromOds(f: File): Sheets {
            val pkg = OpcPackage.open(f); val root = pkg.peek("content.xml")?.documentElement ?: fail("This spreadsheet is damaged.")
            val wb = XSSFWorkbook(); val out = Sheets(wb, null)
            root.deep("table").forEachIndexed { k, t ->
                out.addSheet(t.att("name") ?: "Sheet${k + 1}"); val rows = ArrayList<List<String>>()
                t.deep("table-row").forEach { r -> val row = ArrayList<String>()
                    r.elements().filter { it.localName.endsWith("table-cell") }.forEach { c -> val n = c.att("number-columns-repeated")?.toIntOrNull() ?: 1; val v = c.att("value") ?: c.els("p").joinToString("\n") { it.textContent }; if (v.isNotEmpty()) repeat(minOf(n, 1000)) { row.add(v) } else if (n < 200) repeat(n) { row.add("") } }
                    val rep = r.att("number-rows-repeated")?.toIntOrNull() ?: 1; if (row.any { it.isNotEmpty() }) repeat(minOf(rep, 1000)) { rows.add(row) } else if (rep < 200) repeat(rep) { rows.add(emptyList()) } }
                out.fill(k, rows)
            }
            if (wb.numberOfSheets == 0) wb.createSheet("Sheet1")
            return out
        }
    }
    private fun fill(i: Int, rows: List<List<String>>) { val s = sheet(i); rows.forEachIndexed { r, l -> if (l.isEmpty()) return@forEachIndexed; val row = s.createRow(r); l.forEachIndexed { c, v -> if (v.isNotEmpty()) { val n = v.toDoubleOrNull(); if (n != null && n.toLong().toString().length < 16 && !(v.length > 1 && v[0] == '0' && v[1].isDigit()) && !v.startsWith("+")) row.createCell(c).setCellValue(n) else row.createCell(c).setCellValue(v.take(32767)) } } } }
}

object Csv {
    fun sniff(t: String): Char { val l = t.lineSequence().take(10).toList(); return listOf(',', ';', '\t', '|').maxByOrNull { s -> l.sumOf { x -> x.count { it == s } } } ?: ',' }
    fun quote(s: String, sep: Char) = if (s.any { it == sep || it == '"' || it == '\n' || it == '\r' }) "\"" + s.replace("\"", "\"\"") + "\"" else s
    fun parse(t: String, sep: Char = sniff(t)): List<List<String>> {
        val rows = ArrayList<List<String>>(); var row = ArrayList<String>(); val f = StringBuilder(); var q = false; var i = 0
        while (i < t.length) { val c = t[i]
            if (q) { if (c == '"') { if (i + 1 < t.length && t[i + 1] == '"') { f.append('"'); i++ } else q = false } else f.append(c) }
            else when (c) { '"' -> if (f.isEmpty()) q = true else f.append(c); sep -> { row.add(f.toString()); f.clear() }; '\r' -> {}; '\n' -> { row.add(f.toString()); f.clear(); rows.add(row); row = ArrayList() }; else -> f.append(c) }
            i++ }
        if (f.isNotEmpty() || row.isNotEmpty()) { row.add(f.toString()); rows.add(row) }
        return rows
    }
}
