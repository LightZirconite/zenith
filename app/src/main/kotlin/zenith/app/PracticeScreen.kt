package zenith.app

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import zenith.core.Buzz
import zenith.core.ControlZone
import zenith.core.DriveSnapshot
import zenith.core.Radar

private val PracticeTeal = Color(0xFF30B0C7)
private val PracticeOrange = Color(0xFFFF9F0A)
private val PracticeRed = Color(0xFFFF6961)
private val PracticeBlue = Color(0xFF0A84FF)

/** The colour of a vibration's kind, the same in the settings' tries. */
private fun Buzz.color(): Color = when (this) {
    Buzz.INFO -> PracticeBlue
    Buzz.PRIORITY -> PracticeOrange
    Buzz.SPEED -> PracticeRed
}

/**
 * The driving-test practice's screen: the map alone, what comes next, and "Arrêter". No speed, no
 * music, no Canvas, no sound: the phone stays in a pocket, its screen goes off as usual, and it
 * vibrates before each junction ([Buzzer], from the drive service).
 */
@Composable
fun PracticeScreen(
    snapshot: DriveSnapshot?,
    radars: List<Radar>,
    zones: List<ControlZone>,
    data: DataStatus,
    /** The simulated drive (Réglages, « Essayer sur un trajet simulé »): the phone's sound is not touched. */
    demo: Boolean,
    /** "Ne pas déranger" allowed: calls and notifications fully silenced; else only on vibrate, which the screen says. */
    silenceAccess: Boolean,
    onStop: () -> Unit,
) {
    val lastKnown by DriveState.lastKnown.collectAsState()
    val outage by DriveState.gpsOutage.collectAsState()
    val bg = zen.bg
    val practice = snapshot?.practice
    Box(Modifier.fillMaxSize().background(bg)) {
        DriveMap(
            snapshot,
            radars,
            zones,
            Modifier.fillMaxSize(),
            // Low on the screen: the road ahead takes most of it.
            carAt = 0.62,
            lastKnown = lastKnown,
            // Only the edges fade, under the words at the top and the button at the bottom.
            overlay = Brush.verticalGradient(
                0f to bg.copy(alpha = 0.7f),
                0.2f to bg.copy(alpha = 0f),
                0.74f to bg.copy(alpha = 0f),
                1f to bg.copy(alpha = 0.92f),
            ),
        )
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            Column(Modifier.widthIn(max = 460.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PracticeChip(if (demo) "Entraînement au permis · trajet simulé" else "Entraînement au permis · son coupé", listOf(PracticeTeal))
                AnimatedVisibility(visible = !demo && outage != null, enter = fadeIn(), exit = fadeOut()) {
                    PracticeChip(outage?.label ?: "", listOf(PracticeOrange))
                }
                AnimatedVisibility(visible = !demo && (data.loading || data.error != null), enter = fadeIn(), exit = fadeOut()) {
                    PracticeChip(data.error ?: "Chargement des routes…", listOf(Color(0xFF8E8E93)))
                }
                // What comes next, with as many dots as the vibration has pulses.
                val next = practice?.next
                AnimatedContent(
                    next?.label to next?.buzz,
                    transitionSpec = {
                        (fadeIn(tween(250)) + scaleIn(spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMedium), initialScale = 0.85f))
                            .togetherWith(fadeOut(tween(150)) + scaleOut(tween(150), targetScale = 0.9f))
                    },
                    label = "practiceNext",
                ) { (label, buzz) ->
                    if (label != null && buzz != null) {
                        PracticeChip(
                            label + (next?.distanceM?.let { " · ${distanceText(it)}" } ?: ""),
                            List(buzz.pulses) { buzz.color() },
                            big = true,
                        )
                    }
                }
                if (practice?.noJunctions == true) {
                    PracticeNote(
                        "Les carrefours de cette zone ne sont pas encore dans les données de Zenith : pour l'instant, seuls " +
                            "les dangers, les radars et la vitesse font vibrer.",
                    )
                }
                if (!silenceAccess && !demo) {
                    PracticeNote(
                        "Appels et notifications seulement en vibreur : pour tout couper, autorise « Ne pas déranger » " +
                            "dans Réglages, Application, Entraînement au permis.",
                    )
                }
            }
            Spacer(Modifier.weight(1f))
            Text(
                "Une vibration : un carrefour, un stop, un feu, un rond-point, un danger ou un radar.\n" +
                    "Deux : une priorité à droite. Trois : trop vite.",
                color = zen.secondary,
                fontSize = 13.sp,
                lineHeight = 18.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
            )
            Box(
                Modifier.align(Alignment.CenterHorizontally).widthIn(max = 460.dp).fillMaxWidth()
                    .tap(shape = RoundedCornerShape(18.dp), sound = UiSound.Kind.OFF, lift = 1.04f, onClick = onStop)
                    .glass(RoundedCornerShape(18.dp))
                    .padding(vertical = 18.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text("Arrêter l'entraînement", color = PracticeRed, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/** A glass pill: coloured dots (one per pulse for what comes next), then its words on one line. */
@Composable
private fun PracticeChip(text: String, dots: List<Color>, big: Boolean = false) {
    Row(
        Modifier.glass(RoundedCornerShape(50)).padding(horizontal = if (big) 16.dp else 12.dp, vertical = if (big) 10.dp else 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        dots.forEachIndexed { i, color ->
            if (i > 0) Spacer(Modifier.width(4.dp))
            Box(Modifier.size(if (big) 10.dp else 8.dp).background(color, CircleShape))
        }
        Spacer(Modifier.width(if (big) 10.dp else 8.dp))
        Text(
            text,
            color = zen.text,
            fontSize = if (big) 20.sp else 13.sp,
            fontWeight = if (big) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            softWrap = false,
        )
    }
}

/** A few words on glass, wrapped: something the driver should know about this practice. */
@Composable
private fun PracticeNote(text: String) {
    Text(
        text,
        color = zen.text,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        modifier = Modifier.glass(RoundedCornerShape(16.dp)).padding(horizontal = 14.dp, vertical = 10.dp),
    )
}
