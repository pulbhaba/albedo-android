package org.akbo.albedo.novels

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Keeps the English and Sinhala resources complete and consistent beyond what lint checks: the same
 * placeholders in every translation, plural forms that show the number, no English left in the
 * Sinhala file, the web app's vocabulary, and no hard-coded text in the UI code.
 */
class StringResourcesTest {
    private val module = listOf(File("."), File("app")).first { File(it, "src/main/res/values").isDirectory }
    private val english = Resources.read(File(module, "src/main/res/values/strings.xml"))
    private val sinhala = Resources.read(File(module, "src/main/res/values-si/strings.xml"))

    @Test
    fun `both languages have the same strings and plurals`() {
        assertEquals(english.strings.keys, sinhala.strings.keys)
        assertEquals(english.plurals.keys, sinhala.plurals.keys)
    }

    @Test
    fun `translations keep the placeholders of the English text`() {
        for ((name, text) in english.strings) {
            assertEquals(name, placeholders(text), placeholders(sinhala.strings.getValue(name)))
        }
        for ((name, items) in english.plurals + sinhala.plurals) {
            val expected = placeholders(english.plurals.getValue(name).getValue("other"))
            for ((quantity, text) in items) {
                assertEquals("$name/$quantity", expected, placeholders(text))
            }
        }
    }

    @Test
    fun `plurals have the one and other forms and show the number`() {
        // Sinhala "one" also covers 0, so every form shows the number rather than spelling it out.
        for (resources in listOf(english, sinhala)) {
            for ((name, items) in resources.plurals) {
                assertEquals(name, setOf("one", "other"), items.keys)
                for ((quantity, text) in items) {
                    assertTrue("$name/$quantity has no number", COUNT.containsMatchIn(text))
                }
            }
        }
    }

    @Test
    fun `counts are grouped by the language's number format`() {
        for ((name, items) in english.plurals + sinhala.plurals) {
            for ((quantity, text) in items) {
                val ungrouped = Regex("%(\\d+\\$)?d").findAll(text).map { it.value }.toList()
                assertTrue("$name/$quantity: group counts with %1\$,d", ungrouped.isEmpty())
            }
        }
    }

    @Test
    fun `no English is left in the Sinhala strings`() {
        val untranslated =
            sinhala.strings
                .filter { (name, text) -> text == english.strings[name] && LATIN_WORD.containsMatchIn(text) }
                .keys - SAME_IN_BOTH
        assertEquals(emptySet<String>(), untranslated)
    }

    @Test
    fun `terms match the web app`() {
        // Novels and chapters, never books or manuscripts; "ebook" (ඉ-පොත්) names an edition.
        for ((name, text) in english.allTexts()) {
            assertTrue("$name says book or manuscript", !Regex("(?i)\\b(books?|manuscripts?)\\b").containsMatchIn(text))
        }
        for ((name, text) in sinhala.allTexts()) {
            assertTrue("$name says පොත", !Regex("(?<!ඉ-)පොත").containsMatchIn(text))
        }
    }

    @Test
    fun `UI code has no hard-coded text`() {
        val ui = File(module, "src/main/java/org/akbo/albedo/novels/ui")
        val found =
            ui
                .walkTopDown()
                .filter { it.extension == "kt" }
                .flatMap { file ->
                    file.readLines().withIndex().mapNotNull { (index, line) ->
                        val code = line.substringBefore("//")
                        val hardCoded = HARD_CODED.any { it.containsMatchIn(code) }
                        "${file.name}:${index + 1}: ${line.trim()}".takeIf { hardCoded }
                    }
                }.toList()
        assertEquals(emptyList<String>(), found)
    }

    private class Resources(
        val strings: Map<String, String>,
        val plurals: Map<String, Map<String, String>>,
    ) {
        fun allTexts(): Map<String, String> =
            strings + plurals.flatMap { (name, items) -> items.map { (quantity, text) -> "$name/$quantity" to text } }

        companion object {
            fun read(file: File): Resources {
                val root =
                    DocumentBuilderFactory
                        .newInstance()
                        .newDocumentBuilder()
                        .parse(file)
                        .documentElement
                val elements = children(root).filter { it.getAttribute("translatable") != "false" }
                return Resources(
                    strings =
                        elements
                            .filter { it.tagName == "string" }
                            .associate { it.getAttribute("name") to it.textContent },
                    plurals =
                        elements
                            .filter { it.tagName == "plurals" }
                            .associate { plural ->
                                plural.getAttribute("name") to
                                    children(plural).associate { it.getAttribute("quantity") to it.textContent }
                            },
                )
            }

            private fun children(element: Element): List<Element> =
                element.childNodes.let { nodes -> (0 until nodes.length).map(nodes::item) }.filterIsInstance<Element>()
        }
    }

    private companion object {
        val PLACEHOLDER = Regex("%(\\d+\\$)?[-#+ 0,(]*\\d*(\\.\\d+)?[a-zA-Z%]")
        val COUNT = Regex("%(\\d+\\$)?,?d")
        val LATIN_WORD = Regex("[A-Za-z]{2,}")

        /** Names and codes that are the same in both languages. */
        val SAME_IN_BOTH = setOf("admin_detail_isbn", "admin_genre_slug_placeholder")

        /** A string literal with letters passed as visible or spoken text. */
        val HARD_CODED =
            listOf(
                Regex("\\bText\\(\\s*\"[^\"]*\\p{L}"),
                Regex("\\b(text|label|title|contentDescription|placeholder|stateDescription)\\s*=\\s*\"[^\"]*\\p{L}"),
            )

        fun placeholders(text: String): List<String> =
            PLACEHOLDER
                .findAll(text)
                .map { it.value }
                .sorted()
                .toList()
    }
}
