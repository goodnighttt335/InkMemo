
import SwiftUI

@MainActor
struct SettingsView: View {
    @EnvironmentObject private var store: AppStore
    @EnvironmentObject private var nav: AppNavigator

    var body: some View {
        VStack(spacing: 0) {
            PageHeader(title: "设置") { EmptyView() }
            ScrollView {
                VStack(spacing: 12) {
                    SettingsGroup(title: "显示设置") {
                        SettingRow(title: "纯白高对比底色", value: store.settings.white == true ? "纯白" : "纸感") {
                            store.updateSettings { $0.white = $0.white != true }
                        }
                        SettingRow(title: "克制微动效", value: store.settings.motion == false ? "已关闭" : "已开启") {
                            store.updateSettings { $0.motion = $0.motion == false }
                        }
                        SettingRow(title: "触感反馈", value: store.settings.haptics == false ? "已关闭" : "已开启") {
                            store.updateSettings { $0.haptics = $0.haptics == false }
                        }
                        SettingRow(title: "字号大小", value: fontName) { nav.modal = .font }
                    }
                    SettingsGroup(title: "学习设置") {
                        SettingRow(title: "默认每日新词目标", value: "\(store.settings.dailyLimit ?? 20) 张") { nav.modal = .goal(nil) }
                        SettingRow(title: "桶内随机", value: store.settings.shuffle == false ? "已关闭" : "已开启") {
                            store.updateSettings { $0.shuffle = $0.shuffle == false }
                        }
                        SettingRow(title: "翻面／拼对后自动朗读", value: store.settings.autoSpeak == false ? "已关闭" : "已开启") {
                            store.updateSettings { $0.autoSpeak = $0.autoSpeak == false }
                        }
                    }
                    SettingsGroup(title: "同步与备份") {
                        SettingRow(title: "坚果云 WebDAV 同步", value: store.settings.dav == nil ? "待配置" : "已配置") {
                            nav.screen = .webdav
                        }
                        SettingRow(title: "从「文件」导入", value: ".apkg / .zip") { nav.importing = true }
                        SettingRow(title: "导出完整备份", value: "文件 / AirDrop") {
                            store.perform { nav.export = ExportFile(url: try ImportExportService.exportBackup(store)) }
                        }
                        SettingRow(title: "清理废弃离线音频", value: "扫描") { scanAudio() }
                            .disabled(store.syncing || !store.canWriteLibrary)
                    }
                }
                .inkPadding()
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
    let title: String
    @ViewBuilder var content: Content

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            BindingLabel(title: title).inkPadding()
            InkRule(dashed: true)
            content
        }
        .inkCard()
    }
}

struct SettingRow: View {
    let title: String
    let value: String
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            HStack {
                Text(title).inkFont(14, .bold).multilineTextAlignment(.leading)
                Spacer()
                Text(value).inkFont(12, .semibold).foregroundStyle(Ink.muted)
                Image(systemName: "chevron.right").inkFont(10, .bold)
            }
            .padding(.horizontal, 14).frame(minHeight: 46).contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }
}
