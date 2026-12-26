package net.minecraftforge.registries;

/**
 * Forge IForgeRegistry（内核 API 面，v3 生态补全：Clumps 1.16.5 真实引用）。
 * 内核注册表持有注册项（identity 语义与真实 Forge 一致）。
 */
public interface IForgeRegistry<T> {

    /** 注册表名（诊断用）。 */
    String getRegistryName();
}
