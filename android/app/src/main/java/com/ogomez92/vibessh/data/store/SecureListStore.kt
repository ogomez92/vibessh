package com.ogomez92.vibessh.data.store

import android.content.Context
import androidx.datastore.core.CorruptionException
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.Serializer
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.dataStoreFile
import com.ogomez92.vibessh.data.crypto.SecretCipher
import com.ogomez92.vibessh.data.model.Identifiable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.InputStream
import java.io.OutputStream
import java.security.GeneralSecurityException

/** A persistent, encrypted list of records addressed by [Identifiable.id]. */
class SecureListStore<T : Identifiable>(
    context: Context,
    fileName: String,
    itemSerializer: KSerializer<T>,
    cipher: SecretCipher,
    scope: CoroutineScope,
) {
    private val store: DataStore<List<T>> = DataStoreFactory.create(
        serializer = EncryptedJsonSerializer(ListSerializer(itemSerializer), emptyList(), cipher),
        corruptionHandler = ReplaceFileCorruptionHandler { emptyList() },
        scope = scope,
        produceFile = { context.dataStoreFile(fileName) },
    )

    val items: Flow<List<T>> = store.data

    suspend fun snapshot(): List<T> = store.data.first()

    suspend fun find(id: String): T? = snapshot().firstOrNull { it.id == id }

    suspend fun upsert(item: T) {
        store.updateData { list ->
            val index = list.indexOfFirst { it.id == item.id }
            if (index >= 0) list.toMutableList().apply { set(index, item) } else list + item
        }
    }

    suspend fun remove(id: String) {
        store.updateData { list -> list.filterNot { it.id == id } }
    }

    suspend fun update(transform: (List<T>) -> List<T>) {
        store.updateData(transform)
    }
}

private class EncryptedJsonSerializer<T>(
    private val serializer: KSerializer<T>,
    override val defaultValue: T,
    private val cipher: SecretCipher,
) : Serializer<T> {

    override suspend fun readFrom(input: InputStream): T {
        val bytes = input.readBytes()
        if (bytes.isEmpty()) return defaultValue
        return try {
            StoreJson.decodeFromString(serializer, cipher.decrypt(bytes).decodeToString())
        } catch (e: GeneralSecurityException) {
            throw CorruptionException("Stored data cannot be decrypted", e)
        } catch (e: SerializationException) {
            throw CorruptionException("Stored data is not valid", e)
        }
    }

    override suspend fun writeTo(t: T, output: OutputStream) {
        output.write(cipher.encrypt(StoreJson.encodeToString(serializer, t).encodeToByteArray()))
    }
}

internal val StoreJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}
