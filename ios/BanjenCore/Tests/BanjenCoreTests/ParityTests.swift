import Foundation
import Testing
@testable import BanjenCore

/// Holds the microphone check to what the Android app does. ParityFixtureTest.kt plays short scenes to the
/// Kotlin core and writes down everything it says; here the Swift core hears the same scenes. The file is
/// only ever written by the Kotlin side, whose test says how.
@Suite("Parity with Android")
struct ParityTests {
    /// The furthest two platforms may differ, relative to the number itself or to 1: the file has nine digits.
    private static let tolerance = 1e-7

    private static let repository = URL(fileURLWithPath: #filePath)
        .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
        .deletingLastPathComponent().deletingLastPathComponent()
    private static let fixture = Result {
        let file = repository.appendingPathComponent("android/app/src/test/resources/parity/mic-check.json")
        return try JSONDecoder().decode(Fixture.self, from: Data(contentsOf: file))
    }

    /// What the Swift detector hears in every scene; it takes a while, and two tests need it.
    private static let heard = fixture.map { fixture in fixture.scenes.map { listen(to: $0, fixture) } }

    private struct Fixture: Decodable {
        let sampleRate: Int
        let hop: Int
        let tickMs: Int
        let partials: Int
        let phases: [String]
        let hints: [String]
        let scenes: [Scene]
    }

    private struct Scene: Decodable {
        let name: String
        let ms: Int
        let noise: Double
        let headphones: Bool
        let targets: [Double]
        let selected: Int
        let lost: [[Double]]
        let notes: [[Double]]
        let sounds: [Heard]
        let ticks: [Tick]
    }

    private struct Heard: Decodable {
        let sound: Sound

        init(from decoder: any Decoder) throws {
            var list = try decoder.unkeyedContainer()
            let hz = try list.decode(Double.self)
            let level = try list.decode(Double.self)
            let pitches = try list.decode([[Double]].self).map {
                Pitch(hz: $0[0], depth: $0[1], own: $0[2], sharpness: $0[3], soft: $0[4])
            }
            sound = Sound(hz: hz, level: level, pitches: pitches)
        }
    }

    /// Everything the check says at one moment; phase and hint by their names without case and underscores.
    private struct Tick: Decodable, Equatable {
        /// What must be the same exactly.
        struct State: Equatable {
            let phase: String
            let hint: String
            let bars: Int
            let paused: Bool
            let sure: Bool
            let active: Int
            let done: [Int]
            let confirmed: Bool
            let wantsTone: Bool
        }

        let state: State
        let cents: Double
        let hz: Double

        init(from decoder: any Decoder) throws {
            var list = try decoder.unkeyedContainer()
            let phase = plain(try list.decode(String.self))
            let hint = plain(try list.decode(String.self))
            let bars = try list.decode(Int.self)
            let paused = try list.decode(Bool.self)
            let sure = try list.decode(Bool.self)
            let active = try list.decode(Int.self)
            let done = try list.decode([Int].self)
            let confirmed = try list.decode(Bool.self)
            cents = try list.decode(Double.self)
            hz = try list.decode(Double.self)
            state = State(
                phase: phase, hint: hint, bars: bars, paused: paused, sure: sure, active: active, done: done,
                confirmed: confirmed, wantsTone: try list.decode(Bool.self)
            )
        }

        init(_ check: MicCheck) {
            state = State(
                phase: plain("\(check.phase)"), hint: plain("\(check.hint)"), bars: check.bars, paused: check.paused,
                sure: check.sure, active: check.active, done: check.done.sorted(), confirmed: check.confirmed,
                wantsTone: check.wantsTone
            )
            cents = check.cents
            hz = check.hz
        }
    }

    private static func alike(_ a: Double, _ b: Double) -> Bool { abs(a - b) <= tolerance * max(1, abs(a)) }

    /// The same sine waves and the same random numbers as ParityFixtureTest.kt makes.
    private static func samples(_ scene: Scene, _ fixture: Fixture) -> [Float] {
        var random: UInt32 = 1
        let rate = Double(fixture.sampleRate)
        return (0 ..< scene.ms * fixture.sampleRate / 1000).map { i in
            random = random &* 1664525 &+ 1013904223
            var sample = scene.noise * (Double(random >> 16) / 32768 - 1)
            let now = Double(i) / rate
            for note in scene.notes {
                let t = now - note[0] / 1000
                if t < 0 || now >= note[4] / 1000 { continue }
                for k in 1 ... fixture.partials {
                    let times = Double(k)
                    sample += note[2] / times * sin(2 * Double.pi * note[1] * times * t + times)
                        * exp(-t * note[3] * (1 + 0.3 * (times - 1)))
                }
            }
            return Float(sample)
        }
    }

    /// Gives the check one reading for every hop, as the app does, and returns what it said at every tick.
    private static func play(_ scene: Scene, _ fixture: Fixture, sounds: [Sound]) -> [Tick] {
        var check = MicCheck()
        check.retarget(targets: scene.targets, selected: scene.selected, now: 0)
        check.setHeadphones(scene.headphones, now: 0)
        check.turnOn(now: 0)
        let frameSize = PitchDetector(sampleRate: fixture.sampleRate).frameSize
        var next = 0
        return stride(from: fixture.tickMs, through: scene.ms, by: fixture.tickMs).map { now in
            let now = Double(now)
            check.setToneSounding(check.wantsTone, now: now)
            while next < sounds.count {
                let at = Double(frameSize + next * fixture.hop) * 1000 / Double(fixture.sampleRate)
                if at > now { break }
                if !scene.lost.contains(where: { at >= $0[0] && at < $0[1] }) { check.hear(sounds[next], at: at, now: now) }
                next += 1
            }
            check.tick(now: now)
            return Tick(check)
        }
    }

    private static func listen(to scene: Scene, _ fixture: Fixture) -> [Sound] {
        let detector = PitchDetector(sampleRate: fixture.sampleRate)
        var check = MicCheck()
        check.retarget(targets: scene.targets, selected: scene.selected, now: 0)
        detector.highestHz = check.highestHz
        let samples = samples(scene, fixture)
        return scene.sounds.indices.map { reading in
            let start = reading * fixture.hop
            return detector.listen(Array(samples[start ..< start + detector.frameSize]))
        }
    }

    private static func compare(_ now: [Tick], _ scene: Scene, exactly: Bool) {
        #expect(now.count == scene.ticks.count, "\(scene.name)")
        for (index, (swift, kotlin)) in zip(now, scene.ticks).enumerated() {
            let same = swift.state == kotlin.state
                && (!exactly || alike(swift.cents, kotlin.cents) && alike(swift.hz, kotlin.hz))
            // The first difference says it all; the ones after it only follow.
            if !same {
                Issue.record("\(scene.name), tick \(index + 1): Swift says \(swift), Kotlin \(kotlin)")
                return
            }
        }
    }

    @Test func theDetectorHearsTheSame() throws {
        let fixture = try Self.fixture.get()
        #expect(!fixture.scenes.isEmpty)
        for (scene, sounds) in zip(fixture.scenes, try Self.heard.get()) {
            for (index, (swift, kotlin)) in zip(sounds, scene.sounds.map(\.sound)).enumerated() {
                let same = Self.alike(swift.hz, kotlin.hz) && Self.alike(swift.level, kotlin.level)
                    && swift.pitches.count == kotlin.pitches.count
                    && zip(swift.pitches, kotlin.pitches).allSatisfy { a, b in
                        Self.alike(a.hz, b.hz) && Self.alike(a.depth, b.depth) && Self.alike(a.own, b.own)
                            && Self.alike(a.sharpness, b.sharpness) && Self.alike(a.soft, b.soft)
                    }
                if !same {
                    Issue.record("\(scene.name), reading \(index + 1): Swift hears \(swift), Kotlin \(kotlin)")
                    break
                }
            }
        }
    }

    @Test func theCheckSaysTheSameAboutTheSameReadings() throws {
        let fixture = try Self.fixture.get()
        #expect(!fixture.scenes.isEmpty)
        for scene in fixture.scenes {
            Self.compare(Self.play(scene, fixture, sounds: scene.sounds.map(\.sound)), scene, exactly: true)
        }
    }

    @Test func theCheckSaysTheSameAboutTheSameSound() throws {
        let fixture = try Self.fixture.get()
        for (scene, sounds) in zip(fixture.scenes, try Self.heard.get()) {
            Self.compare(Self.play(scene, fixture, sounds: sounds), scene, exactly: false)
        }
    }

    @Test func phasesAndHintsHaveTheSameNamesInTheSameOrder() throws {
        let fixture = try Self.fixture.get()
        #expect(MicCheckPhase.allCases.map { plain("\($0)") } == fixture.phases.map(plain))
        #expect(MicHint.allCases.map { plain("\($0)") } == fixture.hints.map(plain))
    }

    /// The scenes do not come near every limit, so the numbers themselves are compared as they stand in the code.
    @Test(arguments: ["PitchDetector", "MicCheck"])
    func theConstantsAreTheSame(file: String) throws {
        let kotlin = try Self.constants(
            in: "android/app/src/main/java/com/makingiants/android/banjotuner/\(file).kt",
            declaredBy: #"^ +(?:private )?(?:const )?val ([A-Z][A-Z0-9_]*) = (.+)$"#
        )
        let swift = try Self.constants(
            in: "ios/BanjenCore/Sources/BanjenCore/\(file).swift", declaredBy: #"static let (\w+) = (.+)$"#
        )
        #expect(kotlin.count > 15)
        for name in Set(kotlin.keys).union(swift.keys).sorted() {
            #expect(kotlin[name] == swift[name], "\(name): \(kotlin[name] ?? "none") in Kotlin, \(swift[name] ?? "none") in Swift")
        }
    }

    private static func constants(in path: String, declaredBy pattern: String) throws -> [String: String] {
        let text = try String(contentsOf: repository.appendingPathComponent(path), encoding: .utf8)
        let declaration = try NSRegularExpression(pattern: pattern, options: .anchorsMatchLines)
        let found = declaration.matches(in: text, range: NSRange(text.startIndex..., in: text)).map { match in
            (1 ... 2).map { String(text[Range(match.range(at: $0), in: text)!]) }
        }
        return Dictionary(uniqueKeysWithValues: found.map { declaration in
            let list = declaration[1].replacingOccurrences(of: "intArrayOf(", with: "[").replacingOccurrences(of: ")", with: "]")
            return (plain(declaration[0]), declaration[1].hasPrefix("intArrayOf") ? list : declaration[1])
        })
    }
}

/// CLOSE_FLAT and closeFlat are the same name.
private func plain(_ name: String) -> String { name.replacingOccurrences(of: "_", with: "").lowercased() }
