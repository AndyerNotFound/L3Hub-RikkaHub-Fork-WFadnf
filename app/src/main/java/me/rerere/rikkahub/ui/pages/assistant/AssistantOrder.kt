package me.rerere.rikkahub.ui.pages.assistant

import me.rerere.rikkahub.data.datastore.Settings
import kotlin.uuid.Uuid

/** 两个入口都在最新设置上插入排序。IM 筛选时只回填可见助手占用的槽位。 */
internal fun Settings.moveAssistant(from: Uuid, to: Uuid, visibleIds: Set<Uuid>? = null): Settings {
    val visible = if (visibleIds == null) assistants else assistants.filter { it.id in visibleIds }
    val moved = visible.moveById(from, to) { it.id }
    if (moved === visible) return this
    if (visibleIds == null) return copy(assistants = moved)

    val replacements = moved.iterator()
    return copy(assistants = assistants.map { if (it.id in visibleIds) replacements.next() else it })
}

/** 在最新快照内解析拖拽两端，保留期间的编辑；已移除的项不能靠过期下标复活。 */
internal inline fun <T> List<T>.moveById(from: Uuid, to: Uuid, id: (T) -> Uuid): List<T> {
    if (from == to) return this
    val source = indexOfFirst { id(it) == from }
    val target = indexOfFirst { id(it) == to }
    if (source < 0 || target < 0) return this
    return toMutableList().apply { add(target, removeAt(source)) }
}
