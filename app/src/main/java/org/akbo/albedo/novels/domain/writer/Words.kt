package org.akbo.albedo.novels.domain.writer

/**
 * Counts words like the novels service: each Han, Hiragana, Katakana or Hangul character is one
 * word, other scripts (Latin, Sinhala, …) count whitespace-separated words.
 */
object Words {
    private val characterWord =
        Regex(
            "[\\u1100-\\u11ff\\u3040-\\u309f\\u30a0-\\u30ff\\u3130-\\u318f\\u31f0-\\u31ff\\u3400-\\u4dbf" +
                "\\u4e00-\\u9fff\\ua960-\\ua97f\\uac00-\\ud7af\\ud7b0-\\ud7ff\\uf900-\\ufaff\\uff66-\\uff9f" +
                "\\uffa0-\\uffdc\\x{20000}-\\x{3134F}]",
        )
    private val whitespace = Regex("\\s+")

    fun count(text: String): Int {
        if (text.isEmpty()) return 0
        val characters = characterWord.findAll(text).count()
        val words = characterWord.replace(text, " ").split(whitespace).count { it.isNotEmpty() }
        return characters + words
    }
}
