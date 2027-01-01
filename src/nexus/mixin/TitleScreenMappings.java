package nexus.mixin;

import java.io.InputStream;
import java.util.Properties;

/**
 * V9.5：内嵌混淆映射（nexus/obf/titlescreen.properties）的统一读取面。
 *
 * 键形如 {@code <version>.<key>}（target/init/button/onPress/component/renderable/
 * add/literal/narration/narrationField），来源为五宿主 Mojang client mappings
 * 摘要。Mixin 选择（TitleScreenConfigPlugin）与按钮创建（TitleScreenHook）
 * 共用本类，避免各自解析产生漂移。
 */
public final class TitleScreenMappings {

    private static final Properties MAPPINGS = load();

    private TitleScreenMappings() {
    }

    private static Properties load() {
        Properties p = new Properties();
        try (InputStream in = TitleScreenMappings.class
                .getResourceAsStream("/nexus/obf/titlescreen.properties")) {
            if (in != null) {
                p.load(in);
            }
        } catch (Exception ignored) {
            // 无映射：mixin 门控回退 mojmap 路径，钩子回退 marker-only
        }
        return p;
    }

    /** 读取 {@code <version>.<key>}；不存在返回 null。 */
    public static String get(String version, String key) {
        if (version == null || key == null) {
            return null;
        }
        return MAPPINGS.getProperty(version + "." + key);
    }

    /** 当前宿主版本的 obf TitleScreen 类名。 */
    public static String target(String version) {
        return get(version, "target");
    }

    /** 当前宿主版本的 obf init() 方法名。 */
    public static String init(String version) {
        return get(version, "init");
    }

    /** 已内嵌映射的宿主版本集合（调试/断言用）。 */
    public static java.util.Set<String> knownVersions() {
        java.util.Set<String> out = new java.util.TreeSet<>();
        for (String k : MAPPINGS.stringPropertyNames()) {
            int dot = k.indexOf('.');
            if (dot > 0) {
                out.add(k.substring(0, dot));
            }
        }
        return out;
    }
}
