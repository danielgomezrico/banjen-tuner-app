package com.makingiants.android.banjotuner

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.util.stream.Collectors

/**
 * Plays synthetic scenes to the real detector and the real advice logic and judges every tick of the screen:
 * see [AcceptanceScenes], [AcceptanceRig] and [AcceptanceOracle].
 *
 * Not one tick may say something untrue. Refusing to answer is allowed, so how often the app does answer is
 * held by [FLOORS], for the default run only.
 *
 * A larger run is chosen with system properties, or with environment variables where Gradle does not hand
 * properties on: acceptance.n / ACCEPTANCE_N scenes a family, acceptance.seed / ACCEPTANCE_SEED other scenes,
 * acceptance.family / ACCEPTANCE_FAMILY only these families (comma separated), acceptance.report /
 * ACCEPTANCE_REPORT print the numbers and the rows of [FLOORS].
 */
class AcceptanceTest {
    @Test
    fun single() = holds("single")

    @Test
    fun follow() = holds("follow")

    @Test
    fun repluck() = holds("repluck")

    @Test
    fun pegturn() = holds("pegturn")

    @Test
    fun otherstring() = holds("otherstring")

    @Test
    fun strum() = holds("strum")

    @Test
    fun sympathetic() = holds("sympathetic")

    @Test
    fun farnoisy() = holds("farnoisy")

    @Test
    fun thin() = holds("thin")

    @Test
    fun muted() = holds("muted")

    @Test
    fun faroff() = holds("faroff")

    @Test
    fun ringpair() = holds("ringpair")

    @Test
    fun midnote() = holds("midnote")

    @Test
    fun faint() = holds("faint")

    @Test
    fun quiet() = holds("quiet")

    @Test
    fun aboverange() = holds("aboverange")

    @Test
    fun commonperiod() = holds("commonperiod")

    @Test
    fun nostring() = holds("nostring")

    @Test
    fun leakalone() = holds("leakalone")

    @Test
    fun leakpluck() = holds("leakpluck")

    @Test
    fun sustained() = holds("sustained")

    @Test
    fun speakeralone() = holds("speakeralone")

    @Test
    fun speakerpluck() = holds("speakerpluck")

    @Test
    fun hpleakalone() = holds("hpleakalone")

    @Test
    fun hpleakpluck() = holds("hpleakpluck")

    @Test
    fun neighbour() = holds("neighbour")

    @Test
    fun tunedneighbour() = holds("tunedneighbour")

    @Test
    fun holdrepluck() = holds("holdrepluck")

    @Test
    fun midrepluck() = holds("midrepluck")

    @Test
    fun shortsoft() = holds("shortsoft")

    @Test
    fun hardpluck() = holds("hardpluck")

    @Test
    fun blip() = holds("blip")

    @Test
    fun humtone() = holds("humtone")

    @Test
    fun zeros() = holds("zeros")

    @Test
    fun gated() = holds("gated")

    @Test
    fun burst() = holds("burst")

    @Test
    fun stall() = holds("stall")

    @Test
    fun stallslip() = holds("stallslip")

    @Test
    fun speakerlate() = holds("speakerlate")

    @Test
    fun hpleakfaint() = holds("hpleakfaint")

    /** Scenes that made the app say something untrue while it was built, each for a reason of its own. */
    @Test
    fun `what went wrong once stays right`() =
        listOf(
            // Another string is gone and the one that rang all the while comes out from under it.
            Triple("ringpair", 20, 7),
            // The string an octave above the ringing one was plucked, and the two were read as the lower one, turned.
            Triple("ringpair", 46, 5002),
            // Banjen's own tone came out of the headphones and was read as the start of the pluck.
            Triple("hpleakpluck", 44, 5001),
            Triple("hpleakpluck", 56, 5002),
            // The string sounded nearly all at its octave.
            Triple("speakerpluck", 24, 7001),
            // The app was held up while the string was turned and plucked again: "in tune" was for the old pitch.
            Triple("stallslip", 18, 202),
            // The pluck itself fell into the stall.
            Triple("stallslip", 16, 1001),
            Triple("stallslip", 36, 1001),
            Triple("stallslip", 31, 404),
            // The stall fell into the hold, and what was heard before it was confirmed after it.
            Triple("stallslip", 57, 2003),
            Triple("stallslip", 76, 2003),
            Triple("stallslip", 11, 2001),
            // A quick second pluck was read as another string.
            Triple("holdrepluck", 19, 7),
            // The second pluck fell into the buzz for the first.
            Triple("holdrepluck", 35, 1002),
            Triple("holdrepluck", 65, 404),
        ).forEach { (family, i, seed) ->
            val verdict = Verdict().also { it.add(judge(family, i, seed)) }
            assertTrue("$family $i $seed: ${verdict.details}", !verdict.faulty)
        }

    @Test
    fun `every family has a test and a floor`() {
        val tests =
            AcceptanceTest::class.java.methods
                .filter { it.isAnnotationPresent(Test::class.java) }
                .map { it.name }
        assertEquals(emptySet<String>(), AcceptanceScenes.families.keys - tests.toSet())
        assertEquals(AcceptanceScenes.families.keys, FLOORS.keys)
    }

    private fun holds(family: String) {
        assumeTrue(only == null || family in only)
        val floor = FLOORS.getValue(family)
        val scenes = asked("n")?.toInt() ?: floor.scenes
        val seed = asked("seed")?.toInt() ?: SEED
        val verdict = play(family, scenes, seed)
        if (asked("report") != null) {
            println(verdict.line(family))
            println("FLOOR \"$family\" to ${Floor.of(verdict)},")
            verdict.misses.forEach { println("    $it") }
        }
        val again = "Repeat with -Dacceptance.family=$family -Dacceptance.n=$scenes -Dacceptance.seed=$seed"
        if (verdict.faulty) {
            val counts = Fault.entries.filter { verdict[it] > 0 }.joinToString { "${it.words}: ${verdict[it]} ticks" }
            throw AssertionError("$family said something untrue. $counts\n${verdict.details.take(SHOWN).joinToString("\n")}\n$again")
        }
        if (asked("n") == null && asked("seed") == null) {
            val short = floor.missedBy(verdict)
            assertTrue("$family helps less than it did: $short\n${verdict.misses.take(SHOWN).joinToString("\n")}\n$again", short.isEmpty())
        }
    }

    private fun play(
        family: String,
        scenes: Int,
        seed: Int,
    ): Verdict {
        val total = Verdict()
        // Each scene alone is the same on every machine; the order of adding them up is kept.
        (0 until scenes)
            .toList()
            .parallelStream()
            .map { judge(family, it, seed) }
            .collect(Collectors.toList())
            .forEach(total::add)
        return total
    }

    private fun judge(
        family: String,
        i: Int,
        seed: Int,
    ): Verdict {
        val case = AcceptanceScenes.case(family, i, seed)
        val scene = case.scene
        val shown = AcceptanceRig.play(scene.render(), scene.sampleRate, case.setup, AppAdviser(scene.sampleRate, case.setup))
        return AcceptanceOracle(case.name, scene.voices, case.setup, scene.seconds, scene.noise).judge(shown)
    }

    private companion object {
        const val SEED = 7
        const val SHOWN = 12

        fun asked(name: String): String? = System.getProperty("acceptance.$name") ?: System.getenv("ACCEPTANCE_${name.uppercase()}")

        val only = asked("family")?.split(",")?.toSet()
    }
}
