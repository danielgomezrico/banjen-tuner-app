import BanjenCore
import SwiftUI

private let middle = 2
private let middleColours = 3

/// The main screen in miniature, with the same strings and the same match.
/// `plays` shows one being tuned; otherwise it only hums. Mirrors MatchScene.kt.
struct MatchScene: View {
    let plays: Bool
    let paper: Color
    @Environment(\.accessibilityReduceMotion) private var reducedMotion
    @State private var start = Date()

    var body: some View {
        TimelineView(.animation(paused: reducedMotion)) { timeline in
            let elapsed = reducedMotion ? 0 : max(0, timeline.date.timeIntervalSince(start) * 1000)
            let ms = elapsed.truncatingRemainder(dividingBy: MatchDemo.loopMs)
            ZStack(alignment: .bottom) {
                Canvas { ctx, size in draw(ctx, size: size, elapsed: elapsed, ms: ms) }
                if plays { CueWord(cue: MatchDemo.cue(ms: ms)).padding(.bottom, 8) }
            }
        }
        .frame(height: plays ? 268 : 180)
        .accessibilityHidden(true)
    }

    private func draw(_ ctx: GraphicsContext, size: CGSize, elapsed: Double, ms: Double) {
        let full = Path(CGRect(origin: .zero, size: size))
        let backdrop = Gradient(stops: bgGradientStops.map { Gradient.Stop(color: $0.1, location: $0.0) })
        ctx.fill(full, with: .linearGradient(backdrop, startPoint: .zero, endPoint: CGPoint(x: 0, y: size.height)))
        ctx.fill(full, with: .radialGradient(
            Gradient(colors: [.clear, .black.opacity(0.15)]),
            center: CGPoint(x: size.width / 2, y: size.height * 0.45), startRadius: 0, endRadius: size.width * 0.75
        ))

        var strings = ctx
        if plays, !reducedMotion { strings.opacity = MatchDemo.alpha(ms: ms) }
        let pose = !plays ? MatchDemo.alone : reducedMotion ? MatchDemo.still : MatchDemo.pose(ms: ms)
        drawStrings(strings, size: size, pose: pose, end: size.height * (plays ? 0.72 : 1), elapsed: elapsed)

        ctx.fill(full, with: .linearGradient(
            Gradient(colors: [paper.opacity(0), paper]),
            startPoint: CGPoint(x: 0, y: size.height * 0.5), endPoint: CGPoint(x: 0, y: size.height * 0.92)
        ))
    }

    private func drawStrings(_ ctx: GraphicsContext, size: CGSize, pose: MatchDemo.Pose, end: CGFloat, elapsed: Double) {
        let painter = MicCheckPainter(check: pose, reducedMotion: reducedMotion)
        let band = size.width / CGFloat(stringPalette.count)
        let column = StringColumn(
            centerX: band * (CGFloat(middle) + 0.5), bandWidth: band, top: 0, gapTop: end, gapBottom: end, bottom: end
        )
        let colors = stringPalette[middleColours]
        func revealed(_ distance: Int) -> GraphicsContext {
            var clipped = ctx
            let left = 1 - min(1, max(0, (elapsed - Double(distance) * 90) / 700))
            let height = reducedMotion ? size.height : size.height * (1 - left * left * left)
            clipped.clip(to: Path(CGRect(x: 0, y: 0, width: size.width, height: height)))
            return clipped
        }

        if pose.moment >= 0 {
            painter.drawGlow(ctx, size: size, centerX: column.centerX, color: lerpColor(colors.idle, colors.active, 0.6))
            painter.drawEchoes(ctx, size: size, column: column, color: colors.idle, avoid: .zero)
        }
        // The middle string borrows the orange of the one it displaces, so no colour shows twice.
        let neighbours = stringPalette.indices.filter { $0 != middleColours }.map { stringPalette[$0].idle }
        for i in stringPalette.indices where i != middle {
            let distance = abs(i - middle)
            revealed(distance).stroke(
                painter.swaying(band * (CGFloat(i) + 0.5), 0, size.height, painter.sway(distance: distance)),
                with: .color(neighbours[i < middle ? i : i - 1].opacity(painter.asideAlpha(distance: distance))),
                lineWidth: 3
            )
        }
        painter.drawPair(
            revealed(0), column: column, wordsBottom: end, idle: colors.idle, active: colors.active, seconds: elapsed / 1000
        )
    }
}

private struct CueWord: View {
    let cue: MatchDemo.Cue

    var body: some View {
        ZStack {
            Text(word)
                .font(.system(size: 34, weight: .bold))
                .foregroundColor(micInk)
                .lineLimit(1)
                .minimumScaleFactor(0.6)
                .id(cue)
                .transition(.asymmetric(
                    insertion: .scale(scale: cue == .inTune ? 0.5 : 0.85).combined(with: .opacity), removal: .opacity
                ))
        }
        .frame(maxWidth: .infinity)
        .animation(.spring(response: 0.4, dampingFraction: 0.55), value: cue)
    }

    private var word: String {
        let text = switch cue {
        case .low: String(localized: "mic_word_low")
        case .high: String(localized: "mic_word_high")
        case .right: String(localized: "mic_word_right")
        case .inTune: String(localized: "mic_word_in_tune")
        }
        return text.replacingOccurrences(of: "\n", with: " ")
    }
}
