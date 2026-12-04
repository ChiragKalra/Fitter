package com.bruhascended.fitapp.health

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * What the last Health Connect sync did, stage by stage, in `no_backup/hc_sync_status.json`.
 *
 * Some OEM builds (ColorOS on the owner's phone) drop every log line a third-party app writes, so a
 * sync that fails there fails silently. This file is readable with `adb shell run-as` and holds no
 * health data: stage names, timings, which path a stage took, counts, and exception messages.
 */
internal class HealthConnectSyncStatus(private val context: Context) {

    private val stages = JSONArray()
    private var current: JSONObject? = null

    /**
     * Runs [block] as one stage. A failure is recorded and swallowed, so one stage can't stop the
     * others. Cancellation still propagates.
     */
    suspend fun stage(name: String, block: suspend () -> Unit) {
        val entry = JSONObject().put("stage", name).put("startedAt", System.currentTimeMillis())
        stages.put(entry)
        current = entry
        try {
            block()
            entry.put("ok", true)
        } catch (e: CancellationException) {
            entry.put("ok", false).put("error", "cancelled")
            throw e
        } catch (e: Exception) {
            entry.put("ok", false).put("error", describe(e))
            Log.e(TAG, "Health Connect sync stage '$name' failed", e)
        } finally {
            entry.put("tookMs", System.currentTimeMillis() - entry.getLong("startedAt"))
            current = null
        }
    }

    /** Adds a note to the running stage, e.g. which path it took. */
    fun note(text: String) {
        val entry = current ?: return
        val notes = entry.optJSONArray("notes") ?: JSONArray().also { entry.put("notes", it) }
        notes.put(text)
    }

    fun write() {
        runCatching {
            val file = File(context.noBackupFilesDir, FILE)
            val tmp = File(file.parentFile, "$FILE.tmp")
            tmp.writeText(JSONObject().put("finishedAt", System.currentTimeMillis()).put("stages", stages).toString(1))
            if (!tmp.renameTo(file)) {
                file.writeText(tmp.readText())
                tmp.delete()
            }
        }.onFailure { Log.w(TAG, "Couldn't write sync status", it) }
    }

    private fun describe(e: Throwable): String {
        val chain = generateSequence(e) { it.cause }.take(4).joinToString(" <- ") {
            "${it.javaClass.name}: ${it.message}"
        }
        val at = e.stackTrace.take(6).joinToString(" | ") { "${it.className.substringAfterLast('.')}.${it.methodName}:${it.lineNumber}" }
        return "$chain @ $at"
    }

    private companion object {
        const val TAG = "HCSyncStatus"
        const val FILE = "hc_sync_status.json"
    }
}
