package app.kompakt.flashcards.core

internal expect fun platformRandomUuid(): String

internal expect fun platformSha256Hex(data: ByteArray): String

internal expect fun platformGzip(data: ByteArray): ByteArray

internal expect fun platformGunzip(data: ByteArray): ByteArray

internal expect fun platformLocalEpochDay(epochMillis: Long, zoneId: String? = null): Long

internal expect fun platformBuildZip(entries: List<Pair<String, ByteArray?>>): ByteArray

internal expect fun platformReadZip(bytes: ByteArray, maxEntryBytes: Int): List<Pair<String, ByteArray>>
