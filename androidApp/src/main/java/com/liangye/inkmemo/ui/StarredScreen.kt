package com.liangye.inkmemo.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import app.kompakt.flashcards.core.Card
import app.kompakt.flashcards.core.LibraryData
import app.kompakt.flashcards.core.RichText
import app.kompakt.flashcards.core.starredCards
import com.liangye.inkmemo.data.InkMemoSettings

@Composable
fun StarredScreen(
    library: LibraryData,
    settings: InkMemoSettings,
    onUpdateLibrary: ((LibraryData) -> LibraryData) -> Unit,
    onPracticeStarred: () -> Unit,
    onSelectTab: (MainTab) -> Unit,
) {
    val bg = EinkPalette.background(settings.pureWhiteBg)
    val starred = library.starredCards()
    var reviewId by rememberSaveable { mutableStateOf<String?>(null) }
    val playback = rememberCardPlayback()
    library.cards.firstOrNull { it.id == reviewId }?.let { card ->
        CardReviewDialog(card, library, bg, playback, onUpdateLibrary, { reviewId = null })
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(bg),
    ) {
        EinkTopBar(
            title = "收藏夹",
            bg = bg,
            right = {
                if (starred.isNotEmpty()) {
                    EinkActionChip(label = "练习 ${starred.size} 词", solid = true, onClick = onPracticeStarred)
                }
            },
        )

        if (starred.isEmpty()) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text("暂无收藏卡片", fontSize = EinkType.Secondary, color = EinkPalette.InkMuted)
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(starred, key = { it.id }) { card ->
                    FlatWordCard(
                        title = RichText.plain(card.front),
                        subtitle = RichText.plain(card.back).lineSequence().firstOrNull().orEmpty(),
                        onPlay = { playback?.play(card, reportUnavailable = true) },
                        onClick = { reviewId = card.id },
                    )
                }
            }
        }

        EinkBottomNav(current = MainTab.STARRED, bg = bg, onSelect = onSelectTab)
    }
}

@Composable
internal fun FlatWordCard(
    title: String,
    subtitle: String,
    onPlay: () -> Unit,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(EinkShapes.SubCard)
            .background(EinkPalette.PureWhite)
            .border(1.5.dp, EinkPalette.Ink, EinkShapes.SubCard)
            .einkClickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = title,
                fontFamily = FontFamily.Serif,
                fontSize = EinkType.Body,
                fontWeight = FontWeight.Black,
                color = EinkPalette.Ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    fontSize = EinkType.Secondary,
                    color = EinkPalette.InkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        EinkSpeakerIconButton(onClick = onPlay)
    }
}

@Preview(showBackground = true, widthDp = 360, heightDp = 640, name = "收藏夹 Style B")
@Composable
private fun StarredScreenPreview() {
    StarredScreen(
        library = LibraryData(cards = listOf(Card("1", "d1", "町民", "ちょうみん", starred = true))),
        settings = InkMemoSettings(),
        onUpdateLibrary = {},
        onPracticeStarred = {},
        onSelectTab = {},
    )
}
