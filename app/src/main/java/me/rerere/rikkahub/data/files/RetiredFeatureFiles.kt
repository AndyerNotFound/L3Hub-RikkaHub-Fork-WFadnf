package me.rerere.rikkahub.data.files

import java.io.File
import java.net.URI
import java.nio.file.Files

/** Only exact application-owned locations; never follow a modelPath/runtimePath supplied by a user. */
internal class RetiredFeatureFiles(private val filesDir: File, private val cacheDir: File) {
    data class Result(val completed: Set<String>, val deleted: Int)

    /** Resolve and check all references before removing any background, so a failed read retains all. */
    suspend fun cleanBackgrounds(
        paths: Set<String>,
        hasReference: suspend (File) -> Boolean,
        forgetManagedFile: suspend (String) -> Unit,
    ): Result {
        val resolved = paths.associateWith(::backgroundFile)
        val unused = mutableSetOf<File>()
        for (file in resolved.values.filterNotNull().distinct()) {
            if (!hasReference(file)) unused += file
        }
        val completed = mutableSetOf<String>()
        var deleted = 0
        for ((path, file) in resolved) {
            if (file == null || !unused.contains(file)) {
                // External paths and shared files are not ours to delete.
                completed += path
            } else if (!file.exists() || file.delete()) {
                forgetManagedFile("${FileFolders.UPLOAD}/${file.name}")
                completed += path
                deleted++
            }
        }
        return Result(completed, deleted)
    }

    fun cleanLocalRuntime(): Boolean =
        deleteOwnedDirectory(filesDir, "litert-models") and deleteOwnedDirectory(cacheDir, "litertlm")

    internal fun backgroundFile(raw: String): File? = runCatching {
        val path = if (raw.startsWith("file:")) {
            val uri = URI(raw)
            if (uri.scheme != "file" || !uri.authority.isNullOrEmpty() || uri.query != null || uri.fragment != null) return@runCatching null
            uri.path
        } else raw
        val normalized = path ?: return@runCatching null
        if (normalized.isBlank() || '\\' in normalized || normalized.split('/').any { it == ".." || it == "." }) return@runCatching null
        val candidate = if (File(normalized).isAbsolute) File(normalized) else File(filesDir, normalized)
        val upload = File(filesDir, FileFolders.UPLOAD)
        if (candidate.parentFile?.absoluteFile != upload.absoluteFile) return@runCatching null
        if (Files.isSymbolicLink(filesDir.toPath()) || Files.isSymbolicLink(upload.toPath()) ||
            Files.isSymbolicLink(candidate.toPath())) return@runCatching null
        if (candidate.canonicalFile.parentFile != upload.canonicalFile) return@runCatching null
        if (candidate.exists() && !candidate.isFile) return@runCatching null
        candidate
    }.getOrNull()

    private fun deleteOwnedDirectory(parent: File, name: String): Boolean {
        val directory = File(parent, name)
        if (Files.isSymbolicLink(parent.toPath()) || Files.isSymbolicLink(directory.toPath())) return false
        if (!directory.exists()) return true
        if (!directory.isDirectory || directory.canonicalFile.parentFile != parent.canonicalFile) return false
        return deleteTree(directory)
    }

    private fun deleteTree(file: File): Boolean {
        // A symlink is unlinked as an entry; its target is never traversed.
        if (Files.isSymbolicLink(file.toPath())) return file.delete()
        if (file.isDirectory) {
            val children = file.listFiles() ?: return false
            for (child in children) if (!deleteTree(child)) return false
        }
        return file.delete()
    }
}
