package md.utm.digitalmirror.data.sync

import android.content.Context
import androidx.room.InvalidationTracker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import md.utm.digitalmirror.data.db.AppDatabase
import md.utm.digitalmirror.data.db.SyncSchema

/**
 * Trimite schimbările la server la câteva secunde după ce s-au făcut, oriunde în aplicație
 * (un ecran, butonul din notificarea cronometrului, widgetul), nu abia când ieși din aplicație.
 * Serverul anunță apoi imediat celelalte dispozitive.
 *
 * Schimbările aplicate de la server declanșează și ele observatorul, dar nu lasă rânduri „de trimis”,
 * deci nu pornesc o nouă sincronizare.
 */
object SyncTrigger {

    private const val DEBOUNCE_MS = 2_500L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var pending: Job? = null

    fun install(context: Context, db: AppDatabase) {
        val tables = (SyncSchema.TABLES + "sync_tombstone").toTypedArray()
        db.invalidationTracker.addObserver(object : InvalidationTracker.Observer(tables) {
            override fun onInvalidated(tables: Set<String>) = schedule(context, db)
        })
    }

    @Synchronized
    private fun schedule(context: Context, db: AppDatabase) {
        pending?.cancel()
        pending = scope.launch {
            delay(DEBOUNCE_MS)   // mai multe schimbări rapide pleacă împreună
            if (SyncEngine.isPossible && runCatching { hasPending(db) }.getOrDefault(false)) {
                SyncWorker.runNow(context)
            }
        }
    }

    /** Există rânduri modificate local și netrimise încă (sau ștergeri)? */
    private fun hasPending(db: AppDatabase): Boolean {
        val sql = db.openHelper.readableDatabase
        for (t in SyncSchema.TABLES) {
            sql.query("SELECT 1 FROM `$t` WHERE updatedAt != syncedAt LIMIT 1").use { if (it.moveToFirst()) return true }
        }
        sql.query("SELECT 1 FROM sync_tombstone LIMIT 1").use { return it.moveToFirst() }
    }
}
