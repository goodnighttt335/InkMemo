package com.liangye.inkmemo.data

import app.kompakt.flashcards.core.Card
import app.kompakt.flashcards.core.Deck
import app.kompakt.flashcards.core.LibraryCodec
import app.kompakt.flashcards.core.LibraryData
import app.kompakt.flashcards.core.ReviewState
import app.kompakt.flashcards.core.SyncCodec
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WebDavSyncTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun migratesLegacyLibraryAndSkipsUnchangedCatalogWhilePullingNewProgress() {
        val file = folder.newFile("library.json").apply { writeText(LibraryCodec.encode(LibraryData())) }
        val store = LibraryStore(file)
        val server = TestDav()
        val legacy = LibraryData(
            decks = listOf(Deck(id = "deck", folderId = null, name = "词库", position = 0)),
            cards = listOf(Card("card", "deck", "ink", "墨水", review = ReviewState(reps = 1, lastReview = 10))),
        )
        server.resource("library.json", LibraryCodec.encode(legacy).toByteArray())
        val sync = WebDavSync(server.client())

        val first = sync.syncLibrary(store, null)
        assertEquals(1, first.addedCards)
        assertNotNull(first.checkpoint)
        assertEquals(legacy, LibraryCodec.decode(file.readText()))
        assertTrue(server.requests.any { it.method == "MKCOL" && it.url.encodedPath.endsWith("/%E5%A2%A8%E8%AE%B0/") })
        assertEquals(listOf("progress.json.gz", "catalog.json.gz"), server.writes())

        val progress = SyncCodec.decodeProgress(SyncCodec.gunzip(server.bytes("progress.json.gz")))
        server.resource("progress.json.gz", SyncCodec.gzip(SyncCodec.encodeProgress(
            progress.copy(entries = progress.entries.map { it.copy(spellReview = ReviewState(reps = 2, lastReview = 12)) }),
        )))
        server.requests.clear()
        val second = sync.syncLibrary(store, first.checkpoint)
        assertEquals(1, second.updatedCards)
        assertEquals(2, store.data.value.cards.single().spellReview?.reps)
        val catalogRequest = server.requests.single { it.url.pathSegments.last() == "catalog.json.gz" }
        assertEquals(first.checkpoint?.lastEtag, catalogRequest.header("If-None-Match"))
        assertTrue(server.writes().isEmpty())
    }

    @Test
    fun failedCatalogUploadCanRetryAfterWritingProgress() {
        val file = folder.newFile("library.json").apply { writeText(LibraryCodec.encode(LibraryData())) }
        val store = LibraryStore(file)
        val server = TestDav()
        val legacy = LibraryData(
            decks = listOf(Deck(id = "deck", folderId = null, name = "词库", position = 0)),
            cards = listOf(Card("card", "deck", "ink", "墨水", review = ReviewState(reps = 1, lastReview = 10))),
        )
        server.resource("library.json", LibraryCodec.encode(legacy).toByteArray())
        server.rejectNextWrite = "catalog.json.gz"
        val sync = WebDavSync(server.client())
        assertThrows(WebDavConflict::class.java) { sync.syncLibrary(store, null) }
        assertTrue(store.data.value.cards.isEmpty())
        assertEquals(1, sync.syncLibrary(store, null).addedCards)
        assertEquals(legacy, store.data.value)
    }

    private class TestDav {
        private data class Resource(val bytes: ByteArray, val etag: String)
        private val files = mutableMapOf<String, Resource>()
        private var revision = 0
        val requests = mutableListOf<Request>()
        var rejectNextWrite: String? = null

        fun resource(name: String, bytes: ByteArray) {
            files[name] = Resource(bytes, "\"v${++revision}\"")
        }

        fun bytes(name: String): ByteArray = files.getValue(name).bytes

        fun writes() = requests.filter { it.method == "PUT" }.map { it.url.pathSegments.last() }

        fun client(): WebDavClient {
            val http = OkHttpClient.Builder().addInterceptor { chain ->
                val request = chain.request()
                requests += request
                respond(request)
            }.build()
            return WebDavClient(WebDavConfig("https://dav.example.test/dav/", "account", "secret", "备份/墨记"), http)
        }

        private fun respond(request: Request): Response {
            val name = request.url.pathSegments.last()
            val file = files[name]
            val builder = Response.Builder().request(request).protocol(Protocol.HTTP_1_1).message("test")
            val code = when (request.method) {
                "MKCOL" -> 201
                "GET" -> when {
                    file == null -> 404
                    request.header("If-None-Match") == file.etag -> 304
                    else -> {
                        builder.body(file.bytes.toResponseBody()).header("ETag", file.etag)
                        200
                    }
                }
                "PUT" -> when {
                    rejectNextWrite == name -> {
                        rejectNextWrite = null
                        412
                    }
                    request.header("If-None-Match") == "*" && file != null -> 412
                    request.header("If-Match") != file?.etag -> 412
                    else -> {
                        val body = Buffer().apply { request.body!!.writeTo(this) }.readByteArray()
                        resource(name, body)
                        builder.header("ETag", files.getValue(name).etag)
                        201
                    }
                }
                else -> 405
            }
            return builder.code(code).build()
        }
    }
}
