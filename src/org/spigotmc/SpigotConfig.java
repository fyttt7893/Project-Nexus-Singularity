// R4-4 缺口补全（R3-8 扫描 REQUEST 落地）：org.spigotmc.SpigotConfig
// 引用面：worldedit-bukkit×3（22 refs；成员级：getstatic config:YamlConfiguration）。
package org.spigotmc;

import nexus.runtime.BehaviorProbe;

/**
 * Spigot 服务端配置面。真实 API 的核心静态字段 config（worldedit 22 处 getstatic
 * 读取）按真实类型落位；init(File) 承载初始化留痕。
 */
public class SpigotConfig {

    /** Spigot 主配置（真实类型 YamlConfiguration；跨包可读——public 落位）。 */
    public static org.bukkit.configuration.file.YamlConfiguration config;

    private static int __nexus_version;

    public static void init(java.io.File configFile) {
        BehaviorProbe.record("org.spigotmc.SpigotConfig.init", "init(File)");
        config = new org.bukkit.configuration.file.YamlConfiguration();
    }

    /** 配置版本号（真实逻辑：静态状态回读）。 */
    public static int getVersion() {
        BehaviorProbe.record("org.spigotmc.SpigotConfig.getVersion", "getVersion()");
        return __nexus_version;
    }

    /** 布尔配置读取（真实语义：缺省透传——未持久化配置面按默认值返回）。 */
    public static boolean getBoolean(java.lang.String path, boolean def) {
        BehaviorProbe.record("org.spigotmc.SpigotConfig.getBoolean", "getBoolean(String,boolean)");
        return def;
    }

    public static int getInt(java.lang.String path, int def) {
        BehaviorProbe.record("org.spigotmc.SpigotConfig.getInt", "getInt(String,int)");
        return def;
    }

    public static java.lang.String getString(java.lang.String path, java.lang.String def) {
        BehaviorProbe.record("org.spigotmc.SpigotConfig.getString", "getString(String,String)");
        return def;
    }
}
