
import InkMemoCore
import SwiftUI

private struct StudyState: Decodable {
    struct Spell: Decodable {
        let meaning: String
        let isJapanese: Bool
        let length: Int
        let tiles: [String]
    }

    let library: String
    let card: Card?
    let kind: String?
    let revealed: Bool
    let correcting: Bool
    let spellPassed: Bool?
    let notice: String?
    let speak: String?
    let rated: Bool
    let free: Bool
    let remaining: Int
    let completed: Int
    let paused: Bool
    let section: String
    let canUndo: Bool
    let intervals: [String]
    let spell: Spell?
}

@MainActor
struct StudyView: View {
    @EnvironmentObject private var store: AppStore
    @EnvironmentObject private var nav: AppNavigator
    let request: StudyRequest
    @State private var session: IosStudy?
    @State private var state: StudyState?
    @State private var keyboardMode = false
    @State private var text = ""
    @State private var selected: [Int] = []
    @State private var editedTiles = false
    @State private var failedToStart = false
    @State private var undoEvent: (id: String, time: Double)?
    @State private var hideNotice = false
    @FocusState private var inputFocus: Bool

    var body: some View {
        VStack(spacing: 0) {
            HStack(spacing: 8) {
                Button(action: nav.exitStudy) {
                    HStack(spacing: 3) {
                        Image(systemName: "chevron.left").font(.system(size: 13, weight: .heavy))
                        Text("词库").inkFont(13, .heavy)
                    }
                    .frame(minHeight: 32).contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel("返回")
                Spacer(minLength: 4)
                Text(request.title).inkFont(14, .black).lineLimit(1)
                Spacer(minLength: 4)
                if let state {
                    let total = state.completed + state.remaining
                    let current = state.card == nil ? state.completed : min(total, state.completed + 1)
                    Text("\(current) / \(total)")
                        .inkFont(12, .heavy)
                        .foregroundStyle(Ink.black)
                        .padding(.horizontal, 10)
                        .frame(height: 28)
                        .background(Ink.white, in: Capsule())
                        .overlay(Capsule().strokeBorder(Ink.black, lineWidth: 1.5))
                        .fixedSize()
                    if state.card != nil || state.canUndo {
                        Menu {
                            if state.card != nil {
                                Button("斩（已掌握）") { act("master") }
                            }
                            if state.canUndo {
                                Button("撤销上次操作") { act("undo") }
                            }
                        } label: {
                            Text("☰")
                                .inkFont(14, .black)
                                .foregroundStyle(Ink.black)
                                .frame(width: 30, height: 28)
                                .background(Ink.white, in: RoundedRectangle(cornerRadius: 8))
                                .overlay(RoundedRectangle(cornerRadius: 8).strokeBorder(Ink.black, lineWidth: 1.5))
                        }
                        .accessibilityLabel("词卡菜单")
                    }
                }
            }
            .padding(.horizontal, 13).padding(.top, 6).padding(.bottom, 6)
            .frame(minHeight: 40)

            if let state {
                if state.paused || state.card == nil {
                    summary(state)
                } else if let card = state.card {
                    Group {
                        if state.spellPassed == true {
                            spellPassedCard(state, card: card)
                        } else if let spell = state.spell {
                            spelling(state, card: card, spell: spell)
                        } else {
                            recognition(state, card: card)
                        }
                    }
                    .padding(.horizontal, 13).padding(.bottom, 10)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                }
            } else if failedToStart {
                Spacer()
                Button("返回", action: nav.exitStudy).buttonStyle(InkButtonStyle())
                Spacer()
            } else {
                Spacer()
                ProgressView()
                Spacer()
            }
        }
        .task {
            if session == nil { start() }
        }
        .onChange(of: store.libraryText) { text in
            if text != state?.library { act("state") }
        }
    }

    private func start() {
        do {
            guard store.canWriteLibrary else { throw InkError("请先恢复 Documents 中的词库文件。") }
            let options: [String: Any] = [
                "decks": request.decks, "filters": request.filters, "free": request.free, "spelling": request.spelling,
                "shuffle": store.settings.shuffle ?? true,
                "dailyLimit": store.settings.dailyLimit ?? 20, "dailyLimits": store.settings.limits ?? [:]
            ]
            session = try store.core.startStudy(text: store.libraryText, options: jsonText(options), time: nowMillis())
            act("state")
        } catch {
            failedToStart = true
            store.notify(error.localizedDescription)
        }
    }

    private func act(_ command: String, _ input: String = "") {
        guard let session else { return }
        let now = nowMillis()
        let previous = state
        store.perform {
            let next: StudyState
            do {
                next = try readJSON(session.action(text: store.libraryText, command: command, input: input, time: now))
                if store.libraryText != next.library { try store.setLibrary(next.library) }
                session.commit()
            } catch {
                session.rollback()
                throw error
            }
            state = next
            hideNotice = false
            if next.kind != previous?.kind || next.card?.id != previous?.card?.id || next.spell?.tiles != previous?.spell?.tiles {
                keyboardMode = next.spell?.isJapanese == false
                clearInput()
            } else if command == "check" || (command == "hint" && next.correcting) {
                clearInput(keepFocus: next.correcting)
            }
            if command != "state" && command != "hint" { store.triggerHaptic() }
            if let word = next.speak, store.settings.autoSpeak != false, let card = store.currentCard(word) {
                store.play(card, manual: false)
            }
            if command == "rate" || command == "master" { undoEvent = nil }
            if (command == "master" || command == "undo"), let msg = next.notice, !msg.isEmpty {
                store.notify(msg)
            }
            if let id = previous?.card?.id, next.rated {
                store.recordRating(id, at: now, delta: 1)
                if command == "rate" { undoEvent = (id, now) }
            }
            if command == "undo", next.notice == nil, let event = undoEvent, !next.free {
                store.recordRating(event.id, at: event.time, delta: -1)
                undoEvent = nil
            }
        }
    }

    private func clearInput(keepFocus: Bool = false) {
        selected.removeAll()
        editedTiles = false
        text = ""
        if !keepFocus { inputFocus = false }
    }

    private func recognition(_ state: StudyState, card: Card) -> some View {
        VStack(spacing: 0) {
            HStack(spacing: 6) {
                Hole()
                Text("\(state.free ? "自由练习" : "复习") · 剩 \(state.remaining)").inkFont(11.5, .heavy)
                Spacer()
            }
            .padding(.horizontal, 12).frame(height: 44)
            InkRule(dashed: true, width: 1.5)
            if state.revealed {
                ScrollView {
                    VStack(alignment: .leading, spacing: 12) {
                        HStack(alignment: .top, spacing: 10) {
                            Text(store.plain(card.front)).inkFont(28, .black, .serif)
                                .fixedSize(horizontal: false, vertical: true)
                            Spacer()
                            HStack(spacing: 5) {
                                CardTools(card: card)
                            }
                        }
                        .padding(.bottom, 10)
                        InkRule(width: 1.5)
                        DictionaryBody(card: card).id(card.id)
                    }
                    .padding(14)
                    .frame(maxWidth: .infinity, alignment: .topLeading)
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity)
            } else {
                VStack(alignment: .leading, spacing: 12) {
                    HStack(alignment: .top, spacing: 10) {
                        Text(store.plain(card.front)).inkFont(28, .black, .serif)
                            .fixedSize(horizontal: false, vertical: true)
                        Spacer()
                        HStack(spacing: 5) {
                            CardTools(card: card)
                        }
                    }
                    Spacer(minLength: 0)
                    Text("轻触卡片显示答案").inkFont(12, .medium).foregroundStyle(Ink.muted)
                        .frame(maxWidth: .infinity, alignment: .center)
                }
                .padding(14)
                .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
                .contentShape(Rectangle())
                .onTapGesture { act("reveal") }
            }
            InkRule(width: 2)
            if state.revealed {
                HStack(spacing: 0) {
                    ForEach(0..<3) { index in
                        if index > 0 { Rectangle().fill(.black).frame(width: 1.5, height: 52) }
                        footer(solid: false, action: {
                            act("rate", ["AGAIN", "HARD", "GOOD"][index])
                        }) {
                            VStack(spacing: 2) {
                                Text(["不认识", "模糊", "认识"][index]).inkFont(13, .heavy)
                                if !state.free, state.intervals.indices.contains(index) {
                                    Text(state.intervals[index]).inkFont(10.5, .bold).foregroundStyle(Ink.muted)
                                }
                            }
                        }
                    }
                }
            } else {
                footer(solid: true, action: { act("reveal") }) { Text("显示答案").inkFont(14.5, .heavy) }
            }
        }
        .inkCard(radius: 14, width: 2)
    }

    private func spellPassedCard(_ state: StudyState, card: Card) -> some View {
        VStack(spacing: 0) {
            HStack(spacing: 6) {
                Hole()
                Text("✓ 拼写正确").inkFont(11.5, .heavy)
                Spacer()
            }
            .padding(.horizontal, 12).frame(height: 44)
            InkRule(dashed: true, width: 1.5)
            ScrollView {
                VStack(alignment: .leading, spacing: 12) {
                    HStack(alignment: .top, spacing: 10) {
                        Text(store.plain(card.front)).inkFont(28, .black, .serif)
                            .fixedSize(horizontal: false, vertical: true)
                        Spacer()
                        HStack(spacing: 5) {
                            CardTools(card: card)
                        }
                    }
                    .padding(.bottom, 10)
                    InkRule(width: 1.5)
                    DictionaryBody(card: card).id(card.id)
                }
                .padding(14)
                .frame(maxWidth: .infinity, alignment: .topLeading)
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            InkRule(width: 2)
            footer(solid: true, action: { act("next") }) { Text("下一题").inkFont(14.5, .heavy) }
        }
        .inkCard(radius: 14, width: 2)
    }

    private func spelling(_ state: StudyState, card: Card, spell: StudyState.Spell) -> some View {
        VStack(spacing: 0) {
            HStack(spacing: 5) {
                Hole()
                Text(spell.isJapanese ? "默写 · 日语" : "默写 · 英语").inkFont(11.5, .heavy)
                Spacer()
                IconButton(icon: .speaker, label: "朗读", small: true) { store.play(card) }
                Chip(title: keyboardMode ? "改用拼块" : "改用键盘") {
                    if keyboardMode {
                        selected = tileSelection(for: text, in: spell.tiles)
                        editedTiles = !selected.isEmpty || text.isEmpty
                        inputFocus = false
                    } else if editedTiles {
                        text = answer(spell.tiles)
                    }
                    keyboardMode.toggle()
                }
                .fixedSize()
            }
            .padding(.horizontal, 12).frame(height: 44)
            InkRule(dashed: true, width: 1.5)
            ScrollView {
                VStack(alignment: .leading, spacing: 12) {
                    VStack(alignment: .leading, spacing: 3) {
                        Text(spell.isJapanese ? "拼出假名读音" : "拼出英文单词").inkFont(10.5, .black).foregroundStyle(Ink.muted)
                        Text(spell.meaning).inkFont(15.5, .bold, .serif).fixedSize(horizontal: false, vertical: true)
                    }
                    .padding(.leading, 10)
                    .overlay(alignment: .leading) { Rectangle().fill(.black).frame(width: 2.5) }
                    if keyboardMode {
                        HStack(spacing: 6) {
                            TextField(spell.isJapanese ? "输入假名读音" : "输入英文单词", text: $text)
                                .inkFont(18, .semibold, .monospaced)
                                .textInputAutocapitalization(.never).autocorrectionDisabled()
                                .keyboardType(spell.isJapanese ? .default : .asciiCapable)
                                .submitLabel(.done).focused($inputFocus)
                                .onChange(of: text) { value in
                                    if !value.isEmpty { hideNotice = true }
                                }
                                .onSubmit { act("check", text) }
                                .inkField()
                            IconButton(icon: .hideKeyboard, label: "收起键盘") { inputFocus = false }
                        }
                    } else {
                        tileGrid(spell)
                    }
                    if let notice = state.notice, state.correcting, !hideNotice {
                        Text(notice).inkFont(14, .heavy).inkPadding()
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .overlay(Rectangle().strokeBorder(.black, lineWidth: 2))
                            .accessibilityAddTraits(.updatesFrequently)
                    }
                }
                .padding(14)
                .frame(maxWidth: .infinity, alignment: .topLeading)
            }
            .scrollDismissesKeyboard(.interactively)
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            InkRule(width: 2)
            HStack(spacing: 0) {
                footer(action: { act("hint") }) {
                    Text(state.correcting ? "再看答案" : "看提示").inkFont(13.5, .heavy)
                }
                Rectangle().fill(.black).frame(width: 1.5, height: 50)
                footer(solid: true, action: { act("check", keyboardMode || !editedTiles ? text : answer(spell.tiles)) }) {
                    Text("检查").inkFont(13.5, .heavy)
                }
            }
        }
        .inkCard(radius: 14, width: 2)
    }

    private func tileGrid(_ spell: StudyState.Spell) -> some View {
        VStack(spacing: 10) {
            HStack {
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 4) {
                        if selected.isEmpty {
                            Text(editedTiles || text.isEmpty ? "点选拼块" : text).inkFont(13, .bold).padding(.leading, 4)
                        }
                        ForEach(selected, id: \.self) { index in
                            Button {
                                selected.removeAll { $0 == index }
                                editedTiles = true
                            } label: {
                                Text(tileLabel(spell.tiles[index])).inkFont(16, .heavy, .monospaced)
                                    .padding(6).overlay(RoundedRectangle(cornerRadius: 4).strokeBorder(.black))
                            }
                            .buttonStyle(.plain)
                            .accessibilityLabel("移除 \(tileLabel(spell.tiles[index]))")
                        }
                    }
                }
                IconButton(icon: .backspace, label: "退格") {
                    if !selected.isEmpty { selected.removeLast() }
                    else if !text.isEmpty { text.removeLast() }
                }
            }.inkField()
            LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 6), count: 4), spacing: 6) {
                ForEach(spell.tiles.indices, id: \.self) { index in
                    let used = selected.contains(index)
                    Button {
                        editedTiles = true
                        selected.append(index)
                        hideNotice = true
                        store.triggerHaptic()
                    } label: {
                        Text(used ? "·" : tileLabel(spell.tiles[index]))
                            .inkFont(16, .heavy, .monospaced)
                            .foregroundStyle(used ? Ink.muted : Ink.black)
                            .frame(maxWidth: .infinity)
                    }
                    .buttonStyle(InkButtonStyle(solid: false, compact: false))
                    .disabled(used)
                    .accessibilityLabel(spell.tiles[index] == " " ? "空格" : spell.tiles[index])
                }
            }
        }
    }

    private func tileLabel(_ tile: String) -> String { tile == " " ? "␣" : tile }
    private func answer(_ tiles: [String]) -> String { selected.compactMap { tiles.indices.contains($0) ? tiles[$0] : nil }.joined() }

    private func tileSelection(for value: String, in tiles: [String]) -> [Int] {
        var result: [Int] = []
        var remaining = value[...]
        while !remaining.isEmpty {
            guard let next = tiles.indices.first(where: { !result.contains($0) && !tiles[$0].isEmpty && remaining.hasPrefix(tiles[$0]) }) else {
                return []
            }
            result.append(next)
            remaining = remaining.dropFirst(tiles[next].count)
        }
        return result
    }

    private func footer<Label: View>(solid: Bool = false, action: @escaping () -> Void,
                                     @ViewBuilder label: () -> Label) -> some View {
        Button(action: action) {
            label().frame(maxWidth: .infinity, minHeight: 56)
        }
        .buttonStyle(InkButtonStyle(solid: solid, radius: 0, compact: true, border: false))
    }

    private func summary(_ state: StudyState) -> some View {
        VStack(alignment: .leading, spacing: 10) {
            BindingLabel(title: state.paused ? "阶段印章" : "学习小结")
            InkRule(dashed: true)
            Text(state.paused ? "阶段完成" : state.completed == 0 ? "当前没有待学词卡" : "本轮完成")
                .inkFont(24, .black, .serif)
            if state.completed > 0 { Text(state.section).inkFont(15, .bold) }
            if state.paused {
                Button("继续学习") { act("continue") }.buttonStyle(InkButtonStyle(solid: true))
            } else {
                Button("返回", action: nav.exitStudy).buttonStyle(InkButtonStyle(solid: true))
            }
        }
        .inkPadding().inkCard(width: 2).padding(.horizontal, 14)
        .frame(maxHeight: .infinity, alignment: .top)
    }
}
