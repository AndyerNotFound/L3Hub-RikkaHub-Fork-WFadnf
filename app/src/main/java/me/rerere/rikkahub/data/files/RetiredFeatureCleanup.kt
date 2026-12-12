package me.rerere.rikkahub.data.files

import android.content.Context
import androidx.room.withTransaction
import java.io.File
import java.nio.file.Files
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.datastore.migration.RetiredFeatureSettings
import me.rerere.rikkahub.data.db.AppDatabase

/** Restart-safe background cleanup; no model binaries or whole databases are copied on startup. */
internal suspend fun cleanRetiredFeatures(context: Context, store: SettingsStore, database: AppDatabase) {
    val settings = store.awaitLoaded()
    val pending = store.retiredFeatureCleanup()
    val liveModelIds = settings.providers.flatMap { it.models }.map { it.id.toString() }.toSet()
    val retiredModels = pending.models - liveModelIds
    val files = RetiredFeatureFiles(context.filesDir, context.cacheDir)
    val runtimeClean = files.cleanLocalRuntime()
    if (pending.isEmpty) return
    val sql = database.openHelper.writableDatabase
    // Check every text column, not just the currently selected message branch. Managed-file rows are
    // inventory, not references. Any read failure aborts before backgrounds are deleted.
    val textColumns = buildList<Pair<String, String>> {
        sql.query("SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%'").use { tables ->
            while (tables.moveToNext()) {
                val table = tables.getString(0)
                if (table == "managed_files" || table.startsWith("message_fts")) continue
                val quoted = "\"${table.replace("\"", "\"\"")}\""
                sql.query("PRAGMA table_info($quoted)").use { columns ->
                    while (columns.moveToNext()) {
                        val type = columns.getString(2).uppercase()
                        if (type.contains("TEXT") || type.contains("CHAR") || type.contains("CLOB")) {
                            val column = columns.getString(1).replace("\"", "\"\"")
                            add(quoted to "\"$column\"")
                        }
                    }
                }
            }
        }
    }
    val result = files.cleanBackgrounds(
        paths = pending.backgrounds,
        hasReference = { file ->
            val token = file.name
            var referenced = store.hasStoredFileReference(token)
            if (!referenced) {
                for ((table, column) in textColumns) {
                    val hit = sql.query(
                        "SELECT EXISTS(SELECT 1 FROM $table WHERE instr($column, ?) > 0)",
                        arrayOf(token),
                    ).use { it.moveToFirst() && it.getInt(0) != 0 }
                    if (hit) {
                        referenced = true
                        break
                    }
                }
            }
            if (!referenced) {
                for (folder in listOf("drafts", FileFolders.CHAT_DRAFTS)) {
                    if (draftContains(File(context.filesDir, folder), token)) {
                        referenced = true
                        break
                    }
                }
            }
            referenced
        },
        forgetManagedFile = { relative ->
            sql.execSQL("DELETE FROM managed_files WHERE relative_path = ?", arrayOf(relative))
        },
    )
    // Only editable configuration references are removed. Message model IDs/snapshots and usage
    // records are historical facts and must survive even after their provider is gone.
    database.withTransaction {
        val changes = mutableListOf<Triple<String, String, String>>()
        sql.query("SELECT id, config FROM ConversationEntity WHERE config != ''").use { rows ->
            while (rows.moveToNext()) {
                val original = rows.getString(1)
                val updated = RetiredFeatureSettings.cleanConversationConfig(original, retiredModels)
                if (updated != original) changes += Triple(rows.getString(0), original, updated)
            }
        }
        changes.forEach { (id, original, updated) ->
            sql.execSQL("UPDATE ConversationEntity SET config = ? WHERE id = ? AND config = ?", arrayOf(updated, id, original))
        }
    }
    store.finishRetiredFeatureCleanup(RetiredFeatureSettings.Cleanup(
        backgrounds = result.completed,
        models = if (runtimeClean) pending.models else emptySet(),
    ))
}

private fun draftContains(directory: File, token: String): Boolean {
    if (Files.isSymbolicLink(directory.toPath())) return true
    if (!directory.exists()) return false
    val children = checkNotNull(directory.listFiles()) { "Cannot verify draft references" }
    return children.any { child ->
        Files.isSymbolicLink(child.toPath()) || (child.isFile && child.readText().contains(token))
    }
}
