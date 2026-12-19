package zenith.app

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.core.graphics.drawable.toBitmap

/** A navigation app Zenith runs behind (Waze, Google Maps). */
data class NavApp(val label: String, val packageName: String) {
    fun launch(context: Context) {
        val intent = context.packageManager.getLaunchIntentForPackage(packageName) ?: return UiSound.failed()
        runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.onFailure { UiSound.failed() }
    }

    /** The app's own icon, drawn by the phone as its launcher shows it; null when it cannot be read. */
    fun icon(context: Context): Bitmap? =
        runCatching { context.packageManager.getApplicationIcon(packageName).toBitmap(ICON_PX, ICON_PX) }.getOrNull()

    companion object {
        /** Enough for the biggest tile of the dock on a dense screen. */
        private const val ICON_PX = 192

        private val KNOWN = listOf(NavApp("Waze", "com.waze"), NavApp("Maps", "com.google.android.apps.maps"))

        /** Installed ones only (declared in the manifest's <queries> so Android lets us see them). */
        fun installed(context: Context): List<NavApp> =
            KNOWN.filter { context.packageManager.getLaunchIntentForPackage(it.packageName) != null }
    }
}
