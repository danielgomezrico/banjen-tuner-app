import XCTest
@testable import BanjenCore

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
