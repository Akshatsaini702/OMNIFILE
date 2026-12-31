package com.omnifile.engine

import android.content.Context
import android.graphics.*
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.contentstream.operator.Operator
import com.tom_roush.pdfbox.contentstream.operator.color.*
import com.tom_roush.pdfbox.cos.*
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.multipdf.LayerUtility
import com.tom_roush.pdfbox.multipdf.PDFMergerUtility
import com.tom_roush.pdfbox.pdfwriter.ContentStreamWriter
import com.tom_roush.pdfbox.pdmodel.*
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.common.PDStream
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import com.tom_roush.pdfbox.pdmodel.font.PDFont
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.blend.BlendMode
import com.tom_roush.pdfbox.pdmodel.graphics.form.PDFormXObject
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState
import com.tom_roush.pdfbox.pdmodel.graphics.state.RenderingMode
import com.tom_roush.pdfbox.pdmodel.interactive.action.PDActionURI
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationText
import com.tom_roush.pdfbox.pdmodel.interactive.form.*
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import com.tom_roush.pdfbox.util.Matrix as PMatrix
import com.tom_roush.pdfbox.util.Vector
import kotlinx.serialization.Serializable
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File

/** Something placed on a page. Positions are in points from the top left of the page as it is shown. */
@Serializable
data class Mark(
    val page: Int, val kind: Kind, val x: Float = 0f, val y: Float = 0f, val w: Float = 0f, val h: Float = 0f,
    val color: Int = -0x1000000, val stroke: Float = 2f, val text: String = "", val size: Float = 14f, val bold: Boolean = false, val font: String = "sans-serif",
    val points: List<Float> = emptyList(), val rects: List<List<Float>> = emptyList(), val path: String = "", val rotation: Float = 0f, val fill: Boolean = false, val align: Align = Align.START, val id: Long = 0,
) { enum class Kind { INK, HIGHLIGHT, UNDERLINE, STRIKE, TEXT, IMAGE, RECT, ELLIPSE, LINE, ARROW, NOTE, REDACT, LINK, FIELD_TEXT, FIELD_CHECK } }

class Word(val text: String, val x: Float, val y: Float, val w: Float, val h: Float, val size: Float, val font: String, val color: Int, val line: Int)
class FormField(val name: String, val type: String, val value: String, val options: List<String>, val page: Int, val x: Float, val y: Float, val w: Float, val h: Float)
class Outline(val title: String, val page: Int, val level: Int)

object Pdf {
    fun init(c: Context) { Phone.app = c.applicationContext; PDFBoxResourceLoader.init(c.applicationContext) }
    /** The password typed for the job running on this thread, so every tool can work on a protected PDF. */
    internal val given = ThreadLocal<String?>()
    /** Protected documents that are open, with the password that opened them, so saving can protect them again. */
    private val opened = java.util.Collections.synchronizedMap(java.util.WeakHashMap<PDDocument, String>())
    /** Opens with a memory budget; larger files spill to disk. */
    fun load(f: File, password: String? = null): PDDocument = try { val pw = password ?: given.get() ?: ""; val d = try { PDDocument.load(f, pw, MemoryUsageSetting.setupMixed(60_000_000L)) } catch (e: InvalidPasswordException) { if (password == null && pw.isNotEmpty()) PDDocument.load(f, "", MemoryUsageSetting.setupMixed(60_000_000L)) else throw e }; if (d.isEncrypted) opened[d] = if (d.currentAccessPermission.isOwnerPermission || pw.isNotEmpty()) pw else ""; d }
        catch (e: InvalidPasswordException) { throw NeedsPassword(if (password.isNullOrEmpty()) "This PDF needs a password" else "That password doesn't open this PDF.") }
        catch (e: java.io.IOException) { fail("This PDF is damaged. Try Repair in PDF tools.", e) }
    fun <T> use(f: File, password: String? = null, b: (PDDocument) -> T): T = load(f, password).use { d -> try { b(d) } finally { opened.remove(d); keep.remove(d)?.forEach { runCatching { it.close() } } } }
    /** Writes the document. One that was protected is protected again with the same password and permissions, unless the person asked to unlock it. */
    fun save(d: PDDocument, out: File, form: Boolean = false) { if (d.isEncrypted && !d.isAllSecurityToBeRemoved) opened[d]?.let { pw -> allow(d, form); relock(d, pw, AccessPermission(d.encryption.permissions), d.currentAccessPermission.isOwnerPermission) }
        val t = File(out.parentFile, out.name + ".part"); try { d.save(t) } catch (e: Throwable) { t.delete(); throw e }; if (out.exists()) out.delete(); if (!t.renameTo(out)) { t.copyTo(out, true); t.delete() } }
    private fun allow(d: PDDocument, form: Boolean) { val a = d.currentAccessPermission; if (!a.isOwnerPermission && !a.canModify() && !(form && a.canFillInForm())) fail("The owner of this PDF doesn't allow changes. The owner password is needed.") }
    private fun relock(d: PDDocument, pw: String, ap: AccessPermission, owner: Boolean) { d.setEncryptionDictionary(com.tom_roush.pdfbox.pdmodel.encryption.PDEncryption()); d.protect(StandardProtectionPolicy(if (owner && pw.isNotEmpty()) pw else random(), pw, ap).apply { encryptionKeyLength = 256; isPreferAES = true }) }
    private fun random(): String { val b = ByteArray(24); java.security.SecureRandom().nextBytes(b); return b.joinToString("") { "%02x".format(it) } }
    /** Protects [src], an edited copy of [original], the way the original was. */
    fun lockLike(src: File, original: File, password: String, out: File) { val (ap, owner) = use(original, password) { allow(it, false); AccessPermission(it.encryption.permissions) to it.currentAccessPermission.isOwnerPermission }; use(src) { d -> relock(d, password, ap, owner); save(d, out) } }
    /** Whether a certificate signature would be broken by any change. */
    fun signed(f: File, password: String? = null) = runCatching { use(f, password) { d -> d.signatureDictionaries.isNotEmpty() } }.getOrDefault(false)

    /** An unlocked copy, because Android's renderer can't take passwords. */
    fun unlocked(f: File, password: String, out: File): File { use(f, password) { d -> d.isAllSecurityToBeRemoved = true; save(d, out) }; return out }
    fun isLocked(f: File) = try { load(f).close(); false } catch (e: NeedsPassword) { true } catch (e: EngineException) { false }

    fun <T> render(f: File, b: (PdfRenderer) -> T): T { val fd = ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY); val r = try { PdfRenderer(fd) } catch (e: SecurityException) { fd.close(); throw NeedsPassword() } catch (e: java.io.IOException) { fd.close(); fail("This PDF is damaged. Try Repair in PDF tools.", e) }; return r.use(b) }
    fun pageBitmap(r: PdfRenderer, i: Int, dpi: Int, print: Boolean = true): Bitmap = r.openPage(i).use { p ->
        val k = minOf(dpi / 72f, Math.sqrt(36_000_000.0 / (p.width.toDouble() * p.height)).toFloat())
        Bitmap.createBitmap((p.width * k).toInt().coerceAtLeast(1), (p.height * k).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888).also { it.eraseColor(Color.WHITE); p.render(it, null, null, if (print) PdfRenderer.Page.RENDER_MODE_FOR_PRINT else PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY) } }

    // ----- geometry
    private class Geo(p: PDPage) {
        val c: PDRectangle = p.cropBox; val rot = ((p.rotation % 360) + 360) % 360; val lx = c.lowerLeftX; val ly = c.lowerLeftY
        val w = if (rot % 180 == 0) c.width else c.height; val h = if (rot % 180 == 0) c.height else c.width
        fun user(x: Float, y: Float): PointF = when (rot) { 90 -> PointF(y + lx, x + ly); 180 -> PointF(lx + c.width - x, ly + y); 270 -> PointF(lx + c.width - y, ly + c.height - x); else -> PointF(x + lx, ly + c.height - y) }
        fun rect(x: Float, y: Float, w: Float, h: Float): PDRectangle { val a = user(x, y); val b = user(x + w, y + h); return PDRectangle(minOf(a.x, b.x), minOf(a.y, b.y), Math.abs(a.x - b.x), Math.abs(a.y - b.y)) }
        fun form(): PMatrix = when (rot) { 90 -> PMatrix(0f, 1f, -1f, 0f, h + lx, ly); 180 -> PMatrix(-1f, 0f, 0f, -1f, lx + c.width, ly + c.height); 270 -> PMatrix(0f, -1f, 1f, 0f, lx, ly + c.height); else -> PMatrix(1f, 0f, 0f, 1f, lx, ly) }
    }

    // ----- pages
    fun merge(files: List<File>, out: File, work: Work): Result {
        if (files.size < 2) fail("Choose at least two PDFs to merge.")
        val m = PDFMergerUtility(); m.destinationFileName = out.path
        files.forEachIndexed { i, f -> work.progress(i / files.size.toFloat() * .5f, f.name); load(f).use { if (it.isEncrypted) fail("${f.name} is protected. Unlock it first.") }; m.addSource(f) }
        work.progress(.6f, "Joining"); m.mergeDocuments(MemoryUsageSetting.setupMixed(60_000_000L)); return Result(listOf(out))
    }
    /** "1-3, 5, 8-" to zero-based page numbers, in the order given. */
    fun parseRange(s: String, count: Int): List<Int> {
        if (s.isBlank()) return (0 until count).toList()
        return s.split(',', ';').map { it.trim() }.filter { it.isNotEmpty() }.flatMap { p ->
            val m = Regex("^(\\d*)\\s*(-?)\\s*(\\d*)$").find(p) ?: fail("\"$p\" isn't a page or range. Use something like 1-3, 5.")
            val a = m.groupValues[1].toIntOrNull(); val b = m.groupValues[3].toIntOrNull(); val from = a ?: 1; val to = if (m.groupValues[2].isEmpty()) from else b ?: count
            if (from < 1 || to > count || from > count) fail("This PDF has $count pages, so \"$p\" is out of range.")
            if (from <= to) (from - 1 until to).toList() else (from - 1 downTo to - 1).toList()
        }
    }
    /** The same PDF with only [pages], in that order. Repeats are allowed and -1 adds a blank page. Bookmarks, forms and links stay. */
    fun arrange(f: File, pages: List<Int>, out: File, rotate: Map<Int, Int> = emptyMap()): String = use(f) { d -> if (pages.isEmpty()) fail("At least one page has to stay."); val n = PdfTree.arrange(d, pages, rotate); save(d, out); n }
    fun split(f: File, every: Int, ranges: String, dir: File, base: String, work: Work): Result = use(f) { src ->
        val n = src.numberOfPages; val groups = if (ranges.isNotBlank()) ranges.split(',').map { parseRange(it, n) } else (0 until n).chunked(every.coerceAtLeast(1))
        if (groups.size < 2 && ranges.isBlank()) fail("This PDF has only $n page${if (n == 1) "" else "s"}, so there is nothing to split.")
        Result(groups.mapIndexed { i, g -> work.progress(i / groups.size.toFloat(), "Part ${i + 1} of ${groups.size}"); val o = Names.free(dir, "$base ${if (g.size == 1) "page ${g[0] + 1}" else "pages ${g.first() + 1}-${g.last() + 1}"}", "pdf"); arrange(f, g, o); o }, "Each part keeps its own bookmarks and form fields.")
    }

    // ----- look
    private fun PDDocument.stamp(p: PDPage, blend: Boolean = false, draw: (Canvas, Float, Float) -> Unit) {
        val g = Geo(p); val a = PdfDocument(); val pg = a.startPage(PdfDocument.PageInfo.Builder(Math.ceil(g.w.toDouble()).toInt(), Math.ceil(g.h.toDouble()).toInt(), 1).create())
        draw(pg.canvas, g.w, g.h); a.finishPage(pg); val bytes = ByteArrayOutputStream().also { a.writeTo(it) }.toByteArray(); a.close()
        val layer = PDDocument.load(bytes); keep.getOrPut(this) { ArrayList() }.add(layer)
        val form: PDFormXObject = LayerUtility(this).importPageAsForm(layer, 0)
        PDPageContentStream(this, p, PDPageContentStream.AppendMode.APPEND, true, true).use { c -> c.saveGraphicsState(); if (blend) c.setGraphicsStateParameters(PDExtendedGraphicsState().apply { blendMode = BlendMode.MULTIPLY }); val m = g.form(); m.translate(0f, g.h - Math.ceil(g.h.toDouble()).toFloat()); c.transform(m); c.drawForm(form); c.restoreGraphicsState() }
    }
    // Layers must stay open until the document that borrows from them is saved.
    private val keep = java.util.WeakHashMap<PDDocument, MutableList<PDDocument>>()

    fun watermark(f: File, text: String, opacity: Int, angle: Float, size: Float, color: Int, out: File, work: Work) = use(f) { d -> d.pages.forEachIndexed { i, p -> work.progress(i / d.numberOfPages.toFloat(), "Page ${i + 1}"); d.stamp(p) { c, w, h -> val t = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; alpha = opacity * 255 / 100; textSize = size; typeface = Typeface.DEFAULT_BOLD; textAlign = Paint.Align.CENTER }; while (t.measureText(text) > Math.hypot(w.toDouble(), h.toDouble()) * .8 && t.textSize > 8) t.textSize -= 2; c.rotate(angle, w / 2, h / 2); c.drawText(text, w / 2, h / 2 + t.textSize / 3, t) } }; save(d, out) }
    /** Header, footer and page numbers. {n} is the page and {total} the count. */
    fun headerFooter(f: File, header: String, footer: String, skipFirst: Boolean, out: File, work: Work) = use(f) { d -> val n = d.numberOfPages; d.pages.forEachIndexed { i, p -> if (skipFirst && i == 0) return@forEachIndexed; work.progress(i / n.toFloat(), "Page ${i + 1}")
        d.stamp(p) { c, w, h -> val t = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF444A52.toInt(); textSize = 10f; textAlign = Paint.Align.CENTER }; fun s(x: String) = x.replace("{n}", "${i + 1}").replace("{total}", "$n")
if (header.isNotBlank()) c.drawText(s(header), w / 2, 28f, t); if (footer.isNotBlank()) c.drawText(s(footer), w / 2, h - 22f, t) } }; save(d, out) }
    fun crop(f: File, l: Float, t: Float, r: Float, b: Float, pages: List<Int>, out: File) = use(f) { d -> pages.ifEmpty { (0 until d.numberOfPages).toList() }.forEach { i -> val p = d.getPage(i); val g = Geo(p); p.cropBox = g.rect(l * g.w, t * g.h, (1 - l - r) * g.w, (1 - t - b) * g.h) }; save(d, out) }

    // ----- marks
    private fun paint(m: Mark) = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = m.color; strokeWidth = m.stroke; style = if (m.fill) Paint.Style.FILL else Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    fun textLayout(m: Mark): StaticLayout = StaticLayout.Builder.obtain(m.text, 0, m.text.length, TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = m.color; textSize = m.size; typeface = Typeface.create(m.font, if (m.bold) Typeface.BOLD else Typeface.NORMAL) }, m.w.toInt().coerceAtLeast(10)).setAlignment(when (m.align) { Align.CENTER -> Layout.Alignment.ALIGN_CENTER; Align.END -> Layout.Alignment.ALIGN_OPPOSITE; else -> Layout.Alignment.ALIGN_NORMAL }).setIncludePad(false).build()
    private val bitmaps = object : android.util.LruCache<String, Bitmap>(32_000_000) { override fun sizeOf(k: String, v: Bitmap) = v.byteCount }
    /** Draws one mark. The editor and the saved file share this code, so what is seen is what is saved. */
    fun draw(c: Canvas, m: Mark) {
        c.save(); if (m.rotation != 0f) c.rotate(m.rotation, m.x + m.w / 2, m.y + m.h / 2)
        when (m.kind) {
            Mark.Kind.INK -> { val p = Path(); val q = m.points; if (q.size >= 2) { p.moveTo(q[0], q[1]); var i = 2; while (i + 3 < q.size) { p.quadTo(q[i], q[i + 1], (q[i] + q[i + 2]) / 2, (q[i + 1] + q[i + 3]) / 2); i += 2 }; if (i + 1 < q.size) p.lineTo(q[i], q[i + 1]) else p.lineTo(q[0] + .1f, q[1]) }; c.drawPath(p, paint(m).apply { style = Paint.Style.STROKE }) }
            Mark.Kind.HIGHLIGHT -> { val p = Paint().apply { color = m.color }; m.rects.forEach { c.drawRect(it[0], it[1], it[0] + it[2], it[1] + it[3], p) } }
            Mark.Kind.UNDERLINE, Mark.Kind.STRIKE -> { val p = paint(m).apply { strokeWidth = 1.4f; style = Paint.Style.STROKE }; m.rects.forEach { val y = if (m.kind == Mark.Kind.UNDERLINE) it[1] + it[3] - .6f else it[1] + it[3] * .55f; c.drawLine(it[0], y, it[0] + it[2], y, p) } }
            Mark.Kind.TEXT -> { c.translate(m.x, m.y); textLayout(m).draw(c) }
            Mark.Kind.IMAGE -> (bitmaps.get(m.path) ?: BitmapFactory.decodeFile(m.path)?.also { bitmaps.put(m.path, it) })?.let { c.drawBitmap(it, null, RectF(m.x, m.y, m.x + m.w, m.y + m.h), Paint(Paint.FILTER_BITMAP_FLAG)) }
            Mark.Kind.RECT -> c.drawRect(m.x, m.y, m.x + m.w, m.y + m.h, paint(m)); Mark.Kind.ELLIPSE -> c.drawOval(m.x, m.y, m.x + m.w, m.y + m.h, paint(m))
            Mark.Kind.LINE, Mark.Kind.ARROW -> { val q = m.points; if (q.size == 4) { val p = paint(m).apply { style = Paint.Style.STROKE }; c.drawLine(q[0], q[1], q[2], q[3], p); if (m.kind == Mark.Kind.ARROW) { val a = Math.atan2((q[3] - q[1]).toDouble(), (q[2] - q[0]).toDouble()); val s = 8 + m.stroke * 2; listOf(2.6, -2.6).forEach { d -> c.drawLine(q[2], q[3], (q[2] + s * Math.cos(a + d)).toFloat(), (q[3] + s * Math.sin(a + d)).toFloat(), p) } } } }
            Mark.Kind.REDACT -> c.drawRect(m.x, m.y, m.x + m.w, m.y + m.h, Paint().apply { color = Color.BLACK })
            else -> {}
        }
        c.restore()
    }

    fun applyMarks(f: File, marks: List<Mark>, out: File, work: Work): String {
        val redacted = marks.filter { it.kind == Mark.Kind.REDACT }.map { it.page }.toSortedSet()
        use(f) { d ->
            val by = marks.groupBy { it.page }; var k = 0
            by.forEach { (i, ms) ->
                work.progress(k++ / by.size.toFloat() * .8f, "Page ${i + 1}"); val p = d.getPage(i); val g = Geo(p)
                val hl = ms.filter { it.kind == Mark.Kind.HIGHLIGHT }; if (hl.isNotEmpty()) d.stamp(p, true) { c, _, _ -> hl.forEach { draw(c, it) } }
                val flat = ms.filter { it.kind !in setOf(Mark.Kind.HIGHLIGHT, Mark.Kind.NOTE, Mark.Kind.LINK, Mark.Kind.FIELD_TEXT, Mark.Kind.FIELD_CHECK, Mark.Kind.REDACT) }; if (flat.isNotEmpty()) d.stamp(p) { c, _, _ -> flat.forEach { draw(c, it) } }
                ms.forEach { m -> when (m.kind) {
                    Mark.Kind.NOTE -> p.annotations = p.annotations + PDAnnotationText().apply { contents = m.text; rectangle = g.rect(m.x, m.y, 20f, 20f); setName(PDAnnotationText.NAME_NOTE); setColor(com.tom_roush.pdfbox.pdmodel.graphics.color.PDColor(floatArrayOf(1f, .85f, .3f), com.tom_roush.pdfbox.pdmodel.graphics.color.PDDeviceRGB.INSTANCE)) }
                    Mark.Kind.LINK -> p.annotations = p.annotations + PDAnnotationLink().apply { rectangle = g.rect(m.x, m.y, m.w, m.h); action = PDActionURI().apply { uri = m.text }; cosObject.setItem(COSName.BORDER, COSArray().apply { add(COSInteger.ZERO); add(COSInteger.ZERO); add(COSInteger.ZERO) }) }
                    Mark.Kind.FIELD_TEXT, Mark.Kind.FIELD_CHECK -> addField(d, p, g, m)
                    else -> {}
                } }
            }
            if (redacted.isNotEmpty()) { val t = work.temp("pdf"); if (d.isEncrypted) allow(d, false); val lock = d.document.trailer?.getItem(COSName.ENCRYPT); d.isAllSecurityToBeRemoved = true; try { d.save(t); d.isAllSecurityToBeRemoved = false; if (lock != null) d.document.trailer.setItem(COSName.ENCRYPT, lock); burn(d, t, redacted, marks) } finally { t.delete() } }
            save(d, out)
        }
        if (redacted.isNotEmpty()) prove(out, redacted)
        return if (redacted.isEmpty()) "" else "Redacted ${if (redacted.size == 1) "page ${redacted.first() + 1}" else "pages ${redacted.joinToString { "${it + 1}" }}"} became pictures, so the hidden words are gone for good. Author details, attachments, scripts and form fields on ${if (redacted.size == 1) "that page" else "those pages"} were removed too. The same words on other pages are not touched."
    }
    /** Replaces redacted pages with pictures of themselves. Nothing under the black boxes is left in the file. */
    private fun burn(d: PDDocument, rendered: File, pages: Set<Int>, marks: List<Mark>) { val boxes = marks.filter { it.kind == Mark.Kind.REDACT }.groupBy { it.page }
        val leaving = PdfTree.leaving(d, pages) { i, r -> val g = Geo(d.getPage(i)); boxes[i].orEmpty().any { m -> val b = g.rect(m.x, m.y, m.w, m.h); r.lowerLeftX < b.upperRightX && r.upperRightX > b.lowerLeftX && r.lowerLeftY < b.upperRightY && r.upperRightY > b.lowerLeftY } }
        val hidden = pages.flatMap { i -> runCatching { words(d, i) }.getOrDefault(emptyList()).filter { w -> boxes[i].orEmpty().any { m -> w.x < m.x + m.w && w.x + w.w > m.x && w.y < m.y + m.h && w.y + w.h > m.y } } }.map { it.text.trim { c -> !c.isLetterOrDigit() }.lowercase() }.filter { it.length > 4 || it.length > 2 && it.any { c -> c.isDigit() } }.toSet()
        render(rendered) { r -> pages.forEach { i ->
            val b = pageBitmap(r, i, 200); val p = d.getPage(i); val g = Geo(p); val c = Canvas(b); c.scale(b.width / g.w, b.height / g.h); boxes[i].orEmpty().forEach { draw(c, it) }
            val img = JPEGFactory.createFromImage(d, b, .88f)
            p.cosObject.removeItem(COSName.ANNOTS); p.cosObject.removeItem(COSName.CONTENTS); p.resources = PDResources(); p.rotation = 0; p.mediaBox = PDRectangle(g.w, g.h); p.cropBox = PDRectangle(g.w, g.h); listOf("BleedBox", "TrimBox", "ArtBox", "Group").forEach { p.cosObject.removeItem(COSName.getPDFName(it)) }
            PDPageContentStream(d, p, PDPageContentStream.AppendMode.OVERWRITE, true).use { it.drawImage(img, 0f, 0f, g.w, g.h) }; b.recycle() } }
        PdfTree.scrub(d, leaving, hidden) }
    /** Opens the finished file and looks for anything a redaction should have removed. A file that fails is deleted, not handed over. */
    private fun prove(f: File, pages: Set<Int>) { val ok = try { use(f) { d -> pages.none { i -> words(d, i).isNotEmpty() || d.getPage(i).annotations.isNotEmpty() } && d.documentCatalog.metadata == null && d.documentCatalog.names?.embeddedFiles == null && (d.documentInformation?.metadataKeys?.none { !d.documentInformation.getCustomMetadataValue(it).isNullOrBlank() } ?: true) } } catch (e: NeedsPassword) { false } catch (e: EngineException) { false }
        if (!ok) { f.delete(); fail("The redacted file still held some of the hidden details, so it was thrown away. Your original is unchanged.") } }

    // ----- text
    private class Reader(val list: ArrayList<Word>) : PDFTextStripper() {
        private var line = 0; private val colors = java.util.IdentityHashMap<TextPosition, Int>()
        init { sortByPosition = true; addOperator(SetNonStrokingColorSpace()); addOperator(SetNonStrokingColorN()); addOperator(SetNonStrokingColor()); addOperator(SetNonStrokingDeviceGrayColor()); addOperator(SetNonStrokingDeviceRGBColor()); addOperator(SetNonStrokingDeviceCMYKColor()) }
        override fun processTextPosition(t: TextPosition) { colors[t] = runCatching { graphicsState.nonStrokingColor.toRGB() or (0xFF shl 24) }.getOrDefault(Color.BLACK); super.processTextPosition(t) }
        override fun writeString(text: String, ps: MutableList<TextPosition>) {
            var i = 0
            while (i < ps.size) { while (i < ps.size && ps[i].unicode.isBlank()) i++; if (i >= ps.size) break; val s = i; val sb = StringBuilder(); var top = Float.MAX_VALUE; var bot = 0f; while (i < ps.size && !ps[i].unicode.isBlank()) { val p = ps[i]; sb.append(p.unicode); val h = maxOf(p.heightDir, p.fontSizeInPt * .7f); top = minOf(top, p.yDirAdj - h * 1.12f); bot = maxOf(bot, p.yDirAdj + h * .3f); i++ }
                val a = ps[s]; val z = ps[i - 1]; list.add(Word(sb.toString(), a.xDirAdj, top, z.xDirAdj + z.widthDirAdj - a.xDirAdj, bot - top, a.fontSizeInPt, a.font?.name ?: "", colors[a] ?: Color.BLACK, line)) }
        }
        override fun writeLineSeparator() { line++; super.writeLineSeparator() }
        override fun writeParagraphEnd() { super.writeParagraphEnd() }
    }
    fun words(d: PDDocument, page: Int): List<Word> { val l = ArrayList<Word>(); Reader(l).apply { startPage = page + 1; endPage = page + 1 }.getText(d); return l }
    fun text(f: File, password: String? = null, work: Work? = null): String = use(f, password) { d -> val sb = StringBuilder(); val s = PDFTextStripper().apply { sortByPosition = true }; for (i in 1..d.numberOfPages) { work?.progress(i / d.numberOfPages.toFloat(), "Page $i"); s.startPage = i; s.endPage = i; sb.append(s.getText(d)); if (i < d.numberOfPages) sb.append("\n") }; sb.toString() }

    /** Takes glyphs inside a box out of the page's drawing instructions, keeping everything else where it was. */
    private class Eraser(val box: PDRectangle) : PDFTextStripper() {
        val out = ByteArrayOutputStream(); private val w = ContentStreamWriter(out); private var busy = false; private var rec = false; private val hits = ArrayList<Boolean>(); var removed = 0
        override fun processOperator(op: Operator, operands: MutableList<COSBase>) {
            // Some operators run others inside themselves; only the outermost one is copied out.
            if (busy) { super.processOperator(op, operands); return }
            when (op.name) {
                "Tj", "TJ", "'", "\"" -> {
                    if (op.name == "\"") { write("Tw", operands[0]); write("Tc", operands[1]) }
                    if (op.name == "'" || op.name == "\"") write("T*")
                    val gs = graphicsState.textState; val font = gs.font; val fs = gs.fontSize; hits.clear(); val arg = operands.last()
                    rec = true; try { inner(op, operands) } finally { rec = false }
                    if (hits.none { it } || font == null) { write(if (arg is COSArray) "TJ" else "Tj", arg); return }
                    val res = COSArray(); var g = 0
                    for (x in if (arg is COSArray) arg.toList() else listOf(arg)) { if (x !is COSString) { res.add(x); continue }
                        val ins = ByteArrayInputStream(x.bytes); val seg = ByteArrayOutputStream()
                        while (ins.available() > 0) { val before = ins.available(); val code = font.readCode(ins); val n = before - ins.available(); val at = x.bytes.size - before
                            if (hits.getOrElse(g++) { false }) { if (seg.size() > 0) { res.add(COSString(seg.toByteArray())); seg.reset() }; val sp = gs.characterSpacing + if (n == 1 && code == 32) gs.wordSpacing else 0f; res.add(COSFloat(-(font.getWidth(code) + (if (fs != 0f) sp * 1000 / fs else 0f)))); removed++ } else seg.write(x.bytes, at, n) }
                        if (seg.size() > 0) res.add(COSString(seg.toByteArray())) }
                    write("TJ", res)
                }
                else -> { operands.forEach { w.writeToken(it) }; w.writeToken(op); inner(op, operands) }
            }
        }
        private fun inner(op: Operator, operands: MutableList<COSBase>) { busy = true; try { super.processOperator(op, operands) } finally { busy = false } }
        private fun write(name: String, vararg a: COSBase) { a.forEach { w.writeToken(it) }; w.writeToken(Operator.getOperator(name)) }
        override fun showGlyph(m: PMatrix, font: PDFont, code: Int, unicode: String?, d: Vector) {
            if (rec) { val x = m.translateX + d.x * m.scalingFactorX / 2; val y = m.translateY + m.scalingFactorY * .25f; hits.add(x > box.lowerLeftX && x < box.upperRightX && y > box.lowerLeftY && y < box.upperRightY) }
            super.showGlyph(m, font, code, unicode, d)
        }
    }
    /** Replaces a line of existing text for real: old glyphs leave the file, new text is set in their place. */
    fun replaceText(f: File, page: Int, x: Float, y: Float, w: Float, h: Float, new: Mark?, out: File) = use(f) { d ->
        val p = d.getPage(page); val g = Geo(p); val e = Eraser(g.rect(x, y, w, h)); e.startPage = page + 1; e.endPage = page + 1; e.getText(d)
        if (e.removed == 0) fail("This text is part of a picture or a nested object, so OmniFile can't edit it. You can cover it with a text box instead.")
        val st = PDStream(d, ByteArrayInputStream(e.out.toByteArray()), COSName.FLATE_DECODE); p.setContents(st)
        if (new != null && new.text.isNotBlank()) d.stamp(p) { c, _, _ -> draw(c, new) }
        save(d, out)
    }

    // ----- forms, outline, info
    private fun addField(d: PDDocument, p: PDPage, g: Geo, m: Mark) {
        val form = d.documentCatalog.acroForm ?: PDAcroForm(d).also { d.documentCatalog.acroForm = it; it.defaultResources = PDResources().apply { put(COSName.getPDFName("Helv"), PDType1Font.HELVETICA) }; it.defaultAppearance = "/Helv 0 Tf 0 g" }
        val name = m.text.ifBlank { "field${form.fields.size + 1}" }.replace('.', '_'); if (form.getField(name) != null) fail("This form already has a field called \"$name\".")
        val r = g.rect(m.x, m.y, m.w, m.h); val line = com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAppearanceCharacteristicsDictionary(COSDictionary()).apply { borderColour = com.tom_roush.pdfbox.pdmodel.graphics.color.PDColor(floatArrayOf(.45f, .5f, .56f), com.tom_roush.pdfbox.pdmodel.graphics.color.PDDeviceRGB.INSTANCE) }
        if (m.kind == Mark.Kind.FIELD_TEXT) { val t = PDTextField(form); t.partialName = name; t.defaultAppearance = "/Helv 11 Tf 0 g"; val wd = t.widgets[0]; wd.rectangle = r; wd.page = p; wd.isPrinted = true; wd.appearanceCharacteristics = line; if (m.h > 40) t.isMultiline = true; form.fields.add(t); p.annotations = p.annotations + wd; t.value = "" }
        else { val t = PDCheckBox(form); t.partialName = name; val wd = t.widgets[0]; wd.rectangle = r; wd.page = p; wd.isPrinted = true; wd.appearanceCharacteristics = line
            fun ap(on: Boolean) = com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAppearanceStream(d).apply { bBox = PDRectangle(r.width, r.height); resources = PDResources(); PDPageContentStream(d, this).use { c -> c.setStrokingColor(.45f, .5f, .56f); c.setLineWidth(1f); c.addRect(.5f, .5f, r.width - 1, r.height - 1); c.stroke(); if (on) { c.setStrokingColor(0f, 0f, 0f); c.setLineWidth(2f); c.moveTo(r.width * .2f, r.height * .5f); c.lineTo(r.width * .42f, r.height * .25f); c.lineTo(r.width * .8f, r.height * .78f); c.stroke() } } }
            val n = COSDictionary(); n.setItem(COSName.getPDFName("Yes"), ap(true)); n.setItem(COSName.Off, ap(false)); val apd = COSDictionary(); apd.setItem(COSName.N, n); wd.cosObject.setItem(COSName.AP, apd); wd.cosObject.setItem(COSName.AS, COSName.Off); form.fields.add(t); p.annotations = p.annotations + wd; t.unCheck() }
    }
    fun fields(d: PDDocument): List<FormField> { val f = d.documentCatalog.acroForm ?: return emptyList(); val pages = d.pages.toList()
        return f.fieldTree.filterIsInstance<PDTerminalField>().flatMap { t -> t.widgets.mapNotNull { w -> val i = pages.indexOfFirst { p -> p.cosObject === w.page?.cosObject || p.annotations.any { it.cosObject === w.cosObject } }; val r = w.rectangle ?: return@mapNotNull null; if (i < 0) return@mapNotNull null; val c = pages[i].cropBox
            FormField(t.fullyQualifiedName, when (t) { is PDCheckBox -> "check"; is PDRadioButton -> "radio"; is PDChoice -> "choice"; is PDTextField -> "text"; is PDSignatureField -> "signature"; else -> "other" }, runCatching { if (t is PDChoice) t.value.joinToString() else t.valueAsString }.getOrDefault(""), when (t) { is PDChoice -> t.optionsDisplayValues; is PDRadioButton -> t.onValues.toList(); else -> emptyList() }, i, r.lowerLeftX - c.lowerLeftX, c.upperRightY - r.upperRightY, r.width, r.height) } } }
    fun fill(f: File, values: Map<String, String>, flatten: Boolean, out: File) = use(f) { d -> val a = d.documentCatalog.acroForm ?: fail("This PDF has no form fields."); values.forEach { (k, v) -> val t = a.getField(k) ?: return@forEach; try { if (t is PDCheckBox) { if (v == "true") t.check() else t.unCheck() } else t.setValue(v) } catch (e: Exception) { fail("\"$k\" can't hold that value: ${e.message?.take(100)}") } }; if (flatten) a.flatten(); save(d, out, true) }
    fun outline(d: PDDocument): List<Outline> { val o = ArrayList<Outline>(); fun walk(n: com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineNode, l: Int) { var i = n.firstChild; while (i != null && o.size < 2000) { val p = runCatching { i!!.findDestinationPage(d)?.let { d.pages.indexOf(it) } }.getOrNull() ?: -1; o.add(Outline(i.title ?: "", p, l)); if (l < 6) walk(i, l + 1); i = i.nextSibling } }; d.documentCatalog.documentOutline?.let { walk(it, 0) }; return o }

    // ----- protection
    fun protect(f: File, open: String, owner: String, print: Boolean, copy: Boolean, edit: Boolean, out: File) = use(f) { d -> if (open.isBlank() && owner.isBlank()) fail("Enter a password first."); if (d.isEncrypted) allow(d, false); opened.remove(d); d.setEncryptionDictionary(com.tom_roush.pdfbox.pdmodel.encryption.PDEncryption()); val ap = AccessPermission().apply { setCanPrint(print); setCanExtractContent(copy); setCanModify(edit); setCanAssembleDocument(edit); setCanModifyAnnotations(edit) }; d.protect(StandardProtectionPolicy(owner.ifBlank { random() }, open, ap).apply { encryptionKeyLength = 256; isPreferAES = true }); save(d, out) }
    fun unlock(f: File, password: String, out: File) = use(f, password) { d -> if (!d.isEncrypted) fail("This PDF isn't protected."); if (!d.currentAccessPermission.isOwnerPermission && !d.currentAccessPermission.canModify()) fail("This password opens the PDF, but its owner doesn't allow changes. The owner password is needed to remove protection."); d.isAllSecurityToBeRemoved = true; save(d, out) }
    fun stripMetadata(f: File, out: File) = use(f) { d -> d.documentInformation = PDDocumentInformation(); d.documentCatalog.metadata = null; d.pages.forEach { it.cosObject.removeItem(COSName.METADATA); it.cosObject.removeItem(COSName.getPDFName("PieceInfo")) }; save(d, out) }
    fun setInfo(f: File, title: String, author: String, subject: String, keywords: String, out: File) = use(f) { d -> d.documentInformation = (d.documentInformation ?: PDDocumentInformation()).apply { this.title = title; this.author = author; this.subject = subject; this.keywords = keywords }; save(d, out) }

    // ----- rebuild
    fun repair(f: File, out: File, work: Work): Result { work.progress(null, "Rebuilding")
        var left: List<PdfHealth.State> = emptyList(); val first = runCatching { PDDocument.load(f, "", MemoryUsageSetting.setupMixed(60_000_000L)).use { d -> if (d.isEncrypted) opened[d] = ""; if (d.numberOfPages == 0) error("empty"); left = PdfHealth.pages(d); if (PdfHealth.report(left) != null) save(d, out) }; if (PdfHealth.report(left) == null) fail("lost"); render(out) { r -> for (i in 0 until r.pageCount) pageBitmap(r, i, 20).recycle() } }
        if (first.isSuccess) return Result(listOf(out), PdfHealth.report(left)!!); out.delete()
        fail(if (left.isNotEmpty() && PdfHealth.report(left) == null) "This PDF can't be repaired. ${if (left.size == 1) "Its page is" else "All ${left.size} pages are"} blank, because the contents were destroyed. Your original is unchanged." else "This PDF is too damaged to rebuild. Your original is unchanged.") }
    fun images(f: File, dir: File, base: String, work: Work): Result = use(f) { d -> val seen = HashSet<COSBase>(); val out = ArrayList<File>()
        fun visit(r: PDResources?, depth: Int) { if (r == null || depth > 4) return; r.xObjectNames.forEach { n -> val o = runCatching { r.getXObject(n) }.getOrNull(); if (o is PDFormXObject) visit(o.resources, depth + 1) else if (o is PDImageXObject && seen.add(o.cosObject) && o.width > 16 && o.height > 16) runCatching { o.image }.getOrNull()?.let { b -> val jpg = o.suffix == "jpg" && o.softMask == null; val t = Names.free(dir, "$base picture ${out.size + 1}", if (jpg) "jpg" else "png"); t.outputStream().use { s -> b.compress(if (jpg) Bitmap.CompressFormat.JPEG else Bitmap.CompressFormat.PNG, 95, s) }; out.add(t) } } }
        d.pages.forEachIndexed { i, p -> work.progress(i / d.numberOfPages.toFloat(), "Page ${i + 1}"); visit(p.resources, 0) }; if (out.isEmpty()) fail("This PDF has no pictures inside. To save pages as pictures, convert it to JPG or PNG."); Result(out) }
    fun fromImages(images: List<Pair<File, String>>, pageSize: String, out: File, work: Work): Result { PDDocument().use { d -> images.forEachIndexed { i, (f, fmt) -> work.progress(i / images.size.toFloat(), f.name); val b = Images.decode(f, fmt, 3500, work)
        val img = if (Images.hasAlpha(b)) LosslessFactory.createFromImage(d, b) else JPEGFactory.createFromImage(d, Images.flatten(b), .9f); val land = b.width > b.height
        val r = when (pageSize) { "a4" -> if (land) PDRectangle(842f, 595f) else PDRectangle(595f, 842f); "letter" -> if (land) PDRectangle(792f, 612f) else PDRectangle(612f, 792f); else -> { val k = 595f / minOf(b.width, b.height); PDRectangle(b.width * k, b.height * k) } }
        val m = if (pageSize == "fit") 0f else 28f; val k = minOf((r.width - 2 * m) / b.width, (r.height - 2 * m) / b.height); val p = PDPage(r); d.addPage(p); PDPageContentStream(d, p).use { it.drawImage(img, (r.width - b.width * k) / 2, (r.height - b.height * k) / 2, b.width * k, b.height * k) }; b.recycle() }; save(d, out) }; return Result(listOf(out)) }

    /** Adds the words found by OCR as invisible, selectable text over each scanned page. */
    fun searchable(f: File, langs: Set<String>, out: File, work: Work): String { var words = 0; var skipped = 0
        use(f) { d -> render(f) { r -> for (i in 0 until d.numberOfPages) { work.progress(i / d.numberOfPages.toFloat(), "Reading page ${i + 1} of ${d.numberOfPages}"); if (words(d, i).size > 12) { skipped++; continue }
            val b = pageBitmap(r, i, 220); val found = Ocr.read(b, langs); val p = d.getPage(i); val k = Geo(p).w / b.width; b.recycle()
            d.stamp(p) { c, _, _ -> val t = TextPaint(Paint.ANTI_ALIAS_FLAG); found.flatMap { it.words }.forEach { w -> words++; t.textSize = (w.bottom - w.top) * k * .82f; val mw = t.measureText(w.text); if (mw > 0) t.textScaleX = (w.right - w.left) * k / mw; t.color = Color.BLACK; t.alpha = 1; c.drawText(w.text, w.left * k, w.bottom * k - t.textSize * .2f, t); t.textScaleX = 1f } } } }
            if (words == 0) fail(if (skipped > 0) "This PDF already has selectable text." else "No text was found on these pages."); save(d, out) }
        return "$words words recognised" + if (skipped > 0) ". $skipped pages already had text" else "" }

    /** Marks where two PDFs differ, page by page, as pictures. */
    fun compare(a: File, b: File, out: File, work: Work): String { val diffs = ArrayList<Int>(); val doc = PdfDocument()
        render(a) { ra -> render(b) { rb -> val n = maxOf(ra.pageCount, rb.pageCount); for (i in 0 until n) { work.progress(i / n.toFloat(), "Page ${i + 1} of $n"); val x = if (i < ra.pageCount) pageBitmap(ra, i, 100) else null; val y = if (i < rb.pageCount) pageBitmap(rb, i, 100) else null; val base = y ?: x!!; val res = base.copy(Bitmap.Config.ARGB_8888, true); var changed = x == null || y == null
            if (x != null && y != null) { val w = minOf(x.width, y.width); val h = minOf(x.height, y.height); val c = Canvas(res); val red = Paint().apply { color = 0x55E5281E }; val cell = 12; val p1 = IntArray(w * cell); val p2 = IntArray(w * cell); if (x.width != y.width || x.height != y.height) changed = true
                var cy = 0; while (cy + cell <= h) { x.getPixels(p1, 0, w, 0, cy, w, cell); y.getPixels(p2, 0, w, 0, cy, w, cell); var cx = 0; while (cx + cell <= w) { var s = 0; for (r in 0 until cell) for (q in 0 until cell) { val k = r * w + cx + q; if (Math.abs((p1[k] and 255) - (p2[k] and 255)) + Math.abs(((p1[k] shr 8) and 255) - ((p2[k] shr 8) and 255)) > 90) s++ }; if (s > 5) { changed = true; c.drawRect(cx.toFloat(), cy.toFloat(), cx + cell.toFloat(), cy + cell.toFloat(), red) }; cx += cell }; cy += cell } }
            if (changed) { diffs.add(i + 1); val pg = doc.startPage(PdfDocument.PageInfo.Builder(res.width, res.height, i + 1).create()); pg.canvas.drawBitmap(res, 0f, 0f, null); doc.finishPage(pg) }; x?.recycle(); y?.recycle() } } }
        if (diffs.isEmpty()) { doc.close(); return "" }; out.outputStream().use { doc.writeTo(it) }; doc.close(); return "Pages that differ: ${diffs.joinToString()}" }
}
