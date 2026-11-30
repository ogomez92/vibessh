package com.ogomez92.vibessh.ui.keys

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ogomez92.vibessh.AppContainer
import com.ogomez92.vibessh.data.model.SshKey
import com.ogomez92.vibessh.ssh.KeyImportException
import com.ogomez92.vibessh.ssh.SshKeyFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class KeysViewModel(private val container: AppContainer) : ViewModel() {
    val keys: StateFlow<List<SshKey>?> = container.keys.items.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    fun generate(name: String) {
        viewModelScope.launch {
            val key = withContext(Dispatchers.Default) { SshKeyFactory.generateEd25519(name) }
            container.keys.upsert(key)
            _messages.emit("Created key ${key.name}. Copy its public key to the server's authorized_keys file.")
        }
    }

    /** Returns an error message, or null when the key was imported. */
    suspend fun import(name: String, privateKey: String, passphrase: String?, remember: Boolean): String? = try {
        val key = withContext(Dispatchers.Default) { SshKeyFactory.import(name, privateKey, passphrase, remember) }
        container.keys.upsert(key)
        _messages.emit("Imported key ${key.name}")
        null
    } catch (e: KeyImportException) {
        e.message
    }

    suspend fun readKeyFile(uri: Uri): String? = withContext(Dispatchers.IO) {
        runCatching {
            container.appContext.contentResolver.openInputStream(uri)?.use { stream ->
                // Private keys are small; refuse anything that is obviously not one.
                val bytes = stream.readUpTo(MAX_KEY_FILE_BYTES + 1)
                bytes.takeIf { it.size <= MAX_KEY_FILE_BYTES }?.decodeToString()
            }
        }.getOrNull()
    }

    fun copyPublicKey(key: SshKey) {
        container.clipboard.copy("Public key", key.publicKey)
        _messages.tryEmit("Public key copied")
    }

    fun delete(key: SshKey) {
        viewModelScope.launch {
            container.keys.remove(key.id)
            _messages.emit("Deleted key ${key.name}")
        }
    }

    /** Names of saved servers that log in with [key]. */
    suspend fun serversUsing(key: SshKey): List<String> =
        container.servers.snapshot().filter { it.keyId == key.id }.map { it.displayName }

    private companion object {
        const val MAX_KEY_FILE_BYTES = 64 * 1024

        fun java.io.InputStream.readUpTo(limit: Int): ByteArray {
            val out = java.io.ByteArrayOutputStream()
            val chunk = ByteArray(8 * 1024)
            while (out.size() < limit) {
                val read = read(chunk, 0, minOf(chunk.size, limit - out.size()))
                if (read < 0) break
                out.write(chunk, 0, read)
            }
            return out.toByteArray()
        }
    }
}
