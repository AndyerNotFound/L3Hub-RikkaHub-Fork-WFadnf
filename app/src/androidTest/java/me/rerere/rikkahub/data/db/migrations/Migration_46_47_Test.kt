package me.rerere.rikkahub.data.db.migrations

import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.requery.android.database.sqlite.RequerySQLiteOpenHelperFactory
import me.rerere.rikkahub.data.db.AppDatabase
import me.rerere.rikkahub.data.db.AppDatabaseFactory
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class Migration_46_47_Test {
    private val testDb = "migration-46-47-test"

    @get:Rule
    val helper: MigrationTestHelper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        AppDatabase::class.java,
        emptyList(),
        RequerySQLiteOpenHelperFactory(),
    )

    @Test
    fun preservesExistingWorkspaceColumns() {
        helper.createDatabase(testDb, 46).apply {
            execSQL(
                "INSERT INTO conversationentity (id, assistant_id, title, nodes, create_at, update_at, " +
                    "workspace_cwd, workspace_cwds) VALUES (?, 'assistant', 'Test', '[]', 1000, 1000, " +
                    "'legacy', '{\"legacy\":\"old\"}')",
                arrayOf<Any?>("conversation"),
            )
            close()
        }

        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val room = AppDatabaseFactory.create(context, testDb)
        try {
            val db = room.openHelper.writableDatabase
            assertEquals(49, db.version)
            db.query("SELECT workspace_cwd, workspace_cwds, workspace_folder_bindings FROM conversationentity").use {
                assertEquals(1, it.count)
                it.moveToFirst()
                assertEquals("legacy", it.getString(0))
                assertEquals("{\"legacy\":\"old\"}", it.getString(1))
                assertEquals("", it.getString(2))
            }
        } finally {
            room.close()
        }
    }

    @Test
    fun migrationCanBeExecutedRepeatedly() {
        helper.createDatabase(testDb, 46).apply {
            execSQL(
                "INSERT INTO conversationentity (id, assistant_id, title, nodes, create_at, update_at) " +
                    "VALUES (?, 'assistant', 'Test', '[]', 1000, 1000)",
                arrayOf<Any?>("conversation"),
            )
            close()
        }
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val room = AppDatabaseFactory.create(context, testDb)
        try {
            val db = room.openHelper.writableDatabase
            Migration_46_47.migrate(db)
            Migration_46_47.migrate(db)
            assertEquals(49, db.version)
            db.query("SELECT workspace_folder_bindings FROM conversationentity").use {
                assertEquals(1, it.count)
                it.moveToFirst()
                assertEquals("", it.getString(0))
            }
        } finally {
            room.close()
        }
    }
}