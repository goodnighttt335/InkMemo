package app.kompakt.flashcards.core

import kotlin.test.*
import kotlin.test.Test

class LearningSessionTest {
    private fun tasks(n: Int, kind: StudyKind = StudyKind.SPELLING) = (0 until n).map { StudyTask("$it", kind) }
    @Test fun correctionDelaysFourAndCommitsOnceAfterRetest() {
        val correction = LearningSession(tasks(6)).spellingFailed().spellingCorrected()
        assertNull(correction.rating)
        var s = correction.session
        assertEquals(listOf("1", "2", "3", "4", "0", "5"), s.queue.map { it.cardId })
        repeat(4) { s = s.spellingPassed(false).session }
        val pass = s.spellingPassed(false, true)
        assertEquals(Rating.AGAIN, pass.rating)
        assertEquals(Section(first = 4, retest = 1), pass.session.section)
    }
    @Test fun threeFailuresBecomePending() {
        var s = LearningSession(tasks(1))
        repeat(2) { s = s.spellingFailed().spellingCorrected().session }
        val last = s.spellingFailed().spellingCorrected()
        assertEquals(Rating.AGAIN, last.rating)
        assertTrue(last.pending)
        assertTrue(last.session.queue.isEmpty())
        assertEquals(1, last.session.section.pending)
    }
    @Test fun hintedSuccessRequiresIndependentRetest() {
        val hinted = LearningSession(tasks(1)).spellingPassed(true)
        assertNull(hinted.rating)
        assertEquals(0, hinted.session.section.first)
        assertEquals(Rating.HARD, hinted.session.spellingPassed(false, true).rating)
    }
    @Test fun recognitionClassificationIsSubmittedOnlyOnce() {
        val fail = LearningSession(tasks(1, StudyKind.RECOGNITION)).recognitionRated(Rating.AGAIN)
        assertEquals(Rating.AGAIN, fail.rating)
        val pass = fail.session.recognitionRated(Rating.GOOD)
        assertNull(pass.rating)
        assertEquals(1, pass.session.section.retest)
    }
    @Test fun tenCompletionsPauseAtSectionBoundary() {
        var s = LearningSession(tasks(11))
        repeat(10) { s = s.spellingPassed(false).session }
        assertTrue(s.paused)
        assertEquals(10, s.section.first)
        assertEquals(1, s.continueSection().queue.size)
        assertEquals(Section(), s.continueSection().section)
    }
    @Test fun bridgeHintShowsPartialThenRetests() {
        val lib = LibraryCodec.encode(LibraryData(
            decks = listOf(Deck("d1", null, "Deck", 0)),
            cards = listOf(Card("c1", "d1", "apple", "苹果")),
        ))
        val study = BridgeStudy(lib, Json.stringify(mapOf("decks" to listOf("d1"), "spelling" to true)), 1_000.0)
        val hinted = Json.parse(study.action(lib, "hint", "", 1_000.0)) as Map<*, *>
        assertEquals("提示：ap", hinted["notice"])
        assertEquals(false, hinted["correcting"])

        val firstPass = Json.parse(study.action(lib, "check", "apple", 1_000.0)) as Map<*, *>
        assertEquals(false, firstPass["rated"])
        assertEquals(true, firstPass["spellPassed"])
        assertEquals(1L, (firstPass["remaining"] as Number).toLong())
        Json.parse(study.action(lib, "next", "", 1_000.0))

        val secondPass = Json.parse(study.action(lib, "check", "apple", 1_000.0)) as Map<*, *>
        assertEquals(0L, (secondPass["remaining"] as Number).toLong())
    }
    @Test fun masteredCardSkipsQueueAndSyncsAndUndoes() {
        val base = LibraryData(
            decks = listOf(Deck("d1", null, "Deck", 0)),
            cards = listOf(Card("c1", "d1", "apple", "苹果"), Card("c2", "d1", "pear", "梨")),
        )
        val encoded = LibraryCodec.encode(base)
        val study = BridgeStudy(encoded, Json.stringify(mapOf("decks" to listOf("d1"))), 1_000.0)
        val afterMaster = Json.parse(study.action(encoded, "master", "", 2_000.0)) as Map<*, *>
        val libAfterMaster = LibraryCodec.decode(afterMaster["library"] as String)
        assertTrue(libAfterMaster.cards.first { it.id == "c1" }.mastered)
        assertEquals(1, libAfterMaster.studyQueue(setOf("d1"), 3_000L, 20).size)

        val merged = mergeLibraries(base, libAfterMaster).merged
        assertTrue(merged.cards.first { it.id == "c1" }.mastered)

        val afterUndo = Json.parse(study.action(afterMaster["library"] as String, "undo", "", 3_000.0)) as Map<*, *>
        val libAfterUndo = LibraryCodec.decode(afterUndo["library"] as String)
        assertFalse(libAfterUndo.cards.first { it.id == "c1" }.mastered)
        assertEquals(2L, (afterUndo["remaining"] as Number).toLong())
    }
}
