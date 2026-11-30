package md.utm.digitalmirror.data.sync

import android.content.Context
import android.util.Log
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout
import md.utm.digitalmirror.data.auth.AuthRepository
import md.utm.digitalmirror.data.backup.CloudBackup
import md.utm.digitalmirror.data.backup.CloudConfig
import org.json.JSONObject
import java.util.UUID

/**
 * Anunțurile serverului prin Firebase Cloud Messaging: „s-a schimbat ceva pe alt dispozitiv”.
 * Mesajul nu are date și nu arată nicio notificare; doar pornește sincronizarea, chiar dacă aplicația e închisă.
 */
class PushService : FirebaseMessagingService() {

    override fun onMessageReceived(message: RemoteMessage) {
        if (message.data["type"] != "sync" || !SyncEngine.isPossible) return
        // rulăm pe loc (Android dă câteva secunde după un mesaj prioritar); dacă nu reușește, rămâne WorkManager
        try {
            runBlocking { withTimeout(15_000) { SyncEngine.sync(applicationContext) } }
        } catch (e: Exception) {
            Log.w("PushService", "sincronizarea la anunț nu a mers: ${e.message}")
            SyncWorker.runNow(applicationContext)
        }
    }

    override fun onNewToken(token: String) {
        runBlocking { runCatching { PushRegistration.register(applicationContext, token) } }
    }
}

/** Tokenul FCM al telefonului, lăsat serverului ca să ne poată anunța; și identificatorul telefonului. */
object PushRegistration {

    private const val FILE = "push_prefs"
    private const val KEY_DEVICE = "device_id"
    private const val KEY_SENT = "sent"   // „uid|token” deja trimis, ca să nu-l retrimitem la fiecare deschidere

    @Volatile private var cachedDevice: String? = null

    private fun prefs(context: Context) = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    /** Un identificator al acestei instalări, ca serverul să nu ne anunțe de propriile schimbări. */
    fun deviceId(context: Context): String = cachedDevice ?: synchronized(this) {
        val p = prefs(context)
        (p.getString(KEY_DEVICE, null) ?: UUID.randomUUID().toString().also { p.edit().putString(KEY_DEVICE, it).apply() })
            .also { cachedDevice = it }
    }

    /** Identificatorul, dacă a fost deja citit (pentru antetul cererilor, fără Context). */
    val knownDeviceId: String? get() = cachedDevice

    /** La deschiderea aplicației: dacă tokenul nu a ajuns încă la server pentru contul curent, îl trimitem. */
    suspend fun ensure(context: Context) {
        deviceId(context)
        if (!CloudConfig.isConfigured || !AuthRepository.isSignedIn) return
        val token = runCatching { FirebaseMessaging.getInstance().token.await() }.getOrNull() ?: return
        register(context, token)
    }

    suspend fun register(context: Context, token: String) {
        deviceId(context)
        val uid = AuthRepository.uid ?: return
        if (!CloudConfig.isConfigured) return
        val key = "$uid|$token"
        if (prefs(context).getString(KEY_SENT, null) == key) return
        val r = CloudBackup.send("POST", "/devices", JSONObject().put("token", token).toString().toByteArray())
        if (r.code in 200..299) prefs(context).edit().putString(KEY_SENT, key).apply()
        else Log.w("PushRegistration", "serverul a refuzat tokenul: ${r.code}")
    }

    /** La ieșirea din cont: telefonul nu mai primește anunțuri pentru contul vechi. */
    suspend fun unregister(context: Context) {
        val sent = prefs(context).getString(KEY_SENT, null) ?: return
        val token = sent.substringAfter('|')
        runCatching { CloudBackup.send("POST", "/devices/remove", JSONObject().put("token", token).toString().toByteArray()) }
        prefs(context).edit().remove(KEY_SENT).apply()
    }
}
