package com.liangye.inkmemo.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.kompakt.flashcards.core.Card
import app.kompakt.flashcards.core.Deck
import app.kompakt.flashcards.core.Fsrs
import app.kompakt.flashcards.core.LibraryData
import app.kompakt.flashcards.core.ReviewState
import app.kompakt.flashcards.core.cardsOf
import app.kompakt.flashcards.core.newCardsStudiedOn
import app.kompakt.flashcards.core.nextDue
import app.kompakt.flashcards.core.remainingNewCards
import app.kompakt.flashcards.core.sessionNewLimit
import app.kompakt.flashcards.core.studyDay
import app.kompakt.flashcards.core.studyTasks
import app.kompakt.flashcards.core.todayStudied
import com.liangye.inkmemo.data.InkMemoSettings

@Composable
fun LibraryScreen(
    library: LibraryData,
    settings: InkMemoSettings,
    now: Long,
    onOpenDeck: (String) -> Unit,
    onStartStudy: (String) -> Unit,
    onSelectTab: (MainTab) -> Unit,
    onImport: () -> Unit,
    onSync: () -> Unit,
    syncBusy: Boolean = false,
    syncMessage: String? = null,
    statusMessage: String? = null,
) {
    val bg = EinkPalette.background(settings.pureWhiteBg)
    val day = studyDay(now)
    val studiedToday = library.todayStudied(day)
    val totalToday = studiedToday.learned.size + studiedToday.reviewed.size
    val allIds = library.decks.map { it.id }.toSet()
    val totalDue = library.cards.count { it.deckId in allIds && !it.review.isNew && it.review.due <= now }
    val mastered = library.cards.count { it.review.reps > 0 && !it.review.relearning }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(bg),
    ) {
        EinkTopBar(
            title = "墨记 InkMemo",
            bg = bg,
            right = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    EinkActionChip(label = "导入文件", onClick = onImport)
                    EinkActionChip(label = if (syncBusy) "同步中…" else "同步", enabled = !syncBusy, onClick = onSync)
                }
            },
        )

        if (syncMessage != null || statusMessage != null) {
            Text(listOfNotNull(syncMessage, statusMessage).joinToString("\n"), fontSize = EinkType.Secondary, color = EinkPalette.Ink, modifier = Modifier.padding(14.dp))
            HorizontalDivider(color = EinkPalette.LineLight)
        }

        Row(modifier = Modifier.fillMaxWidth().height(androidx.compose.foundation.layout.IntrinsicSize.Min)) {
            EinkStatCell(label = "今日已学", value = "$totalToday")
            EinkStatCell(label = "待复习", value = "$totalDue")
            EinkStatCell(label = "已学卡片", value = "$mastered", showRightBorder = false)
        }
        HorizontalDivider(thickness = 1.5.dp, color = EinkPalette.Ink)

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("牌组 · ${library.decks.size}", fontSize = EinkType.Secondary, fontWeight = FontWeight.ExtraBold, color = EinkPalette.InkMuted)
            Text("先复习后新学", fontSize = EinkType.Secondary, color = EinkPalette.InkMuted)
        }
        HorizontalDivider(thickness = 1.dp, color = EinkPalette.LineLight)

        LazyColumn(modifier = Modifier.weight(1f)) {
            items(library.decks, key = { it.id }) { deck ->
                val ids = setOf(deck.id)
                val deckLimit = settings.dailyNewLimitFor(deck.id)
                val newLimit = library.sessionNewLimit(day, ids, settings::dailyNewLimitFor)
                val tasks = library.studyTasks(ids, now, newLimit, shuffle = false)
                val studiedNew = library.newCardsStudiedOn(day, ids)
                val newRemaining = library.remainingNewCards(deckLimit, day, ids)
                val goalReached = deckLimit > 0 && newRemaining == 0
                val dueCount = library.cards.count { it.deckId == deck.id && !it.review.isNew && it.review.due <= now }
                val spellDue = if (deck.spellEnabled) library.cards.count { it.deckId == deck.id && it.spellReview != null && it.spellReview!!.due <= now } else 0
                val todayDone = goalReached && dueCount == 0 && spellDue == 0
                val next = library.nextDue(ids, now)

                val subText = buildString {
                    if (deckLimit > 0) append("今日新学 $studiedNew/$deckLimit") else append("共 ${library.cardsOf(deck.id).size} 词")
                    if (dueCount > 0) append(" · 复习 $dueCount")
                    if (spellDue > 0) append(" · 默写 $spellDue")
                    if (todayDone) {
                        append(" · 今日已完成 ✓")
                        if (next != null) {
                            append(if (next <= now) " · 可以开始复习" else " · ${Fsrs.formatInterval(next - now)}后复习")
                        }
                    }
                }
                val ctaLabel = when {
                    todayDone && tasks.isNotEmpty() -> "加学 ${tasks.size}"
                    todayDone -> "已完成 ✓"
                    tasks.isNotEmpty() && (studiedNew > 0 || dueCount > 0) -> "继续 · ${tasks.size}"
                    tasks.isNotEmpty() -> "开始 · ${tasks.size}"
                    else -> "暂无"
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .einkClickable { onOpenDeck(deck.id) }
                        .padding(horizontal = 14.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = deck.name,
                            fontFamily = FontFamily.Serif,
                            fontSize = 16.5.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = EinkPalette.Ink,
                        )
                        Text(
                            text = subText,
                            fontSize = EinkType.Secondary,
                            color = EinkPalette.InkSub,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    EinkActionChip(
                        label = ctaLabel,
                        solid = tasks.isNotEmpty() && !todayDone,
                        onClick = { if (tasks.isNotEmpty()) onStartStudy(deck.id) else onOpenDeck(deck.id) },
                    )
                }
                HorizontalDivider(thickness = 1.dp, color = EinkPalette.Ink)
            }
        }

        EinkBottomNav(current = MainTab.LIBRARY, bg = bg, onSelect = onSelectTab)
    }
}

@Preview(showBackground = true, widthDp = 360, heightDp = 640, name = "词库首页")
@Composable
private fun LibraryScreenPreview() {
    val lib = LibraryData(
        decks = listOf(
            Deck("d1", null, "Kaishi 1.5k 中文版", 0, spellEnabled = true),
            Deck("d2", null, "IELTS 核心词汇 3611", 1, spellEnabled = true),
        ),
        cards = listOf(
            Card("1", "d1", "町民", "ちょうみん", ReviewState(due = 100L, reps = 2)),
            Card("2", "d1", "準備", "じゅんび"),
            Card("3", "d2", "resilient", "有韧性的", ReviewState(due = 9999999999999L, reps = 3)),
        ),
    )
    LibraryScreen(
        library = lib,
        settings = InkMemoSettings(),
        now = 1000L,
        onOpenDeck = {},
        onStartStudy = {},
        onSelectTab = {},
        onImport = {},
        onSync = {},
    )
}
