package com.liangye.inkmemo.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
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
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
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
import app.kompakt.flashcards.core.setMastered
import app.kompakt.flashcards.core.toggleStar
import app.kompakt.flashcards.core.undoRecognitionRating
import com.liangye.inkmemo.data.InkMemoSettings

data class StudyKeyCallbacks(
    val onPrimary: () -> Unit,
    val onAgain: () -> Unit,
)

private data class LastRating(val session: LearningSession, val before: Card, val applied: Card?, val day: Long, val mastered: Boolean = false)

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
    // A session uses a fixed set of distractors. Always derive the answer from the live card.
    val tilePools = remember(deckId, spellingOnly, practiceFilters) { mutableMapOf<String, List<String>>() }
    val scheduled = !spellingOnly && practiceFilters == null
    val initialQueue = remember(deckId, spellingOnly, practiceFilters) {
        val now = System.currentTimeMillis()
        val ids = deckId?.let(::setOf) ?: library.decks.mapTo(HashSet()) { it.id }
        when {
            practiceFilters != null -> library.practiceCards(ids, practiceFilters, now)
                .let { if (settings.shuffle) it.shuffled() else it }
                .map { StudyTask(it.id) }
            spellingOnly -> library.cardsOf(requireNotNull(deckId))
                .filter { !it.mastered && it.spellPrompt() != null }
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
    var spellPassedNextSession by remember { mutableStateOf<LearningSession?>(null) }
    var lastRating by remember { mutableStateOf<LastRating?>(null) }
    var undoMessage by remember { mutableStateOf<String?>(null) }
    var menuExpanded by remember { mutableStateOf(false) }

    val renderedSession = session
    val task = renderedSession.queue.firstOrNull()
    val card = task?.let { t -> library.cards.firstOrNull { it.id == t.cardId && (deckId == null || it.deckId == deckId) } }
    val spellingPrompt = if (task?.kind == StudyKind.SPELLING) card?.spellPrompt() else null
    val totalInitial = remember(initialQueue) { initialQueue.size.coerceAtLeast(1) }
    val doneCount = session.section.total
    val fsrs = remember { Fsrs() }
    val playback = rememberCardPlayback()

    fun resetAnswer() {
        revealed = false
        spellInput = ""
        spellFeedback = null
        spellHintUsed = false
        isCorrecting = false
        spellPassedNextSession = null
    }

    fun advanceSpellPassed() {
        val next = spellPassedNextSession ?: return
        playback?.stop()
        session = next
        resetAnswer()
    }

    LaunchedEffect(task, card == null, spellingPrompt != null) {
        if (task != null && (card == null || task.kind == StudyKind.SPELLING && spellingPrompt == null)) {
            session = session.copy(queue = session.queue.filterNot { if (card == null) it.cardId == task.cardId else it == task })
            resetAnswer()
        }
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

    fun masterCurrentCard() {
        val before = card ?: return
        playback?.stop()
        val now = System.currentTimeMillis()
        onUpdateLibrary { it.setMastered(before.id, true, now) }
        lastRating = LastRating(renderedSession, before, null, studyDay(now), mastered = true)
        session = renderedSession.copy(queue = renderedSession.queue.filterNot { it.cardId == before.id })
        resetAnswer()
        undoMessage = "已斩「${RichText.plain(before.front).lineSequence().firstOrNull().orEmpty()}」"
    }

    fun undoRating() {
        val rating = lastRating ?: return
        lastRating = null
        playback?.stop()
        if (rating.mastered) {
            onUpdateLibrary { it.setMastered(rating.before.id, rating.before.mastered, System.currentTimeMillis()) }
            session = rating.session
            resetAnswer()
            undoMessage = null
            return
        }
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

    DisposableEffect(renderedSession, revealed, spellPassedNextSession, settings.volumeKeyStudy, settings.autoPronounce) {
        if (!settings.volumeKeyStudy || session.paused || task == null ||
            (task.kind != StudyKind.RECOGNITION && spellPassedNextSession == null)
        ) {
            onRegisterKeyHandler(null)
        } else if (spellPassedNextSession != null) {
            onRegisterKeyHandler(
                StudyKeyCallbacks(
                    onPrimary = ::advanceSpellPassed,
                    onAgain = ::advanceSpellPassed,
                ),
            )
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
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (task != null) {
                        Text(
                            text = "${(doneCount + 1).coerceAtMost(totalInitial)} / $totalInitial",
                            fontSize = EinkType.Secondary,
                            fontWeight = FontWeight.ExtraBold,
                            color = EinkPalette.Ink,
                        )
                    }
                    if (card != null || lastRating != null) {
                        Box {
                            Box(
                                modifier = Modifier
                                    .size(30.dp)
                                    .border(1.5.dp, EinkPalette.Ink, EinkShapes.Button)
                                    .background(if (menuExpanded) EinkPalette.Ink else EinkPalette.PureWhite, EinkShapes.Button)
                                    .einkClickable { menuExpanded = !menuExpanded },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = "☰",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Black,
                                    color = if (menuExpanded) EinkPalette.PureWhite else EinkPalette.Ink,
                                )
                            }
                            DropdownMenu(
                                expanded = menuExpanded,
                                onDismissRequest = { menuExpanded = false },
                                modifier = Modifier
                                    .background(EinkPalette.PureWhite)
                                    .border(2.dp, EinkPalette.Ink, EinkShapes.Button),
                            ) {
                                if (card != null) {
                                    DropdownMenuItem(
                                        text = { Text("斩（已掌握）", fontWeight = FontWeight.Bold, color = EinkPalette.Ink) },
                                        onClick = { menuExpanded = false; masterCurrentCard() },
                                    )
                                }
                                if (lastRating != null) {
                                    DropdownMenuItem(
                                        text = { Text("撤销上次操作", fontWeight = FontWeight.Bold, color = EinkPalette.Ink) },
                                        onClick = { menuExpanded = false; undoRating() },
                                    )
                                }
                            }
                        }
                    }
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
                .imePadding()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            var useSpellTiles by remember(card.id, task.kind, spellingPrompt?.isJapanese) {
                mutableStateOf(spellingPrompt?.isJapanese == true)
            }
            val onPlayCard = { playback?.play(card, reportUnavailable = true); Unit }
            val onToggleStarCard = { onUpdateLibrary { it.toggleStar(card.id, System.currentTimeMillis()) } }

            EinkIndexCard(
                modifier = Modifier.weight(1f),
                headerMinHeight = 46.dp,
                headerLeft = {
                    EinkHole()
                    Text("$phaseLabel · 剩 ${session.queue.size}", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = EinkPalette.Ink)
                },
                headerRight = if (task.kind == StudyKind.SPELLING && spellingPrompt != null && spellPassedNextSession == null) {
                    {
                        EinkSpeakerIconButton(size = 28.dp, onClick = onPlayCard)
                        EinkStarIconButton(starred = card.starred, size = 28.dp, onClick = onToggleStarCard)
                        EinkActionChip(
                            label = if (useSpellTiles) "改用键盘" else "改用拼块",
                            onClick = {
                                useSpellTiles = !useSpellTiles
                                spellInput = ""
                                spellFeedback = null
                            },
                        )
                    }
                } else null,
            ) {
                if (task.kind == StudyKind.RECOGNITION) {
                    if (!revealed) {
                        RecognitionFrontView(
                            card = card,
                            modifier = Modifier.weight(1f),
                            onPlay = onPlayCard,
                            onToggleStar = onToggleStarCard,
                            onReveal = ::revealRecognition,
                        )
                        CardFooterRevealButton(
                            text = "显示答案",
                            onClick = ::revealRecognition,
                        )
                    } else {
                        RecognitionBackView(
                            card = card,
                            bg = bg,
                            modifier = Modifier.weight(1f),
                            onPlay = onPlayCard,
                            onToggleStar = onToggleStarCard,
                        )
                        val now = System.currentTimeMillis()
                        RatingBar(
                            intervals = listOf(Rating.AGAIN to "不认识", Rating.HARD to "模糊", Rating.GOOD to "认识").map { (r, label) ->
                                val interval = if (scheduled) {
                                    val preview = fsrs.next(card.review, r, now)
                                    Fsrs.formatInterval((preview.due - now).coerceAtLeast(60_000L))
                                } else ""
                                Triple(r, label, interval)
                            },
                            onRate = ::rateRecognition,
                        )
                    }
                } else if (spellPassedNextSession != null) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "✓ 拼写正确",
                            fontSize = EinkType.Secondary,
                            fontWeight = FontWeight.ExtraBold,
                            color = EinkPalette.Ink,
                            modifier = Modifier.padding(start = 16.dp, top = 12.dp),
                        )
                        RecognitionBackView(
                            card = card,
                            bg = bg,
                            modifier = Modifier.weight(1f),
                            onPlay = onPlayCard,
                            onToggleStar = onToggleStarCard,
                        )
                    }
                    CardFooterRevealButton(
                        text = "下一题",
                        onClick = ::advanceSpellPassed,
                    )
                } else {
                    val prompt = spellingPrompt
                    if (prompt != null) {
                        val target = prompt.target
                        val tiles = remember(card.id, card.deckId, target, useSpellTiles) {
                            if (!useSpellTiles) return@remember emptyList<String>()
                            val pool = tilePools.getOrPut(card.deckId) {
                                val chars = linkedSetOf<Char>()
                                for (item in library.cards) if (item.deckId == card.deckId) {
                                    item.spellPrompt()?.target?.forEach { chars.add(it) }
                                }
                                chars.map { it.toString() }
                            }
                            buildSpellTiles(target, pool)
                        }
                        SpellingView(
                            meaning = prompt.meaning,
                            target = target,
                            isJapanese = prompt.isJapanese,
                            useTiles = useSpellTiles,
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
                                        spellPassedNextSession = res.session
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
                                        spellPassedNextSession = res.session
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
                                        spellInput = ""
                                        spellFeedback = "还未一致，请照答案输入：$target"
                                    }
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RecognitionFrontView(
    card: Card,
    modifier: Modifier = Modifier,
    onPlay: () -> Unit,
    onToggleStar: () -> Unit,
    onReveal: () -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .einkClickable(onClick = onReveal)
            .padding(horizontal = 16.dp, vertical = 18.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Text(
                text = RichText.plain(card.front),
                fontFamily = FontFamily.Serif,
                fontSize = 32.sp,
                fontWeight = FontWeight.Black,
                lineHeight = 40.sp,
                color = EinkPalette.Ink,
                modifier = Modifier.weight(1f),
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                EinkSpeakerIconButton(onClick = onPlay)
                EinkStarIconButton(starred = card.starred, onClick = onToggleStar)
            }
        }
        Spacer(Modifier.weight(1f))
        Text(
            text = "轻触卡片或按音量下键显示答案",
            fontSize = EinkType.Secondary,
            color = EinkPalette.InkMuted,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
        )
    }
}

@Composable
private fun CardFooterRevealButton(
    text: String,
    onClick: () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    HorizontalDivider(thickness = 2.dp, color = EinkPalette.Ink)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (pressed) EinkPalette.PureWhite else EinkPalette.Ink)
            .clickable(interactionSource = source, indication = null, onClick = onClick)
            .padding(vertical = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            fontSize = 15.sp,
            fontWeight = FontWeight.ExtraBold,
            color = if (pressed) EinkPalette.Ink else EinkPalette.PureWhite,
        )
    }
}

@Composable
private fun RatingBar(
    intervals: List<Triple<Rating, String, String>>,
    onRate: (Rating) -> Unit,
) {
    HorizontalDivider(thickness = 2.dp, color = EinkPalette.Ink)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min),
    ) {
        intervals.forEachIndexed { idx, (r, label, interval) ->
            val source = remember { MutableInteractionSource() }
            val pressed by source.collectIsPressedAsState()
            if (idx > 0) {
                VerticalDivider(thickness = 1.5.dp, color = EinkPalette.Ink, modifier = Modifier.fillMaxHeight())
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .background(if (pressed) EinkPalette.Ink else EinkPalette.PureWhite)
                    .clickable(interactionSource = source, indication = null) { onRate(r) }
                    .padding(vertical = 12.dp, horizontal = 2.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = label,
                    fontSize = EinkType.Action,
                    fontWeight = FontWeight.ExtraBold,
                    color = if (pressed) EinkPalette.PureWhite else EinkPalette.Ink,
                )
                if (interval.isNotEmpty()) {
                    Text(
                        text = interval,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (pressed) EinkPalette.PureWhite else EinkPalette.InkMuted,
                    )
                }
            }
        }
    }
}

@Composable
internal fun RecognitionBackView(
    card: Card,
    bg: Color = EinkPalette.Paper,
    modifier: Modifier = Modifier,
    showHeader: Boolean = true,
    onPlay: (() -> Unit)? = null,
    onToggleStar: (() -> Unit)? = null,
) {
    val parsedEn = remember(card.front, card.back) { card.englishContent() }
    val jpReading = remember(card.front, card.back, parsedEn) { if (parsedEn == null) card.japaneseReading() else null }
    val backBlocks = remember(card.back) {
        RichText.plain(card.back).trim().split(Regex("\n\\s*\n")).map { it.trim() }.filter { it.isNotEmpty() }
    }
    var showDefinitions by rememberSaveable(card.id, card.back) { mutableStateOf(false) }
    val sub = parsedEn?.metadata?.takeIf { it.isNotBlank() } ?: jpReading

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = if (showHeader) 16.dp else 4.dp),
    ) {
        if (showHeader) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = RichText.plain(card.front),
                        fontFamily = FontFamily.Serif,
                        fontSize = 30.sp,
                        fontWeight = FontWeight.Black,
                        lineHeight = 36.sp,
                        color = EinkPalette.Ink,
                    )
                    if (!sub.isNullOrBlank()) {
                        Text(
                            text = sub,
                            fontSize = EinkType.Secondary,
                            fontWeight = FontWeight.SemiBold,
                            color = EinkPalette.InkSub,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }
                if (onPlay != null || onToggleStar != null) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (onPlay != null) EinkSpeakerIconButton(onClick = onPlay)
                        if (onToggleStar != null) EinkStarIconButton(starred = card.starred, onClick = onToggleStar)
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            HorizontalDivider(thickness = 1.5.dp, color = EinkPalette.Ink)
            Spacer(Modifier.height(14.dp))
        } else if (!sub.isNullOrBlank()) {
            Text(
                text = sub,
                fontSize = EinkType.Secondary,
                fontWeight = FontWeight.SemiBold,
                color = EinkPalette.InkSub,
                modifier = Modifier.padding(bottom = 10.dp),
            )
        }

        if (parsedEn != null) {
            Text("释义", fontSize = 11.5.sp, fontWeight = FontWeight.Black, color = EinkPalette.InkMuted)
            Spacer(Modifier.height(5.dp))
            Text(
                text = parsedEn.meaning,
                fontFamily = FontFamily.Serif,
                fontSize = 17.5.sp,
                fontWeight = FontWeight.Bold,
                lineHeight = 26.sp,
                color = EinkPalette.Ink,
            )
            if (parsedEn.definitions.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                Text(
                    text = if (showDefinitions) "▾ 英文释义 · ${parsedEn.definitions.size} 条" else "▸ 英文释义 · ${parsedEn.definitions.size} 条",
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = EinkPalette.InkMuted,
                    modifier = Modifier.einkClickable { showDefinitions = !showDefinitions }.padding(vertical = 2.dp),
                )
                if (showDefinitions) {
                    Spacer(Modifier.height(6.dp))
                    StyleAExampleBlock(parsedEn.definitions.joinToString("\n\n", transform = RichText::plain))
                }
            }
            if (parsedEn.examples.isNotEmpty()) {
                Spacer(Modifier.height(14.dp))
                Text("例句", fontSize = 11.5.sp, fontWeight = FontWeight.Black, color = EinkPalette.InkMuted)
                Spacer(Modifier.height(5.dp))
                StyleAExampleBlock(parsedEn.examples.joinToString("\n\n"))
            }
        } else {
            val contentBlocks = if (jpReading != null && backBlocks.firstOrNull() == jpReading) backBlocks.drop(1) else backBlocks
            val meaning = contentBlocks.firstOrNull() ?: RichText.plain(card.back)
            val examples = contentBlocks.drop(1).joinToString("\n\n")
            Text("释义", fontSize = 11.5.sp, fontWeight = FontWeight.Black, color = EinkPalette.InkMuted)
            Spacer(Modifier.height(5.dp))
            Text(
                text = meaning,
                fontFamily = FontFamily.Serif,
                fontSize = 17.5.sp,
                fontWeight = FontWeight.Bold,
                lineHeight = 26.sp,
                color = EinkPalette.Ink,
            )
            if (examples.isNotBlank()) {
                Spacer(Modifier.height(14.dp))
                Text("例句", fontSize = 11.5.sp, fontWeight = FontWeight.Black, color = EinkPalette.InkMuted)
                Spacer(Modifier.height(5.dp))
                StyleAExampleBlock(examples)
            }
        }
    }
}

@Composable
private fun StyleAExampleBlock(text: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min),
    ) {
        Box(
            modifier = Modifier
                .width(2.5.dp)
                .fillMaxHeight()
                .background(EinkPalette.Ink),
        )
        Text(
            text = text,
            fontSize = EinkType.Secondary,
            lineHeight = 21.sp,
            color = EinkPalette.Ink,
            modifier = Modifier
                .weight(1f)
                .padding(start = 10.dp),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SpellingView(
    meaning: String,
    target: String,
    isJapanese: Boolean,
    useTiles: Boolean,
    isCorrecting: Boolean,
    tiles: List<String>,
    input: String,
    feedback: String?,
    modifier: Modifier = Modifier,
    onInputChange: (String) -> Unit,
    onHint: () -> Unit,
    onSubmit: () -> Unit,
) {
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    var pickedIndices by remember(target, isCorrecting, useTiles, tiles) { mutableStateOf(emptyList<Int>()) }

    LaunchedEffect(input) {
        if (input.isEmpty() && pickedIndices.isNotEmpty()) {
            pickedIndices = emptyList()
        }
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 14.dp),
        ) {
            Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                Box(modifier = Modifier.width(2.5.dp).fillMaxHeight().background(EinkPalette.Ink))
                Column(modifier = Modifier.weight(1f).padding(start = 10.dp)) {
                    Text(
                        text = when {
                            isCorrecting -> "照答案重新拼写"
                            isJapanese -> "写出假名读音"
                            else -> "拼出英文单词"
                        },
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Black,
                        color = EinkPalette.InkMuted,
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = meaning,
                        fontFamily = FontFamily.Serif,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        lineHeight = 25.sp,
                        color = EinkPalette.Ink,
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            if (useTiles) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 46.dp)
                        .clip(EinkShapes.Button)
                        .background(EinkPalette.Paper)
                        .border(1.5.dp, EinkPalette.Ink, EinkShapes.Button)
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (pickedIndices.isEmpty()) {
                        Text(
                            text = "点击下方拼块作答",
                            fontSize = EinkType.Secondary,
                            color = EinkPalette.InkMuted,
                            modifier = Modifier.weight(1f).padding(horizontal = 4.dp),
                        )
                    } else {
                        FlowRow(
                            modifier = Modifier.weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            pickedIndices.forEachIndexed { pos, tileIdx ->
                                val ch = tiles.getOrNull(tileIdx).orEmpty()
                                Text(
                                    text = ch,
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = EinkPalette.Ink,
                                    modifier = Modifier
                                        .clip(EinkShapes.Button)
                                        .background(EinkPalette.PureWhite)
                                        .border(1.5.dp, EinkPalette.Ink, EinkShapes.Button)
                                        .einkClickable {
                                            val next = pickedIndices.toMutableList().apply { removeAt(pos) }
                                            pickedIndices = next
                                            onInputChange(next.joinToString("") { tiles.getOrNull(it).orEmpty() })
                                        }
                                        .padding(horizontal = 9.dp, vertical = 3.dp),
                                )
                            }
                        }
                    }
                    EinkBackspaceIconButton {
                        if (pickedIndices.isNotEmpty()) {
                            val next = pickedIndices.dropLast(1)
                            pickedIndices = next
                            onInputChange(next.joinToString("") { tiles.getOrNull(it).orEmpty() })
                        } else if (input.isNotEmpty()) {
                            onInputChange(input.dropLast(1))
                        }
                    }
                }

                if (feedback != null) {
                    Spacer(Modifier.height(10.dp))
                    StyleAExampleBlock(feedback)
                }

                Spacer(Modifier.height(14.dp))
                Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    tiles.indices.toList().chunked(4).forEach { rowIndices ->
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                            rowIndices.forEach { tileIdx ->
                                val picked = tileIdx in pickedIndices
                                val ch = tiles[tileIdx]
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(EinkShapes.Button)
                                        .border(1.5.dp, if (picked) EinkPalette.InkMuted else EinkPalette.Ink, EinkShapes.Button)
                                        .background(EinkPalette.PureWhite)
                                        .then(
                                            if (picked) Modifier else Modifier.einkClickable {
                                                val next = pickedIndices + tileIdx
                                                pickedIndices = next
                                                onInputChange(next.joinToString("") { tiles.getOrNull(it).orEmpty() })
                                            },
                                        )
                                        .padding(vertical = 10.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = if (picked) "·" else ch,
                                        fontSize = 17.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (picked) EinkPalette.InkMuted else EinkPalette.Ink,
                                    )
                                }
                            }
                            repeat(4 - rowIndices.size) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BasicTextField(
                        value = input,
                        onValueChange = onInputChange,
                        singleLine = true,
                        textStyle = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.Bold, color = EinkPalette.Ink),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = {
                            keyboardController?.hide()
                            focusManager.clearFocus()
                            onSubmit()
                        }),
                        cursorBrush = SolidColor(EinkPalette.Ink),
                        modifier = Modifier
                            .weight(1f)
                            .clip(EinkShapes.Button)
                            .border(1.5.dp, EinkPalette.Ink, EinkShapes.Button)
                            .background(EinkPalette.PureWhite)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                    )
                    EinkHideKeyboardIconButton(size = 44.dp) {
                        keyboardController?.hide()
                        focusManager.clearFocus()
                    }
                }

                if (feedback != null) {
                    Spacer(Modifier.height(12.dp))
                    StyleAExampleBlock(feedback)
                }
            }
        }

        HorizontalDivider(thickness = 2.dp, color = EinkPalette.Ink)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min),
        ) {
            val hintSource = remember { MutableInteractionSource() }
            val hintPressed by hintSource.collectIsPressedAsState()
            Box(
                modifier = Modifier
                    .weight(1f)
                    .background(if (hintPressed) EinkPalette.Ink else EinkPalette.PureWhite)
                    .clickable(interactionSource = hintSource, indication = null, onClick = onHint)
                    .padding(vertical = 13.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "看提示",
                    fontSize = EinkType.Action,
                    fontWeight = FontWeight.ExtraBold,
                    color = if (hintPressed) EinkPalette.PureWhite else EinkPalette.Ink,
                )
            }
            VerticalDivider(thickness = 1.5.dp, color = EinkPalette.Ink, modifier = Modifier.fillMaxHeight())
            val submitSource = remember { MutableInteractionSource() }
            val submitPressed by submitSource.collectIsPressedAsState()
            Box(
                modifier = Modifier
                    .weight(1.35f)
                    .background(if (submitPressed) EinkPalette.PureWhite else EinkPalette.Ink)
                    .clickable(interactionSource = submitSource, indication = null) {
                        keyboardController?.hide()
                        focusManager.clearFocus()
                        onSubmit()
                    }
                    .padding(vertical = 13.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "检查",
                    fontSize = EinkType.Action,
                    fontWeight = FontWeight.ExtraBold,
                    color = if (submitPressed) EinkPalette.Ink else EinkPalette.PureWhite,
                )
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

@Preview(showBackground = true, widthDp = 360, heightDp = 640, name = "学习页背面 Style B×A")
@Composable
private fun StudyBackPreview() {
    Column(modifier = Modifier.fillMaxSize().background(EinkPalette.Paper)) {
        EinkTopBar(title = "Kaishi 1.5k", bg = EinkPalette.Paper, left = { Text("← 词库", fontSize = EinkType.Secondary, fontWeight = FontWeight.Bold) }, right = { Text("12 / 41", fontSize = EinkType.Secondary, fontWeight = FontWeight.ExtraBold) })
        Column(modifier = Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 6.dp)) {
            EinkIndexCard(
                modifier = Modifier.weight(1f),
                headerLeft = { EinkHole(); Text("复习 · 剩 19", fontSize = 12.sp, fontWeight = FontWeight.Bold) },
            ) {
                RecognitionBackView(
                    card = Card("1", "d1", "町民", "ちょうみん\n\n镇上的居民，城镇居民\n\n町民の協力で祭りが成功した。\n在镇上居民的协助下，祭典取得了成功。", starred = true),
                    bg = EinkPalette.Paper,
                    modifier = Modifier.weight(1f),
                    onPlay = {},
                    onToggleStar = {},
                )
                RatingBar(
                    intervals = listOf(
                        Triple(Rating.AGAIN, "不认识", "10分钟"),
                        Triple(Rating.HARD, "模糊", "1天"),
                        Triple(Rating.GOOD, "认识", "4天"),
                    ),
                    onRate = {},
                )
            }
        }
    }
}

@Preview(showBackground = true, widthDp = 360, heightDp = 640, name = "学习页正面 Style B×A")
@Composable
private fun StudyFrontPreview() {
    Column(modifier = Modifier.fillMaxSize().background(EinkPalette.Paper)) {
        EinkTopBar(title = "Kaishi 1.5k", bg = EinkPalette.Paper, left = { Text("← 词库", fontSize = EinkType.Secondary, fontWeight = FontWeight.Bold) }, right = { Text("12 / 41", fontSize = EinkType.Secondary, fontWeight = FontWeight.ExtraBold) })
        Column(modifier = Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 6.dp)) {
            EinkIndexCard(
                modifier = Modifier.weight(1f),
                headerLeft = { EinkHole(); Text("复习 · 剩 19", fontSize = 12.sp, fontWeight = FontWeight.Bold) },
            ) {
                RecognitionFrontView(
                    card = Card("1", "d1", "町民", "ちょうみん"),
                    modifier = Modifier.weight(1f),
                    onPlay = {},
                    onToggleStar = {},
                    onReveal = {},
                )
                CardFooterRevealButton(text = "显示答案", onClick = {})
            }
        }
    }
}
