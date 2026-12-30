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
}
