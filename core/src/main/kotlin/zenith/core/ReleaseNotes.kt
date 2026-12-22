package zenith.core

/**
 * What a new version brings, read from its GitHub release text (written by the CI from the commit
 * titles, `scripts/release_notes.py`): "## Section" headings, "- item" lines. Shown in the "what's
 * new" window after an update and again from the settings, the same on Android and iPhone.
 */
object ReleaseNotes {
    data class Section(val title: String, val items: List<String>)

    /** Lines that are not under a heading. */
    private const val DEFAULT_TITLE = "Nouveautés"

    /** The window stays readable: a release with more is cut, the rest summed up in one line. */
    const val MAX_ITEMS = 12

    /** Sections in their order, empty ones dropped, [max] lines at most; markdown marks taken off (bold, code, links). */
    fun parse(text: String, max: Int = MAX_ITEMS): List<Section> {
        val sections = mutableListOf<Pair<String, MutableList<String>>>()
        fun current(): MutableList<String> {
            if (sections.isEmpty()) sections += DEFAULT_TITLE to mutableListOf()
            return sections.last().second
        }
        for (raw in text.replace("\r", "").lines()) {
            val line = raw.trim()
            when {
                line.isEmpty() -> Unit
                line.startsWith("#") -> {
                    val title = plain(line.trimStart('#'))
                    if (title.isNotEmpty()) sections += title to mutableListOf()
                }
                line.startsWith("- ") || line.startsWith("* ") || line.startsWith("• ") ->
                    plain(line.substring(2)).takeIf { it.isNotEmpty() }?.let { current() += it }
                else -> plain(line).takeIf { it.isNotEmpty() }?.let { current() += it }
            }
        }
        var left = max
        var cut = 0
        val kept = sections.filter { it.second.isNotEmpty() }.map { (title, items) ->
            val shown = items.take(left.coerceAtLeast(0))
            cut += items.size - shown.size
            left -= shown.size
            Section(title, shown)
        }.filter { it.items.isNotEmpty() }
        if (cut == 0 || kept.isEmpty()) return kept
        val last = kept.last()
        val more = if (cut == 1) "Et 1 autre changement" else "Et $cut autres changements"
        return kept.dropLast(1) + last.copy(items = last.items + more)
    }

    /** Markdown marks off, first letter up, no trailing full stop on a one-line item. */
    private fun plain(text: String): String {
        var s = text.trim()
        // [words](url) → words
        s = Regex("""\[([^\]]*)]\([^)]*\)""").replace(s, "$1")
        s = s.replace("**", "").replace("__", "").replace("`", "")
        s = s.trim()
        if (s.isEmpty()) return s
        return s.first().uppercaseChar() + s.substring(1)
    }
}
