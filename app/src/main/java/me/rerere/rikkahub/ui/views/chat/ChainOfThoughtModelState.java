package me.rerere.rikkahub.ui.views.chat;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 思维链卡片的纯状态层：步骤登记、差量与展开态。
 *
 * <p>刻意不碰任何 android.* 类——「哪些步骤被折叠区藏起来」「用户展开过的步骤
 * 在流式更新、折叠区开合之后还在不在」这些决定全在这里，View 层
 * （{@link ChainOfThoughtCard}）只照它执行。这样「早前步骤展开后收不回来 /
 * 展不开」这类回归用 JVM 单测就能钉住，不必起仪器。
 *
 * <p>语义与 Compose 版 {@code ChainOfThought.kt} 对齐：
 *
 * <ul>
 *   <li>折叠时藏起来的永远是「最早」的那批（{@code dropLast(visibleCount)}），
 *       尾部步骤常驻——最后两步是引出正文的那几步；</li>
 *   <li>步骤按稳定 id 登记。重复提交时，已有 id 的登记（用户展开过的内容）原样保留，
 *       新 id 按初始值登记，消失的 id 连登记一起移除。差量归差量，状态归状态。</li>
 * </ul>
 */
public final class ChainOfThoughtModelState {

    /** 单个步骤的登记项：id 之外只有 View 层要恢复的两块状态。 */
    public static final class StepRecord {
        public final String id;

        private boolean expanded;
        private boolean contentPinned;

        StepRecord(String id, boolean expanded, boolean contentPinned) {
            this.id = id;
            this.expanded = expanded;
            this.contentPinned = contentPinned;
        }

        /** 步骤内容是否展开（指示器方向与自收放步骤的内容可见性都跟着它走）。 */
        public boolean isExpanded() {
            return expanded;
        }

        /** 内容是否被策略钉住显示（例如还在输出的思考段要一直留预览窗口）。 */
        public boolean isContentPinned() {
            return contentPinned;
        }

        void setExpanded(boolean value) {
            this.expanded = value;
        }

        void setContentPinned(boolean value) {
            this.contentPinned = value;
        }
    }

    /** 当前步骤顺序，与最近一次 {@link #submit} 的入参一致。 */
    private final List<String> order = new ArrayList<>();

    /** id 到登记项的映射。登记项只在 submit 时增删，状态变化不重建。 */
    private final Map<String, StepRecord> records = new HashMap<>();

    private int collapsedVisibleCount = 2;
    private boolean chainExpanded = false;

    /**
     * 提交一份新的步骤序列。已有 id 的登记原样保留（展开态、钉住态都不动），
     * 新 id 按 {@code initialExpandedForNew} 登记（缺省 false），消失的 id 移除登记。
     *
     * <p>流式输出时这个方法每来一段就跑一次：它必须不重置任何已有状态，
     * 这是「早前步骤展开后还能再展开」的前提。
     *
     * @param ids                   新的步骤 id 序列（完整顺序）
     * @param collapsedVisibleCount 折叠时保留可见的尾部步骤数
     * @param initialExpandedForNew 新步骤的初始展开态；可为 null 视为全 false
     */
    public void submit(
            List<String> ids,
            int collapsedVisibleCount,
            Map<String, Boolean> initialExpandedForNew
    ) {
        if (ids == null) {
            ids = new ArrayList<>();
        }
        this.collapsedVisibleCount = Math.max(0, collapsedVisibleCount);

        // 先删掉这轮没再出现的登记，再按新顺序补齐/重排
        records.keySet().retainAll(ids);
        order.clear();
        for (String id : ids) {
            order.add(id);
            if (!records.containsKey(id)) {
                boolean initial = initialExpandedForNew != null
                        && Boolean.TRUE.equals(initialExpandedForNew.get(id));
                records.put(id, new StepRecord(id, initial, false));
            }
        }
    }

    /** 当前步骤 id 顺序（只读视图）。 */
    public List<String> ids() {
        return new ArrayList<>(order);
    }

    public int stepCount() {
        return order.size();
    }

    /** 折叠时被藏起来的步骤数：最早的 stepCount - visibleCount 步。 */
    public int hiddenCount() {
        return Math.max(0, order.size() - collapsedVisibleCount);
    }

    /** 有没有可折叠的东西（决定开关行显示与否）。 */
    public boolean canCollapse() {
        return order.size() > collapsedVisibleCount;
    }

    /** 第一条可见步骤的下标：折叠区收起时是 hiddenCount，展开时是 0。 */
    public int firstVisibleIndex() {
        return (chainExpanded || !canCollapse()) ? 0 : hiddenCount();
    }

    /** 下标在可见区吗（连线与收放都按它来）。 */
    public boolean isVisibleIndex(int index) {
        return index >= 0 && index >= firstVisibleIndex() && index < order.size();
    }

    /** 折叠区开关的展开状态。流式更新不允许把它翻回去——用户开了就是开了。 */
    public boolean isChainExpanded() {
        return chainExpanded;
    }

    public void setChainExpanded(boolean value) {
        this.chainExpanded = value;
    }

    /** 查登记项；只提交过的 id 才有。 */
    public StepRecord record(String id) {
        return id == null ? null : records.get(id);
    }

    public boolean isExpanded(String id) {
        StepRecord record = record(id);
        return record != null && record.expanded;
    }

    public boolean isContentPinned(String id) {
        StepRecord record = record(id);
        return record != null && record.contentPinned;
    }

    /** 更新展开态。未登记的 id 自动补登记，避免调用方先查再写的两拍。 */
    public void setExpanded(String id, boolean value) {
        if (id == null) {
            return;
        }
        StepRecord record = records.get(id);
        if (record == null) {
            record = new StepRecord(id, value, false);
            records.put(id, record);
        } else {
            record.expanded = value;
        }
    }

    /** 更新钉住态（策略驱动：思考段还在写时内容一直留预览窗口）。 */
    public void setContentPinned(String id, boolean value) {
        if (id == null) {
            return;
        }
        StepRecord record = records.get(id);
        if (record == null) {
            record = new StepRecord(id, false, value);
            records.put(id, record);
        } else {
            record.contentPinned = value;
        }
    }

    /** 丢弃全部登记（View 被释放时调用，防止跨消息串状态）。 */
    public void clear() {
        order.clear();
        records.clear();
        collapsedVisibleCount = 2;
        chainExpanded = false;
    }
}
