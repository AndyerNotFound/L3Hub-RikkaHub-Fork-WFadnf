package me.rerere.rikkahub.data.ai.tools

import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import me.rerere.workspace.WorkspaceFileEntry
import me.rerere.workspace.WorkspacePaths
import me.rerere.rikkahub.data.model.ExecutionPermission
import me.rerere.rikkahub.data.model.WorkspaceToolMode
import me.rerere.rikkahub.data.model.toolMode

internal fun kotlinx.serialization.json.JsonObject.string(name: String): String? =
    this[name]?.jsonPrimitive?.contentOrNull

internal fun kotlinx.serialization.json.JsonObject.absolutePathOrNull(name: String): String? {
    val raw = string(name) ?: return null
    require(raw.isNotBlank()) { "$name is required" }
    return WorkspacePaths.normalize(raw)
        ?: error("$name must be an absolute path inside Rootfs: $raw")
}

internal fun kotlinx.serialization.json.JsonObject.absolutePathOrNull(
    name: String,
    target: WorkspaceTarget,
): String? {
    val raw = string(name) ?: return null
    require(raw.isNotBlank()) { "$name is required" }
    return runCatching { target.resolvePath(raw) }.getOrElse { error("$name must be an absolute path or ~/...: $raw") }
}

internal fun kotlinx.serialization.json.JsonObject.absolutePath(name: String): String =
    absolutePathOrNull(name) ?: error("$name is required")

internal fun kotlinx.serialization.json.JsonObject.absolutePath(name: String, target: WorkspaceTarget): String =
    absolutePathOrNull(name, target) ?: error("$name is required")

internal fun JsonObjectBuilder.putPathProperty(
    targets: WorkspaceToolTargets,
    required: Boolean,
    defaultHint: String? = null,
) {
    put("path", buildJsonObject {
        put("type", "string")
        put(
            "description",
            buildString {
                if (targets.acceptsMaskedPaths) {
                    append("Absolute path inside Rootfs, or ~/... when path masking is enabled for the selected workspace. ")
                    append("Use ${targets.workspaceDirHint} for the workspace files area.")
                } else {
                    append(
                        if (required) {
                            "Absolute path inside Rootfs. Use ${targets.workspaceDirHint} for the workspace files area."
                        } else {
                            "Optional absolute path inside Rootfs. Use ${targets.workspaceDirHint} for the workspace files area."
                        }
                    )
                }
                if (!required && defaultHint != null) append(" Defaults to $defaultHint.")
            }
        )
    })
}

internal fun WorkspaceFileEntry.toJson(displayPath: String = path) = buildJsonObject {
    put("path", displayPath)
    put("name", name)
    put("isDirectory", isDirectory)
    put("sizeBytes", sizeBytes)
    put("updatedAt", updatedAt)
}

internal fun kotlinx.serialization.json.JsonObject.int(name: String): Int? =
    this[name]?.jsonPrimitive?.contentOrNull?.trim()?.toIntOrNull()

internal fun kotlinx.serialization.json.JsonObject.boolean(name: String): Boolean? =
    this[name]?.jsonPrimitive?.contentOrNull?.trim()?.toBooleanStrictOrNull()

/** 名称可能带引号，模型有时只保留其中一部分；比较时去掉各类引号并归一小写与空白。 */
internal fun String.normalizeWorkspaceSelector(): String =
    filterNot { it in WORKSPACE_QUOTES }
        .replace(WHITESPACE, " ")
        .trim()
        .lowercase()

private val WORKSPACE_QUOTES = setOf('"', '\'', '“', '”', '‘', '’', '＂')
private val WHITESPACE = Regex("\\s+")
internal val WORKSPACE_ID = Regex("[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}")


/** Read-only mode limits what can run; the tool's approval mode applies in APPROVAL only. */
internal fun WorkspaceTarget.needsApproval(name: String): Boolean =
    executionPermission == ExecutionPermission.APPROVAL && toolModes.toolMode(name) == WorkspaceToolMode.APPROVAL

/**
 * 写文件类工具的审批: [ExecutionPermission.FULL] 全部放行; 其余档位下写到可写区之外一律确认,
 * 免得「免审批写入」被用来改系统目录。
 */
internal fun WorkspaceTarget.requiresWriteApproval(name: String, outsideWritableRoots: Boolean): Boolean =
    when (executionPermission) {
        ExecutionPermission.FULL -> false
        ExecutionPermission.READ_ONLY -> true
        ExecutionPermission.APPROVAL -> needsApproval(name) || outsideWritableRoots
    }

