package zenith.core

/**
 * The sounds of the alerts, made by `scripts/sounds.py`: [file] in `sounds/tones`, [lengthMs] long.
 * The voice comes in after [voiceAfterMs], while the last of the sound rings out.
 */
enum class AlertTone(val file: String, val lengthMs: Int, val voiceAfterMs: Int) {
    /** Radar ahead: two rising notes. */
    APPROACH("approach", 950, 700),

    /** Red light or level crossing camera, rain, control itinerary…: one calm chord. */
    CHIME("chime", 950, 700),

    /** Strong braking needed: three quick notes, the last one higher. */
    BRAKE("brake", 720, 560),

    /** Too fast for the road: the same note twice. */
    OVERSPEED("overspeed", 620, 480),

    /** Radar passed: two falling notes. */
    PASSED("passed", 950, 700),

    /** Too fast near a radar, repeated ([DangerBeeps]): round and far, nearer, then clear and close. */
    DANGER_FAR("danger_far", 340, 340),
    DANGER_NEAR("danger_near", 340, 340),
    DANGER("danger", 340, 340),
}
