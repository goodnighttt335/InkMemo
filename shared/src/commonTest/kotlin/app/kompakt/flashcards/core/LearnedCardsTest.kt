package app.kompakt.flashcards.core

import kotlin.test.Test
import kotlin.test.assertEquals

class LearnedCardsTest {
    @Test
    fun historyIsScopedToCurrentDeckAndTracksProgress() {
        val fresh = Card("new", "a", "word", "meaning", starred = true)
        val old = fresh.copy(id = "old", review = ReviewState(reps = 5, lastReview = 10))
        val again = old.copy(id = "again", review = ReviewState(reps = 1, lastReview = 20, relearning = true))
        val known = fresh.copy(id = "known", mastered = true)
        val other = old.copy(id = "other", deckId = "b")
        val library = LibraryData(cards = listOf(fresh, known, old, other, again))
        assertEquals(listOf(again, old, known), library.cardsOf("a").learnedCards())
        assertEquals(listOf(other), library.cardsOf("b").learnedCards())
        assertEquals(listOf("known"), library.resetDeck("a").cardsOf("a").learnedCards().map { it.id })
        assertEquals(emptyList(), library.cardsOf("missing").learnedCards())
    }
}
