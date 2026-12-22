package zenith.app

import android.content.Context
import com.google.android.gms.safetynet.SafetyNet
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Whether Google Play Protect checks what is installed on this phone: it may then ask the driver at
 * each update of Zenith, which does not come from the Play Store. Google lets an app know it (the
 * "Verify Apps" part of its SafetyNet library), never turn it off: only the driver can.
 */
object PlayProtect {
    private val _on = MutableStateFlow<Boolean?>(null)

    /** null: not known (not asked yet, or no Google services on this phone). */
    val on: StateFlow<Boolean?> = _on

    fun refresh(context: Context) {
        SafetyNet.getClient(context.applicationContext).isVerifyAppsEnabled()
            .addOnSuccessListener { _on.value = it.isVerifyAppsEnabled }
            .addOnFailureListener { _on.value = null }
    }
}
