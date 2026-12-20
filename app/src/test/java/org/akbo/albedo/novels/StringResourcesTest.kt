package org.akbo.albedo.novels

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Keeps the English and Sinhala resources complete and consistent beyond what lint checks: the same
 * placeholders in every translation, plural forms that show the number, grouped counts, no English
 * left in the Sinhala file, one term per concept, and no hard-coded text in the UI code.
 */
class StringResourcesTest {
    private val module = listOf(File("."), File("app")).first { File(it, "src/main/res/values").isDirectory }
    private val english = Resources.read(File(module, "src/main/res/values/strings.xml"))
    private val sinhala = Resources.read(File(module, "src/main/res/values-si/strings.xml"))
    private val languages = listOf("en" to english, "si" to sinhala)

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
        for ((language, resources) in languages) {
            for ((name, items) in resources.plurals) {
                val expected = placeholders(english.plurals.getValue(name).getValue("other"))
                for ((quantity, text) in items) {
                    assertEquals("$language $name/$quantity", expected, placeholders(text))
                }
            }
        }
    }

    @Test
    fun `plurals have the one and other forms and show the number`() {
        // Sinhala "one" also covers 0, so every form shows the number rather than spelling it out.
        for ((language, resources) in languages) {
            for ((name, items) in resources.plurals) {
                assertEquals("$language $name", setOf("one", "other"), items.keys)
                for ((quantity, text) in items) {
                    assertTrue("$language $name/$quantity has no number", COUNT.containsMatchIn(text))
                }
            }
        }
    }

    @Test
    fun `counts are grouped by the language's number format`() {
        for ((language, resources) in languages) {
            for ((name, text) in resources.allTexts()) {
                if (name.substringBefore('/') in NOT_COUNTS) continue
                val ungrouped = UNGROUPED.findAll(text).map { it.value }.toList()
                assertEquals("$language $name: group counts with %1\$,d", emptyList<String>(), ungrouped)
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
    fun `Sinhala uses one term for each concept`() {
        val found =
            sinhala.allTexts().flatMap { (name, text) ->
                SINHALA_VARIANTS.filter { (variant, _) -> variant in text }.map { (variant, term) ->
                    "$name: \"$variant\", use \"$term\""
                }
            }
        assertEquals(emptyList<String>(), found)
        assertTrue(sinhala.strings.getValue("sign_in").contains("ඇතුළු වන්න"))
        assertEquals("පෙන්වන නාමය", sinhala.strings.getValue("label_display_name"))
    }

    @Test
    fun `UI code has no hard-coded text`() {
        val ui = File(module, "src/main/java/org/akbo/albedo/novels/ui")
        val found =
            ui
                .walkTopDown()
                .filter { it.extension == "kt" }
                .flatMap { file ->
                    KotlinText.hardCoded(file.readText()).map { (line, text) -> "${file.name}:$line: $text" }
                }.toList()
        assertEquals(emptyList<String>(), found)
    }

    @Test
    fun `the hard-coded text check finds literals, templates and concatenation`() {
        val source =
            """
            Text("A+")
            Text(
                "Next line",
            )
            val chip = "${'$'}label (${'$'}count)"
            val joined = label + " more"
            Modifier.testTag("novel-${'$'}id")
            Text(stringResource(R.string.ok)) // Text("in a comment")
            val url = "https://example.org" // a comment after a URL
            val lines = first + "\n\n" + second
            """.trimIndent()
        assertEquals(
            listOf(1 to "A+", 3 to "Next line", 5 to "\$label (\$count)", 6 to " more"),
            KotlinText.hardCoded(source),
        )
    }

    /** Finds string literals in Kotlin source that would show untranslated text. */
    private object KotlinText {
        private val TEMPLATE = Regex("\\$\\{[^}]*\\}|\\$[A-Za-z_]\\w*")
        private val ESCAPE = Regex("\\\\.")
        private val LETTER = Regex("\\p{L}")
        private val SEPARATORS = Regex("[\\s·,]")
        private val KEY = Regex("^[a-z0-9/_-]*$")
        private val UI_ARGUMENT =
            Regex(
                "(\\bText\\(|\\b(text|label|title|contentDescription|placeholder|stateDescription|message" +
                    "|supportingText)\\s*=)\\s*$",
            )
        private val IGNORED_CALL =
            Regex("\\b(testTag|Regex|require\\w*|check\\w*|error)\\s*\\(\\s*\\w*\\s*\\)?\\s*\\{?\\s*$")

        /** Line numbers and contents of literals that look like user-facing text. */
        fun hardCoded(source: String): List<Pair<Int, String>> {
            val (code, literals) = lex(source)
            return literals.mapNotNull { (start, end, text) ->
                val before = code.substring(0, start).trimEnd()
                val after = code.substring(end).trimStart()
                if (IGNORED_CALL.containsMatchIn(before.takeLast(CONTEXT))) return@mapNotNull null
                val plain = text.replace(ESCAPE, "")
                val withoutTemplates = plain.replace(TEMPLATE, "")
                val hasLetters = LETTER.containsMatchIn(withoutTemplates)
                val looksLikeKey = KEY.matches(withoutTemplates)
                val flagged =
                    (hasLetters && UI_ARGUMENT.containsMatchIn(before)) ||
                        (hasLetters && (before.endsWith("+") || after.startsWith("+"))) ||
                        (
                            TEMPLATE.containsMatchIn(plain) &&
                                !looksLikeKey &&
                                withoutTemplates.replace(SEPARATORS, "").isNotEmpty()
                        )
                if (flagged) source.substring(0, start).count { it == '\n' } + 1 to text else null
            }
        }

        /**
         * The source with comments and literal contents blanked (same length and line breaks), and
         * each string literal's start, end and contents.
         */
        private fun lex(source: String): Pair<String, List<Triple<Int, Int, String>>> {
            val code = StringBuilder()
            val literals = mutableListOf<Triple<Int, Int, String>>()
            var index = 0
            while (index < source.length) {
                val end =
                    when {
                        source.startsWith("//", index) -> lineEnd(source, index)
                        source.startsWith("/*", index) -> commentEnd(source, index)
                        source.startsWith("\"\"\"", index) -> source.indexOf("\"\"\"", index + 3) + 3
                        source[index] == '"' -> literalEnd(source, index)
                        else -> -1
                    }
                if (end < 0) {
                    code.append(source[index])
                    index++
                    continue
                }
                val piece = source.substring(index, end)
                if (piece.startsWith("\"")) {
                    val quote = if (piece.startsWith("\"\"\"")) 3 else 1
                    literals += Triple(index, end, piece.substring(quote, piece.length - quote))
                }
                code.append(piece.replace(Regex("[^\\n]"), " "))
                index = end
            }
            return code.toString() to literals
        }

        private fun lineEnd(
            source: String,
            start: Int,
        ): Int = source.indexOf('\n', start).let { if (it < 0) source.length else it }

        private fun commentEnd(
            source: String,
            start: Int,
        ): Int = source.indexOf("*/", start + 2).let { if (it < 0) source.length else it + 2 }

        /** The index after the closing quote of the literal starting at [start], templates included. */
        private fun literalEnd(
            source: String,
            start: Int,
        ): Int {
            var index = start + 1
            var depth = 0
            while (index < source.length) {
                when {
                    source[index] == '\\' -> index++
                    source.startsWith("\${", index) -> {
                        depth++
                        index++
                    }
                    depth > 0 && source[index] == '}' -> depth--
                    depth == 0 && source[index] == '"' -> return index + 1
                }
                index++
            }
            return source.length
        }

        private const val CONTEXT = 80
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
        val UNGROUPED = Regex("%(\\d+\\$)?d")
        val LATIN_WORD = Regex("[A-Za-z]{2,}")

        /** Names and codes that are the same in both languages. */
        val SAME_IN_BOTH = setOf("admin_detail_isbn", "admin_genre_slug_placeholder")

        /** Chapter numbers, positions and percentages: ordinals, not counts, so they are not grouped. */
        val NOT_COUNTS =
            setOf(
                "continue_reading",
                "chapter_of",
                "caught_up",
                "library_read_up_to",
                "library_read_up_to_no_total",
                "library_latest",
                "library_latest_with_time",
                "dashboard_chapter_number",
                "dashboard_moved",
                "cover_uploading",
                "admin_chapter_title",
                "admin_chapter_open",
            )

        /** Sinhala variants and the one term the app uses for each concept. */
        val SINHALA_VARIANTS =
            mapOf(
                // "Enter a value"; "sign in" is ඇතුළු වන්න.
                "ඇතුළු කර" to "ඇතුළත් කර",
                "ඇතුළු කළ" to "ඇතුළත් කළ",
                // The web app's spelling of "sign in"; the app uses ළ.
                "ඇතුලු" to "ඇතුළු",
                // "Sign in" is ඇතුළු වන්න, the noun ඇතුළු වීම.
                "පුරනය" to "ඇතුළු වීම",
                // "Display name" is පෙන්වන නාමය.
                "ප්‍රදර්ශන නාම" to "පෙන්වන නාමය",
                "දර්ශන නාම" to "පෙන්වන නාමය",
                "සෙවුම් පෙළ" to "සෙවුම් පාඨ",
                "ලේඛකයන්" to "ලේඛකයින්",
                "පාඨකයින්" to "පාඨකයන්",
                "කතුවර" to "කතෘ",
                // Publish is පළ කරන්න.
                "ප්‍රකාශ" to "පළ",
            )

        fun placeholders(text: String): List<String> =
            PLACEHOLDER
                .findAll(text)
                .map { it.value }
                .sorted()
                .toList()
    }
}
