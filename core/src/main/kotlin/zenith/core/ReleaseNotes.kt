package zenith.core

/**
 * What a new version brings, read from its GitHub release text (written by the CI from the commit
 * titles, `scripts/release_notes.py`): "## Section" headings, "- item" lines. Shown in the "what's
 * new" window after an update and again from the settings, the same on Android and iPhone. The texts of
 * several versions put end to end, the newest first, read as one: a driver who skipped some sees all
 * that changed since theirs.
 */
object ReleaseNotes {
    data class Section(val title: String, val items: List<String>)

    /** Lines that are not under a heading. */
    private const val DEFAULT_TITLE = "Nouveautés"

    /** Always in this order, whatever the versions they come from; any other section after them. */
    private val ORDER = listOf(DEFAULT_TITLE, "Corrections", "Améliorations")

    /** What the CI writes for a version with nothing to tell: said only when it is alone. */
    private const val NOTHING = "Petites améliorations et corrections"

    /** The window scrolls, but ends: past this, the rest is summed up in one line. */
    const val MAX_ITEMS = 40

    /** The one text of every version after [since] and up to [upTo], newest first; [texts]: by build number. */
    fun between(texts: Map<Long, String>, since: Long, upTo: Long): String =
        texts.filterKeys { it in since + 1..upTo }.entries.sortedByDescending { it.key }.joinToString("\n") { "## $DEFAULT_TITLE\n" + it.value.trim() }

    /**
     * The same in one short sentence, for the window that offers the update: "4 nouveautés, 2 corrections
     * et 1 amélioration."; the detail is told once it is in. Empty if [text] says nothing.
     */
    fun summary(text: String): String {
        val sections = parse(text, Int.MAX_VALUE)
        if (sections.sumOf { it.items.size } == 1 && sections.single().items.single() == NOTHING) return "$NOTHING."
        val counts = sections.map { section ->
            val name = if (section.title in ORDER) section.title.lowercase().removeSuffix("s") else "autre changement"
            name to section.items.size
        }.groupBy({ it.first }, { it.second }).map { (name, sizes) ->
            val count = sizes.sum()
            "$count " + if (count == 1) name else name.split(" ").joinToString(" ") { it + "s" }
        }
        return when (counts.size) {
            0 -> ""
            1 -> counts.single() + "."
            else -> counts.dropLast(1).joinToString(", ") + " et " + counts.last() + "."
        }
    }

    /**
     * One section of each title, empty ones dropped, no line said twice, [max] lines at most; markdown
     * marks taken off (bold, code, links).
     */
    fun parse(text: String, max: Int = MAX_ITEMS): List<Section> {
        val found = linkedMapOf<String, LinkedHashSet<String>>()
        var heading = DEFAULT_TITLE
        for (raw in text.replace("\r", "").lines()) {
            val line = raw.trim()
            val bullet = line.startsWith("- ") || line.startsWith("* ") || line.startsWith("• ")
            when {
                line.startsWith("#") -> plain(line.trimStart('#')).takeIf { it.isNotEmpty() }?.let { heading = it }
                else -> plain(if (bullet) line.substring(2) else line).takeIf { it.isNotEmpty() }?.let { found.getOrPut(heading) { linkedSetOf() } += it }
            }
        }
        if (found.values.sumOf { it.size } > 1) found.values.forEach { it -= NOTHING }
        val sections = found.entries.map { it.key to it.value.toList() }
            .sortedBy { (name, _) -> ORDER.indexOf(name).let { if (it < 0) ORDER.size else it } }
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
        s = Regex("""\[([^\]]*)\]\([^)]*\)""").replace(s, "$1")
        s = s.replace("**", "").replace("__", "").replace("`", "")
        s = s.trim()
        if (s.isEmpty()) return s
        return s.first().uppercaseChar() + s.substring(1)
    }
}
