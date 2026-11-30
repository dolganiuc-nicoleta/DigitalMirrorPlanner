package md.utm.digitalmirror.data.db

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import md.utm.digitalmirror.data.dao.*
import md.utm.digitalmirror.data.entity.*
import md.utm.digitalmirror.domain.TitleKey

@Database(
    entities = [
        Reflection::class,
        DailyActivity::class,
        AppUsage::class,
        Category::class,
        Activity::class,
        WorkSession::class,
        SessionUsage::class,
        AvailabilityRule::class,
        DayOff::class,
        Goal::class,
        GoalCategory::class,
        GoalStep::class,
        TimeCapsule::class,
        CapsuleGoal::class,
        WeekTask::class,
        Place::class,
        PresenceLog::class,
        TravelRoute::class,
        md.utm.digitalmirror.data.entity.SyncTombstone::class,
        PrepEvent::class,
        PrepStep::class,
        CalendarPlace::class,
        DayOverride::class,
        CapsuleBet::class
    ],
    version = 23,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {

    abstract fun reflectionDao(): ReflectionDao
    abstract fun dailyActivityDao(): DailyActivityDao
    abstract fun appUsageDao(): AppUsageDao
    abstract fun categoryDao(): CategoryDao
    abstract fun activityDao(): ActivityDao
    abstract fun workSessionDao(): WorkSessionDao
    abstract fun sessionUsageDao(): SessionUsageDao
    abstract fun availabilityDao(): AvailabilityDao
    abstract fun goalDao(): GoalDao
    abstract fun capsuleDao(): CapsuleDao
    abstract fun weekTaskDao(): WeekTaskDao
    abstract fun placeDao(): PlaceDao
    abstract fun presenceLogDao(): PresenceLogDao
    abstract fun travelRouteDao(): TravelRouteDao
    abstract fun prepDao(): PrepDao
    abstract fun calendarPlaceDao(): CalendarPlaceDao
    abstract fun dayOverrideDao(): DayOverrideDao

    companion object {
        @Volatile private var INSTANCE: AppDatabase? = null

        // v1 → v2: contorul de amânări pentru activități
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE activity ADD COLUMN postponedCount INTEGER NOT NULL DEFAULT 0")
            }
        }

        // v2 → v3: somnul din Health Connect
        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE daily_activity ADD COLUMN sleepMinutes INTEGER")
                db.execSQL("ALTER TABLE daily_activity ADD COLUMN bedtimeMinute INTEGER")
                db.execSQL("ALTER TABLE daily_activity ADD COLUMN wakeMinute INTEGER")
            }
        }

        // v3 → v4: ghicitul utilizatorului, intervalul estimării, sursa duratei reale,
        // titlul normalizat și sursa somnului
        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE activity ADD COLUMN userGuessMinutes INTEGER")
                db.execSQL("ALTER TABLE activity ADD COLUMN estimatedLowMinutes INTEGER")
                db.execSQL("ALTER TABLE activity ADD COLUMN estimatedHighMinutes INTEGER")
                db.execSQL("ALTER TABLE activity ADD COLUMN actualSource TEXT")
                db.execSQL("ALTER TABLE activity ADD COLUMN titleKey TEXT")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_activity_titleKey` ON `activity` (`titleKey`)")
                db.execSQL("ALTER TABLE daily_activity ADD COLUMN sleepSource TEXT")

                // activitățile vechi cu durată reală: dacă au sesiuni de cronometru, sursa e TIMER, altfel MANUAL
                db.execSQL(
                    """
                    UPDATE activity SET actualSource = CASE
                        WHEN EXISTS (SELECT 1 FROM work_session ws WHERE ws.activityId = activity.id) THEN 'TIMER'
                        ELSE 'MANUAL'
                    END
                    WHERE actualMinutes IS NOT NULL
                    """.trimIndent()
                )

                // somnul existent a venit din Health Connect
                db.execSQL("UPDATE daily_activity SET sleepSource = 'HEALTH' WHERE sleepMinutes IS NOT NULL")

                // titlul normalizat pentru activitățile existente (normalizarea e în Kotlin, nu în SQL)
                db.query("SELECT id, title FROM activity").use { cursor ->
                    while (cursor.moveToNext()) {
                        val values = ContentValues().apply {
                            put("titleKey", TitleKey.of(cursor.getString(1)))
                        }
                        db.update(
                            "activity", SQLiteDatabase.CONFLICT_NONE, values,
                            "id = ?", arrayOf(cursor.getLong(0))
                        )
                    }
                }
            }
        }

        // v4 → v5: timpul pe telefon pentru fiecare sesiune de cronometru
        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `session_usage` (
                        `startedAt` INTEGER NOT NULL,
                        `activityId` INTEGER NOT NULL,
                        `phoneMillis` INTEGER NOT NULL,
                        `topApps` TEXT NOT NULL,
                        `collectedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`startedAt`)
                    )
                    """.trimIndent()
                )
            }
        }

        // v5 → v6: blocurile fixe (cursuri, masă, somn) și zilele libere
        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `availability_rule` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `title` TEXT NOT NULL,
                        `daysMask` INTEGER NOT NULL,
                        `startMinute` INTEGER NOT NULL,
                        `endMinute` INTEGER NOT NULL,
                        `travelBeforeMinutes` INTEGER NOT NULL,
                        `travelAfterMinutes` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE TABLE IF NOT EXISTS `day_off` (`date` TEXT NOT NULL, PRIMARY KEY(`date`))")
            }
        }

        // v6 → v7: obiective, categoriile lor și etapele
        private val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `goal` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `title` TEXT NOT NULL,
                        `deadline` TEXT,
                        `targetMinutes` INTEGER,
                        `targetActivities` INTEGER,
                        `startDate` TEXT NOT NULL,
                        `state` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `note` TEXT NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `goal_category` (`goalId` INTEGER NOT NULL, " +
                            "`categoryId` INTEGER NOT NULL, PRIMARY KEY(`goalId`, `categoryId`))"
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `goal_step` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `goalId` INTEGER NOT NULL,
                        `title` TEXT NOT NULL,
                        `done` INTEGER NOT NULL,
                        `position` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        // v7 → v8: capsulele timpului și obiectivele legate de ele
        private val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `time_capsule` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `title` TEXT NOT NULL,
                        `message` TEXT NOT NULL,
                        `expectations` TEXT NOT NULL,
                        `startDate` TEXT NOT NULL,
                        `unlockDate` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `openedAt` INTEGER,
                        `videoFile` TEXT,
                        `openWhenSlowing` INTEGER NOT NULL,
                        `lastNudgeDate` TEXT,
                        `readyNotified` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `capsule_goal` (`capsuleId` INTEGER NOT NULL, " +
                            "`goalId` INTEGER NOT NULL, `percentAtStart` INTEGER NOT NULL, " +
                            "PRIMARY KEY(`capsuleId`, `goalId`))"
                )
            }
        }

        // v8 → v9: etichetele activităților
        private val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE activity ADD COLUMN tags TEXT NOT NULL DEFAULT ''")
            }
        }

        // v9 → v10: planul pe săptămână (sarcini + legătura activităților de ele)
        private val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `week_task` (" +
                            "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, " +
                            "`categoryId` INTEGER, `weekStart` TEXT NOT NULL, `totalMinutes` INTEGER NOT NULL, " +
                            "`sessionMinutes` INTEGER NOT NULL, `deadline` TEXT, `pinnedDate` TEXT, " +
                            "`createdAt` INTEGER NOT NULL)"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_week_task_weekStart` ON `week_task` (`weekStart`)")
                db.execSQL("ALTER TABLE activity ADD COLUMN weekTaskId INTEGER")
            }
        }

        // v10 → v11: locurile (Facultate, Sală…) alese pe hartă
        private val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `place` (" +
                            "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, " +
                            "`latitude` REAL NOT NULL, `longitude` REAL NOT NULL, " +
                            "`radiusMeters` INTEGER NOT NULL, `address` TEXT NOT NULL, " +
                            "`createdAt` INTEGER NOT NULL)"
                )
            }
        }

        // v11 → v12: locul activității
        private val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE activity ADD COLUMN placeId INTEGER")
            }
        }

        // v12 → v13: intrările și ieșirile din locuri, detectate de telefon
        private val MIGRATION_12_13 = object : Migration(12, 13) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `presence_log` (" +
                            "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `placeId` INTEGER NOT NULL, " +
                            "`enterAt` INTEGER NOT NULL, `exitAt` INTEGER)"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_presence_log_placeId` ON `presence_log` (`placeId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_presence_log_enterAt` ON `presence_log` (`enterAt`)")
            }
        }

        // v13 → v14: drumurile calculate între locuri (păstrate ca să nu cerem de două ori același drum)
        private val MIGRATION_13_14 = object : Migration(13, 14) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `travel_route` (" +
                            "`fromPlaceId` INTEGER NOT NULL, `toPlaceId` INTEGER NOT NULL, `profile` TEXT NOT NULL, " +
                            "`distanceMeters` REAL NOT NULL, `durationSeconds` REAL NOT NULL, `fetchedAt` INTEGER NOT NULL, " +
                            "PRIMARY KEY(`fromPlaceId`, `toPlaceId`, `profile`))"
                )
            }
        }

        // v14 → v15: locul blocurilor fixe, ca să putem calcula drumul până la ele
        private val MIGRATION_14_15 = object : Migration(14, 15) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `availability_rule` ADD COLUMN `placeId` INTEGER")
            }
        }

        // v15 → v16: pregătirea pentru evenimente (pași și sesiuni legate de ei)
        private val MIGRATION_15_16 = object : Migration(15, 16) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `prep_event` (" +
                            "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, " +
                            "`eventDate` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `prep_step` (" +
                            "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `eventId` INTEGER NOT NULL, " +
                            "`title` TEXT NOT NULL, `minutes` INTEGER NOT NULL, `position` INTEGER NOT NULL)"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_prep_step_eventId` ON `prep_step` (`eventId`)")
                db.execSQL("ALTER TABLE `activity` ADD COLUMN `prepStepId` INTEGER")
            }
        }

        // v16 → v17: pasul din pregătire poate fi marcat „gata” de utilizator
        private val MIGRATION_16_17 = object : Migration(16, 17) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `prep_step` ADD COLUMN `completed` INTEGER NOT NULL DEFAULT 0")
            }
        }

        // v17 → v18: locul evenimentelor din calendar, după numele lor (pentru drum)
        private val MIGRATION_17_18 = object : Migration(17, 18) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `calendar_place` (" +
                            "`titleKey` TEXT NOT NULL, `placeId` INTEGER NOT NULL, `source` TEXT NOT NULL, " +
                            "`updatedAt` INTEGER NOT NULL, PRIMARY KEY(`titleKey`))"
                )
            }
        }

        // v18 → v19: excepțiile unei zile față de schelet (altă oră de trezire, mese sărite)
        private val MIGRATION_18_19 = object : Migration(18, 19) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `day_override` (" +
                            "`date` TEXT NOT NULL, `wakeMinute` INTEGER, `skippedMeals` TEXT NOT NULL, " +
                            "PRIMARY KEY(`date`))"
                )
            }
        }

        // v19 → v20: pariurile capsulei și cât de bine îți estimai timpul la sigilare
        private val MIGRATION_19_20 = object : Migration(19, 20) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `capsule_bet` (" +
                            "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `capsuleId` INTEGER NOT NULL, " +
                            "`kind` TEXT NOT NULL, `predicted` INTEGER NOT NULL, `categoryId` INTEGER)"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_capsule_bet_capsuleId` ON `capsule_bet` (`capsuleId`)")
                db.execSQL("ALTER TABLE `time_capsule` ADD COLUMN `estimateErrorAtStart` INTEGER")
            }
        }

        // v20 → v21: traseul drumului, ca să-l desenăm pe hartă
        private val MIGRATION_20_21 = object : Migration(20, 21) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `travel_route` ADD COLUMN `geometry` TEXT")
            }
        }

        // v21 → v22: iconița fiecărei categorii
        private val MIGRATION_21_22 = object : Migration(21, 22) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `category` ADD COLUMN `icon` TEXT")
            }
        }

        // v22 → v23: sincronizarea între dispozitive (uid, ora modificării, versiunea) și pietrele funerare
        private val MIGRATION_22_23 = object : Migration(22, 23) {
            override fun migrate(db: SupportSQLiteDatabase) = SyncSchema.migrate(db)
        }

        fun get(context: Context): AppDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "digitalmirror.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11, MIGRATION_11_12, MIGRATION_12_13, MIGRATION_13_14, MIGRATION_14_15, MIGRATION_15_16, MIGRATION_16_17, MIGRATION_17_18, MIGRATION_18_19)
                    .addMigrations(MIGRATION_19_20, MIGRATION_20_21, MIGRATION_21_22, MIGRATION_22_23)
                    .addCallback(SyncSchema)   // triggerele care țin evidența schimbărilor, pentru sincronizare
                    .build()
                    .also { INSTANCE = it }
                    // orice schimbare a datelor sincronizate pleacă la server în câteva secunde
                    .also { md.utm.digitalmirror.data.sync.SyncTrigger.install(context.applicationContext, it) }
            }
    }
}
