package me.rerere.rikkahub.ui.views.chat;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * 会话列表的窗口裁剪。
 *
 * <p>这一层最容易出的两个错都不是崩溃，而是「看着不对劲」：
 * 该留的会话被藏了（用户找不到旧会话），或者该裁的没裁（首帧仍然很慢）。
 * 所以下面每一条都盯具体数量与顺序。
 */
public class HomeListWindowTest {

    private static HomeRow date(String key) {
        return HomeRow.dateHeader(key, key, false);
    }

    private static HomeRow chat(String id) {
        return HomeRow.conversation(id, id, false, HomeRow.Status.DONE, false, 2);
    }

    /** 一个日期段 + n 条会话。 */
    private static void section(List<HomeRow> out, String key, int conversations) {
        out.add(date(key));
        for (int i = 0; i < conversations; i++) {
            out.add(chat(key + "-" + i));
        }
    }

    @Test
    public void short_list_is_left_alone() {
        List<HomeRow> rows = new ArrayList<>();
        section(rows, "w1", 3);
        section(rows, "w2", 2);

        List<HomeRow> windowed = HomeListWindow.apply(rows, false);

        assertEquals(rows, windowed);
        assertFalse(HomeListWindow.hasMore(rows));
    }

    @Test
    public void each_section_keeps_only_the_eight_most_recent() {
        List<HomeRow> rows = new ArrayList<>();
        section(rows, "w1", 20);

        List<HomeRow> windowed = HomeListWindow.apply(rows, false);

        // 1 个标题 + 8 条会话 + 1 行「查看更多」
        assertEquals(10, windowed.size());
        assertEquals(HomeRow.Kind.DATE_HEADER, windowed.get(0).kind);
        for (int i = 1; i <= 8; i++) {
            assertEquals(HomeRow.Kind.CONVERSATION, windowed.get(i).kind);
            assertEquals("w1-" + (i - 1), windowed.get(i).conversationId);
        }
        assertEquals(HomeRow.Kind.MORE, windowed.get(9).kind);
        assertTrue(HomeListWindow.hasMore(rows));
    }

    @Test
    public void only_the_four_most_recent_sections_are_shown() {
        List<HomeRow> rows = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            section(rows, "w" + i, 2);
        }

        List<HomeRow> windowed = HomeListWindow.apply(rows, false);

        // 4 个段 × (标题 + 2 条) = 12，末尾再折一行「查看更多」
        assertEquals(13, windowed.size());
        assertEquals(HomeRow.Kind.MORE, windowed.get(12).kind);
        // 前四个段的标题都在，后两个段的标题不出现
        assertTrue(containsLabel(windowed, "w0"));
        assertTrue(containsLabel(windowed, "w3"));
        assertFalse(containsLabel(windowed, "w4"));
        assertFalse(containsLabel(windowed, "w5"));
    }

    @Test
    public void expanding_returns_everything() {
        List<HomeRow> rows = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            section(rows, "w" + i, 12);
        }

        assertEquals(rows, HomeListWindow.apply(rows, true));
    }

    @Test
    public void more_row_sits_inside_its_section() {
        List<HomeRow> rows = new ArrayList<>();
        section(rows, "w1", 10);
        section(rows, "w2", 10);

        List<HomeRow> windowed = HomeListWindow.apply(rows, false);

        // w1 的「查看更多」要在 w2 的标题之前 —— 否则它看着像 w2 的尾巴
        int firstMore = indexOfKind(windowed, HomeRow.Kind.MORE, 0);
        int secondHeader = indexOfLabel(windowed, "w2");
        assertTrue(firstMore > 0 && firstMore < secondHeader);
    }

    @Test
    public void more_rows_have_distinct_keys() {
        List<HomeRow> rows = new ArrayList<>();
        section(rows, "w1", 10);
        section(rows, "w2", 10);

        List<HomeRow> windowed = HomeListWindow.apply(rows, false);

        // DiffUtil 按 key 认行：两个「查看更多」同名会被认成同一行来回搬
        List<String> keys = new ArrayList<>();
        for (HomeRow row : windowed) {
            if (row.kind == HomeRow.Kind.MORE) keys.add(row.key);
        }
        assertEquals(2, keys.size());
        assertFalse(keys.get(0).equals(keys.get(1)));
    }

    @Test
    public void empty_list_stays_empty() {
        assertTrue(HomeListWindow.apply(new ArrayList<>(), false).isEmpty());
        assertFalse(HomeListWindow.hasMore(new ArrayList<>()));
    }

    private static boolean containsLabel(List<HomeRow> rows, String label) {
        return indexOfLabel(rows, label) >= 0;
    }

    private static int indexOfLabel(List<HomeRow> rows, String label) {
        for (int i = 0; i < rows.size(); i++) {
            if (rows.get(i).label.equals(label)) return i;
        }
        return -1;
    }

    private static int indexOfKind(List<HomeRow> rows, HomeRow.Kind kind, int from) {
        for (int i = from; i < rows.size(); i++) {
            if (rows.get(i).kind == kind) return i;
        }
        return -1;
    }
}
