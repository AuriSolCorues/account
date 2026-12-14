package com.copy.account.sync.data

import android.content.Context
import android.net.Uri
import com.copy.account.platform.BridgeContract
import com.copy.account.sync.BuildConfig
import org.json.JSONArray
import java.io.OutputStream

internal data class SyncFileRecord(val rel: String, val size: Long, val mtimeMs: Long)

internal class BridgeClient(context: Context) {

    private val resolver = context.contentResolver
    private val authority = Uri.parse("content://" + BridgeContract.AUTHORITY)

    object Scope {
        const val BACKUP = "backup"
        const val OTHER = "other"
    }

    private fun call(method: String, arg: String? = null, extras: android.os.Bundle? = null): android.os.Bundle =
        resolver.call(authority, method, arg, extras) ?: error("数据桥无响应（$method）——请确认主应用已安装且同签名")

    private fun bundleOf(vararg pairs: Pair<String, Any?>): android.os.Bundle =
        android.os.Bundle().apply { pairs.forEach { (k, v) -> when (v) {
            is String -> putString(k, v)
            is Long -> putLong(k, v)
            is Int -> putInt(k, v)
            is Boolean -> putBoolean(k, v)
            else -> error("不支持的 Bundle 类型：${v?.javaClass}")
        } } }

    fun list(scope: String): List<SyncFileRecord> {
        val arr = JSONArray(
            call(BridgeContract.METHOD_LIST, extras = bundleOf(BridgeContract.KEY_SCOPE to scope))
                .getString(BridgeContract.KEY_JSON) ?: "[]"
        )
        return (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            SyncFileRecord(o.getString("rel"), o.getLong("size"), o.getLong("mtimeMs"))
        }
    }

    fun isLocked(): Boolean = runCatching {
        val b = call(BridgeContract.METHOD_STATE)
        b.getInt(BridgeContract.KEY_V, 0) != BridgeContract.VERSION ||
            b.getBoolean(BridgeContract.KEY_LOCKED, true)
    }.getOrDefault(true)

    fun pushSyncTexts(json: String, extVersionName: String, extVersionCode: Int) {
        runCatching {
            call(
                BridgeContract.METHOD_PUSH_SYNC_TEXTS,
                extras = bundleOf(
                    BridgeContract.KEY_TEXTS_JSON to json,
                    BridgeContract.KEY_EXT_VERSION_NAME to extVersionName,
                    BridgeContract.KEY_EXT_VERSION_CODE to extVersionCode
                )
            )
        }
    }

    data class HostConfig(
        val url: String,
        val user: String,
        val passwordPlain: String,
        val keepLatest: Int,
        val lastSyncMillis: Long,
        val lastResult: String,
        val textsJson: String
    )

    fun fetchHostConfig(): HostConfig? = runCatching {
        val b = call(BridgeContract.METHOD_FETCH_WEBDAV_DIRECT)
        if (!b.containsKey(BridgeContract.KEY_WEBDAV_URL)) return null
        HostConfig(
            url = b.getString(BridgeContract.KEY_WEBDAV_URL) ?: "",
            user = b.getString(BridgeContract.KEY_WEBDAV_USER) ?: "",
            passwordPlain = b.getString(BridgeContract.KEY_WEBDAV_PASSWORD_ENC) ?: "",
            keepLatest = b.getInt(BridgeContract.KEY_KEEP_LATEST, 5),
            lastSyncMillis = b.getLong(BridgeContract.KEY_LAST_SYNC_MS, 0L),
            lastResult = b.getString(BridgeContract.KEY_LAST_RESULT) ?: "",
            textsJson = ""
        )
    }.getOrNull()

    fun readBytes(rel: String): ByteArray =
        resolver.openInputStream(contentUri(rel))?.use { it.readBytes() } ?: error("本地缺 $rel")

    fun writeStream(rel: String): OutputStream =
        resolver.openOutputStream(contentUri(rel), "w") ?: error("本地写失败 $rel")

    fun isDirectory(rel: String): Boolean =
        call(BridgeContract.METHOD_STAT, extras = bundleOf(BridgeContract.KEY_REL to rel))
            .getBoolean(BridgeContract.KEY_IS_DIR, false)

    fun sizeOf(rel: String): Long =
        call(BridgeContract.METHOD_SIZE_OF, extras = bundleOf(BridgeContract.KEY_REL to rel))
            .getLong(BridgeContract.KEY_SIZE, 0L)

    fun deleteLocal(rel: String) = call(BridgeContract.METHOD_DELETE_LOCAL, extras = bundleOf(BridgeContract.KEY_REL to rel))

    fun move(fromRel: String, toRel: String) =
        call(BridgeContract.METHOD_MOVE, extras = bundleOf(BridgeContract.KEY_REL to fromRel, BridgeContract.KEY_TO to toRel))

    fun touchLocal(rel: String, mtimeMs: Long) =
        call(BridgeContract.METHOD_TOUCH, extras = bundleOf(BridgeContract.KEY_REL to rel, BridgeContract.KEY_MTIME_MS to mtimeMs))

    private fun contentUri(rel: String): Uri =
        Uri.Builder().scheme("content").authority(BridgeContract.AUTHORITY).path("/$rel").build()
}
