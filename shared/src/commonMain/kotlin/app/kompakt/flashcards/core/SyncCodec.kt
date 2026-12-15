package app.kompakt.flashcards.core

data class CatalogCard(
    val id: String,
    val deckId: String,
    val front: String,
    val back: String,
    val contentChangedAt: Long = 0L,
    val movedAt: Long = 0L,
)

data class CatalogSnapshot(
    val folders: List<Folder> = emptyList(),
    val decks: List<Deck> = emptyList(),
    val cards: List<CatalogCard> = emptyList(),
    val deletedDeckIds: Set<String> = emptySet(),
    val deletedCardIds: Set<String> = emptySet(),
    val deletedFolderIds: Set<String> = emptySet(),
)

data class ProgressEntry(
    val id: String,
    val review: ReviewState = ReviewState.NEW,
    val starred: Boolean = false,
    val spellReview: ReviewState? = null,
    val starChangedAt: Long = 0L,
    val reviewOverrideAt: Long = 0L,
    val spellOverrideAt: Long = 0L,
    val newStudyUndo: NewStudyUndo? = null,
    val mastered: Boolean = false,
    val masteredChangedAt: Long = 0L,
)

data class ProgressSnapshot(
    val newStudyDay: Long = Long.MIN_VALUE,
    val newCardsStudied: Int = 0,
    val newCardsStudiedByDeck: Map<String, Int> = emptyMap(),
    val entries: List<ProgressEntry> = emptyList(),
)

fun LibraryData.toCatalogSnapshot(): CatalogSnapshot = CatalogSnapshot(
    folders = folders,
    decks = decks,
    cards = cards.map { CatalogCard(it.id, it.deckId, it.front, it.back, it.contentChangedAt, it.movedAt) },
    deletedDeckIds = deletedDeckIds,
    deletedCardIds = deletedCardIds,
    deletedFolderIds = deletedFolderIds,
)

internal fun Card.toProgressEntry() = ProgressEntry(
    id, review, starred, spellReview, starChangedAt, reviewOverrideAt, spellOverrideAt, newStudyUndo,
    mastered, masteredChangedAt,
)

fun LibraryData.toProgressSnapshot(): ProgressSnapshot = ProgressSnapshot(
    newStudyDay = newStudyDay,
    newCardsStudied = newCardsStudied,
    newCardsStudiedByDeck = newCardsStudiedByDeck,
    entries = cards
        .filter {
            !it.review.isNew || it.starred || it.mastered || it.spellReview != null || it.starChangedAt != 0L ||
                it.masteredChangedAt != 0L || it.reviewOverrideAt != 0L || it.spellOverrideAt != 0L
        }
        .map(Card::toProgressEntry),
)

fun mergeCatalog(local: CatalogSnapshot, remote: CatalogSnapshot): CatalogSnapshot {
    val deletedDeckIds = local.deletedDeckIds + remote.deletedDeckIds
    val deletedCardIds = local.deletedCardIds + remote.deletedCardIds
    val deletedFolderIds = local.deletedFolderIds + remote.deletedFolderIds
    val localFolderIds = local.folders.mapTo(HashSet()) { it.id }
    val remoteFolders = remote.folders.associateBy { it.id }
    val mergedFolders = local.folders.map { folder ->
        val newer = remoteFolders[folder.id]?.takeIf { it.nameChangedAt > folder.nameChangedAt }
        if (newer != null) folder.copy(name = newer.name, nameChangedAt = newer.nameChangedAt) else folder
    } + remote.folders.filter { it.id !in localFolderIds }

    val localDeckIds = local.decks.mapTo(HashSet()) { it.id }
    val remoteDecks = remote.decks.associateBy { it.id }
    val mergedDecks = local.decks.map { d -> remoteDecks[d.id]?.let { mergeDeckSettings(d, it) } ?: d } + remote.decks.filter { it.id !in localDeckIds }

    val localCardIds = local.cards.mapTo(HashSet()) { it.id }
    val remoteCards = remote.cards.associateBy { it.id }
    val mergedCards = local.cards.map { card ->
        val other = remoteCards[card.id]
        if (other == null) card else {
            val content = if (other.contentChangedAt > card.contentChangedAt) other else card
            val location = if (other.movedAt > card.movedAt) other else card
            content.copy(deckId = location.deckId, movedAt = location.movedAt)
        }
    } + remote.cards.filter { it.id !in localCardIds }

    return CatalogSnapshot(
        folders = mergedFolders.filter { it.id !in deletedFolderIds }.map {
            if (it.parentId in deletedFolderIds) it.copy(parentId = null) else it
        },
        decks = mergedDecks.filter { it.id !in deletedDeckIds }.map {
            if (it.folderId in deletedFolderIds) it.copy(folderId = null) else it
        },
        cards = mergedCards.filter { it.id !in deletedCardIds && it.deckId !in deletedDeckIds },
        deletedDeckIds = deletedDeckIds,
        deletedCardIds = deletedCardIds,
        deletedFolderIds = deletedFolderIds,
    )
}

fun mergeProgress(local: ProgressSnapshot, remote: ProgressSnapshot): ProgressSnapshot {
    val localById = local.entries.associateBy { it.id }
    val remoteById = remote.entries.associateBy { it.id }

    val mergedEntries = mutableListOf<ProgressEntry>()
    for (le in local.entries) {
        val re = remoteById[le.id]
        mergedEntries += if (re == null) le else mergeProgressEntry(le, re)
    }
    for (re in remote.entries) {
        if (re.id !in localById) mergedEntries += re
    }

    val (day, byDeck, total) = when {
        local.newStudyDay > remote.newStudyDay ->
            Triple(local.newStudyDay, local.newCardsStudiedByDeck, local.newCardsStudied)
        remote.newStudyDay > local.newStudyDay ->
            Triple(remote.newStudyDay, remote.newCardsStudiedByDeck, remote.newCardsStudied)
        else -> {
            val corrections = mergedEntries.mapNotNull { entry ->
                entry.newStudyUndo?.takeIf { it.day == local.newStudyDay }?.let { entry.id to it }
            }
            val (correctedLocal, localTotal) = correctedDailyCounts(local, localById, corrections)
            val (correctedRemote, remoteTotal) = correctedDailyCounts(remote, remoteById, corrections)
            val map = LinkedHashMap(correctedLocal)
            for ((deckId, count) in correctedRemote) {
                map[deckId] = maxOf(map[deckId] ?: 0, count)
            }
            val sum = maxOf(localTotal, remoteTotal, map.values.sum())
            Triple(local.newStudyDay, map, sum)
        }
    }

    return ProgressSnapshot(
        newStudyDay = day,
        newCardsStudied = total,
        newCardsStudiedByDeck = byDeck,
        entries = mergedEntries,
    )
}

private fun correctedDailyCounts(
    snapshot: ProgressSnapshot,
    entriesById: Map<String, ProgressEntry>,
    corrections: List<Pair<String, NewStudyUndo>>,
): Pair<Map<String, Int>, Int> {
    val withdrawnDecks = corrections.mapNotNull { (id, correction) ->
        val entry = entriesById[id]
        if (entry != null && (entry.newStudyUndo?.at ?: 0) < correction.at && !entry.review.isNew &&
            entry.review.firstStudyDay == correction.day && entry.review.lastReview < correction.at
        ) correction.deckId else null
    }
    if (withdrawnDecks.isEmpty()) return snapshot.newCardsStudiedByDeck to snapshot.newCardsStudied
    val counts = snapshot.newCardsStudiedByDeck.toMutableMap()
    for (deckId in withdrawnDecks) counts[deckId] = ((counts[deckId] ?: 0) - 1).coerceAtLeast(0)
    return counts to (snapshot.newCardsStudied - withdrawnDecks.size).coerceAtLeast(0)
}

internal fun mergeReviewState(
    local: ReviewState?,
    remote: ReviewState?,
    localOverrideAt: Long = 0L,
    remoteOverrideAt: Long = 0L,
): ReviewState? {
    if (localOverrideAt != remoteOverrideAt) {
        if (localOverrideAt > maxOf(remoteOverrideAt, remote?.lastReview ?: 0)) return local
        if (remoteOverrideAt > maxOf(localOverrideAt, local?.lastReview ?: 0)) return remote
    }
    if (local == null) return remote
    if (remote == null) return local
    return when {
        local.isNew && !remote.isNew -> remote
        !local.isNew && remote.isNew -> local
        remote.lastReview != local.lastReview -> if (remote.lastReview > local.lastReview) remote else local
        remote.reps != local.reps -> if (remote.reps > local.reps) remote else local
        remote.lapses != local.lapses -> if (remote.lapses > local.lapses) remote else local
        else -> local
    }
}
internal fun mergeDeckSettings(local: Deck, remote: Deck): Deck {
    val enabled = when {
        remote.spellChangedAt > local.spellChangedAt -> remote.spellEnabled
        remote.spellChangedAt < local.spellChangedAt -> local.spellEnabled
        else -> local.spellEnabled || remote.spellEnabled
    }
    val name = if (remote.nameChangedAt > local.nameChangedAt) remote.name else local.name
    val location = if (remote.movedAt > local.movedAt) remote else local
    return local.copy(name = name, nameChangedAt = maxOf(local.nameChangedAt, remote.nameChangedAt),
        spellEnabled = enabled, spellChangedAt = maxOf(local.spellChangedAt, remote.spellChangedAt),
        folderId = location.folderId, position = location.position, movedAt = location.movedAt)
}
internal fun mergeProgressEntry(local: ProgressEntry, remote: ProgressEntry): ProgressEntry {
    val review = mergeReviewState(local.review, remote.review, local.reviewOverrideAt, remote.reviewOverrideAt)!!
    val star = when {
        local.starChangedAt > remote.starChangedAt -> local.starred
        remote.starChangedAt > local.starChangedAt -> remote.starred
        local.review.lastReview == remote.review.lastReview -> local.starred || remote.starred
        review == remote.review -> remote.starred
        else -> local.starred
    }
    val mastered = when {
        local.masteredChangedAt > remote.masteredChangedAt -> local.mastered
        remote.masteredChangedAt > local.masteredChangedAt -> remote.mastered
        else -> local.mastered || remote.mastered
    }
    return local.copy(
        review = review,
        starred = star,
        spellReview = mergeReviewState(local.spellReview, remote.spellReview, local.spellOverrideAt, remote.spellOverrideAt),
        starChangedAt = maxOf(local.starChangedAt, remote.starChangedAt),
        reviewOverrideAt = maxOf(local.reviewOverrideAt, remote.reviewOverrideAt),
        spellOverrideAt = maxOf(local.spellOverrideAt, remote.spellOverrideAt),
        newStudyUndo = if ((remote.newStudyUndo?.at ?: 0) > (local.newStudyUndo?.at ?: 0)) remote.newStudyUndo else local.newStudyUndo,
        mastered = mastered,
        masteredChangedAt = maxOf(local.masteredChangedAt, remote.masteredChangedAt),
    )
}

fun assembleLibrary(catalog: CatalogSnapshot, progress: ProgressSnapshot): LibraryData {
    val progressById = progress.entries.associateBy { it.id }
    val cards = catalog.cards.map { c ->
        val p = progressById[c.id]
        Card(
            id = c.id,
            deckId = c.deckId,
            front = c.front,
            back = c.back,
            review = p?.review ?: ReviewState.NEW,
            starred = p?.starred ?: false,
            spellReview = p?.spellReview,
            contentChangedAt = c.contentChangedAt,
            movedAt = c.movedAt,
            starChangedAt = p?.starChangedAt ?: 0L,
            reviewOverrideAt = p?.reviewOverrideAt ?: 0L,
            spellOverrideAt = p?.spellOverrideAt ?: 0L,
            newStudyUndo = p?.newStudyUndo,
            mastered = p?.mastered ?: false,
            masteredChangedAt = p?.masteredChangedAt ?: 0L,
        )
    }
    return LibraryData(
        folders = catalog.folders,
        decks = catalog.decks,
        cards = cards,
        newStudyDay = progress.newStudyDay,
        newCardsStudied = progress.newCardsStudied,
        newCardsStudiedByDeck = progress.newCardsStudiedByDeck,
        deletedDeckIds = catalog.deletedDeckIds,
        deletedCardIds = catalog.deletedCardIds,
        deletedFolderIds = catalog.deletedFolderIds,
    )
}

object SyncCodec {
    private const val VERSION = 1

    fun encodeCatalog(catalog: CatalogSnapshot): String = Json.stringify(
        mapOf(
            "version" to VERSION,
            "folders" to catalog.folders.map { it.jsonFields() },
            "decks" to catalog.decks.map { it.jsonFields() },
            "cards" to catalog.cards.map {
                mapOf("id" to it.id, "deck" to it.deckId, "front" to it.front, "back" to it.back) +
                    timestampFields("contentAt" to it.contentChangedAt, "moveAt" to it.movedAt)
            },
        ) + deletionFields(catalog.deletedDeckIds, catalog.deletedCardIds, catalog.deletedFolderIds),
    )

    @Suppress("UNCHECKED_CAST")
    fun decodeCatalog(text: String): CatalogSnapshot {
        val root = Json.parse(text) as Map<String, Any?>
        fun list(key: String) = (root[key] as? List<Map<String, Any?>>).orEmpty()
        fun Map<String, Any?>.str(k: String) = this[k] as? String
        fun Map<String, Any?>.long(k: String) = (this[k] as? Number)?.toLong() ?: 0L
        return CatalogSnapshot(
            folders = list("folders").map {
                Folder(it.str("id")!!, it.str("parent"), it.str("name").orEmpty(), it.long("pos").toInt(), it.long("nameAt"))
            },
            decks = list("decks").map {
                Deck(it.str("id")!!, it.str("folder"), it.str("name").orEmpty(), it.long("pos").toInt(),
                    spellEnabled = it["spell"] == true, spellChangedAt = it.long("spellAt"), nameChangedAt = it.long("nameAt"),
                    movedAt = it.long("moveAt"))
            },
            cards = list("cards").map {
                CatalogCard(it.str("id")!!, it.str("deck")!!, it.str("front").orEmpty(), it.str("back").orEmpty(),
                    it.long("contentAt"), it.long("moveAt"))
            },
            deletedDeckIds = decodeDeletedIds(root["deletedDeckIds"]),
            deletedCardIds = decodeDeletedIds(root["deletedCardIds"]),
            deletedFolderIds = decodeDeletedIds(root["deletedFolderIds"]),
        )
    }

    fun encodeProgress(progress: ProgressSnapshot): String = Json.stringify(
        mapOf(
            "version" to VERSION,
            "newStudyDay" to progress.newStudyDay,
            "newCardsStudied" to progress.newCardsStudied,
            "newCardsStudiedByDeck" to progress.newCardsStudiedByDeck,
            "entries" to progress.entries.map {
                val r = it.review
                mapOf<String, Any?>(
                    "id" to it.id,
                    "due" to r.due, "s" to r.stability, "d" to r.difficulty,
                    "reps" to r.reps, "lapses" to r.lapses, "last" to r.lastReview,
                    "relearn" to r.relearning, "firstDay" to r.firstStudyDay,
                    "star" to it.starred,
                ) + (if (it.mastered) mapOf("mastered" to true) else emptyMap()) +
                    (it.spellReview?.let { r -> mapOf("spellReview" to r.jsonFields()) } ?: emptyMap()) +
                    timestampFields("starAt" to it.starChangedAt, "masteredAt" to it.masteredChangedAt,
                        "reviewOverrideAt" to it.reviewOverrideAt,
                        "spellOverrideAt" to it.spellOverrideAt) + (it.newStudyUndo?.jsonFields() ?: emptyMap())
            },
        ),
    )

    @Suppress("UNCHECKED_CAST")
    fun decodeProgress(text: String): ProgressSnapshot {
        val root = Json.parse(text) as Map<String, Any?>
        fun list(key: String) = (root[key] as? List<Map<String, Any?>>).orEmpty()
        fun Map<String, Any?>.str(k: String) = this[k] as? String
        fun Map<String, Any?>.long(k: String) = (this[k] as? Number)?.toLong() ?: 0L
        fun Map<String, Any?>.dbl(k: String) = (this[k] as? Number)?.toDouble() ?: 0.0
        val byDeck = (root["newCardsStudiedByDeck"] as? Map<String, Any?>).orEmpty()
            .mapNotNull { (k, v) -> (v as? Number)?.toInt()?.coerceAtLeast(0)?.let { k to it } }
            .toMap()
        return ProgressSnapshot(
            newStudyDay = (root["newStudyDay"] as? Number)?.toLong() ?: Long.MIN_VALUE,
            newCardsStudied = (root["newCardsStudied"] as? Number)?.toInt()?.coerceAtLeast(0) ?: 0,
            newCardsStudiedByDeck = byDeck,
            entries = list("entries").map {
                ProgressEntry(
                    id = it.str("id")!!,
                    review = ReviewState(
                        due = it.long("due"), stability = it.dbl("s"), difficulty = it.dbl("d"),
                        reps = it.long("reps").toInt(), lapses = it.long("lapses").toInt(),
                        lastReview = it.long("last"), relearning = it["relearn"] == true,
                        firstStudyDay = it.long("firstDay"),
                    ),
                    starred = it["star"] == true,
                    spellReview = decodeReviewFields(it["spellReview"]),
                    starChangedAt = it.long("starAt"),
                    reviewOverrideAt = it.long("reviewOverrideAt"),
                    spellOverrideAt = it.long("spellOverrideAt"),
                    newStudyUndo = decodeNewStudyUndo(it["newStudyUndo"]),
                    mastered = it["mastered"] == true,
                    masteredChangedAt = it.long("masteredAt"),
                )
            },
        )
    }

    fun catalogHash(catalog: CatalogSnapshot): String =
        platformSha256Hex(encodeCatalog(catalog).encodeToByteArray())

    fun gzip(text: String): ByteArray =
        platformGzip(text.encodeToByteArray())

    fun gunzip(bytes: ByteArray): String =
        platformGunzip(bytes).decodeToString()
}

data class AudioPackEntry(
    val file: String,
    val size: Long,
    val entries: List<String>,
)

data class AudioManifest(
    val version: Int = 1,
    val packs: List<AudioPackEntry> = emptyList(),
)

object AudioManifestCodec {
    private const val VERSION = 1

    fun encode(manifest: AudioManifest): String = Json.stringify(
        mapOf(
            "version" to VERSION,
            "packs" to manifest.packs.map { p ->
                mapOf("file" to p.file, "size" to p.size, "entries" to p.entries)
            },
        ),
    )

    @Suppress("UNCHECKED_CAST")
    fun decode(text: String): AudioManifest {
        val root = Json.parse(text) as Map<String, Any?>
        val packs = (root["packs"] as? List<Map<String, Any?>>).orEmpty().mapNotNull { p ->
            val file = p["file"] as? String ?: return@mapNotNull null
            val size = (p["size"] as? Number)?.toLong() ?: 0L
            val entries = (p["entries"] as? List<Any?>).orEmpty().mapNotNull { it as? String }
            AudioPackEntry(file = file, size = size, entries = entries)
        }
        return AudioManifest(version = VERSION, packs = packs)
    }
}
