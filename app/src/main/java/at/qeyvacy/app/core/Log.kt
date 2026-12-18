/*
 * Qeyvacy – Passwort-Manager für GrapheneOS
 * GPL v3 – siehe LICENSE
 */
package at.qeyvacy.app.core

import at.qeyvacy.app.BuildConfig

/**
 * Protokoll nur in Test-Builds (Audit N4): In der fertigen App werden keine Domains,
 * Feldarten oder sonstigen Hinweise ins Systemprotokoll geschrieben.
 */
object Log {
    fun d(tag: String?, msg: String): Int = if (BuildConfig.DEBUG) android.util.Log.d(tag, msg) else 0
    fun w(tag: String?, msg: String): Int = if (BuildConfig.DEBUG) android.util.Log.w(tag, msg) else 0
    fun w(tag: String?, msg: String, tr: Throwable?): Int = if (BuildConfig.DEBUG) android.util.Log.w(tag, msg, tr) else 0
    fun e(tag: String?, msg: String): Int = if (BuildConfig.DEBUG) android.util.Log.e(tag, msg) else 0
    fun e(tag: String?, msg: String, tr: Throwable?): Int = if (BuildConfig.DEBUG) android.util.Log.e(tag, msg, tr) else 0
}
