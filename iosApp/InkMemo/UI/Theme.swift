
import SwiftUI
import UIKit

enum Ink {
    static let paper = Color(red: 246 / 255, green: 245 / 255, blue: 240 / 255)
    static let white = Color.white
    static let black = Color.black
    static let sub = Color(white: 0.133)
    static let muted = Color(white: 0.2)
}

private struct InkScaleKey: EnvironmentKey { static let defaultValue: CGFloat = 1 }
private struct InkHapticsKey: EnvironmentKey { static let defaultValue = true }

extension EnvironmentValues {
    var inkScale: CGFloat {
        get { self[InkScaleKey.self] }
        set { self[InkScaleKey.self] = newValue }
    }
    var inkHaptics: Bool {
        get { self[InkHapticsKey.self] }
        set { self[InkHapticsKey.self] = newValue }
    }
}

private struct InkFont: ViewModifier {
    @Environment(\.inkScale) private var scale
    let size: CGFloat
    let weight: Font.Weight
    let design: Font.Design

    func body(content: Content) -> some View {
        content.font(.system(size: size * scale, weight: weight, design: design))
    }
}

extension View {
    func inkFont(_ size: CGFloat, _ weight: Font.Weight = .regular, _ design: Font.Design = .default) -> some View {
        modifier(InkFont(size: size, weight: weight, design: design))
    }

    func inkCard(radius: CGFloat = 14, width: CGFloat = 1.5) -> some View {
        background(Ink.white)
            .clipShape(RoundedRectangle(cornerRadius: radius))
            .overlay(RoundedRectangle(cornerRadius: radius).strokeBorder(Ink.black, lineWidth: width).allowsHitTesting(false))
    }

    func inkField() -> some View {
        padding(9).background(Ink.white)
            .overlay(RoundedRectangle(cornerRadius: 9).strokeBorder(Ink.black, lineWidth: 1.5).allowsHitTesting(false))
    }

    func inkPadding() -> some View { padding(.horizontal, 14).padding(.vertical, 12) }
}

struct InkButtonStyle: ButtonStyle {
    var solid = false
    var radius: CGFloat = 9
    var compact = false
    var border = true

    func makeBody(configuration: Configuration) -> some View {
        let inverted = solid != configuration.isPressed
        configuration.label
            .inkFont(compact ? 12 : 14, .bold)
            .padding(.horizontal, compact ? 8 : 12)
            .frame(minHeight: compact ? 32 : 44)
            .foregroundStyle(inverted ? Ink.white : Ink.black)
            .background(inverted ? Ink.black : Ink.white, in: RoundedRectangle(cornerRadius: radius))
            .overlay {
                if border {
                    RoundedRectangle(cornerRadius: radius).strokeBorder(Ink.black, lineWidth: 1.5)
                        .allowsHitTesting(false)
                }
            }
            .contentShape(Rectangle())
    }
}

struct Chip: View {
    let title: String
    var solid = false
    let action: () -> Void

    var body: some View {
        Button(title, action: action)
            .buttonStyle(InkButtonStyle(solid: solid, radius: 100, compact: true))
    }
}

enum InkIcon: String {
    case speaker = "speaker.wave.2"
    case star = "star"
    case starFilled = "star.fill"
    case backspace = "delete.left"
    case hideKeyboard = "keyboard.chevron.compact.down"
    case add = "plus"
    case menu = "ellipsis"
    case close = "xmark"
    case search = "magnifyingglass"
}

struct IconButton: View {
    let icon: InkIcon
    let label: String
    var small = false
    let action: () -> Void

    var body: some View {
        let size: CGFloat = small ? 28 : 32
        Button(action: action) {
            Image(systemName: icon.rawValue)
                .font(.system(size: small ? 13 : 15, weight: .semibold))
                .frame(width: size, height: size)
        }
        .buttonStyle(InkIconButtonStyle(solid: icon == .starFilled, size: size, radius: small ? 7 : 8))
        .accessibilityLabel(label)
    }
}

private struct InkIconButtonStyle: ButtonStyle {
    var solid = false
    var size: CGFloat = 32
    var radius: CGFloat = 8

    func makeBody(configuration: Configuration) -> some View {
        let inverted = solid != configuration.isPressed
        configuration.label
            .frame(width: size, height: size)
            .foregroundStyle(inverted ? Ink.white : Ink.black)
            .background(inverted ? Ink.black : Ink.white, in: RoundedRectangle(cornerRadius: radius))
            .overlay(RoundedRectangle(cornerRadius: radius).strokeBorder(Ink.black, lineWidth: 1.5).allowsHitTesting(false))
            .contentShape(Rectangle())
    }
}

struct Hole: View {
    var body: some View {
        Circle().strokeBorder(lineWidth: 1.5).frame(width: 9, height: 9).accessibilityHidden(true)
    }
}

struct InkRule: View {
    var dashed = false
    var width: CGFloat = 1.5

    var body: some View {
        Canvas { context, size in
            var path = Path()
            path.move(to: CGPoint(x: 0, y: size.height / 2))
            path.addLine(to: CGPoint(x: size.width, y: size.height / 2))
            context.stroke(path, with: .color(Ink.black), style: StrokeStyle(lineWidth: width, dash: dashed ? [5, 4] : []))
        }
        .frame(height: width)
        .accessibilityHidden(true)
    }
}

struct BindingLabel: View {
    let title: String
    var body: some View {
        HStack(spacing: 6) {
            Hole()
            Text(title).inkFont(12, .heavy)
            Spacer(minLength: 0)
        }
    }
}

struct IndexMark: View {
    var body: some View {
        VStack(alignment: .leading, spacing: 3) {
            Hole().scaleEffect(0.65).frame(width: 7, height: 6)
            InkRule(dashed: true, width: 1)
            Rectangle().frame(width: 15, height: 2)
            Rectangle().frame(width: 11, height: 2)
        }
        .padding(4).frame(width: 28, height: 28)
        .inkCard(radius: 5, width: 1.6)
        .accessibilityHidden(true)
    }
}

struct PageHeader<Trailing: View>: View {
    let title: String
    var back: (() -> Void)?
    @ViewBuilder var trailing: Trailing

    var body: some View {
        HStack(spacing: 7) {
            if let back {
                Button(action: back) {
                    HStack(spacing: 3) {
                        Image(systemName: "chevron.left").font(.system(size: 13, weight: .heavy))
                        Text("返回").inkFont(13, .heavy)
                    }
                    .frame(minHeight: 32).contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel("返回")
            } else {
                Hole()
            }
            Text(title).inkFont(17, .black).lineLimit(1).accessibilityAddTraits(.isHeader)
            Spacer(minLength: 4)
            trailing
        }
        .padding(.horizontal, 13).padding(.top, 6).padding(.bottom, 4)
        .frame(minHeight: 40)
    }
}

struct StrongModal<Content: View, Actions: View>: View {
    let title: String
    let close: () -> Void
    @ViewBuilder var actions: Actions
    @ViewBuilder var content: Content

    var body: some View {
        GeometryReader { proxy in
            ZStack {
                Ink.white.opacity(0.82).ignoresSafeArea()
                    .onTapGesture(perform: close).accessibilityHidden(true)
                VStack(spacing: 0) {
                    HStack(spacing: 6) {
                        Text(title).inkFont(18, .black).accessibilityAddTraits(.isHeader)
                        Spacer()
                        actions
                        IconButton(icon: .close, label: "关闭", action: close)
                    }
                    .inkPadding()
                    InkRule(width: 2)
                    ViewThatFits(in: .vertical) {
                        content.inkPadding()
                        ScrollView { content.inkPadding() }
                    }
                }
                .frame(maxWidth: 460)
                .frame(maxHeight: proxy.size.height * 0.93)
                .background {
                    ZStack {
                        Rectangle().fill(Ink.black).offset(x: 6, y: 6)
                        Rectangle().fill(Ink.white)
                    }
                }
                .overlay(Rectangle().strokeBorder(.black, lineWidth: 3).allowsHitTesting(false))
                .padding(.horizontal, 21)
            }
        }
        .accessibilityAddTraits(.isModal)
    }
}

struct EinkToast: View {
    let text: String
    var body: some View {
        Text(text).inkFont(13, .bold).multilineTextAlignment(.center)
            .foregroundStyle(Ink.white).padding(.horizontal, 15).padding(.vertical, 10)
            .background(Ink.black, in: RoundedRectangle(cornerRadius: 10))
            .padding(.horizontal, 18).allowsHitTesting(false)
    }
}
