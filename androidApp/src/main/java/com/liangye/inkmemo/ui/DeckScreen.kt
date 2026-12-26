package com.liangye.inkmemo.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.kompakt.flashcards.core.Card
import app.kompakt.flashcards.core.Deck
import app.kompakt.flashcards.core.Fsrs
import app.kompakt.flashcards.core.LibraryData
import app.kompakt.flashcards.core.PracticeFilter
import app.kompakt.flashcards.core.RichText
import app.kompakt.flashcards.core.cardsOf
import app.kompakt.flashcards.core.learnedCards
import app.kompakt.flashcards.core.isLearned
import kotlin.random.Random
import app.kompakt.flashcards.core.deleteDeck
import app.kompakt.flashcards.core.deck
import app.kompakt.flashcards.core.folderPath
import app.kompakt.flashcards.core.moveDeck
import app.kompakt.flashcards.core.nameTakenInFolder
import app.kompakt.flashcards.core.resetDeck
import app.kompakt.flashcards.core.newCardsStudiedOn
import app.kompakt.flashcards.core.practiceCards
import app.kompakt.flashcards.core.sessionNewLimit
import app.kompakt.flashcards.core.studyDay
import app.kompakt.flashcards.core.studySummaries
import com.liangye.inkmemo.data.InkMemoSettings
import com.liangye.inkmemo.data.LibraryExport
import com.liangye.inkmemo.OperationStatus

private enum class DeckDetailPanel { ACTIONS, RENAME, DELETE, MOVE, RESET }

@Composable
internal fun DeckScreen(
    deck: Deck,
    library: LibraryData,
    settings: InkMemoSettings,
    now: Long,
    onBack: () -> Unit,
    onStartStudy: () -> Unit,
    onStartSpellingPractice: () -> Unit,
    onStartPractice: (Set<PracticeFilter>) -> Unit,
    onToggleSpell: () -> Unit,
    onChangeDailyLimit: (Int) -> Unit,
    onUpdateLibrary: ((LibraryData) -> LibraryData) -> Unit,
    onExportSelection: (String, LibraryExport) -> Unit = { _, _ -> },
    exportStatus: OperationStatus = OperationStatus(),
) {
    val bg = EinkPalette.background(settings.pureWhiteBg)
    val ids = setOf(deck.id)
    val day = studyDay(now)
    val cards = remember(library.cards, deck.id) { library.cardsOf(deck.id) }
    val summaries = remember(cards, deck, now) { library.copy(cards = cards, decks = listOf(deck)).studySummaries(now) }
    val deckLimit = settings.dailyNewLimitFor(deck.id)
    val newLimit = library.sessionNewLimit(day, ids, settings::dailyNewLimitFor)
    val summary = summaries.getValue(deck.id)
    val taskCount = summary.tasks(newLimit)
    val studiedNew = library.newCardsStudiedOn(day, ids)
    val dueCount = summary.due
    val learnedCount = cards.count { it.isLearned }
    var showLearned by rememberSaveable(deck.id) { mutableStateOf(false) }
    val next = summary.next
    var showBrowse by rememberSaveable(deck.id) { mutableStateOf(false) }
    var addingCard by rememberSaveable(deck.id) { mutableStateOf(false) }
    var editingCardId by rememberSaveable(deck.id) { mutableStateOf<String?>(null) }
    var deckPanel by rememberSaveable(deck.id) { mutableStateOf<DeckDetailPanel?>(null) }
    var choosingPractice by rememberSaveable(deck.id) { mutableStateOf(false) }
    var moveError by rememberSaveable(deck.id) { mutableStateOf<String?>(null) }
    val editingCard = cards.firstOrNull { it.id == editingCardId }
    if (showLearned) {
        var seed by rememberSaveable { mutableStateOf<Int?>(null) }
        var reviewId by rememberSaveable { mutableStateOf<String?>(null) }
        val words = remember(cards, seed) {
            val recent = cards.learnedCards()
            seed?.let { recent.shuffled(Random(it)) } ?: recent
        }
        val playback = rememberCardPlayback()
        BackHandler { showLearned = false }
        words.firstOrNull { it.id == reviewId }?.let {
            CardReviewDialog(it, library, bg, playback, onUpdateLibrary, { reviewId = null })
        }
        Column(Modifier.fillMaxSize().background(bg)) {
            EinkTopBar(
                title = "已学单词 ($learnedCount)",
                bg = bg,
                left = { EinkActionChip(label = "返回") { showLearned = false } },
                right = {
                    if (words.size > 1) {
                        EinkActionChip(label = "打乱") { seed = Random.nextInt() }
                    }
                },
            )
            if (words.isEmpty()) {
                Text("这个牌组还没有已学单词", Modifier.padding(16.dp), color = EinkPalette.Ink)
            }
            androidx.compose.runtime.key(seed) {
                LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(words, key = { it.id }) { card ->
                        FlatWordCard(
                            title = RichText.plain(card.front),
                            subtitle = RichText.plain(card.back).lineSequence().firstOrNull().orEmpty(),
                            onPlay = { playback?.play(card, reportUnavailable = true) },
                            onClick = { reviewId = card.id },
                        )
                    }
                }
            }
        }
        return
    }
    BackHandler(showBrowse) { showBrowse = false }

    if (choosingPractice) {
        EinkDialog("自由练习", bg, { choosingPractice = false }) {
            Text("练习结果不计入复习排期或今日新学。", fontSize = EinkType.Secondary, color = EinkPalette.Ink)
            val choices = listOf(
                "全部" to emptySet(),
                "到期" to setOf(PracticeFilter.DUE),
                "新词" to setOf(PracticeFilter.NEW),
                "已收藏" to setOf(PracticeFilter.STARRED),
            )
            choices.forEach { (label, filters) ->
                val count = library.practiceCards(ids, filters, now).size
                EinkBlockButton(label, trailing = "$count 张", enabled = count > 0) {
                    choosingPractice = false
                    onStartPractice(filters)
                }
            }
            EinkBlockButton("取消") { choosingPractice = false }
        }
    }

    if (addingCard || editingCard != null) {
        CardEditor(bg, deck.id, editingCard, onUpdateLibrary, onDismiss = {
            addingCard = false
            editingCardId = null
        }, library = library)
    }

    when (deckPanel) {
        DeckDetailPanel.ACTIONS -> EinkDialog(deck.name, bg, { deckPanel = null }) {
            EinkBlockButton("新建卡片") { deckPanel = null; addingCard = true }
            EinkBlockButton("学习中默写", trailing = if (deck.spellEnabled) "已开启" else "已关闭") { onToggleSpell() }
            EinkBlockButton("重命名牌组") { deckPanel = DeckDetailPanel.RENAME }
            EinkBlockButton("移动到文件夹") { moveError = null; deckPanel = DeckDetailPanel.MOVE }
            EinkBlockButton("重置学习进度", enabled = cards.isNotEmpty()) { deckPanel = DeckDetailPanel.RESET }
            EinkBlockButton("导出 TXT", enabled = !exportStatus.busy) {
                deckPanel = null
                onExportSelection(deck.id, LibraryExport.DECK_TEXT)
            }
            EinkBlockButton("导出 ZIP", enabled = !exportStatus.busy) {
                deckPanel = null
                onExportSelection(deck.id, LibraryExport.DECK_ZIP)
            }
            EinkBlockButton("删除牌组") { deckPanel = DeckDetailPanel.DELETE }
            EinkBlockButton("取消", onClick = { deckPanel = null })
        }
        DeckDetailPanel.RENAME -> DeckEditor(bg, deck, onUpdateLibrary, { deckPanel = null }, onCreated = {})
        DeckDetailPanel.DELETE -> ConfirmDelete("删除牌组", "确定删除「${deck.name}」及其中 ${cards.size} 张卡片和学习进度？", bg, { deckPanel = null }) {
            onUpdateLibrary { it.deleteDeck(deck.id) }
            deckPanel = null
            onBack()
        }
        DeckDetailPanel.MOVE -> EinkDialog("移动牌组", bg, { deckPanel = null }) {
            val destinations = listOf(null) + library.folders.sortedBy { library.folderPath(it.id) }.map { it.id }
            destinations.filterNot { it == deck.folderId }.forEach { destination ->
                val label = destination?.let(library::folderPath) ?: "词库根目录"
                EinkBlockButton(label, enabled = !library.nameTakenInFolder(destination, deck.name, deck.id)) {
                    runCatching {
                        onUpdateLibrary { current ->
                            val currentDeck = requireNotNull(current.deck(deck.id)) { "牌组已删除。" }
                            require(destination == null || current.folders.any { it.id == destination }) { "目标文件夹已删除。" }
                            require(!current.nameTakenInFolder(destination, currentDeck.name, deck.id)) { "目标位置已有同名项目。" }
                            current.moveDeck(deck.id, destination, System.currentTimeMillis())
                        }
                    }.onSuccess { deckPanel = null }.onFailure { moveError = it.message ?: "无法移动牌组。" }
                }
            }
            moveError?.let { Text(it, color = EinkPalette.Ink, fontSize = EinkType.Secondary) }
            EinkBlockButton("取消") { deckPanel = null }
        }
        DeckDetailPanel.RESET -> EinkDialog("重置学习进度", bg, { deckPanel = null }) {
            Text("清除「${deck.name}」的认词和默写进度？卡片和收藏会保留。", color = EinkPalette.Ink, fontSize = EinkType.Body)
            EinkBlockButton("确认重置", solid = true) {
                onUpdateLibrary { it.resetDeck(deck.id, System.currentTimeMillis()) }
                deckPanel = null
            }
            EinkBlockButton("取消") { deckPanel = null }
        }
        null -> Unit
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(bg),
    ) {
        EinkTopBar(
            title = if (showBrowse) "全部卡片 (${cards.size})" else "牌组详情",
            bg = bg,
            left = {
                Text(
                    text = "← 返回",
                    fontSize = EinkType.Secondary,
                    fontWeight = FontWeight.Bold,
                    color = EinkPalette.Ink,
                    modifier = Modifier.einkClickable { if (showBrowse) showBrowse = false else onBack() },
                )
            },
            right = {
                if (showBrowse) {
                    EinkActionChip(label = "新建卡片") { addingCard = true }
                } else {
                    Text(
                        text = "⋯",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Black,
                        color = EinkPalette.Ink,
                        modifier = Modifier.einkClickable { deckPanel = DeckDetailPanel.ACTIONS }.padding(horizontal = 4.dp),
                    )
                }
            },
        )
        exportStatus.message?.let {
            Text(it, color = EinkPalette.Ink, fontSize = EinkType.Secondary, modifier = Modifier.padding(12.dp))
        }

        if (showBrowse) {
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(cards, key = { it.id }) { card ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(EinkShapes.SubCard)
                            .border(1.5.dp, EinkPalette.Ink, EinkShapes.SubCard)
                            .background(EinkPalette.PureWhite)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = RichText.plain(card.front),
                                fontSize = EinkType.Body,
                                fontWeight = FontWeight.Bold,
                                color = EinkPalette.Ink,
                            )
                            Text(
                                text = RichText.plain(card.back).replace('\n', ' '),
                                fontSize = EinkType.Secondary,
                                color = EinkPalette.InkSub,
                                maxLines = 2,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                        EinkActionChip(label = "编辑") { editingCardId = card.id }
                    }
                }
            }
            return@Column
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val nextLabel = when {
                next == null -> "暂无后续复习"
                next <= now -> "可以开始复习"
                else -> "${Fsrs.formatInterval(next - now)}后复习"
            }
            EinkIndexCard(
                headerLeft = {
                    EinkHole()
                    Text("DECK INDEX", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = EinkPalette.Ink)
                },
                headerRight = {
                    Text("${cards.size} 词", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = EinkPalette.Ink)
                },
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(
                        text = deck.name,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = EinkPalette.Ink,
                    )
                    Spacer(Modifier.height(6.dp))
                    val spellDue = summary.spelling
                    Text(
                        text = "已学 $learnedCount · 待复习 $dueCount${if (spellDue > 0) " · 默写 $spellDue" else ""}\n今日新学 $studiedNew/${if (deckLimit == 0) "不限" else deckLimit} · $nextLabel",
                        fontSize = EinkType.Secondary,
                        lineHeight = 20.sp,
                        color = EinkPalette.InkSub,
                    )
                }
            }

            EinkBlockButton(
                text = if (taskCount > 0) "继续学习" else "暂无待学任务",
                trailing = if (taskCount > 0) "$taskCount 项 →" else null,
                solid = taskCount > 0,
                onClick = { if (taskCount > 0) onStartStudy() },
            )
            EinkBlockButton("已学单词", trailing = "$learnedCount 词 →") { showLearned = true }
            EinkBlockButton(
                text = "拼写自测",
                trailing = "自由默写 →",
                onClick = onStartSpellingPractice,
            )
            EinkBlockButton("自由练习", trailing = "筛选 →", enabled = cards.isNotEmpty()) {
                choosingPractice = true
            }

            EinkIndexCard(
                borderWidth = 1.5.dp,
                headerLeft = { Text("牌组选项", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = EinkPalette.Ink) },
                headerRight = { Text("OPTIONS", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = EinkPalette.InkMuted) },
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("每日新卡目标", fontSize = EinkType.Body, fontWeight = FontWeight.Bold, color = EinkPalette.Ink)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        EinkActionChip(label = "−5", onClick = { onChangeDailyLimit((deckLimit - 5).coerceAtLeast(0)) })
                        Text(if (deckLimit == 0) "不限" else "$deckLimit 张", fontSize = EinkType.Secondary, fontWeight = FontWeight.Bold, color = EinkPalette.Ink)
                        EinkActionChip(label = "+5", onClick = { onChangeDailyLimit(deckLimit + 5) })
                    }
                }
                EinkDashedDivider()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .einkClickable { showBrowse = true }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("浏览全部卡片", fontSize = EinkType.Body, fontWeight = FontWeight.Bold, color = EinkPalette.Ink)
                    Text("${cards.size} →", fontSize = EinkType.Secondary, fontWeight = FontWeight.Bold, color = EinkPalette.Ink)
                }
            }
        }
    }
}

@Preview(showBackground = true, widthDp = 360, heightDp = 640, name = "牌组详情")
@Composable
private fun DeckScreenPreview() {
    val deck = Deck("d1", null, "Kaishi 1.5k 中文版", 0, spellEnabled = true)
    val lib = LibraryData(
        decks = listOf(deck),
        cards = listOf(Card("1", "d1", "町民", "ちょうみん · 镇上的居民")),
    )
    DeckScreen(
        deck = deck,
        library = lib,
        settings = InkMemoSettings(),
        now = 1000L,
        onBack = {},
        onStartStudy = {},
        onStartSpellingPractice = {},
        onStartPractice = {},
        onToggleSpell = {},
        onChangeDailyLimit = {},
        onUpdateLibrary = {},
    )
}
