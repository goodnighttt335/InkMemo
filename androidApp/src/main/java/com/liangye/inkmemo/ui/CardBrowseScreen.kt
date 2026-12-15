package com.liangye.inkmemo.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.kompakt.flashcards.core.Card
import app.kompakt.flashcards.core.LibraryData
import app.kompakt.flashcards.core.RichText
import app.kompakt.flashcards.core.SearchScope
import app.kompakt.flashcards.core.deckPath
import app.kompakt.flashcards.core.search
import app.kompakt.flashcards.core.starredCards
import app.kompakt.flashcards.core.toggleMastered
import app.kompakt.flashcards.core.toggleStar
import com.liangye.inkmemo.data.OfflineCardPlayback

enum class CardBrowseMode(val title: String) {
    SEARCH("搜索"),
    STARRED("收藏"),
    ALL("全部卡片"),
}

@Composable
internal fun rememberCardPlayback(): OfflineCardPlayback? {
    val context = LocalContext.current
    val preview = LocalInspectionMode.current
    val scope = rememberCoroutineScope()
    val playback = remember(context, scope, preview) {
        if (preview) null else OfflineCardPlayback(context, scope) {
            Toast.makeText(context, it, Toast.LENGTH_LONG).show()
        }
    }
    DisposableEffect(playback) {
        onDispose { playback?.close() }
    }
    return playback
}

@Composable
internal fun CardBrowseScreen(
    mode: CardBrowseMode,
    library: LibraryData,
    bg: Color,
    onBack: () -> Unit,
    onOpenDeck: (String) -> Unit,
    onPracticeStarred: () -> Unit,
    onUpdateLibrary: ((LibraryData) -> LibraryData) -> Unit,
) {
    var query by rememberSaveable(mode) { mutableStateOf("") }
    var selectedId by rememberSaveable(mode) { mutableStateOf<String?>(null) }
    var editOnOpen by rememberSaveable(mode) { mutableStateOf(false) }
    val playback = rememberCardPlayback()
    val results = remember(library, mode, query) {
        if (mode == CardBrowseMode.SEARCH) library.search(query, SearchScope(folders = false), Int.MAX_VALUE) else null
    }
    val deckPaths = remember(library.decks, library.folders) {
        library.decks.associate { it.id to library.deckPath(it) }
    }
    val cards = remember(results, library, mode) {
        when (mode) {
            CardBrowseMode.SEARCH -> {
                val matchingDeckIds = results!!.decks.mapTo(HashSet()) { it.id }
                (results.cards + library.cards.filter { it.deckId in matchingDeckIds }).distinctBy { it.id }
            }
            CardBrowseMode.STARRED -> library.starredCards()
            CardBrowseMode.ALL -> library.cards
        }
    }
    val selected = library.cards.firstOrNull { it.id == selectedId }
    if (selected != null) {
        CardReviewDialog(selected, library, bg, playback, onUpdateLibrary, { selectedId = null }, editOnOpen)
    }
    BackHandler(onBack = onBack)
    Column(Modifier.fillMaxSize().background(bg)) {
        EinkTopBar(
            title = mode.title,
            bg = bg,
            left = { EinkActionChip("← 返回", onClick = onBack) },
        )
        if (mode == CardBrowseMode.SEARCH) {
            BasicTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth().padding(12.dp).border(1.5.dp, EinkPalette.Ink, EinkShapes.Button)
                    .background(EinkPalette.PureWhite, EinkShapes.Button).padding(12.dp),
                textStyle = TextStyle(color = EinkPalette.Ink, fontSize = EinkType.Body),
                cursorBrush = SolidColor(EinkPalette.Ink),
                singleLine = true,
                decorationBox = { field ->
                    Box {
                        if (query.isEmpty()) Text("词面、释义或牌组", color = EinkPalette.InkMuted, fontSize = EinkType.Body)
                        field()
                    }
                },
            )
        }
        if (mode == CardBrowseMode.STARRED) {
            Box(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                EinkBlockButton("练习收藏卡片", trailing = "${cards.size} 张", solid = true, enabled = cards.isNotEmpty(), onClick = onPracticeStarred)
            }
        }
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(results?.decks.orEmpty(), key = { "deck:${it.id}" }) { deck ->
                EinkBlockButton(deckPaths.getValue(deck.id), trailing = "牌组 →") { onOpenDeck(deck.id) }
            }
            items(cards, key = { "card:${it.id}" }) { card ->
                Row(
                    modifier = Modifier.fillMaxWidth().border(1.5.dp, EinkPalette.Ink, EinkShapes.SubCard)
                        .background(EinkPalette.PureWhite, EinkShapes.SubCard).padding(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f).einkClickable {
                        editOnOpen = false
                        selectedId = card.id
                    }) {
                        Text((if (card.starred) "★ " else "") + RichText.plain(card.front),
                            fontSize = EinkType.Body, fontWeight = FontWeight.Bold, color = EinkPalette.Ink,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(RichText.plain(card.back).replace('\n', ' '),
                            fontSize = EinkType.Secondary, color = EinkPalette.InkSub, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(deckPaths[card.deckId].orEmpty(), fontSize = EinkType.Secondary, color = EinkPalette.InkSub)
                    }
                    EinkSpeakerIconButton { playback?.play(card, reportUnavailable = true) }
                    if (mode == CardBrowseMode.SEARCH) {
                        EinkActionChip("编辑") {
                            editOnOpen = true
                            selectedId = card.id
                        }
                    }
                }
            }
            if (results?.decks.isNullOrEmpty() && cards.isEmpty()) {
                item {
                    Text(
                        when {
                            mode == CardBrowseMode.STARRED -> "还没有收藏卡片"
                            mode == CardBrowseMode.SEARCH && query.isBlank() -> "输入关键词搜索词库"
                            mode == CardBrowseMode.SEARCH -> "没有匹配结果"
                            else -> "词库还没有卡片"
                        },
                        color = EinkPalette.InkSub,
                    )
                }
            }
        }
    }
}

@Composable
internal fun CardReviewDialog(
    card: Card,
    library: LibraryData,
    bg: Color,
    playback: OfflineCardPlayback?,
    onUpdateLibrary: ((LibraryData) -> LibraryData) -> Unit,
    onDismiss: () -> Unit,
    editOnOpen: Boolean = false,
) {
    var editing by rememberSaveable(card.id) { mutableStateOf(editOnOpen) }
    if (editing) {
        CardEditor(bg, card.deckId, card, onUpdateLibrary, onDismiss = {
            if (editOnOpen) onDismiss() else editing = false
        }, onDeleted = { onDismiss() }, library = library)
    } else {
        EinkDialog(
            title = RichText.plain(card.front).ifBlank { "卡片回顾" },
            bg = bg,
            onDismiss = onDismiss,
            headerTrailing = {
                EinkSpeakerIconButton(size = 32.dp) { playback?.play(card, reportUnavailable = true) }
                EinkStarIconButton(starred = card.starred, size = 32.dp) {
                    onUpdateLibrary { it.toggleStar(card.id, System.currentTimeMillis()) }
                }
            },
        ) {
            RecognitionBackView(
                card = card,
                bg = bg,
                modifier = Modifier.heightIn(max = 280.dp),
                showHeader = false,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                EinkBlockButton(if (card.mastered) "恢复学习" else "斩", modifier = Modifier.weight(1f)) {
                    onUpdateLibrary { it.toggleMastered(card.id, System.currentTimeMillis()) }
                }
                EinkBlockButton("编辑", modifier = Modifier.weight(1f)) { editing = true }
                EinkBlockButton("关闭", solid = true, modifier = Modifier.weight(1f), onClick = onDismiss)
            }
        }
    }
}
