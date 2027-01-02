package nexus.translate.nsme;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import nexus.core.NexusLogger;

/**
 * NsmeBridgeRegistry（T3-Q / R1-5）：NoSuchMethodError / NoSuchFieldError
 * 跨命名空间失败模式的通用解析与桥接分发（V9.6 R1 新建，SA-1.5 名下）。
 *
 * 真实事实链（全部来自仓库内运行时证据，无一臆造）：
 *  - results_v8_0 十六轮报告中的 JVM 原始消息形态（逐字提取）：
 *      A. NoSuchMethodError: 'java.lang.String x.m_137492_(java.lang.String, vk)'
 *         （Mekanism-1.20.1，Forge TSRG2 SRG 成员未翻译）
 *      B. java.lang.NoSuchFieldError: Class ctb does not have member field 'akq f_256750_'
 *         （create-1.20.1，jarjar Registrate 内的 SRG 字段）
 *      C. NoSuchMethodError: 'int org.bukkit.scheduler.BukkitScheduler.scheduleSyncDelayedTask(
 *         org.bukkit.plugin.Plugin, java.lang.Runnable)'（LuckPerms，Bukkit API 桩面）
 *      D. NoSuchMethodError: 'ahg ahg.fromNamespaceAndPath(java.lang.String, java.lang.String)'
 *         （balm-neoforge-1.21.1，mojmap 成员名残留于 obf owner）
 *      E. NoSuchMethodError: 'void net.neoforged.neoforge.client.gui.ConfigurationScreen.
 *         &lt;init&gt;(net.neoforged.fml.ModContainer, ...)'（构造器形态，name=&lt;init&gt;）
 *  - 命名空间五亚族（R1-5 Top5 清单）：SRG member-id（m_/f_）｜Fabric intermediary
 *    （field_/method_）｜mojmap 成员名残留于 obf owner｜mod-lib API 面（me/ichun 等）｜
 *    Bukkit API 面。
 *
 * 本类只做「解析 + 分类 + 分发」：纯数据操作，不加载宿主类、不碰 net/minecraft
 * 字节码（红线 1）。接线点由主代理决定（progress/round_1_agent_5.md ## REQUESTS）。
 */
public final class NsmeBridgeRegistry {

    /** 缺失符号：owner/name 为 internal 形态（斜杠），desc 为完整 JVM 描述符。 */
    public static final class MissingSymbol {
        public final String owner;
        public final String name;
        public final String desc;
        public final boolean field;

        MissingSymbol(String owner, String name, String desc, boolean field) {
            this.owner = owner;
            this.name = name;
            this.desc = desc;
            this.field = field;
        }

        @Override
        public String toString() {
            // R2-4②：字段形态 name 与 desc 之间补空格分隔（对齐 JVM 真实消息 B
            // "… member field 'akq f_256750_'"——name/desc 以空格分词）；
            // 方法形态 name 后即 '('，天然分隔，保持原样。
            return (field ? "FIELD " : "METHOD ") + owner + "." + name
                    + (field ? " " : "") + desc;
        }
    }

    /** 缺失成员名所属的命名空间亚族（对应 Top5 #1~#5）。 */
    public enum Namespace {
        /** Forge TSRG2 SRG member-id（m_/f_）或 TSRG1（func_/field_）。 */
        FORGE_SRG_MEMBER,
        /** Fabric intermediary 成员名（field_/method_ 前缀）残留。 */
        FABRIC_INTERMEDIARY_MEMBER,
        /** mojmap 成员名残留于 obf/异构 owner（balm-neoforge fromNamespaceAndPath 实证）。 */
        MOJMAP_MEMBER_ON_OBF_OWNER,
        /** Bukkit 插件 API 面（org/bukkit 域）。 */
        BUKKIT_API,
        /** mod 第三方库 API 面（me/ichun、net/mezzdev、net/blay09 等桩域外引用）。 */
        MODLIB_API,
        /** 其余（含跨命名空间签名污染类 NSME——owner/name 均存在但 desc 异构）。 */
        UNKNOWN
    }

    /** 桥接口：给出一个可执行的解析/调用方案（或 null = 本桥不受理）。 */
    public interface Bridge {

        /** 默认分发优先级（0 = 中性；通用兜底桥取负值排最后）。 */
        int DEFAULT_PRIORITY = 0;

        String id();

        BridgePlan resolve(MissingSymbol symbol, BridgeContext context);

        /**
         * 分发优先级（高者优先；默认 0）。SA-1.5 R1：通用兜底桥（api-face）取负值
         * 排最后——否则 ConcurrentHashMap 任意序下通用桥的 resolved 方案会遮蔽
         * 可预定义缺员桥（NsmeBridgeConsumption 学习面 dispatch=false 回归实证）。
         */
        default int priority() {
            return DEFAULT_PRIORITY;
        }
    }

    /**
     * 桥接方案：解析出的宿主侧成员（可直接反射定位），或仅诊断结论。
     *
     * <p>SA-5.5（Dynmap dfy.q NSFE 最后一公里）：新增 {@link #hostDesc}——宿主侧成员的完整
     * JVM 描述符（宿主命名空间）。字段 NSFE 的真实形态多为「owner/name 已对、desc 异构」
     * （{@code dfy.q:Lnet/minecraft/core/RegistryBlockID;} 泄漏 Spigot 类名，宿主实为
     * {@code Ljs;}），消费方（NamespaceRemapper / 内核重试）据此把引用 desc 改写到宿主值；
     * 旧四参构造器保留（hostDesc=null = 未取到宿主 desc，消费方按旧语义只改 owner/name）。</p>
     */
    public static final class BridgePlan {
        public final String bridgeId;
        /** 宿主侧成员名（NamespaceRemapper 应改写到的目标名）；null = 未解析。 */
        public final String hostMemberName;
        /** 成员名所在 owner（internal，宿主命名空间）；null = 未解析。 */
        public final String hostOwner;
        /**
         * 宿主侧成员完整描述符（宿主命名空间，如 {@code Ljs;}）；null = 桥未取到（旧语义）。
         * 非空且 ≠ 请求 desc 即 desc 泄漏（见 {@link #hostDescDiffers}），消费方只改 desc、
         * owner/name 不动。
         */
        public final String hostDesc;
        /** 人类可读的解析路径说明（日志/报告用）。 */
        public final String resolutionPath;

        /** 兼容旧构造器（hostDesc = null：桥只解析了 owner/成员名）。 */
        public BridgePlan(String bridgeId, String hostOwner, String hostMemberName,
                String resolutionPath) {
            this(bridgeId, hostOwner, hostMemberName, null, resolutionPath);
        }

        /** 全参构造器（SA-5.5：携带宿主 desc）。 */
        public BridgePlan(String bridgeId, String hostOwner, String hostMemberName,
                String hostDesc, String resolutionPath) {
            this.bridgeId = bridgeId;
            this.hostOwner = hostOwner;
            this.hostMemberName = hostMemberName;
            this.hostDesc = hostDesc;
            this.resolutionPath = resolutionPath;
        }

        public boolean resolved() {
            return hostMemberName != null;
        }

        /** 请求 desc 与宿主 desc 不一致（= 需要改写 desc 才能让 JVM 解析成功）；无宿主 desc 恒 false。 */
        public boolean hostDescDiffers(String requestedDesc) {
            return hostDesc != null && requestedDesc != null && !hostDesc.equals(requestedDesc);
        }
    }

    /** 桥上下文：宿主映射 + SRG 链 + tiny 数据源（均可空——各桥自行降级）。 */
    public static final class BridgeContext {
        public final ProguardMappingsHost hostMappings;
        public final SrgChain srgChain;
        /** intermediary tiny 映射（v2，zip/plain 自适应）路径；null = 未挂载。 */
        public final java.nio.file.Path tinyMappings;

        public BridgeContext(ProguardMappingsHost hostMappings, SrgChain srgChain,
                java.nio.file.Path tinyMappings) {
            this.hostMappings = hostMappings;
            this.srgChain = srgChain;
            this.tinyMappings = tinyMappings;
        }

        public static BridgeContext empty() {
            return new BridgeContext(null, null, null);
        }
    }

    /**
     * 宿主 ProguardMappings 最小只读视图（本包不硬依赖 nexus.translate.ProguardMappings
     * 实例来源——宿主映射来自 TranslationEngine.hostMappings()，由接线方注入）。
     */
    public interface ProguardMappingsHost {
        /** obf internal -> mojmap FQCN（点号形态）；缺失返回 null。 */
        String mojmapOf(String obfInternal);

        /** mojmap FQCN + 成员名 + args-only 描述符 -> 宿主 obf 成员名；缺失返回 null。 */
        String hostMemberOf(String mojmapOwner, String memberName, String argsOnlyDesc);
    }

    /** ForgeSrgRemapper 最小只读视图（全局键 + owner 局部键，由接线方注入）。 */
    public interface SrgChain {
        String methodGlobalKey(String srgName, String desc);

        String fieldGlobalKey(String srgName, String desc);

        String methodOwnerKey(String ownerInternal, String srgName, String desc);

        String fieldOwnerKey(String ownerInternal, String srgName, String desc);
    }

    // ---------------- 注册表 ----------------

    private static final Map<String, Bridge> BRIDGES = new ConcurrentHashMap<>();

    /** 注册桥（幂等，同名覆盖）。 */
    public static void register(Bridge bridge) {
        BRIDGES.put(bridge.id(), bridge);
        NexusLogger.info("NsmeBridgeRegistry: bridge registered: " + bridge.id());
    }

    public static int bridgeCount() {
        return BRIDGES.size();
    }

    /**
     * 分发：尝试所有已注册桥，返回第一个 resolved 的方案；全 miss 返回
     * bridgeId="none" 的未解析方案（诊断路径附亚族分类结论）。
     */
    public static BridgePlan dispatch(MissingSymbol symbol, BridgeContext context) {
        List<Bridge> ordered = new ArrayList<>(BRIDGES.values());
        ordered.sort(Comparator.comparingInt(Bridge::priority).reversed());
        for (Bridge b : ordered) {
            try {
                BridgePlan plan = b.resolve(symbol, context);
                if (plan != null && plan.resolved()) {
                    return plan;
                }
            } catch (Throwable t) {
                NexusLogger.warn("NsmeBridgeRegistry: bridge " + b.id() + " threw " + t);
            }
        }
        return new BridgePlan("none", null, null,
                "no bridge resolved " + classify(symbol) + " symbol " + symbol);
    }

    // ---------------- 诊断解析（真实 JVM 消息格式） ----------------

    /**
     * 解析运行时诊断（两种真实形态，见类注释 A/B；构造器形态见 E）：
     *  A. "... NoSuchMethodError: 'java.lang.String x.m_137492_(java.lang.String, vk)'"
     *  B. "... NoSuchFieldError: Class ctb does not have member field 'akq f_256750_'"
     * 无法解析返回 null（调用方保留原始诊断，不吞证据）。
     */
    public static MissingSymbol parse(String diagnostic) {
        if (diagnostic == null) {
            return null;
        }
        // 形态 B：Class ctb does not have member field 'akq f_256750_'
        int cls = diagnostic.indexOf("Class ");
        int memb = diagnostic.indexOf("does not have member field '");
        if (cls >= 0 && memb > cls) {
            String owner = diagnostic.substring(cls + 6, memb).trim();
            int q1 = memb + "does not have member field '".length();
            int q2 = diagnostic.indexOf('\'', q1);
            if (q2 > q1) {
                String pair = diagnostic.substring(q1, q2);
                int sp = pair.lastIndexOf(' ');
                if (sp > 0) {
                    String type = pair.substring(0, sp).trim();
                    String name = pair.substring(sp + 1).trim();
                    return new MissingSymbol(binaryToInternal(owner), name,
                            "L" + binaryToInternal(type) + ";", true);
                }
            }
            return null;
        }
        // 形态 A/E：'ret owner.name(arg, arg)'
        int q = diagnostic.indexOf('\'');
        int q2 = diagnostic.indexOf('\'', q + 1);
        if (q < 0 || q2 <= q) {
            return null;
        }
        String sig = diagnostic.substring(q + 1, q2);
        int paren = sig.indexOf('(');
        if (paren < 0) {
            return null;
        }
        String[] parts = splitOwnerName(sig, paren);
        if (parts == null) {
            return null;
        }
        return new MissingSymbol(binaryToInternal(parts[0]), parts[1],
                buildMethodDesc(parts[2], sig.substring(paren)), false);
    }

    /** 'ret owner.name' -> {ownerBinary, name, retBinary}（ret 与 owner 以首个空格分隔）。 */
    private static String[] splitOwnerName(String sig, int paren) {
        int dot = sig.lastIndexOf('.', paren);
        if (dot < 0) {
            return null;
        }
        String name = sig.substring(dot + 1, paren);
        String head = sig.substring(0, dot);
        int sp = head.indexOf(' ');
        if (sp < 0) {
            return null;
        }
        return new String[] {head.substring(sp + 1), name, head.substring(0, sp)};
    }

    /** 返回类型 + "(arg,arg)" -> 完整描述符（arg 为 binary 类名/原语/数组）。 */
    private static String buildMethodDesc(String retBinary, String argsParen) {
        StringBuilder sb = new StringBuilder("(");
        String inner = argsParen.trim();
        if (inner.startsWith("(")) {
            inner = inner.substring(1);
        }
        if (inner.endsWith(")")) {
            inner = inner.substring(0, inner.length() - 1);
        }
        if (!inner.isEmpty()) {
            for (String arg : inner.split(",")) {
                sb.append(binaryTypeToDesc(arg.trim()));
            }
        }
        sb.append(')');
        sb.append(binaryTypeToDesc(retBinary));
        return sb.toString();
    }

    /** "java.lang.String[]" -> "[Ljava/lang/String;"，"int" -> "I"。 */
    private static String binaryTypeToDesc(String type) {
        int dims = 0;
        String t = type;
        while (t.endsWith("[]")) {
            dims++;
            t = t.substring(0, t.length() - 2);
        }
        String base;
        switch (t) {
            case "void": base = "V"; break;
            case "boolean": base = "Z"; break;
            case "byte": base = "B"; break;
            case "short": base = "S"; break;
            case "int": base = "I"; break;
            case "long": base = "J"; break;
            case "float": base = "F"; break;
            case "double": base = "D"; break;
            case "char": base = "C"; break;
            default: base = "L" + binaryToInternal(t) + ";";
        }
        StringBuilder sb = new StringBuilder(dims);
        for (int i = 0; i < dims; i++) {
            sb.append('[');
        }
        return sb + base;
    }

    /** java.lang.String -> java/lang/String。 */
    private static String binaryToInternal(String binary) {
        return binary == null ? null : binary.replace('.', '/');
    }

    // ---------------- 命名空间分类 ----------------

    /**
     * 符号分类（亚族判定顺序即证据强度顺序）：
     *  1. m_/func_/f_ 前缀 -> FORGE_SRG_MEMBER（TSRG2 方法 m_、TSRG1 方法 func_、
     *     TSRG2 字段 f_；intermediary 从不使用 m_/f_ 短形——语料实证）
     *  2. field_/method_ 前缀 -> 双形态消歧：owner 为 net/minecraft SRG 包名 ->
     *     FORGE_SRG_MEMBER（TSRG1 字段）；owner 为 obf 短名或 class_XXXX ->
     *     FABRIC_INTERMEDIARY_MEMBER（carpet 的 Class dga ... field_10369 实证）
     *  3. org/bukkit 前缀 -> BUKKIT_API（Top5 #5）
     *  4. owner 为 obf 短名（无斜杠、≤4 字符）且成员名为驼峰 -> MOJMAP_MEMBER_ON_OBF_OWNER
     *     （balm-neoforge fromNamespaceAndPath 实证：owner ahg/ajh/vk/yt）
     *  5. 其余长 FQCN owner -> MODLIB_API（Top5 #4）或 UNKNOWN
     */
    public static Namespace classify(MissingSymbol symbol) {
        if (symbol == null) {
            return Namespace.UNKNOWN;
        }
        String name = symbol.name;
        String owner = symbol.owner == null ? "" : symbol.owner;
        if (name.startsWith("m_") || name.startsWith("func_") || name.startsWith("f_")) {
            return Namespace.FORGE_SRG_MEMBER;
        }
        if (name.startsWith("field_") || name.startsWith("method_")) {
            return owner.startsWith("net/minecraft/")
                    ? Namespace.FORGE_SRG_MEMBER
                    : Namespace.FABRIC_INTERMEDIARY_MEMBER;
        }
        if (owner.startsWith("org/bukkit/")) {
            return Namespace.BUKKIT_API;
        }
        if (owner.startsWith("class_")) {
            return Namespace.FABRIC_INTERMEDIARY_MEMBER;
        }
        if (owner.startsWith("net/minecraft/") || owner.startsWith("com/mojang/")) {
            // SA-1.5 R1：mojmap owner + mojmap 成员名（SRG/intermediary 已在上方分流）
            // = mod 命名空间残留于 MC 类（宿主为 obf 运行时而 owner 未译，或 mojmap
            // 宿主上的 desc 异构）——归跨命名空间成员亚族走 MC 解析梯，绝不误判为
            // MODLIB_API（实证：ResourceLocation.tryParse 自检曾落入 API 面而 MISS）。
            return Namespace.MOJMAP_MEMBER_ON_OBF_OWNER;
        }
        if (!owner.contains("/") && !owner.isEmpty() && owner.length() <= 4) {
            return Namespace.MOJMAP_MEMBER_ON_OBF_OWNER;
        }
        if (owner.indexOf('/') > 0) {
            return Namespace.MODLIB_API;
        }
        return Namespace.UNKNOWN;
    }

    /** 诊断快速亚族标注（失败报告增强用；无法解析返回占位符）。 */
    public static String annotate(String diagnostic) {
        MissingSymbol s = parse(diagnostic);
        return s == null ? "[NSME-BRIDGE?]" : "[NSME-BRIDGE " + classify(s) + " " + s + "]";
    }

    /** 自检（EngineSelfTest/接线方可调；不依赖运行时宿主）。 */
    public static String selfTest() {
        MissingSymbol a = parse("java.lang.NoSuchMethodError: 'java.lang.String x"
                + ".m_137492_(java.lang.String, vk)'");
        MissingSymbol b = parse("java.lang.NoSuchFieldError: Class ctb does not have "
                + "member field 'akq f_256750_'");
        MissingSymbol c = parse("NoSuchMethodError: 'int org.bukkit.scheduler.BukkitScheduler"
                + ".scheduleSyncDelayedTask(org.bukkit.plugin.Plugin, java.lang.Runnable)'");
        boolean ok = a != null && "x".equals(a.owner) && "m_137492_".equals(a.name)
                && a.desc.startsWith("(Ljava/lang/String;Lvk;)Ljava/lang/String;")
                && classify(a) == Namespace.FORGE_SRG_MEMBER
                && b != null && "ctb".equals(b.owner) && "f_256750_".equals(b.name)
                && "Lakq;".equals(b.desc) && classify(b) == Namespace.FORGE_SRG_MEMBER
                && c != null && classify(c) == Namespace.BUKKIT_API;
        return "NsmeBridgeRegistry self-test: " + (ok ? "PASS" : "FAIL")
                + " (bridges=" + bridgeCount() + ")";
    }

    static {
        // 内建桥自装（幂等）：install() 是静态调用——强制触发两桥 <clinit>（其中的
        // register() 完成注册）。注意：`.class` 字面量只加载不初始化（首跑 bridges=0
        // 实证教训），静态方法调用才保证注册在 dispatch 前完成。
        NsmeBridgeSrgMember.install();
        NsmeBridgeFabricMember.install();
        // SA-1.5 R1：Top-5 攻坚统一解析梯的 api-face 桥（TOP1 Bukkit / TOP2 API 构造器面；
        // 仅桩域精确在位时 resolved——消费方反射核验据此判定舱内副本陈旧而非误升级）。
        NsmeTopPatternResolver.install();
    }

    private NsmeBridgeRegistry() {
    }
}
