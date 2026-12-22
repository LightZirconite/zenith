package zenith.core

import zenith.core.Voices.Voice
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class VoicesTest {
    private val google = "com.google.android.tts"

    @Test
    fun `the best voice comes first, then France's, then the phone's own`() {
        val voices = listOf(
            Voice("rough", 200, france = true),
            Voice("quebec", 400, france = false),
            Voice("a", 400, france = true),
            Voice("b", 400, france = true),
        )
        assertEquals(listOf("b", "a", "quebec", "rough"), Voices.order(voices, usual = "b"))
        assertEquals(listOf("a", "b", "quebec", "rough"), Voices.order(voices, usual = null))
    }

    @Test
    fun `the driver's choice wins while it is in the phone`() {
        val ordered = listOf("a", "b")
        assertEquals("b", Voices.pick(ordered, "b"))
        assertEquals("a", Voices.pick(ordered, "gone"))
        assertEquals("a", Voices.pick(ordered, null))
        assertNull(Voices.pick(emptyList(), "b"))
    }

    @Test
    fun `trying them goes round`() {
        val ordered = listOf("a", "b", "c")
        assertEquals("b", Voices.next(ordered, "a"))
        assertEquals("a", Voices.next(ordered, "c"))
        assertEquals("a", Voices.next(ordered, null))
        assertNull(Voices.next(emptyList(), "a"))
    }

    @Test
    fun `Google's speech app goes before the maker's, never before one the driver installed`() {
        val installed = listOf("com.samsung.SMT", google, "org.other.tts")
        assertEquals(google, Voices.engine("com.samsung.SMT", installed))
        assertEquals(google, Voices.engine(null, installed))
        assertNull(Voices.engine(google, installed))
        assertNull(Voices.engine("org.other.tts", installed))
        assertNull(Voices.engine("com.samsung.SMT", listOf("com.samsung.SMT")))
    }
}
