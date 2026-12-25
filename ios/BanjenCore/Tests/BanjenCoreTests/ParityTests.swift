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
        let eveningMs: Int
        let evenings: [[Change]]
    }

    /// A moment when the check began to say something else, and everything it said then.
    private struct Change: Decodable {
        let now: Int
        let tick: Tick

        init(from decoder: any Decoder) throws {
            var list = try decoder.unkeyedContainer()
            now = try list.decode(Int.self)
            tick = try list.decode(Tick.self)
        }

        init(now: Int, tick: Tick) {
            self.now = now
            self.tick = tick
        }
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

            /// The bars move with every reading; whether anything else is new.
            func saysTheSame(as other: State) -> Bool {
                phase == other.phase && hint == other.hint && paused == other.paused && sure == other.sure
                    && active == other.active && done == other.done && confirmed == other.confirmed
                    && wantsTone == other.wantsTone
            }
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

    /// One string that rings: every reading finds it `fade` times as loud and `turn` times as high.
    private struct Ringing {
        var hz = 0.0
        var level = 0.0
        var fade = 0.0
        var turn = 1.0
    }

    /// The evening that ParityFixtureTest.kt draws from the same seed, draw for draw.
    private static func evening(seed: Int, _ fixture: Fixture) -> [Change] {
        let banjo = [146.83, 196.0, 246.94, 293.66]
        var random = SeededRandom(seed: seed)
        var check = MicCheck()
        var string = random.nextInt(banjo.count + 1) - 1
        var headphones = random.nextInt(4) != 0
        check.retarget(targets: banjo, selected: string, now: 0)
        check.setHeadphones(headphones, now: 0)
        check.turnOn(now: 0)

        var now = 0
        var at = 0.0
        // What was plucked last, and what may still ring from before.
        var ringing = [Ringing(), Ringing()]
        var changes: [Change] = []
        var said: Tick.State?
        while now < fixture.eveningMs {
            let until = now + random.nextInt(100, 1800)
            var lost = false
            switch random.nextInt(12) {
            case 0: ringing[0].level = 0
            case 1:
                let hz = random.between(90, 700)
                ringing[0] = Ringing(hz: hz, level: random.between(0.001, 0.05), fade: 1)
            case 2: lost = true
            case 3:
                string = random.nextInt(banjo.count + 1) - 1
                check.select(string, targetHz: string < 0 ? 0 : banjo[string], now: Double(now))
            case 4:
                headphones.toggle()
                check.setHeadphones(headphones, now: Double(now))
            default:
                if random.nextBool() { ringing[1] = ringing[0] }
                let plucked = string < 0 || random.nextInt(4) == 0 ? random.nextInt(banjo.count) : string
                let off = random.nextBool() ? 0.004 : 0.04
                let hz = banjo[plucked] * (1 + random.between(-off, off))
                let level = random.between(0, 0.5) * random.between(0, 0.5)
                let fade = random.between(0.9, 0.99)
                let turn = random.nextInt(4) == 0 ? 1 + random.between(-0.001, 0.001) : 1
                ringing[0] = Ringing(hz: hz, level: level, fade: fade, turn: turn)
            }
            while now < until {
                now += fixture.tickMs
                while at + 23 <= Double(now) {
                    at += 23
                    let sound = reading(&random, &ringing)
                    if !lost { check.hear(sound, at: at, now: Double(now)) }
                }
                check.tick(now: Double(now))
                let tick = Tick(check)
                if said.map({ !$0.saysTheSame(as: tick.state) }) ?? true { changes.append(Change(now: now, tick: tick)) }
                said = tick.state
            }
        }
        return changes
    }

    private static func reading(_ random: inout SeededRandom, _ strings: inout [Ringing]) -> Sound {
        let room = random.between(0, 0.0006)
        let energy = strings.reduce(room * room) { $0 + $1.level * $1.level }
        var pitches: [Pitch] = []
        for index in strings.indices {
            let string = strings[index]
            let share = string.level * string.level / energy
            let wild = random.nextInt(50) == 0 ? 2.0 : 1
            let depth = random.between(0, 0.05) + 0.1 * (1 - share)
            let sharpness = random.between(2, 8)
            let pitch = Pitch(
                hz: string.hz * wild, depth: depth, own: 0.6 * share, sharpness: sharpness, soft: random.between(0, 0.03)
            )
            if share > 0.02 { pitches.append(pitch) }
            strings[index].level *= string.fade
            strings[index].hz *= string.turn
        }
        let clearest = pitches.min { $0.depth < $1.depth }
        let hz = clearest.map { $0.depth < 0.1 ? $0.hz : 0 } ?? 0
        return Sound(hz: hz, level: energy.squareRoot(), pitches: pitches.sorted { $0.hz > $1.hz })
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

    @Test func theCheckSaysTheSameOnManyMadeUpEvenings() throws {
        let fixture = try Self.fixture.get()
        #expect(fixture.evenings.count >= 60)
        for (index, kotlin) in fixture.evenings.enumerated() {
            let swift = Self.evening(seed: index + 1, fixture)
            let first = zip(swift, kotlin).first { a, b in
                a.now != b.now || a.tick.state != b.tick.state || !Self.alike(a.tick.cents, b.tick.cents)
                    || !Self.alike(a.tick.hz, b.tick.hz)
            }
            if let (a, b) = first { Issue.record("evening \(index + 1): Swift says \(a), Kotlin \(b)") }
            #expect(swift.count == kotlin.count, "evening \(index + 1)")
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
