package com.ytma.app.innertube

/**
 * Normalizes how YouTube Music spells credits. With hl=vi it writes "feat." in titles as "cùng với" and joins the
 * last two artists with "và"; the app shows "ft." and plain commas whatever the UI language.
 */
object Credits {
    // "(cùng với X)", "[feat. X]", "(featuring X)", "(with X)" → "(ft. X)"
    private val FEAT = Regex("""([(\[])\s*(?:cùng với|cùng|featuring|feat\.?|ft\.?|with)\s+""", RegexOption.IGNORE_CASE)
    // " và " / " & " between artist names → ", "
    private val AND = Regex("""\s+(?:và|&)\s+""")

    fun title(text: String): String = FEAT.replace(text) { "${it.groupValues[1]}ft. " }

    fun artists(text: String): String = AND.replace(text, ", ")
}
