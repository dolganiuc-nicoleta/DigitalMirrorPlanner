package md.utm.digitalmirror.desktop.data

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Datele de pe calculator: aceleași rânduri ca pe server (tip, UUID, ora modificării, versiunea, datele ca JSON),
 * păstrate într-un fișier. Un rând e „de trimis” cât timp updatedAt ≠ syncedAt; o ștergere e un rând marcat „deleted”.
 */
class LocalStore(private val file: File) {

    data class Row(
        val kind: String,
        val uid: String,
        val updatedAt: Long,
        val syncedAt: Long,
        val version: Long,
        val deleted: Boolean,
        val data: JSONObject?
    ) {
        val dirty: Boolean get() = updatedAt != syncedAt
    }

    private val rows = LinkedHashMap<String, Row>()          // cheia: „kind/uid”
    var cursor: Long = 0
        private set

    init { load() }

    private fun key(kind: String, uid: String) = "$kind/$uid"

    @Synchronized
    fun all(kind: String): List<Row> = rows.values.filter { it.kind == kind && !it.deleted }

    @Synchronized
    fun get(kind: String, uid: String): Row? = rows[key(kind, uid)]?.takeIf { !it.deleted }

    @Synchronized
    fun dirty(): List<Row> = rows.values.filter { it.dirty }

    /** O schimbare făcută aici: ora crește mereu (și când ceasul ar da înapoi), ca rândul să plece la server. */
    @Synchronized
    fun put(kind: String, uid: String, data: JSONObject) {
        val old = rows[key(kind, uid)]
        val at = maxOf(System.currentTimeMillis(), (old?.updatedAt ?: 0) + 1)
        rows[key(kind, uid)] = Row(kind, uid, at, old?.syncedAt ?: 0, old?.version ?: 0, false, data)
        save()
    }

    @Synchronized
    fun delete(kind: String, uid: String) {
        val old = rows[key(kind, uid)] ?: return
        val at = maxOf(System.currentTimeMillis(), old.updatedAt + 1)
        rows[key(kind, uid)] = old.copy(updatedAt = at, deleted = true, data = null)
        save()
    }

    /** Ce vine de pe server; un rând local mai nou rămâne (pleacă la următoarea sincronizare). */
    @Synchronized
    fun applyRemote(remote: List<Row>, newCursor: Long) {
        for (r in remote) {
            val local = rows[key(r.kind, r.uid)]
            if (local != null && local.updatedAt > r.updatedAt) continue
            rows[key(r.kind, r.uid)] = r.copy(syncedAt = r.updatedAt)
        }
        cursor = newCursor
        save()
    }

    @Synchronized
    private fun load() {
        if (!file.exists()) return
        runCatching {
            val j = JSONObject(file.readText())
            cursor = j.optLong("cursor")
            val list = j.optJSONArray("rows") ?: JSONArray()
            for (i in 0 until list.length()) {
                val o = list.getJSONObject(i)
                val row = Row(
                    o.getString("kind"), o.getString("uid"), o.getLong("updatedAt"), o.getLong("syncedAt"),
                    o.getLong("version"), o.optBoolean("deleted"), o.optJSONObject("data")
                )
                rows[key(row.kind, row.uid)] = row
            }
        }
    }

    @Synchronized
    private fun save() {
        val list = JSONArray()
        rows.values.forEach { r ->
            list.put(
                JSONObject().put("kind", r.kind).put("uid", r.uid).put("updatedAt", r.updatedAt)
                    .put("syncedAt", r.syncedAt).put("version", r.version).put("deleted", r.deleted)
                    .put("data", r.data ?: JSONObject.NULL)
            )
        }
        file.parentFile?.mkdirs()
        // scriem întâi într-un fișier temporar, ca o oprire bruscă să nu lase un fișier pe jumătate
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(JSONObject().put("cursor", cursor).put("rows", list).toString())
        if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
    }
}
