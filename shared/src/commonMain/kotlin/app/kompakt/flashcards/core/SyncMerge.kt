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
    val catalog = mergeCatalog(local.toCatalogSnapshot(), remote.toCatalogSnapshot())

    val localCardsById = local.cards.associateBy { it.id }
    val remoteCardsById = remote.cards.associateBy { it.id }
    val deletedDeckIds = catalog.deletedDeckIds
    val deletedCardIds = catalog.deletedCardIds

    var addedFromRemote = 0
    var updatedFromRemote = 0
    var localOnlyOrNewer = 0

    val mergedCards = mutableListOf<Card>()
    for (localCard in local.cards) {
        if (localCard.id in deletedCardIds) continue
        val remoteCard = remoteCardsById[localCard.id]
        if (remoteCard == null) {
            if (localCard.deckId in deletedDeckIds) continue
            mergedCards += localCard
            localOnlyOrNewer++
        } else {
            val winner = mergeCard(localCard, remoteCard)
            if (winner.deckId in deletedDeckIds) continue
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

    val progress = mergeProgress(local.toProgressSnapshot(), remote.toProgressSnapshot())

    val merged = LibraryData(
        folders = catalog.folders,
        decks = catalog.decks,
        cards = mergedCards,
        newStudyDay = progress.newStudyDay,
        newCardsStudied = progress.newCardsStudied,
        newCardsStudiedByDeck = progress.newCardsStudiedByDeck,
        deletedDeckIds = deletedDeckIds,
        deletedCardIds = deletedCardIds,
        deletedFolderIds = catalog.deletedFolderIds,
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
    val progress = mergeProgressEntry(local.toProgressEntry(), remote.toProgressEntry())
    val review = progress.review
    val reviewed = if (review == rr && review != lr) remote else local
    val content = when {
        remote.contentChangedAt > local.contentChangedAt -> remote
        local.contentChangedAt > remote.contentChangedAt -> local
        else -> reviewed
    }
    val location = when {
        remote.movedAt > local.movedAt -> remote
        local.movedAt > remote.movedAt -> local
        else -> content
    }
    return content.copy(
        deckId = location.deckId, movedAt = location.movedAt, review = review, starred = progress.starred,
        spellReview = progress.spellReview, starChangedAt = progress.starChangedAt,
        reviewOverrideAt = progress.reviewOverrideAt, spellOverrideAt = progress.spellOverrideAt,
        newStudyUndo = progress.newStudyUndo,
        mastered = progress.mastered, masteredChangedAt = progress.masteredChangedAt,
    )
}
