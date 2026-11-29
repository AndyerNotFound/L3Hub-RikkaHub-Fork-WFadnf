package me.rerere.rikkahub.ui.views.chat;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * 把「按文件夹分好的段」拼成某个 Tab 该显示的那一串行。
 *
 * <p>两个视图的差别只有一处：全量视图在每个段前面插一个文件夹标题（并且可以折叠），
 * 文件夹 Tab 直接就是这个段的行。所以这里不做筛选之外的任何加工 ——
 * 同一批 {@link SidebarSectionRows} 能被任意多个 Tab 反复拼，各拼各的，互不影响。
 *
 * <p>放在 Java 而不是 Kotlin：这一步是纯视图层的组装，跟 Tab、列表、可见性是一件事。
 * Kotlin 那边只负责把业务模型（会话、文件夹、折叠状态）摊成 {@link SidebarSectionRows}。
 */
public final class SidebarRowComposer {

    /** 「聊天」全量视图的 Tab 键。文件夹 id 不会是这个值。 */
    public static final String ALL_CHATS_KEY = "";

    private SidebarRowComposer() { }

    /**
     * 拼出某个 Tab 的行。
     *
     * @param sections 当前助手的全部段，顺序即显示顺序
     * @param tabKey   {@link #ALL_CHATS_KEY} 或文件夹 id
     */
    @NonNull
    public static List<SidebarRow> compose(
            @NonNull List<SidebarSectionRows> sections,
            @Nullable String tabKey
    ) {
        if (tabKey == null || ALL_CHATS_KEY.equals(tabKey)) return allChats(sections);
        return folderTab(sections, tabKey);
    }

    /**
     * 「聊天」全量视图：每个段前面一个文件夹标题，折叠的段只剩标题。
     *
     * <p>「未归类」段也走这条路 —— 它在全量视图里是一个可折叠的段，
     * 只是没有自己的 Tab。
     */
    @NonNull
    public static List<SidebarRow> allChats(@NonNull List<SidebarSectionRows> sections) {
        List<SidebarRow> rows = new ArrayList<>();
        for (SidebarSectionRows section : sections) {
            rows.add(SidebarRow.folderHeader(
                    folderHeaderKey(section.key),
                    section.label,
                    section.count,
                    section.collapsed,
                    section.folderId
            ));
            // 折叠只影响全量视图：标题还在，下面的行整段让位
            if (section.collapsed) continue;
            rows.addAll(section.rows);
        }
        return rows;
    }

    /**
     * 文件夹 Tab：只有这个段自己的行，没有文件夹标题 —— 标题已经写在 Tab 上了。
     *
     * <p>注意这里不看 {@link SidebarSectionRows#collapsed}：折叠状态属于全量视图，
     * 单独打开一个文件夹时没有标题可以收，会话照常显示。
     *
     * <p>缩进整体往前挪一格（{@link #FOLDER_TAB_INDENT}）：这个视图里没有文件夹标题，
     * 日期标题就是最高级，再留一层空缩进会看着像「被谁包着却看不见那个谁」。
     * 会话跟着一起挪，与日期标题的相对层级不变。
     *
     * <p>段找不到时给空列表。不要退回全量视图 —— 那正是要修的毛病：
     * 点了文件夹却看见所有对话。文件夹被删掉这种情况由桥接层的
     * {@code resolveFolderId} 先折成 null，走不到这里。
     */
    @NonNull
    public static List<SidebarRow> folderTab(
            @NonNull List<SidebarSectionRows> sections,
            @NonNull String folderId
    ) {
        for (SidebarSectionRows section : sections) {
            if (folderId.equals(section.folderId)) {
                List<SidebarRow> rows = new ArrayList<>(section.rows.size());
                for (SidebarRow row : section.rows) rows.add(row.rebased(FOLDER_TAB_INDENT));
                return rows;
            }
        }
        return new ArrayList<>();
    }

    /**
     * 文件夹 Tab 相对全量视图的缩进位移。
     *
     * <p>全量视图里文件夹标题占第 0 层，日期标题 1、会话 2；文件夹 Tab 里少了那个标题，
     * 日期标题顶到第 0 层，于是整段往前挪一格。
     */
    private static final int FOLDER_TAB_INDENT = -1;

    /** 文件夹标题行的键。段键加上前缀，避免与日期键、置顶键撞。 */
    @NonNull
    public static String folderHeaderKey(@NonNull String sectionKey) {
        return "f:" + sectionKey;
    }
}
