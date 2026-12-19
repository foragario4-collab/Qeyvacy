/*
 * Qeyvacy – Passwort-Manager
 * Copyright (C) 2026 Qeyvacy
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package at.qeyvacy.app.core

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import at.qeyvacy.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import javax.net.ssl.HttpsURLConnection

/**
 * In-App-Update über GitHub Releases.
 *
 * Sicherheitsregeln:
 * - Netzwerk nur beim Tippen auf „Nach Update suchen“ oder – wenn eingeschaltet – höchstens alle
 *   6 Stunden beim Öffnen von Qeyvacy. Nie aus der Tastatur oder dem Ausfüllen heraus.
 * - Nur HTTPS und nur zu GitHub-Adressen; Weiterleitungen werden einzeln geprüft.
 * - Es wird nichts aus dem Tresor gesendet; die Anfrage enthält nur die Release-Abfrage.
 * - Die geladene APK wird nur installiert, wenn Paketname und Signatur exakt mit der
 *   installierten App übereinstimmen und die Version neuer ist.
 */
object Updater {

    private const val OWNER_REPO = "foragario4-collab/Qeyvacy"
    private const val LATEST_URL = "https://api.github.com/repos/$OWNER_REPO/releases/latest"
    private const val APK_NAME = "Qeyvacy.apk"
    private const val MAX_APK_BYTES = 150L * 1024 * 1024
    private const val MAX_JSON_BYTES = 512 * 1024
    const val ACTION_INSTALL_STATUS = "at.qeyvacy.app.UPDATE_STATUS"

    private val allowedHosts = setOf(
        "api.github.com",
        "github.com",
        "objects.githubusercontent.com",
        "release-assets.githubusercontent.com"
    )

    data class Release(val versionCode: Long, val versionName: String, val apkUrl: String, val size: Long)

    class UpdateException(message: String) : Exception(message)

    /** Fragt die neueste Version ab. Gibt null zurück, wenn Qeyvacy aktuell ist. */
    suspend fun check(): Release? = withContext(Dispatchers.IO) {
        val json = try {
            open(LATEST_URL, accept = "application/vnd.github+json").use { readLimited(it, MAX_JSON_BYTES) }
        } catch (e: UpdateException) {
            throw e
        } catch (_: IOException) {
            throw UpdateException("Keine Verbindung. Prüfe Internet und unter GrapheneOS die Berechtigung „Netzwerk“ für Qeyvacy.")
        }
        val root = try {
            JSONObject(json)
        } catch (_: Exception) {
            throw UpdateException("Antwort von GitHub ist ungültig.")
        }
        val tag = root.optString("tag_name")
        val code = tag.substringAfterLast('.').toLongOrNull()
            ?: throw UpdateException("Unbekannte Versionsnummer: $tag")
        val assets = root.optJSONArray("assets") ?: throw UpdateException("Keine APK im Release gefunden.")
        var url: String? = null
        var size = 0L
        for (i in 0 until assets.length()) {
            val a = assets.optJSONObject(i) ?: continue
            if (a.optString("name") == APK_NAME) {
                url = a.optString("browser_download_url")
                size = a.optLong("size")
            }
        }
        if (url.isNullOrBlank()) throw UpdateException("Keine APK im Release gefunden.")
        if (code <= BuildConfig.VERSION_CODE.toLong()) null
        else Release(code, tag.removePrefix("v"), url, size)
    }

    /** Lädt die APK in den privaten Cache und prüft sie. [progress] bekommt 0..1. */
    suspend fun download(context: Context, release: Release, progress: (Float) -> Unit): File =
        withContext(Dispatchers.IO) {
            val dir = File(context.cacheDir, "update").apply { mkdirs() }
            val file = File(dir, APK_NAME)
            // Schon fertig geladen (z. B. beim automatischen Prüfen)? Dann nur neu prüfen und gleich verwenden.
            if (file.exists() && (release.size <= 0 || file.length() == release.size)) {
                try {
                    verify(context, file, release)
                    progress(1f)
                    return@withContext file
                } catch (_: UpdateException) {
                }
            }
            dir.listFiles()?.forEach { it.delete() }
            try {
                open(release.apkUrl, accept = "application/octet-stream").use { input ->
                    FileOutputStream(file).use { out ->
                        val buf = ByteArray(64 * 1024)
                        var total = 0L
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            total += n
                            if (total > MAX_APK_BYTES) throw UpdateException("Die Update-Datei ist zu groß.")
                            out.write(buf, 0, n)
                            if (release.size > 0) progress((total.toFloat() / release.size).coerceIn(0f, 1f))
                        }
                    }
                }
            } catch (e: UpdateException) {
                file.delete()
                throw e
            } catch (_: IOException) {
                file.delete()
                throw UpdateException("Download abgebrochen. Bitte nochmal versuchen.")
            }
            verify(context, file, release)
            file
        }

    /** Startet die Installation über den System-Installer (Android fragt dich noch einmal). */
    suspend fun install(context: Context, apk: File) = withContext(Dispatchers.IO) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setSize(apk.length())
            // Ohne Nachfrage, wo Android das erlaubt (Qeyvacy aktualisiert sich selbst).
            // Sonst fragt Android wie bisher einmal nach.
            setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = installer.createSession(params)
        try {
            installer.openSession(id).use { session ->
                session.openWrite("base.apk", 0, apk.length()).use { out ->
                    FileInputStream(apk).use { it.copyTo(out) }
                    session.fsync(out)
                }
                val intent = Intent(context, UpdateReceiver::class.java).setAction(ACTION_INSTALL_STATUS)
                val pending = PendingIntent.getBroadcast(
                    context, id, intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
                )
                session.commit(pending.intentSender)
            }
        } catch (e: Exception) {
            try {
                installer.abandonSession(id)
            } catch (_: Exception) {
            }
            throw UpdateException("Installation konnte nicht gestartet werden.")
        }
    }

    @Volatile
    var running = false
        private set

    /**
     * Prüfen → laden → installieren in einem Zug, ohne Zwischenfragen.
     * [status] bekommt kurze Texte für die Anzeige, [progress] 0..1 beim Laden.
     * Gibt false zurück, wenn Qeyvacy schon aktuell ist.
     */
    suspend fun updateNow(context: Context, status: (String) -> Unit = {}, progress: (Float) -> Unit = {}): Boolean {
        if (running) return false
        running = true
        try {
            val release = check() ?: return false
            status("Version ${release.versionName} wird geladen …")
            val apk = download(context, release, progress)
            status("Version ${release.versionName} wird installiert …")
            install(context, apk)
            return true
        } finally {
            running = false
        }
    }

    /** Beim Öffnen der App: höchstens alle 6 Stunden still prüfen und gleich aktualisieren. */
    suspend fun autoUpdateIfDue(context: Context, status: (String) -> Unit) {
        if (!Prefs.autoUpdate(context) || running) return
        val now = System.currentTimeMillis()
        val last = Prefs.lastUpdateCheck(context)
        if (now - last in 0 until AUTO_INTERVAL_MS) return
        Prefs.setLastUpdateCheck(context, now)
        try {
            updateNow(context, status)
        } catch (_: Exception) {
            // Still: beim nächsten Öffnen nach 6 Std. wieder versuchen
        }
    }

    private const val AUTO_INTERVAL_MS = 6L * 60 * 60 * 1000

    fun clearCache(context: Context) {
        File(context.cacheDir, "update").listFiles()?.forEach { it.delete() }
    }

    // ------------------------------------------------------------------

    private fun verify(context: Context, apk: File, release: Release) {
        val pm = context.packageManager
        val archive: PackageInfo = pm.getPackageArchiveInfo(
            apk.absolutePath,
            PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong())
        ) ?: throw fail(apk, "Die Update-Datei ist beschädigt.")
        if (archive.packageName != context.packageName) throw fail(apk, "Die Update-Datei gehört nicht zu Qeyvacy.")
        if (archive.longVersionCode <= BuildConfig.VERSION_CODE.toLong() || archive.longVersionCode != release.versionCode) {
            throw fail(apk, "Die Update-Datei hat eine falsche Version.")
        }
        val installed = pm.getPackageInfo(
            context.packageName,
            PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong())
        )
        if (certs(archive) != certs(installed) || certs(installed).isEmpty()) {
            throw fail(apk, "Die Signatur der Update-Datei passt nicht. Update abgebrochen.")
        }
    }

    private fun certs(info: PackageInfo): Set<String> {
        val signing = info.signingInfo ?: return emptySet()
        val sigs = if (signing.hasMultipleSigners()) signing.apkContentsSigners else signing.signingCertificateHistory
        val md = MessageDigest.getInstance("SHA-256")
        return sigs.orEmpty().map { s -> md.digest(s.toByteArray()).joinToString("") { "%02x".format(it) } }.toSet()
    }

    private fun fail(apk: File, msg: String): UpdateException {
        apk.delete()
        return UpdateException(msg)
    }

    /** Öffnet eine HTTPS-Verbindung und folgt Weiterleitungen nur zu erlaubten GitHub-Adressen. */
    internal fun open(start: String, accept: String): InputStream {
        var url = URL(start)
        repeat(6) {
            if (url.protocol != "https" || url.host.lowercase() !in allowedHosts) {
                throw UpdateException("Unerwartete Adresse – Update abgebrochen.")
            }
            val conn = url.openConnection() as HttpsURLConnection
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 15_000
            conn.readTimeout = 30_000
            conn.useCaches = false
            conn.setRequestProperty("Accept", accept)
            conn.setRequestProperty("User-Agent", "Qeyvacy-Updater")
            val code = conn.responseCode
            when (code) {
                HttpURLConnection.HTTP_OK -> return conn.inputStream
                HttpURLConnection.HTTP_MOVED_PERM, HttpURLConnection.HTTP_MOVED_TEMP,
                HttpURLConnection.HTTP_SEE_OTHER, 307, 308 -> {
                    val loc = conn.getHeaderField("Location") ?: throw UpdateException("Ungültige Weiterleitung.")
                    conn.disconnect()
                    url = URL(url, loc)
                }
                HttpURLConnection.HTTP_NOT_FOUND -> {
                    conn.disconnect()
                    throw UpdateException("Noch keine Version veröffentlicht.")
                }
                else -> {
                    conn.disconnect()
                    throw UpdateException("GitHub antwortet nicht (Fehler $code). Später nochmal versuchen.")
                }
            }
        }
        throw UpdateException("Zu viele Weiterleitungen.")
    }

    private fun readLimited(input: InputStream, max: Int): String {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            if (out.size() + n > max) throw UpdateException("Antwort von GitHub ist zu groß.")
            out.write(buf, 0, n)
        }
        return out.toString(Charsets.UTF_8.name())
    }
}

/** Empfängt den Status der Installation und zeigt bei Bedarf die Bestätigung von Android. */
class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java) ?: return
                confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                try {
                    context.startActivity(confirm)
                } catch (_: Exception) {
                }
            }
            PackageInstaller.STATUS_SUCCESS -> Updater.clearCache(context)
            else -> {
                Updater.clearCache(context)
                val msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
                android.widget.Toast.makeText(
                    context,
                    "Update nicht installiert" + if (msg.isNullOrBlank()) "" else ": $msg",
                    android.widget.Toast.LENGTH_LONG
                ).show()
            }
        }
    }
}
