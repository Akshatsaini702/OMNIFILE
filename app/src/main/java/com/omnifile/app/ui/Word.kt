package com.omnifile.app.ui

import android.graphics.Bitmap
import android.graphics.Typeface
import android.text.*
import android.text.style.*
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.omnifile.app.*
import com.omnifile.app.design.*
import com.omnifile.engine.*
import com.omnifile.engine.Cell
import kotlinx.coroutines.*
import java.io.File

/** Shared "save, copy or discard" sheet. */
@Composable fun LeaveSheet(can: Boolean, name: String, onClose: () -> Unit, save: (Boolean) -> Unit, discard: () -> Unit) = Sheet("Save your changes?", onClose) { if (can) MenuRow("Save", Ic.check, "Replaces $name") { save(true) }; MenuRow("Save a copy", Ic.copy) { save(false) }; MenuRow("Discard changes", Ic.trash, color = omni.p.danger, onClick = discard); Spacer(Modifier.height(14.dp)) }
@Composable fun SaveSheet(can: Boolean, name: String, onClose: () -> Unit, extra: @Composable () -> Unit = {}, save: (Boolean) -> Unit) = Sheet("Save", onClose) { if (can) MenuRow("Save", Ic.check, "Replaces $name") { onClose(); save(true) }; MenuRow("Save a copy", Ic.copy, "Keeps the original as it is") { onClose(); save(false) }; extra(); Spacer(Modifier.height(14.dp)) }

private class Seg(val id: Int, val paras: List<ParaBlock>, val table: TableBlock?)
/** Android's own editor, so selection, the keyboard, autocorrect and every script behave as people expect. */
private class RichEdit(c: android.content.Context) : EditText(c) { var onSel: (() -> Unit)? = null; var touched = false; var onHistory: (() -> Unit)? = null
    private class Moment(val text: CharSequence, val a: Int, val b: Int)
    private val back = ArrayDeque<Moment>(); private val ahead = ArrayDeque<Moment>(); private var last = 0L; private var busy = true
    val canBack get() = back.isNotEmpty(); val canAhead get() = ahead.isNotEmpty()
    private fun now() = Moment(SpannableStringBuilder(text), selectionStart.coerceAtLeast(0), selectionEnd.coerceAtLeast(0))
    /** Remembers the text as it is. Typing within a second is one step; formatting is always its own. */
    fun remember(own: Boolean) { if (busy) return; val t = System.currentTimeMillis(); if (own || t - last > 1000) { back.addLast(now()); if (back.size > 60) back.removeFirst() }; last = if (own) 0 else t; ahead.clear(); onHistory?.invoke() }
    fun ready() { busy = false }
    private fun show(m: Moment) { busy = true; setText(m.text, BufferType.SPANNABLE); setSelection(m.a.coerceAtMost(text.length), m.b.coerceAtMost(text.length)); busy = false; last = 0; touched = true; onHistory?.invoke() }
    fun stepBack() { val m = back.removeLastOrNull() ?: return; ahead.addLast(now()); show(m) }
    fun stepAhead() { val m = ahead.removeLastOrNull() ?: return; back.addLast(now()); show(m) }
    override fun onSelectionChanged(a: Int, b: Int) { super.onSelectionChanged(a, b); onSel?.invoke() } }

@Composable fun WordScreen(vm: AppVm, file: File, onBack: () -> Unit) {
    val o = omni; val ctx = LocalContext.current; val dens = LocalDensity.current; val scope = rememberCoroutineScope()
    var doc by remember { mutableStateOf<Docx?>(null) }; var err by remember { mutableStateOf<String?>(null) }; var segs by remember { mutableStateOf<List<Seg>>(emptyList()) }; var gen by remember { mutableIntStateOf(0) }; var dirty by remember { mutableStateOf(false) }; var saving by remember { mutableStateOf(false) }; var sheet by remember { mutableStateOf<String?>(null) }
    var focus by remember { mutableStateOf<RichEdit?>(null) }; var tick by remember { mutableIntStateOf(0) }; var zoom by remember { mutableFloatStateOf(1f) }; var paper by remember { mutableStateOf(true) }; val edits = remember { HashMap<Int, RichEdit>() }; var cellEdit by remember { mutableStateOf<Cell?>(null) }; var tableMenu by remember { mutableStateOf<TableBlock?>(null) }
    val undo = remember { mutableStateListOf<File>() }; val redo = remember { mutableStateListOf<File>() }; val dir = remember { File(vm.files.work, "doc_${System.nanoTime()}").apply { mkdirs() } }
    fun split(d: Docx): List<Seg> {
        val out = ArrayList<Seg>(); var run = ArrayList<ParaBlock>()
        d.blocks.forEach { b -> when (b) { is ParaBlock -> run.add(b); is TableBlock -> { if (run.isNotEmpty()) { out.add(Seg(out.size, run, null)); run = ArrayList() }; out.add(Seg(out.size, emptyList(), b)) } } }
        if (run.isNotEmpty()) out.add(Seg(out.size, run, null)); return out
    }
    LaunchedEffect(file) { withContext(Dispatchers.IO) { try { val d = Docx.open(file); val s = split(d); doc = d; segs = s } catch (e: Throwable) { err = e.message ?: "This document can't be opened." } } }
    val wpx = with(dens) { ctx.resources.displayMetrics.widthPixels - (o.pad * 2 + 24.dp).toPx() }.toInt()
    fun unit() = ctx.resources.displayMetrics.density * 1.12f * zoom
    /** Moves what's typed on screen into the document tree. */
    fun pull() { val d = doc ?: return; segs.forEach { s -> val e = edits[s.id] ?: return@forEach; if (s.table == null && e.touched) { d.replace(s.paras, DocSpans.read(e.text, unit())); e.touched = false } } }
    fun reload() { edits.clear(); focus = null; segs = split(doc!!); gen++ }
    fun snapshot(): File = File(dir, "u_${System.nanoTime()}.docx").also { doc!!.save(it) }
    /** Structural edits: keep what was typed, remember the state for undo, change, redraw. */
    fun act(b: (Docx) -> Unit) { vm.attempt { pull(); undo.add(snapshot()); redo.clear(); b(doc!!); dirty = true; reload(); vm.haptics.select() } }
    fun step(from: MutableList<File>, to: MutableList<File>) { val f = from.removeLastOrNull() ?: return; vm.attempt { pull(); to.add(snapshot()); doc = Docx.open(f); dirty = true; reload() } }
    fun save(over: Boolean, then: () -> Unit = {}) { focus?.clearFocus(); pull(); scope.launch { saving = true
        try { val t = vm.files.saveAs(file, if (over) file.name else Names.base(file.name) + " edited." + file.extension.ifBlank { "docx" }, over) { doc!!.save(it) }; dirty = false; reload(); vm.haptics.done(); vm.toast = "Saved as ${t.name}."; then() }
        catch (e: Throwable) { if (e is CancellationException) throw e; vm.haptics.failed(); vm.toast = e.message } finally { saving = false } } }
    fun leave() { dir.deleteRecursively(); onBack() }
    BackHandler { if (dirty) sheet = "leave" else leave() }
    /** Where an inserted table or picture should go: after the paragraph with the cursor. */
    fun anchor(): org.w3c.dom.Element? {
        val e = focus; val s = segs.firstOrNull { edits[it.id] === e && e != null } ?: segs.lastOrNull(); val at = e?.selectionStart?.coerceAtLeast(0) ?: 0
        return s?.table?.node ?: e?.text?.getSpans(at, at, ParaMark::class.java)?.lastOrNull()?.source ?: s?.paras?.lastOrNull()?.node
    }
    val addImg = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> u?.let { vm.attempt("Adding") { val f = vm.files.import(it); val b = withContext(Dispatchers.IO) { Images.decode(f, Detector.detect(f).format.id, 1800) }; val bytes = java.io.ByteArrayOutputStream().also { x -> Images.flatten(b).compress(Bitmap.CompressFormat.JPEG, 88, x) }.toByteArray(); val w = minOf(440f, b.width * .75f); val a = anchor(); act { d -> d.insertImage(a, bytes, "jpg", w, w * b.height / b.width) } } } }
    val ink = if (paper) Color(0xFF16181C) else o.p.ink; val soft = if (paper) Color(0xFF5B646F) else o.p.ink2
    Table(under = { if (err != null) Broken(err!!, Modifier.align(Alignment.Center)) else if (doc == null) Loading() else Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(top = topPad() + 4.dp, bottom = 220.dp).padding(horizontal = o.pad - 8.dp)) { key(gen, zoom, paper) {
        Column(Modifier.fillMaxWidth().then(if (paper) Modifier.shadow(14.dp, RoundedCornerShape(6.dp)).background(Color.White, RoundedCornerShape(6.dp)) else Modifier).heightIn(min = 420.dp).padding(horizontal = 20.dp, vertical = 26.dp)) {
            val hd = remember { doc!!.headerFooter("header") }; if (hd.isNotBlank()) Txt(hd, Type.detail, soft, Modifier.padding(bottom = 14.dp))
            segs.forEach { s -> if (s.table != null) TableView(s.table, ink, { cellEdit = it }) { vm.haptics.multi(); tableMenu = s.table } else AndroidView({ c -> RichEdit(c).apply {
                background = null; setPadding(0, 0, 0, 0); gravity = android.view.Gravity.TOP; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_AUTO_CORRECT; imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI
                setTextColor(ink.toArgb()); setHintTextColor(soft.toArgb()); setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 11f * unit()); highlightColor = 0x553E7BFA; includeFontPadding = false; contentDescription = "Document text"
                val cache = HashMap<String, Bitmap?>(); setText(DocSpans.build(s.paras, unit(), wpx, (if (paper || !o.p.dark) 0xFF1F62D6 else 0xFF8DB6FF).toInt()) { i, w -> cache.getOrPut(i.part) { doc!!.pkg.raw(i.part)?.let { Images.decodeBytes(it, w) } } }, android.widget.TextView.BufferType.SPANNABLE)
                if (text.isEmpty() && segs.size == 1) hint = "Start writing"; edits[s.id] = this; onSel = { tick++ }; onHistory = { tick++ }; setOnFocusChangeListener { v, f -> if (f) { focus = v as RichEdit; tick++ } }
                addTextChangedListener(object : TextWatcher {
                    override fun beforeTextChanged(t: CharSequence?, a: Int, b: Int, c: Int) { remember(false) }
                    override fun onTextChanged(t: CharSequence?, a: Int, b: Int, c: Int) {}
                    override fun afterTextChanged(e: Editable?) { touched = true; if (!dirty) dirty = true }
                }); ready()
            } }, Modifier.fillMaxWidth()) }
            val ft = remember { doc!!.headerFooter("footer") }; if (ft.isNotBlank()) Txt(ft, Type.detail, soft, Modifier.padding(top = 18.dp))
        } } } },
    over = {
        EditorBar(Names.base(file.name), if (dirty) "Not saved yet" else "Word document", onBack = { if (dirty) sheet = "leave" else leave() }, undo = { val f = focus; if (f?.canBack == true) f.stepBack() else step(undo, redo) }, redo = { val f = focus; if (f?.canAhead == true) f.stepAhead() else step(redo, undo) }, canUndo = undo.isNotEmpty() || remember(tick, focus) { focus?.canBack == true }, canRedo = redo.isNotEmpty() || remember(tick, focus) { focus?.canAhead == true }, save = if (dirty) "Save" else null, saving = saving, onSave = { sheet = "save" }, more = { sheet = "more" })
        focus?.let { f -> FormatBar(f, unit(), tick, vm, Modifier.align(Alignment.BottomCenter).imePadding(), { f.touched = true; dirty = true; tick++ }, onLink = { sheet = "link" }, onTable = { sheet = "table" }, onImage = { addImg.launch(arrayOf("image/*")) }) }
    })
    cellEdit?.let { c -> Prompt("Cell", c.text, "Text", "Done", onNo = { cellEdit = null }) { v -> cellEdit = null; act { it.setCell(c, v) } } }
    tableMenu?.let { t -> Sheet("Table", { tableMenu = null }) { MenuRow("Add a row", Ic.plus) { tableMenu = null; act { it.addRow(t) } }; MenuRow("Remove the last row", Ic.close) { tableMenu = null; act { it.removeRow(t, t.rows.lastIndex) } }; MenuRow("Delete the table", Ic.trash, color = o.p.danger) { tableMenu = null; act { t.node.detach() } }; Spacer(Modifier.height(14.dp)) } }
    when (sheet) {
        "leave" -> LeaveSheet(vm.files.canOverwrite(file), file.name, { sheet = null }, { ov -> sheet = null; save(ov, ::leave) }, { sheet = null; leave() })
        "save" -> SaveSheet(vm.files.canOverwrite(file), file.name, { sheet = null }) { save(it) }
        "link" -> Prompt("Link", focus?.let { e -> e.text.getSpans(e.selectionStart, e.selectionEnd, LinkSpan::class.java).firstOrNull()?.url } ?: "https://", "https://", "Apply", note = "Select the words first, then add the link.", onNo = { sheet = null }) { u -> sheet = null; focus?.let { e -> val a = minOf(e.selectionStart, e.selectionEnd); val b = maxOf(e.selectionStart, e.selectionEnd); if (a == b) vm.toast = "Select some text first." else { e.text.getSpans(a, b, LinkSpan::class.java).forEach { e.text.removeSpan(it) }; e.text.setSpan(LinkSpan(u, 0xFF1F62D6.toInt()), a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE); e.touched = true; dirty = true } } }
        "table" -> { var r by remember { mutableFloatStateOf(3f) }; var c by remember { mutableFloatStateOf(3f) }; Sheet("New table", { sheet = null }) { SlideRow("Rows", r, 1f..20f, { "${it.toInt()}" }, 19) { r = it }; SlideRow("Columns", c, 1f..8f, { "${it.toInt()}" }, 7) { c = it }; Primary("Insert", Modifier.padding(18.dp).fillMaxWidth()) { sheet = null; val a = anchor(); act { it.insertTable(a, Math.round(r), Math.round(c)) } } } }
        "find" -> { var a by remember { mutableStateOf("") }; var b by remember { mutableStateOf("") }; Sheet("Find and replace", { sheet = null }) { Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 18.dp), Arrangement.spacedBy(12.dp)) { Field(a, { a = it }, "Find", icon = Ic.search, focus = true); Field(b, { b = it }, "Replace with"); val n = remember(a) { if (a.isBlank()) 0 else Regex(Regex.escape(a), RegexOption.IGNORE_CASE).findAll(segs.joinToString("\n") { s -> s.table?.rows?.joinToString("\n") { r -> r.joinToString("\t") { it.text } } ?: edits[s.id]?.text?.toString() ?: "" }).count() }; Txt(if (a.isBlank()) "" else "$n found", color = o.p.ink2); Primary("Replace all", Modifier.fillMaxWidth(), enabled = n > 0) { sheet = null; act { vm.toast = "${it.replaceAll(a, b, true)} replaced." } } } } }
        "page" -> { val pg = remember { doc!!.page }; var land by remember { mutableStateOf(pg.width > pg.height) }; var m by remember { mutableFloatStateOf(pg.left / 72 * 25.4f) }; var h by remember { mutableStateOf(doc!!.headerFooter("header")) }; var ft by remember { mutableStateOf(doc!!.headerFooter("footer")) }
            Sheet("Page setup", { sheet = null }) { Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 18.dp), Arrangement.spacedBy(12.dp)) { Segments(listOf(false to "Portrait", true to "Landscape"), land) { land = it }; Column(Modifier.fillMaxWidth().panel(22.dp)) { SlideRow("Margins", m, 5f..50f, { "${it.toInt()} mm" }) { m = it } }; Field(h, { h = it }, "Header"); Field(ft, { ft = it }, "Footer")
                Primary("Apply", Modifier.fillMaxWidth()) { sheet = null; act { d -> val x = maxOf(pg.width, pg.height); val y = minOf(pg.width, pg.height); val k = m / 25.4f * 72; d.setPage(PageSetup(if (land) x else y, if (land) y else x, k, k, k, k)); if (h != d.headerFooter("header")) d.setHeaderFooter("header", h); if (ft != d.headerFooter("footer")) d.setHeaderFooter("footer", ft) } } } } }
        "comments" -> Sheet("Comments", { sheet = null }) { LazyColumn(Modifier.heightIn(max = 480.dp), contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { items(doc!!.comments) { (w, t) -> Column { Txt(w, Type.name); Txt(t) } } } }
        "info" -> InfoSheet(file, file.name, vm) { sheet = null }
        "more" -> Sheet(null, { sheet = null }) { LazyColumn(Modifier.heightIn(max = 560.dp)) { item {
            MenuRow("Find and replace", Ic.search) { sheet = "find" }; MenuRow("Page setup, header and footer", Ic.pages) { sheet = "page" }; if (doc?.comments?.isNotEmpty() == true) MenuRow("Comments", Ic.note, "${doc!!.comments.size}") { sheet = "comments" }
            SwitchRow("White paper", "Off uses the theme's background", paper) { v -> pull(); segs = split(doc!!); edits.clear(); focus = null; paper = v }; SlideRow("Text zoom", zoom, .7f..2f) { v -> if (Math.abs(v - zoom) > .04f) { pull(); segs = split(doc!!); edits.clear(); focus = null; zoom = v } }
            MenuRow("Save as PDF", Ic.pdf) { sheet = null; vm.attempt("Making the PDF") { pull(); val x = Names.free(vm.files.outDir, Names.base(file.name), "pdf"); withContext(Dispatchers.IO) { DocSpans.toPdf(doc!!, x, Work(vm.files.work)); Validator.check(x, "pdf") }; vm.files.scan(listOf(x)); vm.haptics.done(); vm.open(x) } }
            MenuRow("Print", Ic.print) { sheet = null; vm.attempt { pull(); val x = File(dir, "print.pdf"); withContext(Dispatchers.IO) { DocSpans.toPdf(doc!!, x, Work(vm.files.work)) }; (ctx.getSystemService(android.content.Context.PRINT_SERVICE) as android.print.PrintManager).print(file.name, FilePrint(x, file.name), null) } }
            ShareRows(vm, file) { sheet = null }; MenuRow("Details", Ic.info) { sheet = "info" }; Spacer(Modifier.height(14.dp)) } } }
    }
}

@Composable private fun TableView(t: TableBlock, ink: Color, onCell: (Cell) -> Unit, onLong: () -> Unit) { val sum = t.widths.sum().takeIf { it > 0 } ?: 1f; val line = Color(0xFF9AA3AE)
    Column(Modifier.padding(vertical = 10.dp).fillMaxWidth().border(.7.dp, line)) { t.rows.forEach { r -> var k = 0; Row(Modifier.height(IntrinsicSize.Min)) { r.forEach { c ->
        val w = (0 until c.span).sumOf { (t.widths.getOrNull(k + it) ?: (sum / r.size)).toDouble() }.toFloat(); k += c.span; val fill = c.fill?.let { Color(it) }; val bold = c.paras.firstOrNull()?.para?.runs?.firstOrNull()?.style?.bold == true
        Box(Modifier.weight(w.coerceAtLeast(1f)).fillMaxHeight().border(.35.dp, line).background(fill ?: Color.Transparent).press(onLong = onLong) { onCell(c) }.padding(7.dp)) { Txt(c.text.replace('\u2028', '\n'), Type.detail.copy(fontSize = 13.5.sp, fontWeight = FontWeight(if (bold) 650 else 400)), if (fill != null) (if (fill.luminance() < .35f) Color.White else Color(0xFF16181C)) else ink) }
    } } } } }

/** Formatting for the current selection. Edits spans in place, so nothing else in the text moves. */
@Composable private fun FormatBar(e: RichEdit, unit: Float, tick: Int, vm: AppVm, modifier: Modifier, changed: () -> Unit, onLink: () -> Unit, onTable: () -> Unit, onImage: () -> Unit) {
    val o = omni; var group by remember { mutableStateOf("text") }; val t = e.text; val now = remember(tick) { minOf(e.selectionStart, e.selectionEnd).coerceAtLeast(0) to maxOf(e.selectionStart, e.selectionEnd).coerceAtLeast(0) }; val a = now.first; val b = now.second
    fun <T : Any> at(c: Class<T>) = t.getSpans(a, b, c).filter { t.getSpanStart(it) <= a && t.getSpanEnd(it) >= b }
    fun word(): Pair<Int, Int> { if (a != b) return a to b; var s = a; var z = a; while (s > 0 && !t[s - 1].isWhitespace()) s--; while (z < t.length && !t[z].isWhitespace()) z++; return s to z }
    fun again(x: Any): Any = when (x) { is StyleSpan -> StyleSpan(x.style); is UnderlineSpan -> UnderlineSpan(); is StrikethroughSpan -> StrikethroughSpan(); is AbsoluteSizeSpan -> AbsoluteSizeSpan(x.size); is ForegroundColorSpan -> ForegroundColorSpan(x.foregroundColor); is BackgroundColorSpan -> BackgroundColorSpan(x.backgroundColor); is FontSpan -> FontSpan(x.font); else -> x }
    /** Applies or lifts a span over the selection, splitting spans that reach past it. */
    fun <T : Any> set(c: Class<T>, match: (T) -> Boolean = { true }, make: (() -> Any)?) {
        val (s, z) = word(); if (s == z) return; e.remember(true)
        t.getSpans(s, z, c).filter(match).forEach { x -> val xs = t.getSpanStart(x); val xe = t.getSpanEnd(x); val fl = t.getSpanFlags(x); t.removeSpan(x); if (xs < s) t.setSpan(again(x), xs, s, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE); if (xe > z) t.setSpan(again(x), z, xe, fl) }
        make?.let { t.setSpan(it(), s, z, Spanned.SPAN_EXCLUSIVE_INCLUSIVE) }; vm.haptics.select(); changed()
    }
    fun lines(f: (Int, Int, ParaMark) -> Unit) { e.remember(true)
        var s = if (a == 0) 0 else TextUtils.lastIndexOf(t, '\n', a - 1) + 1; var n = 0
        while (s <= b && n++ < 2000) {
            val z = TextUtils.indexOf(t, '\n', s).let { if (it < 0) t.length else it + 1 }; val old = t.getSpans(s, s, ParaMark::class.java).filter { t.getSpanStart(it) <= s }.maxByOrNull { t.getSpanStart(it) }
            val m = if (old != null && t.getSpanStart(old) == s && t.getSpanEnd(old) <= z) old else ParaMark(null, old?.heading ?: 0, old?.list ?: ListKind.NONE, old?.level ?: 0, 1).also { t.setSpan(it, s, z, Spanned.SPAN_INCLUSIVE_INCLUSIVE) }
            f(s, z, m); if (z >= t.length || z == s) break; s = z
        }
        vm.haptics.select(); changed()
    }
    fun list(k: ListKind) { var n = 1; var off: Boolean? = null; lines { s, z, m -> if (off == null) off = m.list == k; t.getSpans(s, z, ListSpan::class.java).filter { t.getSpanStart(it) >= s && t.getSpanEnd(it) <= z }.forEach { t.removeSpan(it) }; m.list = if (off == true) ListKind.NONE else k; m.number = n++; if (m.list != ListKind.NONE) t.setSpan(ListSpan(m, unit), s, z, Spanned.SPAN_INCLUSIVE_INCLUSIVE) } }
    fun align(x: Layout.Alignment?) = lines { s, z, _ -> t.getSpans(s, z, AlignmentSpan::class.java).filter { t.getSpanStart(it) >= s && t.getSpanEnd(it) <= z }.forEach { t.removeSpan(it) }; x?.let { t.setSpan(AlignmentSpan.Standard(it), s, z, Spanned.SPAN_INCLUSIVE_INCLUSIVE) } }
    fun heading(h: Int) = lines { s, z, m -> m.heading = h; t.getSpans(s, z, AbsoluteSizeSpan::class.java).forEach { t.removeSpan(it) }; t.getSpans(s, z, StyleSpan::class.java).forEach { t.removeSpan(it) }; val st = if (h == 0) TextStyle(size = 11f) else Readers.HEAD(h); if (z > s) { t.setSpan(AbsoluteSizeSpan((st.size * unit).toInt()), s, z, Spanned.SPAN_EXCLUSIVE_INCLUSIVE); if (st.bold) t.setSpan(StyleSpan(Typeface.BOLD), s, z, Spanned.SPAN_EXCLUSIVE_INCLUSIVE) } }
    val bold = at(StyleSpan::class.java).any { it.style and 1 != 0 }; val ital = at(StyleSpan::class.java).any { it.style and 2 != 0 }; val under = at(UnderlineSpan::class.java).isNotEmpty(); val strike = at(StrikethroughSpan::class.java).isNotEmpty(); val size = (at(AbsoluteSizeSpan::class.java).lastOrNull()?.size ?: (11 * unit).toInt()) / unit; val mark = t.getSpans(a, a, ParaMark::class.java).lastOrNull()
    @Composable fun B(i: ImageVector, n: String, on: Boolean = false, f: () -> Unit) { Box(Modifier.size(46.dp).semantics { selected = on }.press(onClick = f).then(if (on) Modifier.background(o.p.accent, RoundedCornerShape(16.dp)) else Modifier), Alignment.Center) { Glyph(i, n, tint = if (on) o.p.onAccent else o.p.ink) } }
    Column(modifier.navigationBarsPadding().padding(horizontal = 12.dp, vertical = 10.dp).fillMaxWidth().liquidGlass(o.radius(28)).padding(7.dp)) {
        Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) { listOf("text" to "Text", "para" to "Paragraph", "color" to "Colour", "insert" to "Insert").forEach { (k, n) -> Chip(n, group == k) { group = k } } }; Spacer(Modifier.height(4.dp))
        when (group) {
            "text" -> Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                B(Ic.bold, "Bold", bold) { set(StyleSpan::class.java, { it.style and 1 != 0 }, if (bold) null else ({ StyleSpan(1) })) }; B(Ic.italic, "Italic", ital) { set(StyleSpan::class.java, { it.style and 2 != 0 }, if (ital) null else ({ StyleSpan(2) })) }; B(Ic.under, "Underline", under) { set(UnderlineSpan::class.java, make = if (under) null else ({ UnderlineSpan() })) }; B(Ic.strike, "Strikethrough", strike) { set(StrikethroughSpan::class.java, make = if (strike) null else ({ StrikethroughSpan() })) }
                B(Ic.down, "Smaller") { set(AbsoluteSizeSpan::class.java) { AbsoluteSizeSpan(((size - 1).coerceAtLeast(6f) * unit).toInt()) } }; Txt("${Math.round(size * 2) / 2f}".removeSuffix(".0"), Type.name, modifier = Modifier.width(34.dp), align = TextAlign.Center); B(Ic.plus, "Larger") { set(AbsoluteSizeSpan::class.java) { AbsoluteSizeSpan(((size + 1).coerceAtMost(96f) * unit).toInt() + 1) } }
                val font = at(FontSpan::class.java).lastOrNull()?.font; listOf("Calibri", "Times New Roman", "Courier New", "Arial Narrow").forEach { f -> Chip(f, font == f, Modifier.padding(horizontal = 3.dp)) { set(FontSpan::class.java) { FontSpan(f) } } } }
            "para" -> Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) { B(Ic.left, "Align left") { align(null) }; B(Ic.center, "Centre") { align(Layout.Alignment.ALIGN_CENTER) }; B(Ic.right, "Align right") { align(Layout.Alignment.ALIGN_OPPOSITE) }; B(Ic.bullet, "Bullets", mark?.list == ListKind.BULLET) { list(ListKind.BULLET) }; B(Ic.number, "Numbers", mark?.list == ListKind.NUMBER) { list(ListKind.NUMBER) }; listOf(0 to "Body", 10 to "Title", 1 to "Heading 1", 2 to "Heading 2", 3 to "Heading 3").forEach { (h, n) -> Chip(n, (mark?.heading ?: 0) == h, Modifier.padding(horizontal = 3.dp)) { heading(h) } } }
            "color" -> Column { Row(verticalAlignment = Alignment.CenterVertically) { Glyph(Ic.type, "Text colour", 20.dp, modifier = Modifier.padding(horizontal = 8.dp)); Inks(at(ForegroundColorSpan::class.java).lastOrNull()?.foregroundColor, none = true) { c -> set(ForegroundColorSpan::class.java, make = c?.let { { ForegroundColorSpan(it) } }) } }; Row(verticalAlignment = Alignment.CenterVertically) { Glyph(Ic.marker, "Highlight", 20.dp, modifier = Modifier.padding(horizontal = 8.dp)); Inks(at(BackgroundColorSpan::class.java).lastOrNull()?.backgroundColor, Highlights, none = true) { c -> set(BackgroundColorSpan::class.java, make = c?.let { { BackgroundColorSpan(it) } }) } } }
            else -> Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) { Quiet("Picture", icon = Ic.image, height = 46.dp, onClick = onImage); Quiet("Table", icon = Ic.table, height = 46.dp, onClick = onTable); Quiet("Link", icon = Ic.link, height = 46.dp, onClick = onLink) }
        }
    }
}
