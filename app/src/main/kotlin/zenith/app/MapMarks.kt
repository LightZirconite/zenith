package zenith.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader

/** What stands on the map, drawn once at so many pixels per dp: the same on the online map ([DriveMap]) and on ours ([SimpleMap]). */
internal object MapMarks {
    /** Arrow pointing up: blue body, white outline, soft blue glow. */
    fun puck(density: Float): Bitmap {
        val size = (40 * density).toInt()
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val f = size.toFloat()
        val path = Path().apply {
            moveTo(f * 0.5f, f * 0.12f)
            lineTo(f * 0.82f, f * 0.86f)
            lineTo(f * 0.5f, f * 0.68f)
            lineTo(f * 0.18f, f * 0.86f)
            close()
        }
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = 0xFF0A84FF.toInt()
            setShadowLayer(f * 0.08f, 0f, 0f, 0xAA0A84FF.toInt())
        }
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeJoin = Paint.Join.ROUND
            strokeWidth = f * 0.07f
            color = 0xFFFFFFFF.toInt()
        }
        canvas.drawPath(path, fill)
        canvas.drawPath(path, stroke)
        return bitmap
    }

    /**
     * A radar's pin, standing on the map: a limit sign (white disc, ring in the radar's colour, its
     * limit inside, or a camera when it has none) on a short pointer down to the road, softly
     * shadowed; [active] (alerting) a third larger.
     */
    fun radarPin(color: Int, limit: Int?, active: Boolean, density: Float): Bitmap {
        val k = density * (if (active) 1.3f else 1f)
        val w = 34 * k
        val h = 46 * k
        val bitmap = Bitmap.createBitmap(w.toInt(), h.toInt(), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val cx = w / 2
        val r = 13 * k
        val cy = 3 * k + r
        val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = 0xFFFFFFFF.toInt()
            setShadowLayer(3 * k, 0f, 1.2f * k, 0x66000000)
        }
        // The pointer, from under the sign down to the road.
        val pointer = Path().apply {
            moveTo(cx - r * 0.42f, cy + r * 0.7f)
            lineTo(cx, h - 2 * k)
            lineTo(cx + r * 0.42f, cy + r * 0.7f)
            close()
        }
        canvas.drawPath(pointer, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; setShadowLayer(2 * k, 0f, 1f * k, 0x44000000) })
        canvas.drawCircle(cx, cy, r, shadow)
        val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = r * 0.24f
            this.color = color
        }
        canvas.drawCircle(cx, cy, r - ring.strokeWidth / 2, ring)
        if (limit != null) {
            val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.color = 0xFF000000.toInt()
                textAlign = Paint.Align.CENTER
                textSize = r * (if (limit >= 100) 0.78f else 0.95f)
                typeface = android.graphics.Typeface.DEFAULT_BOLD
            }
            canvas.drawText(limit.toString(), cx, cy - (text.descent() + text.ascent()) / 2, text)
        } else {
            // No limit known (red light, level crossing…): a little camera in the radar's colour.
            val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
            canvas.drawRoundRect(RectF(cx - r * 0.5f, cy - r * 0.3f, cx + r * 0.5f, cy + r * 0.34f), r * 0.12f, r * 0.12f, ink)
            canvas.drawRect(RectF(cx - r * 0.18f, cy - r * 0.44f, cx + r * 0.18f, cy - r * 0.28f), ink)
            canvas.drawCircle(cx, cy + r * 0.02f, r * 0.19f, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = 0xFFFFFFFF.toInt() })
        }
        return bitmap
    }

    /** The still position: a blue dot in a white ring, softly shadowed. */
    fun dot(density: Float): Bitmap {
        val size = (26 * density).toInt()
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val c = size / 2f
        val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFFFFFF.toInt()
            setShadowLayer(size * 0.12f, 0f, 0f, 0x88000000.toInt())
        }
        canvas.drawCircle(c, c, size * 0.36f, ring)
        canvas.drawCircle(c, c, size * 0.27f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF0A84FF.toInt() })
        return bitmap
    }

    /** The beam pointing up from the middle: a 60° cone of blue light fading outwards. */
    fun beam(density: Float): Bitmap {
        val size = (120 * density).toInt()
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val c = size / 2f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                c, c, c,
                intArrayOf(0x990A84FF.toInt(), 0x550A84FF, 0x000A84FF),
                floatArrayOf(0f, 0.45f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        // Up is -90° on the canvas: the cone from -120° to -60°.
        canvas.drawArc(RectF(0f, 0f, size.toFloat(), size.toFloat()), -120f, 60f, true, paint)
        return bitmap
    }

    /** A soft round light lying on the road, [radius] dp: under the car, under a radar. */
    fun glow(color: Int, radius: Float, density: Float): Bitmap {
        val size = (2 * radius * density).toInt().coerceAtLeast(2)
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = size / 2f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = RadialGradient(c, c, c, color, color and 0xFFFFFF, Shader.TileMode.CLAMP) }
        Canvas(bitmap).drawCircle(c, c, c, paint)
        return bitmap
    }
}
