package nexus.gui;

import java.util.ArrayList;
import java.util.List;

/**
 * 滚动列表：文本条目 + 滚动偏移 + 可视行数计算 + 滚动条。
 *
 * <p>条目超过可视行数时右缘画滚动条（轨道 + 按可见比例计算滑块位置）。
 * 滚动 API：{@link #scrollUp()}/{@link #scrollDown()}（单行）、
 * {@link #scrollBy(int)}（多行，负值上滚）；{@link Widget#onMouseScroll}
 * 钩子接 Screen.onScroll 转发的滚轮事件。</p>
 */
public class ScrollList extends Widget {

    /** 行高（像素）。 */
    public static final int ROW_HEIGHT = 14;
    /** 上下内边距（像素）。 */
    public static final int PADDING = 4;
    /** 滚动条宽（像素）。 */
    public static final int SCROLLBAR_WIDTH = 8;
    /** 列表底色。 */
    public static final int COLOR_BG = 0x1B1D24;
    /** 偶数行底色（与底色区分的极暗行）。 */
    public static final int COLOR_ROW_ALT_BG = 0x22252E;
    /** 文字色。 */
    public static final int COLOR_ROW_TEXT = 0xD8DCE3;
    /** 滚动条轨道色。 */
    public static final int COLOR_TRACK = 0x2E323C;
    /** 滚动条滑块色。 */
    public static final int COLOR_THUMB = 0x6B7484;

    /** 条目列表（外部可直接填充；setItems 会重置滚动）。 */
    private final List<String> items = new ArrayList<>();
    /** 当前滚动偏移（首个可见条目的索引）。 */
    private int scrollOffset;

    /**
     * 构造空列表。
     *
     * @param x 左上角 x
     * @param y 左上角 y
     * @param w 宽
     * @param h 高
     */
    public ScrollList(int x, int y, int w, int h) {
        super(x, y, w, h, "");
    }

    /**
     * 构造并填入初始条目。
     *
     * @param x        左上角 x
     * @param y        左上角 y
     * @param w        宽
     * @param h        高
     * @param initial  初始条目（null 允许）
     */
    public ScrollList(int x, int y, int w, int h, List<String> initial) {
        this(x, y, w, h);
        if (initial != null) {
            items.addAll(initial);
        }
    }

    /** 条目列表（可变引用，供数据源直接填充）。 */
    public List<String> items() {
        return items;
    }

    /** 整体替换条目并回到顶部。 */
    public void setItems(List<String> list) {
        items.clear();
        if (list != null) {
            items.addAll(list);
        }
        scrollOffset = 0;
    }

    /** 当前滚动偏移（首个可见条目索引）。 */
    public int scrollOffset() {
        return scrollOffset;
    }

    /** 可视行数（按高度与行高计算，至少 0）。 */
    public int visibleRows() {
        return Math.max(0, (h - PADDING * 2) / ROW_HEIGHT);
    }

    /** 最大滚动偏移（条目不足一屏时为 0）。 */
    public int maxScrollOffset() {
        return Math.max(0, items.size() - visibleRows());
    }

    /** 上滚一行（到顶不动）。 */
    public void scrollUp() {
        scrollBy(-1);
    }

    /** 下滚一行（到底不动）。 */
    public void scrollDown() {
        scrollBy(1);
    }

    /**
     * 按行滚动（负上正下，clamp 到 [0, maxScrollOffset]）。
     *
     * @param rows 行数增量
     */
    public void scrollBy(int rows) {
        int next = scrollOffset + rows;
        if (next < 0) {
            next = 0;
        }
        int max = maxScrollOffset();
        if (next > max) {
            next = max;
        }
        scrollOffset = next;
    }

    /** 回到顶部。 */
    public void scrollToTop() {
        scrollOffset = 0;
    }

    @Override
    public void render(GuiRenderer renderer) {
        renderer.fillRect(x, y, w, h, COLOR_BG);
        int rows = visibleRows();
        int textW = w - PADDING * 2 - 2;
        boolean scrollbar = items.size() > rows;
        if (scrollbar) {
            textW -= SCROLLBAR_WIDTH + 4;
        }
        for (int i = 0; i < rows; i++) {
            int idx = scrollOffset + i;
            if (idx >= items.size()) {
                break;
            }
            int rowY = y + PADDING + i * ROW_HEIGHT;
            if (idx % 2 == 1) {
                renderer.fillRect(x + 1, rowY, w - 2, ROW_HEIGHT, COLOR_ROW_ALT_BG);
            }
            String line = items.get(idx) == null ? "" : items.get(idx);
            renderer.drawText(x + PADDING + 2, rowY + ROW_HEIGHT - 3,
                    Button.clip(renderer, line, textW), COLOR_ROW_TEXT);
        }
        if (scrollbar && items.size() > 0) {
            drawScrollbar(renderer, rows);
        }
    }

    @Override
    public void onMouseScroll(int dy) {
        scrollBy(dy);
    }

    /** 右缘滚动条：轨道全高，滑块按可见比例定位。 */
    private void drawScrollbar(GuiRenderer renderer, int rows) {
        int trackX = x + w - SCROLLBAR_WIDTH - 1;
        int trackY = y + 1;
        int trackH = h - 2;
        renderer.fillRect(trackX, trackY, SCROLLBAR_WIDTH, trackH, COLOR_TRACK);
        int thumbH = Math.max(SCROLLBAR_WIDTH, trackH * rows / items.size());
        int max = maxScrollOffset();
        int travel = trackH - thumbH;
        int thumbY = trackY + (max <= 0 ? 0 : travel * scrollOffset / max);
        renderer.fillRect(trackX, thumbY, SCROLLBAR_WIDTH, thumbH, COLOR_THUMB);
    }
}
