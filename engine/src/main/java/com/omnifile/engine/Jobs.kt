package com.omnifile.engine

import android.graphics.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

@Serializable data class JobInput(val path: String, val name: String)
/** One piece of work, small enough to store, so it survives the app being closed. */
@Serializable data class JobSpec(val op: String, val title: String, val inputs: List<JobInput>, val params: Map<String, String> = emptyMap(), val outName: String = "")
@Serializable data class JobOutcome(val files: List<String>, val note: String, val before: Long, val after: Long, val failed: List<String> = emptyList())

object Jobs {
    val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }

    fun run(s: JobSpec, out: File, work: Work): JobOutcome {
        out.mkdirs(); work.cacheDir.mkdirs()
        try {
            val files = s.inputs.map { File(it.path) }; files.forEach { if (!it.exists()) fail("${it.name} is no longer there.") }
            val need = files.sumOf { it.length() }; if (out.usableSpace < need / 2 + 20_000_000) fail("There isn't enough free space. OmniFile needs about ${formatSize(need / 2 + 20_000_000)}.")
            val failed = ArrayList<String>(); val r = op(s, out, work, failed)
            if (r.files.isEmpty()) fail(failed.firstOrNull() ?: "Nothing was produced.")
            return JobOutcome(r.files.map { it.path }, r.note, need, r.files.sumOf { it.length() }, failed)
        } finally { work.cacheDir.deleteRecursively() }
    }

    /** Runs one step per input. A file that fails is reported by name; the others still finish. */
    private fun each(s: JobSpec, work: Work, failed: MutableList<String>, f: (File, JobInput, Work) -> Result): Result {
        val out = ArrayList<File>(); val notes = LinkedHashSet<String>(); val n = s.inputs.size
        s.inputs.forEachIndexed { i, inp -> val w = work.slice(i / n.toFloat(), (i + 1f) / n, if (n > 1) "${i + 1} of $n: ${inp.name}" else "")
            try { val r = f(File(inp.path), inp, w); r.files.forEach { v -> Formats.byExtension(v.name)?.let { Validator.check(v, it.id) } }; out.addAll(r.files); if (r.note.isNotBlank()) notes.add(r.note) }
            catch (e: kotlinx.coroutines.CancellationException) { out.forEach { it.delete() }; throw e }
            catch (e: NeedsPassword) { if (n == 1) throw e; failed.add("${inp.name}: ${e.message}") } catch (e: EngineException) { if (n == 1) throw e; failed.add("${inp.name}: ${e.message}") }
            catch (e: OutOfMemoryError) { val m = "${inp.name} is too large for this phone's memory."; if (n == 1) fail(m); failed.add(m) } }
        return Result(out, if (n == 1 || notes.size == 1) notes.joinToString(" ") else "")
    }

    private fun op(s: JobSpec, dir: File, work: Work, failed: MutableList<String>): Result {
        val p = s.params; fun str(k: String, d: String = "") = p[k] ?: d; fun int(k: String, d: Int) = p[k]?.toIntOrNull() ?: d; fun flag(k: String) = p[k] == "true"; fun num(k: String, d: Double) = p[k]?.toDoubleOrNull() ?: d
        val f0 = File(s.inputs[0].path); val n0 = Names.base(s.inputs[0].name); fun fmt(f: File, n: String) = Detector.detect(f, n).format.id
        fun one(suffix: String, ext: String = "pdf", b: (File) -> String): Result { val o = Names.free(dir, s.outName.ifBlank { "$n0$suffix" }, ext); val note = b(o); return Result(listOf(o), note) }
        fun pdfEach(suffix: String, b: (File, File, Work) -> Unit) = each(s, work, failed) { f, i, w -> val o = Names.free(dir, Names.base(i.name) + suffix, "pdf"); b(f, o, w); Result(listOf(o)) }
        val pw = p["password"]?.ifBlank { null }
        return when (s.op) {
            "convert" -> each(s, work, failed) { f, i, w -> Engines.graph.run(f, i.name, fmt(f, i.name), str("to"), ConvertOptions(int("quality", 90), int("dpi", 150), int("maxSide", 0), int("audioKbps", 192), str("video", "high"), pw), dir, w) }
            "compress" -> each(s, work, failed) { f, i, w -> compress(f, i.name, fmt(f, i.name), str("level", "balanced"), num("targetKb", 0.0).toLong() * 1000, p, dir, w) }
            "grow" -> each(s, work, failed) { f, i, w -> grow(f, i.name, fmt(f, i.name), num("targetKb", 0.0).toLong() * 1000, dir, w) }
            "pdf.merge" -> one(" merged") { o -> Pdf.merge(s.inputs.map { File(it.path) }, o, work).note }
            "pdf.split" -> Pdf.split(f0, int("every", 1), str("ranges"), dir, n0, work)
            "pdf.arrange" -> one(str("suffix", " edited")) { o -> val rot = str("rotate").split(',').mapNotNull { x -> x.split(':').takeIf { it.size == 2 }?.let { it[0].toInt() to it[1].toInt() } }.toMap(); Pdf.arrange(f0, if (p["order"] != null) str("order").split(',').map { it.toInt() } else Pdf.use(f0) { Pdf.parseRange(str("pages"), it.numberOfPages) }, o, rot); "" }
            "pdf.rotate" -> pdfEach(" rotated") { f, o, _ -> val n = Pdf.use(f) { it.numberOfPages }; Pdf.arrange(f, (0 until n).toList(), o, (0 until n).associateWith { int("angle", 90) }) }
            "pdf.watermark" -> pdfEach(" watermarked") { f, o, w -> if (str("text").isBlank()) fail("Type the watermark text first."); Pdf.watermark(f, str("text"), int("opacity", 20), num("angle", -45.0).toFloat(), num("size", 72.0).toFloat(), int("color", 0xFF808080.toInt()), o, w) }
            "pdf.numbers" -> pdfEach(" numbered") { f, o, w -> Pdf.headerFooter(f, str("header"), str("footer", "{n} / {total}"), flag("skipFirst"), o, w) }
            "pdf.crop" -> pdfEach(" cropped") { f, o, _ -> val m = num("margin", 5.0).toFloat() / 100; Pdf.crop(f, m, m, m, m, emptyList(), o) }
            "pdf.protect" -> pdfEach(" protected") { f, o, _ -> Pdf.protect(f, str("open"), str("owner"), flag("print"), flag("copy"), flag("edit"), o) }
            "pdf.unlock" -> pdfEach(" unlocked") { f, o, _ -> Pdf.unlock(f, pw ?: "", o) }
            "pdf.clean" -> pdfEach(" clean") { f, o, _ -> Pdf.stripMetadata(f, o) }
            "pdf.repair" -> each(s, work, failed) { f, i, w -> Pdf.repair(f, Names.free(dir, Names.base(i.name) + " repaired", "pdf"), w) }
            "pdf.images" -> each(s, work, failed) { f, i, w -> Pdf.images(f, dir, Names.base(i.name), w) }
            "pdf.compare" -> { if (s.inputs.size != 2) fail("Choose exactly two PDFs to compare."); val o = Names.free(dir, "$n0 comparison", "pdf"); val r = Pdf.compare(f0, File(s.inputs[1].path), o, work); if (r.isEmpty()) fail("These two PDFs look the same on every page.") else Result(listOf(o), r) }
            "pdf.fromImages" -> one("") { o -> Pdf.fromImages(s.inputs.map { File(it.path) to fmt(File(it.path), it.name) }, str("size", "fit"), o, work).note }
            "pdf.ocr" -> each(s, work, failed) { f, i, w -> val o = Names.free(dir, Names.base(i.name) + " searchable", "pdf"); Result(listOf(o), Pdf.searchable(f, str("langs", "en").split(',').toSet(), o, w)) }
            "ocr" -> { val langs = str("langs", "en").split(',').toSet(); val to = str("to", "txt"); val ps = ArrayList<String>(); s.inputs.forEachIndexed { i, inp -> val f = File(inp.path); val fm = fmt(f, inp.name); val w = work.slice(i / s.inputs.size.toFloat(), (i + 1f) / s.inputs.size)
                if (fm == "pdf") Pdf.render(f) { r -> for (k in 0 until r.pageCount) { w.progress(k / r.pageCount.toFloat(), "Reading page ${k + 1}"); val b = Pdf.pageBitmap(r, k, 220); ps.addAll(Ocr.paragraphs(Ocr.read(b, langs))); b.recycle() } } else { w.progress(.1f, "Reading ${inp.name}"); ps.addAll(Ocr.paragraphs(Ocr.read(Images.decode(f, fm, 3000, w), langs))) } }
                if (ps.isEmpty()) fail("No text was found."); one(" text", to) { o -> if (to == "docx") Docx.build(Readers.plain(ps.joinToString("\n") { it.replace('\n', ' ') })).save(o) else o.writeText(ps.joinToString("\n\n") + "\n"); "" } }
            "archive.create" -> { val k = str("kind", "zip"); one("", k) { o -> Archives.create(s.inputs.map { File(it.path) }, o, k, int("level", 6), pw, work); "" } }
            "archive.extract" -> { val fm = fmt(f0, s.inputs[0].name); val sub = Names.free(dir, n0, ""); sub.mkdirs(); try { val only = p["only"]?.split('\n')?.toSet(); Result(Archives.extract(f0, fm, sub, pw, only, work)) } catch (e: Throwable) { sub.deleteRecursively(); throw e } }
            "audio.edit" -> { val to = str("to", "m4a"); val a = num("start", 0.0); val z = num("end", 0.0); val len = (if (z > 0) z else Ffmpeg.probe(f0)?.seconds ?: 0.0) - a; val sp = num("speed", 1.0).coerceIn(.5, 2.0); val fl = ArrayList<String>(); if (sp != 1.0) fl.add("atempo=$sp"); val ln = len / sp
                num("volume", 1.0).takeIf { it != 1.0 }?.let { fl.add("volume=$it") }; if (flag("denoise")) fl.add("afftdn=nf=-25"); if (flag("normalize")) fl.add("loudnorm=I=-16:TP=-1.5:LRA=11"); num("fadeIn", 0.0).takeIf { it > 0 }?.let { fl.add("afade=t=in:d=$it") }; num("fadeOut", 0.0).takeIf { it > 0 }?.let { fl.add("afade=t=out:st=${(ln - it).coerceAtLeast(0.0)}:d=$it") }
                one(" edited", to) { o -> Media.toAudio(f0, o, int("kbps", 192), 0, 0, work, fl.joinToString(",").ifBlank { null }, a, z); "" } }
            "audio.merge" -> { if (s.inputs.size < 2) fail("Choose at least two sounds to join."); one(" joined", str("to", "m4a")) { o -> Media.mergeAudio(s.inputs.map { File(it.path) }, o, int("kbps", 192), work); "" } }
            "audio.tags" -> one("", f0.extension.ifBlank { "mp3" }) { o -> Media.setTags(f0, o, listOf("title", "artist", "album", "date", "genre").mapNotNull { k -> p[k]?.let { k to it } }.toMap(), work); "" }
            "video.render" -> { val pr = json.decodeFromString<Media.Project>(str("project")); one("", str("to", "mp4")) { o -> Media.render(pr, o, str("quality", "high"), int("kbps", 0), work) } }
            "image.batch" -> each(s, work, failed) { f, i, w -> val fm = fmt(f, i.name); val to = str("to").ifBlank { if (fm in setOf("jpg", "png", "webp")) fm else "jpg" }; var b = Images.decode(f, fm, int("maxSide", 0), w); val a = int("angle", 0); if (a != 0 || flag("flip")) b = Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { postRotate(a.toFloat()); if (flag("flip")) postScale(-1f, 1f) }, true)
                if (flag("mono") || str("watermark").isNotBlank()) { b = b.copy(Bitmap.Config.ARGB_8888, true).also { o -> val c = Canvas(o); if (flag("mono")) { c.drawColor(0, PorterDuff.Mode.CLEAR); c.drawBitmap(b, 0f, 0f, Paint().apply { colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) }) }) }; str("watermark").takeIf { it.isNotBlank() }?.let { t -> val pt = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xCCFFFFFF.toInt(); textSize = minOf(o.width, o.height) / 18f; setShadowLayer(4f, 0f, 1f, 0x99000000.toInt()); textAlign = Paint.Align.RIGHT; typeface = Typeface.DEFAULT_BOLD }; c.drawText(t, o.width - pt.textSize, o.height - pt.textSize, pt) } } }
                val o = Names.free(dir, Names.base(i.name) + " edited", to); Images.encode(b, to, int("quality", 92), o, w); if (to in Images.EXIF_OUT && !flag("strip")) Images.copyExif(f, o); Result(listOf(o)) }
            "clean" -> each(s, work, failed) { f, i, w -> val fm = fmt(f, i.name); val ext = f.extension.ifBlank { fm }; val o = Names.free(dir, Names.base(i.name) + " clean", ext); when (Formats[fm].family) { Family.PDF -> Pdf.stripMetadata(f, o); Family.VIDEO, Family.AUDIO -> Media.stripTags(f, o, w); Family.IMAGE -> if (fm in Images.EXIF_OUT) { f.copyTo(o, true); val e = androidx.exifinterface.media.ExifInterface(o); val rot = e.getAttribute(androidx.exifinterface.media.ExifInterface.TAG_ORIENTATION); stripExif(f, o, fm, rot) } else fail("Convert this ${Formats[fm].label} to JPG or PNG first; its details are left out then."); Family.DOC, Family.SHEET, Family.SLIDE -> officeClean(f, o); else -> fail("${Formats[fm].label} files don't carry personal details OmniFile can remove.") }; Result(listOf(o), "Author, dates, device and location details were removed.") }
            else -> fail("Unknown operation ${s.op}")
        }
    }

    /** Rewrites a picture without its metadata blocks and without touching the pixels. */
    private fun stripExif(f: File, o: File, fmt: String, rot: String?) {
        val b = f.readBytes(); val r = java.io.ByteArrayOutputStream(b.size)
        when (fmt) {
            "jpg" -> { r.write(b, 0, 2); var i = 2; while (i + 4 <= b.size) { if (b[i] != 0xFF.toByte()) { r.write(b, i, b.size - i); break }; val m = b[i + 1].toInt() and 255; if (m == 0xDA) { r.write(b, i, b.size - i); break }; val l = ((b[i + 2].toInt() and 255) shl 8) or (b[i + 3].toInt() and 255); if (!(m == 0xE1 || m == 0xED || m == 0xFE)) r.write(b, i, l + 2); i += l + 2 } }
            "png" -> { r.write(b, 0, 8); var i = 8; while (i + 12 <= b.size) { val l = java.nio.ByteBuffer.wrap(b, i, 4).int; val t = String(b, i + 4, 4, Charsets.US_ASCII); if (t !in setOf("tEXt", "zTXt", "iTXt", "eXIf", "tIME")) r.write(b, i, l + 12); i += l + 12 } }
            else -> { r.write(b, 0, 12); var i = 12; while (i + 8 <= b.size) { val l = java.nio.ByteBuffer.wrap(b, i + 4, 4).order(java.nio.ByteOrder.LITTLE_ENDIAN).int; val n = 8 + l + (l and 1); val t = String(b, i, 4, Charsets.US_ASCII); if (t == "VP8X") { val c = b.copyOfRange(i, i + n); c[8] = (c[8].toInt() and 0xF3).toByte(); r.write(c) } else if (t != "EXIF" && t != "XMP ") r.write(b, i, minOf(n, b.size - i)); i += n } }
        }
        var a = r.toByteArray(); if (fmt == "webp") { java.nio.ByteBuffer.wrap(a).order(java.nio.ByteOrder.LITTLE_ENDIAN).putInt(4, a.size - 8) }
        o.writeBytes(a); if (rot != null && rot != "0" && rot != "1") Images.editExif(o, mapOf(androidx.exifinterface.media.ExifInterface.TAG_ORIENTATION to rot))
    }
    private fun officeClean(f: File, o: File) { val p = OpcPackage.open(f); if (!p.has("docProps/core.xml") && !p.has("docProps/app.xml")) fail("This file has no personal details to remove."); p.dom("[Content_Types].xml"); if (p.has("docProps/core.xml")) p.dom("docProps/core.xml").documentElement.elements().forEach { it.detach() }; if (p.has("docProps/app.xml")) p.dom("docProps/app.xml").documentElement.elements().filter { it.localName in setOf("Company", "Manager", "TotalTime", "Template") }.forEach { it.detach() }; p.save(o) }

    private fun compress(f: File, name: String, fmt: String, level: String, target: Long, p: Map<String, String>, dir: File, w: Work): Result {
        val base = Names.base(name) + " small"; val L = level; val fam = Formats[fmt].family
        fun done(o: File, how: String): Result { if (o.length() >= f.length()) { o.delete(); fail("This file is already about as small as it gets at this setting. Nothing was changed.") }; return Result(listOf(o), how) }
        return when {
            fam == Family.PDF -> { val o = Names.free(dir, base, "pdf"); done(o, if (L == "target") Pdf.compressTo(f, target, o, w) else { val (d, q) = when (L) { "max" -> 96 to 45; "high" -> 200 to 85; "custom" -> (p["dpi"]?.toIntOrNull() ?: 150) to (p["quality"]?.toIntOrNull() ?: 70); else -> 150 to 68 }; Pdf.compress(f, d, q, o, w) }) }
            fam == Family.IMAGE -> { val to = p["to"]?.ifBlank { null } ?: if (fmt == "webp") "webp" else if (fmt == "png" && Images.hasAlpha(Images.decode(f, fmt, 256, w))) "webp" else "jpg"; val o = Names.free(dir, base, to); val q = when (L) { "max" -> 45; "high" -> 88; "custom" -> p["quality"]?.toIntOrNull() ?: 75; else -> 72 }; val side = p["maxSide"]?.toIntOrNull() ?: when (L) { "max" -> 1600; "balanced" -> 3000; else -> 0 }; done(o, Images.compress(f, fmt, q, if (L == "target") 0 else side, if (L == "target") target else 0, p["strip"] == "true", o, w) + if (fmt == "png" && to != "png") ". Saved as ${to.uppercase()} because PNG can't lose size this way" else "") }
            fam == Family.VIDEO -> { val o = Names.free(dir, base, "mp4"); done(o, if (L == "target") Media.fitVideo(f, o, target, w) else Media.convertVideo(f, o, when (L) { "max" -> "low"; "high" -> "high"; else -> "medium" }, p["maxSide"]?.toIntOrNull() ?: if (L == "max") 854 else if (L == "balanced") 1280 else 0, p["fps"]?.toIntOrNull() ?: 0, p["kbps"]?.toIntOrNull() ?: 0, w)) }
            fam == Family.AUDIO -> { val i = Ffmpeg.probe(f) ?: fail("This sound can't be read."); val kb = when (L) { "max" -> 64; "high" -> 160; "custom" -> p["audioKbps"]?.toIntOrNull() ?: 128; "target" -> (target * 8 / 1000 / i.seconds.coerceAtLeast(1.0) * .95).toInt().also { if (it < 16) fail("This sound is too long to fit in ${formatSize(target)}.") }.coerceAtMost(256); else -> 112 }; val o = Names.free(dir, base, if (kb < 48) "opus" else "m4a"); Media.toAudio(f, o, kb, p["sampleRate"]?.toIntOrNull() ?: 0, if (kb < 72) 1 else 0, w); if (L == "target" && o.length() > target * 1.03) { o.delete(); fail("The encoder couldn't get under ${formatSize(target)}.") }; done(o, "$kb kbps ${o.extension.uppercase()}") }
            fmt in setOf("docx", "docm", "dotx", "xlsx", "xlsm", "pptx", "pptm") -> { val k = OpcPackage.open(f); var n = 0; val side = when (L) { "max" -> 1000; "high" -> 2400; else -> 1600 }; val q = when (L) { "max" -> 50; "high" -> 85; else -> 70 }; val ms = k.names.filter { "/media/" in it && it.substringAfterLast('.').lowercase() in setOf("jpg", "jpeg", "png") }
                ms.forEachIndexed { i, m -> w.progress(i / ms.size.toFloat(), "Picture ${i + 1} of ${ms.size}"); val raw = k.raw(m)!!; if (raw.size < 20_000) return@forEachIndexed; val b = Images.decodeBytes(raw, side) ?: return@forEachIndexed; val png = m.endsWith("png", true); val o = java.io.ByteArrayOutputStream(); (if (png) b else Images.flatten(b)).compress(if (png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, q, o); if (o.size() < raw.size * .95) { k.put(m, o.toByteArray()); n++ } }
                val o = Names.free(dir, base, Formats[fmt].ext[0]); k.save(o); if (L == "target" && o.length() > target) { val z = o.length(); o.delete(); fail("The smallest this file gets is about ${formatSize(z)}.") }; done(o, "$n picture${if (n == 1) "" else "s"} resampled. Text and formatting are untouched") }
            fam == Family.ARCHIVE -> { val d = w.tempDir(); Archives.extract(f, fmt, d, null, null, w.slice(0f, .5f)); val o = Names.free(dir, base, "7z"); Archives.create(d.listFiles()!!.toList(), o, "7z", 7, null, w.slice(.5f, 1f)); d.deleteRecursively(); done(o, "Repacked as 7Z with LZMA2") }
            fmt in Data.minifiable -> { val t = TextFiles.read(f); val o = Names.free(dir, base, f.extension.ifBlank { fmt }); try { TextFiles.write(o, Data.minify(fmt, t.text), t) } catch (e: Data.Problem) { fail("Line ${e.line}: ${e.message}") }; done(o, "Spaces and line breaks removed") }
            else -> { val o = Names.free(dir, name, "gz"); w.progress(null, "Packing"); Archives.compressor(o.outputStream(), "gz", 9).use { g -> f.inputStream().use { it.copyTo(g) } }; done(o, "Packed with GZIP. Unpack it to use it again") }
        }
    }
    private fun grow(f: File, name: String, fmt: String, target: Long, dir: File, w: Work): Result {
        if (target <= f.length()) fail("Choose a size larger than ${formatSize(f.length())}."); if (target > 500_000_000) fail("OmniFile enlarges files up to 500 MB."); val base = Names.base(name) + " large"; val fam = Formats[fmt].family
        return when (fam) {
            Family.IMAGE -> { val to = if (fmt == "png") "png" else "jpg"; val o = Names.free(dir, base, to); try { Result(listOf(o), Images.enlarge(f, fmt, target, o, w)) } catch (e: EngineException) { o.delete(); throw e } }
            Family.AUDIO -> { val i = Ffmpeg.probe(f) ?: fail("This sound can't be read."); val wav = (i.seconds * 176_400).toLong(); val o: File; val how: String; if (target >= wav * .8) { o = Names.free(dir, base, "wav"); Media.toAudio(f, o, 0, 0, 0, w); how = "Saved as uncompressed WAV" } else { val kb = (target * 8 / 1000 / i.seconds).toInt().coerceIn(32, 320); o = Names.free(dir, base, "mp3"); Media.toAudio(f, o, kb, 0, 0, w); how = "Saved as MP3 at $kb kbps" }; Result(listOf(o), "$how. This doesn't add detail" + if (Math.abs(o.length() - target) > target * .1) ". The size this sound can really reach is ${formatSize(o.length())}" else "") }
            Family.VIDEO -> { val i = Ffmpeg.probe(f) ?: fail("This video can't be read."); val kb = (target * 8 / 1000 / i.seconds.coerceAtLeast(1.0) - 160).toInt().coerceIn(200, 60000); val o = Names.free(dir, base, "mp4"); Media.convertVideo(f, o, "high", 0, 0, kb, w); Result(listOf(o), "Encoded at about $kb kbps. This doesn't add detail" + if (o.length() < target * .85) ". The encoder didn't need more than ${formatSize(o.length())}" else "") }
            Family.PDF -> { val o = Names.free(dir, base, "pdf"); f.copyTo(o); java.io.RandomAccessFile(o, "rw").use { r -> r.seek(r.length()); val pad = target - r.length(); var left = pad - 40; val line = ("%" + " ".repeat(998) + "\n").toByteArray(); val tail = tailOf(f); left -= tail.size; r.write('\n'.code); while (left >= line.size) { w.check(); r.write(line); left -= line.size }; r.write(tail) }; Result(listOf(o), "Added ${formatSize(o.length() - f.length())} of PDF comment lines, which readers skip. Pages are unchanged") }
            else -> fail("${Formats[fmt].label} files have no safe way to grow. Adding junk data could stop them from opening.")
        }
    }
    /** The closing "startxref … %%EOF" lines, repeated after padding so readers still find the index. */
    private fun tailOf(f: File): ByteArray { val n = minOf(2048L, f.length()).toInt(); val b = ByteArray(n); java.io.RandomAccessFile(f, "r").use { it.seek(f.length() - n); it.readFully(b) }; val s = String(b, Charsets.ISO_8859_1); val i = s.lastIndexOf("startxref"); if (i < 0) fail("This PDF needs repair before it can be changed."); return s.substring(i).toByteArray(Charsets.ISO_8859_1) }
}

object Inspector {
    /** Facts about a file, for the information panel. */
    fun facts(f: File, name: String, c: android.content.Context): List<Pair<String, String>> { val d = Detector.detect(f, name); val o = ArrayList<Pair<String, String>>(); fun add(k: String, v: String?) { if (!v.isNullOrBlank()) o.add(k to v) }; val fm = d.format
        add("Name", name); add("Type", fm.name); add("Size", formatSize(f.length()) + " (${"%,d".format(f.length())} bytes)"); add("Changed", java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT).format(f.lastModified())); runCatching { java.nio.file.Files.readAttributes(f.toPath(), java.nio.file.attribute.BasicFileAttributes::class.java).creationTime().toMillis() }.getOrNull()?.takeIf { it > 0 && it != f.lastModified() }?.let { add("Created", java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT).format(it)) }; add("MIME type", fm.mime); add("Recognised by", if (d.bySignature) "Its contents" else "Its name"); if (d.mismatch) add("Name mismatch", "The name says ${name.substringAfterLast('.').uppercase()}, but the contents are ${fm.label}")
        runCatching { when (fm.family) {
            Family.PDF -> Pdf.use(f) { p -> add("Pages", "${p.numberOfPages}"); p.getPage(0).cropBox.let { add("Page size", "%.0f × %.0f mm".format(it.width / 72 * 25.4, it.height / 72 * 25.4)) }; p.documentInformation?.let { add("Title", it.title); add("Author", it.author); add("Subject", it.subject); add("Made with", it.creator ?: it.producer) }; add("PDF version", "${p.version}"); add("Protected", if (p.isEncrypted) "Yes" else "No"); runCatching { p.signatureDictionaries.size }.getOrDefault(0).takeIf { it > 0 }?.let { add("Signatures", "$it") } }
            Family.IMAGE -> { Images.size(f, fm.id)?.let { (w, h) -> add("Resolution", "$w × $h (${"%.1f".format(w * h / 1e6)} MP)") }; o.addAll(Images.exif(f)) }
            Family.VIDEO, Family.AUDIO -> Ffmpeg.probe(f)?.let { m -> add("Duration", duration(m.seconds)); if (m.hasVideo) { add("Resolution", "${m.width} × ${m.height}"); add("Frame rate", "%.2f fps".format(m.fps)); add("Video codec", m.videoCodec) }; add("Audio codec", m.audioCodec); if (m.sampleRate > 0) add("Sample rate", "${m.sampleRate} Hz, ${m.channels} channel${if (m.channels == 1) "" else "s"}"); if (m.bitrate > 0) add("Bitrate", "${m.bitrate / 1000} kbps"); listOf("title", "artist", "album", "date", "genre").forEach { k -> add(k.replaceFirstChar { it.uppercase() }, m.tags[k]) } }
            Family.SHEET -> if (fm.view != Support.NONE) Sheets.open(f, fm.id).use { s -> add("Sheets", s.names.joinToString()) }
            Family.SLIDE -> if (fm.id in setOf("pptx", "pptm")) add("Slides", "${Pptx.open(f).slides.size}")
            Family.DOC -> if (fm.id in setOf("docx", "docm", "dotx")) { val x = Docx.open(f).plainText(); add("Words", "${Regex("\\S+").findAll(x).count()}") } else if (fm.id == "epub") Readers.epub(f).let { add("Title", it.title); add("Author", it.author); add("Chapters", "${it.chapters.size}") }
            Family.ARCHIVE -> if (fm.view != Support.NONE) Archives.list(f, fm.id).let { l -> add("Files inside", "${l.count { !it.dir }}"); l.sumOf { it.size.coerceAtLeast(0) }.takeIf { it > 0 }?.let { add("Unpacked size", formatSize(it)) } }
            else -> when (fm.id) { "apk" -> @Suppress("DEPRECATION") c.packageManager.getPackageArchiveInfo(f.path, android.content.pm.PackageManager.GET_PERMISSIONS)?.let { p -> add("Package", p.packageName); add("Version", "${p.versionName} (${p.longVersionCode})"); add("Needs Android API", "${p.applicationInfo?.minSdkVersion} or later"); add("Permissions", p.requestedPermissions?.joinToString("\n") { it.substringAfterLast('.') } ?: "None") }; "exe" -> pe(f).forEach { add(it.first, it.second) }; "dicom" -> dicom(f).forEach { add(it.first, it.second) }; else -> if (fm.family == Family.CODE && f.length() < 5_000_000 && fm.id != "sqlite") TextFiles.read(f).let { t -> add("Lines", "${t.text.count { it == '\n' } + 1}"); add("Encoding", t.charset.name()) } }
        } }
        return o }
    fun duration(s: Double): String { val t = Math.round(s); return if (t >= 3600) "%d:%02d:%02d".format(t / 3600, t / 60 % 60, t % 60) else "%d:%02d".format(t / 60, t % 60) }
    private fun pe(f: File): List<Pair<String, String>> { val b = ByteArray(1024).also { x -> f.inputStream().use { it.read(x) } }; val z = java.nio.ByteBuffer.wrap(b).order(java.nio.ByteOrder.LITTLE_ENDIAN); val o = z.getInt(60); if (o !in 0..900) return emptyList(); return listOf("Processor" to when (z.getShort(o + 4).toInt() and 0xffff) { 0x8664 -> "64-bit x86"; 0x14c -> "32-bit x86"; 0xaa64 -> "ARM64"; else -> "Other" }, "Built" to java.text.DateFormat.getDateInstance().format((z.getInt(o + 8).toLong() and 0xffffffffL) * 1000), "Safety" to "OmniFile never runs programs") }
    private fun dicom(f: File): List<Pair<String, String>> { val b = f.inputStream().use { i -> val x = ByteArray(65536); val n = i.read(x); x.copyOf(n) }; val z = java.nio.ByteBuffer.wrap(b).order(java.nio.ByteOrder.LITTLE_ENDIAN); val want = mapOf(0x00080060 to "Modality", 0x00080020 to "Study date", 0x00081030 to "Study", 0x00080070 to "Maker", 0x00280010 to "Rows", 0x00280011 to "Columns"); val o = ArrayList<Pair<String, String>>(); var i = 132
        while (i + 8 < b.size) { val tag = (z.getShort(i).toInt() and 0xffff shl 16) or (z.getShort(i + 2).toInt() and 0xffff); val vr = String(b, i + 4, 2, Charsets.US_ASCII); if (!vr[0].isUpperCase()) break; val long = vr in setOf("OB", "OW", "OF", "SQ", "UT", "UN"); val len = if (long) z.getInt(i + 8) else z.getShort(i + 6).toInt() and 0xffff; val at = i + if (long) 12 else 8; if (len < 0 || at + len > b.size) break; want[tag]?.let { n -> o.add(n to if (vr == "US") "${z.getShort(at).toInt() and 0xffff}" else String(b, at, len, Charsets.ISO_8859_1).trim('\u0000', ' ')) }; i = at + len }; return o + ("Note" to "Header details only. Not for diagnosis.") }
}
