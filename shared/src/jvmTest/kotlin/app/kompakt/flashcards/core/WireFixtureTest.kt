package app.kompakt.flashcards.core

import kotlin.test.Test
import kotlin.test.assertEquals

class WireFixtureTest {
    @Test fun sharedWireFixtureRoundTrips() {
        val text = javaClass.getResource("/learning-progress.json")!!.readText()
        assertEquals(Json.parse(text), Json.parse(SyncCodec.encodeProgress(SyncCodec.decodeProgress(text))))
    }
}
