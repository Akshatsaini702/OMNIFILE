package com.omnifile.engine

import android.graphics.Bitmap
import java.io.File

private fun List<String>.to(targets: List<String>, engine: String, lossless: (String, String) -> Boolean, meta: Boolean, structure: (String, String) -> Boolean, note: (String, String) -> String = { _, _ -> "" }, chain: Boolean = true) =
    flatMap { f -> targets.filter { it != f }.map { t -> Edge(f, t, engine, lossless(f, t), meta, structure(f, t), note(f, t), chain) } }

class ImageAdapter : ConverterAdapter {
    override val engine = "Android graphics and FFmpeg"
    private val inp = listOf("jpg", "png", "webp", "heic", "avif", "gif", "bmp", "tiff", "ico", "svg", "raw", "dng", "psd", "jp2")
    private val out = listOf("jpg", "png", "webp", "bmp", "tiff", "gif", "ico", "jp2")
    override val edges = inp.to(out, engine, { _, t -> t in setOf("png", "tiff", "bmp") }, true, { f, t -> f !in setOf("psd", "svg", "gif") && t !in setOf("gif", "ico") }, { f, t -> listOfNotNull(when (f) { "psd" -> "Photoshop layers are merged into one picture."; "gif" -> "Only the first frame is converted."; "svg" -> "The drawing becomes pixels."; "raw" -> "Uses the camera's own preview, not the raw data."; else -> null }, when (t) { "jpg", "bmp" -> "Transparent areas turn white."; "gif" -> "GIF keeps at most 256 colours."; "ico" -> "Icons are saved at 256 × 256."; else -> null }).joinToString(" ") }, false) +
        inp.map { Edge(it, "pdf", engine, false, false, true, "", false) }
    override fun convert(input: File, name: String, from: String, to: String, options: ConvertOptions, outDir: File, work: Work): List<File> {
        val o = Names.free(outDir, Names.base(name), to); work.progress(.2f, "Decoding")
        if (to == "pdf") return Pdf.fromImages(listOf(input to from), "fit", o, work).files
        val b = Images.decode(input, from, options.maxSide, work); work.progress(.6f, "Encoding"); Images.encode(b, to, options.quality, o, work); if (to in Images.EXIF_OUT) Images.copyExif(input, o); return listOf(o)
    }
}

class MediaAdapter : ConverterAdapter {
    override val engine = "FFmpeg"
    private val vid = Formats.all.filter { it.family == Family.VIDEO }.map { it.id }; private val aud = Formats.all.filter { it.family == Family.AUDIO && it.id != "midi" }.map { it.id }
    private val vout = listOf("mp4", "mov", "mkv", "webm", "avi", "wmv", "mpg"); private val aout = listOf("mp3", "m4a", "aac", "wav", "flac", "ogg", "opus", "wma", "aiff")
    private val lossy = setOf("mp3", "m4a", "aac", "ogg", "opus", "wma")
    override val edges = vid.to(vout, engine, { _, _ -> false }, true, { _, _ -> true }, { _, _ -> "Subtitles inside the video are not carried over." }, false) + vid.to(aout, engine, { _, t -> t !in lossy }, true, { _, _ -> true }, { _, _ -> "Keeps the first sound track." }, false) +
        aud.to(aout, engine, { _, t -> t !in lossy }, true, { _, _ -> true }, { f, t -> if (f in lossy && t !in lossy) "The file gets larger, but lost detail doesn't come back." else "" }, false) + vid.map { Edge(it, "gif", engine, false, false, false, "No sound. The first 15 seconds, 480 px wide.", false) } + Edge("gif", "mp4", engine, false, false, true, "", false)
    override fun convert(input: File, name: String, from: String, to: String, options: ConvertOptions, outDir: File, work: Work): List<File> {
        val o = Names.free(outDir, Names.base(name), to)
        when { to == "gif" -> Ffmpeg.run(listOf("-y", "-t", "15", "-i", input.path, "-filter_complex", "fps=12,scale='min(480,iw)':-2:flags=lanczos,split[a][b];[a]palettegen[p];[b][p]paletteuse=dither=bayer", o.path), Ffmpeg.probe(input)?.seconds?.coerceAtMost(15.0) ?: 0.0, work, "Encoding")
            to in vout -> Media.convertVideo(input, o, options.videoPreset, options.maxSide, 0, 0, work); else -> Media.toAudio(input, o, options.audioKbps, 0, 0, work) }
        return listOf(o)
    }
}

class PdfAdapter : ConverterAdapter {
    override val engine = "PdfBox and Android PDF renderer"
    override val edges = listOf("pdf", "ai").flatMap { f -> listOf(Edge(f, "jpg", engine, false, false, false, "One picture per page.", false), Edge(f, "png", engine, false, false, false, "One picture per page.", false), Edge(f, "webp", engine, false, false, false, "One picture per page.", false)) } + listOf(
        Edge("ai", "pdf", engine, true, true, true, "Uses the PDF copy inside the Illustrator file."), Edge("pdf", "txt", engine, false, false, false, "Text only. Scanned pages need OCR first.", false),
        Edge("pdf", "docx", engine, false, false, false, "Rebuilds paragraphs, sizes and bold from the page. Complex layouts and tables need tidying. Scanned pages need OCR first."),
        Edge("pdf", "xlsx", engine, false, false, false, "Works out columns from spacing, one sheet per page. Check the result.", false), Edge("pdf", "pptx", engine, false, false, false, "Each page becomes a full-slide picture. The words are not editable.", false))
    override fun convert(input: File, name: String, from: String, to: String, options: ConvertOptions, outDir: File, work: Work): List<File> { val base = Names.base(name)
        return when (to) {
            "jpg", "png", "webp" -> Pdf.render(input) { r -> (0 until r.pageCount).map { i -> work.progress(i / r.pageCount.toFloat(), "Page ${i + 1} of ${r.pageCount}"); val b = Pdf.pageBitmap(r, i, options.dpi); val o = Names.free(outDir, if (r.pageCount == 1) base else "$base page ${i + 1}", to); Images.encode(b, to, options.quality, o, work); b.recycle(); o } }
            "pdf" -> listOf(Names.free(outDir, base, "pdf").also { input.copyTo(it) })
            "txt" -> { val t = Pdf.text(input, options.password, work); if (t.isBlank()) fail("This PDF has no text, only pictures of it. Run OCR on it first."); listOf(Names.free(outDir, base, "txt").also { it.writeText(t) }) }
            "docx" -> { val ps = Pdf.use(input, options.password) { d -> (0 until d.numberOfPages).flatMap { i -> work.progress(i / d.numberOfPages.toFloat(), "Page ${i + 1}"); paragraphs(Pdf.words(d, i)) } }; if (ps.none { it.text.isNotBlank() }) fail("This PDF has no text, only pictures of it. Run OCR on it first."); listOf(Names.free(outDir, base, "docx").also { Docx.build(ps).save(it) }) }
            "xlsx" -> { val o = Names.free(outDir, base, "xlsx"); Sheets.blank().use { s -> var any = false; Pdf.use(input, options.password) { d -> for (i in 0 until d.numberOfPages) { work.progress(i / d.numberOfPages.toFloat(), "Page ${i + 1}"); val rows = columns(Pdf.words(d, i)); if (i == 0) s.renameSheet(0, "Page 1") else s.addSheet("Page ${i + 1}"); rows.forEachIndexed { r, l -> l.forEachIndexed { c, v -> if (v.isNotEmpty()) { any = true; s.set(i, r, c, if (v.startsWith("=")) " $v" else v) } } } } }; if (!any) fail("This PDF has no text to put in a sheet. Run OCR on it first."); s.save(o) }; listOf(o) }
            "pptx" -> { val p = Pptx.blank(); Pdf.render(input) { r -> for (i in 0 until r.pageCount) { work.progress(i / r.pageCount.toFloat(), "Page ${i + 1}"); val b = Pdf.pageBitmap(r, i, 150); val t = work.temp("jpg"); Images.encode(b, "jpg", 88, t, work); if (i > 0) p.addSlide(i - 1, null); val s = p.slides[i]; p.shapes(s).forEach { it.node.detach() }; val k = minOf(p.width / b.width, p.height / b.height); p.addPicture(s, t.readBytes(), "jpg", (p.width - b.width * k) / 2, (p.height - b.height * k) / 2, b.width * k, b.height * k); t.delete(); b.recycle() } }; listOf(Names.free(outDir, base, "pptx").also { p.save(it) }) }
            else -> fail("Unsupported")
        } }
    companion object {
        fun lines(w: List<Word>): List<List<Word>> { val out = ArrayList<ArrayList<Word>>(); w.sortedWith(compareBy({ it.y + it.h / 2 }, { it.x })).forEach { x -> val l = out.lastOrNull(); val m = l?.let { q -> q.sumOf { (it.y + it.h / 2).toDouble() } / q.size }; if (l != null && Math.abs(x.y + x.h / 2 - m!!) < maxOf(x.h, l[0].h) * .45) l.add(x) else out.add(arrayListOf(x)) }; return out.map { l -> l.sortedBy { it.x } } }
        fun paragraphs(w: List<Word>): List<Para> { val ls = lines(w); if (ls.isEmpty()) return emptyList(); val body = w.groupingBy { Math.round(it.size * 2) / 2f }.eachCount().maxBy { it.value }.key; val right = ls.maxOf { l -> l.last().let { it.x + it.w } }; val left = ls.minOf { it[0].x }; val out = ArrayList<Para>(); var cur = ArrayList<Run>(); var prev: List<Word>? = null
            fun st(x: Word) = TextStyle(bold = "bold" in x.font.lowercase() || "black" in x.font.lowercase(), italic = "ital" in x.font.lowercase() || "obli" in x.font.lowercase(), size = (Math.round(x.size * 2) / 2f).coerceIn(4f, 96f), color = x.color.takeIf { it and 0xffffff != 0 }, font = if (Fonts.match(x.font) == "serif") "Times New Roman" else "Calibri")
fun head(l: List<Word>): Int { val s = l.maxOf { it.size }; return if (l.size > 16) 0 else if (s >= body * 1.7f) 1 else if (s >= body * 1.35f) 2 else if (s >= body * 1.15f) 3 else 0 }
            fun flush() { if (cur.isNotEmpty()) { val p = prev!!; val h = head(p); val mid = (p[0].x + p.last().x + p.last().w) / 2; out.add(Para(cur, if (p[0].x > left + 30 && Math.abs(mid - (left + right) / 2) < 12) Align.CENTER else Align.START, h)); cur = ArrayList() } }
            for (l in ls) { val p = prev; val brk = p == null || l[0].y - p[0].y > p[0].h * 1.75f || Math.abs(l.maxOf { it.size } - p.maxOf { it.size }) > 1.2f || p.last().let { it.x + it.w } < right - (right - left) * .14f || l[0].x > left + 12 && p[0].x <= left + 2 || Regex("^([•▪◦\\-–]|\\(?\\d{1,2}[.)])$").matches(l[0].text); if (brk) flush(); l.forEach { x -> val s = st(x); val lead = if (cur.isEmpty()) "" else if (cur.last().text.endsWith("-") && x === l[0]) "" else " "; if (cur.isNotEmpty() && cur.last().style == s) cur[cur.lastIndex] = Run((if (lead == "" && cur.last().text.endsWith("-")) cur.last().text.dropLast(1) else cur.last().text) + lead + x.text, s) else cur.add(Run(lead + x.text, s)) }; prev = l }
            flush(); return out }
        fun columns(w: List<Word>): List<List<String>> { val ls = lines(w); if (ls.isEmpty()) return emptyList(); val cells = ls.map { l -> val o = ArrayList<Triple<Float, Float, String>>(); l.forEach { x -> val p = o.lastOrNull(); if (p != null && x.x - p.second < x.h * .62f) o[o.lastIndex] = Triple(p.first, x.x + x.w, p.third + " " + x.text) else o.add(Triple(x.x, x.x + x.w, x.text)) }; o }
            // Columns are the vertical bands that cells share, found by merging overlapping spans of multi-cell lines.
            val spans = ArrayList<FloatArray>(); cells.filter { it.size > 1 }.flatten().sortedBy { it.first }.forEach { c -> val s = spans.lastOrNull(); if (s != null && c.first < s[1] - 1) s[1] = maxOf(s[1], c.second) else spans.add(floatArrayOf(c.first, c.second)) }; if (spans.isEmpty()) return cells.map { r -> r.map { it.third } }
            return cells.map { r -> val row = Array(spans.size) { "" }; r.forEach { c -> val k = spans.indices.minBy { i -> val m = (c.first + c.second) / 2; if (m in spans[i][0]..spans[i][1]) 0f else minOf(Math.abs(m - spans[i][0]), Math.abs(m - spans[i][1])) }; row[k] = if (row[k].isEmpty()) c.third else row[k] + " " + c.third }; row.toList() } }
    }
}

class OfficeAdapter : ConverterAdapter {
    override val engine = "OmniFile document engine and Apache POI"
    private val words = listOf("docx", "docm", "dotx"); private val slides = listOf("pptx", "pptm"); private val books = listOf("xlsx", "xlsm", "xls", "ods")
    private fun e(f: String, t: String, meta: Boolean, st: Boolean, n: String = "", chain: Boolean = true) = Edge(f, t, engine, false, meta, st, n, chain)
    override val edges = words.flatMap { listOf(e(it, "pdf", false, true, "Fonts that aren't on this phone are replaced, so lines can break differently.", true), e(it, "txt", false, false), e(it, "html", false, true), e(it, "md", false, true), e(it, "odt", false, true, "Pictures are left out of the ODT.")) } +
        listOf(e("docm", "docx", false, true, "Macros are removed."), e("dotx", "docx", true, true)) + listOf(e("doc", "docx", false, false, "Text and basic formatting. Pictures and tables become plain text."), e("odt", "docx", false, false, "Text, headings and lists. Pictures are left out."), e("rtf", "docx", false, false, "Text and basic formatting."), e("html", "docx", false, false, "Text, headings, lists and links. Page styling is left out."), e("txt", "docx", false, true), e("epub", "docx", false, false, "Text and headings. Pictures are left out."), e("mobi", "txt", false, false), e("xps", "txt", false, false, "Text only.")) +
        slides.flatMap { listOf(e(it, "pdf", false, true, "Animations, charts and SmartArt are left out."), e(it, "jpg", false, false, "One picture per slide.", false), e(it, "png", false, false, "One picture per slide.", false), e(it, "txt", false, false)) } + listOf(e("ppt", "txt", false, false, "Slide text only."), e("odp", "txt", false, false, "Slide text only.")) +
        books.flatMap { b -> listOf(e(b, "pdf", false, true, "Charts are left out."), e(b, "csv", false, false, "Values from the first sheet."), e(b, "tsv", false, false, "Values from the first sheet."), e(b, "html", false, false, "Values from every sheet.")) + (if (b != "ods") listOf(e(b, "ods", false, false, "Values only. Formulas are replaced by their results.")) else emptyList()) } + listOf(e("xls", "xlsx", false, true, "Values, formulas and basic formatting. Charts are left out."), e("ods", "xlsx", false, false, "Values only."), Edge("csv", "xlsx", engine, true, false, true), Edge("tsv", "xlsx", engine, true, false, true), Edge("csv", "tsv", engine, true, false, true), Edge("tsv", "csv", engine, true, false, true))
    override fun convert(input: File, name: String, from: String, to: String, options: ConvertOptions, outDir: File, work: Work): List<File> { val base = Names.base(name); val o = Names.free(outDir, base, to); work.progress(null, "Converting")
        when {
            from in words -> { val d = Docx.open(input); when (to) { "pdf" -> DocSpans.toPdf(d, o, work); "txt" -> o.writeText(d.plainText()); "html" -> o.writeText(Markdown.page(base, Writers.html(d))); "md" -> o.writeText(Writers.markdown(d)); "odt" -> Writers.odt(d, o); "docx" -> { val ct = "[Content_Types].xml"; val main = "application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"; d.pkg.dom(ct).documentElement.els("Override").forEach { x -> if (x.getAttribute("PartName") == "/word/document.xml") x.setAttribute("ContentType", main); if (x.getAttribute("PartName").contains("vba", true)) x.detach() }; d.pkg.names.filter { it.contains("vba", true) }.forEach { d.pkg.remove(it) }; d.pkg.rels("word/document.xml").filter { it.type == "vbaProject" }.forEach { d.pkg.removeRel("word/document.xml", it.id) }; d.save(o) } } }
            to == "docx" -> Docx.build(when (from) { "doc" -> Readers.doc(input); "odt" -> Readers.odt(input); "rtf" -> Readers.rtf(input); "html" -> Readers.html(TextFiles.read(input).text); "txt" -> Readers.plain(TextFiles.read(input).text); "epub" -> java.util.zip.ZipFile(input).use { z -> Readers.epub(input).chapters.flatMap { (_, p) -> z.getEntry(p)?.let { e -> Readers.html(z.getInputStream(e).use { it.readBytes() }.toString(Charsets.UTF_8)) }.orEmpty() } }; else -> fail("Unsupported") }.ifEmpty { fail("There is no text in this file to convert.") }).save(o)
            from in slides -> { val p = Pptx.open(input); when (to) { "pdf" -> DocSpans.slidesToPdf(p, o, work); "txt" -> o.writeText(p.plainText()); else -> return p.slides.indices.map { i -> work.progress(i / p.slides.size.toFloat(), "Slide ${i + 1}"); val b = p.render(i, (p.width / 72 * options.dpi).toInt().coerceIn(640, 3840)); Names.free(outDir, "$base slide ${i + 1}", to).also { f -> Images.encode(b, to, options.quality, f, work); b.recycle() } } } }
            to == "txt" -> o.writeText(when (from) { "ppt" -> Readers.ppt(input); "odp" -> Readers.odp(input); "mobi" -> Readers.mobi(input); else -> Readers.xps(input) })
            else -> Sheets.open(input, from, options.password).use { s -> when (to) { "pdf" -> DocSpans.sheetToPdf(s, o, work); "csv" -> o.writeText(s.csv(0, ',')); "tsv" -> o.writeText(s.csv(0, '\t')); "ods" -> Writers.ods(s, o)
                "html" -> o.writeText(Markdown.page(base, s.names.indices.joinToString("") { i -> "<h2>${s.names[i].replace("<", "&lt;")}</h2>\n<table>\n" + (0 until s.rows(i)).joinToString("") { r -> "<tr>" + (0 until s.cols(i)).joinToString("") { c -> "<td>" + s.display(i, r, c).replace("&", "&amp;").replace("<", "&lt;") + "</td>" } + "</tr>\n" } + "</table>\n" }))
                "xlsx" -> if (from == "xls") Sheets.blank().use { n -> s.names.forEachIndexed { i, nm -> if (i == 0) n.renameSheet(0, nm) else n.addSheet(nm) }; s.names.indices.forEach { i -> s.merged(i).forEach { m -> n.merge(i, m.firstRow, m.firstColumn, m.lastRow, m.lastColumn) }; for (c in 0 until s.cols(i)) n.setWidthPx(i, c, s.widthPx(i, c).coerceAtLeast(20f)); for (row in s.sheet(i)) for (x in row) { val v = s.input(i, x.rowIndex, x.columnIndex); if (v.isNotEmpty()) try { n.set(i, x.rowIndex, x.columnIndex, v) } catch (_: EngineException) { n.set(i, x.rowIndex, x.columnIndex, s.display(i, x.rowIndex, x.columnIndex)) }; val l = s.look(i, x.rowIndex, x.columnIndex); val f = x.cellStyle.dataFormatString; if (l != CellLook() || f != "General") n.style(i, x.rowIndex, x.columnIndex, x.rowIndex, x.columnIndex, l.bold.takeIf { it }, l.italic.takeIf { it }, l.color, l.fill, border = l.border.takeIf { it }, format = f.takeIf { it != "General" }) } }; n.save(o) } else o.outputStream().use { s.book.write(it) } } }
        }
        return listOf(o) }
}

class DataAdapter : ConverterAdapter {
    override val engine = "OmniFile data engine"
    private fun e(f: String, t: String, less: Boolean, st: Boolean, n: String = "", c: Boolean = true) = Edge(f, t, engine, less, false, st, n, c)
    override val edges = listOf(e("json", "yaml", true, true), e("yaml", "json", false, true, "Comments are dropped."), e("json", "xml", false, true), e("xml", "json", false, true, "Comments are dropped."), e("json", "csv", false, false, "Only a list of records can become a table.", false), e("yaml", "csv", false, false, "Only a list of records can become a table.", false), e("csv", "json", false, true), e("tsv", "json", false, true), e("jsonl", "json", true, true), e("json", "jsonl", false, true, "Only a list can become JSON lines.", false), e("csv", "xml", false, true, "", false), e("json", "txt", true, true, "", false), e("xml", "txt", true, true, "", false), e("yaml", "txt", true, true, "", false), e("csv", "txt", true, true, "", false), e("md", "html", false, true), e("md", "txt", false, false), e("html", "txt", false, false, "Text only."), e("txt", "html", true, true), e("txt", "md", true, true), e("html", "md", false, true)) + Formats.all.filter { it.family == Family.CODE && it.id !in setOf("txt", "md", "html", "json", "yaml", "xml", "sqlite") }.map { e(it.id, "txt", true, true) }
    override fun convert(input: File, name: String, from: String, to: String, options: ConvertOptions, outDir: File, work: Work): List<File> { val o = Names.free(outDir, Names.base(name), to); val t = TextFiles.read(input).text; work.progress(null, "Converting")
        fun v(): Any? = try { when (from) { "json" -> Data.plain(Data.parseJson(t)); "yaml" -> Data.parseYaml(t); "xml" -> Data.parseXml(t).documentElement.let { mapOf(it.nodeName to Data.fromXml(it)) }; "jsonl" -> t.lines().filter { it.isNotBlank() }.map { Data.plain(Data.parseJson(it)) }; "csv" -> Data.records(Csv.parse(t)); "tsv" -> Data.records(Csv.parse(t, '\t')); else -> null } } catch (p: Data.Problem) { fail("Line ${p.line}: ${p.message}") }
        o.writeText(when { from == "md" && to == "html" -> Markdown.page(Names.base(name), Markdown.toHtml(t)); from == "md" && to == "txt" -> Readers.strip(Markdown.toHtml(t)) + "\n"; from == "html" && to == "txt" -> Readers.strip(t) + "\n"; from == "html" && to == "md" -> Writers.markdown(Docx.build(Readers.html(t))); from == "txt" && to == "html" -> Markdown.page(Names.base(name), "<pre style=\"white-space:pre-wrap\">" + t.replace("&", "&amp;").replace("<", "&lt;") + "</pre>\n"); to == "txt" || to == "md" -> t; to == "json" -> Data.jsonText(v()) + "\n"; to == "yaml" -> Data.dump(v()); to == "xml" -> Data.toXml(v()); to == "csv" -> Data.table(v()).joinToString("\n") { r -> r.joinToString(",") { Csv.quote(it, ',') } } + "\n"; to == "jsonl" -> ((v() as? List<*>) ?: fail("Only a list can become JSON lines.")).joinToString("\n") { Data.json(it).toString() } + "\n"; else -> fail("Unsupported") })
        return listOf(o) }
}

class ArchiveAdapter : ConverterAdapter {
    override val engine = "Commons Compress, Zip4j and Junrar"
    override val edges = listOf("zip", "7z", "tar", "tgz", "rar", "iso", "jar").to(listOf("zip", "7z", "tar", "tgz"), engine, { _, _ -> true }, false, { _, _ -> true }, chain = false)
    override fun convert(input: File, name: String, from: String, to: String, options: ConvertOptions, outDir: File, work: Work): List<File> { val d = work.tempDir(); try { Archives.extract(input, from, d, options.password, null, work.slice(0f, .5f)); val o = Names.free(outDir, Names.base(name), if (to == "tgz") "tar.gz" else to); Archives.create(d.listFiles()!!.toList(), o, if (to == "tgz") "tar.gz" else to, 6, null, work.slice(.5f, 1f)); return listOf(o) } finally { d.deleteRecursively() } }
}

object Engines { val graph by lazy { ConversionGraph(listOf(ImageAdapter(), PdfAdapter(), OfficeAdapter(), DataAdapter(), MediaAdapter(), ArchiveAdapter())) } }

/** Reopens every result before it is reported as finished. */
object Validator {
    /** Really decodes the first seconds. A file can have a perfect header and still hold nothing a player can show. */
    private fun plays(f: File, track: String) = try { Ffmpeg.run(listOf("-v", "error", "-xerror", "-t", "3", "-i", f.path, "-map", track, "-f", "null", "-"), 0.0, Work(File(System.getProperty("java.io.tmpdir") ?: f.parent!!))); true } catch (e: EngineException) { android.util.Log.w("route", "${f.name} doesn't play: ${e.cause?.message?.takeLast(300)}"); false }
    fun check(f: File, format: String) {
        if (!f.isFile || f.length() == 0L) fail("The result was empty, so it was thrown away."); val fam = Formats[format].family
        val ok = runCatching { when {
            format == "pdf" -> Pdf.render(f) { it.pageCount > 0 }
            format in setOf("docx", "docm", "dotx") -> Docx.open(f).blocks.isNotEmpty()
            format in setOf("pptx", "pptm") -> Pptx.open(f).slides.isNotEmpty()
            format in setOf("xlsx", "xls", "xlsm") -> Sheets.open(f, format).use { it.names.isNotEmpty() }
            format == "odt" || format == "ods" -> OpcPackage.open(f).peek("content.xml") != null
            fam == Family.IMAGE && format != "svg" -> Images.size(f, format)?.let { it.first > 0 } == true
            fam == Family.VIDEO -> Ffmpeg.probe(f)?.hasVideo == true && plays(f, "0:v:0")
            fam == Family.AUDIO -> Ffmpeg.probe(f)?.hasAudio == true && plays(f, "0:a:0")
            fam == Family.ARCHIVE -> Archives.list(f, format).isNotEmpty()
            Data.check(format, if (format in Data.checkable) TextFiles.read(f).text else "") != null -> false
            else -> true
        } }.getOrElse { if (it is NeedsPassword) true else false }
        if (!ok) { f.delete(); fail("The result didn't open correctly when checked, so it was thrown away. Your original is unchanged.") }
    }
}
