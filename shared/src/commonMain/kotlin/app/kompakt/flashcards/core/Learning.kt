package app.kompakt.flashcards.core

/** Keep the original recognition selection and new-word allowance, interleaving due spelling only within due reviews. */
fun LibraryData.studyTasks(deckIds: Set<String>, now: Long, newLimit: Int, shuffle: Boolean = false,
    random: kotlin.random.Random = kotlin.random.Random.Default,
    filters: Set<PracticeFilter> = emptySet()): List<StudyTask> =
    interleaveSpelling(studyQueue(deckIds, now, newLimit, shuffle, random, filters = filters), deckIds, now, shuffle, random)

fun LibraryData.interleaveSpelling(
    recognition: List<Card>,
    deckIds: Set<String>,
    now: Long,
    shuffle: Boolean = false,
    random: kotlin.random.Random = kotlin.random.Random.Default,
): List<StudyTask> {
    val enabled = decks.filter { it.id in deckIds && it.spellEnabled }.mapTo(hashSetOf()) { it.id }
    val spells = cards.filter { it.deckId in enabled && it.spellReview?.due?.let { due -> due <= now } == true && it.spellPrompt() != null }
        .orderByDueBuckets(now, shuffle, random) { it.spellReview!! }
    var dueTasks = recognition.filter { !it.review.isNew }.map { StudyTask(it.id) }
    val newTasks = recognition.filter { it.review.isNew }.map { StudyTask(it.id) }
    spells.forEachIndexed { i, c ->
        val sibling = StudyTask(c.id)
        val hadSibling = sibling in dueTasks
        dueTasks = dueTasks.filterNot { it == sibling }
        val at = (i * 3).coerceAtMost(dueTasks.size)
        dueTasks = dueTasks.take(at) + StudyTask(c.id, StudyKind.SPELLING) + dueTasks.drop(at)
        if (hadSibling) {
            val recognitionAt = (at + 5).coerceAtMost(dueTasks.size)
            dueTasks = dueTasks.take(recognitionAt) + sibling + dueTasks.drop(recognitionAt)
        }
    }
    return dueTasks + newTasks
}
/** Each outcome is committed at most once by LearningSession, independently for each skill. */
fun LibraryData.applyStudyResult(task: StudyTask, rating: Rating?, outcome: Rating, now: Long): LibraryData {
    val card = cards.firstOrNull { it.id == task.cardId } ?: return this
    if (task.kind == StudyKind.SPELLING) {
        if (rating == null || card.spellReview == null) return this
        val review = Fsrs().next(card.spellReview, rating, now)
        return copy(cards = cards.map { if (it.id == card.id) it.copy(spellReview = review) else it })
    }
    var next = if (rating == null) this else setReview(card.id, Fsrs().next(card.review, rating, now), studyDay(now))
    if (outcome != Rating.AGAIN && card.spellReview == null && decks.any { it.id == card.deckId && it.spellEnabled } && card.spellPrompt() != null) {
        val spelling = ReviewState.NEW.copy(due = if (outcome == Rating.EASY) now + DAY_MS else now)
        next = next.copy(cards = next.cards.map { if (it.id == card.id) it.copy(spellReview = spelling) else it })
    }
    return next
}
fun insertUnlockedTask(queue: List<StudyTask>, before: Card, after: Card?, now: Long): List<StudyTask> {
    if (before.spellReview != null || after?.spellReview == null || after.spellReview.due > now) return queue
    return delayTask(queue, StudyTask(before.id, StudyKind.SPELLING))
}

/** Restore only the fields written by this rating, keeping unrelated edits made since it. */
fun LibraryData.undoRecognitionRating(before: Card, applied: Card, day: Long, now: Long): LibraryData {
    val current = cards.firstOrNull { it.id == applied.id } ?: return this
    val reviewChanged = before.review != applied.review
    val spellChanged = before.spellReview != applied.spellReview
    if (current.deckId != applied.deckId ||
        current.review != applied.review || current.reviewOverrideAt != applied.reviewOverrideAt ||
        (spellChanged && (current.spellReview != applied.spellReview || current.spellOverrideAt != applied.spellOverrideAt))
    ) return this

    val reviewUndoAt = maxOf(now, maxOf(current.review.lastReview, current.reviewOverrideAt) + 1)
    val spellUndoAt = maxOf(now, maxOf(current.spellReview?.lastReview ?: 0, current.spellOverrideAt) + 1)
    val undoNew = reviewChanged && before.review.isNew && !applied.review.isNew
    val next = if (reviewChanged) setReview(current.id, before.review, day) else this
    return next.upsertCard(current.copy(
        review = before.review,
        spellReview = if (spellChanged) before.spellReview else current.spellReview,
        reviewOverrideAt = if (reviewChanged) reviewUndoAt else current.reviewOverrideAt,
        spellOverrideAt = if (spellChanged) spellUndoAt else current.spellOverrideAt,
        newStudyUndo = if (undoNew) NewStudyUndo(day, applied.deckId, reviewUndoAt) else current.newStudyUndo,
    ))
}
