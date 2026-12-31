package nexus.gui;

import nexus.runtime.BehaviorProbe;

import java.nio.file.Path;

/**
 * 抽象 GUI 渲染器：F3 模组菜单的绘制后端契约。
 *
 * <p>设计目标：无头服务器环境（java.awt.headless）下可用的最小二维绘制面。
 * 坐标系为像素、原点左上、x 向右 y 向下。颜色统一为 24 位 0xRRGGBB 整数
 * （高 8 位忽略，实现方按不透明处理）。</p>
 *
 * <p>生命周期：{@code begin(w,h) -> [fillRect/drawText/drawBorder ...]* -> end()
 * -> savePng(path)}。begin 分配帧缓冲，end 释放绘图上下文，savePng 将最近一次
 * end 后的帧落盘为 PNG（可多次调用落盘同一帧）。</p>
 *
 * <p>本抽象不触碰任何 net.minecraft 类，故内核/无头环境均可挂接真实像素
 * 渲染（{@link AwtGuiRenderer}）验证界面真实观感。</p>
 */
public abstract class GuiRenderer {

    /** 默认正文字号（逻辑字体，12px）。 */
    public static final int DEFAULT_FONT_SIZE = 12;

    /** 构造子类实例时无需参数；帧在 begin 时分配。 */
    protected GuiRenderer() {
        BehaviorProbe.record("nexus.gui.GuiRenderer.<init>", "<init>()");
    }

    /**
     * 开始一帧：分配宽 {@code width} 高 {@code height} 的帧缓冲并清屏为默认底色。
     *
     * @param width  帧宽（像素，&gt;0）
     * @param height 帧高（像素，&gt;0）
     */
    public abstract void begin(int width, int height);

    /**
     * 填充矩形（含 x/y 起点像素，不含 x+w/y+h 终点像素）。
     *
     * @param x     左上角 x
     * @param y     左上角 y
     * @param width 宽（&gt;=0；0 为无操作）
     * @param height 高（&gt;=0；0 为无操作）
     * @param rgb   24 位颜色 0xRRGGBB
     */
    public abstract void fillRect(int x, int y, int width, int height, int rgb);

    /**
     * 绘制文本。{@code y} 为文字基线（baseline）纵坐标，与 java.awt.Graphics2D
     * 的 drawString 语义一致。
     *
     * @param x    基线起点 x
     * @param y    基线 y
     * @param text 文本（null 视为空串）
     * @param rgb  24 位颜色 0xRRGGBB
     */
    public abstract void drawText(int x, int y, String text, int rgb);

    /**
     * 绘制 1px 矩形边框：沿 (x,y,w,h) 矩形外缘内侧描一圈。
     *
     * @param x      左上角 x
     * @param y      左上角 y
     * @param width  宽（&gt;=2 才可见）
     * @param height 高（&gt;=2 才可见）
     * @param rgb    24 位颜色 0xRRGGBB
     */
    public abstract void drawBorder(int x, int y, int width, int height, int rgb);

    /**
     * 结束一帧：释放绘图上下文。帧内容保留至下一次 begin，供 savePng 落盘。
     */
    public abstract void end();

    /**
     * 将最近一帧写入 PNG 文件（父目录不存在则自动创建）。
     *
     * @param target 目标文件路径（非 null）
     * @throws IllegalStateException    begin/end 顺序错误或无帧可写
     * @throws UncheckedIOException     底层写入失败（包装真实 IOException）
     */
    public abstract void savePng(Path target);

    /**
     * 当前字体行高（ascent+descent+leading，像素）。必须在 begin 与 end 之间调用。
     *
     * @return 行高像素值
     * @throws IllegalStateException 未处于一帧内
     */
    public abstract int fontHeight();

    /**
     * 测量文本宽度（像素）。必须在 begin 与 end 之间调用。
     *
     * @param text 待测文本（null 视为空串）
     * @return 宽度像素值
     * @throws IllegalStateException 未处于一帧内
     */
    public abstract int textWidth(String text);
}
