package nexus.gui;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.IntConsumer;

/**
 * 标签栏：横向标签列表 + 选中高亮 + 点击切换回调。
 *
 * <p>渲染：均分宽度单元；选中标签亮底白字并在底部画强调条（accent bar），
 * 未选中标签暗底灰字。点击（经 {@link Screen#onMouseClick} 命中后）按
 * x 坐标换算目标标签并切换，经 {@code IntConsumer} 回调新索引。</p>
 */
public class TabBar extends Widget {

    /** 未选中标签底色。 */
    public static final int COLOR_BG = 0x24262E;
    /** 选中标签底色。 */
    public static final int COLOR_BG_SELECTED = 0x3A4150;
    /** 未选中文字色。 */
    public static final int COLOR_TEXT = 0xB8BFC9;
    /** 选中文字色。 */
    public static final int COLOR_TEXT_SELECTED = 0xFFFFFF;
    /** 选中底部强调条颜色。 */
    public static final int COLOR_ACCENT = 0x7EC8E3;
    /** 强调条厚度（像素）。 */
    public static final int ACCENT_HEIGHT = 2;
    /** 标签内左右留白。 */
    public static final int CELL_PADDING = 6;

    private final List<String> tabs;
    /** 当前选中标签索引（0 起，clamp 到 [0, size-1]）。 */
    private int selectedIndex;
    /** 切换回调（参数 = 新索引；可为 null）。 */
    private final IntConsumer onSelect;

    /**
     * 构造标签栏。
     *
     * @param x          左上角 x
     * @param y          左上角 y
     * @param w          总宽
     * @param h          高
     * @param tabs        标签文本列表（至少 1 项；空列表防御为 ["Tab"]）
     * @param initial    初始选中索引（越界自动 clamp）
     * @param onSelect    切换回调（null 允许）
     */
    public TabBar(int x, int y, int w, int h, List<String> tabs, int initial,
            IntConsumer onSelect) {
        super(x, y, w, h, "");
        this.tabs = new ArrayList<>(tabs == null || tabs.isEmpty()
                ? Collections.singletonList("Tab") : tabs);
        this.selectedIndex = clamp(initial);
        this.onSelect = onSelect;
    }

    /** 标签文本快照。 */
    public List<String> tabs() {
        return Collections.unmodifiableList(tabs);
    }

    /** 当前选中索引。 */
    public int selectedIndex() {
        return selectedIndex;
    }

    /** 当前选中标签文本。 */
    public String selectedTab() {
        return tabs.get(selectedIndex);
    }

    /**
     * 程序化切换标签（GuiNexusConfig.renderEachTab 逐页渲染用）：
     * 更新索引并触发回调（与点击路径同一条回调链）。
     *
     * @param index 目标索引（越界自动 clamp）
     */
    public void select(int index) {
        int next = clamp(index);
        if (next == selectedIndex) {
            return;
        }
        selectedIndex = next;
        fireSelect();
    }

    @Override
    public void render(GuiRenderer renderer) {
        int count = tabs.size();
        int cellW = w / count;
        for (int i = 0; i < count; i++) {
            int cx = x + i * cellW;
            boolean selected = i == selectedIndex;
            renderer.fillRect(cx, y, cellW, h, selected ? COLOR_BG_SELECTED : COLOR_BG);
            if (selected) {
                renderer.fillRect(cx, y + h - ACCENT_HEIGHT, cellW, ACCENT_HEIGHT, COLOR_ACCENT);
            }
            String text = Button.clip(renderer, tabs.get(i), cellW - CELL_PADDING * 2);
            int tx = cx + Math.max(CELL_PADDING, (cellW - renderer.textWidth(text)) / 2);
            int ty = y + h / 2 + renderer.fontHeight() / 4;
            renderer.drawText(tx, ty, text,
                    selected ? COLOR_TEXT_SELECTED : COLOR_TEXT);
            if (i > 0) {
                renderer.fillRect(cx, y + 3, 1, h - 3 - ACCENT_HEIGHT, 0x3A3D46);
            }
        }
        // 末尾零头补齐（整除余数区域归最后一个标签）
        int remainder = w - cellW * count;
        if (remainder > 0) {
            renderer.fillRect(x + cellW * count, y, remainder, h,
                    selectedIndex == count - 1 ? COLOR_BG_SELECTED : COLOR_BG);
        }
    }

    @Override
    public void onMouseClick(int mx, int my) {
        int count = tabs.size();
        int cellW = Math.max(1, w / count);
        int rel = mx - x;
        if (rel < 0 || rel >= w) {
            return;
        }
        int index = Math.min(count - 1, rel / cellW);
        select(index);
    }

    private void fireSelect() {
        if (onSelect != null) {
            onSelect.accept(selectedIndex);
        }
    }

    private int clamp(int index) {
        if (index < 0) {
            return 0;
        }
        return Math.min(index, tabs.size() - 1);
    }
}
