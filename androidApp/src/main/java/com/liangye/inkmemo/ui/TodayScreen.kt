package com.liangye.inkmemo.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.kompakt.flashcards.core.Card
import app.kompakt.flashcards.core.LibraryData
import app.kompakt.flashcards.core.RichText
import app.kompakt.flashcards.core.studyDay
import app.kompakt.flashcards.core.todayStudied
import com.liangye.inkmemo.data.InkMemoSettings

@Composable
fun TodayScreen(
    library: LibraryData,
    settings: InkMemoSettings,
    now: Long,
    onSelectTab: (MainTab) -> Unit,
) {
    val bg = EinkPalette.background(settings.pureWhiteBg)
    val today = library.todayStudied(studyDay(now))
    var showLearned by remember { mutableStateOf(true) }
    val list = if (showLearned) today.learned else today.reviewed

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(bg),
    ) {
        EinkTopBar(
            title = "今日已学",
            bg = bg,
            right = {
                Text("共 ${today.learned.size + today.reviewed.size} 词", fontSize = EinkType.Secondary, fontWeight = FontWeight.Bold, color = EinkPalette.Ink)
            },
        )

        Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .background(if (showLearned) EinkPalette.Ink else bg)
                    .einkClickable { showLearned = true }
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text("新学 (${today.learned.size})", fontSize = EinkType.Action, fontWeight = FontWeight.Bold, color = if (showLearned) EinkPalette.PureWhite else EinkPalette.Ink)
            }
            Box(modifier = Modifier.width(1.dp).fillMaxHeight().background(EinkPalette.Ink))
            Box(
                modifier = Modifier
                    .weight(1f)
                    .background(if (!showLearned) EinkPalette.Ink else bg)
                    .einkClickable { showLearned = false }
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text("复习 (${today.reviewed.size})", fontSize = EinkType.Action, fontWeight = FontWeight.Bold, color = if (!showLearned) EinkPalette.PureWhite else EinkPalette.Ink)
            }
        }
        HorizontalDivider(thickness = 1.5.dp, color = EinkPalette.Ink)

        if (list.isEmpty()) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text(if (showLearned) "今天还没有新学卡片" else "今天还没有复习卡片", fontSize = EinkType.Secondary, color = EinkPalette.InkMuted)
            }
        } else {
            LazyColumn(modifier = Modifier.weight(1f)) {
                items(list, key = { it.id }) { card ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = RichText.plain(card.front),
                            fontFamily = FontFamily.Serif,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = EinkPalette.Ink,
                        )
                        Text(
                            text = RichText.plain(card.back).lineSequence().firstOrNull().orEmpty(),
                            fontSize = EinkType.Secondary,
                            color = EinkPalette.InkMuted,
                            maxLines = 1,
                        )
                    }
                    HorizontalDivider(thickness = 1.dp, color = EinkPalette.LineLight)
                }
            }
        }

        EinkBottomNav(current = MainTab.TODAY, bg = bg, onSelect = onSelectTab)
    }
}

@Preview(showBackground = true, widthDp = 360, heightDp = 640, name = "今日已学")
@Composable
private fun TodayScreenPreview() {
    TodayScreen(
        library = LibraryData(cards = listOf(Card("1", "d1", "町民", "ちょうみん"))),
        settings = InkMemoSettings(),
        now = 1000L,
        onSelectTab = {},
    )
}
