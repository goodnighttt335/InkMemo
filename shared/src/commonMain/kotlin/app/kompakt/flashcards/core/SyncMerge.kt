package app.kompakt.flashcards.core

/** Summary of a bidirectional library merge between local and remote snapshots. */
data class SyncMergeResult(
    val merged: LibraryData,
    val addedFromRemote: Int,
    val updatedFromRemote: Int,
    val localOnlyOrNewer: Int,
)

/**
 * Merges [local] and [remote] libraries without losing study progress, stars, or newly added cards.
 * - Folders, decks, and cards are unioned by ID.
 * - When a card exists on both sides, a studied state beats an unstudied state, and otherwise the
 *   more recent [ReviewState.lastReview] wins.
 */
fun mergeLibraries(local: LibraryData, remote: LibraryData): SyncMergeResult {
    val localFolderIds = local.folders.mapTo(HashSet()) { it.id }
    val mergedFolders = local.folders + remote.folders.filter { it.id !in localFolderIds }

    val localDeckIds = local.decks.mapTo(HashSet()) { it.id }
    val remoteDecks = remote.decks.associateBy { it.id }
    val mergedDecks = local.decks.map { d -> remoteDecks[d.id]?.let { mergeDeckSettings(d, it) } ?: d } + remote.decks.filter { it.id !in localDeckIds }

    val localCardsById = local.cards.associateBy { it.id }
    val remoteCardsById = remote.cards.associateBy { it.id }
    val deletedDeckIds = local.deletedDeckIds + remote.deletedDeckIds
    val deletedCardIds = local.deletedCardIds + remote.deletedCardIds

    var addedFromRemote = 0
    var updatedFromRemote = 0
    var localOnlyOrNewer = 0

    val mergedCards = mutableListOf<Card>()
    for (localCard in local.cards) {
        if (localCard.id in deletedCardIds || localCard.deckId in deletedDeckIds) continue
        val remoteCard = remoteCardsById[localCard.id]
        if (remoteCard == null) {
            mergedCards += localCard
            localOnlyOrNewer++
        } else {
            val winner = mergeCard(localCard, remoteCard)
            mergedCards += winner
            if (winner != localCard) {
                updatedFromRemote++
            } else if (winner != remoteCard) {
                localOnlyOrNewer++
            }
        }
    }
    for (remoteCard in remote.cards) {
        if (remoteCard.id !in localCardsById && remoteCard.id !in deletedCardIds && remoteCard.deckId !in deletedDeckIds) {
            mergedCards += remoteCard
            addedFromRemote++
        }
    }

    val (studyDay, studiedByDeck, studiedTotal) = mergeDailyCounts(local, remote)

    val merged = LibraryData(
        folders = mergedFolders,
        decks = mergedDecks.filter { it.id !in deletedDeckIds },
        cards = mergedCards,
        newStudyDay = studyDay,
        newCardsStudied = studiedTotal,
        newCardsStudiedByDeck = studiedByDeck,
        deletedDeckIds = deletedDeckIds,
        deletedCardIds = deletedCardIds,
    )
    return SyncMergeResult(
        merged = merged,
        addedFromRemote = addedFromRemote,
        updatedFromRemote = updatedFromRemote,
        localOnlyOrNewer = localOnlyOrNewer,
    )
}

private fun mergeCard(local: Card, remote: Card): Card {
    val lr = local.review
    val rr = remote.review
    val review = mergeReviewState(lr, rr)!!
    val reviewed = if (review == rr && review != lr) remote else local
    val content = when {
        remote.contentChangedAt > local.contentChangedAt -> remote
        local.contentChangedAt > remote.contentChangedAt -> local
        else -> reviewed
    }
    val starred = if (lr.lastReview == rr.lastReview) local.starred || remote.starred else reviewed.starred
    return content.copy(review = review, starred = starred, spellReview = mergeReviewState(local.spellReview, remote.spellReview))
}

private fun mergeDailyCounts(local: LibraryData, remote: LibraryData): Triple<Long, Map<String, Int>, Int> {
    return when {
        local.newStudyDay > remote.newStudyDay ->
            Triple(local.newStudyDay, local.newCardsStudiedByDeck, local.newCardsStudied)
        remote.newStudyDay > local.newStudyDay ->
            Triple(remote.newStudyDay, remote.newCardsStudiedByDeck, remote.newCardsStudied)
        else -> {
            val mergedByDeck = LinkedHashMap(local.newCardsStudiedByDeck)
            for ((deckId, count) in remote.newCardsStudiedByDeck) {
                mergedByDeck[deckId] = maxOf(mergedByDeck[deckId] ?: 0, count)
            }
            val total = maxOf(local.newCardsStudied, remote.newCardsStudied, mergedByDeck.values.sum())
            Triple(local.newStudyDay, mergedByDeck, total)
        }
    }
}
