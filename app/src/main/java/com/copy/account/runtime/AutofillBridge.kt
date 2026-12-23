package com.copy.account.runtime

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.copy.account.data.model.Account
import com.copy.account.security.SecureVaultStore
import java.io.File
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

internal data class AutofillAccount(
    val id: String,
    val name: String,
    val username: String,
    val password: String,
    val url: String,
    val packageName: String?
)

@Serializable
internal data class AutofillAccountLight(
    val id: String,
    val name: String,
    val url: String,
    val packageName: String?
)

internal object AutofillBridge {
    private const val INDEX_FILE_NAME = "autofill_public_index.json"

    @Volatile var snapshot: List<AutofillAccountLight> = emptyList()
        private set

    @Volatile var dek: ByteArray? = null
        private set

    @Volatile var publicIndex: List<AutofillAccountLight> = emptyList()
        private set

    var active: Boolean by mutableStateOf(false)
        private set

    // 自动填充认证呼起期间挂起后台锁定，防止认证中途 dek 被清导致填充失败
    @Volatile
    private var authHoldCount: Int = 0

    fun holdBackgroundLock() {
        synchronized(this) { authHoldCount += 1 }
    }

    fun releaseBackgroundLock() {
        synchronized(this) {
            if (authHoldCount > 0) authHoldCount -= 1
        }
    }

    fun isBackgroundLockHeld(): Boolean = synchronized(this) { authHoldCount > 0 }

    fun enable(context: Context, accounts: List<Account>, dekCopy: ByteArray) {
        snapshot = accounts.map { it.toAutofillAccountLight() }
        val old = dek
        dek = dekCopy.copyOf()
        old?.fill(0)
        active = true
        rebuildIndex(context, snapshot)
    }

    fun refresh(context: Context, accounts: List<Account>) {
        if (!active) return
        snapshot = accounts.map { it.toAutofillAccountLight() }
        rebuildIndex(context, snapshot)
    }

    fun onSessionLocked() {
        active = false
        dek?.fill(0)
        dek = null
        snapshot = emptyList()
    }

    fun clear(context: Context) {
        active = false
        dek?.fill(0)
        dek = null
        snapshot = emptyList()
        publicIndex = emptyList()
        runCatching { indexFile(context).delete() }
    }

    fun resolveAccount(context: Context, id: String): AutofillAccount? {
        val key = dek ?: return null
        if (!active) return null
        return runCatching {
            SecureVaultStore(context.applicationContext).loadAccount(key, id)?.toAutofillAccount()
        }.getOrNull()
    }

    fun loadPublicIndexIfEmpty(context: Context) {
        if (publicIndex.isNotEmpty()) return
        val file = indexFile(context)
        if (!file.exists()) return
        val vaultLast = File(context.filesDir, "vault.bin").lastModified()
        if (vaultLast - file.lastModified() > 2_000L) {
            runCatching { file.delete() }
            return
        }
        publicIndex = runCatching {
            indexJson.decodeFromString(ListSerializer(AutofillAccountLight.serializer()), file.readText())
        }.getOrDefault(emptyList())
    }

    private val indexJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private fun indexFile(context: Context): File = File(context.filesDir, INDEX_FILE_NAME)

    private fun rebuildIndex(context: Context, index: List<AutofillAccountLight>) {
        publicIndex = index
        runCatching {
            indexFile(context).writeText(indexJson.encodeToString(ListSerializer(AutofillAccountLight.serializer()), index))
        }.onFailure {
            runCatching { indexFile(context).delete() }
            publicIndex = emptyList()
        }
    }
}

internal fun Account.toAutofillAccount(): AutofillAccount = AutofillAccount(
    id = id,
    name = name,
    username = username,
    password = password,
    url = url,
    packageName = packageName
)

internal fun Account.toAutofillAccountLight(): AutofillAccountLight = AutofillAccountLight(
    id = id,
    name = name,
    url = url,
    packageName = packageName
)
