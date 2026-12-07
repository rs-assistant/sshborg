package com.sshborg.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "ssh_keys")
data class SshKeyEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val label: String,
    /** Key type: RSA, ECDSA, ED25519 */
    val keyType: String,
    /** Legacy private material, retained until the user deletes the old record. */
    val privateKeyPem: String = "",
    /** OpenSSH public key string (e.g. "ssh-ed25519 AAAA...") */
    val publicKey: String,
    val createdAt: Long = System.currentTimeMillis(),
    /** Legacy encrypted private material. Hardware keys leave this field empty. */
    val encryptedBlob: String? = null,
    val signingKeyAlias: String? = null,
)
