import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Frame;
import java.awt.Graphics;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.Toolkit;
import java.awt.event.WindowEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

/**
 * NexusLoader R1-2（SA-1.2）：真实截图工具（无包名单文件）。
 *
 * <p>用途：dual_end_test_runner.sh GUI 段在虚拟显示（Xvfb 1024x768x24）下
 * 对被测 GUI 验证 JVM 进行真实像素级截图——scrot / xwd 均不可用环境下的兜底通道
 * （Java AWT Robot）。截图进程必须与被测 JVM 运行在同一 DISPLAY 下（由显示
 * 包装层包裹的内嵌脚本继承 DISPLAY 环境变量执行）。</p>
 *
 * <p>用法：java -Djava.awt.headless=false -cp /tmp/r1a2 ScreenCapture [输出路径]
 * （缺省 /tmp/nexus_screen.png）。成功打印
 * {@code [NEXUS-SCREENSHOT] saved <path> <bytes字节数>} 并退出 0；任何失败
 * （HeadlessException / AWTException / IOException / 无 DISPLAY 的 AWTError /
 * 缺 libXtst 的 UnsatisfiedLinkError 等）打印
 * {@code [NEXUS-SCREENSHOT] FAILED: <原因>} 并退出 2。</p>
 *
 * <p>同类文件附带 {@link DisplayProbe}：Xvfb 显示活跃性探针窗口（纯 AWT 桩，
 * 非游戏 GUI）。被测 GUI 验证 JVM（ClientHarness --verify-gui）运行在桩
 * TitleScreen 上、本身无任何真实像素输出；纯黑裸 Xvfb 根窗口截图实测仅约
 * 2.4KB，不足以构成真实渲染证据。探针窗口令截图包含真实 Java2D 渲染像素
 * （渐变 + 文本 + 图形），证明「显示服务器 -> AWT/Java2D 渲染 -> Robot 捕获
 * -> PNG 编码」全链路真实工作。探针与被测 JVM 同 DISPLAY 并行运行，截图后由
 * 内嵌脚本清理（探针另有 300s 自退出兜底，绝无残留进程）。</p>
 */
public final class ScreenCapture {

    private ScreenCapture() {
    }

    public static void main(String[] args) {
        String out = args.length > 0 ? args[0] : "/tmp/nexus_screen.png";
        try {
            if (GraphicsEnvironment.isHeadless()) {
                System.out.println("[NEXUS-SCREENSHOT] FAILED: headless environment"
                        + " (GraphicsEnvironment.isHeadless()=true;"
                        + " run under Xvfb/xvfb-run with -Djava.awt.headless=false)");
                System.exit(2);
            }
            Dimension size = Toolkit.getDefaultToolkit().getScreenSize();
            BufferedImage image = new Robot()
                    .createScreenCapture(new Rectangle(size.width, size.height));
            File target = new File(out).getAbsoluteFile();
            File parent = target.getParentFile();
            if (parent != null && !parent.isDirectory()) {
                parent.mkdirs();
            }
            if (!ImageIO.write(image, "png", target)) {
                System.out.println("[NEXUS-SCREENSHOT] FAILED: no PNG writer"
                        + " accepted the captured image (" + size.width + "x" + size.height + ")");
                System.exit(2);
            }
            System.out.println("[NEXUS-SCREENSHOT] saved " + target + " " + target.length());
            System.exit(0);
        } catch (Throwable t) {
            // HeadlessException / AWTException / IOException / SecurityException /
            // 无 DISPLAY 时的 AWTError / 缺 libXtst 的 UnsatisfiedLinkError 等
            // 一律走 FAILED 路径（退出码 2，原因完整打印）
            System.out.println("[NEXUS-SCREENSHOT] FAILED: " + t);
            System.exit(2);
        }
    }
}

/**
 * R1-2：Xvfb 显示活跃性探针（纯 AWT 桩窗口，非游戏）。
 *
 * <p>用法：java -Djava.awt.headless=false -cp /tmp/r1a2 DisplayProbe
 * （需 DISPLAY 指向被测虚拟显示）。绘制内容丰富的 Java2D 画面（色带渐变 +
 * 边框 + 标识文本），显示后保持存活等待截图，由内嵌脚本的 trap 清理；
 * 最长自存活 300s 后自行退出（幂等兜底，绝不遗留进程）。</p>
 */
class DisplayProbe extends Frame {
    private static final long serialVersionUID = 2026010101L;
    private static final long MAX_LIFETIME_MS = 300_000L;

    DisplayProbe() {
        super("NexusLoader dual-end GUI verify - Xvfb display probe (R1-2)");
        setUndecorated(true);
        setSize(1000, 740);
        setLocation(12, 14);
    }

    @Override
    public void paint(Graphics g) {
        // 32 级横向色带渐变（确保 PNG 含不可压缩的真实渲染像素，杜绝纯色小文件）
        for (int i = 0; i < 32; i++) {
            int r = 8 * i;
            int gg = 255 - 8 * i;
            int b = (i * 37) % 256;
            g.setColor(new Color(r, gg, b));
            g.fillRect(i * 31, 0, 31, 740);
        }
        g.setColor(Color.WHITE);
        g.fillRect(40, 40, 920, 120);
        g.setColor(Color.BLACK);
        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 20));
        g.drawString("NexusLoader dual-end GUI verify - display probe (R1-2)", 60, 90);
        g.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 14));
        g.drawString("real Xvfb display + Java2D render + AWT Robot capture chain", 60, 130);
        g.setColor(Color.GREEN);
        g.fillRect(60, 200, 300, 120);
        g.setColor(Color.RED);
        g.fillRect(640, 200, 300, 120);
        g.setColor(Color.BLUE);
        g.fillOval(350, 350, 300, 300);
    }

    public static void main(String[] args) throws Exception {
        if (GraphicsEnvironment.isHeadless()) {
            System.out.println("[NEXUS-DISPLAY-PROBE] FAILED: headless environment");
            System.exit(2);
        }
        DisplayProbe probe = new DisplayProbe();
        probe.setVisible(true);
        System.out.println("[NEXUS-DISPLAY-PROBE] visible on DISPLAY="
                + System.getenv("DISPLAY"));
        long deadline = System.currentTimeMillis() + MAX_LIFETIME_MS;
        while (System.currentTimeMillis() < deadline) {
            Thread.sleep(500);
            probe.repaint();
        }
        probe.dispatchEvent(new WindowEvent(probe, WindowEvent.WINDOW_CLOSING));
        probe.dispose();
        System.exit(0);
    }
}
