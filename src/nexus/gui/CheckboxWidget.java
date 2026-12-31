package nexus.gui;

/**
 * 复选框：勾选框 + 标签文字 + 状态变化回调。
 *
 * <p>勾选指示用「内嵌实心方块」（12px 外框 + 6px 内芯）：纯矩形绘制即可
 * 无歧义表达开/关，不依赖任何特殊字形（对勾字符在极端精简字体环境下
 * 可能缺字形，故不使用）。</p>
 *
 * <p>状态变化经 {@link BooleanConsumer} 回调（JDK 无
 * java.util.function.BooleanConsumer，见该接口说明）；持久化由回调接线方
 * 负责（GuiNexusConfig 中接线到真实配置文件写入）。</p>
 */
public class CheckboxWidget extends Widget {

    /** 勾选框外框尺寸（像素）。 */
    public static final int BOX_SIZE = 12;
    /** 框内指示芯尺寸（像素）。 */
    public static final int CORE_SIZE = 6;
    /** 框-文字水平间距。 */
    public static final int TEXT_GAP = 6;
    /** 常态行高。 */
    public static final int ROW_HEIGHT = 18;

    /** 框底色。 */
    public static final int COLOR_BOX_BG = 0x24262E;
    /** 框边框色。 */
    public static final int COLOR_BOX_BORDER = 0x9AA3B0;
    /** 勾选指示芯颜色（高亮蓝）。 */
    public static final int COLOR_CORE = 0x7EC8E3;
    /** 标签文字颜色。 */
    public static final int COLOR_TEXT = 0xE8E8E8;

    /** 勾选状态。 */
    private boolean checked;
    /** 状态变化回调（可为 null：纯展示）。 */
    private final BooleanConsumer onChange;

    /**
     * 构造复选框。
     *
     * @param x         左上角 x
     * @param y         左上角 y
     * @param w         宽（含勾选框与标签）
     * @param h         高
     * @param label     标签文字
     * @param checked   初始勾选状态
     * @param onChange  状态变化回调（新状态为参数；null 允许）
     */
    public CheckboxWidget(int x, int y, int w, int h, String label,
            boolean checked, BooleanConsumer onChange) {
        super(x, y, w, h, label);
        this.checked = checked;
        this.onChange = onChange;
    }

    /** 当前勾选状态。 */
    public boolean checked() {
        return checked;
    }

    /**
     * 设置勾选状态并触发回调（回调异常不回滚状态）。
     *
     * @param checked 新状态
     */
    public void setChecked(boolean checked) {
        this.checked = checked;
        if (onChange != null) {
            onChange.accept(checked);
        }
    }

    @Override
    public void render(GuiRenderer renderer) {
        int boxY = y + Math.max(0, (h - BOX_SIZE) / 2);
        renderer.fillRect(x, boxY, BOX_SIZE, BOX_SIZE, COLOR_BOX_BG);
        renderer.drawBorder(x, boxY, BOX_SIZE, BOX_SIZE, COLOR_BOX_BORDER);
        if (checked) {
            int coreX = x + (BOX_SIZE - CORE_SIZE) / 2;
            int coreY = boxY + (BOX_SIZE - CORE_SIZE) / 2;
            renderer.fillRect(coreX, coreY, CORE_SIZE, CORE_SIZE, COLOR_CORE);
        }
        if (!label.isEmpty()) {
            String text = Button.clip(renderer, label, x + w - (x + BOX_SIZE + TEXT_GAP) - 2);
            renderer.drawText(x + BOX_SIZE + TEXT_GAP,
                    boxY + BOX_SIZE - renderer.fontHeight() / 4, text, COLOR_TEXT);
        }
    }

    @Override
    public void onMouseClick(int mx, int my) {
        setChecked(!checked);
    }
}
