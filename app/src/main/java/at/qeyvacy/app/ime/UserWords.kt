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

/**
 * Gelernte Wörter der Qeyvacy-Tastatur – nur auf diesem Handy, verschlüsselt mit einem Schlüssel
 * im Sicherheitschip. Aus Passwortfeldern und Inkognito-Feldern wird nie etwas gelernt.
 */
object UserWords {
    private const val KEY_ALIAS = "qeyvacy_keyboard_words"
    private const val MAX_WORDS = 5_000
    private const val MAX_NEXT = 3_000

    private class Entry(var word: String, var count: Int, var last: Long, var confirmed: Boolean = false)

    private val words = HashMap<String, Entry>()
    private val next = HashMap<String, HashMap<String, Int>>()
    private var loaded = false
    private var dirty = false
    private lateinit var file: File

    @Synchronized
    fun load(context: Context) {
        if (loaded) return
        file = File(File(context.noBackupFilesDir, "keyboard").apply { mkdirs() }, "words.bin")
        loaded = true
        try {
            if (!file.exists()) return
            val bytes = file.readBytes()
            if (bytes.size < 13) return
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, 12))
            val json = JSONObject(String(cipher.doFinal(bytes, 12, bytes.size - 12), Charsets.UTF_8))
            val arr = json.optJSONArray("w") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val w = o.optString("t")
                if (w.isNotEmpty()) words[w.lowercase()] = Entry(w, o.optInt("c"), o.optLong("l"), o.optBoolean("k", false))
            }
            val nx = json.optJSONObject("n") ?: JSONObject()
            nx.keys().forEach { prev ->
                val m = HashMap<String, Int>()
                val o = nx.optJSONObject(prev) ?: return@forEach
                o.keys().forEach { w -> m[w] = o.optInt(w) }
                next[prev] = m
            }
        } catch (_: Exception) {
            words.clear()
            next.clear()
        }
    }

    /**
     * Ein getipptes Wort merken. [prev] = Wort davor (für Vorschläge des nächsten Worts).
     * Unbekannte Wörter gelten erst als „richtig“, wenn du sie bewusst behältst ([strong]: Korrektur
     * rückgängig gemacht oder dein Wort in der Leiste angetippt) – Tippfehler werden so nie gelernt.
     */
    @Synchronized
    fun learn(word: String, prev: String?, strong: Boolean = false, inDict: Boolean = false) {
        if (!loaded || word.length < 2 || word.length > 30) return
        if (!word.all { it.isLetter() || it == '\'' || it == '-' }) return
        val k = word.lowercase()
        val e = words.getOrPut(k) { Entry(word, 0, 0) }
        e.count += if (strong) 2 else 1
        e.last = System.currentTimeMillis()
        e.word = word
        if (strong || inDict) e.confirmed = true
        if (prev != null && prev.length in 1..30 && e.confirmed) {
            val m = next.getOrPut(prev.lowercase()) { HashMap() }
            m[word] = (m[word] ?: 0) + 1
        }
        trim()
        dirty = true
    }

    /** Wort zählt als „bekannt“ (wird nicht mehr wegkorrigiert). */
    @Synchronized
    fun isKnown(word: String): Boolean = words[word.lowercase()]?.confirmed == true

    @Synchronized
    fun knownWords(): List<String> = words.values.filter { it.confirmed }.map { it.word }

    @Synchronized
    fun count(word: String): Int = words[word.lowercase()]?.count ?: 0

    @Synchronized
    fun suggest(prefix: String, limit: Int = 3): List<Candidate> {
        val p = prefix.lowercase()
        if (p.isEmpty()) return emptyList()
        return words.entries.asSequence()
            .filter { it.key.startsWith(p) && it.value.confirmed }
            .sortedByDescending { it.value.count }
            .take(limit)
            .map { Candidate(it.value.word, 120f + it.value.count * 8f, 0f, completion = it.key.length > p.length) }
            .toList()
    }

    /** Wahrscheinlich nächstes Wort nach [prev]. */
    @Synchronized
    fun nextWords(prev: String, limit: Int = 3): List<String> =
        next[prev.lowercase()]?.entries?.filter { it.value >= 1 }?.sortedByDescending { it.value }
            ?.take(limit)?.map { it.key } ?: emptyList()

    /** Wie oft [word] nach [prev] geschrieben wurde. */
    @Synchronized
    fun nextCount(prev: String, word: String): Int {
        val m = next[prev.lowercase()] ?: return 0
        return m[word] ?: m.entries.firstOrNull { it.key.equals(word, ignoreCase = true) }?.value ?: 0
    }

    @Synchronized
    fun forget(word: String) {
        words.remove(word.lowercase())
        dirty = true
    }

    @Synchronized
    fun clear(context: Context) {
        words.clear()
        next.clear()
        dirty = false
        File(File(context.noBackupFilesDir, "keyboard"), "words.bin").delete()
    }

    @Synchronized
    fun save() {
        if (!loaded || !dirty) return
        try {
            val arr = JSONArray()
            words.values.forEach { e -> arr.put(JSONObject().put("t", e.word).put("c", e.count).put("l", e.last).put("k", e.confirmed)) }
            val nx = JSONObject()
            next.forEach { (p, m) ->
                val o = JSONObject()
                m.forEach { (w, c) -> o.put(w, c) }
                nx.put(p, o)
            }
            val plain = JSONObject().put("w", arr).put("n", nx).toString().toByteArray(Charsets.UTF_8)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key())
            val out = cipher.iv + cipher.doFinal(plain)
            val tmp = File(file.parentFile, "words.tmp")
            tmp.writeBytes(out)
            if (!tmp.renameTo(file)) {
                file.writeBytes(out)
                tmp.delete()
            }
            dirty = false
        } catch (_: Exception) {
        }
    }

    private fun trim() {
        if (words.size > MAX_WORDS) {
            words.entries.sortedBy { it.value.count * 1_000_000_000L + it.value.last / 1000 }
                .take(words.size - MAX_WORDS).map { it.key }.forEach { words.remove(it) }
        }
        if (next.size > MAX_NEXT) {
            next.keys.take(next.size - MAX_NEXT).toList().forEach { next.remove(it) }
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
