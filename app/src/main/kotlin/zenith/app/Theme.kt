package zenith.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import zenith.core.ThemeClock
import java.util.Calendar

/**
 * The numbers read at a glance (speed, limit, distance, time): Inter's digits, round like the
 * iPhone's own, all as wide as one another so a number does not jump as it changes. Only those
 * glyphs are in the files; anything else falls back to the phone's font.
 */
val Digits = FontFamily(Font(R.font.digits_semibold, FontWeight.SemiBold), Font(R.font.digits_bold, FontWeight.Bold))

/** Keep the stored "system" key for drivers who already chose automatic appearance. */
enum class Appearance(val key: String, val label: String) {
    SYSTEM("system", "Automatique"),
    LIGHT("light", "Clair"),
    DARK("dark", "Sombre"),
    ;

    companion object {
        fun of(key: String?): Appearance = entries.firstOrNull { it.key == key } ?: SYSTEM
    }
}

/**
 * The colours of one appearance, the iOS way: dark is black with grey glass, light is the pale grey
 * of iOS with white glass. The alert island, the limit signs and the flight through space keep their
 * own colours in both (an island is black, a sign is white, space is dark).
 */
@Immutable
class Palette(
    val dark: Boolean,
    /** Behind everything: black, or the pale grey of iOS grouped lists. */
    val bg: Color,
    /** Words and numbers. */
    val text: Color,
    /** Second line of a row, details. */
    val secondary: Color,
    /** Quiet labels (road name, "km/h", credits). */
    val dim: Color,
    /** Glass of the drive screen: chips, cards, buttons, the music strip. */
    val glass: Color,
    /** Rim of a glass surface: bright upper left, almost gone in the middle, a glint lower right. */
    val rim: Brush,
    /** Light catching the top of glass. */
    val sheen: Brush,
    /** Light under the finger on glass. */
    val press: Color,
    /** A group of the settings. */
    val group: Color,
    /** Between two rows of a group. */
    val hairline: Color,
    /** Shadow behind words over the map or a video, so they stay readable. */
    val halo: Color,
    /** The track of a switch turned off. */
    val switchOff: Color,
    /** Actions and links. */
    val accent: Color,
    /** The prominent button (Démarrer): white on dark, black on light. */
    val prominent: Color,
    val onProminent: Color,
)

val DarkPalette = Palette(
    dark = true,
    bg = Color.Black,
    text = Color.White,
    secondary = Color(0xFFAEAEB2),
    dim = Color(0xFF8E8E93),
    glass = Color(0xA61F1F24),
    rim = Brush.linearGradient(
        0f to Color.White.copy(alpha = 0.3f),
        0.35f to Color.White.copy(alpha = 0.07f),
        0.7f to Color.White.copy(alpha = 0.05f),
        1f to Color.White.copy(alpha = 0.16f),
    ),
    sheen = Brush.verticalGradient(0f to Color.White.copy(alpha = 0.09f), 0.5f to Color.Transparent),
    press = Color.White.copy(alpha = 0.2f),
    group = Color(0xCC1C1C1F),
    hairline = Color.White.copy(alpha = 0.1f),
    halo = Color.Black,
    switchOff = Color(0xFF39393D),
    accent = Color(0xFF0A84FF),
    prominent = Color.White,
    onProminent = Color.Black,
)

val LightPalette = Palette(
    dark = false,
    bg = Color(0xFFF2F2F7),
    text = Color.Black,
    secondary = Color(0x993C3C43),
    dim = Color(0xFF8A8A8E),
    glass = Color(0xC7FFFFFF),
    rim = Brush.linearGradient(
        0f to Color.White,
        0.35f to Color.Black.copy(alpha = 0.04f),
        0.7f to Color.Black.copy(alpha = 0.05f),
        1f to Color.Black.copy(alpha = 0.1f),
    ),
    sheen = Brush.verticalGradient(0f to Color.White.copy(alpha = 0.55f), 0.5f to Color.Transparent),
    press = Color.Black.copy(alpha = 0.08f),
    group = Color.White,
    hairline = Color(0x4A3C3C43),
    halo = Color.White,
    switchOff = Color(0xFFE9E9EA),
    accent = Color(0xFF007AFF),
    prominent = Color.Black,
    onProminent = Color.White,
)

private val LocalPalette = staticCompositionLocalOf { DarkPalette }

/** The colours of the appearance on screen. */
val zen: Palette
    @Composable @ReadOnlyComposable
    get() = LocalPalette.current

private val themeClock = ThemeClock()

/** UI thread only. The theme never starts the GPS or uses the demo's simulated location. */
private fun automaticDark(): Boolean {
    val now = Calendar.getInstance()
    DriveState.snapshot.value?.takeUnless { it.estimated || DriveState.demo.value }?.let {
        themeClock.locate(it.timeMs, it.position.lat, it.position.lon)
    }
    return themeClock.dark(now.timeInMillis, now.get(Calendar.HOUR_OF_DAY), now.get(Calendar.DST_OFFSET) != 0)
}

/** Check on first fix, on return to the foreground and at each minute, including in PiP. */
@Composable
fun Appearance.isDark(): Boolean = when (this) {
    Appearance.SYSTEM -> {
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        produceState(remember { automaticDark() }, lifecycle) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                DriveState.snapshot.map { it != null }.distinctUntilChanged().collectLatest {
                    while (true) {
                        value = automaticDark()
                        delay(60_000L - System.currentTimeMillis() % 60_000L)
                    }
                }
            }
        }.value
    }
    Appearance.LIGHT -> false
    Appearance.DARK -> true
}

/**
 * The whole app in [appearance]: its palette for every screen, and the status bar's icons dark on
 * a light screen, light on a dark one.
 */
@Composable
fun ZenithTheme(appearance: Appearance, content: @Composable () -> Unit) {
    val dark = appearance.isDark()
    val view = LocalView.current
    SideEffect {
        val window = (view.context as? android.app.Activity)?.window ?: return@SideEffect
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
    }
    CompositionLocalProvider(LocalPalette provides if (dark) DarkPalette else LightPalette, content = content)
}

/** Forces a palette for a part that keeps its own look (the flight through space, the alert island). */
@Composable
fun WithPalette(palette: Palette, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalPalette provides palette, content = content)
}
