package it.edilmilan.ge360.core.backup

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.security.MessageDigest
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Local recoverable passphrase wrapped with Android Keystore AES-GCM.
 * Legacy envelopes (no AAD/version) remain readable. A corrupt credential
 * must never be treated as an opt-out or cause plaintext fallback.
 */
class BackupPassphraseStoreV8(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(
        "ge360_encrypted_backup_v8", Context.MODE_PRIVATE
    )
    private val legacyAlias = "ge360_backup_v8_local_wrap"
    private fun activeAlias(): String = prefs.getString("keystore_alias", null) ?: legacyAlias
    private val keystore by lazy { KeyStore.getInstance("AndroidKeyStore").apply { load(null) } }

    fun isEnabled(): Boolean = prefs.getBoolean("enabled", false) ||
        prefs.contains("wrapped_passphrase") || prefs.contains("keystore_alias") ||
        prefs.contains("wrap_version")

    fun enable(password: CharArray) = BackupOperationGate.runExclusive {
        check(!isEnabled()) { "Cifratura già attiva o credenziale da riparare" }
        require(password.size in 12..256 && password.any { !it.isWhitespace() }) {
            "Usa una password di recupero di almeno 12 caratteri"
        }
        installVerifiedEnvelope(password)
    }

    fun readForBackup(): CharArray = BackupOperationGate.runExclusive {
        require(isEnabled()) { "Cifratura non attivata" }
        var wrapped: ByteArray? = null
        var raw: ByteArray? = null
        try {
            val encoded = prefs.getString("wrapped_passphrase", null)
                ?: error("Credenziale locale mancante")
            require(encoded.length <= 2048) { "Credenziale locale non valida" }
            val envelope = Base64.decode(encoded, Base64.NO_WRAP)
            wrapped = envelope
            require(envelope.size in 29..1052) { "Credenziale locale corrotta" }
            val version = prefs.getInt("wrap_version", 1)
            require(version == 1 || version == 2) { "Versione credenziale sconosciuta" }
            val alias = activeAlias()
            raw = unwrap(envelope, alias, version)
            BackupSecretCodec.decode(raw).also {
                if (it.size !in 1..256) {
                    it.fill('\u0000')
                    error("Credenziale locale non valida")
                }
            }
        } catch (error: Exception) {
            throw IllegalStateException(
                "Chiave Android non disponibile. Recupera con la password custodita fuori dal telefono; backup cifrato bloccato.", error
            )
        } finally {
            raw?.fill(0)
            wrapped?.fill(0)
        }
    }

    /**
     * Only after authenticating a user-selected archive. Repair does not
     * silently change a still-readable recovery passphrase.
     */
    internal fun rewrapAfterVerifiedArchive(password: CharArray) = BackupOperationGate.runExclusive {
        require(isEnabled()) { "Attivare prima la cifratura" }
        require(password.size in 1..256) { "Password di recupero non valida" }
        val existing = runCatching { readForBackup() }.getOrNull()
        if (existing != null) {
            try {
                check(existing.contentEquals(password)) {
                    "La password appartiene a un altro archivio. La chiave locale è ancora valida; nessuna modifica eseguita."
                }
            } finally {
                existing.fill('\u0000')
            }
        }
        installVerifiedEnvelope(password)
    }

    private fun aad(alias: String) = "GE360|backup-passphrase|2|$alias".toByteArray(Charsets.UTF_8)

    private fun unwrap(envelope: ByteArray, alias: String, version: Int): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        val key = keystore.getKey(alias, null) as? SecretKey ?: error("Chiave Android non trovata")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, envelope, 0, 12))
        if (version == 2) cipher.updateAAD(aad(alias))
        return cipher.doFinal(envelope, 12, envelope.size - 12)
    }

    private fun installVerifiedEnvelope(password: CharArray) {
        val previousAlias = activeAlias()
        val newAlias = "ge360_backup_v10_wrap_" + UUID.randomUUID().toString()
        val raw = BackupSecretCodec.encode(password)
        var wrapped: ByteArray? = null
        var encrypted: ByteArray? = null
        var proof: ByteArray? = null
        var commitAttempted = false
        try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, generateKey(newAlias))
            check(cipher.iv.size == 12) { "Nonce Android Keystore non valido" }
            cipher.updateAAD(aad(newAlias))
            val ciphertext = cipher.doFinal(raw)
            encrypted = ciphertext
            val envelope = cipher.iv + ciphertext
            wrapped = envelope
            // Prove the newly generated key can unwrap before publishing prefs.
            val verified = unwrap(envelope, newAlias, 2)
            proof = verified
            check(MessageDigest.isEqual(raw, verified)) { "Verifica chiave Android fallita" }
            commitAttempted = true
            check(prefs.edit()
                .putString("keystore_alias", newAlias)
                .putString("wrapped_passphrase", Base64.encodeToString(envelope, Base64.NO_WRAP))
                .putInt("wrap_version", 2)
                .putBoolean("enabled", true)
                .commit()) { "Salvataggio credenziale non confermato; conserva la password e riprova" }
            // Keep the previous alias intentionally: a failed/interrupted prefs
            // write must not destroy the only key still referenced on disk.
        } finally {
            raw.fill(0)
            wrapped?.fill(0)
            encrypted?.fill(0)
            proof?.fill(0)
            // SharedPreferences can update memory even when commit returns false.
            // Never delete an alias once publication has been attempted.
            if (!commitAttempted && previousAlias != newAlias) runCatching { keystore.deleteEntry(newAlias) }
        }
    }

    private fun generateKey(name: String): SecretKey {
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                name, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            ).setKeySize(256)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .setUserAuthenticationRequired(false) // scheduled backups need unattended access
                .build()
        )
        return generator.generateKey()
    }
}
