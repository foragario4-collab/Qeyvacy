/*
 * Qeyvacy – Passwort-Manager für GrapheneOS
 * GPL v3 – siehe LICENSE
 */
package at.qeyvacy.app.core

import androidx.compose.ui.graphics.Color
import java.security.SecureRandom
import kotlin.math.ln

data class Strength(val score: Int, val label: String, val color: Color)

object PasswordTools {

    // Ohne leicht verwechselbare Zeichen (l, I, O, 0, 1)
    private const val LOWER = "abcdefghijkmnopqrstuvwxyz"
    private const val UPPER = "ABCDEFGHJKLMNPQRSTUVWXYZ"
    private const val DIGITS = "23456789"
    private const val SYMBOLS = "!#\$%&*+-=?@_"

    private val random = SecureRandom()

    fun generate(length: Int, upper: Boolean, digits: Boolean, symbols: Boolean): String {
        val groups = buildList {
            add(LOWER)
            if (upper) add(UPPER)
            if (digits) add(DIGITS)
            if (symbols) add(SYMBOLS)
        }
        val all = groups.joinToString("")
        val len = length.coerceIn(groups.size, 128)
        val chars = CharArray(len)
        // Aus jeder gewählten Gruppe mindestens ein Zeichen
        groups.forEachIndexed { i, g -> chars[i] = g[random.nextInt(g.length)] }
        for (i in groups.size until len) chars[i] = all[random.nextInt(all.length)]
        // Fisher-Yates-Mischen
        for (i in len - 1 downTo 1) {
            val j = random.nextInt(i + 1)
            val t = chars[i]; chars[i] = chars[j]; chars[j] = t
        }
        return String(chars)
    }

    fun strength(password: CharSequence): Strength {
        if (password.isEmpty()) return Strength(0, "Kein Passwort", Glass.Red)
        var pool = 0
        if (password.any { it.isLowerCase() }) pool += 26
        if (password.any { it.isUpperCase() }) pool += 26
        if (password.any { it.isDigit() }) pool += 10
        if (password.any { !it.isLetterOrDigit() }) pool += 32
        val unique = password.toSet().size
        val bits = if (pool == 0) 0.0 else
            minOf(password.length, unique * 2) * (ln(pool.toDouble()) / ln(2.0))
        val score = when {
            bits < 40 -> 1
            bits < 60 -> 2
            bits < 80 -> 3
            else -> 4
        }
        val label = when (score) {
            1 -> "Schwach"
            2 -> "Mittel"
            3 -> "Stark"
            else -> "Sehr stark"
        }
        return Strength(score, label, colorFor(score))
    }

    fun colorFor(score: Int): Color = when (score) {
        0, 1 -> Glass.Red
        2 -> Glass.Orange
        3 -> Glass.Cyan
        else -> Glass.Green
    }
}

/** Farben aus dem Entwurf. */
object Glass {
    val Background = Color(0xFF0B0D12)
    val BackgroundDeep = Color(0xFF05070A)
    val Text = Color(0xFFF5F5F7)
    val Secondary = Color(0xBFEBEBF5)   // rgba(235,235,245,0.75)
    val Tertiary = Color(0x99EBEBF5)    // rgba(235,235,245,0.6)
    val Quaternary = Color(0x59EBEBF5)  // rgba(235,235,245,0.35)
    val Blue = Color(0xFF0A84FF)
    val BlueLight = Color(0xFF64B5FF)
    val Indigo = Color(0xFF5E5CE6)
    val Green = Color(0xFF30D158)
    val Red = Color(0xFFFF453A)
    val Orange = Color(0xFFFF9F0A)
    val Cyan = Color(0xFF64D2FF)
    val Teal = Color(0xFF30B0C7)
    val Graphite = Color(0xFF3A3A3C)
    val SwitchOff = Color(0x5C787880)   // rgba(120,120,128,0.36)

    val Fill07 = Color(0x12FFFFFF)
    val Fill08 = Color(0x14FFFFFF)
    val Fill09 = Color(0x17FFFFFF)
    val Fill10 = Color(0x1AFFFFFF)
    val Fill12 = Color(0x1FFFFFFF)
    val Stroke08 = Color(0x14FFFFFF)
    val Stroke12 = Color(0x1FFFFFFF)
    val Stroke14 = Color(0x24FFFFFF)
    val Stroke16 = Color(0x29FFFFFF)
    val Stroke22 = Color(0x38FFFFFF)
    val Stroke30 = Color(0x4DFFFFFF)

    /** Kachelfarben für Einträge (wie im Entwurf). */
    val TileColors = listOf(
        Color(0xFF0A84FF), Color(0xFF2BB673), Color(0xFF5E5CE6), Color(0xFFBF8A3B),
        Color(0xFF3A3A3C), Color(0xFFFF9F0A), Color(0xFF30B0C7), Color(0xFFFF375F)
    )
}
