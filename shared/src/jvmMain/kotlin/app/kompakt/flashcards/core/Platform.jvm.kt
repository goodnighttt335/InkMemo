package app.kompakt.flashcards.core

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

internal actual fun platformRandomUuid(): String = UUID.randomUUID().toString()

internal actual fun platformSha256Hex(data: ByteArray): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(data)
    return digest.joinToString("") { "%02x".format(it.toInt() and 0xff) }
}

internal actual fun platformGzip(data: ByteArray): ByteArray {
    val out = ByteArrayOutputStream()
    GZIPOutputStream(out).use { it.write(data) }
    return out.toByteArray()
}

internal actual fun platformGunzip(data: ByteArray): ByteArray =
    GZIPInputStream(ByteArrayInputStream(data)).use { it.readBytes() }

internal actual fun platformLocalEpochDay(epochMillis: Long, zoneId: String?): Long {
    val zone = if (zoneId == null) ZoneId.systemDefault() else ZoneId.of(zoneId)
    return Instant.ofEpochMilli(epochMillis).atZone(zone).toLocalDate().toEpochDay()
}

internal actual fun platformBuildZip(entries: List<Pair<String, ByteArray?>>): ByteArray {
    val out = ByteArrayOutputStream()
    ZipOutputStream(out).use { zip ->
        for ((name, bytes) in entries) {
            zip.putNextEntry(ZipEntry(name))
            if (bytes != null) zip.write(bytes)
            zip.closeEntry()
        }
    }
    return out.toByteArray()
}

internal actual fun platformReadZip(bytes: ByteArray, maxEntryBytes: Int): List<Pair<String, ByteArray>> {
    val out = mutableListOf<Pair<String, ByteArray>>()
    ZipInputStream(bytes.inputStream()).use { zip ->
        while (true) {
            val entry = zip.nextEntry ?: break
            if (!entry.isDirectory) {
                val data = zip.readBytes()
                if (data.size <= maxEntryBytes) out += entry.name to data
            }
        }
    }
    return out
}
