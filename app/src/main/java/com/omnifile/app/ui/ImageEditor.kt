package com.omnifile.app.ui

import android.graphics.Bitmap
import android.graphics.BlendMode as ABlend
import android.graphics.Canvas as ACanvas
import android.graphics.ColorMatrix as AMatrix
import android.graphics.Paint as APaint
import android.graphics.RectF
import android.text.TextPaint
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.subject.SubjectSegmentation
import com.google.mlkit.vision.segmentation.subject.SubjectSegmenterOptions
import com.omnifile.app.*
import com.omnifile.app.design.*
import com.omnifile.engine.*
import kotlinx.coroutines.*
import kotlinx.coroutines.tasks.await
import java.io.File

data class Adjust(val light: Int = 0, val contrast: Int = 0, val exposure: Int = 0, val colour: Int = 0, val highlights: Int = 0, val shadows: Int = 0, val warmth: Int = 0, val tint: Int = 0, val sharp: Int = 0, val blur: Int = 0, val vignette: Int = 0, val filter: String = "") {
    val slow get() = highlights != 0 || shadows != 0 || sharp > 0 || blur > 0
    val slowPart get() = Adjust(highlights = highlights, shadows = shadows, sharp = sharp, blur = blur)
    operator fun get(k: String) = when (k) { "light" -> light; "contrast" -> contrast; "exposure" -> exposure; "colour" -> colour; "highlights" -> highlights; "shadows" -> shadows; "warmth" -> warmth; "tint" -> tint; "sharp" -> sharp; "blur" -> blur; else -> vignette }
    fun with(k: String, v: Int) = when (k) { "light" -> copy(light = v); "contrast" -> copy(contrast = v); "exposure" -> copy(exposure = v); "colour" -> copy(colour = v); "highlights" -> copy(highlights = v); "shadows" -> copy(shadows = v); "warmth" -> copy(warmth = v); "tint" -> copy(tint = v); "sharp" -> copy(sharp = v); "blur" -> copy(blur = v); else -> copy(vignette = v) }
}
data class Dab(val points: List<Offset>, val width: Float, val color: Int, val erase: Boolean)
/** One layer. Positions are fractions of the picture, so a layer means the same at preview and full size. */
data class Layer(val id: Long, val name: String, val kind: String, val bmp: Bitmap? = null, val text: String = "", val shape: String = "", val cx: Float = .5f, val cy: Float = .5f, val w: Float = 1f, val ratio: Float = 1f, val rot: Float = 0f, val color: Int = -1, val bold: Boolean = true, val font: String = "sans-serif-condensed", val fill: Boolean = false, val stroke: Float = .008f, val dabs: List<Dab> = emptyList(), val opacity: Float = 1f, val blend: String = "Normal", val on: Boolean = true, val adj: Adjust = Adjust())
data class Pic(val w: Int, val h: Int, val layers: List<Layer>)

private val BLENDS = linkedMapOf("Normal" to ABlend.SRC_OVER, "Multiply" to ABlend.MULTIPLY, "Screen" to ABlend.SCREEN, "Overlay" to ABlend.OVERLAY, "Soft light" to ABlend.SOFT_LIGHT, "Hard light" to ABlend.HARD_LIGHT, "Darken" to ABlend.DARKEN, "Lighten" to ABlend.LIGHTEN, "Dodge" to ABlend.COLOR_DODGE, "Burn" to ABlend.COLOR_BURN, "Difference" to ABlend.DIFFERENCE, "Colour" to ABlend.COLOR, "Luminosity" to ABlend.LUMINOSITY)
private fun mix(vararg v: Float) = AMatrix(v)
private fun grey() = AMatrix().apply { setSaturation(0f) }
private val FILTERS: List<Pair<String, AMatrix?>> = listOf(
    "" to null,
    "Dusk" to mix(1.08f, .05f, 0f, 0f, 6f, 0f, .96f, .04f, 0f, 0f, .05f, 0f, 1.06f, 0f, 14f, 0f, 0f, 0f, 1f, 0f),
    "Film" to mix(.86f, .08f, .04f, 0f, 14f, .04f, .86f, .06f, 0f, 12f, .04f, .10f, .74f, 0f, 22f, 0f, 0f, 0f, 1f, 0f),
    "Gold" to mix(1.12f, .1f, 0f, 0f, 8f, .02f, 1.02f, 0f, 0f, 2f, 0f, 0f, .82f, 0f, -4f, 0f, 0f, 0f, 1f, 0f),
    "Cool" to mix(.9f, 0f, .02f, 0f, 0f, 0f, 1f, .04f, 0f, 2f, 0f, .06f, 1.12f, 0f, 8f, 0f, 0f, 0f, 1f, 0f),
    "Mono" to grey(),
    "Noir" to grey().apply { postConcat(mix(1.5f, 0f, 0f, 0f, -64f, 0f, 1.5f, 0f, 0f, -64f, 0f, 0f, 1.5f, 0f, -64f, 0f, 0f, 0f, 1f, 0f)) },
    "Sepia" to mix(.39f, .77f, .19f, 0f, 0f, .35f, .69f, .17f, 0f, 0f, .27f, .53f, .13f, 0f, 0f, 0f, 0f, 0f, 1f, 0f),
    "Fade" to mix(.8f, 0f, 0f, 0f, 34f, 0f, .8f, 0f, 0f, 34f, 0f, 0f, .8f, 0f, 38f, 0f, 0f, 0f, 1f, 0f),
    "Vivid" to AMatrix().apply { setSaturation(1.5f) },
)
private fun matrixOf(a: Adjust): AMatrix {
    val m = Images.matrix(a.light, a.contrast, a.colour, a.warmth, a.tint, FILTERS.firstOrNull { it.first == a.filter }?.second)
    if (a.exposure != 0) { val k = Math.pow(2.0, a.exposure / 100.0).toFloat(); m.postConcat(AMatrix().apply { setScale(k, k, k, 1f) }) }
    return m
}
/** The passes a colour matrix can't do. */
private fun slow(b: Bitmap, a: Adjust): Bitmap { var x = Images.tones(b, a.highlights, a.shadows); if (a.sharp > 0) x = Images.sharpen(x, a.sharp); if (a.blur > 0) x = Images.blur(x, a.blur / 100f * maxOf(x.width, x.height) / 28f); return x }
private fun spline(l: List<Offset>, w: Float, h: Float) = android.graphics.Path().apply {
    moveTo(l[0].x * w, l[0].y * h); if (l.size == 1) lineTo(l[0].x * w + .1f, l[0].y * h)
    for (i in 1 until l.size - 1) quadTo(l[i].x * w, l[i].y * h, (l[i].x + l[i + 1].x) / 2 * w, (l[i].y + l[i + 1].y) / 2 * h)
    if (l.size > 1) lineTo(l.last().x * w, l.last().y * h)
}
private fun strokes(c: ACanvas, ds: List<Dab>, w: Float, h: Float) = ds.forEach { d -> c.drawPath(spline(d.points, w, h), APaint(1).apply { style = APaint.Style.STROKE; strokeCap = APaint.Cap.ROUND; strokeJoin = APaint.Join.ROUND; strokeWidth = d.width * maxOf(w, h); color = d.color; if (d.erase) blendMode = ABlend.CLEAR }) }
private fun textPaint(l: Layer, size: Float) = TextPaint(1).apply { color = l.color; textSize = size; typeface = android.graphics.Typeface.create(l.font, if (l.bold) 1 else 0) }

/** Draws the whole picture. Preview and export use this same code. */
fun drawPic(c: ACanvas, p: Pic, w: Float, h: Float, ready: (Layer) -> Bitmap?) {
    p.layers.filter { it.on }.forEach { l ->
        val q = APaint(APaint.FILTER_BITMAP_FLAG or 1).apply { alpha = (l.opacity * 255).toInt(); blendMode = BLENDS[l.blend] ?: ABlend.SRC_OVER }
        val group = l.dabs.isNotEmpty() || l.kind in setOf("text", "shape", "paint") && (l.blend != "Normal" || l.opacity < 1f)
        if (group) c.saveLayer(0f, 0f, w, h, q)
        when (l.kind) {
            "base", "image" -> ready(l)?.let { b ->
                val lw = l.w * w; val lh = lw * l.ratio; c.save(); c.translate(l.cx * w, l.cy * h); c.rotate(l.rot)
                val r = if (l.kind == "base") RectF(-w / 2, -h / 2, w / 2, h / 2) else RectF(-lw / 2, -lh / 2, lw / 2, lh / 2)
                val bp = if (group) APaint(APaint.FILTER_BITMAP_FLAG) else q
                if (l.adj != Adjust()) bp.colorFilter = android.graphics.ColorMatrixColorFilter(matrixOf(l.adj))
                c.drawBitmap(b, null, r, bp)
                if (l.adj.vignette > 0) {
                    val g = android.graphics.RadialGradient(0f, 0f, Math.hypot(r.width() / 2.0, r.height() / 2.0).toFloat(), intArrayOf(0, 0, (l.adj.vignette * 2.2f).toInt().coerceAtMost(230) shl 24), floatArrayOf(0f, .5f, 1f), android.graphics.Shader.TileMode.CLAMP)
                    c.drawRect(r, APaint().apply { shader = g; blendMode = ABlend.SRC_ATOP })
                }
                c.restore()
            }
            "text" -> {
                val size = l.w * w / 6; val tp = textPaint(l, size); val lines = l.text.split('\n'); c.save(); c.translate(l.cx * w, l.cy * h); c.rotate(l.rot); tp.textAlign = APaint.Align.CENTER; val lh = size * 1.06f
                lines.forEachIndexed { i, t -> c.drawText(t, 0f, (i - (lines.size - 1) / 2f) * lh + size * .35f, tp) }; c.restore()
            }
            "shape" -> {
                val lw = l.w * w; val lh = lw * l.ratio; val r = RectF(-lw / 2, -lh / 2, lw / 2, lh / 2)
                val sp = APaint(1).apply { color = l.color; strokeWidth = l.stroke * maxOf(w, h); style = if (l.fill && l.shape !in setOf("line", "arrow")) APaint.Style.FILL else APaint.Style.STROKE; strokeCap = APaint.Cap.ROUND; strokeJoin = APaint.Join.ROUND }
                c.save(); c.translate(l.cx * w, l.cy * h); c.rotate(l.rot)
                when (l.shape) {
                    "ellipse" -> c.drawOval(r, sp); "line" -> c.drawLine(r.left, 0f, r.right, 0f, sp)
                    "arrow" -> { val s = lw * .16f; c.drawLine(r.left, 0f, r.right, 0f, sp); c.drawLine(r.right, 0f, r.right - s, -s * .7f, sp); c.drawLine(r.right, 0f, r.right - s, s * .7f, sp) }
                    "round" -> c.drawRoundRect(r, minOf(lw, lh) * .2f, minOf(lw, lh) * .2f, sp); else -> c.drawRect(r, sp)
                }
                c.restore()
            }
        }
        if (l.dabs.isNotEmpty()) strokes(c, l.dabs, w, h)
        if (group) c.restore()
    }
}
/** Half the size of a layer, as fractions of the picture. */
private fun half(l: Layer, p: Pic): Offset {
    val a = p.w.toFloat() / p.h
    if (l.kind != "text") return Offset(l.w / 2, l.w * l.ratio * a / 2)
    val tp = textPaint(l, 100f); val ls = l.text.split('\n'); return Offset(ls.maxOf { tp.measureText(it) } / 100f * l.w / 6 / 2, ls.size * 1.06f * l.w / 6 * a / 2)
}
private fun near(l: Layer, s: Offset, p: Pic, m: Float) = half(l, p).let { Math.abs(s.x - l.cx) < it.x + m && Math.abs(s.y - l.cy) < it.y + m }
/** How much to enlarge a turned picture so no empty corners show. */
private fun straighten(w: Float, h: Float, a: Float): Float { val r = Math.toRadians(Math.abs(a).toDouble()); val c = Math.cos(r); val s = Math.sin(r); return maxOf((w * c + h * s) / w, (w * s + h * c) / h).toFloat() }
private inline fun DrawScope.clipped(l: Float, t: Float, r: Float, b: Float, f: () -> Unit) { drawContext.canvas.save(); drawContext.canvas.clipRect(l, t, r, b); f(); drawContext.canvas.restore() }
private inline fun DrawScope.turned(a: Float, c: Offset, f: () -> Unit) { drawContext.canvas.save(); drawContext.transform.rotate(a, c); f(); drawContext.canvas.restore() }
private val WHOLE = Rect(0f, 0f, 1f, 1f)
private fun corners(r: Rect) = listOf(r.topLeft, r.topRight, r.bottomRight, r.bottomLeft)

/** The editor's state: the picture, its history and the tool in hand. */
private class ImageState(val vm: AppVm, val file: File) {
    var pic by mutableStateOf<Pic?>(null); var first by mutableStateOf<Pic?>(null); val undo = mutableStateListOf<Pic>(); val redo = mutableStateListOf<Pic>(); private var before: Pic? = null
    var tool by mutableStateOf<String?>(null); var sel by mutableLongStateOf(0L); var brush by mutableStateOf("paint"); var color by mutableIntStateOf(0xFFE5281E.toInt()); var size by mutableFloatStateOf(.02f)
    var crop by mutableStateOf(WHOLE); var ratio by mutableStateOf<Float?>(null); var angle by mutableFloatStateOf(0f); var quad by mutableStateOf<List<Offset>?>(null); var area by mutableStateOf<List<Offset>>(emptyList()); var lasso by mutableStateOf(false); var compare by mutableStateOf(false)
    /** Preview-sized results of the slow passes, by layer. */
    val small = mutableStateMapOf<Long, Triple<Bitmap, Adjust, Bitmap>>()
    val dirty get() = pic != first
    val cur get() = pic?.layers?.firstOrNull { it.id == sel }
    val target get() = cur?.takeIf { it.bmp != null } ?: pic?.layers?.first()
    fun put(n: Pic, record: Boolean = true) { if (record) { pic?.let { undo.add(it) }; if (undo.size > 40) undo.removeAt(0); redo.clear(); while (undo.size > 1 && held() > 700_000_000L) undo.removeAt(0) }; pic = n }
    /** Bytes of picture kept for undo. The same bitmap in several steps counts once. */
    private fun held(): Long { val s = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<Bitmap, Boolean>()); undo.forEach { p -> p.layers.forEach { l -> l.bmp?.let(s::add) } }; return s.sumOf { it.byteCount.toLong() } }
    private val shown = java.util.WeakHashMap<Bitmap, Bitmap>()
    /** What the screen can draw: very large pictures are shown through a smaller copy, and exported from the real one. */
    fun view(b: Bitmap): Bitmap = if (b.byteCount < 64_000_000) b else shown.getOrPut(b) { val k = 3600f / maxOf(b.width, b.height); Bitmap.createScaledBitmap(b, (b.width * k).toInt().coerceAtLeast(1), (b.height * k).toInt().coerceAtLeast(1), true) }
    fun change(id: Long, record: Boolean = true, b: (Layer) -> Layer) { val p = pic ?: return; put(p.copy(layers = p.layers.map { if (it.id == id) b(it) else it }), record) }
    fun add(l: Layer) { put(pic!!.copy(layers = pic!!.layers + l)); sel = l.id; vm.haptics.select() }
    fun swap(i: Int, j: Int) { val p = pic!!; put(p.copy(layers = p.layers.toMutableList().apply { add(j, removeAt(i)) })); vm.haptics.snap() }
    /** A drag or slider move is one step in the history, however many values it passes. */
    fun hold() { if (before == null) before = pic }
    fun release() { before?.let { if (it != pic) { undo.add(it); redo.clear() } }; before = null }
    fun full(x: Pic = pic!!): Bitmap { val b = Bitmap.createBitmap(x.w, x.h, Bitmap.Config.ARGB_8888); drawPic(ACanvas(b), x, x.w.toFloat(), x.h.toFloat()) { l -> l.bmp?.let { if (l.adj.slow) slow(it, l.adj) else it } }; return b }
    /** Cropping, turning and resizing change every layer together, so each keeps its place. */
    fun geometry(label: String, g: (Bitmap) -> Bitmap) = vm.attempt(label) {
        val x = pic!!; val n = withContext(Dispatchers.Default) {
            val base = x.layers.first(); val src = if (base.dabs.isEmpty()) base.bmp!! else full(Pic(x.w, x.h, listOf(base.copy(opacity = 1f, on = true, adj = Adjust())))); val b = g(src)
            listOf(base.copy(bmp = b, ratio = b.height.toFloat() / b.width, dabs = emptyList())) + x.layers.drop(1).map { l -> val r = g(full(Pic(x.w, x.h, listOf(l.copy(opacity = 1f, blend = "Normal", on = true))))); Layer(l.id, if (l.kind == "text") l.text.lines().first().take(18) else l.name, "image", r, ratio = r.height.toFloat() / r.width, opacity = l.opacity, blend = l.blend, on = l.on) }
        }
        val b = n.first().bmp!!; put(Pic(b.width, b.height, n)); crop = WHOLE; angle = 0f; quad = null; vm.haptics.done()
    }
    fun turn(b: Bitmap, a: Float, flip: Boolean = false): Bitmap = Bitmap.createBitmap(b, 0, 0, b.width, b.height, android.graphics.Matrix().apply { if (flip) postScale(-1f, 1f); postRotate(a) }, true)
    fun applyCrop() { val c = crop; val a = angle; val q = quad; geometry("Cropping") { b ->
        if (q != null) Images.perspective(b, q.flatMap { listOf(it.x * b.width, it.y * b.height) }.toFloatArray())
        else {
            var s = b
            if (a != 0f) { s = Bitmap.createBitmap(b.width, b.height, Bitmap.Config.ARGB_8888); ACanvas(s).apply { translate(b.width / 2f, b.height / 2f); rotate(a); val k = straighten(b.width.toFloat(), b.height.toFloat(), a); scale(k, k); drawBitmap(b, -b.width / 2f, -b.height / 2f, APaint(APaint.FILTER_BITMAP_FLAG)) } }
            val l = (c.left * b.width).toInt(); val t = (c.top * b.height).toInt(); Bitmap.createBitmap(s, l, t, (c.width * b.width).toInt().coerceIn(1, b.width - l), (c.height * b.height).toInt().coerceIn(1, b.height - t))
        } } }
    fun areaPath(w: Float, h: Float) = if (lasso) spline(area, w, h).apply { close() } else android.graphics.Path().apply { addRect(minOf(area[0].x, area[1].x) * w, minOf(area[0].y, area[1].y) * h, maxOf(area[0].x, area[1].x) * w, maxOf(area[0].y, area[1].y) * h, android.graphics.Path.Direction.CW) }
    fun cut(b: Bitmap): Bitmap { val r = Bitmap.createBitmap(b.width, b.height, Bitmap.Config.ARGB_8888); ACanvas(r).apply { clipPath(areaPath(b.width.toFloat(), b.height.toFloat())); drawBitmap(b, 0f, 0f, null) }; return r }
}

@Composable fun ImageEditor(vm: AppVm, file: File, f: Format, onBack: () -> Unit) {
    val o = omni; val scope = rememberCoroutineScope(); val s = remember(file) { ImageState(vm, file) }; val ctx = androidx.compose.ui.platform.LocalContext.current; var real by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    val got by load(file) { val z = Images.size(file, f.id); real = z; val m = android.app.ActivityManager.MemoryInfo().also { (ctx.getSystemService(android.content.Context.ACTIVITY_SERVICE) as android.app.ActivityManager).getMemoryInfo(it) }.totalMem; Images.decode(file, f.id, z?.let { Images.editSide(it.first, it.second, m) } ?: 0, Work(vm.files.work)) }
    var sheet by remember { mutableStateOf<String?>(null) }; var words by remember { mutableStateOf<Layer?>(null) }; var saving by remember { mutableStateOf(false) }
    LaunchedEffect(got) { got?.value?.let { b -> if (s.pic == null) { s.pic = Pic(b.width, b.height, listOf(Layer(1, "Photo", "base", b, ratio = b.height.toFloat() / b.width))); s.first = s.pic } } }
    val p = s.pic
    // Slow passes run on a preview-sized copy off the main thread; the last good result stays up meanwhile.
    p?.layers?.forEach { l -> l.bmp?.let { src -> val key = l.adj.slowPart; LaunchedEffect(l.id, src, key) {
        if (s.small[l.id]?.let { it.first === src && it.second == key } == true) return@LaunchedEffect
        if (key.slow) delay(30)
        s.small[l.id] = Triple(src, key, withContext(Dispatchers.Default) { val m = maxOf(src.width, src.height); val b = if (m > 1500) Bitmap.createScaledBitmap(src, (src.width * 1500f / m).toInt().coerceAtLeast(1), (src.height * 1500f / m).toInt().coerceAtLeast(1), true) else src; if (key.slow) slow(b, key) else b })
    } } }
    fun export(to: String, q: Int, over: Boolean) { scope.launch { val n = if (over) file.name else vm.name(Names.base(file.name) + " edited", to) ?: return@launch; saving = true
        try { val t = vm.files.saveAs(file, n, over) { d -> Images.encode(s.full(), to, q, d, Work(vm.files.work)); if (to in Images.EXIF_OUT) Images.copyExif(file, d) }; s.first = s.pic; vm.haptics.done(); vm.toast = "Saved as ${t.name}." }
        catch (e: Throwable) { if (e is CancellationException) throw e; vm.haptics.failed(); vm.toast = if (e is OutOfMemoryError) "There isn't enough memory for this many layers at full size." else e.message } finally { saving = false } } }
    BackHandler { if (s.tool != null) { s.tool = null; s.area = emptyList(); s.quad = null } else if (s.dirty) sheet = "leave" else onBack() }
    val overlay = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> u?.let { vm.attempt("Adding") { val x = vm.files.import(it); val b = withContext(Dispatchers.IO) { Images.decode(x, Detector.detect(x).format.id, 2400) }; s.add(Layer(System.nanoTime(), Names.base(x.name).take(18), "image", b, w = .5f, ratio = b.height.toFloat() / b.width)); s.tool = "layers" } } }
    fun cutOut() = vm.attempt("Finding the subject") {
        val l = s.target!!; val r = try { SubjectSegmentation.getClient(SubjectSegmenterOptions.Builder().enableForegroundBitmap().build()).process(InputImage.fromBitmap(l.bmp!!, 0)).await() } catch (e: Exception) { fail("Cut out needs a small model from Google Play services. Connect to the internet once, then try again in a minute.", e) }
        val b = r.foregroundBitmap ?: fail("No clear subject was found."); s.change(l.id) { it.copy(bmp = b) }; vm.haptics.done()
    }
    Table(under = { if (got?.error != null) Broken(got!!.error!!, Modifier.align(Alignment.Center)) else if (p == null) Loading() else Stage(s, p) { words = it } }, over = {
        EditorBar(Names.base(file.name), p?.let { "${it.w} × ${it.h}" } ?: "", onBack = { if (s.dirty) sheet = "leave" else onBack() }, undo = { s.undo.removeLastOrNull()?.let { s.redo.add(s.pic!!); s.pic = it } }, redo = { s.redo.removeLastOrNull()?.let { s.undo.add(s.pic!!); s.pic = it } }, canUndo = s.undo.isNotEmpty(), canRedo = s.redo.isNotEmpty(), save = if (s.dirty) "Export" else null, saving = saving, onSave = { sheet = "export" }, more = { sheet = "more" })
        if (p != null) Dock(listOf(Tool("adjust", "Adjust", Ic.gear), Tool("crop", "Crop", Ic.crop), Tool("filter", "Filters", Ic.wand), Tool("brush", "Brush", Ic.brush), Tool("text", "Text", Ic.type), Tool("shape", "Shapes", Ic.shape), Tool("image", "Picture", Ic.image), Tool("area", "Select", Ic.select), Tool("cutout", "Cut out", Ic.sparkle), Tool("layers", "Layers", Ic.layers)), s.tool, Modifier.align(Alignment.BottomCenter), onPick = { t ->
            s.area = emptyList(); s.quad = null
            when (t) { "image" -> overlay.launch(arrayOf("image/*")); "cutout" -> cutOut(); else -> { s.tool = if (s.tool == t) null else t; if (t == "text" && s.cur?.kind != "text" && s.tool != null) words = Layer(0, "Text", "text", w = .6f, cy = .3f) } }
        }) { t -> ToolOptions(s, p, t, { words = it }) { sheet = it } }
    })
    words?.let { l -> Prompt("Text", l.text, "Type here", if (l.id == 0L) "Add" else "Done", onNo = { words = null; if (l.id == 0L) s.tool = null }) { t -> words = null; if (l.id == 0L) { s.add(l.copy(id = System.nanoTime(), text = t)); s.tool = "text" } else s.change(l.id) { it.copy(text = t) } } }
    when (sheet) {
        "export" -> ExportSheet(vm.files.canOverwrite(file) && f.id in setOf("jpg", "png", "webp", "bmp"), f.id, p!!.layers.size > 1, p.w to p.h, real?.takeIf { s.undo.none { u -> u.w != p.w || u.h != p.h } && it.first > p.w }, { sheet = null }) { to, q, over -> sheet = null; export(to, q, over) }
        "leave" -> Sheet("Export your changes?", { sheet = null }) { MenuRow("Export", Ic.check) { sheet = "export" }; MenuRow("Discard changes", Ic.trash, color = o.p.danger) { sheet = null; onBack() }; Spacer(Modifier.height(14.dp)) }
        "more" -> Sheet(null, { sheet = null }) { SwitchRow("Show the original", "Compare before and after", s.compare) { s.compare = it }; MenuRow("Read text in this picture", Ic.ocr) { sheet = null; vm.tool("ocr", listOf(file)) }; ShareRows(vm, file) { sheet = null }; MenuRow("Edit picture details", Ic.note) { sheet = "exif" }; MenuRow("Details", Ic.info) { sheet = "info" }; Spacer(Modifier.height(14.dp)) }
        "info" -> InfoSheet(file, file.name, vm) { sheet = null }
        "exif" -> ExifSheet(vm, file, f) { sheet = null }
        "resize" -> { var w by remember { mutableStateOf("${p!!.w}") }; val n = w.toIntOrNull() ?: 0; Sheet("Resize", { sheet = null }) { Column(Modifier.padding(20.dp), Arrangement.spacedBy(14.dp)) { Field(w, { w = it.filter { c -> c.isDigit() } }, "Width in pixels", number = true); Txt("New size: $n × ${n.toLong() * p!!.h / p.w}", color = o.p.ink2); Primary("Resize", Modifier.fillMaxWidth(), enabled = n in 1..12000 && n.toLong() * n * p.h / p.w < 60_000_000) { sheet = null; val h = n * p.h / p.w; s.geometry("Resizing") { Bitmap.createScaledBitmap(it, n, h.coerceAtLeast(1), true) } } } } }
    }
}

/** The picture itself, with every gesture. */
@Composable private fun Stage(s: ImageState, p: Pic, onWords: (Layer) -> Unit) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val width = constraints.maxWidth.toFloat(); val height = constraints.maxHeight.toFloat(); val dp = LocalDensity.current.density; val tool = s.tool; val vm = s.vm
    val top = if (tool == null) 0f else 84 * dp; val low = if (tool == null) 0f else 200 * dp; val room = height - top - low; val fit = minOf(width / p.w, room / p.h)
    var z by remember { mutableFloatStateOf(1f) }; var pan by remember { mutableStateOf(Offset.Zero) }; var dab by remember { mutableStateOf<Dab?>(null) }
    val iw = p.w * fit * z; val ih = p.h * fit * z; val org = Offset((width - iw) / 2 + pan.x, top + (room - ih) / 2 + pan.y)
    val oN by rememberUpdatedState(org); val wN by rememberUpdatedState(iw); val hN by rememberUpdatedState(ih)
    fun nn(q: Offset) = Offset((q.x - oN.x) / wN, (q.y - oN.y) / hN)
    fun dabTarget(b: Dab, pc: Pic) = if (b.erase) s.sel.takeIf { it != 0L } ?: pc.layers.last().id else pc.layers.lastOrNull { it.kind == "paint" && it.on }?.id
    Canvas(Modifier.fillMaxSize().semantics { contentDescription = "Picture, ${p.w} by ${p.h}" }.pointerInput(tool, s.brush, s.lasso) { awaitEachGesture {
        val d = awaitFirstDown(); val at = nn(d.position); val pc = s.pic!!; val start = s.crop; var mode = "pan"; var corner = -1; var moved = false; var hitL: Layer? = null; var snapX = false; var snapY = false
        val hit = pc.layers.drop(1).lastOrNull { it.on && it.kind != "paint" && near(it, at, pc, .02f) }
        when (tool) {
            "brush" -> { mode = "dab"; dab = Dab(listOf(at), s.size / z, s.color, s.brush == "erase") }
            "area" -> { mode = "area"; s.area = listOf(at) }
            "crop" -> { corner = (s.quad ?: corners(s.crop)).indexOfFirst { (Offset(it.x * wN, it.y * hN) - Offset(at.x * wN, at.y * hN)).getDistance() < 34 * dp }; mode = if (corner >= 0) "corner" else if (s.quad == null && s.crop.contains(at)) "crop" else "pan" }
            "text", "layers", "shape" -> { hitL = pc.layers.firstOrNull { it.id == s.sel && it.kind !in setOf("base", "paint") && near(it, at, pc, .03f) } ?: hit; if (hitL != null) { s.sel = hitL.id; mode = "layer"; s.hold() } }
        }
        do {
            val e = awaitPointerEvent(); val n = e.changes.count { it.pressed }; val zz = e.calculateZoom(); val rr = e.calculateRotation(); val pp = e.calculatePan(); if (pp != Offset.Zero || zz != 1f) moved = true
            if (n >= 2 && mode != "layer") {
                mode = "zoom"; dab = null; if (tool == "area") s.area = emptyList(); val c = e.calculateCentroid(); val nz = (z * zz).coerceIn(1f, 10f); val k = nz / z
                pan = if (nz == 1f) Offset.Zero else pan + pp - (c - Offset(width / 2, top + room / 2) - pan) * (k - 1); z = nz
            } else when (mode) {
                "dab" -> e.changes.firstOrNull { it.pressed }?.let { ch -> dab = dab?.let { it.copy(points = it.points + nn(ch.position)) } }
                "pan" -> if (z > 1f) pan += pp
                "area" -> e.changes.firstOrNull()?.let { val q = nn(it.position); s.area = if (s.lasso) s.area + q else listOf(at, q) }
                "layer" -> s.change(s.sel, false) { l ->
                    var x = l.cx + pp.x / wN; var y = l.cy + pp.y / hN; val nx = n == 1 && Math.abs(x - .5f) < .012f; val ny = n == 1 && Math.abs(y - .5f) < .012f
                    if (nx && !snapX || ny && !snapY) vm.haptics.snap(); if (nx && Math.abs(pp.x) < 6) x = .5f; if (ny && Math.abs(pp.y) < 6) y = .5f; snapX = nx; snapY = ny
                    var r = l.rot + rr; val sq = Math.round(r / 90) * 90f; if (n >= 2 && Math.abs(r - sq) < 2.5f && Math.abs(rr) < 1.5f) { if (l.rot != sq) vm.haptics.snap(); r = sq }
                    l.copy(cx = x, cy = y, w = (l.w * zz).coerceIn(.03f, 6f), rot = r)
                }
                "crop" -> s.crop = s.crop.translate((pp.x / wN).coerceIn(-s.crop.left, 1 - s.crop.right), (pp.y / hN).coerceIn(-s.crop.top, 1 - s.crop.bottom))
                "corner" -> e.changes.firstOrNull()?.let { ch ->
                    val q = nn(ch.position).let { v -> Offset(v.x.coerceIn(0f, 1f), v.y.coerceIn(0f, 1f)) }; val quad = s.quad
                    if (quad != null) s.quad = quad.mapIndexed { i, v -> if (i == corner) q else v }
                    else {
                        var l = start.left; var t = start.top; var r = start.right; var b = start.bottom; if (corner == 0 || corner == 3) l = minOf(q.x, r - .05f) else r = maxOf(q.x, l + .05f); if (corner < 2) t = minOf(q.y, b - .05f) else b = maxOf(q.y, t + .05f)
                        val rt = s.ratio; if (rt != null) { val hh = (r - l) * pc.w / pc.h / rt; if (corner < 2) t = b - hh else b = t + hh }
                        if (t >= 0f && b <= 1f) s.crop = Rect(l, t, r, b)
                    }
                }
            }
            e.changes.forEach { it.consume() }
        } while (e.changes.any { it.pressed })
        dab?.let { b -> val id = dabTarget(b, pc); if (id != null) s.change(id) { it.copy(dabs = it.dabs + b) } else s.add(Layer(System.nanoTime(), "Paint", "paint", dabs = listOf(b))) }; dab = null
        if (mode == "layer") s.release(); if (!moved && tool == null && hit != null) { s.sel = hit.id; s.tool = "layers"; vm.haptics.select() }; if (!moved && tool == "text" && hitL?.kind == "text") onWords(hitL)
    } }) {
        val check = 10.dp.toPx(); val base = p.layers.first()
        clipped(org.x, org.y, org.x + iw, org.y + ih) {
            if (!base.on || base.bmp?.hasAlpha() == true || base.dabs.isNotEmpty()) { drawRect(Color(0xFFE9EBEE), org, Size(iw, ih)); var y = 0; while (y * check < ih) { var x = y % 2; while (x * check < iw) { drawRect(Color(0xFFCBD0D7), org + Offset(x * check, y * check), Size(check, check)); x += 2 }; y++ } }
            val n = drawContext.canvas.nativeCanvas; n.save(); n.translate(org.x, org.y); if (tool == "crop" && s.angle != 0f) { n.translate(iw / 2, ih / 2); n.rotate(s.angle); val k = straighten(iw, ih, s.angle); n.scale(k, k); n.translate(-iw / 2, -ih / 2) }
            n.saveLayer(0f, 0f, iw, ih, null); val live = dab; val id = live?.let { dabTarget(it, p) }
            val show = if (s.compare) s.first!! else if (live == null) p else if (id != null) p.copy(layers = p.layers.map { if (it.id == id) it.copy(dabs = it.dabs + live) else it }) else p.copy(layers = p.layers + Layer(0, "", "paint", dabs = listOf(live)))
            drawPic(n, show, iw, ih) { l -> if (s.compare) l.bmp?.let(s::view) else s.small[l.id]?.takeIf { it.first === l.bmp || l.adj.slow }?.third ?: l.bmp?.let(s::view) }; n.restore(); n.restore()
        }
        fun px(v: Offset) = Offset(org.x + v.x * iw, org.y + v.y * ih)
        if (tool == "crop") {
            val q = s.quad; val cs = (q ?: corners(s.crop)).map(::px); val frame = Path().apply { cs.forEachIndexed { i, a -> if (i == 0) moveTo(a.x, a.y) else lineTo(a.x, a.y) }; close() }
            drawPath(Path().apply { fillType = PathFillType.EvenOdd; addRect(Rect(org, Size(iw, ih))); addPath(frame) }, Color.Black.copy(alpha = .55f))
            if (q == null) { val r = Rect(cs[0], cs[2]); for (k in 1..2) { drawLine(Color.White.copy(alpha = .4f), Offset(r.left + r.width * k / 3, r.top), Offset(r.left + r.width * k / 3, r.bottom)); drawLine(Color.White.copy(alpha = .4f), Offset(r.left, r.top + r.height * k / 3), Offset(r.right, r.top + r.height * k / 3)) } }
            drawPath(frame, Color.White, style = Stroke(1.5.dp.toPx())); cs.forEach { drawCircle(Color.Black.copy(alpha = .3f), 10.dp.toPx(), it); drawCircle(Color.White, 8.dp.toPx(), it) }
        }
        if (s.area.size > 1) { val a = s.areaPath(iw, ih).asComposePath().apply { translate(org) }; drawPath(a, Color.Black, style = Stroke(1.6.dp.toPx())); drawPath(a, Color.White, style = Stroke(1.6.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 12f)))) }
        s.cur?.takeIf { it.kind !in setOf("base", "paint") && tool in setOf("text", "layers", "shape") }?.let { l -> val h = half(l, p); val c = px(Offset(l.cx, l.cy)); turned(l.rot, c) { drawRect(Color.White, Offset(c.x - h.x * iw - 8, c.y - h.y * ih - 8), Size(h.x * iw * 2 + 16, h.y * ih * 2 + 16), style = Stroke(1.6.dp.toPx())) }; if (l.cx == .5f) drawLine(Color(0xFFD18BFF), Offset(c.x, org.y), Offset(c.x, org.y + ih), 1.2.dp.toPx()); if (l.cy == .5f) drawLine(Color(0xFFD18BFF), Offset(org.x, c.y), Offset(org.x + iw, c.y), 1.2.dp.toPx()) }
    }
}

private val ADJ = listOf("light" to "Light", "contrast" to "Contrast", "exposure" to "Exposure", "colour" to "Colour", "highlights" to "Highlights", "shadows" to "Shadows", "warmth" to "Warmth", "tint" to "Tint", "sharp" to "Sharpness", "blur" to "Blur", "vignette" to "Vignette")
@Composable private fun Act(i: androidx.compose.ui.graphics.vector.ImageVector, n: String, enabled: Boolean = true, tint: Color = omni.p.ink, turn: Float = 0f, f: () -> Unit) = Box(Modifier.size(44.dp).alpha(if (enabled) 1f else .35f).press(enabled, onClick = f), Alignment.Center) { Glyph(i, n, tint = tint, modifier = Modifier.graphicsLayer { rotationZ = turn }) }

@Composable private fun ToolOptions(s: ImageState, p: Pic, t: String, onWords: (Layer) -> Unit, open: (String) -> Unit) { val o = omni; val vm = s.vm; val cur = s.cur; val tg = s.target!!; var field by remember { mutableStateOf("light") }
    when (t) {
        "adjust" -> Column {
            Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) { ADJ.forEach { (k, n) -> val v = tg.adj[k]; Chip(if (v != 0) "$n ${if (v > 0) "+" else ""}$v" else n, field == k) { field = k } } }
            Dial(tg.adj[field], if (field in setOf("sharp", "blur", "vignette")) 0 else -100, vm, onStart = { s.hold() }, onEnd = { s.release() }) { v -> s.hold(); s.change(tg.id, false) { it.copy(adj = it.adj.with(field, v)) } }
        }
        "filter" -> LazyRow(Modifier.padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(horizontal = 6.dp)) { items(FILTERS) { (n, m) -> val on = tg.adj.filter == n; val b = s.small[tg.id]?.third
            Column(Modifier.semantics { selected = on }.press { vm.haptics.tick(Haptics.Group.EDIT); s.change(tg.id) { it.copy(adj = it.adj.copy(filter = n)) } }, Arrangement.spacedBy(5.dp), Alignment.CenterHorizontally) {
                Box(Modifier.size(64.dp).border(if (on) 2.6.dp else 0.dp, if (on) o.p.accent else Color.Transparent, RoundedCornerShape(18.dp)).padding(3.dp).clip(RoundedCornerShape(15.dp)).background(o.p.panel)) { b?.let { x -> Image(remember(x) { val k = 128f / minOf(x.width, x.height); Bitmap.createScaledBitmap(x, (x.width * k).toInt().coerceAtLeast(1), (x.height * k).toInt().coerceAtLeast(1), true).asImageBitmap() }, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, colorFilter = m?.let { ColorFilter.colorMatrix(ColorMatrix(it.array.copyOf())) }) } }
                Txt(n.ifEmpty { "Original" }, Type.label) } } }
        "crop" -> Column {
            Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) { listOf<Pair<Float?, String>>(null to "Free", 1f to "1:1", .8f to "4:5", 4 / 3f to "4:3", 16 / 9f to "16:9", 9 / 16f to "9:16").forEach { (r, n) -> Chip(n, s.quad == null && s.ratio == r) { s.quad = null; s.ratio = r; if (r != null) { val pr = p.w.toFloat() / p.h; s.crop = if (r < pr) { val w = r / pr; Rect((1 - w) / 2, 0f, (1 + w) / 2, 1f) } else { val h = pr / r; Rect(0f, (1 - h) / 2, 1f, (1 + h) / 2) } } } }; Chip("Perspective", s.quad != null) { s.quad = if (s.quad == null) listOf(Offset(.1f, .1f), Offset(.9f, .1f), Offset(.9f, .9f), Offset(.1f, .9f)) else null } }
            if (s.quad == null) Dial(Math.round(s.angle * 10), -300, vm, 300, { "%.1f°".format(it / 10f) }) { s.angle = it / 10f }
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { Act(Ic.rotate, "Turn right") { s.geometry("Turning") { s.turn(it, 90f) } }; Act(Ic.flip, "Mirror") { s.geometry("Mirroring") { s.turn(it, 0f, true) } }; Act(Ic.zoom, "Resize") { open("resize") }; Spacer(Modifier.weight(1f)); Primary("Apply", height = 46.dp, enabled = s.quad != null || s.crop != WHOLE || s.angle != 0f) { s.applyCrop() } }
        }
        "brush" -> Column { Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) { Chip("Paint", s.brush == "paint") { s.brush = "paint" }; Chip("Erase", s.brush == "erase") { s.brush = "erase" }; if (s.brush == "paint") Inks(s.color, modifier = Modifier.weight(1f)) { s.color = it!! } else Txt("Erases ${(cur ?: p.layers.last()).name.lowercase()}", Type.detail, modifier = Modifier.weight(1f)) }; Slide(s.size, .003f..0.12f, Modifier.padding(horizontal = 6.dp), label = "Brush size") { s.size = it } }
        "text" -> if (cur?.kind == "text") Column {
            Row(verticalAlignment = Alignment.CenterVertically) { Act(Ic.doc, "Edit words") { onWords(cur) }; Inks(cur.color, modifier = Modifier.weight(1f)) { c -> s.change(cur.id) { it.copy(color = c!!) } } }
            Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) { listOf("sans-serif-condensed" to "Condensed", "sans-serif" to "Sans", "serif" to "Serif", "monospace" to "Mono", "cursive" to "Script", "casual" to "Casual").forEach { (k, n) -> Chip(n, cur.font == k) { s.change(cur.id) { it.copy(font = k) } } }; Chip("Bold", cur.bold) { s.change(cur.id) { it.copy(bold = !it.bold) } } }
        } else Quiet("Add text", Modifier.padding(6.dp), Ic.plus) { onWords(Layer(0, "Text", "text", w = .6f, cy = .3f)) }
        "shape" -> Column {
            Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) { listOf("rect" to "Box", "round" to "Rounded", "ellipse" to "Circle", "line" to "Line", "arrow" to "Arrow").forEach { (k, n) -> Chip(n, false, icon = Ic.plus) { s.add(Layer(System.nanoTime(), n, "shape", shape = k, w = .4f, ratio = if (k == "ellipse") 1f else .6f, color = s.color)) } } }
            if (cur?.kind == "shape") { Row(verticalAlignment = Alignment.CenterVertically) { Chip("Filled", cur.fill) { s.change(cur.id) { it.copy(fill = !it.fill) } }; Inks(cur.color, modifier = Modifier.weight(1f)) { c -> s.color = c!!; s.change(cur.id) { it.copy(color = c) } } }; Slide(cur.stroke, .002f..0.05f, Modifier.padding(horizontal = 6.dp), label = "Line width", onDone = { s.release() }) { v -> s.hold(); s.change(cur.id, false) { it.copy(stroke = v) } } } else Inks(s.color) { s.color = it!! }
        }
        "area" -> Column {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { Chip("Box", !s.lasso) { s.lasso = false; s.area = emptyList() }; Chip("Freehand", s.lasso) { s.lasso = true; s.area = emptyList() } }
            if (s.area.size < 2) Txt("Drag over the part you want.", Type.detail.copy(fontSize = 14.sp), modifier = Modifier.padding(10.dp)) else LazyRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                item { Quiet("To new layer", icon = Ic.layers, height = 44.dp) { vm.attempt("Copying") { val b = withContext(Dispatchers.Default) { s.cut(s.full()) }; s.add(Layer(System.nanoTime(), "Selection", "image", b, ratio = b.height.toFloat() / b.width)); s.area = emptyList(); s.tool = "layers" } } }
                item { Quiet("Blur it", icon = Ic.water, height = 44.dp) { vm.attempt("Blurring") { val b = withContext(Dispatchers.Default) { val x = s.full(); val q = Bitmap.createScaledBitmap(x, (x.width / 6).coerceAtLeast(1), (x.height / 6).coerceAtLeast(1), true); s.cut(Bitmap.createScaledBitmap(Images.blur(q, maxOf(q.width, q.height) / 38f), x.width, x.height, true)) }; s.add(Layer(System.nanoTime(), "Blurred area", "image", b, ratio = b.height.toFloat() / b.width)); s.area = emptyList() } } }
                item { Quiet("Remove it", icon = Ic.mask, height = 44.dp) { vm.attempt("Removing") { val b = withContext(Dispatchers.Default) { val r = tg.bmp!!.copy(Bitmap.Config.ARGB_8888, true); r.setHasAlpha(true); ACanvas(r).drawPath(s.areaPath(r.width.toFloat(), r.height.toFloat()), APaint(1).apply { blendMode = ABlend.CLEAR }); r }; s.change(tg.id) { it.copy(bmp = b) }; s.area = emptyList(); vm.haptics.remove() } } }
            }
        }
        "layers" -> Column {
            LazyColumn(Modifier.heightIn(max = 216.dp)) { items(p.layers.reversed(), { it.id }) { l -> val i = p.layers.indexOf(l); val on = l.id == s.sel
                Row(Modifier.animateItem().fillMaxWidth().height(54.dp).semantics { selected = on }.press { s.sel = if (on) 0 else l.id; vm.haptics.select() }.then(if (on) Modifier.droplet(17.dp) else Modifier).padding(horizontal = 6.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                    Box(Modifier.size(40.dp).clip(RoundedCornerShape(11.dp)).background(Color(0xFF4A5058)), Alignment.Center) { val b = s.small[l.id]?.third; if (b != null) Image(b.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) else Glyph(when (l.kind) { "text" -> Ic.type; "paint" -> Ic.brush; else -> Ic.shape }, tint = Color.White) }
                    Column(Modifier.weight(1f)) { Txt(if (l.kind == "text") l.text.lines().first().ifBlank { "Text" } else l.name, Type.name.copy(fontSize = 15.sp), lines = 1); Txt("${l.blend}, ${Math.round(l.opacity * 100)}%", Type.detail.copy(fontSize = 12.sp), lines = 1) }
                    if (on) { Act(Ic.down, "Move up", i > 0 && i < p.layers.lastIndex, turn = 180f) { s.swap(i, i + 1) }; Act(Ic.down, "Move down", i > 1) { s.swap(i, i - 1) } }
                    Act(Ic.eye, if (l.on) "Hide ${l.name}" else "Show ${l.name}", tint = o.p.ink.copy(alpha = if (l.on) 1f else .35f)) { s.change(l.id) { it.copy(on = !it.on) }; vm.haptics.tick(Haptics.Group.EDIT) }
                } } }
            if (cur != null) {
                Row(verticalAlignment = Alignment.CenterVertically) { Slide(cur.opacity, modifier = Modifier.weight(1f).padding(horizontal = 6.dp), label = "Opacity", onDone = { s.release() }) { v -> s.hold(); s.change(cur.id, false) { it.copy(opacity = v) } }
                    Act(Ic.copy, "Duplicate layer") { val c = cur.copy(id = System.nanoTime(), name = cur.name + " copy", kind = if (cur.kind == "base") "image" else cur.kind); s.put(p.copy(layers = p.layers.toMutableList().apply { add(p.layers.indexOf(cur) + 1, c) })); s.sel = c.id; vm.haptics.select() }
                    Act(Ic.trash, "Delete layer", cur.kind != "base", o.p.danger) { s.put(p.copy(layers = p.layers - cur)); s.sel = 0; vm.haptics.remove() } }
                if (cur.kind != "base") Chips(BLENDS.keys.map { it to it }, cur.blend) { b -> s.change(cur.id) { it.copy(blend = b) } }
            }
        }
    }
}

/** The ruler from the design: drag the ticks, feel each ten, double-tap to reset. */
@Composable fun Dial(value: Int, min: Int, vm: AppVm, max: Int = 100, show: (Int) -> String = { "$it" }, onStart: () -> Unit = {}, onEnd: () -> Unit = {}, onChange: (Int) -> Unit) {
    val o = omni; val v by rememberUpdatedState(value); val ch by rememberUpdatedState(onChange); val st by rememberUpdatedState(onStart); val en by rememberUpdatedState(onEnd); var acc by remember { mutableFloatStateOf(0f) }; val span = (max - min) / 200f
    Box(Modifier.fillMaxWidth().height(58.dp).semantics { contentDescription = "Amount"; stateDescription = show(value); progressBarRangeInfo = ProgressBarRangeInfo(value.toFloat(), min.toFloat()..max.toFloat()); setProgress { ch(it.toInt().coerceIn(min, max)); en(); true } }
        .pointerInput(min, max) { detectTapGestures(onDoubleTap = { st(); ch(0); en(); vm.haptics.snap() }) }
        .pointerInput(min, max) { detectHorizontalDragGestures({ acc = v.toFloat(); st() }, { en() }, { en() }) { c, d -> c.consume(); acc = (acc - d / density / 3.2f * maxOf(span, .5f)).coerceIn(min.toFloat(), max.toFloat()); var n = Math.round(acc); if (Math.abs(n) <= maxOf(1, (max - min) / 150)) n = 0; if (n != v) { if (n == 0 || n == min || n == max) vm.haptics.limit() else if (v / 5 != n / 5) vm.haptics.step(); ch(n) } } }
        .drawBehind {
            val g = 3.2.dp.toPx() / maxOf(span, .5f); val mid = size.width / 2; val step = if (max - min > 300) 10 else 4; val y = 32.dp.toPx(); var t = min
            while (t <= max) { val x = mid + (t - value) * g; if (x in 0f..size.width) { val f = 1f - Math.abs(x - mid) / mid; val big = t % (step * 5) == 0; val r = (if (big) 9 else 6).dp.toPx(); drawLine(o.p.ink.copy(alpha = (.18f + .6f * f) * if (big) 1f else .62f), Offset(x, y - r), Offset(x, y + r), 1.6.dp.toPx(), StrokeCap.Round) }; t += step }
            val z = mid - value * g; if (z in 0f..size.width) drawCircle(o.p.ink, 2.2.dp.toPx(), Offset(z, 50.dp.toPx())); drawLine(o.p.accent, Offset(mid, y - 14.dp.toPx()), Offset(mid, y + 14.dp.toPx()), 3.dp.toPx(), StrokeCap.Round)
        }, Alignment.TopCenter) { Txt(show(value), Type.detail.copy(fontSize = 13.sp, lineHeight = 14.sp)) }
}

@Composable private fun ExportSheet(canOver: Boolean, own: String, layers: Boolean, size: Pair<Int, Int>, real: Pair<Int, Int>?, onClose: () -> Unit, go: (String, Int, Boolean) -> Unit) { var to by remember { mutableStateOf(if (own in setOf("jpg", "png", "webp")) own else "jpg") }; var q by remember { mutableFloatStateOf(92f) }
    Sheet("Export", onClose) { Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 18.dp), Arrangement.spacedBy(12.dp)) {
        Segments(listOf("jpg" to "JPG", "png" to "PNG", "webp" to "WebP", "tiff" to "TIFF"), to) { to = it }; if (to in setOf("jpg", "webp")) Column(Modifier.fillMaxWidth().panel(22.dp)) { SlideRow("Quality", q, 30f..100f, { "${it.toInt()}" }) { q = it } }
        Txt(listOfNotNull(if (layers) "Layers are merged in the exported picture." else null, if (to == "jpg") "Transparent areas turn white." else null).let { listOf(if (real != null) "Exports at ${size.first} × ${size.second}. The original is ${real.first} × ${real.second}, which is more than this phone can edit at once." else "Exports at ${size.first} × ${size.second}, every pixel of it.") + it }.joinToString(" "), Type.detail.copy(fontSize = 14.sp), omni.p.ink2)
        Primary("Export a copy", Modifier.fillMaxWidth(), Ic.copy) { go(to, q.toInt(), false) }; if (canOver) Quiet("Replace the original", Modifier.fillMaxWidth(), Ic.check, height = 52.dp) { go(own, q.toInt(), true) } } } }

@Composable private fun ExifSheet(vm: AppVm, file: File, f: Format, onClose: () -> Unit) { val t = listOf("ImageDescription" to "Description", "Artist" to "Artist", "Copyright" to "Copyright", "DateTimeOriginal" to "Date taken, like 2026:12:30 11:20:00"); val v = remember { mutableStateMapOf<String, String>().apply { runCatching { val e = androidx.exifinterface.media.ExifInterface(file); t.forEach { put(it.first, e.getAttribute(it.first) ?: "") } } } }
    Sheet("Picture details", onClose) { if (f.id !in Images.EXIF_OUT) Txt("Details can be edited in JPG, PNG and WebP pictures.", modifier = Modifier.padding(22.dp)) else Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 18.dp), Arrangement.spacedBy(12.dp)) { t.forEach { (k, n) -> Field(v[k] ?: "", { v[k] = it }, n) }
        Primary("Save", Modifier.fillMaxWidth()) { onClose(); val vals = v.toMap(); vm.attempt { val r = vm.files.saveAs(file, file.name, vm.files.canOverwrite(file)) { d -> file.copyTo(d, true); Images.editExif(d, vals.mapValues { it.value.ifBlank { null } }) }; vm.toast = "Saved to ${r.name}."; vm.haptics.done() } } } } }
