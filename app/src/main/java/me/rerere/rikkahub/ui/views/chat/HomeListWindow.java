package me.rerere.rikkahub.ui.views.chat;

import androidx.annotation.NonNull;

import java.util.ArrayList;
import java.util.List;

/**
 * 会话列表的「先给一屏，其余按需展开」。
 *
 * <p>为什么要有这一层：一个用久了的助手底下能有上百条会话、几十个日期段。
 * 一次性全铺给 RecyclerView，首帧要量几百行、DiffUtil 要逐行比对，
 * 而用户打开首页十次有九次只是点最近那一条。
 *
 * <p>裁剪规则（都取「最近」，因为段内与段之间本来已按时间排好）：
 *
 * <ul>
 *   <li>每个折叠段只留最近 {@link #VISIBLE_CONVERSATIONS} 条会话；</li>
 *   <li>整张列表只留最近 {@link #VISIBLE_SECTIONS} 个段；</li>
 *   <li>被裁掉的部分折成一行 {@link HomeRow.Kind#MORE}，点开看全部。</li>
 * </ul>
 *
 * <p>段标题本身保留 —— 裁的是它下面的会话，不是把整段藏掉。用户看到的仍是
 * 「本周 / 上周 / 某个文件夹」这个熟悉结构，只是每个抽屉里先露出几条。
 *
 * <p>纯函数，不碰 View、不碰 RecyclerView，可以直接断言。
 */
public final class HomeListWindow {

    /** 每个折叠段默认露出几条会话。 */
    public static final int VISIBLE_CONVERSATIONS = 8;

    /** 默认露出几个段（日期段 / 置顶段 / 文件夹段）。 */
    public static final int VISIBLE_SECTIONS = 4;

    private HomeListWindow() {
    }

    /**
     * 裁一份行列表。
     *
     * @param rows   完整行列表，顺序即显示顺序
     * @param expand 是否已经点过「查看更多」
     */
    @NonNull
    public static List<HomeRow> apply(@NonNull List<HomeRow> rows, boolean expand) {
        if (expand) {
            return new ArrayList<>(rows);
        }
        List<HomeRow> windowed = new ArrayList<>(Math.min(rows.size(), 64));
        // 已经开始的段数
        int sections = 0;
        // 当前段已经露出几条会话
        int inSection = 0;
        // 当前段是否因为段数到顶而整段不显示
        boolean sectionDropped = false;
        // 当前段里是否真的裁掉了东西
        boolean truncated = false;
        // 当前段那一行「查看更多」该插在哪；-1 表示还没开段
        int moreAt = -1;
        // 「查看更多」跟着所在层的缩进走
        int moreDepth = 1;

        for (HomeRow row : rows) {
            if (row.kind == HomeRow.Kind.CONVERSATION) {
                if (sectionDropped) {
                    truncated = true;
                    continue;
                }
                if (inSection >= VISIBLE_CONVERSATIONS) {
                    truncated = true;
                    continue;
                }
                inSection++;
                moreDepth = row.depth;
                windowed.add(row);
                // 插入点跟着走：这一行「查看更多」要落在这个段最后一条被保留的会话
                // 之后，而不是标题后面。只在开段时记一次的话，它会被插到段首
                moreAt = windowed.size();
                continue;
            }

            // 段标题：先把上一段欠着的那一行补上
            if (moreAt >= 0 && truncated) {
                windowed.add(moreAt, HomeRow.more(sections, moreDepth));
            }
            moreAt = -1;
            truncated = false;
            inSection = 0;
            moreDepth = row.depth + 1;

            if (sections >= VISIBLE_SECTIONS) {
                // 段数到顶：整段不显示，它的会话都算被裁掉
                sectionDropped = true;
                continue;
            }
            sectionDropped = false;
            sections++;
            windowed.add(row);
            moreAt = windowed.size();
        }

        // 最后一段
        if (moreAt >= 0 && truncated) {
            windowed.add(moreAt, HomeRow.more(sections, moreDepth));
        }
        // 整张列表确实被裁过、却没有落下一个入口时补一个：
        // 否则用户再也看不到更旧的会话
        if (windowed.size() < rows.size() && !containsMore(windowed)) {
            windowed.add(HomeRow.more(sections, moreDepth));
        }
        return windowed;
    }

    /** 完整列表里到底有没有被裁掉的东西。决定「查看更多」要不要出现。 */
    public static boolean hasMore(@NonNull List<HomeRow> rows) {
        return apply(rows, false).size() < rows.size();
    }

    private static boolean containsMore(@NonNull List<HomeRow> rows) {
        for (HomeRow row : rows) {
            if (row.kind == HomeRow.Kind.MORE) return true;
        }
        return false;
    }
}
