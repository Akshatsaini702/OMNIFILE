package com.omnifile.engine

import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Before
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters
import java.io.File

/** Runs the real engine on an Android device, on files made by LibreOffice, python-docx, openpyxl, ReportLab, Pillow and FFmpeg. */
@RunWith(AndroidJUnit4::class) @FixMethodOrder(MethodSorters.NAME_ASCENDING)
class DeviceTest {
    private val inst = InstrumentationRegistry.getInstrumentation(); private val ctx = inst.targetContext
    private val home = File(ctx.getExternalFilesDir(null), "t"); private val src = File(home, "samples"); private val out = File(home, "out"); private val rep = File(home, "report")
    private fun s(n: String) = File(src, n)
    /** Any single operation gets 60 seconds, so one hang can't hide the other results. */
    private fun work(): Work { val end = System.currentTimeMillis() + 60_000; return Work(File(home, "w${System.nanoTime()}").apply { mkdirs() }, cancelled = { System.currentTimeMillis() > end }) }
    private fun job(op: String, vararg names: String, p: Map<String, String> = emptyMap()): JobOutcome = Jobs.run(JobSpec(op, op, names.map { JobInput(s(it).path, it) }, p), out, work())
    private fun first(o: JobOutcome) = File(o.files[0])
    private fun refuses(part: String, f: () -> Unit) { try { f() } catch (e: EngineException) { assertTrue(e.message, e.message!!.contains(part, true)); return }; fail("Expected a refusal mentioning \"$part\"") }
    private fun new(ext: String) = File(out, "n_${System.nanoTime()}.$ext")
    private fun pages(f: File) = Pdf.use(f) { it.numberOfPages }
    private fun close(a: Int, b: Int, d: Int) = Math.abs(Color.red(a) - Color.red(b)) < d && Math.abs(Color.green(a) - Color.green(b)) < d && Math.abs(Color.blue(a) - Color.blue(b)) < d

    @Before fun setup() { Pdf.init(ctx); System.setProperty("java.io.tmpdir", ctx.cacheDir.path); listOf(src, out, rep).forEach { it.mkdirs() }
        val am = inst.context.assets; am.list("samples")!!.forEach { n -> val f = s(n); if (!f.exists()) am.open("samples/$n").use { i -> f.outputStream().use { i.copyTo(it) } } } }

    /** Every advertised conversion, on every sample. The result is written to a table and also validated by the engine. */
    @Test fun a_everyRoute() {
        val rows = ArrayList<String>(); val bad = ArrayList<String>(); File(rep, "routes.csv").writeText("file,from,to,result,bytes,ms,error\n"); val slow = setOf("webm", "wmv", "mpg", "mkv", "mov", "avi")
        src.listFiles()!!.sorted().filter { it.name !in setOf("broken.json", "Scanned page.pdf") }.forEach { f ->
            val d = Detector.detect(f).format; val opt = ConvertOptions(password = if (f.name == "Locked.pdf") "open123" else null, dpi = 96, videoPreset = "low", maxSide = if (d.family == Family.VIDEO) 480 else 0)
            Engines.graph.targets(d.id).keys.filter { !(d.family == Family.VIDEO && f.name !in setOf("clip.mp4", "web.webm") && it in slow) }.forEach { to ->
                if (f.name == "Locked.pdf" && to in setOf("jpg", "png", "webp", "pptx")) return@forEach
                val t = System.currentTimeMillis(); val dir = File(out, "r").apply { mkdirs() }
                val r = runCatching { val x = Engines.graph.run(f, f.name, d.id, to, opt, dir, work()); x.files.forEach { v -> Formats.byExtension(v.name)?.let { Validator.check(v, it.id) }; val g = Detector.detect(v, v.name).format.id; if (g != to && !(Formats[to].family == Family.CODE || to == "txt" || Formats[to].family == Family.ARCHIVE && g != "bin") && g !in setOf("bin")) error("made $g instead of $to") }; x.files.sumOf { it.length() } }
                dir.deleteRecursively(); File(rep, "routes.csv").appendText("${f.name},${d.id},$to,${if (r.isSuccess) "ok" else "FAIL"},${r.getOrNull() ?: 0},${System.currentTimeMillis() - t},${(r.exceptionOrNull()?.let { it.message ?: it.javaClass.name } ?: "").replace(Regex("[\\n,]+"), " ").take(220)}\n"); val why = r.exceptionOrNull()?.let { (it.message ?: it.javaClass.name).replace(Regex("[\\n,]+"), " ").take(220) } ?: ""
                rows.add("${f.name},${d.id},$to,${if (r.isSuccess) "ok" else "FAIL"},${r.getOrNull() ?: 0},${System.currentTimeMillis() - t},$why"); if (r.isFailure && !(r.exceptionOrNull() is EngineException && "Only a list" in why)) { bad.add("${f.name} to $to: $why"); android.util.Log.w("route", "${f.name} to $to", r.exceptionOrNull()) }
            } }
        assertTrue("${bad.size} of ${rows.size} failed:\n" + bad.joinToString("\n"), bad.isEmpty())
    }
    @Test fun b_detectsEverySample() { val want = mapOf("Lab manual.doc" to "doc", "Marks.xls" to "xls", "Seminar.ppt" to "ppt", "Book.epub" to "epub", "Marks.ods" to "ods", "film.mkv" to "mkv", "web.webm" to "webm", "library.db" to "sqlite", "pyramid.stl" to "stl", "plan.dxf" to "dxf", "song.m4a" to "m4a", "song.opus" to "opus"); want.forEach { (n, f) -> assertEquals(n, f, Detector.detect(s(n)).format.id) }
        src.listFiles()!!.forEach { assertTrue(it.name, Inspector.facts(it, it.name, ctx).size >= 5) } }

    // ---- PDF
    @Test fun c_pdfPages() {
        assertEquals(7, pages(first(job("pdf.merge", "Research paper.pdf", "Application form.pdf"))))
        assertEquals(listOf(2, 4), job("pdf.split", "Research paper.pdf", p = mapOf("ranges" to "1-2, 3-6")).files.map { pages(File(it)) }); assertEquals(3, job("pdf.split", "Research paper.pdf", p = mapOf("every" to "2")).files.size)
        val a = first(job("pdf.arrange", "Research paper.pdf", p = mapOf("order" to "5,0", "rotate" to "0:90"))); Pdf.use(a) { assertEquals(2, it.numberOfPages); assertEquals(90, it.getPage(0).rotation); assertTrue(Pdf.words(it, 1).any { w -> w.text == "Introduction" }) }
        assertEquals(3, pages(first(job("pdf.arrange", "Research paper.pdf", p = mapOf("pages" to "1, 3-4"))))); refuses("page") { job("pdf.arrange", "Research paper.pdf", p = mapOf("pages" to "9-12")) }
        val crop = first(job("pdf.crop", "Research paper.pdf", p = mapOf("margin" to "10"))); Pdf.use(crop) { assertEquals(595.27f * .8f, it.getPage(0).cropBox.width, 1.5f) }
    }
    @Test fun c_pdfText() {
        val wm = first(job("pdf.watermark", "Research paper.pdf", p = mapOf("text" to "DRAFT", "opacity" to "50"))); val p0 = Pdf.render(s("Research paper.pdf")) { Pdf.pageBitmap(it, 3, 72) }; val p1 = Pdf.render(wm) { Pdf.pageBitmap(it, 3, 72) }; var wd = 0; for (x in 0 until p0.width step 2) for (y in 0 until p0.height step 2) if (!close(p0.getPixel(x, y), p1.getPixel(x, y), 20)) wd++; assertTrue("watermark changed $wd points", wd > 400)
        assertTrue("3 of 6" in Pdf.text(first(job("pdf.numbers", "Research paper.pdf", p = mapOf("footer" to "{n} of {total}", "header" to "नमूना"))), null, work()))
        val f = s("Research paper.pdf"); val w = Pdf.use(f) { d -> Pdf.words(d, 0).first { it.text == "Introduction" } }; val o = new("pdf"); Pdf.replaceText(f, 0, w.x, w.y, w.w, w.h, Mark(0, Mark.Kind.TEXT, w.x, w.y, 200f, 30f, text = "Beginning", size = 22f), o); val t = Pdf.use(o) { d -> Pdf.words(d, 0).joinToString(" ") { it.text } }; assertTrue(t.take(80), "Beginning" in t); assertFalse(t.take(80), "Introduction" in t); assertTrue("Repeated readings" in t)
    }
    @Test fun c_pdfMarksAndForms() {
        val f = s("Research paper.pdf"); val marks = listOf(Mark(0, Mark.Kind.HIGHLIGHT, 72f, 110f, 228f, 18f, color = 0xFFFFE14D.toInt(), rects = listOf(listOf(72f, 110f, 228f, 18f))), Mark(0, Mark.Kind.INK, 80f, 400f, 120f, 40f, color = 0xFFE5281E.toInt(), stroke = 3f, points = listOf(80f, 400f, 120f, 440f, 200f, 410f)), Mark(1, Mark.Kind.TEXT, 80f, 500f, 300f, 40f, text = "जाँच की गई Checked", size = 16f), Mark(0, Mark.Kind.RECT, 300f, 400f, 100f, 80f, color = 0xFF1F62D6.toInt()), Mark(0, Mark.Kind.NOTE, 500f, 100f, 20f, 20f, text = "Check this"))
        val o = new("pdf"); Pdf.applyMarks(f, marks, o, work()); Validator.check(o, "pdf"); val a = Pdf.render(f) { Pdf.pageBitmap(it, 0, 72) }; val b = Pdf.render(o) { Pdf.pageBitmap(it, 0, 72) }; var diff = 0; for (x in 0 until a.width step 2) for (y in 0 until a.height step 2) if (!close(a.getPixel(x, y), b.getPixel(x, y), 30)) diff++; assertTrue("marks changed $diff points", diff > 300); var yellow = 0; for (x in 72 until 300) for (y in 111 until 127) if (close(b.getPixel(x, y), 0xFFFFE14D.toInt(), 40)) yellow++; assertTrue("highlight covers $yellow points", yellow > 1500)
        val red = new("pdf"); Pdf.applyMarks(f, listOf(Mark(0, Mark.Kind.REDACT, 60f, 60f, 340f, 40f)), red, work()); assertFalse("Redacted words must be gone", "Introduction" in Pdf.use(red) { d -> Pdf.words(d, 0).joinToString(" ") { it.text } })
        val form = s("Application form.pdf"); assertEquals(setOf("name", "dept", "agree"), Pdf.use(form) { Pdf.fields(it) }.map { it.name }.toSet()); val filled = new("pdf"); Pdf.fill(form, mapOf("name" to "Asha Rao", "dept" to "Electronics", "agree" to "true"), false, filled); Pdf.use(filled) { d -> val m = Pdf.fields(d).associate { it.name to it.value }; assertEquals("Asha Rao", m["name"]); assertEquals("Electronics", m["dept"]); assertNotEquals("Off", m["agree"]) }
        assertEquals(6, Pdf.use(f) { Pdf.outline(it) }.size)
    }
    @Test fun c_pdfSecurity() {
        val l = first(job("pdf.protect", "Research paper.pdf", p = mapOf("open" to "abc", "owner" to "own", "print" to "true"))); assertTrue(Pdf.isLocked(l)); val u = first(Jobs.run(JobSpec("pdf.unlock", "u", listOf(JobInput(l.path, l.name)), mapOf("password" to "own")), out, work())); assertFalse(Pdf.isLocked(u)); assertEquals(6, pages(u))
        try { job("pdf.unlock", "Locked.pdf", p = mapOf("password" to "wrong")); fail("wrong password accepted") } catch (e: NeedsPassword) {} catch (e: EngineException) {}
        assertEquals(6, pages(first(job("pdf.unlock", "Locked.pdf", p = mapOf("password" to "open123"))))); Pdf.use(first(job("clean", "Research paper.pdf"))) { assertTrue(it.documentInformation?.author.isNullOrBlank()) }
    }
    @Test fun c_pdfSizes() {
        val big = first(job("pdf.fromImages", "River evening.jpg", "portrait.jpg", "logo.png")); assertEquals(3, pages(big)); val c = Jobs.run(JobSpec("compress", "c", listOf(JobInput(big.path, big.name)), mapOf("level" to "max")), out, work()); assertTrue("${c.before} to ${c.after}", c.after < c.before * .7); Validator.check(first(c), "pdf")
        val t = Jobs.run(JobSpec("compress", "c", listOf(JobInput(big.path, big.name)), mapOf("level" to "target", "targetKb" to "120")), out, work()); assertTrue("${t.after}", t.after <= 120_000); val g = job("grow", "Research paper.pdf", p = mapOf("targetKb" to "900")); assertTrue("${g.after}", g.after in 890_000..910_000); assertEquals(6, pages(first(g)))
        val br = s("Research paper.pdf").readBytes(); val b = File(src, "Damaged.pdf"); b.writeBytes(br.copyOf(br.size - 400)); val r = Jobs.run(JobSpec("pdf.repair", "r", listOf(JobInput(b.path, b.name))), out, work()); b.delete(); Validator.check(first(r), "pdf")
        assertTrue(job("pdf.images", "Research paper.pdf").files.isNotEmpty()); assertTrue(job("pdf.compare", "Research paper.pdf", "Application form.pdf").files.isNotEmpty())
    }
    @Test fun d_readsText() {
        val t = first(job("ocr", "receipt.png", p = mapOf("langs" to "en"))).readText(); listOf("DEPOT", "775.00", "20458").forEach { assertTrue("$it missing in:\n$t", it in t) }; val p = first(job("pdf.ocr", "Scanned page.pdf", p = mapOf("langs" to "en"))); assertTrue(Pdf.text(p, null, work()), "775" in Pdf.text(p, null, work()))
        val b = android.graphics.Bitmap.createBitmap(900, 260, android.graphics.Bitmap.Config.ARGB_8888); android.graphics.Canvas(b).apply { drawColor(-1); drawText("नमस्ते भारत", 60f, 160f, android.graphics.Paint(1).apply { textSize = 110f }) }; val h = Ocr.read(b, setOf("hi")).joinToString(" ") { it.text }; assertTrue(h, "भारत" in h)
    }

    // ---- Office
    @Test fun e_wordEdits() {
        val d = Docx.open(s("Lab manual.docx")); val before = d.plainText(); assertTrue("glucose sensor" in before || "glucose" in before); assertTrue("हिन्दी" in before); val t = d.blocks.filterIsInstance<TableBlock>().first(); assertEquals(5, t.rows.size); assertEquals(3, t.rows[0].size)
        assertTrue(d.replaceAll("electrode", "probe", true) >= 2); d.setCell(d.blocks.filterIsInstance<TableBlock>().first().rows[1][1], "0.45"); d.setHeaderFooter("footer", "Revised"); d.insertTable(null, 2, 2); d.addRow(d.blocks.filterIsInstance<TableBlock>().first()); val o = new("docx"); d.save(o); Validator.check(o, "docx")
        val r = Docx.open(o); assertTrue("Rinse the probe" in r.plainText()); assertEquals("0.45", r.blocks.filterIsInstance<TableBlock>().first().rows[1][1].text); assertEquals(6, r.blocks.filterIsInstance<TableBlock>().first().rows.size); assertEquals("Revised", r.headerFooter("footer")); assertEquals(1, r.pkg.names.count { it.startsWith("word/media/") }); o.copyTo(File(rep, "word edited.docx"), true)
        inst.runOnMainSync { val seg = r.blocks.filterIsInstance<ParaBlock>().take(6); val sp = DocSpans.build(seg, 3f, 900, -1) { _, _ -> null }; val e = android.widget.EditText(ctx); e.setText(sp, android.widget.TextView.BufferType.SPANNABLE); e.text.insert(5, "XYZ"); r.replace(seg, DocSpans.read(e.text, 3f)) }
        val v = new("docx"); r.save(v); val q = Docx.open(v); assertTrue(q.plainText().take(60), "XYZ" in q.plainText()); assertEquals("bold survives an edit nearby", true, q.blocks.filterIsInstance<ParaBlock>().flatMap { it.para.runs }.any { "glucose" in it.text && it.style.bold })
    }
    @Test fun e_stylesStayPut() = inst.runOnMainSync { val d = Docx.open(s("Lab manual.docx")); val seg = d.blocks.filterIsInstance<ParaBlock>(); val back = DocSpans.read(DocSpans.build(seg, 3f, 900, -1) { _, _ -> null }, 3f); assertEquals(seg.size, back.size); seg.forEachIndexed { i, b -> val q = back[i].second; assertEquals("list of ${b.para.text}", b.para.list, q.list); assertEquals("alignment of ${b.para.text}", b.para.align.let { if (it == Align.JUSTIFY) Align.START else it }, q.align); assertEquals("bold in ${b.para.text}", b.para.runs.filter { it.style.bold }.joinToString("") { it.text }, q.runs.filter { it.style.bold }.joinToString("") { it.text }); assertEquals("colour in ${b.para.text}", b.para.runs.filter { it.style.color != null }.joinToString("") { it.text }, q.runs.filter { it.style.color != null }.joinToString("") { it.text }) } }
    @Test fun e_wordToPdf() { val o = File(rep, "word.pdf"); DocSpans.toPdf(Docx.open(s("Lab manual.docx")), o, work()); val t = Pdf.text(o, null, work()); listOf("Aim", "Potentiostat", "Saturating").forEach { assertTrue("$it missing", it in t) }; assertTrue(pages(o) in 1..4) }
    @Test fun f_sheetEdits() { Sheets.open(s("Marks.xlsx"), "xlsx").use { b -> assertEquals(listOf("Marks", "Fees"), b.names); assertEquals(1, b.merged(0).size); assertEquals(2 to 2, b.frozen(0)); b.set(0, 2, 2, "20"); b.set(0, 2, 3, "20"); b.set(0, 2, 4, "10"); assertEquals("50", b.display(0, 2, 5)); assertEquals("A", b.display(0, 2, 6)); assertTrue(b.display(1, 1, 1), "₹" in b.display(1, 1, 1)); b.set(0, 14, 0, "=IFERROR(VLOOKUP(10203,A3:F12,2,FALSE),\"none\")"); assertEquals("Kabir Singh", b.display(0, 14, 0)); b.style(0, 2, 1, 4, 1, bold = true, fill = 0xFFFFF2B8.toInt()); b.insertRow(1, 1); b.sort(1, 1, false, true)
        val o = new("xlsx"); b.save(o); Sheets.open(o, "xlsx").use { r -> assertEquals("50", r.display(0, 2, 5)); assertTrue(r.look(0, 3, 1).bold); assertEquals("=SUM(C3:E3)", r.input(0, 2, 5)) }; o.copyTo(File(rep, "sheet edited.xlsx"), true) }
        Sheets.open(s("people.csv"), "csv").use { assertEquals("Singh, Kabir", it.display(0, 1, 0)); assertEquals("पुणे", it.display(0, 1, 1)) }; refuses("") { val b = File(out, "cut.xlsx"); b.writeBytes(s("Marks.xlsx").readBytes().copyOf(3000)); Sheets.open(b, "xlsx").close() }; Sheets.open(s("Marks.xls"), "xls").use { b -> assertEquals("Kabir Singh", b.display(0, 4, 1)); assertEquals(0xFF10794A.toInt(), b.look(0, 1, 0).fill); b.style(0, 2, 1, 2, 1, bold = true, color = 0xFFFF0000.toInt()); b.set(0, 2, 2, "19"); val o = new("xls"); b.save(o); Sheets.open(o, "xls").use { assertEquals("19", it.display(0, 2, 2)); assertTrue(it.look(0, 2, 1).bold) } } }
    @Test fun f_sheetToPdf() { val o = File(rep, "sheet.pdf"); Sheets.open(s("Marks.xlsx"), "xlsx").use { DocSpans.sheetToPdf(it, o, work()) }; assertTrue("Kabir Singh" in Pdf.text(o, null, work())) }
    @Test fun g_slideEdits() { val p = Pptx.open(s("Seminar.pptx")); assertEquals(3, p.slides.size); assertTrue("monsoon" in p.notes(p.slides[1])); val a = p.shapes(p.slides[0]).first { "River" in p.text(it) }; p.setText(a, "Clean rivers"); p.styleText(a, size = 60f, color = 0xFF1F62D6.toInt()); p.setBounds(a, 60f, 80f, 700f, 120f); p.addShape(p.slides[0], "ellipse", "New", 100f, 300f, 200f, 120f, 0xFFE07B1F.toInt()); p.addSlide(2, null); p.moveSlide(3, 0); p.setTransition(p.slides[1], "fade"); val o = new("pptx"); p.save(o); Validator.check(o, "pptx")
        val r = Pptx.open(o); assertEquals(4, r.slides.size); assertTrue("Clean rivers" in r.plainText()); assertEquals("fade", r.transition(r.slides[1])); r.slides.indices.forEach { i -> val b = r.render(i, 960); File(rep, "slide$i.png").outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 90, it) } }; o.copyTo(File(rep, "slides edited.pptx"), true); DocSpans.slidesToPdf(r, File(rep, "slides.pdf"), work()) }

    // ---- Pictures
    @Test fun h_pictures() { val f = s("River evening.jpg"); val ex = Images.exif(f); assertTrue("$ex", ex.any { "SM-S721B" in it.second }); assertEquals(1600 to 1200, Images.size(f, "jpg"))
        val c = job("compress", "River evening.jpg", p = mapOf("level" to "target", "targetKb" to "60")); assertTrue("${c.after}", c.after <= 60_000); val g = job("grow", "River evening.jpg", p = mapOf("targetKb" to "900")); assertTrue("${g.after}", g.after >= 850_000); val cl = first(job("clean", "River evening.jpg")); assertTrue("${Images.exif(cl)}", Images.exif(cl).none { "SM-S721B" in it.second || "18" == it.second }); assertTrue(java.util.Arrays.equals(px(f), px(cl)))
        val b = Images.decode(f, "jpg", 1000); listOf(Images.tones(b, -60, 60), Images.sharpen(b, 60), Images.blur(b, 8f), Images.perspective(b, floatArrayOf(100f, 80f, 900f, 40f, 950f, 700f, 60f, 650f))).forEachIndexed { i, x -> assertTrue(x.width > 100); File(rep, "pic$i.jpg").outputStream().use { o -> x.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, o) } }
        val m = job("image.batch", "River evening.jpg", "holiday.webp", p = mapOf("maxSide" to "640", "angle" to "90", "watermark" to "Sample", "to" to "png")); assertEquals(2, m.files.size); assertEquals(480 to 640, Images.size(first(m), "png")) }
    private fun px(f: File): IntArray { val b = Images.decode(f, "jpg", 0); return IntArray(b.width).also { b.getPixels(it, 0, b.width, 0, b.height / 2, b.width, 1) } }

    // ---- Sound and video
    /** Records which H.264 routes this device offers. Information, not a pass or fail. */
    @Test fun i_encoderReport() { val log = StringBuilder(); fun ff(vararg a: String): String { val x = com.antonkarpenko.ffmpegkit.FFmpegKit.executeWithArguments(a); return "rc ${x.returnCode}\n" + x.allLogsAsString }
        log.append(ff("-hide_banner", "-encoders").lines().filter { "264" in it || "hevc" in it || "265" in it || "mediacodec" in it || "vp8" in it }.joinToString("\n")).append("\n")
        android.media.MediaCodecList(0).codecInfos.filter { it.isEncoder }.forEach { c -> log.append("${c.name}: ${c.supportedTypes.joinToString()}\n") }
        for (e in listOf("h264_mediacodec", "libopenh264", "hevc_mediacodec")) { val o = new("mp4"); log.append("==== $e\n" + ff("-y", "-loglevel", "debug", "-i", s("clip.mp4").path, "-t", "1", "-an", "-vf", "scale=640:360", "-c:v", e, "-b:v", "1500k", "-pix_fmt", if (e == "libopenh264") "yuv420p" else "nv12", o.path).takeLast(5000) + "\nbytes ${o.length()}\n") }
        File(rep, "encoders.txt").writeText(log.toString()) }
    @Test fun i_audio() { val a = first(job("audio.edit", "song.mp3", p = mapOf("start" to "2", "end" to "8", "speed" to "1.5", "fadeIn" to "0.5", "fadeOut" to "1", "volume" to "1.2", "denoise" to "true", "to" to "m4a"))); assertEquals(4.0, Ffmpeg.probe(a)!!.seconds, .35); val m = first(job("audio.merge", "song.mp3", "song.wav", "song.ogg", p = mapOf("to" to "mp3"))); assertEquals(36.0, Ffmpeg.probe(m)!!.seconds, .6); val t = first(job("audio.tags", "song.mp3", p = mapOf("title" to "नई धुन", "artist" to "Ravi"))); assertEquals("नई धुन", Ffmpeg.probe(t)!!.tags["title"]); assertTrue(Media.waveform(s("song.mp3"), 100, work()).let { it.size == 100 && it.max() > .5f }) }
    @Test fun i_video() { val png = File(out, "title.png"); android.graphics.Bitmap.createBitmap(600, 120, android.graphics.Bitmap.Config.ARGB_8888).also { b -> android.graphics.Canvas(b).drawText("Title", 60f, 90f, android.graphics.Paint(1).apply { textSize = 90f; color = -1 }) }.let { b -> png.outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) } }
        val p = Media.Project(listOf(Media.Clip(s("clip.mp4").path, 1.0, 4.0, speed = 2f, filter = "warm"), Media.Clip(s("old.avi").path, 0.0, 2.0, rotate = 90, reverse = true, volume = .5f), Media.Clip(s("River evening.jpg").path, 0.0, 2.0, still = true)), listOf(Media.Overlay(png.path, .5, 3.0, y = .8f, animate = "rise")), listOf(Media.Music(s("song.mp3").path, 1.0, volume = .5f)), "fade", .5, 640, 360, 25)
        val r = first(Jobs.run(JobSpec("video.render", "v", listOf(JobInput(s("clip.mp4").path, "clip.mp4")), mapOf("project" to Jobs.json.encodeToString(Media.Project.serializer(), p), "quality" to "medium"), "Movie"), out, work())); val i = Ffmpeg.probe(r)!!; assertEquals(640 to 360, i.width to i.height); assertTrue("${i.seconds}", i.seconds in 4.2..5.8); assertTrue(i.hasAudio); r.copyTo(File(rep, "movie.mp4"), true); assertEquals(5, Media.frames(r, 5, 120, File(rep, "frames"), work()).size)
        val plain = Media.Project(listOf(Media.Clip(s("clip.mp4").path, 1.0, 3.0))); val q = first(Jobs.run(JobSpec("video.render", "v", listOf(JobInput(s("clip.mp4").path, "clip.mp4")), mapOf("project" to Jobs.json.encodeToString(Media.Project.serializer(), plain)), "Cut"), out, work())); assertEquals(2.0, Ffmpeg.probe(q)!!.seconds, .3)
        val c = job("compress", "film.mkv", p = mapOf("level" to "target", "targetKb" to "150")); assertTrue("${c.after}", c.after <= 155_000) }

    // ---- Archives, data
    @Test fun j_archives() { for (k in listOf("zip", "7z", "tar", "tar.gz", "tar.xz", "tar.zst")) { val o = first(job("archive.create", "Notes.md", "Marks.xlsx", p = mapOf("kind" to k))); val d = Detector.detect(o).format.id; val r = Jobs.run(JobSpec("archive.extract", "x", listOf(JobInput(o.path, o.name))), out, work()); val n = File(r.files[0]).let { f -> f.walk().filter { it.isFile }.toList() + r.files.map(::File).filter { it.isFile } }.first { it.name == "Notes.md" }; assertEquals("$k ($d)", s("Notes.md").readText(), n.readText()) }
        val z = first(job("archive.create", "Notes.md", p = mapOf("kind" to "zip", "password" to "s3cret"))); assertTrue(Archives.list(z, "zip").all { it.encrypted }); try { Jobs.run(JobSpec("archive.extract", "x", listOf(JobInput(z.path, z.name))), out, work()); fail("opened without a password") } catch (e: NeedsPassword) {}; assertTrue(Jobs.run(JobSpec("archive.extract", "x", listOf(JobInput(z.path, z.name)), mapOf("password" to "s3cret")), out, work()).files.isNotEmpty())
        val evil = File(src, "evil.zip"); java.util.zip.ZipOutputStream(evil.outputStream()).use { it.putNextEntry(java.util.zip.ZipEntry("../../escape.txt")); it.write(1); it.closeEntry(); it.putNextEntry(java.util.zip.ZipEntry("ok.txt")); it.write(1) }; runCatching { Jobs.run(JobSpec("archive.extract", "x", listOf(JobInput(evil.path, evil.name))), out, work()) }; evil.delete(); assertFalse(File(out.parentFile, "escape.txt").exists() || File(home.parentFile, "escape.txt").exists()) }
    @Test fun k_data() { val p = Data.check("json", s("broken.json").readText()); assertNotNull(p); assertTrue("${p!!.line}", p.line in 3..4); assertNull(Data.check("yaml", s("config.yaml").readText())); assertTrue("<ol><li>Read chapter 3" in Markdown.toHtml(s("Notes.md").readText())); assertTrue("<table>" in Markdown.toHtml(s("Notes.md").readText())); assertEquals(2, Readers.epub(s("Book.epub")).chapters.size.coerceAtMost(2)) }
}
