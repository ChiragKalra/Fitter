package com.bruhascended.fitapp.cloud

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/**
 * Sync bookkeeping that must NEVER leave this device.
 *
 * Kept in [Context.getNoBackupFilesDir] rather than SharedPreferences or DataStore. The app
 * declares `allowBackup="true"` with an empty backup descriptor, so Android backs up everything
 * else. If this state were restored onto a new phone, the new install would believe it had already
 * restored and uploaded, and would skip the cloud restore it exists to perform.
 *
 * Holds, per account:
 * - whether this install has restored for that account;
 * - a hash of every payload last uploaded successfully, so only changes are sent;
 * - when the last upload finished.
 */
internal class CloudSyncState private constructor(private val file: File) {

    private val lock = Any()

    private fun read(): JSONObject = synchronized(lock) {
        runCatching { JSONObject(file.readText()) }.getOrElse { JSONObject() }
    }

    private fun write(root: JSONObject) = synchronized(lock) {
        // Write-then-rename, so a crash mid-write can't leave a truncated state file behind.
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(root.toString())
        if (!tmp.renameTo(file)) {
            file.writeText(root.toString())
            tmp.delete()
        }
    }

    private fun account(root: JSONObject, uid: String): JSONObject =
        root.optJSONObject(uid) ?: JSONObject().also { root.put(uid, it) }

    fun hasRestored(uid: String): Boolean = read().optJSONObject(uid)?.optBoolean(KEY_RESTORED) == true

    fun markRestored(uid: String) = synchronized(lock) {
        val root = read()
        account(root, uid).put(KEY_RESTORED, true)
        write(root)
    }

    /** A named per-account marker (epoch ms when set), or null. */
    fun flag(uid: String, name: String): Long? =
        read().optJSONObject(uid)?.optJSONObject(KEY_FLAGS)?.optLong(name, 0L)?.takeIf { it > 0L }

    fun setFlag(uid: String, name: String, value: Long) = synchronized(lock) {
        val root = read()
        val acc = account(root, uid)
        val flags = acc.optJSONObject(KEY_FLAGS) ?: JSONObject().also { acc.put(KEY_FLAGS, it) }
        flags.put(name, value)
        write(root)
    }

    fun lastUploadAt(uid: String): Long? =
        read().optJSONObject(uid)?.optLong(KEY_LAST_UPLOAD, 0L)?.takeIf { it > 0L }

    /** Every uploaded key for [uid] with its payload hash. */
    fun hashes(uid: String): Map<String, String> {
        val h = read().optJSONObject(uid)?.optJSONObject(KEY_HASHES) ?: return emptyMap()
        return h.keys().asSequence().associateWith { h.getString(it) }
    }

    /**
     * Records a successfully uploaded batch: [changed] keys get their new hash, and a key mapped to
     * null (a deletion) is forgotten.
     */
    fun commit(uid: String, changed: Map<String, String?>, uploadedAt: Long) = synchronized(lock) {
        val root = read()
        val acc = account(root, uid)
        val h = acc.optJSONObject(KEY_HASHES) ?: JSONObject().also { acc.put(KEY_HASHES, it) }
        for ((k, v) in changed) if (v == null) h.remove(k) else h.put(k, v)
        acc.put(KEY_LAST_UPLOAD, uploadedAt)
        write(root)
    }

    companion object {
        private const val KEY_RESTORED = "restored"
        private const val KEY_HASHES = "hashes"
        private const val KEY_LAST_UPLOAD = "lastUploadAt"
        private const val KEY_FLAGS = "flags"

        @Volatile
        private var instance: CloudSyncState? = null

        fun get(context: Context): CloudSyncState = instance ?: synchronized(this) {
            instance ?: CloudSyncState(
                File(context.applicationContext.noBackupFilesDir, "cloud_sync_state.json")
            ).also { instance = it }
        }

        /**
         * Stable content hash of a Firebase payload. Map keys are sorted so logically equal payloads
         * hash equally regardless of insertion order. A List is hashed in order, since order is data.
         */
        fun hashOf(value: Any?): String {
            val sb = StringBuilder()
            fun walk(v: Any?) {
                when (v) {
                    null -> sb.append('n')
                    is Map<*, *> -> {
                        sb.append('{')
                        v.entries.sortedBy { it.key.toString() }.forEach { (k, x) ->
                            sb.append(k.toString().length).append(':').append(k).append('=')
                            walk(x)
                            sb.append(';')
                        }
                        sb.append('}')
                    }
                    is List<*> -> {
                        sb.append('[')
                        v.forEach { walk(it); sb.append(',') }
                        sb.append(']')
                    }
                    is String -> sb.append('s').append(v.length).append(':').append(v)
                    is Boolean -> sb.append(if (v) 'T' else 'F')
                    // Normalise every integer width, so 5 (Int) and 5L (Long) hash equally,
                    // exactly as Firebase stores them.
                    is Int, is Long, is Short, is Byte -> sb.append('i').append((v as Number).toLong())
                    is Number -> sb.append('d').append(v.toDouble())
                    else -> sb.append('?').append(v.toString())
                }
            }
            walk(value)
            val digest = MessageDigest.getInstance("SHA-256").digest(sb.toString().toByteArray())
            return digest.joinToString("") { "%02x".format(it) }.take(32)
        }
    }
}
