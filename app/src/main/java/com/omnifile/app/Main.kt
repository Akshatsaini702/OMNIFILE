package com.omnifile.app

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.VideoFrameDecoder
import com.omnifile.app.data.*
import com.omnifile.app.design.*
import com.omnifile.app.ui.*
import com.omnifile.app.work.Tasks
import com.omnifile.engine.*
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.HiltAndroidApp
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

@HiltAndroidApp class App : Application(), ImageLoaderFactory {
    @Inject lateinit var files: FileRepo
    private val started = System.currentTimeMillis()
    override fun onCreate() { super.onCreate(); CoroutineScope(SupervisorJob() + Dispatchers.IO).launch { runCatching { files.sweep(started) } }; Pdf.init(this); System.setProperty("java.io.tmpdir", cacheDir.path) }
    override fun newImageLoader() = ImageLoader.Builder(this).components { add(VideoFrameDecoder.Factory()); add(ThumbFetcher.Factory(this@App)) }.crossfade(160).build()
}
@Module @InstallIn(SingletonComponent::class) object AppModule { @Provides @Singleton fun haptics(@ApplicationContext c: android.content.Context) = Haptics(c) }

/** App-wide state: what is open, what is selected, and the way to every repository. */
/** A question about what a new file should be called. */
class NameAsk(val base: String, val ext: String, val answer: CompletableDeferred<String?> = CompletableDeferred())
@HiltViewModel class AppVm @Inject constructor(val files: FileRepo, val tasks: Tasks, val prefs: PrefStore, val recents: RecentDao, val haptics: Haptics) : ViewModel() {
    val recent = recents.all().map { l -> withContext(Dispatchers.IO) { l.filter { File(it.path).exists() } } }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val work = tasks.all.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    var picked by mutableStateOf<List<JobInput>>(emptyList())
    var toast by mutableStateOf<String?>(null)
    /** Opens a screen. A request made before the first screen exists waits for it, so a slow start never swallows a file opened from another app. */
    val go: (String) -> Unit = { r -> way?.invoke(r) ?: run { early = r } }
    private var early: String? = null; private var way: ((String) -> Unit)? = null
    fun ready(w: ((String) -> Unit)?) { way = w; if (w != null) early?.let { early = null; w(it) } }
    var busy by mutableStateOf<String?>(null)
    init { viewModelScope.launch { prefs.state.filterNotNull().collect { haptics.prefs = it } }; viewModelScope.launch { delay(1500); tasks.recover() } }
    /** Runs something that can fail and says why in plain words when it does. */
    fun attempt(label: String? = null, b: suspend () -> Unit) = viewModelScope.launch { busy = label; try { b() } catch (e: CancellationException) { throw e } catch (e: Throwable) { haptics.failed(); toast = if (e is EngineException || e is NeedsPassword) e.message else "Something went wrong: ${e.message ?: e.javaClass.simpleName}"; android.util.Log.w("OmniFile", e) } finally { busy = null } }
    var naming by mutableStateOf<NameAsk?>(null); private set
    /** Asks what to call a new file, starting from a sensible name. Returns it with its ending, or null when the person changed their mind. */
    suspend fun name(base: String, ext: String): String? { naming?.answer?.complete(null); val q = NameAsk(base, ext); naming = q; return try { q.answer.await() } finally { if (naming === q) naming = null } }
    /** Asks for a name, then makes a new file in Download/OmniFile with it. */
    fun make(label: String?, base: String, ext: String, b: suspend (File) -> Unit) = viewModelScope.launch { val n = name(base, ext) ?: return@launch; attempt(label) { val x = Names.free(files.outDir, n.removeSuffix(".$ext"), ext); b(x); files.scan(listOf(x)); haptics.done() } }
    fun openUri(u: Uri) = attempt("Opening") { val f = files.import(u); open(f) }
    fun open(f: File) { haptics.select(Haptics.Group.FILES); go("open/" + Uri.encode(f.path)) }
    fun tool(id: String, inputs: List<File> = emptyList()) { picked = inputs.map { JobInput(it.path, it.name) }; go("tool/$id") }
    fun set(f: (Prefs) -> Prefs) = prefs.update(f)
}
val LocalApp = staticCompositionLocalOf<AppVm> { error("App missing") }
val LocalShared = compositionLocalOf<SharedTransitionScope?> { null }
val LocalAnim = compositionLocalOf<AnimatedVisibilityScope?> { null }
/** Lets a file card grow into its viewer and shrink back. */
@Composable fun Modifier.shared(key: String): Modifier { val s = LocalShared.current; val a = LocalAnim.current; val o = omni; if (s == null || a == null || o.motion < .05f) return this; return with(s) { this@shared.sharedBounds(rememberSharedContentState(key), a, boundsTransform = { _, _ -> o.open() }, resizeMode = SharedTransitionScope.ResizeMode.RemeasureToBounds) } }

@AndroidEntryPoint class MainActivity : ComponentActivity() {
    private val vm: AppVm by viewModels()
    override fun onCreate(s: Bundle?) {
        super.onCreate(s); enableEdgeToEdge()
        setContent { val prefs by vm.prefs.state.collectAsStateWithLifecycle(); val p = prefs ?: return@setContent; val dark = p.palette(androidx.compose.foundation.isSystemInDarkTheme()).dark
            LaunchedEffect(dark) { val st = if (dark) SystemBarStyle.dark(0) else SystemBarStyle.light(0, 0); enableEdgeToEdge(st, st); if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false }
            OmniTheme(p) { CompositionLocalProvider(LocalApp provides vm, LocalHaptics provides vm.haptics) { Root(vm) } } }
        if (s == null) handle(intent)
    }
    override fun onNewIntent(i: Intent) { super.onNewIntent(i); handle(i) }
    override fun onStart() { super.onStart(); visible = true }
    override fun onStop() { visible = false; super.onStop() }
    private fun handle(i: Intent?) { val many = if (i?.action == Intent.ACTION_SEND_MULTIPLE) @Suppress("DEPRECATION") i.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM) else null
        when { many != null -> vm.attempt("Opening") { vm.picked = many.map { u -> vm.files.import(u).let { JobInput(it.path, it.name) } }; vm.go("tool/convert") }
            i?.action == Intent.ACTION_VIEW && i.data != null -> vm.viewModelScope.launch { vm.openUri(i.data!!) }
            i?.action == Intent.ACTION_SEND -> @Suppress("DEPRECATION") i.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)?.let { u -> vm.viewModelScope.launch { vm.openUri(u) } }
            i?.getStringExtra("screen") in SCREENS -> vm.viewModelScope.launch { vm.go(i!!.getStringExtra("screen")!!) } } }
    companion object { @Volatile var visible = false }
}

private val TABS = listOf("home", "files", "tools", "activity")
/** Screens another app or a notification may ask for. Nothing here opens a file or starts work. */
private val SCREENS = TABS + "settings"
@Composable private fun Root(vm: AppVm) {
    val nav = rememberNavController(); val o = omni
    val sheets = remember { SheetHost() }; val under = rememberBackdrop()
    LaunchedEffect(nav) { val trail = ArrayList<String>(); nav.currentBackStackEntryFlow.collect { e -> val i = trail.indexOf(e.id); if (i >= 0 && i < trail.lastIndex) { vm.haptics.back(); while (trail.size > i + 1) trail.removeAt(trail.lastIndex) } else if (i < 0) trail.add(e.id) } }
    DisposableEffect(nav) { onDispose { vm.ready(null) } }; LaunchedEffect(nav) { nav.currentBackStackEntryFlow.first(); vm.ready { r -> if (r in TABS) nav.tab(r) else nav.navigate(r) { launchSingleTop = true } } }
    CompositionLocalProvider(LocalSheets provides sheets) {
    SharedTransitionLayout(Modifier.backdropSource(under) { sheets.any || vm.busy != null || vm.toast != null }.then(if (sheets.any) Modifier.clearAndSetSemantics { } else Modifier)) { CompositionLocalProvider(LocalShared provides this) {
        NavHost(nav, "home", Modifier.fillMaxSize(), enterTransition = { if (tabs(initialState.destination.route, targetState.destination.route)) fadeIn(tween(o.ms(220))) else fadeIn(tween(o.ms(260))) + slideInHorizontally(o.open()) { (it * .12f * o.motion).toInt() } + scaleIn(o.open(), 1f - .05f * o.motion) }, exitTransition = { fadeOut(tween(o.ms(160))) + scaleOut(o.open(), 1f - .03f * o.motion) }, popEnterTransition = { fadeIn(tween(o.ms(240))) + scaleIn(o.open(), 1f - .03f * o.motion) }, popExitTransition = { fadeOut(tween(o.ms(180))) + slideOutHorizontally(o.open()) { (it * .12f * o.motion).toInt() } + scaleOut(o.open(), 1f - .05f * o.motion) }) {
            @Composable fun Scoped(a: AnimatedVisibilityScope, c: @Composable () -> Unit) = CompositionLocalProvider(LocalAnim provides a, content = c)
            composable("home") { Scoped(this) { HomeScreen(vm) } }
            composable("files") { Scoped(this) { FilesScreen(vm, null) } }
            composable("browse/{fam}") { e -> Scoped(this) { FilesScreen(vm, Family.valueOf(e.arguments!!.getString("fam")!!)) } }
            composable("tools") { Scoped(this) { ToolsScreen(vm) } }
            composable("activity") { Scoped(this) { ActivityScreen(vm) } }
            composable("settings") { SettingsScreen(vm) { nav.popBackStack() } }
            composable("tool/{id}") { e -> ToolScreen(vm, e.arguments!!.getString("id")!!) { nav.popBackStack() } }
            composable("open/{path}", listOf(navArgument("path") { type = NavType.StringType })) { e -> Scoped(this) { OpenScreen(vm, File(e.arguments!!.getString("path")!!)) { nav.popBackStack() } } }
        }
    } }
    CompositionLocalProvider(LocalBackdrop provides under) {
    Sheets(sheets)
    vm.naming?.let { q -> key(q) { Prompt("Name the file", q.base, "File name", "Save", select = q.base.length, note = if (q.ext.isEmpty()) null else "It will end in .${q.ext}", onNo = { q.answer.complete(null) }) { v -> val n = Names.typed(v, q.ext); if (n == null) vm.toast = "Type a name with at least one letter or number." else q.answer.complete(if (q.ext.isEmpty()) n else "$n.${q.ext}") } } }
    vm.busy?.let { Box(Modifier.fillMaxSize(), Alignment.Center) { Box(Modifier.size(170.dp, 130.dp).liquidGlass(28.dp, true)) { Loading(it) } } }
    vm.toast?.let { m -> val am = androidx.compose.ui.platform.LocalAccessibilityManager.current; LaunchedEffect(m) { val t = 3200L + m.length * 40L; delay(am?.calculateRecommendedTimeoutMillis(t, containsText = true) ?: t); vm.toast = null } }
    Box(Modifier.fillMaxSize().padding(horizontal = 20.dp).statusBarsPadding().padding(top = 10.dp), Alignment.TopCenter) { AnimatedVisibility(vm.toast != null, enter = slideInVertically(o.open()) { -it * 2 } + fadeIn(), exit = slideOutVertically { -it * 2 } + fadeOut()) { var last by remember { mutableStateOf("") }; vm.toast?.let { last = it }; Box(Modifier.widthIn(max = 520.dp).semantics { liveRegion = androidx.compose.ui.semantics.LiveRegionMode.Polite }.liquidGlass(24.dp, true).press { vm.toast = null }.padding(horizontal = 20.dp, vertical = 14.dp)) { Txt(last, Type.name.copy(fontSize = androidx.compose.ui.unit.TextUnit(15f, androidx.compose.ui.unit.TextUnitType.Sp))) } } }
    } }
}
private fun tabs(a: String?, b: String?) = a in TABS && b in TABS
private fun NavHostController.tab(r: String) = if (r == "home") popBackStack("home", false) else navigate(r) { popUpTo("home") { saveState = true }; launchSingleTop = true; restoreState = true }
