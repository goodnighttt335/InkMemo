package com.liangye.inkmemo.data

import app.kompakt.flashcards.core.Card
import app.kompakt.flashcards.core.offlineAudioEntry
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

class OfflineAudioPackTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun keepsOriginalClipsWhenImportingPacksAndAnkiMedia() {
        val old = Card("", "", "町民", "ちょうみん").offlineAudioEntry()
        val added = Card("", "", "準備", "じゅんび").offlineAudioEntry()
        val fromAnki = Card("", "", "habitat", "栖息地").offlineAudioEntry()
        val pack = OfflineAudioPack(folder.root)
        val original = archive("original.zip", "cards-audio-v1" to "1", old to "old")
        val incoming = archive("incoming.zip", "cards-audio-v1" to "1", old to "replacement", added to "new")
        val ankiMedia = archive("anki.apkg", "0" to "replacement", "1" to "anki")

        assertEquals(1, pack.importPack(original))
        assertEquals(1, pack.importPack(incoming))
        assertEquals(0, pack.importPack(incoming))
        ZipFile(ankiMedia).use { assertEquals(1, pack.mergeClips(it, mapOf(old to "0", fromAnki to "1"))) }
        assertArrayEquals("old".toByteArray(), pack.readClip(old))
        assertArrayEquals("new".toByteArray(), pack.readClip(added))
        assertArrayEquals("anki".toByteArray(), pack.readClip(fromAnki))

        val installed = File(folder.root, "word-audio.zip").readBytes()
        assertThrows(IllegalArgumentException::class.java) {
            pack.importPack(archive("invalid.zip", "cards-audio-v1" to "1", old to ""))
        }
        assertArrayEquals(installed, File(folder.root, "word-audio.zip").readBytes())
    }

    private fun archive(name: String, vararg entries: Pair<String, String>): File =
        folder.newFile(name).also { file ->
            ZipOutputStream(file.outputStream()).use { zip ->
                for ((path, text) in entries) {
                    zip.putNextEntry(ZipEntry(path))
                    zip.write(text.toByteArray())
                    zip.closeEntry()
                }
            }
        }
}
