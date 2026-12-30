package io.heckel.ntfy.db

import android.app.Application
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import com.google.gson.JsonParser
import io.heckel.ntfy.db.RepositoryTest.Companion.newNotification
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class MigrationTest {
    @After
    fun closeDatabase() { // The database is a singleton, which would otherwise be shared between tests
        val context = ApplicationProvider.getApplicationContext<Context>()
        Database.getInstance(context).close()
        Database::class.java.getDeclaredField("instance").apply { isAccessible = true }.set(null, null)
    }

    @Test
    fun migrateFrom18AddsProgress() = runBlocking(Dispatchers.IO) { // Room refuses to run on the main thread
        val context = ApplicationProvider.getApplicationContext<Context>()
        createDatabaseFromSchema(context, version = 18).use { db ->
            db.execSQL("""
                INSERT INTO Notification (id, subscriptionId, timestamp, sequenceId, title, message, contentType, encoding, notificationId, priority, tags, click, deleted)
                VALUES ('old', 1, 1000, 'old', '', 'old message', '', '', 0, 3, '', '', 0)
            """)
        }

        // Room validates the migrated schema when it opens the database
        val dao = Database.getInstance(context).notificationDao()
        assertEquals("old message", dao.get("old")?.message)
        assertNull(dao.get("old")?.progress)

        dao.add(newNotification(id = "new", subscriptionId = 1, progress = Progress(2, 4, false)))
        assertEquals(Progress(2, 4, false), dao.get("new")?.progress)
    }

    @Test
    fun migrateFrom19AddsLive() = runBlocking(Dispatchers.IO) {
        val context = ApplicationProvider.getApplicationContext<Context>()
        createDatabaseFromSchema(context, version = 19).use { db ->
            db.execSQL("""
                INSERT INTO Notification (id, subscriptionId, timestamp, sequenceId, title, message, contentType, encoding, notificationId, priority, tags, click, progress_value, progress_max, progress_indeterminate, deleted)
                VALUES ('old', 1, 1000, 'old', '', 'old message', '', '', 0, 3, '', '', 2, 4, 0, 0)
            """)
        }
        val dao = Database.getInstance(context).notificationDao()
        val old = dao.get("old")!!
        assertEquals(Progress(2, 4, false), old.progress)
        assertEquals(0L, old.liveUntil)
        assertEquals("", old.status)

        dao.add(newNotification(id = "new", subscriptionId = 1).copy(liveUntil = 2000, countdown = 3000, status = "Armed"))
        assertEquals(2000L, dao.get("new")?.liveUntil)
        assertEquals(3000L, dao.get("new")?.countdown)
        assertEquals("Armed", dao.get("new")?.status)
    }

    @Test
    fun migrateFrom20AddsMetrics() = runBlocking(Dispatchers.IO) {
        val context = ApplicationProvider.getApplicationContext<Context>()
        createDatabaseFromSchema(context, version = 20).use { db ->
            db.execSQL("""
                INSERT INTO Notification (id, subscriptionId, timestamp, sequenceId, title, message, contentType, encoding, notificationId, priority, tags, click, liveUntil, countdown, status, deleted)
                VALUES ('old', 1, 1000, 'old', '', 'old message', '', '', 0, 3, '', '', 2000, 0, 'Armed', 0)
            """)
        }
        val dao = Database.getInstance(context).notificationDao()
        assertEquals("Armed", dao.get("old")?.status)
        assertNull(dao.get("old")?.metrics)

        val metrics = listOf(Metric("Nozzle", "215", "°C"), Metric("Speed", "1200", null))
        dao.add(newNotification(id = "new", subscriptionId = 1).copy(metrics = metrics))
        assertEquals(metrics, dao.get("new")?.metrics)
    }

    @Test
    fun migrateFrom21AddsNotificationExpiry() = runBlocking(Dispatchers.IO) {
        val context = ApplicationProvider.getApplicationContext<Context>()
        createDatabaseFromSchema(context, version = 21).use { db ->
            db.execSQL("""
                INSERT INTO Notification (id, subscriptionId, timestamp, sequenceId, title, message, contentType, encoding, notificationId, priority, tags, click, liveUntil, countdown, status, metrics, deleted)
                VALUES ('old', 1, 1000, 'old', '', 'old message', '', '', 0, 3, '', '', 0, 0, '', '[{"label":"Bed","value":"60"}]', 0)
            """)
        }
        val dao = Database.getInstance(context).notificationDao()
        assertEquals(listOf(Metric("Bed", "60", null)), dao.get("old")?.metrics)
        assertEquals(0L, dao.get("old")?.notificationExpiry)
        dao.add(newNotification(id = "new", subscriptionId = 1).copy(notificationExpiry = 1900000000))
        assertEquals(1900000000L, dao.get("new")?.notificationExpiry)
    }

    /** Creates the app database as it was in the given version, from the schema exported by Room */
    private fun createDatabaseFromSchema(context: Context, version: Int): SQLiteDatabase {
        val schema = JsonParser.parseString(File("schemas/io.heckel.ntfy.db.Database/$version.json").readText())
            .asJsonObject.getAsJsonObject("database")
        val file = context.getDatabasePath("AppDatabase")
        file.parentFile?.mkdirs()
        val db = SQLiteDatabase.openOrCreateDatabase(file, null)
        schema.getAsJsonArray("entities").map { it.asJsonObject }.forEach { entity ->
            val table = entity.get("tableName").asString
            db.execSQL(entity.get("createSql").asString.replace("\${TABLE_NAME}", table))
            entity.getAsJsonArray("indices")?.forEach { index ->
                db.execSQL(index.asJsonObject.get("createSql").asString.replace("\${TABLE_NAME}", table))
            }
        }
        schema.getAsJsonArray("setupQueries").forEach { db.execSQL(it.asString) }
        db.version = version
        return db
    }
}
