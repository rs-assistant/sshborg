package com.sshborg.data.ssh

import com.jcraft.jsch.JSchException
import com.sshborg.TestConfig
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Base64

/** Uses a test-only signer to exercise the production JSch identity against a real SSH server. */
class HardwareSshIntegrationTest {
    @Test fun eachHopAndNewSftpSessionSignsAndCancellationPreventsLogin() = runBlocking {
        val server = TestConfig.sshServer()
        assumeTrue(TestConfig.NO_SERVER, server != null)
        checkNotNull(server)
        val pem = File(server.keys, "i_hardware")
        val public = File(server.keys, "i_hardware.pub")
        assumeTrue("The server must authorize the i_hardware ECDSA P-256 fixture", pem.isFile && public.isFile)
        val encodedKey = pem.readLines().filterNot { it.startsWith("-----") }.joinToString("")
        val testKey = KeyFactory.getInstance("EC").generatePrivate(
            PKCS8EncodedKeySpec(Base64.getDecoder().decode(encodedKey)),
        )
        val publicBlob = Base64.getDecoder().decode(public.readText().trim().split(Regex("\\s+"))[1])
        val signedFor = mutableListOf<String>()
        val identity = SshAuth.HardwareKey(publicBlob) { hostname, data ->
            signedFor.add(hostname)
            Signature.getInstance("SHA256withECDSA").run {
                initSign(testKey)
                update(data)
                sign()
            }
        }
        val direct = SshConnectionParams(server.host, server.port, server.user, identity)
        val viaJump = direct.copy(jumpHosts = listOf(JumpHost(server.host, server.port, server.user, null, identity)))

        SshManager.openShell(viaJump) { _, _, _, _ -> true }.disconnect()
        assertEquals(listOf(server.host, server.host), signedFor)
        SshManager.openSftp(direct) { _, _, _, _ -> true }.disconnect()
        assertEquals(3, signedFor.size)

        var signWasRequested = false
        val denied = SshAuth.HardwareKey(publicBlob) { _, _ ->
            signWasRequested = true
            error("Test signer denied the operation")
        }
        try {
            SshManager.openShell(direct.copy(auth = denied)) { _, _, _, _ -> true }.disconnect()
            fail("SSH connected without the requested signature")
        } catch (_: JSchException) {
            assertTrue(signWasRequested)
        } catch (failure: IllegalStateException) {
            assertEquals("Test signer denied the operation", failure.message)
            assertTrue(signWasRequested)
        }
    }
}
