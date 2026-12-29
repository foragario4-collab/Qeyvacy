/*
 * Qeyvacy – Passwort-Manager für GrapheneOS
 * Copyright (C) 2026
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package at.qeyvacy.app.core

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit

/**
 * Einfache Einstellungen. Hier liegt nichts Geheimes im Klartext:
 * das Master-Passwort für den Fingerabdruck ist mit einem Schlüssel aus dem
 * StrongBox-Chip verschlüsselt (siehe [BiometricKey]).
 */
object Prefs {

    private const val FILE = "qeyvacy_settings"

    private const val KEY_FILE_URI = "file_uri"
    private const val KEY_FILE_NAME = "file_name"
    private const val KEY_BIO_CIPHER = "bio_cipher"
    private const val KEY_BIO_IV = "bio_iv"
    private const val KEY_BIO_STRONGBOX = "bio_strongbox"
    private const val KEY_LOCK_SCREEN_OFF = "lock_screen_off"
    private const val KEY_AUTO_LOCK_MIN = "auto_lock_minutes"
    private const val KEY_PASSKEYS = "passkeys_enabled"
    private const val KEY_COPY_OTP = "copy_otp_after_fill"
    private const val KEY_RECENT = "recent_entries"
    private const val KEY_BIO_ASKED = "bio_asked"
    private const val KEY_LAST_BACKUP = "last_backup"

    private fun sp(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun fileUri(context: Context): String? = sp(context).getString(KEY_FILE_URI, null)
    fun fileName(context: Context): String? = sp(context).getString(KEY_FILE_NAME, null)

    fun setFile(context: Context, uri: String?, name: String?) {
        sp(context).edit {
            putString(KEY_FILE_URI, uri)
            putString(KEY_FILE_NAME, name)
        }
    }

    // ---- Datei, die mit dem Tresor mitgeführt wird ----
    fun mirrorUri(context: Context): String? = sp(context).getString("mirror_uri", null)
    fun mirrorName(context: Context): String? = sp(context).getString("mirror_name", null)
    fun mirrorHash(context: Context): String? = sp(context).getString("mirror_hash", null)
    fun mirrorWriting(context: Context): Boolean = sp(context).getBoolean("mirror_writing", false)
    fun setMirror(context: Context, uri: String?, name: String?, hash: String?) = sp(context).edit(commit = true) {
        putString("mirror_uri", uri)
        putString("mirror_name", name)
        putString("mirror_hash", hash)
        putBoolean("mirror_writing", false)
    }
    fun setMirrorHash(context: Context, hash: String?, writing: Boolean) = sp(context).edit(commit = true) {
        putString("mirror_hash", hash)
        putBoolean("mirror_writing", writing)
    }

    fun bioCipherText(context: Context): String? = sp(context).getString(KEY_BIO_CIPHER, null)
    fun bioIv(context: Context): String? = sp(context).getString(KEY_BIO_IV, null)
    fun bioStrongBox(context: Context): Boolean = sp(context).getBoolean(KEY_BIO_STRONGBOX, false)

    fun bioEnabled(context: Context): Boolean =
        bioCipherText(context) != null && bioIv(context) != null

    fun setBio(context: Context, cipherText: String?, iv: String?, strongBox: Boolean = false) {
        sp(context).edit {
            putString(KEY_BIO_CIPHER, cipherText)
            putString(KEY_BIO_IV, iv)
            putBoolean(KEY_BIO_STRONGBOX, strongBox)
        }
    }

    fun lastBackup(context: Context): Long = sp(context).getLong(KEY_LAST_BACKUP, 0L)
    fun setLastBackup(context: Context, time: Long) = sp(context).edit { putLong(KEY_LAST_BACKUP, time) }

    // ---- Spracheingabe ----
    fun voiceLang(context: Context): String = sp(context).getString("voice_lang", "auto") ?: "auto"
    fun setVoiceLang(context: Context, lang: String) = sp(context).edit { putString("voice_lang", lang) }

    // ---- Update ----
    fun autoUpdate(context: Context): Boolean = sp(context).getBoolean("auto_update", true)
    fun setAutoUpdate(context: Context, on: Boolean) = sp(context).edit { putBoolean("auto_update", on) }
    fun lastUpdateCheck(context: Context): Long = sp(context).getLong("last_update_check", 0L)
    fun setLastUpdateCheck(context: Context, time: Long) = sp(context).edit { putLong("last_update_check", time) }

    // ---- Tastatur ----
    fun emojiRecent(context: Context): String = sp(context).getString("emoji_recent", null) ?: ""
    fun setEmojiRecent(context: Context, value: String) = sp(context).edit { putString("emoji_recent", value) }
    fun emojiTones(context: Context): String = sp(context).getString("emoji_tones", null) ?: ""
    fun setEmojiTones(context: Context, value: String) = sp(context).edit { putString("emoji_tones", value) }
    fun kbBool(context: Context, key: String, default: Boolean = true): Boolean =
        sp(context).getBoolean("kb_$key", default)
    fun setKbBool(context: Context, key: String, value: Boolean) =
        sp(context).edit { putBoolean("kb_$key", value) }
    fun kbSize(context: Context): Int = sp(context).getInt("kb_size", 2)
    fun setKbSize(context: Context, value: Int) = sp(context).edit { putInt("kb_size", value) }
    fun kbGap(context: Context): Int = sp(context).getInt("kb_gap", 2)
    fun setKbGap(context: Context, value: Int) = sp(context).edit { putInt("kb_gap", value) }
    fun kbLang(context: Context): String = sp(context).getString("kb_lang", "de") ?: "de"
    fun setKbLang(context: Context, value: String) = sp(context).edit { putString("kb_lang", value) }

    fun bioAsked(context: Context): Boolean = sp(context).getBoolean(KEY_BIO_ASKED, false)
    fun setBioAsked(context: Context) = sp(context).edit { putBoolean(KEY_BIO_ASKED, true) }

    fun lockOnScreenOff(context: Context): Boolean = sp(context).getBoolean(KEY_LOCK_SCREEN_OFF, true)
    fun setLockOnScreenOff(context: Context, value: Boolean) =
        sp(context).edit { putBoolean(KEY_LOCK_SCREEN_OFF, value) }

    fun autoLockMinutes(context: Context): Int = sp(context).getInt(KEY_AUTO_LOCK_MIN, 5)
    fun setAutoLockMinutes(context: Context, value: Int) =
        sp(context).edit { putInt(KEY_AUTO_LOCK_MIN, value) }

    fun passkeysEnabled(context: Context): Boolean = sp(context).getBoolean(KEY_PASSKEYS, true)
    fun setPasskeysEnabled(context: Context, value: Boolean) =
        sp(context).edit { putBoolean(KEY_PASSKEYS, value) }

    fun copyOtpAfterFill(context: Context): Boolean = sp(context).getBoolean(KEY_COPY_OTP, true)
    fun setCopyOtpAfterFill(context: Context, value: Boolean) =
        sp(context).edit { putBoolean(KEY_COPY_OTP, value) }

    /** Zuletzt verwendete Einträge (nur die zufälligen IDs, keine Namen). */
    fun recentIds(context: Context): List<String> {
        val raw = sp(context).getString(KEY_RECENT, null) ?: return emptyList()
        // Verschlüsselt abgelegt (Audit N2); ältere Klartext-Listen werden beim nächsten Speichern ersetzt
        val plain = SecureText.decrypt(raw) ?: if (raw.contains('-')) raw else return emptyList()
        return plain.split(",").filter { it.isNotBlank() }
    }

    fun markRecent(context: Context, id: String) {
        val list = recentIds(context).toMutableList()
        list.remove(id)
        list.add(0, id)
        val enc = SecureText.encrypt(list.take(30).joinToString(",")) ?: return
        sp(context).edit { putString(KEY_RECENT, enc) }
    }
}
