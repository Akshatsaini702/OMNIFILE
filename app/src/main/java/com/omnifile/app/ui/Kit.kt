package com.omnifile.app.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.layout.onSizeChanged
import kotlinx.coroutines.launch
import com.omnifile.app.design.*
import com.omnifile.engine.Family
import com.omnifile.engine.Format

/** Touch response shared by everything that can be pressed: it squeezes like a droplet and springs back. */
fun Modifier.press(enabled: Boolean = true, role: Role? = Role.Button, label: String? = null, onLong: (() -> Unit)? = null, onClick: () -> Unit): Modifier = composed {
    val src = remember { MutableInteractionSource() }; val down by src.collectIsPressedAsState(); val o = omni
    val k by animateFloatAsState(if (down && enabled) 1f else 0f, o.press(), label = "press")
    val h = LocalHaptics.current; val over by src.collectIsHoveredAsState(); if (over) LaunchedEffect(Unit) { h.hover() }; val g by animateFloatAsState(if (over && enabled) 1f else 0f, o.press(), label = "hover"); var at by remember { mutableStateOf(Offset.Unspecified) }; LaunchedEffect(src) { src.interactions.collect { if (it is androidx.compose.foundation.interaction.PressInteraction.Press) at = it.pressPosition } }
    // Every press answers. One that already played its own pattern is not answered twice.
    graphicsLayer { scaleX = 1f - .035f * k + .012f * g; scaleY = 1f - .055f * k + .012f * g }.combinedClickable(src, null, enabled, onClickLabel = label, role = role, onLongClick = onLong, onClick = { onClick(); h.auto() })
        // Light gathers under the finger and spreads as it is let go.
        .drawWithContent { drawContent(); if (k > .02f && o.glass > .05f && at != Offset.Unspecified) { val r = (size.minDimension * .5f).coerceIn(18.dp.toPx(), 60.dp.toPx()); val c = Offset(at.x.coerceIn(minOf(r, size.width / 2), maxOf(size.width - r, size.width / 2)), at.y.coerceIn(minOf(r, size.height / 2), maxOf(size.height - r, size.height / 2))); drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = (if (o.p.dark) .20f else .42f) * k.coerceIn(0f, 1f)), Color.Transparent), c, r), r, c) } }
}

@Composable fun Glyph(i: ImageVector, desc: String? = null, size: Dp = 22.dp, tint: Color = LocalContentColor.current, modifier: Modifier = Modifier) = Icon(i, desc, modifier.size(size), tint)
@Composable fun Txt(t: String, style: androidx.compose.ui.text.TextStyle = Type.body, color: Color = LocalContentColor.current, modifier: Modifier = Modifier, lines: Int = Int.MAX_VALUE, align: TextAlign? = null) = Text(t, modifier, color, style = style, maxLines = lines, overflow = TextOverflow.Ellipsis, textAlign = align)

@Composable fun RoundGlass(i: ImageVector, desc: String, floating: Boolean = false, size: Dp = 46.dp, enabled: Boolean = true, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val h = LocalHaptics.current
    Box(modifier.size(size).alpha(if (enabled) 1f else .4f).press(enabled) { h.tick(); onClick() }.then(if (floating) Modifier.liquidGlass(size / 2) else Modifier.panel(size / 2)), Alignment.Center) { Glyph(i, desc) }
}
@Composable fun Primary(text: String, modifier: Modifier = Modifier, icon: ImageVector? = null, enabled: Boolean = true, height: Dp = 52.dp, onClick: () -> Unit) { val p = omni.p; val h = LocalHaptics.current
    Row(modifier.height(height).defaultMinSize(minWidth = height).press(enabled) { h.select(Haptics.Group.NAV); onClick() }.background(if (enabled) p.accent else androidx.compose.ui.graphics.lerp(p.solid, p.accent, .4f), RoundedCornerShape(50)).padding(horizontal = 20.dp), Arrangement.spacedBy(9.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) { icon?.let { Glyph(it, size = 20.dp, tint = p.onAccent) }; if (text.isNotEmpty()) Text(text, color = p.onAccent, style = Type.name.copy(fontWeight = FontWeight(600)), maxLines = 1) } }
@Composable fun Quiet(text: String, modifier: Modifier = Modifier, icon: ImageVector? = null, color: Color = omni.p.ink, enabled: Boolean = true, height: Dp = 48.dp, onClick: () -> Unit) { val h = LocalHaptics.current
    Row(modifier.height(height).alpha(if (enabled) 1f else .4f).press(enabled) { h.tick(); onClick() }.panel(height / 2).padding(horizontal = 18.dp), Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) { icon?.let { Glyph(it, size = 20.dp, tint = color) }; Text(text, color = color, style = Type.name, maxLines = 1) } }

@Composable fun Chip(text: String, on: Boolean, modifier: Modifier = Modifier, icon: ImageVector? = null, onClick: () -> Unit) { val p = omni.p; val h = LocalHaptics.current
    val bg by animateColorAsState(if (on) p.accent else p.panel, omni.glide(), label = "chip"); val fg by animateColorAsState(if (on) p.onAccent else p.ink, omni.glide(), label = "chip")
    Row(modifier.height(42.dp).semantics { selected = on }.press(role = Role.Tab) { h.tick(); onClick() }.background(bg, RoundedCornerShape(50)).padding(horizontal = 15.dp), Arrangement.spacedBy(7.dp), Alignment.CenterVertically) { icon?.let { Glyph(it, size = 18.dp, tint = fg) }; Text(text, color = fg, style = Type.name.copy(fontSize = 14.sp), maxLines = 1) } }
@Composable fun <T> Chips(options: List<Pair<T, String>>, value: T, modifier: Modifier = Modifier, pad: Dp = 0.dp, onPick: (T) -> Unit) = ScrollRow(options, 8.dp, modifier, pad) { (v, l) -> Chip(l, v == value) { onPick(v) } }
/** A short row that scrolls sideways. For a handful of items this is simpler and steadier than a lazy row. */
@Composable fun <T> ScrollRow(list: List<T>, gap: Dp, modifier: Modifier = Modifier, pad: Dp = 0.dp, state: ScrollState = rememberScrollState(), item: @Composable (T) -> Unit) = Row(modifier.horizontalScroll(state).padding(horizontal = pad), Arrangement.spacedBy(gap)) { list.forEach { t -> key(t) { item(t) } } }

/** The same choices on as many lines as they need, so none hides past the edge. */
@OptIn(ExperimentalLayoutApi::class) @Composable fun <T> ChipLines(options: List<Pair<T, String>>, value: T, onPick: (T) -> Unit) = FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { options.forEach { (v, l) -> Chip(l, v == value) { onPick(v) } } }

/** A pill whose highlight slides between options. */
@Composable fun <T> Segments(options: List<Pair<T, String>>, value: T, modifier: Modifier = Modifier, onPick: (T) -> Unit) { val o = omni; val h = LocalHaptics.current; val i = options.indexOfFirst { it.first == value }.coerceAtLeast(0); val x by animateFloatAsState(i.toFloat(), o.glide(), label = "seg")
    Row(modifier.fillMaxWidth().height(52.dp).panel(26.dp).padding(4.dp).drawBehind { val w = size.width / options.size; drawRoundRect(o.p.accent, Offset(x * w, 0f), Size(w, size.height), CornerRadius(size.height / 2)) }) { options.forEach { (v, l) -> val on = v == value; val c by animateColorAsState(if (on) o.p.onAccent else o.p.ink, label = "seg"); Box(Modifier.weight(1f).fillMaxHeight().semantics { selected = on }.press(role = Role.Tab) { h.tick(); onPick(v) }, Alignment.Center) { Text(l, color = c, style = Type.name.copy(fontSize = 15.sp), maxLines = 1) } } } }

@Composable fun Toggle(on: Boolean, onChange: (Boolean) -> Unit) { val o = omni; val x by animateFloatAsState(if (on) 1f else 0f, o.press(), label = "sw"); val bg by animateColorAsState(if (on) o.p.accent else o.p.edge.copy(alpha = maxOf(o.p.edge.alpha, .22f)), label = "sw"); val dot by animateColorAsState(if (on) o.p.onAccent else o.p.ink2, label = "sw")
    Box(Modifier.size(52.dp, 32.dp).background(bg, RoundedCornerShape(50)).padding(3.dp)) { Box(Modifier.size(26.dp).graphicsLayer { translationX = x * 20.dp.toPx(); scaleX = 1f + .14f * (1f - kotlin.math.abs(2 * x - 1)) }.background(dot, CircleShapeX)) } }
private val CircleShapeX = RoundedCornerShape(50)
@Composable fun SwitchRow(title: String, note: String? = null, on: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) { val h = LocalHaptics.current
    Row(Modifier.fillMaxWidth().heightIn(min = 58.dp).alpha(if (enabled) 1f else .45f).toggleable2(on, enabled) { h.toggle(it); onChange(it) }.padding(horizontal = 16.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f).padding(end = 14.dp)) { Txt(title); note?.let { Txt(it, Type.detail, omni.p.ink2) } }; Toggle(on, onChange) } }
private fun Modifier.toggleable2(on: Boolean, enabled: Boolean, f: (Boolean) -> Unit) = composed { val s = remember { MutableInteractionSource() }; toggleable(value = on, interactionSource = s, indication = null, enabled = enabled, role = Role.Switch, onValueChange = f) }

/** Slider with an elastic thumb. Ticks the haptics at the ends and at whole steps when [steps] is set. */
@Composable fun Slide(value: Float, range: ClosedFloatingPointRange<Float> = 0f..1f, modifier: Modifier = Modifier, steps: Int = 0, label: String = "", enabled: Boolean = true, onDone: () -> Unit = {}, onChange: (Float) -> Unit) {
    val o = omni; val h = LocalHaptics.current; val span = range.endInclusive - range.start; val f = if (span == 0f) 0f else ((value - range.start) / span).coerceIn(0f, 1f); var held by remember { mutableStateOf(false) }; val grow by animateFloatAsState(if (held) 1f else 0f, o.press(), label = "thumb"); val change by rememberUpdatedState(onChange); val done by rememberUpdatedState(onDone); var last by remember { mutableIntStateOf(-1) }; var tenth by remember { mutableIntStateOf(-1) }
    fun set(x: Float, w: Float) { var v = (x / w).coerceIn(0f, 1f); if (steps > 0) v = Math.round(v * steps) / steps.toFloat(); val stop = if (steps > 0) Math.round(v * steps) else if (v == 0f) 0 else if (v == 1f) 1 else -1; if (stop != last && stop >= 0) { if (v == 0f || v == 1f) h.limit() else h.step() } else if (steps == 0 && (v * 20).toInt() != tenth) h.step(); tenth = (v * 20).toInt(); last = stop; change(range.start + v * span) }
    Box(modifier.height(40.dp).fillMaxWidth().alpha(if (enabled) 1f else .4f).semantics { contentDescription = label; progressBarRangeInfo = ProgressBarRangeInfo(value, range, steps); setProgress { change(it.coerceIn(range)); done(); true } }
        .then(if (!enabled) Modifier else Modifier.pointerInput(range, steps) { awaitEachGesture { val d = awaitFirstDown(); held = true; val m = 13.dp.toPx(); var moved = false; val sx = d.position.x; try { val drag = awaitHorizontalTouchSlopOrCancellation(d.id) { c, _ -> c.consume(); moved = true; set(c.position.x - m, size.width - 2 * m) }; if (drag != null) horizontalDrag(drag.id) { it.consume(); set(it.position.x - m, size.width - 2 * m) } else if (!moved && currentEvent.changes.none { it.pressed }) set(sx - m, size.width - 2 * m) } finally { held = false; done() } } })
        .drawBehind { val m = 13.dp.toPx(); val w = size.width - 2 * m; val y = size.height / 2; val t = 5.dp.toPx(); drawRoundRect(o.p.edge.copy(alpha = maxOf(o.p.edge.alpha, .2f)), Offset(m, y - t / 2), Size(w, t), CornerRadius(t)); val z = if (range.start < 0) -range.start / span else 0f; drawRoundRect(o.p.accent, Offset(m + w * minOf(f, z), y - t / 2), Size(w * kotlin.math.abs(f - z), t), CornerRadius(t)); val r = 11.dp.toPx() + 3.dp.toPx() * grow; val c = Offset(m + w * f, y); drawCircle(Color.Black.copy(alpha = .22f), r + 1.5.dp.toPx(), c + Offset(0f, 1.5.dp.toPx())); drawCircle(Color.White, r, c); drawCircle(o.p.accent.copy(alpha = .28f * grow), r * .55f, c) })
}
@Composable fun SlideRow(title: String, value: Float, range: ClosedFloatingPointRange<Float> = 0f..1f, show: (Float) -> String = { "${Math.round(it * 100)}%" }, steps: Int = 0, enabled: Boolean = true, onDone: () -> Unit = {}, onChange: (Float) -> Unit) = Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) { Row { Txt(title, modifier = Modifier.weight(1f), color = if (enabled) omni.p.ink else omni.p.ink2); Txt(show(value), Type.detail.copy(fontSize = 15.sp), omni.p.ink2) }; Slide(value, range, steps = steps, label = title, enabled = enabled, onDone = onDone, onChange = onChange) }

/** The shape every file wears: a sheet with one large corner, in its family's colour. */
@Composable fun FileTile(f: Format?, dir: Boolean = false, selected: Boolean = false, w: Dp = 42.dp, h: Dp = 50.dp, label: String? = null, modifier: Modifier = Modifier) { val p = omni.p; val c = f?.let { p.family(it.family) } ?: p.ink2; val on by animateFloatAsState(if (selected) 1f else 0f, omni.press(), label = "tile"); val s = w.value / 42f
    Box(modifier.size(w, h).background(lerp(c.copy(alpha = .18f), p.accent, on), RoundedCornerShape((5 * s).dp, (13 * s).dp, (8 * s).dp, (8 * s).dp)), Alignment.Center) { if (on > .5f) Glyph(Ic.check, size = w * .56f, tint = p.onAccent, modifier = Modifier.graphicsLayer { scaleX = on; scaleY = on }) else if (dir) Glyph(Ic.folder, size = w * .56f, tint = p.ink) else Text((label ?: f?.label ?: "FILE").take(5), color = c, style = Type.ext.copy(fontSize = (if ((label ?: f?.label ?: "").length > 4) 11.5f else 13.5f).times(s).coerceAtMost(30f).sp), maxLines = 1) } }

@Composable fun Star(on: Boolean, name: String, onClick: () -> Unit) { val p = omni.p; val h = LocalHaptics.current; val k by animateFloatAsState(if (on) 1f else 0f, spring(.35f, 500f), label = "star"); Box(Modifier.size(44.dp).press(label = if (on) "Remove star" else "Add star") { h.select(Haptics.Group.FILES); onClick() }.drawBehind { if (k > .02f) { val c = p.family(Family.ARCHIVE); drawCircle(c.copy(alpha = .22f * (1 - k).coerceIn(0f, 1f) * 4f), size.minDimension / 2 * k) } }, Alignment.Center) { Glyph(Ic.star, if (on) "$name is starred" else "Star $name", 20.dp, if (on) p.family(Family.ARCHIVE) else p.ink2, Modifier.graphicsLayer { val s = 1f + .25f * kotlin.math.sin(k * Math.PI).toFloat(); scaleX = s; scaleY = s; rotationZ = 72f * k }) } }

@Composable fun Section(t: String, modifier: Modifier = Modifier, action: String? = null, onAction: () -> Unit = {}) = Row(modifier.fillMaxWidth().heightIn(min = 36.dp), verticalAlignment = Alignment.CenterVertically) { Txt(t, Type.section, modifier = Modifier.weight(1f).semantics { heading() }); action?.let { Txt(it, Type.detail.copy(fontSize = 14.sp), omni.p.ink2, Modifier.press(onClick = onAction).padding(8.dp)) } }

@Composable fun Field(value: String, onChange: (String) -> Unit, hint: String, modifier: Modifier = Modifier, icon: ImageVector? = null, password: Boolean = false, number: Boolean = false, lines: Int = 1, focus: Boolean = false, select: Int = 0, done: () -> Unit = {}) { val p = omni.p; var held by remember { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(value, androidx.compose.ui.text.TextRange(if (select > 0) 0 else value.length, if (select > 0) minOf(select, value.length) else value.length))) }; if (held.text != value) held = androidx.compose.ui.text.input.TextFieldValue(value, androidx.compose.ui.text.TextRange(value.length)); val fr = remember { FocusRequester() }; if (focus) LaunchedEffect(Unit) { fr.requestFocus() }
    Row(modifier.fillMaxWidth().heightIn(min = 52.dp).panel(if (lines > 1) 20.dp else 26.dp).padding(horizontal = 18.dp, vertical = 8.dp), Arrangement.spacedBy(11.dp), Alignment.CenterVertically) { icon?.let { Glyph(it, tint = p.ink2) }
        BasicTextField(held, { n -> val old = held.text; held = n; if (n.text != old) onChange(n.text) }, Modifier.weight(1f).focusRequester(fr).semantics { contentDescription = hint }, textStyle = Type.body.copy(color = p.ink), cursorBrush = SolidColor(p.accent), singleLine = lines == 1, minLines = lines, visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None, keyboardOptions = KeyboardOptions(keyboardType = if (password) KeyboardType.Password else if (number) KeyboardType.Decimal else KeyboardType.Text, imeAction = if (lines > 1) ImeAction.Default else ImeAction.Done), keyboardActions = KeyboardActions { done() }) { inner -> Box(contentAlignment = Alignment.CenterStart) { if (value.isEmpty()) Txt(hint, color = p.ink2, lines = 1); inner() } }
        if (value.isNotEmpty() && lines == 1) Box(Modifier.size(32.dp).press { onChange("") }, Alignment.Center) { Glyph(Ic.close, "Clear", 17.dp, p.ink2) } } }

/** The sheets that are open, drawn by the app's root over everything else. They share its window, which is what lets them bend the page beneath. */
class SheetHost { internal val open = mutableStateListOf<Pane>(); val any get() = open.isNotEmpty() }
internal class Pane { var title by mutableStateOf<String?>(null); var full by mutableStateOf(false); var close by mutableStateOf<() -> Unit>({}); var body by mutableStateOf<(@Composable ColumnScope.() -> Unit)?>(null); var leaving by mutableStateOf(false); var tall = 0 }
val LocalSheets = staticCompositionLocalOf<SheetHost> { error("No sheet host") }

/** A bottom sheet of thick liquid glass, used for menus, forms and questions alike. */
@Composable fun Sheet(title: String?, onClose: () -> Unit, full: Boolean = false, content: @Composable ColumnScope.() -> Unit) { val host = LocalSheets.current; val h = LocalHaptics.current; val me = remember { Pane() }; val keys = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    SideEffect { me.title = title; me.full = full; me.close = onClose; me.body = content }
    DisposableEffect(Unit) { keys?.hide(); host.open.add(me); h.sheet(true); onDispose { me.leaving = true; me.body = null } } }

@Composable fun Sheets(host: SheetHost) = host.open.toList().forEach { p -> key(p) { PaneView(p, p === host.open.lastOrNull { !it.leaving }) { host.open.remove(p) } } }
@Composable private fun PaneView(p: Pane, top: Boolean, gone: () -> Unit) { val o = omni; val h = LocalHaptics.current; val scope = rememberCoroutineScope(); val y = remember { Animatable(1f) }; var drag by remember { mutableFloatStateOf(0f) }; var past by remember { mutableStateOf(false) }; val dens = androidx.compose.ui.platform.LocalDensity.current; var tall by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { y.animateTo(0f, o.open()) }
    // Once its owner has moved on, only the empty pane slides away: its contents may no longer exist.
    LaunchedEffect(p.leaving) { if (p.leaving) { h.sheet(false); y.animateTo(1f, tween(o.ms(170))); gone() } }
    fun dismiss() { if (!p.leaving) p.close() }
    fun move(d: Float) { drag = (drag + d).coerceAtLeast(0f); val now = drag > minOf(tall * .3f, with(dens) { 150.dp.toPx() }); if (now != past) { past = now; h.edge() } }
    fun settle(v: Float) { if (past || v > 1800f) dismiss() else scope.launch { animate(drag, 0f, animationSpec = o.press()) { x, _ -> drag = x } }; past = false }
    androidx.activity.compose.BackHandler(top) { dismiss() }
    val scroll = remember { object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset = if (drag > 0f && available.y < 0f) { val u = maxOf(available.y, -drag); move(u); Offset(0f, u) } else Offset.Zero
        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset = if (available.y > 0f && source == NestedScrollSource.UserInput) { move(available.y); Offset(0f, available.y) } else Offset.Zero
        override suspend fun onPreFling(available: Velocity): Velocity = if (drag > 0f) { settle(available.y); available } else Velocity.Zero } }
    val hold = rememberDraggableState { move(it) }
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().drawBehind { drawRect(Color.Black.copy(alpha = (if (o.p.dark) .46f else .30f) * (1f - y.value).coerceIn(0f, 1f))) }.semantics { contentDescription = "Close"; onClick { dismiss(); true } }.pointerInput(Unit) { detectTapGestures { dismiss() } })
        Box(Modifier.fillMaxSize().statusBarsPadding().imePadding(), Alignment.BottomCenter) {
            Column(Modifier.offset { IntOffset(0, (y.value * (tall + 80) + drag).toInt()) }.navigationBarsPadding().padding(horizontal = 8.dp, vertical = 8.dp).widthIn(max = 620.dp).fillMaxWidth().then(if (p.full) Modifier.fillMaxHeight(.94f) else Modifier).onSizeChanged { if (!p.leaving) { tall = it.height; p.tall = it.height } }
                .liquidGlass(o.radius(34), true).clip(RoundedCornerShape(o.radius(34))).pointerInput(Unit) { detectTapGestures { } }.semantics { paneTitle = p.title ?: "Menu"; isTraversalGroup = true }.nestedScroll(scroll)) {
                val b = p.body; if (b == null) Spacer(Modifier.height(with(dens) { p.tall.toDp() })) else {
                    Box(Modifier.fillMaxWidth().draggable(hold, Orientation.Vertical, onDragStopped = { settle(it) }).padding(top = 10.dp, bottom = 8.dp), Alignment.Center) { Box(Modifier.size(38.dp, 4.dp).background(o.p.ink2.copy(alpha = .55f), RoundedCornerShape(50))) }
                    p.title?.let { Txt(it, Type.section.copy(fontSize = 21.sp), modifier = Modifier.fillMaxWidth().draggable(hold, Orientation.Vertical, onDragStopped = { settle(it) }).padding(start = 22.dp, end = 22.dp, top = 4.dp, bottom = 12.dp).semantics { heading() }) }; b() } } } } }
@Composable fun MenuRow(text: String, icon: ImageVector, note: String? = null, color: Color = omni.p.ink, enabled: Boolean = true, onClick: () -> Unit) { val h = LocalHaptics.current; Row(Modifier.fillMaxWidth().heightIn(min = 54.dp).alpha(if (enabled) 1f else .45f).press(enabled) { h.tick(); onClick() }.padding(horizontal = 22.dp, vertical = 7.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) { Glyph(icon, tint = color); Column(Modifier.weight(1f)) { Txt(text, color = color); note?.let { Txt(it, Type.detail, omni.p.ink2) } } } }
@Composable fun Ask(title: String, body: String, yes: String, danger: Boolean = false, onNo: () -> Unit, onYes: () -> Unit) = Sheet(title, onNo) { Txt(body, color = omni.p.ink2, modifier = Modifier.padding(horizontal = 22.dp)); Row(Modifier.padding(22.dp), Arrangement.spacedBy(12.dp)) { Quiet("Cancel", Modifier.weight(1f), height = 52.dp, onClick = onNo); if (danger) Quiet(yes, Modifier.weight(1f), color = omni.p.danger, height = 52.dp, onClick = onYes) else Primary(yes, Modifier.weight(1f), onClick = onYes) } }
@Composable fun Prompt(title: String, start: String, hint: String, yes: String, password: Boolean = false, note: String? = null, select: Int = 0, onNo: () -> Unit, onYes: (String) -> Unit) { var v by remember { mutableStateOf(start) }; Sheet(title, onNo) { Column(Modifier.padding(horizontal = 22.dp).padding(bottom = 22.dp), Arrangement.spacedBy(14.dp)) { note?.let { Txt(it, color = omni.p.ink2) }; Field(v, { v = it }, hint, password = password, focus = true, select = select) { if (v.isNotBlank()) onYes(v) }; Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { Quiet("Cancel", Modifier.weight(1f), height = 52.dp, onClick = onNo); Primary(yes, Modifier.weight(1f), enabled = v.isNotBlank()) { onYes(v) } } } } }

@Composable fun Empty(icon: ImageVector, title: String, note: String, modifier: Modifier = Modifier, action: String? = null, onAction: () -> Unit = {}) = Column(modifier.fillMaxWidth().padding(28.dp), Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally) { val y = remember { Animatable(1f) }; val k = omni.motion; LaunchedEffect(Unit) { y.animateTo(0f, spring(.35f, 60f)) }; Box(Modifier.graphicsLayer { translationY = y.value * 14.dp.toPx() * k }.size(84.dp).panel(28.dp), Alignment.Center) { Glyph(icon, size = 36.dp, tint = omni.p.ink2) }; Spacer(Modifier.height(4.dp)); Txt(title, Type.section, align = TextAlign.Center); Txt(note, color = omni.p.ink2, align = TextAlign.Center); action?.let { Spacer(Modifier.height(4.dp)); Primary(it, onClick = onAction) } }
@Composable fun Broken(message: String, modifier: Modifier = Modifier, action: String? = null, onAction: () -> Unit = {}) = Empty(Ic.info, "This didn't work", message, modifier, action, onAction)
@Composable fun Loading(text: String = "Opening", modifier: Modifier = Modifier) { val o = omni; val t = rememberInfiniteTransition(label = "load"); val a by t.animateFloat(0f, 360f, infiniteRepeatable(tween(1100, easing = LinearEasing)), label = "load"); Column(modifier.fillMaxSize(), Arrangement.spacedBy(14.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) { Box(Modifier.size(44.dp).graphicsLayer { rotationZ = a }.drawBehind { val w = 4.dp.toPx(); drawArc(o.p.edge, 0f, 360f, false, style = androidx.compose.ui.graphics.drawscope.Stroke(w)); drawArc(o.p.accent, 0f, 90f, false, style = androidx.compose.ui.graphics.drawscope.Stroke(w, cap = StrokeCap.Round)) }); Txt(text, color = o.p.ink2) } }
@Composable fun Skeleton(modifier: Modifier, r: Dp = 14.dp) { val o = omni; val t = rememberInfiniteTransition(label = "sk"); val a by t.animateFloat(.35f, .9f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "sk"); Box(modifier.alpha(a).background(o.p.panel, RoundedCornerShape(r))) }
@Composable fun Ring(f: Float?, color: Color, size: Dp = 42.dp) { val o = omni; val v by animateFloatAsState(f ?: 0f, tween(o.ms(300)), label = "ring"); val t = rememberInfiniteTransition(label = "ring"); val a by t.animateFloat(0f, 360f, infiniteRepeatable(tween(1200, easing = LinearEasing)), label = "ring"); Box(Modifier.size(size).drawBehind { val w = 4.dp.toPx(); val st = androidx.compose.ui.graphics.drawscope.Stroke(w, cap = StrokeCap.Round); val tl = Offset(w / 2, w / 2); val sz = Size(this.size.width - w, this.size.height - w); drawArc(o.p.edge.copy(alpha = maxOf(.18f, o.p.edge.alpha)), 0f, 360f, false, tl, sz, style = st); if (f == null) drawArc(color, a, 80f, false, tl, sz, style = st) else drawArc(color, -90f, 360f * v, false, tl, sz, style = st) }) }

data class Tool(val id: String, val name: String, val icon: ImageVector)
/** The editor dock: floating glass with an options strip that changes with the tool. */
@Composable fun Dock(tools: List<Tool>, value: String?, modifier: Modifier = Modifier, onPick: (String) -> Unit, options: (@Composable ColumnScope.(String) -> Unit)? = null) { val o = omni; val h = LocalHaptics.current
    Column(modifier.navigationBarsPadding().padding(horizontal = 12.dp, vertical = 10.dp).widthIn(max = 640.dp).fillMaxWidth().liquidGlass(o.radius(30)).padding(8.dp)) {
        if (options != null) AnimatedContent(value ?: "", transitionSpec = { (fadeIn(tween(o.ms(180))) togetherWith fadeOut(tween(o.ms(90)))).using(SizeTransform(false) { _, _ -> o.glide() }) }, label = "opts") { v -> Column(Modifier.fillMaxWidth()) { options(v) } }
        ScrollRow(tools, 2.dp) { t -> val on = t.id == value; val bg by animateColorAsState(if (on) o.p.accent else Color.Transparent, o.glide(), label = "dock"); val fg by animateColorAsState(if (on) o.p.onAccent else o.p.ink, label = "dock"); Column(Modifier.widthIn(min = 62.dp).height(58.dp).semantics { selected = on }.press(role = Role.Tab) { h.select(); onPick(t.id) }.background(bg, RoundedCornerShape(o.radius(22))).padding(horizontal = 6.dp), Arrangement.spacedBy(4.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) { Glyph(t.icon, tint = fg); Text(t.name, color = fg, style = Type.label, maxLines = 1) } } } }

@Composable fun EditorBar(title: String, detail: String, modifier: Modifier = Modifier, onBack: () -> Unit, undo: (() -> Unit)? = null, redo: (() -> Unit)? = null, canUndo: Boolean = false, canRedo: Boolean = false, save: String? = null, saving: Boolean = false, onSave: () -> Unit = {}, more: (() -> Unit)? = null) = Row(modifier.statusBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp).fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { val o = omni; val h = LocalHaptics.current
    RoundGlass(Ic.back, "Back", true, 50.dp, onClick = onBack)
    // On a phone the unsaved state needs the room, and the name was on screen before the first change.
    if (save != null && androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp < 480) Spacer(Modifier.weight(1f)) else Column(Modifier.weight(1f).height(50.dp).liquidGlass(25.dp).padding(horizontal = 15.dp), Arrangement.Center) { Txt(title, Type.name.copy(fontSize = 15.sp, lineHeight = 18.sp), lines = 1); if (detail.isNotEmpty()) Txt(detail, Type.detail.copy(fontSize = 12.sp, lineHeight = 15.sp), if (o.p.dark) o.p.ink.copy(alpha = .78f) else o.p.ink2, lines = 1) }
    if (undo != null || more != null) Row(Modifier.height(50.dp).liquidGlass(25.dp).padding(horizontal = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        @Composable fun b(i: ImageVector, d: String, on: Boolean, f: () -> Unit) = Box(Modifier.size(40.dp, 48.dp).alpha(if (on) 1f else .38f).press(on) { h.tick(Haptics.Group.EDIT); f() }, Alignment.Center) { Glyph(i, d) }
        undo?.let { b(Ic.undo, "Undo", canUndo, it) }; redo?.let { b(Ic.redo, "Redo", canRedo, it) }; more?.let { b(Ic.more, "More", true, it) } }
    save?.let { if (saving) Box(Modifier.size(50.dp).liquidGlass(25.dp), Alignment.Center) { Ring(null, o.p.accent, 26.dp) } else Primary(it, height = 50.dp, onClick = onSave) } }

val Swatches = listOf(0xFF16181C, 0xFFFFFFFF, 0xFFE5281E, 0xFFF27A1A, 0xFFFFD02E, 0xFF22A05B, 0xFF1F7AE0, 0xFF6B3FD4, 0xFFE0459B, 0xFF7A4A26).map { it.toInt() }
val Highlights = listOf(0xFFFFE14D, 0xFF9BEA9F, 0xFF9CD0FF, 0xFFFFA8CD, 0xFFFFC27D).map { it.toInt() }
@Composable fun Inks(value: Int?, colors: List<Int> = Swatches, modifier: Modifier = Modifier, none: Boolean = false, onPick: (Int?) -> Unit) { val p = omni.p; val h = LocalHaptics.current; LazyRow(modifier, horizontalArrangement = Arrangement.spacedBy(2.dp)) { if (none) item { Box(Modifier.size(42.dp).press { h.tick(Haptics.Group.EDIT); onPick(null) }, Alignment.Center) { Glyph(Ic.close, "No colour", 20.dp, if (value == null) p.accent else p.ink2) } }
    items(colors) { c -> val on = value == c; val k by animateFloatAsState(if (on) 1f else 0f, omni.press(), label = "ink"); Box(Modifier.size(42.dp).semantics { selected = on; contentDescription = "Colour #%06X".format(c and 0xffffff) }.press { h.tick(Haptics.Group.EDIT); onPick(c) }.drawBehind { val r = 13.dp.toPx(); drawCircle(Color(c), r); drawCircle(p.ink.copy(alpha = .22f), r, style = androidx.compose.ui.graphics.drawscope.Stroke(1f)); if (k > 0) drawCircle(p.ink, r + 4.dp.toPx() * k, style = androidx.compose.ui.graphics.drawscope.Stroke(2.2.dp.toPx() * k)) }) } } }

/** Hue, saturation and brightness, for custom accents and backgrounds. */
@Composable fun ColorMixer(start: Int, onPick: (Int) -> Unit) { val hsv = remember { FloatArray(3).also { android.graphics.Color.colorToHSV(start, it) } }; var a by remember { mutableFloatStateOf(hsv[0]) }; var s by remember { mutableFloatStateOf(hsv[1]) }; var v by remember { mutableFloatStateOf(hsv[2]) }; fun c() = android.graphics.Color.HSVToColor(floatArrayOf(a, s, v))
    Column { Box(Modifier.padding(horizontal = 16.dp).fillMaxWidth().height(56.dp).background(Color(c()), RoundedCornerShape(18.dp)).border(1.dp, omni.p.edge, RoundedCornerShape(18.dp))); SlideRow("Hue", a, 0f..360f, { "${it.toInt()}°" }) { a = it; onPick(c()) }; SlideRow("Saturation", s) { s = it; onPick(c()) }; SlideRow("Brightness", v) { v = it; onPick(c()) } } }

/** A full screen on the light table, with a backdrop that floating glass can bend. */
@Composable fun Table(modifier: Modifier = Modifier, under: @Composable BoxScope.() -> Unit, over: @Composable BoxScope.() -> Unit = {}) { val b = rememberBackdrop(); val p = omni.p
    Box(modifier.fillMaxSize()) { Box(Modifier.fillMaxSize().backdropSource(b).lightTable(p), content = under); TopFade(); CompositionLocalProvider(LocalBackdrop provides b) { over() } } }
/** Keeps the clock and battery readable when content scrolls beneath them. */
@Composable private fun BoxScope.TopFade() { val p = omni.p; val h = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 10.dp; Box(Modifier.align(Alignment.TopCenter).fillMaxWidth().height(h).background(Brush.verticalGradient(0f to p.bg.copy(alpha = .94f), .62f to p.bg.copy(alpha = .8f), 1f to p.bg.copy(alpha = 0f)))) }
