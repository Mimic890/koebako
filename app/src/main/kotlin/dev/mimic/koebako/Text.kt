package dev.mimic.koebako

/** Languages of the bundled en-ru-uk model. */
val LANGS = listOf("ru", "en", "uk")

/** One of [LANGS] from a BCP-47 tag ("ru-RU" -> "ru"); anything else -> ru. */
fun langOf(tag: String?): String {
    val primary = tag?.substringBefore('-')?.lowercase()
    return if (primary in LANGS) primary!! else "ru"
}

/** [delta] as it should be inserted after [before] (the text before the cursor): a space between two words. */
fun spacedAfter(before: String, delta: String): String =
    if (before.isNotEmpty() && delta.isNotEmpty() && before.last().isLetterOrDigit() && delta.first().isLetterOrDigit()) " $delta" else delta

/** Committed text plus the not-yet-final words. */
fun fullText(committed: String, partial: String): String =
    if (partial.isEmpty()) committed.trim() else "$committed $partial".trim()
