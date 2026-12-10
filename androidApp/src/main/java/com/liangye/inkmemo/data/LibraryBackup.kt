package com.liangye.inkmemo.data

import android.content.ContentValues
import android.content.Context
import android.os.Environment
import android.provider.MediaStore
import app.kompakt.flashcards.core.LibraryCodec
import app.kompakt.flashcards.core.LibraryData
import java.io.OutputStream
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

internal fun exportLibraryBackup(context: Context, library: LibraryData, audio: OfflineAudioPack): String {
    val timestamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("uuuuMMdd-HHmmss"))
    val name = "InkMemo-$timestamp.zip"
    val resolver = context.contentResolver
    val values = ContentValues().apply {
        put(MediaStore.Downloads.DISPLAY_NAME, name)
        put(MediaStore.Downloads.MIME_TYPE, "application/zip")
        put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/")
        put(MediaStore.Downloads.IS_PENDING, 1)
    }
    val uri = checkNotNull(resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)) {
        "无法在 Download 创建备份。"
    }
    try {
        val output = checkNotNull(resolver.openOutputStream(uri)) { "无法写入备份。" }
        output.use { writeBackup(it, library, audio) }
        val published = resolver.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
        check(published == 1) { "无法发布备份文件。" }
    } catch (failure: Exception) {
        runCatching { resolver.delete(uri, null, null) }
        throw failure
    }
    val actualName = runCatching {
        resolver.query(uri, arrayOf(MediaStore.Downloads.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
    }.getOrNull()
    return "${Environment.DIRECTORY_DOWNLOADS}/${actualName ?: name}"
}

internal fun writeBackup(output: OutputStream, library: LibraryData, audio: OfflineAudioPack) {
    ZipOutputStream(output.buffered()).use { zip ->
        zip.putNextEntry(ZipEntry("library.json"))
        zip.write(LibraryCodec.encode(library).encodeToByteArray())
        zip.closeEntry()

        zip.setLevel(Deflater.NO_COMPRESSION)
        zip.putNextEntry(ZipEntry("word-audio.zip"))
        audio.copyForBackup(zip)
        zip.closeEntry()
    }
}
