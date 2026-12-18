/*
 * Qeyvacy – Schutz für den entschlüsselten XML-Teil (Sicherheitsaudit Runde 2).
 * GPL v3, wie KeePassDX.
 */
package com.kunzisoft.keepass.database.file.input

import com.kunzisoft.keepass.database.exception.XMLMalformedDatabaseException
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException
import java.io.BufferedInputStream
import java.io.InputStream

internal object XmlGuard {

    /** Tiefer verschachtelt hat keine echte KeePass-Datei; schützt vor quadratischer Laufzeit im Parser. */
    const val MAX_DEPTH = 1024

    private const val MAX_PROLOG = 64 * 1024

    /**
     * Prüft den Anfang des XML (Prolog) und lehnt DOCTYPE/ENTITY ab (Billion Laughs, externe Entitäten).
     * Erlaubt: UTF-8-BOM, Leerraum, <?…?> und Kommentare. Danach muss das Wurzelelement kommen.
     */
    fun guardProlog(input: InputStream): InputStream {
        val bin = BufferedInputStream(input, MAX_PROLOG + 16)
        bin.mark(MAX_PROLOG + 8)
        val buf = ByteArray(MAX_PROLOG)
        var n = 0
        while (n < buf.size) {
            val r = bin.read(buf, n, buf.size - n)
            if (r < 0) break
            n += r
        }
        bin.reset()
        var i = 0
        if (n >= 3 && buf[0] == 0xEF.toByte() && buf[1] == 0xBB.toByte() && buf[2] == 0xBF.toByte()) i = 3
        while (true) {
            while (i < n && (buf[i] == ' '.code.toByte() || buf[i] == '\t'.code.toByte()
                        || buf[i] == '\r'.code.toByte() || buf[i] == '\n'.code.toByte())) i++
            if (i >= n) throw XMLMalformedDatabaseException()
            if (buf[i] != '<'.code.toByte() || i + 1 >= n) throw XMLMalformedDatabaseException()
            when (buf[i + 1]) {
                '?'.code.toByte() -> i = indexOf(buf, n, "?>", i + 2) + 2
                '!'.code.toByte() -> {
                    if (!startsWith(buf, n, i, "<!--")) throw XMLMalformedDatabaseException()
                    i = indexOf(buf, n, "-->", i + 4) + 3
                }
                else -> return bin // Wurzelelement erreicht
            }
        }
    }

    private fun startsWith(b: ByteArray, n: Int, at: Int, s: String): Boolean {
        if (at + s.length > n) return false
        for (k in s.indices) if (b[at + k] != s[k].code.toByte()) return false
        return true
    }

    private fun indexOf(b: ByteArray, n: Int, s: String, from: Int): Int {
        var p = from
        while (p + s.length <= n) {
            if (startsWith(b, n, p, s)) return p
            p++
        }
        throw XMLMalformedDatabaseException()
    }

    /** Parser-Hülle, die zu tiefe Verschachtelung und DOCTYPE abbricht. */
    class Parser(private val d: XmlPullParser) : XmlPullParser by d {
        private fun check(e: Int): Int {
            if (d.depth > MAX_DEPTH) throw XmlPullParserException("XML zu tief verschachtelt")
            if (e == XmlPullParser.DOCDECL) throw XmlPullParserException("DOCTYPE nicht erlaubt")
            return e
        }
        override fun next(): Int = check(d.next())
        override fun nextToken(): Int = check(d.nextToken())
        override fun nextTag(): Int = check(d.nextTag())
    }
}
