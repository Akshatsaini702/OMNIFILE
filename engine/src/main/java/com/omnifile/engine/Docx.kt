package com.omnifile.engine

import org.w3c.dom.Element
import java.io.File

data class TextStyle(
    val bold: Boolean = false, val italic: Boolean = false, val underline: Boolean = false, val strike: Boolean = false,
    val size: Float = 11f, val color: Int? = null, val highlight: Int? = null, val font: String? = null, val link: String? = null,
    val vertical: Int = 0, // 1 superscript, -1 subscript
)
class DocImage(val part: String, val widthPt: Float, val heightPt: Float)
class Run(val text: String, val style: TextStyle, val image: DocImage? = null, val source: Element? = null)
enum class Align { START, CENTER, END, JUSTIFY }
enum class ListKind { NONE, BULLET, NUMBER }
class Para(
    val runs: List<Run>, val align: Align = Align.START, val heading: Int = 0, val list: ListKind = ListKind.NONE, val level: Int = 0,
    val before: Float = 0f, val after: Float = 8f, val line: Float = 1.08f, val pageBreak: Boolean = false, val number: Int = 0,
) {
    val text get() = runs.joinToString("") { it.text }
}
sealed class Block { abstract val node: Element }
class ParaBlock(override val node: Element, val para: Para) : Block()
class Cell(val node: Element, val paras: List<ParaBlock>, val span: Int, val fill: Int?) { val text get() = paras.joinToString("\n") { it.para.text } }
class TableBlock(override val node: Element, val rows: List<List<Cell>>, val widths: List<Float>) : Block()
class PageSetup(var width: Float = 595f, var height: Float = 842f, var top: Float = 72f, var right: Float = 72f, var bottom: Float = 72f, var left: Float = 72f)

/** A Word document edited in place. Only the paragraphs a person changes are rewritten; everything else stays as Word saved it. */
class Docx private constructor(val pkg: OpcPackage) {
    private val main = "word/document.xml"
    private val doc = pkg.dom(main)
    val body: Element = doc.documentElement.el("body") ?: fail("This Word file has no body text.")
    private val rels = pkg.rels(main).associateBy { it.id }.toMutableMap()
    private val styles = Styles()
    private val bulletNums = HashMap<String, Boolean>()
    init {
        pkg.peek("word/numbering.xml")?.documentElement?.let { r ->
            val abs = r.els("abstractNum").associate { a -> a.att("abstractNumId") to (a.els("lvl").firstOrNull()?.el("numFmt")?.att("val") == "bullet") }
            r.els("num").forEach { n -> bulletNums[n.att("numId") ?: ""] = abs[n.el("abstractNumId")?.att("val")] ?: true }
        }
    }

    val blocks: List<Block> get() { counters.clear(); return readBlocks(body) }
    private val counters = HashMap<String, Int>()

    private fun readBlocks(parent: Element): List<Block> = parent.elements().flatMap { e ->
        when (e.localName) {
            "p" -> listOf(ParaBlock(e, readPara(e)))
            "tbl" -> listOf(readTable(e))
            "sdt" -> e.el("sdtContent")?.let { readBlocks(it) }.orEmpty()
            else -> emptyList()
        }
    }

    private fun readTable(t: Element): TableBlock {
        val widths = t.el("tblGrid")?.els("gridCol").orEmpty().map { (it.att("w")?.toFloatOrNull() ?: 1440f) / 20f }
        return TableBlock(t, t.els("tr").map { r ->
            r.els("tc").map { c ->
                val pr = c.el("tcPr")
                Cell(c, readBlocks(c).filterIsInstance<ParaBlock>(), pr?.el("gridSpan")?.att("val")?.toIntOrNull() ?: 1, pr?.el("shd")?.att("fill")?.let(::hex))
            }
        }, widths)
    }

    private fun readPara(p: Element): Para {
        val pr = p.el("pPr"); val sid = pr?.el("pStyle")?.att("val")
        val base = styles.para(sid)
        val num = pr?.el("numPr") ?: styles.numPr(sid)
        val numId = num?.el("numId")?.att("val"); val lvl = num?.el("ilvl")?.att("val")?.toIntOrNull() ?: 0
        val kind = if (numId == null || numId == "0") ListKind.NONE else if (bulletNums[numId] != false) ListKind.BULLET else ListKind.NUMBER
        val n = if (kind == ListKind.NUMBER) { val k = "$numId/$lvl"; counters.keys.removeAll { it.startsWith("$numId/") && it.substringAfter('/').toInt() > lvl }; (counters[k] ?: 0).plus(1).also { counters[k] = it } } else 0
        val runs = ArrayList<Run>()
        fun walk(e: Element, link: String?) {
            for (c in e.elements()) when (c.localName) {
                "r" -> readRun(c, base, link, runs)
                "hyperlink" -> walk(c, c.getAttributeNS(NS_R, "id").takeIf { it.isNotEmpty() }?.let { rels[it]?.target } ?: c.att("anchor")?.let { "#$it" })
                "ins", "smartTag", "sdtContent", "fldSimple" -> walk(c, link)
                "sdt" -> c.el("sdtContent")?.let { walk(it, link) }
            }
        }
        walk(p, null)
        val sp = pr?.el("spacing"); val bs = styles.spacing(sid)
        fun tw(k: String, d: Float) = (sp?.att(k) ?: bs[k])?.toFloatOrNull()?.div(20f) ?: d
        val lineRule = sp?.att("lineRule") ?: bs["lineRule"]
        val line = (sp?.att("line") ?: bs["line"])?.toFloatOrNull()?.let { if (lineRule == null || lineRule == "auto") it / 240f else 1.15f } ?: 1f
        val jc = pr?.el("jc")?.att("val") ?: styles.jc(sid)
        return Para(runs, when (jc) { "center" -> Align.CENTER; "right", "end" -> Align.END; "both", "distribute" -> Align.JUSTIFY; else -> Align.START },
            styles.heading(sid), kind, lvl, tw("before", 0f), tw("after", 0f), line.coerceIn(.8f, 3f), pr?.el("pageBreakBefore") != null, n)
    }

    private fun readRun(r: Element, base: TextStyle, link: String?, out: MutableList<Run>) {
        val st = styles.apply(styles.apply(base, r.path("rPr", "rStyle")?.att("val")?.let { styles.rPr(it) }), r.el("rPr")).copy(link = link)
        val sb = StringBuilder()
        fun flush() { if (sb.isNotEmpty()) { out.add(Run(sb.toString(), st, null, r)); sb.clear() } }
        for (c in r.elements()) when (c.localName) {
            "t" -> sb.append(c.textContent)
            "tab" -> sb.append('\t')
            "br", "cr" -> sb.append(if (c.att("type") == "page") '\u000C' else '\u2028')
            "noBreakHyphen" -> sb.append('\u2011')
            "drawing", "pict", "object" -> {
                flush()
                val id = c.deep("blip").firstOrNull()?.getAttributeNS(NS_R, "embed") ?: c.deep("imagedata").firstOrNull()?.getAttributeNS(NS_R, "id")
                val ext = c.deep("extent").firstOrNull()
                val part = rels[id]?.target
                out.add(Run("\uFFFC", st, if (part != null && pkg.has(part)) DocImage(part, (ext?.att("cx")?.toFloatOrNull() ?: 2540000f) / 12700f, (ext?.att("cy")?.toFloatOrNull() ?: 1905000f) / 12700f) else null, r))
            }
        }
        flush()
    }

    // ----- writing

    /** Replaces [old] paragraphs with [new]. A null source makes a fresh paragraph that copies the style of the one above it. */
    fun replace(old: List<ParaBlock>, new: List<Pair<Element?, Para>>) {
        if (old.isEmpty()) return
        val anchor = old.last().node.nextSibling; val parent = old.first().node.parentNode
        val before = old.associate { it.node to it.para }
        val used = HashSet<Element>(); var last: Element? = null
        val result = new.map { (src, para) ->
            val same = src != null && used.add(src)
            val el = when {
                same && before[src]?.let { equal(it, para) } == true -> src!!
                same -> src!!.also { write(it, para) }
                else -> (src ?: last)?.let { it.cloneNode(false) as Element }.let { it ?: doc.createElementNS(NS_W, "w:p") }.also { n ->
                    while (n.attributes.length > 0) n.removeAttributeNode(n.attributes.item(0) as org.w3c.dom.Attr)
                    (src ?: last)?.el("pPr")?.let { pp -> n.appendChild(pp.cloneNode(true)); n.path("pPr", "sectPr")?.detach() }
                    write(n, para)
                }
            }
            last = el; el
        }
        old.forEach { it.node.detach() }
        result.forEach { if (anchor != null) parent.insertBefore(it, anchor) else parent.appendChild(it) }
    }

    private fun equal(a: Para, b: Para): Boolean = a.align == b.align && a.heading == b.heading && a.list == b.list && a.level == b.level && merged(a) == merged(b)
    private fun merged(p: Para): List<Pair<String, TextStyle>> { val o = ArrayList<Pair<String, TextStyle>>(); p.runs.forEach { r -> if (r.text.isEmpty()) return@forEach; if (o.isNotEmpty() && o.last().second == r.style && r.image == null) o[o.lastIndex] = o.last().first + r.text to r.style else o.add(r.text to r.style) }; return o }

    fun setCell(c: Cell, text: String) {
        val lines = text.split('\n')
        val st = c.paras.firstOrNull()?.para?.runs?.firstOrNull()?.style ?: TextStyle()
        if (c.paras.isEmpty()) lines.forEach { write(c.node.add(NS_W, "w:p"), Para(listOf(Run(it, st)))) }
        else replace(c.paras, lines.mapIndexed { i, l -> c.paras.getOrNull(i).let { p -> p?.node to Para(listOf(Run(l, p?.para?.runs?.firstOrNull()?.style ?: st)), p?.para?.align ?: Align.START, p?.para?.heading ?: 0) } })
    }

    private fun write(p: Element, para: Para) {
        val pr = p.el("pPr") ?: p.make(NS_W, "w:pPr").also { p.insertBefore(it, p.firstChild) }
        val old = readPara(p)
        if (old.heading != para.heading) {
            pr.el("pStyle")?.detach()
            styles.idFor(para.heading)?.let { id -> pr.insertBefore(pr.make(NS_W, "w:pStyle", "w:val" to id), pr.firstChild) }
        }
        if (old.list != para.list || old.level != para.level) {
            pr.el("numPr")?.detach()
            if (para.list != ListKind.NONE) { val n = pr.make(NS_W, "w:numPr"); n.add(NS_W, "w:ilvl", "w:val" to "${para.level}"); n.add(NS_W, "w:numId", "w:val" to numId(para.list == ListKind.BULLET)); ordered(pr, n) }
            else if (styles.numPr(pr.el("pStyle")?.att("val")) != null) { val n = pr.make(NS_W, "w:numPr"); n.add(NS_W, "w:numId", "w:val" to "0"); ordered(pr, n) }
        }
        if (old.align != para.align) {
            pr.el("jc")?.detach()
            ordered(pr, pr.make(NS_W, "w:jc", "w:val" to when (para.align) { Align.START -> "left"; Align.CENTER -> "center"; Align.END -> "right"; Align.JUSTIFY -> "both" }))
        }
        val base = styles.para(pr.el("pStyle")?.att("val"))
        val keep = p.elements().filter { it.localName in setOf("bookmarkStart", "bookmarkEnd", "commentRangeStart", "commentRangeEnd") }
        p.elements().filter { it !== pr }.forEach { it.detach() }
        keep.filter { it.localName.endsWith("Start") }.forEach { p.appendChild(it) }
        para.runs.forEach { r -> if (r.text.isNotEmpty()) writeRun(p, r, base) }
        keep.filter { it.localName.endsWith("End") }.forEach { p.appendChild(it) }
    }

    private fun writeRun(p: Element, r: Run, base: TextStyle) {
        if (r.text == "\uFFFC") { r.source?.let { p.appendChild(it) }; return }
        var host = p
        r.style.link?.let { url ->
            host = p.add(NS_W, "w:hyperlink")
            if (url.startsWith("#")) host.setAttributeNS(NS_W, "w:anchor", url.drop(1))
            else host.setAttributeNS(NS_R, "r:id", rels.values.firstOrNull { it.external && it.target == url }?.id ?: pkg.addRel(main, "hyperlink", url, true).also { rels[it] = OpcPackage.Rel(it, "hyperlink", url, true) })
        }
        val e = host.add(NS_W, "w:r")
        val src = r.source?.el("rPr")
        val pr = (src?.cloneNode(true) as? Element)?.also { e.appendChild(it) } ?: e.add(NS_W, "w:rPr")
        val now = styles.apply(styles.apply(base, pr.el("rStyle")?.att("val")?.let { styles.rPr(it) }), pr); val want = r.style
        fun set(name: String, vararg a: Pair<String, String>) { pr.els(name).forEach { it.detach() }; orderedRun(pr, pr.make(NS_W, "w:$name", *a)) }
        fun toggle(name: String, a: Boolean, b: Boolean) { if (a != b) set(name, "w:val" to if (b) "1" else "0") }
        toggle("b", now.bold, want.bold); toggle("i", now.italic, want.italic); toggle("strike", now.strike, want.strike)
        if (now.underline != want.underline) set("u", "w:val" to if (want.underline) "single" else "none")
        if (now.size != want.size) { set("sz", "w:val" to "${(want.size * 2).toInt()}"); set("szCs", "w:val" to "${(want.size * 2).toInt()}") }
        if (now.color != want.color) set("color", "w:val" to (want.color?.let { "%06X".format(it and 0xffffff) } ?: "auto"))
        if (now.highlight != want.highlight) { pr.els("highlight").forEach { it.detach() }; if (want.highlight == null) pr.els("shd").forEach { it.detach() } else set("shd", "w:val" to "clear", "w:color" to "auto", "w:fill" to "%06X".format(want.highlight and 0xffffff)) }
        if (now.font != want.font && want.font != null) set("rFonts", "w:ascii" to want.font, "w:hAnsi" to want.font, "w:cs" to want.font)
        if (now.vertical != want.vertical) set("vertAlign", "w:val" to when (want.vertical) { 1 -> "superscript"; -1 -> "subscript"; else -> "baseline" })
        if (pr.firstChild == null) pr.detach()
        val sb = StringBuilder()
        fun flush() { if (sb.isNotEmpty()) { val t = e.add(NS_W, "w:t"); t.setAttributeNS(NS_XML, "xml:space", "preserve"); t.textContent = sb.toString(); sb.clear() } }
        r.text.forEach { ch -> when (ch) { '\t' -> { flush(); e.add(NS_W, "w:tab") }; '\u2028' -> { flush(); e.add(NS_W, "w:br") }; '\u000C' -> { flush(); e.add(NS_W, "w:br", "w:type" to "page") }; else -> if (ch >= ' ') sb.append(ch) } }
        flush()
    }

    private val pOrder = listOf("pStyle", "keepNext", "keepLines", "pageBreakBefore", "framePr", "widowControl", "numPr", "suppressLineNumbers", "pBdr", "shd", "tabs", "suppressAutoHyphens", "kinsoku", "wordWrap", "overflowPunct", "topLinePunct", "autoSpaceDE", "autoSpaceDN", "bidi", "adjustRightInd", "snapToGrid", "spacing", "ind", "contextualSpacing", "mirrorIndents", "suppressOverlap", "jc", "textDirection", "textAlignment", "textboxTightWrap", "outlineLvl", "divId", "cnfStyle", "rPr", "sectPr", "pPrChange")
    private val rOrder = listOf("rStyle", "rFonts", "b", "bCs", "i", "iCs", "caps", "smallCaps", "strike", "dstrike", "outline", "shadow", "emboss", "imprint", "noProof", "snapToGrid", "vanish", "webHidden", "color", "spacing", "w", "kern", "position", "sz", "szCs", "highlight", "u", "effect", "bdr", "shd", "fitText", "vertAlign", "rtl", "cs", "em", "lang")
    private fun insertOrdered(parent: Element, child: Element, order: List<String>) { val k = order.indexOf(child.localName); val next = parent.elements().firstOrNull { order.indexOf(it.localName) > k }; if (next != null) parent.insertBefore(child, next) else parent.appendChild(child) }
    private fun ordered(p: Element, c: Element) = insertOrdered(p, c, pOrder)
    private fun orderedRun(p: Element, c: Element) = insertOrdered(p, c, rOrder)

    private fun numId(bullet: Boolean): String {
        bulletNums.entries.firstOrNull { it.value == bullet }?.let { return it.key }
        val part = "word/numbering.xml"
        if (!pkg.has(part)) {
            pkg.put(part, """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><w:numbering xmlns:w="$NS_W"/>""".toByteArray())
            pkg.contentType(part, "application/vnd.openxmlformats-officedocument.wordprocessingml.numbering+xml"); pkg.addRel(main, "numbering", "numbering.xml")
        }
        val root = pkg.dom(part).documentElement
        val a = (root.els("abstractNum").mapNotNull { it.att("abstractNumId")?.toIntOrNull() }.maxOrNull() ?: 0) + 1
        val n = (root.els("num").mapNotNull { it.att("numId")?.toIntOrNull() }.maxOrNull() ?: 0) + 1
        val abs = root.make(NS_W, "w:abstractNum", "w:abstractNumId" to "$a"); abs.add(NS_W, "w:multiLevelType", "w:val" to "hybridMultilevel")
        repeat(9) { l ->
            val lv = abs.add(NS_W, "w:lvl", "w:ilvl" to "$l"); lv.add(NS_W, "w:start", "w:val" to "1"); lv.add(NS_W, "w:numFmt", "w:val" to if (bullet) "bullet" else "decimal")
            lv.add(NS_W, "w:lvlText", "w:val" to if (bullet) "•" else "%${l + 1}."); lv.add(NS_W, "w:lvlJc", "w:val" to "left")
            lv.add(NS_W, "w:pPr").add(NS_W, "w:ind", "w:left" to "${720 * (l + 1)}", "w:hanging" to "360")
        }
        root.insertBefore(abs, root.els("num").firstOrNull())
        root.add(NS_W, "w:num", "w:numId" to "$n").add(NS_W, "w:abstractNumId", "w:val" to "$a")
        bulletNums["$n"] = bullet
        return "$n"
    }

    /** Adds an empty table after [after], or at the end. */
    fun insertTable(after: Element?, rows: Int, cols: Int) {
        val t = doc.createElementNS(NS_W, "w:tbl"); val pr = t.add(NS_W, "w:tblPr"); pr.add(NS_W, "w:tblW", "w:w" to "5000", "w:type" to "pct")
        val b = pr.add(NS_W, "w:tblBorders"); listOf("top", "left", "bottom", "right", "insideH", "insideV").forEach { b.add(NS_W, "w:$it", "w:val" to "single", "w:sz" to "4", "w:space" to "0", "w:color" to "9AA3AE") }
        val g = t.add(NS_W, "w:tblGrid"); repeat(cols) { g.add(NS_W, "w:gridCol", "w:w" to "${9000 / cols}") }
        repeat(rows) { val r = t.add(NS_W, "w:tr"); repeat(cols) { val c = r.add(NS_W, "w:tc"); c.add(NS_W, "w:tcPr").add(NS_W, "w:tcW", "w:w" to "${9000 / cols}", "w:type" to "dxa"); c.add(NS_W, "w:p") } }
        place(after, t); place(t, doc.createElementNS(NS_W, "w:p"))
    }
    fun addRow(t: TableBlock) { val last = t.node.els("tr").last(); val c = last.cloneNode(true) as Element; c.deep("r").toList().forEach { it.detach() }; t.node.insertBefore(c, last.nextSibling) }
    fun removeRow(t: TableBlock, row: Int) { if (t.rows.size > 1) t.node.els("tr")[row].detach() else t.node.detach() }

    fun insertImage(after: Element?, bytes: ByteArray, ext: String, wPt: Float, hPt: Float) {
        val part = pkg.addImage("word", bytes, ext); val id = pkg.addRel(main, "image", part.removePrefix("word/")); rels[id] = OpcPackage.Rel(id, "image", part, false)
        val cx = "${(wPt * 12700).toLong()}"; val cy = "${(hPt * 12700).toLong()}"; val n = "${System.nanoTime() % 100000 + 1000}"
        val p = doc.createElementNS(NS_W, "w:p")
        val inl = p.add(NS_W, "w:r").add(NS_W, "w:drawing").add(NS_WP, "wp:inline", "distT" to "0", "distB" to "0", "distL" to "0", "distR" to "0")
        inl.add(NS_WP, "wp:extent", "cx" to cx, "cy" to cy); inl.add(NS_WP, "wp:docPr", "id" to n, "name" to "Picture $n")
        val pic = inl.add(NS_A, "a:graphic").add(NS_A, "a:graphicData", "uri" to NS_PIC).add(NS_PIC, "pic:pic")
        pic.add(NS_PIC, "pic:nvPicPr").let { it.add(NS_PIC, "pic:cNvPr", "id" to n, "name" to "Picture $n"); it.add(NS_PIC, "pic:cNvPicPr") }
        pic.add(NS_PIC, "pic:blipFill").let { it.add(NS_A, "a:blip", "r:embed" to id); it.add(NS_A, "a:stretch").add(NS_A, "a:fillRect") }
        pic.add(NS_PIC, "pic:spPr").let { s -> s.add(NS_A, "a:xfrm").let { it.add(NS_A, "a:off", "x" to "0", "y" to "0"); it.add(NS_A, "a:ext", "cx" to cx, "cy" to cy) }; s.add(NS_A, "a:prstGeom", "prst" to "rect").add(NS_A, "a:avLst") }
        place(after, p); place(p, doc.createElementNS(NS_W, "w:p"))
    }
    private fun place(after: Element?, n: Element) { if (after != null) after.parentNode.insertBefore(n, after.nextSibling) else body.insertBefore(n, body.el("sectPr")) }

    val page: PageSetup get() {
        val s = body.el("sectPr") ?: return PageSetup(); val sz = s.el("pgSz"); val m = s.el("pgMar")
        fun f(e: Element?, k: String, d: Float) = e?.att(k)?.toFloatOrNull()?.div(20f) ?: d
        return PageSetup(f(sz, "w", 595f), f(sz, "h", 842f), f(m, "top", 72f), f(m, "right", 72f), f(m, "bottom", 72f), f(m, "left", 72f))
    }
    fun setPage(p: PageSetup) {
        val s = body.el("sectPr") ?: body.add(NS_W, "w:sectPr")
        fun t(v: Float) = "${(v * 20).toInt()}"
        val sz = s.el("pgSz") ?: s.add(NS_W, "w:pgSz"); sz.setAttributeNS(NS_W, "w:w", t(p.width)); sz.setAttributeNS(NS_W, "w:h", t(p.height)); sz.setAttributeNS(NS_W, "w:orient", if (p.width > p.height) "landscape" else "portrait")
        val m = s.el("pgMar") ?: s.add(NS_W, "w:pgMar")
        listOf("top" to p.top, "right" to p.right, "bottom" to p.bottom, "left" to p.left).forEach { (k, v) -> m.setAttributeNS(NS_W, "w:$k", t(v)) }
        listOf("header", "footer", "gutter").forEach { if (m.att(it) == null) m.setAttributeNS(NS_W, "w:$it", if (it == "gutter") "0" else "708") }
    }

    private fun hfPart(kind: String): String? = body.el("sectPr")?.els("${kind}Reference")?.let { l -> l.firstOrNull { it.att("type") == "default" } ?: l.firstOrNull() }?.getAttributeNS(NS_R, "id")?.let { rels[it]?.target }
    /** Text of the page "header" or "footer". */
    fun headerFooter(kind: String): String = hfPart(kind)?.let { pkg.peek(it)?.documentElement }?.els("p").orEmpty().joinToString("\n") { p -> p.deep("t").joinToString("") { it.textContent } }
    fun setHeaderFooter(kind: String, text: String) {
        val tag = if (kind == "header") "hdr" else "ftr"
        val part = hfPart(kind) ?: pkg.freeName("word/$kind", ".xml").also { np ->
            pkg.put(np, """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><w:$tag xmlns:w="$NS_W"/>""".toByteArray())
            pkg.contentType(np, "application/vnd.openxmlformats-officedocument.wordprocessingml.$kind+xml")
            val id = pkg.addRel(main, kind, np.removePrefix("word/")); rels[id] = OpcPackage.Rel(id, kind, np, false)
            val s = body.el("sectPr") ?: body.add(NS_W, "w:sectPr")
            s.insertBefore(s.make(NS_W, "w:${kind}Reference", "w:type" to "default", "r:id" to id), s.firstChild)
        }
        val root = pkg.dom(part).documentElement; root.elements().forEach { it.detach() }
        text.split('\n').forEach { l -> root.add(NS_W, "w:p").add(NS_W, "w:r").add(NS_W, "w:t").textContent = l }
    }

    val comments: List<Pair<String, String>> get() = pkg.peek("word/comments.xml")?.documentElement?.els("comment").orEmpty().map { (it.att("author") ?: "") to it.deep("t").joinToString("") { t -> t.textContent } }

    fun replaceAll(find: String, with: String, ignoreCase: Boolean): Int {
        if (find.isEmpty()) return 0
        var n = 0
        fun visit(bl: List<Block>) { bl.forEach { b -> when (b) {
            is TableBlock -> b.rows.flatten().forEach { visit(it.paras) }
            is ParaBlock -> if (b.para.text.contains(find, ignoreCase)) {
                // Work over the joined text so a match split across runs is still found; it takes the first run's style.
                val runs = b.para.runs; val owner = ArrayList<Int>(); runs.forEachIndexed { i, r -> repeat(r.text.length) { owner.add(i) } }
                val t = b.para.text; val out = Array(runs.size) { StringBuilder() }; var i = 0
                while (i < t.length) if (t.startsWith(find, i, ignoreCase)) { out[owner[i]].append(with); i += find.length; n++ } else { out[owner[i]].append(t[i]); i++ }
                write(b.node, Para(runs.mapIndexed { k, r -> Run(out[k].toString(), r.style, r.image, r.source) }, b.para.align, b.para.heading, b.para.list, b.para.level))
            }
        } } }
        visit(blocks); return n
    }

    fun plainText(): String = buildString {
        fun p(b: ParaBlock) { val q = b.para; if (q.list == ListKind.BULLET) append("• ") else if (q.list == ListKind.NUMBER) append("${q.number}. "); append(q.text.replace("\uFFFC", "").replace('\u2028', '\n').replace('\u000C', '\n')).append('\n') }
        blocks.forEach { b -> when (b) { is ParaBlock -> p(b); is TableBlock -> b.rows.forEach { r -> append(r.joinToString("\t") { it.text.replace('\n', ' ') }).append('\n') } } }
    }

    fun save(f: File) = pkg.save(f)

    private inner class Styles {
        private val root = pkg.peek("word/styles.xml")?.documentElement
        private val map = root?.els("style").orEmpty().associateBy { it.att("styleId") ?: "" }
        private val default = map.values.firstOrNull { it.att("type") == "paragraph" && it.att("default") in setOf("1", "true") }?.att("styleId")
        private val theme = pkg.names.firstOrNull { it.startsWith("word/theme/theme") }?.let { pkg.peek(it) }?.documentElement
        private val themeFont = theme?.deep("minorFont")?.firstOrNull()?.el("latin")?.att("typeface"); private val headFont = theme?.deep("majorFont")?.firstOrNull()?.el("latin")?.att("typeface")
        private val docBase = apply(TextStyle(size = 10f), root?.path("docDefaults", "rPrDefault", "rPr"))
        private val cache = HashMap<String?, TextStyle>()
        private fun chain(id: String?): List<Element> { val l = ArrayList<Element>(); var s = map[id ?: default]; while (s != null && l.size < 12) { l.add(0, s); s = map[s.el("basedOn")?.att("val")] }; return l }
        fun para(id: String?) = cache.getOrPut(id) { chain(id).fold(docBase) { a, s -> apply(a, s.el("rPr")) } }
        fun rPr(id: String) = map[id]?.el("rPr")
        fun numPr(id: String?) = if (id == null) null else chain(id).mapNotNull { it.path("pPr", "numPr") }.lastOrNull()
        fun jc(id: String?) = chain(id).mapNotNull { it.path("pPr", "jc")?.att("val") }.lastOrNull()
        fun spacing(id: String?): Map<String, String> = (listOfNotNull(root?.path("docDefaults", "pPrDefault", "pPr", "spacing")) + chain(id).mapNotNull { it.path("pPr", "spacing") }).fold(emptyMap()) { m, e -> m + listOf("before", "after", "line", "lineRule").mapNotNull { k -> e.att(k)?.let { k to it } } }
        fun heading(id: String?): Int { val n = (map[id ?: return 0]?.el("name")?.att("val") ?: id).lowercase(); return if (n == "title") 10 else Regex("heading ?([1-6])").find(n)?.groupValues?.get(1)?.toInt() ?: 0 }
        fun idFor(h: Int): String? {
            if (h == 0) return null
            map.keys.firstOrNull { heading(it) == h && map[it]?.att("type") == "paragraph" }?.let { return it }
            if (root == null) return null
            val id = if (h == 10) "Title" else "Heading$h"; val r = pkg.dom("word/styles.xml").documentElement
            val s = r.add(NS_W, "w:style", "w:type" to "paragraph", "w:styleId" to id); s.add(NS_W, "w:name", "w:val" to if (h == 10) "Title" else "heading $h"); default?.let { s.add(NS_W, "w:basedOn", "w:val" to it) }
            s.add(NS_W, "w:pPr").let { it.add(NS_W, "w:keepNext"); it.add(NS_W, "w:spacing", "w:before" to "240", "w:after" to "80") }
            val sz = when (h) { 10 -> 52; 1 -> 34; 2 -> 28; 3 -> 25; else -> 22 }
            s.add(NS_W, "w:rPr").let { it.add(NS_W, "w:b"); it.add(NS_W, "w:sz", "w:val" to "$sz") }
            return id
        }
        fun apply(b: TextStyle, r: Element?): TextStyle {
            if (r == null) return b
            var s = b
            fun on(e: Element) = e.att("val").let { it == null || it !in setOf("0", "false", "none", "off") }
            r.elements().forEach { e -> s = when (e.localName) {
                "b" -> s.copy(bold = on(e)); "i" -> s.copy(italic = on(e)); "strike" -> s.copy(strike = on(e)); "u" -> s.copy(underline = on(e))
                "sz" -> s.copy(size = e.att("val")?.toFloatOrNull()?.div(2) ?: s.size)
                "color" -> s.copy(color = e.att("val")?.let(::hex))
                "highlight" -> s.copy(highlight = HIGHLIGHT[e.att("val")])
                "shd" -> s.copy(highlight = e.att("fill")?.let(::hex))
                "rFonts" -> s.copy(font = e.att("ascii") ?: when (e.att("asciiTheme")) { null -> s.font; "majorHAnsi", "majorAscii" -> headFont; else -> themeFont })
                "vertAlign" -> s.copy(vertical = when (e.att("val")) { "superscript" -> 1; "subscript" -> -1; else -> 0 })
                else -> s
            } }
            return s
        }
    }

    companion object {
        private val HIGHLIGHT = mapOf("yellow" to 0xFFFF00, "green" to 0x00FF00, "cyan" to 0x00FFFF, "magenta" to 0xFF00FF, "blue" to 0x0000FF, "red" to 0xFF0000, "lightGray" to 0xD3D3D3, "darkGray" to 0xA9A9A9, "darkYellow" to 0x808000, "darkGreen" to 0x006400, "darkCyan" to 0x008B8B)
            .mapValues { it.value or (0xFF shl 24) }
        fun hex(s: String): Int? = if (s.length == 6) s.toIntOrNull(16)?.or(0xFF shl 24) else null
        fun open(f: File) = Docx(OpcPackage.open(f))
        fun blank(): Docx = Docx(OpcPackage.of(
            "[Content_Types].xml" to """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/><Override PartName="/word/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml"/></Types>""",
            "_rels/.rels" to """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="$NS_REL"><Relationship Id="rId1" Type="$NS_R/officeDocument" Target="word/document.xml"/></Relationships>""",
            "word/_rels/document.xml.rels" to """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="$NS_REL"><Relationship Id="rId1" Type="$NS_R/styles" Target="styles.xml"/></Relationships>""",
            "word/styles.xml" to """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><w:styles xmlns:w="$NS_W"><w:docDefaults><w:rPrDefault><w:rPr><w:rFonts w:ascii="Calibri" w:hAnsi="Calibri" w:cs="Calibri"/><w:sz w:val="22"/></w:rPr></w:rPrDefault><w:pPrDefault><w:pPr><w:spacing w:after="160" w:line="259" w:lineRule="auto"/></w:pPr></w:pPrDefault></w:docDefaults><w:style w:type="paragraph" w:default="1" w:styleId="Normal"><w:name w:val="Normal"/></w:style></w:styles>""",
            "word/document.xml" to """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><w:document xmlns:w="$NS_W" xmlns:r="$NS_R"><w:body><w:p/><w:sectPr><w:pgSz w:w="11906" w:h="16838"/><w:pgMar w:top="1440" w:right="1440" w:bottom="1440" w:left="1440" w:header="708" w:footer="708" w:gutter="0"/></w:sectPr></w:body></w:document>""",
        ))
        /** Builds a document from plain paragraphs; used by the converters. */
        fun build(paras: List<Para>): Docx = blank().also { d -> val first = d.blocks.first() as ParaBlock; if (paras.isNotEmpty()) d.replace(listOf(first), paras.map { null to it }) }
    }
}
