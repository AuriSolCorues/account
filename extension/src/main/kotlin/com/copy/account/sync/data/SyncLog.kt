package com.copy.account.sync.data

import android.content.Context
import com.copy.account.platform.BridgeContract
import com.copy.account.platform.JsonlLog
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

internal object SyncLog {

    @Volatile private var instance: JsonlLog? = null

    private fun log(context: Context): JsonlLog =
        instance ?: synchronized(this) {
            instance ?: JsonlLog(
                File(context.applicationContext.filesDir, "logs/sync-log.jsonl"),
                maxBytes = 512 * 1024L,
                keepLines = 1000
            ).also { instance = it }
        }

    private val localLock = Any()

    private fun write(context: Context, type: String, summary: String, details: List<String> = emptyList(), bridge: Boolean = true) {
        synchronized(localLock) {
            log(context).append(
                JSONObject()
                    .put("t", System.currentTimeMillis())
                    .put("type", type)
                    .put("summary", summary)
                    .put("details", JSONArray(details))
                    .toString()
            )
        }
        if (bridge) runCatching {
            val pushed = details.filter { it.startsWith("↑") || it.startsWith("✕ 本地") }
            val b = android.os.Bundle().apply {
                putString(BridgeContract.KEY_LOG_TYPE, type)
                putString(BridgeContract.KEY_LOG_SUMMARY, summary)
                if (pushed.isNotEmpty()) putStringArrayList(BridgeContract.KEY_LOG_DETAILS, ArrayList(pushed))
            }
            android.net.Uri.parse("content://" + BridgeContract.AUTHORITY).let { authority ->
                context.applicationContext.contentResolver.call(authority, BridgeContract.METHOD_APPEND_LOG, null, b)
            }
        }
    }

    fun sessionStart(context: Context, mode: String, range: String, remoteDir: String) {
        write(context, "sync", "任务开始：$mode · ${rangeLabel(range)} · $remoteDir", bridge = false)
    }

    fun sessionEnd(context: Context, summary: String, failed: Boolean? = null, details: List<String> = emptyList()) {
        val isFailed = failed ?: (summary.startsWith("失败于") || summary.startsWith("异常中止"))
        write(context, "sync", if (isFailed) "任务失败——$summary" else "任务完成：$summary", details)
    }

    fun error(context: Context, message: String) {
        write(context, "sync", "任务错误：$message")
    }

    private fun rangeLabel(range: String) = when (range) {
        "Backup" -> "密码文件"
        "OtherFiles" -> "其他文件"
        else -> range
    }

    fun readAll(context: Context): List<String> = log(context).readAll()

    fun clear(context: Context) = log(context).clear()
}
