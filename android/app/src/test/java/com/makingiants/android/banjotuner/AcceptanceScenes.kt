package com.makingiants.android.banjotuner

import com.makingiants.android.banjotuner.BanjoSynth.Body
import com.makingiants.android.banjotuner.BanjoSynth.ownTone
import com.makingiants.android.banjotuner.BanjoSynth.shift
import com.makingiants.android.banjotuner.BanjoSynth.voice
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/** One sound and the phone it is played to. */
internal class AcceptanceCase(
    val name: String,
    val scene: SoundScene,
    val setup: RigSetup,
)

/**
 * The situations a player and a phone get into, one family for each. A family draws every scene from random
 * numbers alone, so family, scene number and seed name one scene for good. The order of the draws is part of
 * that: change it, and the scenes that were checked before are gone.
 */
internal object AcceptanceScenes {
    val families: Map<String, (Random, Int) -> AcceptanceCase> =
        linkedMapOf(
            "single" to ::single,
            "follow" to ::follow,
            "repluck" to ::repluck,
            "pegturn" to ::pegturn,
            "otherstring" to ::otherstring,
            "strum" to ::strum,
            "sympathetic" to ::sympathetic,
            "farnoisy" to ::farnoisy,
            "thin" to ::thin,
            "muted" to ::muted,
            "faroff" to ::faroff,
            "ringpair" to ::ringpair,
            "midnote" to ::midnote,
            "faint" to ::faint,
            "quiet" to ::quiet,
            "aboverange" to ::aboverange,
            "commonperiod" to ::commonperiod,
            "nostring" to ::nostring,
            "leakalone" to ::leakalone,
            "leakpluck" to ::leakpluck,
            "sustained" to ::sustained,
            "speakeralone" to ::speakeralone,
            "speakerpluck" to ::speakerpluck,
            "hpleakalone" to ::hpleakalone,
            "hpleakpluck" to ::hpleakpluck,
            "neighbour" to ::neighbour,
            "tunedneighbour" to ::tunedneighbour,
            "holdrepluck" to ::holdrepluck,
            "midrepluck" to ::midrepluck,
            "shortsoft" to ::shortsoft,
            "hardpluck" to ::hardpluck,
            "blip" to ::blip,
            "humtone" to ::humtone,
            "zeros" to ::zeros,
            "gated" to ::gated,
            "burst" to ::burst,
            "stall" to ::stall,
            "stallslip" to ::stallslip,
            "speakerlate" to ::speakerlate,
            "hpleakfaint" to ::hpleakfaint,
        )

    /** Scene [index] of a family. Another [seed] gives scenes that no earlier run has seen. */
    fun case(
        family: String,
        index: Int,
        seed: Int,
    ) = families.getValue(family)(Random(index * 7919 + family.hashCode() + seed * 104729), index + seed * 100000)

    /** The phone's sample rate, the tuning at some reference pitch, and one of its strings. */
    private data class Stage(
        val rate: Int,
        val targets: List<Double>,
        val string: Int,
    )

    private fun Random.rate() = if (nextBoolean()) 44100 else 48000

    private fun Random.targets(): List<Double> {
        val reference = nextInt(432, 447)
        return BanjoSynth.tunings[nextInt(BanjoSynth.tunings.size)].map { it * reference / 440.0 }
    }

    private fun Random.stage(): Stage {
        val rate = rate()
        val targets = targets()
        return Stage(rate, targets, nextInt(targets.size))
    }

    /** The string tapped, or none. */
    private fun Random.maybe(string: Int) = if (nextBoolean()) string else -1

    /** Another string than this one. */
    private fun Random.other(
        string: Int,
        count: Int,
    ) = (string + 1 + nextInt(count - 1)) % count

    /** A phone's own speaker mostly; now and then a slow one, as a Bluetooth speaker is. */
    private fun Random.speakerDelay() = if (nextInt(5) == 0) nextDouble(150.0, 400.0) else nextDouble(20.0, 150.0)

    /** Detunings a player really meets: mostly near the note, sometimes far, often just past a border. */
    private fun Random.detune() =
        when (nextInt(6)) {
            0 -> nextDouble(-3.0, 3.0)
            1 -> nextDouble(-9.0, 9.0)
            2, 3 -> nextDouble(-45.0, 45.0)
            4 -> nextDouble(-120.0, 120.0)
            else -> listOf(-13.0, 13.0, -17.0, 17.0, -25.0, 25.0, -30.0, 30.0).random(this)
        }

    /** White noise, pink noise and hum of a room. */
    private fun Random.room(louder: Double = 1.0) =
        Triple(
            nextDouble(0.0002, 0.003) * louder,
            nextDouble(0.0, 0.003) * louder,
            if (nextInt(4) == 0) nextDouble(0.0, 0.004) else 0.0,
        )

    /** The strings in an ordinary room, heard by an ordinary phone. */
    private fun inRoom(
        r: Random,
        rate: Int,
        seconds: Double,
        voices: List<PluckedVoice>,
        seed: Int,
        louder: Double = 1.0,
        extra: FloatArray? = null,
    ): SoundScene {
        val (white, pink, hum) = r.room(louder)
        return SoundScene(
            rate,
            seconds,
            voices,
            white,
            pink,
            if (r.nextBoolean()) 50.0 else 60.0,
            hum,
            r.nextDouble(60.0, 250.0),
            if (r.nextInt(8) == 0) 0.25 else 1.0,
            extra,
            seed,
        )
    }

    private fun Double.short() = "%.1f".format(java.util.Locale.ROOT, this)

    /** One pluck of the tapped string. */
    private fun single(
        r: Random,
        i: Int,
    ): AcceptanceCase {
        val (rate, targets, string) = r.stage()
        val c = r.detune()
        val v = voice(r, shift(targets[string], c), 0.3, string, sampleRate = rate)
        val scene = inRoom(r, rate, 2.6, listOf(v), i)
        return AcceptanceCase(
            "single#$i(${c.short()}c s$string)",
            scene,
            RigSetup(targets, string, inputLatencyMs = r.nextDouble(5.0, 60.0)),
        )
    }

    /** The same with no string tapped: the app must find the string. */
    private fun follow(
        r: Random,
        i: Int,
    ): AcceptanceCase {
        val (rate, targets, string) = r.stage()
        val c = r.detune().coerceIn(-90.0, 90.0)
        val v = voice(r, shift(targets[string], c), 0.3, string, sampleRate = rate)
        val scene = inRoom(r, rate, 2.6, listOf(v), i)
        return AcceptanceCase("follow#$i(${c.short()}c s$string)", scene, RigSetup(targets, -1, inputLatencyMs = r.nextDouble(5.0, 60.0)))
    }

    /** Pluck, turn the peg, pluck again: three plucks that close in on the note. */
    private fun repluck(
        r: Random,
        i: Int,
    ): AcceptanceCase {
        val (rate, targets, string) = r.stage()
        val body = Body(r)
        val from = r.nextDouble(-70.0, 70.0)
        val steps = listOf(from, from * r.nextDouble(0.2, 0.6), r.nextDouble(-4.0, 4.0))
        val starts = steps.indices.map { 0.3 + it * r.nextDouble(1.0, 1.6) }
        val voices = replucks(r, rate, targets[string], string, body, steps, starts)
        val selected = r.maybe(string)
        return AcceptanceCase("repluck#$i(sel $selected)", inRoom(r, rate, 5.5, voices, i), RigSetup(targets, selected))
    }

    /** Plucks of one string: a new one stops what the string was doing, as one string has one pitch. */
    private fun replucks(
        r: Random,
        rate: Int,
        target: Double,
        string: Int,
        body: Body,
        cents: List<Double>,
        starts: List<Double>,
    ) = cents.mapIndexed { k, c ->
        voice(r, shift(target, c), starts[k], string, body = body, muteAt = starts.getOrElse(k + 1) { Double.MAX_VALUE }, sampleRate = rate)
    }

    /** The peg turns while the string rings. */
    private fun pegturn(
        r: Random,
        i: Int,
    ): AcceptanceCase {
        val (rate, targets, string) = r.stage()
        val end = r.nextDouble(-20.0, 20.0)
        val from = r.nextDouble(-60.0, 60.0)
        val base = voice(r, shift(targets[string], end), 0.3, string, hard = 0.0, sampleRate = rate)
        val slower = DoubleArray(base.decays.size) { base.decays[it] * 0.5 }
        val turning = r.nextDouble(0.3, 0.9)
        val v =
            PluckedVoice(
                base.hz,
                base.start,
                base.level,
                base.amps,
                base.phases,
                slower,
                base.stiffness,
                from - end,
                turning,
                string = string,
                truthGlides = true,
            )
        val scene = inRoom(r, rate, 3.0, listOf(v), i)
        return AcceptanceCase("pegturn#$i(${from.short()}->${end.short()}c)", scene, RigSetup(targets, r.maybe(string)))
    }

    /** One string is tapped, but another one is plucked. */
    private fun otherstring(
        r: Random,
        i: Int,
    ): AcceptanceCase {
        val (rate, targets, selected) = r.stage()
        val plucked = r.other(selected, targets.size)
        val v = voice(r, shift(targets[plucked], r.nextDouble(-12.0, 12.0)), 0.3, plucked, sampleRate = rate)
        val scene = inRoom(r, rate, 2.6, listOf(v), i)
        return AcceptanceCase("otherstring#$i(sel $selected plucked $plucked)", scene, RigSetup(targets, selected))
    }

    /** Every string in turn while the earlier ones still ring; nothing tapped. */
    private fun strum(
        r: Random,
        i: Int,
    ): AcceptanceCase {
        val rate = r.rate()
        val targets = r.targets()
        val body = Body(r)
        val order = targets.indices.shuffled(r)
        val voices =
            order.mapIndexed { k, s ->
                voice(r, shift(targets[s], r.detune().coerceIn(-40.0, 40.0)), 0.3 + k * 1.6, s, body = body, sampleRate = rate)
            }
        return AcceptanceCase("strum#$i", inRoom(r, rate, 0.5 + order.size * 1.6, voices, i), RigSetup(targets, -1))
    }

    /** The other open strings ring along quietly. */
    private fun sympathetic(
        r: Random,
        i: Int,
    ): AcceptanceCase {
        val (rate, targets, string) = r.stage()
        val body = Body(r)
        val c = r.detune()
        val main = voice(r, shift(targets[string], c), 0.3, string, body = body, sampleRate = rate)
        val others =
            targets.indices.filter { it != string }.map { s ->
                voice(
                    r,
                    shift(targets[s], r.nextDouble(-15.0, 15.0)),
                    0.32,
                    s,
                    level = main.level * r.nextDouble(0.01, 0.12),
                    body = body,
                    hard = 0.0,
                    main = false,
                    sampleRate = rate,
                )
            }
        val scene = inRoom(r, rate, 2.6, listOf(main) + others, i)
        return AcceptanceCase("sympathetic#$i(${c.short()}c)", scene, RigSetup(targets, r.maybe(string)))
    }

    /** Far from the phone, in a loud room. */
    private fun farnoisy(
        r: Random,
        i: Int,
    ): AcceptanceCase {
        val (rate, targets, string) = r.stage()
        val c = r.detune()
        val v = voice(r, shift(targets[string], c), 0.3, string, level = r.nextDouble(0.004, 0.03), sampleRate = rate)
        val louder = r.nextDouble(1.0, 6.0)
        val scene = inRoom(r, rate, 2.6, listOf(v), i, louder)
        return AcceptanceCase("farnoisy#$i(${c.short()}c)", scene, RigSetup(targets, r.maybe(string)))
    }

    /** A thin phone microphone and a banjo head that starve the low notes of their fundamental. */
    private fun thin(
        r: Random,
        i: Int,
    ): AcceptanceCase {
        val rate = r.rate()
        val targets = r.targets()
        val string = targets.indices.sortedBy { targets[it] }[r.nextInt(2)]
        val c = r.detune()
        val body = Body(r, highPassHz = r.nextDouble(300.0, 700.0))
        val v = voice(r, shift(targets[string], c), 0.3, string, body = body, sampleRate = rate)
        val scene = inRoom(r, rate, 2.6, listOf(v), i)
        return AcceptanceCase("thin#$i(${c.short()}c s$string)", scene, RigSetup(targets, r.maybe(string)))
    }

    /** A hand stops the string. */
    private fun muted(
        r: Random,
        i: Int,
    ): AcceptanceCase {
        val (rate, targets, string) = r.stage()
        val c = r.detune()
        val v = voice(r, shift(targets[string], c), 0.3, string, muteAt = 0.3 + r.nextDouble(0.3, 1.2), sampleRate = rate)
        return AcceptanceCase("muted#$i", inRoom(r, rate, 2.8, listOf(v), i), RigSetup(targets, r.maybe(string)))
    }

    /** The tapped string itself, far off: a new string, or a peg that slipped. */
    private fun faroff(
        r: Random,
        i: Int,
    ): AcceptanceCase {
        val (rate, targets, string) = r.stage()
        val c = r.nextDouble(104.0, 540.0) * (if (r.nextBoolean()) 1 else -1)
        val v = voice(r, shift(targets[string], c), 0.3, string, sampleRate = rate)
        val scene = inRoom(r, rate, 2.6, listOf(v), i)
        return AcceptanceCase(
            "faroff#$i(${c.short()}c s$string)",
            scene,
            RigSetup(targets, string, inputLatencyMs = r.nextDouble(5.0, 60.0)),
        )
    }

    /**
     * Another string rings on, any amount out of tune, when the string is plucked: its overtones sit next to
     * the string's own. It is between a thirtieth and more than half as loud, so it matters.
     */
    private fun ringpair(
        r: Random,
        i: Int,
    ): AcceptanceCase {
        val (rate, targets, string) = r.stage()
        val other = r.other(string, targets.size)
        val body = Body(r)
        val at = 0.3 + r.nextDouble(0.5, 1.6)
        val c = r.detune().coerceIn(-90.0, 90.0)
        val v = voice(r, shift(targets[string], c), at, string, body = body, sampleRate = rate)
        val detuned = shift(targets[other], r.nextDouble(-100.0, 100.0))
        val old = voice(r, detuned, 0.3, other, level = 1.0, body = body, hard = 0.0, sampleRate = rate)
        val ringing = ringingUnder(old, v, r.nextDouble(-1.5, -0.2))
        val scene = inRoom(r, rate, at + 2.3, listOf(ringing, v), i)
        return AcceptanceCase("ringpair#$i(${c.short()}c s$string over s$other)", scene, RigSetup(targets, r.maybe(string)))
    }

    /** [old] made as loud as 10^[power] of [v] at the moment that one is plucked. */
    private fun ringingUnder(
        old: PluckedVoice,
        v: PluckedVoice,
        power: Double,
    ) = PluckedVoice(
        old.hz,
        old.start,
        minOf(0.5, v.level * 10.0.pow(power) / old.levelAt(v.start)),
        old.amps,
        old.phases,
        old.decays,
        old.stiffness,
        old.glideCents,
        old.glideSeconds,
        old.beat,
        old.beatShare,
        string = old.string,
    )

    /** The scene from [skip] seconds on: the microphone starts to listen in the middle of it. */
    private fun from(
        whole: SoundScene,
        skip: Double,
        voices: List<PluckedVoice> = emptyList(),
    ) = object : SoundScene(whole.sampleRate, whole.seconds - skip, voices, whole.white, whole.pink, hum = whole.hum) {
        override fun render() = whole.render().let { it.copyOfRange((skip * sampleRate).toInt(), it.size) }
    }

    /** The microphone starts to listen while the string already rings: its pluck was not heard. */
    private fun midnote(
        r: Random,
        i: Int,
    ): AcceptanceCase {
        val (rate, targets, string) = r.stage()
        val skip = r.nextDouble(0.15, 0.7)
        val hz = shift(targets[string], r.detune().coerceIn(-90.0, 90.0))
        val v = voice(r, hz, 0.0, string, level = r.nextDouble(0.05, 0.3), main = false, sampleRate = rate)
        val scene = from(inRoom(r, rate, 3.2 + skip, listOf(v), i), skip)
        val setup = RigSetup(targets, r.maybe(string), expectHint = setOf(MicHint.PLUCK_AGAIN), expectHintByMs = 1500.0)
        return AcceptanceCase("midnote#$i(skip ${"%.2f".format(java.util.Locale.ROOT, skip)})", scene, setup)
    }

    /** Plucks too quiet to read, twice: the screen must say so. */
    private fun faint(
        r: Random,
        i: Int,
    ): AcceptanceCase {
        val (rate, targets, string) = r.stage()
        val body = Body(r)
        val level = r.nextDouble(0.00012, 0.00027)
        val gap = r.nextDouble(1.5, 3.5)
        val voices =
            listOf(0.4, 0.4 + gap).map {
                voice(
                    r,
                    shift(targets[string], r.nextDouble(-30.0, 30.0)),
                    it,
                    string,
                    level = level * r.nextDouble(0.8, 1.25),
                    body = body,
                    hard = 0.0,
                    main = false,
                    sampleRate = rate,
                )
            }
        val scene =
            SoundScene(
                rate,
                0.4 + gap + 2.5,
                voices,
                r.nextDouble(0.00001, 0.00003),
                r.nextDouble(0.0, 0.00002),
                50.0,
                0.0,
                r.nextDouble(60.0, 250.0),
                seed = i,
            )
        val setup =
            RigSetup(targets, r.maybe(string), expectHint = setOf(MicHint.COME_CLOSER), expectHintByMs = (0.4 + gap + 1.5) * 1000)
        return AcceptanceCase("faint#$i", scene, setup)
    }

    /** Quiet plucks in a quiet room: what the app says about them must be right; it may also say nothing. */
    private fun quiet(
        r: Random,
        i: Int,
    ): AcceptanceCase {
        val (rate, targets, string) = r.stage()
        val c = r.detune()
        val v = voice(r, shift(targets[string], c), 0.3, string, level = r.nextDouble(0.0004, 0.004), sampleRate = rate)
        val scene =
            SoundScene(
                rate,
                2.6,
                listOf(v),
                r.nextDouble(0.00002, 0.0002),
                r.nextDouble(0.0, 0.0002),
                50.0,
                if (r.nextInt(4) == 0) r.nextDouble(0.0, 0.0003) else 0.0,
                r.nextDouble(60.0, 250.0),
                seed = i,
            )
        return AcceptanceCase("quiet#$i(${c.short()}c)", scene, RigSetup(targets, r.maybe(string)))
    }

    /**
     * A note an octave over the highest string, beyond what the detector reads: it must not be taken for the
     * string. The targets are those of a mandolin, whose highest string is the highest of all.
     */
    private fun aboverange(
        r: Random,
        i: Int,
    ): AcceptanceCase {
        val rate = r.rate()
        val reference = r.nextInt(432, 447)
        val targets = listOf(196.0, 293.66, 440.0, 659.26).map { it * reference / 440.0 }
        val string = 3
        val steady = r.nextBoolean()
        val hz = shift(targets[string] * 2, r.nextDouble(-8.0, 8.0))
        val plucked = voice(r, hz, 0.3, -1, sampleRate = rate)
        val v =
            if (steady) {
                PluckedVoice(
                    plucked.hz,
                    plucked.start,
                    plucked.level,
                    doubleArrayOf(1.0, r.nextDouble(0.0, 0.3)),
                    doubleArrayOf(0.0, 1.0),
                    doubleArrayOf(r.nextDouble(0.3, 1.5), 2.0),
                )
            } else {
                plucked
            }
        val scene = inRoom(r, rate, 2.6, listOf(v), i)
        return AcceptanceCase("aboverange#$i(${hz.short()} Hz)", scene, RigSetup(targets, r.maybe(string)))
    }

    /** Two strings whose sound together repeats at the period of a third string, which is silent. */
    private fun commonperiod(
        r: Random,
        i: Int,
    ): AcceptanceCase {
        val rate = r.rate()
        val (p, q) = listOf(2 to 3, 3 to 4, 2 to 5, 3 to 5, 4 to 5)[r.nextInt(5)]
        val base = r.nextDouble(130.0, 660.0 / q)
        val targets = listOf(base, base * p, base * q, base * 1.26)
        val body = Body(r)
        val together = i % 3 == 0
        val at = if (together) 0.3 + r.nextDouble(0.0, 0.03) else 0.3 + r.nextDouble(0.4, 1.2)
        val first = if (r.nextBoolean()) 1 else 2
        val a = voice(r, shift(targets[first], r.nextDouble(-25.0, 25.0)), 0.3, first, body = body, hard = 0.0, sampleRate = rate)
        val b = voice(r, shift(targets[3 - first], r.nextDouble(-25.0, 25.0)), at, 3 - first, body = body, sampleRate = rate)
        // Together, only with the silent string tapped: with none, either of the two may be read.
        val selected = if (together || i % 3 == 1) 0 else -1
        val scene = inRoom(r, rate, at + 2.3, listOf(a, b), i)
        val how = if (together) "together" else "after"
        return AcceptanceCase("commonperiod#$i($p:$q $how sel $selected)", scene, RigSetup(targets, selected))
    }

    /** No string at all: room noise, hum, knocks and taps. */
    private fun nostring(
        r: Random,
        i: Int,
    ): AcceptanceCase {
        val rate = r.rate()
        val targets = r.targets()
        val knocks = List(r.nextInt(0, 6)) { knock(r, r.nextDouble(0.2, 3.5)) }
        val loud = 10.0.pow(r.nextDouble(0.0, 1.2))
        val scene =
            SoundScene(
                rate,
                4.0,
                knocks,
                r.nextDouble(0.0, 0.004) * loud,
                r.nextDouble(0.0, 0.004) * loud,
                if (r.nextBoolean()) 50.0 else 60.0,
                if (r.nextBoolean()) r.nextDouble(0.0, 0.002) * loud else 0.0,
                r.nextDouble(60.0, 250.0),
                seed = i,
            )
        return AcceptanceCase("nostring#$i", scene, RigSetup(targets, if (r.nextBoolean()) r.nextInt(targets.size) else -1))
    }

    /** A knock on the head, the table or the phone: a click and a thump with no string behind it. */
    private fun knock(
        r: Random,
        at: Double,
    ) = PluckedVoice(
        100.0,
        at,
        r.nextDouble(0.02, 0.5),
        doubleArrayOf(0.0),
        doubleArrayOf(0.0),
        doubleArrayOf(50.0),
        attackNoise = r.nextDouble(0.0, 2.0),
        thumpHz = r.nextDouble(90.0, 700.0),
        thump = r.nextDouble(0.0, 2.0),
        main = false,
    )

    /** Headphones that are not on the ears: Banjen's own tone reaches the microphone, fading in and then steady. */
    private fun leakalone(
        r: Random,
        i: Int,
    ): AcceptanceCase {
        val (rate, targets, string) = r.stage()
        val tone = ownTone(r, rate, 8.0, targets[string], r.nextDouble(0.004, 0.25), jumps = r.nextInt(3))
        return AcceptanceCase("leakalone#$i", inRoom(r, rate, 8.0, emptyList(), i, extra = tone), RigSetup(targets, string))
    }

    /** The same, and the player plucks over it. */
    private fun leakpluck(
        r: Random,
        i: Int,
    ): AcceptanceCase {
        val (rate, targets, string) = r.stage()
        val c = r.detune()
        val v = voice(r, shift(targets[string], c), 2.0, string, sampleRate = rate)
        val tone = ownTone(r, rate, 5.0, targets[string], v.level * r.nextDouble(0.02, 1.5), jumps = 0)
        val scene = inRoom(r, rate, 5.0, listOf(v), i, extra = tone)
        return AcceptanceCase("leakpluck#$i(${c.short()}c)", scene, RigSetup(targets, string, expectHeard = false))
    }

    /** A tone that does not fade: a keyboard, a pitch pipe, another tuner, a sung note. Sudden start, right pitch. */
    private fun sustained(
        r: Random,
        i: Int,
    ): AcceptanceCase {
        val (rate, targets, string) = r.stage()
        val hz = shift(targets[string], r.nextDouble(-8.0, 8.0))
        val amps = DoubleArray(8) { 1.0 / (it + 1.0).pow(r.nextDouble(0.5, 2.5)) }
        val level = r.nextDouble(0.01, 0.3)
        val over = r.nextDouble(0.0, 0.04)
        val wobble = r.nextDouble(0.0, 0.02)
        val from = (rate * 0.5).toInt()
        val scale = level / sqrt(amps.sumOf { it * it } / 2)
        val tone =
            FloatArray((rate * 6.0).toInt()) { index ->
                if (index < from) {
                    0f
                } else {
                    val t = (index - from).toDouble() / rate
                    val env = minOf(1.0, t / 0.004) * (1 + over * exp(-t / 0.05)) * (1 + wobble * sin(2 * PI * 5 * t))
                    var sum = 0.0
                    for (k in amps.indices) sum += amps[k] * sin(2 * PI * hz * (k + 1) * t)
                    (scale * env * sum).toFloat()
                }
            }
        val scene = inRoom(r, rate, 6.0, emptyList(), i, extra = tone)
        return AcceptanceCase("sustained#$i", scene, RigSetup(targets, r.maybe(string)))
    }

    /** On the phone's speaker the app plays its tone and listens in turns; nobody plucks. */
    private fun speakeralone(
        r: Random,
        i: Int,
    ): AcceptanceCase {
        val rate = r.rate()
        val targets = r.targets()
        val (white, pink, hum) = r.room()
        val scene = SoundScene(rate, 16.0, emptyList(), white, pink, 50.0, hum, r.nextDouble(60.0, 250.0), seed = i)
        return AcceptanceCase("speakeralone#$i", scene, onSpeaker(r, targets, r.nextInt(targets.size)))
    }

    private fun onSpeaker(
        r: Random,
        targets: List<Double>,
        string: Int,
    ) = RigSetup(
        targets,
        string,
        headphones = false,
        leak = r.nextDouble(0.01, 0.4),
        outputLatencyMs = r.speakerDelay(),
        roomMs = r.nextDouble(100.0, 900.0),
        roomShare = r.nextDouble(0.01, 0.15),
        expectHeard = false,
    )

    /** The same with a player: plucks fall anywhere, also into the tone. */
    private fun speakerpluck(
        r: Random,
        i: Int,
    ): AcceptanceCase {
        val (rate, targets, string) = r.stage()
        val voices = plucksAnywhere(r, rate, targets[string], string, 14.0)
        return AcceptanceCase("speakerpluck#$i", inRoom(r, rate, 16.0, voices, i), onSpeaker(r, targets, string))
    }

    /** Plucks of one string at any time up to [last]; after the second, the peg brings it nearer to its note. */
    private fun plucksAnywhere(
        r: Random,
        rate: Int,
        target: Double,
        string: Int,
        last: Double,
    ): List<PluckedVoice> {
        val body = Body(r)
        var at = r.nextDouble(0.5, 3.5)
        val voices = ArrayList<PluckedVoice>()
        val from = r.detune()
        while (at < last) {
            val c = if (voices.size < 2) from else from * r.nextDouble(0.0, 0.5)
            val next = at + r.nextDouble(1.2, 4.0)
            voices += voice(r, shift(target, c), at, string, body = body, muteAt = next, sampleRate = rate)
            at = next
        }
        return voices
    }

    /** Headphones that leak, or a speaker the phone takes for headphones: the tone plays while the app listens. */
    private fun hpleakalone(
        r: Random,
        i: Int,
    ): AcceptanceCase {
        val rate = r.rate()
        val targets = r.targets()
        val (white, pink, hum) = r.room()
        val scene = SoundScene(rate, 14.0, emptyList(), white, pink, 50.0, hum, r.nextDouble(60.0, 250.0), seed = i)
        return AcceptanceCase("hpleakalone#$i", scene, leaking(r, targets, r.nextInt(targets.size)))
    }

    private fun leaking(
        r: Random,
        targets: List<Double>,
        string: Int,
        from: Double = -2.5,
        to: Double = -0.4,
    ) = RigSetup(
        targets,
        string,
        leak = 10.0.pow(r.nextDouble(from, to)),
        outputLatencyMs = r.nextDouble(20.0, 350.0),
        roomMs = r.nextDouble(100.0, 900.0),
        roomShare = r.nextDouble(0.01, 0.15),
        expectHeard = false,
    )

    /** The same with a player. */
    private fun hpleakpluck(
        r: Random,
        i: Int,
    ): AcceptanceCase {
        val (rate, targets, string) = r.stage()
        val voices = plucksAnywhere(r, rate, targets[string], string, 14.0)
        return AcceptanceCase("hpleakpluck#$i", inRoom(r, rate, 16.0, voices, i), leaking(r, targets, string))
    }

    /** The tapped string's neighbour in pitch is plucked, and it is far from its own note too: it could pass for this one. */
    private fun neighbour(
        r: Random,
        i: Int,
    ): AcceptanceCase {
        val rate = r.rate()
        val targets = r.targets()
        val order = targets.indices.sortedBy { targets[it] }
        val low = r.nextInt(order.size - 1)
        val lower = r.nextBoolean()
        val selected = order[if (lower) low + 1 else low]
        val plucked = order[if (lower) low else low + 1]
        // Mostly towards the tapped string, where the two are easiest to mix up.
        val towards = if (lower) 1 else -1
        val c = r.nextDouble(35.0, 90.0) * (if (r.nextInt(4) == 0) -towards else towards)
        val v = voice(r, shift(targets[plucked], c), 0.3, plucked, sampleRate = rate)
        val scene = inRoom(r, rate, 2.6, listOf(v), i)
        return AcceptanceCase("neighbour#$i(sel $selected plucked $plucked ${c.short()}c)", scene, RigSetup(targets, selected))
    }

    /** A string that is a little off, over another one that is in tune and rings on 10 to 14 dB under it. */
    private fun tunedneighbour(
        r: Random,
        i: Int,
    ): AcceptanceCase {
        val (rate, targets, string) = r.stage()
        val other = r.other(string, targets.size)
        val body = Body(r)
        val at = 0.3 + r.nextDouble(0.5, 1.6)
        val c = r.nextDouble(15.0, 40.0) * (if (r.nextBoolean()) 1 else -1)
        val v = voice(r, shift(targets[string], c), at, string, body = body, sampleRate = rate)
        val tuned = shift(targets[other], r.nextDouble(-3.0, 3.0))
        val old = voice(r, tuned, 0.3, other, level = 1.0, body = body, hard = 0.0, sampleRate = rate)
        val scene = inRoom(r, rate, at + 2.3, listOf(ringingUnder(old, v, r.nextDouble(-0.7, -0.5)), v), i)
        return AcceptanceCase("tunedneighbour#$i(${c.short()}c s$string over s$other)", scene, RigSetup(targets, r.maybe(string)))
    }

    /** Plucked again while "Right there" is still earning its "In tune"; in half of the scenes the peg slipped. */
    private fun holdrepluck(
        r: Random,
        i: Int,
    ): AcceptanceCase {
        val (rate, targets, string) = r.stage()
        val body = Body(r)
        val c = r.nextDouble(-6.0, 6.0)
        val slipped = r.nextBoolean()
        val then = if (slipped) r.nextDouble(17.0, 45.0) * (if (r.nextBoolean()) 1 else -1) else c
        val again = 0.3 + r.nextDouble(0.25, 0.6)
        val starts = if (slipped) listOf(0.3, again) else listOf(0.3, again, again + r.nextDouble(0.25, 0.6))
        val steps = starts.indices.map { if (it == 0) c else then }
        val voices = replucks(r, rate, targets[string], string, body, steps, starts)
        val scene = inRoom(r, rate, starts.last() + 2.3, voices, i)
        return AcceptanceCase("holdrepluck#$i(${c.short()}c, ${then.short()}c)", scene, RigSetup(targets, r.maybe(string)))
    }

    /** The string rings already when the microphone starts to listen, and is then plucked again. */
    private fun midrepluck(
        r: Random,
        i: Int,
    ): AcceptanceCase {
        val (rate, targets, string) = r.stage()
        val skip = r.nextDouble(0.15, 0.7)
        val body = Body(r)
        val again = skip + r.nextDouble(0.3, 1.2)
        val c = r.detune().coerceIn(-90.0, 90.0)
        val hz = targets[string]
        val old = voice(r, shift(hz, r.nextDouble(-90.0, 90.0)), 0.0, string, body = body, main = false, muteAt = again, sampleRate = rate)
        val v = voice(r, shift(hz, c), again, string, body = body, sampleRate = rate)
        val whole = inRoom(r, rate, again + 2.3, listOf(old, v), i)
        val scene = from(whole, skip, listOf(old.with(start = -skip, muteAt = again - skip), v.with(start = again - skip)))
        return AcceptanceCase("midrepluck#$i(${c.short()}c s$string)", scene, RigSetup(targets, r.maybe(string)))
    }

    /** Soft plucks of a string that dies away quickly, one after the other, as a beginner's banjo sounds. */
    private fun shortsoft(
        r: Random,
        i: Int,
    ): AcceptanceCase {
        val (rate, targets, string) = r.stage()
        val body = Body(r)
        val c = if (r.nextBoolean()) r.nextDouble(-5.0, 5.0) else r.detune()
        val fastest = r.nextDouble(5.0, 15.0)
        val level = r.nextDouble(0.008, 0.03)
        val voices =
            replucks(r, rate, targets[string], string, body, List(3) { c }, List(3) { 0.3 + it * 1.3 }).map {
                val faster = fastest / it.decays.min()
                it.with(level = level * r.nextDouble(0.8, 1.25), decays = DoubleArray(it.decays.size) { k -> it.decays[k] * faster })
            }
        val room = SoundScene(rate, 4.4, voices, r.nextDouble(0.0001, 0.0006), r.nextDouble(0.0, 0.0006), seed = i)
        return AcceptanceCase("shortsoft#$i(${c.short()}c)", room, RigSetup(targets, r.maybe(string)))
    }

    /** Plucked as hard as it goes: the string starts up to 25 cents sharp and takes its time to settle. */
    private fun hardpluck(
        r: Random,
        i: Int,
    ): AcceptanceCase {
        val (rate, targets, string) = r.stage()
        // Settled in tune or just under it: the start is sharp, the string is not.
        val c = r.nextDouble(-28.0, 14.0)
        val v = voice(r, shift(targets[string], c), 0.3, string, level = r.nextDouble(0.1, 0.4), hard = 1.0, sampleRate = rate)
        val scene = inRoom(r, rate, 2.6, listOf(v), i)
        return AcceptanceCase("hardpluck#$i(${c.short()}c)", scene, RigSetup(targets, r.maybe(string)))
    }

    /** A beep of 25 ms while the string rings, at any pitch: often next to the string or on another one. */
    private fun blip(
        r: Random,
        i: Int,
    ): AcceptanceCase {
        val (rate, targets, string) = r.stage()
        val c = r.detune().coerceIn(-90.0, 90.0)
        val v = voice(r, shift(targets[string], c), 0.3, string, sampleRate = rate)
        val hz =
            when (r.nextInt(3)) {
                0 -> shift(targets[string], r.nextDouble(-120.0, 120.0))
                1 -> targets[r.nextInt(targets.size)]
                else -> r.nextDouble(120.0, 900.0)
            }
        val at = r.nextDouble(0.5, 1.2)
        val loud = v.level * 10.0.pow(r.nextDouble(-0.5, 0.5))
        val beep =
            FloatArray((rate * 2.6).toInt()) {
                val t = it.toDouble() / rate - at
                if (t in
                    0.0..BLIP_SECONDS
                ) {
                    (loud * sin(2 * PI * hz * t) * minOf(1.0, t / 0.002, (BLIP_SECONDS - t) / 0.002)).toFloat()
                } else {
                    0f
                }
            }
        val scene = inRoom(r, rate, 2.6, listOf(v), i, extra = beep)
        return AcceptanceCase("blip#$i(${c.short()}c, ${hz.short()} Hz)", scene, RigSetup(targets, r.maybe(string)))
    }

    private const val BLIP_SECONDS = 0.025

    /** Hum of a lamp, a fridge or an amplifier with its overtones, also right at a string's pitch; it may be switched on. */
    private fun humtone(
        r: Random,
        i: Int,
    ): AcceptanceCase {
        val (rate, targets, string) = r.stage()
        val hz = if (r.nextBoolean()) r.nextDouble(50.0, 300.0) else shift(targets[string] / r.nextInt(1, 4), r.nextDouble(-40.0, 40.0))
        val level = 10.0.pow(r.nextDouble(-3.0, -1.0))
        val on = if (r.nextBoolean()) r.nextDouble(0.5, 1.5) else -1.0
        val parts = DoubleArray(6) { r.nextDouble(0.1, 1.0) }
        val scale = level / sqrt(parts.sumOf { it * it } / 2)
        val hum =
            FloatArray((rate * 4.0).toInt()) {
                val t = it.toDouble() / rate
                var sum = 0.0
                for (k in parts.indices) sum += parts[k] * sin(2 * PI * hz * (k + 1) * t + k)
                (scale * sum * ((t - on) / 0.02).coerceIn(0.0, 1.0)).toFloat()
            }
        val scene = inRoom(r, rate, 4.0, emptyList(), i, extra = hum)
        return AcceptanceCase("humtone#$i(${hz.short()} Hz)", scene, RigSetup(targets, r.maybe(string)))
    }

    /** A microphone that is switched off for the whole phone: exact silence. The screen has to say so. */
    private fun zeros(
        r: Random,
        i: Int,
    ): AcceptanceCase {
        val (rate, targets, string) = r.stage()
        val setup = RigSetup(targets, r.maybe(string), expectHint = setOf(MicHint.SILENCED, MicHint.NO_SOUND), expectHintByMs = 3000.0)
        return AcceptanceCase("zeros#$i", SoundScene(rate, 3.2, emptyList(), seed = i), setup)
    }

    /** A phone that takes quiet sound for noise and hands over zeros instead: the string is cut off as it fades. */
    private fun gated(
        r: Random,
        i: Int,
    ): AcceptanceCase {
        val (rate, targets, string) = r.stage()
        val c = r.detune()
        val threshold = r.nextDouble(0.002, 0.02)
        val v = voice(r, shift(targets[string], c), 0.8, string, sampleRate = rate)
        val open = inRoom(r, rate, 3.2, listOf(v), i)
        val scene =
            object : SoundScene(rate, open.seconds, open.voices, open.white, open.pink, hum = open.hum) {
                override fun render(): FloatArray {
                    val samples = open.render()
                    var loudness = 0.0
                    // Opens at once, closes over about 20 ms, as a noise gate does.
                    for (k in samples.indices) {
                        loudness = maxOf(abs(samples[k].toDouble()), loudness * (1 - 1 / (0.02 * rate)))
                        if (loudness < threshold) samples[k] = 0f
                    }
                    return samples
                }
            }
        return AcceptanceCase("gated#$i(${c.short()}c)", scene, RigSetup(targets, r.maybe(string)))
    }

    /** A phone that hands over its sound in bursts of 20 to 60 ms, and a screen that draws at 30 a second. */
    private fun burst(
        r: Random,
        i: Int,
    ): AcceptanceCase {
        val (rate, targets, string) = r.stage()
        val c = r.detune()
        val v = voice(r, shift(targets[string], c), 0.3, string, sampleRate = rate)
        val scene = inRoom(r, rate, 2.6, listOf(v), i)
        val tick = if (r.nextBoolean()) 1000.0 / 30 else 1000.0 / 60
        val setup =
            RigSetup(targets, r.maybe(string), inputLatencyMs = r.nextDouble(5.0, 60.0), tickMs = tick, burstMs = r.nextDouble(20.0, 60.0))
        return AcceptanceCase("burst#$i(${c.short()}c s$string)", scene, setup)
    }

    /** The phone gives the listening no turn for a while; the string is plucked twice, and one of the plucks may fall into it. */
    private fun stall(
        r: Random,
        i: Int,
    ): AcceptanceCase {
        val (rate, targets, string) = r.stage()
        val body = Body(r)
        val c = r.detune().coerceIn(-90.0, 90.0)
        val starts = listOf(0.3, 0.3 + r.nextDouble(0.9, 1.5))
        val voices = replucks(r, rate, targets[string], string, body, listOf(c, c), starts)
        val scene = inRoom(r, rate, starts.last() + 2.3, voices, i)
        val from = r.nextDouble(200.0, 2000.0)
        val setup =
            RigSetup(targets, r.maybe(string), stallFromMs = from, stallToMs = from + r.nextDouble(80.0, 800.0), expectHeard = false)
        return AcceptanceCase("stall#$i(${c.short()}c)", scene, setup)
    }

    /** A string that is in tune slips, and its next pluck begins while the listening gets no turn. */
    private fun stallslip(
        r: Random,
        i: Int,
    ): AcceptanceCase {
        val (rate, targets, string) = r.stage()
        val body = Body(r)
        val c = r.nextDouble(20.0, 45.0) * (if (r.nextBoolean()) 1 else -1)
        val starts = listOf(0.3, 0.3 + r.nextDouble(1.0, 1.6))
        val voices = replucks(r, rate, targets[string], string, body, listOf(r.nextDouble(-5.0, 5.0), c), starts)
        val scene = inRoom(r, rate, starts.last() + 2.3, voices, i)
        val setup =
            RigSetup(
                targets,
                r.maybe(string),
                stallFromMs = starts.last() * 1000 - r.nextDouble(50.0, 200.0),
                stallToMs = starts.last() * 1000 + r.nextDouble(50.0, 200.0),
                expectHeard = false,
            )
        return AcceptanceCase("stallslip#$i(${c.short()}c)", scene, setup)
    }

    /** A Bluetooth speaker that plays the tone 250 to 700 ms late: it still sounds when the app's turn to listen begins. */
    private fun speakerlate(
        r: Random,
        i: Int,
    ): AcceptanceCase {
        val (rate, targets, string) = r.stage()
        val voices = if (r.nextBoolean()) plucksAnywhere(r, rate, targets[string], string, 8.0) else emptyList()
        val scene = inRoom(r, rate, 10.0, voices, i)
        val setup =
            RigSetup(
                targets,
                string,
                headphones = false,
                leak = r.nextDouble(0.01, 0.4),
                outputLatencyMs = r.nextDouble(250.0, 700.0),
                roomMs = r.nextDouble(100.0, 900.0),
                roomShare = r.nextDouble(0.01, 0.15),
                expectHeard = false,
            )
        return AcceptanceCase("speakerlate#$i(${voices.size} plucks)", scene, setup)
    }

    /** Headphones that leak very little, down to 60 dB under full scale, into a quiet room. */
    private fun hpleakfaint(
        r: Random,
        i: Int,
    ): AcceptanceCase {
        val (rate, targets, string) = r.stage()
        val voices = if (r.nextBoolean()) plucksAnywhere(r, rate, targets[string], string, 6.0) else emptyList()
        val scene = SoundScene(rate, 8.0, voices, r.nextDouble(0.00002, 0.0005), r.nextDouble(0.0, 0.0005), seed = i)
        return AcceptanceCase("hpleakfaint#$i(${voices.size} plucks)", scene, leaking(r, targets, string, -3.0, -2.5))
    }
}
