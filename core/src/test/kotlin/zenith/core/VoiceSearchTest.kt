package zenith.core

import zenith.core.VoiceSearch.Answer
import zenith.core.VoiceSearch.Step
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class VoiceSearchTest {
    private val engines = listOf("samsung", "google")

    @Test
    fun `an engine without French gives way to one that has it`() {
        val search = VoiceSearch()
        assertEquals(Step.Open("samsung"), search.answered(Answer.NO_FRENCH, engines))
        assertEquals(Step.Open("google"), search.answered(Answer.NO_FRENCH, engines))
        assertEquals(Step.Ready, search.answered(Answer.FRENCH, engines))
    }

    @Test
    fun `no French anywhere ends the search`() {
        val search = VoiceSearch()
        repeat(2) { search.answered(Answer.NO_FRENCH, engines) }
        assertEquals(Step.None, search.answered(Answer.NO_FRENCH, engines))
        assertEquals(Step.None, VoiceSearch().answered(Answer.NO_FRENCH, emptyList()))
    }

    @Test
    fun `a failure is tried again, later and later, then no more`() {
        val search = VoiceSearch()
        val waits = generateSequence { search.answered(Answer.FAILED, emptyList()) as? Step.Wait }.map { it.ms }.toList()
        assertEquals(waits.sorted(), waits)
        assertEquals(3_000, waits.first())
        assertEquals(Step.None, search.answered(Answer.FAILED, emptyList()))
    }

    @Test
    fun `each round asks every engine again`() {
        val search = VoiceSearch()
        repeat(2) { round ->
            assertEquals(Step.Open("samsung"), search.answered(Answer.FAILED, engines), "round $round")
            assertEquals(Step.Open("google"), search.answered(Answer.NO_FRENCH, engines))
            assertIs<Step.Wait>(search.answered(Answer.NO_FRENCH, engines))
        }
    }

    @Test
    fun `an engine that died is looked for as at the start`() {
        val search = VoiceSearch()
        repeat(3) { search.answered(Answer.FAILED, emptyList()) }
        assertEquals(Step.Ready, search.answered(Answer.FRENCH, emptyList()))
        assertEquals(Step.Wait(3_000), search.answered(Answer.FAILED, emptyList()))
    }
}
