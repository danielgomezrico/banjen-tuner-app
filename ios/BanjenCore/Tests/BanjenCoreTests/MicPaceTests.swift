import Foundation
import Testing
@testable import BanjenCore

/// Mirrors MicPaceTest.kt.
@Suite("MicPace")
struct MicPaceTests {
    private func wait(
        _ seconds: Int, hearing: Bool, inTune: Bool = false, from: MicSessionWait = MicSessionWait()
    ) -> MicSessionWait {
        (0 ..< seconds * 10).reduce(from) { wait, _ in wait.after(ms: 100, hearing: hearing, inTune: inTune) }
    }

    @Test func withoutTheMicrophoneAStringHasItsFiveSeconds() {
        #expect(!wait(4, hearing: false).over)
        #expect(wait(SECONDS_PER_STRING, hearing: false).over)
        #expect(!wait(60, hearing: false).offersNext)
    }

    @Test func aStringThatIsNotInTuneIsOfferedTheWayOnAndNeverLeftByItself() {
        #expect(!wait(19, hearing: true).offersNext)
        let long = wait(20, hearing: true)
        #expect(long.offersNext)
        #expect(!wait(600, hearing: true).over)
        let tuned = wait(1, hearing: true, inTune: true, from: long)
        #expect(!tuned.offersNext)
        #expect(!tuned.over)
        #expect(wait(2, hearing: true, inTune: true, from: tuned).over)
    }

    @Test func aSessionNeverSaysThatNothingWasHeardOfAStringThatItHasRead() {
        #expect(wait(20, hearing: true).heardNothing)
        let read = MicSessionWait().after(ms: 100, hearing: true, inTune: false, note: true)
        let long = wait(30, hearing: true, from: read)
        #expect(long.offersNext)
        #expect(!long.heardNothing)
        #expect(!wait(30, hearing: true, from: wait(1, hearing: true, inTune: true)).heardNothing)
    }

    @Test func theScreenStaysOnForThreeMinutesAfterTheLastTouchOrNote() {
        var awake = MicScreenAwake()
        #expect(!awake.isOn(listening: true, now: 0))
        awake.used(now: 1000)
        #expect(awake.isOn(listening: true, now: 180_999))
        #expect(!awake.isOn(listening: false, now: 2000))
        #expect(!awake.isOn(listening: true, now: 181_000))
        awake.used(now: 200_000)
        #expect(awake.isOn(listening: true, now: 201_000))
    }

    /// The strip never changes its height between two phases, and holds the largest text it allows.
    @Test func theStripHoldsItsTextAtEverySize() {
        #expect(MicTextScale().stripHeight == 88)
        #expect(MicTextScale().showsNote)
        #expect(!MicTextScale(MicTextScale.largest).showsNote)
        #expect(MicTextScale(9) == MicTextScale(MicTextScale.largest))
        #expect(MicTextScale(0.1)(10) == 8)
        for percent in stride(from: 80, through: 300, by: 5) {
            let scale = MicTextScale(Double(percent) / 100)
            // The glyph with the dots, the status under it, and a note of two lines where it is shown.
            #expect(24 + scale(16) * 1.2 + 16 <= scale.stripHeight, "\(percent) %")
            #expect(!scale.showsNote || 24 + scale(16) * 1.2 + 2 * scale(14) * 1.2 <= scale.stripHeight, "\(percent) %")
            #expect(scale.stripHeight <= 90, "\(percent) %")
        }
    }
}
