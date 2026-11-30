package me.rerere.rikkahub.ui.views.chat

/**
 * 把「按文件夹分好的段」拼成某个 Tab 该显示的那一串行。
 *
 * 两个视图的差别只有一处：全量视图在每个段前面插一个文件夹标题（并且可以折叠），
 * 文件夹 Tab 直接就是这个段的行。所以这里不做筛选之外的任何加工 ——
 * 同一批 [HomeSectionRows] 能被任意多个 Tab 反复拼，各拼各的，互不影响。
 *
 * 拼出来的每一份都是新列表（[HomeRow] 本身不可变，可以共用）：
 * 「点了 Tab 却看到别的 Tab 的会话」那个毛病，根子就是几个 Tab 共用同一份可变列表。
 */
object HomeRowComposer {

    /** 「聊天」全量视图的 Tab 键。文件夹 id 不会是这个值。 */
    const val ALL_CHATS_KEY: String = ""

    /**
     * 文件夹 Tab 相对全量视图的缩进位移。
     *
     * 全量视图里文件夹标题占第 0 层，日期标题 1、会话 2；文件夹 Tab 里少了那个标题，
     * 日期标题顶到第 0 层，于是整段往前挪一格。
     */
    private const val FOLDER_TAB_INDENT = -1

    /**
     * 拼出某个 Tab 的行。
     *
     * @param sections 当前助手的全部段，顺序即显示顺序
     * @param tabKey   [ALL_CHATS_KEY] 或文件夹 id
     */
    @JvmStatic
    fun compose(sections: List<HomeSectionRows>, tabKey: String?): List<HomeRow> =
        if (tabKey == null || tabKey == ALL_CHATS_KEY) allChats(sections)
        else folderTab(sections, tabKey)

    /**
     * 「聊天」Tab：把给进来的行直接摊平，不做文件夹那一层。
     *
     * 传进来的段在桥接层已经只装「聊天」Tab 自己的会话（全部会话按当前规则
     * 排好、按日期分段），这里只需要摆平。结构与 [folderTab] 完全一样：
     * 日期标题是最高级，会话在它下面 —— 两个视图的层级、折叠键、行类型都相同，
     * 用户从文件夹 Tab 切回来时看到的是同一个版式。
     *
     * 缩进同样往前挪一格（[FOLDER_TAB_INDENT]），理由与文件夹 Tab 一致：
     * 这个视图里没有文件夹标题，日期标题就是最高级。
     */
    @JvmStatic
    fun allChats(sections: List<HomeSectionRows>): List<HomeRow> {
        val rows = ArrayList<HomeRow>(sections.size * 4)
        for (section in sections) {
            for (row in section.rows) rows.add(row.rebased(FOLDER_TAB_INDENT))
        }
        return rows
    }

    /**
     * 文件夹 Tab：只有这个段自己的行，没有文件夹标题 —— 标题已经写在 Tab 上了。
     *
     * 注意这里不看 [HomeSectionRows.collapsed]：折叠状态属于全量视图，
     * 单独打开一个文件夹时没有标题可以收，会话照常显示。
     *
     * 缩进整体往前挪一格（[FOLDER_TAB_INDENT]）：这个视图里没有文件夹标题，
     * 日期标题就是最高级，再留一层空缩进会看着像「被谁包着却看不见那个谁」。
     * 会话跟着一起挪，与日期标题的相对层级不变。
     *
     * 段找不到时给空列表。不要退回全量视图 —— 那正是要修的毛病：
     * 点了文件夹却看见所有对话。文件夹被删掉这种情况由桥接层的
     * `resolveFolderId` 先折成 null，走不到这里。
     */
    @JvmStatic
    fun folderTab(sections: List<HomeSectionRows>, folderId: String): List<HomeRow> {
        for (section in sections) {
            if (folderId == section.folderId) {
                val rows = ArrayList<HomeRow>(section.rows.size)
                for (row in section.rows) rows.add(row.rebased(FOLDER_TAB_INDENT))
                return rows
            }
        }
        return emptyList()
    }

    /** 文件夹标题行的键。段键加上前缀，避免与日期键、置顶键撞。 */
    @JvmStatic
    fun folderHeaderKey(sectionKey: String): String = "f:$sectionKey"
}
