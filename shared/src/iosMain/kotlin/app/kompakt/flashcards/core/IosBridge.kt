
@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package app.kompakt.flashcards.core

import kotlinx.cinterop.*
import platform.Foundation.NSData
import platform.Foundation.create
import platform.posix.memcpy

class IosBridge {
    fun emptyLibrary(): String = bridgeEmptyLibrary()

    @Throws(Exception::class)
    fun call(operation: String, text: String, payload: String, time: Double): String {
        try {
            val args = Json.parse(payload) as? Map<*, *> ?: error("参数格式无效")
            fun value(key: String) = args[key] as? String
            fun required(key: String) = requireNotNull(value(key)) { "缺少参数：$key" }
            return when (operation) {
                "validate" -> bridgeValidateLibrary(text)
                "search" -> bridgeSearchLibrary(text, required("query"))
                "describe" -> bridgeDescribeCard(required("front"), required("back"))
                "plain" -> bridgePlainText(text)
                "ankiText" -> RichText.plain(AnkiText.toText(text, html = null))
                "edit" -> bridgeEditLibrary(text, required("operation"), Json.stringify(args["fields"]), time)
                "importFiles" -> bridgeImportDeckFiles(text, Json.stringify(args["files"]), time)
                "mergeLibrary" -> LibraryCodec.encode(mergeLibraries(LibraryCodec.decode(text, true), LibraryCodec.decode(required("remote"), true)).merged)
                "split" -> bridgeSplitLibrary(text)
                "mergeSplit" -> bridgeMergeSplitLibrary(text, value("catalog"), value("progress"), value("legacy"))
                "deckText" -> bridgeDeckTextExport(text, required("id"))
                "audioEntry" -> bridgeAudioEntry(required("front"), required("back"))
                "audioEntries" -> Json.stringify(bridgeAudioEntries(text).toList())
                "hash" -> platformSha256Hex(text.encodeToByteArray())
                "day" -> studyDay(time.toLong()).toString()
                else -> error("未知内核操作：$operation")
            }
        } catch (e: Exception) {
            throw e
        } catch (t: Throwable) {
            throw IllegalStateException(t.message ?: t::class.simpleName ?: "内核异常")
        }
    }

    @Throws(Exception::class)
    fun startStudy(text: String, options: String, time: Double): IosStudy = IosStudy(BridgeStudy(text, options, time))

    @Throws(Exception::class)
    fun gzip(text: String): NSData = platformGzip(text.encodeToByteArray()).nativeData()

    @Throws(Exception::class)
    fun gunzip(data: NSData): String = platformGunzip(data.kotlinBytes()).decodeToString(throwOnInvalidSequence = true)

    @Throws(Exception::class)
    fun unzip(data: NSData, maximumEntryBytes: Int): List<IosArchiveEntry> =
        platformReadZip(data.kotlinBytes(), maximumEntryBytes).map { (name, bytes) -> IosArchiveEntry(name, bytes.nativeData()) }

    @Throws(Exception::class)
    fun zip(entries: List<IosArchiveEntry>): NSData =
        platformBuildZip(entries.map { it.name to it.data.kotlinBytes() }).nativeData()

    @Throws(Exception::class)
    fun deckZip(text: String, id: String, folder: Boolean): NSData =
        bridgeDeckZipExport(text, id, folder).nativeData()
}

class IosStudy internal constructor(private val study: BridgeStudy) {
    private var restore: (() -> Unit)? = null

    @Throws(Exception::class)
    fun action(text: String, command: String, input: String, time: Double): String {
        restore = study.checkpoint()
        return study.action(text, command, input, time)
    }

    fun commit() {
        restore = null
    }

    fun rollback() {
        restore?.invoke()
        restore = null
    }
}

class IosArchiveEntry(val name: String, val data: NSData)

private fun NSData.kotlinBytes(): ByteArray {
    require(length <= Int.MAX_VALUE.toULong()) { "文件过大" }
    return ByteArray(length.toInt()).also { result ->
        if (result.isNotEmpty()) result.usePinned { memcpy(it.addressOf(0), bytes, length) }
    }
}

private fun ByteArray.nativeData(): NSData =
    usePinned { NSData.create(bytes = if (isEmpty()) null else it.addressOf(0), length = size.convert()) }
