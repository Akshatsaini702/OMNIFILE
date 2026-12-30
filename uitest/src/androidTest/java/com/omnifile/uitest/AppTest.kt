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
    private fun nap(ms: Long) = Thread.sleep(ms)
    private fun alive(what: String) { val c = sh("logcat -b crash -d"); assertFalse("$what crashed:\n" + c.take(3500), pkg in c); if (d.hasObject(By.textContains("isn't responding"))) { shot("anr_${what.take(20)}"); d.findObject(By.text("Wait"))?.click() } }
    private fun by(t: String): BySelector = By.text(t)
    private fun has(t: String, ms: Long = 6000) = d.wait(Until.hasObject(By.text(t)), ms) == true || d.hasObject(By.desc(t))
    private fun tap(t: String, ms: Long = 8000) { val end = System.currentTimeMillis() + ms; while (System.currentTimeMillis() < end) { val o = runCatching { d.findObject(By.text(t)) ?: d.findObject(By.desc(t)) }.getOrNull(); if (o != null && runCatching { o.click() }.isSuccess) { nap(450); return }; nap(150) }; shot("missing_" + t.filter { it.isLetterOrDigit() }); alive(t); fail("\"$t\" was not on the screen") }
    private fun wait(t: Pattern, ms: Long): UiObject2 = d.wait(Until.findObject(By.text(t)), ms) ?: run { shot("timeout"); alive("$t"); throw AssertionError("$t did not appear") }
    private fun type(field: String, text: String) { val o = d.wait(Until.findObject(By.clazz("android.widget.EditText")), 5000) ?: throw AssertionError("no field $field"); o.text = text; nap(300) }
    private fun screen(s: String) { sh("am start -W -n $pkg/.MainActivity --es screen $s"); nap(1100) }
    private fun open(n: String) { sh("am start -W -n $pkg/.MainActivity -a android.intent.action.VIEW -d file://$dir/${Uri.encode(n)}"); nap(1700) }
    private fun drag(x0: Float, y0: Float, x1: Float, y1: Float, steps: Int = 24) { val w = d.displayWidth; val h = d.displayHeight; d.swipe((x0 * w).toInt(), (y0 * h).toInt(), (x1 * w).toInt(), (y1 * h).toInt(), steps); nap(500) }
    private fun click(x: Float, y: Float) { d.click((x * d.displayWidth).toInt(), (y * d.displayHeight).toInt()); nap(500) }
    private fun files(part: String) = sh("ls -t /sdcard/Download/Samples /sdcard/Download/OmniFile").lines().filter { part in it }

    @Before fun start() { Configurator.getInstance().setWaitForIdleTimeout(300).setWaitForSelectorTimeout(1000).setActionAcknowledgmentTimeout(300); sh("logcat -b crash -c"); sh("am force-stop $pkg"); sh("mkdir -p /sdcard/Download/OmniFile"); sh("mkdir -p $shots"); if (!d.isScreenOn) d.wakeUp() }
    @After fun end() { alive("the app"); d.setOrientationNatural(); sh("settings put system font_scale 1.0") }

    @Test fun a_mainScreens() { val t = sh("am start -W -n $pkg/.MainActivity"); note("startup.txt", t); nap(2500); shot("01_home"); drag(.5f, .75f, .5f, .3f); shot("01_home_scrolled")
        listOf("files" to "02_files", "tools" to "03_tools", "activity" to "04_activity", "settings" to "05_settings").forEach { (s, n) -> screen(s); shot(n); alive(s) }; drag(.5f, .8f, .5f, .25f); shot("05_settings_2"); drag(.5f, .8f, .5f, .25f); shot("05_settings_3") }
    /** Opens every sample. Each must reach a viewer, an editor or an honest explanation without crashing. */
    @Test fun b_openEverySample() { val log = StringBuilder(); sh("ls $dir").lines().filter { it.isNotBlank() }.forEachIndexed { i, n -> open(n); nap(if (n.endsWith("wmv") || n.endsWith("flv") || n.endsWith("avi")) 6000 else 900); shot("10_%02d_%s".format(i, n.filter { it.isLetterOrDigit() || it == '.' })); val bad = d.findObject(By.textContains("can't be opened")) != null; log.append("$n: ${if (bad) "FAIL" else "ok"}\n"); alive(n); d.pressBack(); nap(300) }
        note("open.txt", log.toString()); assertFalse("$log", "FAIL" in log) }
    @Test fun c_pdfEditing() { open("Research paper.pdf"); nap(800); shot("20_pdf"); tap("Highlight"); nap(300); drag(.2f, .33f, .7f, .38f); shot("20_pdf_highlight"); tap("Draw"); drag(.3f, .55f, .7f, .62f, 40); shot("20_pdf_draw"); tap("Undo"); tap("Save"); shot("20_pdf_save"); tap("Save a copy"); wait(Pattern.compile("Saved as.*"), 20000); shot("20_pdf_saved"); assertTrue(files("Research paper edited").isNotEmpty()) }
    @Test fun c_pdfPagesAndForm() { open("Research paper.pdf"); tap("Pages"); nap(1500); shot("21_pdf_pages"); d.pressBack(); open("Application form.pdf"); nap(600); shot("21_pdf_form") }
    @Test fun d_imageEditing() { open("River evening.jpg"); nap(1200); shot("30_image"); tap("Adjust"); drag(.6f, .83f, .35f, .83f, 40); shot("30_image_adjust"); tap("Filters"); nap(600); tap("Dusk"); shot("30_image_filter"); tap("Text"); type("text", "River"); tap("Add"); nap(500); shot("30_image_text"); tap("Layers"); nap(400); shot("30_image_layers"); tap("Crop"); nap(400); tap("1:1"); shot("30_image_crop"); tap("Apply"); nap(2500); shot("30_image_cropped"); tap("Undo"); tap("Export"); nap(400); shot("30_image_export"); tap("Export a copy"); wait(Pattern.compile("Saved as.*"), 40000); assertTrue(files("River evening edited").isNotEmpty()) }
    @Test fun d_imageSelect() { open("logo.png"); tap("Select"); drag(.35f, .4f, .65f, .5f); shot("31_select"); tap("To new layer"); nap(1500); shot("31_layer"); tap("Brush"); drag(.3f, .5f, .7f, .55f, 40); shot("31_brush") }
    @Test fun e_word() { open("Lab manual.docx"); nap(1500); shot("40_word"); d.findObject(By.clazz("android.widget.EditText"))!!.let { e -> val b = e.visibleBounds; d.click(b.left + 60, b.top + b.height() / 3) }; nap(1200); shot("40_word_keyboard"); sh("input text Edited"); nap(700); tap("Paragraph"); tap("Heading 2"); shot("40_word_heading"); d.pressBack(); nap(400); tap("Save"); tap("Save a copy"); wait(Pattern.compile("Saved as.*"), 30000); shot("40_word_saved"); assertTrue(files("Lab manual edited").isNotEmpty()) }
    @Test fun f_sheet() { open("Marks.xlsx"); nap(1800); shot("50_sheet"); click(.45f, .42f); shot("50_sheet_pick"); d.findObject(By.desc("Formula bar"))?.click() ?: d.findObject(By.clazz("android.widget.EditText")).click(); nap(900); type("cell", "=SUM(C3:C6)"); shot("50_sheet_formula"); tap("Enter"); nap(1200); shot("50_sheet_entered"); tap("Data"); tap("Chart"); nap(500); shot("50_sheet_chart"); d.pressBack(); nap(500); tap("Save"); tap("Save a copy"); wait(Pattern.compile("Saved as.*"), 30000); assertTrue(files("Marks edited").isNotEmpty()) }
    @Test fun g_slides() { open("Seminar.pptx"); nap(2200); shot("60_slides"); tap("Text"); nap(1200); shot("60_slides_text"); tap("Undo"); nap(900); tap("Present"); nap(2200); shot("60_slides_present"); d.pressBack(); nap(900); shot("60_slides_back") }
    @Test fun h_code() { open("broken.json"); tap("Check"); nap(500); shot("70_code_problem"); open("plot.py"); nap(600); shot("70_code_py"); open("Notes.md"); tap("Preview"); nap(1200); shot("70_code_preview") }
    @Test fun i_video() { open("clip.mp4"); nap(1500); shot("80_player"); click(.5f, .5f); nap(300); tap("Edit"); nap(6000); shot("80_video"); drag(.7f, .72f, .4f, .72f, 30); tap("Split"); nap(400); shot("80_video_split"); tap("Text"); type("t", "My river"); tap("Add"); nap(700); shot("80_video_text"); tap("Export"); nap(400); shot("80_video_export"); click(.5f, .5f); d.findObjects(By.text("Export")).maxByOrNull { it.visibleBounds.top }!!.click(); nap(2500); shot("80_video_exporting"); wait(Pattern.compile("(Open|Finished.*|Done.*)"), 180000); nap(500); shot("80_video_done"); assertTrue(files("clip edited").isNotEmpty()) }
    @Test fun j_audio() { open("song.mp3"); nap(1800); shot("90_audio"); tap("Play"); nap(1200); shot("90_audio_playing"); tap("Edit"); nap(1500); shot("90_audio_edit"); tap("Save"); nap(1500); wait(Pattern.compile("(Open|Finished.*|Done.*)"), 60000); shot("90_audio_saved"); assertTrue(files("song edited").isNotEmpty()) }
    @Test fun k_convert() { open("Lab manual.docx"); nap(800); tap("More"); shot("A0_more"); tap("Convert"); nap(1200); shot("A0_convert"); d.findObjects(By.text("Convert")).maxByOrNull { it.visibleBounds.top }!!.click(); nap(600); shot("A0_converting"); wait(Pattern.compile("(Open|Finished.*|Done.*)"), 60000); nap(700); shot("A0_converted"); assertTrue(files("Lab manual.pdf").isNotEmpty()) }
    @Test fun l_filesActions() { screen("files"); tap("Download"); nap(700); shot("B0_folder"); tap("Samples"); nap(1500); shot("B0_samples"); val f = d.wait(Until.findObject(By.textContains("Application form")), 4000)!!; f.longClick(); nap(600); shot("B0_selected"); d.pressBack(); nap(300) }
    @Test fun m_largeTextAndLandscape() { sh("settings put system font_scale 1.3"); screen("home"); shot("C0_large_home"); screen("tools"); shot("C0_large_tools"); sh("settings put system font_scale 1.0"); d.setOrientationLeft(); nap(1500); screen("home"); shot("C1_land_home"); open("Research paper.pdf"); shot("C1_land_pdf"); d.setOrientationNatural() }
}
