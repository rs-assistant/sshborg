package com.sshborg.data

import android.os.Build
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.lang.ref.WeakReference
import kotlin.coroutines.resume

/**
 * A fresh system authentication is required for every new SSH transport connection.
 * This is a connection gate, NOT cryptographic authorization of the AES Keystore key.
 * No cached grant is issued. Missing foreground Activity or unavailable authenticators
 * fails closed. Call before loading credentials, and again for each reconnect attempt.
 */
object ConnectionAuthorization {
    private val mutex = Mutex()
    @Volatile private var activityRef: WeakReference<FragmentActivity>? = null

    fun register(activity: FragmentActivity) {
        activityRef = WeakReference(activity)
    }

    fun unregister(activity: FragmentActivity) {
        if (activityRef?.get() === activity) activityRef = null
    }

    suspend fun requireFreshAuthentication(): Boolean = mutex.withLock {
        withContext(Dispatchers.Main.immediate) {
            val activity = activityRef?.get()?.takeUnless { it.isFinishing || it.isDestroyed || !it.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) }
                ?: return@withContext false
            val allowsDeviceCredential = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
            val authenticators = if (allowsDeviceCredential) BIOMETRIC_STRONG or DEVICE_CREDENTIAL
                else BIOMETRIC_STRONG
            if (BiometricManager.from(activity).canAuthenticate(authenticators) !=
                BiometricManager.BIOMETRIC_SUCCESS) return@withContext false

            suspendCancellableCoroutine { continuation ->
                val lifecycleObserver = object : LifecycleEventObserver {
                    override fun onStateChanged(source: LifecycleOwner, event: Lifecycle.Event) {
                        if (event == Lifecycle.Event.ON_STOP || event == Lifecycle.Event.ON_DESTROY) {
                            source.lifecycle.removeObserver(this)
                            if (continuation.isActive) continuation.resume(false)
                        }
                    }
                }
                activity.lifecycle.addObserver(lifecycleObserver)
                // Cleanup is handled by the cancellation handler and prompt callbacks.
                val prompt = BiometricPrompt(
                    activity,
                    androidx.core.content.ContextCompat.getMainExecutor(activity),
                    object : BiometricPrompt.AuthenticationCallback() {
                        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                            activity.lifecycle.removeObserver(lifecycleObserver)
                            if (continuation.isActive) continuation.resume(
                                !activity.isFinishing && !activity.isDestroyed &&
                                    activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
                                    activityRef?.get() === activity
                            )
                        }
                        override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                            activity.lifecycle.removeObserver(lifecycleObserver)
                            if (continuation.isActive) continuation.resume(false)
                        }
                    }
                )
                continuation.invokeOnCancellation {
                    activity.runOnUiThread {
                        activity.lifecycle.removeObserver(lifecycleObserver)
                        prompt.cancelAuthentication()
                    }
                }
                try {
                    prompt.authenticate(
                    BiometricPrompt.PromptInfo.Builder()
                        .setTitle("Authorize SSH / SFTP connection")
                        .setSubtitle("Verify your identity before connecting")
                        .setAllowedAuthenticators(authenticators)
                        .apply {
                            if (!allowsDeviceCredential) {
                                setNegativeButtonText(activity.getString(android.R.string.cancel))
                            }
                        }
                        .build()
                    )
                } catch (_: RuntimeException) {
                    activity.lifecycle.removeObserver(lifecycleObserver)
                    if (continuation.isActive) continuation.resume(false)
                }
            }
        }
    }
}
