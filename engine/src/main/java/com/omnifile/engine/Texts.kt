package com.omnifile.engine

import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import org.snakeyaml.engine.v2.api.*
import org.snakeyaml.engine.v2.common.FlowStyle
import java.io.File
import java.nio.charset.Charset

class TextFile(val text: String, val charset: Charset, val bom: Boolean, val crlf: Boolean)

/** Reads and writes text without changing its encoding or line endings. */
object TextFiles {
    const val LIMIT = 40_000_000L
    fun read(f: File): TextFile {
        if (f.length() > LIMIT) fail("This text file is ${formatSize(f.length())}. OmniFile opens text up to ${formatSize(LIMIT)}.")
        val b = f.readBytes(); fun at(vararg v: Int) = b.size >= v.size && v.indices.all { b[it].toInt() and 255 == v[it] }
        val (cs, skip) = when { at(0xEF, 0xBB, 0xBF) -> Charsets.UTF_8 to 3; at(0xFF, 0xFE) -> Charsets.UTF_16LE to 2; at(0xFE, 0xFF) -> Charsets.UTF_16BE to 2; valid(b) -> Charsets.UTF_8 to 0; else -> Charset.forName("windows-1252") to 0 }
        val t = String(b, skip, b.size - skip, cs); return TextFile(t.replace("\r\n", "\n"), cs, skip > 0, "\r\n" in t)
    }
    private fun valid(b: ByteArray) = try { Charsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(b)); true } catch (e: java.nio.charset.CharacterCodingException) { false }
    fun write(f: File, text: String, like: TextFile? = null) { val t = if (like?.crlf == true) text.replace("\n", "\r\n") else text; val cs = like?.charset?.takeIf { it.newEncoder().canEncode(t) } ?: Charsets.UTF_8; f.outputStream().use { o -> if (like?.bom == true) o.write(when (cs) { Charsets.UTF_16LE -> byteArrayOf(-1, -2); Charsets.UTF_16BE -> byteArrayOf(-2, -1); else -> byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) }); o.write(t.toByteArray(cs)) } }
}

/** Structured data: parse, check, format, shrink and convert. */
object Data {
    class Problem(val line: Int, message: String) : Exception(message)
    fun parseJson(t: String): Any { val k = JSONTokener(t); val v = try { k.nextValue() } catch (e: org.json.JSONException) { throw at(t, e) }; if (k.nextClean() != 0.toChar()) throw Problem(t.count { it == '\n' } + 1, "There is extra text after the end of the JSON."); if (v !is JSONObject && v !is JSONArray && t.trim().let { !it.startsWith("\"") && it.toDoubleOrNull() == null && it !in setOf("true", "false", "null") }) throw Problem(1, "This isn't JSON."); return v }
    private fun at(t: String, e: Exception): Problem { val pos = Regex("(?:character|at) (\\d+)").find(e.message ?: "")?.groupValues?.get(1)?.toIntOrNull() ?: 0; return Problem(t.take(pos).count { it == '\n' } + 1, (e.message ?: "Invalid JSON").substringBefore(" at character").substringBefore(" of ")) }
    private fun loader() = Load(LoadSettings.builder().setMaxAliasesForCollections(50).setCodePointLimit(20_000_000).build())
    fun parseYaml(t: String): Any? = try { loader().loadFromString(t) } catch (e: org.snakeyaml.engine.v2.exceptions.MarkedYamlEngineException) { throw Problem((e.problemMark.map { it.line }.orElse(0)) + 1, e.problem ?: "Invalid YAML") } catch (e: org.snakeyaml.engine.v2.exceptions.YamlEngineException) { throw Problem(1, e.message?.lines()?.first() ?: "Invalid YAML") }
    fun parseXml(t: String) = try { Xml.parse(t.toByteArray()) } catch (e: org.xml.sax.SAXParseException) { throw Problem(e.lineNumber.coerceAtLeast(1), e.message ?: "Invalid XML") } catch (e: EngineException) { throw Problem(1, e.message!!) } catch (e: Exception) { throw Problem(Regex("line (\\d+)").find(e.message ?: "")?.groupValues?.get(1)?.toIntOrNull() ?: 1, e.message ?: "Invalid XML") }

    /** Null when valid. */
    fun check(format: String, t: String): Problem? = try { when (format) { "json" -> parseJson(t); "jsonl" -> t.lines().forEachIndexed { i, l -> if (l.isNotBlank()) try { parseJson(l) } catch (p: Problem) { throw Problem(i + 1, p.message!!) } }; "yaml" -> parseYaml(t); "xml", "svg" -> parseXml(t); else -> {} }; null } catch (p: Problem) { p }
    val checkable = setOf("json", "jsonl", "yaml", "xml", "svg"); val formattable = setOf("json", "xml", "svg", "sql", "css", "yaml"); val minifiable = setOf("json", "xml", "svg", "css")

    fun pretty(format: String, t: String): String = when (format) { "json" -> when (val v = parseJson(t)) { is JSONObject -> v.toString(2); is JSONArray -> v.toString(2); else -> t.trim() }.replace("\\/", "/"); "yaml" -> dump(parseYaml(t)); "xml", "svg" -> xmlOut(parseXml(t).documentElement, t, true); "sql" -> sql(t); "css" -> css(t); else -> t }
    fun minify(format: String, t: String): String = when (format) { "json" -> parseJson(t).toString().replace("\\/", "/"); "xml", "svg" -> xmlOut(parseXml(t).documentElement, t, false); "css" -> t.replace(Regex("/\\*[\\s\\S]*?\\*/"), "").replace(Regex("\\s+"), " ").replace(Regex(" ?([{};,>]) ?"), "$1").replace(Regex(": "), ":").replace(";}", "}").trim(); else -> t }

    private fun xmlOut(r: org.w3c.dom.Element, src: String, pretty: Boolean): String { val sb = StringBuilder(); Regex("^\\s*<\\?xml[^>]*\\?>").find(src)?.let { sb.append(it.value.trim()); if (pretty) sb.append('\n') }
        fun esc(s: String, q: Boolean) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").let { if (q) it.replace("\"", "&quot;") else it }
        fun w(n: org.w3c.dom.Node, d: Int, inline: Boolean) { val pad = if (pretty && !inline) "  ".repeat(d) else ""; val end = if (pretty && !inline) "\n" else ""
            when (n) { is org.w3c.dom.Comment -> sb.append("$pad<!--${n.data}-->$end"); is org.w3c.dom.CDATASection -> sb.append("<![CDATA[${n.data}]]>"); is org.w3c.dom.Text -> if (inline) sb.append(esc(n.data, false)) else if (n.data.isNotBlank()) sb.append(pad + esc(n.data.trim(), false) + end)
                is org.w3c.dom.Element -> { sb.append(pad).append('<').append(n.nodeName); for (i in 0 until n.attributes.length) n.attributes.item(i).let { sb.append(" ${it.nodeName}=\"${esc(it.nodeValue, true)}\"") }; val kids = (0 until n.childNodes.length).map { n.childNodes.item(it) }; val text = kids.any { it is org.w3c.dom.Text && it.data.isNotBlank() }
                    if (kids.none { it !is org.w3c.dom.Text || it.data.isNotBlank() }) sb.append("/>$end") else if (text || inline) { sb.append('>'); kids.forEach { w(it, 0, true) }; sb.append("</${n.nodeName}>$end") } else { sb.append(">$end"); kids.forEach { w(it, d + 1, false) }; sb.append("$pad</${n.nodeName}>$end") } } } }
        w(r, 0, false); return sb.toString().trimEnd() }
    private fun css(t: String): String { val sb = StringBuilder(); var d = 0; minify("css", t).forEach { c -> when (c) { '{' -> { d++; sb.append(" {\n" + "  ".repeat(d)) }; '}' -> { d = maxOf(0, d - 1); while (sb.isNotEmpty() && sb.last() in " \n") sb.setLength(sb.length - 1); if (sb.lastOrNull() !in setOf(';', '{', '}')) sb.append(';'); sb.append("\n" + "  ".repeat(d) + "}\n" + if (d == 0) "\n" else "  ".repeat(d)) }; ';' -> sb.append(";\n" + "  ".repeat(d)); ',' -> sb.append(", "); else -> sb.append(c) } }; return sb.toString().replace(Regex("(?m)^( +[\\w-]+):(?=\\S)"), "$1: ").trimEnd() + "\n" }
    private val KW = listOf("select", "from", "where", "group by", "order by", "having", "limit", "offset", "insert into", "values", "update", "set", "delete from", "left join", "right join", "inner join", "full join", "cross join", "join", "union all", "union", "create table", "alter table", "drop table")
    private val INLINE = listOf("and", "or", "on", "as", "in", "not", "null", "is", "like", "between", "distinct", "asc", "desc", "case", "when", "then", "else", "end", "primary key", "foreign key", "references", "default", "exists")
    private fun sql(t: String): String { // Strings and comments are set aside so their contents never change.
        val kept = ArrayList<String>(); var s = Regex("'(?:[^']|'')*'|\"[^\"]*\"|--[^\\n]*|/\\*[\\s\\S]*?\\*/").replace(t) { kept.add(it.value); "\u0001${kept.size - 1}\u0002" + if (it.value.startsWith("--")) "\n" else "" }
        s = s.split("\n").joinToString("\n") { it.trim() }.replace(Regex("(?<!\u0002)\n+"), " ").replace(Regex("[ \t]+"), " "); KW.forEach { k -> s = s.replace(Regex("(?i)(?<![\\w])${k.replace(" ", "\\s+")}(?![\\w])"), "\n${k.uppercase()}") }; INLINE.forEach { k -> s = s.replace(Regex("(?i)(?<![\\w])${k.replace(" ", "\\s+")}(?![\\w])"), k.uppercase()) }
        s = s.replace(Regex("(LEFT|RIGHT|INNER|FULL|CROSS)\\s+JOIN"), "$1 JOIN").replace(Regex("\\n(LEFT|RIGHT|INNER|FULL|CROSS)\\s*\\n"), "\n$1 ").replace(Regex(";\\s*"), ";\n\n").replace(Regex(" (AND|OR) "), "\n  $1 ").replace(Regex("[ \t]+\n"), "\n").replace(Regex("\n{3,}"), "\n\n"); return Regex("\u0001(\\d+)\u0002").replace(s) { kept[it.groupValues[1].toInt()] }.trim() + "\n" }

    fun dump(v: Any?): String = Dump(DumpSettings.builder().setDefaultFlowStyle(FlowStyle.BLOCK).setIndent(2).build()).dumpToString(v)
    fun plain(v: Any?): Any? = when (v) { is JSONObject -> LinkedHashMap<String, Any?>().apply { v.keys().forEach { put(it, plain(v.get(it))) } }; is JSONArray -> (0 until v.length()).map { plain(v.get(it)) }; JSONObject.NULL -> null; else -> v }
    fun json(v: Any?): Any = when (v) { null -> JSONObject.NULL; is Map<*, *> -> JSONObject().apply { v.forEach { (k, x) -> put(k.toString(), json(x)) } }; is Iterable<*> -> JSONArray().apply { v.forEach { put(json(it)) } }; is String, is Number, is Boolean -> v; is java.util.Optional<*> -> json(v.orElse(null)); else -> v.toString() }
    fun jsonText(v: Any?): String = when (val j = json(v)) { is JSONObject -> j.toString(2); is JSONArray -> j.toString(2); else -> JSONObject.wrap(j)?.toString() ?: "null" }.replace("\\/", "/")

    /** Rows for a table. Only lists of flat objects or lists of lists make sense as one. */
    fun table(v: Any?): List<List<String>> { val l = (v as? List<*>) ?: (v as? Map<*, *>)?.values?.singleOrNull() as? List<*> ?: fail("Only a list of records can become a table. This data has another shape.")
        fun cell(x: Any?) = when (x) { null -> ""; is Map<*, *>, is List<*> -> jsonText(x).replace(Regex("\\s*\\n\\s*"), " "); else -> x.toString() }
        if (l.all { it is List<*> }) return l.map { r -> (r as List<*>).map(::cell) }; if (l.any { it !is Map<*, *> }) fail("Only a list of records can become a table. This list mixes other values.")
        val keys = LinkedHashSet<String>(); l.forEach { r -> (r as Map<*, *>).keys.forEach { keys.add(it.toString()) } }; return listOf(keys.toList()) + l.map { r -> keys.map { cell((r as Map<*, *>)[it]) } } }
    fun records(rows: List<List<String>>): List<Map<String, Any?>> { val h = rows.firstOrNull() ?: return emptyList(); val names = h.mapIndexed { i, s -> s.ifBlank { "column${i + 1}" } }; fun typed(s: String): Any? = when { s.isEmpty() -> null; s == "true" || s == "false" -> s.toBoolean(); s.length < 16 && Regex("-?(0|[1-9]\\d*)").matches(s) -> s.toLong(); s.length < 20 && Regex("-?(0|[1-9]\\d*)\\.\\d+").matches(s) -> s.toDouble(); else -> s }
return rows.drop(1).filter { r -> r.any { it.isNotEmpty() } }.map { r -> LinkedHashMap<String, Any?>().apply { names.forEachIndexed { i, n -> put(n, typed(r.getOrElse(i) { "" })) } } } }
    fun toXml(v: Any?): String { val sb = StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"); fun name(s: String) = s.replace(Regex("[^\\w.-]"), "_").let { if (it.isEmpty() || !it[0].isLetter() && it[0] != '_') "_$it" else it }
fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        fun w(n: String, x: Any?, d: Int) { val p = "  ".repeat(d); when (x) { is Map<*, *> -> { sb.append("$p<$n>\n"); x.forEach { (k, y) -> w(name(k.toString()), y, d + 1) }; sb.append("$p</$n>\n") }; is List<*> -> { sb.append("$p<$n>\n"); x.forEach { w("item", it, d + 1) }; sb.append("$p</$n>\n") }; null -> sb.append("$p<$n/>\n"); else -> sb.append("$p<$n>${esc(x.toString())}</$n>\n") } }; w("root", v, 0); return sb.toString() }
    fun fromXml(e: org.w3c.dom.Element): Any? { val kids = e.elements(); val at = (0 until e.attributes.length).map { e.attributes.item(it) }.filter { !it.nodeName.startsWith("xmlns") }; if (kids.isEmpty() && at.isEmpty()) return e.textContent.trim().ifEmpty { null }; val m = LinkedHashMap<String, Any?>(); at.forEach { m["@" + it.nodeName] = it.nodeValue }; kids.groupBy { it.nodeName }.forEach { (k, v) -> m[k] = if (v.size == 1) fromXml(v[0]) else v.map { fromXml(it) } }; if (kids.isEmpty()) m["#text"] = e.textContent.trim(); return m }
}

/** Markdown, enough of it for real documents: headings, lists, tables, code, quotes, links and emphasis. */
object Markdown {
    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
    private fun inline(s: String): String { val code = ArrayList<String>(); var t = Regex("`([^`]+)`").replace(s) { code.add(esc(it.groupValues[1])); "\u0001${code.size - 1}\u0002" }; t = esc(t); t = t.replace(Regex("!\\[([^]]*)]\\(([^)\\s]+)[^)]*\\)"), "[$1]").replace(Regex("\\[([^]]+)]\\((https?:[^)\\s]+|mailto:[^)\\s]+|#[^)\\s]+)[^)]*\\)"), "<a href=\"$2\">$1</a>").replace(Regex("\\*\\*(.+?)\\*\\*|__(.+?)__"), "<b>$1$2</b>").replace(Regex("(?<![\\w*])\\*([^*\\n]+)\\*(?![\\w*])|(?<![\\w_])_([^_\\n]+)_(?![\\w_])"), "<i>$1$2</i>").replace(Regex("~~(.+?)~~"), "<s>$1</s>"); return Regex("\u0001(\\d+)\u0002").replace(t) { "<code>" + code[it.groupValues[1].toInt()] + "</code>" } }
    fun toHtml(md: String): String { val o = StringBuilder(); val ls = md.lines(); var i = 0; val lists = ArrayDeque<Pair<Int, String>>(); fun close(to: Int = -1) { while (lists.isNotEmpty() && lists.last().first > to) o.append("</li></${lists.removeLast().second}>\n") }
        while (i < ls.size) { val l = ls[i]; val h = Regex("^(#{1,6})\\s+(.*?)\\s*#*$").find(l); val li = Regex("^(\\s*)([-*+]|\\d+[.)])\\s+(.*)$").find(l)
            when { l.trimStart().startsWith("```") -> { close(); val b = StringBuilder(); i++; while (i < ls.size && !ls[i].trimStart().startsWith("```")) b.append(esc(ls[i++])).append('\n'); o.append("<pre>$b</pre>\n") }
                h != null -> { close(); val n = h.groupValues[1].length; o.append("<h$n>${inline(h.groupValues[2])}</h$n>\n") }
                Regex("^\\s*([-*_])(\\s*\\1){2,}\\s*$").matches(l) -> { close(); o.append("<hr>\n") }
                li != null -> { val ind = li.groupValues[1].replace("\t", "    ").length; val tag = if (li.groupValues[2][0].isDigit()) "ol" else "ul"; close(ind); if (lists.lastOrNull()?.let { it.first == ind && it.second != tag } == true) o.append("</li></${lists.removeLast().second}>\n"); val top = lists.lastOrNull(); if (top == null || top.first < ind) { o.append("<$tag>"); lists.addLast(ind to tag) } else o.append("</li>"); val task = Regex("^\\[([ xX])]\\s+(.*)").find(li.groupValues[3]); o.append("<li>" + if (task != null) (if (task.groupValues[1] == " ") "☐ " else "☑ ") + inline(task.groupValues[2]) else inline(li.groupValues[3])) }
                l.startsWith(">") -> { close(); val b = StringBuilder(); while (i < ls.size && ls[i].startsWith(">")) b.append(ls[i++].removePrefix(">").trim()).append(' '); i--; o.append("<blockquote>${inline(b.toString().trim())}</blockquote>\n") }
                "|" in l && i + 1 < ls.size && Regex("^\\s*\\|?\\s*:?-{2,}.*").matches(ls[i + 1]) && "|" in ls[i + 1] -> { close(); fun cells(s: String) = s.trim().trim('|').split(Regex("(?<!\\\\)\\|")).map { it.trim() }
o.append("<table><tr>" + cells(l).joinToString("") { "<th>${inline(it)}</th>" } + "</tr>"); i += 2; while (i < ls.size && "|" in ls[i]) o.append("<tr>" + cells(ls[i++]).joinToString("") { "<td>${inline(it)}</td>" } + "</tr>"); i--; o.append("</table>\n") }
                l.isBlank() -> { if (ls.getOrNull(i + 1)?.let { it.startsWith(" ") || Regex("^\\s*([-*+]|\\d+[.)])\\s").containsMatchIn(it) } != true) close() }
                lists.isNotEmpty() && l.startsWith("  ") -> o.append(" " + inline(l.trim()))
                else -> { close(); val b = StringBuilder(l.trim()); while (i + 1 < ls.size && ls[i + 1].isNotBlank() && !Regex("^(#{1,6}\\s|>|```|\\s*([-*+]|\\d+[.)])\\s)").containsMatchIn(ls[i + 1])) b.append(if (ls[i].endsWith("  ")) "\u0003" else " ").append(ls[++i].trim()); o.append("<p>${inline(b.toString()).replace("\u0003", "<br>")}</p>\n") } }
            i++ }
        close(); return o.toString() }
    fun page(title: String, body: String) = "<!DOCTYPE html>\n<html lang=\"en\">\n<head>\n<meta charset=\"utf-8\">\n<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">\n<title>${esc(title)}</title>\n<style>body{font:16px/1.6 system-ui,sans-serif;max-width:44rem;margin:2rem auto;padding:0 1rem;color:#16191d}table{border-collapse:collapse}td,th{border:1px solid #c8ced6;padding:.35rem .6rem;text-align:left}pre,code{font-family:ui-monospace,monospace;background:#f1f3f6}pre{padding:.8rem;overflow:auto}blockquote{margin-left:0;padding-left:1rem;border-left:3px solid #c8ced6}img{max-width:100%}</style>\n</head>\n<body>\n$body</body>\n</html>\n"
}
