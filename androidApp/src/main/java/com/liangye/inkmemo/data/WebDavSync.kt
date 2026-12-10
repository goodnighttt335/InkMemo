package com.liangye.inkmemo.data

import app.kompakt.flashcards.core.CatalogSnapshot
import app.kompakt.flashcards.core.LibraryCodec
import app.kompakt.flashcards.core.LibraryData
import app.kompakt.flashcards.core.ProgressSnapshot
import app.kompakt.flashcards.core.SyncCodec
import app.kompakt.flashcards.core.assembleLibrary
import app.kompakt.flashcards.core.mergeCatalog
import app.kompakt.flashcards.core.mergeLibraries
import app.kompakt.flashcards.core.mergeProgress
import app.kompakt.flashcards.core.toCatalogSnapshot
import app.kompakt.flashcards.core.toProgressSnapshot
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.InputStream
import java.util.zip.GZIPInputStream

internal data class CatalogCheckpoint(val hash: String, val lastEtag: String)

internal data class LibrarySyncResult(
    val checkpoint: CatalogCheckpoint?,
    val addedCards: Int,
    val updatedCards: Int,
    val totalCards: Int,
    val transferredBytes: Long = 0L,
)

internal class WebDavSync(private val client: WebDavClient) {
    fun syncLibrary(store: LibraryStore, checkpoint: CatalogCheckpoint?): LibrarySyncResult {
        val local = store.data.value
        val localCatalog = local.toCatalogSnapshot()
        val cachedCatalog = checkpoint?.takeIf { SyncCodec.catalogHash(localCatalog) == it.hash }
            ?.let { it.lastEtag to localCatalog }

        var transferredBytes = 0L
        val catalog = client.get(CATALOG, cachedCatalog) {
            val raw = it.readBytes()
            transferredBytes += raw.size
            SyncCodec.decodeCatalog(raw.inputStream().readGzipText())
        }
        val progress = client.get(PROGRESS) {
            val raw = it.readBytes()
            transferredBytes += raw.size
            SyncCodec.decodeProgress(raw.inputStream().readGzipText())
        }
        val legacy = if (catalog == null) {
            client.get("library.json") {
                val raw = it.readBytes()
                transferredBytes += raw.size
                LibraryCodec.decode(raw.inputStream().readImportText(), requireLibrary = true)
            }?.value
        } else null

        fun mergeCatalogFor(data: LibraryData) =
            catalog?.let { mergeCatalog(data.toCatalogSnapshot(), it.value) } ?: data.toCatalogSnapshot()

        fun mergeProgressFor(data: LibraryData) =
            progress?.let { mergeProgress(data.toProgressSnapshot(), it.value) } ?: data.toProgressSnapshot()

        fun withLegacy(data: LibraryData) = legacy?.let { mergeLibraries(data, it).merged } ?: data

        val startingData = withLegacy(local)
        val finalCatalog = mergeCatalogFor(startingData)
        val finalProgress = mergeProgressFor(startingData)
        if (catalog == null) client.ensureFolder()
        if (progress == null || !sameProgress(progress.value, finalProgress)) {
            val body = gzipBody(SyncCodec.encodeProgress(finalProgress))
            transferredBytes += body.contentLength().coerceAtLeast(0L)
            client.put(PROGRESS, body, progress?.version)
        }
        // Publish the catalog last so a partial legacy migration can read library.json again.
        val etag = if (catalog == null || !sameCatalog(catalog.value, finalCatalog)) {
            val body = gzipBody(SyncCodec.encodeCatalog(finalCatalog))
            transferredBytes += body.contentLength().coerceAtLeast(0L)
            client.put(CATALOG, body, catalog?.version).etag
        } else catalog.version.etag
        val nextCheckpoint = etag?.let { CatalogCheckpoint(SyncCodec.catalogHash(finalCatalog), it) }

        return store.updateAndSave { current ->
            val base = withLegacy(current)
            val merged = assembleLibrary(mergeCatalogFor(base), mergeProgressFor(base))
            val previous = current.cards.associateBy { it.id }
            val added = merged.cards.count { it.id !in previous }
            val updated = merged.cards.count { card -> previous[card.id]?.let { it != card } == true }
            merged to LibrarySyncResult(
                checkpoint = nextCheckpoint,
                addedCards = added,
                updatedCards = updated,
                totalCards = merged.cards.size,
                transferredBytes = transferredBytes,
            )
        }
    }

    private fun sameCatalog(a: CatalogSnapshot, b: CatalogSnapshot): Boolean =
        a.deletedDeckIds == b.deletedDeckIds && a.deletedCardIds == b.deletedCardIds &&
            a.folders.toSet() == b.folders.toSet() && a.decks.toSet() == b.decks.toSet() && a.cards.toSet() == b.cards.toSet()

    private fun sameProgress(a: ProgressSnapshot, b: ProgressSnapshot): Boolean =
        a.copy(entries = b.entries) == b && a.entries.toSet() == b.entries.toSet()

    private companion object {
        const val CATALOG = "catalog.json.gz"
        const val PROGRESS = "progress.json.gz"
    }
}

internal fun InputStream.readGzipText(): String = GZIPInputStream(this).use { it.readImportText() }

internal fun gzipBody(text: String) = SyncCodec.gzip(text).toRequestBody("application/gzip".toMediaType())
