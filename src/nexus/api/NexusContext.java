package nexus.api;

/**
 * 交给隔离舱内 Mod 的上下文：暴露基准环境版本、事件总线与结构化日志。
 * 只读；由 NexusKernel 在探测前构造。
 */
public final class NexusContext {

    private final String baseGameVersion;
    private final String runtimeMode;
    private final NexusEventBus eventBus;

    public NexusContext(String baseGameVersion, String runtimeMode, NexusEventBus eventBus) {
        this.baseGameVersion = baseGameVersion;
        this.runtimeMode = runtimeMode;
        this.eventBus = eventBus;
    }

    public String baseGameVersion() {
        return baseGameVersion;
    }

    public String runtimeMode() {
        return runtimeMode;
    }

    public NexusEventBus eventBus() {
        return eventBus;
    }
}
