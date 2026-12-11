
import SwiftUI

@MainActor
struct TodayView: View {
    @EnvironmentObject private var store: AppStore

    var body: some View {
        let today = store.day()
        let activity = store.activity(through: today)
        let learned = store.library.newStudyDay == today ? store.library.newCardsStudied ?? 0 : 0
        let ids = activity[today] ?? []
        VStack(spacing: 0) {
            PageHeader(title: "今日已学") {
                Text(ids.isEmpty ? "待打卡" : "✓ 今日印章")
                    .inkFont(12, .heavy).padding(.horizontal, 9).padding(.vertical, 5)
                    .foregroundStyle(ids.isEmpty ? Ink.black : Ink.white)
                    .background(ids.isEmpty ? Ink.white : Ink.black, in: Capsule())
                    .overlay(Capsule().strokeBorder(.black, lineWidth: 1.5))
            }
            ScrollView {
                LazyVStack(alignment: .leading, spacing: 10) {
                    HeatmapView(today: today, days: activity.mapValues(\.count), streak: store.streak(through: today, activity: activity))
                    Text("新学 \(learned) · 复习 \(max(0, ids.count - learned))").inkFont(12, .semibold)
                    if ids.isEmpty { Text("完成一次学习后，词卡会出现在这里。").inkFont(14) }
                    ForEach(store.library.cards.filter { ids.contains($0.id) }) { card in
                        WordRow(card: card, detail: store.description(card)?.meaning ?? "")
                    }
                }
                .inkPadding()
            }
        }
    }
}

private struct HeatmapView: View {
    let today: Int
    let days: [Int: Int]
    let streak: Int

    private var monday: Int { today - ((today + 3) % 7 + 7) % 7 }
    private let columns = Array(repeating: GridItem(.flexible(minimum: 4), spacing: 5), count: 12)

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack {
                BindingLabel(title: "近 12 周打卡")
                Text("连续 \(streak) 天").inkFont(11, .bold).fixedSize()
            }
            InkRule(dashed: true)
            HStack(alignment: .top, spacing: 6) {
                VStack(spacing: 4) {
                    ForEach(Array(["一", "二", "三", "四", "五", "六", "日"].enumerated()), id: \.offset) { _, label in
                        Text(label).inkFont(10, .bold).frame(height: 13)
                    }
                }
                LazyVGrid(columns: columns, spacing: 4) {
                    ForEach(0..<84) { index in
                        let day = monday - 77 + index % 12 * 7 + index / 12
                        let count = days[day] ?? 0
                        let date = Date(timeIntervalSince1970: Double(day) * 86_400 + 43_200)
                        Rectangle()
                            .fill(count == 0 ? Ink.white : Ink.black.opacity(count < 5 ? 0.28 : count < 15 ? 0.62 : 1))
                            .overlay(Rectangle().strokeBorder(.black, lineWidth: 1))
                            .frame(height: 13)
                            .opacity(day > today ? 0 : 1)
                            .accessibilityHidden(day > today)
                            .accessibilityLabel("\(date.formatted(.dateTime.month().day()))，\(count) 张")
                    }
                }
            }
            HStack {
                Spacer()
                Text("少").inkFont(10, .bold)
                ForEach([0.0, 0.28, 0.62, 1.0], id: \.self) { shade in
                    Rectangle().fill(Ink.black.opacity(shade))
                        .overlay(Rectangle().strokeBorder(.black, lineWidth: 1)).frame(width: 12, height: 12)
                        .accessibilityHidden(true)
                }
                Text("多").inkFont(10, .bold)
            }
        }
        .inkPadding().inkCard(width: 2)
    }
}
