package me.rerere.rikkahub.data.db.migrations

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.requery.android.database.sqlite.RequerySQLiteOpenHelperFactory
import androidx.sqlite.db.SupportSQLiteOpenHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class Migration_48_49_Test {
    @Test
    fun preservesOldWorkspacesAndAllowsSavingSandboxState() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        // In-memory fixture: LWA's full schema 48 snapshot is not checked in.
        val config = SupportSQLiteOpenHelper.Configuration.builder(context)
            .callback(object : SupportSQLiteOpenHelper.Callback(48) {
                override fun onCreate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                    db.execSQL("CREATE TABLE workspaces (id TEXT PRIMARY KEY, ssh_config TEXT, tool_runtime TEXT)")
                }

                override fun onUpgrade(db: androidx.sqlite.db.SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            })
            .build()
        RequerySQLiteOpenHelperFactory().create(config).use { helper ->
            val db = helper.writableDatabase
            db.execSQL("INSERT INTO workspaces VALUES ('old', 'ssh', 'runtime')")
            Migration_48_49.migrate(db)
            db.query("SELECT ssh_config, tool_runtime, sandbox_config, sandbox_id FROM workspaces").use {
                assertTrue(it.moveToFirst())
                assertEquals("ssh", it.getString(0))
                assertEquals("runtime", it.getString(1))
                assertTrue(it.isNull(2))
                assertTrue(it.isNull(3))
            }
            db.execSQL("UPDATE workspaces SET sandbox_id = 'saved' WHERE id = 'old'")
            Migration_48_49.migrate(db)
            db.query("SELECT sandbox_id FROM workspaces WHERE id = 'old'").use {
                assertTrue(it.moveToFirst())
                assertEquals("saved", it.getString(0))
            }
        }
    }
}
