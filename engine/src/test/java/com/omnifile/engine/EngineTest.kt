package com.omnifile.engine

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Everything here runs on a plain JVM. Android-only parts are covered by the emulator tests. */
class EngineTest {
    @get:Rule val tmp = TemporaryFolder()
    private fun work() = Work(tmp.newFolder())
    private fun file(n: String, b: ByteArray) = File(tmp.root, n).also { it.writeBytes(b) }
    private fun hasMessage(part: String, b: () -> Unit) { try { b(); fail("Expected a failure mentioning \"$part\"") } catch (e: EngineException) { assertTrue(e.message, e.message!!.contains(part)) } }

    @Test fun detectsByContentNotName() {
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 13, 10, 26, 10, 0, 0, 0, 0)
        val d = Detector.detect(file("holiday.pdf", png)); assertEquals("png", d.format.id); assertTrue(d.mismatch); assertTrue(d.bySignature)
        assertEquals("pdf", Detector.detect(file("noext", "%PDF-1.7\n".toByteArray())).format.id)
        assertEquals("json", Detector.detect(file("data", "{\"a\": 1}".toByteArray())).format.id)
        assertEquals("tsx", Detector.detect(file("app.ts", "export const a: number = 1".toByteArray())).format.id)
        assertEquals("kt", Detector.detect(file("Main.kt", "fun main() {}".toByteArray())).format.id)
        assertEquals("txt", Detector.detect(file("हिन्दी नोट.txt", "नमस्ते".toByteArray())).format.id)
        assertEquals("bin", Detector.detect(file("x.docx", byteArrayOf(0, 1, 2, 3, 0, 9))).format.id)
    }
    @Test fun registryIsConsistent() {
        assertEquals(Formats.all.size, Formats.all.map { it.id }.toSet().size)
        Formats.all.filter { it.view != Support.FULL }.forEach { assertTrue("${it.id} hides a limit", it.note.isNotBlank()) }
        assertEquals("tgz", Formats.byExtension("a.tar.gz")!!.id)
    }
    @Test fun docxRoundTripKeepsWhatWasNotTouched() {
        val d = Docx.blank(); val first = d.blocks.first() as ParaBlock
        d.replace(listOf(first), listOf(null to Para(listOf(Run("Quarterly report", TextStyle(size = 11f))), heading = 1), null to Para(listOf(Run("Plain, ", TextStyle(font = "Calibri")), Run("bold", TextStyle(bold = true, font = "Calibri", color = 0xFFC92F2B.toInt())))), null to Para(listOf(Run("One", TextStyle(font = "Calibri"))), list = ListKind.NUMBER), null to Para(listOf(Run("Two", TextStyle(font = "Calibri"))), list = ListKind.NUMBER)))
        d.insertTable(null, 2, 3); d.setHeaderFooter("footer", "Confidential"); val f = File(tmp.root, "a.docx"); d.save(f)
        assertEquals("docx", Detector.detect(f).format.id)
        val r = Docx.open(f); val b = r.blocks; val p = b.filterIsInstance<ParaBlock>()
        assertEquals("Quarterly report", p[0].para.text); assertEquals(1, p[0].para.heading); assertTrue(p[1].para.runs.last().style.bold); assertEquals(0xFFC92F2B.toInt(), p[1].para.runs.last().style.color)
        assertEquals(ListKind.NUMBER, p[2].para.list); assertEquals(2, p[3].para.number); assertEquals("Confidential", r.headerFooter("footer"))
        val t = b.filterIsInstance<TableBlock>().single(); assertEquals(3, t.rows[0].size); r.setCell(t.rows[1][2], "₹ 4,200"); assertEquals(1, r.replaceAll("quarterly", "Annual", true)); r.save(f)
        val again = Docx.open(f); assertTrue(again.plainText().contains("₹ 4,200")); assertTrue(again.plainText().startsWith("Annual report")); assertEquals(4, again.blocks.filterIsInstance<ParaBlock>().count { it.para.text.isNotEmpty() })
    }
    @Test fun findAcrossRuns() { val d = Docx.build(listOf(Para(listOf(Run("Hel", TextStyle(bold = true)), Run("lo world", TextStyle()))))); assertEquals(1, d.replaceAll("hello", "Bye", true)); assertEquals("Bye world\n", d.plainText()) }
    @Test fun formulasAreCalculated() {
        val f = File(tmp.root, "b.xlsx"); Sheets.blank().use { s -> s.set(0, 0, 0, "10"); s.set(0, 1, 0, "32.5"); s.set(0, 2, 0, "=SUM(A1:A2)"); s.set(0, 3, 0, "=IF(A3>40,\"high\",\"low\")"); s.style(0, 0, 0, 0, 0, bold = true, fill = 0xFFD6F2E3.toInt()); s.addSheet("Next"); assertEquals("42.5", s.display(0, 2, 0)); hasMessage("formula") { s.set(0, 5, 5, "=SUM(") }; s.save(f) }
        Sheets.open(f, "xlsx").use { s -> assertEquals("=SUM(A1:A2)", s.input(0, 2, 0)); assertEquals("high", s.display(0, 3, 0)); assertTrue(s.look(0, 0, 0).bold); assertEquals(0xFFD6F2E3.toInt(), s.look(0, 0, 0).fill); assertEquals(listOf("Sheet1", "Next"), s.names); s.set(0, 0, 0, "20"); assertEquals("52.5", s.display(0, 2, 0)); hasMessage("formulas") { s.sort(0, 0, true, false) } }
    }
    @Test fun sortsRowsTogether() { Sheets.fromRows(listOf(listOf("Name", "Age"), listOf("Zoya", "31"), listOf("Arun", "9"), listOf("Meera", "24"))).use { s -> s.sort(0, 1, true, true); assertEquals(listOf("Name", "Arun", "Meera", "Zoya"), (0..3).map { s.display(0, it, 0) }) } }
    @Test fun csvHandlesQuotes() { val r = Csv.parse("a,b\n\"x, \"\"y\"\"\",\"line\nbreak\"\n"); assertEquals("x, \"y\"", r[1][0]); assertEquals("line\nbreak", r[1][1]); assertEquals(';', Csv.sniff("a;b;c\n1;2;3")) }
    @Test fun dataConversions() {
        val v = Data.plain(Data.parseJson("[{\"name\":\"Asha\",\"marks\":91},{\"name\":\"Ravi\",\"marks\":78.5}]")); assertEquals(listOf("name", "marks"), Data.table(v)[0]); val y = Data.dump(v); assertEquals(Data.jsonText(v), Data.jsonText(Data.parseYaml(y)))
        assertEquals(2, Data.check("json", "{\n\"a\" 1}")?.line); assertNull(Data.check("yaml", "a: 1\nb: [1, 2]")); assertNotNull(Data.check("xml", "<a><b></a>")); assertEquals("{\"a\":[1,2]}", Data.minify("json", "{ \"a\": [1, 2] }"))
        assertTrue(Data.pretty("sql", "select a, 'from here' from t where x=1 and y=2").contains("'from here'\nFROM t\nWHERE x=1\n  AND y=2")); hasMessage("list of records") { Data.table(mapOf("a" to 1)) }
    }
    @Test fun xmlEntityAttacksAreRefused() { assertNotNull(Data.check("xml", "<!DOCTYPE a [<!ENTITY x SYSTEM \"file:///etc/passwd\">]><a>&x;</a>")) }
    @Test fun markdownToHtmlAndBack() { val h = Markdown.toHtml("# Title\n\nSome **bold** text\n\n- one\n- two\n\n| a | b |\n|---|---|\n| 1 | 2 |\n"); assertTrue(h, h.contains("<h1>Title</h1>") && h.contains("<b>bold</b>") && h.contains("<td>2</td>")); val m = Writers.markdown(Docx.build(Readers.html(h))); assertTrue(m, m.contains("# Title") && m.contains("**bold**") && m.contains("- one")) }
    @Test fun markdownIsEscaped() { assertFalse(Markdown.toHtml("<script>alert(1)</script>").contains("<script>")) }
    @Test fun rtfIsRead() { val f = file("a.rtf", "{\\rtf1\\ansi{\\fonttbl{\\f0 Arial;}}\\f0 Hello {\\b bold} caf\\'e9 \\u2361?\\par Next}".toByteArray()); val p = Readers.rtf(f); assertEquals("Hello bold café ह", p[0].text); assertEquals("Next", p[1].text); assertTrue(p[0].runs.any { it.style.bold && it.text == "bold" }) }
    @Test fun archivesRoundTrip() {
        val d = tmp.newFolder("src"); File(d, "a.txt").writeText("hello"); File(d, "sub").mkdirs(); File(d, "sub/ह.txt").writeText("नमस्ते")
        for (k in listOf("zip", "7z", "tar", "tar.gz", "tar.bz2", "tar.xz")) { val o = File(tmp.root, "t.$k"); Archives.create(listOf(d), o, k, 6, null, work()); val id = Detector.detect(o).format.id; val x = File(tmp.root, "x-$k"); val got = Archives.extract(o, id, x, null, null, work()); assertEquals(k, 2, got.size); assertEquals(k, "नमस्ते", File(x, "src/sub/ह.txt").readText()); assertEquals(k, 1, Archives.extract(o, id, File(tmp.root, "y-$k"), null, setOf("src/a.txt"), work()).size) }
        val z = File(tmp.root, "p.zip"); Archives.create(listOf(d), z, "zip", 6, "s3cret", work()); try { Archives.extract(z, "zip", File(tmp.root, "z1"), null, null, work()); fail() } catch (_: NeedsPassword) { }; try { Archives.extract(z, "zip", File(tmp.root, "z2"), "wrong", null, work()); fail() } catch (_: NeedsPassword) { }; assertEquals(2, Archives.extract(z, "zip", File(tmp.root, "z3"), "s3cret", null, work()).size)
    }
    @Test fun hostileArchivesAreStopped() {
        val e = File(tmp.root, "evil.zip"); ZipOutputStream(e.outputStream()).use { it.putNextEntry(ZipEntry("../../evil.txt")); it.write(1); it.closeEntry() }; hasMessage("outside its folder") { Archives.extract(e, "zip", File(tmp.root, "o1"), null, null, work()) }; assertFalse(File(tmp.root.parentFile, "evil.txt").exists())
        val b = File(tmp.root, "bomb.zip"); ZipOutputStream(b.outputStream()).use { it.putNextEntry(ZipEntry("zeros")); val z = ByteArray(1 shl 20); repeat(40) { _ -> it.write(z) }; it.closeEntry() }; val old = Archives.ratioFloor; Archives.ratioFloor = 5_000_000; try { hasMessage("zip bomb") { Archives.extract(b, "zip", File(tmp.root, "o2"), null, null, work()) } } finally { Archives.ratioFloor = old }
    }
    @Test fun graphFindsRoutesAndRefusesNonsense() { val g = Engines.graph; assertTrue("${g.edgeCount}", g.edgeCount > 400); assertEquals(1, g.route("docx", "pdf")!!.steps.size); assertEquals(listOf("docx", "pdf"), g.route("md", "pdf")!!.steps.map { it.to }.takeLast(2)); assertNull(g.route("mp3", "docx")); assertNull("pictures of text must not become empty documents", g.route("jpg", "docx")); assertFalse(g.route("xlsx", "csv")!!.keepsStructure) }
    @Test fun checksumsAndDuplicates() { val a = file("1", "abc".toByteArray()); val b = file("2", "abc".toByteArray()); val c = file("3", "abd".toByteArray()); assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", Checksums.of(a, "SHA-256")); assertEquals(listOf(setOf(a, b)), Checksums.duplicates(listOf(a, b, c), work()).map { it.toSet() }) }
    @Test fun textKeepsEncodingAndLineEnds() { val f = file("w.txt", "caf\u00e9\r\nx".toByteArray(Charsets.ISO_8859_1)); val t = TextFiles.read(f); assertEquals("café\nx", t.text); TextFiles.write(f, t.text + "!", t); assertArrayEquals("caf\u00e9\r\nx!".toByteArray(Charsets.ISO_8859_1), f.readBytes()) }
    @Test fun emailWithAttachment() { val m = Readers.eml(file("m.eml", "From: =?UTF-8?B?QW51?= <a@x.in>\r\nSubject: =?UTF-8?Q?Caf=C3=A9_bill?=\r\nMIME-Version: 1.0\r\nContent-Type: multipart/mixed; boundary=\"B\"\r\n\r\n--B\r\nContent-Type: text/plain; charset=utf-8\r\nContent-Transfer-Encoding: quoted-printable\r\n\r\nTotal =E2=82=B9200\r\n--B\r\nContent-Type: application/pdf; name=\"bill.pdf\"\r\nContent-Transfer-Encoding: base64\r\n\r\nJVBERi0=\r\n--B--\r\n".toByteArray())); assertEquals("Café bill", m.headers.last().second); assertTrue(m.body, m.body.contains("₹200")); assertEquals("%PDF-", String(m.attachments.single().second)) }
    @Test fun pageRanges() { assertEquals(listOf(0, 1, 2, 4), Pdf.parseRange("1-3, 5", 6)); assertEquals(listOf(4, 5), Pdf.parseRange("5-", 6)); hasMessage("6 pages") { Pdf.parseRange("9", 6) } }

    // ---- Faults found in the audit of 0.9.0. Each of these failed before it was fixed.
    @Test fun csvKeepsWhatIsNotANumber() {
        val t = "roll;flat;phone;code;price;big;sci;neg\n12D;5f;919812345678;007;1200.50;1234567890123456789;1E5;-0\n+91;NaN;12;1,5;0.10;0.8147236863931789;Infinity;-3.250\n"; val a = file("a.csv", t.toByteArray()); val b = File(tmp.root, "b.csv")
        Sheets.open(a, "csv").use { s -> assertFalse(s.isNumber(0, 1, 0)); assertFalse(s.isNumber(0, 1, 1)); assertTrue(s.isNumber(0, 1, 2)); assertFalse(s.isNumber(0, 1, 3)); assertTrue(s.isNumber(0, 1, 4)); assertFalse(s.isNumber(0, 1, 6)); assertFalse(s.isNumber(0, 2, 6)); s.save(b) }
        assertEquals("Nothing changes, separator included", t, b.readText())
        Sheets.open(a, "csv").use { s -> s.set(0, 1, 4, "99.125"); s.set(0, 1, 0, "13E"); s.save(b) }; assertEquals(t.replace("1200.50", "99.125").replace("12D", "13E"), b.readText())
    }
    @Test fun csvKeepsWideRowsAndEncoding() { val t = (1..5200).joinToString("\r\n", postfix = "\r\n") { if (it == 5150) "a,b,c,d,é" else "a,b" }; val a = file("w.csv", t.toByteArray(Charsets.ISO_8859_1)); val b = File(tmp.root, "w2.csv"); Sheets.open(a, "csv").use { it.save(b) }; val r = b.readBytes().toString(Charsets.ISO_8859_1); assertTrue("c,d,é" in r.lines()[5149]); assertTrue("a,b,,," in r.lines()[0]); assertTrue(r.endsWith("\r\n")) }
    @Test fun typedNumbers() { assertEquals(1200.5, Numbers.typed("1,200.5")!!, 0.0); assertEquals(123456.0, Numbers.typed("1,23,456")!!, 0.0); assertNull(Numbers.typed("1,2")); assertNull(Numbers.typed("12D")); assertNull(Numbers.typed("0x1p3")); assertNull(Numbers.typed("1234567890123456")); assertEquals(.5, Numbers.typed(".5")!!, 0.0) }
    @Test fun storedResultsAreFresh() {
        val f = File(tmp.root, "stale.xlsx"); Sheets.blank().use { s -> s.set(0, 0, 0, "10"); s.set(0, 40, 3, "=A1*2"); s.addSheet("Far"); s.set(1, 0, 0, "=Sheet1!D41+1"); s.save(f) }
        val g = File(tmp.root, "fresh.xlsx"); Sheets.open(f, "xlsx").use { s -> s.set(0, 0, 0, "50"); assertEquals(0, s.save(g)) }
        org.apache.poi.xssf.usermodel.XSSFWorkbook(g.inputStream()).use { w -> assertEquals(100.0, w.getSheetAt(0).getRow(40).getCell(3).numericCellValue, 0.0); assertEquals(101.0, w.getSheetAt(1).getRow(0).getCell(0).numericCellValue, 0.0); assertTrue(w.forceFormulaRecalculation) }
    }
    @Test fun formulasThatCannotBeCalculatedAreMarked() { val f = File(tmp.root, "x.xlsx"); org.apache.poi.xssf.usermodel.XSSFWorkbook().use { w -> val s = w.createSheet("A"); s.createRow(0).createCell(0).setCellValue(3.0); s.getRow(0).createCell(1).apply { cellFormula = "EFFECT(0.1,A1)"; setCellValue(7.0) }; f.outputStream().use { w.write(it) } }
        Sheets.open(f, "xlsx").use { s -> assertEquals("7", s.display(0, 0, 1)); s.set(0, 0, 0, "4"); assertEquals("≈7", s.display(0, 0, 1)); assertEquals(1, s.save(File(tmp.root, "y.xlsx"))); assertFalse("≈" in s.csv(0, ',')) } }
    @Test fun workbookPasswordSurvivesSaving() { for (k in listOf("xlsx", "xls")) { val f = File(tmp.root, "p.$k"); (if (k == "xlsx") Sheets.blank() else Sheets.open(File(tmp.root, "b.xls").also { x -> org.apache.poi.hssf.usermodel.HSSFWorkbook().use { w -> w.createSheet("Sheet1"); x.outputStream().use { w.write(it) } } }, "xls")).use { s -> s.set(0, 0, 0, "secret"); s.password = "pä55"; s.save(f) }
        try { Sheets.open(f, k).close(); fail("$k opened without a password") } catch (_: NeedsPassword) { }; val g = File(tmp.root, "q.$k"); Sheets.open(f, k, "pä55").use { s -> assertEquals("secret", s.display(0, 0, 0)); s.set(0, 1, 0, "more"); s.save(g) }
        try { Sheets.open(g, k).close(); fail("$k lost its password") } catch (_: NeedsPassword) { }; Sheets.open(g, k, "pä55").use { assertEquals("more", it.display(0, 1, 0)) } } }
    @Test fun officeSizeIsCountedNotTrusted() { val f = File(tmp.root, "bomb.docx"); ZipOutputStream(f.outputStream()).use { z -> z.putNextEntry(ZipEntry("word/document.xml")); val b = ByteArray(1 shl 20); repeat(12) { z.write(b) }; z.closeEntry() }
        // The central directory says one byte; the data says twelve million.
        val b = f.readBytes(); for (i in 0 until b.size - 4) if (b[i] == 0x50.toByte() && b[i + 1] == 0x4B.toByte() && b[i + 2] == 1.toByte() && b[i + 3] == 2.toByte()) { b[i + 24] = 1; b[i + 25] = 0; b[i + 26] = 0; b[i + 27] = 0 }; f.writeBytes(b)
        val old = OpcPackage.limit; OpcPackage.limit = 5_000_000; try { OpcPackage.open(f); fail("opened") } catch (e: EngineException) { } finally { OpcPackage.limit = old } }
    @Test fun hiddenDocumentTypesAreRefused() { val bomb = "<!DOCTYPE a [<!ENTITY x \"y\">]><a>&x;</a>"; for (b in listOf(bomb.toByteArray(), ("<?xml version=\"1.0\"?><!--" + "-x".repeat(3000) + "-->" + bomb).toByteArray(), ("\uFEFF$bomb").toByteArray(Charsets.UTF_16LE), ("\uFEFF$bomb").toByteArray(Charsets.UTF_16BE), ("<!--" + "x".repeat(500_000) + "-->" + bomb).toByteArray())) hasMessage("definition") { Xml.parse(b) }; assertEquals("a", Xml.parse("<?xml version=\"1.0\"?><!-- note --><a>&lt;!DOCTYPE</a>".toByteArray()).documentElement.nodeName) }
    /** Reads an indexed PNG independently of the code that wrote it, checksums included. */
    private fun readPng(b: ByteArray, w: Int, h: Int): IntArray { val d = java.io.DataInputStream(b.inputStream()); d.skipBytes(8); var bits = 0; var pal = IntArray(0); val z = java.io.ByteArrayOutputStream()
        while (true) { val n = d.readInt(); val t = ByteArray(4).also { d.readFully(it) }; val c = ByteArray(n).also { d.readFully(it) }; assertEquals(java.util.zip.CRC32().apply { update(t); update(c) }.value.toInt(), d.readInt())
            when (String(t)) { "IHDR" -> { assertEquals(w, java.nio.ByteBuffer.wrap(c).int); assertEquals(h, java.nio.ByteBuffer.wrap(c, 4, 4).int); bits = c[8].toInt() }; "PLTE" -> pal = IntArray(n / 3) { (255 shl 24) or ((c[it * 3].toInt() and 255) shl 16) or ((c[it * 3 + 1].toInt() and 255) shl 8) or (c[it * 3 + 2].toInt() and 255) }; "tRNS" -> for (i in c.indices) pal[i] = (pal[i] and 0xffffff) or ((c[i].toInt() and 255) shl 24); "IDAT" -> z.write(c); "IEND" -> break } }
        val r = java.util.zip.InflaterInputStream(z.toByteArray().inputStream()).readBytes(); val row = (w * bits + 7) / 8 + 1; return IntArray(w * h) { i -> val x = i % w * bits; pal[(r[i / w * row + 1 + x / 8].toInt() and 255) shr (8 - bits - x % 8) and ((1 shl bits) - 1)] } }
    @Test fun palettePictures() { val w = 37; val h = 11; val px = IntArray(w * h) { listOf(0xFF102030.toInt(), 0xFFFFFFFF.toInt(), 0x80FF0000.toInt(), 0)[it * 7 % 4] }; val pal = IndexedPng.exact(px, 256)!!; assertEquals(4, pal.size); assertNull(IndexedPng.exact(IntArray(300) { it or (255 shl 24) }, 256))
        assertArrayEquals(px, readPng(IndexedPng.png(px, w, h, pal), w, h)); val many = IntArray(4000) { (255 shl 24) or (it * 977 and 0xffffff) }; assertTrue(IndexedPng.reduce(many, 16).size in 8..16); assertEquals(4000, readPng(IndexedPng.png(many, 100, 40, IndexedPng.reduce(many, 16)), 100, 40).size) }
    @Test fun passwordsAreNamedAsSecrets() { assertTrue(Jobs.SECRETS.containsAll(listOf("password", "open", "owner"))) }

    /** A page whose contents are gone still opens, so repair has to look closer than that. */
    @Test fun repairKnowsWhichPagesAreEmpty() { val dir = listOf(java.io.File("src/androidTest/assets"), java.io.File("engine/src/androidTest/assets")).first { it.isDirectory }
        fun say(n: String) = com.tom_roush.pdfbox.pdmodel.PDDocument.load(java.io.File(dir, n)).use { PdfHealth.report(PdfHealth.pages(it)) }
        assertEquals("The file was rebuilt. No missing content was found.", say("broken/Broken 1 - wrong index.pdf")); assertEquals("The file was rebuilt. No missing content was found.", say("broken/Broken 2 - end missing.pdf"))
        assertNull(say("broken/Broken 3 - cut in half.pdf")); assertEquals("The file was rebuilt, but not everything could be saved. Page 2 is blank, because the contents were destroyed.", say("broken/Broken 4 - page 2 damaged.pdf"))
        // The damaged page is written out clean, so other tools can work on the repaired file.
        val o = java.io.File.createTempFile("mend", ".pdf"); com.tom_roush.pdfbox.pdmodel.PDDocument.load(java.io.File(dir, "broken/Broken 4 - page 2 damaged.pdf")).use { PdfHealth.mend(it); it.save(o) }
        com.tom_roush.pdfbox.pdmodel.PDDocument.load(o).use { d -> assertTrue(PdfHealth.pages(d).all { it == PdfHealth.State.FINE }); assertEquals(0, d.getPage(1).contents.use { it.readBytes() }.count { it > 32 }); assertTrue(d.getPage(0).contents.use { it.readBytes() }.size > 500) }; o.delete()
        java.io.File(dir, "samples").listFiles()!!.filter { it.extension == "pdf" && it.name != "Locked.pdf" }.forEach { assertEquals(it.name, "The file was rebuilt. No missing content was found.", say("samples/" + it.name)) } }

    @Test fun chosenNamesAreSafeAndNumbered() {
        assertEquals("Trip", Names.typed(" Trip.PDF ", "pdf")); assertEquals("Trip.jpg", Names.typed("Trip.jpg", "pdf")); assertEquals("Report v1.2", Names.typed("Report v1.2", "pdf")); assertEquals("मेरी फ़ाइल", Names.typed("मेरी फ़ाइल", "pdf"))
        assertEquals("_.._secret", Names.typed("../../secret", "pdf")!!.let { if (it.contains('/')) "unsafe" else it }); assertNull(Names.typed(" .. ", "pdf")); assertNull(Names.typed(".pdf", "pdf")); assertTrue(Names.typed("न".repeat(300), "pdf")!!.toByteArray().size <= 200)
        assertEquals(listOf("Trip" to "pdf"), Names.chosen("Trip", listOf("Lab small.pdf" to false))); assertEquals(listOf("Trip" to "tar.gz"), Names.chosen("Trip.tar.gz", listOf("Archive.tar.gz" to false))); assertEquals(listOf("Trip" to ""), Names.chosen("Trip", listOf("photos.old" to true)))
        assertEquals("Trip 01" to "jpg", Names.chosen("Trip", List(12) { "p$it.jpg" to false })[0]); assertEquals(listOf("Lab small" to "pdf"), Names.chosen(null, listOf("Lab small.pdf" to false))) }
}
