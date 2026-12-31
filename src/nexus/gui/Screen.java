package nexus.gui;

import nexus.runtime.BehaviorProbe;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 屏幕容器：控件集合 + 全量渲染 + 输入分发。
 *
 * <p>渲染：{@link #renderAll(GuiRenderer)} 按添加顺序绘制每个可见控件。</p>
 *
 * <p>输入分发：{@link #onMouseClick(int, int)} 从后往前（后添加者视为上层）
 * 找到首个 hitTest 命中的控件，回调其 onMouseClick 并返回 true；全部未命中
 * 返回 false。{@link #onScroll(int)} 将滚轮增量转发给每个可见控件（坐标无关
 * 的转发语义——本容器不携带滚轮焦点概念）。</p>
 */
public class Screen {

    /** 控件列表（添加顺序即绘制顺序，逆序即命中优先级）。 */
    protected final List<Widget> widgets = new ArrayList<>();

    /** 构造空屏幕。 */
    public Screen() {
        BehaviorProbe.record("nexus.gui.Screen.<init>", "<init>()");
    }

    /** 控件只读快照。 */
    public List<Widget> widgets() {
        return Collections.unmodifiableList(widgets);
    }

    /**
     * 添加控件（返回该控件以便链式组装）。
     *
     * @param widget 控件（null 忽略）
     * @return 传入的控件（null 传入则返回 null）
     */
    public Widget addWidget(Widget widget) {
        if (widget != null) {
            widgets.add(widget);
        }
        return widget;
    }

    /** 移除全部控件。 */
    public void clearWidgets() {
        widgets.clear();
    }

    /**
     * 渲染全部可见控件。
     *
     * @param renderer 渲染器（须处于 begin/end 之间）
     */
    public void renderAll(GuiRenderer renderer) {
        for (Widget widget : widgets) {
            if (widget.visible) {
                widget.render(renderer);
            }
        }
    }

    /**
     * 鼠标点击分发：逆序找首个命中控件并回调其 onMouseClick。
     *
     * @param mx 点击 x
     * @param my 点击 y
     * @return 有控件命中并处理返回 true；否则 false
     */
    public boolean onMouseClick(int mx, int my) {
        for (int i = widgets.size() - 1; i >= 0; i--) {
            Widget widget = widgets.get(i);
            if (widget.hitTest(mx, my)) {
                widget.onMouseClick(mx, my);
                return true;
            }
        }
        return false;
    }

    /**
     * 滚轮分发：转发给每个可见控件（ScrollList 消费滚动，其余默认忽略）。
     *
     * @param dy 增量（正=下滚，负=上滚，行数语义）
     */
    public void onScroll(int dy) {
        for (Widget widget : widgets) {
            if (widget.visible) {
                widget.onMouseScroll(dy);
            }
        }
    }
}
