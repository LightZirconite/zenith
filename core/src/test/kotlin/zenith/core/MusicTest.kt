package zenith.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MusicTest {
    private val id = "3OHfY25tqY28d16oZczHc8"

    @Test
    fun `track id from Spotify URIs and links only`() {
        assertEquals(id, SpotifyTrack.idOf("spotify:track:$id"))
        assertEquals(id, SpotifyTrack.idOf("https://open.spotify.com/track/$id?si=abc123"))
        assertEquals(id, SpotifyTrack.idOf("https://open.spotify.com/intl-fr/track/$id"))
        assertNull(SpotifyTrack.idOf("spotify:episode:$id"))
        assertNull(SpotifyTrack.idOf("spotify:local:Artist:Album:Title:215"))
        assertNull(SpotifyTrack.idOf("spotify:track:tooShort"))
        assertNull(SpotifyTrack.idOf("0.2981739661"))
        assertNull(SpotifyTrack.idOf(null))
    }

    @Test
    fun `only the Spotify app's session gives a track id`() {
        assertEquals(id, SpotifyTrack.idFromSession("com.spotify.music", "spotify:track:$id", null))
        // The id may be in the media URI instead.
        assertEquals(id, SpotifyTrack.idFromSession("com.spotify.music", "playlist-index-3", "spotify:track:$id"))
        assertNull(SpotifyTrack.idFromSession("com.google.android.apps.youtube.music", "spotify:track:$id", null))
        assertNull(SpotifyTrack.idFromSession("com.spotify.music", null, null))
    }

    @Test
    fun `progress moves with the clock while playing and stays put when paused`() {
        val p = PlaybackProgress.of(positionMs = 60_000, updatedAtMs = 1_000, speed = 1f, durationMs = 240_000)!!
        assertEquals(70_000, p.positionAt(11_000, playing = true))
        assertEquals(60_000, p.positionAt(11_000, playing = false))
        assertEquals(0.25f, p.fractionAt(1_000, playing = true))
        // Never past the end, nor before the start (clock read before the update).
        assertEquals(240_000, p.positionAt(1_000_000, playing = true))
        assertEquals(60_000, p.positionAt(0, playing = true))
        // Faster playback (podcasts at 1.5×).
        assertEquals(75_000, p.copy(speed = 1.5f).positionAt(11_000, playing = true))
    }

    @Test
    fun `no progress line without a duration or a position`() {
        assertNull(PlaybackProgress.of(10_000, 0, 1f, null))
        assertNull(PlaybackProgress.of(10_000, 0, 1f, 0))
        // PlaybackState.PLAYBACK_POSITION_UNKNOWN
        assertNull(PlaybackProgress.of(-1, 0, 1f, 200_000))
        assertEquals(1f, PlaybackProgress.of(0, 0, Float.NaN, 200_000)!!.speed)
    }

    @Test
    fun `Spotify's like action tells whether the track is liked`() {
        assertEquals(LikeAction("ADD_TO_COLLECTION", liked = false), PlayerActions.like(listOf("TURN_SHUFFLE_ON", "ADD_TO_COLLECTION")))
        assertEquals(LikeAction("REMOVE_FROM_COLLECTION", liked = true), PlayerActions.like(listOf("REMOVE_FROM_COLLECTION", "TURN_SHUFFLE_OFF")))
        assertNull(PlayerActions.like(listOf("TURN_SHUFFLE_ON", "SEEK_15_SECONDS_BACK")))
        assertNull(PlayerActions.like(emptyList()))
    }

    @Test
    fun nothingPlayingOpensTheLastMusicAppElseTheFirstInstalled() {
        val installed = setOf("deezer.android.app", "com.google.android.youtube", SpotifyTrack.PACKAGE)
        assertEquals("deezer.android.app", PlayerChoice.toOpen("deezer.android.app") { it in installed })
        // A video app last: not a music app, the first music app installed instead.
        assertEquals(SpotifyTrack.PACKAGE, PlayerChoice.toOpen("com.google.android.youtube") { it in installed })
        // The last one was uninstalled.
        assertEquals(SpotifyTrack.PACKAGE, PlayerChoice.toOpen("com.qobuz.music") { it in installed })
        assertEquals("deezer.android.app", PlayerChoice.toOpen(null) { it == "deezer.android.app" })
        assertNull(PlayerChoice.toOpen(null) { false })
    }

    @Test
    fun `a song paused before the drive is not shown until music plays`() {
        val gate = MusicGate()
        assertEquals(false, gate.shows(playing = false))
        assertEquals(false, gate.shows(playing = false))
        assertEquals(true, gate.shows(playing = true))
        // Paused during the drive: the card stays, to start it again.
        assertEquals(true, gate.shows(playing = false))
        gate.reset()
        assertEquals(false, gate.shows(playing = false))
    }

    @Test
    fun `a player that does not come back after an alert is started again`() {
        fun relaunch(paused: Set<String>, playing: Boolean = false, call: Boolean = false) =
            AlertPause.toRelaunch(listOf("youtube", "spotify"), paused, playing, call)
        assertEquals("youtube", relaunch(setOf("youtube", "spotify")))
        // Closed meanwhile: the next one.
        assertEquals("spotify", relaunch(setOf("spotify")))
        assertNull(relaunch(emptySet()))
        assertNull(relaunch(setOf("youtube"), playing = true))
        assertNull(relaunch(setOf("youtube"), call = true))
        assertNull(AlertPause.toRelaunch(emptyList(), setOf("youtube"), anyPlaying = false, inCall = false))
    }
}
