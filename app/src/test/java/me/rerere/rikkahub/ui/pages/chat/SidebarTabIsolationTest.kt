package me.rerere.rikkahub.ui.pages.chat

import me.rerere.rikkahub.data.datastore.ConversationSortOrder
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.data.model.Folder
import me.rerere.rikkahub.ui.views.chat.SidebarRow
import me.rerere.rikkahub.ui.views.chat.SidebarRowComposer
import me.rerere.rikkahub.ui.views.chat.SidebarSectionRows
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import kotlin.uuid.Uuid

/**
 * 每个文件夹 Tab 各拿一份行，互不共用。
 *
 * 这是侧栏「点了 Tab 却看到别的 Tab 的会话」那个毛病的回归测试：
 * 只要每一份都是自己拼出来的、彼此独立，切 Tab 就只是换 View，串不了。
 */
class SidebarTabIsolationTest {

    private val assistantId = Uuid.random()
    private val work = Folder(assistantId = assistantId, name = "工作")
    private val life = Folder(assistantId = assistantId, name = "生活")
    private val timestamp = Instant.parse("2026-11-25T12:00:00Z")

    @Test
    fun `folder tab holds only its own conversations`() {
        val sections = sections(
            history(listOf(work, life), listOf(chat(work.id, "周报"), chat(life.id, "买菜"), chat(null, "随笔")))
        )

        assertEquals(
            listOf("周报"),
            titles(SidebarRowComposer.folderTab(sections, work.id.toString())),
        )
        assertEquals(
            listOf("买菜"),
            titles(SidebarRowComposer.folderTab(sections, life.id.toString())),
        )
    }

    @Test
    fun `all chats tab keeps every conversation with folder headers`() {
        val sections = sections(
            history(listOf(work, life), listOf(chat(work.id, "周报"), chat(life.id, "买菜"), chat(null, "随笔")))
        )
        val all = SidebarRowComposer.allChats(sections)

        // 「聊天」那一份要带文件夹标题，它才是分组视图
        assertEquals(
            listOf("f:unfiled:$assistantId", "f:${work.id}", "f:${life.id}"),
            all.filter { it.kind == SidebarRow.Kind.FOLDER_HEADER }.map { it.key },
        )
        assertEquals(
            setOf("随笔", "周报", "买菜"),
            titles(all).toSet(),
        )
        assertTrue(all.any { it.kind == SidebarRow.Kind.FOLDER_HEADER })
    }

    @Test
    fun `folder tab has no folder header because the tab already says it`() {
        val sections = sections(history(listOf(work), listOf(chat(work.id, "周报"))))

        assertTrue(SidebarRowComposer.folderTab(sections, work.id.toString()).none {
            it.kind == SidebarRow.Kind.FOLDER_HEADER
        })
    }

    @Test
    fun `folding a folder only hides it in the all chats tab`() {
        val conversation = chat(work.id, "周报")
        val snapshot = history(listOf(work), listOf(conversation))
        val collapsedKey = SidebarRowComposer.folderHeaderKey(work.id.toString())
        val sections = sections(snapshot, collapsed = setOf(collapsedKey))

        // 全量视图里只剩一个标题
        assertEquals(
            listOf(SidebarRow.Kind.FOLDER_HEADER),
            SidebarRowComposer.allChats(sections).map { it.kind },
        )
        // 文件夹 Tab 里照常显示会话：那里没有标题可以收
        assertEquals(
            listOf("周报"),
            titles(SidebarRowComposer.folderTab(sections, work.id.toString())),
        )
    }

    @Test
    fun `each tab gets its own list so editing one cannot leak into another`() {
        val sections = sections(
            history(listOf(work, life), listOf(chat(work.id, "周报"), chat(life.id, "买菜")))
        )
        val workRows = SidebarRowComposer.folderTab(sections, work.id.toString())
        val lifeRows = SidebarRowComposer.folderTab(sections, life.id.toString())

        assertNotEquals(workRows.first().key, lifeRows.first().key)
        // 两次取到的不是同一个实例：调用方怎么改都不会动到别人那份
        assertTrue(workRows !== SidebarRowComposer.folderTab(sections, work.id.toString()))
        // 也不能是段里那个列表本身，否则一个 Tab 的增删会直接改到源数据
        assertTrue(workRows !== sections.first { it.folderId == work.id.toString() }.rows)
    }

    @Test
    fun `missing folder yields an empty tab instead of all conversations`() {
        val sections = sections(
            history(listOf(work), listOf(chat(work.id, "周报"), chat(null, "随笔")))
        )

        // 这正是要修的毛病：点一个已经没了的文件夹，不该冒出全部对话
        assertTrue(SidebarRowComposer.folderTab(sections, Uuid.random().toString()).isEmpty())
    }

    @Test
    fun `rows are stable across repeated compositions`() {
        val sections = sections(
            history(listOf(work), listOf(chat(work.id, "周报")))
        )
        val first = SidebarRowComposer.folderTab(sections, work.id.toString())
        val second = SidebarRowComposer.folderTab(sections, work.id.toString())

        // 逐字段相等，侧栏据此跳过没有变化的 DiffUtil
        assertEquals(first, second)
    }

    @Test
    fun `folder tab pulls its rows one level forward because the tab is the top level`() {
        val conversation = chat(work.id, "周报")
        val sections = sections(history(listOf(work), listOf(conversation)))

        // 全量视图：文件夹标题 0 → 日期标题 1 → 会话 2
        val all = SidebarRowComposer.allChats(sections)
        assertEquals(0, all.first { it.kind == SidebarRow.Kind.FOLDER_HEADER }.depth)
        assertEquals(1, all.first { it.kind == SidebarRow.Kind.DATE_HEADER }.depth)
        assertEquals(2, all.first { it.kind == SidebarRow.Kind.CONVERSATION }.depth)

        // 文件夹 Tab：没有文件夹标题，日期标题就是最高级 0 → 会话 1
        val tab = SidebarRowComposer.folderTab(sections, work.id.toString())
        assertEquals(0, tab.first { it.kind == SidebarRow.Kind.DATE_HEADER }.depth)
        assertEquals(1, tab.first { it.kind == SidebarRow.Kind.CONVERSATION }.depth)
    }

    @Test
    fun `pinned header stays flush in a folder tab even though it cannot move further`() {
        val sections = sections(
            history(listOf(work), listOf(chat(work.id, "周报", pinned = true)))
        )
        val tab = SidebarRowComposer.folderTab(sections, work.id.toString())

        // 置顶标题在全量视图里就是 0，往前挪一格会变负数 —— 压回 0
        assertEquals(0, tab.first { it.kind == SidebarRow.Kind.PINNED_HEADER }.depth)
        assertEquals(1, tab.first { it.kind == SidebarRow.Kind.CONVERSATION }.depth)
    }

    @Test
    fun `rebasing keeps the row key so DiffUtil still recognises the same row`() {
        val row = SidebarRow.conversation("abc", "周报", false, false, false, 2)

        val moved = row.rebased(-1)
        assertEquals(row.key, moved.key)
        assertEquals(1, moved.depth)
        // 挪得动就换一个新实例，字段除 depth 外原样带着
        assertTrue(moved.rebased(1) !== moved)
        assertEquals(2, moved.rebased(1).depth)
        // 挪到负数压回 0，不会出现负缩进
        assertEquals(0, row.rebased(-9).depth)
    }

    private fun sections(
        history: SidebarHistory,
        collapsed: Set<String> = emptySet(),
    ): List<SidebarSectionRows> = buildSidebarSections(
        sections = history.sections,
        collapsedSections = collapsed,
        runningIds = emptySet(),
        checkedIds = emptySet(),
        defaultLabel = "聊天",
        pinnedLabel = "置顶聊天",
    )

    private fun titles(rows: List<SidebarRow>): List<String> =
        rows.filter { it.kind == SidebarRow.Kind.CONVERSATION }.map { it.title }

    private fun chat(folderId: Uuid?, title: String, pinned: Boolean = false) = Conversation(
        assistantId = assistantId,
        folderId = folderId,
        title = title,
        messageNodes = emptyList(),
        isPinned = pinned,
        createAt = timestamp,
        updateAt = timestamp,
    )

    private fun history(folders: List<Folder>, chats: List<Conversation>) = buildSidebarHistory(
        assistantId = assistantId,
        folders = folders,
        conversations = chats,
        sortOrder = ConversationSortOrder.UPDATE_TIME,
        descending = true,
        defaultLabel = "聊天",
        weekLabel = { it.toString() },
    )
}
