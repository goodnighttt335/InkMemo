package app.kompakt.flashcards.core

private val kana = Regex("[ぁ-ゖァ-ヺｦ-ﾝ]")
private val readingLine = Regex("""[\p{sc=Hiragana}\p{sc=Katakana}\p{sc=Latin}\p{N}\p{P}\p{Zs}ー～〜+]+""")

/** JLPT cards put the reading first on the back. Loanwords may have only a gloss there. */
fun Card.japaneseReading(): String? {
    val reading = RichText.plain(back).lineSequence().firstOrNull().orEmpty().trim()
    if (kana.containsMatchIn(reading) && readingLine.matches(reading)) return reading
    return RichText.plain(front).trim().takeIf(kana::containsMatchIn)
}

/** Stable across devices and reimports, even for distinct cards with the same written word. */
fun Card.offlineAudioEntry(): String {
    val key = (front.trim() + '\u0000' + back.trim()).encodeToByteArray()
    return "words/${platformSha256Hex(key)}.mp3"
}
