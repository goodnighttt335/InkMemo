package app.kompakt.flashcards.core

import kotlin.time.Clock

/** A deck file sent from a computer (or read from a folder on the phone). */
data class IncomingFile(val path: String, val content: String)

data class ImportReport(
    val decksAdded: Int = 0,
    val decksUpdated: Int = 0,
    val decksRemoved: Int = 0,
    val cardsAdded: Int = 0,
    val cardsChanged: Int = 0,
    val cardsRemoved: Int = 0,
    val cardsTotal: Int = 0,
    val filesIgnored: List<String> = emptyList(),
    val warnings: List<String> = emptyList(),
) {
    val summary: String
        get() = buildList {
            val decks = decksAdded + decksUpdated
            add("$decks 个牌组，$cardsTotal 张卡片")
            if (cardsAdded > 0) add("新增 $cardsAdded 张")
            if (cardsChanged > 0) add("更新 $cardsChanged 张")
            if (cardsRemoved > 0) add("移除 $cardsRemoved 张")
            if (decksRemoved > 0) add("移除 $decksRemoved 个牌组")
        }.joinToString(" · ")
}

private val nameComparator = Comparator<String> { a, b -> a.compareTo(b, ignoreCase = true) }

fun LibraryData.childFolders(parentId: String?): List<Folder> =
    folders.filter { it.parentId == parentId }.sortedWith(compareBy(nameComparator) { it.name })

fun LibraryData.decksIn(folderId: String?): List<Deck> =
    decks.filter { it.folderId == folderId }.sortedWith(compareBy(nameComparator) { it.name })

fun LibraryData.folder(id: String?): Folder? = id?.let { fid -> folders.firstOrNull { it.id == fid } }

fun LibraryData.deck(id: String): Deck? = decks.firstOrNull { it.id == id }

fun LibraryData.cardsOf(deckId: String): List<Card> = cards.filter { it.deckId == deckId }

/** Folder ids from the top level down to [folderId] (inclusive). */
fun LibraryData.folderChain(folderId: String?): List<Folder> {
    val chain = mutableListOf<Folder>()
    var current = folder(folderId)
    while (current != null && chain.size < 64) {
        chain.add(0, current)
        current = folder(current.parentId)
    }
    return chain
}

fun LibraryData.deckPath(deck: Deck): String =
    (folderChain(deck.folderId).map { it.name } + deck.name).joinToString("/")

fun LibraryData.folderPath(folderId: String?): String = folderChain(folderId).joinToString("/") { it.name }

/** Every folder id inside [folderId], including itself (null = whole library). */
fun LibraryData.descendantFolderIds(folderId: String?): Set<String?> {
    val result = mutableSetOf<String?>(folderId)
    var frontier = listOf(folderId)
    while (frontier.isNotEmpty()) {
        val next = folders.filter { it.parentId in frontier && it.id !in result }.map { it.id }
        result.addAll(next)
        frontier = next
    }
    return result
}

fun LibraryData.decksUnder(folderId: String?): List<Deck> {
    val ids = descendantFolderIds(folderId)
    return decks.filter { it.folderId in ids }
}

val Card.isLearned: Boolean get() = mastered || review.reps > 0

fun List<Card>.learnedCards(): List<Card> =
    filter { it.isLearned }.sortedByDescending { it.review.lastReview }

fun Card.isDue(now: Long) = !mastered && !review.isNew && (review.relearning || review.due <= now)

fun LibraryData.counts(deckIds: Set<String>, now: Long): DeckCounts {
    var total = 0; var due = 0; var new = 0
    for (c in cards) {
        if (c.deckId !in deckIds) continue
        total++
        if (!c.mastered) {
            if (c.review.isNew) new++ else if (c.isDue(now)) due++
        }
    }
    return DeckCounts(total, due, new)
}

/** Counts for every deck in one pass over the cards. */
fun LibraryData.countsByDeck(now: Long): Map<String, DeckCounts> {
    val totals = HashMap<String, IntArray>()
    for (c in cards) {
        val a = totals.getOrPut(c.deckId) { IntArray(3) }
        a[0]++
        if (!c.mastered) {
            if (c.review.isNew) a[2]++ else if (c.isDue(now)) a[1]++
        }
    }
    return decks.associate { d -> d.id to (totals[d.id]?.let { DeckCounts(it[0], it[1], it[2]) } ?: DeckCounts()) }
}

/** Earliest actionable review across both tracks; overdue/relearning means ready now. */
fun LibraryData.nextDue(deckIds: Set<String>, now: Long = Clock.System.now().toEpochMilliseconds()): Long? {
    val spellingDecks = decks.filter { it.id in deckIds && it.spellEnabled }.mapTo(hashSetOf()) { it.id }
    return cards.asSequence().filter { it.deckId in deckIds && !it.mastered }.flatMap { card ->
        sequence {
            if (!card.review.isNew) yield(if (card.review.relearning) now else card.review.due)
            if (card.deckId in spellingDecks && card.spellReview != null && card.spellPrompt() != null) yield(card.spellReview.due)
        }
    }.minOrNull()
}

/**
 * Orders due items into relearning -> overdue (>= 1 day) -> due today.
 * Relearning stays ordered by due time; when [shuffle] is true, only non-relearning buckets shuffle internally.
 */
internal fun <T> List<T>.orderByDueBuckets(
    now: Long,
    shuffle: Boolean,
    random: kotlin.random.Random = kotlin.random.Random.Default,
    reviewOf: (T) -> ReviewState,
): List<T> {
    val relearning = filter { reviewOf(it).relearning }.sortedBy { reviewOf(it).due }
    val overdue = filter { val r = reviewOf(it); !r.relearning && now - r.due >= DAY_MS }.sortedBy { reviewOf(it).due }
    val dueToday = filter { val r = reviewOf(it); !r.relearning && now - r.due < DAY_MS }.sortedBy { reviewOf(it).due }
    return relearning +
        (if (shuffle) overdue.shuffled(random) else overdue) +
        (if (shuffle) dueToday.shuffled(random) else dueToday)
}

/**
 * The cards for a study session: everything due (relearning -> overdue -> due today), then up to
 * [newLimit] cards never seen before (randomly sampled from all new cards when [shuffle] is true).
 */
fun LibraryData.studyQueue(
    deckIds: Set<String>,
    now: Long,
    newLimit: Int,
    shuffle: Boolean = false,
    random: kotlin.random.Random = kotlin.random.Random.Default,
    filters: Set<PracticeFilter> = emptySet(),
): List<Card> {
    val inScope = cards.filter { it.deckId in deckIds && !it.mastered && it.matches(filters, now) }
    val due = inScope.filter { it.isDue(now) }.orderByDueBuckets(now, shuffle, random) { it.review }
    val newCards = inScope.filter { it.review.isNew }
    val pickedNew = (if (shuffle) newCards.shuffled(random) else newCards).take(newLimit.coerceAtLeast(0))
    return due + pickedNew
}

/**
 * Re-inserts a card rated AGAIN or HARD a short distance ahead in the remaining queue
 * instead of pushing it all the way to the very end.
 */
fun requeueCard(remaining: List<String>, cardId: String, rating: Rating): List<String> {
    if (rating != Rating.AGAIN) return remaining
    val offset = 3.coerceAtMost(remaining.size)
    return buildList(remaining.size + 1) {
        addAll(remaining.subList(0, offset))
        add(cardId)
        addAll(remaining.subList(offset, remaining.size))
    }
}

/** The Practice chips. None selected means "All". */
enum class PracticeFilter(val label: String) { DUE("到期"), NEW("新卡"), STARRED("收藏"), MASTERED("已斩") }

/**
 * Cards to practice in [deckIds]: every unmastered card when [filters] is empty ("All"), otherwise
 * cards that match the selected filters.
 */
fun LibraryData.practiceCards(deckIds: Set<String>, filters: Set<PracticeFilter>, now: Long): List<Card> =
    cards.filter { c ->
        c.deckId in deckIds && (if (PracticeFilter.MASTERED in filters) true else !c.mastered) && c.matches(filters, now)
    }

/** Whether a card is picked by the All / Due / New / Starred / Mastered choice (none = All). */
fun Card.matches(filters: Set<PracticeFilter>, now: Long): Boolean =
    filters.isEmpty() ||
        (PracticeFilter.DUE in filters && isDue(now)) ||
        (PracticeFilter.NEW in filters && !mastered && review.isNew) ||
        (PracticeFilter.STARRED in filters && starred) ||
        (PracticeFilter.MASTERED in filters && mastered)

/** Like [counts], but only for the cards the All / Due / New / Starred choice picks. */
fun LibraryData.counts(deckIds: Set<String>, filters: Set<PracticeFilter>, now: Long): DeckCounts {
    var total = 0; var due = 0; var new = 0
    for (c in cards) {
        if (c.deckId !in deckIds || !c.matches(filters, now)) continue
        total++
        if (c.review.isNew) new++ else if (c.isDue(now)) due++
    }
    return DeckCounts(total, due, new)
}

fun LibraryData.isFolderEmpty(folderId: String): Boolean =
    folders.none { it.parentId == folderId } && decks.none { it.folderId == folderId }

fun LibraryData.starredCards(): List<Card> = cards.filter { it.starred }

fun LibraryData.toggleStar(cardId: String, now: Long = 0L): LibraryData =
    copy(cards = cards.map {
        if (it.id == cardId) it.copy(starred = !it.starred, starChangedAt = maxOf(now, it.starChangedAt + 1)) else it
    })

fun LibraryData.setMastered(cardId: String, mastered: Boolean, now: Long = 0L): LibraryData =
    copy(cards = cards.map {
        if (it.id == cardId && it.mastered != mastered) it.copy(mastered = mastered, masteredChangedAt = maxOf(now, it.masteredChangedAt + 1)) else it
    })

fun LibraryData.toggleMastered(cardId: String, now: Long = 0L): LibraryData =
    copy(cards = cards.map {
        if (it.id == cardId) it.copy(mastered = !it.mastered, masteredChangedAt = maxOf(now, it.masteredChangedAt + 1)) else it
    })

/** Moves a card (with its progress and star) to the end of another deck. */
fun LibraryData.moveCard(cardId: String, toDeckId: String, now: Long = 0L): LibraryData {
    val card = cards.firstOrNull { it.id == cardId } ?: return this
    if (card.deckId == toDeckId || decks.none { it.id == toDeckId }) return this
    return copy(cards = cards.filter { it.id != cardId } +
        card.copy(deckId = toDeckId, movedAt = maxOf(now, card.movedAt + 1)))
}

data class SearchResults(val folders: List<Folder>, val decks: List<Deck>, val cards: List<Card>) {
    val isEmpty: Boolean get() = folders.isEmpty() && decks.isEmpty() && cards.isEmpty()
}

/** Which parts of the library a search looks at. */
data class SearchScope(
    val fronts: Boolean = true,
    val backs: Boolean = true,
    val decks: Boolean = true,
    val folders: Boolean = true,
)

/** Case-insensitive search across folder names, deck names, and card fronts/backs. */
fun LibraryData.search(query: String, scope: SearchScope = SearchScope(), cardLimit: Int = 200): SearchResults {
    val q = query.trim()
    if (q.isEmpty()) return SearchResults(emptyList(), emptyList(), emptyList())
    fun hit(s: String) = s.contains(q, ignoreCase = true)
    return SearchResults(
        folders = if (!scope.folders) emptyList() else folders.filter { hit(it.name) }.sortedWith(compareBy(nameComparator) { it.name }),
        decks = if (!scope.decks) emptyList() else decks.filter { hit(it.name) }.sortedWith(compareBy(nameComparator) { it.name }),
        cards = cards.filter { (scope.fronts && hit(it.front)) || (scope.backs && hit(it.back)) }.take(cardLimit),
    )
}

// ---------------------------------------------------------------- editing

fun LibraryData.nameTakenInFolder(parentId: String?, name: String, exceptId: String? = null): Boolean {
    val n = name.trim()
    return folders.any { it.parentId == parentId && it.id != exceptId && it.name.equals(n, ignoreCase = true) } ||
        decks.any { it.folderId == parentId && it.id != exceptId && it.name.equals(n, ignoreCase = true) }
}

/** The next free position in a folder, so new items land at the end when arranged by hand. */
fun LibraryData.nextPosition(parentId: String?): Int =
    (folders.filter { it.parentId == parentId }.map { it.position } +
        decks.filter { it.folderId == parentId }.map { it.position }).maxOrNull()?.plus(1) ?: 0

fun LibraryData.addFolder(parentId: String?, name: String): LibraryData =
    copy(folders = folders + Folder(newId(), parentId, cleanName(name), nextPosition(parentId)))

fun LibraryData.addDeck(folderId: String?, name: String): Pair<LibraryData, Deck> {
    val deck = Deck(newId(), folderId, cleanName(name), nextPosition(folderId))
    return copy(decks = decks + deck) to deck
}

fun LibraryData.renameFolder(id: String, name: String, now: Long = 0L): LibraryData =
    copy(folders = folders.map {
        if (it.id == id && it.name != cleanName(name)) {
            it.copy(name = cleanName(name), nameChangedAt = maxOf(now, it.nameChangedAt + 1))
        } else it
    })

fun LibraryData.renameDeck(id: String, name: String, now: Long = 0L): LibraryData =
    copy(decks = decks.map {
        if (it.id == id && it.name != cleanName(name)) {
            it.copy(name = cleanName(name), nameChangedAt = maxOf(now, it.nameChangedAt + 1))
        } else it
    })

/** Moves a deck into another folder (null = top level), keeping all its cards. */
fun LibraryData.moveDeck(deckId: String, toFolderId: String?, now: Long = 0L): LibraryData {
    if (toFolderId != null && folders.none { it.id == toFolderId }) return this
    val pos = nextPosition(toFolderId)
    return copy(decks = decks.map {
        if (it.id == deckId && it.folderId != toFolderId) {
            it.copy(folderId = toFolderId, position = pos, movedAt = maxOf(now, it.movedAt + 1))
        } else it
    })
}

/** Folders that [folderId] may be moved into: anywhere except itself or inside itself. */
fun LibraryData.canMoveFolderInto(folderId: String, toParentId: String?): Boolean =
    toParentId == null || (toParentId !in descendantFolderIds(folderId) && folders.any { it.id == toParentId })

/** Moves a folder (with everything inside it) under another folder (null = top level). */
fun LibraryData.moveFolder(folderId: String, toParentId: String?): LibraryData {
    if (!canMoveFolderInto(folderId, toParentId)) return this
    val pos = nextPosition(toParentId)
    return copy(folders = folders.map { if (it.id == folderId) it.copy(parentId = toParentId, position = pos) else it })
}

fun LibraryData.deleteFolder(id: String): LibraryData {
    if (folder(id) == null) return this
    val folderIds = descendantFolderIds(id)
    val deckIds = decks.filter { it.folderId in folderIds }.map { it.id }.toSet()
    return copy(
        folders = folders.filter { it.id !in folderIds },
        decks = decks.filter { it.id !in deckIds },
        cards = cards.filter { it.deckId !in deckIds },
        deletedDeckIds = deletedDeckIds + deckIds,
        deletedFolderIds = deletedFolderIds + folderIds.filterNotNull(),
    )
}

fun LibraryData.deleteDeck(id: String): LibraryData =
    if (deck(id) == null) this else copy(
        decks = decks.filter { it.id != id },
        cards = cards.filter { it.deckId != id },
        deletedDeckIds = deletedDeckIds + id,
    )

fun LibraryData.upsertCard(card: Card): LibraryData =
    if (cards.any { it.id == card.id }) copy(cards = cards.map { if (it.id == card.id) card else it })
    else copy(cards = cards + card)

fun LibraryData.editCard(id: String, front: String, back: String, now: Long): LibraryData {
    val current = cards.firstOrNull { it.id == id } ?: return this
    if (front == current.front && back == current.back) return this
    return upsertCard(current.copy(front = front, back = back, contentChangedAt = maxOf(now, current.contentChangedAt + 1)))
}

fun LibraryData.deleteCard(id: String): LibraryData = if (cards.none { it.id == id }) this else
    copy(cards = cards.filter { it.id != id }, deletedCardIds = deletedCardIds + id)

fun studyDay(now: Long, zoneId: String? = null): Long =
    platformLocalEpochDay(now, zoneId)

fun LibraryData.remainingNewCards(limit: Int, day: Long, deckIds: Set<String>? = null): Int =
    if (limit == 0) Int.MAX_VALUE
    else if (deckIds == null) (limit - newCardsStudiedOn(day)).coerceAtLeast(0)
    else remainingNewCards(day, deckIds) { limit }

fun LibraryData.remainingNewCards(day: Long, deckIds: Set<String>, limitForDeck: (String) -> Int): Int {
    if (deckIds.isEmpty()) return 0
    var sum = 0
    for (id in deckIds) {
        val limit = limitForDeck(id)
        if (limit == 0) return Int.MAX_VALUE
        sum += (limit - newCardsStudiedOn(day, setOf(id))).coerceAtLeast(0)
    }
    return sum
}

/** New cards to queue for a study session: today's remaining goal, or another target-sized batch once exceeded. */
fun LibraryData.sessionNewLimit(limit: Int, day: Long, deckIds: Set<String>? = null): Int =
    if (limit == 0) Int.MAX_VALUE
    else if (deckIds == null) remainingNewCards(limit, day).let { if (it > 0) it else limit }
    else sessionNewLimit(day, deckIds) { limit }

fun LibraryData.sessionNewLimit(day: Long, deckIds: Set<String>, limitForDeck: (String) -> Int): Int {
    val remaining = remainingNewCards(day, deckIds, limitForDeck)
    if (remaining == Int.MAX_VALUE || remaining > 0) return remaining
    return deckIds.sumOf { limitForDeck(it) }.coerceAtLeast(0)
}

data class TodayStudied(val learned: List<Card>, val reviewed: List<Card>) {
    val total: Int get() = learned.size + reviewed.size
}

fun LibraryData.todayStudied(day: Long, deckIds: Set<String>? = null): TodayStudied {
    val studiedToday = cards
        .filter { (deckIds == null || it.deckId in deckIds) && !it.review.isNew && studyDay(it.review.lastReview) == day }
        .sortedByDescending { it.review.lastReview }
    val (learned, reviewed) = studiedToday.partition { card ->
        val r = card.review
        r.firstStudyDay == day || (r.firstStudyDay == 0L && r.reps == 1 && r.lapses == 0)
    }
    return TodayStudied(learned = learned, reviewed = reviewed)
}

fun LibraryData.newCardsStudiedOn(day: Long, deckIds: Set<String>? = null): Int {
    if (newStudyDay != day) return 0
    return if (deckIds == null) newCardsStudied else deckIds.sumOf { newCardsStudiedByDeck[it] ?: 0 }
}

fun LibraryData.setReview(cardId: String, review: ReviewState, day: Long? = null): LibraryData {
    val previous = cards.firstOrNull { it.id == cardId } ?: return this
    val updatedCards = cards.map { if (it.id == cardId) it.copy(review = review) else it }
    return when {
        day != null && previous.review.isNew && !review.isNew -> {
            val baseByDeck = if (newStudyDay == day) newCardsStudiedByDeck else emptyMap()
            val updatedByDeck = baseByDeck + (previous.deckId to ((baseByDeck[previous.deckId] ?: 0) + 1))
            copy(
                cards = updatedCards,
                newStudyDay = day,
                newCardsStudied = newCardsStudiedOn(day) + 1,
                newCardsStudiedByDeck = updatedByDeck,
            )
        }
        !previous.review.isNew && review.isNew && newStudyDay == day -> {
            val currentForDeck = newCardsStudiedByDeck[previous.deckId] ?: 0
            val updatedByDeck = newCardsStudiedByDeck + (previous.deckId to (currentForDeck - 1).coerceAtLeast(0))
            copy(
                cards = updatedCards,
                newCardsStudied = (newCardsStudied - 1).coerceAtLeast(0),
                newCardsStudiedByDeck = updatedByDeck,
            )
        }
        else -> copy(cards = updatedCards)
    }
}

fun LibraryData.resetDeck(deckId: String, now: Long = 0L): LibraryData =
    copy(cards = cards.map { if (it.deckId == deckId) it.resetProgress(now) else it })

/** Resets study progress for every deck inside a folder, including sub-folders. */
fun LibraryData.resetFolder(folderId: String?, now: Long = 0L): LibraryData {
    val deckIds = decksUnder(folderId).map { it.id }.toSet()
    return copy(cards = cards.map { if (it.deckId in deckIds) it.resetProgress(now) else it })
}

private fun Card.resetProgress(now: Long): Card = copy(
    review = ReviewState.NEW,
    spellReview = null,
    reviewOverrideAt = maxOf(now, maxOf(review.lastReview, reviewOverrideAt) + 1),
    spellOverrideAt = maxOf(now, maxOf(spellReview?.lastReview ?: 0, spellOverrideAt) + 1),
)

// ---------------------------------------------------------------- arranging

/** Sub-folders of [parentId] in A–Z order, or in their hand-arranged order. */
fun LibraryData.orderedFolders(parentId: String?, manual: Boolean): List<Folder> =
    if (manual) {
        folders.filter { it.parentId == parentId }
            .sortedWith(compareBy<Folder> { it.position }.thenBy(nameComparator) { it.name })
    } else {
        childFolders(parentId)
    }

/** Decks in [folderId] in A–Z order, or in their hand-arranged order. */
fun LibraryData.orderedDecks(folderId: String?, manual: Boolean): List<Deck> =
    if (manual) {
        decks.filter { it.folderId == folderId }
            .sortedWith(compareBy<Deck> { it.position }.thenBy(nameComparator) { it.name })
    } else {
        decksIn(folderId)
    }

/**
 * Moves one folder or deck up (delta = -1) or down (+1) among its kind in [parentId].
 * Positions are renumbered 0, 1, 2… so the current on-screen order is kept exactly.
 */
fun LibraryData.shift(parentId: String?, itemId: String, delta: Int): LibraryData {
    val fs = orderedFolders(parentId, manual = true).toMutableList()
    val ds = orderedDecks(parentId, manual = true).toMutableList()
    val fi = fs.indexOfFirst { it.id == itemId }
    val di = ds.indexOfFirst { it.id == itemId }
    if (fi >= 0) {
        val t = fi + delta
        if (t in fs.indices) fs[fi] = fs[t].also { fs[t] = fs[fi] }
    } else if (di >= 0) {
        val t = di + delta
        if (t in ds.indices) ds[di] = ds[t].also { ds[t] = ds[di] }
    } else {
        return this
    }
    val fPos = fs.withIndex().associate { (i, f) -> f.id to i }
    val dPos = ds.withIndex().associate { (i, d) -> d.id to i }
    return copy(
        folders = folders.map { f -> fPos[f.id]?.let { f.copy(position = it) } ?: f },
        decks = decks.map { d -> dPos[d.id]?.let { d.copy(position = it) } ?: d },
    )
}

/**
 * Puts the folders and decks in [parentId] in A–Z order as their hand-arranged order, so they
 * can still be nudged up or down afterwards.
 */
fun LibraryData.sortByName(parentId: String?): LibraryData {
    val fPos = childFolders(parentId).withIndex().associate { (i, f) -> f.id to i }
    val dPos = decksIn(parentId).withIndex().associate { (i, d) -> d.id to i }
    return copy(
        folders = folders.map { f -> fPos[f.id]?.let { f.copy(position = it) } ?: f },
        decks = decks.map { d -> dPos[d.id]?.let { d.copy(position = it) } ?: d },
    )
}

private fun cleanName(name: String) = name.trim().replace('/', '-').ifEmpty { "Untitled" }

// ---------------------------------------------------------------- import from a computer

private fun normalizeKey(front: String) = front.trim().replace(Regex("\\s+"), " ").lowercase()

/** Splits "Law/Evidence/Hearsay.txt" into folder names and deck name; null if not a deck file. */
internal fun splitDeckPath(path: String): Pair<List<String>, String>? {
    val parts = path.replace('\\', '/').split('/').map { it.trim() }.filter { it.isNotEmpty() && it != "." }
    if (parts.isEmpty() || parts.any { it.startsWith(".") || it == ".." }) return null
    val file = parts.last()
    if (!DeckParser.isSupported(file)) return null
    val deckName = file.substringBeforeLast('.').trim().ifEmpty { return null }
    return parts.dropLast(1) to deckName
}

/**
 * Brings deck files into the library. Folders on the computer become folders here.
 *
 * A deck that already exists at the same path is updated in place: cards are matched by
 * their front text, so review progress is kept for cards you didn't change.
 *
 * @param appendOnly keep cards that aren't in the file (used by "quick add").
 * @param mirror also delete decks that weren't sent, so the phone matches the computer exactly.
 */
fun LibraryData.importFiles(
    files: List<IncomingFile>,
    mirror: Boolean = false,
    appendOnly: Boolean = false,
    now: Long = 0L,
): Pair<LibraryData, ImportReport> {
    val folders = folders.toMutableList()
    val decks = decks.toMutableList()
    val cardsByDeck = cards.groupBy { it.deckId }.mapValues { it.value.toMutableList() }.toMutableMap()
    val warnings = mutableListOf<String>()
    val ignored = mutableListOf<String>()

    // Several files can map to one deck (Verbs.txt + Verbs.csv); combine them in order.
    val parsedByDeck = linkedMapOf<Pair<List<String>, String>, MutableList<Pair<String, String>>>()
    for (file in files) {
        val split = splitDeckPath(file.path)
        if (split == null) {
            ignored += file.path; continue
        }
        val fileName = file.path.substringAfterLast('/')
        // An Anki "Notes in Plain Text" export: may hold several decks (Anki's sub-decks become
        // folders, under whatever folder the file itself was in).
        if (AnkiText.looksLikeAnki(fileName, file.content)) {
            val anki = AnkiText.parse(fileName, file.content)
            warnings += anki.warnings
            for (deck in anki.decks) {
                if (appendOnly && deck.cards.isEmpty()) continue
                val key = (split.first + deck.folders) to deck.name
                parsedByDeck.getOrPut(key) { mutableListOf() }.addAll(deck.cards)
            }
            continue
        }
        val result = DeckParser.parse(fileName, file.content)
        warnings += result.warnings
        if (appendOnly && result.cards.isEmpty()) continue
        parsedByDeck.getOrPut(split) { mutableListOf() }.addAll(result.cards)
    }

    fun positionIn(parentId: String?): Int =
        (folders.filter { it.parentId == parentId }.map { it.position } +
            decks.filter { it.folderId == parentId }.map { it.position }).maxOrNull()?.plus(1) ?: 0

    fun folderIdFor(names: List<String>): String? {
        var parent: String? = null
        for (name in names) {
            val existing = folders.firstOrNull { it.parentId == parent && it.name.equals(name, ignoreCase = true) }
            parent = existing?.id ?: Folder(newId(), parent, name, positionIn(parent)).also { folders += it }.id
        }
        return parent
    }

    var decksAdded = 0; var decksUpdated = 0; var cardsAdded = 0; var cardsChanged = 0
    var cardsRemoved = 0; var cardsTotal = 0
    val touchedDeckIds = mutableSetOf<String>()

    for ((key, parsed) in parsedByDeck) {
        val (folderNames, deckName) = key
        val folderId = folderIdFor(folderNames)
        var deck = decks.firstOrNull { it.folderId == folderId && it.name.equals(deckName, ignoreCase = true) }
        if (deck == null) {
            deck = Deck(newId(), folderId, deckName, positionIn(folderId)).also { decks += it }
            decksAdded++
        } else {
            decksUpdated++
        }
        touchedDeckIds += deck.id

        val existing = cardsByDeck[deck.id].orEmpty()
        val pool = existing.groupBy { normalizeKey(it.front) }.mapValues { ArrayDeque(it.value) }
        val updated = mutableMapOf<String, Card>() // existing card id -> its new text
        val result = mutableListOf<Card>()
        for ((front, back) in parsed) {
            val match = pool[normalizeKey(front)]?.removeFirstOrNull()
            if (match != null) {
                val changed = match.front != front || match.back != back
                if (changed) cardsChanged++
                val changedAt = if (changed && (now != 0L || match.contentChangedAt != 0L)) {
                    maxOf(now, match.contentChangedAt + 1)
                } else match.contentChangedAt
                val card = match.copy(front = front, back = back, contentChangedAt = changedAt)
                updated[match.id] = card
                result += card
            } else {
                cardsAdded++
                result += Card(newId(), deck.id, front, back)
            }
        }
        val finalCards = if (appendOnly) {
            // Keep the deck's existing order; edited cards stay in place, new ones go at the end.
            existing.map { updated[it.id] ?: it } + result.filter { it.id !in updated }
        } else {
            cardsRemoved += existing.count { it.id !in updated }
            result
        }
        cardsTotal += finalCards.size
        cardsByDeck[deck.id] = finalCards.toMutableList()
    }

    var decksRemoved = 0
    if (mirror) {
        val gone = decks.filter { it.id !in touchedDeckIds }
        decksRemoved = gone.size
        gone.forEach { d -> cardsRemoved += cardsByDeck.remove(d.id)?.size ?: 0 }
        decks.removeAll(gone)
        // Remove folders that no longer contain any deck.
        var pruned = true
        while (pruned) {
            val empty = folders.filter { f -> decks.none { it.folderId == f.id } && folders.none { it.parentId == f.id } }
            pruned = empty.isNotEmpty()
            folders.removeAll(empty)
        }
    }

    val deckOrder = decks.map { it.id }
    val newCards = deckOrder.flatMap { cardsByDeck[it].orEmpty() }
    val report = ImportReport(
        decksAdded, decksUpdated, decksRemoved, cardsAdded, cardsChanged, cardsRemoved, cardsTotal,
        ignored, warnings,
    )
    return copy(folders = folders, decks = decks, cards = newCards) to report
}

// ---------------------------------------------------------------- export to a computer

fun LibraryData.deckText(deck: Deck): String =
    DeckParser.format(cardsOf(deck.id).map { it.front to it.back })

/** All decks as a .zip of text files in their folders — open it on a computer and edit. */
fun LibraryData.exportZip(rootName: String = "Cards"): ByteArray {
    val entries = buildList {
        for (deck in decks) {
            add("$rootName/${safeZipPath(deckPath(deck))}.txt" to deckText(deck).encodeToByteArray())
        }
        if (decks.isEmpty()) add("$rootName/" to null)
    }
    return platformBuildZip(entries)
}

/**
 * One folder (and everything inside it) as a .zip of text files, starting with the folder's
 * own name — e.g. "Criminal Law/1. Act.txt". Unzip it and send the folder back to re-import.
 */
fun LibraryData.exportFolderZip(folderId: String): ByteArray {
    val top = folder(folderId) ?: return ByteArray(0)
    val parentPath = folderPath(top.parentId)
    val inside = decksUnder(folderId)
    val entries = buildList {
        for (deck in inside) {
            val rel = deckPath(deck).removePrefix(parentPath).removePrefix("/")
            add("${safeZipPath(rel)}.txt" to deckText(deck).encodeToByteArray())
        }
        if (inside.isEmpty()) add("${safeZipPath(top.name)}/" to null)
    }
    return platformBuildZip(entries)
}

/**
 * Several folders and decks from one place as a single .zip: each folder keeps its own name
 * at the top ("Criminal Law/Defenses.txt") and each deck is a text file beside them.
 */
fun LibraryData.exportItemsZip(folderIds: Collection<String>, deckIds: Collection<String>): ByteArray {
    val used = mutableSetOf<String>()
    val entries = mutableListOf<Pair<String, ByteArray?>>()
    fun entry(name: String, text: String?) {
        if (!used.add(name)) return
        entries += name to text?.encodeToByteArray()
    }
    for (id in folderIds) {
        val top = folder(id) ?: continue
        val parentPath = folderPath(top.parentId)
        val inside = decksUnder(id)
        for (deck in inside) {
            val rel = deckPath(deck).removePrefix(parentPath).removePrefix("/")
            entry("${safeZipPath(rel)}.txt", deckText(deck))
        }
        if (inside.isEmpty()) entry("${safeZipPath(top.name)}/", null)
    }
    for (id in deckIds) {
        val deck = deck(id) ?: continue
        entry("${safeZipPath(deck.name)}.txt", deckText(deck))
    }
    return platformBuildZip(entries)
}

/** A safe file name for exporting one deck or folder. */
fun exportFileName(name: String, extension: String): String =
    name.replace(Regex("[\\\\/:*?\"<>|]"), "-").trim().ifEmpty { "Cards" } + "." + extension

private fun safeZipPath(path: String) =
    path.split('/').joinToString("/") { it.replace(Regex("[\\\\:*?\"<>|]"), "-") }

/**
 * The deck files inside a .zip, with their folder paths. A single top folder named "Cards"
 * (as in "Export all cards") is dropped, so its contents land on Home rather than in a
 * folder called Cards.
 */
fun unzipDeckFiles(bytes: ByteArray, maxFileBytes: Int = 20 * 1024 * 1024): List<IncomingFile> {
    val out = mutableListOf<IncomingFile>()
    for ((rawName, data) in platformReadZip(bytes, maxFileBytes)) {
        val path = rawName.replace('\\', '/').trimStart('/')
        val name = path.substringAfterLast('/')
        val hidden = path.split('/').any { it.startsWith(".") || it == "__MACOSX" }
        if (!hidden && DeckParser.isSupported(name)) {
            out += IncomingFile(path, data.decodeToString())
        }
    }
    val tops = out.map { it.path.substringBefore('/', "") }.toSet()
    return if (tops.size == 1 && tops.first().equals("Cards", ignoreCase = true)) {
        out.map { it.copy(path = it.path.substringAfter('/')) }
    } else {
        out
    }
}
