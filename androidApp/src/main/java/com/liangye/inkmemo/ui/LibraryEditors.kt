package com.liangye.inkmemo.ui

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import app.kompakt.flashcards.core.Card
import app.kompakt.flashcards.core.Deck
import app.kompakt.flashcards.core.LibraryData
import app.kompakt.flashcards.core.addDeck
import app.kompakt.flashcards.core.addFolder
import app.kompakt.flashcards.core.childFolders
import app.kompakt.flashcards.core.deck
import app.kompakt.flashcards.core.deckPath
import app.kompakt.flashcards.core.deleteCard
import app.kompakt.flashcards.core.editCard
import app.kompakt.flashcards.core.nameTakenInFolder
import app.kompakt.flashcards.core.newId
import app.kompakt.flashcards.core.moveCard
import app.kompakt.flashcards.core.renameDeck
import app.kompakt.flashcards.core.upsertCard

@Composable
internal fun DeckEditor(
    bg: Color,
    deck: Deck?,
    onUpdate: ((LibraryData) -> LibraryData) -> Unit,
    onDismiss: () -> Unit,
    onCreated: () -> Unit,
) {
    var title by rememberSaveable(deck?.id) { mutableStateOf(deck?.name.orEmpty()) }
    var folderPath by rememberSaveable { mutableStateOf("") }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    EinkDialog(if (deck == null) "新建牌组" else "重命名牌组", bg, onDismiss) {
        EinkInput("牌组名称", title) { title = it }
        if (deck == null) {
            EinkInput("文件夹路径（可选，用 / 分隔）", folderPath) { folderPath = it }
        }
        error?.let { Text(it, fontSize = EinkType.Secondary, color = EinkPalette.Ink) }
        EinkBlockButton("保存", solid = true, enabled = title.isNotBlank()) {
            runCatching {
                onUpdate { library ->
                    val name = title.trim()
                    require(isLibraryName(name)) { "名称不能包含斜线，也不能是 . 或 ..。" }
                    if (deck == null) {
                        library.addDeckAtPath(name, folderPath)
                    } else {
                        val current = requireNotNull(library.deck(deck.id)) { "该牌组已删除。" }
                        require(!library.nameTakenInFolder(current.folderId, name, current.id)) { "该文件夹中已有同名项目。" }
                        library.renameDeck(current.id, name, System.currentTimeMillis())
                    }
                }
            }.onSuccess {
                if (deck == null) onCreated()
                onDismiss()
            }.onFailure { error = it.message ?: "无法保存牌组。" }
        }
        EinkBlockButton("取消", onClick = onDismiss)
    }
}

private fun LibraryData.addDeckAtPath(name: String, path: String): LibraryData {
    var library = this
    var parent: String? = null
    val segments = path.split('/').map(String::trim).filter(String::isNotEmpty)
    require(segments.size <= 16 && segments.all(::isLibraryName)) { "请输入有效的文件夹路径，最多可嵌套 16 层。" }
    for (segment in segments) {
        val existing = library.childFolders(parent).firstOrNull { it.name.equals(segment, ignoreCase = true) }
        if (existing != null) {
            parent = existing.id
        } else {
            require(!library.nameTakenInFolder(parent, segment)) { "文件夹「$segment」与现有牌组同名。" }
            library = library.addFolder(parent, segment)
            parent = library.folders.last().id
        }
    }
    require(!library.nameTakenInFolder(parent, name)) { "该文件夹中已有同名项目。" }
    return library.addDeck(parent, name).first
}

internal fun isLibraryName(name: String) = name.isNotBlank() && name != "." && name != ".." &&
    name.none { it == '/' || it == '\\' || it.isISOControl() }

@Composable
internal fun CardEditor(
    bg: Color,
    deckId: String,
    card: Card?,
    onUpdate: ((LibraryData) -> LibraryData) -> Unit,
    onDismiss: () -> Unit,
    onEdited: () -> Unit = {},
    onDeleted: (String) -> Unit = {},
    library: LibraryData? = null,
) {
    var front by rememberSaveable(card?.id) { mutableStateOf(card?.front.orEmpty()) }
    var back by rememberSaveable(card?.id) { mutableStateOf(card?.back.orEmpty()) }
    var confirmDelete by rememberSaveable(card?.id) { mutableStateOf(false) }
    var choosingDestination by rememberSaveable(card?.id) { mutableStateOf(false) }
    var error by rememberSaveable(card?.id) { mutableStateOf<String?>(null) }
    val destinations = library?.decks.orEmpty().filterNot { it.id == deckId }
    if (choosingDestination && card != null && library != null) {
        EinkDialog("移动卡片", bg, { choosingDestination = false }) {
            destinations.forEach { destination ->
                EinkBlockButton(library.deckPath(destination)) {
                    runCatching {
                        onUpdate { current ->
                            require(current.deck(destination.id) != null) { "目标牌组已删除。" }
                            require(current.cards.any { it.id == card.id }) { "该卡片已删除。" }
                            val now = System.currentTimeMillis()
                            current.editCard(card.id, front.trim(), back.trim(), now).moveCard(card.id, destination.id, now)
                        }
                    }.onSuccess {
                        onEdited()
                        onDismiss()
                    }.onFailure {
                        error = it.message ?: "无法移动卡片。"
                        choosingDestination = false
                    }
                }
            }
            EinkBlockButton("取消") { choosingDestination = false }
        }
    } else if (confirmDelete && card != null) {
        ConfirmDelete("删除卡片", "确定删除这张卡片及其学习进度？", bg, { confirmDelete = false }) {
            onUpdate { it.deleteCard(card.id) }
            onDeleted(card.id)
            onDismiss()
        }
    } else {
        EinkDialog(if (card == null) "新建卡片" else "编辑卡片", bg, onDismiss) {
            EinkInput("正面", front, singleLine = false) { front = it }
            EinkInput("背面", back, singleLine = false) { back = it }
            error?.let { Text(it, fontSize = EinkType.Secondary, color = EinkPalette.Ink) }
            EinkBlockButton("保存", solid = true, enabled = front.isNotBlank() && back.isNotBlank()) {
                runCatching {
                    onUpdate { current ->
                        require(current.deck(deckId) != null) { "该牌组已删除。" }
                        if (card == null) {
                            current.upsertCard(Card(newId(), deckId, front.trim(), back.trim()))
                        } else {
                            require(current.cards.any { it.id == card.id }) { "该卡片已删除。" }
                            current.editCard(card.id, front.trim(), back.trim(), System.currentTimeMillis())
                        }
                    }
                }.onSuccess {
                    if (card != null && (card.front != front.trim() || card.back != back.trim())) onEdited()
                    onDismiss()
                }.onFailure { error = it.message ?: "无法保存卡片。" }
            }
            if (card != null) {
                EinkBlockButton("移动卡片", enabled = destinations.isNotEmpty() && front.isNotBlank() && back.isNotBlank()) {
                    choosingDestination = true
                }
                EinkBlockButton("删除卡片") { confirmDelete = true }
            }
            EinkBlockButton("取消", onClick = onDismiss)
        }
    }
}

@Composable
internal fun ConfirmDelete(title: String, message: String, bg: Color, onDismiss: () -> Unit, onDelete: () -> Unit) {
    EinkDialog(title, bg, onDismiss) {
        Text(message, fontSize = EinkType.Body, color = EinkPalette.Ink)
        EinkBlockButton("确认删除", solid = true, onClick = onDelete)
        EinkBlockButton("取消", onClick = onDismiss)
    }
}
