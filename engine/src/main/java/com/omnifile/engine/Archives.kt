package com.omnifile.engine

import com.github.junrar.Archive
import net.lingala.zip4j.ZipFile
import net.lingala.zip4j.model.ZipParameters
import net.lingala.zip4j.model.enums.AesKeyStrength
import net.lingala.zip4j.model.enums.CompressionLevel
import net.lingala.zip4j.model.enums.EncryptionMethod
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import org.apache.commons.compress.archivers.sevenz.SevenZOutputFile
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.compressors.CompressorStreamFactory
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile

data class Entry(val path: String, val size: Long, val packed: Long, val dir: Boolean, val time: Long, val encrypted: Boolean = false) { val name get() = path.trimEnd('/').substringAfterLast('/') }

/** Reads and writes archives, treating every archive as hostile until checked. */
object Archives {
    var maxTotal = 20_000_000_000L
    var maxEntries = 100_000
    /** Data that unpacks more than this many times its size, past [ratioFloor], is treated as a bomb. */
    var maxRatio = 250
    var ratioFloor = 100_000_000L

    fun list(f: File, format: String, password: String? = null): List<Entry> {
        val out = ArrayList<Entry>()
        when (format) {
            "zip", "jar", "apk", "epub" -> wrap { ZipFile(f).fileHeaders.forEach { out.add(Entry(it.fileName, it.uncompressedSize, it.compressedSize, it.isDirectory, it.lastModifiedTimeEpoch, it.isEncrypted)) } }
            "7z" -> seven(f, password) { z -> z.entries.forEach { out.add(Entry(it.name ?: "file", it.size, 0, it.isDirectory, runCatching { it.lastModifiedDate.time }.getOrDefault(0))) } }
            "rar" -> rar(f, password) { a -> a.fileHeaders.forEach { out.add(Entry(it.fileName.replace('\\', '/'), it.fullUnpackSize, it.fullPackSize, it.isDirectory, it.mTime?.time ?: 0, it.isEncrypted)) } }
            "tar", "tgz" -> tar(f) { t -> while (true) { val e = t.nextEntry ?: break; if (out.size > maxEntries) tooMany(); out.add(Entry(e.name, e.size, 0, e.isDirectory, e.lastModifiedDate.time)) } }
            "gz", "bz2", "xz", "zst" -> out.add(Entry(Names.base(f.name).let { if ('.' in it) it else "$it.bin" }, -1, f.length(), false, f.lastModified()))
            "iso" -> Iso(f).use { out.addAll(it.entries) }
            else -> fail("OmniFile can't look inside ${Formats[format].label} files.")
        }
        if (out.size > maxEntries) tooMany()
        return out
    }
    private fun tooMany(): Nothing = fail("This archive lists more than $maxEntries files, which looks unsafe, so it wasn't opened.")
    private inline fun <T> wrap(b: () -> T): T = try { b() } catch (e: net.lingala.zip4j.exception.ZipException) { if (e.type == net.lingala.zip4j.exception.ZipException.Type.WRONG_PASSWORD) throw NeedsPassword("That password doesn't open this archive.") else fail("This archive is damaged: ${e.message?.take(100)}", e) }

    /** Unpacks everything, or only [only], into [dir]. */
    fun extract(f: File, format: String, dir: File, password: String?, only: Set<String>?, work: Work): List<File> {
        dir.mkdirs(); val root = dir.canonicalFile; val made = ArrayList<File>(); var total = 0L; val packed = f.length().coerceAtLeast(1); var count = 0
        fun want(p: String) = only == null || only.any { p == it || p.startsWith(it.trimEnd('/') + "/") }
        fun put(path: String, input: InputStream) {
            if (++count > maxEntries) tooMany()
            val clean = path.replace('\\', '/').split('/').filter { it.isNotEmpty() && it != "." }
            if (clean.any { it == ".." } || path.startsWith("/") || Regex("^[A-Za-z]:").containsMatchIn(path)) fail("This archive tries to write outside its folder (\"${path.take(60)}\"), so extraction was stopped.")
            val target = File(root, clean.joinToString("/") { Names.clean(it) })
            if (!target.canonicalPath.startsWith(root.path + File.separator)) fail("This archive tries to write outside its folder, so extraction was stopped.")
            target.parentFile?.mkdirs()
            target.outputStream().buffered(1 shl 16).use { o -> val buf = ByteArray(1 shl 16); while (true) { val n = input.read(buf); if (n < 0) break; total += n
                if (total > maxTotal || total > ratioFloor && total / packed > maxRatio) { o.close(); target.delete(); fail("This archive unpacks to far more than its size, like a zip bomb, so extraction was stopped.") }
                o.write(buf, 0, n); work.check() } }
            made.add(target)
        }
        when (format) {
            "zip", "jar", "apk", "epub" -> wrap { val z = ZipFile(f, password?.toCharArray()); if (z.isEncrypted && password == null) throw NeedsPassword(); val hs = z.fileHeaders.filter { !it.isDirectory && want(it.fileName) }; hs.forEachIndexed { i, h -> work.progress(i / hs.size.toFloat(), h.fileName.substringAfterLast('/')); z.getInputStream(h).use { put(h.fileName, it) } } }
            "7z" -> seven(f, password) { z -> val all = z.entries.toList(); var i = 0; while (true) { val e = z.nextEntry ?: break; work.progress(i++ / all.size.toFloat(), e.name ?: ""); if (!e.isDirectory && want(e.name)) put(e.name, object : InputStream() { override fun read() = z.read()
override fun read(b: ByteArray, o: Int, l: Int) = z.read(b, o, l) }) } }
            "rar" -> rar(f, password) { a -> val hs = a.fileHeaders; hs.forEachIndexed { i, h -> val p = h.fileName.replace('\\', '/'); work.progress(i / hs.size.toFloat(), p.substringAfterLast('/')); if (!h.isDirectory && want(p)) a.getInputStream(h).use { put(p, it) } } }
            "tar", "tgz" -> tar(f) { t -> while (true) { val e = t.nextEntry ?: break; work.progress(null, e.name.substringAfterLast('/')); if (e.isFile && want(e.name)) put(e.name, t) } }
            "gz", "bz2", "xz", "zst" -> open(f).use { work.progress(null, f.name); put(list(f, format).first().path, it) }
            "iso" -> Iso(f).use { iso -> iso.entries.filter { !it.dir && want(it.path) }.let { es -> es.forEachIndexed { i, e -> work.progress(i / es.size.toFloat(), e.name); put(e.path, iso.open(e)) } } }
            else -> fail("OmniFile can't unpack ${Formats[format].label} files.")
        }
        if (made.isEmpty()) fail("There was nothing to extract.")
        return made
    }

    private inline fun seven(f: File, pw: String?, b: (SevenZFile) -> Unit) = try { SevenZFile.builder().setFile(f).setPassword(pw?.toCharArray()).setMaxMemoryLimitKb(700_000).get().use(b) }
        catch (e: org.apache.commons.compress.PasswordRequiredException) { throw NeedsPassword() } catch (e: java.io.IOException) { if (pw != null) throw NeedsPassword("That password doesn't open this archive.") else fail("This 7Z archive is damaged or uses a method OmniFile doesn't have.", e) }
    private inline fun rar(f: File, pw: String?, b: (Archive) -> Unit) = try { Archive(f, pw).use { a -> if (a.isEncrypted && pw == null) throw NeedsPassword(); b(a) } }
        catch (e: com.github.junrar.exception.UnsupportedRarV5Exception) { fail("This is a RAR5 archive. OmniFile opens RAR4 and older.") } catch (e: com.github.junrar.exception.RarException) { fail("This RAR archive is damaged or the password is wrong.", e) }
    /** Decompresses one stream, whichever of the four kinds it is. */
    fun open(f: File): InputStream { val s = f.inputStream().buffered(1 shl 16); val name = CompressorStreamFactory.detect(s); return if (name == CompressorStreamFactory.ZSTANDARD) com.github.luben.zstd.ZstdInputStream(s) else CompressorStreamFactory(true, 700_000).createCompressorInputStream(name, s) }
    private inline fun tar(f: File, b: (TarArchiveInputStream) -> Unit) { val h = ByteArray(6); f.inputStream().use { it.read(h) }; val packed = h[0] == 0x1F.toByte() || h[0] == 'B'.code.toByte() && h[1] == 'Z'.code.toByte() && h[2] == 'h'.code.toByte() || h[0] == 0xFD.toByte() || h[0] == 0x28.toByte() && h[1] == 0xB5.toByte(); TarArchiveInputStream(if (packed) open(f) else f.inputStream().buffered(1 shl 16)).use(b) }

    /** Creates an archive. [kind] is zip, 7z, tar, tar.gz, tar.bz2, tar.xz or tar.zst; [level] is 1 (fast) to 9 (small). */
    fun create(inputs: List<File>, out: File, kind: String, level: Int, password: String?, work: Work) {
        val files = inputs.flatMap { r -> if (r.isDirectory) r.walkTopDown().filter { it.isFile }.map { it to r.name + "/" + it.relativeTo(r).path }.toList() else listOf(r to r.name) }
        if (files.isEmpty()) fail("There is nothing to pack."); val seen = HashSet<String>()
        val named = files.map { (f, n) -> var x = n; var i = 2; while (!seen.add(x)) x = Names.base(n) + " (${i++})" + n.removePrefix(Names.base(n)); f to x }
        val total = named.sumOf { it.first.length() }.coerceAtLeast(1); var done = 0L
        fun pump(f: File, o: (ByteArray, Int) -> Unit) = f.inputStream().use { i -> val b = ByteArray(1 shl 16); while (true) { val n = i.read(b); if (n < 0) break; o(b, n); done += n; work.progress(done.toFloat() / total, f.name) } }
        when {
            kind == "zip" -> wrap { val z = ZipFile(out, password?.toCharArray()); named.forEach { (f, n) -> work.progress(done.toFloat() / total, f.name); z.addFile(f, ZipParameters().apply { fileNameInZip = n; compressionLevel = when { level <= 1 -> CompressionLevel.FASTEST; level <= 4 -> CompressionLevel.FAST; level <= 7 -> CompressionLevel.NORMAL; else -> CompressionLevel.ULTRA }; if (password != null) { isEncryptFiles = true; encryptionMethod = EncryptionMethod.AES; aesKeyStrength = AesKeyStrength.KEY_STRENGTH_256 } }); done += f.length() } }
            kind == "7z" -> { if (password != null) fail("OmniFile can't create 7Z archives with a password. Use ZIP for that."); SevenZOutputFile(out).use { z -> z.setContentMethods(listOf(org.apache.commons.compress.archivers.sevenz.SevenZMethodConfiguration(org.apache.commons.compress.archivers.sevenz.SevenZMethod.LZMA2, lzma(level)))); named.forEach { (f, n) -> z.putArchiveEntry(z.createArchiveEntry(f, n)); pump(f) { b, k -> z.write(b, 0, k) }; z.closeArchiveEntry() } } }
            kind.startsWith("tar") -> { if (password != null) fail("TAR archives can't have a password. Use ZIP for that."); TarArchiveOutputStream(compressor(out.outputStream().buffered(1 shl 16), kind.substringAfter("tar.", ""), level), "UTF-8").use { t -> t.setLongFileMode(TarArchiveOutputStream.LONGFILE_POSIX); t.setBigNumberMode(TarArchiveOutputStream.BIGNUMBER_POSIX); t.setAddPaxHeadersForNonAsciiNames(true); named.forEach { (f, n) -> t.putArchiveEntry(TarArchiveEntry(f, n)); pump(f) { b, k -> t.write(b, 0, k) }; t.closeArchiveEntry() } } }
            else -> fail("OmniFile can't create ${kind.uppercase()} archives.")
        }
    }
    /** LZMA2 with a window this phone has the memory for. The encoder needs about twelve times its window. */
    private fun lzma(level: Int) = org.tukaani.xz.LZMA2Options(level.coerceIn(1, 7)).apply { dictSize = minOf(dictSize.toLong(), Runtime.getRuntime().maxMemory() / 32).toInt().coerceAtLeast(1 shl 20) }
    fun compressor(o: OutputStream, kind: String, level: Int): OutputStream = when (kind) {
        "gz" -> object : java.util.zip.GZIPOutputStream(o, 1 shl 16) { init { def.setLevel(level.coerceIn(1, 9)) } }
        "bz2" -> org.apache.commons.compress.compressors.bzip2.BZip2CompressorOutputStream(o, level.coerceIn(1, 9)); "xz" -> org.tukaani.xz.XZOutputStream(o, lzma(level)); "zst" -> com.github.luben.zstd.ZstdOutputStream(o, level * 2); else -> o
    }

    /** Minimal ISO 9660 reader, with Joliet names. */
    private class Iso(f: File) : AutoCloseable {
        private val r = RandomAccessFile(f, "r"); val entries = ArrayList<Entry>(); private val at = HashMap<String, Pair<Long, Long>>(); private var joliet = false
        init {
            var root: ByteArray? = null; var s = 16
            while (s < 64) { val b = sector(s.toLong(), 2048); val t = b[0].toInt() and 255; if (String(b, 1, 5, Charsets.US_ASCII) != "CD001" || t == 255) break
                if (t == 1 && root == null) root = b.copyOfRange(156, 190); if (t == 2 && b[88] == '%'.code.toByte() && b[89] == '/'.code.toByte()) { root = b.copyOfRange(156, 190); joliet = true }; s++ }
            root?.let { walk(le(it, 2), le(it, 10), "", 0) } ?: fail("This disc image has no ISO 9660 folder, so it can't be opened.")
        }
        private fun sector(n: Long, len: Int) = ByteArray(len).also { r.seek(n * 2048); r.readFully(it) }
        private fun le(b: ByteArray, o: Int) = (0..3).fold(0L) { a, i -> a or ((b[o + i].toLong() and 255) shl (8 * i)) }
        private fun walk(lba: Long, len: Long, path: String, depth: Int) {
            if (depth > 32 || len > 64_000_000 || entries.size > maxEntries) return
            val b = sector(lba, len.toInt()); var i = 0
            while (i < b.size) { val l = b[i].toInt() and 255; if (l == 0) { i = (i / 2048 + 1) * 2048; continue }; val nl = b[i + 32].toInt() and 255; val dir = b[i + 25].toInt() and 2 != 0
                if (!(nl == 1 && b[i + 33] in 0..1)) { val n = String(b, i + 33, nl, if (joliet) Charsets.UTF_16BE else Charsets.ISO_8859_1).substringBefore(';').trimEnd('.'); val p = path + n; val a = le(b, i + 2); val z = le(b, i + 10)
                    entries.add(Entry(if (dir) "$p/" else p, if (dir) 0 else z, 0, dir, 0)); if (dir) walk(a, z, "$p/", depth + 1) else at[p] = a to z }
                i += l }
        }
        fun open(e: Entry): InputStream { val (a, z) = at.getValue(e.path); r.seek(a * 2048); var left = z; return object : InputStream() { override fun read(): Int { if (left <= 0) return -1; left--; return r.read() }; override fun read(b: ByteArray, o: Int, l: Int): Int { if (left <= 0) return -1; val n = r.read(b, o, minOf(l.toLong(), left).toInt()); left -= n; return n } } }
        override fun close() = r.close()
    }
}
