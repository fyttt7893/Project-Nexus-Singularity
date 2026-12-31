package nexus.gui;

import nexus.runtime.BehaviorProbe;

/**
 * GUI 控件基类：几何（x/y/w/h）、可见性、标签与命中测试。
 *
 * <p>子类实现 {@link #render(GuiRenderer)} 完成自绘；{@link #hitTest} 提供
 * 矩形命中判定；{@link #onMouseClick}/{@link #onMouseScroll} 是
 * {@link Screen} 输入分发的默认空钩子（子类按需覆写）。</p>
 *
 * <p>坐标系与 {@link GuiRenderer} 一致：像素、原点左上、x 向右 y 向下；
 * 命中区间为左闭右开 [x, x+w) × [y, y+h)。</p>
 */
public abstract class Widget {

    /** 左上角 x（像素）。 */
    public int x;
    /** 左上角 y（像素）。 */
    public int y;
    /** 宽（像素，&gt;=0）。 */
    public int w;
    /** 高（像素，&gt;=0）。 */
    public int h;
    /** 是否可见（不可见则不渲染、不命中、不分发输入）。 */
    public boolean visible = true;
    /** 控件标签/文本。 */
    public String label;

    /**
     * 构造控件。
     *
     * @param x     左上角 x
     * @param y     左上角 y
     * @param w     宽
     * @param h     高
     * @param label 标签（可为 null，视为空串）
     */
    protected Widget(int x, int y, int w, int h, String label) {
        this.x = x;
        this.y = y;
        this.w = w;
        this.h = h;
        this.label = label == null ? "" : label;
    }

    /** 用渲染器绘制自身（Screen.renderAll 对每个可见控件调用）。 */
    public abstract void render(GuiRenderer renderer);

    /**
     * 命中测试：坐标 (mx,my) 是否落在控件矩形内；不可见控件永不命中。
     *
     * @param mx 鼠标 x
     * @param my 鼠标 y
     * @return 命中返回 true
     */
    public boolean hitTest(int mx, int my) {
        return visible && mx >= x && mx < x + w && my >= y && my < y + h;
    }

    /**
     * 点击分发钩子：Screen.onMouseClick 命中本控件后回调（携带命中坐标）。
     * 默认无操作；Button/CheckboxWidget/TabBar 等覆写实现交互。
     *
     * @param mx 命中点 x
     * @param my 命中点 y
     */
    public void onMouseClick(int mx, int my) {
        BehaviorProbe.record("nexus.gui.Widget.onMouseClick", "onMouseClick(int,int)");
    }

    /**
     * 滚轮分发钩子：Screen.onScroll 转发给本控件（dy&gt;0 下滚、dy&lt;0 上滚）。
     * 默认无操作；ScrollList 覆写实现滚动。
     *
     * @param dy 滚轮增量（行数语义，正=下滚）
     */
    public void onMouseScroll(int dy) {
        BehaviorProbe.record("nexus.gui.Widget.onMouseScroll", "onMouseScroll(int)");
    }
}
