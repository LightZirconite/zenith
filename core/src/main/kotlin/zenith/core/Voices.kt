package zenith.core

/**
 * Which French voice says the alerts, on Android and on iPhone: the best one kept in the phone, or
 * the one the driver settled on by ear in the settings. Voices that need Internet are left out before
 * coming here: an alert cannot wait for the network, and what is said stays in the phone.
 */
object Voices {
    /** A voice of the phone: the higher the [quality] it claims the better; [france]: not Canada's accent. */
    class Voice(val id: String, val quality: Int, val france: Boolean)

    /**
     * Best first: the quality, then the accent of France, then [usual] (the one the phone would take
     * by itself), then by name, so the order is the same each time.
     */
    fun order(voices: List<Voice>, usual: String?): List<String> = voices
        .sortedWith(compareByDescending<Voice> { it.quality }.thenByDescending { it.france }.thenByDescending { it.id == usual }.thenBy { it.id })
        .map { it.id }

    /** The driver's choice while it is still in the phone, else the best; null: none is known. */
    fun pick(ordered: List<String>, chosen: String?): String? = chosen?.takeIf { it in ordered } ?: ordered.firstOrNull()

    /** The one to try after [current], back to the first after the last. */
    fun next(ordered: List<String>, current: String?): String? =
        if (ordered.isEmpty()) null else ordered[(ordered.indexOf(current) + 1) % ordered.size]

    /** What the voice number [number] (from 1) says of itself. It says it is a try: never taken for a real alert. */
    fun sample(number: Int): String = "Voix numéro $number. Voici comment je dirai : radar dans 300 mètres."

    /**
     * Android has one speech app or several. The maker's own (Samsung's, Huawei's…) sounds rougher
     * than Google's, which has five natural French voices kept in the phone: Google's is asked first
     * when both are there. Null: the phone's own choice stands, any other app being the driver's.
     */
    fun engine(usual: String?, installed: List<String>): String? =
        GOOGLE.takeIf { it in installed && (usual.isNullOrEmpty() || MAKERS.any(usual::startsWith)) }

    private const val GOOGLE = "com.google.android.tts"
    private val MAKERS = listOf("com.samsung.", "com.huawei.", "com.xiaomi.", "com.vivo.", "com.oppo.", "com.coloros.", "com.svox.")
}
