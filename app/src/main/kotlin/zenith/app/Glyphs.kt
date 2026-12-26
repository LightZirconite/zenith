package zenith.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Small line icons drawn from 24 × 24 path data (no icon library: the APK stays light). Same
 * drawings as the iPhone's, which uses SF Symbols where they exist.
 */
object Glyphs {
    private fun line(name: String, d: String, width: Float = 2f): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
            .addPath(
                PathParser().parsePathString(d).toNodes(),
                stroke = SolidColor(Color.White),
                strokeLineWidth = width,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
            .build()

    val gear by lazy {
        line(
            "gear",
            "M12 9a3 3 0 1 0 0 6a3 3 0 1 0 0-6M19.4 15a1.7 1.7 0 0 0 .3 1.8l.1.1a2 2 0 1 1-2.8 2.8l-.1-.1a1.7 1.7 0 0 0-1.8-.3 " +
                "1.7 1.7 0 0 0-1 1.5V21a2 2 0 1 1-4 0v-.1a1.7 1.7 0 0 0-1.1-1.5 1.7 1.7 0 0 0-1.8.3l-.1.1a2 2 0 1 1-2.8-2.8l.1-.1a1.7 " +
                "1.7 0 0 0 .3-1.8 1.7 1.7 0 0 0-1.5-1H3a2 2 0 1 1 0-4h.1a1.7 1.7 0 0 0 1.5-1.1 1.7 1.7 0 0 0-.3-1.8l-.1-.1a2 2 0 1 1 " +
                "2.8-2.8l.1.1a1.7 1.7 0 0 0 1.8.3H9a1.7 1.7 0 0 0 1-1.5V3a2 2 0 1 1 4 0v.1a1.7 1.7 0 0 0 1 1.5 1.7 1.7 0 0 0 1.8-.3l.1-.1a2 " +
                "2 0 1 1 2.8 2.8l-.1.1a1.7 1.7 0 0 0-.3 1.8V9a1.7 1.7 0 0 0 1.5 1H21a2 2 0 1 1 0 4h-.1a1.7 1.7 0 0 0-1.5 1z",
            1.8f,
        )
    }
    val camera by lazy { line("camera", "M5 7h9a2 2 0 0 1 2 2v6a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V9a2 2 0 0 1 2-2zM16 10.5L21 8v8l-5-2.5", 2.4f) }
    val check by lazy { line("check", "M5 12.5l4.5 4.5L19 7.5", 3.2f) }
    val section by lazy { line("section", "M4 18h3M17 18h3M7 18l3-12h4l3 12M12 9v2M12 14v2", 2.2f) }
    val voice by lazy { line("voice", "M12 3a3 3 0 0 0-3 3v6a3 3 0 0 0 6 0V6a3 3 0 0 0-3-3zM5 11a7 7 0 0 0 14 0M12 18v3") }
    val volume by lazy { line("volume", "M4 9h4l5-4v14l-5-4H4zM16 9a4 4 0 0 1 0 6M19 6a8 8 0 0 1 0 12") }
    val pause by lazy { line("pause", "M9 5v14M15 5v14", 2.6f) }
    val learner by lazy { line("learner", "M12 3l9 4-9 4-9-4zM7 9v5c0 2 2.5 3 5 3s5-1 5-3V9") }
    val rain by lazy { line("rain", "M7 15a4 4 0 1 1 1-7.9A5 5 0 0 1 18 9a3.5 3.5 0 0 1-1 6.8M8 19l-1 2M12 19l-1 2M16 19l-1 2") }
    val auto by lazy { line("auto", "M12 3v4M12 17v4M3 12h4M17 12h4M12 9a3 3 0 1 0 0 6a3 3 0 1 0 0-6") }
    val car by lazy { line("car", "M3.5 12l1.9-5.1A2 2 0 0 1 7.3 5.6h9.4a2 2 0 0 1 1.9 1.3L20.5 12v5h-17zM3.5 12h17M6.2 17v2M17.8 17v2M7 14.6h1M16 14.6h1") }
    val park by lazy { line("park", "M7 21V3h6a4 4 0 0 1 0 8H7") }
    val link by lazy { line("link", "M10 14a4 4 0 0 0 6 0l3-3a4 4 0 0 0-6-6l-1 1M14 10a4 4 0 0 0-6 0l-3 3a4 4 0 0 0 6 6l1-1") }
    val navigate by lazy { line("navigate", "M12 3l7.5 17.5L12 16.5l-7.5 4z", 2.2f) }
    val music by lazy { line("music", "M9 18V5l11-2v13M9 18a3 3 0 1 1-6 0a3 3 0 1 1 6 0M20 16a3 3 0 1 1-6 0a3 3 0 1 1 6 0") }
    val canvas by lazy { line("canvas", "M5 4h14v16H5zM10 9v6l5-3z") }
    val update by lazy { line("update", "M20 12a8 8 0 1 1-2.3-5.7M20 4v5h-5") }
    val trip by lazy { line("trip", "M5 19c4-1 2-6 7-7s3-6 7-7M5 17.5a1.5 1.5 0 1 0 0 3a1.5 1.5 0 1 0 0-3M19 3.5a1.5 1.5 0 1 0 0 3a1.5 1.5 0 1 0 0-3") }
    val sound by lazy { line("sound", "M3 12h2M7 8v8M11 5v14M15 8v8M19 11v2") }
    val gauge by lazy { line("gauge", "M4 17a8 8 0 1 1 16 0M12 17l4-5") }
    val warning by lazy { line("warning", "M12 4L2.5 20h19zM12 10v4.5M12 17.2v.1", 2.2f) }
    val globe by lazy { line("globe", "M12 3a9 9 0 1 0 0 18a9 9 0 1 0 0-18M3 12h18M12 3c3.5 3 3.5 15 0 18M12 3c-3.5 3-3.5 15 0 18") }
    val appearance by lazy { line("appearance", "M12 3a9 9 0 1 0 0 18a9 9 0 1 0 0-18M12 3v18M12 7h4M12 11h5M12 15h4") }
    val screen by lazy { line("screen", "M7 3h10a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2zM10 18h4") }
    val sun by lazy { line("sun", "M12 8a4 4 0 1 0 0 8a4 4 0 1 0 0-8M12 2.5v2M12 19.5v2M2.5 12h2M19.5 12h2M5.3 5.3l1.4 1.4M17.3 17.3l1.4 1.4M5.3 18.7l1.4-1.4M17.3 6.7l1.4-1.4") }
    val moon by lazy { line("moon", "M20 14.5A8 8 0 1 1 9.5 4a6.5 6.5 0 0 0 10.5 10.5z") }
    /** A phone shaking: the driving-test practice's vibrations. */
    val vibrate by lazy { line("vibrate", "M9 3h6a1.5 1.5 0 0 1 1.5 1.5v15A1.5 1.5 0 0 1 15 21H9a1.5 1.5 0 0 1-1.5-1.5v-15A1.5 1.5 0 0 1 9 3zM4 9v6M20 9v6") }
    val battery by lazy { line("battery", "M4 8h13a1.5 1.5 0 0 1 1.5 1.5v5A1.5 1.5 0 0 1 17 16H4a1.5 1.5 0 0 1-1.5-1.5v-5A1.5 1.5 0 0 1 4 8zM21.5 11v2M11 9.5l-2 2.7h3l-2 2.7") }
    val touch by lazy { line("touch", "M9 12V5a1.8 1.8 0 0 1 3.6 0v5.5l5 1.2a2 2 0 0 1 1.5 2.3l-.8 4.3a3 3 0 0 1-3 2.7h-3a4 4 0 0 1-3.2-1.6L5.6 15a1.7 1.7 0 0 1 2.6-2.1z", 1.8f) }
    val bell by lazy { line("bell", "M6 16V11a6 6 0 0 1 12 0v5l2 2H4zM10 20a2 2 0 0 0 4 0") }
    val bellOff by lazy { line("bellOff", "M6 16V11a6 6 0 0 1 12 0v5l2 2H4zM10 20a2 2 0 0 0 4 0M4 4l16 16") }
}

/** The coloured rounded square of a settings row, the iOS way, with its white glyph. */
@Composable
fun GlyphTile(icon: ImageVector, color: Color, size: Dp = 30.dp) {
    Box(Modifier.size(size).background(color, RoundedCornerShape(size * 0.27f)), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(size * 0.6f))
    }
}
