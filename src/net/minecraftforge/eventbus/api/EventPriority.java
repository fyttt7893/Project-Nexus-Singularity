package net.minecraftforge.eventbus.api;

/** Forge EventPriority（内核 API 面；当前引擎按注册序分发，枚举面保持兼容）。 */
public enum EventPriority {
    HIGHEST,
    HIGH,
    NORMAL,
    LOW,
    LOWEST
}
