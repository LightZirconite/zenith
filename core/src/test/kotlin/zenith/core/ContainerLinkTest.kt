package zenith.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ContainerLinkTest {
    @Test
    fun `the car address names Zenith, its data and the link it receives`() = assertEquals(
        "livecontainer://livecontainer-launch?bundle-name=io.github.lightzirconite.zenith.app" +
            "&container-folder-name=22965AD4-7AD2-40E8-B871-F025A32D6171&open-url=emVuaXRoOi8vdm9pdHVyZQ%3D%3D",
        ContainerLink.car("livecontainer", "io.github.lightzirconite.zenith.app", "22965AD4-7AD2-40E8-B871-F025A32D6171"),
    )

    @Test
    fun `a folder name with other characters stays one value`() =
        assertTrue("bundle-name=Z%C3%A9nith%20%26%201.app&" in ContainerLink.car("livecontainer2", "Zénith & 1.app", "A"))

    @Test
    fun `only the car link starts a drive`() {
        assertTrue(ContainerLink.isCar("zenith://voiture"))
        assertTrue(ContainerLink.isCar("Zenith://voiture/"))
        assertFalse(ContainerLink.isCar("zenith://spotify-callback?code=1"))
        assertFalse(ContainerLink.isCar("https://example.com"))
    }
}
