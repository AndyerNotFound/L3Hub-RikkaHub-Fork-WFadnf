package me.rerere.rikkahub.data.ai.tools

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.service.BackgroundShellTask
import kotlin.uuid.Uuid

private const val BACKGROUND_TASK_IDENTITY_METADATA = "background_shell_task_identity"

/** Bind the local result to its actual task, without changing model arguments or the output body. */
internal fun UIMessagePart.Text.withBackgroundTaskIdentity(task: BackgroundShellTask): UIMessagePart.Text = copy(
    metadata = buildJsonObject {
        metadata?.forEach { (key, value) -> put(key, value) }
        put(BACKGROUND_TASK_IDENTITY_METADATA, buildJsonObject {
            put("conversation_id", task.conversationId.toString())
            put("task_id", task.id)
            put("workspace_id", task.workspaceId)
        })
    },
)

/**
 * Only host-written metadata identifies a saved result. Never infer ownership from output JSON,
 * caller-supplied workspace selectors, or today's live task with a possibly reused ID.
 * Missing, malformed, mismatched or conflicting identities return null so callers can hide details.
 */
internal fun List<UIMessagePart>.backgroundTaskWorkspaceId(conversationId: Uuid, taskId: String): String? {
    val identities = mapNotNull { it.metadata?.get(BACKGROUND_TASK_IDENTITY_METADATA) }.distinct()
    val identity = identities.singleOrNull() as? JsonObject ?: return null
    if (identity.stringValue("conversation_id") != conversationId.toString()) return null
    if (identity.stringValue("task_id") != taskId) return null
    return identity.stringValue("workspace_id")?.takeIf(String::isNotBlank)
}

private fun JsonObject.stringValue(key: String): String? =
    (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
