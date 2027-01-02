package me.rerere.rikkahub.data.sync

import android.content.Context
import android.content.ContextWrapper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.requery.android.database.sqlite.SQLiteDatabase
import io.requery.android.database.sqlite.SQLiteDatabaseConfiguration
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.db.AppDatabase
import me.rerere.rikkahub.data.db.AppDatabaseFactory
import me.rerere.rikkahub.data.db.SQLiteConfiguration
import me.rerere.rikkahub.utils.JsonInstant
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

@RunWith(AndroidJUnit4::class)
class BackupManagerTest {
    private lateinit var directory: File
    private lateinit var context: Context
    private lateinit var liveDatabase: AppDatabase
    private lateinit var manager: BackupManager

    @Before fun setUp() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        directory = Files.createTempDirectory(app.cacheDir.toPath(), "backup-manager-test-").toFile()
        context = object : ContextWrapper(app) {
            override fun getApplicationContext(): Context = this
            override fun getFilesDir() = File(directory, "files").apply { mkdirs() }
            override fun getCacheDir() = File(directory, "cache").apply { mkdirs() }
            override fun getNoBackupFilesDir() = File(directory, "no-backup").apply { mkdirs() }
            override fun getDatabasePath(name: String): File = if (File(name).isAbsolute) File(name)
                else File(directory, "databases/$name").also { it.parentFile!!.mkdirs() }
        }
        liveDatabase = AppDatabaseFactory.create(context)
        liveDatabase.openHelper.writableDatabase.execSQL("CREATE TABLE backup_probe (text TEXT)")
        liveDatabase.openHelper.writableDatabase.execSQL("INSERT INTO backup_probe VALUES ('live')")
        manager = BackupManager(context, liveDatabase, GlobalContext.get().get<SettingsStore>(), JsonInstant)
    }

    @After fun tearDown() {
        liveDatabase.close()
        directory.deleteRecursively()
    }

    @Test fun oldArchiveIgnoresShmAndLeavesLiveDatabaseUntouchedUntilStartup() = runBlocking {
        val source = File(directory, "source")
        val archive = File(directory, "legacy.zip")
        withRoom(source) { room ->
            val db = room.openHelper.writableDatabase
            db.execSQL("CREATE TABLE backup_probe (text TEXT)")
            DatabaseBackup.checkpoint(db)
            db.query("PRAGMA wal_autocheckpoint=0").use { assertTrue(it.moveToFirst()) }
            db.execSQL("INSERT INTO backup_probe VALUES ('archived')")
            ZipOutputStream(archive.outputStream()).use { zip ->
                addFile(zip, DatabaseBackup.ARCHIVE_DATABASE, source)
                addFile(zip, DatabaseBackup.WAL, File(source.path + "-wal"))
                zip.putNextEntry(ZipEntry(DatabaseBackup.SHM))
                zip.write("deliberately invalid SHM".toByteArray())
                zip.closeEntry()
            }
        }
        manager.stageRestore(archive, chatOnly())
        assertEquals("live", probe(liveDatabase))
        val staged = File(context.noBackupFilesDir, "backup-restore/pending/payload/database/rikka_hub")
        assertTrue(staged.isFile)
        assertFalse(File(staged.path + "-wal").exists())
        assertFalse(File(staged.path + "-shm").exists())
        liveDatabase.close()
        BackupManager.applyPendingRestore(context, JsonInstant)
        liveDatabase = AppDatabaseFactory.create(context)
        assertEquals("archived", probe(liveDatabase))
        ZipFile(archive).use { assertTrue(it.getEntry(DatabaseBackup.SHM) != null) }
    }

    @Test fun newArchiveContainsStandaloneDatabaseAndNoWalOrShm() = runBlocking {
        val archive = manager.createBackup(includeDatabase = true, includeFiles = false)
        ZipFile(archive).use { zip ->
            assertTrue(zip.getEntry("settings.json") != null)
            assertTrue(zip.getEntry(DatabaseBackup.ARCHIVE_DATABASE) != null)
            assertEquals(null, zip.getEntry(DatabaseBackup.WAL))
            assertEquals(null, zip.getEntry(DatabaseBackup.SHM))
        }
        manager.stageRestore(archive, chatOnly())
        assertEquals("live", probe(liveDatabase))
    }

    @Test fun upstreamArchiveConvertsOnlyTheSnapshotAndKeepsMessageUris() = runBlocking {
        val live = liveDatabase.openHelper.writableDatabase
        val before = live.version
        val config = """{"reasoningLevel":"minimal","workspaceId":"box","workspaceIds":["box","ssh"]}"""
        live.execSQL(
            "INSERT INTO ConversationEntity (id,title,nodes,create_at,update_at,config,preview) " +
                "VALUES ('c','chat','[]',1,2,?,'preview')",
            arrayOf(config),
        )
        val uri = "file:///data/user/0/com.rikkahub.l3hub.wfadnf/files/upload/image.png"
        live.execSQL(
            "INSERT INTO message_node (id,conversation_id,node_index,messages,select_index) VALUES ('n','c',0,?,0)",
            arrayOf("""[{"url":"$uri"}]"""),
        )
        live.execSQL(
            """
            INSERT INTO workspaces (id,name,root,shell_status,created_at,updated_at,type,
                                    sandbox_id,sandbox_config,tool_approvals)
            VALUES ('box','sandbox','box','READY',1,2,'SANDBOX','box-id',
                    '{"template":"base","encryptedApiKey":"old"}','{"read":"AUTO","write":"DISABLED"}')
            """.trimIndent()
        )
        for (path in listOf("upload/image.png", "skills/a/SKILL.md", "images/old.png", "media_creation/x/tmp.part")) {
            File(context.filesDir, path).apply { parentFile!!.mkdirs(); writeText(path) }
        }
        val archive = manager.createUpstreamCompatBackup(includeDatabase = true, includeFiles = true)
        val snapshot = File(directory, "upstream.db")
        ZipFile(archive).use { zip ->
            assertEquals(
                setOf("settings.json", "rikka_hub.db", "upload/image.png", "skills/a/SKILL.md"),
                zip.entries().asSequence().map { it.name }.toSet(),
            )
            zip.getInputStream(zip.getEntry("rikka_hub.db")).use { input ->
                snapshot.outputStream().use { input.copyTo(it) }
            }
        }
        val options = SQLiteDatabaseConfiguration(snapshot.path, SQLiteDatabase.OPEN_READONLY)
        SQLiteDatabase.openDatabase(SQLiteConfiguration.configure(context, options), null, null).use { db ->
            assertEquals(36, db.version)
            assertEquals(
                "8f4773902922a17974986d8e4646c090",
                db.stringForQuery("SELECT identity_hash FROM room_master_table WHERE id = 42", null),
            )
            assertEquals("ok", db.stringForQuery("PRAGMA integrity_check", null))
            db.query("PRAGMA foreign_key_check").use { assertFalse(it.moveToFirst()) }
            assertEquals("preview", db.stringForQuery("SELECT preview FROM ConversationEntity", null))
            val savedConfig = db.stringForQuery("SELECT config FROM ConversationEntity", null)
            val exported = JsonInstant.parseToJsonElement(savedConfig)
            assertEquals("low", exported.jsonObject["reasoningLevel"]!!.jsonPrimitive.content)
            assertEquals("""["ssh"]""", exported.jsonObject["extraWorkspaceIds"].toString())
            assertEquals(
                """[{"url":"file:///data/user/0/me.rerere.rikkahub/files/upload/image.png"}]""",
                db.stringForQuery("SELECT messages FROM message_node", null),
            )
            assertEquals("box-id", db.stringForQuery("SELECT sandbox_id FROM workspaces", null))
            assertEquals("""{"template":"base"}""", db.stringForQuery("SELECT sandbox_config FROM workspaces", null))
            val modes = db.stringForQuery("SELECT tool_approvals FROM workspaces", null)
            assertEquals("""{"read":false,"write":true}""", modes)
            db.query("SELECT * FROM ConversationEntity").use { assertEquals(-1, it.getColumnIndex("is_archived")) }
        }
        assertEquals(before, live.version)
        live.query("SELECT config, is_archived FROM ConversationEntity").use {
            assertTrue(it.moveToFirst())
            assertEquals(config, it.getString(0))
        }
        live.query("SELECT sandbox_config FROM workspaces").use {
            assertTrue(it.moveToFirst())
            assertTrue(it.getString(0).contains("encryptedApiKey"))
        }
    }

    @Test fun upstreamSettingsOnlyDoesNotIncludeAFileOrDatabase() = runBlocking {
        val archive = manager.createUpstreamCompatBackup(includeDatabase = false, includeFiles = false)
        ZipFile(archive).use { zip ->
            assertEquals(listOf("settings.json"), zip.entries().asSequence().map { it.name }.toList())
            val settings = zip.getInputStream(zip.getEntry("settings.json")).bufferedReader().use { it.readText() }
            assertTrue(launchCountOf(settings) != null)
        }
    }

    @Test fun launchCountStaysInSettingsJsonThroughBackupAndStaging() = runBlocking {
        val archive = manager.createBackup(includeDatabase = false, includeFiles = false)
        val archived = ZipFile(archive).use { zip ->
            launchCountOf(zip.getInputStream(zip.getEntry("settings.json")).readBytes().decodeToString())
        }
        assertTrue(archived != null)
        manager.stageRestore(archive, settingsOnly())
        val staged = File(context.noBackupFilesDir, "backup-restore/pending/settings.json").readText()
        assertEquals(archived, launchCountOf(staged))
    }

    @Test fun archiveWithoutLaunchCountRestoresItAsZero() = runBlocking {
        val current = manager.createBackup(includeDatabase = false, includeFiles = false)
        val settingsJson = ZipFile(current).use { zip ->
            zip.getInputStream(zip.getEntry("settings.json")).readBytes().decodeToString()
        }
        val archive = File(directory, "no-launch-count.zip")
        ZipOutputStream(archive.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("settings.json"))
            zip.write(JsonObject(JsonInstant.parseToJsonElement(settingsJson).jsonObject - "launchCount").toString().toByteArray())
            zip.closeEntry()
        }
        manager.stageRestore(archive, settingsOnly())
        val staged = File(context.noBackupFilesDir, "backup-restore/pending/settings.json").readText()
        assertEquals(0, launchCountOf(staged))
    }

    private fun chatOnly() = RestoreOptions(items = setOf(RestoreItem.CHAT_RECORDS))

    private fun settingsOnly() = RestoreOptions(items = setOf(RestoreItem.SETTINGS))

    private fun launchCountOf(settingsJson: String): Int? =
        JsonInstant.parseToJsonElement(settingsJson).jsonObject["launchCount"]?.jsonPrimitive?.int

    @Test fun mediaCreationFilesKeepTheirDirectoriesAndSkipUnfinishedDownloads() = runBlocking {
        val session = File(context.filesDir, "media_creation/session")
        File(session, "record").mkdirs()
        File(session, "draft").mkdirs()
        File(session, "record/out_0.png").writeText("image")
        File(session, "record/out_1.mp4.part").writeText("half a video")
        File(session, "draft/asset.jpg").writeText("asset")
        val archive = manager.createBackup(includeDatabase = false, includeFiles = true)
        ZipFile(archive).use { zip ->
            assertTrue(zip.getEntry("media_creation/session/record/out_0.png") != null)
            assertTrue(zip.getEntry("media_creation/session/draft/asset.jpg") != null)
            assertEquals(null, zip.getEntry("media_creation/session/record/out_1.mp4.part"))
        }
        session.deleteRecursively()
        manager.stageRestore(archive, RestoreOptions(items = setOf(RestoreItem.FILES)))
        assertFalse(session.exists())
        assertTrue(BackupManager.applyPendingRestore(context, JsonInstant))
        assertEquals("image", File(session, "record/out_0.png").readText())
        assertEquals("asset", File(session, "draft/asset.jpg").readText())
        assertFalse(File(session, "record/out_1.mp4.part").exists())
    }

    @Test fun unsupportedSchemaIsRejectedBeforePublishing() = runBlocking {
        val future = File(directory, "future")
        withRoom(future) {
            it.openHelper.writableDatabase.version = 9999
        }
        val archive = File(directory, "future.zip")
        ZipOutputStream(archive.outputStream()).use { addFile(it, DatabaseBackup.ARCHIVE_DATABASE, future) }
        var failed = false
        try {
            manager.stageRestore(archive, chatOnly())
        } catch (_: Exception) {
            failed = true
        }
        assertTrue(failed)
        assertFalse(File(context.noBackupFilesDir, "backup-restore/pending").exists())
        assertEquals("live", probe(liveDatabase))
    }

    private fun probe(database: AppDatabase): String = database.openHelper.readableDatabase
        .query("SELECT text FROM backup_probe").use { check(it.moveToFirst()); it.getString(0) }

    private fun addFile(zip: ZipOutputStream, name: String, file: File) {
        zip.putNextEntry(ZipEntry(name))
        file.inputStream().use { it.copyTo(zip) }
        zip.closeEntry()
    }

    private fun <T> withRoom(file: File, block: (AppDatabase) -> T): T {
        val room = AppDatabaseFactory.create(context, file.path)
        return try {
            block(room)
        } finally {
            room.close()
        }
    }
}
