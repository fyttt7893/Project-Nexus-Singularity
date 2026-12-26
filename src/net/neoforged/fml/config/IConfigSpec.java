package net.neoforged.fml.config;

/** NeoForge IConfigSpec（内核 API 面；与真实 neoforge.fml.config 契约一致）。 */
public interface IConfigSpec {

    boolean isLoaded();

    void save();

    default void afterReload() {
    }
}
