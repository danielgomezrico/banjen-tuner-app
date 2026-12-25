import Foundation
import Testing
@testable import BanjenCore

/// The files next to this package, where the whole checkout is there.
private enum Checkout {
    static let root = (0 ..< 5).reduce(URL(fileURLWithPath: #filePath)) { url, _ in url.deletingLastPathComponent() }
    static let app = root.appendingPathComponent("ios/Banjen")
    static let android = root.appendingPathComponent("android/app/src/main")
    static let micMessageKt = android.appendingPathComponent("java/com/makingiants/android/banjotuner/MicMessage.kt")

    static var hasApp: Bool { exists(app.appendingPathComponent("Localizable.xcstrings")) }
    static var hasAndroid: Bool { exists(android.appendingPathComponent("res/values/strings.xml")) }
    static var hasMicMessage: Bool { exists(micMessageKt) }

    private static func exists(_ url: URL) -> Bool { FileManager.default.fileExists(atPath: url.path) }
}

/// The texts of the app, read from the checkout: a missing one would show its key, or English in the middle of a
/// sentence. Skipped where only this package is there.
@Suite("Texts", .enabled(if: Checkout.hasApp))
struct MicTextsTests {
    private static let languages = ["en", "es", "it", "pt"]

    /// Texts that say where a switch is, which differs between the two phones.
    private static let onlyHere = ["mic_help_body", "mic_open_settings"]

    private struct Catalogue: Decodable {
        struct Entry: Decodable {
            struct Localization: Decodable {
                struct Unit: Decodable { let state: String, value: String }
                let stringUnit: Unit
            }
            let extractionState: String?
            let localizations: [String: Localization]?
        }
        let sourceLanguage: String
        let strings: [String: Entry]

        init(_ name: String) throws {
            let data = try Data(contentsOf: Checkout.app.appendingPathComponent(name))
            self = try JSONDecoder().decode(Self.self, from: data)
        }

        /// What Xcode found by itself in the code, like "A=%lld", has no texts and needs none.
        var texts: [String: [String: String]] {
            strings.compactMapValues { $0.localizations?.mapValues(\.stringUnit.value) }
        }
    }

    private static func matches(_ pattern: String, in text: String) throws -> [[String]] {
        let expression = try NSRegularExpression(pattern: pattern, options: [.dotMatchesLineSeparators, .anchorsMatchLines])
        return expression.matches(in: text, range: NSRange(text.startIndex..., in: text)).map { match in
            (0 ..< match.numberOfRanges).map { Range(match.range(at: $0), in: text).map { String(text[$0]) } ?? "" }
        }
    }

    private static func arguments(_ text: String) throws -> [String] {
        try matches("%([0-9]+\\$)?(lld|[a-zA-Z@])", in: text).map { $0[0] }.sorted()
    }

    /// Android's texts with the arguments written as iOS writes them.
    private static func androidTexts(_ language: String) throws -> [String: String] {
        let folder = language == "en" ? "values" : "values-\(language)"
        let xml = try String(contentsOf: Checkout.android.appendingPathComponent("res/\(folder)/strings.xml"), encoding: .utf8)
        let texts = try matches("<string name=\"([a-z0-9_]+)\"[^>]*>(.*?)</string>", in: xml).map { match in
            var text = match[2]
            for (from, to) in [("\\n", "\n"), ("\\'", "'"), ("&amp;", "&"), ("$s", "$@"), ("$d", "$lld")] {
                text = text.replacingOccurrences(of: from, with: to)
            }
            return (match[1], text)
        }
        return Dictionary(uniqueKeysWithValues: texts)
    }

    @Test(arguments: ["Localizable.xcstrings", "InfoPlist.xcstrings"])
    func everyLanguageHasEveryTextWithTheSameArguments(file: String) throws {
        let catalogue = try Catalogue(file)
        #expect(catalogue.sourceLanguage == "en")
        #expect(!catalogue.texts.isEmpty)
        for (key, texts) in catalogue.texts {
            #expect(texts.keys.sorted() == Self.languages, "\(key)")
            #expect(catalogue.strings[key]?.extractionState == "manual", "\(key)")
            #expect(catalogue.strings[key]?.localizations?.values.allSatisfy { $0.stringUnit.state == "translated" } == true)
            for (language, text) in texts {
                #expect(!text.isEmpty, "\(key) \(language)")
                #expect(try Self.arguments(text) == Self.arguments(texts["en"] ?? ""), "\(key) \(language)")
            }
        }
    }

    @Test func theReasonForTheMicrophoneIsTheSameEverywhere() throws {
        let reason = try #require(try Catalogue("InfoPlist.xcstrings").texts["NSMicrophoneUsageDescription"]?["en"])
        let plist = try String(contentsOf: Checkout.app.appendingPathComponent("Info.plist"), encoding: .utf8)
        #expect(plist.contains("<string>\(reason)</string>"))
    }

    @Test func everyWordOfTheCheckHasAText() throws {
        let texts = try Catalogue("Localizable.xcstrings").texts
        let words = MicMessage.allCases.flatMap { [$0.main, $0.sub] }.compactMap { $0 } + MicStripStatus.allCases.map(\.text)
        for key in words { #expect(texts[key] != nil, "\(key)") }
    }

    @Test func theCodeOnlyAsksForTextsThatAreThereAndNoneIsLeftOver() throws {
        let files = try #require(FileManager.default.enumerator(at: Checkout.app, includingPropertiesForKeys: nil))
        var code = ""
        for case let file as URL in files where file.pathExtension == "swift" { code += try String(contentsOf: file, encoding: .utf8) }
        let used = try Self.matches("(?:localized: |micText\\()\"([a-z_]+)\"", in: code).map { $0[1] }
        #expect(used.count > 20)
        let texts = try Catalogue("Localizable.xcstrings").texts
        for key in used { #expect(texts[key] != nil, "\(key)") }

        var words = Set(MicMessage.allCases.flatMap { [$0.main, $0.sub] }.compactMap { $0 } + MicStripStatus.allCases.map(\.text))
        words.formUnion(["mic_note_tones_work", "mic_tip_headphones"])
        for key in texts.keys where key.hasPrefix("mic_") {
            #expect(words.contains(key) || code.contains("\"\(key)\""), "\(key) is never shown")
        }
    }

    @Test(.enabled(if: Checkout.hasAndroid))
    func theMicrophoneSpeaksTheSameWordsOnBothPhones() throws {
        func isShared(_ key: String) -> Bool { key.hasPrefix("mic_") || key.hasPrefix("string_") }
        let here = try Catalogue("Localizable.xcstrings").texts
        for language in Self.languages {
            let there = try Self.androidTexts(language)
            #expect(here.keys.filter(isShared).sorted() == there.keys.filter(isShared).sorted(), "\(language)")
            for (key, text) in there where isShared(key) && !Self.onlyHere.contains(key) {
                #expect(here[key]?[language] == text, "\(key) \(language)")
            }
        }
    }

    /// The tables of MicMessage.kt, row by row: the messages, and then the strip's own words.
    @Test(.enabled(if: Checkout.hasMicMessage))
    func everyMessageHasTheSameWordsOnBothPhones() throws {
        let code = try String(contentsOf: Checkout.micMessageKt, encoding: .utf8)
        let rows = try Self.matches("^    ([A-Z_]+)\\(((?:R\\.string|aloud)[^\\n]*)\\),$", in: code)
        #expect(rows.count == MicMessage.allCases.count + MicStripStatus.allCases.count)
        #expect(rows.suffix(3).map { $0[2] } == MicStripStatus.allCases.map { "R.string." + $0.text })
        for (row, message) in zip(rows, MicMessage.allCases) {
            #expect(row[1].replacingOccurrences(of: "_", with: "").lowercased() == "\(message)".lowercased())
            #expect(try Self.matches("R\\.string\\.(\\w+)", in: row[2]).map { $0[1] } == [message.main, message.sub].compactMap { $0 }, "\(message)")
            let aloud = try Self.matches("Aloud\\.([A-Z_]+)", in: row[2]).first?[1] ?? "PROBLEM"
            #expect(aloud.replacingOccurrences(of: "_", with: "").lowercased() == "\(message.aloud)".lowercased(), "\(message)")
            let size = try Self.matches("Size\\.([A-Z]+)", in: row[2]).first?[1] ?? "SOFT"
            #expect(size.lowercased() == "\(message.size)", "\(message)")
        }
    }

    @Test func theBigWordsStayShortEnoughToStandBesideAString() throws {
        for (key, texts) in try Catalogue("Localizable.xcstrings").texts where key.hasPrefix("mic_word_") {
            for (language, text) in texts {
                let lines = text.split(separator: "\n")
                #expect(lines.count <= 3 && lines.allSatisfy { $0.count <= 20 }, "\(key) \(language): \(text)")
            }
        }
    }

    @Test func noJargonNoBlameAndNoPromise() throws {
        let words = "\\b(hz|hertz|cents?|error|denied|blocked|bloquead[oa]|bloccato|100)\\b"
        let texts = try Catalogue("Localizable.xcstrings").texts.merging(Catalogue("InfoPlist.xcstrings").texts) { $1 }
        for (key, texts) in texts where key.hasPrefix("mic_") || key.hasPrefix("NS") {
            for (language, text) in texts { #expect(try Self.matches(words, in: text.lowercased()).isEmpty, "\(key) \(language): \(text)") }
        }
    }
}
