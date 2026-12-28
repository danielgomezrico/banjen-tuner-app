import Testing
@testable import BanjenCore

struct MatchDemoTests {
    private let everyFrame = Array(stride(from: 0, to: MatchDemo.loopMs, by: 16))

    @Test func tellsTheStoryInOrderEachWordOnce() {
        let cues = everyFrame.map(MatchDemo.cue(ms:))
        let changes = cues.indices.filter { $0 == 0 || cues[$0 - 1] != cues[$0] }.map { cues[$0] }
        #expect(changes == [.low, .high, .right, .inTune])
    }

    @Test func wordAgreesWithTheSideTheStringIsDrawnOn() {
        for ms in everyFrame {
            let pose = MatchDemo.pose(ms: ms)
            switch MatchDemo.cue(ms: ms) {
            case .low: #expect(pose.cents < 0)
            case .high: #expect(pose.cents >= 0)
            case .right: #expect(abs(pose.cents) <= 8)
            case .inTune: #expect(pose.cents == 0 && pose.gather == 1 && pose.moment >= 0)
            }
        }
    }

    @Test func matchSettlesBeforeTheLoopStartsOverUnseen() {
        #expect(MatchDemo.pose(ms: MatchDemo.loopMs - 350).moment >= MatchMoment.restMs)
        #expect(MatchDemo.alpha(ms: 0) == 0)
        #expect(MatchDemo.alpha(ms: MatchDemo.loopMs) == 0)
        #expect(MatchDemo.alpha(ms: 2000) == 1)
    }

    // The same numbers are asserted in MatchDemoTest.kt.
    @Test func timelineValues() {
        #expect(abs(MatchDemo.pose(ms: 1800).cents + 8) < 0.001)
        #expect(abs(MatchDemo.pose(ms: 3900).cents - 13) < 0.001)
        #expect(abs(MatchDemo.pose(ms: 4700).gather - 0.5) < 0.001)
    }
}
