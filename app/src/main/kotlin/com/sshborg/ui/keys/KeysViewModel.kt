package com.sshborg.ui.keys

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.sshborg.SshBorgApp
import com.sshborg.data.db.SshKeyEntity
import com.sshborg.data.ssh.HardwareSshKeyStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class KeysViewModel(app: Application) : AndroidViewModel(app) {
    private val dao = (app as SshBorgApp).db.sshKeyDao()

    val keys = dao.getAll().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun generateKey(label: String, onError: (String?) -> Unit, onDone: () -> Unit) = viewModelScope.launch {
        try {
            // Complete the database write or remove the generated alias even if the screen closes.
            withContext(Dispatchers.IO + NonCancellable) {
                val key = HardwareSshKeyStore.generate(label)
                try {
                    dao.upsert(key)
                } catch (failure: Exception) {
                    runCatching { key.signingKeyAlias?.let(HardwareSshKeyStore::delete) }
                    throw failure
                }
            }
            onDone()
        } catch (failure: CancellationException) {
            throw failure
        } catch (failure: Exception) {
            onError(failure.localizedMessage)
        }
    }

    fun renameKey(key: SshKeyEntity, newLabel: String) = viewModelScope.launch {
        val publicKey = key.publicKey.trim().split(Regex("\\s+"), limit = 3)
        val comment = newLabel.trim().replace(Regex("\\s+"), "_")
        val renamed = if (publicKey.size < 2) key.publicKey else "${publicKey[0]} ${publicKey[1]} $comment"
        dao.rename(key.id, newLabel, renamed)
    }

    fun deleteKey(key: SshKeyEntity, onError: (String?) -> Unit, onDone: () -> Unit) = viewModelScope.launch {
        try {
            withContext(Dispatchers.IO + NonCancellable) {
                key.signingKeyAlias?.let(HardwareSshKeyStore::delete)
                dao.delete(key)
            }
            onDone()
        } catch (failure: CancellationException) {
            throw failure
        } catch (failure: Exception) {
            onError(failure.localizedMessage)
        }
    }
}
