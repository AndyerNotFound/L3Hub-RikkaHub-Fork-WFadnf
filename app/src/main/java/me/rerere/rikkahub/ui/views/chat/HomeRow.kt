package me.rerere.rikkahub.ui.views.chat

import java.util.Objects
import java.util.UUID

/**
 * 侧栏会话列表的一行。
 *
 * 五种行共用这一个不可变类，[Kind] 区分 —— 用同一套 `DiffUtil` 比对，
 * 比按类型拆成五个子类少写一半样板。
 *
 * 字段仍是 `String` / `Int` / `Boolean`：这个类不持有 Compose 的类型
 * （`Conversation`、`LocalDate`、`Uuid` 都在业务层）。桥接层把要显示的东西
 * 摊平成这里的原始字段，视图层只负责画。
 *
 * 字段用 `@JvmField` 而不是普通属性，是因为读它的还有一批 Java View
 * （[NativeHome]、[NativeHomeAdapter]）。等那批也迁回 Kotlin，这几个
 * `@JvmField` 就可以摘掉、改成普通 `val`，调用点跟着去掉括号。
 */
class HomeRow private constructor(
    @JvmField val kind: Kind,
    /** DiffUtil 的比对键。同类行之间必须唯一且稳定。 */
    @JvmField val key: String,

    // region 标题行用
    @JvmField val label: String,
    /** 文件夹段的会话数；0 表示不显示计数。 */
    @JvmField val count: Int,
    /** 是否已折叠。 */
    @JvmField val collapsed: Boolean,
    /**
     * 文件夹 id。null 表示「未归类」那一段 —— 它不是真实文件夹，
     * 长按不该弹编辑菜单。
     */
    @JvmField val folderId: String?,
    // endregion

    // region 会话行用
    @JvmField val conversationId: String,
    @JvmField val title: String,
    @JvmField val pinned: Boolean,
    /** 会话行的运行状态：行首那颗图标的形状与颜色。非会话行填 [Status.DONE]，不画。 */
    @JvmField val status: Status,
    /** 多选模式下是否勾上。 */
    @JvmField val checked: Boolean,
    // endregion

    /**
     * 缩进层级。
     *
     * 层级是相对「当前视图最外层」算的，同一个日期标题在两种视图里不是同一层：
     * - 「聊天」全量视图：文件夹标题 0 → 日期标题 1 → 会话 2
     * - 文件夹 Tab：没有文件夹标题，日期标题就是最高级 0 → 会话 1
     *
     * 这个换算由 [HomeRowComposer.folderTab] 用 [rebased] 完成，
     * 桥接层摊平的时候只按全量视图那套算。
     *
     * 层级靠缩进表达，不是只靠折叠箭头 —— 收起时那一层仍然在，看缩进就知道归属。
     */
    @JvmField val depth: Int,
) {

    enum class Kind {
        /** 文件夹段标题。可折叠，长按开编辑菜单（改名 / 删 / 绑工作区）。 */
        FOLDER_HEADER,

        /** 日期段标题。可折叠。 */
        DATE_HEADER,

        /** 「已置顶」段标题。不可折叠。 */
        PINNED_HEADER,

        /** 一条会话。 */
        CONVERSATION,

        /**
         * 被裁掉的那部分折成的一行。
         *
         * 点它把整张列表换成完整版。它出现在被裁段的末尾，
         * 缩进跟着那一层走 —— 一眼看得出「这几条下面还有」。
         */
        MORE,
    }

    /**
     * 会话行的运行状态。行首那颗图标的形状与颜色都由它决定。
     *
     * - [RUNNING]：绿圈 —— 后台任务正在跑
     * - [DONE]：灰勾 —— 跑完了，或者从没跑过
     * - [FAILED]：红叹号 —— 上一次运行失败了
     * - [ARCHIVED]：黄归档盒 —— 这条会话已经归档
     *
     * 后两种的数据源还没接：会话模型上暂时没有「上次失败」这个字段，
     * 归档那一支由桥接层判断。形状与配色先在这儿留着。
     */
    enum class Status {
        RUNNING,
        DONE,
        FAILED,
        ARCHIVED,
    }

    /**
     * 折叠后不画这一行（连同它下面的会话一起由桥接层过滤掉）。
     *
     * 「查看更多」不算标题：它是一条动作行，跟着会话层走，
     * 折叠判定只认文件夹 / 日期 / 置顶那三种。
     */
    val isHeader: Boolean
        get() = kind == Kind.FOLDER_HEADER || kind == Kind.DATE_HEADER ||
            kind == Kind.PINNED_HEADER

    /** 这个标题能不能折叠。置顶段不行。 */
    val isCollapsible: Boolean
        get() = kind == Kind.FOLDER_HEADER || kind == Kind.DATE_HEADER

    /** 这个标题能不能长按编辑。只有真实文件夹可以，「未归类」不行。 */
    val isEditable: Boolean
        get() = kind == Kind.FOLDER_HEADER && folderId != null

    /**
     * 把这一行的缩进整体挪几格。
     *
     * 只换 [depth]，别的字段（尤其 [key]）原样带着 —— 换视图不该让
     * DiffUtil 认成另一行。挪到负数时压回 0：文件夹 Tab 里日期标题就是最高级，
     * 置顶段那条通栏本来也不缩进，再往前挪没有意义。
     *
     * @param delta 负数往前（减少缩进），正数往后
     */
    fun rebased(delta: Int): HomeRow {
        val next = (depth + delta).coerceAtLeast(0)
        if (next == depth) return this
        return HomeRow(
            kind, key, label, count, collapsed, folderId,
            conversationId, title, pinned, status, checked, next,
        )
    }

    fun requireConversationId(): UUID = UUID.fromString(conversationId)

    /**
     * 值相等。
     *
     * 侧栏每次推快照都会把每个 Tab 的行都推一遍，靠这个判断「这一份其实没变」，
     * 免得没变的 Tab 也走一次 DiffUtil。字段全是原始类型与不可变字符串，
     * 逐字段比就是完整的比较。
     */
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is HomeRow) return false
        return count == other.count &&
            collapsed == other.collapsed &&
            pinned == other.pinned &&
            status == other.status &&
            checked == other.checked &&
            depth == other.depth &&
            kind == other.kind &&
            key == other.key &&
            label == other.label &&
            folderId == other.folderId &&
            conversationId == other.conversationId &&
            title == other.title
    }

    override fun hashCode(): Int = Objects.hash(
        kind, key, label, count, collapsed, folderId,
        conversationId, title, pinned, status, checked, depth,
    )

    override fun toString(): String = "HomeRow(kind=$kind, key=$key, depth=$depth)"

    companion object {

        @JvmStatic
        fun folderHeader(
            key: String,
            label: String,
            count: Int,
            collapsed: Boolean,
            folderId: String?,
        ): HomeRow =
            HomeRow(
                Kind.FOLDER_HEADER, key, label, count, collapsed, folderId,
                "", "", false, Status.DONE, false, 0,
            )

        @JvmStatic
        fun dateHeader(key: String, label: String, collapsed: Boolean): HomeRow =
            HomeRow(
                Kind.DATE_HEADER, key, label, 0, collapsed, null,
                "", "", false, Status.DONE, false, 1,
            )

        @JvmStatic
        fun pinnedHeader(key: String, label: String): HomeRow =
            HomeRow(
                Kind.PINNED_HEADER, key, label, 0, false, null,
                "", "", false, Status.DONE, false, 0,
            )

        @JvmStatic
        fun conversation(
            conversationId: String,
            title: String,
            pinned: Boolean,
            status: Status,
            checked: Boolean,
            depth: Int,
        ): HomeRow =
            HomeRow(
                Kind.CONVERSATION, "c:$conversationId", title, 0, false, null,
                conversationId, title, pinned, status, checked, depth,
            )

        /**
         * 「查看更多」那一行。
         *
         * [key] 由 `slot` 区分，`depth` 跟着所在段走：它替代的是
         * 被裁掉的那几条会话，缩进要与它们一致，否则看着像段外的一条。
         *
         * 为什么要 `slot`：DiffUtil 按 [key] 认行，同一张列表里
         * 可能同时有好几段被裁（每段末尾一个「查看更多」）。key 全一样的话，
         * 它们会被认成同一行来回搬，动画与复用都会错位。
         */
        @JvmStatic
        fun more(slot: Int, depth: Int): HomeRow = HomeRow(
            Kind.MORE, "more:$slot", "", 0, false, null,
            "", "", false, Status.DONE, false, depth,
        )

        /**
         * 把字符串列表转成 UUID。
         *
         * 放这里而不是桥接层：Java 侧的 `UUID` 是 `java.util.UUID`，
         * 业务层是 `kotlin.uuid.Uuid`，两边类型不同，转换点集中在边界上。
         */
        @JvmStatic
        fun parseIds(ids: List<String>?): List<UUID> {
            if (ids == null) return emptyList()
            val result = ArrayList<UUID>(ids.size)
            for (id in ids) {
                // 脏数据跳过，不让一条坏记录把整个列表带崩
                runCatching { UUID.fromString(id) }.getOrNull()?.let(result::add)
            }
            return result
        }
    }
}
