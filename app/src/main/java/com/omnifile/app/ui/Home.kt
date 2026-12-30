package com.omnifile.app.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.omnifile.app.*
import com.omnifile.app.data.*
import com.omnifile.app.design.*
import com.omnifile.engine.*
import java.io.File

data class Quick(val id: String, val name: String, val icon: ImageVector, val fam: Family, val go: (AppVm) -> Unit)
val Quicks = listOf(
    Quick("pdf", "PDF", Ic.pdf, Family.PDF) { it.go("tools") ; ToolFocus.value = "PDF" }, Quick("image", "Images", Ic.image, Family.IMAGE) { it.go("browse/IMAGE") }, Quick("video", "Video", Ic.film, Family.VIDEO) { it.tool("video") }, Quick("audio", "Audio", Ic.wave, Family.AUDIO) { it.go("browse/AUDIO") }, Quick("office", "Office", Ic.doc, Family.DOC) { it.tool("new") },
    Quick("convert", "Convert", Ic.swap, Family.SHEET) { it.tool("convert") }, Quick("compress", "Compress", Ic.compress, Family.SLIDE) { it.tool("compress") }, Quick("scan", "Scan", Ic.scan, Family.AUDIO) { it.tool("scan") }, Quick("archive", "Archives", Ic.zip, Family.ARCHIVE) { it.tool("zip") }, Quick("code", "Code", Ic.code, Family.CODE) { it.go("browse/CODE") },
    Quick("ocr", "Read text", Ic.ocr, Family.IMAGE) { it.tool("ocr") }, Quick("merge", "Merge PDF", Ic.merge, Family.PDF) { it.tool("pdf.merge") }, Quick("sign", "Sheets", Ic.table, Family.SHEET) { it.go("browse/SHEET") }, Quick("dup", "Duplicates", Ic.copy, Family.OTHER) { it.tool("duplicates") })
val ToolFocus = mutableStateOf("")

@Composable fun Logo(size: androidx.compose.ui.unit.Dp) { val c = omni.p.ink; Box(Modifier.size(size).drawBehind { val k = this.size.width / 40f; val st = androidx.compose.ui.graphics.drawscope.Stroke(4.5f * k); rotate45(k, c, st); drawRoundRect(c, Offset(8 * k, 8 * k), Size(24 * k, 24 * k), CornerRadius(6 * k), st) }) }
private fun androidx.compose.ui.graphics.drawscope.DrawScope.rotate45(k: Float, c: Color, st: androidx.compose.ui.graphics.drawscope.Stroke) { drawContext.canvas.save(); drawContext.transform.rotate(45f, center); drawRoundRect(c.copy(alpha = .45f), Offset(7.5f * k, 7.5f * k), Size(25 * k, 25 * k), CornerRadius(4.5f * k), st); drawContext.canvas.restore() }

/** The floating tab bar. The droplet slides between tabs; the round button opens a file from anywhere. */
@Composable fun TabBar(at: String, vm: AppVm, modifier: Modifier = Modifier) { val o = omni; val h = LocalHaptics.current; val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u: Uri? -> u?.let { vm.openUri(it) } }
    val tabs = listOf(Triple("home", "Home", Ic.home), Triple("files", "Files", Ic.folder), Triple("tools", "Tools", Ic.tools), Triple("activity", "Activity", Ic.pulse)); val i = tabs.indexOfFirst { it.first == at }; val x = remember { Animatable(LastTab.x) }; LaunchedEffect(i) { LastTab.x = i.toFloat(); x.animateTo(i.toFloat(), o.glide()) }; val active = vm.work.collectAsStateWithLifecycle().value.count { it.active }
    Row(modifier.navigationBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp).widthIn(max = 520.dp), Arrangement.spacedBy(10.dp)) {
        Box(Modifier.weight(1f).height(66.dp).liquidGlass(33.dp).padding(6.dp)) { BoxWithConstraints(Modifier.fillMaxSize()) { val w = maxWidth / tabs.size; Box(Modifier.offset(x = w * x.value).width(w).fillMaxHeight().droplet(27.dp)) }
            Row(Modifier.fillMaxSize()) { tabs.forEach { (id, n, ic) -> val on = id == at; Column(Modifier.weight(1f).fillMaxHeight().semantics { selected = on }.press(role = Role.Tab) { if (!on) { h.tick(); vm.go(id) } }, Arrangement.spacedBy(2.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) { Box { Glyph(ic, tint = o.p.ink.copy(alpha = if (on) 1f else .82f)); if (id == "activity" && active > 0) Box(Modifier.align(Alignment.TopEnd).offset(5.dp, (-3).dp).size(9.dp).background(o.p.family(Family.VIDEO), RoundedCornerShape(50))) }; Txt(n, Type.label.copy(fontSize = 11.5.sp), o.p.ink.copy(alpha = if (on) 1f else .82f), lines = 1) } } } }
        Box(Modifier.size(66.dp).press { h.select(Haptics.Group.FILES); pick.launch(arrayOf("*/*")) }.background(o.p.accent, RoundedCornerShape(50)), Alignment.Center) { Glyph(Ic.plus, "Open a file", 27.dp, o.p.onAccent) } } }
private object LastTab { var x = 0f }

@Composable fun HomeScreen(vm: AppVm) { val o = omni; val recent by vm.recent.collectAsStateWithLifecycle(); val work by vm.work.collectAsStateWithLifecycle(); var tab by remember { mutableStateOf("recent") }; var usage by remember { mutableStateOf<Usage?>(null) }; LaunchedEffect(Unit) { usage = vm.files.usage() }; var search by remember { mutableStateOf(false) }; val live = work.firstOrNull { it.active }
    Table(under = { LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 14.dp, bottom = 130.dp), verticalArrangement = Arrangement.spacedBy(o.gap), horizontalAlignment = Alignment.CenterHorizontally) {
        item { Row(Modifier.fillMaxWidth().padding(horizontal = o.pad), verticalAlignment = Alignment.CenterVertically) { Logo(36.dp); Spacer(Modifier.width(10.dp)); Txt("OmniFile", Type.title.copy(fontSize = 26.sp), modifier = Modifier.weight(1f).semantics { heading() }); RoundGlass(Ic.gear, "Settings") { vm.go("settings") } } }
        item { Row(Modifier.fillMaxWidth().padding(horizontal = o.pad).height(54.dp).press { search = true }.panel(27.dp).padding(horizontal = 18.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Glyph(Ic.search, tint = o.p.ink2); Txt("Search files and tools", color = o.p.ink2) } }
        o.prefs.home.forEach { part -> when (part) {
            "recent" -> item("recent") { Column { Row(Modifier.fillMaxWidth().padding(horizontal = o.pad), Arrangement.spacedBy(18.dp), Alignment.CenterVertically) { listOf("recent" to "Recent", "star" to "Starred").forEach { (id, n) -> val a by animateFloatAsState(if (tab == id) 1f else .6f, label = "t"); Txt(n, Type.section, modifier = Modifier.alpha(a).semantics { selected = tab == id }.press(role = Role.Tab) { vm.haptics.tick(); tab = id }.padding(vertical = 8.dp)) }; Spacer(Modifier.weight(1f)); Txt("All files", Type.detail.copy(fontSize = 14.sp), o.p.ink2, Modifier.press { vm.go("files") }.padding(8.dp)) }
                Spacer(Modifier.height(6.dp)); val list = recent?.filter { tab == "recent" || it.starred }?.take(20)
                if (list == null) Row(Modifier.padding(horizontal = o.pad), Arrangement.spacedBy(12.dp)) { repeat(3) { Skeleton(Modifier.size(126.dp, 160.dp)) } }
                else if (list.isEmpty()) Box(Modifier.padding(horizontal = o.pad).fillMaxWidth().panel(o.radius(26)).padding(horizontal = 20.dp, vertical = 22.dp)) { Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) { Row(horizontalArrangement = Arrangement.spacedBy((-14).dp)) { listOf("pdf", "xlsx", "heic").forEachIndexed { i, f -> FileTile(Formats[f], w = 40.dp, h = 50.dp, modifier = Modifier.graphicsLayer { rotationZ = (i - 1) * 8f; translationY = if (i == 1) -6f else 4f }) } }; Txt(if (tab == "recent") "Files you open show up here. Tap + to open your first one." else "Star a file to keep it here.", color = o.p.ink2, modifier = Modifier.weight(1f)) } }
                else LazyRow(contentPadding = PaddingValues(horizontal = o.pad), horizontalArrangement = Arrangement.spacedBy(12.dp)) { items(list, { it.path }) { r -> RecentCard(r, vm, Modifier.animateItem()) } } } }
            "quick" -> item("quick") { val qs = o.prefs.quick.mapNotNull { id -> Quicks.firstOrNull { it.id == id } }; BoxWithConstraints(Modifier.padding(horizontal = o.pad).fillMaxWidth().panel(o.radius(28)).padding(vertical = 16.dp, horizontal = 6.dp)) { val n = if (maxWidth > 560.dp) 10 else 5; Column(verticalArrangement = Arrangement.spacedBy(14.dp)) { qs.chunked(n).forEach { row -> Row { row.forEach { q -> val c = o.p.family(q.fam); Column(Modifier.weight(1f).press { vm.haptics.select(Haptics.Group.NAV); q.go(vm) }, Arrangement.spacedBy(7.dp), Alignment.CenterHorizontally) { Box(Modifier.size(48.dp).background(c.copy(alpha = .15f), RoundedCornerShape(o.radius(16))), Alignment.Center) { Glyph(q.icon, size = 25.dp, tint = c) }; Txt(q.name, Type.label.copy(fontSize = Type.label.fontSize * (1.1f / androidx.compose.ui.platform.LocalDensity.current.fontScale).coerceAtMost(1f)), lines = 1) } }; repeat(n - row.size) { Spacer(Modifier.weight(1f)) } } } } } }
            "activity" -> live?.let { t -> item("activity") { Box(Modifier.padding(horizontal = o.pad).animateItem()) { TaskCard(t, vm) } } }
            "storage" -> usage?.let { u -> item("storage") { Storage(u, vm) } } } }
    } }, over = { TabBar("home", vm, Modifier.align(Alignment.BottomCenter)) })
    if (search) SearchSheet(vm) { search = false }
}

@Composable private fun Storage(u: Usage, vm: AppVm) { val o = omni; val grow = remember { Animatable(0f) }; LaunchedEffect(Unit) { grow.animateTo(1f, tween(o.ms(900), easing = FastOutSlowInEasing)) }; val parts = u.by.entries.filter { it.key != Family.OTHER && it.value > 0 }.sortedByDescending { it.value }
    Column(Modifier.padding(horizontal = o.pad), Arrangement.spacedBy(11.dp)) { Row(verticalAlignment = Alignment.Bottom) { Txt("Storage", Type.section, modifier = Modifier.weight(1f)); Txt("${formatSize(u.used)} of ${formatSize(u.total)}", Type.detail.copy(fontSize = 14.sp), o.p.ink2) }
        Box(Modifier.fillMaxWidth().height(14.dp).drawBehind { val g = 3.dp.toPx(); val r = CornerRadius(4.dp.toPx()); drawRoundRect(o.p.edge, cornerRadius = CornerRadius(7.dp.toPx())); var x = 0f; parts.forEach { (f, v) -> val w = (size.width * v / u.total * grow.value).coerceAtLeast(3.dp.toPx()); drawRoundRect(o.p.family(f), Offset(x, 0f), Size(w, size.height), r); x += w + g }; val rest = (u.used - parts.sumOf { it.value }).coerceAtLeast(0) * size.width / u.total * grow.value; drawRoundRect(o.p.ink2.copy(alpha = .45f), Offset(x, 0f), Size(rest, size.height), r) })
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { Family.entries.filter { it != Family.OTHER }.forEach { f -> Row(Modifier.press { vm.haptics.tick(); vm.go("browse/${f.name}") }.panel(20.dp).padding(horizontal = 13.dp, vertical = 9.dp), Arrangement.spacedBy(7.dp), Alignment.CenterVertically) { Box(Modifier.size(9.dp).background(o.p.family(f), RoundedCornerShape(3.dp))); Txt(f.label, Type.detail.copy(fontSize = 14.sp)); u.by[f]?.let { Txt(formatSize(it), Type.detail, o.p.ink2) } } } } } }

@Composable fun Thumb(path: String, format: Format?, modifier: Modifier = Modifier, tile: Boolean = true) { val c = LocalContext.current; val f = File(path); val can = format != null && (format.family in setOf(Family.IMAGE, Family.VIDEO, Family.PDF, Family.DOC, Family.SHEET, Family.SLIDE)) && format.view != Support.NONE; var ok by remember(path) { mutableStateOf(false) }
    Box(modifier, Alignment.Center) { if (!ok) FileTile(format, w = 56.dp, h = 68.dp); if (can) AsyncImage(remember(path, f.lastModified()) { ImageRequest.Builder(c).data(ThumbKey(path, format!!.id, f.lastModified())).memoryCacheKey("$path@${f.lastModified()}").size(360).build() }, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alignment = Alignment.TopCenter, onSuccess = { ok = true }) } }

@Composable private fun RecentCard(r: Recent, vm: AppVm, modifier: Modifier) { val o = omni; val f = Formats.find(r.format); var menu by remember { mutableStateOf(false) }
    Column(modifier.width(126.dp).press(onLong = { vm.haptics.multi(); menu = true }) { vm.open(File(r.path)) }, Arrangement.spacedBy(8.dp)) { Box(Modifier.shared(r.path).fillMaxWidth().height(160.dp).clip(RoundedCornerShape(o.radius(16))).background(o.p.panel)) { Thumb(r.path, f, Modifier.fillMaxSize()); f?.let { Txt(it.label, Type.ext.copy(fontSize = 12.5.sp), Color.White, Modifier.align(Alignment.BottomStart).padding(9.dp).background(Themes[2].family(it.family), RoundedCornerShape(6.dp)).padding(horizontal = 7.dp, vertical = 2.dp)) }; if (r.starred) Glyph(Ic.star, "Starred", 16.dp, Color(0xFFFFD02E), Modifier.align(Alignment.TopEnd).padding(9.dp)) }
        Column { Txt(Names.base(r.name), Type.name.copy(fontSize = 14.sp, lineHeight = 18.sp), lines = 1); Txt(progressOf(r) ?: formatSize(r.size), Type.detail.copy(fontSize = 12.5.sp), o.p.ink2, lines = 1) } }
    if (menu) FileMenu(File(r.path), r.starred, vm, { menu = false }) }
private fun progressOf(r: Recent): String? { val p = r.position.split('/'); return if (p.size == 2 && r.format == "pdf") "Page ${p[0]} of ${p[1]}" else null }

/** Files and tools in one search. */
@Composable fun SearchSheet(vm: AppVm, onClose: () -> Unit) { var q by remember { mutableStateOf("") }; var res by remember { mutableStateOf<List<Item>>(emptyList()) }; val recent by vm.recent.collectAsStateWithLifecycle(); LaunchedEffect(q) { if (q.isBlank()) { res = emptyList(); return@LaunchedEffect }; kotlinx.coroutines.delay(180); val a = recent.orEmpty().filter { it.name.contains(q, true) }.map { vm.files.item(File(it.path)) }; res = (a + vm.files.search(q, null, 80)).distinctBy { it.path } }
    Sheet(null, onClose, true) { Field(q, { q = it }, "Search files and tools", Modifier.padding(horizontal = 18.dp), Ic.search, focus = true); val tools = if (q.isBlank()) emptyList() else Catalog.filter { it.name.contains(q, true) || it.words.contains(q, true) }.take(6)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 12.dp)) { items(tools, { it.id }) { t -> MenuRow(t.name, t.icon, t.note, onClick = { onClose(); vm.tool(t.id) }) }; items(res, { it.path }) { i -> FileRow(i, false, vm, onClick = { onClose(); vm.open(i.file) }) }; if (q.isNotBlank() && res.isEmpty() && tools.isEmpty()) item { Empty(Ic.search, "Nothing found", if (vm.files.hasAll) "No file or tool matches \"$q\"." else "OmniFile searches files you've opened. Allow file access in Files to search the whole phone.") } } } }
