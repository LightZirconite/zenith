package zenith.core

import kotlin.io.encoding.Base64

/**
 * Zenith run by LiveContainer (iPhone) instead of being installed: iOS then knows neither its
 * Shortcuts actions nor its links, only LiveContainer's. LiveContainer opens one of its apps, and
 * hands it a link of its own, with
 * "livecontainer://livecontainer-launch?bundle-name=…&container-folder-name=…&open-url=<base64>".
 * A Shortcuts automation that opens this address when the car connects starts the drive.
 */
object ContainerLink {
    /** The car connected: what LiveContainer hands to Zenith. */
    const val CAR = "zenith://voiture"

    /** The address to open when the car connects; [bundle] and [container]: Zenith's folders in LiveContainer. */
    fun car(scheme: String, bundle: String, container: String): String =
        "$scheme://livecontainer-launch?bundle-name=${escape(bundle)}&container-folder-name=${escape(container)}" +
            "&open-url=${escape(Base64.Default.encode(CAR.encodeToByteArray()))}"

    /** LiveContainer's own screen, where its apps are installed and updated. */
    fun launcher(scheme: String): String = "$scheme://livecontainer-launch?bundle-name=ui"

    fun isCar(url: String): Boolean = url.trim().trimEnd('/').equals(CAR, ignoreCase = true)

    /** Percent-encoding of everything but the characters a query always keeps. */
    private fun escape(text: String): String = buildString {
        for (b in text.encodeToByteArray()) {
            val c = (b.toInt() and 0xFF).toChar()
            if (c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c in "-._~") {
                append(c)
            } else {
                append('%').append(HEX[c.code shr 4]).append(HEX[c.code and 15])
            }
        }
    }

    private const val HEX = "0123456789ABCDEF"
}
