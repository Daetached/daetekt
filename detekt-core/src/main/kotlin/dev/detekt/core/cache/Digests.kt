package dev.detekt.core.cache

import java.io.File
import java.security.MessageDigest
import java.util.HexFormat

private const val DIGEST_BYTES = 16
private const val BUFFER_BYTES = 1 shl 16

internal fun digestOf(text: String): String = digestOf(text.toByteArray())

internal fun digestOf(bytes: ByteArray): String = sha256().digest(bytes).shortened()

internal fun digestOf(file: File): String {
    val digest = sha256()
    val buffer = ByteArray(BUFFER_BYTES)
    file.inputStream().use { input ->
        var count = input.read(buffer)
        while (count >= 0) {
            digest.update(buffer, 0, count)
            count = input.read(buffer)
        }
    }
    return digest.digest().shortened()
}

private fun sha256(): MessageDigest = MessageDigest.getInstance("SHA-256")

private fun ByteArray.shortened(): String = HexFormat.of().formatHex(this, 0, DIGEST_BYTES)
