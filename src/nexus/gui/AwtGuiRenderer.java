package nexus.gui;

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.GraphicsDevice;
import java.awt.GraphicsEnvironment;
import java.awt.HeadlessException;
import java.awt.RenderingHints;
import java.awt.Toolkit;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

import javax.imageio.ImageIO;

/**
 * 无头真实像素渲染器：BufferedImage + Graphics2D 实现 {@link GuiRenderer}。
 *
 * <p>无头安全边界：像素路径仅使用 BufferedImage/Graphics2D/Font/ImageIO 四类 AWT
 * 离屏设施，绘制本身绝不触碰 Display/Frame/Toolkit 等需要 X11/Wayland 的组件——
 * 在 java.awt.headless=true 的纯服务器环境照常工作。字体用逻辑字体
 * SansSerif（JDK 内置，任何宿主均有映射，不依赖系统字体安装）。</p>
 *
 * <p><b>真实窗口桥（V9.7 截图链）</b>：{@link #isDisplayAvailable()} 是唯一触碰
 * 显示环境的方法——纯探测、绝不抛异常：headless 或 {@link HeadlessException}
 * 时打印 {@code GUI-CONFIG-AWT: DEGRADED ...} 降级行并返回 false，由调用方
 * （GuiNexusConfig 截图链入口）退回离屏渲染；在 {@code java.awt.headless=false}
 * + Xvfb 下返回 true，调用方据此创建真实 Frame，并通过 {@link #begin(int, int, double)}
 * 的高分辨率帧（{@link #frameImage()}）把本渲染器绘制的控件真实贴到窗口上。</p>
 *
 * <p>savePng 用 ImageIO.write 落盘 PNG（真实像素编码，可用 ImageIO 读回
 * 逐像素校验，供自测统计不同颜色数）。</p>
 */
public final class AwtGuiRenderer extends GuiRenderer {

    /** 帧背景色（深灰蓝，F3 菜单基调）。 */
    public static final int DEFAULT_BACKGROUND = 0x1E2026;

    /** 无缩放帧（{@link #begin(int, int)} 的等价缩放）。 */
    private static final double SCALE_1X = 1.0;
    /** 缩放上限（防御异常参数；1024x768 窗口展示 480x300 界面实际使用 2x）。 */
    private static final double MAX_SCALE = 8.0;

    private BufferedImage frame;
    private Graphics2D graphics;
    private final Font font;

    /** 构造渲染器；帧在 {@link #begin} 时分配。 */
    public AwtGuiRenderer() {
        this.font = new Font(Font.SANS_SERIF, Font.PLAIN, DEFAULT_FONT_SIZE);
    }

    @Override
    public void begin(int width, int height) {
        begin(width, height, SCALE_1X);
    }

    /**
     * 开始一帧（带缩放）：帧缓冲为 {@code width*scale × height*scale} 像素，但绘图
     * 坐标系保持 {@code width × height}（Graphics2D.scale），因此控件几何不变而文字
     * 按 scale 倍原生栅格化——真实窗口（1024x768）展示 480x300 界面时用 2x 得到
     * 清晰帧。{@link #fontHeight()}/{@link #textWidth(String)} 返回用户空间（未缩放）
     * 像素，与控件坐标系一致。
     *
     * @param width  界面逻辑宽（像素，&gt;0）
     * @param height 界面逻辑高（像素，&gt;0）
     * @param scale  缩放倍率（[1, 8]）
     * @throws IllegalArgumentException 尺寸非正或缩放越界
     */
    public void begin(int width, int height, double scale) {
        if (width <= 0 || height <= 0) {
            throw new IllegalArgumentException("frame size must be positive: "
                    + width + "x" + height);
        }
        if (!(scale >= SCALE_1X) || scale > MAX_SCALE) {
            throw new IllegalArgumentException("scale must be within [1, " + MAX_SCALE
                    + "]: " + scale);
        }
        int frameWidth = (int) Math.round(width * scale);
        int frameHeight = (int) Math.round(height * scale);
        frame = new BufferedImage(frameWidth, frameHeight, BufferedImage.TYPE_INT_RGB);
        graphics = frame.createGraphics();
        graphics.setFont(font);
        if (scale != SCALE_1X) {
            graphics.scale(scale, scale);
        }
        graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING,
                RenderingHints.VALUE_ANTIALIAS_ON);
        graphics.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,
                RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        graphics.setColor(new Color(DEFAULT_BACKGROUND));
        graphics.fillRect(0, 0, width, height);
    }

    /**
     * 无头判定（纯查询、绝不抛异常）：JVM {@code java.awt.headless} 状态。
     * DISPLAY 未设（Linux 默认推断）或显式 {@code -Djava.awt.headless=true} 为 true；
     * Xvfb + DISPLAY 下为 false。
     *
     * @return true 表示本进程无显示环境（只能离屏渲染）
     */
    public static boolean isHeadless() {
        try {
            return GraphicsEnvironment.isHeadless();
        } catch (Throwable t) {
            return true;
        }
    }

    /**
     * 真实显示可用性探测（截图链入口的唯一显示环境触碰点）：非 headless、AWT 本地库
     * 可加载（XAWT 需 libXtst/libXi 等系统库）、能连上 DISPLAY 并取得至少一个屏幕设备。
     * 任何不可用情形（headless / HeadlessException / UnsatisfiedLinkError / 连不上 X server）
     * 打印 {@code GUI-CONFIG-AWT: DEGRADED ...} 降级行并返回 false——绝不抛异常，
     * 由调用方退回离屏渲染。
     *
     * @return true 表示可以创建真实 Frame（Xvfb/Wayland/X11 均可）
     */
    public static boolean isDisplayAvailable() {
        if (isHeadless()) {
            System.out.println("GUI-CONFIG-AWT: DEGRADED headless=true (java.awt.headless="
                    + System.getProperty("java.awt.headless") + ", DISPLAY="
                    + System.getenv("DISPLAY") + ") -- offscreen render only;"
                    + " rerun with DISPLAY=<Xvfb> -Djava.awt.headless=false for a real window");
            return false;
        }
        try {
            // Toolkit 加载 = 真正连上 X server + 装载 XAWT 本地库（libXtst 缺失在此暴露）
            Toolkit.getDefaultToolkit();
            GraphicsDevice[] devices = GraphicsEnvironment
                    .getLocalGraphicsEnvironment().getScreenDevices();
            if (devices == null || devices.length == 0) {
                System.out.println("GUI-CONFIG-AWT: DEGRADED no screen devices (DISPLAY="
                        + System.getenv("DISPLAY") + ") -- offscreen render only");
                return false;
            }
            return true;
        } catch (HeadlessException e) {
            System.out.println("GUI-CONFIG-AWT: DEGRADED HeadlessException: " + e.getMessage()
                    + " (DISPLAY=" + System.getenv("DISPLAY")
                    + ") -- offscreen render only");
            return false;
        } catch (UnsatisfiedLinkError e) {
            System.out.println("GUI-CONFIG-AWT: DEGRADED AWT native libraries unavailable: "
                    + e.getMessage() + " (DISPLAY=" + System.getenv("DISPLAY")
                    + "; install libxtst6/libxi6 or fix LD_LIBRARY_PATH) -- offscreen render only");
            return false;
        } catch (Throwable t) {
            System.out.println("GUI-CONFIG-AWT: DEGRADED " + t.getClass().getSimpleName()
                    + ": " + t.getMessage() + " (DISPLAY=" + System.getenv("DISPLAY")
                    + ") -- offscreen render only");
            return false;
        }
    }

    @Override
    public void fillRect(int x, int y, int width, int height, int rgb) {
        requireFrame("fillRect");
        if (width <= 0 || height <= 0) {
            return;
        }
        graphics.setColor(new Color(rgb & 0xFFFFFF));
        graphics.fillRect(x, y, width, height);
    }

    @Override
    public void drawText(int x, int y, String text, int rgb) {
        requireFrame("drawText");
        if (text == null || text.isEmpty()) {
            return;
        }
        graphics.setColor(new Color(rgb & 0xFFFFFF));
        graphics.drawString(text, x, y);
    }

    @Override
    public void drawBorder(int x, int y, int width, int height, int rgb) {
        requireFrame("drawBorder");
        if (width < 2 || height < 2) {
            return;
        }
        graphics.setColor(new Color(rgb & 0xFFFFFF));
        graphics.drawRect(x, y, width - 1, height - 1);
    }

    @Override
    public void end() {
        requireFrame("end");
        graphics.dispose();
        graphics = null;
    }

    @Override
    public void savePng(Path target) {
        if (frame == null) {
            throw new IllegalStateException("no frame to save (begin first)");
        }
        try {
            if (target.getParent() != null) {
                Files.createDirectories(target.getParent());
            }
            if (!ImageIO.write(frame, "png", target.toFile())) {
                throw new IOException("no PNG writer accepted the frame");
            }
        } catch (IOException e) {
            throw new UncheckedIOException("savePng failed: " + target, e);
        }
    }

    @Override
    public int fontHeight() {
        requireFrame("fontHeight");
        return graphics.getFontMetrics().getHeight();
    }

    @Override
    public int textWidth(String text) {
        requireFrame("textWidth");
        if (text == null || text.isEmpty()) {
            return 0;
        }
        return graphics.getFontMetrics().stringWidth(text);
    }

    /** 最近一帧图像（真实窗口 Canvas 显示用；无帧返回 null；调用方不得修改）。 */
    public BufferedImage frameImage() {
        return frame;
    }

    /** 最近一帧宽度（无帧返回 0）。 */
    public int frameWidth() {
        return frame == null ? 0 : frame.getWidth();
    }

    /** 最近一帧高度（无帧返回 0）。 */
    public int frameHeight() {
        return frame == null ? 0 : frame.getHeight();
    }

    private void requireFrame(String op) {
        if (graphics == null) {
            throw new IllegalStateException(op + " outside begin/end");
        }
    }
}
