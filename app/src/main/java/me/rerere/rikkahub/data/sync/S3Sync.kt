package me.rerere.rikkahub.data.sync

import android.content.Context
import android.util.Log
import io.ktor.client.HttpClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.rerere.rikkahub.data.sync.s3.S3Client
import me.rerere.rikkahub.data.sync.s3.S3Config
import me.rerere.rikkahub.data.sync.s3.S3Object
import me.rerere.rikkahub.utils.fileSizeToString
import java.io.File
import java.io.FileOutputStream
import java.time.Instant
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

private const val TAG = "S3Sync"
private const val CONTENT_TYPE_BUNDLE = "application/octet-stream"

class S3Sync(
    private val backupManager: BackupManager,
    private val context: Context,
    private val httpClient: HttpClient,
) {
    private fun getS3Client(config: S3Config): S3Client {
        return S3Client(config, httpClient)
    }

    suspend fun testS3(config: S3Config) = withContext(Dispatchers.IO) {
        val client = getS3Client(config)
        // Test by listing objects with max 1 result
        client.listObjects(prefix = config.backupPrefix(), maxKeys = 1).getOrThrow()
        Log.i(TAG, "testS3: Connection successful")
    }

    /** 增量时按链追加 `.l3b`，否则仍是每次重打的整份 zip */
    suspend fun backupToS3(config: S3Config, incremental: Boolean = true) = withContext(Dispatchers.IO) {
        val client = getS3Client(config)
        val prefix = config.backupPrefix()
        val includeDatabase = S3Config.BackupItem.DATABASE in config.items
        val includeFiles = S3Config.BackupItem.FILES in config.items
        if (!incremental) {
            val file = backupManager.createBackup(includeDatabase, includeFiles)
            try {
                client.putObject(key = prefix + file.name, file = file, contentType = "application/zip").getOrThrow()
                Log.i(TAG, "backupToS3: Uploaded ${file.name} (${file.length().fileSizeToString()})")
            } finally {
                file.delete()
            }
            return@withContext
        }
        val timestamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss"))
        val names = client.listBackups(config).filter { config.isDirectBackup(it.key) }
            .mapTo(mutableSetOf()) { it.key.removePrefix(prefix) }
        val writer = RemoteBundleBackup(
            context = context,
            backupManager = backupManager,
            targetKey = config.backupTargetKey(),
        )
        val plan = writer.plan(names, includeDatabase, includeFiles, timestamp)
        val layer = writer.prepare(plan, includeDatabase, includeFiles)
        try {
            client.putObject(key = prefix + layer.name, file = layer.file, contentType = CONTENT_TYPE_BUNDLE)
                .getOrThrow()
            writer.commit(layer)
            Log.i(TAG, "backupToS3: Uploaded ${layer.name} (${layer.file.length().fileSizeToString()})")
        } finally {
            writer.discard(layer)
        }
    }

    // 不能将一条链截在分页边界，也不把子目录的同名基包算进本目录。
    private suspend fun S3Client.listBackups(config: S3Config): List<S3Object> {
        val prefix = "${config.backupPrefix()}backup_"
        val result = mutableListOf<S3Object>()
        val seen = mutableSetOf<String>()
        var token: String? = null
        do {
            val page = listObjects(prefix = prefix, delimiter = "/", continuationToken = token).getOrThrow()
            result.addAll(page.objects)
            if (!page.isTruncated) break
            val next = checkNotNull(page.nextContinuationToken)
            check(next.isNotBlank() && seen.add(next)) { "Invalid S3 continuation token" }
            token = next
        } while (true)
        return result
    }

    suspend fun listBackupFiles(config: S3Config): List<S3BackupItem> = withContext(Dispatchers.IO) {
        val objects = getS3Client(config).listBackups(config)
        config.groupBackupItems(objects)
    }

    suspend fun restoreFromS3(
        config: S3Config,
        item: S3BackupItem,
        options: RestoreOptions,
    ): RestoreStageResult = withContext(Dispatchers.IO) {
        val client = getS3Client(config)
        item.requireTarget(config)
        val backupFile = File.createTempFile(
            "restore-",
            if (item.bundle) ".l3b" else ".zip",
            context.cacheDir,
        )

        try {
            Log.i(TAG, "restoreFromS3: Downloading ${item.displayName}")
            client.downloadObjectToFile(item.key, backupFile).getOrThrow()
            for (layer in item.layers) {
                val part = File.createTempFile("restore-layer-", ".l3b.d", context.cacheDir)
                try {
                    client.downloadObjectToFile(layer, part).getOrThrow()
                    part.inputStream().use { input ->
                        FileOutputStream(backupFile, true).use { output -> input.copyTo(output) }
                    }
                } finally {
                    part.delete()
                }
            }
            Log.i(TAG, "restoreFromS3: Downloaded ${backupFile.length().fileSizeToString()}")
            restoreFromBackupFile(backupFile, options)
        } finally {
            if (backupFile.exists()) {
                backupFile.delete()
                Log.i(TAG, "restoreFromS3: Cleaned up temporary backup file")
            }
        }
    }

    suspend fun deleteS3BackupFile(config: S3Config, item: S3BackupItem) = withContext(Dispatchers.IO) {
        val client = getS3Client(config)
        item.requireTarget(config)
        for (layer in item.layers) client.deleteObject(layer).getOrThrow()
        client.deleteObject(item.key).getOrThrow()
        Log.i(TAG, "deleteS3BackupFile: Deleted ${item.key} with ${item.layers.size} layers")
    }

    suspend fun prepareBackupFile(config: S3Config, incremental: Boolean = true): File {
        val includeDatabase = S3Config.BackupItem.DATABASE in config.items
        val includeFiles = S3Config.BackupItem.FILES in config.items
        if (!incremental) {
            return backupManager.createBackup(includeDatabase = includeDatabase, includeFiles = includeFiles)
        }
        val prepared = backupManager.prepareBundleLayer(
            BundleRequest(
                includeDatabase = includeDatabase,
                includeFiles = includeFiles,
                base = true,
                includeSettings = true,
            )
        )
        val file = File.createTempFile("rikkahub_backup_", ".l3b", context.cacheDir)
        try {
            backupManager.appendBundle(file, prepared)
        } finally {
            prepared.payload.delete()
        }
        return file
    }

    private suspend fun restoreFromBackupFile(
        backupFile: File,
        options: RestoreOptions,
    ): RestoreStageResult = backupManager.stageRestore(archive = backupFile, options = options)
}

internal fun S3Config.groupBackupItems(objects: List<S3Object>): List<S3BackupItem> {
    val items = mutableListOf<S3BackupItem>()
    val direct = objects.filter { isDirectBackup(it.key) }
    val byBase = direct.groupBy { it.key.substringBeforeLast(".d") }
    for (base in direct.filter { it.key.endsWith(".l3b") }) {
        val layers = byBase[base.key].orEmpty().filter { isLayerOf(base.key, it.key) }
            .sortedBy { it.key.substringAfterLast(".d").toInt() }
        items += S3BackupItem(
            key = base.key,
            displayName = base.key.substringAfterLast("/"),
            size = base.size + layers.sumOf { it.size },
            lastModified = (listOfNotNull(base.lastModified) + layers.mapNotNull { it.lastModified })
                .maxOrNull() ?: Instant.EPOCH,
            layers = layers.map { it.key },
            bundle = true,
        )
    }
    for (zip in direct.filter { it.key.endsWith(".zip") }) {
        items += S3BackupItem(
            key = zip.key,
            displayName = zip.key.substringAfterLast("/"),
            size = zip.size,
            lastModified = zip.lastModified ?: Instant.EPOCH,
            bundle = false,
        )
    }
    return items.sortedByDescending { it.lastModified }
}

internal fun S3Config.isLayerOf(base: String, key: String): Boolean {
    if (!isDirectBackup(base) || !base.endsWith(".l3b") || !key.startsWith("$base.d")) return false
    val suffix = key.substring(base.length + 2)
    return suffix.length >= 3 && suffix.all { it.isDigit() } && suffix.toIntOrNull() != null
}

internal fun S3BackupItem.requireTarget(config: S3Config) {
    require(config.isDirectBackup(key) && layers.all { config.isLayerOf(key, it) }) {
        "S3 backup directory changed; refresh the backup list"
    }
}

data class S3BackupItem(
    val key: String,
    val displayName: String,
    val size: Long,
    val lastModified: Instant,
    /** `.l3b` 链上的增量层对象键；旧格式的 zip 为空 */
    val layers: List<String> = emptyList(),
    val bundle: Boolean = false,
)
