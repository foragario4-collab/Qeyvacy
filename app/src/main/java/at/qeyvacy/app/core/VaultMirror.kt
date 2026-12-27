/*
 * Qeyvacy – Passwort-Manager für GrapheneOS
 * GPL v3 – siehe LICENSE
 *
 * Hält eine selbst gewählte .kdbx-Datei auf dem gleichen Stand wie den Tresor in der App.
 * Geschrieben wird immer die fertig verschlüsselte Datei, 1:1. Wurde die Datei woanders
 * geändert (z. B. am PC), wird sie nicht überschrieben, sondern gemeldet.
 */
package at.qeyvacy.app.core

import android.content.Context
import android.content.Intent
import android.net.Uri
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.security.MessageDigest

object VaultMirror {

    enum class State { OFF, OK, CHANGED, ERROR }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private val _state = MutableStateFlow(State.OFF)
    val state: StateFlow<State> = _state.asStateFlow()

    fun init(context: Context) {
        _state.value = if (Prefs.mirrorUri(context) == null) State.OFF else State.OK
    }

    /** Nach jedem Speichern und nach dem Entsperren: Datei im Hintergrund nachziehen. */
    fun syncSoon(context: Context, source: File) {
        if (Prefs.mirrorUri(context) == null) return
        scope.launch { sync(context, source, force = false) }
    }

    /**
     * Verknüpft [uri]. Braucht dauerhaftes Schreibrecht; ohne dieses wird nichts geändert.
     * [knownHash] = Inhalt, den die Datei gerade hat (nach dem Übernehmen), sonst null.
     */
    fun link(context: Context, uri: Uri, name: String, knownHash: String?): Boolean {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        try {
            context.contentResolver.takePersistableUriPermission(uri, flags)
        } catch (_: Exception) {
            return false
        }
        val granted = context.contentResolver.persistedUriPermissions.any { it.uri == uri && it.isReadPermission && it.isWritePermission }
        if (!granted) return false
        Prefs.setMirror(context, uri.toString(), name, knownHash)
        _state.value = State.OK
        return true
    }

    fun unlink(context: Context) {
        val old = Prefs.mirrorUri(context)
        Prefs.setMirror(context, null, null, null)
        _state.value = State.OFF
        if (old != null) try {
            context.contentResolver.releasePersistableUriPermission(
                Uri.parse(old), Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
        } catch (_: Exception) {
        }
    }

    /** [force]: auch überschreiben, wenn die Datei woanders geändert wurde (nur nach Rückfrage). */
    suspend fun sync(context: Context, source: File, force: Boolean): State = withContext(Dispatchers.IO) {
        mutex.withLock {
            val target = Prefs.mirrorUri(context) ?: return@withLock State.OFF.also { _state.value = it }
            val uri = Uri.parse(target)
            val result = try {
                val data = source.readBytes()
                // Nie eine leere oder beschädigte Datei weiterverteilen
                if (data.size <= 256 || data[0] != 0x03.toByte() || data[1] != 0xD9.toByte()) throw java.io.IOException("Tresor unvollständig")
                val newHash = hash(data.inputStream())
                val currentBytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                val current = currentBytes?.let { hash(it.inputStream()) }
                val last = Prefs.mirrorHash(context)
                when {
                    current == newHash -> {
                        Prefs.setMirrorHash(context, newHash, writing = false)
                        State.OK
                    }
                    // Fremde Änderungen nie überschreiben. Ein eigenes, abgebrochenes Schreiben erkennt man daran,
                    // dass die Datei nur den Anfang eines unserer Stände enthält.
                    !force && current != last && current != EMPTY_HASH &&
                            !(Prefs.mirrorWriting(context) && currentBytes != null && isOwnFragment(currentBytes, data, source)) -> State.CHANGED
                    else -> {
                        val out = try {
                            Prefs.setMirrorHash(context, last, writing = true)
                            context.contentResolver.openOutputStream(uri, "rwt")
                        } catch (_: Exception) {
                            context.contentResolver.openOutputStream(uri, "wt")
                        } ?: throw java.io.IOException("Datei nicht beschreibbar")
                        out.use { it.write(data) }
                        val check = context.contentResolver.openInputStream(uri)?.let { hash(it) }
                        // Nochmal gelesen: nur dann gilt es als gespeichert
                        if (check != newHash) throw java.io.IOException("Datei unvollständig")
                        Prefs.setMirrorHash(context, newHash, writing = false)
                        State.OK
                    }
                }
            } catch (_: Exception) {
                State.ERROR
            }
            // Inzwischen getrennt oder neu verknüpft? Dann gilt das Ergebnis nicht mehr
            if (Prefs.mirrorUri(context) == target) _state.value = result
            result
        }
    }

    private fun isOwnFragment(current: ByteArray, data: ByteArray, source: File): Boolean {
        fun prefixOf(full: ByteArray) =
            current.size < full.size && current.contentEquals(full.copyOf(current.size))
        if (prefixOf(data)) return true
        val backup = File(source.path + ".bak")
        return backup.exists() && prefixOf(backup.readBytes())
    }

    fun hash(input: InputStream): String = input.use { inp ->
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(64 * 1024)
        while (true) {
            val n = inp.read(buf)
            if (n < 0) break
            md.update(buf, 0, n)
        }
        md.digest().joinToString("") { "%02x".format(it) }
    }

    private const val EMPTY_HASH = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"
}
