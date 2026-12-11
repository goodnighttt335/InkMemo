
import SwiftUI

@MainActor
struct WebDavView: View {
    @EnvironmentObject private var store: AppStore
    @EnvironmentObject private var nav: AppNavigator
    @State private var config = DavConfiguration()
    @State private var password = ""

    private var dirty: Bool { store.settings.dav == nil || config != store.settings.dav }

    var body: some View {
        VStack(spacing: 0) {
            PageHeader(title: "坚果云 WebDAV", back: { nav.screen = .settings }) { EmptyView() }
            ScrollView {
                VStack(alignment: .leading, spacing: 12) {
                    SettingsGroup(title: "服务器配置") {
                        VStack(alignment: .leading, spacing: 8) {
                            Text("HTTPS 服务器").inkFont(12, .heavy)
                            TextField("https://dav.jianguoyun.com/dav/", text: $config.server)
                                .keyboardType(.URL).textContentType(.URL).inkField()
                            Text("账号").inkFont(12, .heavy)
                            TextField("坚果云账号", text: $config.account)
                                .keyboardType(.emailAddress).textContentType(.username).inkField()
                            Text("第三方应用密码").inkFont(12, .heavy)
                            SecureField("第三方应用密码", text: $password)
                                .textContentType(.password).inkField()
                            Text("远端目录").inkFont(12, .heavy)
                            TextField("CardsSync", text: $config.directory).inkField()
                            Button("保存配置", action: save)
                                .buttonStyle(InkButtonStyle(solid: true))
                        }
                        .textInputAutocapitalization(.never).autocorrectionDisabled()
                        .inkPadding().disabled(store.syncing)
                    }
                    SettingsGroup(title: "增量同步") {
                        SettingRow(title: "同步词库与进度", value: store.syncing ? "同步中" : "立即同步") {
                            sync(.library)
                        }
                        SettingRow(title: "同步离线录音", value: store.syncing ? "同步中" : "立即同步") {
                            sync(.audio)
                        }
                        SettingRow(title: "同步全部", value: store.syncing ? "同步中" : "立即同步") {
                            sync(.both)
                        }
                    }
                    .disabled(store.syncing || dirty)
                }.inkPadding()
            }.scrollDismissesKeyboard(.interactively)
        }
        .onAppear {
            config = store.settings.dav ?? DavConfiguration()
            store.perform { password = try DavPassword.load() }
        }
    }

    private func save() {
        store.perform {
            guard store.canWriteSettings else { throw InkError("请先恢复 Documents 中的设置文件。") }
            let client = try WebDavClient(configuration: config, password: password)
            client.close()
            let oldPassword = try DavPassword.load()
            var next = store.settings
            if next.dav != config || oldPassword != password {
                next.catalog = nil
                next.audio = nil
                next.observedPacks = nil
            }
            next.dav = config
            try DavPassword.save(password)
            do {
                try store.storeSettings(next)
            } catch {
                try? DavPassword.save(oldPassword)
                throw error
            }
            store.notify("WebDAV 配置已保存。")
        }
    }

    private func sync(_ scope: SyncService.Scope) {
        Task { await SyncService.run(scope, store: store) }
    }
}
