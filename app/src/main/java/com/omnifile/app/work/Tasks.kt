package com.omnifile.app.work

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.*
import com.omnifile.app.MainActivity
import com.omnifile.app.R
import com.omnifile.app.data.*
import com.omnifile.app.design.Haptics
import com.omnifile.engine.*
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import java.io.File
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/** The queue. Work runs in WorkManager, so it goes on in the background and survives the app closing. */
@Singleton class Tasks @Inject constructor(@ApplicationContext private val c: Context, private val dao: TaskDao, private val db: Db, private val vault: Vault, private val haptics: Haptics) {
    val all = dao.all()
    fun watch(id: String) = dao.watch(id)
    suspend fun start(spec: JobSpec): String {
        val id = UUID.randomUUID(); val (safe, secrets) = split(spec); withContext(Dispatchers.IO) { vault.put(id.toString(), secrets) }; dao.put(TaskRow(id.toString(), Jobs.json.encodeToString(JobSpec.serializer(), safe), spec.title, "queued", null, "Waiting", null, null, System.currentTimeMillis())); haptics.start()
        WorkManager.getInstance(c).enqueueUniqueWork("omnifile", ExistingWorkPolicy.APPEND_OR_REPLACE, OneTimeWorkRequestBuilder<JobWorker>().setId(id).setInputData(workDataOf("id" to id.toString())).build()); return id.toString()
    }
    suspend fun cancel(id: String) { dao.finish(id, "cancelled", null, null); JobWorker.stop.add(id); vault.drop(id) }
    suspend fun clear() = dao.clear()
    /** Anything still marked as running when nothing runs was cut off, for example by a force stop. */
    /** The job as it may be stored, and the passwords that must travel separately. */
    private fun split(s: JobSpec): Pair<JobSpec, Map<String, String>> { val x = s.params.filter { it.key in Jobs.SECRETS && it.value.isNotEmpty() }; return s.copy(params = s.params - Jobs.SECRETS - SEALED + if (x.isEmpty()) emptyMap() else mapOf(SEALED to "1")) to x }
    /** Version 0.9.0 stored passwords with the job. They are taken out once, and the database is rebuilt so no old copy stays in its free space. */
    private suspend fun scrub() { val old = dao.now().filter { r -> runCatching { r.job.params.any { it.key in Jobs.SECRETS && it.value.isNotEmpty() } }.getOrDefault(false) }; if (old.isEmpty()) return
        old.forEach { r -> val (safe, x) = split(r.job); if (r.active) vault.put(r.id, x); dao.put(r.copy(spec = Jobs.json.encodeToString(JobSpec.serializer(), safe))) }
        runCatching { val w = db.openHelper.writableDatabase; w.query("PRAGMA wal_checkpoint(TRUNCATE)").use { it.moveToFirst() }; w.execSQL("VACUUM"); w.query("PRAGMA wal_checkpoint(TRUNCATE)").use { it.moveToFirst() } } }
    suspend fun recover() = withContext(Dispatchers.IO) { scrub(); val live = WorkManager.getInstance(c).getWorkInfosForUniqueWork("omnifile").get().filter { !it.state.isFinished }.map { it.id.toString() }.toSet(); dao.activeIds().filter { it !in live }.forEach { dao.finish(it, "failed", null, "OmniFile was closed before this finished.") }; vault.sweep(live) }
    companion object { const val SEALED = "sealed" }
}
private suspend fun TaskDao.activeIds(): List<String> = all().first().filter { it.active }.map { it.id }

@EntryPoint @InstallIn(SingletonComponent::class) interface WorkDeps { fun tasks(): TaskDao; fun vault(): Vault; fun files(): FileRepo; fun haptics(): Haptics }

class JobWorker(c: Context, p: WorkerParameters) : CoroutineWorker(c, p) {
    override suspend fun doWork(): androidx.work.ListenableWorker.Result = withContext(Dispatchers.IO) {
        val d = EntryPointAccessors.fromApplication(applicationContext, WorkDeps::class.java); val id = inputData.getString("id")!!; val row = d.tasks().get(id); if (row == null || row.state == "cancelled") return@withContext androidx.work.ListenableWorker.Result.success()
        runCatching { setForeground(info(row.title, null)) }
        d.tasks().progress(id, null, "Starting"); var last = 0L; val scope = this
        listOf(File(d.files().work, id), File(d.files().work, "out_$id")).forEach { it.deleteRecursively() }
        val w = Work(File(d.files().work, id), { f, s -> val now = System.currentTimeMillis(); if (now - last > 150 || f == 1f) { last = now; scope.launch { d.tasks().progress(id, f, s); runCatching { setForeground(info(row.title, f)) } } } }, { isStopped || id in stop })
        try {
            val out = File(d.files().work.apply { mkdirs() }, "out_$id"); val job = row.job.let { j -> if (j.params[Tasks.SEALED] != "1") j else j.copy(params = j.params - Tasks.SEALED + (d.vault().get(id) ?: throw EngineException("OmniFile was closed before this ran, so its password was erased. Please start it again."))) }; val r = Jobs.run(job, out, w); val dest = d.files().outDir
            // The name the person chose goes on here, so it works the same for every tool. Numbers follow the order of the results.
            val made = out.listFiles().orEmpty().sortedWith(compareBy({ f -> r.files.indexOfFirst { it == f.path || it.startsWith(f.path + "/") }.let { if (it < 0) Int.MAX_VALUE else it } }, { it.name })); val names = Names.chosen(job.params["saveName"], made.map { it.name to it.isDirectory })
            val moved = made.mapIndexed { i, f -> val t = Names.free(dest, names[i].first, names[i].second); if (!f.renameTo(t)) { f.copyRecursively(t); f.deleteRecursively() }; f to t }
            out.deleteRecursively(); val final = r.files.map { p -> val (f, t) = moved.first { p == it.first.path || p.startsWith(it.first.path + "/") }; t.path + p.removePrefix(f.path) }; d.files().scan(final.map { File(it) })
            d.tasks().finish(id, "done", Jobs.json.encodeToString(JobOutcome.serializer(), r.copy(files = final, shrunk = r.shrunk.map { s -> moved.firstOrNull { it.first.name == s.name }?.let { s.copy(name = it.second.name) } ?: s })), null); if (r.failed.isNotEmpty() || r.shrunk.any { !it.reached }) d.haptics().warn() else d.haptics().done(); note(id, row.title, "Finished")
        } catch (e: CancellationException) { withContext(NonCancellable) { d.tasks().finish(id, "cancelled", null, null) } }
        catch (e: Throwable) { val m = when (e) { is EngineException, is NeedsPassword -> e.message!!; is OutOfMemoryError -> "This file is too large for the phone's memory."; else -> "Something went wrong: ${e.javaClass.simpleName}${e.message?.let { ". " + it.take(160) } ?: ""}" }; android.util.Log.w("OmniFile", "Task ${row.job.op} failed", e); d.tasks().finish(id, if (e is NeedsPassword) "password" else "failed", null, m); d.haptics().failed(); note(id, row.title, m) }
        finally { stop.remove(id); d.vault().drop(id); File(d.files().work, "out_$id").deleteRecursively() }
        androidx.work.ListenableWorker.Result.success()
    }
    override suspend fun getForegroundInfo() = info("OmniFile is working", null)
    private fun nm() = applicationContext.getSystemService(NotificationManager::class.java).apply { createNotificationChannel(NotificationChannel("work", "Work in progress", NotificationManager.IMPORTANCE_LOW)); createNotificationChannel(NotificationChannel("done", "Finished work", NotificationManager.IMPORTANCE_DEFAULT)) }
    private fun open() = PendingIntent.getActivity(applicationContext, 0, Intent(applicationContext, MainActivity::class.java).putExtra("screen", "activity"), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    private fun info(t: String, f: Float?): ForegroundInfo { nm(); val n = NotificationCompat.Builder(applicationContext, "work").setSmallIcon(R.drawable.ic_status).setContentTitle(t).setProgress(100, ((f ?: 0f) * 100).toInt(), f == null).setOngoing(true).setOnlyAlertOnce(true).setContentIntent(open()).build(); return if (Build.VERSION.SDK_INT >= 29) ForegroundInfo(7, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) else ForegroundInfo(7, n) }
    private fun note(id: String, t: String, m: String) { if (MainActivity.visible || Build.VERSION.SDK_INT >= 33 && applicationContext.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) return; nm().notify(id.hashCode(), NotificationCompat.Builder(applicationContext, "done").setSmallIcon(R.drawable.ic_status).setContentTitle(t).setContentText(m).setAutoCancel(true).setContentIntent(open()).build()) }
    companion object { val stop: MutableSet<String> = java.util.Collections.synchronizedSet(HashSet()) }
}
