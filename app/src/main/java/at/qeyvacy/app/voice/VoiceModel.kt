/*
 * Qeyvacy – Passwort-Manager für GrapheneOS
 * GPL v3 – siehe LICENSE
 *
 * Sprachmodell für die lokale Spracheingabe: NVIDIA Parakeet TDT 0.6B v3 (CC BY 4.0),
 * ONNX-int8 von sherpa-onnx (Apache 2.0). Wird einmal von GitHub geladen, mit fest
 * eingebauten SHA-256-Prüfsummen geprüft und danach nur noch lokal benutzt.
 */
package at.qeyvacy.app.voice

import android.content.Context
import at.qeyvacy.app.core.Updater
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext

/** Ein ladbares Sprachmodell (Dateien, Größe, Prüfsummen). */
class VoiceSpec(
    val id: String,
    private val tag: String,
    val parts: List<VoiceSpec.Part>,
) {
    class Part(val name: String, val size: Long, val sha256: String)

    private val base = "https://github.com/foragario4-collab/Qeyvacy/releases/download/$tag/"

    val totalBytes: Long get() = parts.sumOf { it.size }
    val totalMb: Long get() = totalBytes / (1024 * 1024)

    fun dir(context: Context): File = File(context.noBackupFilesDir, "voice/$id")

    fun file(context: Context, name: String) = File(dir(context), name)

    /** Fertig geladen und geprüft? */
    fun isInstalled(context: Context): Boolean =
        File(dir(context), ".ok").exists() && parts.all { file(context, it.name).length() == it.size }

    /**
     * Prüft den Inhalt per SHA-256, einmal je App-Start vor dem ersten Laden (Audit 27.12.2026).
     * Beschädigte Teile werden gelöscht und beim nächsten Einrichten neu geladen.
     */
    fun verify(context: Context): Boolean {
        if (verified) return true
        var ok = true
        for (p in parts) {
            val f = file(context, p.name)
            val md = MessageDigest.getInstance("SHA-256")
            val match = try {
                f.inputStream().use { input ->
                    val buf = ByteArray(1024 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        md.update(buf, 0, n)
                    }
                }
                md.digest().joinToString("") { "%02x".format(it) } == p.sha256
            } catch (_: Exception) {
                false
            }
            if (!match) {
                f.delete()
                ok = false
            }
        }
        if (!ok) File(dir(context), ".ok").delete()
        verified = ok
        return ok
    }

    @Volatile
    private var verified = false

    fun delete(context: Context) {
        verified = false
        SpeechEngine.release()
        dir(context).deleteRecursively()
    }

    /**
     * Lädt alle Teile. [progress] bekommt geladene und gesamte Bytes.
     * Bereits vollständige Teile werden übersprungen.
     */
    suspend fun download(context: Context, progress: (Long, Long) -> Unit) = withContext(Dispatchers.IO) {
        val d = dir(context)
        d.mkdirs()
        File(d, ".ok").delete()
        val missing = parts.filter { file(context, it.name).length() != it.size }.sumOf { it.size }
        if (d.usableSpace < missing + 200L * 1024 * 1024) {
            throw Updater.UpdateException("Zu wenig Speicher frei (gebraucht: ${missing / (1024 * 1024)} MB).")
        }
        var done = parts.filter { file(context, it.name).length() == it.size }.sumOf { it.size }
        progress(done, totalBytes)
        for (p in parts) {
            val target = file(context, p.name)
            if (target.length() == p.size) continue
            val tmp = File(d, p.name + ".part")
            tmp.delete()
            val md = MessageDigest.getInstance("SHA-256")
            var got = 0L
            Updater.open(base + p.name, "application/octet-stream").use { input ->
                FileOutputStream(tmp).use { out ->
                    val buf = ByteArray(256 * 1024)
                    while (true) {
                        coroutineContext.ensureActive()
                        val n = input.read(buf)
                        if (n < 0) break
                        got += n
                        if (got > p.size) throw Updater.UpdateException("Datei ist größer als erwartet.")
                        md.update(buf, 0, n)
                        out.write(buf, 0, n)
                        progress(done + got, totalBytes)
                    }
                }
            }
            val hash = md.digest().joinToString("") { "%02x".format(it) }
            if (got != p.size || hash != p.sha256) {
                tmp.delete()
                throw Updater.UpdateException("Prüfsumme stimmt nicht – Download verworfen.")
            }
            if (!tmp.renameTo(target)) throw Updater.UpdateException("Speichern fehlgeschlagen.")
            done += p.size
        }
        File(d, ".ok").writeText("ok")
        progress(totalBytes, totalBytes)
    }
}

object VoiceModel {

    /** Automatische Spracherkennung, 25 europäische Sprachen (NVIDIA Parakeet TDT 0.6B v3, CC BY 4.0). */
    val PARAKEET = VoiceSpec(
        "parakeet-v3", "voice-parakeet-v3", listOf(
            VoiceSpec.Part("encoder.int8.onnx", 653_312_901L, "269c3819b33395c9a85b68afa6378d76cb52ccb2f38cb9e657285c23e0a1ebe8"),
            VoiceSpec.Part("decoder.int8.onnx", 11_845_274L, "0222a86147299d4dee90edf95b6d13827edb42ad8b7c9cf0b2582f030937c0b5"),
            VoiceSpec.Part("joiner.int8.onnx", 6_355_277L, "cbd02f3696e9944970111fb439d9c3fd365a80374565f13f2b9c7007d253fc98"),
            VoiceSpec.Part("tokens.txt", 93_939L, "d58544679ea4bc6ac563d1f545eb7d474bd6cfa467f0a6e2c1dc1c7d37e3c35d"),
        )
    )

    /** Deutsch, auf Deutsch feinabgestimmtes Parakeet (primeline/parakeet-primeline, CC BY 4.0) – deutlich genauer. */
    val PRIMELINE = VoiceSpec(
        "primeline-de", "voice-primeline-de", listOf(
            VoiceSpec.Part("encoder.int8.onnx", 881_596_736L, "49596a2c9c20a224fd087b2c1dc8cdc5dfe3fb8d3ddd4eefb070d81e492c93d8"),
            VoiceSpec.Part("decoder.int8.onnx", 11_845_274L, "6b32c9339900086afd3d282eb40688ae19f3d106281e7731ee27ead1add8b29d"),
            VoiceSpec.Part("joiner.int8.onnx", 6_355_277L, "c84fcf848108531a7309ef65308dc5dc610091ce0fbde134f76bb0f6c42ca530"),
            VoiceSpec.Part("tokens.txt", 93_939L, "d58544679ea4bc6ac563d1f545eb7d474bd6cfa467f0a6e2c1dc1c7d37e3c35d"),
        )
    )

    /** Feste Sprache: schreibt immer in der gewählten Sprache (NVIDIA Canary 180M Flash, CC BY 4.0). */
    val CANARY = VoiceSpec(
        "canary-180m", "voice-canary-180m", listOf(
            VoiceSpec.Part("encoder.int8.onnx", 132_678_643L, "7a75b4e2a5857a6dcc0819503bbe3fad66943db4a3ccf21d3f27c633667d303f"),
            VoiceSpec.Part("decoder.int8.onnx", 74_437_848L, "e41a2ab9c0c2fe81a1e8ade5a45fb02a74bc4db7d1f91b89a54a25e2cf79cba2"),
            VoiceSpec.Part("tokens.txt", 53_555L, "2dae6fc7815f9640645e0c765522b278ee0cef49b482d91f6913e334628d3e77"),
        )
    )

    /** Klein und mit Live-Text, zum Testen (Telegram TinyASR, Apache 2.0). Läuft über [TinyEngine]. */
    const val TINY_DE = "de-tiny"
    val TINY = VoiceSpec(
        "tinyasr-de", "voice-tinyasr-de", listOf(
            VoiceSpec.Part("fr-de.tzf", 37_013_290L, "18d414e8063fc51930fde88790432d1072043f8a23962c494371471d3cdbb4dc"),
            VoiceSpec.Part("silero_vad.onnx", 2_204_103L, "f6f4407b41e05e277e7f5cfd9b9ae957b1dfe763c6076a934734c0b448e09b31"),
        )
    )

    /** Auswahl in den Einstellungen: Code → Anzeige. „auto“ = alle Sprachen. */
    val LANGUAGES = linkedMapOf(
        "de" to "Deutsch",
        TINY_DE to "Deutsch – TinyASR (Test)",
        "en" to "Englisch",
        "es" to "Spanisch",
        "fr" to "Französisch",
        "auto" to "Automatisch (25 Sprachen)",
    )

    fun language(context: Context): String = at.qeyvacy.app.core.Prefs.voiceLang(context)

    /** Das Modell, das für die eingestellte Sprache gebraucht wird. */
    fun specFor(lang: String): VoiceSpec = when (lang) {
        "auto" -> PARAKEET
        "de" -> PRIMELINE
        TINY_DE -> TINY
        else -> CANARY
    }

    fun current(context: Context): VoiceSpec = specFor(language(context))

    fun isInstalled(context: Context): Boolean = current(context).isInstalled(context)
}
