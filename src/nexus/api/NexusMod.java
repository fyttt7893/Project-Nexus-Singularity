package nexus.api;

/**
 * Nexus Shim API 的标记入口：任何生态的 Mod/Plugin 若在类路径上可见本接口并实现之，
 * 即可在隔离舱中被 NexusLoader 以受控方式真实初始化（无需原生加载器运行时）。
 *
 * 设计动机（nexus-design-reference.md §7）：Bukkit/Forge 运行时在异构基准环境不可得，
 * 但纯逻辑 Mod 不依赖它们——本接口为这一类 Mod 提供真实执行路径。
 */
public interface NexusMod {

    /**
     * 在隔离舱类加载器内被调用；实现方返回的字符串会记入轮次报告。
     *
     * @param context 基准环境信息与通信通道
     * @return 非 null 的状态描述（将原样写入 nexus-report.json）
     */
    String onNexusLoad(NexusContext context);
}
