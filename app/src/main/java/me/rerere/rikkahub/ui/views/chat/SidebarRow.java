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
public final class SidebarRow {

    public enum Kind {
        /** 文件夹段标题。可折叠，长按开编辑菜单（改名 / 删 / 绑工作区）。 */
        FOLDER_HEADER,
        /** 日期段标题。可折叠。 */
        DATE_HEADER,
        /** 「已置顶」段标题。不可折叠。 */
        PINNED_HEADER,
        /** 一条会话。 */
        CONVERSATION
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
    /** 这条会话有后台任务在跑，行尾点一颗小圆点。 */
    public final boolean loading;
    /** 多选模式下是否勾上。 */
    public final boolean checked;
    // endregion

    /**
     * 缩进层级。
     *
     * <p>文件夹标题是 0；它下面的日期标题是 1，日期下面的会话是 2；
     * 没有日期分组时（置顶段）会话是 1。层级靠缩进表达，
     * 不是只靠折叠箭头 —— 收起时那一层仍然在，看缩进就知道归属。
     */
    public final int depth;

    private SidebarRow(
            @NonNull Kind kind,
            @NonNull String key,
            @NonNull String label,
            int count,
            boolean collapsed,
            @Nullable String folderId,
            @NonNull String conversationId,
            @NonNull String title,
            boolean pinned,
            boolean loading,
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
        this.loading = loading;
        this.checked = checked;
        this.depth = depth;
    }

    public static SidebarRow folderHeader(
            @NonNull String key,
            @NonNull String label,
            int count,
            boolean collapsed,
            @Nullable String folderId
    ) {
        return new SidebarRow(
                Kind.FOLDER_HEADER, key, label, count, collapsed, folderId,
                "", "", false, false, false, 0);
    }

    public static SidebarRow dateHeader(
            @NonNull String key,
            @NonNull String label,
            boolean collapsed
    ) {
        return new SidebarRow(
                Kind.DATE_HEADER, key, label, 0, collapsed, null,
                "", "", false, false, false, 1);
    }

    public static SidebarRow pinnedHeader(@NonNull String key, @NonNull String label) {
        return new SidebarRow(
                Kind.PINNED_HEADER, key, label, 0, false, null,
                "", "", false, false, false, 0);
    }

    public static SidebarRow conversation(
            @NonNull String conversationId,
            @NonNull String title,
            boolean pinned,
            boolean loading,
            boolean checked,
            int depth
    ) {
        return new SidebarRow(
                Kind.CONVERSATION, "c:" + conversationId, title, 0, false, null,
                conversationId, title, pinned, loading, checked, depth);
    }

    /** 折叠后不画这一行（连同它下面的会话一起由桥接层过滤掉）。 */
    public boolean isHeader() {
        return kind != Kind.CONVERSATION;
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
        if (!(other instanceof SidebarRow)) return false;
        SidebarRow that = (SidebarRow) other;
        return count == that.count
                && collapsed == that.collapsed
                && pinned == that.pinned
                && loading == that.loading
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
                conversationId, title, pinned, loading, checked, depth);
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
