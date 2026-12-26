package net.minecraftforge.registries;

/**
 * Forge IForgeRegistryEntry（内核 API 面，热修复 #31）。
 * 真实签名含嵌套 Impl<T> 基类——内核提供最小形态（registryName 记账）。
 */
public interface IForgeRegistryEntry<T extends IForgeRegistryEntry<T>> {

    Object getRegistryNameRaw();
}
