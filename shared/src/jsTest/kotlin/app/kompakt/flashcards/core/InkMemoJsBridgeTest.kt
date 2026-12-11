package app.kompakt.flashcards.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class InkMemoJsBridgeTest {
    @Test fun importStudyUndoAndZipThroughTheDesktopApi() {
        val time = 1_796_659_200_000.0
        fun result(text: String) = Json.parse(text) as Map<*, *>
        val imported = result(importDeckFiles(emptyLibrary(), """[{"path":"日本語.txt","content":"名前 :: なまえ\n名字"}]""", time))
        val text = imported["library"] as String
        val deck = LibraryCodec.decode(text).decks.single()
        assertEquals(64, audioEntry(" 名前 ", "なまえ\n名字").substringAfter('/').substringBefore('.').length)
        assertTrue(unzipDeckFiles(deckZipExport(text, deck.id, false)).isNotEmpty())
        val session = DesktopStudy(text, "{}", time)
        val reveal = result(session.action(text, "reveal", "", time))
        assertEquals(true, reveal["revealed"])
        val rated = result(session.action(text, "rate", "GOOD", time))["library"] as String
        assertEquals(1, LibraryCodec.decode(rated).cards.single().review.reps)
        val undone = result(session.action(rated, "undo", "", time + 1))["library"] as String
        assertEquals(0, LibraryCodec.decode(undone).cards.single().review.reps)
    }
}
