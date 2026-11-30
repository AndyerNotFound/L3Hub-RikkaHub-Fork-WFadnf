package me.rerere.rikkahub.ui.views.chat;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * 侧栏会话列表的一行。
 *
 * <p>四种行共用这一个不可变类，{@link Kind} 区分 —— 用同一套 {@code DiffUtil}
 * 比对，比按类型拆成四个子类少写一半样板。
 *
 * <p>为什么字段全是 String / int / boolean：这个类不持有 Compose 或 Kotlin 的类型
 * （{@code Conversation}、{@code LocalDate}、{@code Uuid} 都在 Kotlin 侧）。
 * 桥接层把要显示的东西摊平成这里的原始字段，Java 侧只负责画。
 */
public final class HomeRow {

    public enum Kind {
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
         * <p>点它把整张列表换成完整版。它出现在被裁段的末尾，
         * 缩进跟着那一层走 —— 一眼看得出「这几条下面还有」。
         */
        MORE
    }

    /**
     * 会话行的运行状态。行首那颗图标的形状与颜色都由它决定。
     *
     * <ul>
     *   <li>{@link #RUNNING}：绿圈 —— 后台任务正在跑</li>
     *   <li>{@link #DONE}：灰勾 —— 跑完了，或者从没跑过</li>
     *   <li>{@link #FAILED}：红叹号 —— 上一次运行失败了</li>
     *   <li>{@link #ARCHIVED}：黄归档盒 —— 这条会话已经归档</li>
     * </ul>
     *
     * <p>后两种的数据源还没接：会话模型上暂时没有「上次失败」与「已归档」这两个字段。
     * 枚举值、图标与配色先在这儿留着，桥接层哪天拿到字段，换个判断就行。
     */
    public enum Status {
        RUNNING,
        DONE,
        FAILED,
        ARCHIVED
    }

    @NonNull public final Kind kind;
    /** DiffUtil 的比对键。同类行之间必须唯一且稳定。 */
    @NonNull public final String key;

    // region 标题行用
    @NonNull public final String label;
    /** 文件夹段的会话数；0 表示不显示计数。 */
    public final int count;
    /** 是否已折叠。 */
    public final boolean collapsed;
    /**
     * 文件夹 id。null 表示「未归类」那一段 —— 它不是真实文件夹，
     * 长按不该弹编辑菜单。
     */
    @Nullable public final String folderId;
    // endregion

    // region 会话行用
    @NonNull public final String conversationId;
    @NonNull public final String title;
    public final boolean pinned;
    /** 会话行的运行状态：行首那颗图标的形状与颜色。非会话行填 {@link Status#DONE}，不画。 */
    @NonNull public final Status status;
    /** 多选模式下是否勾上。 */
    public final boolean checked;
    // endregion

    /**
     * 缩进层级。
     *
     * <p>层级是相对「当前视图最外层」算的，同一个日期标题在两种视图里不是同一层：
     * <ul>
     *   <li>「聊天」全量视图：文件夹标题 0 → 日期标题 1 → 会话 2</li>
     *   <li>文件夹 Tab：没有文件夹标题，日期标题就是最高级 0 → 会话 1</li>
     * </ul>
     * 这个换算由 {@link HomeRowComposer#folderTab} 用 {@link #rebased(int)} 完成，
     * 桥接层摊平的时候只按全量视图那套算。
     *
     * <p>层级靠缩进表达，不是只靠折叠箭头 —— 收起时那一层仍然在，看缩进就知道归属。
     */
    public final int depth;

    private HomeRow(
            @NonNull Kind kind,
            @NonNull String key,
            @NonNull String label,
            int count,
            boolean collapsed,
            @Nullable String folderId,
            @NonNull String conversationId,
            @NonNull String title,
            boolean pinned,
            @NonNull Status status,
            boolean checked,
            int depth
    ) {
        this.kind = kind;
        this.key = key;
        this.label = label;
        this.count = count;
        this.collapsed = collapsed;
        this.folderId = folderId;
        this.conversationId = conversationId;
        this.title = title;
        this.pinned = pinned;
        this.status = status;
        this.checked = checked;
        this.depth = depth;
    }

    public static HomeRow folderHeader(
            @NonNull String key,
            @NonNull String label,
            int count,
            boolean collapsed,
            @Nullable String folderId
    ) {
        return new HomeRow(
                Kind.FOLDER_HEADER, key, label, count, collapsed, folderId,
                "", "", false, Status.DONE, false, 0);
    }

    public static HomeRow dateHeader(
            @NonNull String key,
            @NonNull String label,
            boolean collapsed
    ) {
        return new HomeRow(
                Kind.DATE_HEADER, key, label, 0, collapsed, null,
                "", "", false, Status.DONE, false, 1);
    }

    public static HomeRow pinnedHeader(@NonNull String key, @NonNull String label) {
        return new HomeRow(
                Kind.PINNED_HEADER, key, label, 0, false, null,
                "", "", false, Status.DONE, false, 0);
    }

    public static HomeRow conversation(
            @NonNull String conversationId,
            @NonNull String title,
            boolean pinned,
            @NonNull Status status,
            boolean checked,
            int depth
    ) {
        return new HomeRow(
                Kind.CONVERSATION, "c:" + conversationId, title, 0, false, null,
                conversationId, title, pinned, status, checked, depth);
    }

    /**
     * 「查看更多」那一行。
     *
     * <p>{@code key} 由 {@code slot} 区分，{@code depth} 跟着所在段走：它替代的是
     * 被裁掉的那几条会话，缩进要与它们一致，否则看着像段外的一条。
     *
     * <p>为什么要 {@code slot}：DiffUtil 按 {@code key} 认行，同一张列表里
     * 可能同时有好几段被裁（每段末尾一个「查看更多」）。key 全一样的话，
     * 它们会被认成同一行来回搬，动画与复用都会错位。
     */
    public static HomeRow more(int slot, int depth) {
        return new HomeRow(
                Kind.MORE, "more:" + slot, "", 0, false, null,
                "", "", false, Status.DONE, false, depth);
    }

    /**
     * 折叠后不画这一行（连同它下面的会话一起由桥接层过滤掉）。
     *
     * <p>「查看更多」不算标题：它是一条动作行，跟着会话层走，
     * 折叠判定只认文件夹 / 日期 / 置顶那三种。
     */
    public boolean isHeader() {
        return kind == Kind.FOLDER_HEADER
                || kind == Kind.DATE_HEADER
                || kind == Kind.PINNED_HEADER;
    }

    /**
     * 把这一行的缩进整体挪几格。
     *
     * <p>只换 {@link #depth}，别的字段（尤其 {@link #key}）原样带着 —— 换视图不该让
     * DiffUtil 认成另一行。挪到负数时压回 0：文件夹 Tab 里日期标题就是最高级，
     * 置顶段那条通栏本来也不缩进，再往前挪没有意义。
     *
     * @param delta 负数往前（减少缩进），正数往后
     */
    @NonNull
    public HomeRow rebased(int delta) {
        int next = Math.max(0, depth + delta);
        if (next == depth) return this;
        return new HomeRow(
                kind, key, label, count, collapsed, folderId,
                conversationId, title, pinned, status, checked, next);
    }

    /** 这个标题能不能折叠。置顶段不行。 */
    public boolean isCollapsible() {
        return kind == Kind.FOLDER_HEADER || kind == Kind.DATE_HEADER;
    }

    /** 这个标题能不能长按编辑。只有真实文件夹可以，「未归类」不行。 */
    public boolean isEditable() {
        return kind == Kind.FOLDER_HEADER && folderId != null;
    }

    @NonNull
    public UUID requireConversationId() {
        return UUID.fromString(conversationId);
    }

    /**
     * 值相等。
     *
     * <p>侧栏每次推快照都会把每个 Tab 的行都推一遍，靠这个判断「这一份其实没变」，
     * 免得没变的 Tab 也走一次 DiffUtil。字段全是原始类型与不可变字符串，
     * 逐字段比就是完整的比较。
     */
    @Override
    public boolean equals(Object other) {
        if (this == other) return true;
        if (!(other instanceof HomeRow)) return false;
        HomeRow that = (HomeRow) other;
        return count == that.count
                && collapsed == that.collapsed
                && pinned == that.pinned
                && status == that.status
                && checked == that.checked
                && depth == that.depth
                && kind == that.kind
                && key.equals(that.key)
                && label.equals(that.label)
                && Objects.equals(folderId, that.folderId)
                && conversationId.equals(that.conversationId)
                && title.equals(that.title);
    }

    @Override
    public int hashCode() {
        return Objects.hash(kind, key, label, count, collapsed, folderId,
                conversationId, title, pinned, status, checked, depth);
    }

    /**
     * 把字符串列表转成 UUID。
     *
     * <p>放这里而不是桥接层：Java 侧的 {@code UUID} 是 {@code java.util.UUID}，
     * Kotlin 侧是 {@code kotlin.uuid.Uuid}，两边类型不同，转换点集中在边界上。
     */
    @NonNull
    public static List<UUID> parseIds(@Nullable List<String> ids) {
        List<UUID> result = new ArrayList<>();
        if (ids == null) return result;
        for (String id : ids) {
            if (id == null) continue;
            try {
                result.add(UUID.fromString(id));
            } catch (IllegalArgumentException ignored) {
                // 脏数据跳过，不让一条坏记录把整个列表带崩
            }
        }
        return result;
    }
}
