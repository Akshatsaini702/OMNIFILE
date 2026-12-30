package com.omnifile.engine

import com.tom_roush.pdfbox.cos.*
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageTree
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineNode
import java.util.Collections
import java.util.IdentityHashMap

/**
 * Changes which pages a PDF has without rebuilding the rest of it, so bookmarks, form fields, links and layers stay.
 * Whatever belonged only to a removed page is taken out as well: a deleted page must not live on inside the file.
 */
object PdfTree {
    internal fun real(b: COSBase?): COSBase? { var x = b; var n = 0; while (x is COSObject && n++ < 20) x = x.getObject(); return x }
    internal fun <T> identity(): MutableSet<T> = Collections.newSetFromMap(IdentityHashMap())
    private fun name(s: String) = COSName.getPDFName(s)
    private fun COSDictionary.arr(k: COSName) = real(getItem(k)) as? COSArray
    private fun COSDictionary.dic(k: COSName) = real(getItem(k)) as? COSDictionary
    private fun COSArray.all(): List<COSBase?> = (0 until size()).map { real(get(it)) }

    /** Puts [pages] of the open document in this order. A page may repeat; -1 is a new blank page. Returns what had to be left out. */
    fun arrange(d: PDDocument, pages: List<Int>, rotate: Map<Int, Int>): String {
        val all = d.pages.toList(); val rot = all.map { it.rotation }; val target = destinations(d)
        all.forEach { p -> listOf(COSName.RESOURCES, COSName.MEDIA_BOX, COSName.CROP_BOX, COSName.ROTATE).forEach { k -> if (p.cosObject.getItem(k) == null) PDPageTree.getInheritableAttribute(p.cosObject, k)?.let { p.cosObject.setItem(k, it) } } }
        val used = identity<COSDictionary>(); val kids = ArrayList<COSDictionary>()
        pages.forEachIndexed { k, i ->
            val p = if (i < 0) PDPage(kids.lastOrNull()?.let { PDPage(it).mediaBox } ?: PDRectangle.A4).apply { resources = com.tom_roush.pdfbox.pdmodel.PDResources() }.cosObject else { val s = all[i].cosObject; if (used.add(s)) s else twin(s) }
            if (i >= 0) rotate[k]?.let { p.setInt(COSName.ROTATE, ((rot[i] + it) % 360 + 360) % 360) }
            kids.add(p)
        }
        val root = COSDictionary(); val list = COSArray(); root.setItem(COSName.TYPE, COSName.PAGES); root.setItem(COSName.KIDS, list); root.setInt(COSName.COUNT, kids.size); kids.forEach { list.add(it); it.setItem(COSName.PARENT, root) }
        val cat = d.documentCatalog.cosObject; cat.setItem(COSName.PAGES, root)
        val gone = all.map { it.cosObject }.filter { it !in used }; if (gone.isEmpty()) return ""
        val deadPages = identity<COSBase>().apply { addAll(gone) }; val dead = identity<COSBase>(); gone.forEach { g -> g.arr(COSName.ANNOTS)?.all()?.forEach { a -> if (a is COSDictionary) dead.add(a) } }
        val before = fieldCount(cat); eachField(cat) { f -> if (f.dic(COSName.P)?.let { it in deadPages } == true) dead.add(f) }
        val marks = pruneOutline(cat) { target[it]?.let { p -> p in deadPages } == true }
        // Tags describe text, including text on the pages that are leaving.
        val tagged = cat.getItem(name("StructTreeRoot")) != null; cat.removeItem(name("StructTreeRoot")); cat.removeItem(name("MarkInfo"))
        sweep(cat, deadPages, dead); tidyFields(cat); val lost = before - fieldCount(cat)
        return listOfNotNull(if (lost > 0) "$lost form field${if (lost == 1) "" else "s"}" else null, if (marks > 0) "$marks bookmark${if (marks == 1) "" else "s"}" else null, if (tagged) "the accessibility tags" else null).let { if (it.isEmpty()) "" else "Left out with the removed pages: ${it.joinToString()}." }
    }
    /** A second copy of a page. Form fields stay with the first, because a field can't be in two places by accident. */
    private fun twin(s: COSDictionary): COSDictionary { val c = COSDictionary(s); listOf("StructParents", "B", "PieceInfo").forEach { c.removeItem(name(it)) }
        val a = s.arr(COSName.ANNOTS); if (a != null) { val n = COSArray(); a.all().filterIsInstance<COSDictionary>().filter { it.getNameAsString(COSName.SUBTYPE) != "Widget" }.forEach { x -> n.add(COSDictionary(x).apply { setItem(COSName.P, c); listOf("Popup", "IRT", "StructParent").forEach { removeItem(name(it)) } }) }; c.setItem(COSName.ANNOTS, n) }
        return c }
    private fun destinations(d: PDDocument): Map<COSDictionary, COSDictionary> { val m = IdentityHashMap<COSDictionary, COSDictionary>()
        fun walk(n: PDOutlineNode, l: Int) { var i: PDOutlineItem? = n.firstChild; while (i != null && m.size < 50_000) { val x = i; if (m.containsKey(x.cosObject)) return; runCatching { x.findDestinationPage(d)?.cosObject }.getOrNull()?.let { m[x.cosObject] = it }; if (l < 32) walk(x, l + 1); i = x.nextSibling } }
        runCatching { d.documentCatalog.documentOutline?.let { walk(it, 0) } }; return m }

    /** Removes bookmarks that [drop] names, keeping any children that still lead somewhere. Returns how many went. */
    private fun pruneOutline(cat: COSDictionary, drop: (COSDictionary) -> Boolean): Int { val root = cat.dic(name("Outlines")) ?: return 0; var n = 0; val seen = identity<COSBase>()
        fun visit(p: COSDictionary, level: Int): Int { val kids = ArrayList<COSDictionary>(); var c = p.dic(COSName.FIRST); while (c != null && seen.add(c)) { kids.add(c); c = c.dic(COSName.NEXT) }
            val keep = kids.filter { k -> val inner = if (level < 40) visit(k, level + 1) else 0; if (!drop(k)) true else { n++; k.removeItem(COSName.DEST); k.removeItem(COSName.A); inner > 0 } }
            if (keep.isEmpty()) { listOf(COSName.FIRST, COSName.LAST, COSName.COUNT).forEach { p.removeItem(it) }; return 0 }
            val closed = p.getInt(COSName.COUNT, 0) < 0 && p !== root; p.setItem(COSName.FIRST, keep.first()); p.setItem(COSName.LAST, keep.last())
            keep.forEachIndexed { i, k -> k.setItem(COSName.PARENT, p); if (i > 0) k.setItem(COSName.PREV, keep[i - 1]) else k.removeItem(COSName.PREV); if (i < keep.lastIndex) k.setItem(COSName.NEXT, keep[i + 1]) else k.removeItem(COSName.NEXT) }
            val shown = keep.sumOf { 1 + maxOf(0, it.getInt(COSName.COUNT, 0)) }; p.setInt(COSName.COUNT, if (closed) -shown else shown); return keep.size }
        if (visit(root, 0) == 0) cat.removeItem(name("Outlines")); return n }

    /** Cuts every link to something that is leaving, wherever in the document it is. */
    private fun sweep(root: COSBase, pages: Set<COSBase>, others: Set<COSBase>) { val seen = identity<COSBase>(); val todo = ArrayDeque<COSBase>(); todo.add(root)
        while (todo.isNotEmpty()) { val x = todo.removeLast(); if (!seen.add(x)) continue
            if (x is COSDictionary) x.keySet().toList().forEach { k -> val v = real(x.getItem(k)); if (v != null) { if (v in pages || v in others) x.removeItem(k) else if (v is COSDictionary || v is COSArray) todo.add(v) } }
            else if (x is COSArray) { var i = 0; while (i < x.size()) { val v = real(x.get(i)); if (v != null && v in others) { x.remove(i); continue }; if (v != null && v in pages) x.set(i, COSNull.NULL) else if (v is COSDictionary || v is COSArray) todo.add(v); i++ } } } }

    private fun eachField(cat: COSDictionary, f: (COSDictionary) -> Unit) { val seen = identity<COSBase>(); fun go(a: COSArray?) { a?.all()?.forEach { x -> if (x is COSDictionary && seen.add(x)) { f(x); go(x.arr(COSName.KIDS)) } } }; go(cat.dic(COSName.ACRO_FORM)?.arr(COSName.FIELDS)) }
    private fun fieldCount(cat: COSDictionary): Int { var n = 0; eachField(cat) { if (it.getItem(COSName.T) != null && it.arr(COSName.KIDS)?.all()?.any { k -> (k as? COSDictionary)?.getItem(COSName.T) != null } != true) n++ }; return n }
    /** Fields whose every box has gone are gone too; an empty form is removed. */
    private fun tidyFields(cat: COSDictionary) { val form = cat.dic(COSName.ACRO_FORM) ?: return; val seen = identity<COSBase>()
        fun go(a: COSArray) { var i = 0; while (i < a.size()) { val x = real(a.get(i)) as? COSDictionary; val k = x?.arr(COSName.KIDS); if (x != null && k != null && seen.add(x)) { go(k); if (k.size() == 0) { a.remove(i); continue } }; i++ } }
        val fs = form.arr(COSName.FIELDS); if (fs != null) go(fs); if (fs == null || fs.size() == 0) cat.removeItem(COSName.ACRO_FORM) else form.arr(name("CO"))?.let { co -> val live = identity<COSBase>(); eachField(cat) { live.add(it) }; var i = 0; while (i < co.size()) if (real(co.get(i)) in live) i++ else co.remove(i) } }

    /** What sits on these pages besides their drawing, collected before a redaction flattens them. */
    class Leaving(internal val annots: MutableSet<COSBase>, internal val target: Map<COSDictionary, COSDictionary>, internal val pages: Set<COSBase>, internal val number: Map<COSBase, Int>)
    fun leaving(d: PDDocument, pages: Set<Int>, covered: (Int, PDRectangle) -> Boolean): Leaving { val cat = d.documentCatalog.cosObject; val dead = identity<COSBase>(); val ps = identity<COSBase>(); val num = IdentityHashMap<COSBase, Int>(); val hidden = identity<COSBase>()
        d.pages.forEachIndexed { i, p -> num[p.cosObject] = i; val an = p.cosObject.arr(COSName.ANNOTS)?.all()?.filterIsInstance<COSDictionary>().orEmpty()
            if (i in pages) { ps.add(p.cosObject); an.forEach { a -> dead.add(a); (real(a.getItem(COSName.RECT)) as? COSArray)?.let { r -> if (runCatching { covered(i, PDRectangle(r)) }.getOrDefault(true)) hidden.add(a) } } } else an.filter { it.getNameAsString(COSName.SUBTYPE) == "FileAttachment" }.forEach { dead.add(it) } }
        // A covered field may show the same value on another page, so the whole field leaves, not just this box.
        fun all(f: COSDictionary, take: Boolean): Boolean { val kids = f.arr(COSName.KIDS)?.all()?.filterIsInstance<COSDictionary>().orEmpty(); val isField = f.getItem(COSName.T) != null; var hit = f in hidden; kids.forEach { if (it.getItem(COSName.T) == null && it in hidden) hit = true }; val t = take || hit && (isField || kids.isEmpty()); if (t) dead.add(f); kids.forEach { all(it, t && it.getItem(COSName.T) == null || take) }; return hit }
        cat.dic(COSName.ACRO_FORM)?.arr(COSName.FIELDS)?.all()?.filterIsInstance<COSDictionary>()?.forEach { all(it, false) }
        return Leaving(dead, destinations(d), ps, num) }
    /** Removes everything about redacted pages that isn't part of their picture. */
    fun scrub(d: PDDocument, l: Leaving, words: Set<String>) { val cat = d.documentCatalog.cosObject
        listOf("StructTreeRoot", "MarkInfo", "Metadata", "PieceInfo", "AF", "AA", "OpenAction", "SpiderInfo").forEach { cat.removeItem(name(it)) }; cat.dic(name("Names"))?.let { n -> listOf("EmbeddedFiles", "JavaScript", "AlternatePresentations").forEach { n.removeItem(name(it)) } }
        cat.dic(COSName.ACRO_FORM)?.removeItem(name("XFA")); d.document.trailer.removeItem(COSName.INFO); d.documentInformation = com.tom_roush.pdfbox.pdmodel.PDDocumentInformation()
        d.pages.forEach { p -> listOf("PieceInfo", "Metadata", "AF", "AA").forEach { p.cosObject.removeItem(name(it)) }; if (p.cosObject in l.pages) listOf("B", "StructParents", "Thumb").forEach { p.cosObject.removeItem(name(it)) } }
        sweep(cat, emptySet(), l.annots); tidyFields(cat)
        val seen = identity<COSBase>(); fun titles(p: COSDictionary, level: Int) { var c = p.dic(COSName.FIRST); while (c != null && seen.add(c)) { val pg = l.target[c]; val t = c.getString(COSName.TITLE).orEmpty().lowercase(); if (pg != null && pg in l.pages || words.any { it in t }) c.setString(COSName.TITLE, pg?.let { l.number[it] }?.let { "Page ${it + 1}" } ?: "Bookmark"); if (level < 40) titles(c, level + 1); c = c.dic(COSName.NEXT) } }
        cat.dic(name("Outlines"))?.let { titles(it, 0) } }
    /** Every piece of text stored outside the page drawings: titles, field values, links, notes. */
    fun loose(d: PDDocument): Sequence<String> = sequence { val seen = identity<COSBase>(); val todo = ArrayDeque<COSBase>(); todo.add(d.document.trailer)
        while (todo.isNotEmpty()) { val x = todo.removeLast(); if (!seen.add(x)) continue; val vs = if (x is COSDictionary) x.keySet().toList().map { real(x.getItem(it)) } else if (x is COSArray) x.all() else emptyList(); vs.forEach { v -> if (v is COSString) yield(v.string) else if (v is COSDictionary || v is COSArray) todo.add(v) } } }
}
