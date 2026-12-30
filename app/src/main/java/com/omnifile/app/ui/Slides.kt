package com.omnifile.app.ui

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.omnifile.app.*
import com.omnifile.app.design.*
import com.omnifile.engine.*
import com.omnifile.engine.Align as TAlign
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File

@Composable private fun SlideImage(p: Pptx, part: String?, k: Int, v: Int, lock: Mutex, wpx: Int, modifier: Modifier) {
    var b by remember { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(p, v, part, wpx) { if (part != null) b = withContext(Dispatchers.Default) { lock.withLock { runCatching { p.render(k, wpx.coerceIn(80, 2600)) }.getOrNull() } } ?: b }
    Box(modifier.background(Color.White)) { b?.let { Image(it.asImageBitmap(), "Slide ${k + 1}", Modifier.fillMaxSize()) } }
}

@Composable fun SlideScreen(vm: AppVm, file: File, onBack: () -> Unit) {
    val o = omni; val scope = rememberCoroutineScope(); var pp by remember { mutableStateOf<Pptx?>(null) }; var err by remember { mutableStateOf<String?>(null) }; var at by remember { mutableIntStateOf(0) }; var v by remember { mutableIntStateOf(0) }; var sel by remember { mutableIntStateOf(-1) }; var dirty by remember { mutableStateOf(false) }; var saving by remember { mutableStateOf(false) }; var sheet by remember { mutableStateOf<String?>(null) }; var show by remember { mutableStateOf(false) }
    val undo = remember { mutableStateListOf<File>() }; val redo = remember { mutableStateListOf<File>() }; val dir = remember { File(vm.files.work, "ppt_${System.nanoTime()}").apply { mkdirs() } }; val lock = remember { Mutex() }
    LaunchedEffect(file) { withContext(Dispatchers.IO) { try { pp = Pptx.open(file) } catch (e: Throwable) { err = e.message ?: "This presentation can't be opened." } } }
    DisposableEffect(Unit) { onDispose { dir.deleteRecursively() } }
    val p = pp; val slides = remember(p, v) { p?.slides.orEmpty() }; val shapes = remember(p, v, at) { slides.getOrNull(at)?.let { p!!.shapes(it) }.orEmpty() }; val cur = shapes.getOrNull(sel)
    fun snap() = File(dir, "u_${System.nanoTime()}.pptx").also { p!!.save(it) }
    fun act(g: (Pptx, String) -> Unit) { vm.attempt { lock.withLock { val s = withContext(Dispatchers.IO) { snap() }; g(p!!, slides[at]); undo.add(s) }; if (undo.size > 25) undo.removeAt(0); redo.clear(); dirty = true; v++; vm.haptics.select() } }
    fun step(a: MutableList<File>, b: MutableList<File>) { val f = a.removeLastOrNull() ?: return; vm.attempt { b.add(withContext(Dispatchers.IO) { snap() }); pp = withContext(Dispatchers.IO) { Pptx.open(f) }; sel = -1; at = at.coerceAtMost(pp!!.slides.lastIndex); v++; dirty = true } }
    fun save(over: Boolean, then: () -> Unit = {}) { scope.launch { saving = true
        try { val t = vm.files.saveAs(file, if (over) file.name else Names.base(file.name) + " edited." + file.extension.ifBlank { "pptx" }, over) { p!!.save(it) }; dirty = false; vm.haptics.done(); vm.toast = "Saved as ${t.name}."; then() }
        catch (e: Throwable) { if (e is CancellationException) throw e; vm.haptics.failed(); vm.toast = e.message } finally { saving = false } } }
    val pic = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> u?.let { vm.attempt("Adding") {
        val f = vm.files.import(it); val b = withContext(Dispatchers.IO) { Images.decode(f, Detector.detect(f).format.id, 2000) }; val al = Images.hasAlpha(b); val by = java.io.ByteArrayOutputStream().also { x -> (if (al) b else Images.flatten(b)).compress(if (al) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 90, x) }.toByteArray()
        val w = minOf(p!!.width * .5f, p.height * .7f * b.width / b.height); val h = w * b.height / b.width; val n = shapes.size; act { d, s -> d.addPicture(s, by, if (al) "png" else "jpg", (d.width - w) / 2, (d.height - h) / 2, w, h); sel = n } } } }
    BackHandler { if (show) show = false else if (sel >= 0) sel = -1 else if (dirty) sheet = "leave" else onBack() }
    if (show && p != null) { Show(p, slides, at, v, lock, { at = it }) { show = false }; return }
    Table(under = { if (err != null) Broken(err!!, Modifier.align(Alignment.Center)) else if (p == null || slides.isEmpty()) Loading() else Column(Modifier.fillMaxSize().padding(top = topPad())) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp), Alignment.Center) {
            val r = p.width / p.height; val wide = minOf(constraints.maxWidth.toFloat(), constraints.maxHeight * r); val k = wide / p.width; var live by remember { mutableStateOf<Rect?>(null) }
            Box(Modifier.width(with(LocalDensity.current) { wide.toDp() }).aspectRatio(r).shadow(16.dp, RoundedCornerShape(4.dp))) {
                SlideImage(p, slides[at], at, v, lock, wide.toInt(), Modifier.fillMaxSize())
                Canvas(Modifier.fillMaxSize().semantics { contentDescription = "Slide ${at + 1}, ${shapes.size} items" }
                    .pointerInput(shapes, k) { detectTapGestures { q -> val h = shapes.indices.lastOrNull { j -> val s = shapes[j]; s.editable && q.x / k in s.x - 4..s.x + s.w + 4 && q.y / k in s.y - 4..s.y + s.h + 4 }; if (h != null && h == sel && shapes[h].kind == Shape.Kind.SHAPE) sheet = "text" else { sel = h ?: -1; if (h != null) vm.haptics.select() } } }
                    .pointerInput(shapes, sel, k) { val s = shapes.getOrNull(sel) ?: return@pointerInput; var grip = false
                        detectDragGestures({ q -> grip = (Offset((s.x + s.w) * k, (s.y + s.h) * k) - q).getDistance() < 30.dp.toPx(); live = Rect(s.x, s.y, s.x + s.w, s.y + s.h) }, { live?.let { l -> act { d, _ -> d.setBounds(s, l.left, l.top, l.width, l.height) } }; live = null }, { live = null }) { c, d -> c.consume()
                            live = live?.let { l -> if (grip) { val w = maxOf(l.width + d.x / k, 10f); Rect(l.left, l.top, l.left + w, if (s.kind == Shape.Kind.PICTURE) l.top + w * s.h / s.w else maxOf(l.bottom + d.y / k, l.top + 8)) } else { val n = l.translate(d.x / k, d.y / k); val gap = p.width / 2 - n.center.x; if (Math.abs(gap) < 3 && Math.abs(d.x) < 4) { if (Math.abs(l.center.x - p.width / 2) > .1f) vm.haptics.snap(); n.translate(gap, 0f) } else n } } } }) {
                    cur?.let { s -> val b = live ?: Rect(s.x, s.y, s.x + s.w, s.y + s.h); val c = Color(0xFF1F62D6); drawRect(c, Offset(b.left * k, b.top * k), Size(b.width * k, b.height * k), style = Stroke(1.8.dp.toPx())); val g = Offset(b.right * k, b.bottom * k); drawCircle(Color.White, 8.dp.toPx(), g); drawCircle(c, 8.dp.toPx(), g, style = Stroke(2.dp.toPx())); if (live != null && Math.abs(b.center.x - p.width / 2) < .2f) drawLine(Color(0xFF8A35C4), Offset(size.width / 2, 0f), Offset(size.width / 2, size.height), 1.5.dp.toPx()) } } } }
        LazyRow(Modifier.padding(vertical = 10.dp), contentPadding = PaddingValues(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            itemsIndexed(slides, { _, s -> s }) { k, s -> Column(Modifier.animateItem().semantics { selected = k == at }.press { if (k == at) sheet = "slide" else { at = k; sel = -1; vm.haptics.tick() } }, Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) { SlideImage(p, s, k, v, lock, 260, Modifier.width(104.dp).aspectRatio(p.width / p.height).border(if (k == at) 2.6.dp else 0.dp, if (k == at) o.p.accent else Color.Transparent, RoundedCornerShape(8.dp)).padding(3.dp).clip(RoundedCornerShape(5.dp))); Txt("${k + 1}", Type.detail) } }
            item { Box(Modifier.width(104.dp).aspectRatio(p.width / p.height).press { act { d, _ -> at = d.addSlide(at, null); sel = -1 } }.panel(8.dp), Alignment.Center) { Glyph(Ic.plus, "Add a slide") } } }
        Spacer(Modifier.navigationBarsPadding().height(if (cur == null) 92.dp else 148.dp))
    } }, over = {
        EditorBar(Names.base(file.name), if (slides.isEmpty()) "" else "Slide ${at + 1} of ${slides.size}", onBack = { if (dirty) sheet = "leave" else onBack() }, undo = { step(undo, redo) }, redo = { step(redo, undo) }, canUndo = undo.isNotEmpty(), canRedo = redo.isNotEmpty(), save = if (dirty) "Save" else null, saving = saving, onSave = { sheet = "save" }, more = { sheet = "more" })
        if (p != null && slides.isNotEmpty()) Dock(listOf(Tool("play", "Present", Ic.play), Tool("text", "Text", Ic.type), Tool("pic", "Picture", Ic.image), Tool("shape", "Shapes", Ic.shape), Tool("bg", "Background", Ic.palette), Tool("move", "Transition", Ic.swap), Tool("slide", "Slide", Ic.pages), Tool("notes", "Notes", Ic.note)), null, Modifier.align(Alignment.BottomCenter), onPick = { t -> when (t) { "play" -> show = true; "text" -> { val n = shapes.size; act { d, s -> d.addShape(s, "rect", "New text", d.width * .25f, d.height * .42f, d.width * .5f, 48f, null); sel = n } }; "pic" -> pic.launch(arrayOf("image/*")); else -> sheet = t } }) { _ ->
            if (cur != null) Row(Modifier.horizontalScroll(rememberScrollState()).height(50.dp), verticalAlignment = Alignment.CenterVertically) {
                @Composable fun B(i: ImageVector, n: String, f: () -> Unit) { Box(Modifier.size(46.dp).press(onClick = f), Alignment.Center) { Glyph(i, n) } }
                if (cur.kind == Shape.Kind.SHAPE) { val sz = remember(v, sel, at) { p.fontSize(slides[at], cur) }; B(Ic.doc, "Edit text") { sheet = "text" }; B(Ic.down, "Smaller") { act { d, _ -> d.styleText(cur, size = (sz - 2).coerceAtLeast(6f)) } }; Txt("${sz.toInt()}", Type.name); B(Ic.plus, "Larger") { act { d, _ -> d.styleText(cur, size = sz + 2) } }; B(Ic.bold, "Bold") { act { d, _ -> val on = cur.node.deep("rPr").any { it.att("b") == "1" }; d.styleText(cur, bold = !on) } }; B(Ic.left, "Align left") { act { d, _ -> d.styleText(cur, align = TAlign.START) } }; B(Ic.center, "Centre") { act { d, _ -> d.styleText(cur, align = TAlign.CENTER) } }; Row(Modifier.width(300.dp)) { Inks(null) { c -> act { d, _ -> d.styleText(cur, color = c) } } } }
                B(Ic.copy, "Duplicate") { act { _, _ -> cur.node.parentNode.appendChild(cur.node.cloneNode(true)) } }; B(Ic.trash, "Delete") { act { _, _ -> cur.node.detach(); sel = -1 }; vm.haptics.remove() } } }
    })
    when (sheet) {
        "leave" -> LeaveSheet(vm.files.canOverwrite(file), file.name, { sheet = null }, { ov -> sheet = null; save(ov, onBack) }, { sheet = null; onBack() })
        "save" -> SaveSheet(vm.files.canOverwrite(file), file.name, { sheet = null }) { save(it) }
        "text" -> cur?.let { s -> var t by remember { mutableStateOf(p!!.text(s).replace('\u2028', '\n')) }; Sheet("Text", { sheet = null }) { Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 18.dp), Arrangement.spacedBy(12.dp)) { Field(t, { t = it }, "Type here", lines = 5, focus = true); Primary("Done", Modifier.fillMaxWidth()) { sheet = null; act { d, _ -> d.setText(s, t) } } } } }
        "shape" -> { var c by remember { mutableIntStateOf(0xFF1F62D6.toInt()) }; Sheet("Add a shape", { sheet = null }) { Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 18.dp), Arrangement.spacedBy(10.dp)) { Inks(c) { c = it!! }; FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { listOf("rect" to "Box", "roundRect" to "Rounded box", "ellipse" to "Circle", "triangle" to "Triangle", "rightArrow" to "Arrow").forEach { (k, n) -> Quiet(n) { sheet = null; val at0 = shapes.size; act { d, s -> d.addShape(s, k, null, d.width * .35f, d.height * .3f, d.width * .3f, d.height * .3f, c); sel = at0 } } } } } } }
        "bg" -> Sheet("Background", { sheet = null }) { Inks(null, Swatches + listOf(0xFFF3F5F8, 0xFFEAF1FF, 0xFFFFF6E3, 0xFF0F1B33).map { it.toInt() }, Modifier.padding(16.dp)) { c -> act { d, s -> d.setBackground(s, c!!) } }; Spacer(Modifier.height(10.dp)) }
        "move" -> { val now = remember(v, at) { p!!.transition(slides[at]) }; Sheet("Transition", { sheet = null }) { Txt("Plays in PowerPoint. OmniFile's own slideshow slides between pages.", Type.detail.copy(fontSize = 14.sp), o.p.ink2, Modifier.padding(horizontal = 22.dp)); listOf(null to "None", "fade" to "Fade", "push" to "Push", "wipe" to "Wipe", "split" to "Split", "cover" to "Cover").forEach { (k, n) -> MenuRow(n, if (k == now) Ic.check else Ic.swap) { sheet = null; act { d, s -> d.setTransition(s, k) } } }; Spacer(Modifier.height(14.dp)) } }
        "slide" -> Sheet("Slide ${at + 1}", { sheet = null }) { MenuRow("Duplicate", Ic.copy) { sheet = null; act { d, _ -> at = d.addSlide(at, at) } }; MenuRow("New slide after this", Ic.plus) { sheet = null; act { d, _ -> at = d.addSlide(at, null) } }; MenuRow("Move earlier", Ic.back, enabled = at > 0) { act { d, _ -> d.moveSlide(at, at - 1); at-- } }; MenuRow("Move later", Ic.next, enabled = at < slides.lastIndex) { act { d, _ -> d.moveSlide(at, at + 1); at++ } }; MenuRow("Delete", Ic.trash, color = o.p.danger, enabled = slides.size > 1) { sheet = null; act { d, _ -> d.removeSlide(at); at = at.coerceAtMost(d.slides.lastIndex); sel = -1 } }; Spacer(Modifier.height(14.dp)) }
        "notes" -> Sheet("Speaker notes", { sheet = null }) { Txt(p!!.notes(slides[at]).ifBlank { "This slide has no notes." }, modifier = Modifier.padding(22.dp)) }
        "info" -> InfoSheet(file, file.name, vm) { sheet = null }
        "more" -> Sheet(null, { sheet = null }) { MenuRow("Save as PDF", Ic.pdf) { sheet = null; vm.attempt("Making the PDF") { val x = Names.free(vm.files.outDir, Names.base(file.name), "pdf"); withContext(Dispatchers.IO) { lock.withLock { DocSpans.slidesToPdf(p!!, x, Work(vm.files.work)) }; Validator.check(x, "pdf") }; vm.files.scan(listOf(x)); vm.haptics.done(); vm.open(x) } }; ShareRows(vm, file) { sheet = null }; MenuRow("Details", Ic.info) { sheet = "info" }; Spacer(Modifier.height(14.dp)) }
    }
}

/** Full-screen slideshow. Tap for the next slide, swipe either way, hold to leave. */
@Composable private fun Show(p: Pptx, slides: List<String>, start: Int, v: Int, lock: Mutex, onPage: (Int) -> Unit, onEnd: () -> Unit) {
    val ctx = LocalContext.current; val view = LocalView.current; val scope = rememberCoroutineScope(); val ps = rememberPagerState(start) { slides.size }
    DisposableEffect(Unit) {
        val act = ctx as android.app.Activity; val ic = WindowCompat.getInsetsController(act.window, view); ic.hide(WindowInsetsCompat.Type.systemBars()); view.keepScreenOn = true; val old = act.requestedOrientation; if (p.width > p.height) act.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        onDispose { ic.show(WindowInsetsCompat.Type.systemBars()); view.keepScreenOn = false; act.requestedOrientation = old }
    }
    LaunchedEffect(ps.currentPage) { onPage(ps.currentPage) }
    Box(Modifier.fillMaxSize().background(Color.Black)) { HorizontalPager(ps, Modifier.fillMaxSize(), beyondViewportPageCount = 1) { k ->
        BoxWithConstraints(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures(onLongPress = { onEnd() }) { scope.launch { if (ps.currentPage < slides.lastIndex) ps.animateScrollToPage(ps.currentPage + 1) else onEnd() } } }, Alignment.Center) { val r = p.width / p.height; val w = minOf(constraints.maxWidth.toFloat(), constraints.maxHeight * r); SlideImage(p, slides[k], k, v, lock, w.toInt(), Modifier.width(with(LocalDensity.current) { w.toDp() }).aspectRatio(r)) } } }
}
