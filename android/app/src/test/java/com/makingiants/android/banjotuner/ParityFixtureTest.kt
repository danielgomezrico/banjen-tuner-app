package com.makingiants.android.banjotuner

import org.junit.Test
import java.io.File
import java.math.BigDecimal
import java.math.MathContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * Keeps the microphone check the same on Android and iOS. This side plays short scenes to [PitchDetector] and
 * [MicCheck] and writes down everything they say; ParityTests.swift plays the same scenes and compares.
 * When the behaviour changes on purpose, write the file again and port the change to ios/BanjenCore:
 * PARITY_WRITE=true ./gradlew testDebugUnitTest --tests '*ParityFixtureTest' (in android/)
 */
class ParityFixtureTest {
    private companion object {
        const val SAMPLE_RATE = 44100
        const val TICK_MS = 16
        const val PARTIALS = 6

        /** No JVM and no processor rounds a sine or a logarithm worse than this. */
        const val TOLERANCE = 1e-7
        const val NAME = "parity/mic-check.json"

        /** Made-up evenings of tuning, one for each seed from 1. */
        const val EVENINGS = 60
        const val EVENING_MS = 20_000

        val ANSWERS =
            listOf(
                MicCheckPhase.FLAT,
                MicCheckPhase.CLOSE_FLAT,
                MicCheckPhase.HOLD,
                MicCheckPhase.IN_TUNE,
                MicCheckPhase.CLOSE_SHARP,
                MicCheckPhase.SHARP,
                MicCheckPhase.FAR,
            )
        val NUMBER = Regex("""-?\d+(\.\d+)?([eE][-+]?\d+)?""")
        val BANJO = listOf(146.83, 196.0, 246.94, 293.66)
        val DROP_C = listOf(130.81, 196.0, 246.94, 293.66)
        const val G3 = 196.0
    }

    /** A sound from [from] to [until], in milliseconds. A string has a [decay]; with none it is a steady tone. */
    private class Note(
        val from: Int,
        val hz: Double,
        val level: Double,
        val decay: Double,
        val until: Int,
    )

    private class Scene(
        val name: String,
        val ms: Int,
        val notes: List<Note>,
        /** What the check must say at some moment, or the scene shows nothing. */
        val shows: List<Enum<*>>,
        val targets: List<Double> = BANJO,
        val selected: Int = 1,
        val headphones: Boolean = true,
        val noise: Double = 0.0005,
        /** From when until when the readings get lost on their way. */
        val lost: List<Pair<Int, Int>> = emptyList(),
    )

    private fun string(
        from: Int,
        hz: Double,
        cents: Double = 0.0,
        level: Double = 0.1,
        decay: Double = 3.0,
        until: Int = 100_000,
    ) = Note(from, rounded(hz * StrictMath.pow(2.0, cents / 1200)), level, decay, until)

    private val scenes =
        listOf(
            Scene("flat", 1300, listOf(string(250, G3, -40.0)), listOf(MicCheckPhase.WAITING, MicCheckPhase.FLAT)),
            Scene("a little flat", 1000, listOf(string(250, G3, -18.0)), listOf(MicCheckPhase.CLOSE_FLAT)),
            Scene("sharp", 1300, listOf(string(250, G3, 45.0)), listOf(MicCheckPhase.SHARP)),
            Scene("a little sharp", 1000, listOf(string(250, G3, 18.0)), listOf(MicCheckPhase.CLOSE_SHARP)),
            Scene(
                "in tune, then the next pluck is flat",
                3600,
                listOf(string(250, G3, 2.0, until = 2300), string(2300, G3, -35.0)),
                listOf(MicCheckPhase.HOLD, MicCheckPhase.IN_TUNE, MicCheckPhase.FLAT),
            ),
            Scene("another string", 1300, listOf(string(250, 246.94)), listOf(MicCheckPhase.FAR)),
            Scene(
                "two strings that repeat together near a third",
                1500,
                listOf(string(250, 196.0), string(255, 293.66)),
                emptyList(),
                targets = DROP_C,
                selected = 0,
            ),
            Scene(
                "a soft pluck over a ringing string",
                1700,
                listOf(string(200, 146.83, level = 0.12, decay = 0.6), string(900, G3, -8.0, level = 0.15)),
                listOf(MicHint.REST_OTHERS),
            ),
            Scene(
                "too quiet",
                2200,
                listOf(string(300, G3, level = 0.0011, until = 1200), string(1200, G3, level = 0.0011)),
                listOf(MicHint.COME_CLOSER),
                noise = 0.0008,
            ),
            Scene(
                "no string tapped",
                4200,
                listOf(
                    string(250, 246.94, -30.0, until = 1300),
                    string(1300, 293.66, 60.0, until = 2400),
                    string(2400, 220.0),
                ),
                listOf(MicCheckPhase.IDLE, MicCheckPhase.FLAT, MicCheckPhase.SHARP, MicHint.TAP_STRING),
                selected = -1,
            ),
            Scene(
                "taking turns with the tone",
                4300,
                listOf(string(0, G3, level = 0.05, decay = 0.0, until = 2520), string(3000, G3, 30.0)),
                listOf(MicCheckPhase.TONE, MicCheckPhase.SHARP),
                headphones = false,
            ),
            Scene(
                "headphones off the ears",
                3900,
                listOf(string(100, G3, level = 0.02, decay = 0.0, until = 900), string(1500, G3, -30.0)),
                listOf(MicCheckPhase.FLAT),
            ),
            Scene(
                "silence, then nothing at all, then a string",
                5200,
                listOf(string(4300, G3, -25.0)),
                listOf(MicHint.SILENCED, MicCheckPhase.UNAVAILABLE, MicHint.NO_SOUND, MicCheckPhase.CLOSE_FLAT),
                noise = 0.0,
                lost = listOf(2300 to 3700),
            ),
            Scene(
                "readings with gaps",
                2900,
                listOf(string(250, G3, 25.0)),
                listOf(MicHint.TOO_SLOW),
                lost = listOf(200 to 340, 500 to 640, 800 to 940, 1100 to 1240, 1400 to 1540, 1700 to 1840),
            ),
            Scene(
                "loud, but no note",
                2600,
                listOf(string(1900, G3, level = 0.3)),
                listOf(MicCheckPhase.NOISY),
                noise = 0.2,
            ),
        )

    private class Played(
        val sounds: List<Sound>,
        val ticks: List<String>,
        val shown: Set<Enum<*>>,
    )

    /** The sine and the exponential of StrictMath are the same on every JVM; the random numbers are integers. */
    private fun samples(scene: Scene): FloatArray {
        var random = 1
        return FloatArray(scene.ms * SAMPLE_RATE / 1000) { i ->
            random = random * 1664525 + 1013904223
            var sample = scene.noise * ((random ushr 16) / 32768.0 - 1)
            for (note in scene.notes) {
                val t = i / SAMPLE_RATE.toDouble() - note.from / 1000.0
                if (t < 0 || i / SAMPLE_RATE.toDouble() >= note.until / 1000.0) continue
                for (k in 1..PARTIALS) {
                    sample += note.level / k * StrictMath.sin(2 * PI * note.hz * k * t + k) *
                        StrictMath.exp(-t * note.decay * (1 + 0.3 * (k - 1)))
                }
            }
            sample.toFloat()
        }
    }

    private fun play(scene: Scene): Played {
        val detector = PitchDetector(SAMPLE_RATE)
        val check = MicCheck()
        check.retarget(scene.targets, scene.selected, 0.0)
        check.setHeadphones(scene.headphones, 0.0)
        check.turnOn(0.0)
        detector.highestHz = check.highestHz

        val samples = samples(scene)
        val sounds = ArrayList<Sound>()
        val ticks = ArrayList<String>()
        val shown = HashSet<Enum<*>>()
        var end = detector.frameSize
        for (now in TICK_MS..scene.ms step TICK_MS) {
            check.setToneSounding(check.wantsTone, now.toDouble())
            while (end <= samples.size && end * 1000.0 / SAMPLE_RATE <= now) {
                val at = end * 1000.0 / SAMPLE_RATE
                val sound = rounded(detector.listen(samples.copyOfRange(end - detector.frameSize, end)))
                sounds += sound
                if (scene.lost.none { (from, until) -> at >= from && at < until }) check.hear(sound, at, now.toDouble())
                end += MicCapture.HOP
            }
            check.tick(now.toDouble())
            ticks += json(check)
            shown += check.phase
            shown += check.hint
        }
        return Played(sounds, ticks, shown)
    }

    /** One string that rings: every reading finds it [fade] times as loud and [turn] times as high. */
    private class Ringing(
        var hz: Double,
        var level: Double,
        val fade: Double,
        val turn: Double,
    )

    /**
     * Plucks, strings that ring on, hums, silences, lost readings and taps in any order, given to the check as
     * readings, so that every rule of it meets the others. Only adding, multiplying and square roots: ParityTests.swift
     * draws the same evening from the same seed, bit for bit, and the file holds only the moments when the answer changed.
     */
    private fun evening(seed: Int): Pair<List<String>, Set<Enum<*>>> {
        val random = Random(seed)
        val check = MicCheck()
        var string = random.nextInt(BANJO.size + 1) - 1
        var headphones = random.nextInt(4) != 0
        check.retarget(BANJO, string, 0.0)
        check.setHeadphones(headphones, 0.0)
        check.turnOn(0.0)

        var now = 0
        var at = 0.0
        var before = Ringing(0.0, 0.0, 0.0, 1.0)
        var last = Ringing(0.0, 0.0, 0.0, 1.0)
        var state = ""
        val changes = ArrayList<String>()
        val shown = HashSet<Enum<*>>()
        while (now < EVENING_MS) {
            val until = now + random.nextInt(100, 1800)
            var lost = false
            when (random.nextInt(12)) {
                0 -> {
                    last.level = 0.0
                }

                1 -> {
                    last = Ringing(random.between(90.0, 700.0), random.between(0.001, 0.05), 1.0, 1.0)
                }

                2 -> {
                    lost = true
                }

                3 -> {
                    string = random.nextInt(BANJO.size + 1) - 1
                    check.select(string, if (string < 0) 0.0 else BANJO[string], now.toDouble())
                }

                4 -> {
                    headphones = !headphones
                    check.setHeadphones(headphones, now.toDouble())
                }

                else -> {
                    if (random.nextBoolean()) before = last
                    val plucked = if (string < 0 || random.nextInt(4) == 0) random.nextInt(BANJO.size) else string
                    val off = if (random.nextBoolean()) 0.004 else 0.04
                    val hz = BANJO[plucked] * (1 + random.between(-off, off))
                    val level = random.between(0.0, 0.5) * random.between(0.0, 0.5)
                    val fade = random.between(0.9, 0.99)
                    last = Ringing(hz, level, fade, if (random.nextInt(4) == 0) 1 + random.between(-0.001, 0.001) else 1.0)
                }
            }
            while (now < until) {
                now += TICK_MS
                while (at + 23 <= now) {
                    at += 23
                    val sound = reading(random, listOf(last, before))
                    if (!lost) check.hear(sound, at, now.toDouble())
                }
                check.tick(now.toDouble())
                shown += check.phase
                shown += check.hint
                val says = with(check) { json(listOf(phase, hint, paused, sure, active, done.sorted(), confirmed, wantsTone)) }
                if (says != state) changes += "[$now,${json(check)}]"
                state = says
            }
        }
        return changes to shown
    }

    private fun reading(
        random: Random,
        strings: List<Ringing>,
    ): Sound {
        val room = random.between(0.0, 0.0006)
        val energy = strings.fold(room * room) { sum, it -> sum + it.level * it.level }
        val pitches = ArrayList<Pitch>()
        for (string in strings) {
            val share = string.level * string.level / energy
            val wild = if (random.nextInt(50) == 0) 2.0 else 1.0
            val depth = random.between(0.0, 0.05) + 0.1 * (1 - share)
            val pitch = Pitch(string.hz * wild, depth, 0.6 * share, random.between(2.0, 8.0), random.between(0.0, 0.03))
            if (share > 0.02) pitches += pitch
            string.level *= string.fade
            string.hz *= string.turn
        }
        val clearest = pitches.minByOrNull { it.depth }
        val hz = if (clearest != null && clearest.depth < 0.1) clearest.hz else 0.0
        return Sound(hz, sqrt(energy), pitches.sortedByDescending { it.hz })
    }

    private fun rounded(value: Double) = BigDecimal(value).round(MathContext(9)).toDouble()

    /** The check hears the numbers as they stand in the file, so that iOS can hear exactly the same. */
    private fun rounded(sound: Sound) =
        Sound(
            rounded(sound.hz),
            rounded(sound.level),
            sound.pitches.map { Pitch(rounded(it.hz), rounded(it.depth), rounded(it.own), rounded(it.sharpness), rounded(it.soft)) },
        )

    private fun json(value: Any): String =
        when (value) {
            is Double -> rounded(value).let { if (it == 0.0) "0" else it.toString().removeSuffix(".0") }
            is List<*> -> value.joinToString(",", "[", "]") { json(it!!) }
            is Pair<*, *> -> json(value.toList())
            is Enum<*>, is String -> "\"$value\""
            is Boolean, is Int -> "$value"
            else -> error("no JSON for $value")
        }

    private fun json(sound: Sound) =
        json(listOf(sound.hz, sound.level, sound.pitches.map { listOf(it.hz, it.depth, it.own, it.sharpness, it.soft) }))

    private fun json(check: MicCheck) =
        with(check) {
            json(listOf(phase, hint, bars, paused, sure, active, done.sorted(), confirmed, cents, hz, wantsTone))
        }

    private fun json(
        scene: Scene,
        played: Played,
    ) = """
        |{"name":${json(scene.name)},"ms":${scene.ms},"noise":${json(scene.noise)},"headphones":${scene.headphones},
        |"targets":${json(scene.targets)},"selected":${scene.selected},"lost":${json(scene.lost)},
        |"notes":${json(scene.notes.map { listOf(it.from, it.hz, it.level, it.decay, it.until) })},
        |"sounds":[
        |${played.sounds.joinToString(",\n") { json(it) }}
        |],"ticks":[
        |${played.ticks.joinToString(",\n")}
        |]}
        """.trimMargin()

    private val played by lazy { scenes.map { it to play(it) } }

    private val evenings by lazy { (1..EVENINGS).map { evening(it) } }

    private fun fixture() =
        """
        |{"sampleRate":$SAMPLE_RATE,"hop":${MicCapture.HOP},"tickMs":$TICK_MS,"partials":$PARTIALS,
        |"phases":${json(MicCheckPhase.entries)},
        |"hints":${json(MicHint.entries)},
        |"note":["from ms","hz","level","decay per second","until ms"],
        |"sound":["hz","level",[["hz","depth","own","sharpness","soft"]]],
        |"tick":["phase","hint","bars","paused","sure","active","done","confirmed","cents","hz","wants tone"],
        |"scenes":[
        |${played.joinToString(",\n") { (scene, played) -> json(scene, played) }}
        |],"eveningMs":$EVENING_MS,"evening":["ms","tick"],"evenings":[
        |${evenings.joinToString(",\n") { (changes, _) -> changes.joinToString(",\n", "[", "]") }}
        |]}
        |
        """.trimMargin()

    /** Gradle runs the tests in android/app; elsewhere the file is on the class path or named by a property. */
    private val file = File(System.getProperty("parity.fixture") ?: "src/test/resources/$NAME")

    private fun committed(): String =
        when {
            file.exists() -> file.readText()
            else -> assertNotNull(javaClass.getResource("/$NAME"), "$file is missing").readText()
        }

    @Test
    fun `both platforms are held to what the check says today`() {
        val fresh = fixture()
        if (System.getProperty("parity.write") == "true" || System.getenv("PARITY_WRITE") == "true") {
            file.absoluteFile.parentFile.mkdirs()
            file.writeText(fresh)
        }
        val now = fresh.lines()
        val then = committed().lines()
        now.zip(then).forEachIndexed { line, (a, b) -> if (!alike(a, b)) stale("line ${line + 1} was\n$b\nand is now\n$a") }
        if (now.size != then.size) stale("it had ${then.size} lines and has ${now.size} now")
    }

    private fun stale(what: String): Nothing =
        fail(
            "The microphone check does not behave as in $NAME: $what\n" +
                "If that is wanted, run in android/: PARITY_WRITE=true ./gradlew testDebugUnitTest --tests '*ParityFixtureTest'\n" +
                "then port the change to ios/BanjenCore until swift test passes there, and commit both with the file.",
        )

    /** Equal but for the last digits of the numbers. */
    private fun alike(
        a: String,
        b: String,
    ): Boolean {
        if (a == b) return true
        if (NUMBER.replace(a, "#") != NUMBER.replace(b, "#")) return false
        return NUMBER.findAll(a).zip(NUMBER.findAll(b)).all { (x, y) ->
            val value = x.value.toDouble()
            abs(value - y.value.toDouble()) <= TOLERANCE * maxOf(1.0, abs(value))
        }
    }

    @Test
    fun `every scene shows what it is there for`() {
        for ((scene, played) in played) {
            assertTrue(played.shown.containsAll(scene.shows), "${scene.name}: ${scene.shows - played.shown} missing in ${played.shown}")
        }
        val everything = played.flatMap { it.second.shown }.toSet()
        assertEquals(setOf<Enum<*>>(MicCheckPhase.OFF, MicCheckPhase.DENIED), MicCheckPhase.entries.toSet() - everything)
        assertEquals(emptySet<Enum<*>>(), MicHint.entries.toSet() - everything)
    }

    @Test
    fun `the evenings are full of answers`() {
        val shown = evenings.flatMap { it.second }.groupingBy { it }.eachCount()
        for (phase in ANSWERS) assertTrue((shown[phase] ?: 0) >= 5, "$phase in only ${shown[phase]} evenings: $shown")
    }
}
