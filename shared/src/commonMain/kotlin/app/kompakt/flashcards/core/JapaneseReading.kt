package app.kompakt.flashcards.core

private val kana = Regex("[ぁ-ゖァ-ヺｦ-ﾝ]")

private fun isReadingLine(text: String): Boolean = text.isNotEmpty() && text.all { ch ->
    ch in '\u3040'..'\u309F' ||
        ch in '\u30A0'..'\u30FF' ||
        ch in '\uFF66'..'\uFF9F' ||
        ch in 'A'..'Z' ||
        ch in 'a'..'z' ||
        ch in '\u00C0'..'\u024F' ||
        ch.isDigit() ||
        ch == 'ー' || ch == '～' || ch == '〜' || ch == '+' ||
        ch.category == CharCategory.SPACE_SEPARATOR ||
        ch.category == CharCategory.DASH_PUNCTUATION ||
        ch.category == CharCategory.START_PUNCTUATION ||
        ch.category == CharCategory.END_PUNCTUATION ||
        ch.category == CharCategory.CONNECTOR_PUNCTUATION ||
        ch.category == CharCategory.OTHER_PUNCTUATION ||
        ch.category == CharCategory.INITIAL_QUOTE_PUNCTUATION ||
        ch.category == CharCategory.FINAL_QUOTE_PUNCTUATION
}

/** JLPT cards put the reading first on the back. Loanwords may have only a gloss there. */
fun Card.japaneseReading(): String? {
    val reading = RichText.plain(back).lineSequence().firstOrNull().orEmpty().trim()
    if (kana.containsMatchIn(reading) && isReadingLine(reading)) return reading
    return RichText.plain(front).trim().takeIf(kana::containsMatchIn)
}

/** Stable across devices and reimports, even for distinct cards with the same written word. */
fun Card.offlineAudioEntry(): String {
    val key = (front.trim() + '\u0000' + back.trim()).encodeToByteArray()
    return "words/${platformSha256Hex(key)}.mp3"
}
