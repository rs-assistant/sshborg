package com.sshborg.data

import android.app.KeyguardManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.PowerManager
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import com.sshborg.R
import com.sshborg.SshBorgApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.lang.ref.WeakReference
import java.security.Signature
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Owns the system prompt for the current foreground Activity. Access is serialized on Main. */
object ConnectionAuthorization {
    private val mutex = Mutex()
    private var activityRef: WeakReference<FragmentActivity>? = null
    private var cancelPending: (() -> Unit)? = null

    fun register(activity: FragmentActivity) {
        cancelPending?.invoke()
        activityRef = WeakReference(activity)
    }

    fun unregister(activity: FragmentActivity) {
        if (activityRef?.get() === activity) {
            cancelPending?.invoke()
            activityRef = null
        }
    }

    fun lock(activity: FragmentActivity) {
        if (activityRef?.get() === activity) cancelPending?.invoke()
    }

    suspend fun unlockApp(): Boolean =
        authenticate(R.string.biometric_prompt_title, allowAppLocked = true) { true } == true

    suspend fun requireFreshAuthentication(): Boolean =
        authenticate(R.string.authorize_ssh_connection) { true } == true

    internal suspend fun sign(host: String, signature: Signature, data: ByteArray): ByteArray =
        authenticate(R.string.authorize_ssh_signature, host, signature) { result ->
            val authorized = result.cryptoObject?.signature
            check(authorized === signature) { "Android did not authorize the SSH signing operation" }
            signature.update(data)
            signature.sign()
        } ?: error("SSH signing was cancelled or strong biometrics are unavailable")

    internal fun supportsFingerprintOrFace(context: Context): Boolean {
        val features = context.packageManager
        // BiometricPrompt identifies strength, but cannot select a modality or report which
        // one succeeded. Exclude devices advertising an iris sensor rather than accepting it.
        return !features.hasSystemFeature(PackageManager.FEATURE_IRIS) &&
            (features.hasSystemFeature(PackageManager.FEATURE_FINGERPRINT) ||
                features.hasSystemFeature(PackageManager.FEATURE_FACE))
    }

    private fun canPrompt(activity: FragmentActivity, allowAppLocked: Boolean): Boolean {
        val keyguard = activity.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        val power = activity.getSystemService(Context.POWER_SERVICE) as PowerManager
        return activityRef?.get() === activity && !activity.isFinishing && !activity.isDestroyed &&
            activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
            power.isInteractive && !keyguard.isKeyguardLocked &&
            (allowAppLocked || !(activity.application as SshBorgApp).lockGateUp)
    }

    private suspend fun <T> authenticate(
        title: Int,
        subtitle: String? = null,
        signature: Signature? = null,
        allowAppLocked: Boolean = false,
        complete: (BiometricPrompt.AuthenticationResult) -> T,
    ): T? = withContext(Dispatchers.Main.immediate) {
        mutex.withLock {
            val activity = activityRef?.get() ?: return@withLock null
            if (!canPrompt(activity, allowAppLocked) || !supportsFingerprintOrFace(activity) ||
                BiometricManager.from(activity).canAuthenticate(BIOMETRIC_STRONG) !=
                BiometricManager.BIOMETRIC_SUCCESS
            ) return@withLock null

            try {
                suspendCancellableCoroutine { continuation ->
                    val prompt = BiometricPrompt(
                        activity,
                        ContextCompat.getMainExecutor(activity),
                        object : BiometricPrompt.AuthenticationCallback() {
                            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                                if (!continuation.isActive) return
                                if (result.authenticationType != BiometricPrompt.AUTHENTICATION_RESULT_TYPE_BIOMETRIC ||
                                    !canPrompt(activity, allowAppLocked)
                                ) {
                                    continuation.resume(null)
                                    return
                                }
                                // Use the authorized operation while the Activity and the device
                                // are still unlocked. No Signature is returned to the caller.
                                runCatching { complete(result) }.fold(
                                    onSuccess = continuation::resume,
                                    onFailure = continuation::resumeWithException,
                                )
                            }

                            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                                if (continuation.isActive) continuation.resume(null)
                            }
                        },
                    )
                    val cancel = {
                        prompt.cancelAuthentication()
                        if (continuation.isActive) continuation.resume(null)
                    }
                    cancelPending = cancel
                    val info = BiometricPrompt.PromptInfo.Builder()
                        .setTitle(activity.getString(title))
                        .setAllowedAuthenticators(BIOMETRIC_STRONG)
                        .setNegativeButtonText(activity.getString(android.R.string.cancel))
                        .apply { subtitle?.let { setSubtitle(it) } }
                        .build()
                    try {
                        if (signature == null) prompt.authenticate(info)
                        else prompt.authenticate(info, BiometricPrompt.CryptoObject(signature))
                    } catch (_: RuntimeException) {
                        if (continuation.isActive) continuation.resume(null)
                    }
                }
            } finally {
                if (!currentCoroutineContext().isActive) cancelPending?.invoke()
                cancelPending = null
            }
        }
    }
}
