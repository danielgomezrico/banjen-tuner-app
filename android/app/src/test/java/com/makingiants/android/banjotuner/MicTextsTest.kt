package com.makingiants.android.banjotuner

import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The texts in the four languages: a missing one would show English in the middle of a sentence. */
class MicTextsTest {
    private val languages = listOf("values", "values-es", "values-pt", "values-it")

    /** Gradle runs unit tests in the module, other tools in the project or above it. */
    private val res: File =
        generateSequence(File("").absoluteFile) { it.parentFile }
            .flatMap { sequenceOf("src/main/res", "app/src/main/res", "android/app/src/main/res").map(it::resolve) }
            .first { it.resolve("values/strings.xml").isFile }

    private fun texts(folder: String): Map<String, String> {
        val document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(res.resolve("$folder/strings.xml"))
        val nodes = document.getElementsByTagName("string")
        return (0 until nodes.length)
            .map { nodes.item(it) as Element }
            .filter { it.getAttribute("translatable") != "false" }
            .associate { it.getAttribute("name") to it.textContent }
    }

    private fun arguments(text: String) =
        Regex("%(\\d+\\$)?[a-zA-Z]")
            .findAll(text)
            .map { it.value }
            .sorted()
            .toList()

    @Test
    fun `every language has every text with the same arguments`() {
        val english = texts("values")
        assertTrue(english.size > 40, "only ${english.size} texts found in $res")
        for (language in languages.drop(1)) {
            val translated = texts(language)
            assertEquals(english.keys, translated.keys, language)
            for ((name, text) in english) assertEquals(arguments(text), arguments(translated.getValue(name)), "$language $name")
        }
    }

    @Test
    fun `the big words stay short enough to stand beside a string`() {
        for (language in languages) {
            for ((name, text) in texts(language)) {
                if (!name.startsWith("mic_word_")) continue
                val lines = text.split("\\n")
                assertTrue(lines.size <= 3 && lines.all { it.length <= 20 }, "$language $name: $text")
            }
        }
    }

    @Test
    fun `no jargon, no blame and no promise`() {
        val words =
            Regex("\\b(hz|hertz|cents?|error|denied|blocked|bloquead[oa]|bloccato|permission denied|100)\\b", RegexOption.IGNORE_CASE)
        for (language in languages) {
            for ((name, text) in texts(language)) {
                if (name.startsWith("mic_")) assertFalse(words.containsMatchIn(text), "$language $name: $text")
            }
        }
    }
}
