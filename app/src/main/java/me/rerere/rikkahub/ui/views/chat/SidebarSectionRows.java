package me.rerere.rikkahub.ui.views.chat;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * 一个文件夹段（或「未归类」段）摊平后的样子。
 *
 * <p>为什么按段存而不是按 Tab 存：一个段的会话行在两种视图里是同一批 ——
 * 「聊天」全量视图多一个文件夹标题，文件夹 Tab 没有这个标题，其余行一模一样。
 * 存成段之后，两种视图各自只是「要不要在前面插一个标题」，不必各算一遍。
 *
 * <p>{@link #rows} 里已经是最终的行（日期标题 / 置顶标题 / 会话），不含文件夹标题 ——
 * 那个由 {@link SidebarRowComposer} 按视图决定插不插。
 */
public final class SidebarSectionRows {

    /** 段键。文件夹段就是文件夹 id，「未归类」段是 {@code unfiled:<assistantId>}。 */
    @NonNull public final String key;
    /** 文件夹 id。null 表示「未归类」段 —— 它不是真实文件夹，没有自己的 Tab。 */
    @Nullable public final String folderId;
    /** 段标题。空名已回退成「聊天」。 */
    @NonNull public final String label;
    /** 段内会话数。0 表示不显示计数。 */
    public final int count;
    /** 这个段在全量视图里是否被用户折叠了。文件夹 Tab 不受它影响。 */
    public final boolean collapsed;
    /** 段内的行，不含文件夹标题。 */
    @NonNull public final List<SidebarRow> rows;

    public SidebarSectionRows(
            @NonNull String key,
            @Nullable String folderId,
            @NonNull String label,
            int count,
            boolean collapsed,
            @NonNull List<SidebarRow> rows
    ) {
        this.key = key;
        this.folderId = folderId;
        this.label = label;
        this.count = count;
        this.collapsed = collapsed;
        this.rows = new ArrayList<>(rows);
    }
}
