package nexus.mixin;

import java.io.InputStream;
import java.util.Properties;

/**
 * V9.5：DedicatedServer 混淆映射（nexus/obf/dedicatedserver.properties）统一读取面。
 * 目标类名（zg/acx/ama/apn/aoc）来自五宿主 Mojang server mappings 摘要；
 * 与 TitleScreenMappings 同构，供 MixinSupport 白名单注册与插件门控使用。
 */
public final class DedicatedServerMappings {

    private static final Properties MAPPINGS = load();

    private DedicatedServerMappings() {
    }

    private static Properties load() {
        Properties p = new Properties();
        try (InputStream in = DedicatedServerMappings.class
                .getResourceAsStream("/nexus/obf/dedicatedserver.properties")) {
            if (in != null) {
                p.load(in);
            }
        } catch (Exception ignored) {
            // 无映射：版本化 mixin 不生效，mojmap 侧由 presence 配置兜底
        }
        return p;
    }

    public static String get(String version, String key) {
        if (version == null || key == null) {
            return null;
        }
        return MAPPINGS.getProperty(version + "." + key);
    }

    public static String target(String version) {
        return get(version, "target");
    }

    public static String init(String version) {
        return get(version, "init");
    }
}
