package com.sshborg.data.ssh

import com.jcraft.jsch.Buffer
import com.jcraft.jsch.Identity
import org.bouncycastle.asn1.ASN1Integer
import org.bouncycastle.asn1.ASN1Sequence
import java.security.interfaces.ECPublicKey

internal const val HARDWARE_SSH_ALGORITHM = "ecdsa-sha2-nistp256"

internal fun sshP256PublicKey(key: ECPublicKey): ByteArray {
    require(key.params.curve.field.fieldSize == 256)
    fun coordinate(value: java.math.BigInteger): ByteArray {
        val bytes = value.toByteArray()
        val unsigned = if (bytes.size == 33) bytes.copyOfRange(1, 33) else bytes
        return ByteArray(32 - unsigned.size) + unsigned
    }
    val point = byteArrayOf(4) + coordinate(key.w.affineX) + coordinate(key.w.affineY)
    return sshBuffer {
        putString(HARDWARE_SSH_ALGORITHM.toByteArray())
        putString("nistp256".toByteArray())
        putString(point)
    }
}

internal class HardwareSshIdentity(
    private val publicKey: ByteArray,
    private val sign: (ByteArray) -> ByteArray,
) : Identity {
    override fun getPublicKeyBlob(): ByteArray = publicKey.copyOf()
    override fun getSignature(data: ByteArray): ByteArray = getSignature(data, HARDWARE_SSH_ALGORITHM)

    override fun getSignature(data: ByteArray, algorithm: String): ByteArray {
        require(algorithm == HARDWARE_SSH_ALGORITHM)
        val components = ASN1Sequence.getInstance(sign(data))
        require(components.size() == 2)
        val signature = sshBuffer {
            repeat(2) { index ->
                val value = ASN1Integer.getInstance(components.getObjectAt(index)).value
                require(value.signum() == 1 && value.bitLength() <= 256)
                // BigInteger already encodes the sign byte required by SSH mpint.
                putString(value.toByteArray())
            }
        }
        return sshBuffer {
            putString(algorithm.toByteArray())
            putString(signature)
        }
    }

    override fun getAlgName(): String = HARDWARE_SSH_ALGORITHM
    override fun getName(): String = HARDWARE_SSH_ALGORITHM
    override fun isEncrypted(): Boolean = false
    override fun setPassphrase(passphrase: ByteArray?): Boolean = false
    override fun clear() = Unit
}

private inline fun sshBuffer(write: Buffer.() -> Unit): ByteArray {
    val buffer = Buffer(256)
    buffer.write()
    return ByteArray(buffer.length).also { buffer.getByte(it) }
}
