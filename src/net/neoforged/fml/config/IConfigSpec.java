package net.neoforged.fml.config;

import nexus.runtime.BehaviorProbe;

/** NeoForge IConfigSpec（内核 API 面；与真实 neoforge.fml.config 契约一致）。 */
public interface IConfigSpec {

    boolean isLoaded();

    void save();

    default void afterReload() {
        BehaviorProbe.record("net.neoforged.fml.config.IConfigSpec.afterReload", "afterReload()");
    }
}
