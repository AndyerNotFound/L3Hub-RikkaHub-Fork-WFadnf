package me.rerere.rikkahub.ui.views.chat

/**
 * 一个文件夹段（或「未归类」段）摊平后的样子。
 *
 * 为什么按段存而不是按 Tab 存：一个段的会话行在两种视图里是同一批 ——
 * 「聊天」全量视图多一个文件夹标题，文件夹 Tab 没有这个标题，其余行一模一样。
 * 存成段之后，两种视图各自只是「要不要在前面插一个标题」，不必各算一遍。
 *
 * [rows] 里已经是最终的行（日期标题 / 置顶标题 / 会话），不含文件夹标题 ——
 * 那个由 [HomeRowComposer] 按视图决定插不插。
 */
class HomeSectionRows(
    /** 段键。文件夹段就是文件夹 id，「未归类」段是 `unfiled:<assistantId>`。 */
    @JvmField val key: String,
    /** 文件夹 id。null 表示「未归类」段 —— 它不是真实文件夹，没有自己的 Tab。 */
    @JvmField val folderId: String?,
    /** 段标题。空名已回退成「聊天」。 */
    @JvmField val label: String,
    /** 段内会话数。0 表示不显示计数。 */
    @JvmField val count: Int,
    /** 这个段在全量视图里是否被用户折叠了。文件夹 Tab 不受它影响。 */
    @JvmField val collapsed: Boolean,
    sourceRows: List<HomeRow>,
) {

    /**
     * 段内的行，不含文件夹标题。
     *
     * 构造时拷一份：调用方之后改自己的列表，不该漏进已经摊好的段里。
     */
    @JvmField
    val rows: List<HomeRow> = ArrayList(sourceRows)
}
