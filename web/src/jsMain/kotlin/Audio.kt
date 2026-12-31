@file:OptIn(ExperimentalJsExport::class)

package zenith.web

import zenith.core.*

/** Constants needed by the browser's audio clock and Spotify Connect. */
@JsExport
fun soundRules(): dynamic = json(
    "voiceRate" to VoiceTone.RATE,
    "tones" to AlertTone.entries.map { it.file }.toTypedArray(),
    "beepHold" to DangerBeeps.MAX_INTERVAL_MS.toInt() + 1_000,
    "engage" to FlightAudio.ENGAGE_MS,
    "flightGain" to Loudness.uiGain(100, 100),
    "rampStep" to SpotifyDuck.RAMP_STEP_MS.toInt(),
)

@JsExport
fun spotifyTrackId(uri: String?): String? = SpotifyTrack.idOf(uri)

@JsExport
fun playbackPosition(position: Double, readAt: Double, duration: Double, now: Double, playing: Boolean): Double =
    PlaybackProgress.of(position.toLong(), readAt.toLong(), 1f, duration.toLong())
        ?.positionAt(now.toLong(), playing)?.toDouble() ?: 0.0
