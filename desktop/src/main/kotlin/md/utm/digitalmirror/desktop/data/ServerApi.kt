package md.utm.digitalmirror.desktop.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import md.utm.digitalmirror.desktop.Config
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

/** Serverul tău (MirrorApi): sincronizarea și echilibrarea cu AI, cu tokenul contului. */
class ServerApi(private val auth: DesktopAuth) {

    class ServerException(message: String) : Exception(message)

    private val http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build()

    val isConfigured: Boolean get() = Config.CLOUD_URL.isNotBlank()

    data class SyncResult(val pushed: Int, val pulled: Int, val conflicts: Int)

    /** Trimite rândurile „de trimis”, primește ce s-a schimbat (în pagini, cât timp serverul spune „more”). */
    suspend fun sync(store: LocalStore): SyncResult = withContext(Dispatchers.IO) {
        var pushed = 0
        var pulled = 0
        var conflicts = 0
        var first = true
        while (true) {
            val dirty = if (first) store.dirty() else emptyList()
            first = false
            val changes = JSONArray()
            dirty.forEach { r ->
                changes.put(
                    JSONObject().put("kind", r.kind).put("uid", r.uid).put("updatedAt", r.updatedAt)
                        .put("deleted", r.deleted).put("baseVersion", r.version).put("data", r.data ?: JSONObject.NULL)
                )
            }
            val j = JSONObject(post("/sync", JSONObject().put("since", store.cursor).put("changes", changes).toString()))
            pushed += dirty.size
            conflicts += j.optInt("conflicts")
            val rows = j.optJSONArray("changes") ?: JSONArray()
            val remote = (0 until rows.length()).map { i ->
                val o = rows.getJSONObject(i)
                LocalStore.Row(
                    o.getString("kind"), o.getString("uid"), o.getLong("updatedAt"), o.getLong("updatedAt"),
                    o.getLong("version"), o.optBoolean("deleted"), o.optJSONObject("data")
                )
            }
            pulled += remote.size
            store.applyRemote(remote, j.optLong("cursor", store.cursor))
            if (!j.optBoolean("more")) break
        }
        SyncResult(pushed, pulled, conflicts)
    }

    /**
     * GET /sync/events: o legătură deschisă prin care serverul spune „changed” imediat ce telefonul a trimis ceva.
     * Rulează până se închide legătura (serverul o închide după ~45 de minute, ca tokenul să fie reîmprospătat)
     * sau până e anulată corutina; apelantul o redeschide.
     */
    suspend fun listen(onChanged: () -> Unit) = withContext(Dispatchers.IO) {
        if (!isConfigured) throw ServerException("Serverul nu e configurat.")
        val request = HttpRequest.newBuilder(URI(Config.CLOUD_URL + "/sync/events"))
            .header("Authorization", "Bearer ${auth.token()}")
            .header("X-Device-Id", AppDirs.deviceId)
            .header("Accept", "text/event-stream")
            .GET()
            .build()
        val response = http.send(request, HttpResponse.BodyHandlers.ofInputStream())
        val body = response.body()
        coroutineScope {
            // citirea blochează firul; la anulare, acest „paznic” închide fluxul, iar citirea se termină
            val closer = launch { try { awaitCancellation() } finally { runCatching { body.close() } } }
            try {
                if (response.statusCode() == 401) auth.token(force = true)
                if (response.statusCode() !in 200..299) throw ServerException("Serverul a răspuns cu eroarea ${response.statusCode()}.")
                body.bufferedReader(Charsets.UTF_8).useLines { lines ->
                    for (line in lines) if (line == "event: changed") onChanged()
                }
            } finally {
                closer.cancel()
            }
        }
    }

    /** POST /ai/balance: aceleași date ca pe telefon; întoarce rezumatul și mutările propuse. */
    suspend fun balance(body: JSONObject): JSONObject = withContext(Dispatchers.IO) { JSONObject(post("/ai/balance", body.toString())) }

    private suspend fun post(path: String, body: String): String {
        if (!isConfigured) throw ServerException("Serverul nu e configurat (CLOUD_URL în local.properties).")
        var token = auth.token()
        repeat(2) { attempt ->
            val request = HttpRequest.newBuilder(URI(Config.CLOUD_URL + path))
                .timeout(Duration.ofSeconds(60))
                .header("Authorization", "Bearer $token")
                .header("X-Device-Id", AppDirs.deviceId)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build()
            val response = try {
                http.send(request, HttpResponse.BodyHandlers.ofString())
            } catch (e: Exception) {
                throw ServerException("Nu pot contacta serverul. Verifică internetul și că serverul e pornit.")
            }
            when (response.statusCode()) {
                in 200..299 -> return response.body()
                401 -> if (attempt == 0) token = auth.token(force = true) else throw ServerException("Serverul nu a acceptat contul. Intră din nou.")
                else -> {
                    val detail = runCatching {
                        JSONObject(response.body()).let { it.optString("detail").ifBlank { it.optString("error") } }
                    }.getOrDefault("")
                    throw ServerException(detail.ifBlank { "Serverul a răspuns cu eroarea ${response.statusCode()}." })
                }
            }
        }
        throw ServerException("Serverul nu a răspuns.")
    }
}
