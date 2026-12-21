/*
 * Qeyvacy – Passwort-Manager für GrapheneOS
 * GPL v3 – siehe LICENSE
 */
package at.qeyvacy.app.ime

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Ein Eintrag der Zwischenablage. */
data class Clip(val id: Long, val text: String, val time: Long)

/**
 * Zwischenablage der Tastatur.
 * - Zuletzt kopiert: nur im Speicher, verschwindet nach einer Stunde (oder beim Neustart).
 * - Angeheftet: bleibt dauerhaft, verschlüsselt auf dem Handy gespeichert.
 * Als vertraulich markierte Inhalte (z. B. Passwörter) werden nie übernommen.
 */
object ClipStore {
    const val RECENT_TTL_MS = 60 * 60 * 1000L
    private const val MAX_RECENT = 20
    private const val MAX_PINNED = 100
    // Große Texte (z. B. ganze Artikel) erlauben; zur Anzeige wird nur der Anfang verwendet
    private const val MAX_LEN = 50_000
    private const val KEY_ALIAS = "qeyvacy_keyboard_clips"

    private val recent = ArrayList<Clip>()
    private val pinned = ArrayList<Clip>()
    private var loaded = false
    private var nextId = 1L
    private lateinit var file: File

    @Synchronized
    fun load(context: Context) {
        if (loaded) return
        loaded = true
        file = File(File(context.noBackupFilesDir, "keyboard").apply { mkdirs() }, "clips.bin")
        try {
            if (!file.exists()) return
            val bytes = file.readBytes()
            if (bytes.size < 13) return
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, 12))
            val arr = JSONArray(String(cipher.doFinal(bytes, 12, bytes.size - 12), Charsets.UTF_8))
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val t = o.optString("t")
                if (t.isNotEmpty()) pinned.add(Clip(nextId++, t, o.optLong("z")))
            }
        } catch (_: Exception) {
            pinned.clear()
        }
    }

    @Synchronized
    fun add(text: String) {
        val t = text.trim()
        if (t.isEmpty() || t.length > MAX_LEN) return
        recent.removeAll { it.text == t }
        recent.add(0, Clip(nextId++, t, System.currentTimeMillis()))
        while (recent.size > MAX_RECENT) recent.removeAt(recent.lastIndex)
    }

    @Synchronized
    fun recent(): List<Clip> {
        val now = System.currentTimeMillis()
        recent.removeAll { now - it.time > RECENT_TTL_MS }
        // Angeheftete bleiben trotzdem unter „Zuletzt kopiert“ sichtbar
        return recent.toList()
    }

    @Synchronized
    fun pinned(): List<Clip> = pinned.toList()

    @Synchronized
    fun pin(clip: Clip) {
        if (pinned.any { it.text == clip.text }) return
        pinned.add(0, Clip(nextId++, clip.text, System.currentTimeMillis()))
        while (pinned.size > MAX_PINNED) pinned.removeAt(pinned.lastIndex)
        save()
    }

    @Synchronized
    fun unpin(clip: Clip) {
        pinned.removeAll { it.text == clip.text }
        save()
    }

    /** Angehefteten Eintrag in der Reihenfolge verschieben (-1 = nach oben). */
    @Synchronized
    fun move(clip: Clip, delta: Int) {
        val i = pinned.indexOfFirst { it.text == clip.text }
        if (i < 0) return
        val j = (i + delta).coerceIn(0, pinned.lastIndex)
        if (i == j) return
        val item = pinned.removeAt(i)
        pinned.add(j, item)
        save()
    }

    @Synchronized
    fun delete(clip: Clip) {
        recent.removeAll { it.id == clip.id }
        if (pinned.removeAll { it.id == clip.id }) save()
    }

    @Synchronized
    fun clearRecent() = recent.clear()

    private fun save() {
        if (!loaded) return
        try {
            val arr = JSONArray()
            pinned.forEach { arr.put(JSONObject().put("t", it.text).put("z", it.time)) }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key())
            val out = cipher.iv + cipher.doFinal(arr.toString().toByteArray(Charsets.UTF_8))
            val tmp = File(file.parentFile, "clips.tmp")
            tmp.writeBytes(out)
            if (!tmp.renameTo(file)) {
                file.writeBytes(out)
                tmp.delete()
            }
        } catch (_: Exception) {
        }
    }

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }
}
