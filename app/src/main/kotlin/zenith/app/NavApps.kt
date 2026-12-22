package zenith.app

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.AdaptiveIconDrawable
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.toBitmap
import kotlin.math.roundToInt

/** A navigation app Zenith runs behind (Waze, Google Maps). */
data class NavApp(val label: String, val packageName: String) {
    fun launch(context: Context) {
        val intent = context.packageManager.getLaunchIntentForPackage(packageName) ?: return UiSound.failed()
        runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.onFailure { UiSound.failed() }
    }

    /**
     * The app's own icon as a full square of [px] (the screen rounds its corners, as on iPhone); null
     * when it cannot be read. Its two layers are drawn here, not through the phone's launcher shape: a
     * maker's circle or petal would leave the drawing small in the middle of the tile. At the exact
     * size shown: a bigger picture shrunk on screen has rough edges.
     */
    fun icon(context: Context, px: Int): Bitmap? = runCatching {
        val drawable = context.packageManager.getApplicationIcon(packageName)
        if (drawable !is AdaptiveIconDrawable) return@runCatching drawable.toBitmap(px, px)
        val bitmap = createBitmap(px, px)
        val canvas = Canvas(bitmap)
        val spill = (px * LAYER_SPILL).roundToInt()
        for (layer in listOfNotNull(drawable.background, drawable.foreground)) {
            layer.setBounds(-spill, -spill, px + spill, px + spill)
            layer.draw(canvas)
        }
        bitmap
    }.getOrNull()

    companion object {
        /**
         * How far a layer goes past the tile on each side: a layer is 108 wide for 72 shown (a quarter
         * more each side), and the drawing a tenth bigger than a launcher's, as in the App Store's.
         */
        private const val LAYER_SPILL = 0.325f

        private val KNOWN = listOf(NavApp("Waze", "com.waze"), NavApp("Maps", "com.google.android.apps.maps"))

        /** Installed ones only (declared in the manifest's <queries> so Android lets us see them). */
        fun installed(context: Context): List<NavApp> =
            KNOWN.filter { context.packageManager.getLaunchIntentForPackage(it.packageName) != null }
    }
}
