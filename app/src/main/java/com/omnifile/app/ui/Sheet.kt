package com.omnifile.app.ui

import android.graphics.Bitmap
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnifile.app.*
import com.omnifile.app.design.*
import com.omnifile.engine.*
import com.omnifile.engine.Align as TAlign
import kotlinx.coroutines.*
import org.apache.poi.ss.usermodel.HorizontalAlignment
import java.io.File

private fun ref(r: Int, c: Int) = Sheets.colName(c) + "${r + 1}"

@Composable fun SheetScreen(vm: AppVm, file: File, f: Format, onBack: () -> Unit) {
    val o = omni; val scope = rememberCoroutineScope(); val fm = LocalFocusManager.current; var pw by remember { mutableStateOf<String?>(null) }; var ask by remember { mutableStateOf(false) }; var bk by remember { mutableStateOf<Sheets?>(null) }; var err by remember { mutableStateOf<String?>(null) }
    var i by remember { mutableIntStateOf(0) }; var v by remember { mutableIntStateOf(0) }; var a by remember { mutableStateOf(0 to 0) }; var z by remember { mutableStateOf(0 to 0) }; var input by remember { mutableStateOf("") }; var typing by remember { mutableStateOf(false) }; var dirty by remember { mutableStateOf(false) }; var saving by remember { mutableStateOf(false) }; var sheet by remember { mutableStateOf<String?>(null) }; var zoom by remember { mutableFloatStateOf(1f) }; var hits by remember { mutableStateOf<List<Pair<Int, Int>>>(emptyList()) }; var grp by remember { mutableStateOf("cell") }
    val undo = remember { mutableStateListOf<File>() }; val redo = remember { mutableStateListOf<File>() }; val dir = remember { File(vm.files.work, "sheet_${System.nanoTime()}").apply { mkdirs() } }; val can = f.edit == Support.FULL; val flat = f.id in setOf("csv", "tsv")
    LaunchedEffect(pw) { withContext(Dispatchers.IO) { try { bk = Sheets.open(file, f.id, pw) } catch (e: NeedsPassword) { ask = true } catch (e: Throwable) { if (pw != null) { ask = true; vm.toast = e.message } else err = e.message ?: "This workbook can't be opened." } } }
    DisposableEffect(Unit) { onDispose { bk?.close(); dir.deleteRecursively() } }
    val b = bk; val r0 = minOf(a.first, z.first); val r1 = maxOf(a.first, z.first); val c0 = minOf(a.second, z.second); val c1 = maxOf(a.second, z.second)
    LaunchedEffect(a, i, v, b) { b?.let { input = it.input(i, a.first, a.second); typing = false } }
    fun snap() = File(dir, "u_${System.nanoTime()}.xlsx").also { x -> x.outputStream().use { b!!.book.write(it) } }
    fun act(g: (Sheets) -> Unit) { if (!can) { vm.toast = "Convert this file to XLSX to edit it."; return }; vm.attempt { val s = if (b!!.rows(i).toLong() * b.cols(i) < 400_000) withContext(Dispatchers.IO) { snap() } else null; g(b); s?.let { undo.add(it) }; if (undo.size > 25) undo.removeAt(0); redo.clear(); dirty = true; v++; vm.haptics.select() } }
    fun step(p: MutableList<File>, q: MutableList<File>) { val x = p.removeLastOrNull() ?: return; vm.attempt { q.add(withContext(Dispatchers.IO) { snap() }); val n = withContext(Dispatchers.IO) { Sheets.open(x, if (b!!.book is org.apache.poi.hssf.usermodel.HSSFWorkbook) "xls" else "xlsx") }; n.carry(b!!); b.close(); bk = n; i = i.coerceAtMost(n.names.lastIndex); v++; dirty = true } }
    fun commit(down: Boolean = true) { val t = input; val at = a; typing = false; act { it.set(i, at.first, at.second, t) }; if (down) { a = at.first + 1 to at.second; z = a } }
    fun save(over: Boolean, then: () -> Unit = {}) { scope.launch { saving = true
        try { var left = 0; val t = vm.files.saveAs(file, if (over) file.name else Names.base(file.name) + " edited." + file.extension, over) { x -> left = b!!.save(x) }; dirty = false; vm.haptics.done(); vm.toast = "Saved as ${t.name}." + if (flat) " This format keeps plain values from the first sheet." else (if (b!!.password != null) " It still needs the same password." else "") + (if (left > 0) " $left formula${if (left == 1) " uses" else "s use"} functions OmniFile can't calculate. Excel will update them when it opens the file." else ""); then() }
        catch (e: Throwable) { if (e is CancellationException) throw e; vm.haptics.failed(); vm.toast = e.message } finally { saving = false } } }
    BackHandler { if (typing) { typing = false; fm.clearFocus(); input = b?.input(i, a.first, a.second) ?: "" } else if (dirty) sheet = "leave" else onBack() }
    Table(under = { if (err != null) Broken(err!!, Modifier.align(Alignment.Center)) else if (b == null) Loading() else Column(Modifier.fillMaxSize().padding(top = topPad()).imePadding()) {
        Row(Modifier.padding(horizontal = 12.dp).fillMaxWidth().height(50.dp).panel(18.dp).padding(horizontal = 12.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            Txt(ref(a.first, a.second) + if (a != z) ":" + ref(z.first, z.second) else "", Type.name.copy(fontSize = 14.sp), o.p.ink2); Box(Modifier.width(1.dp).height(24.dp).background(o.p.edge))
            BasicTextField(input, { input = it; typing = true }, Modifier.weight(1f).semantics { contentDescription = "Formula bar" }, enabled = can, textStyle = Type.body.copy(color = o.p.ink, fontFamily = if (input.startsWith("=")) Mono else Sans, fontSize = 15.sp), singleLine = true, cursorBrush = SolidColor(o.p.accent), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next), keyboardActions = KeyboardActions { commit() })
            if (typing) { Box(Modifier.size(38.dp).press { typing = false; fm.clearFocus(); input = b.input(i, a.first, a.second) }, Alignment.Center) { Glyph(Ic.close, "Cancel") }; Box(Modifier.size(38.dp).press { commit(false); fm.clearFocus() }, Alignment.Center) { Glyph(Ic.check, "Enter", tint = o.p.good) } }
        }
        if (typing && input.startsWith("=")) LazyRow(Modifier.padding(top = 6.dp), contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) { items(listOf("SUM(", "AVERAGE(", "COUNT(", "MIN(", "MAX(", "IF(", "ROUND(", "VLOOKUP(", "SUMIF(", "COUNTIF(", "TODAY()", "CONCATENATE(")) { x -> Chip(x.trimEnd('(', ')'), false) { input += x } } }
        Grid(b, i, v, a, z, zoom, hits, { zoom = it }, Modifier.weight(1f).padding(top = 8.dp), vm) { p, q ->
            if (typing && input.startsWith("=")) { val x = ref(p.first, p.second) + if (p != q) ":" + ref(q.first, q.second) else ""; input = input.replace(Regex("[A-Z]{1,3}\\d+(:[A-Z]{1,3}\\d+)?$"), "") + x } else { if (typing) commit(false); a = p; z = q }
        }
        LazyRow(Modifier.fillMaxWidth().background(o.p.solid).padding(vertical = 7.dp), contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) { itemsIndexed(b.names) { k, n -> Chip(n, k == i) { if (k == i) sheet = "tab" else { i = k; a = 0 to 0; z = a } } }; if (can && !flat) item { Chip("New sheet", false, icon = Ic.plus) { act { var n = 1; while ("Sheet$n" in it.names) n++; it.addSheet("Sheet$n"); i = it.names.lastIndex } } } }
        if (!typing) Spacer(Modifier.navigationBarsPadding().height(if (can) 142.dp else 0.dp))
    } }, over = {
        EditorBar(Names.base(file.name), if (dirty) "Not saved yet" else b?.let { x -> remember(x, i, v, a, z) { summary(x, i, r0, c0, r1, c1) } } ?: "", onBack = { if (dirty) sheet = "leave" else onBack() }, undo = { step(undo, redo) }, redo = { step(redo, undo) }, canUndo = undo.isNotEmpty(), canRedo = redo.isNotEmpty(), save = if (dirty) "Save" else null, saving = saving, onSave = { sheet = "save" }, more = { sheet = "more" })
        if (b != null && can && !typing) { val lk = remember(a, i, v) { b.look(i, a.first, a.second) }
            @Composable fun B(ic: ImageVector, n: String, on: Boolean = false, g: () -> Unit) { Box(Modifier.size(46.dp).semantics { selected = on }.press(onClick = g).then(if (on) Modifier.droplet(16.dp) else Modifier), Alignment.Center) { Glyph(ic, n) } }
            @Composable fun Q(n: String, ic: ImageVector? = null, g: () -> Unit) { Quiet(n, icon = ic, height = 42.dp, onClick = g) }
            Dock(listOf(Tool("cell", "Cells", Ic.table), Tool("color", "Colour", Ic.palette), Tool("num", "Number", Ic.hash), Tool("rows", "Rows", Ic.list), Tool("data", "Data", Ic.sort)), grp, Modifier.align(Alignment.BottomCenter), onPick = { grp = it }) { g -> Row(Modifier.horizontalScroll(rememberScrollState()).height(52.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) { when (g) {
                "cell" -> { B(Ic.bold, "Bold", lk.bold) { act { it.style(i, r0, c0, r1, c1, bold = !lk.bold) } }; B(Ic.italic, "Italic", lk.italic) { act { it.style(i, r0, c0, r1, c1, italic = !lk.italic) } }; B(Ic.left, "Align left") { act { it.style(i, r0, c0, r1, c1, align = HorizontalAlignment.LEFT) } }; B(Ic.center, "Centre", lk.align == TAlign.CENTER) { act { it.style(i, r0, c0, r1, c1, align = HorizontalAlignment.CENTER) } }; B(Ic.right, "Align right", lk.align == TAlign.END) { act { it.style(i, r0, c0, r1, c1, align = HorizontalAlignment.RIGHT) } }; B(Ic.rect, "Borders", lk.border) { act { it.style(i, r0, c0, r1, c1, border = !lk.border) } }; B(Ic.wrap, "Wrap text", lk.wrap) { act { it.style(i, r0, c0, r1, c1, wrap = !lk.wrap) } }; Q("Merge") { act { it.merge(i, r0, c0, r1, c1) } }; Q("Unmerge") { act { it.unmerge(i, r0, c0, r1, c1) } } }
                "color" -> { Glyph(Ic.type, "Text colour", 18.dp); Row(Modifier.width(230.dp)) { Inks(lk.color) { c -> act { it.style(i, r0, c0, r1, c1, color = c) } } }; Glyph(Ic.water, "Fill", 18.dp); Row(Modifier.width(290.dp)) { Inks(lk.fill, listOf(0xFFFFF2B8, 0xFFD6F2E3, 0xFFD8E8FF, 0xFFFFDCD6, 0xFFEADCF8, 0xFFE9EDF2, 0xFF1F62D6, 0xFF10794A).map { it.toInt() }, none = true) { c -> act { if (c == null) it.style(i, r0, c0, r1, c1, clearFill = true) else it.style(i, r0, c0, r1, c1, fill = c) } } } }
                "num" -> listOf("General" to "General", "0.00" to "0.00", "#,##0" to "1,000", "\"₹\"#,##0.00" to "₹", "$#,##0.00" to "$", "0%" to "%", "dd-mmm-yyyy" to "Date", "@" to "Text").forEach { (k, n) -> Q(n) { act { it.style(i, r0, c0, r1, c1, format = k) } } }
                "rows" -> { Q("Row above") { act { it.insertRow(i, r0) } }; Q("Delete row") { act { s -> for (k in r1 downTo r0) s.deleteRow(i, k) } }; Q("Column left") { act { it.insertCol(i, c0) } }; Q("Delete column") { act { s -> for (k in c1 downTo c0) s.deleteCol(i, k) } }; Q("Wider") { act { s -> for (k in c0..c1) s.setWidthPx(i, k, s.widthPx(i, k) * 1.25f) } }; Q("Narrower") { act { s -> for (k in c0..c1) s.setWidthPx(i, k, s.widthPx(i, k) * .8f) } }; Q(if (b.frozen(i) == (r0 to c0) && a != (0 to 0)) "Unfreeze" else "Freeze above and left") { act { if (it.frozen(i) == (r0 to c0)) it.freeze(i, 0, 0) else it.freeze(i, r0, c0) } }; Q("Clear") { act { s -> for (r in r0..minOf(r1, s.rows(i))) for (c in c0..c1) s.set(i, r, c, "") } } }
                else -> { Q("Sum") { act { s -> val multi = r1 > r0; val t = if (multi) r1 + 1 else r0; var from = if (multi) r0 else r0 - 1; if (!multi) while (from > 0 && s.isNumber(i, from - 1, c0)) from--; if (t > 0 && from in 0 until t) for (c in c0..c1) s.set(i, t, c, "=SUM(${ref(from, c)}:${ref(t - 1, c)})") else vm.toast = "Put the cursor under some numbers, or select them." } }; Q("Sort A to Z") { act { it.sort(i, c0, true, true) } }; Q("Sort Z to A") { act { it.sort(i, c0, false, true) } }; Q("Highlight rule") { sheet = "rule" }; Q("Chart", Ic.chart) { sheet = "chart" }; Q("Find", Ic.search) { sheet = "find" } }
            } } }
        }
    })
    if (ask) Prompt("This workbook is protected", "", "Password", "Open", true, onNo = onBack) { ask = false; pw = it }
    when (sheet) {
        "leave" -> LeaveSheet(vm.files.canOverwrite(file), file.name, { sheet = null }, { ov -> sheet = null; save(ov, onBack) }, { sheet = null; onBack() })
        "save" -> SaveSheet(vm.files.canOverwrite(file), file.name, { sheet = null }, { if (flat) MenuRow("Save as Excel", Ic.table, "Keeps formulas, colours and sheets") { sheet = null; vm.attempt("Saving") { val x = Names.free(vm.files.outDir, Names.base(file.name), "xlsx"); withContext(Dispatchers.IO) { b!!.recalculate(); x.outputStream().use { b.book.write(it) } }; vm.files.scan(listOf(x)); vm.toast = "Saved as ${x.name}." } } }) { save(it) }
        "tab" -> Sheet(b!!.names[i], { sheet = null }) { MenuRow("Rename", Ic.type) { sheet = "rename" }; MenuRow("Delete sheet", Ic.trash, color = o.p.danger, enabled = b.names.size > 1) { sheet = null; act { it.removeSheet(i); i = 0 } }; Spacer(Modifier.height(14.dp)) }
        "rename" -> Prompt("Rename sheet", b!!.names[i], "Name", "Rename", onNo = { sheet = null }) { n -> sheet = null; act { it.renameSheet(i, n) } }
        "rule" -> { var gt by remember { mutableStateOf(true) }; var n by remember { mutableStateOf("") }; Sheet("Highlight cells", { sheet = null }) { Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 18.dp), Arrangement.spacedBy(12.dp)) { Segments(listOf(true to "Greater than", false to "Less than"), gt) { gt = it }; Field(n, { n = it }, "Number", number = true); Primary("Highlight", Modifier.fillMaxWidth(), enabled = n.toDoubleOrNull() != null) { sheet = null; act { it.highlightRule(i, r0, c0, r1, c1, gt, n, 0xFFFFD9A0.toInt()) } } } } }
        "find" -> { var q by remember { mutableStateOf("") }; var w by remember { mutableStateOf("") }; Sheet("Find and replace", { sheet = null }) { Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 18.dp), Arrangement.spacedBy(12.dp)) { Field(q, { q = it; hits = b!!.find(i, it) }, "Find", icon = Ic.search, focus = true); Field(w, { w = it }, "Replace with"); Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Quiet(if (hits.isEmpty()) "Nothing found" else "Next of ${hits.size}", Modifier.weight(1f), enabled = hits.isNotEmpty(), height = 52.dp) { a = hits.firstOrNull { it.first > a.first || it.first == a.first && it.second > a.second } ?: hits[0]; z = a; sheet = null }; Primary("Replace all", Modifier.weight(1f), enabled = hits.isNotEmpty()) { sheet = null; act { vm.toast = "${it.replaceAll(i, q, w)} cells changed."; hits = emptyList() } } } } } }
        "chart" -> { val g = remember(i, v, a, z) { if (a != z) intArrayOf(r0, c0, r1, c1) else block(b!!, i, a.first) }; ChartSheet(b!!, i, g[0], g[1], g[2], g[3], vm) { sheet = null } }
        "info" -> InfoSheet(file, file.name, vm) { sheet = null }
        "more" -> Sheet(null, { sheet = null }) { MenuRow("Find and replace", Ic.search) { sheet = "find" }; if (!can) MenuRow("Convert to XLSX and edit", Ic.table) { sheet = null; vm.attempt("Converting") { val n = withContext(Dispatchers.IO) { Engines.graph.run(file, file.name, f.id, "xlsx", ConvertOptions(), vm.files.outDir, Work(vm.files.work)).files[0] }; vm.open(n) } }; MenuRow("Chart from selection", Ic.chart) { sheet = "chart" }
            MenuRow("Save as PDF", Ic.pdf) { sheet = null; vm.attempt("Making the PDF") { val x = Names.free(vm.files.outDir, Names.base(file.name), "pdf"); withContext(Dispatchers.IO) { DocSpans.sheetToPdf(b!!, x, Work(vm.files.work)); Validator.check(x, "pdf") }; vm.files.scan(listOf(x)); vm.haptics.done(); vm.open(x) } }; ShareRows(vm, file) { sheet = null }; MenuRow("Details", Ic.info) { sheet = "info" }; Spacer(Modifier.height(14.dp)) }
    }
}
/** The run of rows around [row] that hold numbers, with their heading row: what a chart should use when nothing is selected. */
private fun block(b: Sheets, i: Int, row: Int): IntArray { val cols = b.cols(i); val rows = b.rows(i); fun nums(r: Int) = (0 until cols).count { b.isNumber(i, r, it) }
    val seed = (listOf(row) + (0 until minOf(rows, 400)).sortedBy { Math.abs(it - row) }).firstOrNull { it < rows && nums(it) > 0 } ?: return intArrayOf(row, 0, row, maxOf(cols - 1, 0)); var t = seed; var e = seed; while (t > 0 && nums(t - 1) > 0) t--; while (e < rows - 1 && nums(e + 1) > 0) e++
    // Names come from the last text column before the numbers people care about; an id column in front is skipped.
    val text = (0 until cols).filter { c -> (t..e).all { !b.isNumber(i, it, c) } && (t..e).any { b.display(i, it, c).isNotBlank() } }; val first = text.firstOrNull { c -> (c + 1 until cols).any { b.isNumber(i, t, it) } } ?: 0; val last = (first until cols).lastOrNull { b.isNumber(i, t, it) } ?: first
    if (t > 0 && (first..last).count { b.display(i, t - 1, it).isNotBlank() } > 1) t--; return intArrayOf(t, first, e, last) }
private fun summary(b: Sheets, i: Int, r0: Int, c0: Int, r1: Int, c1: Int): String {
    val n = (r1 - r0 + 1L) * (c1 - c0 + 1); if (n == 1L || n > 20000) return "${b.rows(i)} rows, ${b.cols(i)} columns"
    val vs = (r0..r1).flatMap { r -> (c0..c1).filter { b.isNumber(i, r, it) }.mapNotNull { c -> b.display(i, r, c).replace(Regex("[^0-9.\\-]"), "").toDoubleOrNull() } }; val d = java.text.DecimalFormat("#,##0.##")
    return if (vs.isEmpty()) "$n cells" else "Sum ${d.format(vs.sum())}, average ${d.format(vs.average())}"
}

/** The grid draws only the cells in view, so large sheets scroll as smoothly as small ones. */
@Composable private fun Grid(b: Sheets, i: Int, v: Int, a: Pair<Int, Int>, z: Pair<Int, Int>, zoom: Float, hits: List<Pair<Int, Int>>, onZoom: (Float) -> Unit, modifier: Modifier, vm: AppVm, onPick: (Pair<Int, Int>, Pair<Int, Int>) -> Unit) {
    val d = LocalDensity.current.density * zoom; val scope = rememberCoroutineScope(); val x = remember(i) { Animatable(0f) }; val y = remember(i) { Animatable(0f) }
    val rows = remember(i, v) { maxOf(b.rows(i) + 60, 100) }; val cols = remember(i, v) { maxOf(b.cols(i) + 10, 26) }; val xs = remember(i, v, cols) { FloatArray(cols + 1).also { for (c in 0 until cols) it[c + 1] = it[c] + b.widthPx(i, c) } }; val rh = 30f; val hw = 44f; val hh = 28f
    val (fr, fc) = remember(i, v) { b.frozen(i) }; val pick by rememberUpdatedState(onPick); val zm by rememberUpdatedState(zoom); val oz by rememberUpdatedState(onZoom); val memo = remember(i, v) { HashMap<Long, Pair<String, CellLook>>() }; val mg = remember(i, v) { b.merged(i) }
    BoxWithConstraints(modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)).background(Color.White)) {
        val vwAll = constraints.maxWidth.toFloat(); val vhAll = constraints.maxHeight.toFloat(); val mx = (xs[cols] * d + hw * d - vwAll).coerceAtLeast(0f); val my = (rows * rh * d + hh * d - vhAll).coerceAtLeast(0f)
        LaunchedEffect(mx, my) { x.updateBounds(0f, mx); y.updateBounds(0f, my) }
        LaunchedEffect(a) {
            val c = a.second.coerceAtMost(cols - 1); val cx = xs[c] * d; val cw = (xs[c + 1] - xs[c]) * d; val cy = a.first * rh * d; val vw = vwAll - hw * d; val vh = vhAll - hh * d
            if (cx < x.value) x.animateTo(cx.coerceIn(0f, mx)) else if (cx + cw > x.value + vw) x.animateTo((cx + cw - vw).coerceIn(0f, mx))
            if (cy < y.value) y.animateTo(cy.coerceIn(0f, my)) else if (cy + rh * d > y.value + vh) y.animateTo((cy + rh * d - vh).coerceIn(0f, my))
        }
        fun at(q: Offset): Pair<Int, Int> {
            val fx = xs[fc.coerceAtMost(cols)] * d + hw * d; val fy = fr * rh * d + hh * d; val px = (if (q.x < fx) q.x - hw * d else q.x - hw * d + x.value) / d; val py = (if (q.y < fy) q.y - hh * d else q.y - hh * d + y.value) / d
            var c = java.util.Arrays.binarySearch(xs, px.coerceAtLeast(0f)); if (c < 0) c = -c - 2; return (py / rh).toInt().coerceIn(0, rows - 1) to c.coerceIn(0, cols - 1)
        }
        val atN by rememberUpdatedState(::at)
        Canvas(Modifier.fillMaxSize().semantics { contentDescription = "Spreadsheet. Cell ${ref(a.first, a.second)}: ${b.display(i, a.first, a.second)}" }
            .pointerInput(i) { detectTapGestures { q -> val c = atN(q); val k = density * zm; vm.haptics.tick(Haptics.Group.EDIT)
                if (q.y < hh * k) pick(0 to c.second, maxOf(b.rows(i) - 1, 0) to c.second) else if (q.x < hw * k) pick(c.first to 0, c.first to maxOf(b.cols(i) - 1, 0)) else { val m = b.merged(i).firstOrNull { it.isInRange(c.first, c.second) }; val s = if (m != null) m.firstRow to m.firstColumn else c; pick(s, s) } } }
            .pointerInput(i) { var s = 0 to 0; detectDragGesturesAfterLongPress({ s = atN(it); vm.haptics.multi(); pick(s, s) }) { c, _ -> c.consume(); pick(s, atN(c.position)) } }
            .pointerInput(i) { awaitEachGesture { awaitFirstDown(false); val vt = VelocityTracker(); var moved = false; var slop = Offset.Zero
                do { val e = awaitPointerEvent(); if (!moved && e.changes.any { it.isConsumed }) return@awaitEachGesture; val pan = e.calculatePan(); val zz = e.calculateZoom(); if (e.changes.count { it.pressed } > 1 && zz != 1f) { oz((zm * zz).coerceIn(.5f, 2.5f)); moved = true }; slop += pan
                    if (moved || slop.getDistance() > viewConfiguration.touchSlop) { moved = true; scope.launch { x.snapTo(x.value - pan.x) }; scope.launch { y.snapTo(y.value - pan.y) }; e.changes.forEach { vt.addPosition(it.uptimeMillis, it.position); it.consume() } } } while (e.changes.any { it.pressed })
                if (moved) { val vv = vt.calculateVelocity(); val dec = exponentialDecay<Float>(1.4f); scope.launch { x.animateDecay(-vv.x, dec) }; scope.launch { y.animateDecay(-vv.y, dec) } } } }) {
            val n = drawContext.canvas.nativeCanvas; val tp = TextPaint(1); val line = android.graphics.Paint().apply { color = 0xFFDDE2E7.toInt(); strokeWidth = 1f }; val ox = x.value; val oy = y.value; val left = hw * d; val top = hh * d; val fx = xs[fc.coerceAtMost(cols)] * d; val fy = fr * rh * d
            fun pane(cA: Int, cB: Int, rA: Int, rB: Int, sx: Float, sy: Float, clip: Rect) {
                n.save(); n.clipRect(clip.left, clip.top, clip.right, clip.bottom)
                for (r in rA..rB) for (c in cA..cB) {
                    val m = mg.firstOrNull { it.isInRange(r, c) }; if (m != null && (m.firstRow != r || m.firstColumn != c) && !(r == maxOf(rA, m.firstRow) && c == maxOf(cA, m.firstColumn))) continue
                    val rr = m?.firstRow ?: r; val cc = m?.firstColumn ?: c; val bx = left + xs[cc] * d - sx; val by = top + rr * rh * d - sy; val w = (xs[((m?.lastColumn ?: c) + 1).coerceAtMost(cols)] - xs[cc]) * d; val h = rh * d * ((m?.lastRow ?: r) - rr + 1); if (w <= 0f) continue
                    val (t, lk) = memo.getOrPut(rr.toLong() shl 20 or cc.toLong()) { b.display(i, rr, cc) to b.look(i, rr, cc).let { l -> b.ruleFill(i, rr, cc)?.let { l.copy(fill = it) } ?: l } }
                    if (lk.fill != null) drawRect(Color(lk.fill!!), Offset(bx, by), Size(w, h)) else if (m != null) drawRect(Color.White, Offset(bx, by), Size(w, h))
                    n.drawLine(bx, by + h, bx + w, by + h, line); n.drawLine(bx + w, by, bx + w, by + h, line); if (lk.border) drawRect(Color(0xFF6B7480), Offset(bx, by), Size(w, h), style = Stroke(1.2f))
                    if (t.isNotEmpty()) { tp.textSize = lk.size * 1.24f * d; tp.color = lk.color ?: 0xFF16181C.toInt(); tp.typeface = Typeface.create(Typeface.DEFAULT, (if (lk.bold) 1 else 0) or (if (lk.italic) 2 else 0)); val right = lk.align == TAlign.END || lk.align == TAlign.START && b.isNumber(i, rr, cc); val s = TextUtils.ellipsize(t.replace('\n', ' '), tp, w - 10 * d, TextUtils.TruncateAt.END).toString(); val tw = tp.measureText(s); n.drawText(s, if (lk.align == TAlign.CENTER) bx + (w - tw) / 2 else if (right) bx + w - tw - 5 * d else bx + 5 * d, by + h / 2 + tp.textSize * .36f, tp) }
                }
                hits.forEach { (r, c) -> if (r in rA..rB && c in cA..cB) drawRect(Color(0x66FFE14D), Offset(left + xs[c] * d - sx, top + r * rh * d - sy), Size((xs[c + 1] - xs[c]) * d, rh * d)) }
                val s0 = minOf(a.first, z.first); val k0 = minOf(a.second, z.second).coerceAtMost(cols - 1); val m = mg.firstOrNull { a == z && it.isInRange(a.first, a.second) }; val re = m?.lastRow ?: maxOf(a.first, z.first); val ce = (m?.lastColumn ?: maxOf(a.second, z.second)).coerceAtMost(cols - 1)
                val rc = Rect(left + xs[k0] * d - sx, top + s0 * rh * d - sy, left + xs[ce + 1] * d - sx, top + (re + 1) * rh * d - sy); if (a != z) drawRect(Color(0x221F62D6), rc.topLeft, rc.size); drawRect(Color(0xFF10794A), rc.topLeft, rc.size, style = Stroke(2.2f * density)); n.restore()
            }
            fun first(s: Float): Int { var c = java.util.Arrays.binarySearch(xs, s / d); if (c < 0) c = -c - 2; return c.coerceIn(0, cols - 1) }
            val cA = first(ox + fx).coerceAtLeast(fc); val cB = first(ox + size.width - left); val rA = ((oy + fy) / (rh * d)).toInt().coerceIn(fr, rows - 1); val rB = ((oy + size.height - top) / (rh * d)).toInt().coerceAtMost(rows - 1)
            pane(cA, cB, rA, rB, ox, oy, Rect(left + fx, top + fy, size.width, size.height)); if (fr > 0) pane(cA, cB, 0, fr - 1, ox, 0f, Rect(left + fx, top, size.width, top + fy)); if (fc > 0) pane(0, fc - 1, rA, rB, 0f, oy, Rect(left, top + fy, left + fx, size.height)); if (fr > 0 && fc > 0) pane(0, fc - 1, 0, fr - 1, 0f, 0f, Rect(left, top, left + fx, top + fy))
            if (fr > 0) drawLine(Color(0xFF7C8793), Offset(left, top + fy), Offset(size.width, top + fy), 2f); if (fc > 0) drawLine(Color(0xFF7C8793), Offset(left + fx, top), Offset(left + fx, size.height), 2f)
            drawRect(Color(0xFFF1F4F6), Offset.Zero, Size(size.width, top)); drawRect(Color(0xFFF1F4F6), Offset.Zero, Size(left, size.height)); tp.textSize = 12 * d; tp.typeface = Typeface.DEFAULT; tp.textAlign = android.graphics.Paint.Align.CENTER; tp.color = 0xFF4A5560.toInt(); val sel = android.graphics.Paint().apply { color = 0xFFCDE9DA.toInt() }
            fun colH(c: Int, s: Float) { val l = left + xs[c] * d - s; val w = (xs[c + 1] - xs[c]) * d; if (w <= 0) return; if (c in minOf(a.second, z.second)..maxOf(a.second, z.second)) n.drawRect(l, 0f, l + w, top, sel); n.drawText(Sheets.colName(c), l + w / 2, top * .68f, tp); n.drawLine(l + w, 0f, l + w, top, line) }
            fun rowH(r: Int, s: Float) { val t = top + r * rh * d - s; if (r in minOf(a.first, z.first)..maxOf(a.first, z.first)) n.drawRect(0f, t, left, t + rh * d, sel); n.drawText("${r + 1}", left / 2, t + rh * d * .64f, tp); n.drawLine(0f, t + rh * d, left, t + rh * d, line) }
            n.save(); n.clipRect(left + fx, 0f, size.width, top); for (c in cA..cB) colH(c, ox); n.restore(); for (c in 0 until fc) colH(c, 0f); n.save(); n.clipRect(0f, top + fy, left, size.height); for (r in rA..rB) rowH(r, oy); n.restore(); for (r in 0 until fr) rowH(r, 0f); drawRect(Color(0xFFE4E9ED), Offset.Zero, Size(left, top))
        }
    }
}

private class Series(val name: String, val values: List<Float>)
/** A chart drawn from the selected cells, saved as a picture. */
@Composable private fun ChartSheet(b: Sheets, i: Int, r0: Int, c0: Int, r1: Int, c1: Int, vm: AppVm, onClose: () -> Unit) {
    var kind by remember { mutableStateOf("bar") }; val o = omni; val head = r1 > r0 && (c0..c1).none { b.isNumber(i, r0, it) }; val names = c1 > c0 && !b.isNumber(i, r1, c0); val rows = (r0 + (if (head) 1 else 0)..minOf(r1, r0 + 60)).toList(); val lab = rows.map { if (names) b.display(i, it, c0) else "${it + 1}" }
    val ser = ((if (names) c0 + 1 else c0)..c1).take(4).map { c -> Series(if (head) b.display(i, r0, c) else Sheets.colName(c), rows.map { r -> if (b.isNumber(i, r, c)) runCatching { b.sheet(i).getRow(r).getCell(c).numericCellValue.toFloat() }.getOrElse { b.display(i, r, c).replace(",", "").toFloatOrNull() ?: 0f } else 0f }) }
    val ok = rows.isNotEmpty() && ser.any { s -> s.values.any { it != 0f } }
    Sheet("Chart", onClose) { Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 18.dp), Arrangement.spacedBy(12.dp)) { Segments(listOf("bar" to "Bars", "line" to "Line", "pie" to "Pie"), kind) { kind = it }
        if (!ok) Txt("Select cells with numbers first. Include names in the first column and titles in the first row if you have them.", color = o.p.ink2) else {
            val bm = remember(kind) { chart(kind, lab, ser, 1000, 620) }; Image(bm.asImageBitmap(), "$kind chart of ${ser.joinToString { it.name }}", Modifier.fillMaxWidth().aspectRatio(1000f / 620).clip(RoundedCornerShape(18.dp)))
            Primary("Save as PNG", Modifier.fillMaxWidth(), Ic.chart) { onClose(); vm.attempt { val f = Names.free(vm.files.outDir, "Chart ${b.names[i]}", "png"); withContext(Dispatchers.IO) { f.outputStream().use { chart(kind, lab, ser, 2000, 1240).compress(Bitmap.CompressFormat.PNG, 100, it) } }; vm.files.scan(listOf(f)); vm.haptics.done(); vm.toast = "Saved as ${f.name}." } }
            Txt("The chart is saved as a picture. It isn't added to the workbook.", Type.detail, o.p.ink2) } } }
}
private fun chart(kind: String, lab: List<String>, ser: List<Series>, w: Int, h: Int): Bitmap {
    val bm = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val c = android.graphics.Canvas(bm); c.drawColor(-1); val k = w / 800f; val t = TextPaint(1).apply { textSize = 20 * k; color = 0xFF4A5560.toInt() }; val p = android.graphics.Paint(1); val cl = intArrayOf(0xFF1F62D6.toInt(), 0xFFE07B1F.toInt(), 0xFF0C7480.toInt(), 0xFF8A35C4.toInt()); val left = 90 * k; val top = 60 * k; val right = w - 24 * k; val bottom = h - 60 * k
    if (kind == "pie") {
        val v = ser[0].values.map { maxOf(it, 0f) }; val s = v.sum().coerceAtLeast(1e-6f); var a = -90f; val r = (h - 80 * k) / 2; val x0 = 40 * k; val y0 = 40 * k
        v.forEachIndexed { q, x -> p.color = android.graphics.Color.HSVToColor(floatArrayOf((214 + q * 47f) % 360, .62f, if (q % 2 == 0) .82f else .6f)); val sw = x / s * 360; c.drawArc(x0, y0, x0 + r * 2, y0 + r * 2, a, sw, true, p); p.color = -1; p.style = android.graphics.Paint.Style.STROKE; p.strokeWidth = 2 * k; c.drawArc(x0, y0, x0 + r * 2, y0 + r * 2, a, sw, true, p); p.style = android.graphics.Paint.Style.FILL; a += sw }
        v.take(12).forEachIndexed { q, x -> p.color = android.graphics.Color.HSVToColor(floatArrayOf((214 + q * 47f) % 360, .62f, if (q % 2 == 0) .82f else .6f)); val lx = x0 + r * 2 + 36 * k; c.drawRect(lx, y0 + q * 32 * k, lx + 18 * k, y0 + q * 32 * k + 18 * k, p); c.drawText("${lab[q].take(18)}  ${Math.round(x / s * 100)}%", lx + 28 * k, y0 + q * 32 * k + 16 * k, t) }
        return bm
    }
    val hi = ser.maxOf { it.values.max() }.coerceAtLeast(0f); val lo = ser.minOf { it.values.min() }.coerceAtMost(0f); val span = (hi - lo).coerceAtLeast(1e-6f); val mag = Math.pow(10.0, Math.floor(Math.log10(span.toDouble()))); val step = listOf(.5, 1.0, 2.0, 2.5, 5.0, 10.0).map { it * mag }.first { span / it <= 6 }.toFloat(); val mx = Math.ceil((hi / step).toDouble()).toFloat() * step; val mn = Math.floor((lo / step).toDouble()).toFloat() * step
    fun y(v: Float) = bottom - (v - mn) / (mx - mn) * (bottom - top)
    t.textAlign = android.graphics.Paint.Align.RIGHT; var g = mn; val ln = android.graphics.Paint().apply { color = 0xFFE1E6EB.toInt(); strokeWidth = 1.5f * k }; while (g <= mx + step / 2) { c.drawLine(left, y(g), right, y(g), ln); c.drawText(java.text.DecimalFormat("#,##0.##").format(g), left - 10 * k, y(g) + 7 * k, t); g += step }
    val n = lab.size; val sw = (right - left) / n; val every = if (n <= 12) 1 else n / 10 + 1; t.textAlign = android.graphics.Paint.Align.CENTER; lab.forEachIndexed { q, s -> if (q % every == 0) c.drawText(TextUtils.ellipsize(s, t, sw * every - 4 * k, TextUtils.TruncateAt.END).toString(), left + sw * (q + .5f), bottom + 28 * k, t) }
    ser.forEachIndexed { j, s -> p.color = cl[j]; p.style = android.graphics.Paint.Style.FILL
        if (kind == "bar") { val bw = sw * .72f / ser.size; s.values.forEachIndexed { q, x -> val lx = left + sw * q + sw * .14f + bw * j; c.drawRoundRect(lx, minOf(y(x), y(0f)), lx + bw - 2 * k, maxOf(y(x), y(0f)), 4 * k, 4 * k, p) } }
        else { p.style = android.graphics.Paint.Style.STROKE; p.strokeWidth = 4 * k; p.strokeJoin = android.graphics.Paint.Join.ROUND; val pt = android.graphics.Path(); s.values.forEachIndexed { q, x -> val px = left + sw * (q + .5f); if (q == 0) pt.moveTo(px, y(x)) else pt.lineTo(px, y(x)) }; c.drawPath(pt, p); p.style = android.graphics.Paint.Style.FILL; if (n < 30) s.values.forEachIndexed { q, x -> c.drawCircle(left + sw * (q + .5f), y(x), 5 * k, p) } }
        t.textAlign = android.graphics.Paint.Align.LEFT; c.drawRect(left + j * 170 * k, 20 * k, left + j * 170 * k + 16 * k, 36 * k, p); c.drawText(s.name.take(14), left + j * 170 * k + 24 * k, 35 * k, t) }
    return bm
}
