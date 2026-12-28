import XCTest
@testable import BanjenCore

final class MicCheckTests: XCTestCase {
    private let target = 196.0
    private let targets = [146.83, 196.0, 246.94, 293.66]
    private var check = MicCheck()
    private var now = 0.0

    override func setUp() {
        check = MicCheck()
        now = 0
        check.retarget(targets: targets, selected: -1, now: now)
    }

    private func hz(_ cents: Double) -> Double { target * pow(2, cents / 1200) }

    /// Runs at 60 fps with a reading every 32 ms, fading as a string does. `cents` nil = silence. Returns the confirmations seen.
    @discardableResult
    private func run(_ ms: Double, cents: Double? = nil, level: Double? = nil, fadeOut: Bool = false) -> Int {
        let level = level ?? (cents == nil ? 0 : 0.1)
        var confirmations = 0
        for step in 1 ... Int(ms / 16) {
            now += 16
            check.setToneSounding(check.wantsTone || fadeOut, now: now)
            let faded = level * exp(-Double(step) * 16 / 2000)
            if step % 2 == 0 { check.hear(Sound(hz: cents.map(hz) ?? 0, level: faded), at: now, now: now) }
            if check.tick(now: now) { confirmations += 1 }
        }
        return confirmations
    }

    private func start(headphones: Bool = true, string: Int = 1) {
        check.turnOn(now: now)
        check.setHeadphones(headphones, now: now)
        check.select(string, targetHz: target, now: now)
    }

    private func listenToAll(headphones: Bool = true) {
        check.turnOn(now: now)
        check.setHeadphones(headphones, now: now)
        check.select(-1, targetHz: 0, now: now)
        run(400)
    }

    func testWithNoStringSelectedThePluckedOneGetsAdviceAndNoTone() {
        for headphones in [true, false] {
            listenToAll(headphones: headphones)
            XCTAssertEqual(check.phase, .idle)
            for (cents, phase) in [(-40.0, MicCheckPhase.flat), (40, .sharp), (0, .hold)] {
                run(300, cents: cents)
                XCTAssertEqual(check.phase, phase, "\(cents) cents")
                XCTAssertEqual(check.active, 1)
                XCTAssertEqual(check.selected, -1)
                XCTAssertFalse(check.wantsTone)
            }
        }
    }

    func testWithNoStringSelectedEveryStringCanBeTunedInTurn() {
        listenToAll()
        for (index, target) in targets.enumerated() {
            XCTAssertEqual(run(1200, cents: 1200 * log2(target / self.target)), 1)
            XCTAssertEqual(check.active, index)
        }
        XCTAssertTrue(check.allDone)
    }

    func testTurningThePegPastTheMiddleKeepsTheString() {
        listenToAll()
        run(300, cents: 0)
        for cents in stride(from: 0.0, through: 260, by: 10) { run(32, cents: cents) }
        XCTAssertEqual(check.active, 1)
        XCTAssertEqual(check.phase, .sharp)
        XCTAssertFalse(check.sure)
    }

    func testAHeardStringLeavesTheScreenAfterAWhileButStaysDone() {
        listenToAll()
        run(1200, cents: 0)
        XCTAssertEqual(check.phase, .inTune)
        run(MicCheck.followMs + 100)
        XCTAssertEqual(check.phase, .idle)
        XCTAssertEqual(check.active, -1)
        XCTAssertEqual(check.done, [1])
    }

    func testSlidingSoundsLikeSpeechPickNoString() {
        listenToAll()
        for step in 0 ..< 60 {
            now += 32
            check.hear(Sound(hz: hz(step % 2 == 0 ? -60 : 60), level: 0.1), at: now, now: now)
            check.tick(now: now)
            XCTAssertEqual(check.phase, .idle)
        }
    }

    func testTheFadingToneOfAStringJustStoppedIsNotAString() {
        start(headphones: false)
        run(500, cents: 0)
        check.select(-1, targetHz: 0, now: now)
        run(800, cents: 0, fadeOut: true)
        run(MicCheck.echoMs - 16, cents: 0)
        XCTAssertEqual(check.phase, .idle)
        run(300, cents: 0)
        XCTAssertEqual(check.phase, .hold)
    }

    func testOnSpeakerNothingIsHeardUntilTheToneHasReallyEnded() {
        start(headphones: false)
        run(MicCheck.toneMs + 100)
        XCTAssertFalse(check.wantsTone)
        XCTAssertEqual(run(1500, cents: 0, fadeOut: true), 0)
        XCTAssertEqual(check.phase, .tone)
        XCTAssertEqual(check.hz, 0)
        XCTAssertEqual(run(1000, cents: 0), 1)
    }

    func testUnpluggingHeadphonesStopsListeningWhileTheToneSounds() {
        start()
        run(300, cents: -40)
        XCTAssertEqual(check.phase, .flat)
        check.setHeadphones(false, now: now)
        run(1000, cents: -40)
        XCTAssertEqual(check.phase, .tone)
    }

    func testOffIgnoresTheMicrophone() {
        run(1000, cents: 0)
        XCTAssertEqual(check.phase, .off)
        XCTAssertEqual(check.hz, 0)
    }

    func testPhasesFollowThePitch() {
        for (cents, phase) in [(-40.0, MicCheckPhase.flat), (-18, .closeFlat), (18, .closeSharp), (40, .sharp)] {
            start()
            run(400, cents: cents)
            XCTAssertEqual(check.phase, phase, "\(cents) cents")
        }
    }

    func testConfirmsOnceAfterHalfASecond() {
        start()
        XCTAssertEqual(run(480, cents: 3), 0)
        XCTAssertEqual(check.phase, .hold)
        XCTAssertEqual(run(1000, cents: 3), 1)
        XCTAssertEqual(check.phase, .inTune)
        XCTAssertEqual(check.done, [1])
    }

    func testPassingThroughPitchDoesNotConfirm() {
        start()
        run(400, cents: -40)
        XCTAssertEqual(run(300, cents: 0), 0)
        XCTAssertEqual(run(1000, cents: 40), 0)
        XCTAssertEqual(check.phase, .sharp)
    }

    func testConfirmationSurvivesSilenceSmallDriftAndAnotherString() {
        start()
        run(1200, cents: 0)
        run(3000)
        XCTAssertEqual(check.phase, .inTune)
        run(1000, cents: 12)
        XCTAssertEqual(check.phase, .inTune)
        run(1000, cents: 400)
        XCTAssertEqual(check.phase, .inTune)
        XCTAssertEqual(check.done, [1])
    }

    func testDriftingOffPitchTakesTheConfirmationBack() {
        start()
        run(1200, cents: 0)
        run(1500, cents: -30)
        XCTAssertEqual(check.phase, .flat)
        XCTAssertTrue(check.done.isEmpty)
        XCTAssertEqual(check.moment, -1)
    }

    func testSpeakerToneNeverReachesTheResult() {
        start(headphones: false)
        XCTAssertEqual(run(MicCheck.toneMs - 16, cents: 0), 0)
        XCTAssertEqual(check.phase, .tone)
        XCTAssertTrue(check.wantsTone)
        run(400)
        XCTAssertFalse(check.wantsTone)
        XCTAssertEqual(check.phase, .waiting)
        XCTAssertEqual(run(1000, cents: 0), 1)
    }

    func testSpeakerToneNeverStartsWhileAStringSounds() {
        start(headphones: false)
        run(MicCheck.toneMs + 400)
        for cents in [20.0, -80, 90] {
            for _ in 0 ..< 4 {
                run(2000, cents: cents)
                XCTAssertFalse(check.wantsTone, "\(cents) cents")
            }
        }
        run(MicCheck.listenMs + 700)
        XCTAssertTrue(check.wantsTone)
    }

    func testSpeakerNewStringStartsWithItsTone() {
        start(headphones: false)
        run(MicCheck.toneMs + 400)
        run(1200, cents: 0)
        check.select(2, targetHz: 246.94, now: now)
        run(100)
        XCTAssertTrue(check.wantsTone)
        XCTAssertEqual(check.phase, .tone)
    }

    func testHeadphonesKeepTheToneOn() {
        start()
        run(9000)
        XCTAssertTrue(check.wantsTone)
        XCTAssertEqual(check.phase, .waiting)
    }

    func testLoudWithoutANoteIsNoisy() {
        start()
        run(1000, level: 0.2)
        XCTAssertEqual(check.phase, .waiting)
        run(1000, level: 0.2)
        XCTAssertEqual(check.phase, .noisy)
        run(400, cents: -40)
        XCTAssertEqual(check.phase, .flat)
    }

    func testOneWildReadingIsIgnored() {
        start()
        run(400, cents: 0)
        check.hear(Sound(hz: target * 2, level: 0.1), at: now, now: now)
        run(48)
        XCTAssertEqual(check.phase, .hold)
    }

    func testHumInASilentRoomIsNotAString() {
        start()
        XCTAssertEqual(run(2000, cents: 0, level: 0.0005), 0)
        XCTAssertEqual(check.phase, .waiting)
    }

    func testAnOvertoneOrAFarSoundIsNotTheString() {
        start()
        run(1000, cents: 1200)
        XCTAssertEqual(check.phase, .waiting)
        run(1000, cents: -900)
        XCTAssertEqual(check.phase, .noisy)
    }

    func testRetargetClearsResults() {
        start()
        run(1200, cents: 0)
        check.retarget(targets: targets + [392], selected: 1, now: now)
        run(100)
        XCTAssertTrue(check.done.isEmpty)
        XCTAssertEqual(check.phase, .waiting)
    }

    func testAllDoneNeedsEveryString() {
        for string in 0 ..< 4 {
            XCTAssertFalse(check.allDone)
            start(string: string)
            run(1200, cents: 0)
        }
        XCTAssertTrue(check.allDone)
    }

    func testDeniedKeepsTheTone() {
        start(headphones: false)
        check.deny()
        run(5000, cents: 0)
        XCTAssertEqual(check.phase, .denied)
        XCTAssertTrue(check.wantsTone)
    }

    func testReducedMotionGoesStraightToRest() {
        start()
        for _ in 0 ..< 60 {
            now += 16
            check.hear(Sound(hz: target, level: 0.1), at: now, now: now)
            check.tick(now: now, reducedMotion: true)
        }
        XCTAssertEqual(check.moment, MatchMoment.restMs)
    }

    func testAdviceDisappearsSoonAfterTheSoundDoes() {
        start()
        run(400, cents: -40)
        XCTAssertEqual(check.phase, .flat)
        run(MicCheck.silenceMs + 32)
        XCTAssertEqual(check.phase, .waiting)
        XCTAssertEqual(check.hz, 0)
    }

    func testAReadingThatArrivesLateIsNotAdvice() {
        start()
        for _ in 0 ..< 60 {
            now += 16
            check.hear(Sound(hz: hz(-40), level: 0.1), at: now - MicCheck.staleMs - 1, now: now)
            check.tick(now: now)
        }
        XCTAssertEqual(check.phase, .waiting)
    }

    func testOnSpeakerASlightlyLateReadingStillCountsWhileTheStringSounds() {
        start(headphones: false)
        run(MicCheck.toneMs + 400)
        for step in 0 ..< 60 {
            now += 16
            check.hear(Sound(hz: hz(step < 30 ? -80 : 40), level: 0.1), at: now - 100, now: now)
            check.tick(now: now)
        }
        XCTAssertEqual(check.phase, .sharp)
    }

    func testOneReadingAloneIsNotAdvice() {
        start()
        check.hear(Sound(hz: hz(-40), level: 0.1), at: now, now: now)
        check.tick(now: now)
        XCTAssertEqual(check.phase, .waiting)
    }

    func testANeighbouringStringNeverSaysTighten() {
        start()
        check.select(2, targetHz: targets[2], now: now)
        for _ in 0 ..< 60 {
            now += 16
            check.hear(Sound(hz: targets[1], level: 0.1), at: now, now: now)
            check.tick(now: now)
            XCTAssertTrue([.waiting, .noisy].contains(check.phase), "\(check.phase)")
        }
        XCTAssertEqual(check.phase, .noisy)
    }

    private func tickOnly(_ ms: Double) {
        for _ in 0 ..< Int(ms / 16) {
            now += 16
            check.tick(now: now)
        }
    }

    func testNoReadingsMeansTheMicrophoneIsNotWorkingAndTheToneGoesOn() {
        start(headphones: false)
        tickOnly(MicCheck.startMs - 100)
        XCTAssertEqual(check.phase, .tone)
        tickOnly(6000)
        XCTAssertEqual(check.phase, .unavailable)
        XCTAssertTrue(check.wantsTone)
    }

    func testAMicrophoneThatStopsIsNoticedWithinASecond() {
        start()
        run(400)
        tickOnly(MicCheck.deafMs - 100)
        XCTAssertEqual(check.phase, .waiting)
        tickOnly(200)
        XCTAssertEqual(check.phase, .unavailable)
    }

    func testTheMicrophoneComesBackWithoutHearingTheTone() {
        start(headphones: false)
        tickOnly(6000)
        XCTAssertEqual(run(250, cents: 0, fadeOut: true), 0)
        XCTAssertEqual(check.phase, .tone)
        XCTAssertFalse(check.wantsTone)
        XCTAssertEqual(run(1000, cents: 0), 1)
    }

    /// Any order of sounds, silences, stalls, late readings and taps.
    func testTightenAlwaysRestsOnAFreshFlatReading() throws {
        try property(runs: 400) { random in
            now = 0
            check = MicCheck()
            check.retarget(targets: targets, selected: -1, now: now)
            check.turnOn(now: now)
            check.setHeadphones(Bool.random(using: &random), now: now)
            var string = 1
            check.select(string, targetHz: targets[string], now: now)
            var lastFlat = -Double.infinity
            var lastSharp = -Double.infinity
            var at = 0.0
            for _ in 0 ..< 40 {
                let cents = Double.random(in: -700 ... 700, using: &random)
                let drift = Double.random(in: -20 ... 20, using: &random)
                let delay = Double.random(in: 0 ... (Int.random(in: 0 ..< 4, using: &random) == 0 ? 400 : 60), using: &random)
                let sounds = Int.random(in: 0 ..< 4, using: &random) != 0
                if Int.random(in: 0 ..< 6, using: &random) == 0 {
                    string = Int.random(in: targets.indices, using: &random)
                    check.select(string, targetHz: targets[string], now: now)
                    lastFlat = -Double.infinity
                }
                if Int.random(in: 0 ..< 10, using: &random) == 0 { now += Double.random(in: 0 ... 1500, using: &random) }
                for step in 0 ..< Int.random(in: 1 ..< 25, using: &random) {
                    now += Double.random(in: 8 ... 30, using: &random)
                    if sounds {
                        let heard = cents + drift * Double(step)
                        at = max(at + 0.01, now - delay)
                        check.hear(Sound(hz: targets[string] * pow(2, heard / 1200), level: 0.1), at: at, now: now)
                        if now - at <= MicCheck.staleMs && heard < 0 { lastFlat = at }
                        if now - at <= MicCheck.staleMs && heard > 0 && heard < 600 { lastSharp = at }
                    }
                    check.tick(now: now)
                    if check.phase == .flat || check.phase == .closeFlat {
                        try require(now - lastFlat < MicCheck.silenceMs, "stale: \(now - lastFlat) ms")
                        try require(lastFlat > lastSharp, "tighten on a sharp string")
                    }
                    try require(check.cents.isFinite && check.hz.isFinite, "not a number")
                }
            }
        }
    }
}

final class MatchMomentTests: XCTestCase {
    func testBeatSlowsToAStopAtPitch() {
        XCTAssertEqual(MatchMoment.beatHz(targetHz: 196, cents: 0), 0)
        XCTAssertEqual(MatchMoment.beatHz(targetHz: 196, cents: 10), 1.135, accuracy: 0.001)
        XCTAssertEqual(MatchMoment.beatHz(targetHz: 293.66, cents: 60), 4)
    }

    // The same numbers are asserted in MatchMomentTest.kt.
    func testTimelineValues() {
        XCTAssertEqual(MatchMoment.width(ms: 0, y: 0), 0)
        XCTAssertEqual(MatchMoment.width(ms: 100, y: 1), 0)
        XCTAssertEqual(MatchMoment.width(ms: 200, y: 0), 31.5201, accuracy: 0.001)
        XCTAssertEqual(MatchMoment.swing(ms: 125, distance: 0, allDone: false), 10.9561, accuracy: 0.001)
        XCTAssertEqual(MatchMoment.glowAlpha(ms: 260), 0.55, accuracy: 0.001)
    }

    func testEchoReachesANeighbourWhenItStartsToSwing() {
        for distance in 1 ... 3 {
            let arrival = 60.0 + 130 * Double(distance)
            XCTAssertEqual(MatchMoment.echoes(ms: arrival)[0].distance, Double(distance), accuracy: 0.0001)
            XCTAssertEqual(MatchMoment.swing(ms: arrival, distance: distance, allDone: false), 0)
            XCTAssertNotEqual(MatchMoment.swing(ms: arrival + 30, distance: distance, allDone: false), 0)
        }
    }

    func testEverythingRests() {
        let rest = MatchMoment.restMs
        XCTAssertEqual(MatchMoment.width(ms: rest, y: 1), MatchMoment.stringWidth, accuracy: 0.05)
        XCTAssertEqual(MatchMoment.swing(ms: rest, distance: 0, allDone: true), 0)
        XCTAssertEqual(MatchMoment.wordScale(ms: rest), 1, accuracy: 0.001)
        XCTAssertEqual(MatchMoment.check(ms: rest), 1)
        XCTAssertTrue(MatchMoment.echoes(ms: rest).allSatisfy { $0.alpha == 0 })
        XCTAssertEqual(MatchMoment.wake(ms: rest, distance: 1, allDone: false), 0)
        XCTAssertEqual(MatchMoment.wake(ms: rest, distance: 1, allDone: true), 1)
    }
}
