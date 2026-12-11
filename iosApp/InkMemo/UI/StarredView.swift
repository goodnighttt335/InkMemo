
import SwiftUI

@MainActor
struct StarredView: View {
    @EnvironmentObject private var store: AppStore
    @EnvironmentObject private var nav: AppNavigator

    var body: some View {
        let cards = store.library.cards.filter(\.star)
        VStack(spacing: 0) {
            PageHeader(title: "收藏夹") {
                Chip(title: "练习 \(cards.count) 词", solid: true) {
                    nav.presentStudy(StudyRequest(title: "收藏练习", free: true, filters: ["STARRED"]))
                }.disabled(cards.isEmpty)
            }
            ScrollView {
                LazyVStack(alignment: .leading, spacing: 9) {
                    if cards.isEmpty { Text("点击词卡的星标即可收藏。").inkFont(14) }
                    ForEach(cards) { card in
                        WordRow(card: card, detail: store.description(card)?.meaning ?? "")
                    }
                }.inkPadding()
            }
        }
    }
}
