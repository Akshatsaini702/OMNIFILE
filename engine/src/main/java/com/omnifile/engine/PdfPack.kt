package com.omnifile.engine

import com.tom_roush.pdfbox.cos.*
import com.tom_roush.pdfbox.pdfwriter.COSWriter
import com.tom_roush.pdfbox.pdmodel.PDDocument
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.security.MessageDigest
import java.util.IdentityHashMap
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream
import java.util.zip.InflaterInputStream

/**
 * Writes a PDF as small as its contents allow without changing them: only objects still in use, identical fonts and
 * pictures stored once, streams compressed at full effort, and everything else packed into object streams (PDF 1.5).
 */
object PdfPack {
    private fun real(b: COSBase?) = PdfTree.real(b)
    private val LENGTH = COSName.LENGTH; private const val BIG = 48_000_000L

    fun write(d: PDDocument, out: File, work: Work, tiny: Boolean = false) {
        if (d.isEncrypted) fail("A protected PDF can't be repacked.")
        val trailer = d.document.trailer; val root = real(trailer.getItem(COSName.ROOT)) as? COSDictionary ?: fail("This PDF is damaged. Try Repair in PDF tools."); val info = (real(trailer.getItem(COSName.INFO)) as? COSDictionary)?.takeIf { it.size() > 0 }
        val same = IdentityHashMap<COSBase, COSBase>(); fun at(b: COSBase?): COSBase? = real(b).let { same[it] ?: it }

        // Every object in use, and how often it is pointed to.
        val count = LinkedHashMap<Any, Int>(); class Id(val o: COSBase) { override fun hashCode() = System.identityHashCode(o); override fun equals(other: Any?) = other is Id && other.o === o }
        fun walk() { count.clear(); val todo = ArrayDeque<COSBase>(); fun see(b: COSBase?) { val x = at(b) ?: return; if (x !is COSDictionary && x !is COSArray) return; val k = Id(x); val n = count[k] ?: 0; count[k] = n + 1; if (n == 0) todo.add(x) }
            see(root); info?.let { see(it) }
            while (todo.isNotEmpty()) { val x = todo.removeFirst(); if (x is COSDictionary) x.keySet().forEach { k -> if (!(x is COSStream && k == LENGTH)) see(x.getItem(k)) } else if (x is COSArray) for (i in 0 until x.size()) see(x.get(i)) } }
        walk(); work.progress(.1f, "Finding duplicates")

        val digest = IdentityHashMap<COSStream, String>(); fun hash(s: COSStream) = digest.getOrPut(s) { val md = MessageDigest.getInstance("SHA-256"); s.createRawInputStream().use { i -> val b = ByteArray(1 shl 16); while (true) { val n = i.read(b); if (n < 0) break; md.update(b, 0, n) } }; md.digest().joinToString("") { "%02x".format(it) } }
        fun shape(b: COSBase?, depth: Int): String = when (val x = at(b)) { null -> "null"; is COSStream -> "s${System.identityHashCode(x)}"; is COSDictionary -> if (depth > 4) "d${System.identityHashCode(x)}" else x.keySet().sortedBy { it.name }.joinToString("", "<", ">") { "${it.name}=" + shape(x.getItem(it), depth + 1) + ";" }; is COSArray -> if (depth > 4 || x.size() > 4000) "a${System.identityHashCode(x)}" else (0 until x.size()).joinToString(",", "[", "]") { shape(x.get(it), depth + 1) }; is COSString -> "(" + x.toHexString() + ")"; is COSName -> "/" + x.name; else -> x.toString() }
        for (round in 0..2) { work.check(); val by = HashMap<String, COSStream>(); var found = false
            count.keys.map { (it as Id).o }.filterIsInstance<COSStream>().forEach { s -> val key = hash(s) + s.keySet().filter { it != LENGTH }.sortedBy { it.name }.joinToString(";") { it.name + "=" + shape(s.getItem(it), 0) }; val o = by.getOrPut(key) { s }; if (o !== s) { same[s] = o; found = true } }
            if (!found) break; walk() }

        val num = LinkedHashMap<Any, Int>(); var next = 1; val loose = ArrayList<COSBase>(); val streams = ArrayList<COSStream>()
        count.forEach { (k, n) -> val x = (k as Id).o; val own = x is COSStream || n > 1 || x === root || x === info || x is COSDictionary && !x.isDirect; if (own) { num[k] = next++; if (x is COSStream) streams.add(x) else loose.add(x) } }

        fun put(o: OutputStream, t: String) = o.write(t.toByteArray(Charsets.ISO_8859_1))
        fun value(o: OutputStream, b: COSBase?, body: Boolean = false, skip: Set<COSName> = emptySet(), extra: String = "") { val x = at(b)
            if (!body && x != null) num[Id(x)]?.let { put(o, "$it 0 R"); return }
            when (x) { null, is COSNull -> put(o, "null"); is COSName -> x.writePDF(o); is COSString -> COSWriter.writeString(x, o); is COSInteger -> x.writePDF(o); is COSFloat -> x.writePDF(o); is COSBoolean -> x.writePDF(o)
                is COSDictionary -> { put(o, "<<"); x.keySet().filter { it !in skip }.forEach { k -> val t = ByteArrayOutputStream(); value(t, x.getItem(k)); k.writePDF(o); val v = t.toByteArray(); if (v.isNotEmpty() && v[0].toInt().toChar() !in "/(<[") o.write(32); o.write(v) }; put(o, "$extra>>") }
                is COSArray -> { put(o, "["); for (i in 0 until x.size()) { if (i > 0) o.write(32); value(o, x.get(i)) }; put(o, "]") }
                else -> put(o, "null") } }

        val total = next + (loose.size + 399) / 400 + 1; val type = IntArray(total); val a = LongArray(total); val c = IntArray(total); val tmp = File(out.parentFile, out.name + ".part")
        try {
            var pos = 0L; tmp.outputStream().buffered(1 shl 16).use { raw -> val o = object : OutputStream() { override fun write(b: Int) { raw.write(b); pos++ }; override fun write(b: ByteArray, off: Int, len: Int) { raw.write(b, off, len); pos += len } }
                put(o, "%PDF-${if (d.version > 1.5f) d.version else 1.5f}\n"); o.write(byteArrayOf('%'.code.toByte(), -30, -29, -49, -45, 10))
                streams.forEachIndexed { i, s -> work.progress(.15f + .75f * i / streams.size, "Packing"); val n = num.getValue(Id(s)); type[n] = 1; a[n] = pos; val (body, flate) = pack(s)
                    put(o, "$n 0 obj"); value(o, s, true, if (flate) setOf(LENGTH, COSName.FILTER, COSName.DECODE_PARMS, COSName.getPDFName("DL")) else setOf(LENGTH), (if (flate) "/Filter/FlateDecode" + parms(s, ::value) else "") + "/Length ${body.size}"); put(o, "stream\n"); o.write(body); put(o, "\nendstream endobj\n") }
                loose.chunked(400).forEach { group -> val n = next++; val head = StringBuilder(); val body = ByteArrayOutputStream(); group.forEachIndexed { i, x -> val id = num.getValue(Id(x)); type[id] = 2; a[id] = n.toLong(); c[id] = i; head.append("$id ${body.size()} "); value(body, x, true); body.write(10) }
                    val z = deflate(head.toString().toByteArray() + body.toByteArray()); type[n] = 1; a[n] = pos; put(o, "$n 0 obj<</Type/ObjStm/N ${group.size}/First ${head.length}/Filter/FlateDecode/Length ${z.size}>>stream\n"); o.write(z); put(o, "\nendstream endobj\n") }
                val n = next++; type[n] = 1; a[n] = pos; val start = pos; val w = if (pos < 1L shl 16) 2 else if (pos < 1L shl 24) 3 else if (pos < 1L shl 32) 4 else 5; val t = ByteArrayOutputStream()
                for (i in 0 until n + 1) { t.write(type[i]); for (k in w - 1 downTo 0) t.write((a[i] shr (8 * k)).toInt() and 255); val g = if (i == 0) 65535 else c[i]; t.write(g shr 8); t.write(g and 255) }
                val z = deflate(t.toByteArray()); put(o, "$n 0 obj<</Type/XRef/Size ${n + 1}/W[1 $w 2]/Root ${num[Id(root)]} 0 R" + (info?.let { "/Info ${num[Id(it)]} 0 R" } ?: "")); if (!tiny) (real(trailer.getItem(COSName.ID)) as? COSArray)?.let { put(o, "/ID"); value(o, it) }
                put(o, "/Filter/FlateDecode/Length ${z.size}>>stream\n"); o.write(z); put(o, "\nendstream endobj\nstartxref\n$start\n%%EOF\n") }
            if (out.exists()) out.delete(); if (!tmp.renameTo(out)) tmp.copyTo(out, true)
        } finally { tmp.delete() }
    }
    private fun deflate(b: ByteArray): ByteArray { val z = Deflater(9); val o = ByteArrayOutputStream(b.size / 2 + 64); DeflaterOutputStream(o, z).use { it.write(b) }; z.end(); return o.toByteArray() }
    private fun parms(s: COSStream, value: (OutputStream, COSBase?, Boolean, Set<COSName>, String) -> Unit): String { var p = real(s.getItem(COSName.DECODE_PARMS)); if (p is COSArray) p = if (p.size() > 0) real(p.get(0)) else null; if (p !is COSDictionary) return ""; val o = ByteArrayOutputStream(); value(o, p, false, emptySet(), ""); return "/DecodeParms" + o.toByteArray().toString(Charsets.ISO_8859_1).let { if (it[0] == '<') it else " $it" } }
    /** The stream's bytes, and whether they are now plain Flate. Anything that doesn't get smaller is left exactly as it was. */
    private fun pack(s: COSStream): Pair<ByteArray, Boolean> {
        val raw = s.createRawInputStream().use { it.readBytes() }; var f = real(s.getItem(COSName.FILTER)); if (f is COSArray) f = if (f.size() == 1) real(f.get(0)) else if (f.size() == 0) null else return raw to false
        if (raw.size > BIG) return raw to false
        val plain = when { f == null -> raw; f == COSName.FLATE_DECODE || f == COSName.FLATE_DECODE_ABBREVIATION -> try { InflaterInputStream(ByteArrayInputStream(raw)).use { it.readCapped(BIG * 2) } } catch (e: Exception) { return raw to false }; else -> return raw to false }
        val z = deflate(plain); return if (z.size + (if (f == null) 20 else 0) < raw.size) z to true else raw to false
    }
}
