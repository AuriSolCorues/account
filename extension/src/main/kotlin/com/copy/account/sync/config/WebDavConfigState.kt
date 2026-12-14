package com.copy.account.sync.config

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.copy.account.sync.data.BridgeClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private val SYNC_WEBDAV_URL = stringPreferencesKey("sync_webdav_url")
private val SYNC_WEBDAV_USER = stringPreferencesKey("sync_webdav_user")
private val SYNC_WEBDAV_PASSWORD_ENC = stringPreferencesKey("sync_webdav_password_enc")
private val SYNC_WEBDAV_LAST_SYNC = longPreferencesKey("sync_webdav_last_sync")
private val SYNC_WEBDAV_LAST_RESULT = stringPreferencesKey("sync_webdav_last_result")
private val SYNC_KEEP_LATEST = intPreferencesKey("sync_keep_latest")

internal const val DEFAULT_KEEP_LATEST = 5
internal const val MAX_KEEP_LATEST = 50

private val Context.pluginDataStore by preferencesDataStore(name = "sync_plugin_config")

internal class WebDavConfigState(
    private val context: Context,
    private val scope: CoroutineScope,
    private val vault: StringVault = KeystoreStringVault()
) {
    var url: String = ""
        private set
    var user: String = ""
        private set
    var keepLatest: Int = DEFAULT_KEEP_LATEST
        private set
    var lastSyncMillis: Long = 0L
        private set
    var lastResult: String = ""
        private set

    var storedPasswordCipher: String? = null
        private set

    val configured: Boolean
        get() = url.isNotBlank() && user.isNotBlank() && storedPasswordCipher != null

    suspend fun loadInitial() {
        val values = context.pluginDataStore.data.first()
        url = values[SYNC_WEBDAV_URL].orEmpty()
        user = values[SYNC_WEBDAV_USER].orEmpty()
        lastSyncMillis = values[SYNC_WEBDAV_LAST_SYNC] ?: 0L
        lastResult = values[SYNC_WEBDAV_LAST_RESULT].orEmpty()
        storedPasswordCipher = values[SYNC_WEBDAV_PASSWORD_ENC]
        keepLatest = (values[SYNC_KEEP_LATEST] ?: DEFAULT_KEEP_LATEST).coerceIn(1, MAX_KEEP_LATEST)
        runCatching {
            BridgeClient(context).pushSyncTexts(
                SyncTexts.toJson(),
                com.copy.account.sync.BuildConfig.VERSION_NAME,
                com.copy.account.sync.BuildConfig.VERSION_CODE
            )
        }
        runCatching {
            BridgeClient(context).fetchHostConfig()?.let { host ->
                context.pluginDataStore.edit {
                    it[SYNC_WEBDAV_URL] = host.url
                    it[SYNC_WEBDAV_USER] = host.user
                    if (host.passwordPlain.isNotBlank() && !host.passwordPlain.startsWith("\u0000")) {
                        it[SYNC_WEBDAV_PASSWORD_ENC] = vault.encrypt(host.passwordPlain)
                    }
                    it[SYNC_KEEP_LATEST] = host.keepLatest.coerceIn(1, MAX_KEEP_LATEST)
                    it[SYNC_WEBDAV_LAST_SYNC] = host.lastSyncMillis
                    it[SYNC_WEBDAV_LAST_RESULT] = host.lastResult
                }
                url = host.url
                user = host.user
                if (host.passwordPlain.isNotBlank() && !host.passwordPlain.startsWith("\u0000")) {
                    storedPasswordCipher = vault.encrypt(host.passwordPlain)
                }
                keepLatest = host.keepLatest.coerceIn(1, MAX_KEEP_LATEST)
                lastSyncMillis = host.lastSyncMillis
                lastResult = host.lastResult
            }
        }
    }

    fun resolvePassword(): String {
        val cipher = storedPasswordCipher ?: return ""
        return runCatching { vault.decrypt(cipher) }.getOrDefault("")
    }

    fun recordSyncResult(summary: String) {
        lastSyncMillis = System.currentTimeMillis()
        lastResult = summary
        scope.launch(Dispatchers.IO) {
            context.pluginDataStore.edit {
                it[SYNC_WEBDAV_LAST_SYNC] = lastSyncMillis
                it[SYNC_WEBDAV_LAST_RESULT] = summary
            }
        }
    }
}
