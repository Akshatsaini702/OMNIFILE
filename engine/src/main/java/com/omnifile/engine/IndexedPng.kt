package com.omnifile.engine

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream

/** Pictures with few colours, stored as few colours. Works on plain ARGB pixels, so it can be tested anywhere. */
object IndexedPng {
    private fun norm(p: Int) = if (p ushr 24 == 0) 0 else p
    /** The picture's own colours when there are at most [max] of them, otherwise null. */
    fun exact(px: IntArray, max: Int): IntArray? { val s = LinkedHashSet<Int>(); var last = 1; for (q in px) { val p = norm(q); if (p == last) continue; last = p; if (s.add(p) && s.size > max) return null }; return s.toIntArray() }

    private class Bin(var n: Long = 0, var a: Long = 0, var r: Long = 0, var g: Long = 0, var b: Long = 0) { fun ch(i: Int) = (when (i) { 0 -> a; 1 -> r; 2 -> g; else -> b } / n).toInt() }
    private fun key(p: Int) = (p ushr 28 shl 15) or ((p shr 19 and 31) shl 10) or ((p shr 11 and 31) shl 5) or (p shr 3 and 31)
    /** Median cut: splits the busiest, widest group of colours until there are [max]. */
    fun reduce(px: IntArray, max: Int): IntArray { exact(px, max)?.let { return it }
        val bins = HashMap<Int, Bin>(); for (q in px) { val p = norm(q); bins.getOrPut(key(p)) { Bin() }.let { it.n++; it.a += p ushr 24; it.r += p shr 16 and 255; it.g += p shr 8 and 255; it.b += p and 255 } }
        val boxes = arrayListOf<List<Bin>>(bins.values.toList()); fun wide(b: List<Bin>, i: Int) = b.maxOf { it.ch(i) } - b.minOf { it.ch(i) }
        while (boxes.size < max) { val x = boxes.filter { it.size > 1 }.maxByOrNull { b -> (0..3).maxOf { wide(b, it) } * Math.sqrt(b.sumOf { it.n }.toDouble()) } ?: break; val ch = (0..3).maxByOrNull { wide(x, it) }!!; val s = x.sortedBy { it.ch(ch) }; val half = s.sumOf { it.n } / 2; var n = 0L; var cut = 0; while (cut < s.size - 1 && n + s[cut].n <= half) n += s[cut++].n; cut = cut.coerceIn(1, s.size - 1); boxes.remove(x); boxes.add(s.subList(0, cut)); boxes.add(s.subList(cut, s.size)) }
        return boxes.map { b -> val n = b.sumOf { it.n }; fun m(f: (Bin) -> Long): Int { var s = 0L; for (x in b) s += f(x); return (s / n).toInt() }; val a = m { it.a }; val r = m { it.r }; val g = m { it.g }; val bl = m { it.b }; norm((a shl 24) or (r shl 16) or (g shl 8) or bl) }.distinct().toIntArray() }

    /** An indexed PNG with the smallest bit depth that holds [colours]. */
    fun png(px: IntArray, w: Int, h: Int, colours: IntArray): ByteArray {
        val pal = colours.sortedBy { it ushr 24 }.toIntArray(); val index = HashMap<Int, Int>(); pal.forEachIndexed { i, c -> index[c] = i }; val cache = HashMap<Int, Int>()
        fun near(p: Int): Int = index[p] ?: cache.getOrPut(p) { var best = 0; var d = Int.MAX_VALUE; for (i in pal.indices) { val c = pal[i]; val a = (c ushr 24) - (p ushr 24); val r = (c shr 16 and 255) - (p shr 16 and 255); val g = (c shr 8 and 255) - (p shr 8 and 255); val b = (c and 255) - (p and 255); val e = a * a * 3 + r * r * 2 + g * g * 4 + b * b; if (e < d) { d = e; best = i } }; best }
        val bits = when { pal.size <= 2 -> 1; pal.size <= 4 -> 2; pal.size <= 16 -> 4; else -> 8 }; val row = (w * bits + 7) / 8; val raw = ByteArray((row + 1) * h)
        for (y in 0 until h) { val o = y * (row + 1) + 1; for (x in 0 until w) { val i = near(norm(px[y * w + x])); val bit = x * bits; raw[o + bit / 8] = (raw[o + bit / 8].toInt() or (i shl (8 - bits - bit % 8))).toByte() } }
        val out = ByteArrayOutputStream(); out.write(byteArrayOf(-119, 80, 78, 71, 13, 10, 26, 10))
        fun chunk(t: String, b: ByteArray) { val n = t.toByteArray(Charsets.US_ASCII); out.write(ByteBuffer.allocate(4).putInt(b.size).array()); out.write(n); out.write(b); out.write(ByteBuffer.allocate(4).putInt(CRC32().apply { update(n); update(b) }.value.toInt()).array()) }
        chunk("IHDR", ByteBuffer.allocate(13).putInt(w).putInt(h).put(bits.toByte()).put(3).put(0).put(0).put(0).array())
        chunk("PLTE", ByteArray(pal.size * 3) { val c = pal[it / 3]; (c shr (16 - 8 * (it % 3))).toByte() }); val clear = pal.count { it ushr 24 < 255 }; if (clear > 0) chunk("tRNS", ByteArray(clear) { (pal[it] ushr 24).toByte() })
        val z = ByteArrayOutputStream(); val d = Deflater(9); DeflaterOutputStream(z, d).use { it.write(raw) }; d.end(); chunk("IDAT", z.toByteArray()); chunk("IEND", ByteArray(0)); return out.toByteArray()
    }
}
