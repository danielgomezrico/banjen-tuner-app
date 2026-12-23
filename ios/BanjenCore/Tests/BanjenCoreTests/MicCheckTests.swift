import XCTest
@testable import BanjenCore

final class MicCheckTests: XCTestCase {
    private let target = 196.0
    private var check = MicCheck(stringCount: 4)
    private var now = 0.0

    override func setUp() {
        check = MicCheck(stringCount: 4)
        now = 0
    }

    private func hz(_ cents: Double) -> Double { target * pow(2, cents / 1200) }

    /// Runs at 60 fps with a reading every 96 ms. `cents` nil = silence. Returns the confirmations seen.
    @discardableResult
    private func run(_ ms: Double, cents: Double? = nil, level: Double? = nil) -> Int {
        let level = level ?? (cents == nil ? 0 : 0.1)
        var confirmations = 0
        for step in 1 ... Int(ms / 16) {
            now += 16
            if step % 6 == 0 { check.hear(hz: cents.map(hz) ?? -1, level: level, now: now) }
            if check.tick(now: now) { confirmations += 1 }
        }
        return confirmations
    }

    private func start(headphones: Bool = true, string: Int = 1) {
        check.turnOn(now: now)
        check.setHeadphones(headphones, now: now)
        check.select(string, targetHz: target, now: now)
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

    func testSpeakerToneWaitsWhileTheStringIsClose() {
        start(headphones: false)
        run(MicCheck.toneMs + 400)
        run(8000, cents: 20)
        XCTAssertFalse(check.wantsTone)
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
        check.hear(hz: target * 2, level: 0.1, now: now)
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
        check.retarget(stringCount: 5, selected: 1, targetHz: 198, now: now)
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
            check.hear(hz: target, level: 0.1, now: now)
            check.tick(now: now, reducedMotion: true)
        }
        XCTAssertEqual(check.moment, MatchMoment.restMs)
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
