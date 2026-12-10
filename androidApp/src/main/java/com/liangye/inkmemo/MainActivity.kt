package com.liangye.inkmemo

import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import app.kompakt.flashcards.core.deck
import com.liangye.inkmemo.data.LibraryStore
import com.liangye.inkmemo.data.SettingsStore
import com.liangye.inkmemo.ui.DeckScreen
import com.liangye.inkmemo.ui.LibraryScreen
import com.liangye.inkmemo.ui.MainTab
import com.liangye.inkmemo.ui.SettingsScreen
import com.liangye.inkmemo.ui.StudyKeyCallbacks
import com.liangye.inkmemo.ui.StudyScreen
import com.liangye.inkmemo.ui.TodayScreen
import com.liangye.inkmemo.ui.rememberImportPicker
import java.io.File

private sealed interface Route {
    data class Tab(val tab: MainTab) : Route
    data class DeckDetail(val deckId: String) : Route
    data class Study(val deckId: String, val spellingOnly: Boolean = false) : Route
}

class MainActivity : ComponentActivity() {
    private var studyKeys: StudyKeyCallbacks? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val libraryStore = LibraryStore(File(filesDir, "library.json"))
        val settingsStore = SettingsStore(applicationContext)

        setContent {
            val library by libraryStore.data.collectAsState()
            val settings by settingsStore.settings.collectAsState()
            val webDavConfig by settingsStore.webDavConfig.collectAsState()
            var route by remember { mutableStateOf<Route>(Route.Tab(MainTab.LIBRARY)) }
            var statusMessage by remember { mutableStateOf<String?>(null) }

            val pickImport = rememberImportPicker(libraryStore) { statusMessage = it }

            val now = System.currentTimeMillis()
            when (val r = route) {
                is Route.Tab -> when (r.tab) {
                    MainTab.LIBRARY -> LibraryScreen(
                        library = library,
                        settings = settings,
                        now = now,
                        onOpenDeck = { deckId -> route = Route.DeckDetail(deckId) },
                        onStartStudy = { deckId -> route = Route.Study(deckId) },
                        onSelectTab = { tab -> route = Route.Tab(tab) },
                        onImport = { pickImport(false) },
                        statusMessage = statusMessage,
                    )
                    MainTab.TODAY -> TodayScreen(
                        library = library,
                        settings = settings,
                        now = now,
                        onSelectTab = { tab -> route = Route.Tab(tab) },
                    )
                    MainTab.SETTINGS -> SettingsScreen(
                        settings = settings,
                        webDavConfig = webDavConfig,
                        statusMessage = statusMessage,
                        onUpdateSettings = { settingsStore.update(it) },
                        onSaveWebDavConfig = { settingsStore.saveWebDavConfig(it) },
                        onImportLegacyJson = { pickImport(true) },
                        onSelectTab = { tab -> route = Route.Tab(tab) },
                    )
                }

                is Route.DeckDetail -> {
                    val deck = library.deck(r.deckId)
                    if (deck == null) {
                        route = Route.Tab(MainTab.LIBRARY)
                    } else {
                        DeckScreen(
                            deck = deck,
                            library = library,
                            settings = settings,
                            now = now,
                            onBack = { route = Route.Tab(MainTab.LIBRARY) },
                            onStartStudy = { route = Route.Study(deck.id) },
                            onStartSpellingPractice = { route = Route.Study(deck.id, spellingOnly = true) },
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
                        )
                    }
                }

                is Route.Study -> {
                    val deck = library.deck(r.deckId)
                    StudyScreen(
                        deckId = r.deckId,
                        deckName = deck?.name ?: "学习",
                        spellingOnly = r.spellingOnly,
                        library = library,
                        settings = settings,
                        onUpdateLibrary = { libraryStore.update(it) },
                        onRegisterKeyHandler = { studyKeys = it },
                        onExit = { route = Route.Tab(MainTab.LIBRARY) },
                    )
                }
            }
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        val keys = studyKeys
        if (keys != null) {
            when (keyCode) {
                KeyEvent.KEYCODE_VOLUME_DOWN -> {
                    keys.onPrimary()
                    return true
                }
                KeyEvent.KEYCODE_VOLUME_UP -> {
                    keys.onAgain()
                    return true
                }
            }
        }
        return super.onKeyDown(keyCode, event)
    }
}
