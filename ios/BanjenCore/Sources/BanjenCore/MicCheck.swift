import Foundation

public enum MicCheckPhase: Sendable, Equatable, CaseIterable {
    case off
    case denied
    /// Permission is given, but no sound arrives: another app or a call has the microphone, or it failed.
    case unavailable
    case idle
    /// Speaker only: Banjen's tone is sounding, so the microphone is ignored.
    case tone
    case waiting
    case noisy
    /// A clear note far from the string: another string, or this one far off. It gets no word for the peg.
    case far
    case flat
    case closeFlat
    case hold
    case closeSharp
    case sharp
    case inTune
}

/// Why the check has no answer right now, for the screen to say in words.
public enum MicHint: Sendable, Equatable, CaseIterable {
    case none
    /// A sound was heard, but not one string being plucked: it rang already, it was not clear, or it ended too soon.
    case pluckAgain
    /// Other strings ring on too loud to judge this one.
    case restOthers
    /// A pluck was heard, but too quiet to read.
    case comeCloser
    /// No string is selected, and the note is not close enough to one to be sure which it is.
    case tapString
    /// No sound arrives from the microphone.
    case noSound
    /// The microphone delivers exact silence: it is switched off or muted.
    case silenced
    /// The readings arrive with gaps: the phone cannot keep up.
    case tooSlow
}

/// Decides what the microphone check shows. All times are milliseconds from one monotonic clock.
/// Mirrors MicCheck.kt.
public struct MicCheck: Sendable {
    public static let holdMs = 500.0
    public static let toneMs = 2500.0
    public static let listenMs = 5000.0
    private static let inTuneCents = 10.0
    private static let closeCents = 25.0
    private static let exitCents = 13.0
    private static let exitMs = 150.0

    /// The room's echo after the tone, plus the length of one reading.
    public static let echoMs = 100.0

    /// Advice older than this is gone: the player is still turning the peg.
    public static let silenceMs = 200.0

    /// Readings further apart than this are not one sound: what began in between was not heard to begin.
    public static let gapMs = 100.0

    /// The longest time between two looks at the readings that counts in full.
    private static let tickMs = 120.0
    private static let medianMs = 120.0

    /// A string holds its pitch over this many readings in a row; a knock, the pick or a voice does not.
    private static let steadyReadings = 4
    private static let steadyCents = 15.0

    /// Far from the target it may be a voice or another sound: it has to hold its pitch for longer.
    private static let farReadings = 6
    private static let smoothingMs = 45.0

    /// Only a reading that repeats this well counts; two strings at once or a noisy room pull the pitch.
    private static let clearDepth = 0.1

    /// Which string is being plucked is only told from a reading that repeats this well.
    private static let sureDepth = 0.05

    /// How far off a reading can be, in cents. Another sound moves the pitch by its share of the reading,
    /// and by less the more sharply the note's own overtones pin the pitch down. `newDoubt` is for the
    /// share that does not repeat with the note: what began with the pluck or after it. `oldDoubt` is for
    /// what rang before the pluck and is not at the note's own pitch. The first `freeDoubt` cents are
    /// free: no reading is finer, and "in tune" is no sharper a line.
    private static let newDoubt = 800.0
    private static let oldDoubt = 200.0
    private static let freeDoubt = 3.0

    /// A sound this close to the note that rang before the pluck is the same string still ringing, or a
    /// tone at its pitch. It pulls the reading towards itself, by its share of the distance between them.
    private static let sameCents = 100.0

    /// How long the level is averaged over to know what rings on: longer than the dips of two close pitches.
    private static let ringingMs = 250.0

    /// A low note that may be mostly the string an octave above: never "right there", "too low" only far off.
    private static let doubtedCents = 12.0

    /// Advice that the readings no longer decide stays for this long: the string does not move that fast.
    private static let undecidedMs = 150.0

    /// "In tune" is for a string that stands still: one that moved this far is still being tuned.
    private static let stillCents = 5.0

    /// A note also repeats at twice and three times its period. A lower pitch whose multiple repeats this
    /// well is that higher note, with at most the last ring of a lower string under it.
    private static let echoDepth = 0.2

    /// A note began with the pluck when the part of the sound that is only its own grew this much.
    private static let began = 2.0

    /// The noise of the attack is gone after this many clean readings.
    private static let grownReadings = 3

    /// The same string plucked again has this much of its own again.
    private static let ownAgain = 0.7
    private static let masked = 3.0
    private static let maskOwn = 0.9
    private static let maskCents = 200.0

    /// Two clean notes farther apart than this are not one string ringing on.
    private static let movedCents = 12.0

    /// A real low note under its octave has this many times more of its own than it fails to repeat.
    private static let ownOverDepth = 3.0

    /// A string begins with overtones of its own. Two higher strings a fifth apart repeat together at the
    /// pitch an octave below the lower one, but none of the sound is that pitch's alone.
    private static let ownShare = 0.006

    /// Two strings struck at once can repeat together at the pitch of a third, and the noise of the attack
    /// passes for its overtones. That share is small and is soon gone; a string keeps its own as it fades.
    private static let ownPlenty = 0.02
    private static let ownKept = 0.5

    /// A pluck is at least this much louder than the three readings before it.
    private static let pluckRise = 1.4

    /// A string is at least this much louder than the room was before it.
    private static let overRoom = 2.5

    /// Two tones that beat swing no higher than this over their average.
    private static let overSwing = 1.8

    /// A string never fades this fast from one reading to the next; a knock does.
    private static let collapse = 0.5

    /// How fast the remembered room level may grow, per reading: it doubles in about three seconds.
    private static let roomGrowth = 1.0055

    /// A plucked string starts sharp and falls to its pitch. While it still falls, it may fall on for
    /// about this long; until its fall can be measured, it may be this many cents above its pitch.
    private static let settleMs = 250.0
    private static let glideCents = 30.0
    private static let slopeMs = 150.0
    private static let slopeReadings = 3

    /// A pluck goes on rising for this long while it fills the reading; a later rise is a new pluck.
    private static let attackMs = 60.0

    /// A plucked string fades from its first moment. Banjen's own tone in the microphone, a hum, a voice
    /// or a tone from another device does not: it gets no advice, and never "in tune".
    private static let faded = 0.93
    private static let clearlyFaded = 0.9
    private static let sustainMs = 450.0

    /// No string takes longer than this to fade to a third. A tone that swings a little does fade by a few percent.
    private static let slowestMs = 2500.0
    private static let peakRise = 1.1

    /// What sounded before the pluck makes the level of a quiet sound swing. The closer a sound is to that
    /// level, the further it has to fall before the fall counts as fading.
    private static let swing = 0.7

    /// A pluck that has not become a note after this long was no string.
    private static let pluckMs = 600.0

    /// With headphones on, a tone this close to Banjen's own that keeps this share of its level for this
    /// long is Banjen's own: the headphones are off the ears, or the phone takes a speaker for headphones.
    /// No plucked banjo string holds its level like that.
    private static let leakCents = 20.0
    private static let leakMs = 400.0
    private static let riseMs = 130.0
    private static let leakHeld = 0.8

    /// A pluck that is loud this long and still gives no pitch gets the hint to pluck again. A hint stays `hintMs`.
    private static let unclearMs = 350.0
    public static let hintMs = 2000.0

    /// New advice needs readings that agree over this long; one stray reading only ends the advice on screen.
    private static let settledMs = 60.0

    /// Advice that doubt keeps open for this long gets a hint: to rest the other strings, or to come closer.
    private static let restMs = 400.0
    private static let mixedBelow = 0.8
    private static let mixedDepth = 0.5
    private static let mixedLess = 0.005

    /// A pluck that never got this many times louder than what sounded before it and gave no pitch was too quiet, not unclear.
    private static let faintPeak = 8.0

    /// A string that still rings after its advice ended is asked for again only after this long.
    private static let ringAfterMs = 1000.0

    /// A string that rang before the microphone listened was not heard to begin, so it gets no advice.
    /// Once it has faded this much over this long it is clearly a string, and the player is asked to pluck again.
    private static let ringMs = 300.0
    private static let ringFaded = 0.8

    /// Two tones that beat are faint for a moment, again and again; a string stays so.
    private static let fadeReadings = 15

    /// A pluck too quiet to read: a rise under what counts as a sound, then a rough pitch near a string
    /// that holds for `faintReadings` readings within `faintPluckMs`. Two of them in `faintMs` get the
    /// hint to come closer.
    private static let faintReadings = 3
    private static let faintPluckMs = 300.0
    private static let faintMs = 6000.0

    /// This many gaps between the readings within `slowMs`: the phone cannot keep up.
    private static let slowGaps = 3
    private static let slowMs = 3000.0

    /// For this long after a gap a string may ring that was plucked in it.
    private static let afterGapMs = 500.0

    /// In-tune time earned by one pluck is kept this long for the next one: a banjo note is short.
    public static let keepHoldMs = 3000.0

    /// A microphone that is switched off for the whole phone delivers exact silence. A quiet room does not,
    /// as far as is known: so this long of it is only said, and changes nothing else.
    public static let silentMs = 2000.0
    private static let silentLevel = 1e-6

    /// Without any reading for this long, the microphone is not working.
    public static let deafMs = 1000.0

    /// The first reading takes longer: a microphone can need over a second to start.
    public static let startMs = 2500.0

    /// Farther than this from the string, a note may as well be another string: it is said to be far, with
    /// no word for the peg. Turning the wrong peg on such advice is how a string snaps.
    private static let farCents = 100.0

    private static let noisyMs = 1500.0
    private static let noiseLevel = 0.02

    /// Under this, a microphone only hums to itself. What counts as a sound is measured against the room,
    /// not against a fixed level: phones differ in how loud they record the same string.
    private static let quietLevel = 0.0003

    /// Half an octave: farther than this is an overtone or another sound, not the string being tuned.
    private static let farthestCents = 600.0

    /// The phone's own haptic is audible to the microphone.
    private static let hapticMs = 400.0

    /// With no string selected, this many alike readings in a row are a string; speech and knocks rarely are.
    private static let followReadings = 4
    private static let followCents = 15.0

    /// Turning a peg never moves the pitch this far between two readings; another string does.
    private static let leapCents = 80.0

    /// With no string selected, farther than this from the nearest one it may be another, badly out of tune.
    private static let sureCents = 50.0

    /// How long a string that was only heard, not selected, stays on screen.
    public static let followMs = 3000.0

    /// Farthest offset drawn; the line stops at the edge of its column.
    public static let maxDrawnCents = 60.0

    public private(set) var enabled = false
    public private(set) var denied = false
    public private(set) var selected = -1

    /// The string the readings are compared with: the selected one, or else the one being plucked; -1 when none.
    public var active: Int { selected >= 0 ? selected : followed }

    /// Whether `active` is certainly the string being plucked, so it is safe to say which way to turn its peg.
    public var sure: Bool { abs(cents) + unsure <= (selected >= 0 ? Self.farCents : Self.sureCents) }
    public private(set) var phase = MicCheckPhase.off
    public private(set) var done: Set<Int> = []
    public private(set) var confirmed = false

    /// Smoothed distance from the target; negative is flat.
    public private(set) var cents = 0.0

    /// Last clear pitch, 0 when nothing is heard.
    public private(set) var hz = 0.0
    public private(set) var targetHz = 0.0
    public private(set) var headphones = true
    public private(set) var targets: [Double] = []

    /// Whether Banjen's reference tone should be sounding now.
    public private(set) var wantsTone = false

    /// Milliseconds since the confirmation, -1 when not in tune.
    public private(set) var moment = -1.0

    /// 0...1, how visible the player's line is.
    public private(set) var yours = 0.0

    /// 0...1, how far the two lines have gone still and drawn together.
    public private(set) var gather = 0.0

    /// Beats counted so far; its fraction is the pulse's phase.
    public private(set) var beat = 0.0

    public var allDone: Bool { !targets.isEmpty && done.count == targets.count }

    /// Loudness of the newest reading, 0...1 of full scale.
    public private(set) var level = 0.0

    /// How far the sound is above the room, from 0 (the room) to 1 (40 dB over it), eased for drawing:
    /// proof on screen that the microphone hears, before there is any verdict.
    public private(set) var meter = 0.0
    private var loudness = 0.0

    /// The input level in five steps, for dots on screen that change only when something visible does.
    public var bars: Int { min(max(Int((meter + 0.1) * 5), 0), 5) }

    /// Whether the microphone is not listened to right now: Banjen's own tone has its turn.
    public private(set) var paused = false

    /// Why there is no answer, when there is none.
    public private(set) var hint = MicHint.none

    /// One reading of the string: `doubt` is how many cents it can be off beyond the usual, and `others`
    /// whether that is for what rang on from before the pluck.
    private struct Heard {
        let cents: Double
        let at: Double
        var doubt = 0.0
        var alone = true
        var others = false
        /// A tone that sounded before the pluck at almost this pitch: how far it can pull the reading, and how fast the two beat.
        var swing = 0.0
        var beatHz = 0.0
    }

    /// How far off one reading can be: see `Heard`.
    private struct Doubt {
        let cents: Double
        let others: Bool
        var swing = 0.0
        var beatHz = 0.0
    }

    /// One note a reading can be. `doubted`: it may be mostly the string an octave above. `under`: the pitch of
    /// a lower note that repeats noticeably better, 0 when there is none: this one may be only its overtones.
    private struct Note {
        let hz: Double
        let depth: Double
        let own: Double
        let doubted: Bool
        let sharpness: Double
        let soft: Double
        let under: Double
    }

    private var followed = -1
    private var followedAt = 0.0

    /// Readings that don't belong to `followed`; their cents are from 1 Hz.
    private var strangers: [Heard] = []
    private var toneSounding = false
    private var quietUntil = 0.0

    /// The microphone hears Banjen's tone although headphones are on, since when, and between which levels.
    private var leaking = false
    private var leakSince: Double?
    private var leakHigh = 0.0
    private var leakRises = false

    /// Only the player hears the tone, so the microphone can listen while it sounds.
    private var alone: Bool { headphones && !leaking }
    private var recent: [Heard] = []
    private var raw = 0.0
    private var hasCents = false
    private var lastHeard = -Double.infinity
    private var lastReading = 0.0
    private var started = false
    private var deaf = false
    private var loudSince: Double?
    private var offSince: Double?
    private var confirmedAt = 0.0
    private var cycleStart = 0.0
    private var lastTick: Double?

    /// The last three levels, to notice a pluck.
    private var levels = [0.0, 0.0, 0.0]
    private var levelCount = 0
    private var levelAt = 0.0

    /// The quietest the room has been lately.
    private var room = Double.greatestFiniteMagnitude

    /// Whether the sound that is heard now was heard to begin: a tone that fades in or was there all along is no string.
    private var plucked = false
    private var pluckedAt = 0.0

    /// How loud it was just before the pluck, and the loudest reading with a pitch since.
    private var floor = 0.0
    private var peak = 0.0
    private var peakAt = 0.0
    private var peakLevel = 0.0

    /// The level averaged over `ringingMs`, as energy; and what it was at the pluck: a tone that sounds on is this loud.
    private var ringing = 0.0
    private var rang = 0.0

    /// The pitch of the string that was heard to fade until the pluck, 0 when what sounded may have been a tone.
    private var rangHz = 0.0

    /// For how many readings a string that was not heard to begin has been as faint as only a string gets.
    private var ringFades = 0

    /// Since when a string rings that was not heard to begin, and how loud it was then.
    private var ringSince: Double?
    private var ringLevel = 0.0

    /// For how many readings a string that was not heard to begin has contradicted "in tune".
    private var ringsOff = 0

    /// A rise too quiet to be a pluck, the rough pitch that followed it and for how many readings; and such plucks so far.
    private var faintAt = -Double.infinity
    private var faintPitch = 0.0
    private var faintRun = 0
    private var faints: [Double] = []

    /// When readings arrived late enough to leave a gap.
    private var gaps: [Double] = []

    /// The phone says that it gives this app no sound.
    private var micOff = false

    /// The loudest moment of the pluck, also when it gave no note.
    private var loudest = 0.0

    /// Counts the plucks, and the pluck that brought the followed string on screen.
    private var pluck = 0
    private var followedPluck = -1

    /// The last readings, and the ones just before the pluck.
    private var lately: [Sound] = []
    private var before: [Sound] = []

    /// The pitches that began with the pluck: a string that only goes on ringing is not among them.
    private var began: [Double] = []

    /// The most of the sound that was only its own, for each pitch since the pluck.
    private var ownMost: [Pitch] = []

    /// The pitches that clearly grew with the pluck, once for each clean reading that showed it,
    /// `grownReadings` at most.
    private var grew: [Double] = []

    /// Whether the readings since the pluck agree on one pitch; `steady` once the note has also begun to fade.
    private var agreed = false

    /// The level the note has to fade below next and when it was set; the level at which the readings agreed
    /// and the note had begun to fade, and whether it has gone on fading since.
    private var anchor = 0.0
    private var anchorAt = 0.0
    private var steadyLevel = 0.0
    private var fading = false
    private var hinted = MicHint.none
    private var hintUntil = 0.0

    /// Whether this pluck got advice; and while it got none for the doubt: what would help, and since when.
    private var answered = false
    private var open = MicHint.none
    private var openSince = 0.0

    /// A string was heard since the pluck and the screen has not said anything about it yet, since `owedAt`.
    private var owed = false
    private var owedAt = 0.0

    /// The last reading of the followed string, kept over a new pluck to know it is the same string again.
    private var lastOfFollowed: Heard?

    /// The lowest the string may settle, and whether the readings leave no doubt that it is in tune.
    private var lowest = 0.0
    private var unsure = 0.0
    private var decidedAt = 0.0
    private var heldFrom = 0.0
    private var surelyInTune = false

    /// Whether a pluck after "in tune" was off when it was last heard, be it too short to be sure.
    private var endedOff = false

    /// When the last reading of the note arrived, by the clock of `tick`.
    private var heardAt = 0.0

    /// Whether the readings since the pluck have agreed on one pitch.
    private var steady = false
    private var fell = false

    /// Whether the last reading was of quite another pitch than the note.
    private var leapt = false

    /// In-tune time earned so far, and when the last of it was earned.
    private var held = 0.0
    private var heldAt = 0.0

    /// The advice on screen, kept through a moment of doubt as long as it can still be true.
    private var advice: MicCheckPhase?
    private var lastSignal = 0.0

    public init() {}

    public mutating func turnOn(now: Double) {
        enabled = true
        denied = false
        started = false
        deaf = false
        lastReading = now
        lastSignal = now
        levelCount = 0
        room = .greatestFiniteMagnitude
        lately = []
        before = []
        began = []
        ownMost = []
        grew = []
        leaking = false
        leakSince = nil
        faints = []
        faintRun = 0
        gaps = []
        restart(now: now)
    }

    /// The phone's own word on whether it gives this app sound: its microphone switch, or a call that has it.
    public mutating func setMicOff(_ off: Bool) {
        micOff = off
    }

    public mutating func turnOff() {
        enabled = false
        denied = false
        done = []
        forgetPitch()
        plucked = false
        unfollow()
        confirmed = false
        phase = .off
        moment = -1
        yours = 0
        gather = 0
        wantsTone = false
        lastTick = nil
        level = 0
        loudness = 0
        meter = 0
        paused = false
        hint = .none
        hintUntil = 0
    }

    public mutating func deny() {
        denied = true
        done = []
        confirmed = false
        forgetPitch()
        plucked = false
        unfollow()
    }

    public mutating func select(_ index: Int, targetHz: Double, now: Double) {
        selected = index
        self.targetHz = targetHz
        restart(now: now)
    }

    /// A new reference pitch or tuning moves every target, so earlier results no longer hold.
    public mutating func retarget(targets: [Double], selected: Int, now: Double) {
        self.targets = targets
        done = []
        select(selected, targetHz: targets.indices.contains(selected) ? targets[selected] : 0, now: now)
    }

    /// The highest note a string of this tuning can sound when it is as far off as the check still reads it.
    public var highestHz: Double {
        targets.max().map { $0 * pow(2, Self.farthestCents / 1200) } ?? .greatestFiniteMagnitude
    }

    public mutating func setHeadphones(_ on: Bool, now: Double) {
        guard on != headphones else { return }
        headphones = on
        leaking = false
        leakSince = nil
        restart(now: now)
    }

    /// Whether Banjen's tone can really be heard now, its fade-out included; it ends later than `wantsTone`.
    public mutating func setToneSounding(_ on: Bool, now: Double) {
        if toneSounding && !on { quietUntil = now + Self.echoMs }
        toneSounding = on
    }

    /// One microphone reading, recorded `at` and processed `now`.
    public mutating func hear(_ sound: Sound, at: Double, now: Double) {
        guard enabled, !denied else { return }
        if at < lastReading { return }
        let gap = at - lastReading > Self.gapMs
        if gap && started { gaps = gaps.filter { at - $0 < Self.slowMs } + [at] }
        lastReading = at
        started = true
        level = sound.level
        if sound.level > Self.silentLevel { lastSignal = at }
        if deaf && !micOff && now - lastReading < Self.deafMs {
            deaf = false
            // The tone was sounding all along; on speaker, it is the microphone's turn.
            cycleStart = now - Self.toneMs
        }
        if gap || isMuted(at) || isMuted(now) {
            // What sounds when the microphone listens again was not heard to begin.
            plucked = false
            levelCount = 0
            lately = []
            loudness = 0
            ringSince = nil
            faintRun = 0
            if !gap { return }
            // The string may have been turned or plucked meanwhile: what was said of it is not known to hold.
            forgetPitch()
        }
        if confirmed && at - confirmedAt < Self.hapticMs {
            // The string rings on meanwhile: it is read again right after, and its peg may be turned.
            if steady {
                lastHeard = at
                anchorAt = at
            }
            return
        }
        let earlier = pluck
        let loud = notice(sound.level, at: at)
        loudness = min(max(log10(sound.level / room) / 2, 0), 1)
        if alone && hearsOwnTone(sound, at: at) {
            // A string would be read as a blend with the tone. Take turns with it, as on the speaker.
            leaking = true
            cycleStart = now - Self.toneMs
            forgetPitch()
            plucked = false
            return
        }
        if pluck != earlier {
            before = lately
            began = []
            ownMost = []
            grew = []
        }
        lately = (lately + [sound]).suffix(3)
        if plucked {
            for pitch in sound.pitches {
                if (outgrows(pitch, level: sound.level) || isAgain(pitch, level: sound.level))
                    && !began.contains(where: { same($0, pitch.hz) }) {
                    began.append(pitch.hz)
                }
                if pitch.depth <= Self.sureDepth && !hasGrown(pitch.hz) && outgrows(pitch, level: sound.level) {
                    grew.append(pitch.hz)
                }
                if let known = ownMost.firstIndex(where: { same($0.hz, pitch.hz) }) {
                    if pitch.own > ownMost[known].own {
                        ownMost.remove(at: known)
                        ownMost.append(pitch)
                    }
                } else {
                    ownMost.append(pitch)
                }
            }
        }
        let celebrating = confirmed && at - confirmedAt < MatchMoment.restMs
        if plucked && !agreed && loud && at - pluckedAt >= Self.unclearMs && !celebrating {
            suggest(unclear(), at: at)
            // "In tune" was for an earlier pluck. This one could not be read: the screen must not go on
            // as if it had been.
            if confirmed && pluckedAt > confirmedAt {
                confirmed = false
                offSince = nil
            }
        }
        // "In tune" was for a string that was heard to its end. One that rings clearly off now was turned, or plucked
        // again, while the microphone did not hear it or could not read it.
        let unread = !plucked || (!agreed && pluckedAt > confirmedAt && at - pluckedAt >= Self.settleMs)
        // After a gap, or the phone's own buzz, the room is not known yet, and what rings may have been plucked in it
        // and be faint by now.
        let afterGap = (gaps.last.map { at - $0 < Self.afterGapMs } ?? false)
            || at - confirmedAt < Self.hapticMs + Self.afterGapMs
        let off = readsOff(sound, depth: afterGap ? Self.echoDepth : Self.clearDepth)
        ringsOff = confirmed && (afterGap || (unread && loud)) && off ? ringsOff + 1 : 0
        if ringsOff >= Self.steadyReadings {
            // Nor does "right there" hold, until the string is heard anew.
            lastHeard = -.infinity
            confirmed = false
            offSince = nil
        }
        if !plucked && sound.level >= Self.quietLevel && at - lastHeard >= Self.ringAfterMs {
            ringsOn(sound, at: at)
        } else {
            ringSince = nil
        }
        if loud { faintRun = 0 } else { faint(sound, at: at) }
        if selected < 0 && !follow(sound, loud: loud, at: at, now: now) { return }
        if targetHz <= 0 { return }
        guard let note = loud && plucked ? noteFor(sound) : nil else {
            loudSince = sound.level > Self.noiseLevel ? (loudSince ?? at) : nil
            return
        }
        let distance = 1200 * log2(note.hz / targetHz)
        // The moment of "in tune" is not cut short by the next string, plucked early.
        if celebrating && abs(distance) > Self.farCents {
            forgetPitch()
            return
        }
        loudSince = nil
        // One string does not leap: this is a stray reading or, when it stays, another note that starts anew.
        if steady, let last = recent.last, abs(distance - last.cents) > Self.leapCents {
            if !leapt {
                leapt = true
                return
            }
            forgetPitch()
            peak = 0
        }
        leapt = false
        let doubt = doubt(note, level: sound.level)
        let heard = Heard(
            cents: distance,
            at: at,
            doubt: doubt.cents,
            alone: note.own >= Self.ownShare,
            others: doubt.others || (doubt.cents > 0 && isMixed(note, sound)),
            swing: doubt.swing,
            beatHz: doubt.beatHz
        )
        recent = recent.filter { at - $0.at < Self.slopeMs } + [heard]
        owed = !answered
        owedAt = at
        keepPeak(sound.level, at: at)
        if !steady {
            let needed = abs(distance) > Self.farCents ? Self.farReadings : Self.steadyReadings
            let newest = recent.suffix(needed)
            agreed = newest.count == needed
                && newest.map(\.cents).max()! - newest.map(\.cents).min()! <= Self.steadyCents
                && newest.filter(\.alone).count >= needed - 1
            // A string fades from its first moment; a tone that holds its level is no string.
            let falls = sound.level <= min(faded(peak), peak * exp(-(at - peakAt) / Self.slowestMs))
            // By little, twice in a row: one low reading may be the wobble of a tone.
            steady = agreed && falls && (fell || sound.level <= Self.clearlyFaded * peak)
            fell = falls
            if !steady {
                if agreed && at - peakAt >= Self.sustainMs {
                    forgetPitch()
                    plucked = false
                }
                return
            }
            anchor = sound.level
            anchorAt = at
            steadyLevel = sound.level
            fading = false
            // A new note starts where it is, not where the last one was.
            hasCents = false
            if hinted == .pluckAgain { hintUntil = 0 }
        } else if sound.level <= Self.faded * anchor {
            anchor = sound.level
            anchorAt = at
            fading = fading || anchor <= faded(steadyLevel)
        } else if at - anchorAt >= Self.sustainMs {
            // It stopped fading: what is left is a tone, a hum or a voice, not the plucked string.
            forgetPitch()
            plucked = false
            return
        }
        lastHeard = at
        heardAt = now
        followedAt = at
        if selected < 0 { lastOfFollowed = heard }
        // Never keep saying "tighten" to a string that just went sharp.
        let turnedSharp = distance > 0 && hasCents && (cents < -Self.inTuneCents || median() < -Self.inTuneCents)
        if turnedSharp { recent = recent.filter { $0.cents > 0 } }
        raw = median()
        unsure = self.doubt()
        if !hasCents || turnedSharp {
            cents = raw
            hasCents = true
        }
        endedOff = confirmed && pluckedAt > confirmedAt && (Self.exitCents ... Self.farCents).contains(abs(cents))
        hz = note.hz
    }

    /// Whether Banjen's own tone has reached the microphone: for `leakMs` a tone at its pitch has held its level.
    private mutating func hearsOwnTone(_ sound: Sound, at: Double) -> Bool {
        let target = targetHz
        let tone = toneSounding && selected >= 0 && sound.level >= Self.quietLevel
            && sound.pitches.contains { abs(1200 * log2($0.hz / target)) <= Self.leakCents }
        guard tone, let since = leakSince, sound.level >= Self.leakHeld * leakHigh else {
            leakSince = tone ? at : nil
            leakHigh = sound.level
            leakRises = true
            return false
        }
        leakRises = leakRises && sound.level > leakHigh
        leakHigh = max(leakHigh, sound.level)
        return at - since >= (leakRises ? Self.riseMs : Self.leakMs)
    }

    private mutating func suggest(_ what: MicHint, at: Double) {
        hinted = what
        hintUntil = at + Self.hintMs
        owed = false
    }

    /// Whether `sound` is clearly the active string, but no longer in tune.
    private func readsOff(_ sound: Sound, depth: Double) -> Bool {
        targetHz > 0 && notes(sound).contains {
            $0.depth <= depth
                && (Self.exitCents ... Self.farCents).contains(abs(1200 * log2($0.hz / targetHz)))
        }
    }

    /// Whether another string rang just before the pluck, and not only the room.
    private var strings: Bool { before.contains { $0.pitches.contains { $0.depth <= Self.clearDepth } } }

    /// Why a pluck gave no note: too quiet over what sounded already, or simply not clear.
    private func unclear() -> MicHint {
        if loudest >= Self.faintPeak * max(floor, Self.quietLevel / Self.overRoom) { return .pluckAgain }
        return strings ? .restOthers : .comeCloser
    }

    /// Whether `hz` can be the string that is being tuned: near the active one, or else near any.
    private func isNearString(_ hz: Double) -> Bool {
        if active >= 0 { return abs(1200 * log2(hz / targetHz)) <= Self.farthestCents }
        return targets.contains { abs(1200 * log2(hz / $0)) <= Self.farCents }
    }

    /// A string that rang before the microphone listened: its pluck was not heard, so the player is asked for another.
    private mutating func ringsOn(_ sound: Sound, at: Double) {
        if !notes(sound).contains(where: { $0.depth <= Self.clearDepth && isNearString($0.hz) }) {
            ringSince = nil
        } else if let since = ringSince {
            let low = sound.level <= Self.ringFaded * ringLevel
            let fades = low && sound.level <= ringLevel * exp(-(at - since) / Self.slowestMs)
            ringFades = fades ? ringFades + 1 : 0
            if at - since >= Self.ringMs && low { suggest(.pluckAgain, at: at) }
        } else {
            ringSince = at
            ringLevel = sound.level
            ringFades = 0
        }
    }

    /// Counts the plucks that are too quiet to read.
    private mutating func faint(_ sound: Sound, at: Double) {
        let nearest = sound.pitches.filter { isNearString($0.hz) }.min { $0.depth < $1.depth }
        guard let nearest, at - faintAt <= Self.faintPluckMs else {
            faintRun = 0
            return
        }
        let pitch = 1200 * log2(nearest.hz)
        faintRun = faintRun > 0 && abs(pitch - faintPitch) <= Self.steadyCents ? faintRun + 1 : 1
        faintPitch = pitch
        if faintRun != Self.faintReadings { return }
        faints = faints.filter { at - $0 < Self.faintMs } + [at]
        if faints.count >= 2 { suggest(.comeCloser, at: at) }
    }

    /// The level a sound that was as loud as `from` has to fall to before it counts as fading.
    private func faded(_ from: Double) -> Double { from * min(Self.faded, 1 - Self.swing * floor / from) }

    /// Keeps the peak of the note. A tone that only wobbles does not begin again with each new high.
    private mutating func keepPeak(_ level: Double, at: Double) {
        if peak == 0 || level > Self.peakRise * peakLevel {
            peakLevel = level
            peakAt = at
        }
        peak = max(peak, level)
    }

    /// Keeps track of how loud the room is and whether a pluck just began.
    /// Returns whether this reading is loud enough to be a string.
    private mutating func notice(_ level: Double, at: Double) -> Bool {
        let before = levelCount < levels.count ? Double.greatestFiniteMagnitude : levels.min()!
        let last = levelCount == 0 ? 0 : levels[(levelCount - 1) % levels.count]
        let average = ringing.squareRoot()
        ringing = levelCount == 0
            ? level * level
            : ringing + (level * level - ringing) * (1 - exp(-(at - levelAt) / Self.ringingMs))
        levelAt = at
        levels[levelCount % levels.count] = level
        levelCount += 1
        // Two sounds at almost one pitch cancel for a moment, again and again: the room is no quieter for that.
        // And no louder for a string that sounds in it: else a player who never pauses would drown in their own notes.
        let quietest = Self.quietLevel / Self.overRoom
        room = max(min(ringing.squareRoot(), plucked ? room : room * Self.roomGrowth), quietest)
        // So high above the last moment, and above any swing of two tones that beat: what rang until now was no room.
        if level > Self.overRoom * before && level > Self.overSwing * room { room = max(min(room, before), quietest) }
        let loud = level >= Self.quietLevel && level >= Self.overRoom * room
        if !loud && level > Self.pluckRise * before { faintAt = at }
        if loud && level > Self.pluckRise * before {
            if !plucked || at - pluckedAt > Self.attackMs {
                if steady && !recent.isEmpty && !recent.contains(where: { $0.beatHz > 0 }) {
                    // With a tone at its pitch from before, that tone may be what rang until now.
                    rangHz = hz
                } else if ringSince != nil && ringFades >= Self.fadeReadings {
                    rangHz = lately.last?.hz ?? 0
                } else {
                    rangHz = 0
                }
                floor = before
                rang = max(before, average)
                pluck += 1
            }
            plucked = true
            pluckedAt = at
            peak = 0
            loudest = level
            agreed = false
            steady = false
            fell = false
            fading = false
            answered = false
            owed = false
            open = .none
            recent = []
        } else if level < Self.collapse * last {
            // Gone at once: a knock, or a hand on the string.
            forgetPitch()
            plucked = false
        }
        loudest = max(loudest, level)
        return loud
    }

    /// The notes `sound` can be. A note also repeats at two and three times its period, so a pitch with a
    /// multiple that repeats well is not a note of its own: plucking the high D must not be read as the low D,
    /// also not while the low D still rings under it. The higher note is then as clear as the two together.
    private func notes(_ sound: Sound) -> [Note] {
        let read = sound.pitches.isEmpty && sound.hz > 0 ? [Pitch(hz: sound.hz, depth: 0)] : sound.pitches
        let pitches = read.sorted { $0.hz < $1.hz }
        var depth = pitches.map(\.depth)
        var echo = [Bool](repeating: false, count: pitches.count)
        var doubted = echo
        var under = [Double](repeating: 0, count: pitches.count)
        for low in pitches.indices {
            for high in pitches.indices.dropFirst(low + 1) {
                let times = pitches[high].hz / pitches[low].hz
                if times < 1.5 || abs(times - times.rounded()) >= 0.03 * times { continue }
                let lower = pitches[low]
                // A note that no string can reach and that does not repeat well is only an overtone of the lower one.
                if pitches[high].hz > highestHz && pitches[high].depth > max(Self.sureDepth, 2 * lower.depth) { continue }
                let clearer = lower.depth < pitches[high].depth - max(Self.ownShare, lower.depth)
                // The noise of the attack can pass for overtones of a low string. When the low string only rings on
                // from before the pluck, no more of the sound is its own than was then.
                let grown = hasGrown(lower.hz) || outgrows(lower, level: sound.level)
                if clearer && grown && lower.own >= max(Self.ownShare, lower.depth) { under[high] = lower.hz }
                // A low string plucked under its ringing octave has overtones of its own that grew with the pluck.
                let itself = grown && lower.own >= Self.ownShare && lower.own >= Self.ownOverDepth * lower.depth
                    && began.contains { same($0, lower.hz) }
                if pitches[high].depth <= Self.echoDepth && !itself {
                    echo[low] = true
                    depth[high] = min(depth[high], depth[low])
                } else {
                    doubted[low] = true
                }
            }
        }
        // Nearly all of the sound repeats with another note: this one is only what the overtones of that note suggest.
        let absent = pitches.map { one in
            one.depth > Self.sureDepth && pitches.contains { all in
                let times = one.hz / all.hz
                return all.depth < Self.ownShare / 2
                    && (times < 1 / 1.03 || abs(times - times.rounded()) >= 0.03 * times)
            }
        }
        return pitches.indices.filter { !echo[$0] && !absent[$0] }.map {
            Note(
                hz: pitches[$0].hz, depth: depth[$0], own: pitches[$0].own, doubted: doubted[$0],
                sharpness: pitches[$0].sharpness, soft: pitches[$0].soft, under: under[$0]
            )
        }
    }

    private func hasGrown(_ hz: Double) -> Bool { grew.filter { same($0, hz) }.count >= Self.grownReadings }

    /// Whether clearly more of a sound this loud is `pitch`'s own than was before the pluck.
    private func outgrows(_ pitch: Pitch, level: Double) -> Bool {
        let earlier = before.map { old in
            old.pitches.filter { same($0.hz, pitch.hz) }.map { $0.own * old.level * old.level }.max() ?? 0
        }.max() ?? 0
        return pitch.own * level * level > Self.began * earlier
    }

    /// Whether `pitch` is the string that sounded before the pluck, plucked again: turned to clearly another pitch, or
    /// heard to fade until then. It is as clean as before and as much of the sound is its own: under another string,
    /// an octave above it for one, neither would hold. And it is no quieter than it was: else it only comes out again
    /// from under a string that is gone.
    private func isAgain(_ pitch: Pitch, level: Double) -> Bool {
        if pitch.depth > Self.sureDepth || before.contains(where: { level < $0.level }) { return false }
        let old = before
            .compactMap { sound in
                sound.pitches.filter { same($0.hz, pitch.hz) && $0.depth <= Self.sureDepth }.min { $0.depth < $1.depth }
            }
            .filter { pitch.own >= Self.ownAgain * $0.own }
        return old.contains { abs(1200 * log2(pitch.hz / $0.hz)) >= Self.movedCents }
            || (!old.isEmpty && wasRinging(pitch.hz))
    }

    /// Whether the string that was heard to fade before the pluck is the one that sounds at `hz`.
    private func wasRinging(_ hz: Double) -> Bool {
        rangHz > 0 && abs(1200 * log2(hz / rangHz)) <= Self.sameCents
    }

    private func same(_ a: Double, _ b: Double) -> Bool { abs(a / b - 1) < 0.03 }

    /// The way to read `sound` that lies within reach of `target`, if the sound is that note.
    private func noteNear(_ target: Double, _ sound: Sound) -> Note? {
        notes(sound)
            .filter { $0.depth <= Self.clearDepth && abs(1200 * log2($0.hz / target)) <= Self.farthestCents }
            // What sounded like this before the pluck is not what was plucked.
            .filter { note in
                isOwn(note) && began.contains { same($0, note.hz) } && !isMasked(note, sound)
            }
            // A lower note that came with the pluck and repeats better: this one may be only its overtones.
            .filter { note in note.under <= 0 || !began.contains { same($0, note.under) } }
            .min { $0.depth < $1.depth }
    }

    /// Whether `note` may be the string that rang before, with the string an octave above it plucked: that one takes
    /// most of the sound, and the two repeat together at a pitch that is neither's.
    private func isMasked(_ note: Note, _ sound: Sound) -> Bool {
        sound.pitches.contains { $0.hz > 1.5 * note.hz && $0.own >= Self.maskOwn } && before.contains { old in
            old.pitches.contains {
                $0.depth <= Self.sureDepth && $0.own > Self.masked * note.own
                    && abs(1200 * log2($0.hz / note.hz)) <= Self.maskCents
            }
        }
    }

    /// Whether `note` has overtones that are only its own, more of them than noise alone leaves there. Without
    /// them it can be two other strings that only together repeat at its pitch, with this string silent.
    private func isOwn(_ note: Note) -> Bool {
        let most = ownMost.first { same($0.hz, note.hz) }?.own ?? 0
        return note.own >= max(Self.ownShare, note.depth) && note.own >= min(Self.ownPlenty, Self.ownKept * most)
    }

    /// Whether other notes sound along with `note`: then a longer period repeats much better than the note's own.
    /// For one string in a noisy room it repeats about as well.
    private func isMixed(_ note: Note, _ sound: Sound) -> Bool {
        guard let own = sound.pitches.min(by: { abs($0.hz - note.hz) < abs($1.hz - note.hz) })?.depth else { return false }
        return sound.pitches.contains {
            $0.hz < Self.mixedBelow * note.hz && $0.depth < Self.mixedDepth * own - Self.mixedLess
        }
    }

    /// The note of `sound` to judge the string by: one within reach of the string or else, for a selected
    /// string, a clean one anywhere. Far from the string it must not be open to doubt: with two strings
    /// sounding, what repeats best can be a period of both, an octave or more below either.
    private func noteFor(_ sound: Sound) -> Note? {
        guard let note = noteNear(targetHz, sound) ?? (selected >= 0 ? clean(sound) : nil) else { return nil }
        if (note.doubted || note.under > 0) && abs(1200 * log2(note.hz / targetHz)) > Self.farCents { return nil }
        return hidesActive(note, sound) ? nil : note
    }

    /// Whether `note`, far from the active string, is clear only together with a lower note that is right at that
    /// string and has overtones of its own: which of the two was plucked cannot be told.
    private func hidesActive(_ note: Note, _ sound: Sound) -> Bool {
        func isActive(_ hz: Double) -> Bool { abs(1200 * log2(hz / targetHz)) <= Self.farCents }
        return !isActive(note.hz)
            && sound.pitches.contains { $0.hz == note.hz && $0.depth > Self.sureDepth }
            && sound.pitches.contains { isActive($0.hz) && $0.depth <= Self.sureDepth && $0.own >= Self.ownShare / 2 }
    }

    /// A note that is beyond doubt a string: it repeats well, has overtones of its own and began with the pluck.
    private func clean(_ sound: Sound) -> Note? {
        notes(sound)
            .filter { note in note.depth <= Self.sureDepth && isOwn(note) && began.contains { same($0, note.hz) } }
            .min { $0.depth < $1.depth }
    }

    /// With no string selected, finds the one being plucked. Returns whether this reading belongs to it.
    private mutating func follow(_ sound: Sound, loud: Bool, at: Double, now: Double) -> Bool {
        if !loud || !plucked { return followed >= 0 }
        if let last = lastOfFollowed, at - last.at < Self.followMs, let same = noteNear(targetHz, sound),
           abs(1200 * log2(same.hz / targetHz) - last.cents) < Self.leapCents {
            strangers = []
            return true
        }
        // Which string it is must be beyond doubt: only a clean note close to a string moves the screen to it.
        guard let note = clean(sound) else { return followed >= 0 && sound.hz <= 0 }
        keepPeak(sound.level, at: at)
        let pitch = 1200 * log2(note.hz)
        let alike = strangers.last.map { at - $0.at < Self.silenceMs && abs(pitch - $0.cents) < Self.followCents } ?? false
        let doubt = doubt(note, level: sound.level)
        strangers = (alike ? strangers : [])
            + [Heard(cents: pitch, at: at, doubt: doubt.cents, swing: doubt.swing, beatHz: doubt.beatHz)]
        owed = true
        owedAt = at
        if strangers.count < Self.followReadings { return false }

        let distances = targets.map { abs(pitch - 1200 * log2($0)) }
        guard let nearest = distances.indices.min(by: { distances[$0] < distances[$1] }), distances[nearest] <= Self.farCents
        else {
            // A clear note, but of no string in particular.
            suggest(.tapString, at: at)
            return false
        }
        if nearest != followed {
            // A string that was not plucked is not the one being tuned: the last ring of an earlier string
            // must not take the screen back once the plucked one has faded.
            if followed >= 0 && pluck == followedPluck { return false }
            let earlier = strangers
            let highest = peak
            restart(now: now)
            followed = nearest
            targetHz = targets[nearest]
            // The readings that named the string are its first readings.
            recent = earlier.dropLast().map(fromTarget)
            peak = highest
            plucked = true
            pluckedAt = at
        } else {
            // The same string, turned far since its last note: its readings go on from here.
            recent = strangers.dropLast().map(fromTarget)
            lastOfFollowed = strangers.last.map(fromTarget)
        }
        followedPluck = pluck
        followedAt = at
        strangers = []
        return true
    }

    /// A reading whose cents are from 1 Hz, as one of the active string.
    private func fromTarget(_ it: Heard) -> Heard {
        Heard(cents: it.cents - 1200 * log2(targetHz), at: it.at, doubt: it.doubt, swing: it.swing, beatHz: it.beatHz)
    }

    private mutating func unfollow() {
        followed = -1
        lastOfFollowed = nil
        strangers = []
        if selected < 0 { targetHz = 0 }
    }

    private func median() -> Double { recent.map(\.cents).sorted()[recent.count / 2] }

    /// How far off the readings can be beyond the usual: the middle one of theirs. A tone that beats with the
    /// note makes the readings sway around the note's pitch, once for each beat: readings that have stayed
    /// together through a whole beat are no farther off than they are apart.
    private func doubt() -> Double {
        let plain = recent.map(\.doubt).sorted()[recent.count / 2]
        let swing = recent.map(\.swing).sorted()[recent.count / 2]
        if swing <= Self.freeDoubt { return plain }
        // The tone from before the pluck may be all that is left.
        if swing >= Self.farthestCents { return Self.farthestCents }
        let first = recent.first!
        let last = recent.last!
        let apart = recent.map(\.cents).max()! - recent.map(\.cents).min()!
        let beats = last.beatHz * (last.at - first.at) / 1000
        let seen: Double
        if beats >= 1 {
            seen = apart
        } else if beats > 0 {
            seen = 2 * apart / (1 - cos(Double.pi * beats))
        } else {
            seen = Self.farthestCents
        }
        return max(plain, min(swing, seen) - Self.freeDoubt)
    }

    /// How far off a reading of `note` can be beyond the usual, and whether that is for what rang before the pluck.
    private func doubt(_ note: Note, level: Double) -> Doubt {
        if note.sharpness <= 0 { return Doubt(cents: Self.farthestCents, others: false) }
        var cents = Self.newDoubt * note.soft / note.sharpness
        // What rang before is another string when it had a pitch; else it is the room.
        let others = floorOfOthers(note)
        if level <= others { return Doubt(cents: Self.farthestCents, others: strings) }
        // What rang before the pluck and still does pulls the reading towards its own overtones.
        let ring = Self.oldDoubt * others * others / (level * level - others * others) / note.sharpness
        let ringing = strings && ring > cents && ring > Self.freeDoubt
        cents = max(cents, ring)
        if note.doubted { cents = max(cents, Self.doubtedCents + Self.freeDoubt) }
        // A tone at almost the note's pitch, as loud as what the old sound had at that pitch alone. Whether it
        // still sounds is not known: the same string plucked again has ended it, another string has not.
        // If it does, the two beat, and the reading swings by the tone's share of the distance between them.
        let same = before.flatMap(\.pitches)
            .filter { abs(1200 * log2(note.hz / $0.hz)) <= Self.sameCents }
            .min { $0.depth < $1.depth }
        var swing = 0.0
        var beat = 0.0
        if let same, !wasRinging(note.hz) {
            let tone = max(floor, rang) * min(1, same.own).squareRoot()
            let share = level > tone ? tone / (level - tone) : 1
            let apart = abs(1200 * log2(note.hz / same.hz))
            swing = share < 1 ? share / (1 - share) * apart : Self.farthestCents
            // Over a whole beat it still draws the reading towards itself, by its share of the energy.
            cents = max(cents, min(1, tone * tone / (level * level)) * apart)
            beat = abs(note.hz - same.hz)
        }
        return Doubt(cents: max(cents - Self.freeDoubt, 0), others: ringing, swing: swing, beatHz: beat)
    }

    /// How loud everything but the string of `note` was before the pluck. When that string alone was ringing, that
    /// is only what did not repeat with it: the pluck ended the rest.
    private func floorOfOthers(_ note: Note) -> Double {
        guard let old = before.last, let own = old.pitches.first(where: { $0.hz == old.hz }) else { return floor }
        if own.depth > Self.sureDepth || abs(1200 * log2(note.hz / own.hz)) > Self.sameCents { return floor }
        return floor * own.depth.squareRoot()
    }

    /// Advances to `now`. Returns true on the one tick that confirms a string.
    @discardableResult
    public mutating func tick(now: Double, reducedMotion: Bool = false) -> Bool {
        guard enabled else { return false }
        let dt = min(max(now - (lastTick ?? now), 0), Self.tickMs)
        lastTick = now

        let sounding = hasCents && now - lastHeard < Self.silenceMs
        if sounding {
            cents += (raw - cents) * (1 - exp(-dt / Self.smoothingMs))
        } else if steady {
            forgetPitch()
        } else if hasCents {
            // The note is over, but the readings of a pluck that is just beginning stay.
            hasCents = false
            hz = 0
        }

        // A pluck that has just begun may be that string again: it gets its time to become a note.
        if followed >= 0 && now - followedAt >= Self.followMs + (plucked ? Self.pluckMs : 0) { restart(now: now) }
        // A knock is a pluck that no string followed.
        if plucked && !sounding && now - max(pluckedAt, lastHeard) >= Self.pluckMs { plucked = false }

        if sounding && active >= 0 && !denied {
            advice = advise(now: now)
        } else {
            advice = nil
            surelyInTune = false
            // The note ended and doubt kept it without advice: say what would help.
            if open != .none { suggest(open, at: now) }
            open = .none
            // A string was heard, but not long or clearly enough to say anything about it: say that.
            if owed && now - owedAt >= Self.unclearMs { suggest(unclear(), at: now) }
        }
        let justConfirmed = judge(now: now, dt: dt, sounding: sounding)
        if micOff || now - lastReading >= (started ? Self.deafMs : Self.startMs) { deaf = true }
        if deaf || now - lastReading >= Self.silenceMs { loudness = 0 }
        // A dead microphone confirms nothing: "in tune" must not stay on screen over it.
        if deaf && confirmed {
            confirmed = false
            offSince = nil
        }

        // On speaker, never talk over a string that is sounding: its player is turning the peg right now.
        if confirmed || sounding {
            cycleStart = now - Self.toneMs - Self.echoMs
        }
        wantsTone = selected >= 0 && (denied || deaf || alone || cyclePosition(now) < Self.toneMs)
        paused = isMuted(now)
        phase = currentPhase(now: now, sounding: sounding)
        hint = currentHint(now: now, sounding: sounding)
        advanceVisuals(now: now, dt: dt, sounding: sounding, reducedMotion: reducedMotion)
        return justConfirmed
    }

    /// How far the string may still fall. A plucked string starts sharp and settles within a moment,
    /// so only a pitch that stands still, or one that is too low already, says where the string is.
    private func stillFalling() -> Double {
        guard let first = recent.first, let last = recent.last, recent.count >= Self.slopeReadings,
              last.at - first.at >= Self.slopeMs / 4
        else { return Self.glideCents }
        // The middle one of the slopes between every two readings: one stray reading doesn't move it.
        var slopes: [Double] = []
        for i in recent.indices {
            for j in recent.indices.dropFirst(i + 1) {
                slopes.append((recent[j].cents - recent[i].cents) / (recent[j].at - recent[i].at))
            }
        }
        slopes.sort()
        return min(max(-slopes[slopes.count / 2] * Self.settleMs, 0), Self.glideCents)
    }

    /// What the readings say, or nil while they leave it open and the advice on screen can't stay.
    private mutating func advise(now: Double) -> MicCheckPhase? {
        lowest = cents - stillFalling()
        surelyInTune = false
        // One stray reading can end the advice on screen; only readings that agree for a moment start another.
        // Right after a new pluck, `cents` is still the last note's.
        let settled = steady && recent.count >= Self.slopeReadings
            && recent.last!.at - recent.first!.at >= Self.settledMs
        let low = cents < -Self.closeCents ? MicCheckPhase.flat : .closeFlat
        let high = cents > Self.closeCents ? MicCheckPhase.sharp : .closeSharp
        // Said only where it stays true however far off the readings are.
        let decided: MicCheckPhase?
        if !settled {
            decided = nil
        } else if cents + unsure < -Self.farCents || lowest - unsure > Self.farCents {
            decided = farther()
        } else if cents - unsure < -Self.farCents || cents + unsure > Self.farCents {
            // It may be far: no word for the peg.
            decided = nil
        } else if cents + unsure < -Self.inTuneCents {
            decided = low
        } else if lowest - unsure > Self.inTuneCents {
            decided = high
        } else if lowest - unsure >= -Self.inTuneCents && cents + unsure <= Self.inTuneCents {
            decided = .hold
        } else {
            decided = nil
        }
        if let decided {
            decidedAt = now
            answered = true
            owed = false
            open = .none
            // The time counts only once the note has faded as a string does.
            // After a stall of the app the last readings are old: the string may have been turned since.
            surelyInTune = decided == .hold && fading && now - heardAt <= Self.gapMs
            return decided
        }
        if settled && unsure > 0 && !answered {
            // Open for the doubt alone: that has a reason the player can do something about.
            if open == .none { openSince = now }
            let others = recent.filter { $0.others || $0.swing > $0.doubt + Self.freeDoubt }.count * 2 > recent.count
            open = others ? .restOthers : unclear()
            if now - openSince >= Self.restMs { suggest(open, at: now) }
        }
        // Still open: the string may yet fall, or the room is too loud to be sure. What the screen says stays
        // for a moment while the readings still lean that way; then it is better to say nothing.
        if now - decidedAt > Self.undecidedMs { return nil }
        switch advice {
        case .flat, .closeFlat: return cents < -Self.inTuneCents && cents >= -Self.farCents ? low : nil
        case .sharp, .closeSharp: return cents > Self.inTuneCents && cents <= Self.farCents ? high : nil
        case .hold: return abs(cents) <= Self.inTuneCents ? .hold : nil
        case .far: return abs(cents) > Self.farCents ? .far : nil
        default: return nil
        }
    }

    /// A note far from the string. With no string selected there is no telling whose it is.
    private mutating func farther() -> MicCheckPhase? {
        if selected >= 0 { return .far }
        suggest(.tapString, at: lastHeard)
        return nil
    }

    private mutating func judge(now: Double, dt: Double, sounding: Bool) -> Bool {
        if denied || active < 0 {
            held = 0
            return false
        }
        // A note far from the string may be another string: it earns no "in tune", and it takes none away.
        let far = sounding && advice == .far
        let near = sounding && abs(cents) <= Self.farCents
        let off = near && (cents < -Self.inTuneCents || lowest > Self.inTuneCents)
        if confirmed {
            if far {
                // The mark of the string stays; the words on screen are for what sounds now.
                confirmed = false
                offSince = nil
                return false
            }
            if !sounding && endedOff {
                confirmed = false
                offSince = nil
                return false
            }
            if !near || (cents >= -Self.exitCents && lowest <= Self.exitCents) {
                offSince = nil
                return false
            }
            let since = offSince ?? now
            offSince = since
            if now - since >= Self.exitMs {
                confirmed = false
                done.remove(active)
                offSince = nil
            }
            return false
        }
        if off || far || now - heldAt > Self.keepHoldMs {
            held = 0
            if off && sure { done.remove(active) }
        }
        if !surelyInTune { return false }
        if held == 0 || abs(cents - heldFrom) > Self.stillCents {
            held = 0
            heldFrom = cents
        }
        held += dt
        heldAt = now
        if held < Self.holdMs { return false }
        // The newest reading may be of another pluck already.
        guard !leapt, let last = recent.last, abs(last.cents) <= Self.exitCents else { return false }
        confirmed = true
        endedOff = false
        confirmedAt = now
        held = 0
        done.insert(active)
        return true
    }

    private func currentPhase(now: Double, sounding: Bool) -> MicCheckPhase {
        if denied { return .denied }
        if deaf { return .unavailable }
        if confirmed { return .inTune }
        if active < 0 { return .idle }
        if isMuted(now) { return .tone }
        if !sounding {
            if let loudSince, now - loudSince >= Self.noisyMs { return .noisy }
            return .waiting
        }
        return advice ?? .waiting
    }

    private func currentHint(now: Double, sounding: Bool) -> MicHint {
        if denied { return .none }
        if deaf { return micOff ? .silenced : .noSound }
        if confirmed || paused { return .none }
        if sounding, let advice { return advice != .hold && advice != .far && !sure && selected < 0 ? .tapString : .none }
        if started && now - lastSignal >= Self.silentMs { return .silenced }
        // In-tune time was earned, but the note ended before it was enough.
        if !sounding && held > 0 && now - heldAt <= Self.keepHoldMs { return .pluckAgain }
        if now < hintUntil { return hinted }
        if gaps.count >= Self.slowGaps && now - gaps.last! < Self.slowMs { return .tooSlow }
        return .none
    }

    private mutating func advanceVisuals(now: Double, dt: Double, sounding: Bool, reducedMotion: Bool) {
        func ease(_ from: Double, _ to: Double, _ ms: Double) -> Double {
            reducedMotion ? to : from + (to - from) * (1 - exp(-dt / ms))
        }
        let holding = phase == .hold
        moment = !confirmed ? -1 : reducedMotion ? MatchMoment.restMs : now - confirmedAt
        // Up at once, down slowly, as the needle of a level meter.
        meter = ease(meter, loudness, loudness > meter ? 30 : 250)
        yours = ease(yours, sounding ? 1 : 0, 110)
        gather = ease(gather, holding ? 1 : 0, holding ? 150 : 110)
        if sounding { beat += MatchMoment.beatHz(targetHz: targetHz, cents: cents) * dt / 1000 }
    }

    private func cyclePosition(_ now: Double) -> Double {
        (now - cycleStart).truncatingRemainder(dividingBy: Self.toneMs + Self.listenMs)
    }

    /// On speaker the microphone would hear Banjen's own tone, so the two take turns.
    private func isMuted(_ now: Double) -> Bool {
        !alone && (wantsTone || toneSounding || now < quietUntil)
    }

    private mutating func restart(now: Double) {
        cycleStart = now
        confirmed = false
        held = 0
        offSince = nil
        loudSince = nil
        advice = nil
        hintUntil = 0
        answered = false
        owed = false
        open = .none
        ringSince = nil
        yours = 0
        gather = 0
        moment = -1
        forgetPitch()
        plucked = false
        unfollow()
    }

    private mutating func forgetPitch() {
        recent = []
        agreed = false
        steady = false
        fell = false
        fading = false
        hasCents = false
        lastHeard = -.infinity
        hz = 0
    }
}
