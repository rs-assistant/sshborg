package com.sshborg.data.ssh

import android.security.keystore.UserNotAuthenticatedException
import androidx.biometric.BiometricManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.sshborg.data.ConnectionAuthorization
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.security.KeyStore
import java.security.PrivateKey
import java.security.Signature
import java.security.SignatureException

@RunWith(AndroidJUnit4::class)
class HardwareSshKeyStoreTest {
    @Test fun aGeneratedPrivateKeyCannotBeExportedOrSignWithoutItsOwnBiometricGrant() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assumeTrue(ConnectionAuthorization.supportsFingerprintOrFace(context))
        assumeTrue(BiometricManager.from(context)
            .canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) == BiometricManager.BIOMETRIC_SUCCESS)
        val record = HardwareSshKeyStore.generate("instrumented test")
        val alias = checkNotNull(record.signingKeyAlias)
        try {
            val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            val key = store.getKey(alias, null) as PrivateKey
            assertNull(key.encoded)
            assertNull(record.encryptedBlob)
            repeat(2) {
                val failure = assertThrows(Exception::class.java) {
                    Signature.getInstance("SHA256withECDSA").apply {
                        initSign(key)
                        update(byteArrayOf(1, 2, 3))
                    }.sign()
                }
                assertTrue(failure is UserNotAuthenticatedException || failure is SignatureException)
            }
        } finally {
            HardwareSshKeyStore.delete(alias)
        }
    }
}
