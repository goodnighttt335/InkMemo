package com.liangye.inkmemo.data

import android.database.sqlite.SQLiteDatabase
import app.kompakt.flashcards.core.Card
import app.kompakt.flashcards.core.IncomingFile
import app.kompakt.flashcards.core.offlineAudioEntry
import org.json.JSONObject
import java.io.File
import java.util.zip.ZipFile

internal object ApkgImport {
    private val sound = Regex("""\[sound:([^\]]+)]""", RegexOption.IGNORE_CASE)
    private val lineBreak = Regex("""<br\s*/?>|</p>|</div>|</li>""", RegexOption.IGNORE_CASE)
    private val htmlTag = Regex("""<[^>]+>""")
    private val blankLines = Regex("""\n{3,}""")

    fun import(source: File, cacheDir: File, audio: OfflineAudioPack, library: LibraryStore): String {
        return ZipFile(source).use { zip ->
            val dbEntry = zip.getEntry("collection.anki21")
                ?: if (zip.getEntry("collection.anki21b") != null) {
                    error("请在 Anki 导出时勾选「兼容旧版」，再导入 .apkg。")
                } else zip.getEntry("collection.anki2")
                ?: error("Anki 包缺少牌组数据库。")
            val media = zip.getEntry("media")?.let { entry ->
                val index = JSONObject(zip.getInputStream(entry).use { it.readImportText() })
                index.keys().asSequence().associateBy { index.getString(it) }
            }.orEmpty()

            val dbFile = File.createTempFile("anki-", ".sqlite", cacheDir)
            val deckCards = linkedMapOf<String, MutableList<Pair<String, String>>>()
            val clips = linkedMapOf<String, String>()
            try {
                zip.getInputStream(dbEntry).use { input ->
                    dbFile.outputStream().buffered().use { input.copyLimitedTo(it, MAX_ARCHIVE_BYTES) }
                }
                SQLiteDatabase.openDatabase(dbFile.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
                    val (decks, models) = db.rawQuery("SELECT decks, models FROM col LIMIT 1", null).use { cursor ->
                        check(cursor.moveToFirst()) { "Anki 牌组数据库为空。" }
                        JSONObject(cursor.getString(0)) to JSONObject(cursor.getString(1))
                    }
                    val fields = models.keys().asSequence().associateWith { id ->
                        val list = models.getJSONObject(id).getJSONArray("flds")
                        List(list.length()) { list.getJSONObject(it).optString("name") }
                    }
                    db.rawQuery(
                        """SELECT c.did, n.mid, n.flds FROM cards c JOIN notes n ON c.nid = n.id
                           GROUP BY c.did, n.id ORDER BY MIN(c.id)""",
                        null,
                    ).use { cursor ->
                        while (cursor.moveToNext()) {
                            val raw = cursor.getString(2).split('\u001f')
                            val card = extract(fields[cursor.getString(1)].orEmpty(), raw) ?: continue
                            val deck = decks.optJSONObject(cursor.getString(0))?.optString("name").orEmpty()
                            val path = deck.split("::").map { it.trim().replace('/', '-').replace('\\', '-') }
                                .filter { it.isNotEmpty() }.joinToString("/").ifEmpty { "Anki" }
                            deckCards.getOrPut(path) { mutableListOf() }.add(card.front to card.back)
                            val clip = card.audioFile?.let(media::get)
                            if (clip != null) {
                                val key = Card("", "", card.front, card.back).offlineAudioEntry()
                                clips.putIfAbsent(key, clip)
                            }
                        }
                    }
                }
            } finally {
                dbFile.delete()
            }

            require(deckCards.isNotEmpty()) { "Anki 包没有可导入的文字卡片。" }
            // CSV quoting keeps multiline fields and literal :: intact, including in the audio key.
            val files = deckCards.map { (path, cards) ->
                IncomingFile("$path.csv", buildString {
                    appendLine("front,back")
                    for ((front, back) in cards) {
                        append('"').append(front.replace("\"", "\"\"")).append("\",\"")
                        append(back.replace("\"", "\"\"")).appendLine("\"")
                    }
                })
            }
            val audioCount = audio.mergeClips(zip, clips)
            val report = library.importFiles(files, appendOnly = true)
            "${report.summary} · 新增 $audioCount 段离线录音"
        }
    }

    private data class Note(val front: String, val back: String, val audioFile: String?)

    private fun extract(names: List<String>, raw: List<String>): Note? {
        val field = names.zip(raw).toMap()
        val front: String
        val back: String
        val audioFile = firstSound(field["VocabAudio"].orEmpty()) ?: raw.firstNotNullOfOrNull(::firstSound)

        if ("VocabKanji" in field && "VocabFurigana" in field && "VocabDefSC" in field) {
            val reading = cleanText(field["VocabFurigana"].orEmpty())
            front = cleanText(field["VocabKanji"].orEmpty()).ifEmpty { reading }
            val meaning = cleanText(field["VocabDefSC"].orEmpty()).ifEmpty { cleanText(field["VocabDefTC"].orEmpty()) }
            val example = listOf("SentKanji1", "SentDefSC1").map { cleanText(field[it].orEmpty()) }
                .filter { it.isNotEmpty() }.joinToString("\n")
            back = listOf(reading, meaning).filter { it.isNotEmpty() }.joinToString("\n")
                .let { if (it.isNotEmpty() && example.isNotEmpty()) "$it\n\n$example" else it + example }
        } else {
            val text = raw.map(::cleanText).filter { it.isNotEmpty() }
            front = text.firstOrNull().orEmpty()
            back = text.drop(1).joinToString("\n")
        }

        if (front.isBlank() || back.isBlank()) return null
        return Note(front, back, audioFile)
    }

    private fun firstSound(text: String): String? =
        sound.find(text)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotEmpty() }

    private fun cleanText(raw: String): String = sound.replace(raw, "")
        .replace("\r\n", "\n")
        .replace('\r', '\n')
        .replace(lineBreak, "\n")
        .replace(htmlTag, "")
        .replace("&nbsp;", " ")
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace(blankLines, "\n\n")
        .trim()
}
