package nexus.core;

/**
 * Sentinel：Mixin 运行时注入的自有验证目标。
 *
 * nexus.mixins.json 中 SentinelMixin 以 @Inject(method="beat") 织入本类；
 * beat() 的调用结果通过共享的 NexusLogger（父加载器类）写入内存快照，
 * verify 侧检查标记行 SENTINEL-MIXIN-LIVE 是否出现——真实证明 Mixin 管线在宿主 JVM 在线。
 */
public final class Sentinel {

    /** 普通路径日志行（无注入时仅出现此行）。 */
    public static final String PLAIN_MARKER = "SENTINEL-BEAT";

    /** SentinelMixin 注入后额外出现的日志行。 */
    public static final String INJECTED_MARKER = "SENTINEL-MIXIN-LIVE";

    public void beat() {
        NexusLogger.info(PLAIN_MARKER + ": sentinel beat executed (plain path)");
    }
}
