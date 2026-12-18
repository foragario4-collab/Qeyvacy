/*
 * Qeyvacy – Passwort-Manager für GrapheneOS
 * GPL v3 – siehe LICENSE
 */
package at.qeyvacy.app.core

import androidx.fragment.app.FragmentActivity

/** Entsperren bzw. Bestätigen per Fingerabdruck für Autofill und Passkeys. */
object QuickUnlock {

    sealed class Result {
        data object Ok : Result()
        data object Cancelled : Result()
        /** Fingerabdruck nicht möglich – Master-Passwort nötig. */
        data class NeedPassword(val message: String?) : Result()
        data class Error(val message: String) : Result()
    }

    fun biometricReady(activity: FragmentActivity): Boolean = BiometricKey.isAvailable(activity)

    /**
     * Gesperrt: Fingerabdruck gibt das Master-Passwort frei und öffnet den Tresor.
     * Offen: Fingerabdruck bestätigt nur die Aktion.
     */
    suspend fun authorize(activity: FragmentActivity, title: String, subtitle: String?): Result {
        if (!BiometricKey.isAvailable(activity)) {
            return Result.NeedPassword(null)
        }
        if (Vault.isUnlocked) {
            return when (val r = BiometricAuth.authenticate(activity, title, subtitle)) {
                is AuthResult.Success -> {
                    Vault.touch()
                    Result.Ok
                }
                AuthResult.Cancelled -> Result.Cancelled
                is AuthResult.Error -> Result.Error(r.message)
            }
        }
        if (!Prefs.bioEnabled(activity)) {
            return Result.NeedPassword(null)
        }
        val cipher = BiometricKey.decryptCipher(activity)
            ?: return Result.NeedPassword("Fingerabdruck wurde geändert – bitte Master-Passwort eingeben.")
        return when (val r = BiometricAuth.authenticate(activity, title, subtitle, cipher)) {
            is AuthResult.Success -> {
                val c = r.cipher ?: return Result.Error("Fingerabdruck-Prüfung unvollständig.")
                val pw = try {
                    BiometricKey.readPassword(activity, c)
                } catch (_: Exception) {
                    null
                } ?: run {
                    BiometricKey.disable(activity)
                    return Result.NeedPassword("Fingerabdruck-Daten ungültig – bitte Master-Passwort eingeben.")
                }
                try {
                    Vault.open(pw)
                    Result.Ok
                } catch (e: Exception) {
                    Result.Error(e.message ?: "Entsperren fehlgeschlagen.")
                } finally {
                    pw.fill('\u0000')
                }
            }
            AuthResult.Cancelled -> Result.Cancelled
            is AuthResult.Error -> Result.Error(r.message)
        }
    }

    /** Mit Master-Passwort: öffnet den Tresor bzw. prüft das Passwort, wenn er schon offen ist. */
    suspend fun withPassword(password: CharArray): Result {
        return try {
            if (Vault.isUnlocked) {
                UnlockGuard.blockedMessage(Vault.appContextOrNull() ?: return Result.Error("Fehler"))?.let { return Result.Error(it) }
                if (Vault.verifyPassword(password)) {
                    Vault.touch()
                    Result.Ok
                } else {
                    Result.Error("Falsches Master-Passwort.")
                }
            } else {
                Vault.open(password)
                Result.Ok
            }
        } catch (e: Exception) {
            Result.Error(e.message ?: "Entsperren fehlgeschlagen.")
        } finally {
            password.fill('\u0000')
        }
    }
}
