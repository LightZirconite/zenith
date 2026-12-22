package zenith.core

/**
 * Which speech engine says the alerts, and when to look for one again. The phone's own choice comes
 * first, then the other engines installed: a phone may be set on one without French, a head unit on
 * its maker's that does not work. An engine that failed is asked again later, since it may only be
 * late (a head unit just switched on) or being updated; before, one failure at "Démarrer" left the
 * whole drive without a voice. No French anywhere: nothing more to try, only the beeps.
 */
class VoiceSearch {
    enum class Answer { FRENCH, NO_FRENCH, FAILED }

    sealed interface Step {
        /** Open this engine now; null: the phone's own choice. */
        data class Open(val engine: String?) : Step

        /** Start again from the phone's own choice, in [ms]. */
        data class Wait(val ms: Long) : Step

        /** It speaks French. */
        data object Ready : Step

        /** No voice for this drive. */
        data object None : Step
    }

    private val tried = mutableSetOf<String>()
    private var failed = false
    private var rounds = 0

    /** What the engine just opened answered; [others]: the engines of the phone besides its own choice. */
    fun answered(answer: Answer, others: List<String>): Step {
        if (answer == Answer.FRENCH) {
            restart()
            return Step.Ready
        }
        if (answer == Answer.FAILED) failed = true
        others.firstOrNull { it !in tried }?.let {
            tried += it
            return Step.Open(it)
        }
        val again = failed && rounds < WAITS_MS.size
        tried.clear()
        failed = false
        return if (again) Step.Wait(WAITS_MS[rounds++]) else Step.None
    }

    /** The engine that spoke died: the search starts afresh. */
    fun restart() {
        tried.clear()
        failed = false
        rounds = 0
    }

    private companion object {
        val WAITS_MS = longArrayOf(3_000, 10_000, 30_000, 60_000, 60_000, 120_000, 300_000)
    }
}
