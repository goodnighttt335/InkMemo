package com.liangye.inkmemo.data

import java.io.DataInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

internal class OfflineAudioPack(private val directory: File) {
    val file = File(directory, "word-audio.zip")

    fun readClip(name: String): ByteArray? {
        if (!file.isFile) return null
        return ZipFile(file).use { zip ->
            val entry = zip.getEntry(name) ?: return@use null
            zip.readClip(entry)
        }
    }

    fun importPack(source: File): Int = ZipFile(source).use { zip ->
        require(zip.getEntry(FORMAT_MARKER) != null) { "请选择 Cards 的 word-audio.zip 音频包。" }
        val entries = zip.entries().asSequence().filter { wordEntry.matches(it.name) }.toList()
        require((entries.isNotEmpty() || zip.size() == 1) && entries.all { it.size in 1..MAX_CLIP_BYTES } &&
            entries.map { it.name }.toSet().size == entries.size) { "音频包中没有录音或录音条目无效。" }
        mergeClips(zip, entries.associate { it.name to it.name })
    }

    fun entryNames(): Set<String> {
        if (!file.exists()) return emptySet()
        return ZipFile(file).use { zip ->
            zip.entries().asSequence()
                .filter { wordEntry.matches(it.name) && it.size in 1..MAX_CLIP_BYTES }
                .map { it.name }.toSet()
        }
    }

    fun mergeFrom(source: OfflineAudioPack): Int = if (source.file.isFile) importPack(source.file) else 0

    fun copyForBackup(output: OutputStream) {
        if (file.isFile) {
            file.inputStream().buffered().use { it.copyTo(output) }
        } else {
            val buffer = ByteArrayOutputStream()
            ZipOutputStream(buffer).use { it.writeMarker() }
            buffer.writeTo(output)
        }
    }

    fun writeDelta(output: File, remoteEntries: Set<String>): List<String> {
        if (!file.exists()) return emptyList()
        return ZipFile(file).use { zip ->
            val missing = zip.entries().asSequence().filter {
                wordEntry.matches(it.name) && it.size in 1..MAX_CLIP_BYTES && it.name !in remoteEntries
            }.distinctBy { it.name }.toList()
            if (missing.isEmpty()) return emptyList()
            ZipOutputStream(output.outputStream().buffered()).use { out ->
                out.setLevel(Deflater.NO_COMPRESSION)
                out.writeMarker()
                for (entry in missing) {
                    out.putNextEntry(ZipEntry(entry.name))
                    out.write(zip.readClip(entry))
                    out.closeEntry()
                }
            }
            require(output.length() <= MAX_ARCHIVE_BYTES) { "待上传音频包超过 512 MB。" }
            missing.map { it.name }
        }
    }

    fun mergeClips(source: ZipFile, entryNames: Map<String, String>): Int = synchronized(writeLock) {
        if (entryNames.isEmpty()) return 0
        var staged: File? = null
        try {
            val count = file.takeIf(File::exists)?.let(::ZipFile).use { existing ->
                val additions = entryNames.mapNotNull { (name, sourceName) ->
                    val entry = source.getEntry(sourceName)
                    if (existing?.getEntry(name) != null || !wordEntry.matches(name) ||
                        entry == null || entry.isDirectory || entry.size !in 1..MAX_CLIP_BYTES
                    ) null else name to entry
                }
                if (additions.isEmpty()) return 0

                val output = File.createTempFile("word-audio-", ".zip", directory).also { staged = it }
                ZipOutputStream(output.outputStream().buffered()).use { out ->
                    out.setLevel(Deflater.NO_COMPRESSION)
                    if (existing?.getEntry(FORMAT_MARKER) == null) {
                        out.writeMarker()
                    }
                    if (existing != null) {
                        for (entry in existing.entries()) {
                            out.putNextEntry(ZipEntry(entry.name))
                            existing.getInputStream(entry).use { it.copyLimitedTo(out, MAX_ARCHIVE_BYTES) }
                            out.closeEntry()
                        }
                    }
                    for ((name, entry) in additions) {
                        out.putNextEntry(ZipEntry(name))
                        out.write(source.readClip(entry))
                        out.closeEntry()
                    }
                }
                additions.size
            }
            val output = checkNotNull(staged)
            require(output.length() <= MAX_ARCHIVE_BYTES) { "合并后的音频包超过 512 MB。" }
            Files.move(output.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            count
        } finally {
            staged?.delete()
        }
    }

    private fun ZipFile.readClip(entry: ZipEntry): ByteArray {
        require(entry.size in 1..MAX_CLIP_BYTES)
        return ByteArray(entry.size.toInt()).also { clip ->
            DataInputStream(getInputStream(entry)).use {
                it.readFully(clip)
                require(it.read() == -1)
            }
        }
    }

    private fun ZipOutputStream.writeMarker() {
        putNextEntry(ZipEntry(FORMAT_MARKER))
        write('1'.code)
        closeEntry()
    }

    companion object {
        private const val FORMAT_MARKER = "cards-audio-v1"
        private const val MAX_CLIP_BYTES = 1024L * 1024
        private val wordEntry = Regex("words/[0-9a-f]{64}\\.mp3")
        private val writeLock = Any()
    }
}
