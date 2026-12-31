package com.omnifile.uitest

import android.graphics.Point
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters
import java.io.File
import java.util.regex.Pattern

@RunWith(AndroidJUnit4::class) @FixMethodOrder(MethodSorters.NAME_ASCENDING)
class AppTest {
    private val inst = InstrumentationRegistry.getInstrumentation(); private val d = UiDevice.getInstance(inst); private val pkg = "com.omnifile.app"
    private val shots = "/sdcard/Download/shots"; private val dir = "/sdcard/Download/Samples"
    private fun sh(c: String) = d.executeShellCommand(c)
    /** UiAutomation's own screenshots hang on a software GPU, so the shell takes them. */
    private fun shot(n: String) { sh("screencap -p $shots/${n.replace(' ', '_')}.png") }
    private fun note(n: String, t: String) { File(inst.targetContext.getExternalFilesDir(null), n).writeText(t); android.util.Log.i("TestRunner", "$n: " + t.replace('\n', ' ')) }
    /** Android keeps a copy of the screen's text for tests, and that copy can go stale. This asks the app again and logs when the copy was wrong. */
    private fun look(t: String): UiObject2? = runCatching { d.findObject(By.text(t)) ?: d.findObject(By.desc(t)) }.getOrNull()
    private fun find(t: String): UiObject2? {
        look(t)?.let { return it }
        if (android.os.Build.VERSION.SDK_INT >= 34) inst.uiAutomation.clearCache()
        val again = look(t); if (again != null) android.util.Log.i("TestRunner", "stale copy: $t was there after asking the app again")
        return again
    }
    private fun fresh() { if (android.os.Build.VERSION.SDK_INT >= 34) inst.uiAutomation.clearCache() }
    private fun all(t: String): List<UiObject2> { fresh(); return d.findObjects(By.text(t)) }
    private fun nap(ms: Long) = Thread.sleep(ms)
    private fun alive(what: String) { val c = sh("logcat -b crash -d"); assertFalse("$what crashed:\n" + c.take(3500), pkg in c); if (d.hasObject(By.textContains("isn't responding"))) { shot("anr_${what.take(20)}"); find("Wait")?.click() } }
    private fun seen() = runCatching { fresh(); d.findObjects(By.pkg(pkg)).mapNotNull { o -> runCatching { (o.text ?: o.contentDescription)?.let { "$it ${o.visibleBounds.toShortString()}" } }.getOrNull() }.joinToString("; ").take(3000) }.getOrDefault("?")
    private fun by(t: String): BySelector = By.text(t)
    private fun has(t: String, ms: Long = 6000) = d.wait(Until.hasObject(By.text(t)), ms) == true || d.hasObject(By.desc(t))
    private fun tap(t: String, ms: Long = 8000) { val end = System.currentTimeMillis() + ms; while (System.currentTimeMillis() < end) { val o = find(t); if (o != null && runCatching { o.click() }.isSuccess) { nap(450); return }; nap(150) }; shot("missing_" + t.filter { it.isLetterOrDigit() }); alive(t); fail("\"$t\" was not on the screen. " + seen()) }
    /** Taps something in a row that scrolls sideways, at height [y]. */
    private fun shown(t: String) = find(t)?.let { runCatching { it.visibleBounds.let { b -> b.width() > 20 && b.left >= 0 && b.right <= d.displayWidth } }.getOrDefault(false) } == true
    private fun slide(t: String, y: Float = .93f) { repeat(14) { i -> if (shown(t)) { tap(t); nap(900); return }; if (i < 6) drag(.8f, y, .4f, y, 60) else drag(.3f, y, .8f, y, 60) }; shot("missing_" + t.filter { it.isLetterOrDigit() }); alive(t); fail("\"$t\" was not in the row. " + seen()) }
    private fun ready() { nap(500); d.wait(Until.gone(By.text("Opening")), 15000); nap(1200) }
    private fun wait(t: Pattern, ms: Long): UiObject2 {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) { d.wait(Until.findObject(By.text(t)), 2000)?.let { return it }; if (android.os.Build.VERSION.SDK_INT >= 34) inst.uiAutomation.clearCache() }
        shot("timeout"); alive("$t"); throw AssertionError("$t did not appear. " + seen())
    }
    private fun type(field: String, text: String) { val o = d.wait(Until.findObject(By.clazz("android.widget.EditText")), 5000) ?: throw AssertionError("no field $field"); o.text = text; nap(300) }
    private fun screen(s: String) { sh("am start -W -n $pkg/.MainActivity --es screen $s"); nap(1100) }
    private fun open(n: String) { sh("am start -W -n $pkg/.MainActivity -a android.intent.action.VIEW -d file://$dir/${Uri.encode(n)}"); ready() }
    private fun drag(x0: Float, y0: Float, x1: Float, y1: Float, steps: Int = 24) { val w = d.displayWidth; val h = d.displayHeight; d.swipe((x0 * w).toInt(), (y0 * h).toInt(), (x1 * w).toInt(), (y1 * h).toInt(), steps); nap(500) }
    /** Moves a list exactly as far as the finger goes. Holding still at the end keeps it from gliding past what is looked for. */
    private fun pull(x0: Float, y0: Float, x1: Float, y1: Float) { val w = d.displayWidth; val h = d.displayHeight; val z = Point((x1 * w).toInt(), (y1 * h).toInt()); d.swipe(arrayOf(Point((x0 * w).toInt(), (y0 * h).toInt()), z, z), 30); nap(500) }
    private fun click(x: Float, y: Float) { d.click((x * d.displayWidth).toInt(), (y * d.displayHeight).toInt()); nap(500) }
    /** Answers the question about a new file's name, with [name] or with the one the app suggests. */
    private fun named(name: String? = null) { wait(Pattern.compile("Name the file"), 8000); nap(500); if (name != null) { sh("input text " + name.replace(" ", "%s")); nap(900); fresh(); assertTrue("The new name must replace the suggestion. " + seen(), d.findObjects(By.clazz("android.widget.EditText")).any { it.text == name }) }; shot("G0_name"); all("Save").maxByOrNull { it.visibleBounds.top }!!.click(); nap(300) }
    private fun files(part: String) = sh("ls -t /sdcard/Download/Samples /sdcard/Download/OmniFile").lines().filter { part in it }

    @Before fun start() { Configurator.getInstance().setWaitForIdleTimeout(300).setWaitForSelectorTimeout(1000).setActionAcknowledgmentTimeout(300); sh("logcat -b crash -c"); sh("am force-stop $pkg"); sh("mkdir -p /sdcard/Download/OmniFile"); sh("mkdir -p $shots"); if (!d.isScreenOn) d.wakeUp() }
    @After fun end() { alive("the app"); sh("settings put system user_rotation 0"); sh("settings put system font_scale 1.0") }

    private fun frames() = Regex("Total frames rendered: (\\d+)").find(sh("dumpsys gfxinfo $pkg"))?.groupValues?.get(1)?.toInt() ?: -1
    /** A still screen must not keep drawing, because that is what empties a battery. Settings and Activity may move while something runs. */
    @Test fun r_idleScreensRest() { val log = StringBuilder(); val busy = ArrayList<String>(); fun still(n: String, wait: Long = 5000) { nap(wait); val a = frames(); nap(6000); val z = frames(); log.append("$n: ${z - a} frames in 6 s\n"); if (z - a > 3) busy.add("$n ${z - a}") }
        screen("home"); still("home"); screen("files"); still("files"); screen("tools"); still("tools"); screen("activity"); still("activity"); open("Research paper.pdf"); still("PDF"); tap("More"); still("PDF with a sheet"); d.pressBack(); open("Lab manual.docx"); still("Word"); open("Marks.xlsx"); still("Excel"); open("Seminar.pptx"); still("PowerPoint"); open("plot.py"); still("code"); open("clip.mp4"); still("video, paused"); open("song.mp3"); still("sound, paused")
        open("River evening.jpg"); still("picture"); slide("Adjust"); still("picture, adjusting"); slide("Crop"); still("picture, cropping"); slide("Text"); type("text", "River"); tap("Add"); still("picture with text"); note("idle.txt", log.toString()); assertTrue(busy.joinToString(), busy.isEmpty()) }

    @Test fun a_mainScreens() { val t = sh("am start -W -n $pkg/.MainActivity"); note("startup.txt", t); nap(2500); shot("01_home"); drag(.5f, .75f, .5f, .3f); shot("01_home_scrolled")
        listOf("files" to "02_files", "tools" to "03_tools", "activity" to "04_activity", "settings" to "05_settings").forEach { (s, n) -> screen(s); shot(n); alive(s) }; drag(.5f, .8f, .5f, .25f); shot("05_settings_2"); drag(.5f, .8f, .5f, .25f); shot("05_settings_3") }
    /** Opens every sample. Each must reach a viewer, an editor or an honest explanation without crashing. */
    @Test fun b_openEverySample() { val log = StringBuilder(); sh("ls $dir").lines().filter { it.isNotBlank() }.forEachIndexed { i, n -> open(n); nap(if (n.endsWith("wmv") || n.endsWith("flv") || n.endsWith("avi")) 6000 else if (n.endsWith("epub") || n.endsWith("stl")) 5000 else 600); shot("10_%02d_%s".format(i, n.filter { it.isLetterOrDigit() || it == '.' })); val bad = d.findObject(By.textContains("can't be opened")) != null; log.append("$n: ${if (bad) "FAIL" else "ok"}\n"); alive(n); d.pressBack(); nap(300) }
        note("open.txt", log.toString()); assertFalse("$log", "FAIL" in log) }
    @Test fun c_pdfEditing() { open("Research paper.pdf"); shot("20_pdf"); slide("Highlight"); drag(.2f, .33f, .7f, .38f); shot("20_pdf_highlight"); slide("Draw"); drag(.3f, .5f, .7f, .57f, 40); shot("20_pdf_draw"); tap("Undo"); tap("Save"); nap(500); shot("20_pdf_save"); tap("Save a copy"); named("My thesis.pdf"); wait(Pattern.compile("Saved as.*"), 20000); shot("20_pdf_saved"); assertTrue(files("").toString(), files("").contains("My thesis.pdf")); assertTrue("No second ending", files("My thesis.pdf.pdf").isEmpty()) }
    @Test fun c_pdfPagesAndForm() { open("Research paper.pdf"); slide("Pages"); nap(2500); shot("21_pdf_pages"); d.pressBack(); open("Application form.pdf"); shot("21_pdf_form"); open("Research paper.pdf"); repeat(4) { if (find("Edit text") == null) drag(.2f, .93f, .95f, .93f, 60) }; slide("Edit text"); click(.32f, .235f); nap(900); shot("21_pdf_edittext"); assertTrue(has("Replace")) }
    @Test fun d_imageEditing() { open("River evening.jpg"); shot("30_image"); slide("Adjust"); drag(.6f, .83f, .35f, .83f, 40); shot("30_image_adjust"); slide("Filters"); slide("Dusk", .8f); shot("30_image_filter"); slide("Text"); type("text", "River"); tap("Add"); nap(900); shot("30_image_text"); slide("Layers"); shot("30_image_layers"); drag(.2f, .93f, .95f, .93f, 60); nap(900); drag(.2f, .93f, .95f, .93f, 60); drag(.2f, .93f, .95f, .93f, 60); listOf("Adjust", "Crop", "Filters", "Brush").forEach { assertTrue("$it is missing from the toolbar after scrolling. " + seen(), find(it) != null) }; slide("Crop"); slide("1:1", .8f); shot("30_image_crop"); tap("Apply"); nap(3500); shot("30_image_cropped"); tap("Undo"); nap(900); tap("Export"); nap(700); shot("30_image_export"); tap("Export a copy"); named()
        // This screen draws so slowly on the emulator that reading its text can take longer than the message stays. The file and the picture taken as it lands are the proof.
        val end = System.currentTimeMillis() + 40000; while (files("River evening edited").isEmpty() && System.currentTimeMillis() < end) nap(150); nap(700); shot("30_image_exported"); assertTrue("No exported picture. " + seen(), files("River evening edited").isNotEmpty()); assertTrue("The editor still says there are unsaved changes. " + seen(), d.wait(Until.gone(By.text("Export")), 20000) == true) }
    @Test fun d_imageSelect() { open("logo.png"); slide("Select"); drag(.35f, .4f, .65f, .5f); shot("31_select"); tap("To new layer"); nap(2500); shot("31_layer"); drag(.2f, .93f, .95f, .93f, 60); drag(.2f, .93f, .95f, .93f, 60); slide("Brush"); drag(.3f, .5f, .7f, .55f, 40); shot("31_brush") }
    @Test fun e_word() { open("Lab manual.docx"); shot("40_word"); d.findObject(By.clazz("android.widget.EditText"))!!.let { e -> val b = e.visibleBounds; d.click(b.left + 60, b.top + b.height() / 3) }; nap(1500); shot("40_word_keyboard"); sh("input text Edited"); nap(700); tap("Paragraph"); tap("Centre"); shot("40_word_centre"); tap("Undo"); nap(500); tap("Undo"); nap(500); shot("40_word_undone"); tap("Redo"); tap("Redo"); nap(500); d.pressBack(); nap(600); tap("Save"); nap(500); tap("Save a copy"); named(); wait(Pattern.compile("Saved as.*"), 30000); shot("40_word_saved"); assertTrue(files("Lab manual edited").isNotEmpty()) }
    @Test fun f_sheet() { open("Marks.xlsx"); shot("50_sheet"); click(.45f, .42f); shot("50_sheet_pick"); d.findObject(By.desc("Formula bar"))?.click() ?: d.findObject(By.clazz("android.widget.EditText")).click(); nap(900); type("cell", "=SUM(C3:C6)"); shot("50_sheet_formula"); tap("Enter"); nap(1200); shot("50_sheet_entered"); drag(.35f, .32f, .7f, .55f, 4); val w = d.displayWidth; val h = d.displayHeight; d.swipe(arrayOf(Point((.3f * w).toInt(), (.3f * h).toInt()), Point((.3f * w).toInt(), (.3f * h).toInt()), Point((.72f * w).toInt(), (.6f * h).toInt())), 90); nap(700); shot("50_sheet_range"); slide("Data"); slide("Chart", .86f); nap(700); shot("50_sheet_chart"); d.pressBack(); nap(600); tap("Save"); nap(500); tap("Save a copy"); named(); wait(Pattern.compile("Saved as.*"), 30000); assertTrue(files("Marks edited").isNotEmpty()) }
    @Test fun g_slides() { open("Seminar.pptx"); nap(2200); shot("60_slides"); tap("Text"); nap(1200); shot("60_slides_text"); tap("Undo"); nap(900); tap("Present"); nap(2200); shot("60_slides_present"); d.pressBack(); nap(900); shot("60_slides_back") }
    @Test fun h_code() { open("broken.json"); tap("Check"); nap(500); shot("70_code_problem"); open("plot.py"); nap(600); shot("70_code_py"); open("Notes.md"); tap("Preview"); nap(5000); shot("70_code_preview") }
    @Test fun i_video() { open("clip.mp4"); nap(1500); shot("80_player"); click(.5f, .5f); nap(300); tap("Edit"); nap(6000); shot("80_video"); drag(.7f, .72f, .4f, .72f, 30); tap("Split"); nap(400); shot("80_video_split"); tap("Text"); type("t", "My river"); tap("Add"); nap(700); shot("80_video_text"); tap("Export"); nap(400); shot("80_video_export"); click(.5f, .5f); all("Export").maxByOrNull { it.visibleBounds.top }!!.click(); named(); nap(2500); shot("80_video_exporting"); wait(Pattern.compile("(Open|Finished.*|Done.*)"), 180000); nap(500); shot("80_video_done"); assertTrue(files("clip edited").isNotEmpty()) }
    @Test fun j_audio() { open("song.mp3"); nap(1800); shot("90_audio"); tap("Play"); nap(1200); shot("90_audio_playing"); tap("Edit"); nap(1500); shot("90_audio_edit"); tap("Save"); named(); nap(1500); wait(Pattern.compile("(Open|Finished.*|Done.*)"), 60000); shot("90_audio_saved"); assertTrue(files("song edited").isNotEmpty()) }
    @Test fun k_convert() { open("Lab manual.docx"); nap(800); tap("More"); shot("A0_more"); tap("Convert"); nap(1200); shot("A0_convert"); all("Convert").maxByOrNull { it.visibleBounds.top }!!.click(); nap(600); shot("A0_converting"); wait(Pattern.compile("(Open|Finished.*|Done.*)"), 60000); nap(700); shot("A0_converted"); assertTrue(files("Lab manual.pdf").isNotEmpty()) }
    @Test fun l_filesActions() { screen("files"); tap("Download"); nap(900); shot("B0_folder"); tap("Samples"); nap(1800); shot("B0_samples")
        fun names() = run { fresh(); d.findObjects(By.pkg(pkg)) }.mapNotNull { o -> runCatching { o.text?.takeIf { t -> Regex(".+\\.[a-z0-9]{2,4}").matches(t) && o.visibleBounds.bottom < d.displayHeight * .75f } }.getOrNull() }.toSet()
        val top = names(); repeat(4) { pull(.4f, .7f, .4f, .4f) }; repeat(6) { pull(.4f, .4f, .4f, .7f) }; nap(800); assertTrue("Files went missing after scrolling down and up: ${top - names()}", top.size > 3 && names().containsAll(top)); var f = find("backup.tar.gz"); repeat(40) { if (f == null || f!!.visibleBounds.bottom > d.displayHeight * .8f) { pull(.4f, .75f, .4f, .35f); f = find("backup.tar.gz") } }; val b = (f ?: throw AssertionError("backup.tar.gz was not in the list. " + seen())).visibleBounds; d.swipe(b.centerX(), b.centerY(), b.centerX(), b.centerY(), 200); nap(900); shot("B0_selected"); fresh(); assertTrue("A long press should select. " + seen(), d.hasObject(By.textContains("1 selected")) || d.hasObject(By.text("1"))); d.pressBack(); nap(500) }
    @Test fun m_largeText() { sh("settings put system font_scale 1.3"); screen("home"); nap(1500); shot("C0_large_home"); screen("tools"); nap(900); shot("C0_large_tools"); open("River evening.jpg"); shot("C0_large_image") }
    @Test fun n_landscape() { sh("settings put system accelerometer_rotation 0"); sh("settings put system user_rotation 1"); nap(2500); screen("home"); nap(1500); shot("C1_land_home"); open("Research paper.pdf"); nap(1500); shot("C1_land_pdf"); sh("settings put system user_rotation 0"); nap(1500) }
    private fun settings() { screen("settings"); val end = System.currentTimeMillis() + 15000; while (find("Liquid glass") == null) { if (System.currentTimeMillis() > end) throw AssertionError("Settings did not open. " + seen()); nap(300) }; nap(400) }
    @Test fun o_themes() { settings(); shot("D0_theme_top"); fun pick(t: String, left: Boolean) { var o = find(t); for (i in 0 until 22) { if (o != null) break; if (left) pull(.85f, .3f, .3f, .3f) else pull(.3f, .3f, .85f, .3f); o = find(t) }; (o ?: throw AssertionError("Theme $t was not found. " + seen())).click(); nap(1500) }
        // In the order they stand in the row, so the flow only has to move one way.
        listOf("Obsidian Black", "Aurora", "Rose Quartz", "Cyberpunk", "Sunset", "Monsoon", "Saffron Dusk", "Nebula", "Lavender Haze", "Mint Frost").forEachIndexed { i, t -> pick(t, i > 0); screen("home"); nap(1500); shot("D1_theme_$t"); settings() }; fun glassOn() = d.findObjects(By.checked(true)).any { b -> find("Liquid glass")?.let { t -> Math.abs(b.visibleBounds.centerY() - t.visibleBounds.centerY()) < 60 } == true }
        assertTrue("Glass should start switched on. " + seen(), glassOn())
        // A quick look must really change the app: this one switches from a light theme to black, without glass.
        for (i in 0 until 8) { val o = find("Battery saver"); if (o != null && o.visibleBounds.bottom < d.displayHeight * .9f) break; pull(.5f, .75f, .5f, .45f) }; nap(1500); tap("Battery saver"); nap(2500); shot("D2_look_Battery"); screen("home"); nap(1500); shot("D2_look_Battery_home"); settings(); nap(800); find("Dark")
        assertTrue("Battery saver must turn the app dark. " + seen(), generateSequence(find("Dark")) { it.parent }.take(3).any { it.isSelected }); assertFalse("Battery saver must turn glass off. " + seen(), glassOn()) }
    @Test fun p_compress() { screen("tools"); tap("Compress"); nap(1200); shot("E0_compress"); screen("home"); open("clip.mp4"); nap(800); tap("More"); nap(500); shot("E0_video_more") }
    /** A real compression to a size, from the screen a person uses, with the report it ends in. */
    @Test fun p_compressToSize() { open("River evening.jpg"); tap("More"); nap(500); shot("E1_menu"); tap("Compress"); nap(1200); shot("E1_compress"); tap("To a size"); nap(500); shot("E1_target"); type("Target size", "1"); nap(500); shot("E1_target"); all("Compress").maxByOrNull { it.visibleBounds.top }!!.click(); wait(Pattern.compile("Target (not )?reached.*"), 60000); nap(900); shot("E1_result"); assertTrue(has("Target reached")); assertTrue(files("River evening small").isNotEmpty()) }
    /** A password typed into a tool must not be readable in the app's database, and the job must still work. */
    /** A name chosen in a tool, one chosen while saving, and changing one's mind. */
    @Test fun p_nameFiles() { open("River evening.jpg"); tap("More"); nap(500); tap("Compress"); nap(1200); fun field() = d.findObject(By.clazz("android.widget.EditText"))
        repeat(5) { fresh(); if (field() == null || field()!!.visibleBounds.bottom > d.displayHeight * .78f) pull(.5f, .7f, .5f, .4f) }; fresh(); (field() ?: throw AssertionError("No name field. " + seen())).text = "Holiday photo"; nap(500); shot("G1_tool"); all("Compress").maxByOrNull { it.visibleBounds.top }!!.click(); wait(Pattern.compile("(Open|Finished.*)"), 60000); nap(600); shot("G1_done"); assertTrue(files("").toString(), files("").contains("Holiday photo.jpg"))
        open("Seminar.pptx"); nap(1500); tap("More"); nap(500); tap("Save as PDF"); wait(Pattern.compile("Name the file"), 8000); tap("Cancel"); nap(1500); assertTrue("Cancel must make nothing", files("Seminar.pdf").isEmpty()); tap("More"); nap(500); tap("Save as PDF"); named("My talk"); val end = System.currentTimeMillis() + 60000; while (files("My talk.pdf").isEmpty() && System.currentTimeMillis() < end) nap(400); assertTrue(files("").toString(), files("My talk.pdf").isNotEmpty()) }
    @Test fun q_passwordsStayPrivate() { open("Research paper.pdf"); tap("More"); tap("Password, watermark and more"); tap("Protect"); nap(1000); type("Password to open", "zebra-7731"); nap(400); all("Protect").maxByOrNull { it.visibleBounds.top }!!.click(); wait(Pattern.compile("(Open|Finished.*)"), 60000); shot("F0_protected"); assertTrue(files("Research paper protected").isNotEmpty()); sh("sync"); val dbs = sh("su 0 ls /data/data/$pkg/databases"); assertTrue("This emulator must allow looking inside: $dbs", "omnifile.db" in dbs)
        val seen = sh("su 0 grep -rl zebra-7731 /data/data/$pkg"); note("vault.txt", "copies of the password: [$seen] files: " + dbs); assertTrue("Found in $seen", seen.isBlank()) }
    @Test fun q_glassSheets() { open("Research paper.pdf"); tap("More"); nap(900); shot("F1_sheet_light"); drag(.5f, .45f, .5f, .95f, 12); nap(900); assertFalse("A drag down should close the sheet", d.hasObject(By.text("Night pages"))); tap("More"); nap(700); d.pressBack(); nap(700); assertFalse("Back should close the sheet", d.hasObject(By.text("Night pages"))); assertTrue(d.hasObject(By.desc("Undo"))); screen("settings"); repeat(4) { drag(.5f, .8f, .5f, .3f) }; shot("F1_settings_low"); screen("home"); nap(600); find("Search files and tools")?.click(); nap(1200); shot("F1_search") }
    @Test fun q_readText() { open("receipt.png"); tap("More"); tap("Read text in this picture"); nap(900); all("Read text").maxByOrNull { it.visibleBounds.top }!!.click(); wait(Pattern.compile("(Open|Finished.*)"), 90000); nap(500); shot("F2_ocr"); assertTrue(files("receipt text").isNotEmpty()) }
}
