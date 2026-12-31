package nexus.gui;

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

import javax.imageio.ImageIO;

/**
 * 无头真实像素渲染器：BufferedImage + Graphics2D 实现 {@link GuiRenderer}。
 *
 * <p>无头安全边界：仅使用 BufferedImage/Graphics2D/Font/ImageIO 四类 AWT
 * 离屏设施，绝不触碰 Display/Frame/Toolkit 等需要 X11/Wayland 的组件——
 * 在 java.awt.headless=true 的纯服务器环境照常工作。字体用逻辑字体
 * SansSerif（JDK 内置，任何宿主均有映射，不依赖系统字体安装）。</p>
 *
 * <p>savePng 用 ImageIO.write 落盘 PNG（真实像素编码，可用 ImageIO 读回
 * 逐像素校验，供自测统计不同颜色数）。</p>
 */
public final class AwtGuiRenderer extends GuiRenderer {

    /** 帧背景色（深灰蓝，F3 菜单基调）。 */
    public static final int DEFAULT_BACKGROUND = 0x1E2026;

    private BufferedImage frame;
    private Graphics2D graphics;
    private final Font font;

    /** 构造渲染器；帧在 {@link #begin} 时分配。 */
    public AwtGuiRenderer() {
        this.font = new Font(Font.SANS_SERIF, Font.PLAIN, DEFAULT_FONT_SIZE);
    }

    @Override
    public void begin(int width, int height) {
        if (width <= 0 || height <= 0) {
            throw new IllegalArgumentException("frame size must be positive: "
                    + width + "x" + height);
        }
        frame = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        graphics = frame.createGraphics();
        graphics.setFont(font);
        graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING,
                RenderingHints.VALUE_ANTIALIAS_ON);
        graphics.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,
                RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        graphics.setColor(new Color(DEFAULT_BACKGROUND));
        graphics.fillRect(0, 0, width, height);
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
