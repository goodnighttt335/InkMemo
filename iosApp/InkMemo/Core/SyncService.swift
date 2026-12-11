
import Foundation

@MainActor
enum SyncService {
    enum Scope { case library, audio, both }

    private static let catalogName = "catalog.json.gz"
    private static let progressName = "progress.json.gz"
    private static let manifestName = "audio-manifest.json.gz"
    private static let audioName = "word-audio.zip"
    private static let jsonLimit = 32 * 1024 * 1024
    private static let archiveLimit = 512 * 1024 * 1024

    private struct Split: Decodable {
        let catalog: String
        let progress: String
        let hash: String
    }

    private struct Merge: Decodable {
        let library: String
        let catalog: String
        let progress: String
        let hash: String
        let added: Int
        let updated: Int
        let writeCatalog: Bool
        let writeProgress: Bool
    }

    private struct Pack: Codable {
        let file: String
        let size: Int
        let entries: [String]
    }

    private struct Manifest: Codable {
        let version: Int
        var packs: [Pack]
    }

    private struct Transfer {
        var downloaded = 0
        var uploaded = 0

        var summary: String {
            let format = ByteCountFormatter()
            format.countStyle = .file
            return "下载 \(format.string(fromByteCount: Int64(downloaded))) · 上传 \(format.string(fromByteCount: Int64(uploaded)))"
        }
    }

    static func run(_ scope: Scope, store: AppStore) async {
        guard !store.syncing else { return }
        store.syncing = true
        defer { store.syncing = false }
        do {
            guard let config = store.settings.dav else { throw InkError("请先在设置中配置坚果云 WebDAV。") }
            let dav = try WebDavClient(configuration: config, password: DavPassword.load())
            defer { dav.close() }
            switch scope {
            case .library:
                store.notify(try await syncLibrary(store, dav))
            case .audio:
                store.notify(try await syncAudio(store, dav))
            case .both:
                let library = try await syncLibrary(store, dav)
                store.notify(library)
                do { store.notify(library + "\n" + (try await syncAudio(store, dav))) }
                catch { store.notify(library + "\n离线录音同步失败：\(error.localizedDescription)") }
            }
        } catch {
            store.notify(error.localizedDescription)
        }
    }

    private static func unpack(_ bytes: Data, fields: [String], store: AppStore) throws -> String {
        let text = try store.core.gunzip(data: bytes)
        guard text.utf8.count <= jsonLimit,
              let value = try JSONSerialization.jsonObject(with: Data(text.utf8)) as? [String: Any],
              value["version"] as? Int == 1, fields.allSatisfy({ value[$0] is [Any] }) else {
            throw InkError("远端同步文件格式无效。")
        }
        return text
    }

    private static func syncLibrary(_ store: AppStore, _ dav: WebDavClient) async throws -> String {
        guard store.canWriteLibrary, store.canWriteSettings else { throw InkError("请先恢复本地词库或设置文件。") }
        let original = store.libraryText
        let local: Split = try readJSON(store.call("split", text: original))
        let checkpoint = store.settings.catalog
        let catalog = try await dav.read(catalogName, limit: jsonLimit, etag: checkpoint?.hash == local.hash ? checkpoint?.etag : nil)
        let progress = try await dav.read(progressName, limit: jsonLimit)
        let legacy = catalog == nil ? try await dav.read("library.json", limit: jsonLimit) : nil
        var transfer = Transfer(downloaded: (catalog?.body?.count ?? 0) + (progress?.body?.count ?? 0) + (legacy?.body?.count ?? 0))
        var fields: [String: Any] = [:]
        if let catalog {
            fields["catalog"] = try catalog.body.map { try unpack($0, fields: ["cards", "decks", "folders"], store: store) } ?? local.catalog
        }
        if let bytes = progress?.body { fields["progress"] = try unpack(bytes, fields: ["entries"], store: store) }
        if let bytes = legacy?.body { fields["legacy"] = try utf8(bytes) }
        let merged: Merge = try readJSON(store.call("mergeSplit", text: original, fields))
        if catalog == nil { try await dav.ensureFolder() }
        if merged.writeProgress {
            let data = try store.core.gzip(text: merged.progress)
            _ = try await dav.write(progressName, data: data, prior: progress?.version)
            transfer.uploaded += data.count
        }
        var saved = catalog?.version
        if merged.writeCatalog {
            let data = try store.core.gzip(text: merged.catalog)
            saved = try await dav.write(catalogName, data: data, prior: catalog?.version)
            transfer.uploaded += data.count
        }

        // A study session or import may have written the library while the requests were in flight.
        let applied: Merge = store.libraryText == original ? merged : try readJSON(store.call("mergeSplit", fields))
        try store.setLibrary(applied.library)
        var settings = store.settings
        settings.catalog = saved?.etag.map { Checkpoint(hash: merged.hash, etag: $0) }
        try store.storeSettings(settings)
        return "词库同步完成 · 新增 \(applied.added) 张 · 更新 \(applied.updated) 张 · \(transfer.summary)"
    }

    private static func syncAudio(_ store: AppStore, _ dav: WebDavClient) async throws -> String {
        guard store.canWriteSettings else { throw InkError("请先恢复本地设置文件。") }
        let manifest = try await dav.read(manifestName, limit: jsonLimit)
        var transfer = Transfer(downloaded: manifest?.body?.count ?? 0)
        var pulled = 0
        var pushed = 0
        if let source = manifest?.body {
            var index: Manifest = try readJSON(unpack(source, fields: ["packs"], store: store))
            var remote = Set<String>()
            var observed: [String: [String]] = [:]
            var known = Set(try store.audioEntries().keys)
            for pack in index.packs {
                guard pack.file.range(of: #"^[A-Za-z0-9_-]+\.zip\z"#, options: .regularExpression) != nil,
                      (1...archiveLimit).contains(pack.size), pack.entries.allSatisfy(ImportExportService.isClip) else {
                    throw InkError("远端音频包清单格式无效。")
                }
                let cached = store.settings.observedPacks?[pack.file]
                let expected = cached ?? pack.entries
                if expected.allSatisfy(known.contains) {
                    remote.formUnion(expected)
                    observed[pack.file] = cached
                    continue
                }
                guard let bytes = try await dav.read("audio-packs/\(pack.file)", limit: archiveLimit)?.body else {
                    throw InkError("找不到远端音频分包 \(pack.file)。")
                }
                transfer.downloaded += bytes.count
                let clips = try ImportExportService.audioEntries(bytes, core: store.core)
                guard !clips.isEmpty || pack.entries.isEmpty else { throw InkError("音频分包和远端清单不匹配。") }
                if Set(clips.keys) != Set(pack.entries) { observed[pack.file] = clips.keys.sorted() }
                pulled += try store.mergeAudio(clips)
                remote.formUnion(clips.keys)
                known.formUnion(clips.keys)
            }
            let delta = try store.audioEntries().filter { !remote.contains($0.key) }
            pushed = delta.count
            if !delta.isEmpty {
                try await dav.ensureFolder(["audio-packs"])
                let file = "pack-\(UUID().uuidString.lowercased()).zip"
                let bytes = try ImportExportService.archive(delta, core: store.core)
                _ = try await dav.write("audio-packs/\(file)", data: bytes, prior: nil)
                index.packs.append(Pack(file: file, size: bytes.count, entries: delta.keys.sorted()))
                let next = try store.core.gzip(text: utf8(JSONEncoder().encode(index)))
                _ = try await dav.write(manifestName, data: next, prior: manifest?.version)
                transfer.uploaded += bytes.count + next.count
            }
            var settings = store.settings
            settings.observedPacks = observed
            settings.audio = nil
            try store.storeSettings(settings)
        } else {
            let local = try store.audioEntries()
            let signature = try store.call("hash", text: local.keys.sorted().joined(separator: "\n"))
            let checkpoint = store.settings.audio
            let download = try await dav.read(audioName, limit: archiveLimit, etag: checkpoint?.hash == signature ? checkpoint?.etag : nil)
            if let download, download.body == nil { return "离线录音已同步 · 远端音频包未变化" }
            transfer.downloaded += download?.body?.count ?? 0
            var remote = try download?.body.map { try ImportExportService.audioEntries($0, core: store.core) } ?? [:]
            pulled = try store.mergeAudio(remote)
            let delta = try store.audioEntries().filter { remote[$0.key] == nil }
            pushed = delta.count
            var saved = download?.version
            if !delta.isEmpty {
                if download == nil { try await dav.ensureFolder() }
                remote.merge(delta) { old, _ in old }
                let bytes = try ImportExportService.archive(remote, core: store.core)
                saved = try await dav.write(audioName, data: bytes, prior: download?.version)
                transfer.uploaded += bytes.count
            }
            let mergedHash = try store.call("hash", text: remote.keys.sorted().joined(separator: "\n"))
            var settings = store.settings
            settings.audio = saved?.etag.map { Checkpoint(hash: mergedHash, etag: $0) }
            settings.observedPacks = nil
            try store.storeSettings(settings)
        }
        return "离线录音同步完成 · 下载 \(pulled) 条 · 上传 \(pushed) 条 · \(transfer.summary)"
    }
}
