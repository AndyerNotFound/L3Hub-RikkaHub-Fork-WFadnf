package me.rerere.rikkahub.data.model

import me.rerere.rikkahub.data.db.entity.WorkspaceEntity
import kotlin.uuid.Uuid

fun Assistant.boundWorkspaces(workspaces: List<WorkspaceEntity>): List<WorkspaceEntity> =
    allWorkspaceIds.mapNotNull { id -> workspaces.find { it.id == id.toString() } }

/** 本地工作区最多保留一个并作为主工作区；没有时由第一个远程工作区担任 */
fun Assistant.withBoundWorkspaces(workspaces: List<WorkspaceEntity>): Assistant {
    val (remotes, locals) = workspaces.partition { it.isRemote() }
    return withWorkspaceIds((locals.take(1) + remotes).map { Uuid.parse(it.id) }.distinct())
}

/** 解除的是主工作区时由下一个工作区接替 */
fun Assistant.withoutWorkspace(id: Uuid): Assistant =
    if (id in allWorkspaceIds) withWorkspaceIds((allWorkspaceIds - id).toList()) else this

private fun Assistant.withWorkspaceIds(ids: List<Uuid>) = copy(
    workspaceId = ids.firstOrNull(),
    workspaceIds = ids.drop(1).toSet(),
)
