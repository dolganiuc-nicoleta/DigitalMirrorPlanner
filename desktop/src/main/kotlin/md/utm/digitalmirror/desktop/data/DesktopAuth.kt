package md.utm.digitalmirror.desktop.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import md.utm.digitalmirror.desktop.Config
import org.json.JSONObject
import java.io.File
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

/**
 * Intrarea în cont pe calculator, prin serviciul web Firebase (același cont ca pe telefon).
 * Pe desktop nu există SDK-ul Firebase de Android, dar aceleași operații se fac prin HTTP:
 *  - e-mail și parolă → un token de acces (o oră) și un token de reîmprospătare (rămâne);
 *  - tokenul de reîmprospătare se păstrează local, ca să nu scrii parola la fiecare pornire.
 */
class DesktopAuth(private val home: File = AppDirs.root) {

    data class Session(val uid: String, val email: String, val idToken: String, val refreshToken: String, val expiresAt: Long)

    class AuthException(message: String) : Exception(message)

    private val http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build()
    private val file get() = File(home, "session.json")

    @Volatile
    var session: Session? = null
        private set

    /** Sesiunea de data trecută, dacă există (fără rețea; tokenul se reîmprospătează la prima cerere). */
    fun restore(): Session? {
        val f = file
        if (!f.exists()) return null
        return runCatching {
            val j = JSONObject(f.readText())
            Session(j.getString("uid"), j.getString("email"), "", j.getString("refreshToken"), 0)
        }.getOrNull().also { session = it }
    }

    suspend fun signIn(email: String, password: String): Session = withContext(Dispatchers.IO) {
        val body = JSONObject().put("email", email.trim()).put("password", password).put("returnSecureToken", true)
        val response = post(
            "https://identitytoolkit.googleapis.com/v1/accounts:signInWithPassword?key=${Config.FIREBASE_API_KEY}",
            "application/json", body.toString()
        )
        val j = JSONObject(response)
        save(
            Session(
                uid = j.getString("localId"),
                email = j.optString("email", email.trim()),
                idToken = j.getString("idToken"),
                refreshToken = j.getString("refreshToken"),
                expiresAt = System.currentTimeMillis() + j.optLong("expiresIn", 3600) * 1000
            )
        )
    }

    /** Un token valabil pentru server (reîmprospătat cu un minut înainte să expire). */
    suspend fun token(force: Boolean = false): String = withContext(Dispatchers.IO) {
        val s = session ?: throw AuthException("Nu ești conectat.")
        if (!force && s.idToken.isNotBlank() && System.currentTimeMillis() < s.expiresAt - 60_000) return@withContext s.idToken
        val form = "grant_type=refresh_token&refresh_token=" + URLEncoder.encode(s.refreshToken, Charsets.UTF_8)
        val j = JSONObject(
            post("https://securetoken.googleapis.com/v1/token?key=${Config.FIREBASE_API_KEY}", "application/x-www-form-urlencoded", form)
        )
        save(
            s.copy(
                idToken = j.getString("id_token"),
                refreshToken = j.optString("refresh_token", s.refreshToken),
                expiresAt = System.currentTimeMillis() + j.optLong("expires_in", 3600) * 1000
            )
        ).idToken
    }

    fun signOut() {
        session = null
        file.delete()
    }

    private fun save(s: Session): Session {
        session = s
        home.mkdirs()
        // doar tokenul de reîmprospătare; parola nu se păstrează niciodată
        file.writeText(JSONObject().put("uid", s.uid).put("email", s.email).put("refreshToken", s.refreshToken).toString())
        return s
    }

    private fun post(url: String, contentType: String, body: String): String {
        if (Config.FIREBASE_API_KEY.isBlank()) throw AuthException("Lipsește cheia Firebase (google-services.json).")
        val request = HttpRequest.newBuilder(URI(url))
            .timeout(Duration.ofSeconds(20))
            .header("Content-Type", contentType)
            .POST(HttpRequest.BodyPublishers.ofString(body))
            .build()
        val response = try {
            http.send(request, HttpResponse.BodyHandlers.ofString())
        } catch (e: Exception) {
            throw AuthException("Nu pot contacta serviciul de conturi. Verifică internetul.")
        }
        if (response.statusCode() in 200..299) return response.body()
        val code = runCatching { JSONObject(response.body()).getJSONObject("error").getString("message") }.getOrDefault("")
        throw AuthException(
            when {
                code.startsWith("INVALID_LOGIN_CREDENTIALS") || code.startsWith("INVALID_PASSWORD") || code.startsWith("EMAIL_NOT_FOUND") ->
                    "E-mailul sau parola nu sunt corecte."
                code.startsWith("USER_DISABLED") -> "Contul este dezactivat."
                code.startsWith("TOO_MANY_ATTEMPTS") -> "Prea multe încercări. Încearcă puțin mai târziu."
                code.startsWith("TOKEN_EXPIRED") || code.startsWith("INVALID_REFRESH_TOKEN") -> "Sesiunea a expirat. Intră din nou în cont."
                else -> "Nu am putut intra în cont ($code)."
            }
        )
    }
}

/** Unde ține aplicația datele pe calculator: %USERPROFILE%\.digitalmirror */
object AppDirs {
    val root: File = File(System.getProperty("user.home"), ".digitalmirror")
    fun forUser(uid: String): File = File(root, uid).apply { mkdirs() }

    /** Un identificator al acestui calculator, ca serverul să nu-l anunțe de propriile schimbări. */
    val deviceId: String by lazy {
        val f = File(root.apply { mkdirs() }, "device-id")
        f.takeIf { it.exists() }?.readText()?.trim()?.takeIf { it.isNotBlank() }
            ?: java.util.UUID.randomUUID().toString().also { f.writeText(it) }
    }
}
