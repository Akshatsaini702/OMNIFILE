package com.omnifile.engine

import org.w3c.dom.Document
import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.transform.OutputKeys
import javax.xml.transform.TransformerFactory
import javax.xml.transform.dom.DOMSource
import javax.xml.transform.stream.StreamResult

const val NS_W = "http://schemas.openxmlformats.org/wordprocessingml/2006/main"
const val NS_A = "http://schemas.openxmlformats.org/drawingml/2006/main"
const val NS_P = "http://schemas.openxmlformats.org/presentationml/2006/main"
const val NS_R = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
const val NS_REL = "http://schemas.openxmlformats.org/package/2006/relationships"
const val NS_WP = "http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing"
const val NS_PIC = "http://schemas.openxmlformats.org/drawingml/2006/picture"
const val NS_XML = "http://www.w3.org/XML/1998/namespace"

object Xml {
    private val factory get() = DocumentBuilderFactory.newInstance().apply {
        isNamespaceAware = true; isExpandEntityReferences = false
        runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
        runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
    }
    fun parse(b: ByteArray): Document {
        // Android's parser ignores the feature flags above, so document types are refused here too, however far down or encoded they are.
        if (hasDoctype(b)) fail("This document contains a definition OmniFile doesn't accept for safety.")
        return factory.newDocumentBuilder().parse(ByteArrayInputStream(b))
    }
    /** Looks at everything before the first element. A start that never reaches one is refused as well. */
    internal fun hasDoctype(b: ByteArray): Boolean {
        val cs = when { b.size > 1 && b[0] == 0xFE.toByte() && b[1] == 0xFF.toByte() || b.size > 1 && b[0] == 0.toByte() -> Charsets.UTF_16BE; b.size > 1 && b[0] == 0xFF.toByte() && b[1] == 0xFE.toByte() || b.size > 1 && b[1] == 0.toByte() -> Charsets.UTF_16LE; else -> Charsets.ISO_8859_1 }
        val s = String(b, 0, minOf(b.size, 400_000), cs); var i = 0
        while (true) { val k = s.indexOf('<', i); if (k < 0 || k + 1 >= s.length) return b.size > 400_000
            when { s.startsWith("<!--", k) -> { val e = s.indexOf("-->", k); if (e < 0) return true; i = e + 3 }; s[k + 1] == '?' -> { val e = s.indexOf("?>", k); if (e < 0) return true; i = e + 2 }; s[k + 1] == '!' -> return true; else -> return false } }
    }
    fun write(d: Document): ByteArray {
        val o = ByteArrayOutputStream()
        TransformerFactory.newInstance().newTransformer().apply {
            setOutputProperty(OutputKeys.ENCODING, "UTF-8"); setOutputProperty(OutputKeys.STANDALONE, "yes")
        }.transform(DOMSource(d), StreamResult(o))
        return o.toByteArray()
    }
}

fun Node.elements(): List<Element> { val l = ArrayList<Element>(); var c = firstChild; while (c != null) { if (c is Element) l.add(c); c = c.nextSibling }; return l }
fun Node.els(local: String): List<Element> = elements().filter { it.localName == local }
fun Node.el(local: String): Element? { var c = firstChild; while (c != null) { if (c is Element && c.localName == local) return c; c = c.nextSibling }; return null }
fun Node.path(vararg p: String): Element? { var n: Node? = this; for (s in p) n = n?.el(s); return n as? Element }
fun Element.deep(local: String): List<Element> { val nl = getElementsByTagNameNS("*", local); return List(nl.length) { nl.item(it) as Element } }
/** Attribute by local name, whichever prefix the writer used. */
fun Element.att(local: String): String? {
    if (hasAttribute(local)) return getAttribute(local)
    val a = attributes
    for (i in 0 until a.length) { val x = a.item(i); if ((x.localName ?: x.nodeName.substringAfter(':')) == local) return x.nodeValue }
    return null
}
fun Element.make(ns: String, q: String, vararg attrs: Pair<String, String>): Element {
    val e = ownerDocument.createElementNS(ns, q)
    attrs.forEach { (k, v) -> if (k.startsWith("w:")) e.setAttributeNS(NS_W, k, v) else if (k.startsWith("r:")) e.setAttributeNS(NS_R, k, v) else e.setAttribute(k, v) }
    return e
}
fun Element.add(ns: String, q: String, vararg attrs: Pair<String, String>): Element = make(ns, q, *attrs).also { appendChild(it) }
/** Reads at most [limit] bytes, counting what really comes out, because a zip entry can lie about its size. */
fun java.io.InputStream.readCapped(limit: Long): ByteArray { val o = ByteArrayOutputStream(); val b = ByteArray(1 shl 16); var n = 0L; while (true) { val k = read(b); if (k < 0) break; n += k; if (n > limit) fail("This file unpacks to more than ${formatSize(limit)}, so OmniFile won't open it."); o.write(b, 0, k) }; return o.toByteArray() }
fun Node.detach() { parentNode?.removeChild(this) }

/** An Office file held as its parts. Parts that are never touched are written back byte for byte. */
class OpcPackage private constructor(private val parts: LinkedHashMap<String, ByteArray>) {
    private val docs = HashMap<String, Document>()
    val names get() = parts.keys.toList()
    fun has(p: String) = p in parts
    fun bytes(p: String): ByteArray? = docs[p]?.let { Xml.write(it) } ?: parts[p]
    fun raw(p: String): ByteArray? = parts[p]
    fun put(p: String, b: ByteArray) { docs.remove(p); parts[p] = b }
    fun remove(p: String) { docs.remove(p); parts.remove(p) }
    /** The live tree of a part. Changes to it are saved. */
    fun dom(p: String): Document = docs.getOrPut(p) { Xml.parse(parts[p] ?: fail("This file is damaged: $p is missing.")) }
    /** A read-only look that does not mark the part as changed. */
    fun peek(p: String): Document? = docs[p] ?: parts[p]?.let { b -> peeked.getOrPut(p) { Xml.parse(b) } }
    private val peeked = HashMap<String, Document>()

    fun relsPath(p: String) = p.substringBeforeLast('/', "").let { if (it.isEmpty()) "" else "$it/" } + "_rels/" + p.substringAfterLast('/') + ".rels"
    data class Rel(val id: String, val type: String, val target: String, val external: Boolean)
    fun rels(p: String): List<Rel> = peek(relsPath(p))?.documentElement?.els("Relationship").orEmpty().map {
        val ext = it.getAttribute("TargetMode") == "External"
        Rel(it.getAttribute("Id"), it.getAttribute("Type").substringAfterLast('/'), if (ext) it.getAttribute("Target") else resolve(p, it.getAttribute("Target")), ext)
    }
    private fun resolve(from: String, t: String): String {
        if (t.startsWith("/")) return t.drop(1)
        val s = ArrayDeque(from.split('/').dropLast(1))
        t.split('/').forEach { if (it == "..") s.removeLastOrNull() else if (it != ".") s.addLast(it) }
        return s.joinToString("/")
    }
    fun addRel(p: String, type: String, target: String, external: Boolean = false): String {
        val rp = relsPath(p)
        if (rp !in parts) parts[rp] = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="$NS_REL"/>""".toByteArray()
        peeked.remove(rp)
        val root = dom(rp).documentElement
        val used = root.els("Relationship").map { it.getAttribute("Id") }.toSet()
        var i = used.size + 1; while ("rId$i" in used) i++
        root.add(NS_REL, "Relationship", "Id" to "rId$i", "Type" to "$NS_R/$type", "Target" to target).also { if (external) it.setAttribute("TargetMode", "External") }
        return "rId$i"
    }
    fun removeRel(p: String, id: String) { val rp = relsPath(p); peeked.remove(rp); if (rp in parts) dom(rp).documentElement.els("Relationship").filter { it.getAttribute("Id") == id }.forEach { it.detach() } }
    fun contentType(part: String, type: String) {
        val r = dom("[Content_Types].xml").documentElement
        if (r.els("Override").none { it.getAttribute("PartName") == "/$part" }) r.add(r.namespaceURI, "Override", "PartName" to "/$part", "ContentType" to type)
    }
    fun removeContentType(part: String) = dom("[Content_Types].xml").documentElement.els("Override").filter { it.getAttribute("PartName") == "/$part" }.forEach { it.detach() }
    fun defaultType(ext: String, type: String) {
        val r = dom("[Content_Types].xml").documentElement
        if (r.els("Default").none { it.getAttribute("Extension").equals(ext, true) }) r.insertBefore(r.make(r.namespaceURI, "Default", "Extension" to ext, "ContentType" to type), r.firstChild)
    }
    fun addImage(dir: String, bytes: ByteArray, ext: String): String {
        var i = 1; while ("$dir/media/omni$i.$ext" in parts) i++
        defaultType(ext, if (ext == "png") "image/png" else "image/jpeg")
        return "$dir/media/omni$i.$ext".also { parts[it] = bytes }
    }
    fun freeName(prefix: String, suffix: String): String { var i = 1; while ("$prefix$i$suffix" in parts) i++; return "$prefix$i$suffix" }

    fun save(out: File, level: Int = 6) {
        val tmp = File(out.parentFile, out.name + ".part")
        ZipOutputStream(tmp.outputStream().buffered()).use { z -> z.setLevel(level)
            parts.keys.sortedBy { if (it == "[Content_Types].xml") 0 else 1 }.forEach { n -> z.putNextEntry(ZipEntry(n)); z.write(bytes(n)!!); z.closeEntry() }
        }
        if (!tmp.renameTo(out)) { tmp.copyTo(out, true); tmp.delete() }
    }

    companion object {
        /** Small enough to hold in memory on this phone, whatever the file claims. Tests lower it. */
        @JvmField var limit = minOf(400_000_000L, Runtime.getRuntime().maxMemory() * 6 / 10)
        fun open(f: File): OpcPackage {
            val m = LinkedHashMap<String, ByteArray>(); var total = 0L
            try {
                ZipFile(f).use { z ->
                    for (e in z.entries()) {
                        if (e.isDirectory) continue
                        if (m.size >= 20_000) fail("This document has too many parts to be genuine, so OmniFile won't open it.")
                        val b = z.getInputStream(e).use { it.readCapped(limit - total) }; total += b.size
                        m[e.name.removePrefix("/")] = b
                    }
                }
            } catch (e: java.util.zip.ZipException) {
                val h = f.inputStream().use { i -> ByteArray(8).also { i.read(it) } }
                if (h[0] == 0xD0.toByte() && h[1] == 0xCF.toByte()) throw NeedsPassword("This Office file is encrypted. OmniFile can't open encrypted Word and PowerPoint files yet.")
                fail("This file is damaged and can't be opened.", e)
            }
            return OpcPackage(m)
        }
        fun of(vararg p: Pair<String, String>) = OpcPackage(LinkedHashMap<String, ByteArray>().apply { p.forEach { put(it.first, it.second.toByteArray()) } })
    }
}
