package com.omnifile.app.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.omnifile.engine.Jobs
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import java.io.File
import java.security.KeyStore
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Passwords for work that hasn't finished yet, and nothing else. They are encrypted with a key that never leaves the
 * Android Keystore, kept out of backups, and deleted as soon as the work ends. If the Keystore can't be used they stay
 * in memory only, so the worst case is typing one again, never a readable copy on disk.
 */
@Singleton class Vault @Inject constructor(@ApplicationContext c: Context) {
    private val dir = File(c.noBackupFilesDir, "vault"); private val memory = ConcurrentHashMap<String, Map<String, String>>(); private val shape = MapSerializer(String.serializer(), String.serializer())
    private fun key(): SecretKey { val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }; (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run { init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build()); generateKey() } }
    fun put(id: String, secrets: Map<String, String>) { if (secrets.isEmpty()) return; memory[id] = secrets
        try { dir.mkdirs(); val x = Cipher.getInstance(MODE); x.init(Cipher.ENCRYPT_MODE, key()); x.updateAAD(id.toByteArray()); val body = x.doFinal(Jobs.json.encodeToString(shape, secrets).toByteArray()); File(dir, id).writeBytes(byteArrayOf(x.iv.size.toByte()) + x.iv + body) } catch (e: Exception) { File(dir, id).delete() } }
    fun get(id: String): Map<String, String>? = memory[id] ?: try { val b = File(dir, id).readBytes(); val n = b[0].toInt(); val x = Cipher.getInstance(MODE); x.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, b, 1, n)); x.updateAAD(id.toByteArray()); Jobs.json.decodeFromString(shape, String(x.doFinal(b, 1 + n, b.size - 1 - n))) } catch (e: Exception) { null }
    fun drop(id: String) { memory.remove(id); File(dir, id).delete() }
    /** Removes anything whose work no longer exists. */
    fun sweep(live: Set<String>) { memory.keys.filter { it !in live }.forEach { memory.remove(it) }; dir.listFiles()?.filter { it.name !in live }?.forEach { it.delete() } }
    private companion object { const val ALIAS = "omnifile.jobs"; const val MODE = "AES/GCM/NoPadding" }
}
