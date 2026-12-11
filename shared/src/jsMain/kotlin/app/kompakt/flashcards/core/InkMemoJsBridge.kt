@file:OptIn(ExperimentalJsExport::class)

package app.kompakt.flashcards.core

@JsExport
fun emptyLibrary(): String =
    bridgeEmptyLibrary()

@JsExport
fun validateLibrary(text: String): String =
    bridgeValidateLibrary(text)

@JsExport
fun audioEntry(front: String, back: String): String =
    bridgeAudioEntry(front, back)

@JsExport
fun audioEntries(text: String): Array<String> =
    bridgeAudioEntries(text)

@JsExport
fun localStudyDay(time: Double): Double =
    bridgeLocalStudyDay(time)

@JsExport
fun plainText(value: String): String =
    bridgePlainText(value)

@JsExport
fun searchLibrary(text: String, query: String): String =
    bridgeSearchLibrary(text, query)

@JsExport
fun describeCard(front: String, back: String): String =
    bridgeDescribeCard(front, back)

@JsExport
fun importDeckFiles(text: String, filesJson: String, now: Double): String =
    bridgeImportDeckFiles(text, filesJson, now)

@JsExport
fun editLibrary(text: String, operation: String, payload: String, now: Double): String =
    bridgeEditLibrary(text, operation, payload, now)

@JsExport
fun deckTextExport(text: String, id: String): String =
    bridgeDeckTextExport(text, id)

@JsExport
fun deckZipExport(text: String, id: String, folder: Boolean): ByteArray =
    bridgeDeckZipExport(text, id, folder)

@JsExport
fun splitLibrary(text: String): String =
    bridgeSplitLibrary(text)

@JsExport
fun mergeSplitLibrary(text: String, catalog: String?, progress: String?, legacy: String?): String =
    bridgeMergeSplitLibrary(text, catalog, progress, legacy)

@JsExport
class DesktopStudy(text: String, options: String, time: Double) {
    private val study = BridgeStudy(text, options, time)

    fun action(text: String, command: String, input: String, time: Double): String =
        study.action(text, command, input, time)
}
