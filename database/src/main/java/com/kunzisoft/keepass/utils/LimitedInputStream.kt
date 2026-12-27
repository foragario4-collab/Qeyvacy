/*
 * Qeyvacy – Obergrenze für entpackte Daten (Audit 4): eine kleine, bösartige Datei
 * darf sich beim Öffnen nicht auf riesige Größe aufblähen. GPL v3, wie KeePassDX.
 */
package com.kunzisoft.keepass.utils

import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream

class LimitedInputStream(input: InputStream, private val max: Long) : FilterInputStream(input) {
    private var total = 0L

    private fun count(n: Int): Int {
        if (n > 0) {
            total += n
            if (total > max) throw IOException("Unpacked data too large")
        }
        return n
    }

    override fun read(): Int = super.read().also { if (it >= 0) count(1) }
    override fun read(b: ByteArray, off: Int, len: Int): Int = count(super.read(b, off, len))
    override fun skip(n: Long): Long = super.skip(n).also { total += it }
    override fun markSupported(): Boolean = false
}
