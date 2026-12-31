package com.omnifile.engine

import java.io.File
import java.security.MessageDigest

/** A failure we can explain. The message is shown to the person as is. */
class EngineException(message: String, cause: Throwable? = null) : Exception(message, cause)
class NeedsPassword(message: String = "This file needs a password") : Exception(message)

fun fail(message: String, cause: Throwable? = null): Nothing = throw EngineException(message, cause)

/** Progress and cancellation handed to every operation. Fractions are measured, never simulated. */
class Work(val cacheDir: File, private val onProgress: (Float?, String) -> Unit = { _, _ -> }, val cancelled: () -> Boolean = { false }) {
    fun progress(fraction: Float?, step: String) { check(); onProgress(fraction?.coerceIn(0f, 1f), step) }
    fun check() { if (cancelled()) throw kotlinx.coroutines.CancellationException("Cancelled") }
    fun slice(from: Float, to: Float, prefix: String = "") = Work(cacheDir, { f, s -> onProgress(f?.let { from + (to - from) * it }, if (prefix.isEmpty()) s else prefix) }, cancelled)
    fun temp(ext: String): File = File(cacheDir.apply { mkdirs() }, "t_${System.nanoTime()}.$ext")
    fun tempDir(): File = File(cacheDir, "d_${System.nanoTime()}").apply { mkdirs() }
}

/** What compressing one file did. [target] is 0 when none was asked for, and [lost] says in plain words what was given up. */
@kotlinx.serialization.Serializable data class Shrunk(val name: String, val before: Long, val after: Long, val target: Long = 0, val reached: Boolean = true, val how: String = "", val lost: String = "")
data class Result(val files: List<File>, val note: String = "", val shrunk: List<Shrunk> = emptyList())

object Names {
    fun base(name: String): String = name.replace(Regex("\\.(tar\\.\\w+|[A-Za-z0-9]{1,8})$"), "").ifBlank { name }
    fun clean(name: String): String = name.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").trim().take(150).ifBlank { "file" }
    /** What a person typed as a name, without the ending, which always follows the file's real type. Null when nothing usable is left. */
    fun typed(v: String, ext: String): String? { var n = v.trim(); if (ext.isNotEmpty() && n.endsWith(".$ext", true)) n = n.dropLast(ext.length + 1)
        n = n.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").trimStart('.', ' ').trimEnd('.', ' '); while (n.toByteArray().size > 200) n = n.dropLast(1); return n.trimEnd('.', ' ').ifEmpty { null } }
    /** New names for [files], keeping each ending: "Trip.pdf" for one, "Trip 1.jpg", "Trip 2.jpg" for several. Folders have no ending. */
    fun chosen(want: String?, files: List<Pair<String, Boolean>>): List<Pair<String, String>> { val own = files.map { (n, dir) -> if (dir) n to "" else base(n) to n.removePrefix(base(n)).removePrefix(".") }
        val w = "${files.size}".length; return own.mapIndexed { i, (b, e) -> val n = want?.let { typed(it, e) } ?: return@mapIndexed b to e; (if (files.size == 1) n else "$n ${"${i + 1}".padStart(w, '0')}") to e } }
    /** A path in [dir] that does not exist yet: "name.ext", "name (2).ext", ... */
    fun free(dir: File, base: String, ext: String): File {
        dir.mkdirs()
        val b = clean(base); val e = if (ext.isEmpty()) "" else ".$ext"
        var f = File(dir, "$b$e"); var i = 2
        while (f.exists()) f = File(dir, "$b (${i++})$e")
        return f
    }
}

fun formatSize(bytes: Long): String = when {
    bytes < 1000 -> "$bytes B"
    bytes < 10_000 -> String.format(java.util.Locale.US, "%.1f KB", bytes / 1000.0).replace(".0 ", " ")
    bytes < 1_000_000 -> "${bytes / 1000} KB"
    bytes < 1_000_000_000 -> String.format(java.util.Locale.US, "%.1f MB", bytes / 1e6)
    else -> String.format(java.util.Locale.US, "%.2f GB", bytes / 1e9)
}

object Checksums {
    fun of(file: File, algorithm: String, work: Work? = null): String {
        val md = MessageDigest.getInstance(algorithm)
        val total = file.length().coerceAtLeast(1); var done = 0L
        file.inputStream().use { i ->
            val buf = ByteArray(1 shl 18)
            while (true) { val n = i.read(buf); if (n < 0) break; md.update(buf, 0, n); done += n; work?.progress(done.toFloat() / total, algorithm) }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    /** Groups of files with identical contents: same size first, then the same SHA-256. */
    fun duplicates(files: List<File>, work: Work): List<List<File>> {
        val groups = files.filter { it.isFile && it.length() > 0 }.groupBy { it.length() }.values.filter { it.size > 1 }
        val total = groups.sumOf { it.size }.coerceAtLeast(1); var n = 0
        return groups.flatMap { g -> g.groupBy { work.progress(n++ / total.toFloat(), it.name); of(it, "SHA-256") }.values.filter { it.size > 1 } }
            .sortedByDescending { it.first().length() * (it.size - 1) }
    }
}
