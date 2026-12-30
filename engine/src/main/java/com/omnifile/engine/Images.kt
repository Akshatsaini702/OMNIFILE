package com.omnifile.engine

import android.graphics.*
import androidx.exifinterface.media.ExifInterface
import com.caverock.androidsvg.SVG
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

object Images {
    /** Decodes any supported picture, upright, with its longer side at most [maxSide] (0 = full size, within memory). */
    fun decode(file: File, format: String, maxSide: Int, work: Work? = null): Bitmap = when (format) {
        "svg" -> svg(file, if (maxSide > 0) maxSide else 2048)
        "tiff", "psd", "jp2", "ico" -> viaFfmpeg(file, maxSide, work)
        "raw" -> rawPreview(file)?.let { decodeBytes(it, maxSide) } ?: fail("This raw photo has no preview picture inside, so OmniFile can't show it.")
        else -> native(ImageDecoder.createSource(file), maxSide) ?: runCatching { viaFfmpeg(file, maxSide, work) }.getOrNull() ?: fail("This picture is damaged or uses a kind of ${Formats[format].label} this phone can't decode.")
    }
    /** The longest side the editor can work at on this phone: the picture's own size when memory allows. */
    fun editSide(w: Int, h: Int, phoneMemory: Long): Int { val most = when { phoneMemory >= 7_000_000_000 -> 50_000_000L; phoneMemory >= 5_000_000_000 -> 26_000_000L; else -> 13_000_000L }; val n = w.toLong() * h; return if (n <= most) 0 else (maxOf(w, h) * Math.sqrt(most.toDouble() / n)).toInt() }
    fun decodeBytes(b: ByteArray, maxSide: Int): Bitmap? = native(ImageDecoder.createSource(ByteBuffer.wrap(b)), maxSide)

    private fun native(src: ImageDecoder.Source, maxSide: Int): Bitmap? = try {
        ImageDecoder.decodeBitmap(src) { d, info, _ ->
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE; d.isMutableRequired = false
            d.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
            val big = maxOf(info.size.width, info.size.height).toFloat()
            // Keep the decoded picture under about 200 MB whatever was asked for.
            val cap = Math.sqrt(50_000_000.0 / (info.size.width.toDouble() * info.size.height)).toFloat()
            val k = minOf(if (maxSide > 0) maxSide / big else 1f, cap, 1f)
            if (k < 1f) d.setTargetSize((info.size.width * k).toInt().coerceAtLeast(1), (info.size.height * k).toInt().coerceAtLeast(1))
        }
    } catch (e: Exception) { null }

    private fun viaFfmpeg(file: File, maxSide: Int, work: Work?): Bitmap {
        val dir = work?.cacheDir ?: file.parentFile!!.let { File(System.getProperty("java.io.tmpdir") ?: it.path) }
        val out = File(dir.apply { mkdirs() }, "img_${System.nanoTime()}.png")
        try {
            Ffmpeg.run(listOf("-y", "-i", file.path, "-frames:v", "1", "-update", "1", out.path), 0.0, work ?: Work(dir))
            return native(ImageDecoder.createSource(out), maxSide) ?: fail("This picture couldn't be decoded.")
        } finally { out.delete() }
    }

    private fun svg(file: File, side: Int): Bitmap {
        val s = try { file.inputStream().use { SVG.getFromInputStream(it) } } catch (e: Exception) { fail("This SVG isn't valid: ${e.message?.take(100)}") }
        val vb = s.documentViewBox; val w = s.documentWidth.takeIf { it > 0 } ?: vb?.width() ?: 512f; val h = s.documentHeight.takeIf { it > 0 } ?: vb?.height() ?: 512f
        if (vb == null) s.setDocumentViewBox(0f, 0f, w, h)
        val k = side / maxOf(w, h); s.setDocumentWidth("100%"); s.setDocumentHeight("100%")
        return Bitmap.createBitmap((w * k).toInt().coerceAtLeast(1), (h * k).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888).also { s.renderToCanvas(Canvas(it)) }
    }

    /** The largest JPEG a camera stored inside its raw file. */
    private fun rawPreview(f: File): ByteArray? {
        if (f.length() > 200_000_000) return null
        val b = f.readBytes(); var best: Pair<Int, Int>? = null; var i = 0
        while (i < b.size - 3) {
            if (b[i] == 0xFF.toByte() && b[i + 1] == 0xD8.toByte() && b[i + 2] == 0xFF.toByte()) {
                var j = i + 2; while (j < b.size - 1 && !(b[j] == 0xFF.toByte() && b[j + 1] == 0xD9.toByte())) j++
                val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeByteArray(b, i, b.size - i, o)
                if (o.outWidth > 0 && (best == null || o.outWidth > best.second)) best = i to o.outWidth
                i = if (o.outWidth > 0) i + 3 else j
            } else i++
        }
        return best?.let { b.copyOfRange(it.first, b.size) }
    }

    fun size(f: File, format: String): Pair<Int, Int>? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeFile(f.path, o)
        if (o.outWidth > 0) { val r = runCatching { ExifInterface(f).rotationDegrees }.getOrDefault(0); return if (r % 180 != 0) o.outHeight to o.outWidth else o.outWidth to o.outHeight }
        return if (format in setOf("tiff", "psd", "jp2", "ico")) Ffmpeg.probe(f)?.let { it.width to it.height }?.takeIf { it.first > 0 } else null
    }

    fun hasAlpha(b: Bitmap): Boolean { if (!b.hasAlpha()) return false; val s = Bitmap.createScaledBitmap(b, 64, 64, true); for (y in 0 until 64) for (x in 0 until 64) if (Color.alpha(s.getPixel(x, y)) < 250) return true; return false }
    fun flatten(b: Bitmap, bg: Int = Color.WHITE): Bitmap = if (!b.hasAlpha()) b else Bitmap.createBitmap(b.width, b.height, Bitmap.Config.ARGB_8888).also { val c = Canvas(it); c.drawColor(bg); c.drawBitmap(b, 0f, 0f, null) }

    fun encode(b: Bitmap, to: String, quality: Int, out: File, work: Work) {
        when (to) {
            "jpg" -> out.outputStream().use { flatten(b).compress(Bitmap.CompressFormat.JPEG, quality, it) }
            "png" -> out.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
            "webp" -> out.outputStream().use { b.compress(if (android.os.Build.VERSION.SDK_INT >= 30) (if (quality >= 100) Bitmap.CompressFormat.WEBP_LOSSLESS else Bitmap.CompressFormat.WEBP_LOSSY) else @Suppress("DEPRECATION") Bitmap.CompressFormat.WEBP, quality, it) }
            "bmp" -> bmp(flatten(b), out)
            "ico" -> ico(b, out)
            "tiff", "gif", "jp2" -> { val t = work.temp("png"); t.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }; try { Ffmpeg.run(listOf("-y", "-i", t.path) + (if (to == "tiff") listOf("-compression_algo", "deflate") else if (to == "gif") listOf("-filter_complex", "split[a][b];[a]palettegen[p];[b][p]paletteuse") else emptyList()) + listOf("-frames:v", "1", out.path), 0.0, work) } finally { t.delete() } }
            else -> fail("OmniFile can't write ${Formats[to].label} pictures.")
        }
        if (out.length() == 0L) fail("The picture couldn't be written.")
    }

    private fun bmp(b: Bitmap, out: File) {
        val row = (b.width * 3 + 3) / 4 * 4; val size = 54 + row.toLong() * b.height
        out.outputStream().buffered(1 shl 16).use { o ->
            val h = ByteBuffer.allocate(54).order(ByteOrder.LITTLE_ENDIAN)
            h.put('B'.code.toByte()).put('M'.code.toByte()).putInt(size.toInt()).putInt(0).putInt(54).putInt(40).putInt(b.width).putInt(b.height).putShort(1).putShort(24).putInt(0).putInt(row * b.height).putInt(2835).putInt(2835).putInt(0).putInt(0)
            o.write(h.array()); val px = IntArray(b.width); val line = ByteArray(row)
            for (y in b.height - 1 downTo 0) { b.getPixels(px, 0, b.width, 0, y, b.width, 1); for (x in px.indices) { line[x * 3] = px[x].toByte(); line[x * 3 + 1] = (px[x] shr 8).toByte(); line[x * 3 + 2] = (px[x] shr 16).toByte() }; o.write(line) }
        }
    }
    private fun ico(b: Bitmap, out: File) {
        val s = 256; val k = s / maxOf(b.width, b.height).toFloat(); val sq = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        Canvas(sq).drawBitmap(b, null, RectF((s - b.width * k) / 2, (s - b.height * k) / 2, (s + b.width * k) / 2, (s + b.height * k) / 2), Paint(Paint.FILTER_BITMAP_FLAG))
        val png = ByteArrayOutputStream().also { sq.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        val h = ByteBuffer.allocate(22).order(ByteOrder.LITTLE_ENDIAN); h.putShort(0).putShort(1).putShort(1).put(0).put(0).put(0).put(0).putShort(1).putShort(32).putInt(png.size).putInt(22)
        out.outputStream().use { it.write(h.array()); it.write(png) }
    }

    private val TAGS = listOf(ExifInterface.TAG_DATETIME_ORIGINAL, ExifInterface.TAG_DATETIME, ExifInterface.TAG_MAKE, ExifInterface.TAG_MODEL, ExifInterface.TAG_LENS_MODEL, ExifInterface.TAG_F_NUMBER, ExifInterface.TAG_EXPOSURE_TIME, ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY, ExifInterface.TAG_FOCAL_LENGTH, ExifInterface.TAG_ARTIST, ExifInterface.TAG_COPYRIGHT, ExifInterface.TAG_IMAGE_DESCRIPTION, ExifInterface.TAG_SOFTWARE)
    private val GPS = listOf(ExifInterface.TAG_GPS_LATITUDE, ExifInterface.TAG_GPS_LATITUDE_REF, ExifInterface.TAG_GPS_LONGITUDE, ExifInterface.TAG_GPS_LONGITUDE_REF, ExifInterface.TAG_GPS_ALTITUDE, ExifInterface.TAG_GPS_ALTITUDE_REF)
    /** Carries camera details across a conversion. The picture is already upright, so orientation is reset. */
    fun copyExif(from: File, to: File, gps: Boolean = true) { runCatching { val a = ExifInterface(from); val b = ExifInterface(to); (TAGS + if (gps) GPS else emptyList()).forEach { t -> a.getAttribute(t)?.let { b.setAttribute(t, it) } }; b.setAttribute(ExifInterface.TAG_ORIENTATION, "1"); b.saveAttributes() } }
    fun exif(f: File): List<Pair<String, String>> = runCatching { val e = ExifInterface(f); (TAGS.mapNotNull { t -> e.getAttribute(t)?.takeIf { it.isNotBlank() }?.let { t.replace(Regex("([a-z])([A-Z])"), "$1 $2") to it } }) + (e.latLong?.let { listOf("Location" to "%.5f, %.5f".format(java.util.Locale.US, it[0], it[1])) } ?: emptyList()) }.getOrDefault(emptyList())
    fun editExif(f: File, values: Map<String, String?>) { val e = ExifInterface(f); values.forEach { (k, v) -> e.setAttribute(k, v) }; e.saveAttributes() }

    /** Makes a larger file honestly: more pixels and top quality, then optional padding in a comment the format allows. */
    fun enlarge(src: File, format: String, targetBytes: Long, out: File, work: Work): String {
        var bmp = decode(src, format, 0, work); val to = Formats.byExtension(out.name)?.id ?: "jpg"; encode(bmp, to, 100, out, work)
        var note = "Saved at top quality"
        while (out.length() < targetBytes * .8 && bmp.width.toLong() * bmp.height < 40_000_000) { work.check(); bmp = Bitmap.createScaledBitmap(bmp, (bmp.width * 1.25f).toInt(), (bmp.height * 1.25f).toInt(), true); val t = work.temp(to); encode(bmp, to, 100, t, work); if (t.length() > targetBytes) { t.delete(); break }; t.copyTo(out, true); t.delete(); note = "Enlarged to ${bmp.width} × ${bmp.height} at top quality. This adds pixels, not detail" }
        val pad = targetBytes - out.length()
        if (pad > 8 && to == "jpg") { padJpeg(out, pad); note += ", with ${formatSize(pad)} of empty comment data" }
        if (out.length() < targetBytes * .95) fail("This picture can only reach ${formatSize(out.length())} as ${to.uppercase()}. Going further would mean adding junk data that isn't valid in the format.")
        return note
    }
    private fun padJpeg(f: File, bytes: Long) {
        val b = f.readBytes(); f.outputStream().buffered().use { o -> o.write(b, 0, 2); var left = bytes; while (left > 4) { val n = minOf(left - 4, 65000L).toInt(); o.write(0xFF); o.write(0xFE); o.write((n + 2) shr 8); o.write((n + 2) and 255); o.write(ByteArray(n) { 32 }); left -= n + 4 }; o.write(b, 2, b.size - 2) }
    }
    val EXIF_OUT = setOf("jpg", "png", "webp")

    /** Colour adjustments, each from -100 to 100, as one matrix. Blur, sharpness and vignette are separate passes. */
    fun matrix(light: Int, contrast: Int, colour: Int, warmth: Int, tint: Int, extra: ColorMatrix? = null): ColorMatrix {
        val m = ColorMatrix(); m.setSaturation(1 + colour / 100f)
        val c = 1 + contrast / 125f; val t = 128 * (1 - c) + light * 1.1f
        m.postConcat(ColorMatrix(floatArrayOf(c, 0f, 0f, 0f, t, 0f, c, 0f, 0f, t, 0f, 0f, c, 0f, t, 0f, 0f, 0f, 1f, 0f)))
        val w = warmth / 100f; val g = tint / 100f
        m.postConcat(ColorMatrix(floatArrayOf(1 + .18f * w, 0f, 0f, 0f, 0f, 0f, 1 - .12f * g + .02f * w, 0f, 0f, 0f, 0f, 0f, 1 - .2f * w + .05f * g, 0f, 0f, 0f, 0f, 0f, 1f, 0f)))
        extra?.let { m.postConcat(it) }
        return m
    }
    /** Lifts or lowers only the dark or bright parts of a picture. */
    fun tones(b: Bitmap, highlights: Int, shadows: Int): Bitmap {
        if (highlights == 0 && shadows == 0) return b
        val lut = IntArray(256) { i -> val x = i / 255f; val sh = (1 - x) * (1 - x) * (1 - x) * x.coerceAtMost(.25f) * 4 * shadows * .75f; val hi = x * x * x * highlights * .7f; (i + sh * 1.2f + hi).toInt().coerceIn(0, 255) }
        return eachRow(b) { px -> for (i in px.indices) { val p = px[i]; val r = (p shr 16) and 255; val g = (p shr 8) and 255; val bl = p and 255; val y = (r * 77 + g * 151 + bl * 28) shr 8; val k = if (y == 0) 1f else (lut[y].toFloat() / y).coerceAtMost(4f); val d = (lut[y] - y * k).toInt(); px[i] = (p and -0x1000000) or ((r * k + d).toInt().coerceIn(0, 255) shl 16) or ((g * k + d).toInt().coerceIn(0, 255) shl 8) or (bl * k + d).toInt().coerceIn(0, 255) } }
    }
    private inline fun eachRow(b: Bitmap, f: (IntArray) -> Unit): Bitmap { val o = b.copy(Bitmap.Config.ARGB_8888, true); val px = IntArray(b.width); for (y in 0 until b.height) { o.getPixels(px, 0, b.width, 0, y, b.width, 1); f(px); o.setPixels(px, 0, b.width, 0, y, b.width, 1) }; return o }

    /** Three box passes, close to a Gaussian, at a cost that does not grow with the radius. */
    fun blur(b: Bitmap, radius: Float): Bitmap = bands(b, radius.toInt() * 2 + 2) { blurPart(it, radius) }
    /** Runs a filter over a large picture in strips, so it never needs the whole picture in memory twice. Strips overlap by the filter's reach, so no seam shows. */
    private fun bands(b: Bitmap, reach: Int, f: (Bitmap) -> Bitmap): Bitmap { if (b.width.toLong() * b.height < 14_000_000) return f(b)
        val out = Bitmap.createBitmap(b.width, b.height, Bitmap.Config.ARGB_8888); val step = maxOf(reach * 2, 8_000_000 / b.width).coerceAtLeast(64); var y = 0; val px = IntArray(b.width)
        while (y < b.height) { val top = maxOf(0, y - reach); val end = minOf(b.height, y + step); val low = minOf(b.height, end + reach); val r = f(Bitmap.createBitmap(b, 0, top, b.width, low - top)); for (k in y until end) { r.getPixels(px, 0, b.width, 0, k - top, b.width, 1); out.setPixels(px, 0, b.width, 0, k, b.width, 1) }; r.recycle(); y = end }
        return out }
    private fun blurPart(b: Bitmap, radius: Float): Bitmap {
        val r = radius.toInt(); if (r < 1) return b.copy(Bitmap.Config.ARGB_8888, false); val w = b.width; val h = b.height; val a = IntArray(w * h); b.getPixels(a, 0, w, 0, 0, w, h); val t = IntArray(w * h); val n = 2 * r + 1
        fun pass(src: IntArray, dst: IntArray, len: Int, lines: Int, step: Int, stride: Int) { for (l in 0 until lines) { val o = l * stride; var sa = 0; var sr = 0; var sg = 0; var sb = 0
            for (i in -r..r) { val p = src[o + i.coerceIn(0, len - 1) * step]; sa += p ushr 24; sr += (p shr 16) and 255; sg += (p shr 8) and 255; sb += p and 255 }
            for (i in 0 until len) { dst[o + i * step] = ((sa / n) shl 24) or ((sr / n) shl 16) or ((sg / n) shl 8) or (sb / n); val q = src[o + (i - r).coerceAtLeast(0) * step]; val p = src[o + (i + r + 1).coerceAtMost(len - 1) * step]; sa += (p ushr 24) - (q ushr 24); sr += ((p shr 16) and 255) - ((q shr 16) and 255); sg += ((p shr 8) and 255) - ((q shr 8) and 255); sb += (p and 255) - (q and 255) } } }
        repeat(2) { pass(a, t, w, h, 1, w); pass(t, a, h, w, w, 1) }
        return Bitmap.createBitmap(a, w, h, Bitmap.Config.ARGB_8888)
    }
    fun sharpen(b: Bitmap, amount: Int): Bitmap = if (amount <= 0) b else bands(b, (maxOf(1f, b.width / 1400f)).toInt() * 2 + 2) { sharpenPart(it, amount) }
    private fun sharpenPart(b: Bitmap, amount: Int): Bitmap {
        val k = amount / 100f * 1.6f; val w = b.width; val h = b.height; val s = IntArray(w * h); b.getPixels(s, 0, w, 0, 0, w, h); val bl = IntArray(w * h); blurPart(b, maxOf(1f, w / 1400f)).getPixels(bl, 0, w, 0, 0, w, h)
        for (i in s.indices) { val p = s[i]; val q = bl[i]; fun ch(sh: Int): Int { val a = (p shr sh) and 255; return (a + (a - ((q shr sh) and 255)) * k).toInt().coerceIn(0, 255) }; s[i] = (p and -0x1000000) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0) }
        return Bitmap.createBitmap(s, w, h, Bitmap.Config.ARGB_8888)
    }
    fun perspective(b: Bitmap, corners: FloatArray): Bitmap {
        fun d(i: Int, j: Int) = Math.hypot((corners[i * 2] - corners[j * 2]).toDouble(), (corners[i * 2 + 1] - corners[j * 2 + 1]).toDouble()).toFloat()
        val w = maxOf(d(0, 1), d(3, 2)).toInt().coerceAtLeast(8); val h = maxOf(d(0, 3), d(1, 2)).toInt().coerceAtLeast(8)
        val m = Matrix().apply { setPolyToPoly(corners, 0, floatArrayOf(0f, 0f, w.toFloat(), 0f, w.toFloat(), h.toFloat(), 0f, h.toFloat()), 0, 4) }
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { Canvas(it).drawBitmap(b, m, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)) }
    }
}
