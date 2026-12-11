
import SwiftUI

@MainActor
struct LibraryView: View {
    @EnvironmentObject private var store: AppStore
    @EnvironmentObject private var nav: AppNavigator

    var body: some View {
        let now = nowMillis()
        let today = store.day(now)
        let learned = store.library.newStudyDay == today ? store.library.newCardsStudied ?? 0 : 0
        let goal = store.settings.dailyLimit ?? 20
        let due = store.library.cards.filter { $0.isDue(at: now) }.count
        let streak = store.streak(through: today, activity: store.activity(through: today))
        VStack(spacing: 0) {
            PageHeader(title: "墨记") {
                Chip(title: store.syncing ? "同步中" : "同步词库") {
                    if store.settings.dav == nil { nav.screen = .webdav }
                    else { Task { await SyncService.run(.both, store: store) } }
                }
                .disabled(store.syncing)
                Menu {
                    Button("从「文件」导入") { nav.importing = true }
                    Button("新建牌组") { nav.modal = .name(NameRequest(title: "新建牌组", operation: "addDeck", choosesFolder: true)) }
                    Button("新建文件夹") { nav.modal = .name(NameRequest(title: "新建文件夹", operation: "addFolder", choosesFolder: true)) }
                } label: {
                    Image(systemName: "plus").font(.system(size: 16, weight: .bold))
                        .frame(width: 32, height: 32).inkCard(radius: 8)
                }
                .accessibilityLabel("新建或导入")
            }
            ScrollView {
                VStack(alignment: .leading, spacing: 12) {
                    HStack(spacing: 8) {
                        KPI(number: learned, suffix: goal == 0 ? "" : "/\(goal)", label: "今日新学")
                        KPI(number: due, label: "待复习")
                        KPI(number: streak, suffix: " 天", label: "连续打卡")
                    }
                    HStack(spacing: 6) {
                        Chip(title: "搜索") { nav.screen = .search }
                        Chip(title: "全部卡片") { nav.screen = .search }
                        Chip(title: "收藏") { nav.screen = .starred }
                        Spacer()
                        Chip(title: "开始学习", solid: true) {
                            nav.presentStudy(StudyRequest(title: "全部牌组"))
                        }.disabled(store.library.cards.isEmpty)
                    }
                    if store.library.decks.isEmpty && store.library.folders.isEmpty {
                        VStack(alignment: .leading, spacing: 8) {
                            Text("导入你的第一副牌组").inkFont(17, .heavy)
                            Text("支持 Anki 兼容旧版牌组、TXT、CSV 和墨记备份。").inkFont(13)
                            Button("从「文件」导入") { nav.importing = true }
                                .buttonStyle(InkButtonStyle(solid: true))
                        }
                        .frame(maxWidth: .infinity, alignment: .leading).inkPadding().inkCard()
                    }
                    FolderContents(parentID: nil, ancestors: [])
                }
                .inkPadding()
            }
        }
    }
}

private struct KPI: View {
    let number: Int
    var suffix = ""
    let label: String

    var body: some View {
        VStack(spacing: 2) {
            Text(label).inkFont(11, .bold).lineLimit(1)
            HStack(alignment: .firstTextBaseline, spacing: 1) {
                Text("\(number)").inkFont(24, .black, .monospaced)
                if !suffix.isEmpty { Text(suffix).inkFont(11, .bold, .monospaced) }
            }
            .lineLimit(1).minimumScaleFactor(0.7)
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 8)
        .inkCard(radius: 9)
        .accessibilityElement(children: .combine)
    }
}

struct FolderContents: View {
    @EnvironmentObject private var store: AppStore
    let parentID: String?
    let ancestors: Set<String>

    var body: some View {
        ForEach(store.library.folders.filter { $0.parent == parentID && !ancestors.contains($0.id) }.sorted { $0.pos < $1.pos }) { folder in
            FolderBranch(folder: folder, ancestors: ancestors)
        }
        ForEach(store.library.decks.filter { $0.folder == parentID }.sorted { $0.pos < $1.pos }) { deck in
            DeckRow(deck: deck)
        }
    }
}

private struct FolderBranch: View {
    @EnvironmentObject private var store: AppStore
    @EnvironmentObject private var nav: AppNavigator
    @State private var expanded = true
    let folder: Folder
    let ancestors: Set<String>

    var body: some View {
        VStack(alignment: .leading, spacing: 7) {
            HStack {
                Button {
                    expanded.toggle()
                } label: {
                    HStack(spacing: 7) {
                        Image(systemName: expanded ? "chevron.down" : "chevron.right")
                        Text(folder.name).inkFont(14, .heavy).lineLimit(1)
                        Spacer()
                    }
                    .frame(minHeight: 36).contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityValue(expanded ? "已展开" : "已折叠")
                Menu {
                    Button("在此新建牌组") {
                        nav.modal = .name(NameRequest(title: "新建牌组", operation: "addDeck", folder: folder.id))
                    }
                    Button("新建子文件夹") {
                        nav.modal = .name(NameRequest(title: "新建文件夹", operation: "addFolder", folder: folder.id))
                    }
                    Button("重命名") {
                        nav.modal = .name(NameRequest(title: "重命名文件夹", operation: "renameFolder", id: folder.id, name: folder.name))
                    }
                    Button("导出文件夹 ZIP") {
                        store.perform { nav.export = ExportFile(url: try ImportExportService.exportItems(folder.id, name: folder.name, folder: true, store: store)) }
                    }
                    Button("删除文件夹", role: .destructive) {
                        nav.modal = .confirm(Confirmation(title: "删除文件夹", message: "同时删除其中的牌组与卡片？") {
                            try store.edit("deleteFolder", ["id": folder.id])
                        })
                    }
                } label: {
                    Image(systemName: "ellipsis").frame(width: 36, height: 32)
                }
                .accessibilityLabel("文件夹管理")
            }
            if expanded {
                FolderContents(parentID: folder.id, ancestors: ancestors.union([folder.id]))
                    .padding(.leading, 10)
            }
        }
    }
}

private struct DeckRow: View {
    @EnvironmentObject private var store: AppStore
    @EnvironmentObject private var nav: AppNavigator
    let deck: Deck

    var body: some View {
        let cards = store.library.cards.filter { $0.deck == deck.id }
        let now = nowMillis()
        let due = cards.filter { $0.isDue(at: now) }.count
        let new = cards.filter { ($0.reps ?? 0) == 0 }.count
        let learned = store.library.newStudyDay == store.day(now) ? store.library.newCardsStudiedByDeck?[deck.id] ?? 0 : 0
        let goal = store.settings.limits?[deck.id] ?? store.settings.dailyLimit ?? 20
        let beyondGoal = goal > 0 && learned >= goal
        let allowance = goal == 0 ? new : beyondGoal ? goal : goal - learned
        let count = due + min(new, allowance)
        let goalText = goal == 0 ? "\(learned)" : "\(learned)/\(goal)"
        let action = beyondGoal && new > 0 ? "加学" : learned > 0 ? "继续" : "开始"
        HStack(alignment: .top, spacing: 6) {
            Button {
                nav.screen = .deck(deck.id)
            } label: {
                VStack(alignment: .leading, spacing: 6) {
                    HStack(spacing: 7) {
                        Hole()
                        Text(deck.name).inkFont(16, .heavy)
                    }
                    Text("新学 \(goalText) · 复习 \(due)" + (deck.spell == true ? " · 默写已开" : ""))
                        .inkFont(12, .semibold).foregroundStyle(Ink.muted)
                }
                .frame(maxWidth: .infinity, alignment: .leading).contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            if count > 0 {
                Chip(title: "\(action) \(count)", solid: due > 0) {
                    nav.presentStudy(StudyRequest(title: deck.name, decks: [deck.id]))
                }.fixedSize()
            } else {
                Chip(title: "详情") { nav.screen = .deck(deck.id) }.fixedSize()
            }
        }
        .inkPadding().inkCard(width: due > 0 ? 2.5 : 1.5)
    }
}

@MainActor
struct CardSearchView: View {
    @EnvironmentObject private var store: AppStore
    @EnvironmentObject private var nav: AppNavigator
    @State private var query = ""
    @State private var result: SearchResults?

    var body: some View {
        VStack(spacing: 0) {
            PageHeader(title: "全部卡片", back: { nav.screen = .library }) { EmptyView() }
            TextField("搜索词面、释义或牌组", text: $query).inkField().inkPadding()
                .autocorrectionDisabled()
                .onChange(of: query) { _ in search() }
                .onChange(of: store.libraryText) { _ in search() }
            ScrollView {
                LazyVStack(alignment: .leading, spacing: 9) {
                    ForEach(result?.decks ?? []) { deck in DeckRow(deck: deck) }
                    ForEach(query.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? store.library.cards : result?.cards ?? []) { card in
                        WordRow(card: card, detail: store.library.decks.first { $0.id == card.deck }?.name ?? "")
                            .contextMenu { Button("编辑词卡") { nav.modal = .edit(card.id, card.deck) } }
                    }
                }.inkPadding()
            }
        }
    }

    private func search() {
        guard !query.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { result = nil; return }
        result = try? readJSON(store.call("search", ["query": query]))
    }
}
