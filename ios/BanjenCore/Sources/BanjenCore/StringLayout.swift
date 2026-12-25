/// Where the strings and their labels sit, in points. Mirrors StringLayout.kt.
public struct StringLayout: Equatable, Sendable {
    public let stringTop: Double
    public let labelY: Double
    /// Where the strings go on under the labels.
    public let gapBottom: Double
    /// The words of the check go next to the string instead of under its label.
    public let wordsBeside: Bool

    public var gapTop: Double { labelY - Self.labelGap }

    private static let shortScreen = 480.0
    private static let labelRoom = 65.0
    private static let labelGap = 8.0
    /// The end of the row with the play button, the name and the gear, below the status bar.
    private static let topRow = 60.0

    /// A phone on its side, or a small window.
    public static func isShort(height: Double) -> Bool { height < shortScreen }

    /// A short screen has the labels right under the top row, and all that is left goes to the strings and the words.
    /// The labels of this app do not grow with the phone's text size, so they need no more room than usual.
    public init(width: Double, height: Double, statusBar: Double) {
        let isShort = Self.isShort(height: height)
        labelY = isShort ? statusBar + Self.topRow : height * 0.55
        stringTop = isShort ? labelY - Self.labelGap : 170
        gapBottom = labelY + Self.labelRoom
        wordsBeside = isShort && width > height
    }
}
