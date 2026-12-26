
import SwiftUI

@MainActor
struct DeckDetailView: View {
    @EnvironmentObject private var store: AppStore
    @EnvironmentObject private var nav: AppNavigator
    let deckID: String
    @State private var learnedOnly = false
    @State private var order: [String: Int] = [:]

    var body: some View {
        if let deck = store.library.decks.first(where: { $0.id == deckID }) {
            let cards = store.library.cards.filter { $0.deck == deck.id }
            let learned = cards.filter(\.isLearned)
            VStack(spacing: 0) {
                PageHeader(title: deck.name, back: { nav.screen = .library }) { manage(deck) }
                ScrollView {
                    LazyVStack(alignment: .leading, spacing: 10) {
                        controls(deck)
                        ViewThatFits(in: .horizontal) {
                            HStack { filters(total: cards.count, learned: learned) }
                            VStack(alignment: .leading) { filters(total: cards.count, learned: learned) }
                        }
                        if learnedOnly && learned.isEmpty {
                            Text("这个牌组还没有已学单词").inkFont(14, .medium)
                        }
                        ForEach(learnedOnly ? ordered(learned) : cards) { card in
                            WordRow(card: card, detail: store.description(card)?.meaning ?? "")
                                .contextMenu {
                                    Button("编辑") { nav.modal = .edit(card.id, deck.id) }
                                    Button("删除", role: .destructive) {
                                        nav.modal = .confirm(Confirmation(title: "删除词卡", message: "删除「\(store.plain(card.front))」？") {
                                            try store.edit("deleteCards", ["ids": [card.id]])
                                        })
                                    }
                                }
                        }
                    }
                    .inkPadding()
                }
            }
        } else {
            PageHeader(title: "牌组", back: { nav.screen = .library }) { EmptyView() }
            Spacer()
        }
    }

    @ViewBuilder
    private func filters(total: Int, learned: [Card]) -> some View {
        Chip(title: "全部 \(total)", solid: !learnedOnly) {
            learnedOnly = false
            order = [:]
        }
        Chip(title: "已学单词 \(learned.count)", solid: learnedOnly) {
            learnedOnly = true
            order = [:]
        }
        if learnedOnly && learned.count > 1 {
            Chip(title: "打乱") {
                let positions = learned.shuffled().enumerated().map { ($0.element.id, $0.offset) }
                order = Dictionary(uniqueKeysWithValues: positions)
            }
        }
    }

    private func ordered(_ cards: [Card]) -> [Card] {
        if order.isEmpty {
            return cards.sorted { ($0.last ?? 0) > ($1.last ?? 0) }
        }
        return cards.sorted { order[$0.id, default: Int.max] < order[$1.id, default: Int.max] }
    }

    private func controls(_ deck: Deck) -> some View {
        VStack(spacing: 9) {
            BindingLabel(title: "开始学习")
            InkRule(dashed: true)
            HStack(spacing: 7) {
                Chip(title: "今日学习", solid: true) {
                    nav.presentStudy(StudyRequest(title: deck.name, decks: [deck.id]))
                }
                Menu {
                    ForEach(["全部", "到期", "新词", "已收藏"], id: \.self) { name in
                        Button(name) {
                            let filter = ["到期": "DUE", "新词": "NEW", "已收藏": "STARRED"][name]
                            nav.presentStudy(StudyRequest(title: deck.name, decks: [deck.id], free: true, filters: filter.map { [$0] } ?? []))
                        }
                    }
                } label: {
                    Text("自由练习").inkFont(12, .bold).padding(.horizontal, 8).frame(height: 32)
                        .background(Capsule().strokeBorder(.black, lineWidth: 1.5))
                }
                Chip(title: "拼写自测") {
                    nav.presentStudy(StudyRequest(title: deck.name, decks: [deck.id], spelling: true))
                }
                Spacer(minLength: 0)
            }
            HStack {
                Spacer()
                Chip(title: "新增词卡") { nav.modal = .edit(nil, deck.id) }
            }
        }.inkPadding().inkCard()
    }

    private func manage(_ deck: Deck) -> some View {
        Menu {
            Button(deck.spell == true ? "关闭学习中默写" : "开启学习中默写") {
                store.perform { try store.edit("deckSpelling", ["id": deck.id, "enabled": deck.spell != true]) }
            }
            Button("重命名") {
                nav.modal = .name(NameRequest(title: "重命名牌组", operation: "renameDeck", id: deck.id, name: deck.name))
            }
            Menu("移动至文件夹") {
                Button("词库根目录") { store.perform { try store.edit("moveDeck", ["id": deck.id]) } }
                ForEach(store.library.folders) { folder in
                    Button(folder.name) { store.perform { try store.edit("moveDeck", ["id": deck.id, "folder": folder.id]) } }
                }
            }
            Button("每日新词目标") { nav.modal = .goal(deck.id) }
            Button("导出牌组 TXT") {
                store.perform { nav.export = ExportFile(url: try ImportExportService.exportDeck(deck, store: store)) }
            }
            Button("导出牌组 ZIP") {
                store.perform { nav.export = ExportFile(url: try ImportExportService.exportItems(deck.id, name: deck.name, folder: false, store: store)) }
            }
            Button("重置学习进度", role: .destructive) {
                nav.modal = .confirm(Confirmation(title: "重置进度", message: "重置该牌组的认词和默写排期？") {
                    try store.edit("resetDeck", ["id": deck.id])
                })
            }
            Button("删除牌组", role: .destructive) {
                nav.modal = .confirm(Confirmation(title: "删除牌组", message: "同时删除该牌组内的全部卡片？") {
                    try store.edit("deleteDeck", ["id": deck.id])
                    nav.screen = .library
                })
            }
        } label: {
            Image(systemName: "ellipsis").frame(width: 32, height: 32).inkCard(radius: 8)
        }
        .accessibilityLabel("牌组管理")
    }
}
