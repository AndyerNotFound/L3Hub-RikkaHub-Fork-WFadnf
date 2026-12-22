package me.rerere.rikkahub.data.sync

import kotlinx.serialization.json.Json
import me.rerere.rikkahub.data.sync.s3.AwsSignatureV4
import me.rerere.rikkahub.data.sync.s3.S3Config
import me.rerere.rikkahub.data.sync.s3.S3Object
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.time.Instant

class S3BackupPathTest {
    private val config = S3Config(endpoint = "https://s3.example.org", bucket = "files")

    @Test
    fun oldSettingsRetainTheSameDirectoryAndWatermark() {
        val old = Json.decodeFromString(S3Config.serializer(), """{"bucket":"files"}""")
        assertEquals("rikkahub_backups/", old.backupPrefix())
        assertEquals("s3||files", old.backupTargetKey())
        assertEquals(old.backupTargetKey(), old.copy(path = " /rikkahub_backups// ").backupTargetKey())
        assertEquals("", old.copy(path = " / ").backupPrefix())
        assertNotEquals(old.backupTargetKey(), old.copy(path = "").backupTargetKey())
        assertNotEquals(old.copy(path = "a").backupTargetKey(), old.copy(path = "b").backupTargetKey())
    }

    @Test
    fun onlyDirectFilesAndNumberedLayersBelongToTheSelectedDirectory() {
        val folder = config.copy(path = " /phone/A/ ")
        val root = config.copy(path = "")
        val key = "phone/A/backup_chat.l3b"
        val objects = listOf(
            key, "$key.d010", "$key.d002", "$key.draft", "$key.d001.bak",
            "phone/A/backup_sub/backup_chat.l3b", "phone/A/backup_old.zip",
            "phone/AA/backup_chat.l3b", "backup_chat.l3b", "backup_sub/backup_chat.l3b",
        ).map { S3Object(it, 10L, null, Instant.EPOCH, null) }
        val files = folder.groupBackupItems(objects)
        assertEquals(2, files.size)
        assertEquals("backup_old.zip", files.single { !it.bundle }.displayName)
        val bundle = files.single { it.bundle }
        assertEquals(30L, bundle.size)
        assertEquals(listOf("$key.d002", "$key.d010"), bundle.layers)
        assertEquals("backup_chat.l3b", root.groupBackupItems(objects).single().key)
        bundle.requireTarget(folder)
        assertThrows(IllegalArgumentException::class.java) { bundle.requireTarget(root) }
        assertThrows(IllegalArgumentException::class.java) {
            bundle.copy(layers = listOf("phone/B/backup_chat.l3b.d001")).requireTarget(folder)
        }
    }

    @Test
    fun reservedCharactersStayInsideTheObjectPath() {
        val request = AwsSignatureV4.sign(
            config = config.copy(secretAccessKey = "example"),
            method = "GET",
            path = "/a #?%/backup_chat.zip",
        )
        assertEquals("https://s3.example.org/files/a%20%23%3F%25/backup_chat.zip", request.url)
    }
}
