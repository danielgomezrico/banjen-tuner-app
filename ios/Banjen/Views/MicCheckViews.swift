import BanjenCore
import SwiftUI

private let paper = AppColors.settingsBackground
private let stripPaper = Color(red: 0xED / 255, green: 0xE4 / 255, blue: 0xC8 / 255)
private let ruleColor = Color(red: 0xD6 / 255, green: 0xC9 / 255, blue: 0xA8 / 255)
private let softInk = Color(red: 0x5C / 255, green: 0x4A / 255, blue: 0x3E / 255)
private let stringEdge = Color(red: 0x9C / 255, green: 0x5C / 255, blue: 0x2A / 255)
private let stringFill = Color(red: 0xE8 / 255, green: 0x9C / 255, blue: 0x5A / 255)

func micWords(_ state: MicCheckState) -> MicWords? {
    let aLittle = String(localized: "mic_word_a_little")
    switch state.phase {
    case .off, .denied, .idle: return nil
    case .unavailable:
        return MicWords(
            main: String(localized: "mic_word_unavailable"), sub: String(localized: "mic_word_unavailable_sub"), size: .soft
        )
    case .tone:
        return MicWords(main: String(localized: "mic_word_tone"), sub: String(localized: "mic_word_tone_sub"), size: .soft)
    case .waiting: return MicWords(main: String(localized: "mic_word_play"), size: .soft)
    case .noisy:
        return MicWords(main: String(localized: "mic_word_noisy"), sub: String(localized: "mic_word_noisy_sub"), size: .soft)
    case .flat: return MicWords(main: String(localized: "mic_word_low"), sub: state.sure ? String(localized: "mic_word_tighten") : "")
    case .closeFlat: return MicWords(main: String(localized: "mic_word_low"), sub: String(localized: "mic_word_tighten") + "\n" + aLittle)
    case .hold: return MicWords(main: String(localized: "mic_word_right"), sub: String(localized: "mic_word_hold"))
    case .closeSharp: return MicWords(main: String(localized: "mic_word_high"), sub: String(localized: "mic_word_loosen") + "\n" + aLittle)
    case .sharp: return MicWords(main: String(localized: "mic_word_high"), sub: state.sure ? String(localized: "mic_word_loosen") : "")
    case .inTune:
        let main = state.allDone ? String(localized: "mic_word_all_in_tune") : String(localized: "mic_word_in_tune")
        return MicWords(main: main, size: .confirm)
    }
}

/// The quiet way in, shown while the check is off.
struct MicCheckLink: View {
    let justTurnedOff: Bool
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            Text(justTurnedOff ? String(localized: "mic_is_off") : String(localized: "mic_check"))
                .font(.system(size: 16))
                .underline(!justTurnedOff)
                .foregroundColor(softInk)
                .padding(.horizontal, 12)
                .background(Capsule().fill(paper.opacity(0.85)))
                .frame(minHeight: 48)
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .allowsHitTesting(!justTurnedOff)
        .accessibilityIdentifier("mic_check_link")
    }
}

/// Always visible while the check is on, so turning it off is one tap.
struct MicCheckStrip: View {
    let state: MicCheckState
    let notes: [Note]
    let canDeselect: Bool
    let onTurnOff: () -> Void
    let onFix: () -> Void

    var body: some View {
        HStack(spacing: 12) {
            VStack(alignment: .leading, spacing: 2) {
                Text(matchTitle)
                    .font(.system(size: 17, weight: .semibold))
                    .foregroundColor(micInk)
                    .fixedSize(horizontal: false, vertical: true)
                if state.denied {
                    Button(action: onFix) {
                        Text(String(localized: "mic_fix"))
                            .font(.system(size: 16, weight: .semibold))
                            .underline()
                            .foregroundColor(micInk)
                            .frame(minHeight: 44)
                            .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                } else if let matchHint {
                    Text(matchHint)
                        .font(.system(size: 14))
                        .foregroundColor(softInk)
                        .fixedSize(horizontal: false, vertical: true)
                } else if state.active >= 0 {
                    Text(hzText)
                        .font(.system(size: 14).monospacedDigit())
                        .foregroundColor(softInk)
                }
                if state.listening, state.active < 0, !state.headphones {
                    Text(String(localized: "mic_tip_headphones"))
                        .font(.system(size: 14))
                        .foregroundColor(softInk)
                }
            }
            Spacer(minLength: 0)
            Button(action: onTurnOff) {
                Text(String(localized: "mic_turn_off"))
                    .font(.system(size: 16, weight: .semibold))
                    .foregroundColor(micInk)
                    .padding(.horizontal, 16)
                    .frame(minHeight: 52)
                    .overlay(Capsule().stroke(AppColors.pillBorder, lineWidth: 1))
                    .contentShape(Capsule())
            }
            .buttonStyle(.plain)
            .accessibilityLabel(String(localized: "mic_turn_off_label"))
            .accessibilityIdentifier("mic_check_turn_off")
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 8)
        .frame(maxWidth: .infinity, minHeight: micStripHeight)
        .background(stripPaper.ignoresSafeArea(edges: .bottom))
        .overlay(alignment: .top) { ruleColor.frame(height: 1) }
        .onChange(of: spokenStatus) { _, status in
            AccessibilityNotification.Announcement(status).post()
        }
    }

    /// Which string the readings are compared with, and whether the player or Banjen chose it.
    private var matchTitle: String {
        if state.denied { return String(localized: "mic_status_blocked") }
        if state.phase == .unavailable { return String(localized: "mic_status_unavailable") }
        guard let note = notes[safe: state.active] else { return String(localized: "mic_match_any") }
        let title = if state.selected >= 0 {
            String(localized: "mic_match_selected")
        } else if state.sure {
            String(localized: "mic_match_heard")
        } else {
            String(localized: "mic_match_closest")
        }
        return String(format: title, note.name, notes.count - state.active)
    }

    private var matchHint: String? {
        guard state.hearing else { return nil }
        if state.active < 0 { return String(localized: "mic_match_any_hint") }
        if state.selected >= 0 { return canDeselect && state.hz <= 0 ? String(localized: "mic_match_selected_hint") : nil }
        return state.sure ? nil : String(localized: "mic_match_closest_hint")
    }

    private var hzText: String {
        let target = state.targetHz.formatted(.number.precision(.fractionLength(1)))
        guard state.hz > 0 else { return String(format: String(localized: "mic_hz_target"), target) }
        let heard = state.hz.formatted(.number.precision(.fractionLength(1)))
        return String(format: String(localized: "mic_hz_heard"), heard, target)
    }

    private var spokenStatus: String {
        guard let words = micWords(state), state.phase != .unavailable else { return matchTitle }
        if state.phase == .inTune {
            return state.allDone
                ? String(localized: "mic_said_all_in_tune")
                : String(format: String(localized: "mic_said_in_tune"), notes[safe: state.active]?.name ?? "")
        }
        return "\(matchTitle). \(words.main). \(words.sub)".replacingOccurrences(of: "\n", with: " ")
    }
}

struct MicCheckSettingRow: View {
    let state: MicCheckState
    let onChange: (Bool) -> Void

    var body: some View {
        Toggle(isOn: Binding(get: { state.enabled }, set: onChange)) {
            VStack(alignment: .leading, spacing: 2) {
                Text(String(localized: "mic_check")).font(.system(size: 18)).foregroundColor(micInk)
                Text(note).font(.system(size: 16)).foregroundColor(softInk)
            }
        }
        .tint(micInk)
        .frame(minHeight: 60)
        .accessibilityIdentifier("mic_check_setting")
    }

    private var note: String {
        if state.denied { return String(localized: "mic_note_blocked") }
        return state.enabled ? String(localized: "mic_note_on") : String(localized: "mic_note_off")
    }
}

/// Shown before the system's own permission question, so that question is no surprise.
struct MicIntroSheet: View {
    let onTurnOn: () -> Void

    var body: some View {
        MicSheet(
            title: String(localized: "mic_intro_title"),
            primary: String(localized: "mic_turn_on"),
            secondary: String(localized: "mic_not_now"),
            onPrimary: onTurnOn
        ) {
            HStack(alignment: .top, spacing: 0) {
                LegendItem(label: String(localized: "mic_word_low").replacingOccurrences(of: "\n", with: " "), yours: -11)
                LegendItem(label: String(localized: "mic_word_high").replacingOccurrences(of: "\n", with: " "), yours: 11)
                LegendItem(
                    label: String(localized: "mic_word_in_tune").replacingOccurrences(of: "\n", with: " "), yours: nil
                )
            }
            SheetText(Text(String(localized: "mic_intro_body")))
            SheetText(
                Text(String(localized: "mic_intro_headphones")).bold()
                    + Text(" " + String(localized: "mic_intro_headphones_why"))
            )
            SheetText(Text(String(localized: "mic_intro_permission")))
        }
    }
}

struct MicBlockedSheet: View {
    @Environment(\.openURL) private var openURL

    var body: some View {
        MicSheet(
            title: String(localized: "mic_blocked_title"),
            primary: String(localized: "mic_open_settings"),
            secondary: String(localized: "mic_keep_by_ear"),
            onPrimary: {
                if let url = URL(string: UIApplication.openSettingsURLString) { openURL(url) }
            }
        ) {
            SheetText(Text(String(localized: "mic_blocked_body")))
        }
    }
}

private struct MicSheet<Content: View>: View {
    let title: String
    let primary: String
    let secondary: String
    let onPrimary: () -> Void
    @ViewBuilder let content: Content
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        VStack(spacing: 8) {
            ScrollView {
                VStack(alignment: .leading, spacing: 16) {
                    Text(title)
                        .font(.system(size: 26, weight: .bold))
                        .foregroundColor(micInk)
                        .accessibilityAddTraits(.isHeader)
                    content
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(.top, 28)
            }
            Button {
                dismiss()
                onPrimary()
            } label: {
                Text(primary)
                    .font(.system(size: 18, weight: .semibold))
                    .foregroundColor(paper)
                    .frame(maxWidth: .infinity, minHeight: 60)
                    .background(Capsule().fill(micInk))
            }
            .buttonStyle(.plain)
            Button { dismiss() } label: {
                Text(secondary)
                    .font(.system(size: 18, weight: .semibold))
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
    let text: Text

    init(_ text: Text) { self.text = text }

    var body: some View {
        text.font(.system(size: 18)).lineSpacing(4).foregroundColor(micInk)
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
            Text(label).font(.system(size: 16)).foregroundColor(micInk).multilineTextAlignment(.center)
        }
        .frame(maxWidth: .infinity)
        .accessibilityHidden(true)
    }
}
