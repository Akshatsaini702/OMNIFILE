package com.omnifile.engine

import android.graphics.*
import android.graphics.drawable.BitmapDrawable
import android.graphics.pdf.PdfDocument
import android.text.*
import android.text.style.*
import org.w3c.dom.Element
import java.io.File

/** Remembers which paragraph in the file a line of the editor came from, and its paragraph style. */
class ParaMark(var source: Element?, var heading: Int, var list: ListKind, var level: Int, var number: Int)
class RunMark(val source: Element?)
class FontSpan(val font: String) : TypefaceSpan(Fonts.match(font))
class DocImageSpan(d: BitmapDrawable, val image: DocImage?, val source: Element?) : ImageSpan(d, ALIGN_BASELINE)
class LinkSpan(val url: String, private val tint: Int?) : CharacterStyle() { override fun updateDrawState(p: TextPaint) { p.isUnderlineText = true; tint?.let { p.color = it } } }
class ListSpan(val mark: ParaMark, private val unit: Float) : LeadingMarginSpan {
    override fun getLeadingMargin(first: Boolean) = ((mark.level + 1) * 22 * unit).toInt()
    override fun drawLeadingMargin(c: Canvas, p: Paint, x: Int, dir: Int, top: Int, base: Int, bottom: Int, t: CharSequence, s: Int, e: Int, first: Boolean, l: Layout?) { if (first && (t as? Spanned)?.getSpanStart(this) == s) c.drawText(if (mark.list == ListKind.BULLET) "•" else "${mark.number}.", x + (mark.level * 22 + 4) * unit, base.toFloat(), p) }
}
class SpacingSpan(val before: Int, val after: Int, private val line: Float) : LineHeightSpan {
    override fun chooseHeight(t: CharSequence, s: Int, e: Int, v: Int, lh: Int, f: Paint.FontMetricsInt) {
        val sp = t as? Spanned ?: return; val a = sp.getSpanStart(this); val b = sp.getSpanEnd(this); val h = f.descent - f.ascent
        val extra = ((line - 1f) * h).toInt(); if (extra > 0) f.descent += extra
        if (s <= a) { f.ascent -= before; f.top = minOf(f.top, f.ascent) }; if (e >= b) f.descent += after; f.bottom = maxOf(f.descent, f.bottom)
    }
}

object DocSpans {
    /** Paragraphs as styled text. [unit] is pixels per point and [width] the room in pixels. */
    fun build(paras: List<ParaBlock>, unit: Float, width: Int, link: Int?, image: (DocImage, Int) -> Bitmap?): SpannableStringBuilder {
        // Spans go on after all the text: an inclusive span would otherwise grow over whatever is appended next.
        val sb = SpannableStringBuilder(); paras.forEachIndexed { i, b -> b.para.runs.forEach { sb.append(it.text) }; if (i < paras.lastIndex) sb.append('\n') }; var at = 0
        paras.forEachIndexed { i, b ->
            val a = at; val p = b.para
            p.runs.forEach { r ->
                val s = at; at += r.text.length; val e = at; if (s == e) return@forEach
                if (r.text == "\uFFFC") { val im = r.image; val w = minOf((im?.widthPt ?: 120f) * unit, width.toFloat()).toInt().coerceAtLeast(8); val h = ((im?.heightPt ?: 40f) * unit * w / ((im?.widthPt ?: 120f) * unit)).toInt().coerceAtLeast(8)
                    val bmp = im?.let { image(it, w) } ?: Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { x -> Canvas(x).drawColor(0x22888888) }
                    sb.setSpan(DocImageSpan(BitmapDrawable(null, bmp).apply { setBounds(0, 0, w, h) }, im, r.source), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
                style(sb, r.style, s, e, unit, link); sb.setSpan(RunMark(r.source), s, e, Spanned.SPAN_EXCLUSIVE_INCLUSIVE)
            }
            if (i < paras.lastIndex) at++
            paragraph(sb, a, at, ParaMark(b.node, p.heading, p.list, p.level, p.number), p.align, p.before, p.after, p.line, unit)
        }
        return sb
    }
    fun style(sb: Spannable, s: TextStyle, a: Int, b: Int, unit: Float, link: Int?) {
        val f = Spanned.SPAN_EXCLUSIVE_INCLUSIVE; sb.setSpan(AbsoluteSizeSpan((s.size * unit).toInt().coerceAtLeast(1)), a, b, f); if (s.bold) sb.setSpan(StyleSpan(Typeface.BOLD), a, b, f); if (s.italic) sb.setSpan(StyleSpan(Typeface.ITALIC), a, b, f)
        if (s.underline) sb.setSpan(UnderlineSpan(), a, b, f); if (s.strike) sb.setSpan(StrikethroughSpan(), a, b, f); s.color?.let { sb.setSpan(ForegroundColorSpan(it), a, b, f) }; s.highlight?.let { sb.setSpan(BackgroundColorSpan(it), a, b, f) }
        s.font?.let { sb.setSpan(FontSpan(it), a, b, f) }; s.link?.let { sb.setSpan(LinkSpan(it, link), a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }; if (s.vertical == 1) sb.setSpan(SuperscriptSpan(), a, b, f); if (s.vertical == -1) sb.setSpan(SubscriptSpan(), a, b, f)
    }
    fun paragraph(sb: Spannable, a: Int, b: Int, m: ParaMark, align: Align, before: Float, after: Float, line: Float, unit: Float) {
        val f = Spanned.SPAN_INCLUSIVE_INCLUSIVE; sb.setSpan(m, a, b, f)
        if (m.list != ListKind.NONE) sb.setSpan(ListSpan(m, unit), a, b, f)
        if (align != Align.START && align != Align.JUSTIFY) sb.setSpan(AlignmentSpan.Standard(if (align == Align.CENTER) Layout.Alignment.ALIGN_CENTER else Layout.Alignment.ALIGN_OPPOSITE), a, b, f)
        if (before > 0 || after > 0 || line > 1.01f) sb.setSpan(SpacingSpan((before * unit).toInt(), (after * unit).toInt(), line), a, b, f)
    }

    /** Reads the editor's text back into paragraphs, tied to the elements they came from. */
    fun read(t: Spanned, unit: Float): List<Pair<Element?, Para>> {
        val out = ArrayList<Pair<Element?, Para>>(); var a = 0; val used = HashSet<Element>()
        while (true) {
            val nl = TextUtils.indexOf(t, '\n', a).let { if (it < 0) t.length else it }
            val marks = t.getSpans(a, a, ParaMark::class.java).filter { t.getSpanStart(it) <= a && (t.getSpanEnd(it) > a || t.getSpanEnd(it) >= nl) }.sortedByDescending { t.getSpanStart(it) }
            val m = marks.firstOrNull(); val src = m?.source?.takeIf { t.getSpanStart(m) == a && used.add(it) }
            val al = t.getSpans(a, a, AlignmentSpan::class.java).filter { t.getSpanStart(it) <= a && (t.getSpanEnd(it) > a || t.getSpanEnd(it) >= nl) }.maxByOrNull { t.getSpanStart(it) }?.alignment
            out.add(src to Para(runs(t, a, nl, unit), when (al) { Layout.Alignment.ALIGN_CENTER -> Align.CENTER; Layout.Alignment.ALIGN_OPPOSITE -> Align.END; else -> Align.START }, m?.heading ?: 0, m?.list ?: ListKind.NONE, m?.level ?: 0))
            if (nl >= t.length) break; a = nl + 1
        }
        return out
    }
    private fun runs(t: Spanned, a: Int, b: Int, unit: Float): List<Run> { val out = ArrayList<Run>(); var i = a
        while (i < b) { val j = t.nextSpanTransition(i, b, Any::class.java); val sp = t.getSpans(i, j, Any::class.java).filter { t.getSpanStart(it) <= i && t.getSpanEnd(it) >= j }
            val img = sp.filterIsInstance<DocImageSpan>().firstOrNull(); val src = sp.filterIsInstance<RunMark>().lastOrNull()?.source
            val st = TextStyle(sp.any { it is StyleSpan && it.style and Typeface.BOLD != 0 }, sp.any { it is StyleSpan && it.style and Typeface.ITALIC != 0 }, sp.any { it is UnderlineSpan }, sp.any { it is StrikethroughSpan }, sp.filterIsInstance<AbsoluteSizeSpan>().lastOrNull()?.let { Math.round(it.size / unit * 2) / 2f } ?: 11f, sp.filterIsInstance<ForegroundColorSpan>().lastOrNull()?.foregroundColor, sp.filterIsInstance<BackgroundColorSpan>().lastOrNull()?.backgroundColor, sp.filterIsInstance<FontSpan>().lastOrNull()?.font, sp.filterIsInstance<LinkSpan>().lastOrNull()?.url, if (sp.any { it is SuperscriptSpan }) 1 else if (sp.any { it is SubscriptSpan }) -1 else 0)
            out.add(Run(t.subSequence(i, j).toString(), st, img?.image, img?.source ?: src)); i = j }
        return out }

    fun toPdf(d: Docx, out: File, work: Work) {
        val pg = d.page; val w = (pg.width - pg.left - pg.right).coerceAtLeast(72f).toInt(); val top = pg.top; val bottom = pg.height - pg.bottom; val head = d.headerFooter("header"); val foot = d.headerFooter("footer")
        val doc = PdfDocument(); var page: PdfDocument.Page? = null; var y = top; var n = 0; val cache = HashMap<String, Bitmap?>()
        val small = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 9f; color = 0xFF50565E.toInt() }
        fun next(): Canvas { page?.let { doc.finishPage(it) }; n++; work.progress(null, "Page $n"); page = doc.startPage(PdfDocument.PageInfo.Builder(pg.width.toInt(), pg.height.toInt(), n).create()); y = top; val c = page!!.canvas
            if (head.isNotBlank()) { c.save(); c.translate(pg.left, 30f); lay(head, small, w).draw(c); c.restore() }; if (foot.isNotBlank()) { c.save(); c.translate(pg.left, pg.height - 44f); lay(foot, small, w).draw(c); c.restore() }; return c }
        var c = next(); val base = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 11f; color = Color.BLACK }
        fun img(i: DocImage, px: Int) = cache.getOrPut(i.part) { d.pkg.raw(i.part)?.let { Images.decodeBytes(it, 1600) } }
        for (b in d.blocks) when (b) {
            is ParaBlock -> {
                if (b.para.pageBreak && y > top) c = next()
                val whole = build(listOf(b), 1f, w, 0xFF1F62D6.toInt(), ::img); if (whole.isEmpty()) whole.append("\u200B")
                var s = 0; val parts = ArrayList<IntRange>(); whole.forEachIndexed { k, ch -> if (ch == '\u000C') { parts.add(s until k); s = k + 1 } }; parts.add(s until whole.length)
                parts.forEachIndexed { pi, r -> if (pi > 0) c = next()
                    var rest: CharSequence = whole.subSequence(r.first, r.last + 1); if (rest.isEmpty() && pi > 0) return@forEachIndexed
                    while (true) { val l = lay(rest, base, w, b.para.align == Align.JUSTIFY); if (y + l.height <= bottom || y <= top && l.lineCount == 1) { c.save(); c.translate(pg.left, y); l.draw(c); c.restore(); y += l.height; break }
                        var k = 0; while (k < l.lineCount && y + l.getLineBottom(k) <= bottom) k++; if (k == 0) { if (y <= top) k = 1 else { c = next(); continue } }
                        val e = l.getLineEnd(k - 1); val h = lay(rest.subSequence(0, e), base, w, b.para.align == Align.JUSTIFY); c.save(); c.translate(pg.left, y); h.draw(c); c.restore(); rest = rest.subSequence(e, rest.length); c = next(); if (rest.isEmpty()) break } }
            }
            is TableBlock -> { val sum = b.widths.sum().takeIf { it > 0 } ?: w.toFloat(); val cols = b.widths.map { it / sum * minOf(sum, w.toFloat()) }.ifEmpty { val m = b.rows.maxOf { it.size }; List(m) { w / m.toFloat() } }
                val line = Paint().apply { style = Paint.Style.STROKE; strokeWidth = .6f; color = 0xFF9AA3AE.toInt() }
                b.rows.forEach { row -> var k = 0; val cells = row.map { cell -> val cw = (0 until cell.span).sumOf { (cols.getOrElse(k + it) { 40f }).toDouble() }.toFloat(); k += cell.span; Triple(cell, cw, lay(build(cell.paras, 1f, (cw - 10).toInt().coerceAtLeast(8), 0xFF1F62D6.toInt(), ::img), base, (cw - 10).toInt().coerceAtLeast(8))) }
                    val h = (cells.maxOfOrNull { it.third.height } ?: 0) + 8f; if (y + h > bottom && y > top) c = next(); var x = pg.left
                    cells.forEach { (cell, cw, l) -> cell.fill?.let { f -> c.drawRect(x, y, x + cw, y + h, Paint().apply { color = f }) }; c.drawRect(x, y, x + cw, y + h, line); c.save(); c.translate(x + 5, y + 4); l.draw(c); c.restore(); x += cw }; y += h }
                y += 6 }
        }
        page?.let { doc.finishPage(it) }; out.outputStream().use { doc.writeTo(it) }; doc.close()
    }
    fun lay(t: CharSequence, p: TextPaint, w: Int, justify: Boolean = false): StaticLayout = StaticLayout.Builder.obtain(t, 0, t.length, p, w).setIncludePad(false).also { if (justify) it.setJustificationMode(Layout.JUSTIFICATION_MODE_INTER_WORD) }.build()

    fun sheetToPdf(s: Sheets, out: File, work: Work) {
        val doc = PdfDocument(); var n = 0; val t = TextPaint(Paint.ANTI_ALIAS_FLAG); val grid = Paint().apply { color = 0xFFC8CED6.toInt(); style = Paint.Style.STROKE; strokeWidth = .5f }
        s.names.indices.forEach { si -> val rows = s.rows(si); val cols = s.cols(si); if (rows == 0 || cols == 0) return@forEach
            val ws = (0 until cols).map { c -> val own = s.widthPx(si, c) * .75f; if (own == 0f) 0f else maxOf(own, (0 until minOf(rows, 2000)).maxOf { r -> if (s.isNumber(si, r, c) && s.merged(si).none { it.isInRange(r, c) }) { t.textSize = s.look(si, r, c).size * .82f; t.typeface = Typeface.DEFAULT_BOLD; t.measureText(s.display(si, r, c)) + 6 } else 0f }) }; val total = ws.sum(); val land = total > 540; val pw = if (land) 842f else 595f; val ph = if (land) 595f else 842f; val k = minOf(1f, (pw - 48) / total).coerceAtLeast(.35f)
            // Columns that still don't fit at a readable size go onto more pages.
            val groups = ArrayList<List<Int>>(); var g = ArrayList<Int>(); var x = 0f; ws.forEachIndexed { i, w -> if (x + w * k > pw - 48 && g.isNotEmpty()) { groups.add(g); g = ArrayList(); x = 0f }; g.add(i); x += w * k }; groups.add(g); val rh = 16f * k.coerceAtLeast(.6f)
            for (cg in groups) { var r = 0; while (r < rows) { n++; work.progress(null, "Page $n"); val p = doc.startPage(PdfDocument.PageInfo.Builder(pw.toInt(), ph.toInt(), n).create()); val c = p.canvas; t.textSize = 9f; t.color = 0xFF50565E.toInt(); t.typeface = Typeface.DEFAULT; t.textAlign = Paint.Align.LEFT; c.drawText(s.names[si], 24f, 20f, t); var y = 30f
                while (r < rows && y + rh < ph - 24) { var cx = 24f; val mg = s.merged(si).filter { r in it.firstRow..it.lastRow }
                    for (ci in cg) { val m = mg.firstOrNull { ci in it.firstColumn..it.lastColumn }; val cw = ws[ci] * k; if (m != null && (m.firstRow != r || m.firstColumn != ci && ci != cg.first())) { cx += cw; continue }
                        val w = if (m != null) (m.firstColumn..m.lastColumn).filter { it in cg }.sumOf { (ws[it] * k).toDouble() }.toFloat() else cw; val h = if (m != null) rh * (m.lastRow - m.firstRow + 1) else rh; val l = s.look(si, r, ci); (s.ruleFill(si, r, ci) ?: l.fill)?.let { f -> c.drawRect(cx, y, cx + w, y + h, Paint().apply { color = f }) }; c.drawRect(cx, y, cx + w, y + h, grid)
                        val v = s.display(si, r, ci); if (v.isNotEmpty()) { t.textSize = l.size * .82f * k.coerceAtLeast(.6f); t.color = l.color ?: Color.BLACK; t.typeface = Typeface.create(Typeface.DEFAULT, (if (l.bold) 1 else 0) or (if (l.italic) 2 else 0)); val txt = TextUtils.ellipsize(v.replace('\n', ' '), t, w - 5, TextUtils.TruncateAt.END).toString(); val right = l.align == Align.END || l.align == Align.START && s.isNumber(si, r, ci); t.textAlign = if (l.align == Align.CENTER) Paint.Align.CENTER else if (right) Paint.Align.RIGHT else Paint.Align.LEFT; c.drawText(txt, if (l.align == Align.CENTER) cx + w / 2 else if (right) cx + w - 2.5f else cx + 2.5f, y + h / 2 + t.textSize * .35f, t) }; cx += cw }
                    y += rh; r++ }
                doc.finishPage(p) } } }
        if (n == 0) { doc.close(); fail("This workbook is empty, so there is nothing to put in a PDF.") }; out.outputStream().use { doc.writeTo(it) }; doc.close()
    }
    fun slidesToPdf(p: Pptx, out: File, work: Work) { val doc = PdfDocument(); p.slides.forEachIndexed { i, s -> work.progress(i / p.slides.size.toFloat(), "Slide ${i + 1}"); val pg = doc.startPage(PdfDocument.PageInfo.Builder(p.width.toInt(), p.height.toInt(), i + 1).create()); p.draw(pg.canvas, s, 1f); doc.finishPage(pg) }; out.outputStream().use { doc.writeTo(it) }; doc.close() }
}
