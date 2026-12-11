
import Foundation
import InkMemoCore
import SQLite3

@MainActor
enum ImportExportService {
    private static let archiveLimit = 512 * 1024 * 1024
    private static let textLimit = 32 * 1024 * 1024
    private static let clipLimit = 1024 * 1024
    private static let marker = "cards-audio-v1"
    private static let textExtensions = ["txt", "csv", "tsv", "md", "markdown", "text"]

    static func isClip(_ name: String) -> Bool {
        name.range(of: #"^words/[a-f0-9]{64}\.mp3\z"#, options: .regularExpression) != nil
    }

    private static func unpack(_ bytes: Data, core: IosBridge, limit: Int32 = Int32(archiveLimit)) throws -> [String: Data] {
        guard bytes.count <= archiveLimit else { throw InkError("压缩包超过 512 MB。") }
        return try core.unzip(data: bytes, maximumEntryBytes: limit).reduce(into: [:]) { entries, entry in
            guard entries.updateValue(entry.data, forKey: entry.name) == nil else {
                throw InkError("压缩包中有重复条目。")
            }
        }
    }

    private static func clips(_ entries: [String: Data]) throws -> [String: Data] {
        guard entries[marker] != nil else { throw InkError("该文件缺少墨记离线音频标识。") }
        let clips = entries.filter { isClip($0.key) }
        guard clips.count <= 50_000, clips.values.allSatisfy({ (1...clipLimit).contains($0.count) }) else {
            throw InkError("离线音频包包含无效条目。")
        }
        return clips
    }

    static func audioEntries(_ bytes: Data, core: IosBridge) throws -> [String: Data] {
        try clips(unpack(bytes, core: core))
    }

    private static func zip(_ entries: [String: Data], core: IosBridge) throws -> Data {
        let zip = try core.zip(entries: entries.sorted { $0.key < $1.key }.map {
            IosArchiveEntry(name: $0.key, data: $0.value)
        })
        guard zip.count <= archiveLimit else { throw InkError("压缩包超过 512 MB。") }
        return zip
    }

    static func archive(_ entries: [String: Data], core: IosBridge) throws -> Data {
        var withMarker = entries
        withMarker[marker] = Data("1".utf8)
        _ = try clips(withMarker)
        return try zip(withMarker, core: core)
    }

    private struct ImportResult: Decodable {
        let library: String
        let summary: String
        let warnings: [String]
    }

    static func importFile(_ url: URL, into store: AppStore) throws -> String {
        guard store.canWriteLibrary else { throw InkError("请先恢复 Documents 中的词库文件。") }
        let scoped = url.startAccessingSecurityScopedResource()
        defer { if scoped { url.stopAccessingSecurityScopedResource() } }
        let ext = url.pathExtension.lowercased()
        let limit = ["apkg", "zip"].contains(ext) ? archiveLimit : textLimit
        let properties = try url.resourceValues(forKeys: [.fileSizeKey, .isRegularFileKey])
        guard properties.isRegularFile == true, let size = properties.fileSize, size <= limit else {
            throw InkError("文件无法读取或超过大小限制。")
        }
        let data = try Data(contentsOf: url)
        var next: String?
        var audio: [String: Data] = [:]
        var summary = ""
        func parseFiles(_ files: [[String: String]]) throws {
            let imported: ImportResult = try readJSON(store.call("importFiles", ["files": files]))
            next = imported.library
            summary = ([imported.summary] + imported.warnings.prefix(1)).joined(separator: " · ")
        }
        func mergeLibrary(_ bytes: Data) throws {
            guard bytes.count <= textLimit else { throw InkError("词库 JSON 超过 32 MB。") }
            next = try store.call("mergeLibrary", ["remote": utf8(bytes)])
            summary = "词库已合并"
        }
        switch ext {
        case "json":
            try mergeLibrary(data)
        case "apkg":
            let source = try unpack(data, core: store.core, limit: 256 * 1024 * 1024)
            let result = try readAnki(source, store: store)
            audio = result.audio
            try parseFiles(result.files)
        case "zip":
            let source = try unpack(data, core: store.core)
            if let library = source["library.json"] {
                try mergeLibrary(library)
                if let pack = source["word-audio.zip"] { audio = try audioEntries(pack, core: store.core) }
            } else if source[marker] != nil {
                audio = try clips(source)
            } else {
                let files = try source.keys.sorted().compactMap { name -> [String: String]? in
                    let path = name.split(separator: "/", omittingEmptySubsequences: false)
                    guard textExtensions.contains((name as NSString).pathExtension.lowercased()),
                          !name.contains("\\"),
                          path.allSatisfy({ !$0.isEmpty && $0 != "." && $0 != ".." && $0 != "__MACOSX" }),
                          let bytes = source[name], bytes.count <= textLimit else { return nil }
                    return ["path": name, "content": try utf8(bytes)]
                }
                guard !files.isEmpty else { throw InkError("ZIP 中没有可导入的词库、牌组或离线音频。") }
                try parseFiles(files)
            }
        case let value where textExtensions.contains(value):
            try parseFiles([["path": url.lastPathComponent, "content": utf8(data)]])
        default:
            throw InkError("此文件格式不受支持。")
        }
        let added = audio.isEmpty ? 0 : try store.mergeAudio(audio)
        if let next { try store.setLibrary(next) }
        return [summary, "新增 \(added) 条离线录音"].filter { !$0.isEmpty }.joined(separator: " · ")
    }

    static func exportBackup(_ store: AppStore) throws -> URL {
        guard store.canWriteLibrary else { throw InkError("请先恢复 Documents 中的词库文件。") }
        let stamp = ISO8601DateFormatter().string(from: Date()).replacingOccurrences(of: ":", with: "-")
        let audio = try archive(store.audioEntries(), core: store.core)
        let data = try zip(["library.json": Data(store.libraryText.utf8), "word-audio.zip": audio], core: store.core)
        return try export(data, name: "InkMemo-\(stamp).zip")
    }

    static func exportDeck(_ deck: Deck, store: AppStore) throws -> URL {
        let text = try store.call("deckText", ["id": deck.id])
        return try export(Data(text.utf8), name: safeName(deck.name) + ".txt")
    }

    static func exportItems(_ id: String, name: String, folder: Bool, store: AppStore) throws -> URL {
        let bytes = try store.core.deckZip(text: store.libraryText, id: id, folder: folder)
        return try export(bytes, name: safeName(name) + ".zip")
    }

    private static func safeName(_ name: String) -> String {
        name.replacingOccurrences(of: #"[/\\:\p{Cc}]"#, with: "-", options: .regularExpression)
    }

    private static func export(_ bytes: Data, name: String) throws -> URL {
        let folder = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString, isDirectory: true)
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        let url = folder.appendingPathComponent(name)
        try bytes.write(to: url, options: .atomic)
        return url
    }

    private struct AnkiDeck: Decodable { let name: String }
    private struct AnkiModel: Decodable {
        struct Field: Decodable { let name: String }
        let flds: [Field]
    }

    private static func readAnki(_ entries: [String: Data], store: AppStore) throws
        -> (files: [[String: String]], audio: [String: Data]) {
        guard let collection = entries["collection.anki21"] ?? (entries["collection.anki21b"] == nil ? entries["collection.anki2"] : nil) else {
            throw InkError("请在 Anki 导出时勾选「兼容旧版」。")
        }
        let url = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString + ".sqlite")
        try collection.write(to: url, options: .atomic)
        defer { try? FileManager.default.removeItem(at: url) }
        var db: OpaquePointer?
        defer { if let db { sqlite3_close(db) } }
        guard sqlite3_open_v2(url.path, &db, SQLITE_OPEN_READONLY, nil) == SQLITE_OK, let db else {
            throw InkError("无法打开 Anki 数据库。")
        }
        guard sqlite3_exec(db, "PRAGMA trusted_schema=OFF", nil, nil, nil) == SQLITE_OK else {
            throw InkError("无法读取 Anki 数据库配置。")
        }
        func query(_ sql: String, row: (OpaquePointer) throws -> Void) throws {
            var statement: OpaquePointer?
            defer { sqlite3_finalize(statement) }
            guard sqlite3_prepare_v2(db, sql, -1, &statement, nil) == SQLITE_OK, let statement else {
                throw InkError("Anki 数据库表结构不受支持。")
            }
            var result = sqlite3_step(statement)
            while result == SQLITE_ROW {
                try row(statement)
                result = sqlite3_step(statement)
            }
            guard result == SQLITE_DONE else { throw InkError("Anki 数据库读取中断。") }
        }
        func column(_ statement: OpaquePointer, _ index: Int32) -> String {
            sqlite3_column_text(statement, index).map { String(cString: $0) } ?? ""
        }
        var decks: [String: AnkiDeck] = [:]
        var models: [String: AnkiModel] = [:]
        try query("SELECT decks, models FROM col LIMIT 1") {
            decks = try readJSON(column($0, 0))
            models = try readJSON(column($0, 1))
        }
        var media: [String: String] = [:]
        if let bytes = entries["media"] {
            let index: [String: String] = try readJSON(utf8(bytes))
            for (key, name) in index.sorted(by: { $0.key < $1.key }) { media[name] = key }
        }
        let sound = try NSRegularExpression(pattern: #"\[sound:([^\]]+)\]"#, options: .caseInsensitive)
        func firstSound(_ value: String) -> String? {
            sound.firstMatch(in: value, range: NSRange(value.startIndex..., in: value))
                .flatMap { Range($0.range(at: 1), in: value) }
                .map { value[$0].trimmingCharacters(in: .whitespacesAndNewlines) }
        }
        func clean(_ value: String) -> String {
            store.plain(value.replacingOccurrences(of: #"\[sound:[^\]]*\]"#, with: "", options: [.regularExpression, .caseInsensitive]))
                .trimmingCharacters(in: .whitespacesAndNewlines)
        }
        func quote(_ value: String) -> String { "\"" + value.replacingOccurrences(of: "\"", with: "\"\"") + "\"" }
        var decksCSV: [String: [String]] = [:]
        var audio: [String: Data] = [:]
        try query("SELECT c.did, n.mid, n.flds FROM cards c JOIN notes n ON c.nid = n.id GROUP BY c.did, n.id ORDER BY MIN(c.id)") { statement in
            let raw = column(statement, 2).components(separatedBy: "\u{001F}")
            let names = models[column(statement, 1)]?.flds.map(\.name) ?? []
            let fields = Dictionary(Swift.zip(names, raw), uniquingKeysWith: { first, _ in first })
            func value(_ field: String) -> String { clean(fields[field] ?? "") }
            func localized(_ primary: String, _ fallback: String) -> String {
                let first = value(primary)
                return first.isEmpty ? value(fallback) : first
            }
            let front: String
            let back: String
            if fields["VocabKanji"] != nil && fields["VocabFurigana"] != nil && fields["VocabDefSC"] != nil {
                front = localized("VocabKanji", "VocabFurigana")
                let meaning = [value("VocabFurigana"), localized("VocabDefSC", "VocabDefTC")].filter { !$0.isEmpty }.joined(separator: "\n")
                let example = [value("SentKanji1"), localized("SentDefSC1", "SentDefTC1")].filter { !$0.isEmpty }.joined(separator: "\n")
                back = [meaning, example].filter { !$0.isEmpty }.joined(separator: "\n\n")
            } else {
                let plain = raw.map(clean).filter { !$0.isEmpty }
                front = plain.first ?? ""
                back = plain.dropFirst().joined(separator: "\n")
            }
            guard !front.isEmpty, !back.isEmpty else { return }
            let path = (decks[column(statement, 0)]?.name ?? "").components(separatedBy: "::")
                .map { safeName($0.trimmingCharacters(in: .whitespacesAndNewlines)) }
                .filter { !$0.isEmpty && $0 != "." && $0 != ".." }
                .joined(separator: "/")
            decksCSV[path.isEmpty ? "Anki" : path, default: ["front,back"]].append("\(quote(front)),\(quote(back))")
            if let reference = firstSound(fields["VocabAudio"] ?? "") ?? raw.lazy.compactMap(firstSound).first,
               let name = media[reference], let clip = entries[name], (1...clipLimit).contains(clip.count) {
                let key = try store.call("audioEntry", ["front": front, "back": back])
                if audio[key] == nil { audio[key] = clip }
            }
        }
        guard !decksCSV.isEmpty else { throw InkError("Anki 牌组没有可导入的文字卡片。") }
        let files = decksCSV.keys.sorted().map { ["path": "\($0).csv", "content": decksCSV[$0, default: []].joined(separator: "\n")] }
        return (files, audio)
    }
}
