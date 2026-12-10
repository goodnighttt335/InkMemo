package com.liangye.inkmemo.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import app.kompakt.flashcards.core.Folder
import app.kompakt.flashcards.core.Fsrs
import app.kompakt.flashcards.core.LibraryData
import app.kompakt.flashcards.core.ReviewState
import app.kompakt.flashcards.core.cardsOf
import app.kompakt.flashcards.core.deck
import app.kompakt.flashcards.core.folder
import app.kompakt.flashcards.core.decksUnder
import app.kompakt.flashcards.core.deleteFolder
import app.kompakt.flashcards.core.renameFolder
import app.kompakt.flashcards.core.nameTakenInFolder
import com.liangye.inkmemo.OperationStatus
import com.liangye.inkmemo.data.LibraryExport
import app.kompakt.flashcards.core.deleteDeck
import app.kompakt.flashcards.core.newCardsStudiedOn
import app.kompakt.flashcards.core.nextDue
import app.kompakt.flashcards.core.remainingNewCards
import app.kompakt.flashcards.core.sessionNewLimit
import app.kompakt.flashcards.core.studyDay
import app.kompakt.flashcards.core.studyTasks
import app.kompakt.flashcards.core.todayStudied
import com.liangye.inkmemo.data.InkMemoSettings

private enum class DeckPanel { NEW, ACTIONS, RENAME, DELETE }
private enum class FolderPanel { ACTIONS, RENAME, DELETE }

private sealed interface LibraryRow {
    val id: String
    val depth: Int
    data class FolderRow(val folder: Folder, override val depth: Int) : LibraryRow {
        override val id = "folder:${folder.id}"
    }
    data class DeckRow(val deck: Deck, override val depth: Int) : LibraryRow {
        override val id = "deck:${deck.id}"
    }
}

private fun LibraryData.visibleRows(collapsed: Set<String>): List<LibraryRow> = buildList {
    val knownFolders = folders.mapTo(hashSetOf()) { it.id }
    val subfolders = folders.groupBy { folder -> folder.parentId?.takeIf { it in knownFolders && it != folder.id } }
    val decksByFolder = decks.groupBy { deck -> deck.folderId?.takeIf { it in knownFolders } }
    fun addGroup(parent: String?, depth: Int) {
        for (deck in decksByFolder[parent].orEmpty().sortedBy { it.position }) add(LibraryRow.DeckRow(deck, depth))
        for (folder in subfolders[parent].orEmpty().sortedBy { it.position }) {
            add(LibraryRow.FolderRow(folder, depth))
            if (folder.id !in collapsed) addGroup(folder.id, depth + 1)
        }
    }
    addGroup(null, 0)
}

@Composable
internal fun LibraryScreen(
    library: LibraryData,
    settings: InkMemoSettings,
    now: Long,
    onOpenDeck: (String) -> Unit,
    onBrowse: (CardBrowseMode) -> Unit,
    onStartStudy: (String) -> Unit,
    onSelectTab: (MainTab) -> Unit,
    onImport: () -> Unit,
    onSync: () -> Unit,
    onUpdateLibrary: ((LibraryData) -> LibraryData) -> Unit,
    syncBusy: Boolean = false,
    syncMessage: String? = null,
    statusMessage: String? = null,
    onExportSelection: (String, LibraryExport) -> Unit = { _, _ -> },
    exportStatus: OperationStatus = OperationStatus(),
) {
    val bg = EinkPalette.background(settings.pureWhiteBg)
    val day = studyDay(now)
    val studiedToday = library.todayStudied(day)
    val totalToday = studiedToday.learned.size + studiedToday.reviewed.size
    val allIds = library.decks.map { it.id }.toSet()
    val totalDue = library.cards.count { it.deckId in allIds && !it.review.isNew && it.review.due <= now }
    val mastered = library.cards.count { it.review.reps > 0 && !it.review.relearning }
    var collapsed by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    val rows = remember(library.folders, library.decks, collapsed) { library.visibleRows(collapsed.toSet()) }
    var panel by rememberSaveable { mutableStateOf<DeckPanel?>(null) }
    var deckId by rememberSaveable { mutableStateOf<String?>(null) }
    val managed = deckId?.let(library::deck)
    var folderId by rememberSaveable { mutableStateOf<String?>(null) }
    var folderPanel by rememberSaveable { mutableStateOf(FolderPanel.ACTIONS) }
    val managedFolder = library.folder(folderId)
    fun dismiss() {
        panel = null
        deckId = null
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(bg),
    ) {
        EinkTopBar(
            title = "墨记 InkMemo",
            bg = bg,
            right = {
                EinkActionChip(label = if (syncBusy) "同步中…" else "同步", enabled = !syncBusy, onClick = onSync)
            },
        )

        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CardBrowseMode.entries.forEach { mode ->
                EinkActionChip(mode.title) { onBrowse(mode) }
            }
        }

        if (syncMessage != null || statusMessage != null || exportStatus.message != null) {
            Text(
                listOfNotNull(syncMessage, statusMessage, exportStatus.message).joinToString("\n"),
                fontSize = EinkType.Secondary,
                color = EinkPalette.Ink,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp)
                    .clip(EinkShapes.SubCard)
                    .border(1.5.dp, EinkPalette.Ink, EinkShapes.SubCard)
                    .background(EinkPalette.PureWhite)
                    .padding(10.dp),
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            EinkStatCell(label = "今日已学", value = "$totalToday")
            EinkStatCell(label = "待复习", value = "$totalDue")
            EinkStatCell(label = "已学卡片", value = "$mastered")
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("牌组 · ${library.decks.size}", fontSize = EinkType.Secondary, fontWeight = FontWeight.ExtraBold, color = EinkPalette.InkMuted)
            Text(
                text = "+ 新建牌组",
                fontSize = EinkType.Secondary,
                fontWeight = FontWeight.Bold,
                color = EinkPalette.Ink,
                modifier = Modifier.einkClickable { panel = DeckPanel.NEW },
            )
        }

        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(rows, key = { it.id }) { row ->
                if (row is LibraryRow.FolderRow) {
                    val closed = row.folder.id in collapsed
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = (row.depth.coerceAtMost(4) * 12).dp)
                            .clip(EinkShapes.Button)
                            .border(1.5.dp, EinkPalette.Ink, EinkShapes.Button)
                            .background(EinkPalette.PureWhite)
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "${if (closed) "▸" else "▾"} ${row.folder.name}",
                            fontSize = EinkType.Body,
                            fontWeight = FontWeight.ExtraBold,
                            color = EinkPalette.Ink,
                            modifier = Modifier.weight(1f).einkClickable {
                                collapsed = ArrayList(if (closed) collapsed - row.folder.id else collapsed + row.folder.id)
                            }.padding(vertical = 6.dp),
                        )
                        EinkActionChip("管理") {
                            folderPanel = FolderPanel.ACTIONS
                            folderId = row.folder.id
                        }
                    }
                    return@items
                }
                check(row is LibraryRow.DeckRow)
                val deck = row.deck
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
                    tasks.isNotEmpty() && (studiedNew > 0 || dueCount > 0) -> "继续 ${tasks.size}"
                    tasks.isNotEmpty() -> "开始 ${tasks.size}"
                    else -> "暂无"
                }
                val featured = tasks.isNotEmpty() && !todayDone

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = (row.depth.coerceAtMost(4) * 12).dp)
                        .clip(EinkShapes.Card)
                        .background(EinkPalette.PureWhite)
                        .border(if (featured) 2.dp else 1.5.dp, EinkPalette.Ink, EinkShapes.Card)
                        .einkClickable { onOpenDeck(deck.id) }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            EinkHole(size = 9.dp)
                            Text(
                                text = deck.name,
                                fontSize = EinkType.Body,
                                fontWeight = FontWeight.ExtraBold,
                                color = EinkPalette.Ink,
                            )
                        }
                        Spacer(Modifier.padding(horizontal = 4.dp))
                        EinkActionChip(
                            label = ctaLabel,
                            solid = featured,
                            onClick = { if (tasks.isNotEmpty()) onStartStudy(deck.id) else onOpenDeck(deck.id) },
                        )
                    }
                    EinkDashedDivider(modifier = Modifier.padding(vertical = 8.dp))
                    Text(
                        text = subText,
                        fontSize = EinkType.Secondary,
                        color = EinkPalette.InkSub,
                    )
                }
            }
        }

        EinkBottomNav(current = MainTab.LIBRARY, bg = bg, onSelect = onSelectTab)
    }

    if (managedFolder != null) {
        fun closeFolder() { folderId = null }
        when (folderPanel) {
            FolderPanel.ACTIONS -> EinkDialog(managedFolder.name, bg, ::closeFolder) {
                EinkBlockButton("重命名文件夹") { folderPanel = FolderPanel.RENAME }
                EinkBlockButton("导出文件夹 ZIP", enabled = !exportStatus.busy) {
                    closeFolder()
                    onExportSelection(managedFolder.id, LibraryExport.FOLDER_ZIP)
                }
                EinkBlockButton("删除文件夹") { folderPanel = FolderPanel.DELETE }
                EinkBlockButton("取消", onClick = ::closeFolder)
            }
            FolderPanel.RENAME -> {
                var name by rememberSaveable(managedFolder.id) { mutableStateOf(managedFolder.name) }
                var error by rememberSaveable(managedFolder.id) { mutableStateOf<String?>(null) }
                EinkDialog("重命名文件夹", bg, ::closeFolder) {
                    EinkInput("文件夹名称", name) { name = it; error = null }
                    error?.let { Text(it, color = EinkPalette.Ink, fontSize = EinkType.Secondary) }
                    EinkBlockButton("保存", solid = true, enabled = isLibraryName(name.trim())) {
                        runCatching {
                            onUpdateLibrary { current ->
                                val folder = requireNotNull(current.folder(managedFolder.id)) { "文件夹已删除。" }
                                require(!current.nameTakenInFolder(folder.parentId, name.trim(), folder.id)) { "同一位置已有同名项目。" }
                                current.renameFolder(folder.id, name.trim(), System.currentTimeMillis())
                            }
                        }.onSuccess { closeFolder() }.onFailure { error = it.message ?: "无法重命名文件夹。" }
                    }
                    EinkBlockButton("取消", onClick = ::closeFolder)
                }
            }
            FolderPanel.DELETE -> {
                val deckIds = library.decksUnder(managedFolder.id).mapTo(HashSet()) { it.id }
                ConfirmDelete("删除文件夹", "确定删除「${managedFolder.name}」、其中的子文件夹、${deckIds.size} 个牌组和 ${library.cards.count { it.deckId in deckIds }} 张卡片？", bg, ::closeFolder) {
                    onUpdateLibrary { it.deleteFolder(managedFolder.id) }
                    closeFolder()
                }
            }
        }
    }
    when (panel) {
        DeckPanel.NEW -> DeckEditor(bg, null, onUpdateLibrary, ::dismiss) { collapsed = arrayListOf() }
        DeckPanel.ACTIONS -> if (managed != null) EinkDialog(managed.name, bg, ::dismiss) {
            EinkBlockButton("重命名牌组") { panel = DeckPanel.RENAME }
            EinkBlockButton("删除牌组") { panel = DeckPanel.DELETE }
            EinkBlockButton("取消", onClick = ::dismiss)
        }
        DeckPanel.RENAME -> if (managed != null) DeckEditor(bg, managed, onUpdateLibrary, ::dismiss, onCreated = {})
        DeckPanel.DELETE -> if (managed != null) {
            val count = library.cards.count { it.deckId == managed.id }
            ConfirmDelete("删除牌组", "确定删除「${managed.name}」及其中 $count 张卡片和学习进度？", bg, ::dismiss) {
                onUpdateLibrary { it.deleteDeck(managed.id) }
                dismiss()
            }
        }
        null -> Unit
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
        onBrowse = {},
        onStartStudy = {},
        onSelectTab = {},
        onImport = {},
        onSync = {},
        onUpdateLibrary = {},
    )
}
