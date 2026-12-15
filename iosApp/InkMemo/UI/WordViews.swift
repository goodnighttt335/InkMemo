
import SwiftUI

@MainActor
struct CardTools: View {
    @EnvironmentObject private var store: AppStore
    let card: Card

    var body: some View {
        IconButton(icon: .speaker, label: "朗读") { store.play(card) }
        IconButton(icon: card.star ? .starFilled : .star, label: card.star ? "取消收藏" : "收藏") {
            store.perform {
                try store.edit("star", ["id": card.id])
                store.triggerHaptic()
            }
        }
    }
}

@MainActor
struct DictionaryBody: View {
    @EnvironmentObject private var store: AppStore
    @State private var showDefinitions = false
    let card: Card

    var body: some View {
        let info = store.description(card)
        VStack(alignment: .leading, spacing: 10) {
            if let reading = info?.reading, !reading.isEmpty {
                Text(reading).inkFont(14, .semibold, .serif).foregroundStyle(Ink.muted)
            }
            Text("释义").inkFont(11, .heavy).foregroundStyle(Ink.muted)
            Text(info?.meaning.isEmpty == false ? info?.meaning ?? "" : store.plain(card.back))
                .inkFont(17, .bold, .serif).fixedSize(horizontal: false, vertical: true)
            if let definitions = info?.definitions, !definitions.isEmpty {
                Chip(title: showDefinitions ? "收起英文释义" : "展开英文释义") { showDefinitions.toggle() }
                if showDefinitions {
                    ForEach(Array(definitions.enumerated()), id: \.offset) { _, definition in
                        Text(definition).inkFont(14, .medium, .serif).fixedSize(horizontal: false, vertical: true)
                    }
                }
            }
            if let examples = info?.examples, !examples.isEmpty {
                Text("例句").inkFont(11, .heavy).foregroundStyle(Ink.muted)
                ForEach(Array(examples.enumerated()), id: \.offset) { _, example in
                    Text(example).inkFont(15, .medium, .serif)
                        .fixedSize(horizontal: false, vertical: true)
                        .padding(.leading, 10)
                        .overlay(alignment: .leading) { Rectangle().fill(.black).frame(width: 2.5) }
                }
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

@MainActor
struct WordRow: View {
    @EnvironmentObject private var store: AppStore
    @EnvironmentObject private var nav: AppNavigator
    let card: Card
    let detail: String

    var body: some View {
        HStack(spacing: 8) {
            Button {
                nav.modal = .review(card.id)
            } label: {
                VStack(alignment: .leading, spacing: 2) {
                    Text(store.plain(card.front)).inkFont(16, .black, .serif).lineLimit(2)
                    if !detail.isEmpty {
                        Text(detail).inkFont(11.5, .medium).foregroundStyle(Ink.sub).lineLimit(2)
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            HStack(spacing: 5) {
                IconButton(icon: .speaker, label: "朗读", small: true) { store.play(card) }
                IconButton(icon: card.star ? .starFilled : .star, label: card.star ? "取消收藏" : "收藏", small: true) {
                    store.perform {
                        try store.edit("star", ["id": card.id])
                        store.triggerHaptic()
                    }
                }
            }
        }
        .padding(.horizontal, 11).padding(.vertical, 10)
        .inkCard(radius: 11)
    }
}

@MainActor
struct ModalHost: View {
    @EnvironmentObject private var store: AppStore
    @EnvironmentObject private var nav: AppNavigator
    let modal: Modal

    private func close() { nav.modal = nil }

    @ViewBuilder var body: some View {
        switch modal {
        case .review(let id):
            if let card = store.currentCard(id) {
                StrongModal(title: store.plain(card.front), close: close) {
                    CardTools(card: card)
                } content: {
                    VStack(alignment: .leading, spacing: 12) {
                        DictionaryBody(card: card)
                        HStack(spacing: 8) {
                            Button(card.mastered == true ? "恢复学习" : "斩（已掌握）") {
                                store.perform { try store.edit("master", ["id": card.id]) }
                            }
                            .buttonStyle(InkButtonStyle(radius: 0))
                            Button("编辑词卡") { nav.modal = .edit(id, card.deck) }
                                .buttonStyle(InkButtonStyle(solid: true, radius: 0))
                        }
                    }
                }
            } else {
                StrongModal(title: "词卡", close: close) { EmptyView() } content: { Text("该词卡已移除。") }
            }
        case .edit(let id, let deck):
            EditCardModal(card: id.flatMap(store.currentCard), defaultDeck: deck)
                .id(id ?? "")
        case .name(let request):
            NameModal(request: request).id(request.operation + request.id)
        case .confirm(let request):
            StrongModal(title: request.title, close: close) { EmptyView() } content: {
                VStack(alignment: .leading, spacing: 13) {
                    Text(request.message).inkFont(15)
                    HStack {
                        Button("取消", action: close).buttonStyle(InkButtonStyle(radius: 0))
                        Button("确认") {
                            store.perform {
                                try request.action()
                                close()
                            }
                        }
                        .buttonStyle(InkButtonStyle(solid: true, radius: 0))
                    }
                }
            }
        case .font:
            StrongModal(title: "字号大小", close: close) { EmptyView() } content: {
                VStack(spacing: 6) {
                    ForEach(Array(["标准", "偏大", "超大"].enumerated()), id: \.offset) { index, title in
                        Button {
                            store.updateSettings { $0.fontScale = index }
                            close()
                        } label: {
                            Text(title).frame(maxWidth: .infinity)
                        }
                        .buttonStyle(InkButtonStyle(solid: (store.settings.fontScale ?? 0) == index, radius: 0))
                    }
                }
            }
        case .goal(let deck):
            GoalModal(deck: deck, initial: deck.flatMap { store.settings.limits?[$0] } ?? store.settings.dailyLimit ?? 20)
                .id(deck ?? "")
        }
    }
}

@MainActor
private struct EditCardModal: View {
    @EnvironmentObject private var store: AppStore
    @EnvironmentObject private var nav: AppNavigator
    let card: Card?
    @State private var front: String
    @State private var back: String
    @State private var deck: String
    @State private var starred: Bool

    init(card: Card?, defaultDeck: String?) {
        self.card = card
        _front = State(initialValue: card?.front ?? "")
        _back = State(initialValue: card?.back ?? "")
        _deck = State(initialValue: card?.deck ?? defaultDeck ?? "")
        _starred = State(initialValue: card?.star ?? false)
    }

    var body: some View {
        StrongModal(title: card == nil ? "新增词卡" : "编辑词卡", close: { nav.modal = nil }) {
            IconButton(icon: starred ? .starFilled : .star, label: starred ? "取消收藏" : "收藏") { starred.toggle() }
        } content: {
            VStack(alignment: .leading, spacing: 8) {
                Text("正面").inkFont(12, .heavy)
                TextField("词头", text: $front, axis: .vertical)
                    .lineLimit(1...3).inkField().accessibilityLabel("词卡正面")
                Text("背面").inkFont(12, .heavy)
                TextEditor(text: $back).scrollContentBackground(.hidden).frame(minHeight: 100, idealHeight: 122)
                    .inkField().accessibilityLabel("词卡背面")
                Picker("牌组", selection: $deck) {
                    if deck.isEmpty { Text("请选择牌组").tag("") }
                    ForEach(store.library.decks) { item in Text(item.name).tag(item.id) }
                }
                .pickerStyle(.menu)
                HStack {
                    if let card {
                        Button("删除") {
                            nav.modal = .confirm(Confirmation(title: "删除词卡", message: "删除「\(store.plain(card.front))」？") {
                                try store.edit("deleteCards", ["ids": [card.id]])
                            })
                        }.buttonStyle(InkButtonStyle(radius: 0))
                    }
                    Spacer()
                    Button("保存") {
                        store.perform {
                            try store.edit("saveCard", ["id": card?.id ?? "", "front": front, "back": back, "deck": deck, "star": starred])
                            nav.modal = nil
                        }
                    }
                    .buttonStyle(InkButtonStyle(solid: true, radius: 0))
                }
            }
        }
    }
}

@MainActor
private struct NameModal: View {
    @EnvironmentObject private var store: AppStore
    @EnvironmentObject private var nav: AppNavigator
    let request: NameRequest
    @State private var name: String
    @State private var folder: String

    init(request: NameRequest) {
        self.request = request
        _name = State(initialValue: request.name)
        _folder = State(initialValue: request.folder ?? "")
    }

    var body: some View {
        StrongModal(title: request.title, close: { nav.modal = nil }) { EmptyView() } content: {
            VStack(alignment: .leading, spacing: 9) {
                TextField("名称", text: $name).inkField()
                if request.choosesFolder {
                    Picker("所在目录", selection: $folder) {
                        Text("词库根目录").tag("")
                        ForEach(store.library.folders) { item in Text(item.name).tag(item.id) }
                    }.pickerStyle(.menu)
                }
                Button("保存") {
                    store.perform {
                        let id = try store.edit(request.operation, ["id": request.id, "name": name, "folder": folder])
                        nav.modal = nil
                        if request.operation == "addDeck" { nav.screen = .deck(id) }
                    }
                }.buttonStyle(InkButtonStyle(solid: true, radius: 0))
            }
        }
    }
}

@MainActor
private struct GoalModal: View {
    @EnvironmentObject private var store: AppStore
    @EnvironmentObject private var nav: AppNavigator
    let deck: String?
    @State private var value: String

    init(deck: String?, initial: Int) {
        self.deck = deck
        _value = State(initialValue: String(initial))
    }

    var body: some View {
        StrongModal(title: "每日新词目标", close: { nav.modal = nil }) { EmptyView() } content: {
            VStack(alignment: .leading, spacing: 10) {
                TextField("新词数量", text: $value).keyboardType(.numberPad).inkField()
                HStack {
                    if let deck {
                        Button("恢复默认") {
                            store.updateSettings { $0.limits?.removeValue(forKey: deck) }
                            nav.modal = nil
                        }.buttonStyle(InkButtonStyle(radius: 0))
                    }
                    Button("保存") {
                        guard let goal = Int(value), (0...9999).contains(goal) else {
                            store.notify("请输入 0 至 9999 的整数。")
                            return
                        }
                        store.perform {
                            var settings = store.settings
                            if let deck {
                                var limits = settings.limits ?? [:]
                                limits[deck] = goal
                                settings.limits = limits
                            } else {
                                settings.dailyLimit = goal
                            }
                            try store.storeSettings(settings)
                            nav.modal = nil
                        }
                    }.buttonStyle(InkButtonStyle(solid: true, radius: 0))
                }
            }
        }
    }
}
