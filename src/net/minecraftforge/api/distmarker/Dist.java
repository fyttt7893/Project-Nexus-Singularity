package net.minecraftforge.api.distmarker;

/** Forge Dist（内核 API 面）：专用服务端恒为 DEDICATED_SERVER。 */
public enum Dist {
    CLIENT,
    DEDICATED_SERVER,
    UNDEFINED;

    /** 真实 Forge/NeoForge 语义（appleskin 构造器真实调用）。 */
    public boolean isClient() {
        return this == CLIENT;
    }

    public boolean isDedicatedServer() {
        return this == DEDICATED_SERVER;
    }
}
