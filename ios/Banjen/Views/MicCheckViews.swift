import Accessibility
import BanjenCore
import SwiftUI

private let paper = AppColors.settingsBackground
private let stripPaper = Color(red: 0xED / 255, green: 0xE4 / 255, blue: 0xC8 / 255)
private let ruleColor = Color(red: 0xD6 / 255, green: 0xC9 / 255, blue: 0xA8 / 255)
private let softInk = Color(red: 0x5C / 255, green: 0x4A / 255, blue: 0x3E / 255)
private let stringEdge = Color(red: 0x9C / 255, green: 0x5C / 255, blue: 0x2A / 255)
private let stringFill = Color(red: 0xE8 / 255, green: 0x9C / 255, blue: 0x5A / 255)

/// The text behind a key that BanjenCore chose.
func micText(_ key: String) -> String { Bundle.main.localizedString(forKey: key, value: nil, table: nil) }

func micWords(_ message: MicMessage) -> MicWords? {
    message.main.map { MicWords(main: micText($0), sub: message.sub.map(micText) ?? "", size: message.size) }
}

/// The words of a message as one sentence. `note` is the string they are about.
func micSaidText(_ message: MicMessage, note: String?) -> String {
    if message == .allInTune { return String(localized: "mic_said_all_in_tune") }
    if message == .inTune, let note { return String(format: String(localized: "mic_said_in_tune"), note) }
    guard let words = micWords(message) else { return "" }
    return [words.main, words.sub].filter { !$0.isEmpty }.joined(separator: ". ").replacingOccurrences(of: "\n", with: " ")
}

func sayAloud(_ text: String) { AccessibilityNotification.Announcement(text).post() }

/// A font that follows the phone's text size, as far as the microphone's texts have room for.
private struct MicFont: ViewModifier {
    let size: Double
    let weight: Font.Weight
    let atMost: Double
    @ScaledMetric(relativeTo: .callout) var percent = 100.0

    func body(content: Content) -> some View {
        content.font(.system(size: min(atMost, MicTextScale(percent / 100)(size)), weight: weight))
    }
}

private extension View {
    func micFont(_ size: Double, _ weight: Font.Weight = .regular, atMost: Double = .infinity) -> some View {
        modifier(MicFont(size: size, weight: weight, atMost: atMost))
    }

    /// The outlined button of the tuning screen.
    func micPill(side: Double) -> some View {
        multilineTextAlignment(.center)
            .foregroundColor(micInk)
            .padding(.horizontal, side)
            .padding(.vertical, 8)
            .frame(minHeight: 56)
            .overlay(Capsule().stroke(AppColors.pillBorder, lineWidth: 1))
            .contentShape(Capsule())
    }
}

/// The way in, always in the same place while the check is off.
struct MicCheckButton: View {
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            HStack(spacing: 8) {
                Image(systemName: "mic.fill").accessibilityHidden(true)
                Text(String(localized: "mic_check"))
            }
            .micFont(16, .semibold)
            .micPill(side: 20)
            .background(Capsule().fill(paper))
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier("mic_check_button")
    }
}

/// Said once after the check went off, in the empty place of the ad. Its text only grows as far as two lines
/// still fit under the way in.
struct MicOffNotice: View {
    var body: some View {
        Text(String(localized: "mic_is_off"))
            .micFont(16, atMost: 21)
            .multilineTextAlignment(.center)
            .foregroundColor(micInk)
            .padding(.horizontal, 12)
            .padding(.vertical, 4)
            .background(RoundedRectangle(cornerRadius: 12).fill(paper.opacity(0.85)))
            .accessibilityIdentifier("mic_check_off")
    }
}

/// The way on when a session waits for a string that does not get in tune.
struct MicNextStringButton: View {
    let isLast: Bool
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            Text(isLast ? String(localized: "session_stop") : String(localized: "mic_next_string"))
                .micFont(16, .semibold)
                .micPill(side: 24)
                .background(Capsule().fill(paper))
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier("mic_next_string")
    }
}

/// Always visible while the check is on: what the microphone is doing, and turning it off is one tap.
struct MicCheckStrip: View {
    let state: MicCheckState
    let scale: MicTextScale
    let onTurnOff: () -> Void

    var body: some View {
        HStack(spacing: 12) {
            VStack(alignment: .leading, spacing: 2) {
                MicLevel(bars: state.bars, paused: state.paused)
                Text(micText(MicStripStatus(state).text))
                    .micFont(16, .semibold)
                    .foregroundColor(micInk)
                    .lineLimit(1)
                    .minimumScaleFactor(0.5)
                    .accessibilityIdentifier("mic_check_status")
                if scale.showsNote, let note = MicStripStatus.note(state) {
                    Text(micText(note))
                        .micFont(14)
                        .foregroundColor(softInk)
                        .lineLimit(2)
                        .minimumScaleFactor(0.7)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            Button(action: onTurnOff) {
                Text(String(localized: "mic_turn_off"))
                    .micFont(16, .semibold, atMost: 22)
                    .lineLimit(1)
                    .micPill(side: 16)
            }
            .buttonStyle(.plain)
            .fixedSize()
            .accessibilityLabel(String(localized: "mic_turn_off_label"))
            .accessibilityIdentifier("mic_check_turn_off")
        }
        .padding(.horizontal, 16)
        .frame(maxWidth: .infinity)
        // One height in every phase: the strip never moves between two plucks.
        .frame(height: scale.stripHeight)
        .contentShape(Rectangle())
        // A tap beside the button must not play the string underneath.
        .gesture(TapGesture())
        .background(stripPaper.contentShape(Rectangle()).gesture(TapGesture()).ignoresSafeArea(edges: .bottom))
        .overlay(alignment: .top) { ruleColor.frame(height: 1).accessibilityHidden(true) }
    }
}

/// Proof that the microphone hears: dots that fill with the sound, before there is any verdict. They are rings
/// while Banjen's own tone has its turn, so a microphone that waits does not look like one that is deaf.
private struct MicLevel: View {
    let bars: Int
    let paused: Bool

    var body: some View {
        HStack(spacing: 5) {
            Image(systemName: "mic.fill")
                .font(.system(size: 18))
                .foregroundColor(paused ? softInk.opacity(0.5) : micInk)
                .frame(width: 24, height: 24)
            ForEach(0 ..< 5, id: \.self) { dot in
                ZStack {
                    if paused {
                        Circle().strokeBorder(softInk, lineWidth: 1.5)
                    } else if dot < bars {
                        Circle().fill(micInk)
                    } else {
                        Circle().fill(softInk.opacity(0.6)).frame(width: 5, height: 5)
                    }
                }
                .frame(width: 10, height: 10)
            }
        }
        .transaction { $0.animation = nil }
        .accessibilityHidden(true)
    }
}

/// The advice as one thing that a finger finds with VoiceOver, right above the strip. Touches go through it.
struct MicAdviceElement: View {
    let text: String

    var body: some View {
        Color.clear
            .frame(height: 120)
            .accessibilityElement()
            .accessibilityLabel(String(localized: "mic_check"))
            .accessibilityValue(text)
            .accessibilityIdentifier("mic_check_said")
            .allowsHitTesting(false)
    }
}

/// The switch shows whether Banjen really listens, not what was once chosen.
struct MicCheckSettingRow: View {
    let state: MicCheckState
    let onChange: (Bool) -> Void

    var body: some View {
        Toggle(isOn: Binding(get: { state.listening }, set: onChange)) {
            VStack(alignment: .leading, spacing: 2) {
                Text(String(localized: "mic_check")).micFont(18).foregroundColor(micInk)
                Text(note).micFont(16).foregroundColor(softInk)
            }
        }
        .tint(micInk)
        .frame(minHeight: 60)
        .accessibilityIdentifier("mic_check_setting")
    }

    private var note: String {
        if !state.listening { return String(localized: "mic_note_off") }
        return MicStripStatus(state) == .noSound ? String(localized: "mic_note_no_sound") : String(localized: "mic_note_on")
    }
}

/// Shown before the system's own question, so that question is no surprise. What happens to the sound comes first.
struct MicIntroSheet: View {
    let onContinue: () -> Void
    let onNotNow: () -> Void

    var body: some View {
        MicSheetPage(
            title: String(localized: "mic_intro_title"),
            primary: String(localized: "mic_continue"),
            secondary: String(localized: "mic_not_now"),
            onPrimary: onContinue,
            onSecondary: onNotNow
        ) {
            SheetText(String(localized: "mic_intro_privacy"), .semibold)
            HStack(alignment: .top, spacing: 0) {
                LegendItem(label: String(localized: "mic_word_low").replacingOccurrences(of: "\n", with: " "), yours: -11)
                LegendItem(label: String(localized: "mic_word_high").replacingOccurrences(of: "\n", with: " "), yours: 11)
                LegendItem(
                    label: String(localized: "mic_word_in_tune").replacingOccurrences(of: "\n", with: " "), yours: nil
                )
            }
            SheetText(String(localized: "mic_intro_body"))
            SheetText(String(localized: "mic_intro_headphones"))
            SheetText(String(localized: "mic_intro_permission"))
        }
    }
}

/// Only for a player who asked for the microphone again after the phone stopped asking.
struct MicHelpSheet: View {
    let onOpenSettings: () -> Void
    let onKeepByEar: () -> Void

    var body: some View {
        MicSheetPage(
            title: String(localized: "mic_help_title"),
            primary: String(localized: "mic_open_settings"),
            secondary: String(localized: "mic_keep_by_ear"),
            onPrimary: onOpenSettings,
            onSecondary: onKeepByEar
        ) {
            SheetText(String(localized: "mic_help_body"))
        }
    }
}

private struct MicSheetPage<Content: View>: View {
    let title: String
    let primary: String
    let secondary: String
    let onPrimary: () -> Void
    let onSecondary: () -> Void
    @ViewBuilder let content: Content

    var body: some View {
        VStack(spacing: 16) {
            ScrollView {
                VStack(alignment: .leading, spacing: 16) {
                    Text(title)
                        .micFont(26, .bold)
                        .foregroundColor(micInk)
                        .accessibilityAddTraits(.isHeader)
                    content
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(.top, 28)
            }
            Button(action: onPrimary) {
                Text(primary)
                    .micFont(18, .semibold)
                    .foregroundColor(paper)
                    .frame(maxWidth: .infinity, minHeight: 60)
                    .background(Capsule().fill(micInk))
            }
            .buttonStyle(.plain)
            Button(action: onSecondary) {
                Text(secondary)
                    .micFont(18, .semibold)
                    .foregroundColor(micInk)
                    .frame(maxWidth: .infinity, minHeight: 60)
                    .overlay(Capsule().stroke(AppColors.pillBorder, lineWidth: 1))
                    .contentShape(Capsule())
            }
            .buttonStyle(.plain)
        }
        .padding(.horizontal, 24)
        .padding(.bottom, 16)
        .background(paper.ignoresSafeArea())
        .presentationDetents([.large])
        .presentationDragIndicator(.visible)
    }
}

private struct SheetText: View {
    let text: String
    let weight: Font.Weight

    init(_ text: String, _ weight: Font.Weight = .regular) {
        self.text = text
        self.weight = weight
    }

    var body: some View {
        Text(text).micFont(18, weight).lineSpacing(4).foregroundColor(micInk)
            .fixedSize(horizontal: false, vertical: true)
    }
}

/// `yours` is the dashed line's side; nil draws the joined string.
private struct LegendItem: View {
    let label: String
    let yours: CGFloat?

    var body: some View {
        VStack(spacing: 4) {
            Canvas { ctx, size in
                func line(_ x: CGFloat, _ color: Color, _ width: CGFloat, dash: [CGFloat] = []) {
                    var path = Path()
                    path.move(to: CGPoint(x: x, y: 0))
                    path.addLine(to: CGPoint(x: x, y: size.height))
                    ctx.stroke(path, with: .color(color), style: StrokeStyle(lineWidth: width, dash: dash))
                }
                let x = size.width / 2 - (yours ?? 0) / 2
                line(x, stringEdge, yours == nil ? 32 : 8)
                line(x, stringFill, yours == nil ? 26 : 5)
                if let yours { line(size.width / 2 + yours, micInk, 3.5, dash: [16, 9]) }
            }
            .frame(width: 64, height: 56)
            Text(label).micFont(16).foregroundColor(micInk).multilineTextAlignment(.center)
        }
        .frame(maxWidth: .infinity)
        .accessibilityHidden(true)
    }
}
