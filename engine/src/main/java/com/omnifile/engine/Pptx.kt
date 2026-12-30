package com.omnifile.engine

import android.graphics.*
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.*
import org.w3c.dom.Element
import java.io.File

class SlideText(val text: String, val sizePt: Float, val color: Int, val bold: Boolean, val align: Align)
/** One thing on a slide, in points. [node] is the live element, so edits go straight to the file. */
class Shape(val node: Element, val kind: Kind, var x: Float, var y: Float, var w: Float, var h: Float, val rotation: Float, val name: String, val editable: Boolean) {
    enum class Kind { SHAPE, PICTURE, TABLE, OTHER }
}

/** A PowerPoint file edited in place and drawn with Android's own text engine. */
class Pptx private constructor(val pkg: OpcPackage) {
    private val main = "ppt/presentation.xml"
    private val pres get() = pkg.dom(main).documentElement
    val width: Float; val height: Float
    init { val s = pres.el("sldSz"); width = (s?.att("cx")?.toFloat() ?: 12192000f) / EMU; height = (s?.att("cy")?.toFloat() ?: 6858000f) / EMU }

    val slides: List<String> get() { val r = pkg.rels(main).associateBy { it.id }; return pres.el("sldIdLst")?.els("sldId").orEmpty().mapNotNull { r[it.getAttributeNS(NS_R, "id")]?.target }.filter { pkg.has(it) } }

    private fun layoutOf(slide: String) = pkg.rels(slide).firstOrNull { it.type == "slideLayout" }?.target
    private fun masterOf(layout: String?) = layout?.let { l -> pkg.rels(l).firstOrNull { it.type == "slideMaster" }?.target }
    private val themeCache = HashMap<String, Map<String, Int>>()
    private fun theme(slide: String): Map<String, Int> {
        val m = masterOf(layoutOf(slide)) ?: return emptyMap()
        return themeCache.getOrPut(m) {
            val t = pkg.rels(m).firstOrNull { it.type == "theme" }?.target?.let { pkg.peek(it) }?.documentElement?.deep("clrScheme")?.firstOrNull()
            val base = t?.elements().orEmpty().mapNotNull { c -> val v = c.elements().firstOrNull(); (v?.att("lastClr") ?: v?.att("val"))?.let(Docx::hex)?.let { c.localName to it } }.toMap()
            val map = pkg.peek(m)?.documentElement?.el("clrMap")
            base + listOf("bg1", "tx1", "bg2", "tx2").mapNotNull { k -> base[map?.att(k) ?: mapOf("bg1" to "lt1", "tx1" to "dk1", "bg2" to "lt2", "tx2" to "dk2")[k]]?.let { k to it } }
        }
    }
    private fun color(fill: Element?, th: Map<String, Int>): Int? {
        val c = fill?.elements()?.firstOrNull() ?: return null
        var v = when (c.localName) { "srgbClr" -> Docx.hex(c.att("val") ?: ""); "schemeClr" -> th[c.att("val")]; "sysClr" -> Docx.hex(c.att("lastClr") ?: ""); "prstClr" -> runCatching { Color.parseColor(c.att("val")) }.getOrNull(); else -> null } ?: return null
        c.elements().forEach { m -> val k = (m.att("val")?.toFloatOrNull() ?: 100000f) / 100000f
            when (m.localName) {
                "lumMod", "shade" -> v = Color.argb(Color.alpha(v), (Color.red(v) * k).toInt().coerceIn(0, 255), (Color.green(v) * k).toInt().coerceIn(0, 255), (Color.blue(v) * k).toInt().coerceIn(0, 255))
                "lumOff" -> v = Color.argb(Color.alpha(v), (Color.red(v) + 255 * k).toInt().coerceIn(0, 255), (Color.green(v) + 255 * k).toInt().coerceIn(0, 255), (Color.blue(v) + 255 * k).toInt().coerceIn(0, 255))
                "alpha" -> v = Color.argb((255 * k).toInt().coerceIn(0, 255), Color.red(v), Color.green(v), Color.blue(v))
            } }
        return v
    }
    private fun fillOf(e: Element?, th: Map<String, Int>): Int? {
        if (e == null || e.el("noFill") != null) return null
        e.el("solidFill")?.let { return color(it, th) }
        e.el("gradFill")?.deep("gs")?.firstOrNull()?.let { return color(it, th) }
        return null
    }

    private fun ph(n: Element) = n.elements().firstOrNull { it.localName.startsWith("nv") }?.path("nvPr", "ph")
    private fun inherited(slide: String, ph: Element?): List<Element> {
        if (ph == null) return emptyList()
        val type = ph.att("type") ?: "body"; val idx = ph.att("idx"); val l = layoutOf(slide)
        fun find(part: String?, byIdx: Boolean) = part?.let { pkg.peek(it) }?.documentElement?.path("cSld", "spTree")?.els("sp").orEmpty().firstOrNull { s ->
            val q = ph(s) ?: return@firstOrNull false; val qt = q.att("type") ?: "body"
            (byIdx && idx != null && q.att("idx") == idx) || (qt == type || qt == "title" && type == "ctrTitle" || qt == "body" && type in setOf("subTitle", "obj"))
        }
        return listOfNotNull(find(l, true), find(masterOf(l), false))
    }

    fun shapes(slide: String): List<Shape> = read(slide, slide)
    private fun read(part: String, slide: String): List<Shape> {
        val tree = (if (part == slide) pkg.dom(part) else pkg.peek(part)!!).documentElement.path("cSld", "spTree") ?: return emptyList()
        val out = ArrayList<Shape>()
        fun walk(p: Element, ox: Float, oy: Float, sx: Float, sy: Float) {
            for (n in p.elements()) {
                val kind = when (n.localName) { "sp", "cxnSp" -> Shape.Kind.SHAPE; "pic" -> Shape.Kind.PICTURE; "graphicFrame" -> if (n.deep("tbl").isNotEmpty()) Shape.Kind.TABLE else Shape.Kind.OTHER; "grpSp" -> null; else -> continue }
                if (kind == null) {
                    val x = n.path("grpSpPr", "xfrm"); fun g(e: String, a: String, d: Float) = x?.el(e)?.att(a)?.toFloatOrNull()?.div(EMU) ?: d
                    val cw = g("chExt", "cx", 1f).takeIf { it > 0 } ?: 1f; val ch = g("chExt", "cy", 1f).takeIf { it > 0 } ?: 1f
                    val kx = g("ext", "cx", cw) / cw; val ky = g("ext", "cy", ch) / ch
                    walk(n, ox + (g("off", "x", 0f) - g("chOff", "x", 0f) * kx) * sx, oy + (g("off", "y", 0f) - g("chOff", "y", 0f) * ky) * sy, sx * kx, sy * ky); continue
                }
                val xf = n.path("spPr", "xfrm") ?: n.el("xfrm") ?: inherited(slide, ph(n)).firstNotNullOfOrNull { it.path("spPr", "xfrm") }
                fun g(e: String, a: String) = (xf?.el(e)?.att(a)?.toFloatOrNull() ?: 0f) / EMU
                val nm = n.elements().firstOrNull { it.localName.startsWith("nv") }?.el("cNvPr")?.att("name") ?: ""
                out.add(Shape(n, kind, ox + g("off", "x") * sx, oy + g("off", "y") * sy, g("ext", "cx") * sx, g("ext", "cy") * sy, (xf?.att("rot")?.toFloatOrNull() ?: 0f) / 60000f, nm, p.localName == "spTree" && n.localName != "cxnSp"))
            }
        }
        walk(tree, 0f, 0f, 1f, 1f)
        return out
    }

    fun text(s: Shape): String = s.node.el("txBody")?.els("p").orEmpty().joinToString("\n") { p -> p.elements().joinToString("") { r -> when (r.localName) { "r", "fld" -> r.el("t")?.textContent ?: ""; "br" -> "\u2028"; else -> "" } } }

    /** Default size, colour, alignment and anchor for a placeholder, from the layout and master. */
    private inner class TextDefaults(slide: String, s: Shape) {
        val ph = ph(s.node); val chain = inherited(slide, ph); val th = theme(slide)
        val master = masterOf(layoutOf(slide))?.let { pkg.peek(it) }?.documentElement?.el("txStyles")
        val style = when (ph?.att("type")) { null -> if (ph == null) null else master?.el("bodyStyle"); "title", "ctrTitle" -> master?.el("titleStyle"); "dt", "ftr", "sldNum" -> master?.el("otherStyle"); else -> master?.el("bodyStyle") }
        fun level(l: Int): List<Element> = listOfNotNull(s0?.path("txBody", "lstStyle", "lvl${l + 1}pPr")) + chain.mapNotNull { it.path("txBody", "lstStyle", "lvl${l + 1}pPr") } + listOfNotNull(style?.el("lvl${l + 1}pPr"))
        private val s0 = s.node
        val body = listOfNotNull(s.node.path("txBody", "bodyPr")) + chain.mapNotNull { it.path("txBody", "bodyPr") }
        val anchor = body.firstNotNullOfOrNull { it.att("anchor") } ?: "t"
        val scale = (s.node.path("txBody", "bodyPr", "normAutofit")?.att("fontScale")?.toFloatOrNull() ?: 100000f) / 100000f
        fun inset(k: String, d: Float) = body.firstNotNullOfOrNull { it.att(k)?.toFloatOrNull() }?.div(EMU) ?: d
    }

    private fun layoutText(slide: String, txBody: Element, d: TextDefaults?, width: Float, th: Map<String, Int>, fallback: Int, scale: Float): List<StaticLayout> =
        txBody.els("p").map { p ->
            val pr = p.el("pPr"); val lvl = pr?.att("lvl")?.toIntOrNull() ?: 0; val levels = listOfNotNull(pr) + (d?.level(lvl) ?: emptyList())
            val def = levels.drop(if (pr != null) 1 else 0).mapNotNull { it.el("defRPr") }
            val sb = SpannableStringBuilder()
            fun run(t: String, r: Element?) {
                val chain = listOfNotNull(r) + def; val a = sb.length; sb.append(t); val b = sb.length; if (a == b) return
                fun att(k: String) = chain.firstNotNullOfOrNull { it.att(k) }
                val size = (att("sz")?.toFloatOrNull() ?: 1800f) / 100f * scale
                sb.setSpan(AbsoluteSizeSpan(size.toInt().coerceAtLeast(1)), a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                sb.setSpan(ForegroundColorSpan(chain.firstNotNullOfOrNull { color(it.el("solidFill"), th) } ?: fallback), a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                val bold = att("b") in setOf("1", "true"); val it = att("i") in setOf("1", "true")
                if (bold || it) sb.setSpan(StyleSpan(if (bold && it) Typeface.BOLD_ITALIC else if (bold) Typeface.BOLD else Typeface.ITALIC), a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                if (att("u").let { it != null && it != "none" }) sb.setSpan(UnderlineSpan(), a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                chain.firstNotNullOfOrNull { it.el("latin")?.att("typeface") }?.takeIf { !it.startsWith("+") }?.let { f -> sb.setSpan(TypefaceSpan(Fonts.match(f)), a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
            }
            val bu = levels.firstNotNullOfOrNull { l -> l.elements().firstOrNull { it.localName in setOf("buChar", "buNone", "buAutoNum") } }
            val has = p.els("r").isNotEmpty()
            val marker = if (!has) null else when (bu?.localName) { "buChar" -> (bu.att("char") ?: "•").let { if (it.first().code in 0xF000..0xF0FF || it == "§" || it == "Ø") "•" else it }; "buAutoNum" -> { var k = 1; var q = p.previousSibling; while (q != null) { if (q is Element && q.localName == "p" && q.els("r").isNotEmpty()) k++; q = q.previousSibling }; "$k." }; else -> null }
            if (marker != null) run("$marker\u2002", p.els("r").first().el("rPr"))
            val m = sb.length
            p.elements().forEach { r -> when (r.localName) { "r", "fld" -> run(r.el("t")?.textContent ?: "", r.el("rPr")); "br" -> run("\n", r.el("rPr")) } }
            if (sb.isEmpty()) run("\u200B", p.el("endParaRPr"))
            val ind = (levels.firstNotNullOfOrNull { it.att("marL")?.toFloatOrNull() } ?: 0f) / EMU
            if (ind > 0) sb.setSpan(LeadingMarginSpan.Standard((if (marker != null) ind - 16 else ind).toInt().coerceAtLeast(0), ind.toInt()), 0, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            val al = when (levels.firstNotNullOfOrNull { it.att("algn") }) { "ctr" -> Layout.Alignment.ALIGN_CENTER; "r" -> Layout.Alignment.ALIGN_OPPOSITE; else -> Layout.Alignment.ALIGN_NORMAL }
            StaticLayout.Builder.obtain(sb, 0, sb.length, TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 18f }, width.toInt().coerceAtLeast(8)).setAlignment(al).setIncludePad(false).build()
        }

    private fun background(slide: String, th: Map<String, Int>): Pair<Int?, String?> {
        val l = layoutOf(slide)
        for (p in listOfNotNull(slide, l, masterOf(l))) {
            val bg = pkg.peek(p)?.documentElement?.path("cSld", "bg") ?: continue
            bg.el("bgRef")?.let { return color(it, th) to null }
            val pr = bg.el("bgPr") ?: continue
            pr.path("blipFill", "blip")?.getAttributeNS(NS_R, "embed")?.let { id -> pkg.rels(p).firstOrNull { it.id == id }?.target }?.let { return null to it }
            return fillOf(pr, th) to null
        }
        return Color.WHITE to null
    }

    /** Draws a slide at [scale] pixels per point. [hide] skips a shape that is being edited on top. */
    fun draw(c: Canvas, slide: String, scale: Float, hide: Element? = null) {
        val th = theme(slide); c.save(); c.scale(scale, scale); c.clipRect(0f, 0f, width, height)
        val (bg, pic) = background(slide, th); c.drawColor(bg ?: Color.WHITE)
        pic?.let { image(it, (width * scale).toInt()) }?.let { c.drawBitmap(it, null, RectF(0f, 0f, width, height), PAINT) }
        val l = layoutOf(slide)
        // Decoration from the master and layout, without their empty placeholders.
        for (p in listOfNotNull(masterOf(l), l)) if (pkg.peek(p) != null) read(p, slide).filter { ph(it.node) == null }.forEach { shape(c, p, slide, it, th, scale) }
        shapes(slide).filter { it.node !== hide }.forEach { shape(c, slide, slide, it, th, scale) }
        c.restore()
    }

    private fun shape(c: Canvas, part: String, slide: String, s: Shape, th: Map<String, Int>, scale: Float) {
        val r = RectF(s.x, s.y, s.x + s.w, s.y + s.h); c.save(); if (s.rotation != 0f) c.rotate(s.rotation, r.centerX(), r.centerY())
        when (s.kind) {
            Shape.Kind.PICTURE -> { val id = s.node.path("blipFill", "blip")?.getAttributeNS(NS_R, "embed"); pkg.rels(part).firstOrNull { it.id == id }?.target?.let { image(it, (s.w * scale).toInt()) }?.let { b ->
                val sr = s.node.path("blipFill", "srcRect"); fun q(k: String) = (sr?.att(k)?.toFloatOrNull() ?: 0f) / 100000f
                c.drawBitmap(b, Rect((q("l") * b.width).toInt(), (q("t") * b.height).toInt(), ((1 - q("r")) * b.width).toInt(), ((1 - q("b")) * b.height).toInt()), r, PAINT)
            } }
            Shape.Kind.TABLE -> table(c, slide, s, th)
            Shape.Kind.OTHER -> { c.drawRoundRect(r, 6f, 6f, Paint().apply { color = 0x18808080 }); val t = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 12f; color = 0xFF808080.toInt(); textAlign = Paint.Align.CENTER }; c.drawText("Chart or diagram, kept in the file", r.centerX(), r.centerY(), t) }
            Shape.Kind.SHAPE -> {
                val sp = s.node.el("spPr"); val prst = sp?.el("prstGeom")?.att("prst") ?: "rect"
                val refFill = s.node.path("style", "fillRef")?.takeIf { it.att("idx") != "0" }
                val fill = if (sp?.el("noFill") != null) null else fillOf(sp, th) ?: color(refFill, th) ?: inherited(slide, ph(s.node)).firstNotNullOfOrNull { fillOf(it.el("spPr"), th) }
                val ln = sp?.el("ln"); val line = if (ln?.el("noFill") != null) null else color(ln?.el("solidFill"), th) ?: color(s.node.path("style", "lnRef")?.takeIf { it.att("idx") != "0" }, th)
                val path = Path()
                when (prst) {
                    "ellipse" -> path.addOval(r, Path.Direction.CW)
                    "roundRect" -> { val k = (sp?.path("prstGeom", "avLst", "gd")?.att("fmla")?.removePrefix("val ")?.toFloatOrNull() ?: 16667f) / 100000f * minOf(s.w, s.h); path.addRoundRect(r, k, k, Path.Direction.CW) }
                    "triangle" -> { path.moveTo(r.centerX(), r.top); path.lineTo(r.right, r.bottom); path.lineTo(r.left, r.bottom); path.close() }
                    "rightArrow" -> { val m = r.right - minOf(s.h / 2, s.w / 2); path.moveTo(r.left, r.top + s.h * .25f); path.lineTo(m, r.top + s.h * .25f); path.lineTo(m, r.top); path.lineTo(r.right, r.centerY()); path.lineTo(m, r.bottom); path.lineTo(m, r.bottom - s.h * .25f); path.lineTo(r.left, r.bottom - s.h * .25f); path.close() }
                    "line", "straightConnector1" -> { val xf = sp?.el("xfrm"); val fv = xf?.att("flipV") == "1"; val fh = xf?.att("flipH") == "1"; path.moveTo(if (fh) r.right else r.left, if (fv) r.bottom else r.top); path.lineTo(if (fh) r.left else r.right, if (fv) r.top else r.bottom) }
                    else -> path.addRect(r, Path.Direction.CW)
                }
                if (fill != null && prst != "line") c.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fill })
                if (line != null) c.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = line; style = Paint.Style.STROKE; strokeWidth = (ln?.att("w")?.toFloatOrNull() ?: 9525f) / EMU })
                s.node.el("txBody")?.let { tb ->
                    val d = TextDefaults(slide, s); val li = d.inset("lIns", 7.2f); val ti = d.inset("tIns", 3.6f); val ri = d.inset("rIns", 7.2f); val bi = d.inset("bIns", 3.6f)
                    val fb = color(s.node.path("style", "fontRef"), th) ?: th["tx1"] ?: Color.BLACK
                    val ls = layoutText(slide, tb, d, s.w - li - ri, th, fb, d.scale); val hh = ls.sumOf { it.height }
                    var y = when (d.anchor) { "ctr" -> r.centerY() - hh / 2f; "b" -> r.bottom - bi - hh; else -> r.top + ti }
                    ls.forEach { c.save(); c.translate(r.left + li, y); it.draw(c); c.restore(); y += it.height }
                }
            }
        }
        c.restore()
    }

    private fun table(c: Canvas, slide: String, s: Shape, th: Map<String, Int>) {
        val t = s.node.deep("tbl").first(); val cols = t.el("tblGrid")?.els("gridCol").orEmpty().map { (it.att("w")?.toFloatOrNull() ?: 0f) / EMU }; var y = s.y
        val stroke = Paint().apply { style = Paint.Style.STROKE; strokeWidth = .75f; color = 0x66808080 }
        t.els("tr").forEachIndexed { ri, tr ->
            val cells = tr.els("tc"); val ls = cells.mapIndexed { i, tc -> tc.el("txBody")?.let { layoutText(slide, it, null, (cols.getOrElse(i) { 60f }) - 14, th, th["tx1"] ?: Color.BLACK, 1f) }.orEmpty() }
            val h = maxOf((tr.att("h")?.toFloatOrNull() ?: 0f) / EMU, (ls.maxOfOrNull { l -> l.sumOf { it.height } } ?: 0) + 8f); var x = s.x
            cells.forEachIndexed { i, tc -> val w = cols.getOrElse(i) { 60f }; val r = RectF(x, y, x + w, y + h)
                (fillOf(tc.el("tcPr"), th) ?: if (ri == 0 && t.el("tblPr")?.att("firstRow") == "1") th["accent1"] else null)?.let { f -> c.drawRect(r, Paint().apply { color = f }) }
                c.drawRect(r, stroke); var ty = y + 4; ls[i].forEach { l -> c.save(); c.translate(x + 7, ty); l.draw(c); c.restore(); ty += l.height }; x += w }
            y += h
        }
    }

    private val images = object : android.util.LruCache<String, Bitmap>(48_000_000) { override fun sizeOf(k: String, v: Bitmap) = v.byteCount }
    private fun image(part: String, want: Int): Bitmap? {
        val key = "$part@${Integer.highestOneBit(want.coerceAtLeast(64))}"
        return images.get(key) ?: pkg.raw(part)?.let { Images.decodeBytes(it, want.coerceIn(64, 2400)) }?.also { images.put(key, it) }
    }

    fun render(index: Int, widthPx: Int, hide: Element? = null): Bitmap {
        val k = widthPx / width; val b = Bitmap.createBitmap(widthPx, (height * k).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888); draw(Canvas(b), slides[index], k, hide); return b
    }

    // ----- editing

    fun setText(s: Shape, text: String) {
        val tb = s.node.el("txBody") ?: return; val old = tb.els("p"); val lines = text.split('\n')
        lines.forEachIndexed { i, l ->
            val src = old.getOrNull(i) ?: old.lastOrNull()
            val p = if (i < old.size) old[i] else (src!!.cloneNode(true) as Element).also { tb.appendChild(it) }
            val rp = p.els("r").firstOrNull()?.el("rPr") ?: p.el("endParaRPr")
            val keep = p.elements().filter { it.localName in setOf("r", "br", "fld") }
            if (i < old.size && keep.joinToString("") { it.el("t")?.textContent ?: if (it.localName == "br") "\u2028" else "" } == l) return@forEachIndexed
            keep.forEach { it.detach() }; val end = p.el("endParaRPr")
            l.split('\u2028').forEachIndexed { k, part ->
                if (k > 0) p.insertBefore(p.make(NS_A, "a:br"), end)
                if (part.isNotEmpty()) { val r = p.make(NS_A, "a:r"); rp?.let { x -> val c = r.make(NS_A, "a:rPr"); for (j in 0 until x.attributes.length) c.setAttribute(x.attributes.item(j).nodeName, x.attributes.item(j).nodeValue); x.elements().forEach { c.appendChild(it.cloneNode(true)) }; r.appendChild(c) }; r.add(NS_A, "a:t").textContent = part; p.insertBefore(r, end) }
            }
        }
        old.drop(lines.size).forEach { it.detach() }
    }
    fun styleText(s: Shape, size: Float? = null, color: Int? = null, bold: Boolean? = null, align: Align? = null) {
        s.node.el("txBody")?.els("p").orEmpty().forEach { p ->
            p.els("r").forEach { r -> val pr = r.el("rPr") ?: r.make(NS_A, "a:rPr").also { r.insertBefore(it, r.firstChild) }
                size?.let { pr.setAttribute("sz", "${(it * 100).toInt()}") }; bold?.let { pr.setAttribute("b", if (it) "1" else "0") }
                color?.let { c -> pr.el("solidFill")?.detach(); val f = pr.make(NS_A, "a:solidFill"); f.add(NS_A, "a:srgbClr", "val" to "%06X".format(c and 0xffffff)); pr.insertBefore(f, pr.elements().firstOrNull { it.localName != "ln" }) } }
            align?.let { a -> val pp = p.el("pPr") ?: p.make(NS_A, "a:pPr").also { p.insertBefore(it, p.firstChild) }; pp.setAttribute("algn", when (a) { Align.CENTER -> "ctr"; Align.END -> "r"; Align.JUSTIFY -> "just"; else -> "l" }) }
        }
    }
    fun fontSize(slide: String, s: Shape): Float = s.node.el("txBody")?.deep("rPr")?.firstNotNullOfOrNull { it.att("sz") }?.toFloatOrNull()?.div(100) ?: TextDefaults(slide, s).level(0).firstNotNullOfOrNull { it.el("defRPr")?.att("sz") }?.toFloatOrNull()?.div(100) ?: 18f

    fun setBounds(s: Shape, x: Float, y: Float, w: Float, h: Float) {
        val host = if (s.kind == Shape.Kind.TABLE || s.kind == Shape.Kind.OTHER) s.node else s.node.el("spPr") ?: return
        val pre = if (host === s.node) NS_P to "p:xfrm" else NS_A to "a:xfrm"
        val xf = host.el("xfrm") ?: host.make(pre.first, pre.second).also { host.insertBefore(it, host.firstChild) }
        fun e(n: String) = xf.el(n) ?: xf.add(NS_A, "a:$n")
        e("off").let { it.setAttribute("x", emu(x)); it.setAttribute("y", emu(y)) }; e("ext").let { it.setAttribute("cx", emu(w)); it.setAttribute("cy", emu(h)) }
        s.x = x; s.y = y; s.w = w; s.h = h
    }
    private fun emu(v: Float) = "${(v * EMU).toLong()}"
    private fun tree(slide: String) = pkg.dom(slide).documentElement.path("cSld", "spTree") ?: fail("This slide is damaged.")
    private fun newId(t: Element) = "${(t.deep("cNvPr").mapNotNull { it.att("id")?.toIntOrNull() }.maxOrNull() ?: 1) + 1}"

    fun addShape(slide: String, preset: String, text: String?, x: Float, y: Float, w: Float, h: Float, fill: Int?): Element {
        val t = tree(slide); val id = newId(t); val sp = t.add(NS_P, "p:sp")
        sp.add(NS_P, "p:nvSpPr").let { it.add(NS_P, "p:cNvPr", "id" to id, "name" to if (text != null) "Text $id" else "Shape $id"); val c = it.add(NS_P, "p:cNvSpPr"); if (text != null && fill == null) c.setAttribute("txBox", "1"); it.add(NS_P, "p:nvPr") }
        val pr = sp.add(NS_P, "p:spPr"); pr.add(NS_A, "a:xfrm").let { it.add(NS_A, "a:off", "x" to emu(x), "y" to emu(y)); it.add(NS_A, "a:ext", "cx" to emu(w), "cy" to emu(h)) }
        pr.add(NS_A, "a:prstGeom", "prst" to preset).add(NS_A, "a:avLst")
        if (fill == null) pr.add(NS_A, "a:noFill") else pr.add(NS_A, "a:solidFill").add(NS_A, "a:srgbClr", "val" to "%06X".format(fill and 0xffffff))
        val tb = sp.add(NS_P, "p:txBody"); tb.add(NS_A, "a:bodyPr", "wrap" to "square", "anchor" to if (text != null && fill == null) "t" else "ctr"); tb.add(NS_A, "a:lstStyle")
        val p = tb.add(NS_A, "a:p"); if (fill != null) p.add(NS_A, "a:pPr", "algn" to "ctr"); if (!text.isNullOrEmpty()) { val r = p.add(NS_A, "a:r"); r.add(NS_A, "a:rPr", "lang" to "en-IN", "sz" to "2400"); r.add(NS_A, "a:t").textContent = text } else p.add(NS_A, "a:endParaRPr", "lang" to "en-IN")
        return sp
    }
    fun addPicture(slide: String, bytes: ByteArray, ext: String, x: Float, y: Float, w: Float, h: Float): Element {
        val part = pkg.addImage("ppt", bytes, ext); val rid = pkg.addRel(slide, "image", "../" + part.removePrefix("ppt/")); val t = tree(slide); val id = newId(t); val pic = t.add(NS_P, "p:pic")
        pic.add(NS_P, "p:nvPicPr").let { it.add(NS_P, "p:cNvPr", "id" to id, "name" to "Picture $id"); it.add(NS_P, "p:cNvPicPr"); it.add(NS_P, "p:nvPr") }
        pic.add(NS_P, "p:blipFill").let { it.add(NS_A, "a:blip", "r:embed" to rid); it.add(NS_A, "a:stretch").add(NS_A, "a:fillRect") }
        pic.add(NS_P, "p:spPr").let { s -> s.add(NS_A, "a:xfrm").let { it.add(NS_A, "a:off", "x" to emu(x), "y" to emu(y)); it.add(NS_A, "a:ext", "cx" to emu(w), "cy" to emu(h)) }; s.add(NS_A, "a:prstGeom", "prst" to "rect").add(NS_A, "a:avLst") }
        return pic
    }
    fun setBackground(slide: String, color: Int) {
        val cs = pkg.dom(slide).documentElement.el("cSld")!!; cs.el("bg")?.detach(); val bg = cs.make(NS_P, "p:bg")
        val pr = bg.add(NS_P, "p:bgPr"); pr.add(NS_A, "a:solidFill").add(NS_A, "a:srgbClr", "val" to "%06X".format(color and 0xffffff)); pr.add(NS_A, "a:effectLst"); cs.insertBefore(bg, cs.firstChild)
    }
    fun setTransition(slide: String, kind: String?) {
        val r = pkg.dom(slide).documentElement; r.els("transition").forEach { it.detach() }; r.els("AlternateContent").filter { it.deep("transition").isNotEmpty() }.forEach { it.detach() }
        if (kind != null) { val t = r.make(NS_P, "p:transition", "spd" to "med"); t.add(NS_P, "p:$kind"); r.insertBefore(t, r.elements().firstOrNull { it.localName in setOf("timing", "extLst") }) }
    }
    fun transition(slide: String) = pkg.peek(slide)?.documentElement?.deep("transition")?.firstOrNull()?.elements()?.firstOrNull()?.localName
    fun notes(slide: String): String = pkg.rels(slide).firstOrNull { it.type == "notesSlide" }?.target?.let { pkg.peek(it) }?.documentElement?.deep("sp").orEmpty().filter { ph(it)?.att("type") == "body" }.joinToString("\n") { s -> s.deep("p").joinToString("\n") { p -> p.deep("t").joinToString("") { it.textContent } } }

    fun addSlide(at: Int, copyOf: Int?): Int {
        val list = pres.el("sldIdLst") ?: fail("This presentation has no slide list."); val cur = slides; val src = cur.getOrNull(copyOf ?: at) ?: cur.firstOrNull() ?: fail("This presentation has no slides to start from.")
        val name = pkg.freeName("ppt/slides/slide", ".xml")
        pkg.put(name, pkg.bytes(src)!!)
        pkg.contentType(name, "application/vnd.openxmlformats-officedocument.presentationml.slide+xml")
        if (copyOf != null) { pkg.bytes(pkg.relsPath(src))?.let { pkg.put(pkg.relsPath(name), it) }; pkg.rels(name).filter { it.type == "notesSlide" }.forEach { pkg.removeRel(name, it.id) } }
        else {
            pkg.rels(src).firstOrNull { it.type == "slideLayout" }?.let { pkg.addRel(name, "slideLayout", "../" + it.target.removePrefix("ppt/")) }
            val t = tree(name); t.elements().filter { it.localName in setOf("sp", "pic", "graphicFrame", "grpSp", "cxnSp") }.forEach { n ->
                if (n.localName == "sp" && ph(n) != null) n.el("txBody")?.els("p")?.forEachIndexed { i, p -> if (i > 0) p.detach() else p.elements().filter { it.localName != "pPr" }.forEach { it.detach() } } else n.detach() }
        }
        val rid = pkg.addRel(main, "slide", name.removePrefix("ppt/"))
        val id = maxOf(256, (list.els("sldId").mapNotNull { it.getAttribute("id").toIntOrNull() }.maxOrNull() ?: 255) + 1)
        val e = list.make(NS_P, "p:sldId", "id" to "$id", "r:id" to rid)
        list.insertBefore(e, list.els("sldId").getOrNull(at + 1)); return at + 1
    }
    fun removeSlide(i: Int) { if (slides.size < 2) fail("A presentation needs at least one slide."); val e = pres.el("sldIdLst")!!.els("sldId")[i]; val part = slides[i]; val id = e.getAttributeNS(NS_R, "id"); e.detach(); pkg.removeRel(main, id); pkg.removeContentType(part); pkg.remove(part); pkg.remove(pkg.relsPath(part)) }
    fun moveSlide(from: Int, to: Int) { val l = pres.el("sldIdLst")!!; val e = l.els("sldId")[from]; e.detach(); l.insertBefore(e, l.els("sldId").getOrNull(to)) }

    fun plainText() = slides.withIndex().joinToString("\n\n") { (i, s) -> "Slide ${i + 1}\n" + shapes(s).map { sh -> if (sh.kind == Shape.Kind.TABLE) sh.node.deep("tr").joinToString("\n") { r -> r.els("tc").joinToString("\t") { c -> c.deep("t").joinToString("") { it.textContent } } } else text(sh) }.filter { it.isNotBlank() }.joinToString("\n") }
    fun save(f: File) = pkg.save(f)

    companion object {
        const val EMU = 12700f
        private val PAINT = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        fun open(f: File) = Pptx(OpcPackage.open(f))
        private const val HEAD = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>"""
        private const val NSD = """xmlns:a="$NS_A" xmlns:r="$NS_R" xmlns:p="$NS_P""""
        private const val GRP = """<p:nvGrpSpPr><p:cNvPr id="1" name=""/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr><p:grpSpPr><a:xfrm><a:off x="0" y="0"/><a:ext cx="0" cy="0"/><a:chOff x="0" y="0"/><a:chExt cx="0" cy="0"/></a:xfrm></p:grpSpPr>"""
        private fun box(id: Int, name: String, type: String, x: Int, y: Int, w: Int, h: Int, withPos: Boolean) = """<p:sp><p:nvSpPr><p:cNvPr id="$id" name="$name"/><p:cNvSpPr/><p:nvPr><p:ph type="$type"${if (type == "body") " idx=\"1\"" else ""}/></p:nvPr></p:nvSpPr><p:spPr>${if (withPos) """<a:xfrm><a:off x="$x" y="$y"/><a:ext cx="$w" cy="$h"/></a:xfrm><a:prstGeom prst="rect"><a:avLst/></a:prstGeom>""" else ""}</p:spPr><p:txBody><a:bodyPr/><a:lstStyle/><a:p><a:endParaRPr lang="en-IN"/></a:p></p:txBody></p:sp>"""
        private fun boxes(pos: Boolean) = box(2, "Title", "title", 838200, 500000, 10515600, 1200000, pos) + box(3, "Content", "body", 838200, 1900000, 10515600, 4200000, pos)
        private fun rels(vararg r: Pair<String, String>) = HEAD + """<Relationships xmlns="$NS_REL">""" + r.withIndex().joinToString("") { (i, p) -> """<Relationship Id="rId${i + 1}" Type="$NS_R/${p.first}" Target="${p.second}"/>""" } + "</Relationships>"
        fun blank(): Pptx {
            val ct = "application/vnd.openxmlformats-officedocument"
            fun sc(n: String, v: String) = """<a:$n><a:srgbClr val="$v"/></a:$n>"""
            val fills = """<a:solidFill><a:schemeClr val="phClr"/></a:solidFill>""".repeat(3)
            return Pptx(OpcPackage.of(
                "[Content_Types].xml" to HEAD + """<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/ppt/presentation.xml" ContentType="$ct.presentationml.presentation.main+xml"/><Override PartName="/ppt/slides/slide1.xml" ContentType="$ct.presentationml.slide+xml"/><Override PartName="/ppt/slideLayouts/slideLayout1.xml" ContentType="$ct.presentationml.slideLayout+xml"/><Override PartName="/ppt/slideMasters/slideMaster1.xml" ContentType="$ct.presentationml.slideMaster+xml"/><Override PartName="/ppt/theme/theme1.xml" ContentType="$ct.theme+xml"/></Types>""",
                "_rels/.rels" to rels("officeDocument" to "ppt/presentation.xml"),
                "ppt/_rels/presentation.xml.rels" to rels("slideMaster" to "slideMasters/slideMaster1.xml", "slide" to "slides/slide1.xml", "theme" to "theme/theme1.xml"),
                "ppt/presentation.xml" to HEAD + """<p:presentation $NSD><p:sldMasterIdLst><p:sldMasterId id="2147483648" r:id="rId1"/></p:sldMasterIdLst><p:sldIdLst><p:sldId id="256" r:id="rId2"/></p:sldIdLst><p:sldSz cx="12192000" cy="6858000"/><p:notesSz cx="6858000" cy="9144000"/></p:presentation>""",
                "ppt/slides/_rels/slide1.xml.rels" to rels("slideLayout" to "../slideLayouts/slideLayout1.xml"),
                "ppt/slides/slide1.xml" to HEAD + """<p:sld $NSD><p:cSld><p:spTree>$GRP${boxes(false)}</p:spTree></p:cSld><p:clrMapOvr><a:masterClrMapping/></p:clrMapOvr></p:sld>""",
                "ppt/slideLayouts/_rels/slideLayout1.xml.rels" to rels("slideMaster" to "../slideMasters/slideMaster1.xml"),
                "ppt/slideLayouts/slideLayout1.xml" to HEAD + """<p:sldLayout $NSD type="obj" preserve="1"><p:cSld name="Title and content"><p:spTree>$GRP${boxes(false)}</p:spTree></p:cSld><p:clrMapOvr><a:masterClrMapping/></p:clrMapOvr></p:sldLayout>""",
                "ppt/slideMasters/_rels/slideMaster1.xml.rels" to rels("slideLayout" to "../slideLayouts/slideLayout1.xml", "theme" to "../theme/theme1.xml"),
                "ppt/slideMasters/slideMaster1.xml" to HEAD + """<p:sldMaster $NSD><p:cSld><p:bg><p:bgPr><a:solidFill><a:schemeClr val="bg1"/></a:solidFill><a:effectLst/></p:bgPr></p:bg><p:spTree>$GRP${boxes(true)}</p:spTree></p:cSld><p:clrMap bg1="lt1" tx1="dk1" bg2="lt2" tx2="dk2" accent1="accent1" accent2="accent2" accent3="accent3" accent4="accent4" accent5="accent5" accent6="accent6" hlink="hlink" folHlink="folHlink"/><p:sldLayoutIdLst><p:sldLayoutId id="2147483649" r:id="rId1"/></p:sldLayoutIdLst><p:txStyles><p:titleStyle><a:lvl1pPr algn="l"><a:buNone/><a:defRPr sz="4000" b="1"><a:solidFill><a:schemeClr val="tx1"/></a:solidFill></a:defRPr></a:lvl1pPr></p:titleStyle><p:bodyStyle><a:lvl1pPr marL="285750" indent="-285750"><a:buChar char="•"/><a:defRPr sz="2400"><a:solidFill><a:schemeClr val="tx1"/></a:solidFill></a:defRPr></a:lvl1pPr><a:lvl2pPr marL="742950" indent="-285750"><a:buChar char="•"/><a:defRPr sz="2000"><a:solidFill><a:schemeClr val="tx1"/></a:solidFill></a:defRPr></a:lvl2pPr></p:bodyStyle><p:otherStyle/></p:txStyles></p:sldMaster>""",
                "ppt/theme/theme1.xml" to HEAD + """<a:theme xmlns:a="$NS_A" name="OmniFile"><a:themeElements><a:clrScheme name="OmniFile">${sc("dk1", "16191D")}${sc("lt1", "FFFFFF")}${sc("dk2", "24324A")}${sc("lt2", "EEF1F5")}${sc("accent1", "1F62D6")}${sc("accent2", "C92F2B")}${sc("accent3", "10794A")}${sc("accent4", "B7500C")}${sc("accent5", "8A35C4")}${sc("accent6", "0C7480")}${sc("hlink", "1F62D6")}${sc("folHlink", "8A35C4")}</a:clrScheme><a:fontScheme name="OmniFile"><a:majorFont><a:latin typeface="Calibri"/><a:ea typeface=""/><a:cs typeface=""/></a:majorFont><a:minorFont><a:latin typeface="Calibri"/><a:ea typeface=""/><a:cs typeface=""/></a:minorFont></a:fontScheme><a:fmtScheme name="OmniFile"><a:fillStyleLst>$fills</a:fillStyleLst><a:lnStyleLst>${"""<a:ln w="9525"><a:solidFill><a:schemeClr val="phClr"/></a:solidFill></a:ln>""".repeat(3)}</a:lnStyleLst><a:effectStyleLst>${"<a:effectStyle><a:effectLst/></a:effectStyle>".repeat(3)}</a:effectStyleLst><a:bgFillStyleLst>$fills</a:bgFillStyleLst></a:fmtScheme></a:themeElements></a:theme>""",
            ))
        }
    }
}

/** Maps document font names to families every Android phone has. */
object Fonts {
    fun match(name: String?): String { val n = name?.lowercase() ?: return "sans-serif"
        return when { "courier" in n || "mono" in n || "consolas" in n -> "monospace"; listOf("times", "cambria", "georgia", "garamond", "serif", "roman", "palatino", "book").any { it in n } && "sans" !in n -> "serif"; "condensed" in n || "narrow" in n -> "sans-serif-condensed"; else -> "sans-serif" } }
}
