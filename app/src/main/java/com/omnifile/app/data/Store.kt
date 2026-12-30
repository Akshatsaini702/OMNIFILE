package com.omnifile.app.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.room.*
import com.omnifile.engine.JobOutcome
import com.omnifile.engine.JobSpec
import com.omnifile.engine.Jobs
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import javax.inject.Inject
import javax.inject.Singleton

/** Everything the person can change about how OmniFile looks, feels and behaves. */
@Serializable
data class Prefs(
    val mode: String = "system", val darkTheme: String = "obsidian", val lightTheme: String = "arctic", val accent: Int? = null, val background: Int? = null,
    val liquid: Boolean = true, val glass: Float = 1f, val blur: Float = .5f, val clear: Float = .5f, val shine: Float = .6f, val glow: Float = 1f, val tilt: Boolean = true, val corner: Float = 1f, val compact: Boolean = false,
    val motion: Float = 1f, val followSystemMotion: Boolean = true,
    val haptics: Boolean = true, val hapticStrength: Int = 1, val hapticNav: Boolean = true, val hapticEdit: Boolean = true, val hapticFiles: Boolean = true, val hapticAlerts: Boolean = true, val hapticSlide: Boolean = true, val hapticGesture: Boolean = true,
    val quick: List<String> = listOf("pdf", "image", "video", "audio", "office", "convert", "compress", "scan", "archive", "code"), val home: List<String> = listOf("recent", "quick", "activity", "storage"),
    val grid: Boolean = false, val sort: String = "date", val showHidden: Boolean = false, val codeWrap: Boolean = true, val codeSize: Int = 14, val ocr: String = "en,hi",
)

private val Context.store by preferencesDataStore("omnifile")
@Singleton class PrefStore @Inject constructor(@ApplicationContext private val c: Context) {
    private val key = stringPreferencesKey("prefs"); private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val state: StateFlow<Prefs?> = c.store.data.map { p -> p[key]?.let { runCatching { Jobs.json.decodeFromString<Prefs>(it) }.getOrNull() } ?: Prefs() }.stateIn(scope, SharingStarted.Eagerly, null)
    fun update(f: (Prefs) -> Prefs) { scope.launch { c.store.edit { p -> val old = p[key]?.let { runCatching { Jobs.json.decodeFromString<Prefs>(it) }.getOrNull() } ?: Prefs(); p[key] = Jobs.json.encodeToString(Prefs.serializer(), f(old)) } } }
}

@Entity(tableName = "recent") data class Recent(@PrimaryKey val path: String, val name: String, val format: String, val size: Long, val openedAt: Long, val starred: Boolean = false, val position: String = "")
@Entity(tableName = "task") data class TaskRow(@PrimaryKey val id: String, val spec: String, val title: String, val state: String, val progress: Float?, val step: String, val outcome: String?, val error: String?, val createdAt: Long) {
    val job: JobSpec get() = Jobs.json.decodeFromString(spec); val result: JobOutcome? get() = outcome?.let { Jobs.json.decodeFromString(it) }; val active get() = state == "queued" || state == "running"
}
@Dao interface RecentDao {
    @Query("SELECT * FROM recent ORDER BY openedAt DESC LIMIT 60") fun all(): Flow<List<Recent>>
    @Query("SELECT * FROM recent WHERE path = :p") suspend fun get(p: String): Recent?
    @Upsert suspend fun put(r: Recent)
    @Query("UPDATE recent SET starred = :s WHERE path = :p") suspend fun star(p: String, s: Boolean)
    @Query("UPDATE recent SET position = :v WHERE path = :p") suspend fun position(p: String, v: String)
    @Query("SELECT path FROM recent") suspend fun paths(): List<String>
    @Query("DELETE FROM recent WHERE path = :p") suspend fun delete(p: String)
    @Query("DELETE FROM recent WHERE starred = 0") suspend fun clear()
}
@Dao interface TaskDao {
    @Query("SELECT * FROM task ORDER BY createdAt DESC LIMIT 100") fun all(): Flow<List<TaskRow>>
    @Query("SELECT * FROM task WHERE id = :id") fun watch(id: String): Flow<TaskRow?>
    @Query("SELECT * FROM task WHERE id = :id") suspend fun get(id: String): TaskRow?
    @Query("SELECT * FROM task") suspend fun now(): List<TaskRow>
    @Upsert suspend fun put(t: TaskRow)
    @Query("UPDATE task SET progress = :p, step = :s, state = 'running' WHERE id = :id AND state IN ('queued','running')") suspend fun progress(id: String, p: Float?, s: String)
    @Query("UPDATE task SET state = :state, outcome = :outcome, error = :error, progress = NULL WHERE id = :id") suspend fun finish(id: String, state: String, outcome: String?, error: String?)
    @Query("DELETE FROM task WHERE state NOT IN ('queued','running')") suspend fun clear()
}
@Database(entities = [Recent::class, TaskRow::class], version = 1, exportSchema = false) abstract class Db : RoomDatabase() { abstract fun recent(): RecentDao; abstract fun task(): TaskDao }

@Module @InstallIn(SingletonComponent::class) object DbModule {
    @Provides @Singleton fun db(@ApplicationContext c: Context): Db = Room.databaseBuilder(c, Db::class.java, "omnifile.db").fallbackToDestructiveMigration().build()
    @Provides fun recent(d: Db) = d.recent()
    @Provides fun task(d: Db) = d.task()
}
