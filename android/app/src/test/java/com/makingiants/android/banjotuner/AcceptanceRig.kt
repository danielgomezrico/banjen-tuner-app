package com.makingiants.android.banjotuner

import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.sin

/** How the phone, its microphone and the app are set up while a scene plays. Times in milliseconds. */
internal class RigSetup(
    val targets: List<Double>,
    /** The string that was tapped, -1 for none. */
    val selected: Int = -1,
    val headphones: Boolean = true,
    /** From the sound to the app: the phone's own delay. */
    val inputLatencyMs: Double = 20.0,
    val tickMs: Double = 1000.0 / 60,
    /** Level of the app's own tone at the microphone, 0 when it does not get there. */
    val leak: Double = 0.0,
    val outputLatencyMs: Double = 80.0,
    /** How long the room rings after the tone (60 dB), and how loud against the direct sound of the speaker. */
    val roomMs: Double = 300.0,
    val roomShare: Double = 0.05,
    /** The phone hands over its sound only every so many milliseconds, 0 for at once. */
    val burstMs: Double = 0.0,
    /** From when to when the listening gets no turn at all. */
    val stallFromMs: Double = 0.0,
    val stallToMs: Double = 0.0,
    /** False where a pluck may fall into the app's own tone or a stall, so not hearing it is no fault. */
    val expectHeard: Boolean = true,
    /** The scene is one where the screen owes a reason for giving no advice: one of these hints, by this time. */
    val expectHint: Set<MicHint> = emptySet(),
    val expectHintByMs: Double = 0.0,
)

/** What the screen shows at one tick, [t] milliseconds into the scene. */
internal data class Shown(
    val t: Double,
    val phase: MicCheckPhase,
    val cents: Double = 0.0,
    val sure: Boolean = true,
    /** The string it is about, -1 for none. */
    val active: Int = -1,
    /** True on the one tick that declares a string in tune. */
    val confirms: Boolean = false,
    val wantsTone: Boolean = false,
    val hint: MicHint = MicHint.NONE,
)

/** Whoever turns sound into what the screen shows: the app, or in the oracle's own tests someone who is wrong on purpose. */
internal interface Adviser {
    /** Samples in one reading. */
    val frameSize: Int

    fun toneSounds(
        on: Boolean,
        now: Double,
    )

    /** One reading; its last sample reached the app [at]. */
    fun hear(
        frame: FloatArray,
        at: Double,
        now: Double,
    )

    fun tick(now: Double): Shown
}

/** The app: the real pitch detector and the real advice logic, set up as TunerController does. */
internal class AppAdviser(
    sampleRate: Int,
    setup: RigSetup,
) : Adviser {
    private val detector = PitchDetector(sampleRate)
    private val check = MicCheck()

    init {
        check.retarget(setup.targets, setup.selected, UPTIME_MS)
        detector.highestHz = check.highestHz
        check.setHeadphones(setup.headphones, UPTIME_MS)
        check.turnOn(UPTIME_MS)
    }

    override val frameSize = detector.frameSize

    override fun toneSounds(
        on: Boolean,
        now: Double,
    ) = check.setToneSounding(on, UPTIME_MS + now)

    override fun hear(
        frame: FloatArray,
        at: Double,
        now: Double,
    ) = check.hear(detector.listen(frame), UPTIME_MS + at, UPTIME_MS + now)

    override fun tick(now: Double): Shown {
        val confirms = check.tick(UPTIME_MS + now)
        return Shown(now, check.phase, check.cents, check.sure, check.active, confirms, check.wantsTone, check.hint)
    }

    private companion object {
        /** The clock of a phone does not start with the app. */
        const val UPTIME_MS = 36_000_000.0
    }
}

/**
 * Plays a recording to an adviser on simulated time, as MicCapture and TunerController would: a reading every
 * [MicCapture.HOP] samples, handed over in order at the screen tick after it arrived. No thread, no clock, so
 * a scene gives the same result on every machine.
 */
internal object AcceptanceRig {
    fun play(
        samples: FloatArray,
        sampleRate: Int,
        setup: RigSetup,
        adviser: Adviser,
    ): List<Shown> {
        val mic = samples.copyOf()
        val shown = ArrayList<Shown>()
        val frame = FloatArray(adviser.frameSize)
        val tone = if (setup.leak > 0 && setup.selected >= 0) OwnTone(mic, sampleRate, setup) else null
        val end = mic.size * 1000.0 / sampleRate
        var next = frame.size
        var t = 0.0

        fun arrival(last: Int) = last * 1000.0 / sampleRate + setup.inputLatencyMs

        while (t < end) {
            if (tone != null) {
                tone.playedUntil(t)
                adviser.toneSounds(tone.canBeHeard(t), t)
            }
            if (next <= mic.size && t >= setup.stallToMs && t - arrival(next) > MicCapture.LATE_MS) {
                // Too far behind: MicCapture leaves the backlog and goes on with the sound of now.
                while (next + MicCapture.HOP <= mic.size && arrival(next + MicCapture.HOP) <= t) next += MicCapture.HOP
            }
            while (next <= mic.size && handedOver(arrival(next), setup) <= t) {
                tone?.reachesMicrophone(next)
                mic.copyInto(frame, 0, next - frame.size, next)
                adviser.hear(frame, arrival(next), t)
                next += MicCapture.HOP
            }
            val now = adviser.tick(t)
            shown += now
            tone?.wanted(now.wantsTone, t)
            t += setup.tickMs
        }
        return shown
    }

    /** When a reading that arrived [at] gets to the app: with its burst, and not during a stall. */
    private fun handedOver(
        at: Double,
        setup: RigSetup,
    ): Double {
        val burst = if (setup.burstMs > 0) ceil(at / setup.burstMs) * setup.burstMs else at
        return if (burst >= setup.stallFromMs && burst < setup.stallToMs) setup.stallToMs else burst
    }

    /**
     * The app's own tone on its way back into the microphone: it plays when the app asks for it, fades as
     * ToneGenerator does, gets out of the speaker late, and rings on in the room.
     */
    private class OwnTone(
        private val mic: FloatArray,
        private val sampleRate: Int,
        private val setup: RigSetup,
    ) {
        private val hz = setup.targets[setup.selected]
        private val volume = FloatArray(mic.size + 1)
        private val delay = (setup.outputLatencyMs * sampleRate / 1000).toInt()
        private val roomDecay = exp(-6.9 / (setup.roomMs / 1000 * sampleRate))
        private var on = false
        private var fadesUntil = 0.0
        private var now = 0.0
        private var played = 0
        private var heard = 0
        private var room = 0.0

        fun wanted(
            wanted: Boolean,
            t: Double,
        ) {
            if (on && !wanted) fadesUntil = t + FADED_MS
            on = wanted
        }

        fun canBeHeard(t: Double) = on || t < fadesUntil

        fun playedUntil(t: Double) {
            val upTo = minOf(mic.size, (t * sampleRate / 1000).toInt())
            val step = 1.0 / (FADE_SECONDS * sampleRate)
            while (played < upTo) {
                now = if (on) minOf(1.0, now + step) else maxOf(0.0, now - step)
                volume[played++] = now.toFloat()
            }
        }

        fun reachesMicrophone(until: Int) {
            while (heard < until) {
                val from = heard - delay
                val direct = if (from >= 0) volume[from].toDouble() else 0.0
                // The room fills up while the tone sounds and empties after it.
                room = room * roomDecay + direct * (1 - roomDecay)
                val phase = 2 * PI * hz * heard / sampleRate
                mic[heard] += (setup.leak * (direct * sin(phase) + setup.roomShare * room * sin(phase + 1.3))).toFloat()
                heard++
            }
        }

        private companion object {
            const val FADE_SECONDS = 0.2

            /** For so long after its end the app still counts the tone as sounding. */
            const val FADED_MS = 500.0
        }
    }
}
