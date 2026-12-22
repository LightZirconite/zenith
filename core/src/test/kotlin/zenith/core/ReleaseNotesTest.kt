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
        val text = "## Nouveautés\n" + (1..ReleaseNotes.MAX_ITEMS + 8).joinToString("\n") { "- point $it" }
        val notes = ReleaseNotes.parse(text)
        val items = notes.single().items
        assertEquals(ReleaseNotes.MAX_ITEMS + 1, items.size)
        assertEquals("Et 8 autres changements", items.last())
        assertTrue(ReleaseNotes.parse("").isEmpty())
    }

    @Test
    fun theCutCountsAcrossSections() {
        val text = "## Nouveautés\n- un\n- deux\n## Corrections\n- trois\n- quatre"
        val notes = ReleaseNotes.parse(text, max = 3)
        assertEquals(listOf("Nouveautés", "Corrections"), notes.map { it.title })
        assertEquals(listOf("Trois", "Et 1 autre changement"), notes.last().items)
    }

    @Test
    fun oneSentenceForTheUpdateWindow() {
        assertEquals(
            "4 nouveautés, 2 corrections et 1 amélioration.",
            ReleaseNotes.summary("## Améliorations\n- a\n## Nouveautés\n- b\n- c\n- d\n- e\n## Corrections\n- f\n- g"),
        )
        assertEquals("1 correction.", ReleaseNotes.summary("## Corrections\n- demi-tour"))
        assertEquals("1 nouveauté et 2 autres changements.", ReleaseNotes.summary("- a\n## Divers\n- b\n## Carte\n- c"))
        // Every line counts, even past what the "what's new" window lists.
        assertEquals("60 nouveautés.", ReleaseNotes.summary((1..60).joinToString("\n") { "- point $it" }))
        assertEquals("Petites améliorations et corrections.", ReleaseNotes.summary("## Améliorations\n- Petites améliorations et corrections"))
        assertEquals("", ReleaseNotes.summary(""))
    }

    @Test
    fun severalVersionsReadAsOne() {
        val texts = mapOf(
            77L to "## Nouveautés\n- trop vieux",
            78L to "## Nouveautés\n- entraînement au permis",
            79L to "## Améliorations\n- Petites améliorations et corrections",
            80L to "## Corrections\n- demi-tour\n## Améliorations\n- démarrage rapide",
            81L to "texte sans titre\n## Nouveautés\n- page Musique\n- entraînement au permis",
            82L to "## Nouveautés\n- pas encore là",
        )
        val notes = ReleaseNotes.parse(ReleaseNotes.between(texts, since = 77, upTo = 81))
        assertEquals(
            listOf(
                ReleaseNotes.Section("Nouveautés", listOf("Texte sans titre", "Page Musique", "Entraînement au permis")),
                ReleaseNotes.Section("Corrections", listOf("Demi-tour")),
                ReleaseNotes.Section("Améliorations", listOf("Démarrage rapide")),
            ),
            notes,
        )
        assertEquals("", ReleaseNotes.between(texts, since = 82, upTo = 82))
    }

    @Test
    fun aVersionWithNothingToTellStillSaysSo() {
        val text = "## Améliorations\n- Petites améliorations et corrections"
        assertEquals(1, ReleaseNotes.parse(text).single().items.size)
        assertEquals(1, ReleaseNotes.parse("$text\n$text").single().items.size)
    }
}
