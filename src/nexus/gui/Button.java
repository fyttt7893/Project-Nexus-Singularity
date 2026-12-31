package nexus.gui;

/**
 * 按钮：底色块 + 边框 + 居中文字。
 *
 * <p>交互：被 {@link Screen#onMouseClick} 命中后进入 {@link #pressed}
 * 状态、触发 {@code onClick}、随即退出按压态（瞬时按压语义——本 GUI 集
 * 无独立的鼠标释放事件，按压视觉由 {@link #setPressed} 供渲染态演示）。</p>
 */
public class Button extends Widget {

    /** 常规底色（暗蓝灰）。 */
    public static final int COLOR_BG = 0x3A3F4A;
    /** 按压底色（亮一档，按压反馈）。 */
    public static final int COLOR_BG_PRESSED = 0x5A6274;
    /** 边框色。 */
    public static final int COLOR_BORDER = 0x9AA3B0;
    /** 文本色。 */
    public static final int COLOR_TEXT = 0xF0F0F0;

    /** 按压状态（true = 视觉下沉）。 */
    private boolean pressed;
    /** 点击动作（可为 null：纯展示按钮）。 */
    private final Runnable onClick;

    /**
     * 构造按钮。
     *
     * @param x       左上角 x
     * @param y       左上角 y
     * @param w       宽
     * @param h       高
     * @param label   按钮文字
     * @param onClick 点击回调（null 允许）
     */
    public Button(int x, int y, int w, int h, String label, Runnable onClick) {
        super(x, y, w, h, label);
        this.onClick = onClick;
    }

    /** 当前按压状态。 */
    public boolean pressed() {
        return pressed;
    }

    /** 设置按压状态（渲染演示/外部驱动用）。 */
    public void setPressed(boolean pressed) {
        this.pressed = pressed;
    }

    @Override
    public void render(GuiRenderer renderer) {
        renderer.fillRect(x, y, w, h, pressed ? COLOR_BG_PRESSED : COLOR_BG);
        renderer.drawBorder(x, y, w, h, COLOR_BORDER);
        if (label.isEmpty()) {
            return;
        }
        String text = clip(renderer, label, w - 8);
        int tx = x + Math.max(2, (w - renderer.textWidth(text)) / 2);
        // 基线近似垂直居中：中心点下移约 1/4 行高（视觉补偿下行字母）
        int ty = y + h / 2 + renderer.fontHeight() / 4;
        renderer.drawText(tx, ty, text, COLOR_TEXT);
    }

    @Override
    public void onMouseClick(int mx, int my) {
        pressed = true;
        try {
            if (onClick != null) {
                onClick.run();
            }
        } finally {
            pressed = false;
        }
    }

    /** 文本超宽时截断加省略号（按钮内保持完整观感）。 */
    static String clip(GuiRenderer renderer, String text, int maxWidth) {
        if (maxWidth <= 4 || renderer.textWidth(text) <= maxWidth) {
            return text;
        }
        String ellipsis = "…";
        String head = text;
        while (head.length() > 1 && renderer.textWidth(head + ellipsis) > maxWidth) {
            head = head.substring(0, head.length() - 1);
        }
        return head + ellipsis;
    }
}
