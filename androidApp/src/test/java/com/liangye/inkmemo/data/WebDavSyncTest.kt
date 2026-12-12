package com.liangye.inkmemo.data

import app.kompakt.flashcards.core.Card
import app.kompakt.flashcards.core.AudioManifest
import app.kompakt.flashcards.core.AudioManifestCodec
import app.kompakt.flashcards.core.AudioPackEntry
import app.kompakt.flashcards.core.Deck
import app.kompakt.flashcards.core.LibraryCodec
import app.kompakt.flashcards.core.LibraryData
import app.kompakt.flashcards.core.ReviewState
import app.kompakt.flashcards.core.SyncCodec
import app.kompakt.flashcards.core.offlineAudioEntry
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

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

    @Test
    fun audioZipSyncKeepsBothSidesExistingClipsAndSkipsUnchangedPack() {
        val local = OfflineAudioPack(folder.newFolder())
        val shared = audioKey("shared")
        val localOnly = audioKey("local")
        val remoteOnly = audioKey("remote")
        local.importPack(folder.newFile().apply { writeBytes(zip(shared to "local choice", localOnly to "local")) })
        val server = TestDav().apply {
            resource("word-audio.zip", zip(shared to "remote choice", remoteOnly to "remote"))
        }
        val sync = WebDavAudioSync(server.client(), local, folder.root)

        val result = sync.sync(null)
        assertEquals(1, result.downloaded)
        assertEquals(1, result.uploaded)
        assertArrayEquals("local choice".toByteArray(), local.readClip(shared))
        assertArrayEquals("remote".toByteArray(), local.readClip(remoteOnly))
        val remoteCopy = folder.newFile().apply { writeBytes(server.bytes("word-audio.zip")) }
        ZipFile(remoteCopy).use { updated ->
            assertEquals("remote choice", updated.getInputStream(updated.getEntry(shared)).reader().use { it.readText() })
            assertEquals(setOf(shared, localOnly, remoteOnly, "cards-audio-v1"), updated.entries().asSequence().map { it.name }.toSet())
        }

        server.requests.clear()
        assertNotNull(result.checkpoint)
        assertEquals(AudioSyncResult(0, 0, result.checkpoint), sync.sync(result.checkpoint))
        assertEquals(result.checkpoint?.etag, server.requests.single { it.url.pathSegments.last() == "word-audio.zip" }.header("If-None-Match"))
        assertTrue(server.writes().isEmpty())
    }

    @Test
    fun audioManifestDownloadsAndUploadsOnlyMissingClips() {
        val local = OfflineAudioPack(folder.newFolder())
        val localOnly = audioKey("local")
        val remoteOnly = audioKey("remote")
        local.importPack(folder.newFile().apply { writeBytes(zip(localOnly to "local")) })
        val existing = zip(remoteOnly to "remote")
        val initial = AudioPackEntry("pack-existing.zip", existing.size.toLong(), listOf(remoteOnly))
        val server = TestDav().apply {
            resource("audio-manifest.json.gz", SyncCodec.gzip(AudioManifestCodec.encode(AudioManifest(packs = listOf(initial)))))
            resource(initial.file, existing)
        }
        val sync = WebDavAudioSync(server.client(), local, folder.root)

        val result = sync.sync(null)
        assertEquals(1, result.downloaded)
        assertEquals(1, result.uploaded)
        assertTrue(result.transferredBytes > 0L)
        assertArrayEquals("remote".toByteArray(), local.readClip(remoteOnly))
        val packs = AudioManifestCodec.decode(SyncCodec.gunzip(server.bytes("audio-manifest.json.gz"))).packs
        assertEquals(initial, packs.first())
        assertEquals(listOf(localOnly), packs.last().entries)
        val uploaded = folder.newFile().apply { writeBytes(server.bytes(packs.last().file)) }
        ZipFile(uploaded).use { archive ->
            assertEquals(setOf(localOnly, "cards-audio-v1"), archive.entries().asSequence().map { it.name }.toSet())
        }
        server.requests.clear()
        assertEquals(AudioSyncResult(0, 0), sync.sync(null))
        assertEquals(listOf("audio-manifest.json.gz"), server.requests.map { it.url.pathSegments.last() })
    }

    @Test fun deltaAudioSyncToleratesPhantomManifestEntryAndCachesPack() {
        val local = OfflineAudioPack(folder.newFolder())
        val validKey = audioKey("valid")
        val phantomKey = audioKey("phantom")
        val existing = zip(validKey to "audio")
        val manifestEntry = AudioPackEntry("pack-phantom.zip", existing.size.toLong(), listOf(validKey, phantomKey))
        val server = TestDav().apply {
            resource("audio-manifest.json.gz", SyncCodec.gzip(AudioManifestCodec.encode(AudioManifest(packs = listOf(manifestEntry)))))
            resource(manifestEntry.file, existing)
        }
        val sync = WebDavAudioSync(server.client(), local, folder.root)
        val syncedPacks = mutableSetOf<String>()

        val result = sync.sync(null, syncedPacks) { syncedPacks += it }
        assertEquals(1, result.downloaded)
        assertEquals(0, result.uploaded)
        assertTrue(result.transferredBytes > 0L)
        assertArrayEquals("audio".toByteArray(), local.readClip(validKey))
        assertEquals(setOf("pack-phantom.zip"), syncedPacks)

        server.requests.clear()
        assertEquals(AudioSyncResult(0, 0), sync.sync(null, syncedPacks))
        assertEquals(listOf("audio-manifest.json.gz"), server.requests.map { it.url.pathSegments.last() })
    }

    private fun audioKey(word: String) = Card("", "", word, "释义").offlineAudioEntry()

    private fun zip(vararg clips: Pair<String, String>): ByteArray {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip ->
            for ((name, content) in listOf("cards-audio-v1" to "1") + clips) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(content.toByteArray())
                zip.closeEntry()
            }
        }
        return bytes.toByteArray()
    }

    private val s3 = WebDavConfig("https://example.org", "key", "secret", "墨 记/+%", SyncProvider.S3, "demo")

    @Test fun s3RejectsUnsafeEndpoints() {
        assertThrows(IllegalArgumentException::class.java) { s3.copy(serverUrl = "http://example.org").validated() }
        assertThrows(IllegalArgumentException::class.java) { s3.copy(remoteFolder = "../data").validated() }
    }

    @Test fun s3UsesEncodedKeysAndConditionalWritesWithoutMkcol() {
        val server = TestDav()
        val client = server.client(s3)
        client.ensureFolder()
        val version = client.put("progress.json.gz", gzipBody("one"), null)
        assertEquals("/demo/%E5%A2%A8%20%E8%AE%B0/%2B%25/progress.json.gz", server.requests.single().url.encodedPath)
        assertEquals("one", client.get("progress.json.gz") { it.readGzipText() }!!.value)
        client.put("progress.json.gz", gzipBody("two"), version)
        assertThrows(WebDavConflict::class.java) { client.put("progress.json.gz", gzipBody("stale"), version) }
        assertTrue(server.requests.all { it.header("Authorization")!!.startsWith("AWS4-HMAC-SHA256 ") })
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

        fun client(config: WebDavConfig? = null): WebDavClient {
            val http = OkHttpClient.Builder().addInterceptor { chain ->
                val request = chain.request()
                requests += request
                respond(request)
            }.build()
            return WebDavClient(config ?: WebDavConfig("https://dav.example.test/dav/", "account", "secret", "备份/墨记"), http)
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
