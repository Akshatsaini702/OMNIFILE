package com.omnifile.engine

import android.graphics.Bitmap
import android.graphics.Color
import com.tom_roush.pdfbox.cos.COSBase
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.*
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDDeviceGray
import com.tom_roush.pdfbox.pdmodel.graphics.form.PDFormXObject
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream

/**
 * Makes files smaller and says what it cost. Levels are lossless, balanced, high, extreme and target.
 * A target has no lower limit. When a format can't get there, the smallest file that still opens is returned and marked as not reached.
 */
object Shrink {
    private class Made(val file: File, val how: String, val lost: String)

    fun run(f: File, name: String, fmt: String, level: String, target: Long, p: Map<String, String>, dir: File, w: Work): Result {
        val goal = level == "target"; if (goal && target <= 0) fail("Enter a size to aim for."); val L = when (level) { "max" -> "extreme"; else -> level }
        if (goal && f.length() <= target) fail("This file is ${formatSize(f.length())}, which is already under ${formatSize(target)}. Nothing was changed.")
        val base = Names.base(name) + " small"; val fam = Formats[fmt].family; val keep = p["keep"] == "true"; val flat = p["raster"] != "false"
        val m = when {
            fmt == "pdf" -> pdf(f, base, L, target, flat, p["strip"] == "true", dir, w)
            fmt == "svg" -> svg(f, base, L, target, flat, dir, w)
            fmt == "gif" -> gif(f, base, L, target, dir, w)
            fam == Family.IMAGE -> image(f, fmt, base, L, target, keep, p, dir, w)
            fam == Family.VIDEO -> video(f, base, L, target, p, dir, w)
            fam == Family.AUDIO -> audio(f, fmt, base, L, target, p, dir, w)
            fmt in OFFICE -> office(f, fmt, base, L, target, dir, w)
            fam == Family.ARCHIVE -> { val d = w.tempDir(); try { Archives.extract(f, fmt, d, p["password"], null, w.slice(0f, .5f)); val o = Names.free(dir, base, "7z"); Archives.create(d.listFiles()!!.toList(), o, "7z", 9, null, w.slice(.5f, 1f)); Made(o, "Repacked as 7Z with LZMA2", "") } finally { d.deleteRecursively() } }
            fmt in Data.minifiable && (!goal || minified(f, fmt).size <= target) -> { val o = Names.free(dir, base, f.extension.ifBlank { fmt }); o.writeBytes(minified(f, fmt)); Made(o, "Spaces and line breaks removed", "") }
            else -> packed(f, name, dir, w)
        }
        val o = m.file
        if (o.length() >= f.length()) { o.delete(); fail(if (goal) "This file can't get any smaller than ${formatSize(f.length())}, so ${formatSize(target)} isn't possible. Nothing was changed." else "This file is already about as small as it gets at this setting. Nothing was changed.") }
        val hit = !goal || o.length() <= target
        val note = m.how + "." + (if (hit) "" else " ${formatSize(target)} isn't possible for this file: ${why(fmt, fam)} This is the smallest version that still opens.")
        return Result(listOf(o), note, listOf(Shrunk(o.name, f.length(), o.length(), if (goal) target else 0, hit, m.how, m.lost)))
    }
    private fun why(fmt: String, fam: Family) = when { fmt == "pdf" -> "every page needs some data of its own."; fam == Family.VIDEO -> "it is too long for so little data."; fam == Family.AUDIO -> "the sound is too long for so little data."; fmt in OFFICE -> "the text and layout take more room than that, and they can't be thrown away."; else -> "its contents need more room than that." }
    private val OFFICE = setOf("docx", "docm", "dotx", "xlsx", "xlsm", "pptx", "pptm")
    private fun minified(f: File, fmt: String): ByteArray { val t = TextFiles.read(f); return try { val o = File.createTempFile("min", ".txt"); try { TextFiles.write(o, Data.minify(fmt, t.text), t); o.readBytes() } finally { o.delete() } } catch (e: Data.Problem) { fail("Line ${e.line}: ${e.message}") } }
    private fun packed(f: File, name: String, dir: File, w: Work): Made { val best = listOf("gz", "xz").map { k -> val o = Names.free(dir, name, k); w.progress(null, "Packing"); Archives.compressor(o.outputStream(), k, 9).use { g -> f.inputStream().use { it.copyTo(g) } }; o }.sortedBy { it.length() }; best.drop(1).forEach { it.delete() }; return Made(best[0], "Packed with ${if (best[0].extension == "xz") "XZ" else "GZIP"}", "Nothing, but it has to be unpacked before it can be used") }

    // ----- pictures
    private class Shot(val bytes: ByteArray, val w: Int, val h: Int, val q: Int, val to: String) { val dots get() = w.toLong() * h }
    private fun scaled(b: Bitmap, w: Int, h: Int): Bitmap { var x = b; while (x.width > w * 2 && x.height > h * 2) x = Bitmap.createScaledBitmap(x, maxOf(w, x.width / 2), maxOf(h, x.height / 2), true); return if (x.width == w && x.height == h) x else Bitmap.createScaledBitmap(x, w, h, true) }
    private fun pixels(b: Bitmap) = IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }
    private fun colours(q: Int) = if (q >= 60) 256 else if (q >= 40) 64 else if (q >= 25) 16 else if (q >= 10) 4 else 2
    private fun encode(b: Bitmap, to: String, q: Int): ByteArray = when (to) { "png" -> pixels(b).let { IndexedPng.png(it, b.width, b.height, IndexedPng.reduce(it, colours(q))) }
        else -> ByteArrayOutputStream().also { o -> if (to == "webp") b.compress(if (android.os.Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY else @Suppress("DEPRECATION") Bitmap.CompressFormat.WEBP, q, o) else Images.flatten(b).compress(Bitmap.CompressFormat.JPEG, q, o) }.toByteArray() }
    /** The best picture of kind [to] in [target] bytes: quality is given up first, then size, down to a single dot. */
    private fun fit(src: Bitmap, to: String, target: Long, w: Work): Shot {
        fun low(side: Int) = if (side > 200) 30 else if (side > 64) 12 else 0
        val probe = encode(src, to, low(maxOf(src.width, src.height))).size; var k = if (probe > target) (Math.sqrt(target.toDouble() / probe) * 1.3).coerceAtMost(1.0) else 1.0
        while (true) { w.check(); val a = maxOf(1, (src.width * k).toInt()); val h = maxOf(1, (src.height * k).toInt()); val b = scaled(src, a, h); val floor = low(maxOf(a, h)); var best = encode(b, to, floor); var q = floor
            if (best.size <= target) { var lo = floor + 1; var hi = 95; while (lo <= hi) { val m = (lo + hi) / 2; val e = encode(b, to, m); if (e.size <= target) { best = e; q = m; lo = m + 1 } else hi = m - 1 }; return Shot(best, a, h, q, to) }
            if (a == 1 && h == 1) return Shot(best, a, h, q, to); k *= .84 }
    }
    private fun image(f: File, fmt: String, base: String, L: String, target: Long, keep: Boolean, p: Map<String, String>, dir: File, w: Work): Made {
        val own = if (fmt in setOf("jpg", "png", "webp")) fmt else null
        if (L == "lossless") return lossless(f, fmt, base, keep, dir, w)
        val limit = when (L) { "balanced" -> 3000; "high" -> 2000; "extreme" -> 1200; "custom" -> p["maxSide"]?.toIntOrNull() ?: 0; else -> 0 }; val q = when (L) { "balanced" -> 74; "high" -> 52; "extreme" -> 28; else -> p["quality"]?.toIntOrNull() ?: 75 }
        w.progress(.05f, "Reading"); val b = Images.decode(f, fmt, limit, w); val full = Images.size(f, fmt) ?: (b.width to b.height); val alpha = Images.hasAlpha(b); val first = own ?: if (alpha) "webp" else "jpg"; w.progress(.3f, "Compressing")
        val shot = if (L == "target") { val a = fit(b, first, target, w); if (keep || first == "webp") a else { val z = fit(b, "webp", target, w); if (a.bytes.size > target || z.dots > a.dots * 1.6) z else a } }
            else { val a = Shot(encode(b, first, q), b.width, b.height, q, first); if (keep || first == "webp" || first == "jpg" && L != "extreme") a else { val z = Shot(encode(b, "webp", q), b.width, b.height, q, "webp"); if (a.bytes.size <= z.bytes.size * 1.15) a else z } }
        val o = Names.free(dir, base, shot.to); o.writeBytes(shot.bytes); val details = shot.to in Images.EXIF_OUT && L == "balanced" && p["strip"] != "true"; if (details) Images.copyExif(f, o)
        // Flat drawings often pack better untouched than thinned, so an ordinary level never does worse than Lossless.
        if (own == "png" && L in setOf("balanced", "high", "extreme")) runCatching { lossless(f, fmt, base, keep, dir, w) }.getOrNull()?.let { z -> if (z.file.length() <= o.length()) { o.delete(); return z } else z.file.delete() }
        val less = shot.w < full.first - 1
        return Made(o, "${shot.w} × ${shot.h}" + (if (shot.to == "png") ", ${colours(shot.q)} colours at most" else ", quality ${shot.q}") + (if (own != null && shot.to != own) ". Saved as ${shot.to.uppercase()}, which looks clearly better than ${own.uppercase()} at this size" else ""),
            listOfNotNull(if (less) "size, from ${full.first} × ${full.second}" else null, "fine detail", if (alpha && shot.to == "jpg") "transparency" else null, if (details) null else "camera details").joinToString()) }
    private fun lossless(f: File, fmt: String, base: String, keep: Boolean, dir: File, w: Work): Made {
        val made = ArrayList<Pair<File, String>>(); fun add(ext: String, how: String, b: (File) -> Unit) { val o = w.temp(ext); runCatching { b(o) }; if (o.length() > 0) made.add(o to how) else o.delete() }
        if (fmt in Images.EXIF_OUT) add(f.extension.ifBlank { fmt }, "Camera details and other extras removed") { Jobs.stripExif(f, it, fmt, androidx.exifinterface.media.ExifInterface(f).getAttribute(androidx.exifinterface.media.ExifInterface.TAG_ORIENTATION)) }
        val head = ByteArray(6000).let { b -> val n = f.inputStream().use { it.read(b) }; b.copyOf(maxOf(n, 0)) }; val deep = fmt == "png" && head.size > 25 && (head[24].toInt() == 16 || String(head, Charsets.ISO_8859_1).contains("iCCP"))
        if (fmt in setOf("png", "bmp", "tiff") && !deep) { val b = Images.decode(f, fmt, 0, w); val size = Images.size(f, fmt); if (size == null || size.first == b.width) { val px = pixels(b); val pal = IndexedPng.exact(px, 256)
            fun same(o: File) { val c = Images.decode(o, Formats.byExtension(o.name)!!.id, 0, w); if (!pixels(c).contentEquals(px)) { o.delete(); fail("changed") } }
            if (pal != null) add("png", "Stored as ${pal.size} colours, pixel for pixel the same") { it.writeBytes(IndexedPng.png(px, b.width, b.height, pal)); same(it) } else add("png", "Compressed again, pixel for pixel the same") { o -> o.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }; same(o) }
            if (!keep && android.os.Build.VERSION.SDK_INT >= 30) add("webp", "Saved as lossless WebP, pixel for pixel the same") { o -> o.outputStream().use { b.compress(Bitmap.CompressFormat.WEBP_LOSSLESS, 100, it) }; same(o) } } }
        val best = made.minByOrNull { it.first.length() } ?: fail("${Formats[fmt].label} pictures are already compressed. Choose Balanced or higher to make this one smaller."); val o = Names.free(dir, base, best.first.extension); best.first.copyTo(o); made.forEach { it.first.delete() }
        return Made(o, best.second, "camera details") }
    private fun svg(f: File, base: String, L: String, target: Long, flat: Boolean, dir: File, w: Work): Made { val m = minified(f, "svg"); if (L != "target" || m.size <= target || !flat) return Made(Names.free(dir, base, "svg").apply { writeBytes(m) }, "Spaces and line breaks removed", "")
        val s = fit(Images.decode(f, "svg", 1600, w), "webp", target, w); return Made(Names.free(dir, base, "webp").apply { writeBytes(s.bytes) }, "Drawn as a ${s.w} × ${s.h} WebP picture", "sharp edges at any size, because it is no longer a drawing") }
    private fun gif(f: File, base: String, L: String, target: Long, dir: File, w: Work): Made { if (L == "lossless") fail("GIF is already compressed. Choose Balanced or higher to make this one smaller."); val o = Names.free(dir, base, "gif"); val i = Ffmpeg.probe(f) ?: fail("This GIF can't be read."); val fps = i.fps.coerceIn(1.0, 25.0)
        fun make(k: Double, c: Int, r: Double) { Ffmpeg.run(listOf("-y", "-i", f.path, "-filter_complex", "fps=${"%.2f".format(java.util.Locale.US, r)},scale='max(2,trunc(iw*$k))':-1:flags=lanczos,split[a][b];[a]palettegen=max_colors=$c[p];[b][p]paletteuse=dither=none", o.path), i.seconds, w, "Compressing") }
        val steps = listOf(Triple(1.0, 128, fps), Triple(.8, 64, minOf(fps, 15.0)), Triple(.6, 32, minOf(fps, 10.0)), Triple(.4, 16, minOf(fps, 8.0)), Triple(.25, 8, minOf(fps, 5.0)), Triple(.15, 4, minOf(fps, 3.0)), Triple(.08, 4, 1.0), Triple(.04, 4, .5))
        var used = steps[when (L) { "balanced" -> 0; "high" -> 1; "extreme" -> 3; else -> 0 }]; make(used.first, used.second, used.third); if (L == "target") for (s in steps.drop(1)) { if (o.length() <= target) break; used = s; make(s.first, s.second, s.third) }
        return Made(o, "${(used.first * 100).toInt()}% of the width and height, ${used.second} colours, ${"%.1f".format(java.util.Locale.US, used.third)} pictures a second", "colours and smooth motion") }

    // ----- PDF
    private fun pdf(f: File, base: String, L: String, target: Long, flat: Boolean, strip: Boolean, dir: File, w: Work): Made {
        val out = Names.free(dir, base, "pdf"); val locked = Pdf.use(f) { it.isEncrypted }; val signed = Pdf.signed(f); val broke = if (signed) "the digital signature is no longer valid" else null
        fun lost(vararg s: String?) = (s.toList() + broke).filterNotNull().joinToString()
        when (L) { "lossless" -> { val n = squeeze(f, 0, 0, false, out, w); return Made(out, n, lost()) }
            "balanced" -> return Made(out, squeeze(f, 150, 68, strip, out, w), lost("some picture detail", if (strip) "author and dates" else null)); "high" -> return Made(out, squeeze(f, 110, 48, strip, out, w), lost("picture detail", if (strip) "author and dates" else null)); "extreme" -> return Made(out, squeeze(f, 72, 26, true, out, w), lost("a lot of picture detail", "author and dates"))
            "custom" -> return Made(out, squeeze(f, 150, 70, strip, out, w), lost("some picture detail")) }
        // Steps run from gentle to harsh; halving the list finds the gentlest one that fits without trying them all.
        class Step(val dpi: Int, val q: Int, val mode: Char); val steps = ArrayList<Step>().apply { add(Step(0, 0, 's')); listOf(200 to 80, 150 to 68, 120 to 56, 96 to 44, 72 to 32, 50 to 22, 36 to 14, 20 to 8).forEach { add(Step(it.first, it.second, 's')) }; if (flat && !locked) { listOf(110 to 34, 80 to 24, 60 to 16).forEach { add(Step(it.first, it.second, 'c')) }; listOf(110, 80, 60).forEach { add(Step(it, 0, 'm')) }; listOf(36, 24, 16).forEach { add(Step(it, 0, 'g')) }; listOf(12, 6, 3).forEach { add(Step(it, 0, 'm')) } } }
        val tries = HashMap<Int, File>(); val notes = HashMap<Int, String>(); fun go(i: Int): File = tries.getOrPut(i) { val o = w.temp("pdf"); val s = steps[i]; notes[i] = if (s.mode == 's') squeeze(f, s.dpi, s.q, i > 1, o, w) else pictures(f, s.dpi, s.q, s.mode, o, w); o }
        // Resampling and each way of turning pages into pictures are searched separately, because a page of text is smaller as text than as a picture.
        try { val ends = listOf(steps.indexOfLast { it.mode == 's' }, steps.indexOfLast { it.mode == 'c' }, steps.lastIndex).filter { it >= 0 }.distinct().sorted(); var lo = 0; var hi = 0; for (e in ends) { hi = e; if (go(e).length() <= target || e == ends.last()) break; lo = e + 1 }
            while (lo < hi) { val m = (lo + hi) / 2; if (go(m).length() <= target) hi = m else lo = m + 1 }; go(lo)
            val best = if (go(lo).length() <= target) lo else tries.filter { it.value.length() <= target }.keys.minOrNull() ?: tries.minByOrNull { it.value.length() }!!.key; tries.getValue(best).copyTo(out, true); val s = steps[best]
            return Made(out, notes.getValue(best), if (s.mode == 's') (if (best == 0) lost() else lost("picture detail", if (best > 1) "author and dates" else null)) else lost("selectable text", "links and forms", "bookmarks", if (s.mode != 'c') "colour" else null, if (s.dpi < 60) "most of the readability" else null))
        } finally { tries.values.forEach { it.delete() } } }
    /** Resamples pictures ([dpi] 0 leaves them alone), drops what no reader shows and writes the file compactly. */
    private fun squeeze(f: File, dpi: Int, quality: Int, strip: Boolean, out: File, w: Work): String = Pdf.use(f) { d -> var n = 0
        if (dpi > 0) { val done = java.util.IdentityHashMap<COSBase, PDImageXObject?>(); val pages = d.numberOfPages; val small = if (dpi < 80) 1500 else 8000
            fun visit(res: PDResources?, pw: Float, depth: Int) { if (res == null || depth > 4) return
                for (name in res.xObjectNames.toList()) { w.check(); val o = runCatching { res.getXObject(name) }.getOrNull() ?: continue; if (o is PDFormXObject) { visit(o.resources, pw, depth + 1); continue }; if (o !is PDImageXObject) continue
                    val key = o.cosObject; if (done.containsKey(key)) { done[key]?.let { res.put(name, it) }; continue }; done[key] = null; val raw = key.length; if (raw < small || o.isStencil) continue
                    val k = minOf(1f, (pw / 72f * dpi).coerceAtLeast(24f) / maxOf(o.width, 1)); val b = runCatching { o.image }.getOrNull() ?: continue; val s = if (k < .9f) scaled(b, (b.width * k).toInt().coerceAtLeast(1), (b.height * k).toInt().coerceAtLeast(1)) else b
                    val mask = o.softMask; val new = if (mask == null && Images.hasAlpha(s)) LosslessFactory.createFromImage(d, s) else JPEGFactory.createFromImage(d, opaque(s), quality / 100f).also { j -> if (mask != null) { val m = runCatching { mask.image }.getOrNull(); val mk = if (m != null && k < .9f) grey(d, scaled(m, s.width, s.height)) else null; j.cosObject.setItem(COSName.SMASK, (mk ?: mask).cosObject) } }
                    if (new.cosObject.length < raw * .94) { done[key] = new; res.put(name, new); n++ } } }
            d.pages.forEachIndexed { i, p -> w.progress(i / pages.toFloat() * .8f, "Page ${i + 1} of $pages"); visit(p.resources, p.cropBox.width, 0) } }
        d.pages.forEach { p -> listOf("Thumb", "PieceInfo").forEach { p.cosObject.removeItem(COSName.getPDFName(it)) } }; d.documentCatalog.cosObject.removeItem(COSName.getPDFName("PieceInfo"))
        if (strip) { d.documentInformation = PDDocumentInformation(); d.documentCatalog.metadata = null; d.pages.forEach { it.cosObject.removeItem(COSName.METADATA) } }
        w.progress(.85f, "Writing"); if (d.isEncrypted) Pdf.save(d, out) else PdfPack.write(d, out, w.slice(.85f, 1f), strip)
        (if (dpi == 0) "Duplicates shared and everything packed tightly" else if (n == 0) "No pictures needed resampling, so only the packing got tighter" else "$n picture${if (n == 1) "" else "s"} resampled to $dpi dpi at quality $quality") }
    private fun opaque(b: Bitmap): Bitmap { if (!b.hasAlpha()) return b; val px = pixels(b); for (i in px.indices) px[i] = px[i] or (255 shl 24); return Bitmap.createBitmap(px, b.width, b.height, Bitmap.Config.ARGB_8888).also { it.setHasAlpha(false) } }
    /** A transparency mask, which PDF wants as plain grey. */
    private fun grey(d: PDDocument, b: Bitmap): PDImageXObject { val px = pixels(b); return raw(d, ByteArray(px.size) { px[it].toByte() }, b.width, b.height, 8) }
    private fun raw(d: PDDocument, bytes: ByteArray, w: Int, h: Int, bits: Int): PDImageXObject { val z = ByteArrayOutputStream(); val df = Deflater(9); DeflaterOutputStream(z, df).use { it.write(bytes) }; df.end(); return PDImageXObject(d, ByteArrayInputStream(z.toByteArray()), COSName.FLATE_DECODE, w, h, bits, PDDeviceGray.INSTANCE) }
    /** The last resort: every page as a picture. c is colour, g is four greys and m is black and white. */
    private fun pictures(f: File, dpi: Int, quality: Int, mode: Char, out: File, w: Work): String { PDDocument().use { d -> Pdf.render(f) { r -> for (i in 0 until r.pageCount) { w.progress(.8f * i / r.pageCount, "Page ${i + 1} of ${r.pageCount}"); val b = Pdf.pageBitmap(r, i, dpi); val (pw, ph) = r.openPage(i).use { it.width.toFloat() to it.height.toFloat() }
            val img = if (mode == 'c') JPEGFactory.createFromImage(d, b, quality / 100f) else { val bits = if (mode == 'm') 1 else 2; val top = (1 shl bits) - 1; val px = pixels(b); val row = (b.width * bits + 7) / 8; val raw = ByteArray(row * b.height)
                for (y in 0 until b.height) for (x in 0 until b.width) { val c = px[y * b.width + x]; val l = (Color.red(c) * 77 + Color.green(c) * 151 + Color.blue(c) * 28) shr 8; val v = if (bits == 1) (if (l > 176) 1 else 0) else (l * top + 100) / 255; raw[y * row + x * bits / 8] = (raw[y * row + x * bits / 8].toInt() or (v shl (8 - bits - x * bits % 8))).toByte() }
                raw(d, raw, b.width, b.height, bits) }
            b.recycle(); val p = PDPage(PDRectangle(pw, ph)); d.addPage(p); PDPageContentStream(d, p).use { it.drawImage(img, 0f, 0f, pw, ph) } } }; PdfPack.write(d, out, w.slice(.8f, 1f), true) }
        return "Pages turned into ${if (mode == 'c') "colour" else if (mode == 'g') "grey" else "black and white"} pictures at $dpi dpi" }

    // ----- sound and video
    private fun video(f: File, base: String, L: String, target: Long, p: Map<String, String>, dir: File, w: Work): Made { val i = Ffmpeg.probe(f) ?: fail("This video can't be read."); val side = p["maxSide"]?.toIntOrNull(); val fps = p["fps"]?.toIntOrNull() ?: 0; val kb = p["kbps"]?.toIntOrNull() ?: 0
        fun mp4(s: Int, r: Int, q: String): Made { val o = Names.free(dir, base, "mp4"); val how = Media.convertVideo(f, o, q, s, r, kb, w); return Made(o, how, listOfNotNull("some sharpness", if (s in 1 until maxOf(i.width, i.height)) "size, now $s px at most" else null, if (r > 0 && r < i.fps) "smooth motion, now $r frames a second" else null).joinToString()) }
        // A phone's encoder won't go below a few hundred kbps, so a video that is already thin is handed to VP9.
        val src = (f.length() * 8 / 1000 / i.seconds.coerceAtLeast(.1)).toInt(); val thin = src < 450
        fun vp9(share: Int, s: Int): Made { val o = Names.free(dir, base, "webm"); val k = maxOf(12, src * share / 100 - 28); val r = i.fps.coerceIn(5.0, 30.0).toInt(); Media.tinyVideo(f, o, k, side ?: s, if (fps > 0) fps else r, 24, w); return Made(o, "VP9 at about $k kbps, up to ${side ?: s} px", "some sharpness, stereo sound") }
        when (L) { "lossless" -> { val o = Names.free(dir, base, if (f.extension.lowercase() in setOf("mp4", "mov", "mkv", "webm")) f.extension.lowercase() else "mkv"); Media.stripTags(f, o, w); return Made(o, "Same pictures and sound in a cleaner file. Video is already compressed, so little can be saved this way", "titles and dates") }
            "balanced" -> return if (thin) vp9(80, 640) else mp4(side ?: 1280, fps, "medium"); "high" -> return if (thin) vp9(55, 480) else mp4(side ?: 854, fps, "low"); "custom" -> return mp4(side ?: 0, fps, "medium"); "extreme" -> { val o = Names.free(dir, base, "webm"); val k = minOf(140, src * 30 / 100 - 20).coerceAtLeast(10); val s = side ?: if (k < 90) 320 else 426; Media.tinyVideo(f, o, k, s, 15, 20, w); return Made(o, "VP9 at about $k kbps, up to $s px, 15 frames a second", "a lot of sharpness, smooth motion, stereo sound") } }
        val secs = i.seconds.coerceAtLeast(.2); val room = target * 8 / 1000.0 / secs; val seen = ArrayList<Pair<File, Made>>(); var part = 0f; fun slice() = w.slice(part, minOf(.98f, part + .22f)).also { part = minOf(.9f, part + .2f) }
        if (room > 300) { val o = Names.free(dir, base, "mp4"); val how = runCatching { Media.fitVideo(f, o, target, slice()) }; if (how.isSuccess && o.length() <= target) return Made(o, how.getOrThrow(), "sharpness"); if (how.exceptionOrNull() is kotlinx.coroutines.CancellationException) { o.delete(); throw how.exceptionOrNull()!! }; o.delete() }
        // Below that, the phone's encoder can't hold the rate, so VP9 in software takes over with fewer and fewer dots, frames and notes.
        class Rung(val need: Double, val side: Int, val fps: Int, val sound: Int); val ladder = listOf(Rung(200.0, 480, 20, 32), Rung(100.0, 426, 15, 20), Rung(55.0, 320, 12, 14), Rung(28.0, 240, 10, 8), Rung(14.0, 160, 8, 6), Rung(6.0, 128, 5, 0), Rung(2.5, 96, 3, 0), Rung(1.0, 64, 1, 0), Rung(.0, 32, 1, 0)); var at = ladder.indexOfFirst { room >= it.need }; var k = .92
        while (at < ladder.size) { val r = ladder[at]; val o = w.temp("webm"); val v = ((room - r.sound) * k).coerceIn(1.0, 4000.0); Media.tinyVideo(f, o, Math.max(1, v.toInt()), r.side, r.fps, if (i.hasAudio) r.sound else 0, slice()); seen.add(o to Made(o, "VP9 at about ${Math.max(1, v.toInt())} kbps, ${r.side} px, ${r.fps} frame${if (r.fps == 1) "" else "s"} a second", listOfNotNull("most of the sharpness", "smooth motion", if (r.sound == 0 && i.hasAudio) "all sound" else "sound quality").joinToString())); if (o.length() <= target) break; if (k > .7 && o.length() < target * 1.5) k *= .75 else { at++; k = .92 } }
        val best = seen.firstOrNull { it.first.length() <= target } ?: seen.minBy { it.first.length() }; val o = Names.free(dir, base, "webm"); best.first.copyTo(o); seen.forEach { it.first.delete() }; return Made(o, best.second.how, best.second.lost) }
    private fun audio(f: File, fmt: String, base: String, L: String, target: Long, p: Map<String, String>, dir: File, w: Work): Made { val i = Ffmpeg.probe(f) ?: fail("This sound can't be read."); val rate = p["sampleRate"]?.toIntOrNull() ?: 0; val src = (f.length() * 8 / 1000 / i.seconds.coerceAtLeast(.1)).toInt()
        fun m4a(kb: Int, mono: Boolean) = Names.free(dir, base, "m4a").let { Media.toAudio(f, it, kb, rate, if (mono) 1 else 0, w); Made(it, "AAC at $kb kbps", "some sound quality" + if (mono) ", stereo" else "") }
        fun opus(bits: Int, o: File = Names.free(dir, base, "opus")): Made { Media.tinyAudio(f, o, bits, w); return Made(o, "Opus at ${if (bits % 1000 == 0) "${bits / 1000}" else "%.1f".format(java.util.Locale.US, bits / 1000.0)} kbps, one channel", "stereo" + if (bits < 12000) ", most of the sound quality" else ", sound quality") }
        when (L) { "lossless" -> return if (fmt in setOf("wav", "aiff")) Names.free(dir, base, "flac").let { Media.toAudio(f, it, 0, 0, 0, w); Made(it, "Saved as FLAC, which sounds exactly the same", "") } else fail("${Formats[fmt].label} is already compressed. Choose Balanced or higher to make this one smaller."); "balanced" -> { val k = minOf(112, src * 85 / 100); return if (k >= 64) m4a(k, false) else opus(maxOf(k, 8) * 1000) }; "high" -> { val k = minOf(64, src * 65 / 100); return if (k >= 56) m4a(k, false) else opus(maxOf(k, 8) * 1000) }; "extreme" -> return opus(minOf(20, src * 40 / 100).coerceAtLeast(6) * 1000); "custom" -> return m4a(p["audioKbps"]?.toIntOrNull() ?: 128, false) }
        val room = target * 8.0 / i.seconds.coerceAtLeast(.1); if (room > 70_000) for (k in listOf(.95, .85)) { val m = m4a((room * k / 1000).toInt().coerceAtMost(256), false); if (m.file.length() <= target) return m; m.file.delete() }
        val seen = ArrayList<Made>(); // Below about 2.4 kbps the encoder writes silence, and silence is not a smaller version of a sound.
        for (b in listOf(.94, .84, .7, .5, .0).map { (room * it).toInt().coerceIn(2600, 64_000) }.distinct()) { val m = opus(b, w.temp("opus")); seen.add(m); if (m.file.length() <= target) break }
        val best = seen.firstOrNull { it.file.length() <= target } ?: seen.minBy { it.file.length() }; val o = Names.free(dir, base, "opus"); best.file.copyTo(o); seen.forEach { it.file.delete() }; return Made(o, best.how, best.lost) }

    // ----- Word, Excel and PowerPoint
    private fun office(f: File, fmt: String, base: String, L: String, target: Long, dir: File, w: Work): Made { val o = Names.free(dir, base, Formats[fmt].ext[0]); val steps = when (L) { "lossless" -> listOf(0 to 0); "balanced", "custom" -> listOf(1600 to 72); "high" -> listOf(1100 to 52); "extreme" -> listOf(640 to 28); else -> listOf(0 to 0, 1600 to 72, 1000 to 50, 640 to 32, 360 to 20, 180 to 12, 64 to 5) }
        var made: Made? = null; for ((i, s) in steps.withIndex()) { val v = w.slice(i / steps.size.toFloat(), (i + 1f) / steps.size); val k = OpcPackage.open(f); var n = 0; shareMedia(k)
            if (L != "lossless" && i + (if (L == "target") 0 else 1) > 0) { k.rels("").filter { it.type == "thumbnail" }.forEach { k.remove(it.target); k.removeRel("", it.id) } }
            val ms = if (s.first == 0) emptyList() else k.names.filter { "/media/" in it && it.substringAfterLast('.').lowercase() in setOf("jpg", "jpeg", "png", "bmp", "tif", "tiff") }
            ms.forEachIndexed { j, m -> v.progress(j / ms.size.toFloat(), "Picture ${j + 1} of ${ms.size}"); val raw = k.raw(m)!!; val least = if (s.first > 700) 12_000 else 1200; if (raw.size < least) return@forEachIndexed; val b = Images.decodeBytes(raw, s.first) ?: return@forEachIndexed; val ext = m.substringAfterLast('.').lowercase()
                val clear = Images.hasAlpha(b); val new = if (clear) encode(b, "png", s.second.coerceAtLeast(40)) else encode(b, "jpg", s.second); if (new.size > raw.size * .95) return@forEachIndexed; n++
                val want = if (clear) "png" else if (ext == "jpeg") "jpeg" else "jpg"; if (ext == want) k.put(m, new) else rename(k, m, want, new) }
            k.save(o, 9); made = Made(o, if (s.first == 0) "Packed at full effort, with repeated pictures stored once" else if (n == 0) "There were no large pictures to shrink, so only the packing got tighter" else "$n picture${if (n == 1) "" else "s"} resampled. Text and formatting are untouched", if (n > 0) "picture detail" else ""); if (L != "target" || o.length() <= target) break }
        return made!! }
    private fun retarget(k: OpcPackage, from: String, to: String) { val a = from.substringAfterLast('/'); val b = to.substringAfterLast('/'); k.names.filter { it.endsWith(".rels") && String(k.bytes(it)!!, Charsets.UTF_8).contains(a) }.forEach { r -> k.dom(r).documentElement.els("Relationship").filter { it.getAttribute("TargetMode") != "External" && it.getAttribute("Target").substringAfterLast('/') == a && "media/" in it.getAttribute("Target") }.forEach { it.setAttribute("Target", it.getAttribute("Target").substringBeforeLast('/') + "/" + b) } } }
    private fun rename(k: OpcPackage, old: String, ext: String, bytes: ByteArray) { val dir = old.substringBeforeLast('/'); val stem = old.substringAfterLast('/').substringBeforeLast('.'); var n = "$dir/$stem.$ext"; var i = 1; while (k.has(n)) n = "$dir/${stem}_${i++}.$ext"; k.put(n, bytes); k.defaultType(ext, if (ext == "png") "image/png" else "image/jpeg"); k.removeContentType(old); retarget(k, old, n); k.remove(old) }
    private fun shareMedia(k: OpcPackage) { k.names.filter { "/media/" in it }.groupBy { it.substringBeforeLast('/') + "|" + it.substringAfterLast('.').lowercase() + "|" + java.security.MessageDigest.getInstance("SHA-256").digest(k.raw(it)!!).joinToString("") { b -> "%02x".format(b) } }.values.filter { it.size > 1 }.forEach { g -> g.drop(1).forEach { x -> retarget(k, x, g[0]); k.removeContentType(x); k.remove(x) } } }
}
