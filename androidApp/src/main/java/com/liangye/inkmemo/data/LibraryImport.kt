package com.liangye.inkmemo.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import app.kompakt.flashcards.core.DeckParser
import app.kompakt.flashcards.core.IncomingFile
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream

internal const val MAX_ARCHIVE_BYTES = 512L * 1024 * 1024
private const val MAX_TEXT_BYTES = 16L * 1024 * 1024

internal class LibraryImport(private val context: Context, private val library: LibraryStore) {
    private val audio = OfflineAudioPack(context.filesDir)

    fun import(uri: Uri, legacyOnly: Boolean): String {
        val resolver = context.contentResolver
        val displayName = if (uri.scheme == "content") {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        } else null
        val name = (displayName ?: uri.lastPathSegment.orEmpty()).substringAfterLast('/').substringAfterLast('\\')
        val extension = name.substringAfterLast('.', "").lowercase()
        require(isImportable(name, legacyOnly)) { "无法识别所选文件的格式。" }
        val input = resolver.openInputStream(uri) ?: error("无法打开所选文件。")
        return input.use {
            when (extension) {
                "json" -> {
                    val count = library.importLegacyLibraryJson(it.readImportText().removePrefix("\uFEFF")).getOrThrow()
                    "已导入 $count 张卡片及复习进度"
                }
                "apkg", "zip" -> {
                    val staged = File.createTempFile("inkmemo-import-", ".$extension", context.cacheDir)
                    try {
                        staged.outputStream().buffered().use { target -> it.copyLimitedTo(target, MAX_ARCHIVE_BYTES) }
                        if (extension == "apkg") ApkgImport.import(staged, context.cacheDir, audio, library)
                        else "新增 ${audio.importPack(staged)} 段离线录音"
                    } finally {
                        staged.delete()
                    }
                }
                else -> {
                    val report = library.importFiles(listOf(IncomingFile(name, it.readImportText())), appendOnly = true)
                    val summary = if (report.decksAdded + report.decksUpdated > 0) report.summary else "没有导入卡片"
                    listOfNotNull(summary, report.warnings.firstOrNull()).joinToString("\n")
                }
            }
        }
    }

    companion object {
        fun isImportable(name: String, legacyOnly: Boolean): Boolean {
            val extension = name.substringAfterLast('.', "").lowercase()
            if (extension == "json") return true
            return !legacyOnly && (extension in setOf("apkg", "zip") || DeckParser.isSupported(name))
        }
    }
}

internal fun InputStream.readImportText(): String = ByteArrayOutputStream().also {
    copyLimitedTo(it, MAX_TEXT_BYTES)
}.toString(Charsets.UTF_8.name())

internal fun InputStream.copyLimitedTo(target: OutputStream, maxBytes: Long) {
    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
    var total = 0L
    while (true) {
        val count = read(buffer)
        if (count < 0) return
        total += count
        require(total <= maxBytes) { "导入文件超过 ${maxBytes / (1024 * 1024)} MB。" }
        target.write(buffer, 0, count)
    }
}
