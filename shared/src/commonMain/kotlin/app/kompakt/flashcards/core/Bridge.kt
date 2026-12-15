package app.kompakt.flashcards.core

private fun library(text: String) = LibraryCodec.decode(text, requireLibrary = true)
private fun Card.view() = mapOf("id" to id, "deck" to deckId, "front" to front, "back" to back, "star" to starred, "mastered" to mastered)

@Suppress("UNCHECKED_CAST")
private fun obj(text: String) = Json.parse(text) as Map<String, Any?>
private fun Map<*, *>.string(key: String) = this[key] as? String ?: ""
private fun Map<*, *>.optional(key: String) = (this[key] as? String)?.takeIf(String::isNotEmpty)
private fun Map<*, *>.strings(key: String) = (this[key] as? List<*>)?.filterIsInstance<String>().orEmpty()

internal fun bridgeEmptyLibrary(): String = LibraryCodec.encode(LibraryData())

internal fun bridgeValidateLibrary(text: String): String = LibraryCodec.encode(library(text))

internal fun bridgeAudioEntry(front: String, back: String): String = Card("", "", front, back).offlineAudioEntry()

internal fun bridgeAudioEntries(text: String): Array<String> = library(text).cards.map { it.offlineAudioEntry() }.distinct().toTypedArray()

internal fun bridgeLocalStudyDay(time: Double): Double = studyDay(time.toLong()).toDouble()

internal fun bridgePlainText(value: String): String = RichText.plain(value)

internal fun bridgeSearchLibrary(text: String, query: String): String {
    val result = library(text).search(query)
    return Json.stringify(mapOf(
        "cards" to result.cards.map { it.view() },
        "decks" to result.decks.map { it.jsonFields() },
        "folders" to result.folders.map { mapOf("id" to it.id, "name" to it.name) },
    ))
}

internal fun bridgeDescribeCard(front: String, back: String): String {
    val card = Card("", "", front, back)
    val en = card.englishContent()
    val spell = card.spellPrompt()
    val reading = card.japaneseReading()
    val blocks = RichText.plain(back).trim().split(Regex("\n\\s*\n")).filter { it.isNotBlank() }
    val first = blocks.firstOrNull().orEmpty()
    return Json.stringify(mapOf(
        "reading" to (reading ?: en?.metadata),
        "meaning" to (en?.meaning?.let(RichText::plain) ?: first.lines().filterNot { it.trim() == reading }.joinToString("\n").ifBlank { blocks.getOrNull(1).orEmpty() }),
        "definitions" to en?.definitions.orEmpty().map(RichText::plain),
        "examples" to (en?.examples?.map(RichText::plain) ?: blocks.drop(if (first.trim() == reading) 2 else 1)),
        "speech" to (reading ?: spell?.target),
        "language" to if (reading != null) "ja" else if (spell != null) "en" else null,
    ))
}

internal fun bridgeImportDeckFiles(text: String, filesJson: String, now: Double): String {
    val files = (Json.parse(filesJson) as List<*>).map {
        val file = it as Map<*, *>
        IncomingFile(file.string("path"), file.string("content"))
    }
    val (next, report) = library(text).importFiles(files, appendOnly = true, now = now.toLong())
    return Json.stringify(mapOf("library" to LibraryCodec.encode(next), "summary" to report.summary, "warnings" to report.warnings))
}

internal fun bridgeEditLibrary(text: String, operation: String, payload: String, now: Double): String {
    var data = library(text)
    val p = obj(payload)
    val id = p.string("id")
    val name = p.string("name").trim()
    val folder = p.optional("folder")
    val deck = p.string("deck")
    val whenEdited = now.toLong()
    fun requireFolder() = require(folder == null || data.folder(folder) != null) { "文件夹不存在。" }
    fun checkName(parent: String?, except: String? = null) {
        require(name.isNotBlank() && name !in listOf(".", "..") && name.none { it in "/\\" || it.code < 32 }) { "名称不能为空或包含路径字符。" }
        require(!data.nameTakenInFolder(parent, name, except)) { "该目录中已有同名项目。" }
    }
    var selected = id
    data = when (operation) {
        "addDeck" -> {
            requireFolder()
            checkName(folder)
            data.addDeck(folder, name).let { (next, added) -> selected = added.id; next }
        }
        "addFolder" -> {
            requireFolder()
            checkName(folder)
            data.addFolder(folder, name).also { selected = it.folders.last().id }
        }
        "renameDeck" -> {
            val target = requireNotNull(data.deck(id)) { "牌组不存在。" }
            checkName(target.folderId, id)
            data.renameDeck(id, name, whenEdited)
        }
        "renameFolder" -> {
            val target = requireNotNull(data.folder(id)) { "文件夹不存在。" }
            checkName(target.parentId, id)
            data.renameFolder(id, name, whenEdited)
        }
        "deleteFolder" -> data.deleteFolder(id)
        "deleteDeck" -> data.deleteDeck(id)
        "moveDeck" -> { requireFolder(); data.moveDeck(id, folder, whenEdited) }
        "resetDeck" -> data.resetDeck(id, whenEdited)
        "deckSpelling" -> data.copy(decks = data.decks.map {
            if (it.id == id) it.copy(spellEnabled = p["enabled"] == true, spellChangedAt = maxOf(whenEdited, it.spellChangedAt + 1)) else it
        })
        "saveCard" -> {
            require(data.deck(deck) != null) { "请选择目标牌组。" }
            val front = p.string("front").trim()
            val back = p.string("back").trim()
            require(front.isNotEmpty() && back.isNotEmpty()) { "请输入卡片正反面。" }
            if (id.isBlank()) {
                selected = newId()
                val starred = p["star"] == true
                data.upsertCard(Card(selected, deck, front, back, starred = starred, starChangedAt = if (starred) whenEdited else 0))
            } else {
                val card = requireNotNull(data.cards.firstOrNull { it.id == id }) { "卡片不存在。" }
                val next = data.editCard(id, front, back, whenEdited).moveCard(id, deck, whenEdited)
                if (p["star"] is Boolean && p["star"] != card.starred) next.toggleStar(id, whenEdited) else next
            }
        }
        "star" -> data.toggleStar(id, whenEdited)
        "master" -> data.toggleMastered(id, whenEdited)
        "deleteCards", "moveCards", "starCards", "masterCards" -> p.strings("ids").distinct().fold(data) { next, cardId ->
            when (operation) {
                "deleteCards" -> next.deleteCard(cardId)
                "moveCards" -> next.moveCard(cardId, deck, whenEdited)
                "masterCards" -> next.setMastered(cardId, true, whenEdited)
                else -> if (next.cards.any { it.id == cardId && !it.starred }) next.toggleStar(cardId, whenEdited) else next
            }
        }
        else -> error("未知词库操作。")
    }
    return Json.stringify(mapOf("library" to LibraryCodec.encode(data), "id" to selected))
}

internal fun bridgeDeckTextExport(text: String, id: String): String = library(text).let { it.deckText(requireNotNull(it.deck(id))) }

internal fun bridgeDeckZipExport(text: String, id: String, folder: Boolean): ByteArray =
    library(text).let { if (folder) it.exportFolderZip(id) else it.exportItemsZip(emptyList(), listOf(id)) }

internal fun bridgeSplitLibrary(text: String): String {
    val data = library(text)
    return Json.stringify(mapOf(
        "catalog" to SyncCodec.encodeCatalog(data.toCatalogSnapshot()),
        "progress" to SyncCodec.encodeProgress(data.toProgressSnapshot()),
        "hash" to SyncCodec.catalogHash(data.toCatalogSnapshot()),
    ))
}

internal fun bridgeMergeSplitLibrary(text: String, catalog: String?, progress: String?, legacy: String?): String {
    val original = library(text)
    val data = legacy?.let { mergeLibraries(original, library(it)).merged } ?: original
    val c = catalog?.let(SyncCodec::decodeCatalog)
    val p = progress?.let(SyncCodec::decodeProgress)
    val mergedCatalog = if (c == null) data.toCatalogSnapshot() else mergeCatalog(data.toCatalogSnapshot(), c)
    val mergedProgress = if (p == null) data.toProgressSnapshot() else mergeProgress(data.toProgressSnapshot(), p)
    val merged = assembleLibrary(mergedCatalog, mergedProgress)
    val previous = original.cards.associateBy { it.id }
    val catalogChanged = c == null || c.deletedCardIds != mergedCatalog.deletedCardIds ||
        c.deletedDeckIds != mergedCatalog.deletedDeckIds || c.deletedFolderIds != mergedCatalog.deletedFolderIds ||
        c.folders.toSet() != mergedCatalog.folders.toSet() || c.decks.toSet() != mergedCatalog.decks.toSet() ||
        c.cards.toSet() != mergedCatalog.cards.toSet()
    val progressChanged = p == null || p.copy(entries = mergedProgress.entries) != mergedProgress ||
        p.entries.toSet() != mergedProgress.entries.toSet()
    return Json.stringify(mapOf(
        "library" to LibraryCodec.encode(merged),
        "added" to merged.cards.count { it.id !in previous },
        "updated" to merged.cards.count { previous[it.id]?.let { before -> before != it } == true },
        "catalog" to SyncCodec.encodeCatalog(mergedCatalog),
        "progress" to SyncCodec.encodeProgress(mergedProgress),
        "hash" to SyncCodec.catalogHash(mergedCatalog),
        "writeCatalog" to catalogChanged,
        "writeProgress" to progressChanged,
    ))
}

private data class StudyUndo(val session: LearningSession, val before: Card, val after: Card, val day: Long, val completed: Int, val mastered: Boolean = false)

internal class BridgeStudy(text: String, options: String, time: Double) {
    private val settings = obj(options)
    private val free = settings["free"] == true
    private val practiceSpelling = settings["spelling"] == true
    private val started = time.toLong()
    private val fsrs = Fsrs()
    private var session = LearningSession(queue(library(text)))
    private var revealed = false
    private var correcting = false
    private var spellHintUsed = false
    private var spellPassedCardId: String? = null
    private var undo: StudyUndo? = null
    private var tiles: List<String> = emptyList()
    private var tileTarget: String? = null
    private var completed = 0

    fun checkpoint(): () -> Unit {
        val previousSession = session
        val previousReveal = revealed
        val previousCorrection = correcting
        val previousHint = spellHintUsed
        val previousSpellPassed = spellPassedCardId
        val previousUndo = undo
        val previousTiles = tiles
        val previousTarget = tileTarget
        val previousCompleted = completed
        return {
            session = previousSession
            revealed = previousReveal
            correcting = previousCorrection
            spellHintUsed = previousHint
            spellPassedCardId = previousSpellPassed
            undo = previousUndo
            tiles = previousTiles
            tileTarget = previousTarget
            completed = previousCompleted
        }
    }

    private fun queue(data: LibraryData): List<StudyTask> {
        val ids = settings.strings("decks").toSet().ifEmpty { data.decks.mapTo(hashSetOf()) { it.id } }
        val filters = settings.strings("filters").map { PracticeFilter.valueOf(it) }.toSet()
        val shuffle = settings["shuffle"] == true
        if (free || practiceSpelling) {
            val cards = data.practiceCards(ids, filters, started).filter { !practiceSpelling || it.spellPrompt() != null }
            return (if (shuffle) cards.shuffled() else cards).map {
                StudyTask(it.id, if (practiceSpelling) StudyKind.SPELLING else StudyKind.RECOGNITION)
            }
        }
        val budgets = settings["dailyLimits"] as? Map<*, *>
        val default = (settings["dailyLimit"] as? Number)?.toInt() ?: 20
        val allowance = data.sessionNewLimit(studyDay(started), ids) { id -> (budgets?.get(id) as? Number)?.toInt() ?: default }
        return data.studyTasks(ids, started, allowance, shuffle = shuffle, filters = filters)
    }

    private fun state(data: LibraryData, now: Long, notice: String? = null, spoken: String? = null, rated: Boolean = false): String {
        val byId = data.cards.associateBy { it.id }
        val queue = session.queue.dropWhile { task ->
            val card = byId[task.cardId]
            card == null || card.mastered || task.kind == StudyKind.SPELLING && card.spellPrompt() == null
        }
        if (queue.size != session.queue.size) {
            session = session.copy(queue = queue)
            revealed = false
            correcting = false
            spellHintUsed = false
        }
        val passedCard = spellPassedCardId?.let { byId[it] }
        if (spellPassedCardId != null && passedCard == null) spellPassedCardId = null
        val task = if (passedCard == null) session.queue.firstOrNull() else null
        val card = passedCard ?: task?.let { byId[it.cardId] }
        val spell = if (passedCard != null || task?.kind == StudyKind.SPELLING) card?.spellPrompt() else null
        if (passedCard == null && tileTarget != spell?.target) {
            tileTarget = spell?.target
            tiles = spell?.let { buildSpellTiles(it.target) }.orEmpty()
        }
        return Json.stringify(mapOf(
            "library" to LibraryCodec.encode(data),
            "card" to card?.view(),
            "kind" to if (passedCard != null) StudyKind.SPELLING.name else task?.kind?.name,
            "revealed" to (revealed || passedCard != null),
            "correcting" to correcting,
            "spellPassed" to (passedCard != null),
            "notice" to notice,
            "speak" to spoken,
            "rated" to rated,
            "free" to (free || practiceSpelling),
            "remaining" to session.queue.size,
            "completed" to completed,
            "paused" to (passedCard == null && session.paused),
            "section" to session.section.description,
            "canUndo" to (undo != null),
            "intervals" to if (card == null) emptyList() else Rating.entries.map { Fsrs.formatInterval((fsrs.next(card.review, it, now).due - now).coerceAtLeast(60_000L)) },
            "spell" to spell?.let {
                mapOf("meaning" to it.meaning, "isJapanese" to it.isJapanese, "length" to it.target.length, "tiles" to tiles)
            },
        ))
    }

    fun action(text: String, command: String, input: String, time: Double): String {
        var data = library(text)
        val now = time.toLong()
        if (command == "state") return state(data, now)
        if (command == "continue") {
            spellPassedCardId = null
            spellHintUsed = false
            session = session.continueSection()
            return state(data, now)
        }
        if (command == "next" && spellPassedCardId != null) {
            spellPassedCardId = null
            correcting = false
            spellHintUsed = false
            tileTarget = null
            return state(data, now)
        }
        if (command == "undo") {
            val last = undo ?: return state(data, now)
            if (last.mastered) {
                val restored = data.setMastered(last.before.id, last.before.mastered, now)
                undo = null
                session = last.session
                completed = last.completed
                revealed = false
                correcting = false
                spellHintUsed = false
                spellPassedCardId = null
                tileTarget = null
                return state(restored, now, "已撤销斩词，恢复「${last.before.front.lineSequence().firstOrNull().orEmpty()}」")
            }
            val restored = if (free) data else data.undoRecognitionRating(last.before, last.after, last.day, now)
            if (!free && restored === data && last.before != last.after) return state(data, now, "卡片已有更新，无法撤销此次评分。")
            undo = null
            session = last.session
            completed = last.completed
            revealed = true
            return state(restored, now)
        }
        if (command == "master") {
            val activeCard = spellPassedCardId?.let { id -> data.cards.firstOrNull { it.id == id } }
                ?: session.queue.firstOrNull()?.let { t -> data.cards.firstOrNull { it.id == t.cardId } }
                ?: return state(data, now)
            val beforeSession = session
            val nextData = data.setMastered(activeCard.id, true, now)
            val afterCard = nextData.cards.firstOrNull { it.id == activeCard.id } ?: activeCard
            undo = StudyUndo(beforeSession, activeCard, afterCard, studyDay(now), completed, mastered = true)
            session = session.copy(queue = session.queue.filter { it.cardId != activeCard.id })
            revealed = false
            correcting = false
            spellHintUsed = false
            spellPassedCardId = null
            tileTarget = null
            return state(nextData, now, "已斩「${activeCard.front.lineSequence().firstOrNull().orEmpty()}」")
        }
        if (spellPassedCardId != null) return state(data, now)
        if (session.paused) return state(data, now)
        val task = session.queue.firstOrNull() ?: return state(data, now)
        val card = data.cards.firstOrNull { it.id == task.cardId } ?: return state(data, now)
        if (command == "reveal" && task.kind == StudyKind.RECOGNITION && !revealed) {
            revealed = true
            return state(data, now, spoken = card.id)
        }
        if (command == "rate" && task.kind == StudyKind.RECOGNITION && revealed) {
            val rating = Rating.valueOf(input)
            val before = session
            val step = session.recognitionRated(rating)
            val alreadyCompleted = completed
            completed += step.session.section.total - session.section.total
            if (!free) data = data.applyStudyResult(task, step.rating, rating, now)
            val changed = data.cards.firstOrNull { it.id == card.id } ?: card
            undo = StudyUndo(before, card, changed, studyDay(now), alreadyCompleted)
            session = if (free) step.session else step.session.copy(queue = insertUnlockedTask(step.session.queue, card, changed, now))
            revealed = false
            return state(data, now, rated = !free && step.rating != null)
        }
        val spell = if (task.kind == StudyKind.SPELLING) card.spellPrompt() else null
        if (spell != null && command == "hint") {
            if (!correcting) {
                spellHintUsed = true
                return state(data, now, "提示：${spell.kanjiHint ?: spell.target.take(2)}")
            }
            return state(data, now, "答案：${spell.target}。请拼对后继续。")
        }
        if (spell != null && command == "check") {
            if (!isSpellCorrect(input, spell.target)) {
                if (!correcting) session = session.spellingFailed()
                correcting = true
                spellHintUsed = false
                return state(data, now, "答案：${spell.target}。请拼对后继续。")
            }
            val step = if (correcting) session.spellingCorrected() else session.spellingPassed(usedHint = spellHintUsed)
            if (!free && !practiceSpelling) data = data.applyStudyResult(task, step.rating, step.rating ?: Rating.GOOD, now)
            completed += step.session.section.total - session.section.total
            session = step.session
            correcting = false
            spellHintUsed = false
            undo = null
            tileTarget = null
            spellPassedCardId = card.id
            return state(data, now, notice = "✓ 拼写正确", spoken = card.id, rated = !free && !practiceSpelling && step.rating != null)
        }
        return state(data, now)
    }
}
