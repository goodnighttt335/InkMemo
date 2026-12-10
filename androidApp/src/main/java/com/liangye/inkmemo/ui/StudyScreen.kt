package com.liangye.inkmemo.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.kompakt.flashcards.core.Card
import app.kompakt.flashcards.core.Fsrs
import app.kompakt.flashcards.core.LearningSession
import app.kompakt.flashcards.core.LibraryData
import app.kompakt.flashcards.core.PracticeFilter
import app.kompakt.flashcards.core.Rating
import app.kompakt.flashcards.core.RichText
import app.kompakt.flashcards.core.Section
import app.kompakt.flashcards.core.StudyKind
import app.kompakt.flashcards.core.StudyTask
import app.kompakt.flashcards.core.applyStudyResult
import app.kompakt.flashcards.core.buildSpellTiles
import app.kompakt.flashcards.core.cardsOf
import app.kompakt.flashcards.core.englishContent
import app.kompakt.flashcards.core.insertUnlockedTask
import app.kompakt.flashcards.core.isSpellCorrect
import app.kompakt.flashcards.core.japaneseReading
import app.kompakt.flashcards.core.practiceCards
import app.kompakt.flashcards.core.sessionNewLimit
import app.kompakt.flashcards.core.spellPrompt
import app.kompakt.flashcards.core.studyDay
import app.kompakt.flashcards.core.studyTasks
import app.kompakt.flashcards.core.toggleStar
import app.kompakt.flashcards.core.undoRecognitionRating
import com.liangye.inkmemo.data.InkMemoSettings

data class StudyKeyCallbacks(
    val onPrimary: () -> Unit,
    val onAgain: () -> Unit,
)

private enum class CardPanel { ACTIONS, NEW, EDIT }
private data class LastRating(val session: LearningSession, val before: Card, val applied: Card?, val day: Long)

@Composable
fun StudyScreen(
    deckId: String?,
    deckName: String,
    spellingOnly: Boolean,
    practiceFilters: Set<PracticeFilter>? = null,
    library: LibraryData,
    settings: InkMemoSettings,
    onUpdateLibrary: ((LibraryData) -> LibraryData) -> Unit,
    onRegisterKeyHandler: (StudyKeyCallbacks?) -> Unit,
    onExit: () -> Unit,
) {
    val bg = EinkPalette.background(settings.pureWhiteBg)
    val scheduled = !spellingOnly && practiceFilters == null
    val initialQueue = remember(deckId, spellingOnly, practiceFilters) {
        val now = System.currentTimeMillis()
        val ids = deckId?.let(::setOf) ?: library.decks.mapTo(HashSet()) { it.id }
        when {
            practiceFilters != null -> library.practiceCards(ids, practiceFilters, now)
                .let { if (settings.shuffle) it.shuffled() else it }
                .map { StudyTask(it.id) }
            spellingOnly -> library.cardsOf(requireNotNull(deckId))
                .filter { it.spellPrompt() != null }
                .let { if (settings.shuffle) it.shuffled() else it }
                .map { StudyTask(it.id, StudyKind.SPELLING) }
            else -> {
                val limit = library.sessionNewLimit(studyDay(now), ids, settings::dailyNewLimitFor)
                library.studyTasks(ids, now, limit, shuffle = settings.shuffle)
            }
        }
    }

    var session by remember { mutableStateOf(LearningSession(initialQueue)) }
    var revealed by remember { mutableStateOf(false) }
    var spellInput by remember { mutableStateOf("") }
    var spellFeedback by remember { mutableStateOf<String?>(null) }
    var spellHintUsed by remember { mutableStateOf(false) }
    var isCorrecting by remember { mutableStateOf(false) }
    var cardPanel by rememberSaveable(deckId) { mutableStateOf<CardPanel?>(null) }
    var editingId by rememberSaveable(deckId) { mutableStateOf<String?>(null) }
    var lastRating by remember { mutableStateOf<LastRating?>(null) }
    var undoMessage by remember { mutableStateOf<String?>(null) }

    val renderedSession = session
    val task = renderedSession.queue.firstOrNull()
    val card = task?.let { t -> library.cards.firstOrNull { it.id == t.cardId && (deckId == null || it.deckId == deckId) } }
    val editingCard = library.cards.firstOrNull { editingId != null && it.id == editingId }
    val spellingPrompt = if (task?.kind == StudyKind.SPELLING) card?.spellPrompt() else null
    val totalInitial = remember(initialQueue) { initialQueue.size.coerceAtLeast(1) }
    val doneCount = session.section.total
    val fsrs = remember { Fsrs() }
    val playback = rememberCardPlayback()
    val editorDeckId = card?.deckId ?: deckId

    fun resetAnswer() {
        revealed = false
        spellInput = ""
        spellFeedback = null
        spellHintUsed = false
        isCorrecting = false
    }

    LaunchedEffect(task, card == null, spellingPrompt != null) {
        if (task != null && (card == null || task.kind == StudyKind.SPELLING && spellingPrompt == null)) {
            session = session.copy(queue = session.queue.filterNot { if (card == null) it.cardId == task.cardId else it == task })
            resetAnswer()
        }
    }

    fun closeCardPanel() {
        cardPanel = null
        editingId = null
    }

    LaunchedEffect(cardPanel, editingCard) {
        if (cardPanel == CardPanel.EDIT && editingCard == null) closeCardPanel()
    }

    when (cardPanel) {
        CardPanel.ACTIONS -> EinkDialog("管理卡片", bg, ::closeCardPanel) {
            if (editorDeckId != null) EinkBlockButton("新建卡片") { cardPanel = CardPanel.NEW }
            if (card != null) {
                EinkBlockButton("编辑当前卡片") {
                    editingId = card.id
                    cardPanel = CardPanel.EDIT
                }
            }
            EinkBlockButton("取消", onClick = ::closeCardPanel)
        }
        CardPanel.NEW -> editorDeckId?.let { CardEditor(bg, it, null, onUpdateLibrary, ::closeCardPanel) }
        CardPanel.EDIT -> editingCard?.let { editing ->
            CardEditor(
                bg, editing.deckId, editing, onUpdateLibrary, ::closeCardPanel,
                onEdited = {
                    playback?.stop()
                    resetAnswer()
                },
                onDeleted = { id ->
                    playback?.stop()
                    lastRating = null
                    session = session.copy(
                        queue = session.queue.filterNot { it.cardId == id },
                        attempts = session.attempts.filterKeys { it.cardId != id },
                    )
                    resetAnswer()
                },
                library = library,
            )
        }
        null -> Unit
    }

    fun revealRecognition() {
        if (session !== renderedSession || revealed || card == null) return
        revealed = true
        if (settings.autoPronounce) playback?.play(card)
    }

    fun rateRecognition(rating: Rating) {
        if (session !== renderedSession) return
        val t = task ?: return
        val before = card ?: return
        playback?.stop()
        val now = System.currentTimeMillis()
        val transition = session.recognitionRated(rating)
        var ratingBefore = before
        var ratingApplied: Card? = null
        if (scheduled) {
            onUpdateLibrary { lib ->
                val current = lib.cards.firstOrNull { it.id == before.id && it.deckId == before.deckId }
                if (current == null || current.review != before.review || current.reviewOverrideAt != before.reviewOverrideAt) {
                    lib
                } else {
                    val next = lib.applyStudyResult(t, transition.rating, rating, now)
                    ratingBefore = current
                    ratingApplied = next.cards.first { it.id == before.id }
                    next
                }
            }
            if (ratingApplied == null) return
            val nextQueue = insertUnlockedTask(transition.session.queue, ratingBefore, ratingApplied, now)
            session = transition.session.copy(queue = nextQueue)
        } else {
            session = transition.session
        }
        undoMessage = null
        lastRating = LastRating(renderedSession, ratingBefore, ratingApplied, studyDay(now))
        resetAnswer()
    }

    fun undoRating() {
        val rating = lastRating ?: return
        lastRating = null
        playback?.stop()
        val applied = rating.applied
        var restored = applied == null
        if (applied != null) {
            onUpdateLibrary { library ->
                val updated = library.undoRecognitionRating(rating.before, applied, rating.day, System.currentTimeMillis())
                restored = updated !== library
                updated
            }
        }
        if (restored) {
            session = rating.session
            resetAnswer()
            revealed = true
        } else {
            undoMessage = "卡片进度已变化，无法撤销这次评分。"
        }
    }

    DisposableEffect(renderedSession, revealed, cardPanel, settings.volumeKeyStudy, settings.autoPronounce) {
        if (!settings.volumeKeyStudy || session.paused || cardPanel != null || task == null || task.kind != StudyKind.RECOGNITION) {
            onRegisterKeyHandler(null)
        } else {
            onRegisterKeyHandler(
                StudyKeyCallbacks(
                    onPrimary = {
                        if (!revealed) revealRecognition() else rateRecognition(Rating.GOOD)
                    },
                    onAgain = {
                        if (revealed) rateRecognition(Rating.AGAIN) else revealRecognition()
                    },
                ),
            )
        }
        onDispose { onRegisterKeyHandler(null) }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(bg),
    ) {
        EinkTopBar(
            title = deckName,
            bg = bg,
            left = {
                Text(
                    text = "← 返回",
                    fontSize = EinkType.Secondary,
                    fontWeight = FontWeight.Bold,
                    color = EinkPalette.Ink,
                    modifier = Modifier.einkClickable { onExit() },
                )
            },
            right = {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (task != null) {
                        Text(
                            text = "${(doneCount + 1).coerceAtMost(totalInitial)} / $totalInitial",
                            fontSize = EinkType.Secondary,
                            fontWeight = FontWeight.ExtraBold,
                            color = EinkPalette.Ink,
                        )
                    }
                    if (lastRating != null) EinkActionChip("撤销", onClick = ::undoRating)
                    if (editorDeckId != null) Text(
                        text = if (card == null) "+ 新建" else "⋯",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Black,
                        color = EinkPalette.Ink,
                        modifier = Modifier.einkClickable {
                            cardPanel = if (card == null) CardPanel.NEW else CardPanel.ACTIONS
                        }.padding(horizontal = 4.dp),
                    )
                }
            },
        )

        undoMessage?.let {
            Text(it, color = EinkPalette.Ink, fontSize = EinkType.Secondary, modifier = Modifier.padding(12.dp))
        }
        if (session.paused) {
            SectionSummaryView(
                section = session.section,
                remaining = session.queue.size,
                onContinue = { session = session.continueSection() },
                onExit = onExit,
            )
            return@Column
        }

        if (task == null || card == null) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("本轮学习已完成", fontFamily = FontFamily.Serif, fontSize = 24.sp, fontWeight = FontWeight.Black, color = EinkPalette.Ink)
                Spacer(Modifier.height(8.dp))
                Text(session.section.description, fontSize = EinkType.Secondary, color = EinkPalette.InkSub)
                Spacer(Modifier.height(24.dp))
                EinkBlockButton(text = "返回", solid = true, onClick = onExit)
            }
            return@Column
        }

        val phaseLabel = when {
            task.kind == StudyKind.SPELLING && isCorrecting -> "默写纠错"
            task.kind == StudyKind.SPELLING -> "默写"
            !scheduled -> "自由练习"
            card.review.relearning -> "重学"
            card.review.isNew -> "新词"
            else -> "复习"
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            EinkIndexCard(
                modifier = Modifier.weight(1f),
                headerLeft = {
                    EinkHole()
                    Text("$phaseLabel · 剩 ${session.queue.size}", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = EinkPalette.Ink)
                },
                headerRight = {
                    Text(
                        text = if (card.starred) "★" else "☆",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = EinkPalette.Ink,
                        modifier = Modifier.einkClickable { onUpdateLibrary { it.toggleStar(card.id, System.currentTimeMillis()) } }
                            .padding(horizontal = 4.dp),
                    )
                    Text(
                        text = "🔊",
                        fontSize = 15.sp,
                        color = EinkPalette.Ink,
                        modifier = Modifier.einkClickable { playback?.play(card, reportUnavailable = true) }.padding(horizontal = 4.dp),
                    )
                },
            ) {
                if (task.kind == StudyKind.RECOGNITION) {
                    if (!revealed) {
                        RecognitionFrontView(
                            card = card,
                            modifier = Modifier.weight(1f),
                            onReveal = ::revealRecognition,
                        )
                    } else {
                        RecognitionBackView(
                            card = card,
                            bg = bg,
                            modifier = Modifier.weight(1f),
                        )
                    }
                } else {
                    val prompt = spellingPrompt
                    if (prompt != null) {
                        val target = prompt.target
                        val tiles = remember(card.id, isCorrecting) {
                            if (prompt.isJapanese) {
                                val pool = library.cardsOf(card.deckId).mapNotNull { it.spellPrompt()?.target }.filter { it != target }
                                buildSpellTiles(target, pool)
                            } else emptyList()
                        }
                        SpellingView(
                            meaning = prompt.meaning,
                            target = target,
                            isJapanese = prompt.isJapanese,
                            isCorrecting = isCorrecting,
                            tiles = tiles,
                            input = spellInput,
                            feedback = spellFeedback,
                            modifier = Modifier.weight(1f),
                            onInputChange = { spellInput = it; spellFeedback = null },
                            onHint = {
                                spellHintUsed = true
                                spellFeedback = "提示：${prompt.kanjiHint ?: target.take(2)}"
                            },
                            onSubmit = submit@{
                                if (session !== renderedSession) return@submit
                                lastRating = null
                                if (isSpellCorrect(spellInput, target)) {
                                    if (settings.autoPronounce) playback?.play(card)
                                    if (isCorrecting) {
                                        val res = session.spellingCorrected()
                                        val committedRating = res.rating
                                        if (scheduled && committedRating != null) {
                                            val now = System.currentTimeMillis()
                                            onUpdateLibrary { it.applyStudyResult(task, committedRating, committedRating, now) }
                                        }
                                        session = res.session
                                        spellInput = ""
                                        spellFeedback = null
                                        isCorrecting = false
                                    } else {
                                        val res = session.spellingPassed(spellHintUsed)
                                        val committedRating = res.rating
                                        if (scheduled && committedRating != null) {
                                            val now = System.currentTimeMillis()
                                            onUpdateLibrary { it.applyStudyResult(task, committedRating, committedRating, now) }
                                        }
                                        session = res.session
                                        spellInput = ""
                                        spellFeedback = null
                                        spellHintUsed = false
                                    }
                                } else {
                                    if (!isCorrecting) {
                                        session = session.spellingFailed()
                                        isCorrecting = true
                                        spellInput = ""
                                        spellFeedback = "答案：$target（请照着输入一遍）"
                                    } else {
                                        spellFeedback = "还未一致，请照答案输入：$target"
                                    }
                                }
                            },
                        )
                    }
                }
            }

            if (task.kind == StudyKind.RECOGNITION) {
                if (!revealed) {
                    EinkBlockButton(
                        text = "翻看背面",
                        solid = true,
                        onClick = ::revealRecognition,
                    )
                } else {
                    val now = System.currentTimeMillis()
                    RatingBar(
                        intervals = listOf(Rating.AGAIN to "重来", Rating.HARD to "困难", Rating.GOOD to "记得", Rating.EASY to "很熟").map { (r, label) ->
                            val interval = if (scheduled) {
                                val preview = fsrs.next(card.review, r, now)
                                Fsrs.formatInterval((preview.due - now).coerceAtLeast(60_000L))
                            } else ""
                            Triple(r, label, interval)
                        },
                        onRate = ::rateRecognition,
                    )
                }
            }
        }
    }
}

@Composable
private fun RecognitionFrontView(
    card: Card,
    modifier: Modifier = Modifier,
    onReveal: () -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .einkClickable(onClick = onReveal)
            .padding(horizontal = 24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = RichText.plain(card.front),
            fontFamily = FontFamily.Serif,
            fontSize = 36.sp,
            fontWeight = FontWeight.Black,
            textAlign = TextAlign.Center,
            lineHeight = 44.sp,
            color = EinkPalette.Ink,
        )
        Spacer(Modifier.height(18.dp))
        Box(modifier = Modifier.width(32.dp).height(1.5.dp).background(EinkPalette.Ink))
        Spacer(Modifier.height(14.dp))
        Text("轻触屏幕或按音量下键显示答案", fontSize = EinkType.Secondary, color = EinkPalette.InkMuted)
    }
}

@Composable
private fun RatingBar(
    intervals: List<Triple<Rating, String, String>>,
    onRate: (Rating) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        intervals.forEach { (r, label, interval) ->
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(EinkShapes.Button)
                    .border(1.5.dp, EinkPalette.Ink, EinkShapes.Button)
                    .background(EinkPalette.PureWhite)
                    .einkClickable { onRate(r) }
                    .padding(vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(label, fontSize = EinkType.Action, fontWeight = FontWeight.ExtraBold, color = EinkPalette.Ink)
                if (interval.isNotEmpty()) Text(interval, fontSize = 11.5.sp, color = EinkPalette.InkMuted)
            }
        }
    }
}

@Composable
internal fun RecognitionBackView(
    card: Card,
    bg: Color = EinkPalette.Paper,
    modifier: Modifier = Modifier,
) {
    val parsedEn = remember(card.front, card.back) { card.englishContent() }
    val jpReading = remember(card.front, card.back, parsedEn) { if (parsedEn == null) card.japaneseReading() else null }
    val backBlocks = remember(card.back) {
        RichText.plain(card.back).trim().split(Regex("\n\\s*\n")).map { it.trim() }.filter { it.isNotEmpty() }
    }
    var showDefinitions by rememberSaveable(card.id, card.back) { mutableStateOf(false) }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 16.dp),
    ) {
        Text(
            text = RichText.plain(card.front),
            fontSize = 30.sp,
            fontWeight = FontWeight.ExtraBold,
            textAlign = TextAlign.Center,
            color = EinkPalette.Ink,
            modifier = Modifier.fillMaxWidth(),
        )
        val sub = parsedEn?.metadata?.takeIf { it.isNotBlank() } ?: jpReading
        if (!sub.isNullOrBlank()) {
            Text(
                text = sub,
                fontSize = EinkType.Body,
                textAlign = TextAlign.Center,
                color = EinkPalette.InkSub,
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            )
        }
        Spacer(Modifier.height(14.dp))
        EinkDashedDivider()
        Spacer(Modifier.height(14.dp))

        if (parsedEn != null) {
            Text("释义", fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, color = EinkPalette.InkMuted)
            Spacer(Modifier.height(4.dp))
            Text(parsedEn.meaning, fontSize = 17.sp, fontWeight = FontWeight.Bold, lineHeight = 26.sp, color = EinkPalette.Ink)
            if (parsedEn.definitions.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                EinkBlockButton(
                    text = if (showDefinitions) "收起英文释义" else "展开英文释义",
                    trailing = if (showDefinitions) "−" else "+",
                ) { showDefinitions = !showDefinitions }
                if (showDefinitions) {
                    Spacer(Modifier.height(8.dp))
                    QuoteBlock(parsedEn.definitions.joinToString("\n\n", transform = RichText::plain), bg)
                }
            }
            if (parsedEn.examples.isNotEmpty()) {
                Spacer(Modifier.height(14.dp))
                QuoteBlock(parsedEn.examples.joinToString("\n\n"), bg)
            }
        } else {
            val contentBlocks = if (jpReading != null && backBlocks.firstOrNull() == jpReading) backBlocks.drop(1) else backBlocks
            val meaning = contentBlocks.firstOrNull() ?: RichText.plain(card.back)
            val examples = contentBlocks.drop(1).joinToString("\n\n")
            Text("释义", fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, color = EinkPalette.InkMuted)
            Spacer(Modifier.height(4.dp))
            Text(meaning, fontSize = 17.sp, fontWeight = FontWeight.Bold, lineHeight = 26.sp, color = EinkPalette.Ink)
            if (examples.isNotBlank()) {
                Spacer(Modifier.height(14.dp))
                QuoteBlock(examples, bg)
            }
        }
    }
}

@Composable
private fun QuoteBlock(text: String, bg: Color) {
    Text(
        text = text,
        fontSize = EinkType.Secondary,
        lineHeight = 21.sp,
        color = EinkPalette.Ink,
        modifier = Modifier
            .fillMaxWidth()
            .clip(EinkShapes.Button)
            .border(1.5.dp, EinkPalette.Ink, EinkShapes.Button)
            .background(bg)
            .padding(11.dp),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SpellingView(
    meaning: String,
    target: String,
    isJapanese: Boolean,
    isCorrecting: Boolean,
    tiles: List<String>,
    input: String,
    feedback: String?,
    modifier: Modifier = Modifier,
    onInputChange: (String) -> Unit,
    onHint: () -> Unit,
    onSubmit: () -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 18.dp),
    ) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Text(
                text = if (isCorrecting) "照答案重新拼写" else "默写 · 根据释义拼写",
                fontSize = EinkType.Secondary,
                fontWeight = FontWeight.ExtraBold,
                color = EinkPalette.InkMuted,
            )
            Spacer(Modifier.height(6.dp))
            Text(meaning, fontFamily = FontFamily.Serif, fontSize = 18.sp, fontWeight = FontWeight.Bold, lineHeight = 26.sp, color = EinkPalette.Ink)
            Spacer(Modifier.height(14.dp))

            if (isJapanese) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally),
                    verticalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    val len = target.length.coerceAtLeast(input.length)
                    for (i in 0 until len) {
                        val ch = input.getOrNull(i)?.toString().orEmpty()
                        val isCursor = i == input.length
                        Box(
                            modifier = Modifier
                                .width(36.dp)
                                .height(40.dp)
                                .clip(EinkShapes.Button)
                                .border(if (isCursor) 2.5.dp else 1.5.dp, EinkPalette.Ink, EinkShapes.Button)
                                .background(EinkPalette.PureWhite),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(ch, fontSize = 19.sp, fontWeight = FontWeight.ExtraBold, color = EinkPalette.Ink)
                        }
                    }
                }
            } else {
                BasicTextField(
                    value = input,
                    onValueChange = onInputChange,
                    singleLine = true,
                    textStyle = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.Bold, color = EinkPalette.Ink),
                    cursorBrush = SolidColor(EinkPalette.Ink),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(EinkShapes.Button)
                        .border(1.5.dp, EinkPalette.Ink, EinkShapes.Button)
                        .background(EinkPalette.PureWhite)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                )
            }

            if (feedback != null) {
                Spacer(Modifier.height(12.dp))
                Text(
                    text = feedback,
                    fontSize = EinkType.Secondary,
                    color = EinkPalette.Ink,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(EinkShapes.Button)
                        .border(1.5.dp, EinkPalette.Ink, EinkShapes.Button)
                        .padding(10.dp),
                )
            }

            if (isJapanese) {
                Spacer(Modifier.height(16.dp))
                Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    tiles.chunked(4).forEach { rowTiles ->
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                            rowTiles.forEach { ch ->
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(EinkShapes.Button)
                                        .border(1.5.dp, EinkPalette.Ink, EinkShapes.Button)
                                        .background(EinkPalette.PureWhite)
                                        .einkClickable { onInputChange(input + ch) }
                                        .padding(vertical = 10.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(ch, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = EinkPalette.Ink)
                                }
                            }
                            repeat(4 - rowTiles.size) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        if (isJapanese) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                EinkBlockButton(text = "退格", modifier = Modifier.weight(1f), onClick = {
                    if (input.isNotEmpty()) onInputChange(input.dropLast(1))
                })
                EinkBlockButton(text = "检查", solid = true, modifier = Modifier.weight(2f), onClick = onSubmit)
            }
        } else {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                EinkBlockButton(text = "提示", modifier = Modifier.weight(1f), onClick = onHint)
                EinkBlockButton(text = "提交检查", solid = true, modifier = Modifier.weight(2f), onClick = onSubmit)
            }
        }
    }
}

@Composable
private fun SectionSummaryView(
    section: Section,
    remaining: Int,
    onContinue: () -> Unit,
    onExit: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(14.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        EinkIndexCard(
            headerLeft = {
                EinkHole()
                Text("CHECKPOINT", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = EinkPalette.Ink)
            },
            headerRight = { Text("阶段小结", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = EinkPalette.InkMuted) },
        ) {
            Column(modifier = Modifier.padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "✓ 阶段印章 · 完成 ${section.total} 项",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = EinkPalette.Ink,
                    modifier = Modifier
                        .clip(EinkShapes.Pill)
                        .border(2.dp, EinkPalette.Ink, EinkShapes.Pill)
                        .padding(horizontal = 14.dp, vertical = 5.dp),
                )
                Spacer(Modifier.height(12.dp))
                Text("本轮队列还剩 $remaining 项", fontSize = EinkType.Secondary, color = EinkPalette.InkSub)
                Spacer(Modifier.height(16.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    EinkStatCell(label = "首次通过", value = "${section.first}")
                    EinkStatCell(label = "纠错回测", value = "${section.retest}")
                }
                Spacer(Modifier.height(8.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    EinkStatCell(label = "待巩固", value = "${section.pending}")
                    EinkStatCell(label = "剩余队列", value = "$remaining")
                }
                Spacer(Modifier.height(18.dp))
                EinkBlockButton(text = "继续下一组", trailing = "→", solid = true, onClick = onContinue)
                Spacer(Modifier.height(8.dp))
                EinkBlockButton(text = "先歇一会，返回词库", onClick = onExit)
            }
        }
    }
}

@Preview(showBackground = true, widthDp = 360, heightDp = 640, name = "学习页背面 Style B")
@Composable
private fun StudyBackPreview() {
    Column(modifier = Modifier.fillMaxSize().background(EinkPalette.Paper)) {
        EinkTopBar(title = "Kaishi 1.5k", bg = EinkPalette.Paper, left = { Text("← 词库", fontSize = EinkType.Secondary, fontWeight = FontWeight.Bold) }, right = { Text("12 / 41", fontSize = EinkType.Secondary, fontWeight = FontWeight.ExtraBold) })
        Column(modifier = Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            EinkIndexCard(
                modifier = Modifier.weight(1f),
                headerLeft = { EinkHole(); Text("复习 · 剩 19", fontSize = 12.sp, fontWeight = FontWeight.Bold) },
                headerRight = { Text("★  🔊", fontSize = 14.sp) },
            ) {
                RecognitionBackView(
                    card = Card("1", "d1", "町民", "ちょうみん\n\n镇上的居民，城镇居民\n\n町民の協力で祭りが成功した。\n在镇上居民的协助下，祭典取得了成功。"),
                    bg = EinkPalette.Paper,
                    modifier = Modifier.weight(1f),
                )
            }
            RatingBar(
                intervals = listOf(
                    Triple(Rating.AGAIN, "重来", "10分钟"),
                    Triple(Rating.HARD, "困难", "1天"),
                    Triple(Rating.GOOD, "记得", "4天"),
                    Triple(Rating.EASY, "很熟", "9天"),
                ),
                onRate = {},
            )
        }
    }
}

@Preview(showBackground = true, widthDp = 360, heightDp = 640, name = "学习页正面 Style B")
@Composable
private fun StudyFrontPreview() {
    Column(modifier = Modifier.fillMaxSize().background(EinkPalette.Paper)) {
        EinkTopBar(title = "Kaishi 1.5k", bg = EinkPalette.Paper, left = { Text("← 词库", fontSize = EinkType.Secondary, fontWeight = FontWeight.Bold) }, right = { Text("12 / 41", fontSize = EinkType.Secondary, fontWeight = FontWeight.ExtraBold) })
        Column(modifier = Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            EinkIndexCard(
                modifier = Modifier.weight(1f),
                headerLeft = { EinkHole(); Text("复习 · 剩 19", fontSize = 12.sp, fontWeight = FontWeight.Bold) },
                headerRight = { Text("☆  🔊", fontSize = 14.sp) },
            ) {
                RecognitionFrontView(
                    card = Card("1", "d1", "町民", "ちょうみん"),
                    modifier = Modifier.weight(1f),
                    onReveal = {},
                )
            }
            EinkBlockButton(text = "翻看背面", solid = true, onClick = {})
        }
    }
}
