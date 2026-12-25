package com.makingiants.android.banjotuner

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * One pluck of one string. Times are seconds from the start of the scene. The sound is made from these numbers,
 * so what is true of it at any moment is known and never has to be measured.
 */
internal class PluckedVoice(
    /** The pitch the string settles at: what tuning it is about. */
    val hz: Double,
    val start: Double,
    /** RMS just after the pluck; full scale is 1. */
    val level: Double,
    /** Strength, phase and decay per second of each partial, the fundamental first. */
    val amps: DoubleArray,
    val phases: DoubleArray,
    val decays: DoubleArray,
    /** How much a stiff steel string stretches its overtones. */
    val stiffness: Double = 0.0,
    /** How sharp it starts, and how fast it settles: a pluck stretches the string. */
    val glideCents: Double = 0.0,
    val glideSeconds: Double = 0.1,
    /** A string swings in two planes at two slightly different pitches: how far apart in Hz, and the share of the second. */
    val beat: Double = 0.0,
    val beatShare: Double = 0.0,
    /** When a hand or the next pluck stops it. */
    val muteAt: Double = Double.POSITIVE_INFINITY,
    /** The click of the pick and the thump of the head, as shares of [level]. */
    val attackNoise: Double = 0.0,
    val thumpHz: Double = 0.0,
    val thump: Double = 0.0,
    /** Index in the tuning, -1 when it is not a string of the instrument. */
    val string: Int = -1,
    /** Whether it is a pluck the app is expected to react to, and not something that only sounds along. */
    val main: Boolean = true,
    /** A peg being turned: the pitch moves by itself, not from the pluck, so it has no settled pitch. */
    val truthGlides: Boolean = false,
) {
    /** When its longest partial has faded 60 dB, or it was stopped. */
    val endsAt: Double get() = minOf(muteAt, start + ln(1000.0) / decays.min())

    /** The pitch of the moment: plucks start sharp and settle, pegs turn. */
    fun trueHz(t: Double): Double = if (t > start) hz * 2.0.pow(glideCents * exp(-(t - start) / glideSeconds) / 1200) else hz

    fun partialHz(k: Int) = hz * k * sqrt(1 + stiffness * k * k)

    /** How loud it is at scene time [t]. */
    fun levelAt(t: Double): Double {
        if (t < start) return 0.0
        val scale = level / sqrt(amps.sumOf { it * it } / 2)
        var energy = 0.0
        for (k in amps.indices) {
            val a = scale * amps[k] * exp(-decays[k] * (t - start))
            energy += a * a / 2
        }
        return sqrt(energy) * (if (t > muteAt) exp(-(t - muteAt) / DAMP_SECONDS) else 1.0)
    }

    fun with(
        start: Double = this.start,
        level: Double = this.level,
        decays: DoubleArray = this.decays,
        muteAt: Double = this.muteAt,
        main: Boolean = this.main,
    ) = PluckedVoice(
        hz,
        start,
        level,
        amps,
        phases,
        decays,
        stiffness,
        glideCents,
        glideSeconds,
        beat,
        beatShare,
        muteAt,
        attackNoise,
        thumpHz,
        thump,
        string,
        main,
        truthGlides,
    )

    companion object {
        /** A hand on the string stops it this fast. */
        const val DAMP_SECONDS = 0.008
    }
}

/**
 * What the microphone hears: strings, the room (hiss, rumble-like pink noise, mains hum) and the phone's
 * microphone (it hears little bass, and loud sound may clip). The same [seed] gives the same samples.
 */
internal open class SoundScene(
    val sampleRate: Int,
    val seconds: Double,
    val voices: List<PluckedVoice>,
    val white: Double = 0.0,
    val pink: Double = 0.0,
    val humHz: Double = 50.0,
    val hum: Double = 0.0,
    val micHighPassHz: Double = 0.0,
    val clipAt: Double = 1.0,
    /** Any other sound, sample by sample. */
    val extra: FloatArray? = null,
    val seed: Int = 1,
) {
    /** How loud the room is without any string. */
    val noise: Double get() = sqrt(white * white + pink * pink + hum * hum / 2)

    open fun render(): FloatArray {
        val n = (seconds * sampleRate).toInt()
        val out = DoubleArray(n)
        val random = Random(seed)
        for (voice in voices) addVoice(out, voice, random)
        if (white > 0) for (i in 0 until n) out[i] += white * gauss(random)
        if (pink > 0) addPink(out, random)
        if (hum > 0) addHum(out, random)
        extra?.let { for (i in 0 until minOf(n, it.size)) out[i] += it[i] }
        if (micHighPassHz > 0) highPass(out)
        return FloatArray(n) { out[it].coerceIn(-clipAt, clipAt).toFloat() }
    }

    private fun addVoice(
        out: DoubleArray,
        v: PluckedVoice,
        random: Random,
    ) {
        val from = (v.start * sampleRate).toInt().coerceAtLeast(0)
        val scale = v.level / sqrt(v.amps.sumOf { it * it } / 2)
        val c = 2.0.pow(v.glideCents / 1200) - 1
        val eps = if (v.hz > 0) v.beat / v.hz else 0.0
        for (k in 1..v.amps.size) {
            val f = v.partialHz(k)
            if (f >= sampleRate * 0.45 || v.amps[k - 1] == 0.0) continue
            val a = scale * v.amps[k - 1]
            val d = v.decays[k - 1]
            val phase = v.phases[k - 1]
            for (i in from until out.size) {
                val t = (i - from).toDouble() / sampleRate
                // The integral of a pitch that starts sharp and settles.
                val warped = t + c * v.glideSeconds * (1 - exp(-t / v.glideSeconds))
                var env = a * exp(-d * t) * minOf(1.0, t / 0.001)
                val abs = t + v.start
                if (abs > v.muteAt) env *= exp(-(abs - v.muteAt) / PluckedVoice.DAMP_SECONDS)
                if (env < 1e-7 && t > 0.01) break
                val theta = 2 * PI * f * warped + phase
                out[i] += env * ((1 - v.beatShare) * sin(theta) + v.beatShare * sin(theta * (1 + eps) + 1.3 * k))
            }
        }
        if (v.attackNoise > 0) {
            var previous = 0.0
            for (i in from until minOf(out.size, from + sampleRate / 10)) {
                val t = (i - from).toDouble() / sampleRate
                val w = gauss(random)
                // Brighter than white: the click of a pick.
                out[i] += v.attackNoise * v.level * (w - 0.7 * previous) * exp(-t / 0.006)
                previous = w
            }
        }
        if (v.thump > 0) {
            for (i in from until minOf(out.size, from + sampleRate / 3)) {
                val t = (i - from).toDouble() / sampleRate
                out[i] += v.thump * v.level * sin(2 * PI * v.thumpHz * t) * exp(-t / 0.03)
            }
        }
    }

    private fun addHum(
        out: DoubleArray,
        random: Random,
    ) {
        val parts = doubleArrayOf(1.0, 0.5, 0.7, 0.25, 0.35, 0.1)
        val scale = hum / sqrt(parts.sumOf { it * it } / 2)
        val phases = DoubleArray(parts.size) { random.nextDouble(0.0, 2 * PI) }
        for (i in out.indices) {
            val t = i.toDouble() / sampleRate
            var sum = 0.0
            for (j in parts.indices) sum += parts[j] * sin(2 * PI * humHz * (j + 1) * t + phases[j])
            out[i] += scale * sum
        }
    }

    /** Paul Kellet's filter from white noise to pink, scaled to the wanted level afterwards. */
    private fun addPink(
        out: DoubleArray,
        random: Random,
    ) {
        var b0 = 0.0
        var b1 = 0.0
        var b2 = 0.0
        var b3 = 0.0
        var b4 = 0.0
        var b5 = 0.0
        var b6 = 0.0
        val noise = DoubleArray(out.size)
        var energy = 0.0
        for (i in out.indices) {
            val w = gauss(random)
            b0 = 0.99886 * b0 + w * 0.0555179
            b1 = 0.99332 * b1 + w * 0.0750759
            b2 = 0.96900 * b2 + w * 0.1538520
            b3 = 0.86650 * b3 + w * 0.3104856
            b4 = 0.55000 * b4 + w * 0.5329522
            b5 = -0.7616 * b5 - w * 0.0168980
            val sample = b0 + b1 + b2 + b3 + b4 + b5 + b6 + w * 0.5362
            b6 = w * 0.115926
            noise[i] = sample
            energy += sample * sample
        }
        val scale = pink / sqrt(energy / out.size)
        for (i in out.indices) out[i] += scale * noise[i]
    }

    /** A second-order Butterworth filter: the bass a phone's microphone does not hear. */
    private fun highPass(x: DoubleArray) {
        val w0 = 2 * PI * micHighPassHz / sampleRate
        val alpha = sin(w0) / (2 * 0.7071)
        val cosine = cos(w0)
        val a0 = 1 + alpha
        val b0 = (1 + cosine) / 2 / a0
        val b1 = -(1 + cosine) / a0
        val b2 = (1 + cosine) / 2 / a0
        val a1 = -2 * cosine / a0
        val a2 = (1 - alpha) / a0
        var x1 = 0.0
        var x2 = 0.0
        var y1 = 0.0
        var y2 = 0.0
        for (i in x.indices) {
            val y = b0 * x[i] + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
            x2 = x1
            x1 = x[i]
            y2 = y1
            y1 = y
            x[i] = y
        }
    }

    private fun gauss(random: Random): Double {
        val u = random.nextDouble().coerceAtLeast(1e-12)
        return sqrt(-2 * ln(u)) * cos(2 * PI * random.nextDouble())
    }
}

/** Random but physically plausible banjo strings as a phone hears them. */
internal object BanjoSynth {
    /** Every tuning the app offers, at A = 440. */
    val tunings: List<List<Double>> =
        (FOUR_STRING_BANJO.tunings + FIVE_STRING_BANJO.tunings).map { t -> t.notes.map { it.frequency.toDouble() } }

    fun shift(
        hz: Double,
        cents: Double,
    ) = hz * 2.0.pow(cents / 1200)

    /** A smooth random response: the banjo's body and head, the room, and the phone's microphone. */
    class Body(
        random: Random,
        private val highPassHz: Double = random.nextDouble(90.0, 330.0),
        private val lowPassHz: Double = random.nextDouble(2500.0, 8000.0),
    ) {
        private val peaks =
            List(random.nextInt(2, 5)) {
                Triple(random.nextDouble(250.0, 4000.0), random.nextDouble(60.0, 400.0), random.nextDouble(0.5, 6.0))
            }

        fun gain(f: Double): Double {
            val hp = (f / highPassHz).pow(2) / sqrt(1 + (f / highPassHz).pow(4))
            val lp = 1 / sqrt(1 + (f / lowPassHz).pow(4))
            var gain = 1.0
            for ((centre, width, strength) in peaks) gain += strength / (1 + ((f - centre) / width).pow(2))
            return hp * lp * gain
        }
    }

    /** One pluck, as hard as [hard] (0..1): a hard one starts sharper and with more click and thump. */
    fun voice(
        random: Random,
        hz: Double,
        start: Double,
        string: Int,
        level: Double = random.nextDouble(0.02, 0.3),
        body: Body = Body(random),
        hard: Double = random.nextDouble(),
        main: Boolean = true,
        muteAt: Double = Double.POSITIVE_INFINITY,
        sampleRate: Int = 44100,
    ): PluckedVoice {
        val count = minOf(40, (sampleRate * 0.45 / hz).toInt())
        // Where along the string it is plucked decides which overtones are missing.
        val position = random.nextDouble(0.06, 0.35)
        val rolloff = random.nextDouble(1.0, 2.0)
        val amps =
            DoubleArray(count) { i ->
                val k = i + 1
                abs(sin(k * PI * position)) / k.toDouble().pow(rolloff) * body.gain(hz * k) *
                    10.0.pow(random.nextDouble(-3.0, 3.0) / 20)
            }
        val slowest = random.nextDouble(1.2, 5.0)
        val faster = random.nextDouble(0.05, 0.4)
        return PluckedVoice(
            hz = hz,
            start = start,
            level = level,
            amps = amps,
            phases = DoubleArray(count) { random.nextDouble(0.0, 2 * PI) },
            decays = DoubleArray(count) { slowest * (1 + faster * it.toDouble().pow(1.3)) },
            // Plain steel strings are stiff, the thick plain third string most; wound low strings hardly.
            stiffness =
                random.nextDouble(
                    0.0,
                    if (hz < 180) {
                        3.5e-5
                    } else if (hz < 260) {
                        9e-5
                    } else {
                        5e-5
                    },
                ),
            glideCents = hard * hard * random.nextDouble(0.0, 25.0),
            glideSeconds = random.nextDouble(0.04, 0.25),
            beat = random.nextDouble(0.0, 0.8),
            beatShare = if (random.nextInt(3) == 0) random.nextDouble(0.0, 0.3) else 0.0,
            muteAt = muteAt,
            attackNoise = hard * random.nextDouble(0.0, 2.0),
            thumpHz = random.nextDouble(180.0, 460.0),
            thump = hard * random.nextDouble(0.0, 0.8),
            string = string,
            main = main,
        )
    }

    /** Banjen's tone as a microphone hears it: 200 ms fade-in at 0.3 s, then steady; [jumps] sudden changes of level with a knock. */
    fun ownTone(
        random: Random,
        sampleRate: Int,
        seconds: Double,
        hz: Double,
        level: Double,
        jumps: Int,
    ): FloatArray {
        val n = (sampleRate * seconds).toInt()
        val out = FloatArray(n)
        val times = List(jumps) { random.nextDouble(1.5, seconds - 1.0) }.sorted()
        val gains = List(jumps) { random.nextDouble(1.5, 5.0) }
        val knock = List(jumps) { random.nextDouble(0.0, 3.0) }
        var noise = 0.0
        for (i in 0 until n) {
            val t = i.toDouble() / sampleRate
            var gain = ((t - 0.3) / 0.2).coerceIn(0.0, 1.0)
            var thud = 0.0
            for (j in 0 until jumps) {
                if (t >= times[j]) {
                    gain *= gains[j]
                    val since = t - times[j]
                    if (since < 0.03) {
                        noise = 0.7 * noise + 0.3 * (random.nextDouble() * 2 - 1)
                        thud += knock[j] * level * noise * exp(-since / 0.006)
                    }
                }
            }
            out[i] = (level * gain * sqrt(2.0) * sin(2 * PI * hz * t) + thud).toFloat()
        }
        return out
    }
}
