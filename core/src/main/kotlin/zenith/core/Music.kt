package zenith.core

/** Spotify track ids as the Spotify app publishes them in its media session. */
object SpotifyTrack {
    /** Only the Spotify app itself: the canvas is shown for its tracks alone. */
    const val PACKAGE = "com.spotify.music"

    private val URI = Regex("""^spotify:track:([0-9A-Za-z]{22})$""")
    private val LINK = Regex("""^https?://open\.spotify\.com/(?:intl-[a-z-]+/)?track/([0-9A-Za-z]{22})(?:[/?#].*)?$""")

    /** A Spotify track id: 22 base-62 characters. */
    fun isId(s: String) = s.length == 22 && s.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' }

    /**
     * The track id in `spotify:track:<id>` or `https://open.spotify.com/track/<id>`; null for
     * anything else (episodes, local files, ads, other players' ids).
     */
    fun idOf(value: String?): String? {
        val v = value?.trim() ?: return null
        return (URI.find(v) ?: LINK.find(v))?.groupValues?.get(1)
    }

    /**
     * The id of the track the Spotify app is playing, from its session's media id or media URI
     * (both seen carrying `spotify:track:<id>`); null for any other player.
     */
    fun idFromSession(packageName: String?, mediaId: String?, mediaUri: String?): String? =
        if (packageName != PACKAGE) null else idOf(mediaId) ?: idOf(mediaUri)
}

/**
 * Where a track was at [updatedAtMs] (monotonic clock), moving at [speed] while it plays: enough to
 * draw a progress line between the player's own updates, which come only on play, pause and seek.
 */
data class PlaybackProgress(val positionMs: Long, val updatedAtMs: Long, val speed: Float, val durationMs: Long) {
    /** Position at [nowMs], within the track. */
    fun positionAt(nowMs: Long, playing: Boolean): Long {
        val moved = if (playing) ((nowMs - updatedAtMs).coerceAtLeast(0) * speed.coerceAtLeast(0f)).toLong() else 0L
        return (positionMs + moved).coerceIn(0, durationMs)
    }

    /** Share of the track played at [nowMs], 0 to 1. */
    fun fractionAt(nowMs: Long, playing: Boolean): Float = positionAt(nowMs, playing).toFloat() / durationMs

    companion object {
        /**
         * Progress from a playback state; null when the player gives no position or no duration
         * (radio, live stream, some video players): no line rather than a wrong one.
         */
        fun of(positionMs: Long, updatedAtMs: Long, speed: Float, durationMs: Long?): PlaybackProgress? {
            if (durationMs == null || durationMs <= 0 || positionMs < 0) return null
            return PlaybackProgress(positionMs, updatedAtMs, if (speed.isFinite()) speed else 1f, durationMs)
        }
    }
}

/** A "like" the player offers among its custom actions: [action] to send, and whether the track is liked now. */
data class LikeAction(val action: String, val liked: Boolean)

/** Custom actions of the media sessions that Zenith knows how to show. */
object PlayerActions {
    /**
     * Spotify offers the opposite of the current state: "ADD_TO_COLLECTION" while the track is not
     * in Liked Songs, "REMOVE_FROM_COLLECTION" once it is.
     */
    fun like(actions: List<String>): LikeAction? = when {
        "REMOVE_FROM_COLLECTION" in actions -> LikeAction("REMOVE_FROM_COLLECTION", liked = true)
        "ADD_TO_COLLECTION" in actions -> LikeAction("ADD_TO_COLLECTION", liked = false)
        else -> null
    }
}

/**
 * What video players (YouTube) publish, made readable on the music card: the video title carries
 * the artist and tags like "(Official Video)", the "artist" is the channel ("NinhoVEVO",
 * "Ninho - Topic"). Other players already give clean metadata and are left as they are.
 */
object VideoTitle {
    /** YouTube itself; YouTube Music gives real artists and titles. */
    const val YOUTUBE = "com.google.android.youtube"

    private val TAG_WORDS = Regex(
        """(?i)\b(official|officiel(le)?|clip|video|vidéo|audio|lyrics?|paroles|visuali[sz]er|hd|4k|hq|remaster(ed)?|music video)\b""",
    )
    private val BRACKETED = Regex("""\s*[(\[]([^()\[\]]*)[)\]]""")
    private val CHANNEL_SUFFIX = Regex("""(?i)(\s*-\s*(topic|thème|sujet)|vevo|\s+official|\s+officiel)\s*$""")

    /** The title without its tags in brackets: "Ninho - Jefe (Clip officiel)" → "Ninho - Jefe". */
    fun clean(title: String): String =
        BRACKETED.replace(title) { m -> if (TAG_WORDS.containsMatchIn(m.groupValues[1])) "" else m.value }.trim().ifEmpty { title.trim() }

    /** The channel as an artist name: "NinhoVEVO" → "Ninho", "Ninho - Topic" → "Ninho". */
    fun channel(name: String?): String? = name?.let { CHANNEL_SUFFIX.replace(it, "").trim() }?.ifEmpty { null }

    /**
     * Title and artist for the card from a video's [title] and [channel]: "Artist - Song" is split
     * when it starts with the channel's artist (or the channel is a VEVO / Topic one).
     */
    fun display(title: String, channel: String?): Pair<String, String?> {
        val cleaned = clean(title)
        val artist = channel(channel)
        val dash = cleaned.indexOf(" - ")
        if (dash > 0) {
            val left = cleaned.substring(0, dash).trim()
            val right = cleaned.substring(dash + 3).trim()
            val labelChannel = channel != null && channel.trim() != artist
            if (right.isNotEmpty() && (artist == null || labelChannel || left.equals(artist, ignoreCase = true))) return right to left
        }
        return cleaned to artist
    }
}

/** One media session as the card sees it. [id] is stable for the session, [hasTitle]: it shows something. */
data class PlayerSession(val id: String, val packageName: String, val playing: Boolean, val hasTitle: Boolean)

/**
 * Which player the music card follows when several apps hold a media session (a paused music
 * app, a YouTube video, a podcast…): what is playing wins, a music platform first; with nothing
 * playing, the last music platform, else the last player. Within the same rank the card keeps the
 * one it shows, so it never flickers between two of them.
 */
object PlayerChoice {
    /** Apps made for music: preferred over videos and other media at the same rank. */
    val MUSIC = setOf(
        SpotifyTrack.PACKAGE, "deezer.android.app", "com.deezer.android.app", "com.google.android.apps.youtube.music",
        "app.revanced.android.apps.youtube.music", "com.apple.android.music", "com.amazon.mp3", "com.aspiro.tidal",
        "com.soundcloud.android", "com.qobuz.music", "com.sec.android.app.music", "com.maxmpz.audioplayer",
        "com.napster.android", "fm.last.android", "com.shazam.android",
    )

    /** Tried in this order when nothing plays and the driver asks for music (most used first in France). */
    val TO_OPEN = listOf(
        SpotifyTrack.PACKAGE, "deezer.android.app", "com.google.android.apps.youtube.music", "com.apple.android.music",
        "com.amazon.mp3", "com.aspiro.tidal", "com.qobuz.music", "com.soundcloud.android",
    )

    /**
     * The music app to open when nothing plays: the last one the driver listened to if it is still
     * there, else the first of [TO_OPEN] that is installed; null: none (the phone's own choice).
     */
    fun toOpen(last: String?, installed: (String) -> Boolean): String? =
        last?.takeIf { it in MUSIC && installed(it) } ?: TO_OPEN.firstOrNull(installed)

    /** [sessions] most recent first, as Android lists them; [current]: the session shown now. */
    fun pick(sessions: List<PlayerSession>, current: String?): PlayerSession? {
        val usable = sessions.filter { it.hasTitle }
        fun rank(s: PlayerSession) = when {
            s.playing && s.packageName in MUSIC -> 0
            s.playing -> 1
            s.packageName in MUSIC -> 2
            else -> 3
        }
        val best = usable.minOfOrNull(::rank) ?: return null
        val top = usable.filter { rank(it) == best }
        return top.firstOrNull { it.id == current } ?: top.first()
    }
}

/**
 * Whether the music card shows the chosen player, for one drive. A player paused before the
 * drive (Spotify left open on yesterday's song) is not what the driver listens to: until music
 * plays during this drive, the card says "Lance ta musique" instead. Once something has played,
 * a pause keeps the card (the driver can start it again from there).
 */
class MusicGate {
    private var heard = false

    /** A new drive: nothing heard yet. */
    fun reset() {
        heard = false
    }

    /** Whether the card shows a player that is [playing] now (or paused). */
    fun shows(playing: Boolean): Boolean {
        if (playing) heard = true
        return heard
    }
}

/**
 * The players an alert stopped. Most stop and start again by themselves when Android asks; some do
 * not (YouTube above all), so the app checks: one still playing [STILL_PLAYING_MS] after the
 * request is paused, one still paused [NOT_BACK_MS] after the music was given back is started.
 */
object AlertPause {
    const val STILL_PLAYING_MS = 600L
    const val NOT_BACK_MS = 800L

    /**
     * The player to start again among those [stopped] (most recent first), or null: something plays
     * already (it came back, or the driver chose something else), or a call is under way.
     */
    fun toRelaunch(stopped: List<String>, paused: Set<String>, anyPlaying: Boolean, inCall: Boolean): String? =
        if (anyPlaying || inCall) null else stopped.firstOrNull { it in paused }
}
