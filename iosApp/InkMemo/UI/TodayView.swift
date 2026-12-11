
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
                LazyVStack(alignment: .leading, spacing: 9) {
                    HeatmapView(today: today, days: activity.mapValues(\.count), streak: store.streak(through: today, activity: activity))
                    Text("新学 \(learned) · 复习 \(max(0, ids.count - learned))").inkFont(11.5, .bold).foregroundStyle(Ink.muted)
                    if ids.isEmpty { Text("完成一次学习后，词卡会出现在这里。").inkFont(13) }
                    ForEach(store.library.cards.filter { ids.contains($0.id) }) { card in
                        WordRow(card: card, detail: store.description(card)?.meaning ?? "")
                    }
                }
                .padding(.horizontal, 13).padding(.vertical, 8)
            }
        }
    }
}

private struct HeatmapView: View {
    let today: Int
    let days: [Int: Int]
    let streak: Int

    private let columns = Array(repeating: GridItem(.flexible(minimum: 4), spacing: 3), count: 21)

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack {
                Text("12 周黑白墨点热力图").inkFont(11, .heavy)
                Spacer()
                Text("连续 \(streak) 天").inkFont(11, .heavy).foregroundStyle(Ink.muted)
            }
            LazyVGrid(columns: columns, spacing: 3) {
                ForEach(0..<84) { index in
                    let day = today - 83 + index
                    let count = days[day] ?? 0
                    let date = Date(timeIntervalSince1970: Double(day) * 86_400 + 43_200)
                    HeatmapCell(level: count == 0 ? 0 : count < 5 ? 1 : count < 15 ? 2 : 3)
                        .aspectRatio(1, contentMode: .fit)
                        .accessibilityLabel("\(date.formatted(.dateTime.month().day()))，\(count) 张")
                }
            }
        }
        .padding(.horizontal, 11).padding(.vertical, 10)
        .inkCard(radius: 12, width: 1.5)
    }
}

private struct HeatmapCell: View {
    let level: Int

    var body: some View {
        Canvas { context, size in
            let rect = CGRect(origin: .zero, size: size)
            let shape = RoundedRectangle(cornerRadius: 2).path(in: rect)
            context.fill(shape, with: .color(level == 3 ? Ink.black : Ink.white))
            if level == 1 || level == 2 {
                let step: CGFloat = level == 1 ? 4.5 : 3
                var hatch = Path()
                var x: CGFloat = -size.height
                while x < size.width + size.height {
                    hatch.move(to: CGPoint(x: x, y: size.height))
                    hatch.addLine(to: CGPoint(x: x + size.height, y: 0))
                    x += step
                }
                context.clipToLayer { _ in }
                context.stroke(hatch, with: .color(Ink.black), lineWidth: level == 1 ? 1 : 1.5)
            }
            context.stroke(shape, with: .color(Ink.black), lineWidth: 1)
        }
        .clipShape(RoundedRectangle(cornerRadius: 2))
    }
}
