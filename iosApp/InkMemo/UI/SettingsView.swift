
import SwiftUI

@MainActor
struct SettingsView: View {
    @EnvironmentObject private var store: AppStore
    @EnvironmentObject private var nav: AppNavigator

    var body: some View {
        VStack(spacing: 0) {
            PageHeader(title: "设置") {
                Text("iOS SwiftUI")
                    .inkFont(11.5, .heavy)
                    .padding(.horizontal, 10).padding(.vertical, 3)
                    .background(Ink.white, in: Capsule())
                    .overlay(Capsule().strokeBorder(Ink.black, lineWidth: 1.5))
            }
            ScrollView {
                VStack(spacing: 14) {
                    SettingsGroup {
                        SettingRow(title: "纯白高对比底色", value: store.settings.white == true ? "纯白" : "纸感", pill: true, solid: store.settings.white == true) {
                            store.updateSettings { $0.white = $0.white != true }
                        }
                        InkRule(dashed: true, width: 1.5)
                        SettingRow(title: "克制微动效", value: store.settings.motion == false ? "已关闭" : "已开启", pill: true, solid: store.settings.motion != false) {
                            store.updateSettings { $0.motion = $0.motion == false }
                        }
                        InkRule(dashed: true, width: 1.5)
                        SettingRow(title: "触感反馈", value: store.settings.haptics == false ? "已关闭" : "已开启", pill: true, solid: store.settings.haptics != false) {
                            store.updateSettings { $0.haptics = $0.haptics == false }
                        }
                        InkRule(dashed: true, width: 1.5)
                        SettingRow(title: "字号大小", value: "\(fontName) →") { nav.modal = .font }
                    }
                    SettingsGroup {
                        SettingRow(title: "默认每日新词目标", value: "\(store.settings.dailyLimit ?? 20) 张 →") { nav.modal = .goal(nil) }
                        InkRule(dashed: true, width: 1.5)
                        SettingRow(title: "桶内随机", value: store.settings.shuffle == false ? "已关闭" : "已开启", pill: true, solid: store.settings.shuffle != false) {
                            store.updateSettings { $0.shuffle = $0.shuffle == false }
                        }
                        InkRule(dashed: true, width: 1.5)
                        SettingRow(title: "翻面／拼对后自动朗读", value: store.settings.autoSpeak == false ? "已关闭" : "已开启", pill: true, solid: store.settings.autoSpeak != false) {
                            store.updateSettings { $0.autoSpeak = $0.autoSpeak == false }
                        }
                    }
                    SettingsGroup {
                        SettingRow(title: "坚果云 WebDAV 同步", value: store.settings.dav == nil ? "待配置 →" : "已配置 →") {
                            nav.screen = .webdav
                        }
                        InkRule(dashed: true, width: 1.5)
                        SettingRow(title: "从「文件」导入", value: ".apkg / .zip →") { nav.importing = true }
                        InkRule(dashed: true, width: 1.5)
                        SettingRow(title: "导出完整备份", value: "文件 / AirDrop →") {
                            store.perform { nav.export = ExportFile(url: try ImportExportService.exportBackup(store)) }
                        }
                        InkRule(dashed: true, width: 1.5)
                        SettingRow(title: "清理废弃离线音频", value: "扫描 →") { scanAudio() }
                            .disabled(store.syncing || !store.canWriteLibrary)
                        InkRule(dashed: true, width: 1.5)
                        SettingRow(title: "检查软件更新", value: "v\(ReleaseUpdate.currentVersion) →") {
                            Task { await ReleaseUpdate.checkAndPrompt(nav: nav, store: store, manual: true) }
                        }
                    }
                }
                .padding(.horizontal, 13).padding(.vertical, 8)
            }
        }
    }

    private var fontName: String {
        let names = ["标准", "偏大", "超大"]
        return names[max(0, min(2, store.settings.fontScale ?? 0))]
    }

    private func scanAudio() {
        store.perform {
            let names: [String] = try readJSON(store.call("audioEntries"))
            let known = Set(names)
            let count = try store.audioEntries().keys.filter { !known.contains($0) }.count
            guard count > 0 else { store.notify("暂无废弃离线录音。"); return }
            nav.modal = .confirm(Confirmation(title: "清理离线录音", message: "移除本机 \(count) 条没有对应词卡的录音？") {
                let current: [String] = try readJSON(store.call("audioEntries"))
                let keep = Set(current)
                let existing = try store.audioEntries()
                let retained = existing.filter { keep.contains($0.key) }
                if retained.count < existing.count { try store.writeAudio(retained) }
                store.notify("已清理 \(existing.count - retained.count) 条离线录音。")
            })
        }
    }
}

struct SettingsGroup<Content: View>: View {
    var title: String? = nil
    @ViewBuilder var content: Content

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            if let title {
                BindingLabel(title: title).inkPadding()
                InkRule(dashed: true, width: 1.5)
            }
            content
        }
        .inkCard(radius: 12)
    }
}

struct SettingRow: View {
    let title: String
    let value: String
    var pill = false
    var solid = false
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            ViewThatFits(in: .horizontal) {
                HStack(spacing: 0) {
                    label
                    Spacer(minLength: 10)
                    detail
                }
                VStack(alignment: .leading, spacing: 6) {
                    label
                    detail
                }
            }
            .multilineTextAlignment(.leading)
            .padding(.horizontal, 14)
            .padding(.vertical, 10)
            .frame(maxWidth: .infinity, minHeight: 56, alignment: .leading)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }

    private var label: some View {
        Text(title).inkFont(16, .bold)
    }

    @ViewBuilder private var detail: some View {
        if pill {
            Text(value)
                .inkFont(13, .heavy)
                .foregroundStyle(solid ? Ink.white : Ink.black)
                .padding(.horizontal, 12).padding(.vertical, 5)
                .background(solid ? Ink.black : Ink.white, in: Capsule())
                .overlay(Capsule().strokeBorder(Ink.black, lineWidth: 1.5))
        } else {
            Text(value).inkFont(14, .semibold).foregroundStyle(Ink.muted)
        }
    }
}
