package me.rerere.rikkahub.ui.views.chat

/**
 * 思维链卡片的纯状态层：步骤登记、差量与展开态。
 *
 * 刻意不碰任何 `android.*` 类——「哪些步骤被折叠区藏起来」「用户展开过的步骤
 * 在流式更新、折叠区开合之后还在不在」这些决定全在这里，View 层
 * （[ChainOfThoughtCard]）只照它执行。这样「早前步骤展开后收不回来 /
 * 展不开」这类回归用 JVM 单测就能钉住，不必起仪器。
 *
 * 语义与 Compose 版 `ChainOfThought.kt` 对齐：
 * - 折叠时藏起来的永远是「最早」的那批（`dropLast(visibleCount)`），
 *   尾部步骤常驻——最后两步是引出正文的那几步；
 * - 步骤按稳定 id 登记。重复提交时，已有 id 的登记（用户展开过的内容）原样保留，
 *   新 id 按初始值登记，消失的 id 连登记一起移除。差量归差量，状态归状态。
 *
 * 方法名保持 Java 时期的形状（`isChainExpanded()` / `setChainExpanded()`），
 * 因为读它的 [ChainOfThoughtCard] 还是 Java：写成 Kotlin 属性的话 Java 侧会变成
 * `getChainExpanded()`，调用点全得改。
 */
class ChainOfThoughtModelState {

    /**
     * 单个步骤的登记项：id 之外只有 View 层要恢复的两块状态。
     *
     * 两块状态用 `internal var` 而不是 `isXxx()/setXxx()`：读写它的
     * [ChainOfThoughtModelState] 和它自己在同一个文件里，Java 侧只用到
     * [ChainOfThoughtModelState] 的 `isExpanded(id)` / `isContentPinned(id)`。
     */
    class StepRecord internal constructor(
        @JvmField val id: String,
        /** 步骤内容是否展开（指示器方向与自收放步骤的内容可见性都跟着它走）。 */
        internal var expanded: Boolean,
        /** 内容是否被策略钉住显示（例如还在输出的思考段要一直留预览窗口）。 */
        internal var contentPinned: Boolean,
    )

    /** 当前步骤顺序，与最近一次 [submit] 的入参一致。 */
    private val order = ArrayList<String>()

    /** id 到登记项的映射。登记项只在 submit 时增删，状态变化不重建。 */
    private val records = HashMap<String, StepRecord>()

    private var collapsedVisibleCount = 2
    private var chainExpanded = false

    /**
     * 提交一份新的步骤序列。已有 id 的登记原样保留（展开态、钉住态都不动），
     * 新 id 按 [initialExpandedForNew] 登记（缺省 false），消失的 id 移除登记。
     *
     * 流式输出时这个方法每来一段就跑一次：它必须不重置任何已有状态，
     * 这是「早前步骤展开后还能再展开」的前提。
     *
     * @param ids                   新的步骤 id 序列（完整顺序）
     * @param collapsedVisibleCount 折叠时保留可见的尾部步骤数
     * @param initialExpandedForNew 新步骤的初始展开态；可为 null 视为全 false
     */
    fun submit(
        ids: List<String>?,
        collapsedVisibleCount: Int,
        initialExpandedForNew: Map<String, Boolean>?,
    ) {
        val next = ids ?: emptyList()
        this.collapsedVisibleCount = collapsedVisibleCount.coerceAtLeast(0)

        // 先删掉这轮没再出现的登记，再按新顺序补齐/重排
        records.keys.retainAll(next.toSet())
        order.clear()
        for (id in next) {
            order.add(id)
            if (!records.containsKey(id)) {
                val initial = initialExpandedForNew?.get(id) == true
                records[id] = StepRecord(id, initial, false)
            }
        }
    }

    /** 当前步骤 id 顺序（只读副本）。 */
    fun ids(): List<String> = ArrayList(order)

    fun stepCount(): Int = order.size

    /** 折叠时被藏起来的步骤数：最早的 stepCount - visibleCount 步。 */
    fun hiddenCount(): Int = (order.size - collapsedVisibleCount).coerceAtLeast(0)

    /** 有没有可折叠的东西（决定开关行显示与否）。 */
    fun canCollapse(): Boolean = order.size > collapsedVisibleCount

    /** 第一条可见步骤的下标：折叠区收起时是 hiddenCount，展开时是 0。 */
    fun firstVisibleIndex(): Int = if (chainExpanded || !canCollapse()) 0 else hiddenCount()

    /** 下标在可见区吗（连线与收放都按它来）。 */
    fun isVisibleIndex(index: Int): Boolean =
        index >= 0 && index >= firstVisibleIndex() && index < order.size

    /** 折叠区开关的展开状态。流式更新不允许把它翻回去——用户开了就是开了。 */
    fun isChainExpanded(): Boolean = chainExpanded

    fun setChainExpanded(value: Boolean) {
        chainExpanded = value
    }

    /** 查登记项；只提交过的 id 才有。 */
    fun record(id: String?): StepRecord? = if (id == null) null else records[id]

    fun isExpanded(id: String?): Boolean = record(id)?.expanded == true

    fun isContentPinned(id: String?): Boolean = record(id)?.contentPinned == true

    /** 更新展开态。未登记的 id 自动补登记，避免调用方先查再写的两拍。 */
    fun setExpanded(id: String?, value: Boolean) {
        if (id == null) return
        val record = records[id]
        if (record == null) {
            records[id] = StepRecord(id, value, false)
        } else {
            record.expanded = value
        }
    }

    /** 更新钉住态（策略驱动：思考段还在写时内容一直留预览窗口）。 */
    fun setContentPinned(id: String?, value: Boolean) {
        if (id == null) return
        val record = records[id]
        if (record == null) {
            records[id] = StepRecord(id, false, value)
        } else {
            record.contentPinned = value
        }
    }

    /** 丢弃全部登记（View 被释放时调用，防止跨消息串状态）。 */
    fun clear() {
        order.clear()
        records.clear()
        collapsedVisibleCount = 2
        chainExpanded = false
    }
}
