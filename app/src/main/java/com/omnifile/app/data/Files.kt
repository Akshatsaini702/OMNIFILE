package com.omnifile.app.data

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import com.omnifile.engine.*
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.*
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

data class Item(val file: File, val name: String, val dir: Boolean, val size: Long, val time: Long, val format: Format?) { val path get() = file.path; val family get() = format?.family ?: Family.OTHER }
data class Usage(val total: Long, val used: Long, val by: Map<Family, Long>)

/** File access: everything on the phone when allowed, picked files always. */
@Singleton class FileRepo @Inject constructor(@ApplicationContext private val c: Context, private val recents: RecentDao) {
    val root: File = Environment.getExternalStorageDirectory()
    val hasAll get() = if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager() else c.checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE) == android.content.pm.PackageManager.PERMISSION_GRANTED
    /** Finished work goes to Download/OmniFile, where every other app can find it. */
    val outDir: File get() = (if (Build.VERSION.SDK_INT >= 30) File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "OmniFile") else File(c.getExternalFilesDir(null), "OmniFile")).apply { mkdirs() }.let { if (it.canWrite() || it.mkdirs()) it else File(c.getExternalFilesDir(null), "OmniFile").apply { mkdirs() } }
    private val inbox = File(c.filesDir, "inbox")
    val work = File(c.cacheDir, "work")

    fun item(f: File) = Item(f, f.name, f.isDirectory, if (f.isDirectory) 0 else f.length(), f.lastModified(), if (f.isDirectory) null else Formats.byExtension(f.name))
    suspend fun list(d: File, hidden: Boolean): List<Item> = withContext(Dispatchers.IO) { d.listFiles().orEmpty().filter { hidden || !it.name.startsWith(".") }.map(::item) }

    /** Indexed search across the phone by name, and optionally by kind. */
    suspend fun search(q: String, family: Family?, limit: Int = 600): List<Item> = withContext(Dispatchers.IO) {
        val out = ArrayList<Item>(); val words = q.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        val sel = StringBuilder("${MediaStore.Files.FileColumns.SIZE} > 0"); val args = ArrayList<String>(); words.forEach { sel.append(" AND ${MediaStore.Files.FileColumns.DATA} LIKE ? ESCAPE '\\'"); args.add("%" + it.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%") }
        if (family != null) { val ex = Formats.all.filter { it.family == family }.flatMap { it.ext }; sel.append(ex.joinToString(" OR ", " AND (", ")") { "${MediaStore.Files.FileColumns.DATA} LIKE ?" }); ex.forEach { args.add("%.$it") } }
        c.contentResolver.query(MediaStore.Files.getContentUri("external"), arrayOf(MediaStore.Files.FileColumns.DATA), sel.toString(), args.toTypedArray(), "${MediaStore.Files.FileColumns.DATE_MODIFIED} DESC")?.use { k -> while (k.moveToNext() && out.size < limit) { val f = File(k.getString(0) ?: continue); if (f.isFile && f.canRead() && words.all { f.name.contains(it, true) } && (family == null || Formats.byExtension(f.name)?.family == family)) out.add(item(f)) } }
        out
    }
    suspend fun usage(): Usage = withContext(Dispatchers.IO) {
        val s = StatFs(root.path); val by = HashMap<Family, Long>()
        runCatching { c.contentResolver.query(MediaStore.Files.getContentUri("external"), arrayOf(MediaStore.Files.FileColumns.DATA, MediaStore.Files.FileColumns.SIZE), "${MediaStore.Files.FileColumns.SIZE} > 0", null, null)?.use { k -> while (k.moveToNext()) { val f = Formats.byExtension(k.getString(0) ?: continue)?.family ?: continue; by[f] = (by[f] ?: 0) + k.getLong(1) } } }
        Usage(s.totalBytes, s.totalBytes - s.availableBytes, by)
    }

    /** A real file for any Uri. Files we may already read directly are used in place; the rest are copied in. */
    suspend fun import(uri: Uri): File = withContext(Dispatchers.IO) {
        if (uri.scheme == "file") return@withContext File(uri.path!!).also { if (it.canonicalPath.startsWith(c.dataDir.canonicalPath)) fail("That file can't be opened.") }
        var name = "file"; var size = -1L
        c.contentResolver.query(uri, null, null, null, null)?.use { k -> if (k.moveToFirst()) { k.getColumnIndex(OpenableColumns.DISPLAY_NAME).takeIf { it >= 0 }?.let { name = k.getString(it) ?: name }; k.getColumnIndex(OpenableColumns.SIZE).takeIf { it >= 0 && !k.isNull(it) }?.let { size = k.getLong(it) } } }
        name = Names.clean(name); if ('.' !in name) c.contentResolver.getType(uri)?.let { t -> Formats.all.firstOrNull { it.mime == t }?.let { name += "." + it.ext[0] } }
        if (hasAll) direct(uri)?.takeIf { it.canRead() && it.length() == size }?.let { return@withContext it }
        val dir = File(inbox, Checksums_short(uri.toString())).apply { mkdirs() }; val f = File(dir, name)
        if (f.exists() && size > 0 && f.length() == size) return@withContext f
        try { (c.contentResolver.openInputStream(uri) ?: fail("That file can't be read.")).use { i -> f.outputStream().use { o -> val b = ByteArray(1 shl 17); while (true) { val n = i.read(b); if (n < 0) break; ensureActive(); o.write(b, 0, n) } } } } catch (e: SecurityException) { f.delete(); fail("OmniFile no longer has permission to read that file. Open it again from where it's kept.") } catch (e: java.io.IOException) { f.delete(); fail("That file couldn't be copied: ${e.message}") }
        f
    }
    private fun Checksums_short(s: String) = java.security.MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).take(8).joinToString("") { "%02x".format(it) }
    private fun direct(u: Uri): File? = runCatching { val id = android.provider.DocumentsContract.getDocumentId(u); if (id.startsWith("primary:")) File(root, id.removePrefix("primary:")) else if (id.startsWith("raw:")) File(id.removePrefix("raw:")) else null }.getOrNull()

    suspend fun opened(f: File, name: String, format: Format) { val old = recents.get(f.path); recents.put(Recent(f.path, name, format.id, f.length(), System.currentTimeMillis(), old?.starred ?: false, old?.position ?: "")) }
    fun uri(f: File): Uri = FileProvider.getUriForFile(c, "${c.packageName}.files", f)
    fun mime(f: File) = Formats.byExtension(f.name)?.mime ?: "application/octet-stream"
    fun shareIntent(files: List<File>): Intent { val us = ArrayList(files.map { uri(it) }); val i = if (us.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, us[0]) else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, us); i.type = files.map { mime(it) }.distinct().singleOrNull() ?: "*/*"; i.clipData = ClipData.newRawUri("", us[0]).apply { us.drop(1).forEach { addItem(ClipData.Item(it)) } }; i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION); return Intent.createChooser(i, null) }
    fun scan(files: List<File>) = MediaScannerConnection.scanFile(c, files.map { it.path }.toTypedArray(), null, null)

    // ----- file actions. Nothing is ever overwritten; a clash gets a new name.
    suspend fun copy(items: List<File>, to: File, move: Boolean, progress: (String) -> Unit) = withContext(Dispatchers.IO) {
        val made = ArrayList<File>(); items.forEach { s -> progress(s.name); if (to.canonicalPath == s.canonicalPath || to.canonicalPath.startsWith(s.canonicalPath + "/")) fail("\"${s.name}\" can't go inside itself."); if (move && s.parentFile == to) return@forEach
            val d = Names.free(to, if (s.isDirectory) s.name else Names.base(s.name), if (s.isDirectory) "" else s.name.removePrefix(Names.base(s.name)).removePrefix("."))
            if (move && s.renameTo(d)) { made.add(d); return@forEach }
            if (to.usableSpace < s.walk().filter { it.isFile }.sumOf { it.length() }) fail("There isn't enough free space for \"${s.name}\".")
            if (!s.copyRecursively(d)) fail("\"${s.name}\" couldn't be copied."); d.setLastModified(s.lastModified()); if (move && !s.deleteRecursively()) fail("\"${s.name}\" was copied, but the original couldn't be removed."); made.add(d) }
        scan(items + made); made }
    suspend fun rename(f: File, name: String): File = withContext(Dispatchers.IO) { val n = name.trim(); if (n.isEmpty() || n != Names.clean(n)) fail("Names can't be empty or contain / \\ : * ? \" < > |"); val d = File(f.parentFile, n); if (d.exists() && !d.name.equals(f.name, true)) fail("There is already a \"$n\" here."); if (!f.renameTo(d)) fail("This file can't be renamed."); recents.get(f.path)?.let { recents.delete(f.path); recents.put(it.copy(path = d.path, name = n)) }; scan(listOf(f, d)); d }
    /** "Trip {n}" over files keeps each extension and numbers from 1. */
    suspend fun renameAll(items: List<File>, pattern: String): Int { val w = "${items.size}".length; val p = if ("{n}" in pattern) pattern else "$pattern {n}"; items.forEachIndexed { i, f -> val e = f.name.removePrefix(Names.base(f.name)); val want = p.replace("{n}", "${i + 1}".padStart(w, '0')).replace("{name}", Names.base(f.name)) + e; if (want != f.name) rename(f, want) }; return items.size }
    suspend fun delete(items: List<File>) = withContext(Dispatchers.IO) { items.forEach { if (!it.deleteRecursively()) fail("\"${it.name}\" couldn't be deleted."); recents.delete(it.path) }; scan(items) }
    suspend fun folder(at: File, name: String) = withContext(Dispatchers.IO) { val d = File(at, Names.clean(name)); if (d.exists()) fail("There is already a \"${d.name}\" here."); if (!d.mkdir()) fail("A folder can't be made here."); d }
    suspend fun cacheSize() = withContext(Dispatchers.IO) { (listOf(inbox, c.cacheDir).sumOf { d -> d.walk().filter { it.isFile }.sumOf { it.length() } }) }
    /** Clears what a crash or a closed app left behind: decrypted copies, unpacked files, half-finished work. Only things older than this start of the app are touched. */
    suspend fun sweep(started: Long) = withContext(Dispatchers.IO) { work.listFiles()?.forEach { if (it.lastModified() < started) it.deleteRecursively() }; c.cacheDir.listFiles()?.forEach { if (it.isFile && it.lastModified() < started) it.delete() }
        // Private copies of files from other apps stay only while they are in the recent list.
        val known = recents.paths().toSet(); inbox.listFiles()?.forEach { d -> if (d.lastModified() < started - 86_400_000L && d.walk().none { it.path in known }) d.deleteRecursively() } }
    suspend fun clearCache() = withContext(Dispatchers.IO) { inbox.deleteRecursively(); c.cacheDir.listFiles()?.forEach { it.deleteRecursively() } }

    /** Saves edited work next to the original when possible, otherwise to Download/OmniFile. Writes aside first, so a failure can't harm the original. */
    suspend fun saveAs(original: File, name: String, overwrite: Boolean, write: (File) -> Unit): File = withContext(Dispatchers.IO) {
        work.mkdirs(); val ext = name.removePrefix(Names.base(name)).removePrefix("."); val tmp = File(work, "s_${System.nanoTime()}.$ext")
        try { write(tmp); Formats.byExtension(name)?.let { if (it.family != Family.CODE) Validator.check(tmp, it.id) }
            val direct = original.canWrite() && !original.path.startsWith(inbox.path) && original.exists(); val to = if (overwrite && direct) original else Names.free(if (direct && original.parentFile?.canWrite() == true) original.parentFile!! else outDir, Names.base(name), ext)
            val part = File(to.parentFile, ".${to.name}.part"); tmp.copyTo(part, true); if (!part.renameTo(to)) { part.copyTo(to, true); part.delete() }; scan(listOf(to)); to
        } finally { tmp.delete() }
    }
    fun canOverwrite(f: File) = f.canWrite() && !f.path.startsWith(inbox.path)
}
