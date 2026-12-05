package it.edilmilan.ge360.core.backup

import org.junit.Assert.*
import org.junit.Test
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.ByteBuffer
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

class BackupSecurityCompatibilityTest {
    @get:Rule val folder = TemporaryFolder()
    private val password = "synthetic-password-for-test".toCharArray()
    private val payload = "GE360 test archive".toByteArray()

    @Test fun old310000IterationArchiveRemainsReadable() {
        val salt = ByteArray(16) { it.toByte() }
        val nonce = ByteArray(12) { (it + 16).toByte() }
        val header = ByteBuffer.allocate(40).put("GE360ENC".toByteArray()).putInt(310000).put(salt).put(nonce).array()
        val spec = PBEKeySpec(password, salt, 310000, 256)
        val key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        spec.clearPassword()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
        cipher.updateAAD(header)
        val old = folder.newFile("old.ge360.enc").apply { writeBytes(header + cipher.doFinal(payload)) }
        val target = File(folder.root, "restored.zip")
        EncryptedBackupV8.decrypt(old, target, password)
        assertArrayEquals(payload, target.readBytes())
    }

    @Test fun newArchiveUses600000IterationsAndAuthenticatesPayload() {
        val clear = folder.newFile("source.zip").apply { writeBytes(payload) }
        val encrypted = File(folder.root, "new.ge360.enc")
        EncryptedBackupV8.encrypt(clear, encrypted, password)
        assertEquals(600000, ByteBuffer.wrap(encrypted.readBytes(), 8, 4).int)
        val sha = MessageDigest.getInstance("SHA-256").digest(payload).joinToString("") { "%02x".format(it) }
        assertEquals(sha, EncryptedBackupV8.authenticatedSha256(encrypted, password))
    }

    @Test fun truncatedArchiveFailsAndLeavesNoPlaintext() {
        val clear = folder.newFile("source.zip").apply { writeBytes(payload) }
        val encrypted = File(folder.root, "new.ge360.enc")
        EncryptedBackupV8.encrypt(clear, encrypted, password)
        encrypted.writeBytes(encrypted.readBytes().dropLast(1).toByteArray())
        val target = File(folder.root, "restored.zip")
        assertTrue(runCatching { EncryptedBackupV8.decrypt(encrypted, target, password) }.isFailure)
        assertFalse(target.exists())
    }

    @Test fun preexistingPlaintextTargetIsNotOverwritten() {
        val clear = folder.newFile("source.zip").apply { writeBytes(payload) }
        val encrypted = File(folder.root, "new.ge360.enc")
        EncryptedBackupV8.encrypt(clear, encrypted, password)
        val target = folder.newFile("existing.zip").apply { writeText("keep") }
        assertTrue(runCatching { EncryptedBackupV8.decrypt(encrypted, target, password) }.isFailure)
        assertEquals("keep", target.readText())
    }
}
