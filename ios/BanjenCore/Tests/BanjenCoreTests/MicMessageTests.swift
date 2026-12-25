import Testing
@testable import BanjenCore

/// Mirrors MicMessageTest.kt.
@Suite("MicMessage")
struct MicMessageTests {
    private func state(
        _ phase: MicCheckPhase, _ hint: MicHint = .none, selected: Int = -1, sure: Bool = true, hz: Double = 0
    ) -> MicCheckState {
        var state = MicCheckState()
        state.phase = phase
        state.hint = hint
        state.selected = selected
        state.active = 1
        state.sure = sure
        state.hz = hz
        state.targetHz = 196
        return state
    }

    @Test func everyReasonHasItsOwnWordsAndOneThingToDo() {
        let reasons = MicHint.allCases.filter { $0 != .none }
        for phase in [MicCheckPhase.idle, .waiting, .noisy] {
            let messages = reasons.map { MicMessage(state(phase, $0)) }
            #expect(messages.map { "\($0)" } == reasons.map { "\($0)" }, "\(phase)")
            #expect(messages.allSatisfy { $0.main != nil && $0.sub != nil })
        }
        let words = MicMessage.allCases.filter { $0.aloud == .problem }.flatMap { [$0.main, $0.sub] }
        #expect(Set(words).count == words.count)
    }

    @Test func nothingIsSaidWhileTheCheckIsOffAndSomethingAlwaysWhileItIsOn() {
        for phase in MicCheckPhase.allCases {
            for hint in MicHint.allCases {
                let said = MicMessage(state(phase, hint))
                #expect((said == .nothing) == (phase == .off || phase == .denied), "\(phase) \(hint)")
                #expect((said.main == nil) == (said == .nothing))
            }
        }
    }

    @Test func noTurnWordUnlessTheStringIsCertain() {
        let turns: [MicMessage] = [.low, .lowALittle, .high, .highALittle]
        for phase in [MicCheckPhase.flat, .closeFlat, .closeSharp, .sharp] {
            let low = phase == .flat || phase == .closeFlat
            #expect(turns.contains(MicMessage(state(phase))))
            #expect(MicMessage(state(phase, .tapString, sure: false)) == (low ? .lowUnsure : .highUnsure))
            #expect(MicMessage(state(phase, selected: 1, sure: false)) == (low ? .lowOnly : .highOnly))
        }
        let turning = MicMessage.allCases.filter { ($0.sub ?? "").contains("tighten") || ($0.sub ?? "").contains("loosen") }
        #expect(Set(turning) == Set(turns))
    }

    @Test func aLittleIsOnlyForACloseString() {
        #expect(MicMessage(state(.flat)) == .low)
        #expect(MicMessage(state(.closeFlat)) == .lowALittle)
        #expect(MicMessage(state(.hold)) == .right)
        #expect(MicMessage(state(.closeSharp)) == .highALittle)
        #expect(MicMessage(state(.sharp)) == .high)
    }

    @Test func farAwayNamesTheSideOnlyWhenItIsKnown() {
        #expect(MicMessage(state(.far)) == .far)
        #expect(MicMessage(state(.far, hz: 150)) == .farLow)
        #expect(MicMessage(state(.far, hz: 260)) == .farHigh)
    }

    @Test func aSessionThatWaitsLongSaysThatNothingWasHeardUnlessItKnowsWhy() {
        #expect(MicMessage(state(.waiting), heardNothing: true) == .notHeard)
        #expect(MicMessage(state(.waiting, .comeCloser), heardNothing: true) == .comeCloser)
        #expect(MicMessage(state(.flat), heardNothing: true) == .low)
    }

    @Test func allStringsInTuneIsMoreThanOne() {
        var state = state(.inTune)
        #expect(MicMessage(state) == .inTune)
        state.allDone = true
        #expect(MicMessage(state) == .allInTune)
    }

    @Test func theStripTellsTheStateOfTheMicrophone() {
        #expect(MicStripStatus(state(.waiting)) == .listening)
        #expect(MicStripStatus.note(state(.waiting)) == nil)
        var paused = state(.tone)
        paused.paused = true
        #expect(MicStripStatus(paused) == .paused)
        paused.phase = .unavailable
        #expect(MicStripStatus(paused) == .noSound)
        #expect(MicStripStatus(state(.waiting, .silenced)) == .noSound)
        var speaker = state(.waiting)
        speaker.headphones = false
        #expect(MicStripStatus.note(speaker) == "mic_tip_headphones")
        speaker.phase = .unavailable
        #expect(MicStripStatus.note(speaker) == "mic_note_tones_work")
    }

    @Test func theStateIsWhatTheCheckSays() {
        let mic = StagedMic(headphones: false)
        let quiet = MicCheckState(mic.check, hz: 0)
        #expect(quiet.paused && quiet.phase == .tone && !quiet.headphones && quiet.bars == 0)
        #expect(quiet.listening && quiet.hearing && quiet.selected == 1 && quiet.targetHz == StagedMic.g3)
        let loud = StagedMic()
        loud.pluck(400, cents: -40)
        let flat = MicCheckState(loud.check, hz: loud.check.hz)
        #expect(MicMessage(flat) == .low && flat.bars > 0 && !flat.paused && flat.hz > 0)
        #expect(!MicCheckState().enabled)
    }
}

/// Mirrors MicSpeechTest.kt.
@Suite("MicSpeech")
struct MicSpeechTests {
    /// What a screen reader hears: every change of the text that is not empty.
    private struct Listener {
        var speech = MicSpeech()
        var now = 0.0
        var said: [MicMessage] = []

        mutating func show(_ message: MicMessage, _ ms: Int, string: Int = 1) {
            for _ in 0 ..< ms / 16 {
                let before = speech.said
                now += 16
                speech.update(message, string: string, now: now)
                if speech.said != before && speech.said != .nothing { said.append(speech.said) }
            }
        }
    }

    @Test func oneSettledVerdictForEachPluckAlsoWhenItIsTheSameAgain() {
        var listener = Listener()
        for _ in 0 ..< 2 {
            listener.show(.pluck, 1000)
            listener.show(.high, 100)
            listener.show(.low, 1500)
            listener.show(.pluck, 100)
            listener.show(.lowALittle, 1500)
        }
        #expect(listener.said == [.low, .low])
    }

    @Test func inTuneIsSaidAtOnceAndAgainForTheNextString() {
        var listener = Listener()
        listener.show(.low, 1000)
        listener.show(.right, 500)
        for _ in 0 ..< 2 {
            listener.show(.inTune, 32)
            listener.show(.pluck, 1000)
        }
        #expect(listener.said == [.low, .inTune, .inTune])
    }

    @Test func aStringThatLeavesItsPitchGetsItsVerdictWithoutAPause() {
        var listener = Listener()
        listener.show(.inTune, 1000)
        listener.show(.highALittle, 1000)
        #expect(listener.said == [.inTune, .highALittle])
    }

    @Test func aReasonIsSaidAlsoAfterAVerdict() {
        var listener = Listener()
        listener.show(.right, 1000)
        listener.show(.pluckAgain, 1000)
        #expect(listener.said == [.right, .pluckAgain])
    }

    @Test func theOppositeVerdictIsSaidAlthoughTheStringNeverWentQuiet() {
        var listener = Listener()
        listener.show(.low, 1500)
        listener.show(.pluck, 100)
        listener.show(.highALittle, 1000)
        listener.show(.high, 1000)
        listener.show(.low, 1000)
        #expect(listener.said == [.low, .highALittle, .low])
    }

    @Test func aVerdictAfterAReasonIsSaidAlsoWhenItIsTheOneFromBefore() {
        var listener = Listener()
        listener.show(.low, 1000)
        listener.show(.pluckAgain, 1000)
        listener.show(.low, 1000)
        #expect(listener.said == [.low, .pluckAgain, .low])
    }

    @Test func anotherStringInTuneIsSaidAlthoughTheFirstOneNeverWentQuiet() {
        var listener = Listener()
        listener.show(.inTune, 1000, string: 0)
        listener.show(.pluck, 100, string: 1)
        listener.show(.right, 500, string: 1)
        listener.show(.inTune, 1000, string: 1)
        listener.show(.inTune, 1000, string: 2)
        #expect(listener.said == [.inTune, .inTune, .inTune])
    }

    @Test func whatWasSaidDoesNotStayForAnotherStringOrForNone() {
        var listener = Listener()
        for next in [2, -1] {
            listener.show(.high, 1000, string: 1)
            #expect(listener.speech.said == .high)
            listener.show(.pluck, 16, string: next)
            #expect(listener.speech.said == .nothing)
        }
    }

    @Test func waitingAndTheToneAreNeverSaidAndTurningOffLeavesNothing() {
        var listener = Listener()
        for _ in 0 ..< 3 {
            listener.show(.tone, 2500)
            listener.show(.pluck, 5000)
        }
        #expect(listener.said.isEmpty)
        listener.show(.low, 1000)
        listener.show(.nothing, 16)
        #expect(listener.speech.said == .nothing)
    }
}
