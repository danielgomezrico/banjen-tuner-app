import BanjenCore
import SwiftUI

let micInk = Color(red: 0x49 / 255, green: 0x25 / 255, blue: 0x1E / 255)

/// The one short message on the canvas. `size` picks its weight against the strings.
struct MicWords: Equatable {
    var main: String
    var sub = ""
    var size = MicMessage.Size.normal
}

/// Where one string's column sits. The label splits the string into an upper and a lower part.
struct StringColumn {
    let centerX: CGFloat
    let bandWidth: CGFloat
    let top: CGFloat
    let gapTop: CGFloat
    let gapBottom: CGFloat
    let bottom: CGFloat
}

/// Drawing for the microphone check. Mirrors MicCheckDrawing.kt.
struct MicCheckPainter {
    let check: MicCheck
    let reducedMotion: Bool

    private static let dimmed = 0.35
    private static let segments = 60

    /// Opacity of a string that is not the selected one, while the check is listening.
    func asideAlpha(distance: Int) -> Double {
        let wake = check.moment >= 0
            ? MatchMoment.wake(ms: check.moment, distance: distance, allDone: check.allDone) : 0
        return Self.dimmed - 0.13 * check.gather + 0.55 * wake
    }

    func sway(distance: Int) -> CGFloat {
        check.moment < 0 ? 0 : MatchMoment.swing(ms: check.moment, distance: distance, allDone: check.allDone)
    }

    /// The matched string's colour washing over the screen.
    func drawGlow(_ ctx: GraphicsContext, size: CGSize, centerX: CGFloat, color: Color) {
        let alpha = MatchMoment.glowAlpha(ms: check.moment)
        let reach = max(1, size.width * 0.95 * MatchMoment.glowReach(ms: check.moment))
        let stops = [(0.0, 0.0), (0.25, 0.3), (0.5, 1), (0.75, 0.3), (1, 0)]
            .map { Gradient.Stop(color: color.opacity($0.1 * alpha), location: $0.0) }
        ctx.fill(
            Path(CGRect(origin: .zero, size: size)),
            with: .linearGradient(
                Gradient(stops: stops),
                startPoint: CGPoint(x: centerX - reach, y: 0),
                endPoint: CGPoint(x: centerX + reach, y: 0)
            )
        )
    }

    /// Rings leaving the string; `avoid` keeps them off the words.
    func drawEchoes(_ ctx: GraphicsContext, size: CGSize, column: StringColumn, color: Color, avoid: CGRect) {
        guard check.moment < MatchMoment.restMs else { return }
        var ctx = ctx
        ctx.clip(to: Path(avoid), options: .inverse)
        for echo in MatchMoment.echoes(ms: check.moment) where echo.alpha > 0 {
            let reach = column.bandWidth * echo.distance
            for side in [-1.0, 1] {
                for (from, to) in [(column.top, column.gapTop), (column.gapBottom, column.bottom)] {
                    var path = Path()
                    path.move(to: CGPoint(x: column.centerX + side * reach * 0.8, y: from))
                    path.addQuadCurve(
                        to: CGPoint(x: column.centerX + side * reach * 0.8, y: to),
                        control: CGPoint(x: column.centerX + side * reach * 1.2, y: (from + to) / 2)
                    )
                    ctx.stroke(path, with: .color(color.opacity(echo.alpha)), lineWidth: 2.5)
                }
            }
        }
    }

    /// Banjen's string and the player's, or the one string they became.
    func drawPair(
        _ ctx: GraphicsContext, column: StringColumn, wordsBottom: CGFloat, idle: Color, active: Color, seconds: Double
    ) {
        let parts = [(column.top, column.gapTop, true), (wordsBottom, column.bottom, false)].filter { $0.1 > $0.0 }
        if check.moment >= 0 {
            for (from, to, labelAtEnd) in parts {
                ctx.fill(zipped(column.centerX, from, to, labelAtEnd: labelAtEnd, extra: 6), with: .color(idle))
                ctx.fill(zipped(column.centerX, from, to, labelAtEnd: labelAtEnd, extra: 0), with: .color(active))
            }
            return
        }

        let still = 1 - check.gather
        let near = reducedMotion ? 0 : min(1, max(0, (60 - abs(check.cents)) / 35)) * check.yours * still
        let pulse = near * pow(cos(.pi * check.beat), 2)
        let toneSway = check.wantsTone && !reducedMotion ? 2.5 : 0
        let amplitude = (toneSway * (1 - near) + 6 * pulse) * still
        let yoursAmplitude = max(amplitude * 0.8, reducedMotion ? 0 : 1.2 * still)
        let offset = drawnOffset(limit: column.bandWidth / 2 - 9) * (1 - 0.75 * check.gather)
        let gap = 9 * still

        for (from, to, _) in parts {
            let tone = wavy(column.centerX, from, to, amplitude: amplitude, seconds: seconds)
            ctx.stroke(tone, with: .color(idle), style: StrokeStyle(lineWidth: 8, lineJoin: .round))
            ctx.stroke(tone, with: .color(active), style: StrokeStyle(lineWidth: 5, lineJoin: .round))
            if check.yours > 0.02 {
                ctx.stroke(
                    wavy(column.centerX + offset, from, to, amplitude: yoursAmplitude, seconds: seconds),
                    with: .color(micInk.opacity(check.yours)),
                    style: StrokeStyle(lineWidth: 3.5, lineJoin: .round, dash: gap < 0.5 ? [] : [25 - gap, gap])
                )
            }
        }
    }

    /// A string that is already in tune while it is not the selected one: thicker, with a check by its label.
    func drawDone(
        _ ctx: GraphicsContext, column: StringColumn, idle: Color, active: Color, ink: Color,
        alpha: Double, sway: CGFloat, aside: Bool
    ) {
        let width: CGFloat = aside ? 4 : 14
        let edge: CGFloat = aside ? 1 : 2
        for (from, to) in [(column.top, column.gapTop), (column.gapBottom, column.bottom)] {
            ctx.stroke(swaying(column.centerX, from, to, sway), with: .color(active.opacity(alpha)), lineWidth: width)
            for side in [-1.0, 1] {
                let x = column.centerX + side * (width + edge) / 2
                ctx.stroke(swaying(x, from, to, sway), with: .color(idle.opacity(alpha)), lineWidth: edge)
            }
        }
        drawCheckMark(ctx, at: CGPoint(x: column.centerX + 13, y: column.gapTop + 36), side: 12, color: ink, progress: 1)
    }

    func drawLabel(_ ctx: GraphicsContext, note: String, ordinal: String, centerX: CGFloat, y: CGFloat, color: Color) {
        let primary = ctx.resolve(Text(note).font(.system(size: 24, weight: .medium)).foregroundColor(color))
        let secondary = ctx.resolve(Text(ordinal).font(.system(size: 15)).foregroundColor(color))
        let bounds = CGSize(width: 200, height: 200)
        let primarySize = primary.measure(in: bounds)
        let secondarySize = secondary.measure(in: bounds)
        let grow = check.moment < 0 ? 0 : (MatchMoment.wordScale(ms: check.moment) - 0.55) / 0.45

        var scaled = ctx
        scaled.scale(by: 1 + 0.7 * grow, around: CGPoint(x: centerX, y: y))
        scaled.draw(primary, at: CGPoint(x: centerX, y: y), anchor: .top)

        let secondaryY = y + primarySize.height + 1.5 + 17 * grow
        ctx.draw(secondary, at: CGPoint(x: centerX, y: secondaryY), anchor: .top)
        if check.moment >= 0 {
            drawCheckMark(
                ctx, at: CGPoint(x: centerX + secondarySize.width / 2 + 5, y: secondaryY + 1), side: 18,
                color: color, progress: MatchMoment.check(ms: check.moment)
            )
        }
    }

    private func drawCheckMark(_ ctx: GraphicsContext, at: CGPoint, side: CGFloat, color: Color, progress: Double) {
        guard progress > 0 else { return }
        var path = Path()
        path.move(to: CGPoint(x: at.x, y: at.y + side * 0.55))
        path.addLine(to: CGPoint(x: at.x + side * 0.33, y: at.y + side * 0.85))
        path.addLine(to: CGPoint(x: at.x + side, y: at.y + side * 0.12))
        ctx.stroke(
            path.trimmedPath(from: 0, to: progress), with: .color(color),
            style: StrokeStyle(lineWidth: side * 0.2, lineCap: .round, lineJoin: .round)
        )
    }

    /// Compresses toward the column's edge, so every cent up to the limit still moves the line.
    private func drawnOffset(limit: CGFloat) -> CGFloat {
        let a = min(MicCheck.maxDrawnCents, abs(check.cents))
        return (check.cents < 0 ? -1 : 1) * limit * 2 * a / (a + MicCheck.maxDrawnCents)
    }

    private func wavy(_ x: CGFloat, _ from: CGFloat, _ to: CGFloat, amplitude: Double, seconds: Double) -> Path {
        string(from, to) { p in x + amplitude * sin(.pi * p) * sin(2 * .pi * (3 * p + 4 * seconds)) }
    }

    private func swaying(_ x: CGFloat, _ from: CGFloat, _ to: CGFloat, _ sway: CGFloat) -> Path {
        string(from, to) { p in x + sway * sin(.pi * p) }
    }

    private func string(_ from: CGFloat, _ to: CGFloat, x: (Double) -> CGFloat) -> Path {
        var path = Path()
        path.addLines((0 ... Self.segments).map { k in
            let p = Double(k) / Double(Self.segments)
            return CGPoint(x: x(p), y: from + (to - from) * p)
        })
        return path
    }

    /// One filled shape whose width follows the zip from the label to the string's far end.
    private func zipped(_ x: CGFloat, _ from: CGFloat, _ to: CGFloat, labelAtEnd: Bool, extra: CGFloat) -> Path {
        let swing = sway(distance: 0)
        func edge(_ k: Int, _ side: CGFloat) -> CGPoint {
            let p = Double(k) / Double(Self.segments)
            let half = (MatchMoment.width(ms: check.moment, y: labelAtEnd ? 1 - p : p) + extra) / 2
            return CGPoint(x: x + swing * sin(.pi * p) + side * half, y: from + (to - from) * p)
        }
        var path = Path()
        path.addLines((0 ... Self.segments).map { edge($0, -1) } + (0 ... Self.segments).reversed().map { edge($0, 1) })
        path.closeSubpath()
        return path
    }
}

/// Measured once per frame, so the string can stop where the words start.
struct MicWordsLayout {
    let bounds: CGRect
    /// One entry per line: a canvas always left-aligns the lines of a multi-line text.
    private let lines: [(text: GraphicsContext.ResolvedText, y: CGFloat)]
    private let fit: CGFloat
    /// With no string of their own the words cross the strings, so they get paper behind them.
    private let onPaper: Bool

    private static let gap: CGFloat = 4
    private static let margin: CGFloat = 6

    /// `bottom` is where the strip starts; long words shrink to stay above it.
    init(
        _ words: MicWords, scale: MicTextScale, ctx: GraphicsContext, size: CGSize, centerX: CGFloat,
        top: CGFloat, bottom: CGFloat, onPaper: Bool
    ) {
        self.onPaper = onPaper
        let (fontSize, weight): (CGFloat, Font.Weight) = switch words.size {
        case .soft: (28, .semibold)
        case .normal: (36, .bold)
        case .confirm: (56, .bold)
        }
        func resolve(_ text: String, _ size: CGFloat, _ weight: Font.Weight) -> GraphicsContext.ResolvedText {
            ctx.resolve(Text(text).font(.system(size: scale(size), weight: weight).leading(.tight)).foregroundColor(micInk))
        }
        let room = CGSize(width: 1000, height: 1000)
        var lines: [(text: GraphicsContext.ResolvedText, y: CGFloat)] = []
        var width: CGFloat = 0
        var height: CGFloat = 0
        func add(_ text: GraphicsContext.ResolvedText, lineHeight: CGFloat) {
            let measured = text.measure(in: room)
            lines.append((text, height))
            width = max(width, measured.width)
            height += measured.height * lineHeight
        }
        for line in words.main.split(separator: "\n") {
            add(resolve(String(line), fontSize, weight), lineHeight: 0.92)
        }
        if !words.sub.isEmpty {
            height += Self.gap
            for line in words.sub.split(separator: "\n") { add(resolve(String(line), 19, .regular), lineHeight: 1) }
        }
        self.lines = lines
        fit = max(0.3, min(1, (size.width - 2 * Self.margin) / width, (bottom - top - Self.margin) / height))
        let half = width * fit / 2
        let x = min(max(centerX, Self.margin + half), size.width - Self.margin - half)
        bounds = CGRect(x: x - half, y: top, width: width * fit, height: height * fit)
    }

    func draw(_ ctx: GraphicsContext, moment: Double) {
        var ctx = ctx
        if moment >= 0 {
            ctx.opacity = MatchMoment.wordAlpha(ms: moment)
            ctx.scale(by: MatchMoment.wordScale(ms: moment), around: CGPoint(x: bounds.midX, y: bounds.midY))
        }
        if onPaper {
            ctx.fill(
                Path(roundedRect: bounds.insetBy(dx: -6, dy: -6), cornerRadius: 12),
                with: .color(AppColors.settingsBackground.opacity(0.85))
            )
        }
        ctx.scale(by: fit, around: CGPoint(x: bounds.midX, y: bounds.minY))
        for line in lines {
            ctx.draw(line.text, at: CGPoint(x: bounds.midX, y: bounds.minY + line.y), anchor: .top)
        }
    }
}

private extension GraphicsContext {
    mutating func scale(by factor: Double, around point: CGPoint) {
        translateBy(x: point.x, y: point.y)
        scaleBy(x: factor, y: factor)
        translateBy(x: -point.x, y: -point.y)
    }
}
