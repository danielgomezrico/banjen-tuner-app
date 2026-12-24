package com.makingiants.android.banjotuner

import kotlin.math.PI
import kotlin.math.exp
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
