package com.omnifile.engine

import com.tom_roush.pdfbox.cos.*
import com.tom_roush.pdfbox.pdmodel.PDDocument
import java.io.ByteArrayOutputStream
import java.util.zip.Inflater

/**
 * Looks at what is really left on each page of a damaged PDF. A page whose drawing is gone still opens, as an empty sheet,
 * so "every page opens" says nothing about whether anything was saved.
 */
internal object PdfHealth {
    enum class State { FINE, PART, GONE }
    /** One state per page. A page that was always blank counts as fine. */
    fun pages(d: PDDocument): List<State> = d.pages.map { p -> runCatching { page(p.cosObject) }.getOrDefault(State.GONE) }

    /** Like [pages], and replaces each damaged drawing by the part that can still be read, so nothing later trips over the rest. */
    fun mend(d: PDDocument): List<State> = d.pages.map { p -> val ink = ByteArrayOutputStream(); val s = runCatching { page(p.cosObject, ink) }.getOrDefault(State.GONE)
        if (s != State.FINE) { val b = if (s == State.GONE) ByteArray(0) else ink.toByteArray(); val c = d.document.createCOSStream(); c.createOutputStream(COSName.FLATE_DECODE).use { it.write(b) }; p.cosObject.setItem(COSName.CONTENTS, c) }; s }

    private fun page(p: COSDictionary, ink: ByteArrayOutputStream = ByteArrayOutputStream()): State {
        val item = p.getItem(COSName.CONTENTS) ?: return State.FINE
        val parts: List<COSBase?> = when (val c = p.getDictionaryObject(COSName.CONTENTS)) { null -> listOf(null); is COSArray -> List(c.size()) { c.getObject(it) }; else -> listOf(c) }
        if (item is COSNull) return State.FINE
        var hurt = false
        for (x in parts) { if (x !is COSStream) { hurt = true; continue }; val (all, whole) = read(x); val bytes = if (whole) all else all.copyOf(all.indexOfLast { it == 10.toByte() || it == 13.toByte() } + 1); ink.write(bytes); ink.write('\n'.code); if (!whole) hurt = true }
        return if (!hurt) State.FINE else if (DRAWS.containsMatchIn(String(ink.toByteArray(), Charsets.ISO_8859_1))) State.PART else State.GONE
    }
    /** Operators that put something on the paper: text, pictures, fills and lines. */
    private val DRAWS = Regex("(?<=[\\s)\\]>])(Tj|TJ|'|\"|Do|f\\*?|F|S|s|B\\*?|b\\*?|sh|EI)(?=\\s|$)")

    /** What a stream still holds, and whether it is whole. PdfBox quietly returns the part it can read, so this one is strict. */
    private fun read(s: COSStream): Pair<ByteArray, Boolean> {
        var b = s.createRawInputStream().use { it.readBytes() }; var whole = b.isNotEmpty() || s.getInt(COSName.LENGTH, 0) == 0
        val names = when (val f = s.getDictionaryObject(COSName.FILTER)) { null -> emptyList(); is COSArray -> List(f.size()) { (f.getObject(it) as? COSName)?.name ?: "" }; is COSName -> listOf(f.name); else -> emptyList() }
        for ((i, n) in names.withIndex()) when (n) {
            "FlateDecode", "Fl" -> { val r = inflate(b); b = r.first; whole = whole && r.second }
            "ASCII85Decode", "A85" -> b = ascii85(b)
            // Anything rarer is left to PdfBox, from the start.
            else -> return runCatching { s.createInputStream().use { it.readBytes() } to true }.getOrDefault(ByteArray(0) to false).also { if (i > 0 && it.first.isEmpty()) return it.first to false }
        }
        return b to whole
    }
    private fun inflate(b: ByteArray): Pair<ByteArray, Boolean> { val z = Inflater(); val o = ByteArrayOutputStream(); val t = ByteArray(1 shl 14)
        return try { z.setInput(b); while (!z.finished()) { val n = z.inflate(t); if (n == 0) break; o.write(t, 0, n); if (o.size() > 200_000_000) break }; o.toByteArray() to z.finished() } catch (e: java.util.zip.DataFormatException) { o.toByteArray() to false } finally { z.end() } }
    private fun ascii85(b: ByteArray): ByteArray { val o = ByteArrayOutputStream(); val q = LongArray(5); var n = 0
        for (x in b) { val c = x.toInt() and 255; if (c == '~'.code) break; if (c == 'z'.code && n == 0) { repeat(4) { o.write(0) }; continue }; if (c < 33 || c > 117) continue
            q[n++] = (c - 33).toLong(); if (n == 5) { val v = q.fold(0L) { a, k -> a * 85 + k }; for (k in 3 downTo 0) o.write((v shr (8 * k)).toInt()); n = 0 } }
        if (n > 1) { for (k in n until 5) q[k] = 84; val v = q.fold(0L) { a, k -> a * 85 + k }; for (k in 0 until n - 1) o.write((v shr (8 * (3 - k))).toInt()) }
        return o.toByteArray() }

    /** What to tell the person, or null when nothing at all could be saved. */
    fun report(s: List<State>): String? { val gone = s.indices.filter { s[it] == State.GONE }.map { it + 1 }; val part = s.indices.filter { s[it] == State.PART }.map { it + 1 }
        if (gone.isNotEmpty() && gone.size == s.size) return null
        if (gone.isEmpty() && part.isEmpty()) return "The file was rebuilt. No missing content was found."
        return listOfNotNull("The file was rebuilt, but not everything could be saved.", if (gone.isEmpty()) null else "${list(gone)} ${if (gone.size == 1) "is" else "are"} blank, because the contents were destroyed.", if (part.isEmpty()) null else "${list(part)} may be missing some content.").joinToString(" ") }
    /** Page 2. Pages 1, 3 to 5 and 9. Long lists are cut short. */
    private fun list(p: List<Int>): String { val runs = ArrayList<IntRange>(); p.forEach { n -> if (runs.isNotEmpty() && runs.last().last == n - 1) runs[runs.lastIndex] = runs.last().first..n else runs.add(n..n) }
        val t = runs.take(8).flatMap { if (it.last - it.first == 1) listOf("${it.first}", "${it.last}") else listOf(if (it.first == it.last) "${it.first}" else "${it.first} to ${it.last}") }; val more = runs.size > 8
        return (if (p.size == 1) "Page " else "Pages ") + if (more) t.joinToString(", ") + " and others" else if (t.size == 1) t[0] else t.dropLast(1).joinToString(", ") + " and " + t.last() }
}
