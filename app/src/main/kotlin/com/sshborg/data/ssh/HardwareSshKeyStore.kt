package com.sshborg.data.ssh

import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyInfo
import android.security.keystore.KeyProperties
import android.util.Base64
import com.sshborg.data.ConnectionAuthorization
import com.sshborg.data.db.SshKeyEntity
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.Signature
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.util.UUID

internal object HardwareSshKeyStore {
    private const val STORE = "AndroidKeyStore"
    private const val PREFIX = "sshborg_ssh_signing_"

    fun generate(label: String): SshKeyEntity {
        val alias = PREFIX + UUID.randomUUID()
        val spec = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN)
            .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
            .setDigests(KeyProperties.DIGEST_SHA256)
            .setUserAuthenticationRequired(true)
            .setInvalidatedByBiometricEnrollment(true)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            spec.setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG)
        } else {
            @Suppress("DEPRECATION")
            spec.setUserAuthenticationValidityDurationSeconds(-1)
        }
        val pair = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, STORE)
            .apply { initialize(spec.build()) }
            .generateKeyPair()
        try {
            verifyProtection(pair.private)
            val blob = sshP256PublicKey(pair.public as ECPublicKey)
            val comment = label.trim().replace(Regex("\\s+"), "_")
            return SshKeyEntity(
                label = label,
                keyType = "ecdsa",
                publicKey = "$HARDWARE_SSH_ALGORITHM ${Base64.encodeToString(blob, Base64.NO_WRAP)} $comment",
                signingKeyAlias = alias,
            )
        } catch (failure: Exception) {
            runCatching { delete(alias) }
            throw failure
        }
    }

    fun auth(key: SshKeyEntity): SshAuth.HardwareKey {
        val alias = key.signingKeyAlias ?: error("Generate a hardware-backed SSH key and update this host")
        require(alias.startsWith(PREFIX))
        val storedPublicKey = store().getCertificate(alias)?.publicKey as? ECPublicKey
            ?: error("The hardware SSH key is unavailable. Generate a replacement and update this host.")
        val publicKey = sshP256PublicKey(storedPublicKey)
        val expected = key.publicKey.split(' ').getOrNull(1)
        check(Base64.encodeToString(publicKey, Base64.NO_WRAP) == expected) {
            "The hardware SSH key no longer matches this record"
        }
        return SshAuth.HardwareKey(publicKey) { host, data ->
            val privateKey = store().getKey(alias, null) as? PrivateKey
                ?: error("The hardware SSH key is unavailable")
            verifyProtection(privateKey)
            val operation = Signature.getInstance("SHA256withECDSA").apply { initSign(privateKey) }
            ConnectionAuthorization.sign(host, operation, data)
        }
    }

    fun delete(alias: String) {
        require(alias.startsWith(PREFIX))
        store().deleteEntry(alias)
    }

    private fun store(): KeyStore = KeyStore.getInstance(STORE).apply { load(null) }

    private fun verifyProtection(key: PrivateKey) {
        val info = KeyFactory.getInstance(key.algorithm, STORE).getKeySpec(key, KeyInfo::class.java)
        @Suppress("DEPRECATION")
        val hardwareBacked = info.isInsideSecureHardware
        check(hardwareBacked && info.isUserAuthenticationRequirementEnforcedBySecureHardware &&
            info.isUserAuthenticationRequired && key.encoded == null
        ) { "This device cannot provide a hardware-backed SSH key with biometric authentication" }
        check(info.origin == KeyProperties.ORIGIN_GENERATED && info.purposes == KeyProperties.PURPOSE_SIGN)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            check(info.userAuthenticationType == KeyProperties.AUTH_BIOMETRIC_STRONG)
        }
        @Suppress("DEPRECATION")
        check(info.userAuthenticationValidityDurationSeconds <= 0)
    }
}
