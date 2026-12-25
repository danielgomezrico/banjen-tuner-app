package com.makingiants.android.banjotuner

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/** A synthetic plucked string as a phone's microphone would record it. Mirrors Pluck.swift. */
data class Pluck(
    val hz: Double,
    /** Strength of each harmonic, the fundamental first. */
    val harmonics: List<Double>,
    val phases: List<Double>,
    val level: Double = 0.1,
    val noise: Double = 0.0,
    val hum: Double = 0.0,
    val decayPerSecond: Double = 2.0,
    /** How much a stiff steel string stretches its overtones. */
    val stiffness: Double = 0.0,
    val clipAt: Double = 1.0,
    val sampleRate: Int = 44100,
) {
    fun samples(
        count: Int,
        from: Int = 0,
        seed: Int = 1,
    ): FloatArray {
        val random = Random(seed)
        val scale = level / sqrt(harmonics.sumOf { it * it } / 2)
        return FloatArray(count) { i ->
            val t = (from + i).toDouble() / sampleRate
            var tone = 0.0
            harmonics.forEachIndexed { index, strength ->
                val k = index + 1
                val partial = hz * k * sqrt(1 + stiffness * k * k)
                if (partial < sampleRate / 2) {
                    tone += strength * sin(2 * PI * partial * t + phases[index]) * exp(-t * decayPerSecond * (1 + 0.3 * index))
                }
            }
            val sample =
                scale * tone +
                    noise * level * random.nextDouble(-1.0, 1.0) +
                    hum * level * sin(2 * PI * 50 * t)
            sample.coerceIn(-clipAt, clipAt).toFloat()
        }
    }

    companion object {
        fun random(
            random: Random,
            hz: Double = random.between(90.0, 930.0),
        ) = Pluck(
            hz = hz,
            // A banjo's head and a phone's microphone both starve the fundamental, so the octave often dominates.
            harmonics =
                List(8) { index ->
                    when (index) {
                        0 -> random.between(0.03, 1.0)
                        1 -> random.between(0.0, 3.0)
                        2 -> random.between(0.2, 1.0)
                        else -> random.between(0.0, 1.0) / index
                    }
                },
            phases = List(8) { random.between(0.0, 2 * PI) },
            level = random.between(0.005, 0.3),
            noise = random.between(0.0, 0.6),
            hum = random.between(0.0, 1.0),
            decayPerSecond = random.between(1.0, 6.0),
            stiffness = random.between(0.0, 3e-5),
            clipAt = if (random.nextInt(5) == 0) 0.2 else 1.0,
            sampleRate = if (random.nextBoolean()) 44100 else 48000,
        )
    }
}

/**
 * A [MicCheck] on a stage: time runs at 60 fps, and a reading arrives as often as from a real microphone.
 * The readings are what [PitchDetector] makes of a string: the first one after the pluck is only half filled
 * by it, then the pitch is clear while the level fades.
 */
class StagedMic(
    private val targets: List<Double> = listOf(D3, G3, B3, D4),
    string: Int = 1,
    headphones: Boolean = true,
) {
    companion object {
        const val D3 = 146.83
        const val G3 = 196.0
        const val B3 = 246.94
        const val D4 = 293.66
        const val TICK_MS = 16.0
        const val READING_MS = MicCapture.HOP * 1000.0 / 44100

        /** The level of a quiet room, and of a string plucked in it. */
        const val ROOM = 0.001
        const val LOUD = 0.1

        /** The phases that tell the player to turn a peg. */
        val WORDS =
            setOf(MicCheckPhase.FLAT, MicCheckPhase.CLOSE_FLAT, MicCheckPhase.CLOSE_SHARP, MicCheckPhase.SHARP)
        val ANSWERS = WORDS + MicCheckPhase.HOLD + MicCheckPhase.IN_TUNE

        fun string(
            hz: Double,
            level: Double,
        ) = Sound(hz, level, listOf(clear(hz)))

        /** One string alone as the detector reports it. */
        fun clear(hz: Double) = Pitch(hz, depth = 0.004, own = 0.5, sharpness = 4.0, soft = 0.0005)
    }

    val check = MicCheck()
    var now = 0.0
        private set

    /** Everything the screen has shown since [forget]. */
    val phases = LinkedHashSet<MicCheckPhase>()
    val hints = LinkedHashSet<MicHint>()

    /** A tone that sounds although the check no longer wants it: it fades out, or another app plays it. */
    var toneSounds = false
    var onTick: () -> Unit = {}

    /** The string that rings: how loud it is now, how fast it fades and where it is. */
    var level = 0.0
        private set
    private var fade = 0.0
    private var hz = 0.0
    private var nextReading = READING_MS

    init {
        check.retarget(targets, -1, now)
        check.setHeadphones(headphones, now)
        check.turnOn(now)
        tap(string)
        room(150.0)
        forget()
    }

    /** Selects a string; -1 selects none. */
    fun tap(string: Int) = check.select(string, targets.getOrElse(string) { 0.0 }, now)

    fun forget() {
        phases.clear()
        hints.clear()
    }

    /** Runs for [ms]; [sound] is what the microphone hears so long after the start. Returns the confirmations. */
    fun play(
        ms: Double,
        sound: (Double) -> Sound?,
    ): Int {
        val start = now
        var confirmations = 0
        while (now < start + ms) {
            now += TICK_MS
            check.setToneSounding(check.wantsTone || toneSounds, now)
            while (nextReading <= now) {
                sound(maxOf(0.0, nextReading - start))?.let { check.hear(it, nextReading, now) }
                nextReading += READING_MS
            }
            if (check.tick(now)) confirmations++
            phases += check.phase
            hints += check.hint
            onTick()
        }
        return confirmations
    }

    fun room(ms: Double) = play(ms) { Sound(0.0, ROOM) }

    /** Time passes, but the microphone delivers nothing. */
    fun nothing(ms: Double) = play(ms) { null }

    /** Plucks a string [cents] from its note and lets it ring for [ms]. */
    fun pluck(
        ms: Double,
        cents: Double = 0.0,
        string: Int = 1,
        level: Double = LOUD,
        fadePerSecond: Double = 2.0,
    ): Int = pluckHz(targets[string] * 2.0.pow(cents / 1200), ms, level, fadePerSecond)

    fun pluckHz(
        hz: Double,
        ms: Double,
        level: Double = LOUD,
        fadePerSecond: Double = 2.0,
    ): Int {
        this.hz = hz
        fade = fadePerSecond
        this.level = level
        var first = true
        return play(ms) { t ->
            this.level = level * exp(-t * fade / 1000)
            if (first) Sound(0.0, level / 2).also { first = false } else string(hz, this.level)
        }
    }

    /** The plucked string rings on for [ms] while its peg is turned by [by] cents. */
    fun ring(
        ms: Double,
        by: Double = 0.0,
    ): Int {
        val from = hz
        val loud = level
        return play(ms) { t ->
            hz = from * 2.0.pow(by * minOf(1.0, t / ms) / 1200)
            level = loud * exp(-t * fade / 1000)
            string(hz, level)
        }
    }
}
