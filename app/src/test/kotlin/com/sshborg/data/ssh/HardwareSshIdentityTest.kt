package com.sshborg.data.ssh

import com.jcraft.jsch.Buffer
import org.bouncycastle.asn1.ASN1Integer
import org.bouncycastle.asn1.DERSequence
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec

class HardwareSshIdentityTest {
    private val key = KeyPairGenerator.getInstance("EC").apply {
        initialize(ECGenParameterSpec("secp256r1"))
    }.generateKeyPair()
    private val publicKey = sshP256PublicKey(key.public as ECPublicKey)

    @Test fun publicBlobUsesTheSshP256Format() {
        val wire = Buffer(publicKey)
        assertEquals(HARDWARE_SSH_ALGORITHM, wire.string.decodeToString())
        assertEquals("nistp256", wire.string.decodeToString())
        val point = wire.string
        assertEquals(65, point.size)
        assertEquals(4, point[0].toInt())
        val expected = (key.public as ECPublicKey).w
        assertEquals(expected.affineX, BigInteger(1, point.copyOfRange(1, 33)))
        assertEquals(expected.affineY, BigInteger(1, point.copyOfRange(33, 65)))
    }

    @Test fun everySignatureIsRequestedAndVerifiesWithThePublicKey() {
        var calls = 0
        val identity = HardwareSshIdentity(publicKey) { data ->
            calls++
            Signature.getInstance("SHA256withECDSA").run {
                initSign(key.private)
                update(data)
                sign()
            }
        }
        val data = "SSH authentication payload".encodeToByteArray()
        repeat(2) {
            val wire = Buffer(identity.getSignature(data, HARDWARE_SSH_ALGORITHM))
            assertEquals(HARDWARE_SSH_ALGORITHM, wire.string.decodeToString())
            val signature = Buffer(wire.string)
            val der = DERSequence(arrayOf(
                ASN1Integer(BigInteger(signature.string)),
                ASN1Integer(BigInteger(signature.string)),
            )).encoded
            assertTrue(Signature.getInstance("SHA256withECDSA").run {
                initVerify(key.public)
                update(data)
                verify(der)
            })
        }
        assertEquals(2, calls)
        assertArrayEquals(publicKey, identity.publicKeyBlob)
    }

    @Test fun signingFailureDoesNotProduceASignature() {
        val denied = IllegalStateException("Biometric authentication cancelled")
        val identity = HardwareSshIdentity(publicKey) { throw denied }
        assertEquals(denied, assertThrows(IllegalStateException::class.java) {
            identity.getSignature(byteArrayOf(1))
        })
        assertThrows(IllegalArgumentException::class.java) {
            identity.getSignature(byteArrayOf(1), "ssh-ed25519")
        }
    }
}
