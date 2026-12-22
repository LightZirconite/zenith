package zenith.app

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.sin

/** What a page of the welcome shows of Zenith while it explains its permission. */
enum class WelcomeScene { DRIVE, NOTICE, TRIP, UPDATE, CAR, MUSIC, WINDOW }

val SCENE_WIDTH = 280.dp
val SCENE_HEIGHT = 150.dp

private val Alert = Color(0xFFFF453A)
private val Road = Color(0xFF0A84FF)
private val Done = Color(0xFF30D158)

/** One turn of a scene, then it starts again; both ends look the same or fade, so no jump is seen. */
private const val TURN_MS = 7_000

/** A little piece of Zenith at work, on glass: what the permission of the page is for, seen rather than told. */
@Composable
fun WelcomeScene(scene: WelcomeScene, tint: Color) {
    val loop = rememberInfiniteTransition(label = "scene")
    val t = loop.animateFloat(0f, 1f, infiniteRepeatable(tween(TURN_MS, easing = LinearEasing)), label = "sceneTurn")
    Box(Modifier.requiredSize(SCENE_WIDTH, SCENE_HEIGHT).glass(RoundedCornerShape(26.dp), zen.group)) {
        when (scene) {
            WelcomeScene.DRIVE -> DriveScene(t)
            WelcomeScene.NOTICE -> NoticeScene(t)
            WelcomeScene.TRIP -> TripScene(t, tint)
            WelcomeScene.UPDATE -> UpdateScene(t, tint)
            WelcomeScene.CAR -> CarScene(t, tint)
            WelcomeScene.MUSIC -> MusicScene(t, tint)
            WelcomeScene.WINDOW -> WindowScene(t)
        }
    }
}

/** 0 to 1 between [from] and [to] of the turn, eased. */
private fun ramp(t: Float, from: Float, to: Float): Float = ((t - from) / (to - from)).coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }

/** Shown from [from] to [to] of the turn, in and out softly. */
private fun shown(t: Float, from: Float, to: Float): Float = ramp(t, from, from + 0.06f) * (1 - ramp(t, to - 0.06f, to))

/** The speed, the limit and the radar coming nearer on the road. */
@Composable
private fun DriveScene(t: State<Float>) {
    val metres by remember { derivedStateOf { (400 - (t.value / 0.8f * 400).toInt() / 50 * 50).coerceAtLeast(0) } }
    val speed by remember { derivedStateOf { 86 - (ramp(t.value, 0.25f, 0.55f) * 6).toInt() } }
    Canvas(Modifier.fillMaxSize()) { road(t.value) }
    Column(Modifier.fillMaxSize().padding(start = 18.dp, top = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("$speed", color = if (speed > 80) Alert else zen.text, fontSize = 50.sp, lineHeight = 52.sp, fontFamily = Digits, fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(12.dp))
            Sign(80, 44.dp)
        }
        Text("km/h", color = zen.dim, fontSize = 13.sp, lineHeight = 15.sp)
        Spacer(Modifier.height(6.dp))
        Row(
            Modifier.graphicsLayer { alpha = shown(t.value, 0f, 0.9f) }
                .background(Alert.copy(alpha = 0.9f), CircleShape).padding(start = 9.dp, end = 12.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Glyph(Glyphs.camera, 15.dp, Color.White)
            Spacer(Modifier.width(6.dp))
            Text(if (metres > 0) "Radar · $metres m" else "Radar", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

private fun DrawScope.road(t: Float) {
    val w = size.width
    val h = size.height
    val path = Path().apply {
        moveTo(w * 0.66f, h * 1.05f)
        cubicTo(w * 0.7f, h * 0.7f, w * 0.95f, h * 0.62f, w * 0.88f, h * 0.3f)
        cubicTo(w * 0.86f, h * 0.16f, w * 0.8f, h * 0.08f, w * 0.8f, -h * 0.05f)
    }
    drawPath(path, Road.copy(alpha = 0.22f), style = Stroke(13.dp.toPx(), cap = StrokeCap.Round))
    drawPath(path, Road, style = Stroke(5.dp.toPx(), cap = StrokeCap.Round))
    val measure = PathMeasure().apply { setPath(path, false) }
    val radar = measure.getPosition(measure.length * 0.72f)
    val near = ((t / 0.12f) % 1f).takeIf { t < 0.84f } ?: 1f
    drawCircle(Alert.copy(alpha = 0.5f * (1 - near)), 8.dp.toPx() * (1 + 1.2f * near), radar)
    drawCircle(Color.White, 8.dp.toPx(), radar)
    drawCircle(Alert, 5.5.dp.toPx(), radar)
    val at = measure.getPosition(measure.length * (0.1f + 0.62f * (t / 0.8f).coerceAtMost(1f) + 0.2f * ramp(t, 0.8f, 1f)))
    val alpha = shown(t, 0f, 1f)
    drawCircle(Color.White.copy(alpha = alpha), 8.dp.toPx(), at)
    drawCircle(Road.copy(alpha = alpha), 5.5.dp.toPx(), at)
}

/** The locked screen, and Zenith still there. */
@Composable
private fun NoticeScene(t: State<Float>) {
    val metres by remember { derivedStateOf { 400 - (t.value * 8).toInt().coerceAtMost(7) * 50 } }
    Column(Modifier.fillMaxSize().padding(top = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("14:32", color = zen.text.copy(alpha = 0.85f), fontSize = 34.sp, lineHeight = 38.sp, fontFamily = Digits, fontWeight = FontWeight.SemiBold)
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 8.dp).fillMaxWidth()
                .graphicsLayer { translationY = -14.dp.toPx() * (1 - ramp(t.value, 0f, 0.08f)); alpha = shown(t.value, 0f, 1f) }
                .background(zen.text.copy(alpha = 0.1f), RoundedCornerShape(17.dp)).padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Logo(36.dp)
            Spacer(Modifier.width(10.dp))
            Column {
                Text("Zenith · 84 km/h", color = zen.text, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold)
                Text("Radar fixe dans $metres m", color = zen.secondary, fontSize = 13.sp, lineHeight = 17.sp)
            }
        }
    }
}

/** A long way, every radar of it announced to the end. */
@Composable
private fun TripScene(t: State<Float>, tint: Color) {
    val radars by remember { derivedStateOf { (ramp(t.value, 0.05f, 0.85f) * 23).toInt() } }
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 16.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Paris", color = zen.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.weight(1f))
            Text("4 h 12 de route", color = zen.dim, fontSize = 13.sp)
            Spacer(Modifier.weight(1f))
            Text("Lyon", color = zen.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        }
        val rail = zen.text.copy(alpha = 0.16f)
        Canvas(Modifier.fillMaxWidth().height(42.dp)) {
            val y = center.y
            val k = ramp(t.value, 0.05f, 0.85f)
            val light = 1 - ramp(t.value, 0.94f, 1f)
            val line = 5.dp.toPx()
            drawLine(rail, Offset(0f, y), Offset(size.width, y), line, StrokeCap.Round)
            drawLine(tint.copy(alpha = light), Offset(0f, y), Offset(size.width * k, y), line, StrokeCap.Round)
            for (at in RADARS) {
                val passed = k >= at
                drawCircle(if (passed) Done.copy(alpha = 0.3f + 0.7f * light) else Alert, 5.5.dp.toPx(), Offset(size.width * at, y))
            }
            drawCircle(tint.copy(alpha = light), 9.dp.toPx(), Offset(size.width * k, y))
            drawCircle(Color.White.copy(alpha = light), 6.dp.toPx(), Offset(size.width * k, y))
        }
        Text("Écran éteint · $radars radars annoncés", color = zen.secondary, fontSize = 13.sp, modifier = Modifier.align(Alignment.CenterHorizontally))
    }
}

private val RADARS = listOf(0.14f, 0.33f, 0.52f, 0.7f, 0.88f)

/** A new version arriving by itself. */
@Composable
private fun UpdateScene(t: State<Float>, tint: Color) {
    val ready by remember { derivedStateOf { t.value in 0.62f..0.97f } }
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Logo(46.dp)
            Spacer(Modifier.width(14.dp))
            Column {
                Text("Nouvelle version", color = zen.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                Text(if (ready) "Installée, prête à rouler" else "Elle s'installe toute seule", color = zen.secondary, fontSize = 13.sp)
            }
        }
        Spacer(Modifier.height(18.dp))
        val rail = zen.text.copy(alpha = 0.14f)
        Canvas(Modifier.fillMaxWidth().height(7.dp)) {
            val round = CornerRadius(size.height / 2)
            val k = ramp(t.value, 0.05f, 0.6f)
            drawRoundRect(rail, cornerRadius = round)
            val light = 1 - ramp(t.value, 0.94f, 1f)
            if (k > 0.01f) drawRoundRect((if (ready) Done else tint).copy(alpha = light), size = Size(size.width * k, size.height), cornerRadius = round)
        }
    }
}

/** The car leaves, Zenith with it. */
@Composable
private fun CarScene(t: State<Float>, tint: Color) {
    val dash = zen.text.copy(alpha = 0.3f)
    Box(Modifier.fillMaxSize()) {
        Canvas(Modifier.fillMaxSize()) {
            val y = size.height * 0.6f
            // Slowly away, then steadily: the dashes run under the car.
            val gone = 26.dp.toPx() * 14 * ramp(t.value, 0.1f, 0.95f)
            drawLine(
                dash, Offset(0f, y), Offset(size.width, y), 3.dp.toPx(), StrokeCap.Round,
                PathEffect.dashPathEffect(floatArrayOf(14.dp.toPx(), 12.dp.toPx()), gone),
            )
        }
        Glyph(
            Glyphs.car, 54.dp, tint,
            Modifier.align(Alignment.Center).graphicsLayer { translationY = -14.dp.toPx() + 1.2.dp.toPx() * sin(t.value * 40 * PI.toFloat()) * shown(t.value, 0.1f, 0.95f) },
        )
        Row(
            Modifier.align(Alignment.TopCenter).padding(top = 12.dp)
                .graphicsLayer { val k = shown(t.value, 0.25f, 0.95f); alpha = k; scaleX = 0.92f + 0.08f * k; scaleY = scaleX }
                .background(zen.text.copy(alpha = 0.12f), CircleShape).padding(horizontal = 12.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(7.dp).background(Done, CircleShape))
            Spacer(Modifier.width(7.dp))
            Text("Zenith est en route", color = zen.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

/** The music card of the drive. */
@Composable
private fun MusicScene(t: State<Float>, tint: Color) {
    val violet = Color(0xFF5E5CE6)
    Column(Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(54.dp).clip(RoundedCornerShape(13.dp)).background(Brush.linearGradient(listOf(violet, tint, Color(0xFFFF9F0A)))),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(Modifier.size(26.dp, 24.dp)) {
                    val bar = 4.dp.toPx()
                    for (i in 0 until 4) {
                        // Whole turns of the loop: no jump when it starts again.
                        val high = size.height * (0.4f + 0.3f * (1 + sin(2 * PI.toFloat() * t.value * (9 + 2 * i) + i)))
                        val x = i * (size.width - bar) / 3
                        drawRoundRect(Color.White, Offset(x, (size.height - high) / 2), Size(bar, high), CornerRadius(bar / 2))
                    }
                }
            }
            Spacer(Modifier.width(13.dp))
            Column {
                Text("Ton titre en cours", color = zen.text, fontSize = 16.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold)
                Text("Ton artiste", color = zen.secondary, fontSize = 13.sp, lineHeight = 17.sp)
            }
        }
        Spacer(Modifier.height(10.dp))
        val rail = zen.text.copy(alpha = 0.16f)
        val played = zen.text
        Canvas(Modifier.fillMaxWidth().height(3.dp)) {
            val round = CornerRadius(size.height / 2)
            drawRoundRect(rail, cornerRadius = round)
            drawRoundRect(played.copy(alpha = shown(t.value, 0f, 1f)), size = Size(size.width * (0.2f + 0.5f * t.value), size.height), cornerRadius = round)
        }
        Row(Modifier.fillMaxWidth().padding(top = 9.dp), Arrangement.spacedBy(116.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
            Skip(back = true)
            Skip(back = false)
        }
    }
}

@Composable
private fun Skip(back: Boolean) {
    val ink = zen.text
    Canvas(Modifier.size(20.dp, 15.dp).graphicsLayer { scaleX = if (back) -1f else 1f }) {
        val half = size.width * 0.46f
        for (i in 0..1) {
            drawPath(
                Path().apply {
                    moveTo(i * half, 0f)
                    lineTo((i + 1) * half, center.y)
                    lineTo(i * half, size.height)
                    close()
                },
                ink,
            )
        }
    }
}

/** Zenith's little window over a navigation app. */
@Composable
private fun WindowScene(t: State<Float>) {
    val street = zen.text.copy(alpha = 0.1f)
    Box(Modifier.fillMaxSize()) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val wide = 9.dp.toPx()
            drawLine(street, Offset(0f, h * 0.3f), Offset(w, h * 0.12f), wide)
            drawLine(street, Offset(w * 0.12f, 0f), Offset(w * 0.3f, h), wide)
            drawLine(street, Offset(0f, h * 0.86f), Offset(w, h * 0.7f), wide)
            drawLine(street, Offset(w * 0.55f, 0f), Offset(w * 0.68f, h), wide)
            val way = Path().apply {
                moveTo(w * 0.27f, h * 1.05f)
                lineTo(w * 0.24f, h * 0.83f)
                quadraticTo(w * 0.22f, h * 0.72f, w * 0.2f, h * 0.5f)
                lineTo(w * 0.17f, h * 0.27f)
                lineTo(w * 0.6f, h * 0.19f)
            }
            drawPath(way, Road, style = Stroke(6.dp.toPx(), cap = StrokeCap.Round))
        }
        Column(
            Modifier.align(Alignment.CenterEnd).padding(end = 18.dp)
                .graphicsLayer { val k = ramp(t.value, 0.06f, 0.14f) * (1 - ramp(t.value, 0.94f, 1f)); alpha = k; scaleX = 0.7f + 0.3f * k; scaleY = scaleX }
                .background(if (zen.dark) Color(0xFF111114) else Color.White, RoundedCornerShape(18.dp))
                .border(0.75.dp, zen.text.copy(alpha = 0.16f), RoundedCornerShape(18.dp))
                .padding(horizontal = 13.dp, vertical = 9.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("80", color = zen.text, fontSize = 38.sp, lineHeight = 40.sp, fontFamily = Digits, fontWeight = FontWeight.Bold)
                Spacer(Modifier.width(9.dp))
                Sign(80, 34.dp)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Glyph(Glyphs.camera, 13.dp, Alert)
                Spacer(Modifier.width(5.dp))
                Text("Radar · 300 m", color = Alert, fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun Sign(limit: Int, size: Dp) {
    Box(Modifier.size(size).background(Color.White, CircleShape).border(size * 0.106f, Alert, CircleShape), contentAlignment = Alignment.Center) {
        Text("$limit", color = Color.Black, fontSize = (size.value * 0.385f).sp, fontFamily = Digits, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun Logo(size: Dp) {
    Box(Modifier.size(size).clip(RoundedCornerShape(size * 0.25f)).background(Color.Black), contentAlignment = Alignment.Center) {
        Image(painterResource(R.drawable.ic_logo_foreground), null, Modifier.requiredSize(size * 1.45f))
    }
}

@Composable
private fun Glyph(icon: ImageVector, size: Dp, tint: Color, modifier: Modifier = Modifier) {
    Image(icon, null, modifier.size(size), colorFilter = ColorFilter.tint(tint))
}
