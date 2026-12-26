
import Foundation
import InkMemoCore
import Security
import SwiftUI

struct InkError: LocalizedError {
    let message: String
    init(_ message: String) { self.message = message }
    var errorDescription: String? { message }
}

func readJSON<T: Decodable>(_ text: String, as type: T.Type = T.self) throws -> T {
    try JSONDecoder().decode(type, from: Data(text.utf8))
}

func jsonText(_ value: Any) throws -> String {
    let data = try JSONSerialization.data(withJSONObject: value, options: [.fragmentsAllowed])
    return String(decoding: data, as: UTF8.self)
}

func utf8(_ data: Data) throws -> String {
    guard let text = String(data: data, encoding: .utf8) else { throw InkError("文件必须使用 UTF-8 编码。") }
    return text
}

func nowMillis() -> Double { Date().timeIntervalSince1970 * 1000 }

struct Folder: Decodable, Identifiable {
    let id: String
    let parent: String?
    let name: String
    let pos: Int
}

struct Deck: Decodable, Identifiable {
    let id: String
    let folder: String?
    let name: String
    let pos: Int
    let spell: Bool?
}

struct SpellReview: Decodable {
    let due: Double?
}

struct Card: Decodable, Identifiable {
    let id: String
    let deck: String
    let front: String
    let back: String
    let star: Bool
    let mastered: Bool?
    let reps: Int?
    let due: Double?
    let last: Double?
    let firstDay: Int?
    let relearn: Bool?
    let spellReview: SpellReview?

    var isLearned: Bool { mastered == true || (reps ?? 0) > 0 }

    func isDue(at time: Double) -> Bool {
        mastered != true && (reps ?? 0) > 0 && (relearn == true || (due ?? 0) <= time)
    }

    func isSpellDue(at time: Double) -> Bool {
        guard mastered != true, let spellDue = spellReview?.due else { return false }
        return spellDue <= time
    }
}

struct Library: Decodable {
    var folders: [Folder] = []
    var decks: [Deck] = []
    var cards: [Card] = []
    var newStudyDay: Int?
    var newCardsStudied: Int?
    var newCardsStudiedByDeck: [String: Int]?
}

struct CardDescription: Decodable {
    let reading: String?
    let meaning: String
    let definitions: [String]
    let examples: [String]
    let speech: String?
    let language: String?
}

struct LibraryEdit: Decodable {
    let library: String
    let id: String
}

struct SearchResults: Decodable {
    let cards: [Card]
    let decks: [Deck]
    let folders: [SearchFolder]
    struct SearchFolder: Decodable { let id: String }
}

struct Settings: Codable {
    var white: Bool?
    var fontScale: Int?
    var motion: Bool?
    var haptics: Bool?
    var autoSpeak: Bool?
    var shuffle: Bool?
    var dailyLimit: Int?
    var limits: [String: Int]?
    var history: [Int: [String: Int]]?
    var dav: DavConfiguration?
    var catalog: Checkpoint?
    var audio: Checkpoint?
    var observedPacks: [String: [String]]?
}

struct Checkpoint: Codable {
    let hash: String
    let etag: String
}

struct DavConfiguration: Codable, Equatable {
    var server = "https://dav.jianguoyun.com/dav/"
    var account = ""
    var directory = "CardsSync"
}

enum DavPassword {
    private static let query: [String: Any] = [
        kSecClass as String: kSecClassGenericPassword,
        kSecAttrService as String: "com.liangye.inkmemo.webdav",
        kSecAttrAccount as String: "app-password"
    ]

    static func load() throws -> String {
        var request = query
        request[kSecReturnData as String] = true
        request[kSecMatchLimit as String] = kSecMatchLimitOne
        var result: CFTypeRef?
        let status = SecItemCopyMatching(request as CFDictionary, &result)
        if status == errSecItemNotFound { return "" }
        guard status == errSecSuccess, let data = result as? Data else {
            throw InkError("读取 WebDAV 密码失败（\(status)）。")
        }
        return try utf8(data)
    }

    static func save(_ password: String) throws {
        let attributes = [kSecValueData as String: Data(password.utf8)]
        var status = SecItemUpdate(query as CFDictionary, attributes as CFDictionary)
        if status == errSecItemNotFound {
            var item = query.merging(attributes) { _, value in value }
            item[kSecAttrAccessible as String] = kSecAttrAccessibleWhenUnlockedThisDeviceOnly
            status = SecItemAdd(item as CFDictionary, nil)
        }
        guard status == errSecSuccess else { throw InkError("保存 WebDAV 密码失败（\(status)）。") }
    }
}

@MainActor
final class AppStore: ObservableObject {
    let core = IosBridge()
    let audioPlayer = AudioPlayer()
    let directory = URL.documentsDirectory
    @Published private(set) var library = Library()
    @Published private(set) var libraryText = ""
    @Published private(set) var settings = Settings()
    @Published var notice: String?
    @Published var syncing = false
    private(set) var canWriteLibrary = true
    private(set) var canWriteSettings = true
    private var toastTask: Task<Void, Never>?
    private var cachedAudio: [String: Data]?
    private var descriptionCache: [String: CardDescription] = [:]
    private var plainCache: [String: String] = [:]

    var libraryURL: URL { directory.appendingPathComponent("library.json") }
    var audioURL: URL { directory.appendingPathComponent("word-audio.zip") }
    var settingsURL: URL { directory.appendingPathComponent("settings.json") }

    init() {
        do {
            let text = FileManager.default.fileExists(atPath: libraryURL.path)
                ? try utf8(Data(contentsOf: libraryURL)) : core.emptyLibrary()
            libraryText = try call("validate", text: text)
            library = try readJSON(libraryText)
        } catch {
            canWriteLibrary = false
            notice = "读取本地词库失败：\(error.localizedDescription)"
        }
        do {
            if FileManager.default.fileExists(atPath: settingsURL.path) {
                settings = try JSONDecoder().decode(Settings.self, from: Data(contentsOf: settingsURL))
            }
        } catch {
            canWriteSettings = false
            notice = "读取本地设置失败：\(error.localizedDescription)"
        }
    }

    func call(_ operation: String, text: String? = nil, _ fields: [String: Any] = [:], time: Double = nowMillis()) throws -> String {
        try core.call(operation: operation, text: text ?? libraryText, payload: jsonText(fields), time: time)
    }

    func setLibrary(_ text: String) throws {
        guard canWriteLibrary else { throw InkError("请先恢复 Documents 中的词库文件。") }
        let parsed: Library = try readJSON(text)
        if text != libraryText || !FileManager.default.fileExists(atPath: libraryURL.path) {
            try Data(text.utf8).write(to: libraryURL, options: .atomic)
            libraryText = text
            library = parsed
        }
    }

    func storeSettings(_ value: Settings) throws {
        guard canWriteSettings else { throw InkError("请先恢复 Documents 中的设置文件。") }
        try JSONEncoder().encode(value).write(to: settingsURL, options: .atomic)
        settings = value
    }

    func updateSettings(_ update: (inout Settings) -> Void) {
        perform {
            var value = settings
            update(&value)
            try storeSettings(value)
        }
    }

    @discardableResult
    func edit(_ operation: String, _ fields: [String: Any]) throws -> String {
        let edited: LibraryEdit = try readJSON(call("edit", ["operation": operation, "fields": fields]))
        try setLibrary(edited.library)
        return edited.id
    }

    func notify(_ text: String) {
        toastTask?.cancel()
        notice = text
        toastTask = Task {
            try? await Task.sleep(nanoseconds: 4_600_000_000)
            if !Task.isCancelled { notice = nil }
        }
    }

    func perform(_ action: () throws -> Void) {
        do { try action() } catch { notify(error.localizedDescription) }
    }

    func currentCard(_ id: String) -> Card? { library.cards.first { $0.id == id } }

    func description(_ card: Card) -> CardDescription? {
        let key = "\(card.front)\u{0}\(card.back)"
        if let cached = descriptionCache[key] { return cached }
        guard let parsed: CardDescription = try? readJSON(call("describe", text: "", ["front": card.front, "back": card.back])) else {
            return nil
        }
        if descriptionCache.count > 2000 { descriptionCache.removeAll(keepingCapacity: true) }
        descriptionCache[key] = parsed
        return parsed
    }

    func plain(_ text: String) -> String {
        if let cached = plainCache[text] { return cached }
        if !text.contains("<") && !text.contains("&") && !text.contains("\n") && !text.contains("\r") {
            return text
        }
        let result = (try? call("plain", text: text)) ?? text
        if plainCache.count > 2000 { plainCache.removeAll(keepingCapacity: true) }
        plainCache[text] = result
        return result
    }

    func day(_ time: Double = nowMillis()) -> Int {
        (try? call("day", text: "", time: time)).flatMap { Int($0) } ?? 0
    }

    func activity(through today: Int) -> [Int: Set<String>] {
        var days = (settings.history ?? [:]).mapValues { Set($0.keys) }
        let cutoff = Double(today - 91) * 86_400_000
        for card in library.cards {
            if let first = card.firstDay, (today - 90...today).contains(first) {
                days[first, default: []].insert(card.id)
            }
            if let last = card.last, last > cutoff {
                let reviewed = day(last)
                if reviewed <= today { days[reviewed, default: []].insert(card.id) }
            }
        }
        return days
    }

    func streak(through today: Int, activity: [Int: Set<String>]) -> Int {
        let start = activity[today]?.isEmpty == false ? today : today - 1
        return (0...90).prefix { activity[start - $0]?.isEmpty == false }.count
    }

    func recordRating(_ id: String, at time: Double, delta: Int) {
        let day = day(time)
        updateSettings {
            var history = $0.history ?? [:]
            history[day, default: [:]][id, default: 0] += delta
            if (history[day]?[id] ?? 0) <= 0 { history[day]?.removeValue(forKey: id) }
            $0.history = history.filter { $0.key >= day - 90 && !$0.value.isEmpty }
        }
    }

    func audioEntries() throws -> [String: Data] {
        if let cachedAudio { return cachedAudio }
        guard FileManager.default.fileExists(atPath: audioURL.path) else { return [:] }
        let entries = try ImportExportService.audioEntries(Data(contentsOf: audioURL), core: core)
        cachedAudio = entries
        return entries
    }

    func writeAudio(_ entries: [String: Data]) throws {
        try ImportExportService.archive(entries, core: core).write(to: audioURL, options: .atomic)
        cachedAudio = entries
    }

    @discardableResult
    func mergeAudio(_ incoming: [String: Data]) throws -> Int {
        var local = try audioEntries()
        let before = local.count
        local.merge(incoming) { old, _ in old }
        if local.count > before { try writeAudio(local) }
        return local.count - before
    }

    func play(_ card: Card, manual: Bool = true) {
        let key = try? call("audioEntry", text: "", ["front": card.front, "back": card.back])
        let clip = key.flatMap { try? audioEntries()[$0] }
        let info = description(card)
        let english = card.front.range(of: "[A-Za-z]", options: .regularExpression) != nil
            && card.front.range(of: "[^\\u0000-\\u007f]", options: .regularExpression) == nil
        let language = info?.language ?? (english ? "en" : "ja")
        let word = info?.speech ?? plain(card.front)
        if !audioPlayer.play(clip: clip, word: word, language: language), manual {
            notify("未找到可用录音或离线语音。")
        }
    }

    func triggerHaptic() {
        if settings.haptics != false { UISelectionFeedbackGenerator().selectionChanged() }
    }
}
