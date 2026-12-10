package com.liangye.inkmemo.data

import app.kompakt.flashcards.core.Card
import app.kompakt.flashcards.core.Deck
import app.kompakt.flashcards.core.LibraryCodec
import app.kompakt.flashcards.core.LibraryData
import app.kompakt.flashcards.core.ReviewState
import app.kompakt.flashcards.core.offlineAudioEntry
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

class LibraryBackupTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun exportsLibraryProgressAndExactAudioPack() {
        val audio = OfflineAudioPack(folder.root)
        val card = Card("c", "d", "墨", "すみ", review = ReviewState(reps = 2), spellReview = ReviewState(reps = 1))
        val library = LibraryData(decks = listOf(Deck("d", null, "日语")), cards = listOf(card), deletedCardIds = setOf("old"))
        ZipOutputStream(audio.file.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("cards-audio-v1"))
            zip.write('1'.code)
            zip.closeEntry()
            zip.putNextEntry(ZipEntry(card.offlineAudioEntry()))
            zip.write(byteArrayOf(1, 2, 3))
            zip.closeEntry()
        }
        val backup = folder.newFile()
        writeBackup(backup.outputStream(), library, audio)

        ZipFile(backup).use { zip ->
            assertEquals(setOf("library.json", "word-audio.zip"), zip.entries().asSequence().map { it.name }.toSet())
            assertEquals(library, zip.getInputStream(zip.getEntry("library.json")).bufferedReader().use {
                LibraryCodec.decode(it.readText(), requireLibrary = true)
            })
            assertArrayEquals(audio.file.readBytes(), zip.getInputStream(zip.getEntry("word-audio.zip")).use { it.readBytes() })
        }
    }

    @Test
    fun exportsAnImportableEmptyAudioPackWhenThereAreNoRecordings() {
        val audio = OfflineAudioPack(folder.root)
        val backup = folder.newFile()
        writeBackup(backup.outputStream(), LibraryData(), audio)
        val emptyPack = folder.newFile()
        ZipFile(backup).use { zip ->
            zip.getInputStream(zip.getEntry("word-audio.zip")).use { input ->
                emptyPack.outputStream().use { input.copyTo(it) }
            }
        }
        assertEquals(0, audio.importPack(emptyPack))
    }
}
