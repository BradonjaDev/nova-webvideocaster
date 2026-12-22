package dev.bradonja.novacast.core

import java.io.ByteArrayOutputStream
import java.io.InputStream

/** Reads at most [limit] bytes. `InputStream.readNBytes` only exists from Android 13 on; the app supports 8+. */
fun InputStream.readAtMost(limit: Int): ByteArray {
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(16 * 1024)
    while (out.size() < limit) {
        val n = read(buffer, 0, minOf(buffer.size, limit - out.size()))
        if (n < 0) break
        out.write(buffer, 0, n)
    }
    return out.toByteArray()
}
