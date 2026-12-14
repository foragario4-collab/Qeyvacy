/*
 * Qeyvacy – Passwort-Manager für GrapheneOS
 * GPL v3 – siehe LICENSE
 */
package at.qeyvacy.app.core

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.security.keystore.StrongBoxUnavailableException
import android.util.Base64
import androidx.biometric.BiometricManager
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Schlüssel für das Entsperren mit Fingerabdruck.
 *
 * Der AES-256-Schlüssel wird im StrongBox-Sicherheitschip (Titan M2 im Pixel) erzeugt
 * und verlässt ihn nie. Er kann nur nach einer erfolgreichen Fingerabdruck-Prüfung
 * benutzt werden und wird ungültig, sobald ein neuer Fingerabdruck angelernt wird.
 * Mit ihm wird nur das Master-Passwort verschlüsselt gespeichert.
 */
object BiometricKey {

    private const val KEYSTORE = "AndroidKeyStore"
    private const val ALIAS = "qeyvacy_master_key"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"

    fun isAvailable(context: Context): Boolean =
        BiometricManager.from(context)
            .canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) ==
                BiometricManager.BIOMETRIC_SUCCESS

    /** Ergebnis: Cipher zum Verschlüsseln und ob der Schlüssel im StrongBox-Chip liegt. */
    fun newEncryptCipher(): Pair<Cipher, Boolean> {
        deleteKey()
        val (key, strongBox) = createKey()
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        return cipher to strongBox
    }

    /** Cipher zum Entschlüsseln, oder null wenn der Schlüssel ungültig geworden ist. */
    fun decryptCipher(context: Context): Cipher? {
        val ivB64 = Prefs.bioIv(context) ?: return null
        return try {
            val key = loadKey() ?: return null
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(
                Cipher.DECRYPT_MODE,
                key,
                GCMParameterSpec(128, Base64.decode(ivB64, Base64.NO_WRAP))
            )
            cipher
        } catch (_: KeyPermanentlyInvalidatedException) {
            disable(context)
            null
        } catch (_: Exception) {
            null
        }
    }

    /** Verschlüsselt das Master-Passwort mit dem (per Fingerabdruck freigegebenen) Cipher. */
    fun storePassword(context: Context, cipher: Cipher, password: CharArray, strongBox: Boolean) {
        val bytes = charsToBytes(password)
        try {
            val encrypted = cipher.doFinal(bytes)
            Prefs.setBio(
                context,
                Base64.encodeToString(encrypted, Base64.NO_WRAP),
                Base64.encodeToString(cipher.iv, Base64.NO_WRAP),
                strongBox
            )
        } finally {
            bytes.fill(0)
        }
    }

    /** Entschlüsselt das Master-Passwort mit dem freigegebenen Cipher. */
    fun readPassword(context: Context, cipher: Cipher): CharArray? {
        val data = Prefs.bioCipherText(context) ?: return null
        val plain = cipher.doFinal(Base64.decode(data, Base64.NO_WRAP))
        try {
            return bytesToChars(plain)
        } finally {
            plain.fill(0)
        }
    }

    fun disable(context: Context) {
        Prefs.setBio(context, null, null, false)
        deleteKey()
    }

    private fun createKey(): Pair<SecretKey, Boolean> {
        return try {
            generate(strongBox = true) to true
        } catch (_: StrongBoxUnavailableException) {
            generate(strongBox = false) to false
        } catch (e: Exception) {
            // Manche Geräte melden StrongBox-Fehler als ProviderException
            if (e.cause is StrongBoxUnavailableException || e is java.security.ProviderException) {
                generate(strongBox = false) to false
            } else {
                throw e
            }
        }
    }

    private fun generate(strongBox: Boolean): SecretKey {
        val spec = KeyGenParameterSpec.Builder(
            ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setUserAuthenticationRequired(true)
            .setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG)
            .setInvalidatedByBiometricEnrollment(true)
            .setUnlockedDeviceRequired(true)
            .setIsStrongBoxBacked(strongBox)
            .build()
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        generator.init(spec)
        return generator.generateKey()
    }

    private fun loadKey(): SecretKey? {
        val ks = KeyStore.getInstance(KEYSTORE)
        ks.load(null)
        return ks.getKey(ALIAS, null) as? SecretKey
    }

    private fun deleteKey() {
        try {
            val ks = KeyStore.getInstance(KEYSTORE)
            ks.load(null)
            if (ks.containsAlias(ALIAS)) ks.deleteEntry(ALIAS)
        } catch (_: Exception) {
        }
    }

    private fun charsToBytes(chars: CharArray): ByteArray {
        val byteBuffer = Charsets.UTF_8.encode(CharBuffer.wrap(chars))
        val bytes = ByteArray(byteBuffer.remaining())
        byteBuffer.get(bytes)
        if (byteBuffer.hasArray()) byteBuffer.array().fill(0)
        return bytes
    }

    private fun bytesToChars(bytes: ByteArray): CharArray {
        val charBuffer = Charsets.UTF_8.decode(ByteBuffer.wrap(bytes))
        val chars = CharArray(charBuffer.remaining())
        charBuffer.get(chars)
        if (charBuffer.hasArray()) charBuffer.array().fill('\u0000')
        return chars
    }
}
