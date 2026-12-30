package io.heckel.ntfy.db

import android.app.Application
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import com.google.gson.JsonParser
import io.heckel.ntfy.db.RepositoryTest.Companion.newNotification
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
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
