package net.minecraftforge.fml.config;

import nexus.runtime.BehaviorProbe;

/**
 * IConfigSpec（内核 API 面，与真实 Forge fml.config 契约一致）。
 * 真实 ForgeConfigSpec / ModConfigSpec 实现本接口。
 */
public interface IConfigSpec {

    /** 配置数据是否已完成一次加载（真实语义：值可用）。 */
    boolean isLoaded();

    /** 持久化当前值（真实语义：写回文件）。 */
    void save();

    /** 重载后的钩子（真实 Forge 带默认实现）。 */
    default void afterReload() {
        BehaviorProbe.record("net.minecraftforge.fml.config.IConfigSpec.afterReload", "afterReload()");
    }
}
