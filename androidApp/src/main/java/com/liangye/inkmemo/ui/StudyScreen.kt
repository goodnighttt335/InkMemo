package com.liangye.inkmemo.ui

import android.widget.Toast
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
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
import app.kompakt.flashcards.core.sessionNewLimit
import app.kompakt.flashcards.core.spellPrompt
import app.kompakt.flashcards.core.studyDay
import app.kompakt.flashcards.core.studyTasks
import app.kompakt.flashcards.core.toggleStar
import com.liangye.inkmemo.data.InkMemoSettings
import com.liangye.inkmemo.data.OfflineCardPlayback

data class StudyKeyCallbacks(
    val onPrimary: () -> Unit,
    val onAgain: () -> Unit,
)

private enum class CardPanel { ACTIONS, NEW, EDIT }

@Composable
fun StudyScreen(
    deckId: String,
    deckName: String,
    spellingOnly: Boolean,
    library: LibraryData,
    settings: InkMemoSettings,
    onUpdateLibrary: ((LibraryData) -> LibraryData) -> Unit,
    onRegisterKeyHandler: (StudyKeyCallbacks?) -> Unit,
    onExit: () -> Unit,
) {
    val bg = EinkPalette.background(settings.pureWhiteBg)
    val initialQueue = remember(deckId, spellingOnly) {
        val now = System.currentTimeMillis()
        val ids = setOf(deckId)
        if (spellingOnly) {
            library.cardsOf(deckId)
                .filter { it.spellPrompt() != null }
                .let { if (settings.shuffle) it.shuffled() else it }
                .map { StudyTask(it.id, StudyKind.SPELLING) }
        } else {
            val limit = library.sessionNewLimit(studyDay(now), ids, settings::dailyNewLimitFor)
            library.studyTasks(ids, now, limit, shuffle = settings.shuffle)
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

    val renderedSession = session
    val task = renderedSession.queue.firstOrNull()
    val card = task?.let { t -> library.cards.firstOrNull { it.id == t.cardId } }
    val editingCard = library.cards.firstOrNull { editingId != null && it.id == editingId }
    val spellingPrompt = if (task?.kind == StudyKind.SPELLING) card?.spellPrompt() else null
    val totalInitial = remember(initialQueue) { initialQueue.size.coerceAtLeast(1) }
    val doneCount = session.section.total
    val fsrs = remember { Fsrs() }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val preview = LocalInspectionMode.current
    val playback = remember(context, scope, preview) {
        if (preview) null else OfflineCardPlayback(context, scope) {
            Toast.makeText(context, it, Toast.LENGTH_LONG).show()
        }
    }
    DisposableEffect(playback) {
        onDispose { playback?.close() }
    }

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
            EinkBlockButton("新建卡片") { cardPanel = CardPanel.NEW }
            if (card != null) {
                EinkBlockButton("编辑当前卡片") {
                    editingId = card.id
                    cardPanel = CardPanel.EDIT
                }
            }
            EinkBlockButton("取消", onClick = ::closeCardPanel)
        }
        CardPanel.NEW -> CardEditor(bg, deckId, null, onUpdateLibrary, ::closeCardPanel)
        CardPanel.EDIT -> editingCard?.let { editing ->
            CardEditor(
                bg, deckId, editing, onUpdateLibrary, ::closeCardPanel,
                onEdited = {
                    playback?.stop()
                    resetAnswer()
                },
                onDeleted = { id ->
                    playback?.stop()
                    session = session.copy(
                        queue = session.queue.filterNot { it.cardId == id },
                        attempts = session.attempts.filterKeys { it.cardId != id },
                    )
                    resetAnswer()
                },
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
        if (!spellingOnly) {
            var updatedLib = library
            onUpdateLibrary { lib ->
                val next = lib.applyStudyResult(t, transition.rating, rating, now)
                updatedLib = next
                next
            }
            val after = updatedLib.cards.firstOrNull { it.id == before.id }
            val nextQueue = insertUnlockedTask(transition.session.queue, before, after, now)
            session = transition.session.copy(queue = nextQueue)
        } else {
            session = transition.session
        }
        resetAnswer()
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
                    text = "← 词库",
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
                    Text(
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
                EinkBlockButton(text = "返回词库", solid = true, onClick = onExit)
            }
            return@Column
        }

        val phaseLabel = when {
            task.kind == StudyKind.SPELLING && isCorrecting -> "默写纠错 · 请照答案重拼"
            task.kind == StudyKind.SPELLING -> "默写练习"
            card.review.relearning -> "重学旧词"
            card.review.isNew -> "今日新词"
            else -> "复习旧词"
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "$phaseLabel · 剩余 ${session.queue.size}",
                fontSize = EinkType.Secondary,
                color = EinkPalette.InkSub,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = if (card.starred) "★ 已收藏" else "☆ 收藏",
                fontSize = EinkType.Secondary,
                fontWeight = FontWeight.Bold,
                color = EinkPalette.Ink,
                modifier = Modifier.einkClickable { onUpdateLibrary { it.toggleStar(card.id) } },
            )
            Text(
                text = "🔊 朗读",
                fontSize = EinkType.Secondary,
                fontWeight = FontWeight.Bold,
                color = EinkPalette.Ink,
                modifier = Modifier.einkClickable { playback?.play(card, reportUnavailable = true) },
            )
        }
        HorizontalDivider(thickness = 1.dp, color = EinkPalette.Ink)

        if (task.kind == StudyKind.RECOGNITION) {
            if (!revealed) {
                RecognitionFrontView(
                    card = card,
                    modifier = Modifier.weight(1f),
                    onReveal = ::revealRecognition,
                )
                HorizontalDivider(thickness = 2.dp, color = EinkPalette.Ink)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(EinkPalette.Ink)
                        .einkClickable(onClick = ::revealRecognition)
                        .padding(vertical = 16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("显示答案", fontSize = EinkType.Action, fontWeight = FontWeight.ExtraBold, letterSpacing = 2.sp, color = EinkPalette.PureWhite)
                }
            } else {
                val now = System.currentTimeMillis()
                RecognitionBackView(
                    card = card,
                    modifier = Modifier.weight(1f),
                )
                HorizontalDivider(thickness = 2.dp, color = EinkPalette.Ink)
                RatingBar(
                    intervals = listOf(Rating.AGAIN to "重来", Rating.HARD to "困难", Rating.GOOD to "记得", Rating.EASY to "很熟").map { (r, label) ->
                        val preview = fsrs.next(card.review, r, now)
                        Triple(r, label, Fsrs.formatInterval((preview.due - now).coerceAtLeast(60_000L)))
                    },
                    bg = bg,
                    onRate = ::rateRecognition,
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
                        if (isSpellCorrect(spellInput, target)) {
                            if (settings.autoPronounce) playback?.play(card)
                            if (isCorrecting) {
                                val res = session.spellingCorrected()
                                val committedRating = res.rating
                                if (!spellingOnly && committedRating != null) {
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
                                if (!spellingOnly && committedRating != null) {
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
    bg: Color,
    onRate: (Rating) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(bg)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        intervals.forEach { (r, label, interval) ->
            Column(
                modifier = Modifier
                    .weight(1f)
                    .border(1.5.dp, EinkPalette.Ink)
                    .background(EinkPalette.PureWhite)
                    .einkClickable { onRate(r) }
                    .padding(vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(label, fontSize = EinkType.Action, fontWeight = FontWeight.ExtraBold, color = EinkPalette.Ink)
                Text(interval, fontSize = 11.5.sp, color = EinkPalette.InkMuted)
            }
        }
    }
}

@Composable
private fun RecognitionBackView(
    card: Card,
    modifier: Modifier = Modifier,
) {
    val parsedEn = remember(card.id) { card.englishContent() }
    val jpReading = remember(card.id) { if (parsedEn == null) card.japaneseReading() else null }
    val backBlocks = remember(card.id) {
        RichText.plain(card.back).trim().split(Regex("\n\\s*\n")).map { it.trim() }.filter { it.isNotEmpty() }
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 20.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = RichText.plain(card.front),
                    fontFamily = FontFamily.Serif,
                    fontSize = 32.sp,
                    fontWeight = FontWeight.Black,
                    color = EinkPalette.Ink,
                )
                val sub = parsedEn?.metadata?.takeIf { it.isNotBlank() } ?: jpReading
                if (!sub.isNullOrBlank()) {
                    Text(sub, fontSize = EinkType.Body, color = EinkPalette.InkSub, modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        HorizontalDivider(thickness = 1.dp, color = EinkPalette.Ink)
        Spacer(Modifier.height(14.dp))

        if (parsedEn != null) {
            Text("释义", fontSize = EinkType.Secondary, fontWeight = FontWeight.ExtraBold, color = EinkPalette.InkMuted)
            Spacer(Modifier.height(4.dp))
            Text(parsedEn.meaning, fontFamily = FontFamily.Serif, fontSize = 17.5.sp, fontWeight = FontWeight.Bold, lineHeight = 27.sp, color = EinkPalette.Ink)
            if (parsedEn.examples.isNotEmpty()) {
                Spacer(Modifier.height(16.dp))
                Text("例句", fontSize = EinkType.Secondary, fontWeight = FontWeight.ExtraBold, color = EinkPalette.InkMuted)
                Spacer(Modifier.height(6.dp))
                QuoteBlock(parsedEn.examples.joinToString("\n\n"))
            }
        } else {
            val contentBlocks = if (jpReading != null && backBlocks.firstOrNull() == jpReading) backBlocks.drop(1) else backBlocks
            val meaning = contentBlocks.firstOrNull() ?: RichText.plain(card.back)
            val examples = contentBlocks.drop(1).joinToString("\n\n")
            Text("释义", fontSize = EinkType.Secondary, fontWeight = FontWeight.ExtraBold, color = EinkPalette.InkMuted)
            Spacer(Modifier.height(4.dp))
            Text(meaning, fontFamily = FontFamily.Serif, fontSize = 17.5.sp, fontWeight = FontWeight.Bold, lineHeight = 27.sp, color = EinkPalette.Ink)
            if (examples.isNotBlank()) {
                Spacer(Modifier.height(16.dp))
                Text("例句", fontSize = EinkType.Secondary, fontWeight = FontWeight.ExtraBold, color = EinkPalette.InkMuted)
                Spacer(Modifier.height(6.dp))
                QuoteBlock(examples)
            }
        }
    }
}

@Composable
private fun QuoteBlock(text: String) {
    Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        Box(modifier = Modifier.width(2.dp).fillMaxHeight().background(EinkPalette.Ink))
        Text(
            text = text,
            fontFamily = FontFamily.Serif,
            fontSize = EinkType.Body,
            lineHeight = 26.sp,
            color = EinkPalette.Ink,
            modifier = Modifier.padding(start = 10.dp),
        )
    }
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
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val len = target.length.coerceAtLeast(input.length)
                    for (i in 0 until len) {
                        val ch = input.getOrNull(i)?.toString().orEmpty()
                        val isCursor = i == input.length
                        Column(
                            modifier = Modifier.width(34.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Box(
                                modifier = Modifier.fillMaxWidth().height(38.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(ch, fontFamily = FontFamily.Serif, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = EinkPalette.Ink)
                            }
                            HorizontalDivider(thickness = if (isCursor) 3.dp else 2.dp, color = EinkPalette.Ink)
                        }
                    }
                }
            } else {
                Column(modifier = Modifier.fillMaxWidth()) {
                    BasicTextField(
                        value = input,
                        onValueChange = onInputChange,
                        singleLine = true,
                        textStyle = TextStyle(fontFamily = FontFamily.Serif, fontSize = 24.sp, fontWeight = FontWeight.Bold, color = EinkPalette.Ink),
                        cursorBrush = SolidColor(EinkPalette.Ink),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp, vertical = 8.dp),
                    )
                    HorizontalDivider(thickness = 2.dp, color = EinkPalette.Ink)
                }
            }

            if (feedback != null) {
                Spacer(Modifier.height(12.dp))
                Text(
                    text = feedback,
                    fontSize = EinkType.Secondary,
                    color = EinkPalette.Ink,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, EinkPalette.Ink)
                        .padding(10.dp),
                )
            }

            if (isJapanese) {
                Spacer(Modifier.height(16.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    tiles.chunked(4).forEach { rowTiles ->
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            rowTiles.forEach { ch ->
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .border(1.5.dp, EinkPalette.Ink)
                                        .einkClickable { onInputChange(input + ch) }
                                        .padding(vertical = 11.dp),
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
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = "✓ 阶段印章",
            fontSize = 12.sp,
            fontWeight = FontWeight.ExtraBold,
            color = EinkPalette.Ink,
            modifier = Modifier
                .border(1.5.dp, EinkPalette.Ink)
                .padding(horizontal = 10.dp, vertical = 4.dp),
        )
        Spacer(Modifier.height(12.dp))
        Text("已完成 ${section.total} 项", fontFamily = FontFamily.Serif, fontSize = 26.sp, fontWeight = FontWeight.Black, color = EinkPalette.Ink)
        Spacer(Modifier.height(4.dp))
        Text("本轮队列还剩 $remaining 项待学习", fontSize = EinkType.Secondary, color = EinkPalette.InkSub)
        Spacer(Modifier.height(18.dp))
        Column(modifier = Modifier.fillMaxWidth().border(1.5.dp, EinkPalette.Ink)) {
            Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                EinkStatCell(label = "首次通过", value = "${section.first}")
                EinkStatCell(label = "纠错回测", value = "${section.retest}", showRightBorder = false)
            }
            HorizontalDivider(thickness = 1.dp, color = EinkPalette.Ink)
            Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                EinkStatCell(label = "待巩固", value = "${section.pending}")
                EinkStatCell(label = "剩余队列", value = "$remaining", showRightBorder = false)
            }
        }
        Spacer(Modifier.height(24.dp))
        EinkBlockButton(text = "继续下一组", trailing = "→", solid = true, onClick = onContinue)
        Spacer(Modifier.height(10.dp))
        EinkBlockButton(text = "先歇一会，返回词库", onClick = onExit)
    }
}

@Preview(showBackground = true, widthDp = 360, heightDp = 640, name = "学习页背面（原型对齐）")
@Composable
private fun StudyBackPreview() {
    Column(modifier = Modifier.fillMaxSize().background(EinkPalette.Paper)) {
        EinkTopBar(title = "Kaishi 1.5k", bg = EinkPalette.Paper, left = { Text("← 词库", fontSize = EinkType.Secondary, fontWeight = FontWeight.Bold) }, right = { Text("12 / 41", fontSize = EinkType.Secondary, fontWeight = FontWeight.ExtraBold) })
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("复习旧词 · 队列剩 19", fontSize = EinkType.Secondary, color = EinkPalette.InkSub)
            Text("☆ 收藏", fontSize = EinkType.Secondary, fontWeight = FontWeight.Bold, color = EinkPalette.Ink)
        }
        HorizontalDivider(thickness = 1.dp, color = EinkPalette.Ink)
        RecognitionBackView(
            card = Card("1", "d1", "町民", "ちょうみん\n\n镇上的居民，城镇居民\n\n町民の協力で祭りが成功した。\n在镇上居民的协助下，祭典取得了成功。"),
            modifier = Modifier.weight(1f),
        )
        HorizontalDivider(thickness = 2.dp, color = EinkPalette.Ink)
        RatingBar(
            intervals = listOf(
                Triple(Rating.AGAIN, "重来", "10分钟"),
                Triple(Rating.HARD, "困难", "1天"),
                Triple(Rating.GOOD, "记得", "4天"),
                Triple(Rating.EASY, "很熟", "9天"),
            ),
            bg = EinkPalette.Paper,
            onRate = {},
        )
    }
}

@Preview(showBackground = true, widthDp = 360, heightDp = 640, name = "学习页正面")
@Composable
private fun StudyFrontPreview() {
    Column(modifier = Modifier.fillMaxSize().background(EinkPalette.Paper)) {
        EinkTopBar(title = "Kaishi 1.5k", bg = EinkPalette.Paper, left = { Text("← 词库", fontSize = EinkType.Secondary, fontWeight = FontWeight.Bold) }, right = { Text("12 / 41", fontSize = EinkType.Secondary, fontWeight = FontWeight.ExtraBold) })
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("复习旧词 · 队列剩 19", fontSize = EinkType.Secondary, color = EinkPalette.InkSub)
            Text("☆ 收藏", fontSize = EinkType.Secondary, fontWeight = FontWeight.Bold, color = EinkPalette.Ink)
        }
        HorizontalDivider(thickness = 1.dp, color = EinkPalette.Ink)
        RecognitionFrontView(
            card = Card("1", "d1", "町民", "ちょうみん"),
            modifier = Modifier.weight(1f),
            onReveal = {},
        )
        HorizontalDivider(thickness = 2.dp, color = EinkPalette.Ink)
        Box(
            modifier = Modifier.fillMaxWidth().background(EinkPalette.Ink).padding(vertical = 16.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text("显示答案", fontSize = EinkType.Action, fontWeight = FontWeight.ExtraBold, letterSpacing = 2.sp, color = EinkPalette.PureWhite)
        }
    }
}
