@file:Suppress("UnsafeCastFromDynamic")

package app.kompakt.flashcards.core

import kotlin.js.Date

private val crypto = js("require('node:crypto')")
private val zlib = js("require('node:zlib')")
private val buffer = js("require('node:buffer').Buffer")
private val zipConstructor = js("require('adm-zip')")
private val newZip = js("(ctor, bytes) => bytes == null ? new ctor() : new ctor(bytes)")
private val maxInflatedBytes = js("({maxOutputLength: 67108864})")

internal actual fun platformRandomUuid(): String = crypto.randomUUID()
internal actual fun platformSha256Hex(data: ByteArray): String =
    crypto.createHash("sha256").update(buffer.from(data)).digest("hex")

private fun nodeBytes(bytes: dynamic): ByteArray = ByteArray(bytes.length as Int) { (bytes[it] as Int).toByte() }

internal actual fun platformGzip(data: ByteArray): ByteArray = nodeBytes(zlib.gzipSync(buffer.from(data)))
internal actual fun platformGunzip(data: ByteArray): ByteArray = nodeBytes(zlib.gunzipSync(buffer.from(data), maxInflatedBytes))

internal actual fun platformLocalEpochDay(epochMillis: Long, zoneId: String?): Long {
    val options = js("({year: 'numeric', month: 'numeric', day: 'numeric'})")
    if (zoneId != null) options.timeZone = zoneId
    val formatter = js("(options) => new Intl.DateTimeFormat('en-CA-u-ca-iso8601', options)")(options)
    val parts: Array<dynamic> = formatter.formatToParts(Date(epochMillis.toDouble()))
    fun part(type: String) = (parts.first { it.type == type }.value as String).toInt()
    val utc = js("(y, m, d) => { const date = new Date(0); date.setUTCFullYear(y, m, d); return date.getTime() }")
    return (utc(part("year"), part("month") - 1, part("day")) as Double).toLong() / DAY_MS
}

internal actual fun platformBuildZip(entries: List<Pair<String, ByteArray?>>): ByteArray {
    val zip = newZip(zipConstructor, null)
    for ((name, contents) in entries) zip.addFile(name, buffer.from(contents ?: ByteArray(0)))
    return nodeBytes(zip.toBuffer())
}

internal actual fun platformReadZip(bytes: ByteArray, maxEntryBytes: Int): List<Pair<String, ByteArray>> {
    val zip = newZip(zipConstructor, buffer.from(bytes))
    val entries: Array<dynamic> = zip.getEntries()
    return entries.mapNotNull { entry ->
        if (entry.isDirectory as Boolean || (entry.header.size as Double) > maxEntryBytes) null
        else nodeBytes(entry.getData()).takeIf { it.size <= maxEntryBytes }?.let { (entry.entryName as String) to it }
    }
}
