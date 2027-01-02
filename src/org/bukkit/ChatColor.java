package org.bukkit;

/** 16 色 + 格式码（真实语义：toString 输出 §x 码）。 */
public enum ChatColor {

    BLACK('0'),
    DARK_BLUE('1'),
    DARK_GREEN('2'),
    DARK_AQUA('3'),
    DARK_RED('4'),
    DARK_PURPLE('5'),
    GOLD('6'),
    GRAY('7'),
    DARK_GRAY('8'),
    BLUE('9'),
    GREEN('a'),
    AQUA('b'),
    RED('c'),
    LIGHT_PURPLE('d'),
    YELLOW('e'),
    WHITE('f'),

    // 真实 Bukkit 常量名是 MAGIC('k', 0x10, true)（§k 混淆/乱码格式码）；OBFUSCATED 是本树
    // 早期起的同义别名，二者同值并存。Java 枚举体内不允许再声明一个本枚举类型的静态字段
    // （JLS 8.9.3），因此别名只能以独立常量形态落地——GETSTATIC ChatColor.MAGIC 必须
    // 命中真实枚举字段（EssentialsX onEnable 等插件的硬引用面）。
    MAGIC('k', true),
    OBFUSCATED('k', true),
    BOLD('l', true),
    STRIKETHROUGH('m', true),
    UNDERLINE('n', true),
    ITALIC('o', true),
    RESET('r');

    public static final char COLOR_CHAR = '\u00A7';

    private final char code;
    private final boolean isFormat;
    private final String toString;

    ChatColor(char code) {
        this(code, false);
    }

    ChatColor(char code, boolean isFormat) {
        this.code = code;
        this.isFormat = isFormat;
        this.toString = new String(new char[] {COLOR_CHAR, code});
    }

    public char getChar() {
        return code;
    }

    /** 真实 Bukkit 的 char->常量查找表（<clinit> 以 values() 建立）。 */
    private static final java.util.Map<Character, ChatColor> BY_CHAR = new java.util.HashMap<>();

    static {
        // MAGIC/OBFUSCATED 同码 'k'：声明序 MAGIC 在前 -> putIfAbsent 让真实 Bukkit 常量名胜出
        // （getByChar('k').name() 必须是 "MAGIC"，与真实服务器一致）。
        for (ChatColor colour : values()) {
            BY_CHAR.putIfAbsent(colour.code, colour);
        }
    }

    /**
     * 按格式码字符查常量；不存在返回 {@code null}（真实 Bukkit 契约，调用方普遍 ifnull 分支，
     * 如 EssentialsX {@code Settings._getOperatorColor}）。
     */
    public static ChatColor getByChar(char code) {
        return BY_CHAR.get(code);
    }

    /**
     * 取首字符查常量；空串抛 {@link IllegalArgumentException}（真实 Bukkit Preconditions 语义），
     * 不存在返回 {@code null}。SA-7.4：EssentialsX {@code Settings.reloadConfig} 的下一缺口
     * （{@code NoSuchMethodError: ChatColor.getByChar(String)}）。
     */
    public static ChatColor getByChar(String code) {
        if (code.length() == 0) {
            throw new IllegalArgumentException("String length must be > 0");
        }
        return BY_CHAR.get(code.charAt(0));
    }

    @Override
    public String toString() {
        return toString;
    }

    public boolean isFormat() {
        return isFormat;
    }

    public boolean isColor() {
        return !isFormat;
    }

    public static String stripColor(String input) {
        if (input == null) {
            return null;
        }
        return input.replaceAll("\u00A7[0-9A-Fa-fK-Ok-oRr]", "");
    }

    public static String translateAlternateColorCodes(char altColorChar, String textToTranslate) {
        if (textToTranslate == null) {
            return null;
        }
        return textToTranslate.replace(altColorChar, COLOR_CHAR);
    }
}
