package com.liangye.inkmemo

import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.ViewModelProvider
import app.kompakt.flashcards.core.deck
import app.kompakt.flashcards.core.PracticeFilter
import app.kompakt.flashcards.core.LibraryData
import com.liangye.inkmemo.ui.CardBrowseMode
import com.liangye.inkmemo.ui.CardBrowseScreen
import com.liangye.inkmemo.ui.DeckScreen
import com.liangye.inkmemo.ui.EinkPalette
import com.liangye.inkmemo.ui.EinkWindow
import com.liangye.inkmemo.ui.LibraryScreen
import com.liangye.inkmemo.ui.MainTab
import com.liangye.inkmemo.ui.SettingsScreen
import com.liangye.inkmemo.ui.StarredScreen
import com.liangye.inkmemo.ui.StudyKeyCallbacks
import com.liangye.inkmemo.ui.StudyScreen
import com.liangye.inkmemo.ui.TodayScreen
import com.liangye.inkmemo.ui.WebDavScreen
import com.liangye.inkmemo.ui.rememberImportPicker

private sealed interface Route {
    data class Tab(val tab: MainTab) : Route
    data class Browse(val mode: CardBrowseMode) : Route
    data class DeckDetail(val deckId: String, val back: Route = Tab(MainTab.LIBRARY)) : Route
    data class WebDav(val back: Route = Tab(MainTab.SETTINGS)) : Route
    data class Study(
        val deckId: String?,
        val spellingOnly: Boolean = false,
        val practiceFilters: Set<PracticeFilter>? = null,
        val back: Route = Tab(MainTab.LIBRARY),
    ) : Route
}

class MainActivity : ComponentActivity() {
    private var studyKeys: StudyKeyCallbacks? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
        )
        WindowInsetsControllerCompat(window, window.decorView).isAppearanceLightStatusBars = true
        val model = ViewModelProvider(this)[InkMemoViewModel::class.java]
        val libraryStore = model.libraryStore
        val settingsStore = model.settingsStore

        setContent {
            val library by libraryStore.data.collectAsState()
            val settings by settingsStore.settings.collectAsState()
            val webDavConfig by settingsStore.webDavConfig.collectAsState()
            val syncStatus by model.syncStatus.collectAsState()
            val backupStatus by model.backupStatus.collectAsState()
            val exportStatus by model.exportStatus.collectAsState()
            var route by remember { mutableStateOf<Route>(Route.Tab(MainTab.LIBRARY)) }
            var statusMessage by remember { mutableStateOf<String?>(null) }
            val browseState = rememberSaveableStateHolder()
            val updateLibrary: ((LibraryData) -> LibraryData) -> Unit = libraryStore::update

            val pickImport = rememberImportPicker(libraryStore) { statusMessage = it }

            val now = System.currentTimeMillis()
            EinkWindow(EinkPalette.background(settings.pureWhiteBg), settings.fontScale) {
                var checkUpdates by remember { mutableStateOf(false) }
                com.liangye.inkmemo.ui.UpdateDialog(checkUpdates) { checkUpdates = false }
                when (val r = route) {
                    is Route.Tab -> when (r.tab) {
                        MainTab.LIBRARY -> LibraryScreen(
                            library = library,
                            settings = settings,
                            now = now,
                            onOpenDeck = { deckId -> route = Route.DeckDetail(deckId) },
                            onBrowse = { mode -> route = Route.Browse(mode) },
                            onStartStudy = { deckId -> route = Route.Study(deckId) },
                            onSelectTab = { tab -> route = Route.Tab(tab) },
                            onImport = { pickImport(false) },
                            onSync = model::syncLibrary,
                            onUpdateLibrary = { libraryStore.update(it) },
                            syncBusy = syncStatus.busy,
                            syncMessage = syncStatus.message,
                            statusMessage = statusMessage,
                            onDismissToast = {
                                model.clearSyncStatus()
                                model.clearExportStatus()
                                statusMessage = null
                            },
                            onExportSelection = model::exportSelection,
                            exportStatus = exportStatus,
                        )
                        MainTab.TODAY -> TodayScreen(
                            library = library,
                            settings = settings,
                            now = now,
                            onUpdateLibrary = updateLibrary,
                            onSelectTab = { tab -> route = Route.Tab(tab) },
                        )
                        MainTab.STARRED -> StarredScreen(
                            library = library,
                            settings = settings,
                            onUpdateLibrary = updateLibrary,
                            onPracticeStarred = { route = Route.Study(null, practiceFilters = setOf(PracticeFilter.STARRED), back = r) },
                            onSelectTab = { tab -> route = Route.Tab(tab) },
                        )
                        MainTab.SETTINGS -> SettingsScreen(
                            settings = settings,
                            webDavConfig = webDavConfig,
                            statusMessage = statusMessage,
                            onUpdateSettings = { settingsStore.update(it) },
                            onCheckUpdates = { checkUpdates = true },
                            onOpenWebDav = { route = Route.WebDav() },
                            onImport = { pickImport(false) },
                            onExportBackup = model::exportBackup,
                            backupBusy = backupStatus.busy,
                            backupMessage = backupStatus.message,
                            onDismissToast = {
                                model.clearBackupStatus()
                                statusMessage = null
                            },
                            onSelectTab = { tab -> route = Route.Tab(tab) },
                        )
                    }

                    is Route.WebDav -> {
                        BackHandler { route = r.back }
                        WebDavScreen(
                            settings = settings,
                            webDavConfig = webDavConfig,
                            syncBusy = syncStatus.busy,
                            syncMessage = syncStatus.message,
                            onBack = { route = r.back },
                            profile = settingsStore::profile,
                            onSaveWebDavConfig = model::saveSyncConfig,
                            onSyncLibrary = model::syncLibrary,
                            onSyncAudio = model::syncAudio,
                            onClearSyncStatus = model::clearSyncStatus,
                        )
                    }

                    is Route.Browse -> browseState.SaveableStateProvider(r.mode.name) {
                        CardBrowseScreen(
                            r.mode, library, EinkPalette.background(settings.pureWhiteBg),
                            onBack = {
                                browseState.removeState(r.mode.name)
                                route = Route.Tab(MainTab.LIBRARY)
                            },
                            onOpenDeck = { route = Route.DeckDetail(it, r) },
                            onPracticeStarred = { route = Route.Study(null, practiceFilters = setOf(PracticeFilter.STARRED), back = r) },
                            onUpdateLibrary = updateLibrary,
                        )
                    }

                    is Route.DeckDetail -> {
                        BackHandler { route = r.back }
                        val deck = library.deck(r.deckId)
                        if (deck == null) {
                            route = r.back
                        } else {
                            DeckScreen(
                                deck = deck,
                                library = library,
                                settings = settings,
                                now = now,
                                onBack = { route = r.back },
                                onStartStudy = { route = Route.Study(deck.id) },
                                onStartSpellingPractice = { route = Route.Study(deck.id, spellingOnly = true) },
                                onStartPractice = { route = Route.Study(deck.id, practiceFilters = it, back = r) },
                                onToggleSpell = {
                                    libraryStore.update { lib ->
                                        lib.copy(decks = lib.decks.map {
                                            if (it.id == deck.id) it.copy(spellEnabled = !it.spellEnabled, spellChangedAt = System.currentTimeMillis()) else it
                                        })
                                    }
                                },
                                onChangeDailyLimit = { limit ->
                                    settingsStore.update { s ->
                                        s.copy(dailyNewLimitsByDeck = s.dailyNewLimitsByDeck + (deck.id to limit))
                                    }
                                },
                                onUpdateLibrary = { libraryStore.update(it) },
                                onExportSelection = model::exportSelection,
                                exportStatus = exportStatus,
                            )
                        }
                    }

                    is Route.Study -> {
                        BackHandler { route = r.back }
                        val deck = r.deckId?.let(library::deck)
                        if (r.deckId != null && deck == null) {
                            route = r.back
                        } else {
                            StudyScreen(
                                deckId = r.deckId,
                                deckName = if (r.practiceFilters != null) "自由练习" else requireNotNull(deck).name,
                                spellingOnly = r.spellingOnly,
                                practiceFilters = r.practiceFilters,
                                library = library,
                                settings = settings,
                                onUpdateLibrary = { libraryStore.update(it) },
                                onRegisterKeyHandler = { studyKeys = it },
                                onExit = { route = r.back },
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        val keys = studyKeys
        if (keys != null) {
            when (keyCode) {
                KeyEvent.KEYCODE_VOLUME_DOWN -> {
                    if (event?.repeatCount == 0) keys.onPrimary()
                    return true
                }
                KeyEvent.KEYCODE_VOLUME_UP -> {
                    if (event?.repeatCount == 0) keys.onAgain()
                    return true
                }
            }
        }
        return super.onKeyDown(keyCode, event)
    }
}
