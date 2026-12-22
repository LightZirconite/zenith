package zenith.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ReleaseNotesTest {
    @Test
    fun readsSectionsAndItems() {
        val notes = ReleaseNotes.parse(
            """
            ## Nouveautés
            - fenêtre des **nouveautés** après une mise à jour
            - animations plus courtes

            ## Corrections
            * radar annoncé deux fois
            """.trimIndent(),
        )
        assertEquals(
            listOf(
                ReleaseNotes.Section("Nouveautés", listOf("Fenêtre des nouveautés après une mise à jour", "Animations plus courtes")),
                ReleaseNotes.Section("Corrections", listOf("Radar annoncé deux fois")),
            ),
            notes,
        )
    }

    @Test
    fun plainTextWithoutHeadingStillShows() {
        // An old release, written from a single commit message.
        val notes = ReleaseNotes.parse("feat: île d'alerte\n\n- plus de carte de radar\r\n- `Island` dans le cœur")
        assertEquals(1, notes.size)
        assertEquals("Nouveautés", notes[0].title)
        assertEquals(listOf("Feat: île d'alerte", "Plus de carte de radar", "Island dans le cœur"), notes[0].items)
    }

    @Test
    fun linksKeepTheirWordsAndEmptySectionsGo() {
        val notes = ReleaseNotes.parse("## Vide\n## Corrections\n- voir [le ticket](https://example.org/1)")
        assertEquals(listOf(ReleaseNotes.Section("Corrections", listOf("Voir le ticket"))), notes)
    }

    @Test
    fun longReleaseIsCut() {
        val text = "## Nouveautés\n" + (1..20).joinToString("\n") { "- point $it" }
        val notes = ReleaseNotes.parse(text)
        val items = notes.single().items
        assertEquals(ReleaseNotes.MAX_ITEMS + 1, items.size)
        assertEquals("Et 8 autres changements", items.last())
        assertTrue(ReleaseNotes.parse("").isEmpty())
    }

    @Test
    fun aShorterListForTheUpdateWindow() {
        val text = "## Nouveautés\n- un\n- deux\n## Corrections\n- trois\n- quatre"
        val notes = ReleaseNotes.parse(text, max = 3)
        assertEquals(listOf("Nouveautés", "Corrections"), notes.map { it.title })
        assertEquals(listOf("Trois", "Et 1 autre changement"), notes.last().items)
    }
}
