package org.bukkit.plugin;
import nexus.runtime.BehaviorProbe;

import java.io.File;
import java.io.InputStream;

import org.bukkit.Server;
import org.bukkit.command.TabExecutor;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.generator.ChunkGenerator;

/**
 * Bukkit 插件接口（真实签名）。
 *
 * <p>SA-4.7 签名审计（对齐 Bukkit/Paper 1.20.1，语料交叉验证：data/component_pool 全 66 jar
 * 的 ASM 常量池引用面 + EssentialsX-2.20.1 / CoreProtect-CE-25.0 / LuckPerms-Bukkit-5.5.95
 * 字节码）：
 * <ul>
 *   <li>真实 Bukkit：{@code interface Plugin extends TabExecutor}（TabExecutor 自带
 *       onCommand/onTabComplete 双抽象方法）——原桩只 extends CommandExecutor 并自行重复声明
 *       onTabComplete，成员面等价但继承形状不真实，已对齐。</li>
 *   <li>新增 {@link #getComponentLogger()}（Paper 1.20.1 真实 default 面；EssentialsX-2.20.1
 *       以 invokeinterface 调用，缺失 = NoSuchMethodError）。</li>
 *   <li>新增 {@link #getDefaultWorldGenerator(String, String)}（Bukkit 真实 default 面，
 *       ultiverse-core-5.9.0 以 invokeinterface 调用；真实语义恒 null）。</li>
 *   <li>其余成员（getServer/getDataFolder/getDescription/getConfig/saveConfig/
 *       saveDefaultConfig/saveResource/getResource/isEnabled/onLoad/onEnable/onDisable/
 *       isNaggable/setNaggable/getName/getLogger）签名与 1.20.1 一致，保留原行为级实现。</li>
 * </ul>
 */
public interface Plugin extends TabExecutor {

    /** v4：LuckPerms 真实调用形态（NoSuchMethodError 修复，Round 1 热修复 #30）。 */
    Server getServer();

    File getDataFolder();

    PluginDescriptionFile getDescription();

    FileConfiguration getConfig();

    void saveConfig();

    void saveDefaultConfig();

    /** 真实 Bukkit 契约：resourcePath 为 null/空 → IllegalArgumentException（运行时由实现抛出）。 */
    void saveResource(String resourcePath, boolean replace);

    InputStream getResource(String filename);

    boolean isEnabled();

    void onDisable();

    void onLoad();

    void onEnable();

    boolean isNaggable();

    void setNaggable(boolean canNag);

    String getName();

    /** V9.2：WorldEdit ClassSourceValidator 真实调用（Plugin.getLogger 缺失根因）。 */
    default java.util.logging.Logger getLogger() {
        return java.util.logging.Logger.getLogger(getName());
    }

    /**
     * SA-4.7：Paper 1.20.1 真实 default 面——{@code ComponentLogger getComponentLogger()}。
     * 语料：EssentialsX-2.20.1 以 {@code invokeinterface org/bukkit/plugin/Plugin
     * .getComponentLogger:()Lnet/kyori/adventure/text/logger/slf4j/ComponentLogger;} 引用
     * （原桩缺失 → 运行期 NoSuchMethodError）。行为：按插件名构造 adventure ComponentLogger
     * （lib/adventure-logger-slf4j.jar 真实工厂），与 Paper 的
     * {@code ComponentLogger.logger(getLogger())} 同构。
     */
    default net.kyori.adventure.text.logger.slf4j.ComponentLogger getComponentLogger() {
        return net.kyori.adventure.text.logger.slf4j.ComponentLogger.logger(getName());
    }

    /**
     * SA-4.7：Bukkit 真实 default 面——{@code ChunkGenerator getDefaultWorldGenerator(
     * String worldName, String id)}（语料：ultiverse-core-5.9.0 invokeinterface 引用）。
     * 真实 Bukkit 语义：未声明自定义世界生成器时恒返回 null。
     */
    default ChunkGenerator getDefaultWorldGenerator(String worldName, String id) {
        BehaviorProbe.record("org.bukkit.plugin.Plugin.getDefaultWorldGenerator", "getDefaultWorldGenerator()");
        return null;
    }
}
