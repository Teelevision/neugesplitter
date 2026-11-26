package eu.teele.neugesplitter

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_WEAK
import android.hardware.biometrics.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import android.hardware.biometrics.BiometricPrompt
import android.os.CancellationSignal
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import kotlin.time.Duration.Companion.minutes

/** How long the app may be away before the app lock closes again (PR-13). */
val AWAY = 1.minutes

/**
 * The app lock (PR-13), while [enabled]: closed when the app starts, and again once every activity
 * showing the app has been away for [AWAY]. Observes the lifecycle of each of them.
 *
 * @param clock milliseconds that keep counting while the device sleeps.
 */
class Lock(
    private val enabled: () -> Boolean,
    private val clock: () -> Long = SystemClock::elapsedRealtime,
) : DefaultLifecycleObserver {

    var locked by mutableStateOf(enabled())
        private set

    private var started = 0

    /** When the last activity showing the app stopped; null while one is started. */
    private var left: Long? = null

    override fun onStart(owner: LifecycleOwner) {
        if (started++ > 0) return
        val away = left ?: return
        left = null
        if (enabled() && clock() - away >= AWAY.inWholeMilliseconds) locked = true
    }

    override fun onStop(owner: LifecycleOwner) {
        if (--started == 0) left = clock()
    }

    fun unlock() {
        locked = false
    }
}

/** Whether the device has a screen lock, which the app lock asks for (PR-13). */
fun Context.secured(): Boolean = getSystemService(KeyguardManager::class.java).isDeviceSecure

/**
 * Asks for the device's biometrics or screen lock and calls [onSuccess] once given (PR-13). A
 * device without a screen lock has nothing to ask for, and is let in rather than shut out.
 */
fun Activity.authenticate(onSuccess: () -> Unit) {
    if (!secured()) return onSuccess()
    BiometricPrompt.Builder(this)
        .setTitle(getString(R.string.app_lock_prompt))
        .setAllowedAuthenticators(BIOMETRIC_WEAK or DEVICE_CREDENTIAL)
        .build()
        .authenticate(
            CancellationSignal(),
            mainExecutor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(
                    result: BiometricPrompt.AuthenticationResult
                ) = onSuccess()
            },
        )
}
