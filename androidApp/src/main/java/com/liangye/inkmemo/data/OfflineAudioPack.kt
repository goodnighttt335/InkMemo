package com.liangye.inkmemo.data

import java.io.DataInputStream
import java.io.File
import java.util.zip.ZipFile

internal class OfflineAudioPack(private val directory: File) {
    private val file = File(directory, "word-audio.zip")

    fun readClip(name: String): ByteArray? {
        if (!file.isFile) return null
        return ZipFile(file).use { zip ->
            val entry = zip.getEntry(name) ?: return@use null
            require(entry.size in 1..MAX_CLIP_BYTES)
            ByteArray(entry.size.toInt()).also { clip ->
                DataInputStream(zip.getInputStream(entry)).use {
                    it.readFully(clip)
                    require(it.read() == -1)
                }
            }
        }
    }

    companion object {
        const val MAX_CLIP_BYTES = 1024L * 1024
    }
}
