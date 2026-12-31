package com.omnifile.app.ui

import android.webkit.WebView
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.input.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.omnifile.app.*
import com.omnifile.app.design.*
import com.omnifile.engine.*
import kotlinx.coroutines.*
import java.io.File

/** One combined pattern per language family. Groups are: comment, string, keyword or key, number or literal. */
private object Syntax {
    private val words = mapOf(
        "kt" to "fun val var class object interface when if else for while return import package private public internal override suspend data sealed enum companion null true false is in as by lazy init this super throw try catch finally break continue",
        "java" to "class interface enum public private protected static final void int long double float boolean char new return if else for while do switch case break continue try catch finally throw throws import package extends implements this super null true false abstract synchronized",
        "js" to "const let var function return if else for while do switch case break continue class extends new this super import export from default async await try catch finally throw typeof instanceof in of null undefined true false yield delete interface type enum implements readonly public private",
        "py" to "def class return if elif else for while in not and or is import from as with try except finally raise lambda None True False pass break continue global nonlocal yield async await del assert",
        "c" to "int char float double void long short unsigned signed struct union enum typedef const static extern return if else for while do switch case break continue sizeof class public private protected virtual override new delete namespace using template typename nullptr true false auto bool include define ifdef endif",
        "sql" to "select from where insert into values update set delete create table alter drop join left right inner outer on as and or not null is in like between group by order having limit offset union all distinct primary key foreign references default index view case when then else end exists",
        "go" to "func package import var const type struct interface map chan go defer return if else for range switch case break continue nil true false select make new",
        "rs" to "fn let mut pub struct enum impl trait use mod match if else for while loop return self Self crate super where async await move ref dyn true false None Some Ok Err unsafe const static",
        "php" to "function class public private protected static return if else elseif foreach for while echo new use namespace extends implements null true false array as try catch finally throw require include",
        "sh" to "if then else elif fi for while do done case esac function in return export local echo exit set unset source cd")
    private const val STR = "\"(?:\\\\.|[^\"\\\\\\n])*\"|'(?:\\\\.|[^'\\\\\\n])*'"
    private const val NUM = "\\b\\d+(?:\\.\\d+)?\\b"
    private const val NONE = "\\u0000"
    private val cache = HashMap<String, Regex?>()
    private fun lang(f: String) = when (f) { "tsx" -> "js"; "jsonl" -> "json"; "toml" -> "yaml"; "html", "svg" -> "xml"; else -> f }
    private fun rule(l: String): Regex? = when (l) {
        "xml" -> Regex("(<!--[\\s\\S]*?-->)|(\"[^\"\\n]*\"|'[^'\\n]*')|(</?[\\w:.-]+|/?>)|([\\w:-]+(?==))")
        "json" -> Regex("($NONE)|(\"(?:\\\\.|[^\"\\\\\\n])*\"(?!\\s*:))|(\"(?:\\\\.|[^\"\\\\\\n])*\"(?=\\s*:))|(\\b(?:true|false|null)\\b|-?$NUM)")
        "yaml" -> Regex("(#[^\\n]*)|(\"[^\"\\n]*\"|'[^'\\n]*')|(^\\s*(?:- )?[\\w./-]+(?=\\s*[:=])|^\\s*\\[[^\\]\\n]+\\])|(\\b(?:true|false|null|yes|no)\\b|$NUM)", RegexOption.MULTILINE)
        "md" -> Regex("($NONE)|(`[^`\\n]+`|```[\\s\\S]*?```)|(^#{1,6} [^\\n]*)|(\\*\\*[^*\\n]+\\*\\*|\\[[^\\]\\n]+\\]\\([^)\\n]+\\)|^\\s*(?:[-*+]|\\d+\\.) )", RegexOption.MULTILINE)
        "css" -> Regex("(/\\*[\\s\\S]*?\\*/)|(\"[^\"\\n]*\"|'[^'\\n]*')|([.#@]?[\\w-]+(?=[^{};]*\\{))|(#[0-9a-fA-F]{3,8}\\b|-?$NUM(?:px|em|rem|%|vh|vw|s|ms|deg)?)")
        else -> words[l]?.let { w -> val com = when (l) { "py", "sh" -> "#[^\\n]*"; "sql" -> "--[^\\n]*|/\\*[\\s\\S]*?\\*/"; else -> "//[^\\n]*|/\\*[\\s\\S]*?\\*/" }; Regex("($com)|($STR)|(\\b(?:${w.replace(' ', '|')})\\b)|($NUM)", if (l == "sql") setOf(RegexOption.IGNORE_CASE) else emptySet()) }
    }
    fun paint(t: String, f: String, dark: Boolean, a: Int, z: Int): List<AnnotatedString.Range<SpanStyle>> {
        val l = lang(f); val r = synchronized(cache) { cache.getOrPut(l) { rule(l) } } ?: return emptyList(); val out = ArrayList<AnnotatedString.Range<SpanStyle>>()
        val c = (if (dark) longArrayOf(0xFF8A97A8, 0xFF8FD99A, if (l in words) 0xFFC79BFF else 0xFF7FB6FF, 0xFFFFB27A) else longArrayOf(0xFF5C6773, 0xFF1C6B33, if (l in words) 0xFF7A28B8 else 0xFF1553B5, 0xFF9A4A00)).map { SpanStyle(color = Color(it)) }
        var m = r.find(t, a); while (m != null && m.range.first < z && out.size < 6000) { val g = (1..4).firstOrNull { m!!.groups[it] != null }; if (g != null) out.add(AnnotatedString.Range(c[g - 1], m.range.first, m.range.last + 1)); m = m.next() }
        return out
    }
}
/** Keeps colours in step with typing until the highlighter catches up. */
private fun shifted(t: String, c: List<AnnotatedString.Range<SpanStyle>>, old: String): AnnotatedString {
    val d = t.length - old.length; var p = 0; val n = minOf(t.length, old.length); while (p < n && t[p] == old[p]) p++
    return AnnotatedString(t, c.mapNotNull { r -> val s = if (r.start >= p) r.start + d else r.start; val e = if (r.end > p) r.end + d else r.end; if (s in 0 until e && e <= t.length) AnnotatedString.Range(r.item, s, e) else null })
}
private fun bracket(t: String, at: Int): Pair<Int, Int>? {
    for (i in listOf(at - 1, at)) { val c = t.getOrNull(i) ?: continue; val o = "([{".indexOf(c); val x = ")]}".indexOf(c); if (o < 0 && x < 0) continue; val dir = if (o >= 0) 1 else -1; val b = if (o >= 0) ")]}"[o] else "([{"[x]; var d = 0; var k = i; var n = 0
        while (k in t.indices && n++ < 20000) { if (t[k] == c) d++ else if (t[k] == b) { d--; if (d == 0) return i to k }; k += dir }; return null }
    return null
}
private val CLOSE = mapOf('{' to '}', '[' to ']', '(' to ')', '"' to '"')
/** Indents after Enter, closes brackets and steps over ones already there. */
private fun assist(a: TextFieldValue, n: TextFieldValue, f: String): TextFieldValue {
    if (n.text.length != a.text.length + 1 || !n.selection.collapsed || n.composition != null) return n; val i = n.selection.start - 1; if (i < 0) return n; val ch = n.text[i]; val next = a.text.getOrNull(i); val prev = a.text.getOrNull(i - 1)
    if (ch == '\n') {
        val ls = if (i == 0) 0 else a.text.lastIndexOf('\n', i - 1) + 1; val ind = a.text.substring(ls, i).takeWhile { it == ' ' || it == '\t' }; val opens = prev in setOf('{', '[', '('); val more = if (opens || prev == ':' && f in setOf("py", "yaml")) "  " else ""
        val ins = ind + more + if (opens && next == CLOSE[prev]) "\n$ind" else ""; return if (ins.isEmpty()) n else TextFieldValue(n.text.substring(0, i + 1) + ins + n.text.substring(i + 1), TextRange(i + 1 + ind.length + more.length))
    }
    if (f in setOf("txt", "md")) return n
    if (ch in setOf('}', ']', ')', '"') && next == ch) return TextFieldValue(a.text, TextRange(i + 1))
    val c = CLOSE[ch]; return if (c != null && (next == null || next.isWhitespace() || next in ")]},;")) TextFieldValue(n.text.substring(0, i + 1) + c + n.text.substring(i + 1), TextRange(i + 1)) else n
}

@Composable fun CodeScreen(vm: AppVm, file: File, f: Format, onBack: () -> Unit) {
    val o = omni; val pf = o.prefs; val scope = rememberCoroutineScope(); val dens = LocalDensity.current; val sc = rememberScrollState(); val prose = f.id in setOf("txt", "md")
    var src by remember { mutableStateOf<TextFile?>(null) }; var err by remember { mutableStateOf<String?>(null) }; var tv by remember { mutableStateOf(TextFieldValue("")) }; var clean by remember { mutableStateOf("") }; var saving by remember { mutableStateOf(false) }; var sheet by remember { mutableStateOf<String?>(null) }; var preview by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<Data.Problem?>(null) }; var valid by remember { mutableStateOf(false) }; var find by remember { mutableStateOf<String?>(null) }; var repl by remember { mutableStateOf("") }; val undo = remember { mutableStateListOf<TextFieldValue>() }; val redo = remember { mutableStateListOf<TextFieldValue>() }; var lastPush by remember { mutableLongStateOf(0) }; var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    LaunchedEffect(file) { withContext(Dispatchers.IO) { try { if (file.length() > 3_000_000) fail("This file is ${formatSize(file.length())}. The code editor opens files up to 3 MB so typing stays smooth."); val t = TextFiles.read(file); src = t; tv = TextFieldValue(t.text); clean = t.text } catch (e: Throwable) { err = e.message ?: "This file can't be opened." } } }
    val dirty = src != null && tv.text != clean; val big = tv.text.length > 60_000; var colors by remember { mutableStateOf<List<AnnotatedString.Range<SpanStyle>>>(emptyList()) }; var colorOf by remember { mutableStateOf("") }
    LaunchedEffect(tv.text, o.p.dark, if (big) sc.value / 2000 else 0) {
        if (big) delay(120); val t = tv.text; val l = layout?.takeIf { big && it.layoutInput.text.length == t.length }
        val a = l?.getLineStart(l.getLineForVerticalPosition((sc.value - 3000f).coerceAtLeast(0f))) ?: 0; val z = l?.getLineEnd(l.getLineForVerticalPosition(sc.value + 6000f)) ?: if (big) 8000 else t.length
        val r = withContext(Dispatchers.Default) { Syntax.paint(t, f.id, o.p.dark, a, z) }; colors = r; colorOf = t
    }
    fun put(n: TextFieldValue) { if (n.text != tv.text) { val now = System.currentTimeMillis(); if (now - lastPush > 700 || Math.abs(n.text.length - tv.text.length) > 1) { undo.add(tv); if (undo.size > 200) undo.removeAt(0); lastPush = now }; redo.clear(); valid = false; problem = null }; tv = n }
    fun tool(b: (String) -> String) { try { val r = b(tv.text); if (r != tv.text) put(TextFieldValue(r)); problem = null; vm.haptics.done() } catch (p: Data.Problem) { problem = p; vm.haptics.failed() } catch (e: Exception) { vm.toast = e.message; vm.haptics.failed() } }
    fun save(over: Boolean, then: () -> Unit = {}) { scope.launch { val n = if (over) file.name else vm.name(Names.base(file.name) + " edited", file.name.removePrefix(Names.base(file.name)).removePrefix(".")) ?: return@launch; saving = true
        try { val t = vm.files.saveAs(file, n, over) { TextFiles.write(it, tv.text, src) }; clean = tv.text; vm.haptics.done(); vm.toast = "Saved as ${t.name}."; then() }
        catch (e: Throwable) { if (e is CancellationException) throw e; vm.haptics.failed(); vm.toast = e.message } finally { saving = false } } }
    fun reveal(i: Int) { layout?.let { l -> scope.launch { sc.animateScrollTo((l.getLineTop(l.getLineForOffset(i.coerceIn(0, l.layoutInput.text.length))) - 200).toInt().coerceAtLeast(0)) } } }
    fun jump(line: Int) { val i = tv.text.lineSequence().take(line - 1).sumOf { it.length + 1 }.coerceIn(0, tv.text.length); tv = tv.copy(selection = TextRange(i)); reveal(i) }
    fun next() { val q = find.orEmpty(); if (q.isBlank()) return; var i = tv.text.indexOf(q, tv.selection.end, true); if (i < 0) i = tv.text.indexOf(q, 0, true); if (i >= 0) { tv = tv.copy(selection = TextRange(i, i + q.length)); reveal(i) } else vm.toast = "Not found" }
    BackHandler { if (preview) preview = false else if (dirty) sheet = "leave" else onBack() }
    // A new object whenever the colours change; the text field only repaints for a new transformation.
    val paint = remember(colors, colorOf) { VisualTransformation { t -> TransformedText(shifted(t.text, colors, colorOf), OffsetMapping.Identity) } }
    val size = pf.codeSize; val match = remember(tv.selection, tv.text) { if (prose) null else bracket(tv.text, tv.selection.start) }
    Table(under = {
        if (err != null) Broken(err!!, Modifier.align(Alignment.Center)) else if (src == null) Loading() else if (preview) {
            val css = "body{padding:96px 18px 150px!important;color:${hex(o.p.ink)};background:transparent}a{color:${hex(o.p.accent)}}pre,code{background:${hex(o.p.solid)}!important}"; val page = remember(tv.text, css) { when (f.id) { "md" -> Markdown.page(file.name, Markdown.toHtml(tv.text)).replace("</head>", "<style>$css</style></head>"); "svg" -> "<body style='margin:0;display:grid;place-items:center;height:100vh'>${tv.text}</body>"; else -> tv.text } }
            AndroidView({ c -> WebView(c).apply { setLayerType(android.view.View.LAYER_TYPE_HARDWARE, null); settings.javaScriptEnabled = false; settings.allowFileAccess = false; settings.allowContentAccess = false; settings.blockNetworkLoads = true; if (f.id != "html") setBackgroundColor(0) } }, Modifier.fillMaxSize()) { w -> if (w.tag != page) { w.tag = page; w.loadDataWithBaseURL(null, page, "text/html", "utf-8", null) } }
        } else Row(Modifier.fillMaxSize().imePadding().verticalScroll(sc).padding(top = topPad() + if (find != null) 124.dp else 0.dp, bottom = 170.dp)) {
            val l = layout; val soft = o.p.ink2.copy(alpha = .75f); val bad = problem?.line; val gutter = with(dens) { ("${tv.text.count { it == '\n' } + 1}".length * size * .64f).sp.toDp() } + 22.dp
            Box(Modifier.width(gutter).height(with(dens) { (l?.size?.height ?: 0).toDp() }).drawBehind {
                if (l == null) return@drawBehind; val p = android.graphics.Paint(1).apply { textSize = (size - 2).sp.toPx(); color = soft.toArgb(); textAlign = android.graphics.Paint.Align.RIGHT; typeface = android.graphics.Typeface.MONOSPACE }; val txt = l.layoutInput.text
                val a = l.getLineForVerticalPosition((sc.value - 600f).coerceAtLeast(0f)); val z = l.getLineForVerticalPosition(sc.value + sc.viewportSize + 400f); var n = 1; for (q in 0 until l.getLineStart(a)) if (txt[q] == '\n') n++
                for (i in a..z) { val s = l.getLineStart(i); if (s == 0 || txt.getOrNull(s - 1) == '\n') { if (n == bad) drawRect(o.p.danger.copy(alpha = .3f), Offset(0f, l.getLineTop(i)), Size(this.size.width, l.getLineBottom(i) - l.getLineTop(i))); drawContext.canvas.nativeCanvas.drawText("$n", this.size.width - 10.dp.toPx(), l.getLineBaseline(i), p); n++ } }
            })
            Box(Modifier.weight(1f).then(if (pf.codeWrap) Modifier else Modifier.horizontalScroll(rememberScrollState()))) {
                BasicTextField(tv, { put(assist(tv, it, f.id)) }, Modifier.fillMaxWidth().padding(end = 16.dp).semantics { contentDescription = "Code editor" }.drawBehind {
                    val x = l ?: return@drawBehind; val len = x.layoutInput.text.length; if (len != tv.text.length) return@drawBehind
                    match?.let { (a, b) -> listOf(a, b).forEach { i -> if (i in 0 until len) { val r = x.getBoundingBox(i); drawRoundRect(o.p.accent.copy(alpha = .3f), r.topLeft, r.size, CornerRadius(4f)) } } }
                    find?.takeIf { it.isNotBlank() }?.let { q -> var i = tv.text.indexOf(q, 0, true); var n = 0; while (i >= 0 && n++ < 300) { drawPath(x.getPathForRange(i, i + q.length), Color(0x66FFD02E)); i = tv.text.indexOf(q, i + q.length, true) } }
                    bad?.let { ln -> val s = tv.text.lineSequence().take(ln - 1).sumOf { it.length + 1 }.coerceAtMost(len); val k = x.getLineForOffset(s); drawRect(o.p.danger.copy(alpha = .16f), Offset(0f, x.getLineTop(k)), Size(this.size.width, x.getLineBottom(k) - x.getLineTop(k))) }
                }, textStyle = Type.body.copy(fontFamily = if (prose) Sans else Mono, fontSize = size.sp, lineHeight = (size * 1.55f).sp, color = o.p.ink), cursorBrush = SolidColor(o.p.accent), onTextLayout = { layout = it }, visualTransformation = paint, keyboardOptions = KeyboardOptions(capitalization = if (prose) KeyboardCapitalization.Sentences else KeyboardCapitalization.None, autoCorrectEnabled = prose))
            }
        }
    }, over = {
        Column {
            EditorBar(file.name, if (dirty) "Not saved yet" else f.name, onBack = { if (dirty) sheet = "leave" else onBack() }, undo = { undo.removeLastOrNull()?.let { redo.add(tv); tv = it } }, redo = { redo.removeLastOrNull()?.let { undo.add(tv); tv = it } }, canUndo = undo.isNotEmpty(), canRedo = redo.isNotEmpty(), save = if (dirty) "Save" else null, saving = saving, onSave = { save(vm.files.canOverwrite(file)) }, more = { sheet = "more" })
            AnimatedVisibility(find != null) { Column(Modifier.padding(horizontal = 12.dp).fillMaxWidth().liquidGlass(28.dp).padding(6.dp), Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) { Field(find ?: "", { find = it }, "Find", Modifier.weight(1f), Ic.search, focus = true) { next() }; Box(Modifier.size(44.dp).press { next() }, Alignment.Center) { Glyph(Ic.down, "Next match") }; Box(Modifier.size(44.dp).press { find = null }, Alignment.Center) { Glyph(Ic.close, "Close") } }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) { Field(repl, { repl = it }, "Replace with", Modifier.weight(1f)); Quiet("All", height = 46.dp, enabled = !find.isNullOrBlank()) { val q = Regex(Regex.escape(find!!), RegexOption.IGNORE_CASE); val n = q.findAll(tv.text).count(); put(TextFieldValue(q.replace(tv.text, Regex.escapeReplacement(repl)))); vm.toast = "$n replaced." } }
            } }
        }
        problem?.let { p -> Row(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(horizontal = 14.dp).padding(bottom = 92.dp).fillMaxWidth().press { jump(p.line) }.liquidGlass(22.dp, true).padding(14.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Glyph(Ic.info, tint = o.p.danger); Txt("Line ${p.line}: ${p.message}", Type.detail.copy(fontSize = 14.sp), modifier = Modifier.weight(1f), lines = 3); Txt("Show", Type.name.copy(fontSize = 14.sp)) } }
        if (src != null) Dock(listOfNotNull(if (f.id in setOf("md", "html", "svg")) Tool("show", if (preview) "Edit" else "Preview", if (preview) Ic.code else Ic.eye) else null, Tool("find", "Find", Ic.search), if (f.id in Data.checkable) Tool("check", if (valid) "Valid" else "Check", Ic.check) else null, if (f.id in Data.formattable) Tool("format", "Format", Ic.wand) else null, if (f.id in Data.minifiable) Tool("min", "Minify", Ic.compress) else null, Tool("goto", "Line", Ic.number), Tool("wrap", if (pf.codeWrap) "No wrap" else "Wrap", Ic.wrap), Tool("small", "Smaller", Ic.type), Tool("large", "Larger", Ic.zoom), Tool("conv", "Convert", Ic.swap)), if (valid) "check" else null, Modifier.align(Alignment.BottomCenter).imePadding(), onPick = { t -> when (t) {
            "show" -> preview = !preview; "find" -> find = if (find == null) "" else null; "check" -> { problem = Data.check(f.id, tv.text); valid = problem == null; if (valid) vm.haptics.done() else vm.haptics.failed() }; "format" -> tool { Data.pretty(f.id, it) }; "min" -> tool { Data.minify(f.id, it) }; "goto" -> sheet = "goto"
            "wrap" -> vm.set { it.copy(codeWrap = !it.codeWrap) }; "small" -> vm.set { it.copy(codeSize = (it.codeSize - 1).coerceAtLeast(9)) }; "large" -> vm.set { it.copy(codeSize = (it.codeSize + 1).coerceAtMost(28)) }; "conv" -> if (dirty) vm.toast = "Save your changes first, then convert." else vm.tool("convert", listOf(file)) } })
    })
    when (sheet) {
        "leave" -> LeaveSheet(vm.files.canOverwrite(file), file.name, { sheet = null }, { ov -> sheet = null; save(ov, onBack) }, { sheet = null; onBack() })
        "goto" -> Prompt("Go to line", "", "Line number", "Go", onNo = { sheet = null }) { sheet = null; it.toIntOrNull()?.let(::jump) }
        "info" -> InfoSheet(file, file.name, vm) { sheet = null }
        "more" -> Sheet(null, { sheet = null }) { MenuRow("Save a copy", Ic.copy) { sheet = null; save(false) }; ShareRows(vm, file) { sheet = null }; MenuRow("Details", Ic.info) { sheet = "info" }; Spacer(Modifier.height(14.dp)) }
    }
}
