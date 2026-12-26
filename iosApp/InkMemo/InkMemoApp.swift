
import SwiftUI
import UniformTypeIdentifiers

@main
@MainActor
struct InkMemoApp: App {
    @StateObject private var store = AppStore()

    var body: some Scene {
        WindowGroup {
            RootView().environmentObject(store).preferredColorScheme(.light)
        }
    }
}

enum Screen {
    case library, today, starred, settings, webdav, deck(String), search, study(StudyRequest)
}

struct StudyRequest: Identifiable {
    let id = UUID()
    let title: String
    var decks: [String] = []
    var free = false
    var spelling = false
    var filters: [String] = []
}

struct NameRequest {
    let title: String
    let operation: String
    var id = ""
    var name = ""
    var folder: String?
    var choosesFolder = false
}

struct Confirmation {
    let title: String
    let message: String
    let action: () throws -> Void
}

enum Modal {
    case review(String), edit(String?, String?), name(NameRequest), confirm(Confirmation), font, goal(String?)
}

struct ExportFile: Identifiable {
    let id = UUID()
    let url: URL
}

@MainActor
final class AppNavigator: ObservableObject {
    @Published var screen: Screen = .library
    @Published var modal: Modal?
    @Published var importing = false
    @Published var export: ExportFile?
    private var fromStudy: Screen = .library

    func presentStudy(_ request: StudyRequest) {
        fromStudy = screen
        screen = .study(request)
    }

    func exitStudy() { screen = fromStudy }
}

@MainActor
struct RootView: View {
    @EnvironmentObject private var store: AppStore
    @StateObject private var nav = AppNavigator()
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @ScaledMetric(relativeTo: .body) private var accessibilityScale = 1.0

    private var fontScale: CGFloat {
        let levels: [CGFloat] = [1, 1.15, 1.30]
        return levels[min(2, max(0, store.settings.fontScale ?? 0))] * accessibilityScale
    }

    var body: some View {
        ZStack(alignment: .bottom) {
            (store.settings.white == true ? Ink.white : Ink.paper).ignoresSafeArea()
            VStack(spacing: 0) {
                page.frame(maxWidth: .infinity, maxHeight: .infinity)
                    .overlay(alignment: .bottom) {
                        if nav.modal == nil, let notice = store.notice {
                            EinkToast(text: notice).padding(.bottom, 12)
                        }
                    }
                if let selectedTab { tabs(selected: selectedTab) }
            }
            .frame(maxWidth: 690)
            .frame(maxWidth: .infinity)
            .accessibilityHidden(nav.modal != nil)
            if let modal = nav.modal {
                ModalHost(modal: modal)
                    .transition(reduceMotion || store.settings.motion == false ? .identity : .opacity)
            }
            if nav.modal != nil, let notice = store.notice {
                EinkToast(text: notice).padding(.bottom, 12)
            }
        }
        .foregroundStyle(Ink.black)
        .tint(Ink.black)
        .environment(\.inkScale, fontScale)
        .environment(\.inkHaptics, store.settings.haptics != false)
        .environmentObject(nav)
        .animation(reduceMotion || store.settings.motion == false ? nil : .easeOut(duration: 0.14), value: nav.modal != nil)
        .fileImporter(isPresented: $nav.importing, allowedContentTypes: [
            UTType(importedAs: "com.liangye.inkmemo.apkg", conformingTo: .zip), .plainText, .commaSeparatedText, .json, .zip
        ]) { result in
            store.perform { try importURL(result.get()) }
        }
        .onOpenURL { url in store.perform { try importURL(url) } }
        .sheet(item: $nav.export) { file in
            ExportSheet(url: file.url)
        }
        .task {
            await ReleaseUpdate.checkAndPrompt(nav: nav, store: store, manual: false)
        }
    }

    private func importURL(_ url: URL) throws {
        let result = try ImportExportService.importFile(url, into: store)
        store.notify(result)
    }

    @ViewBuilder private var page: some View {
        switch nav.screen {
        case .library: LibraryView()
        case .today: TodayView()
        case .starred: StarredView()
        case .settings: SettingsView()
        case .webdav: WebDavView()
        case .deck(let id): DeckDetailView(deckID: id)
        case .search: CardSearchView()
        case .study(let request): StudyView(request: request).id(request.id)
        }
    }

    private var selectedTab: Int? {
        switch nav.screen {
        case .library, .search, .deck: return 0
        case .today: return 1
        case .starred: return 2
        case .settings, .webdav: return 3
        case .study: return nil
        }
    }

    private func tabs(selected: Int) -> some View {
        let titles = ["词库", "今日", "收藏", "设置"]
        let screens: [Screen] = [.library, .today, .starred, .settings]
        return HStack(spacing: 6) {
            ForEach(titles.indices, id: \.self) { index in
                Button {
                    store.triggerHaptic()
                    nav.screen = screens[index]
                } label: {
                    Text(titles[index]).lineLimit(1).minimumScaleFactor(0.75).frame(maxWidth: .infinity)
                }
                .buttonStyle(InkButtonStyle(solid: index == selected, radius: 10))
                .accessibilityAddTraits(index == selected ? .isSelected : [])
            }
        }
        .padding(.horizontal, 13).padding(.top, 4).padding(.bottom, 6)
    }
}

private struct ExportSheet: UIViewControllerRepresentable {
    let url: URL

    func makeUIViewController(context: Context) -> UIActivityViewController {
        UIActivityViewController(activityItems: [url], applicationActivities: nil)
    }

    func updateUIViewController(_ uiViewController: UIActivityViewController, context: Context) {}
}
