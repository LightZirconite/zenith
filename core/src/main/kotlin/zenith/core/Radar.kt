package zenith.core

/**
 * [measuresSpeed] false: the camera checks a red light, not the speed (no limit, no "too fast").
 * [possible]: a place where a movable radar is put from time to time, not a radar that is always
 * there: announced as possible, never judged afterwards ("flash probable").
 */
enum class RadarType(
    val label: String,
    val mobile: Boolean = false,
    val measuresSpeed: Boolean = true,
    val possible: Boolean = false,
) {
    FIXED("Radar fixe"),
    DISCRIMINANT("Radar discriminant"),
    RED_LIGHT("Radar feu rouge", measuresSpeed = false),
    LEVEL_CROSSING("Radar passage à niveau", measuresSpeed = false),
    SECTION_START("Début de radar tronçon"),
    SECTION_END("Fin de radar tronçon"),
    /**
     * Lufop's "chantier" radars: the known spots of autonomous radars (4 in 5 stand on an official
     * control itinerary). The cabin moves every few weeks and no source dates them.
     */
    WORKZONE("Radar autonome possible", possible = true),
    MOBILE("Radar mobile", mobile = true),
    MOBILE_VEHICLE("Voiture radar", mobile = true),
    POLICE("Contrôle", mobile = true),
}

/**
 * A speed camera or control. [directionDeg] is the traffic heading it measures, to a few degrees
 * (null = unknown). [towardDeg] is the same heading as the official list words it ("from A to B"):
 * coarse, only good to tell the two ways of a road apart. [axisDeg] (0 to 180) is the line the
 * camera looks along when nothing says which of its two ways the traffic goes: both ways of the
 * roads along that line alert, not the roads across it. Without any of them, both ways of every
 * road it stands on alert. Section starts carry the section length; [reportedAtMs] dates mobile
 * reports.
 */
data class Radar(
    val id: String,
    val position: LatLon,
    val type: RadarType,
    val limitKmh: Int? = null,
    val directionDeg: Double? = null,
    val sectionLengthM: Double? = null,
    val reportedAtMs: Long? = null,
    val towardDeg: Double? = null,
    val axisDeg: Double? = null,
    /** End camera of an identified section (absent from older packs). */
    val sectionEndId: String? = null,
) {
    /** Some source says which way of the road it measures. */
    val senseKnown: Boolean get() = directionDeg != null || towardDeg != null

    /** Undated, expired and future reports cannot establish that a mobile camera is there now. */
    fun currentAt(nowMs: Long, maxAgeMs: Long = MOBILE_MAX_AGE_MS): Boolean =
        !type.mobile || (reportedAtMs != null && nowMs - reportedAtMs in 0..maxAgeMs)

    companion object {
        const val MOBILE_MAX_AGE_MS = 3 * 3_600_000L
    }
}

class RadarIndex(radars: Collection<Radar>) {
    private val index = GridIndex<Radar>(cellDeg = 0.02)

    init {
        for (r in radars) index.insert(BBox(r.position.lat, r.position.lon, r.position.lat, r.position.lon), r)
    }

    fun near(p: LatLon, radiusM: Double): List<Radar> =
        index.query(BBox.around(p, radiusM)).filter { Geo.distanceM(p, it.position) <= radiusM }

    fun currentNear(p: LatLon, radiusM: Double, nowMs: Long): List<Radar> =
        near(p, radiusM).filter { it.currentAt(nowMs) }
}
