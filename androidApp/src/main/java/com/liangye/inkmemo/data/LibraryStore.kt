package com.liangye.inkmemo.data

import app.kompakt.flashcards.core.Card
import app.kompakt.flashcards.core.Deck
import app.kompakt.flashcards.core.ImportReport
import app.kompakt.flashcards.core.IncomingFile
import app.kompakt.flashcards.core.LibraryCodec
import app.kompakt.flashcards.core.LibraryData
import app.kompakt.flashcards.core.importFiles
import app.kompakt.flashcards.core.newId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Holds the library in memory and persists it atomically to `library.json` in private storage.
 * Compatible with legacy Cards `library.json` exports for zero-loss migration.
 */
class LibraryStore(private val file: File) {

    private val lock = Any()
    private val persistenceLock = Any()
    private val _data = MutableStateFlow(loadOrSeed())
    val data: StateFlow<LibraryData> = _data

    private val writer = Executors.newSingleThreadExecutor { r -> Thread(r, "inkmemo-library-save") }
    private val saveQueued = AtomicBoolean(false)

    fun update(transform: (LibraryData) -> LibraryData) {
        synchronized(lock) { _data.value = transform(_data.value) }
        scheduleSave()
    }

    fun <T> updateAndGet(transform: (LibraryData) -> Pair<LibraryData, T>): T {
        val result: T
        synchronized(lock) {
            val (next, r) = transform(_data.value)
            _data.value = next
            result = r
        }
        scheduleSave()
        return result
    }

    internal fun <T> updateAndSave(transform: (LibraryData) -> Pair<LibraryData, T>): T =
        synchronized(persistenceLock) {
            synchronized(lock) {
                val current = _data.value
                val (next, result) = transform(current)
                if (next != current) {
                    saveSnapshot(next)
                    _data.value = next
                }
                result
            }
        }

    fun importFiles(files: List<IncomingFile>, mirror: Boolean = false, appendOnly: Boolean = false): ImportReport =
        updateAndGet { it.importFiles(files, mirror, appendOnly, now = System.currentTimeMillis()) }

    /** Imports a legacy `library.json` exported from Cards, preserving all review and spellReview states. */
    fun importLegacyLibraryJson(jsonText: String): Result<Int> = runCatching {
        val imported = LibraryCodec.decode(jsonText, requireLibrary = true)
        update { imported }
        imported.cards.size
    }

    private fun loadOrSeed(): LibraryData {
        if (file.exists()) {
            return try {
                LibraryCodec.decode(file.readText())
            } catch (_: Exception) {
                runCatching { file.copyTo(File(file.parentFile, file.name + ".unreadable"), overwrite = true) }
                LibraryData()
            }
        }
        return seedInitialSample().also { sample ->
            runCatching {
                file.parentFile?.mkdirs()
                file.writeText(LibraryCodec.encode(sample))
            }
        }
    }

    private fun scheduleSave() {
        if (!saveQueued.compareAndSet(false, true)) return
        writer.execute {
            synchronized(persistenceLock) {
                saveQueued.set(false)
                saveSnapshot(_data.value)
            }
        }
    }

    private fun saveSnapshot(data: LibraryData) {
        file.parentFile?.mkdirs()
        val temp = File.createTempFile("library-", ".tmp", file.parentFile)
        try {
            temp.writeText(LibraryCodec.encode(data))
            Files.move(temp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            temp.delete()
        }
    }

    private fun seedInitialSample(): LibraryData {
        val jpDeckId = newId()
        val enDeckId = newId()
        return LibraryData(
            decks = listOf(
                Deck(id = jpDeckId, folderId = null, name = "日语示例词库", position = 0, spellEnabled = true),
                Deck(id = enDeckId, folderId = null, name = "英语示例词库", position = 1, spellEnabled = true),
            ),
            cards = listOf(
                Card(newId(), jpDeckId, "町民", "ちょうみん\n\n镇上的居民，城镇居民\n\n町民の協力で祭りが成功した。\n在镇上居民的协助下，祭典取得了成功。"),
                Card(newId(), jpDeckId, "準備", "じゅんび\n\n准备，预备\n\n旅行の準備はもう終わりましたか。\n旅行的准备已经做好了吗？"),
                Card(newId(), jpDeckId, "約束", "やくそく\n\n约定，承诺\n\n友達と約束した。\n和朋友约好了。"),
                Card(newId(), enDeckId, "resilient", "/rɪˈzɪliənt/ adj.\n有韧性的；能迅速恢复的\n\nLocal communities proved remarkably resilient."),
                Card(newId(), enDeckId, "habitat", "/ˈhæbɪtæt/ n.\n栖息地，自然环境\n\nProtecting natural habitats is essential."),
            ),
        )
    }
}
