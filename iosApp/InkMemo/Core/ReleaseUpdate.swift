import Foundation
import UIKit

struct ReleaseUpdateInfo: Equatable {
    let currentVersion: String
    let latestTag: String
    let latestVersion: String
    let hasUpdate: Bool
    let notes: String
    let downloadURL: URL
}

enum ReleaseUpdate {
    static var currentVersion: String {
        Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? "0.0.0"
    }

    static func isNewer(_ latest: String, than current: String) -> Bool {
        let l = latest.trimmingCharacters(in: CharacterSet(charactersIn: "vV")).split(separator: ".").map { Int($0) ?? 0 }
        let c = current.trimmingCharacters(in: CharacterSet(charactersIn: "vV")).split(separator: ".").map { Int($0) ?? 0 }
        let count = max(l.count, c.count, 3)
        for index in 0..<count {
            let lv = index < l.count ? l[index] : 0
            let cv = index < c.count ? c[index] : 0
            if lv != cv { return lv > cv }
        }
        return false
    }

    static func check() async throws -> ReleaseUpdateInfo {
        #if APP_STORE
        guard let lookupURL = URL(string: "https://itunes.apple.com/lookup?bundleId=com.liangye.inkmemo") else {
            throw InkError("更新地址无效。")
        }
        var request = URLRequest(url: lookupURL, cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: 15)
        let (data, response) = try await URLSession.shared.data(for: request)
        guard let http = response as? HTTPURLResponse, http.statusCode == 200 else {
            throw InkError("无法连接到 App Store。")
        }
        let json = try JSONSerialization.jsonObject(with: data) as? [String: Any]
        let first = (json?["results"] as? [[String: Any]])?.first
        let latestVersion = (first?["version"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines) ?? currentVersion
        let notes = (first?["releaseNotes"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let trackID = (first?["trackId"] as? NSNumber)?.stringValue
        let storeURL = URL(string: trackID.map { "itms-apps://apps.apple.com/app/id\($0)" } ?? "itms-apps://apps.apple.com/search?term=InkMemo")!
        return ReleaseUpdateInfo(
            currentVersion: currentVersion,
            latestTag: "v\(latestVersion)",
            latestVersion: latestVersion,
            hasUpdate: isNewer(latestVersion, than: currentVersion),
            notes: notes,
            downloadURL: storeURL
        )
        #else
        guard let policyURL = URL(string: "https://github.com/goodnighttt335/InkMemo/releases/latest/download/version.json") else {
            throw InkError("更新地址无效。")
        }
        let request = URLRequest(url: policyURL, cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: 15)
        let (data, response) = try await URLSession.shared.data(for: request)
        guard let http = response as? HTTPURLResponse, http.statusCode == 200, data.count <= 16 * 1024 else {
            throw InkError("无法取得更新信息，请检查网络后重试。")
        }
        guard let obj = try JSONSerialization.jsonObject(with: data) as? [String: Any],
              let tag = (obj["tag"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines),
              tag.range(of: "^v[0-9]+\\.[0-9]+\\.[0-9]+$", options: .regularExpression) != nil,
              let downloadURL = URL(string: "https://github.com/goodnighttt335/InkMemo/releases/tag/\(tag)") else {
            throw InkError("更新清单格式无效。")
        }
        let latestVersion = String(tag.dropFirst())
        let notes = (obj["notes"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        return ReleaseUpdateInfo(
            currentVersion: currentVersion,
            latestTag: tag,
            latestVersion: latestVersion,
            hasUpdate: isNewer(latestVersion, than: currentVersion),
            notes: notes,
            downloadURL: downloadURL
        )
        #endif
    }

    @MainActor
    static func checkAndPrompt(nav: AppNavigator, store: AppStore, manual: Bool) async {
        do {
            let info = try await check()
            guard info.hasUpdate else {
                if manual { store.notify("当前已是最新版 v\(info.currentVersion)。") }
                return
            }
            guard nav.modal == nil else { return }
            let header = "当前版本 v\(info.currentVersion) → \(info.latestTag)"
            let body = info.notes.isEmpty ? header : "\(header)\n\n\(info.notes)"
            nav.modal = .confirm(Confirmation(title: "发现新版本", message: body) {
                UIApplication.shared.open(info.downloadURL)
            })
        } catch {
            if manual { store.notify(error.localizedDescription) }
        }
    }
}
