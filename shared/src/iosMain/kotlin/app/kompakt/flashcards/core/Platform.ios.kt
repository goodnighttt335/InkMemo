
@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package app.kompakt.flashcards.core

import kotlinx.cinterop.*
import platform.CoreCrypto.CC_SHA256
import platform.Foundation.NSTimeZone
import platform.Foundation.NSUUID
import platform.Foundation.NSDate
import platform.Foundation.dateWithTimeIntervalSince1970
import platform.Foundation.defaultTimeZone
import platform.Foundation.timeZoneWithName
import platform.zlib.*

internal actual fun platformRandomUuid(): String = NSUUID().UUIDString.lowercase()

internal actual fun platformSha256Hex(data: ByteArray): String {
    val digest = ByteArray(32)
    digest.usePinned { output ->
        data.usePinned { input ->
            CC_SHA256(if (data.isEmpty()) null else input.addressOf(0), data.size.convert(), output.addressOf(0).reinterpret())
        }
    }
    return digest.joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }
}

internal actual fun platformLocalEpochDay(epochMillis: Long, zoneId: String?): Long {
    val zone = if (zoneId == null) NSTimeZone.defaultTimeZone else
        requireNotNull(NSTimeZone.timeZoneWithName(zoneId)) { "未知时区：$zoneId" }
    val date = NSDate.dateWithTimeIntervalSince1970(epochMillis / 1000.0)
    val seconds = epochMillis.floorDiv(1000L) + zone.secondsFromGMTForDate(date)
    return seconds.floorDiv(86400L)
}

internal actual fun platformGzip(data: ByteArray): ByteArray = transform(data, 31, encode = true)
internal actual fun platformGunzip(data: ByteArray): ByteArray = transform(data, 31, limit = 256 * 1024 * 1024)

internal fun rawDeflate(data: ByteArray): ByteArray = transform(data, -15, encode = true)
internal fun rawInflate(data: ByteArray, size: Int): ByteArray = transform(data, -15, limit = size)

private fun transform(data: ByteArray, bits: Int, encode: Boolean = false, limit: Int = Int.MAX_VALUE): ByteArray =
    memScoped {
        val stream = alloc<z_stream>()
        stream.zalloc = null
        stream.zfree = null
        stream.opaque = null
        stream.avail_in = 0u
        stream.next_in = null
        val status = if (encode) {
            deflateInit2_(stream.ptr, Z_DEFAULT_COMPRESSION, Z_DEFLATED, bits, 8, Z_DEFAULT_STRATEGY, zlibVersion()?.toKString(), sizeOf<z_stream>().toInt())
        } else {
            inflateInit2_(stream.ptr, bits, zlibVersion()?.toKString(), sizeOf<z_stream>().toInt())
        }
        require(status == Z_OK) { "zlib 初始化失败：$status" }
        try {
            val chunk = ByteArray(32 * 1024)
            val output = ZipBytes()
            data.usePinned { input ->
                stream.avail_in = data.size.convert()
                stream.next_in = if (data.isEmpty()) null else input.addressOf(0).reinterpret()
                chunk.usePinned { buffer ->
                    while (true) {
                        stream.avail_out = chunk.size.convert()
                        stream.next_out = buffer.addressOf(0).reinterpret()
                        val code = if (encode) deflate(stream.ptr, Z_FINISH) else inflate(stream.ptr, Z_NO_FLUSH)
                        val count = chunk.size - stream.avail_out.toInt()
                        require(count <= limit - output.size) { "解压数据超过大小限制" }
                        output.append(chunk, count)
                        if (code == Z_STREAM_END) break
                        require(code == Z_OK && count > 0) { "压缩流不完整或无效：$code" }
                    }
                }
            }
            output.toByteArray()
        } finally {
            if (encode) deflateEnd(stream.ptr) else inflateEnd(stream.ptr)
        }
    }

internal fun zipCrc(data: ByteArray): Int = data.usePinned {
    crc32(0u, if (data.isEmpty()) null else it.addressOf(0).reinterpret(), data.size.convert()).toInt()
}

internal actual fun platformBuildZip(entries: List<Pair<String, ByteArray?>>): ByteArray =
    writeIosZip(entries, ::rawDeflate, ::zipCrc)

internal actual fun platformReadZip(bytes: ByteArray, maxEntryBytes: Int): List<Pair<String, ByteArray>> =
    readIosZip(bytes, maxEntryBytes, ::rawInflate, ::zipCrc)
