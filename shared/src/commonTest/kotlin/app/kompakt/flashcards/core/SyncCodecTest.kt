package app.kompakt.flashcards.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncCodecTest {
    @Test
    fun organizationAndExplicitProgressChangesSurviveOlderSnapshots() {
        val review = ReviewState(reps = 1, lastReview = 100)
        val old = LibraryData(
            folders = listOf(Folder("f1", null, "旧名称"), Folder("f2", null, "待删除")),
            decks = listOf(Deck("source", null, "来源"), Deck("target", null, "目标"), Deck("empty", "f2", "空牌组")),
            cards = listOf(Card("c", "source", "front", "back", review, true, review)),
        )
        val edited = old.editCard("c", "front", "edited elsewhere", now = 250)
        val organized = old.moveCard("c", "target", now = 200)
            .moveDeck("target", "f1", now = 200)
            .renameFolder("f1", "新名称", now = 200)
            .deleteFolder("f2")
            .resetDeck("target", now = 200)
            .toggleStar("c", now = 200)
        val onDisk = LibraryCodec.decode(LibraryCodec.encode(organized))
        assertEquals(organized, onDisk)

        val catalog = SyncCodec.decodeCatalog(SyncCodec.encodeCatalog(organized.toCatalogSnapshot()))
        val progress = SyncCodec.decodeProgress(SyncCodec.encodeProgress(organized.toProgressSnapshot()))
        val merged = assembleLibrary(
            mergeCatalog(edited.toCatalogSnapshot(), catalog),
            mergeProgress(edited.toProgressSnapshot(), progress),
        )
        assertEquals(mergeLibraries(edited, organized).merged, merged)
        assertEquals("新名称", merged.folders.single().name)
        assertEquals("f1", merged.deck("target")?.folderId)
        assertEquals(null, merged.deck("empty"))
        val card = merged.cards.single()
        assertEquals("target", card.deckId)
        assertEquals("edited elsewhere", card.back)
        assertEquals(ReviewState.NEW, card.review)
        assertEquals(null, card.spellReview)
        assertEquals(false, card.starred)

        val studiedAgain = merged.setReview("c", review.copy(lastReview = 300))
        val afterNewStudy = mergeProgress(progress, studiedAgain.toProgressSnapshot())
        assertEquals(300L, afterNewStudy.entries.single().review.lastReview)
    }
    @Test
    fun managementChangesSyncWithoutLosingReviewOrRestoringDeletedItems() {
        val reviewed = ReviewState(reps = 3, lastReview = 100)
        val spelling = ReviewState(reps = 1, lastReview = 110)
        val original = LibraryData(
            decks = listOf(Deck("kept", null, "原名"), Deck("drop", null, "旧牌组")),
            cards = listOf(
                Card("edit", "kept", "word", "旧释义", starred = true),
                Card("remove", "kept", "obsolete", "旧卡片"),
                Card("inside", "drop", "example", "例子"),
            ),
        )
        val edited = original.renameDeck("kept", "新名称", now = 200)
            .editCard("edit", "word", "新释义", now = 210)
            .deleteCard("remove")
            .deleteDeck("drop")
        assertEquals(edited, LibraryCodec.decode(LibraryCodec.encode(edited)))
        val otherDevice = original.upsertCard(original.cards.first().copy(review = reviewed, spellReview = spelling))
        val decoded = SyncCodec.decodeCatalog(SyncCodec.encodeCatalog(edited.toCatalogSnapshot()))
        val progress = mergeProgress(edited.toProgressSnapshot(), otherDevice.toProgressSnapshot())
        for (catalog in listOf(
            mergeCatalog(otherDevice.toCatalogSnapshot(), decoded),
            mergeCatalog(decoded, otherDevice.toCatalogSnapshot()),
        )) {
            val result = assembleLibrary(catalog, progress)
            assertEquals("新名称", result.decks.single().name)
            val card = result.cards.single()
            assertEquals("新释义", card.back)
            assertEquals(reviewed, card.review)
            assertEquals(spelling, card.spellReview)
            assertTrue(card.starred)
            assertEquals(setOf("remove"), result.deletedCardIds)
            assertEquals(setOf("drop"), result.deletedDeckIds)
        }
        assertEquals("新释义", mergeLibraries(otherDevice, edited).merged.cards.single().back)
    }


    @Test
    fun gzipAndSnapshotCodecsRoundTrip() {
        val library = LibraryData(
            folders = listOf(Folder("f1", null, "英语")),
            decks = listOf(Deck("d1", "f1", "雅思")),
            cards = listOf(
                Card(
                    "c1", "d1", "apple", "苹果",
                    review = ReviewState(due = 5000L, stability = 3.2, difficulty = 4.8, reps = 1, lastReview = 1000L, firstStudyDay = 10L),
                    starred = true,
                ),
                Card("c2", "d1", "banana", "香蕉", review = ReviewState.NEW, starred = false),
            ),
            newStudyDay = 10L,
            newCardsStudied = 1,
            newCardsStudiedByDeck = mapOf("d1" to 1),
        )

        val catalog = library.toCatalogSnapshot()
        val progress = library.toProgressSnapshot()
        // Unstudied & unstarred card c2 should not be included in progress snapshot.
        assertEquals(1, progress.entries.size)
        assertEquals("c1", progress.entries.first().id)

        val decodedCatalog = SyncCodec.decodeCatalog(SyncCodec.gunzip(SyncCodec.gzip(SyncCodec.encodeCatalog(catalog))))
        val decodedProgress = SyncCodec.decodeProgress(SyncCodec.gunzip(SyncCodec.gzip(SyncCodec.encodeProgress(progress))))

        val reassembled = assembleLibrary(decodedCatalog, decodedProgress)
        assertEquals(library, reassembled)
    }

    @Test
    fun splitMergeMatchesFullMerge() {
        val local = LibraryData(
            decks = listOf(Deck("d1", null, "雅思")),
            cards = listOf(
                Card("c1", "d1", "apple", "苹果", ReviewState(due = 2000L, stability = 2.0, difficulty = 5.0, reps = 1, lastReview = 1000L)),
                Card("c2", "d1", "banana", "香蕉", ReviewState.NEW, starred = true),
            ),
            newStudyDay = 20L,
            newCardsStudied = 1,
            newCardsStudiedByDeck = mapOf("d1" to 1),
        )
        val remote = LibraryData(
            decks = listOf(Deck("d1", null, "雅思"), Deck("d2", null, "日语")),
            cards = listOf(
                Card("c1", "d1", "apple", "苹果", ReviewState(due = 9000L, stability = 6.0, difficulty = 4.2, reps = 2, lastReview = 5000L)),
                Card("c3", "d2", "猫", "ねこ", ReviewState(due = 3000L, stability = 1.5, difficulty = 5.0, reps = 1, lastReview = 2000L)),
            ),
            newStudyDay = 20L,
            newCardsStudied = 1,
            newCardsStudiedByDeck = mapOf("d2" to 1),
        )

        val mergedCatalog = mergeCatalog(local.toCatalogSnapshot(), remote.toCatalogSnapshot())
        val mergedProgress = mergeProgress(local.toProgressSnapshot(), remote.toProgressSnapshot())
        val assembled = assembleLibrary(mergedCatalog, mergedProgress)

        assertEquals(3, assembled.cards.size)
        assertEquals(5000L, assembled.cards.first { it.id == "c1" }.review.lastReview)
        assertTrue(assembled.cards.first { it.id == "c2" }.starred)
        assertEquals(2000L, assembled.cards.first { it.id == "c3" }.review.lastReview)
        assertEquals(mapOf("d1" to 1, "d2" to 1), assembled.newCardsStudiedByDeck)
        assertEquals(2, assembled.newCardsStudied)
    }

    @Test
    fun audioManifestRoundTrip() {
        val manifest = AudioManifest(
            packs = listOf(
                AudioPackEntry(
                    file = "pack-123-abcd.zip",
                    size = 1024L,
                    entries = listOf("words/${"a".repeat(64)}.mp3", "words/${"b".repeat(64)}.mp3"),
                ),
            ),
        )
        val decoded = AudioManifestCodec.decode(
            SyncCodec.gunzip(SyncCodec.gzip(AudioManifestCodec.encode(manifest))),
        )
        assertEquals(manifest, decoded)
    }
}
