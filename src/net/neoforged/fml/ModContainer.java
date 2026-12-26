package net.neoforged.fml;

/**
 * NeoForge ModContainer（内核 API 面）。
 *
 * 真实 NeoForge 中 ModContainer 为公开 CLASS（spark 等以构造器参数/类型引用消费；
 * v4 曾以接口形态导致 IncompatibleClassChangeError——v5 修正为真实类形态）。
 * 内核注入：ForgeKernel 以 modId 直接构造（真实实例，非代理）。
 */
public class ModContainer {

    private final String modId;

    public ModContainer(String modId) {
        this.modId = modId;
    }

    public String getModId() {
        return modId;
    }

    public String getNamespace() {
        return modId;
    }

    @Override
    public String toString() {
        return "ModContainer{" + modId + "}";
    }
}
