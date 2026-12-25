import Testing
@testable import BanjenCore

struct StringLayoutTests {
    @Test func aPhoneHeldUprightHasTheLabelsALittleBelowTheMiddle() {
        let layout = StringLayout(width: 393, height: 852, statusBar: 59)

        #expect(layout.stringTop == 170)
        #expect(layout.labelY == 852 * 0.55)
        #expect(!layout.wordsBeside)
    }

    @Test func aPhoneOnItsSideKeepsRoomForTheStringAndTheWordsAboveTheStrip() {
        let layout = StringLayout(width: 667, height: 375, statusBar: 0)

        #expect(layout.wordsBeside)
        #expect(375 - 88 - layout.gapBottom >= 90)
    }

    @Test func aSmallWindowThatIsNotWiderThanHighKeepsTheWordsUnderTheLabel() {
        let layout = StringLayout(width: 360, height: 400, statusBar: 0)

        #expect(!layout.wordsBeside)
        #expect(layout.labelY == 60)
    }
}
