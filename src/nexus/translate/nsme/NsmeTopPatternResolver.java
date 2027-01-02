package nexus.translate.nsme;

import java.lang.reflect.Constructor;
import java.lang.reflect.Executable;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

import nexus.core.NexusLogger;
import nexus.translate.ForgeSrgRemapper;
import nexus.translate.NexusIRemapper;
import nexus.translate.ProguardMappings;

/**
 * NsmeTopPatternResolver（T3-Q / SA-1.5 Round 1）：跨命名空间 NSME/NSFE Top-5 攻坚
 * 统一解析梯。只做「多命名空间归一 + 多级查找 + 结构化日志」，不修改任何
 * net/minecraft 字节码、不新增依赖、不加载宿主类做写操作（红线 1/3/4）。
 *
 * <p><b>Top-5 证据面</b>（results_v8_0 round_1..16 nexus-report.json 原文聚合，
 * 32 个 (owner,name,desc) 字面形态按语义成员归并；每条均为 JVM 真实消息）：
 * <ol>
 *   <li>TOP1 Bukkit API 面 ×16：
 *       {@code 'int org.bukkit.scheduler.BukkitScheduler.scheduleSyncDelayedTask(
 *       org.bukkit.plugin.Plugin, java.lang.Runnable)'}（LuckPerms-Bukkit 5.5.95）</li>
 *   <li>TOP2 内核 API 构造器面 ×16：
 *       {@code 'void net.neoforged.neoforge.client.gui.ConfigurationScreen.<init>(
 *       net.neoforged.fml.ModContainer, net.minecraft.client.gui.screens.Screen)'}
 *       （Mekanism-1.21.1；name=&lt;init&gt;）</li>
 *   <li>TOP3 MC 核心类成员残留 ×44（SRG id 与 mojmap 名两种形态并存于 obf owner；
 *       balm / waystones / Mekanism）：
 *       {@code 'java.lang.String akr|ahg|ajh|yt.m_135827_()'} ×13（=ResourceLocation.getNamespace）、
 *       {@code 'vw|ui|uu|py vw.m_130070_(java.lang.String)'} ×13（=FriendlyByteBuf.writeUtf(String)；
 *       tsrg 行 sf=1.20.1 FriendlyByteBuf obf，1.21.1 宿主 vw，writeUtf-&gt;a）、
 *       {@code 'ahg|ajh|vk|yt.fromNamespaceAndPath(String,String)'} ×12（mojmap 名残留）、
 *       {@code 'x|ad.m_137492_(String, vk|yt)'} ×6（=Util.makeDescriptionId）</li>
 *   <li>TOP4 Fabric intermediary 字段 ×20：
 *       {@code "Class dga|cws|dac does not have member field 'dfy|cwq|daa field_10369'"}
 *       （fabric-carpet；每宿主 obf 名不同）</li>
 *   <li>TOP5 Forge SRG 字段 ×10：
 *       {@code "Class ctb|clf|cou [or net.minecraft.world.item.CreativeModeTabs] does not
 *       have member field 'akq|ahf|ajg f_256750_'"}（create-1.20.1 Registrate；=SEARCH）</li>
 * </ol>
 *
 * <p><b>解析梯</b>（全部 try/catch，绝不抛出；每符号一行结构化日志）：
 * <pre>
 *  O. owner 归一：原样 → 宿主 Proguard obfToClass（obf→mojmap）→ NexusIRemapper.unmap
 *     （第二数据源）→ 宿主 classToObf / NexusIRemapper.map（mojmap→obf 前向映射，
 *     供宿主加载器反射定位）
 *  D. desc 归一：原样 → backTranslateDesc（obf→mojmap）→ IRemapper unmapDesc/mapDesc
 *  N. name 归一（按亚族）：
 *     SRG id → TSRG 链（全局键→desc 反译→owner 键→args-only 容差）→ HostMemberAdapter
 *     跨版适配表（RENAME/DESC_WIDEN 直配；SEMANTIC_SHIFT 出 hint）
 *     intermediary → tiny 双向表（单类 → 宿主反射层级上溯）
 *     mojmap 名 → memberToObf（mojmap owner+args）→ IRemapper.mapMethodName
 *     API 面（org/bukkit、net/neoforged、net/minecraftforge）→ 桩域/宿主域反射核验
 *     （精确在位=resolved；仅 arity 邻近重载=API_GAP hint）
 *  R. 反射深查：宿主加载器上 superclass+接口 BFS（默认方法/接口字段）、构造器、
 *     desc 精确；只读定位，供运行期兜底重试消费
 * </pre>
 *
 * <p>日志契约：每个可解析符号恰好一行 {@code [NSME-RESOLVE] top=<tag> family=<ns>
 * symbol=<METHOD|FIELD owner.name desc> owners=[..] outcome=RESOLVED|MISS|API_GAP
 * host=<owner>/<name><desc> path=<tier>|hint=<...>}（RESOLVED 走 info，MISS/API_GAP 走
 * warn，便于测试 grep）。不可解析诊断（parse 返回 null）零日志零扰动。</p>
 *
 * <p>本类同时是 {@link NsmeBridgeRegistry.Bridge}（id=api-face）：只受理
 * BUKKIT_API / MODLIB_API / UNKNOWN 亚族，且仅当成员在桩域精确在位时返回 resolved
 * 方案（消费方的反射核验据此判定「舱内副本陈旧」而非误升级）。</p>
 *
 * <p><b>R4-5 / SA-4.5（MODLIB_API 缺口根修）</b>：① {@link #parseWellFormed} 截断/拼接
 * 容错解析——ForgeKernel 诊断是「shortCause（240 字截断）+ diagnosticOf 全链 + [FORGE] 行」
 * 拼接文本，长 NSME 的首个开引号会被原 parse 配对到后文完整签名的开引号而得到跨段乱码
 * desc；现按「括号配对 + 紧随闭引号」提取良构签名。② api-face MISS 时追加
 * {@code predefinable-bridge=<id>} 可行动提示（dispatch 命中 NsmeBridgeConsumption 影子族
 * ——FarmersDelight-1.21.1 的 ModConfigSpec$Builder.defineList 实证——学习后下一舱 define
 * 时影子消解；MISS 判定不变，绝不把缺员误报 resolved）。</p>
 *
 * <p><b>R5-5 / SA-5.5（Dynmap obf 字段 NSFE 最后一公里：hostDesc 消费）</b>：字段 NSFE 的
 * 真实形态是「owner/name 已对、desc 异构」——Dynmap 引用 {@code dfy.q:Lnet/minecraft/core/RegistryBlockID;}
 * （Spigot 类名泄漏），宿主实为 {@code dfy.q:Ljs;}（SA-4.6 实证）。{@link #resolveMojmapOnObf}
 * 字段面现把 Outcome.hostDesc 从「回传请求 desc」改为「宿主真实 desc」：L1 映射前查命中时经
 * {@link #fieldHostDesc}（宿主反射 → 映射 fieldDesc → classToObf 前向译）翻译；新增 L2a 字段反射
 * （SA-4.6 门面 + {@code findHostFieldObfDirect} 身份链）与 L2c 映射 obf 直查（无加载器）；
 * 真实类型冲突一律不改写。消费入口：{@link #hostFieldDescOverride}（翻译期只改 desc 的咨询面）、
 * {@link #planOf}（携带 hostDesc 的 BridgePlan）。</p>
 */
public final class NsmeTopPatternResolver implements NsmeBridgeRegistry.Bridge {

    public static final String LOG_PREFIX = "[NSME-RESOLVE]";

    /** 构造器方法名（JVM 内部形态；NsmeBridgeRegistry.parse 对 E 形态已保留此名）。 */
    static final String INIT = "<init>";

    // ================= 上下文 / 结果 =================

    /** 解析上下文（全部可空——各层自行降级；绝不因缺数据抛出）。 */
    public static final class HostContext {
        public final ProguardMappings hostMappings;
        public final ForgeSrgRemapper srgChain;
        /** 宿主 app 加载器（反射深查；null = 跳过反射层）。勿传隔离舱加载器——舱字典
         * 记账污染（见 NsmeBridgeConsumption.readStub 注释）。 */
        public final ClassLoader hostLoader;
        /** 内核桩链加载器（API 面核验；默认本类所在链）。 */
        public final ClassLoader stubLoader;

        public HostContext(ProguardMappings hostMappings, ForgeSrgRemapper srgChain,
                ClassLoader hostLoader, ClassLoader stubLoader) {
            this.hostMappings = hostMappings;
            this.srgChain = srgChain;
            this.hostLoader = hostLoader;
            this.stubLoader = stubLoader;
        }

        public static HostContext empty() {
            return new HostContext(null, null, null, stubDomainLoader());
        }

        /** 生产上下文：TranslationEngine 已 boot 时取宿主映射 + 宿主加载器；否则 empty。 */
        public static HostContext live() {
            try {
                nexus.translate.TranslationEngine engine = nexus.translate.TranslationEngine.get();
                if (engine == null) {
                    return empty();
                }
                ClassLoader hostLoader = null;
                try {
                    hostLoader = engine.bridge() == null ? null : engine.bridge().hostLoader();
                } catch (Throwable ignored) {
                    hostLoader = null;
                }
                return new HostContext(engine.hostMappings(), null, hostLoader,
                        stubDomainLoader());
            } catch (Throwable t) {
                return empty();
            }
        }

        static ClassLoader stubDomainLoader() {
            try {
                return NsmeTopPatternResolver.class.getClassLoader();
            } catch (Throwable t) {
                return null;
            }
        }
    }

    /** 解析结果（不可变；toString 即结构化日志行）。 */
    public static final class Outcome {
        public final String topTag;
        public final NsmeBridgeRegistry.Namespace family;
        public final boolean resolved;
        /** 宿主侧成员 owner（internal）；未解析 = null。 */
        public final String hostOwner;
        /** 宿主侧成员名（宿主命名空间）；未解析 = null。 */
        public final String hostName;
        /** 宿主侧完整描述符（直配可能形变，如 DESC_WIDEN）；未解析 = null。 */
        public final String hostDesc;
        /** 命中的解析层；未解析 = 最后穷尽的层。 */
        public final String path;
        /** MISS/API_GAP 的可行动提示；RESOLVED = null。 */
        public final String hint;
        /** 归一得到的 owner 候选（诊断用）。 */
        final List<String> owners;

        Outcome(String topTag, NsmeBridgeRegistry.Namespace family, boolean resolved,
                String hostOwner, String hostName, String hostDesc, String path, String hint,
                List<String> owners) {
            this.topTag = topTag;
            this.family = family;
            this.resolved = resolved;
            this.hostOwner = hostOwner;
            this.hostName = hostName;
            this.hostDesc = hostDesc;
            this.path = path;
            this.hint = hint;
            this.owners = owners;
        }

        /** 结构化日志行（单行，无换行）。 */
        public String toLog(NsmeBridgeRegistry.MissingSymbol s) {
            StringBuilder sb = new StringBuilder(160);
            sb.append(LOG_PREFIX).append(" top=").append(topTag)
                    .append(" family=").append(family)
                    .append(" symbol=").append(s)
                    .append(" owners=").append(owners)
                    .append(" outcome=").append(resolved ? "RESOLVED" : "MISS")
                    .append(" path=").append(path);
            if (resolved) {
                sb.append(" host=").append(hostOwner).append('/').append(hostName)
                        .append(hostDesc);
            } else if (hint != null) {
                sb.append(" hint=").append(hint);
            }
            return sb.toString();
        }

        @Override
        public String toString() {
            return toLog(null);
        }
    }

    // ================= 桥接口（api-face） =================

    static {
        // 与既有两桥同款：显式 install 触发注册（NsmeBridgeRegistry 静态块调用）。
    }

    /** 注册到 NsmeBridgeRegistry（幂等）。 */
    public static String install() {
        NsmeTopPatternResolver bridge = new NsmeTopPatternResolver();
        NsmeBridgeRegistry.register(bridge);
        return bridge.id();
    }

    @Override
    public String id() {
        return "api-face";
    }

    /** 通用兜底桥排最后：不遮蔽可预定义缺员桥（NsmeBridgeRegistry.dispatch 优先级序）。 */
    @Override
    public int priority() {
        return -100;
    }

    @Override
    public NsmeBridgeRegistry.BridgePlan resolve(NsmeBridgeRegistry.MissingSymbol symbol,
            NsmeBridgeRegistry.BridgeContext context) {
        if (symbol == null) {
            return null;
        }
        NsmeBridgeRegistry.Namespace ns = NsmeBridgeRegistry.classify(symbol);
        if (ns != NsmeBridgeRegistry.Namespace.BUKKIT_API
                && ns != NsmeBridgeRegistry.Namespace.MODLIB_API
                && ns != NsmeBridgeRegistry.Namespace.UNKNOWN) {
            return null; // MC 命名空间亚族归 srg-member / fabric-member 桥
        }
        Outcome out = resolve(symbol, HostContext.empty());
        if (out == null || !out.resolved) {
            return null; // API_GAP 不出 resolved 方案（避免消费方误升级）
        }
        // SA-5.5：方案携带 hostDesc（api-face 面为桩/宿主真实 desc；与旧四参语义兼容）
        return new NsmeBridgeRegistry.BridgePlan(id(), out.hostOwner, out.hostName, out.hostDesc,
                "api-face-present: " + out.path + " (stale cabin copy; re-define cabin)");
    }

    /**
     * SA-5.5：符号 → 携带 hostDesc 的 {@link NsmeBridgeRegistry.BridgePlan}（解析梯 {@link #resolve}
     * 的 Outcome 包装；未解析返回 null）。消费方：内核重试 / 翻译期 desc 改写——dispatch 的
     * BridgeContext 无宿主加载器且 api-face 桥不受理 MC 亚族，Dynmap 形态（dfy.q）需经本入口
     * （宿主映射与加载器由 {@link HostContext#live} 取自已 boot 的 TranslationEngine）。
     */
    public static NsmeBridgeRegistry.BridgePlan planOf(NsmeBridgeRegistry.MissingSymbol symbol,
            HostContext ctx) {
        Outcome out = resolve(symbol, ctx);
        if (out == null || !out.resolved) {
            return null;
        }
        return new NsmeBridgeRegistry.BridgePlan("top-resolver", out.hostOwner, out.hostName,
                out.hostDesc, out.path);
    }

    // ================= 入口 =================

    /** 诊断原文 → 解析（非 NSME/NSFE/ICCE 家族或不可解析返回 null，零日志）。 */
    public static Outcome resolveDiagnostic(String diagnostic, HostContext ctx) {
        try {
            if (diagnostic == null
                    || !(diagnostic.contains("NoSuchMethodError")
                            || diagnostic.contains("NoSuchFieldError")
                            || diagnostic.contains("IncompatibleClassChangeError"))) {
                return null;
            }
            // R4-5：截断/拼接容错（见 parseWellFormed）。
            NsmeBridgeRegistry.MissingSymbol symbol = parseWellFormed(diagnostic);
            if (symbol == null) {
                return null;
            }
            return resolve(symbol, ctx);
        } catch (Throwable t) {
            NexusLogger.warn(LOG_PREFIX + " resolveDiagnostic threw: " + t);
            return null;
        }
    }

    // ================= 解析容错（R4-5 / SA-4.5） =================

    /**
     * 截断/拼接容错解析：先按 {@link NsmeBridgeRegistry#parse} 原样解析；结果为 null 或
     * 非良构（desc 含引号/空白/帧文本等拼接残留）时，按 {@link #wellFormedSignatures}
     * 提取诊断文本中的良构引号签名逐个解析，返回首个良构符号；均不可得时回退原样结果
     * （保留既有行为，不吞证据）。字段形态（NSFE）无括号，原样即视为良构。
     */
    public static NsmeBridgeRegistry.MissingSymbol parseWellFormed(String diagnostic) {
        NsmeBridgeRegistry.MissingSymbol raw = NsmeBridgeRegistry.parse(diagnostic);
        if (!wellFormed(raw)) {
            for (String sig : wellFormedSignatures(diagnostic)) {
                NsmeBridgeRegistry.MissingSymbol s = NsmeBridgeRegistry.parse("'" + sig + "'");
                if (wellFormed(s)) {
                    return s;
                }
            }
        }
        return raw;
    }

    /** 良构判定：字段形态恒真；方法形态 desc 必须是「(...)返回类型」且无拼接残留字符。 */
    static boolean wellFormed(NsmeBridgeRegistry.MissingSymbol s) {
        if (s == null) {
            return false;
        }
        if (s.field) {
            return true;
        }
        String d = s.desc;
        if (d == null || d.isEmpty() || d.charAt(0) != '(') {
            return false;
        }
        int close = d.lastIndexOf(')');
        return close > 0 && close < d.length() - 1 && d.indexOf('\'') < 0
                && d.indexOf(' ') < 0 && d.indexOf('<') < 0;
    }

    /**
     * 良构引号签名提取（去重保序）：对每个开引号，取其后首个 {@code (} 做括号配对，
     * 仅当配对的 {@code )} 紧随闭引号时判定为完整 JVM 签名（截断签名的括号会配对到
     * 后文帧文本或后文完整签名，紧随字符必非闭引号——自然剔除）；返回不含引号的签名
     * 文本（{@code ret owner.name(args)}），调用方加引号后交 NsmeBridgeRegistry.parse。
     */
    public static List<String> wellFormedSignatures(String diagnostic) {
        List<String> out = new ArrayList<>();
        if (diagnostic == null) {
            return out;
        }
        int from = 0;
        while (from < diagnostic.length()) {
            int q = diagnostic.indexOf('\'', from);
            if (q < 0) {
                break;
            }
            int open = diagnostic.indexOf('(', q + 1);
            int close = -1;
            if (open >= 0) {
                int depth = 0;
                for (int i = open; i < diagnostic.length(); i++) {
                    char c = diagnostic.charAt(i);
                    if (c == '(') {
                        depth++;
                    } else if (c == ')') {
                        depth--;
                        if (depth == 0) {
                            close = i;
                            break;
                        }
                    }
                }
            }
            if (close >= 0 && close + 1 < diagnostic.length()
                    && diagnostic.charAt(close + 1) == '\'') {
                String sig = diagnostic.substring(q + 1, close + 1);
                if (sig.indexOf('\'') < 0 && sig.indexOf(' ') > 0 && !out.contains(sig)) {
                    out.add(sig);
                }
                from = close + 2;
            } else {
                from = q + 1;
            }
        }
        return out;
    }

    /** 统一解析梯入口（每符号一行日志；绝不抛出）。 */
    public static Outcome resolve(NsmeBridgeRegistry.MissingSymbol symbol, HostContext ctx) {
        Outcome out = resolveQuiet(symbol, ctx);
        if (out == null) {
            return null;
        }
        if (out.resolved) {
            NexusLogger.info(out.toLog(symbol));
        } else {
            NexusLogger.warn(out.toLog(symbol));
        }
        return out;
    }

    /** 解析梯主体（无日志；SA-5.5 翻译期咨询面 {@link #hostFieldDescOverride} 复用）。 */
    static Outcome resolveQuiet(NsmeBridgeRegistry.MissingSymbol symbol, HostContext ctx) {
        if (symbol == null) {
            return null;
        }
        HostContext c = ctx == null ? HostContext.empty() : ctx;
        NsmeBridgeRegistry.Namespace ns = NsmeBridgeRegistry.classify(symbol);
        String tag = topTag(symbol, ns);
        Outcome out;
        try {
            switch (ns) {
                case BUKKIT_API:
                case MODLIB_API:
                case UNKNOWN:
                    out = resolveApiFace(symbol, tag, ns, c);
                    break;
                case FABRIC_INTERMEDIARY_MEMBER:
                    out = resolveIntermediary(symbol, tag, ns, c);
                    break;
                case MOJMAP_MEMBER_ON_OBF_OWNER:
                    out = resolveMojmapOnObf(symbol, tag, ns, c);
                    break;
                case FORGE_SRG_MEMBER:
                default:
                    out = resolveSrg(symbol, tag, ns, c);
                    break;
            }
        } catch (Throwable t) {
            List<String> owners = safeOwners(symbol, c);
            out = new Outcome(tag, ns, false, null, null, null, "ERROR", t.toString(), owners);
        }
        if (out == null) {
            out = new Outcome(tag, ns, false, null, null, null, "exhausted",
                    "no tier produced a result", safeOwners(symbol, c));
        }
        return out;
    }

    private static List<String> safeOwners(NsmeBridgeRegistry.MissingSymbol s, HostContext c) {
        try {
            return ownerCandidates(s.owner, c);
        } catch (Throwable t) {
            List<String> one = new ArrayList<>();
            one.add(String.valueOf(s.owner));
            return one;
        }
    }

    // ================= Top-5 标注 =================

    /** Top-5 语义归类（见类注释；按亚族 + 形态，不依赖具体混淆名）。 */
    public static String topTag(NsmeBridgeRegistry.MissingSymbol s,
            NsmeBridgeRegistry.Namespace ns) {
        if (s == null) {
            return "OTHER";
        }
        if (ns == NsmeBridgeRegistry.Namespace.BUKKIT_API) {
            return "TOP1-BUKKIT-API";
        }
        if (INIT.equals(s.name) && s.owner != null && (s.owner.startsWith("net/neoforged/")
                || s.owner.startsWith("net/minecraftforge/"))) {
            return "TOP2-API-CTOR";
        }
        switch (ns) {
            case MOJMAP_MEMBER_ON_OBF_OWNER:
                return "TOP3-MOJMAP-ON-OBF";
            case FORGE_SRG_MEMBER:
                return s.field ? "TOP5-SRG-FIELD" : "TOP3-SRG-METHOD";
            case FABRIC_INTERMEDIARY_MEMBER:
                return s.field ? "TOP4-INTERMEDIARY-FIELD" : "TOP4-INTERMEDIARY";
            case MODLIB_API:
                return "TOP2-API-FACE";
            default:
                return "OTHER";
        }
    }

    // ================= O/D：owner 与 desc 归一 =================

    /**
     * owner 候选（去重保序）：原样 → obf→mojmap（宿主 Proguard）→ obf→mojmap
     * （NexusIRemapper.unmap 第二数据源）→ mojmap→obf 前向映射（宿主 classToObf /
     * NexusIRemapper.map；供宿主加载器反射定位）。每步独立 try/catch。
     */
    static List<String> ownerCandidates(String owner, HostContext c) {
        LinkedHashSet<String> out = new LinkedHashSet<>();
        if (owner == null || owner.isEmpty()) {
            return new ArrayList<>();
        }
        out.add(owner);
        if (c.hostMappings != null) {
            try {
                String mojmap = c.hostMappings.obfToClass.get(owner);
                if (mojmap != null) {
                    out.add(mojmap.replace('.', '/'));
                }
                String obf = c.hostMappings.classToObf.get(owner.replace('/', '.'));
                if (obf != null) {
                    out.add(obf);
                }
            } catch (Throwable ignored) {
                // 单源失败不影响其余候选
            }
        }
        NexusIRemapper ir = null;
        try {
            ir = NexusIRemapper.active();
        } catch (Throwable ignored) {
            ir = null;
        }
        if (ir != null) {
            try {
                String un = ir.unmap(owner);
                if (un != null && !un.equals(owner)) {
                    out.add(un.replace('.', '/'));
                }
            } catch (Throwable ignored) {
                // 直通
            }
            try {
                String fw = ir.map(owner);
                if (fw != null && !fw.equals(owner)) {
                    out.add(fw.replace('.', '/'));
                }
            } catch (Throwable ignored) {
                // 直通
            }
        }
        return new ArrayList<>(out);
    }

    /** desc 候选（去重保序）：原样 → obf→mojmap 反译 → IRemapper 双向。 */
    static List<String> descCandidates(String desc, HostContext c) {
        LinkedHashSet<String> out = new LinkedHashSet<>();
        if (desc == null || desc.isEmpty()) {
            return new ArrayList<>();
        }
        out.add(desc);
        if (c.hostMappings != null) {
            try {
                out.add(NsmeBridgeSrgMember.backTranslateDesc(c.hostMappings, desc));
            } catch (Throwable ignored) {
                // 直通
            }
        }
        try {
            NexusIRemapper ir = NexusIRemapper.active();
            if (ir != null) {
                out.add(ir.unmapDesc(desc));
                out.add(ir.mapDesc(desc));
            }
        } catch (Throwable ignored) {
            // 直通
        }
        return new ArrayList<>(out);
    }

    /** mojmap owner（dots）+ mojmap 名 + args → 宿主 obf 名（Proguard 优先，IRemapper 兜底）。 */
    static String memberToObf(String ownerInternal, String mojmapName, String argsDesc,
            boolean field, HostContext c) {
        if (ownerInternal == null || mojmapName == null) {
            return null;
        }
        String ownerDots = ownerInternal.replace('/', '.');
        String args = field ? "" : (argsDesc == null ? "" : argsOnly(argsDesc));
        if (c.hostMappings != null) {
            try {
                String hit = c.hostMappings.memberToObf.get(
                        ProguardMappings.memberKey(ownerDots, mojmapName, args));
                if (hit != null) {
                    return hit;
                }
            } catch (Throwable ignored) {
                // 直通
            }
        }
        try {
            NexusIRemapper ir = NexusIRemapper.active();
            if (ir != null) {
                String hit = field
                        ? ir.mapFieldName(ownerDots, mojmapName, argsDesc)
                        : ir.mapMethodName(ownerDots, mojmapName, argsDesc);
                if (hit != null && !hit.equals(mojmapName)) {
                    return hit;
                }
            }
        } catch (Throwable ignored) {
            // 直通
        }
        return null;
    }

    /** 宿主 obf owner（internal）：宿主 classToObf → IRemapper.map；均缺时原样返回。
     * mojmap→obf 的「owner 前向映射」落点（供宿主加载器反射定位与 BridgePlan.hostOwner）。 */
    static String hostObfOwner(String ownerInternal, HostContext c) {
        if (ownerInternal == null) {
            return null;
        }
        if (c.hostMappings != null) {
            try {
                String obf = c.hostMappings.classToObf.get(ownerInternal.replace('/', '.'));
                if (obf != null) {
                    return obf;
                }
            } catch (Throwable ignored) {
                // 直通
            }
        }
        try {
            NexusIRemapper ir = NexusIRemapper.active();
            if (ir != null) {
                String fw = ir.map(ownerInternal);
                if (fw != null) {
                    return fw.replace('.', '/');
                }
            }
        } catch (Throwable ignored) {
            // 直通
        }
        return ownerInternal;
    }

    // ================= SA-5.5：字段宿主 desc（Dynmap dfy.q NSFE 最后一公里） =================

    /**
     * desc 逐 L-类型 mojmap→obf 前向翻译（宿主 classToObf；IRemapper.mapDesc 兜底）；
     * 未混淆/未知类型（含 Spigot 类名——映射表不认）原样保留。与
     * {@link NsmeBridgeSrgMember#backTranslateDesc(ProguardMappings, String)} 互为反向。
     */
    static String forwardDesc(String desc, HostContext c) {
        if (desc == null || desc.isEmpty()) {
            return desc;
        }
        String out = desc;
        if (c.hostMappings != null && desc.indexOf('L') >= 0) {
            StringBuilder sb = new StringBuilder(desc.length());
            boolean wellFormed = true;
            for (int i = 0; i < desc.length();) {
                char ch = desc.charAt(i);
                if (ch == 'L') {
                    int end = desc.indexOf(';', i);
                    if (end < 0) {
                        wellFormed = false;
                        break;
                    }
                    String mojmap = desc.substring(i + 1, end);
                    String obf = c.hostMappings.classToObf.get(mojmap.replace('/', '.'));
                    sb.append('L').append(obf != null ? obf : mojmap).append(';');
                    i = end + 1;
                } else {
                    sb.append(ch);
                    i++;
                }
            }
            if (wellFormed) {
                out = sb.toString();
            }
        }
        if (out.equals(desc)) {
            try {
                NexusIRemapper ir = NexusIRemapper.active();
                if (ir != null) {
                    String mapped = ir.mapDesc(desc);
                    if (mapped != null) {
                        out = mapped;
                    }
                }
            } catch (Throwable ignored) {
                // 直通
            }
        }
        return out;
    }

    /** 完整宿主映射 → 桥视图（NsmeBridgeFabricMember 字段门面用；null 安全）。 */
    static NsmeBridgeRegistry.ProguardMappingsHost viewOf(ProguardMappings mappings) {
        return mappings == null ? null : new HostMappingsView(mappings);
    }

    /** {@link ProguardMappings} 最小只读视图（mojmapOf / hostMemberOf；字段键 args 为空）。 */
    static final class HostMappingsView implements NsmeBridgeRegistry.ProguardMappingsHost {
        private final ProguardMappings mappings;

        HostMappingsView(ProguardMappings mappings) {
            this.mappings = mappings;
        }

        @Override
        public String mojmapOf(String obfInternal) {
            return mappings.obfToClass.get(obfInternal);
        }

        @Override
        public String hostMemberOf(String mojmapOwner, String memberName, String argsOnlyDesc) {
            if (mojmapOwner == null || memberName == null) {
                return null;
            }
            return mappings.memberToObf.get(ProguardMappings.memberKey(mojmapOwner, memberName,
                    argsOnlyDesc == null ? "" : argsOnlyDesc));
        }
    }

    /**
     * 映射面宿主字段 desc：(a) obf owner → mojmap owner（hint 优先）→(b) obf 名 → mojmap 名
     * （{@link NsmeBridgeSrgMember#reverseFieldName} 反向索引；hint 优先）→ fieldDesc 取 mojmap
     * 字段 desc → {@link #forwardDesc} 前向译为宿主 obf desc。任一步缺项返回 null。
     */
    static String mappedFieldHostDesc(HostContext c, String obfOwner, String obfName,
            String mojmapOwnerHint, String mojmapNameHint) {
        if (c.hostMappings == null || obfOwner == null || obfName == null) {
            return null;
        }
        String mojmapOwner = mojmapOwnerHint != null ? mojmapOwnerHint
                : NsmeBridgeSrgMember.backTranslateOwner(c.hostMappings, obfOwner);
        String mojmapName = mojmapNameHint != null ? mojmapNameHint
                : NsmeBridgeSrgMember.reverseFieldName(c.hostMappings, obfOwner, obfName);
        if (mojmapOwner == null || mojmapName == null) {
            return null;
        }
        String mojmapDesc = c.hostMappings.fieldDesc.get(ProguardMappings.memberKey(
                mojmapOwner.replace('/', '.'), mojmapName, ""));
        return mojmapDesc == null ? null : forwardDesc(mojmapDesc, c);
    }

    /**
     * 映射面「请求 desc 是否为命名空间泄漏」（无加载器时的 {@link NsmeBridgeSrgMember#isForeignDescriptor}
     * 对偶，仅规则②）：引用类型 + 维数一致 + 类型名不同 + 请求名为 MC 命名空间（mojmap/Spigot）
     * 而宿主真实类型为非 MC 命名空间（obf）→ 泄漏；其余（JDK 类型、同为 MC 命名空间）不改写。
     */
    static boolean isForeignDescByMapping(String hostDesc, String requestedDesc) {
        if (hostDesc == null || requestedDesc == null) {
            return false;
        }
        int dims = 0;
        while (dims < requestedDesc.length() && requestedDesc.charAt(dims) == '[') {
            dims++;
        }
        int hostDims = 0;
        while (hostDims < hostDesc.length() && hostDesc.charAt(hostDims) == '[') {
            hostDims++;
        }
        if (dims != hostDims || dims >= requestedDesc.length() || requestedDesc.charAt(dims) != 'L'
                || hostDims >= hostDesc.length() || hostDesc.charAt(hostDims) != 'L') {
            return false;
        }
        int end = requestedDesc.indexOf(';', dims);
        int hostEnd = hostDesc.indexOf(';', hostDims);
        if (end < 0 || hostEnd < 0) {
            return false;
        }
        String wanted = requestedDesc.substring(dims + 1, end);
        String actual = hostDesc.substring(hostDims + 1, hostEnd);
        return !wanted.equals(actual)
                && NsmeBridgeSrgMember.isMinecraftNamespace(wanted)
                && !NsmeBridgeSrgMember.isMinecraftNamespace(actual);
    }

    /**
     * 字段宿主 desc（请求 desc → 宿主命名空间 desc）。序：① 宿主反射（
     * {@link NsmeBridgeSrgMember#findHostFieldDeep} 精确→容差；容差 pass 自带真实冲突拒绝）
     * → 字段真实类型；② 宿主映射（{@link #mappedFieldHostDesc}），仅当请求 desc 对该宿主 desc
     * 判定为泄漏才采信；③ 兜底：请求 desc 逐类型 classToObf 前向翻译（mojmap 类型 → obf；
     * Spigot 类名映射表不认，保持原样）。绝不臆造：三步均不可得时返回原 desc。
     */
    static String fieldHostDesc(HostContext c, String hostOwner, String hostName,
            String requestedDesc, String mojmapOwnerHint, String mojmapNameHint) {
        if (requestedDesc == null) {
            return null;
        }
        if (c.hostLoader != null && hostOwner != null && hostName != null) {
            Field f = NsmeBridgeSrgMember.findHostFieldDeep(c.hostLoader,
                    java.util.Collections.singletonList(hostOwner), hostName, requestedDesc);
            if (f != null) {
                return org.objectweb.asm.Type.getDescriptor(f.getType());
            }
        }
        String mapped = mappedFieldHostDesc(c, hostOwner, hostName, mojmapOwnerHint, mojmapNameHint);
        if (mapped != null && isForeignDescByMapping(mapped, requestedDesc)) {
            return mapped;
        }
        return forwardDesc(requestedDesc, c);
    }

    /** desc 改写咨询缓存（有界；"" = 无改写）。 */
    private static final java.util.Map<String, String> DESC_OVERRIDE_CACHE =
            new java.util.concurrent.ConcurrentHashMap<>();

    /** desc 改写日志去重集（每符号一行；有界）。 */
    private static final java.util.Set<String> DESC_REWRITE_LOGGED =
            java.util.concurrent.ConcurrentHashMap.newKeySet();

    /**
     * SA-5.5 翻译期消费入口（生产）：字段引用 (owner, name, requestedDesc) 的 requestedDesc 若为
     * 命名空间泄漏，返回宿主真实 desc（≠ requestedDesc，调用方只改 desc、owner/name 不动）；
     * 无泄漏 / 无法判定 / 真实类型冲突 → null。宿主映射与加载器取自已 boot 的 TranslationEngine
     * （{@link HostContext#live}；未 boot 恒 null）。
     */
    public static String hostFieldDescOverride(String ownerInternal, String fieldName,
            String requestedDesc) {
        return hostFieldDescOverride(HostContext.live(), ownerInternal, fieldName, requestedDesc);
    }

    /**
     * {@link #hostFieldDescOverride(String, String, String)} 的显式上下文形态（自检/接线方注入
     * 宿主加载器）。走 {@link #resolveQuiet}（不写逐符号 [NSME-RESOLVE] 行），命中改写时写一行
     * 去重 {@code [NSME-RESOLVE] desc-rewrite} 日志；有界缓存；全程吞异常。
     */
    public static String hostFieldDescOverride(HostContext ctx, String ownerInternal,
            String fieldName, String requestedDesc) {
        try {
            if (ownerInternal == null || fieldName == null || requestedDesc == null
                    || requestedDesc.isEmpty()) {
                return null;
            }
            String key = ownerInternal + "." + fieldName + ":" + requestedDesc;
            String cached = DESC_OVERRIDE_CACHE.get(key);
            if (cached != null) {
                return cached.isEmpty() ? null : cached;
            }
            String hostDesc = null;
            // 廉价门：只有 MC 命名空间类型才可能是泄漏（Spigot/mojmap 类名）；JDK/obf desc 直通
            if (requestedDesc.contains("Lnet/minecraft/") || requestedDesc.contains("Lcom/mojang/")) {
                Outcome out = resolveQuiet(new NsmeBridgeRegistry.MissingSymbol(ownerInternal, fieldName,
                        requestedDesc, true), ctx);
                if (out != null && out.resolved && out.hostDesc != null
                        && !out.hostDesc.equals(requestedDesc)) {
                    hostDesc = out.hostDesc;
                }
            }
            if (DESC_OVERRIDE_CACHE.size() < 4096) {
                DESC_OVERRIDE_CACHE.put(key, hostDesc == null ? "" : hostDesc);
            }
            if (hostDesc != null) {
                String logKey = "F:" + key;
                if (DESC_REWRITE_LOGGED.size() < 4096 && DESC_REWRITE_LOGGED.add(logKey)) {
                    NexusLogger.info(LOG_PREFIX + " desc-rewrite FIELD " + ownerInternal + "." + fieldName
                            + ":" + requestedDesc + " -> " + hostDesc
                            + " (namespace-leak; rewrite descriptor only, owner/name unchanged)");
                }
            }
            return hostDesc;
        } catch (Throwable t) {
            return null; // 咨询面：失败即不改写
        }
    }

    // ================= 亚族解析 =================

    /** TOP1/TOP2（及 MODLIB/UNKNOWN）：桩域 / 宿主域核验 API 面是否精确在位。
     * 首选 ASM 只读解析类字节（不加载、不链接、不初始化——桩类 extends 的 MC 父类在
     * 本链不可达时 Class.forName 会因链接失败而误报「owner 不可达」，自检实证）；
     * 资源流不可得时回退反射。 */
    private static Outcome resolveApiFace(NsmeBridgeRegistry.MissingSymbol s, String tag,
            NsmeBridgeRegistry.Namespace ns, HostContext c) {
        List<String> owners = ownerCandidates(s.owner, c);
        List<String> descs = descCandidates(s.desc, c);
        List<String> nearest = new ArrayList<>();
        boolean bytesSeen = false;
        for (ClassLoader loader : new ClassLoader[] {c.stubLoader, c.hostLoader}) {
            if (loader == null) {
                continue;
            }
            for (String owner : owners) {
                MemberScan scan = scanClassBytes(loader, owner);
                if (scan == null) {
                    continue;
                }
                bytesSeen = true;
                String path = "api-face-present:" + loaderTag(loader) + ":asm";
                if (INIT.equals(s.name)) {
                    for (String d : scan.ctors) {
                        if (descs.contains(d)) {
                            return new Outcome(tag, ns, true, owner, s.name, d, path, null, owners);
                        }
                    }
                    nearest.addAll(scan.ctors);
                } else if (s.field) {
                    String want = s.name + (s.desc == null ? "" : s.desc);
                    for (String f : scan.fields) {
                        if (f.equals(want) || descs.contains(f.substring(s.name.length()))) {
                            return new Outcome(tag, ns, true, owner, s.name,
                                    f.substring(s.name.length()), path, null, owners);
                        }
                    }
                    for (String f : scan.fields) {
                        if (f.startsWith(s.name)) {
                            nearest.add(f.substring(s.name.length()));
                        }
                    }
                } else {
                    for (String m : scan.methods) {
                        if (m.startsWith(s.name + "(")) {
                            String d = m.substring(s.name.length());
                            if (descs.contains(d)) {
                                return new Outcome(tag, ns, true, owner, s.name, d, path, null,
                                        owners);
                            }
                            nearest.add(d);
                        }
                    }
                }
            }
        }
        if (!bytesSeen) {
            // 回退：资源流不可得（自定义加载器）时反射核验（可能因链接失败而不可达）
            for (ClassLoader loader : new ClassLoader[] {c.stubLoader, c.hostLoader}) {
                if (loader == null) {
                    continue;
                }
                for (String owner : owners) {
                    Class<?> k = load(loader, owner);
                    if (k == null) {
                        continue;
                    }
                    bytesSeen = true;
                    Nearest n = new Nearest();
                    Executable exact = INIT.equals(s.name) ? findConstructor(k, descs, n)
                            : findMethod(k, s.name, descs, n);
                    if (exact != null) {
                        return new Outcome(tag, ns, true, k.getName().replace('.', '/'),
                                s.name, descriptorOf(exact),
                                "api-face-present:" + loaderTag(loader), null, owners);
                    }
                    if (s.field) {
                        Field f = findField(k, s.name, descs);
                        if (f != null) {
                            return new Outcome(tag, ns, true, k.getName().replace('.', '/'),
                                    s.name, fieldDesc(f),
                                    "api-face-present:" + loaderTag(loader), null, owners);
                        }
                    }
                    nearest.addAll(n.lines());
                }
            }
        }
        String hint;
        if (!bytesSeen) {
            hint = "API_GAP owner-bytes-absent on stub/host loaders (stub class missing or"
                    + " shaded copy) owners=" + owners;
        } else if (!nearest.isEmpty()) {
            hint = "API_GAP arity/desc-widening candidates=" + nearest
                    + " (add exact overload to kernel stub, then re-define cabin)";
        } else {
            hint = "API_GAP no same-name member on kernel stub (add " + s.name
                    + " overload to stub, then re-define cabin)";
        }
        // R4-5（SA-4.5）：可预定义缺员（NsmeBridgeConsumption 影子族）→ 可行动提示。
        String predef = predefinableBridgeHint(s);
        if (predef != null) {
            hint = hint + "; " + predef;
        }
        return new Outcome(tag, ns, false, null, null, null, "api-face", hint, owners);
    }

    /**
     * 可预定义缺员桥提示（R4-5）：符号命中 NsmeBridgeConsumption 影子族（configspec-configure /
     * forge-lazy-of / modconfigspec-definelist）时给出「学习 + 下一舱预定义影子」提示；未命中
     * 返回 null（不改变 MISS 判定）。直查 GAP_DEFS 而不经 dispatch——dispatch 会回到本桥
     * （api-face）resolve → resolveApiFace → 本提示 → dispatch 的递归（R4-5 自检 SOE 实证）。
     */
    static String predefinableBridgeHint(NsmeBridgeRegistry.MissingSymbol s) {
        try {
            String gapId = NsmeBridgeConsumption.predefinableGapId(s);
            if (gapId != null) {
                return "predefinable-bridge=" + gapId
                        + " (learn from diagnostic; shadow defined into next cabin at define time)";
            }
        } catch (Throwable ignored) {
            // 提示面：失败即无提示
        }
        return null;
    }

    /** 类字节成员表（ASM 只读；name+desc 形态，构造器单列）。 */
    static final class MemberScan {
        final List<String> methods = new ArrayList<>();
        final List<String> ctors = new ArrayList<>();
        final List<String> fields = new ArrayList<>();
    }

    /** 经加载器资源流读类字节并解析成员表（不加载不链接；任何失败返回 null）。 */
    static MemberScan scanClassBytes(ClassLoader loader, String ownerInternal) {
        if (loader == null || ownerInternal == null || ownerInternal.isEmpty()) {
            return null;
        }
        try (java.io.InputStream in = loader.getResourceAsStream(ownerInternal + ".class")) {
            if (in == null) {
                return null;
            }
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
            MemberScan scan = new MemberScan();
            new org.objectweb.asm.ClassReader(out.toByteArray())
                    .accept(new org.objectweb.asm.ClassVisitor(org.objectweb.asm.Opcodes.ASM9,
                            null) {
                        @Override
                        public org.objectweb.asm.MethodVisitor visitMethod(int access,
                                String name, String desc, String sig, String[] ex) {
                            if (INIT.equals(name)) {
                                scan.ctors.add(desc); // 构造器单列裸 desc（<init> 前缀不参与匹配）
                            } else {
                                scan.methods.add(name + desc);
                            }
                            return null;
                        }

                        @Override
                        public org.objectweb.asm.FieldVisitor visitField(int access,
                                String name, String desc, String sig, Object value) {
                            scan.fields.add(name + desc);
                            return null;
                        }
                    }, org.objectweb.asm.ClassReader.SKIP_CODE
                            | org.objectweb.asm.ClassReader.SKIP_DEBUG
                            | org.objectweb.asm.ClassReader.SKIP_FRAMES);
            return scan;
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * TOP3：mojmap 成员名残留于 obf/异构 owner。
     *
     * <p>SA-5.5（Dynmap dfy.q NSFE 最后一公里）：字段面 hostDesc 不再回传请求 desc，而是宿主
     * 真实 desc。梯：L1 映射前查（mojmap 名→obf 名；字段 hostDesc 经 {@link #fieldHostDesc} 翻译）
     * → L2a 字段反射（宿主加载器：{@link NsmeBridgeFabricMember#findHostFieldDeep} 门面 = mojmap 名
     * 链 B + 纯 obf 直查容差；身份链 {@link NsmeBridgeSrgMember#findHostFieldObfDirect} 给
     * hostOwner/hostName/hostDesc）→ L2b 方法反射（既有）→ L2c 字段映射 obf 直查（无加载器：
     * (a) obfToClass 反查 owner、(b) memberToObf 反向索引取 mojmap 名、fieldDesc 取 mojmap desc、
     * classToObf 前向译；仅请求 desc 判定为泄漏时成立）。真实类型冲突在各层均不改写。</p>
     */
    private static Outcome resolveMojmapOnObf(NsmeBridgeRegistry.MissingSymbol s, String tag,
            NsmeBridgeRegistry.Namespace ns, HostContext c) {
        List<String> owners = ownerCandidates(s.owner, c);
        List<String> descs = descCandidates(s.desc, c);
        // L1：mojmap owner + mojmap 名 + args（desc 反译为 mojmap 限定）→ 宿主 obf 名
        for (String owner : owners) {
            for (String desc : descs) {
                String obf = memberToObf(owner, s.name, desc, s.field, c);
                if (obf != null) {
                    String hostOwner = hostObfOwner(owner, c);
                    String hostDesc = s.desc;
                    String path = "mojmap-member-forward";
                    if (s.field) {
                        hostDesc = fieldHostDesc(c, hostOwner, obf, s.desc, owner, s.name);
                        if (hostDesc != null && !hostDesc.equals(s.desc)) {
                            path += "+desc-rewrite";
                        }
                    }
                    return new Outcome(tag, ns, true, hostOwner, obf, hostDesc, path, null, owners);
                }
            }
        }
        // L2a（SA-5.5）：字段反射——宿主加载器上 mojmap 名链 B / 纯 obf 直查（SA-4.6 门面），
        // 身份链给出宿主 desc（Dynmap 实证：dfy.q + 泄漏 desc → hostDesc=Ljs;）
        if (c.hostLoader != null && s.field) {
            NsmeBridgeRegistry.ProguardMappingsHost view = viewOf(c.hostMappings);
            for (String owner : owners) {
                String obfOwner = hostObfOwner(owner, c);
                for (String desc : descs) {
                    Field f = NsmeBridgeFabricMember.findHostFieldDeep(c.hostLoader, view, obfOwner,
                            s.name, desc);
                    if (f == null) {
                        continue;
                    }
                    NsmeBridgeSrgMember.ObfDirectField chain = c.hostMappings != null
                            ? NsmeBridgeSrgMember.findHostFieldObfDirect(c.hostLoader, c.hostMappings,
                                    obfOwner, f.getName(), desc)
                            : NsmeBridgeSrgMember.findHostFieldObfDirect(c.hostLoader, view,
                                    obfOwner, f.getName(), desc);
                    String hostOwner = chain != null ? chain.hostOwner
                            : f.getDeclaringClass().getName().replace('.', '/');
                    String hostName = chain != null ? chain.hostName : f.getName();
                    String hostDesc = chain != null ? chain.hostDesc
                            : org.objectweb.asm.Type.getDescriptor(f.getType());
                    String path = "reflection-field:"
                            + (chain != null ? chain.path
                                    : hostDesc.equals(s.desc) ? "exact" : "desc-leak");
                    return new Outcome(tag, ns, true, hostOwner, hostName, hostDesc, path, null, owners);
                }
            }
        }
        // L2b：宿主 mojmap 运行时（NeoForge 生产格式）或父类/接口声明——反射深查（方法）
        if (c.hostLoader != null && !s.field) {
            for (String desc : descs) {
                Method m = NsmeBridgeSrgMember.findHostMethodDeep(c.hostLoader, owners,
                        s.name, desc);
                if (m != null) {
                    return new Outcome(tag, ns, true,
                            m.getDeclaringClass().getName().replace('.', '/'), s.name,
                            org.objectweb.asm.Type.getMethodDescriptor(m),
                            "reflection-hierarchy", null, owners);
                }
            }
        }
        // L2c（SA-5.5）：字段映射 obf 直查——无加载器时仅凭宿主映射给出宿主 desc（翻译期消费面）；
        // 仅当请求 desc 对映射宿主 desc 判定为命名空间泄漏才成立（真实冲突不改写）
        if (s.field && c.hostMappings != null) {
            for (String owner : owners) {
                String obfOwner = hostObfOwner(owner, c);
                String hostDesc = mappedFieldHostDesc(c, obfOwner, s.name, null, null);
                if (hostDesc != null && isForeignDescByMapping(hostDesc, s.desc)) {
                    return new Outcome(tag, ns, true, obfOwner, s.name, hostDesc,
                            "mapping-obf-direct(desc-leak)", null, owners);
                }
            }
        }
        return new Outcome(tag, ns, false, null, null, null, "mojmap-member-forward",
                "mojmap member not resolvable for owners=" + owners
                        + " descs=" + descs + " (host mapping lacks owner/member)", owners);
    }

    /** TOP3（SRG 方法）/TOP5（SRG 字段）。 */
    private static Outcome resolveSrg(NsmeBridgeRegistry.MissingSymbol s, String tag,
            NsmeBridgeRegistry.Namespace ns, HostContext c) {
        List<String> owners = ownerCandidates(s.owner, c);
        List<String> descs = descCandidates(s.desc, c);
        // L1：TSRG 链三级（全局键→desc 反译→owner 键→args-only 容差）
        if (c.srgChain != null) {
            for (String owner : owners) {
                for (String desc : descs) {
                    String host = s.field
                            ? NsmeBridgeSrgMember.resolveFieldName(c.srgChain, c.hostMappings,
                                    owner, s.name, desc)
                            : NsmeBridgeSrgMember.resolveMethodName(c.srgChain, c.hostMappings,
                                    owner, s.name, desc);
                    if (host != null) {
                        return new Outcome(tag, ns, true, hostObfOwner(owner, c), host,
                                s.desc, "srg-chain", null, owners);
                    }
                }
            }
        }
        // L2：跨版语义适配表（宿主版成员改名/形变）
        String hint = null;
        try {
            HostMemberAdapter.Adaptation a = HostMemberAdapter.bySrgId(s.name);
            if (a != null) {
                if (a.directlyAdaptable()) {
                    String obf = memberToObf(a.hostOwner, a.hostName, a.hostDesc, s.field, c);
                    if (obf != null) {
                        return new Outcome(tag, ns, true, hostObfOwner(a.hostOwner, c), obf,
                                a.hostDesc, "host-adapter:" + a.kind, null, owners);
                    }
                    hint = "host-adapter " + a.kind + " successor " + a.hostName + " not on host mapping";
                } else if (a.kind == HostMemberAdapter.AdaptKind.SEMANTIC_SHIFT) {
                    hint = "SEMANTIC_SHIFT bridge required: " + a.bridge;
                } else {
                    hint = "DELETED on host: " + a.bridge;
                }
            }
        } catch (Throwable ignored) {
            hint = null;
        }
        // L3：反射深查（SRG 运行时 Forge 宿主或已预改名场景：按原名在宿主层级查找）
        if (c.hostLoader != null) {
            for (String desc : descs) {
                if (s.field) {
                    Field f = NsmeBridgeSrgMember.findHostFieldDeep(c.hostLoader, owners,
                            s.name, desc);
                    if (f != null) {
                        return new Outcome(tag, ns, true,
                                f.getDeclaringClass().getName().replace('.', '/'), s.name,
                                fieldDesc(f), "reflection-hierarchy", null, owners);
                    }
                } else {
                    Method m = NsmeBridgeSrgMember.findHostMethodDeep(c.hostLoader, owners,
                            s.name, desc);
                    if (m != null) {
                        return new Outcome(tag, ns, true,
                                m.getDeclaringClass().getName().replace('.', '/'), s.name,
                                org.objectweb.asm.Type.getMethodDescriptor(m),
                                "reflection-hierarchy", null, owners);
                    }
                }
            }
        }
        if (hint == null) {
            hint = (c.srgChain == null ? "srg-chain NOT armed; " : "srg-chain miss; ")
                    + "owners=" + owners + " descs=" + descs;
        }
        return new Outcome(tag, ns, false, null, null, null, "srg-chain+adapter", hint, owners);
    }

    /** TOP4：Fabric intermediary 成员残留。 */
    private static Outcome resolveIntermediary(NsmeBridgeRegistry.MissingSymbol s, String tag,
            NsmeBridgeRegistry.Namespace ns, HostContext c) {
        List<String> owners = ownerCandidates(s.owner, c);
        List<String> descs = descCandidates(s.desc, c);
        for (String owner : owners) {
            // 宿主加载器可达：沿真实类层级 BFS 上溯（调用点 owner ≠ 声明类的继承引用面）
            if (c.hostLoader != null) {
                for (String desc : descs) {
                    String host = s.field
                            ? NsmeBridgeFabricMember.resolveFieldName(c.hostLoader, owner,
                                    s.name, desc)
                            : NsmeBridgeFabricMember.resolveMethodName(c.hostLoader, owner,
                                    s.name, desc);
                    if (host != null) {
                        return new Outcome(tag, ns, true, owner, host, s.desc,
                                "tiny-intermediary+hierarchy", null, owners);
                    }
                }
            }
            for (String desc : descs) {
                String host = NsmeBridgeFabricMember.resolveIntermediaryMember(
                        c.hostMappings, owner, s.name, desc);
                if (host != null) {
                    return new Outcome(tag, ns, true, owner, host, s.desc,
                            "tiny-intermediary", null, owners);
                }
            }
        }
        String data;
        try {
            data = NsmeBridgeFabricMember.hasTinyData() ? "tiny data mounted" : "tiny data NOT mounted";
        } catch (Throwable t) {
            data = "tiny data status unknown";
        }
        return new Outcome(tag, ns, false, null, null, null, "tiny-intermediary",
                data + "; owners=" + owners + " (intermediary id stable across versions)", owners);
    }

    // ================= 反射工具（只读；全部吞异常） =================

    /** 最近似候选（诊断 hint 用）。 */
    static final class Nearest {
        final List<String> lines = new ArrayList<>();

        void add(Executable e) {
            lines.add(descriptorOf(e));
        }

        List<String> lines() {
            return lines;
        }
    }

    /** 类自身（不含层级）精确构造器查找；同名邻近形态记入 nearest。 */
    static Constructor<?> findConstructor(Class<?> k, List<String> descs, Nearest nearest) {
        try {
            for (Constructor<?> ctor : k.getDeclaredConstructors()) {
                String d = org.objectweb.asm.Type.getConstructorDescriptor(ctor);
                if (descs.contains(d)) {
                    ctor.setAccessible(true);
                    return ctor;
                }
                nearest.add(ctor);
            }
        } catch (Throwable ignored) {
            // 直通
        }
        return null;
    }

    /** 类自身精确方法查找；同名邻近形态记入 nearest。 */
    static Method findMethod(Class<?> k, String name, List<String> descs, Nearest nearest) {
        try {
            for (Method m : k.getDeclaredMethods()) {
                if (!m.getName().equals(name)) {
                    continue;
                }
                String d = org.objectweb.asm.Type.getMethodDescriptor(m);
                if (descs.contains(d)) {
                    m.setAccessible(true);
                    return m;
                }
                nearest.add(m);
            }
        } catch (Throwable ignored) {
            // 直通
        }
        return null;
    }

    /** 类自身精确字段查找（类型 desc 任一候选）。 */
    static Field findField(Class<?> k, String name, List<String> descs) {
        try {
            for (Field f : k.getDeclaredFields()) {
                if (f.getName().equals(name) && descs.contains(fieldDesc(f))) {
                    f.setAccessible(true);
                    return f;
                }
            }
        } catch (Throwable ignored) {
            // 直通
        }
        return null;
    }

    static String descriptorOf(Executable e) {
        try {
            return e instanceof Constructor
                    ? org.objectweb.asm.Type.getConstructorDescriptor((Constructor<?>) e)
                    : org.objectweb.asm.Type.getMethodDescriptor((Method) e);
        } catch (Throwable t) {
            return "?";
        }
    }

    static String fieldDesc(Field f) {
        try {
            // SA-5.5：ASM Type 口径（原/数组维数正确；旧实现恒加 L...; 对 int/数组字段失真）
            return org.objectweb.asm.Type.getDescriptor(f.getType());
        } catch (Throwable t) {
            return "?";
        }
    }

    static Class<?> load(ClassLoader loader, String internal) {
        if (loader == null || internal == null || internal.isEmpty()) {
            return null;
        }
        try {
            return Class.forName(internal.replace('/', '.'), false, loader);
        } catch (Throwable t) {
            return null;
        }
    }

    static String loaderTag(ClassLoader loader) {
        try {
            return loader == NsmeTopPatternResolver.class.getClassLoader() ? "stub" : "host";
        } catch (Throwable t) {
            return "host";
        }
    }

    /** args-only："(La/b/C;I)V" -> "(La/b/C;I)"。 */
    static String argsOnly(String desc) {
        if (desc == null) {
            return "";
        }
        int close = desc.indexOf(')');
        return close >= 0 ? desc.substring(0, close + 1) : desc;
    }

    // ================= 自检（纯 JVM；data/mappings 在位时用真实映射） =================

    /**
     * 自检：Top-5 真实诊断原文（V8.0 逐字提取）→ parse/classify/topTag 断言；
     * data/mappings 在位时追加真实映射解析断言（TOP3 mojmap 前向映射 on 1.21.1、
     * TOP1/TOP2 桩域在位）。返回单行 PASS/FAIL。
     */
    public static String selfTest(java.nio.file.Path home) {
        List<String> fails = new ArrayList<>();
        try {
            String[] diags = {
                "java.lang.NoSuchMethodError: 'int org.bukkit.scheduler.BukkitScheduler"
                        + ".scheduleSyncDelayedTask(org.bukkit.plugin.Plugin, java.lang.Runnable)'",
                "java.lang.NoSuchMethodError: 'void net.neoforged.neoforge.client.gui"
                        + ".ConfigurationScreen.<init>(net.neoforged.fml.ModContainer,"
                        + " net.minecraft.client.gui.screens.Screen)'",
                "java.lang.NoSuchMethodError: 'ahg ahg.fromNamespaceAndPath(java.lang.String,"
                        + " java.lang.String)'",
                "java.lang.NoSuchMethodError: 'java.lang.String akr.m_135827_()'",
                "java.lang.NoSuchMethodError: 'java.lang.String x.m_137492_(java.lang.String, vk)'",
                "java.lang.NoSuchFieldError: Class dga does not have member field 'dfy field_10369'",
                "java.lang.NoSuchFieldError: Class ctb does not have member field 'akq f_256750_'",
            };
            String[] tags = {"TOP1-BUKKIT-API", "TOP2-API-CTOR", "TOP3-MOJMAP-ON-OBF",
                "TOP3-SRG-METHOD", "TOP3-SRG-METHOD", "TOP4-INTERMEDIARY-FIELD",
                "TOP5-SRG-FIELD"};
            for (int i = 0; i < diags.length; i++) {
                NsmeBridgeRegistry.MissingSymbol s = NsmeBridgeRegistry.parse(diags[i]);
                String tag = s == null ? "null" : topTag(s, NsmeBridgeRegistry.classify(s));
                if (s == null || !tags[i].equals(tag)) {
                    fails.add("diag#" + i + " tag=" + tag + " expected=" + tags[i]);
                }
            }
            // 非构造器 form 的 owner 归一：null 安全
            if (!ownerCandidates(null, HostContext.empty()).isEmpty()
                    || !descCandidates("", HostContext.empty()).isEmpty()) {
                fails.add("null/empty candidates not empty");
            }
            java.nio.file.Path mappings = home == null ? null
                    : home.resolve("data").resolve("mappings");
            java.nio.file.Path hostFile = mappings == null ? null
                    : mappings.resolve("1.21.1_server_mappings.txt");
            if (hostFile != null && java.nio.file.Files.isRegularFile(hostFile)) {
                ProguardMappings host = ProguardMappings.loadCached(hostFile);
                HostContext ctx = new HostContext(host, null, null, HostContext.stubDomainLoader());
                // TOP3：宿主 obf owner akr(=ResourceLocation 1.21.1) + mojmap 名 → obf 名
                Outcome o = resolveDiagnostic("NoSuchMethodError: 'akr akr.fromNamespaceAndPath"
                        + "(java.lang.String, java.lang.String)'", ctx);
                if (o == null || !o.resolved || !"a".equals(o.hostName)
                        || !"akr".equals(o.hostOwner)) {
                    fails.add("TOP3 mojmap-on-obf on 1.21.1: " + (o == null ? "null" : o.toLog(null)));
                }
                // TOP3：mojmap owner 形态 → obf owner 前向映射（owner 归一 O 步）
                Outcome o2 = resolve(new NsmeBridgeRegistry.MissingSymbol(
                        "net/minecraft/resources/ResourceLocation", "tryParse",
                        "(Ljava/lang/String;)Lnet/minecraft/resources/ResourceLocation;", false),
                        ctx);
                if (o2 == null || !o2.resolved || !"akr".equals(o2.hostOwner)) {
                    fails.add("TOP3 forward-owner: " + (o2 == null ? "null" : o2.toLog(null)));
                }
                // SA-5.5（Dynmap dfy.q NSFE 最后一公里）：字段面 hostDesc 消费——无加载器、仅宿主映射
                // （1.21.1：Block=dfy、BLOCK_STATE_REGISTRY=q、IdMapper=js；泄漏 desc 为 Spigot 类名）
                String leaked = "Lnet/minecraft/core/RegistryBlockID;";
                Outcome f1 = resolve(new NsmeBridgeRegistry.MissingSymbol("dfy", "q", leaked, true), ctx);
                if (f1 == null || !f1.resolved || !"dfy".equals(f1.hostOwner) || !"q".equals(f1.hostName)
                        || !"Ljs;".equals(f1.hostDesc)) {
                    fails.add("SA-5.5 obf-direct dfy.q desc-rewrite: "
                            + (f1 == null ? "null" : f1.toLog(null)));
                }
                Outcome f2 = resolve(new NsmeBridgeRegistry.MissingSymbol(
                        "net/minecraft/world/level/block/Block", "BLOCK_STATE_REGISTRY", leaked, true), ctx);
                if (f2 == null || !f2.resolved || !"dfy".equals(f2.hostOwner) || !"q".equals(f2.hostName)
                        || !"Ljs;".equals(f2.hostDesc)) {
                    fails.add("SA-5.5 mojmap-name BLOCK_STATE_REGISTRY desc-rewrite: "
                            + (f2 == null ? "null" : f2.toLog(null)));
                }
                Outcome f3 = resolve(new NsmeBridgeRegistry.MissingSymbol("dfy", "q",
                        "Lnet/minecraft/core/IdMapper;", true), ctx);
                if (f3 == null || !f3.resolved || !"Ljs;".equals(f3.hostDesc)) {
                    fails.add("SA-5.5 mojmap-desc IdMapper desc-rewrite: "
                            + (f3 == null ? "null" : f3.toLog(null)));
                }
                // 负向：真实类型冲突 / 不存在的字段名——无加载器时映射路径也不得改写（MISS）
                Outcome f4 = resolve(new NsmeBridgeRegistry.MissingSymbol("dfy", "q",
                        "Ljava/lang/String;", true), ctx);
                Outcome f5 = resolve(new NsmeBridgeRegistry.MissingSymbol("dfy", "zz", leaked, true), ctx);
                if (f4 == null || f4.resolved || f5 == null || f5.resolved) {
                    fails.add("SA-5.5 genuine conflict / unknown name must stay MISS: "
                            + (f4 == null ? null : f4.toLog(null)) + " | " + (f5 == null ? null : f5.toLog(null)));
                }
                // BridgePlan 携带 hostDesc；旧四参构造器兼容（hostDesc=null）
                NsmeBridgeRegistry.BridgePlan fp = planOf(new NsmeBridgeRegistry.MissingSymbol(
                        "dfy", "q", leaked, true), ctx);
                NsmeBridgeRegistry.BridgePlan legacy = new NsmeBridgeRegistry.BridgePlan(
                        "x", "o", "n", "p");
                if (fp == null || !"Ljs;".equals(fp.hostDesc) || !fp.hostDescDiffers(leaked)
                        || fp.hostDescDiffers("Ljs;") || legacy.hostDesc != null
                        || legacy.hostDescDiffers(leaked) || !legacy.resolved()) {
                    fails.add("SA-5.5 BridgePlan hostDesc: " + (fp == null ? "null" : fp.hostDesc)
                            + " legacy=" + legacy.hostDesc);
                }
                // 翻译期咨询入口：泄漏 desc → 宿主 desc；已正确 desc / 真实冲突 → null
                String override = hostFieldDescOverride(ctx, "dfy", "q", leaked);
                if (!"Ljs;".equals(override) || hostFieldDescOverride(ctx, "dfy", "q", "Ljs;") != null
                        || hostFieldDescOverride(ctx, "dfy", "q", "Ljava/lang/String;") != null
                        || hostFieldDescOverride(ctx, "dfy", "zz", leaked) != null) {
                    fails.add("SA-5.5 hostFieldDescOverride: " + override);
                }
                // TOP1：内核桩域精确在位（resolved 路径 api-face-present:stub:asm）
                Outcome b = resolveDiagnostic(diags[0], ctx);
                if (b == null || !b.resolved || !b.path.startsWith("api-face-present")) {
                    fails.add("TOP1 bukkit stub face: " + (b == null ? "null" : b.toLog(null)));
                }
                // TOP2：构造器面按本链内核桩字节如实判定——源码（V9.5）含 (ModContainer,
                // Screen) 形；若运行所用 kernel jar 陈旧（dist 实证：仅 (Screen,IConfigSpec)
                // 形）则必须 MISS + API_GAP hint（绝不把缺失构造器误报为 resolved）。
                Outcome cc = resolveDiagnostic(diags[1], ctx);
                if (cc == null || !(cc.resolved ? cc.path.startsWith("api-face-present")
                        : cc.hint != null && cc.hint.contains("API_GAP"))) {
                    fails.add("TOP2 ctor stub face: " + (cc == null ? "null" : cc.toLog(null)));
                }
                // ASM 构造器扫描正向实证（JDK 类，环境无关）：String([B,int,int,String])
                MemberScan js = scanClassBytes(ClassLoader.getPlatformClassLoader(), "java/lang/String");
                if (js == null || !js.ctors.contains("([BIILjava/lang/String;)V")) {
                    fails.add("asm ctor scan on java/lang/String: "
                            + (js == null ? "null" : js.ctors));
                }
                // R4-5（SA-4.5）：FarmersDelight-1.21.1 真实诊断（ForgeKernel.loadMod 口径拼接）
                // → MODLIB_API / TOP2-API-FACE；桩缺 defineList → MISS + API_GAP hint 含
                // predefinable-bridge=modconfigspec-definelist（影子族学习面可行动提示）；
                // 桩已根修（含 defineList）→ resolved api-face-present 亦为正确形态。
                String fdDiag = "MODLIB_API: load failed at CONSTRUCT [LINKAGE_MEMBER_MISSING]: all 1"
                        + " injectable constructor(s) threw; first failure: java.lang.NoSuchMethodError:"
                        + " 'net.neoforged.neoforge.common.ModConfigSpec$ConfigValue net.neoforged."
                        + "neoforge.common.ModConfigSpec$Builder.defineList(java.lang.String, java.util.List,"
                        + " java.util.function.Supplier, java.util.function.Predicate)' | [FORGE]"
                        + " mod=farmersdelight stage=CONSTRUCT verdict=LINKAGE_MEMBER_MISSING"
                        + " class=vectorwing.farmersdelight.FarmersDelight cause=java.lang.NoSuchMethodError:"
                        + " 'net.neoforged.neoforge.common.ModConfigSpec$ConfigValue net.neoforged.neoforge."
                        + "common.ModConfigSpec$Builder.defineList(java.lang.String, java.util.List,"
                        + " java.util.function.Supplier, java.util.function.Predicate)' at vectorwing."
                        + "farmersdelight.common.Configuration.<clinit>(Configuration.java:66) | ; ctor=#1"
                        + "(IEventBus,ModContainer)";
                NsmeBridgeRegistry.MissingSymbol fds = parseWellFormed(fdDiag);
                if (fds == null || !"TOP2-API-FACE".equals(topTag(fds, NsmeBridgeRegistry.classify(fds)))
                        || NsmeBridgeRegistry.classify(fds) != NsmeBridgeRegistry.Namespace.MODLIB_API
                        || !"defineList".equals(fds.name)) {
                    fails.add("R4-5 fd diag parse/classify: " + fds);
                }
                Outcome fdOut = resolveDiagnostic(fdDiag, ctx);
                boolean fdBridgeable = fdOut != null && !fdOut.resolved && fdOut.hint != null
                        && fdOut.hint.contains("predefinable-bridge=modconfigspec-definelist");
                if (fdOut == null || !(fdOut.resolved
                        ? fdOut.path.startsWith("api-face-present") : fdBridgeable)) {
                    fails.add("R4-5 fd diag face: " + (fdOut == null ? "null" : fdOut.toLog(null)));
                }
                // R4-5：截断形态（首个 NSME 闭括号+闭引号被 shortCause 截掉）→ 原 parse 得
                // 跨段乱码 desc，parseWellFormed 提取后文完整签名仍精确到 defineList 四参 desc。
                String fdTruncated = fdDiag.replace("java.util.function.Predicate)' | [FORGE]",
                        "java.util.function.Predicate... <- java.lang.NoSuchMethodError: 'net.neoforged."
                                + "neoforge.common.ModConfigSpec$ConfigValue net.neoforged.neoforge.common."
                                + "ModConfigSpec$Builder.defineList(java.lang.String, java.util.List,"
                                + " java.util.function.Supplier, java.util.function.Predicate)' | [FORGE]");
                NsmeBridgeRegistry.MissingSymbol fdr = parseWellFormed(fdTruncated);
                if (fdr == null || !wellFormed(fdr) || !"defineList".equals(fdr.name)
                        || !fdr.desc.endsWith("Lnet/neoforged/neoforge/common/ModConfigSpec$ConfigValue;")) {
                    fails.add("R4-5 truncated diag parse: " + fdr);
                }
                // 构造器面 resolved 正向实证（本链类，隐式私有无参构造；不依赖 dist 桩版本）
                Outcome pc = resolve(new NsmeBridgeRegistry.MissingSymbol(
                        "nexus/translate/nsme/HostMemberAdapter", INIT, "()V", false), ctx);
                if (pc == null || !pc.resolved || !pc.path.startsWith("api-face-present")) {
                    fails.add("ctor-face positive: " + (pc == null ? "null" : pc.toLog(null)));
                }
                // MISS 面零抛出：SRG 链未挂载 → MISS + hint（不臆造）
                Outcome m = resolveDiagnostic(diags[4], ctx);
                if (m == null || m.resolved || m.hint == null) {
                    fails.add("SRG miss face must be MISS with hint: "
                            + (m == null ? "null" : m.toLog(null)));
                }
                // TSRG 链在位（mcp_config_1.20.1.zip + 1.20.1 client mappings——与生产
                // crossVersionBridge 同源）→ TOP3-SRG / TOP5 真实链解析（1.21.1 宿主 obf 实证）
                java.nio.file.Path tsrg = mappings.resolve("mcp_config_1.20.1.zip");
                java.nio.file.Path modFile = mappings.resolve("1.20.1_client_mappings.txt");
                if (java.nio.file.Files.isRegularFile(tsrg)
                        && java.nio.file.Files.isRegularFile(modFile)) {
                    ForgeSrgRemapper chain = ForgeSrgRemapper.build(tsrg,
                            ProguardMappings.loadCached(modFile), host);
                    HostContext sctx = new HostContext(host, chain, null,
                            HostContext.stubDomainLoader());
                    String[][] srgCases = {
                        {"NoSuchMethodError: 'java.lang.String akr.m_135827_()'", "b",
                            "TOP3 srg getNamespace"},
                        // m_130070_ = FriendlyByteBuf.writeUtf(String)（tsrg 行 sf=1.20.1
                        // FriendlyByteBuf obf；宿主 1.21.1 vw=FriendlyByteBuf，writeUtf->a）
                        {"NoSuchMethodError: 'vw vw.m_130070_(java.lang.String)'", "a",
                            "TOP3 srg writeUtf"},
                        {"NoSuchFieldError: Class ctb does not have member field 'akq f_256750_'",
                            "i", "TOP5 srg field SEARCH"},
                        {"NoSuchMethodError: 'java.lang.String ad.m_137492_(java.lang.String,"
                                + " akr)'", "a", "TOP3 srg makeDescriptionId"},
                    };
                    for (String[] sc : srgCases) {
                        Outcome so = resolveDiagnostic(sc[0], sctx);
                        if (so == null || !so.resolved || !sc[1].equals(so.hostName)) {
                            fails.add(sc[2] + ": " + (so == null ? "null" : so.toLog(null)));
                        }
                    }
                } else {
                    NexusLogger.info(LOG_PREFIX + " selftest: SKIP srg-chain checks"
                            + " (mcp_config_1.20.1.zip / 1.20.1_client_mappings.txt absent)");
                }
                // TOP4：宿主版 tiny v2 在位且未挂载他版 → intermediary 字段真实解析
                // （1.21.1 tiny：c dga net/minecraft/class_2246；field_10369 -> kN，Ldfy;）
                java.nio.file.Path tiny = mappings.resolve("fabric_intermediary_1.21.1.tiny");
                if (java.nio.file.Files.isRegularFile(tiny)
                        && !NsmeBridgeFabricMember.hasTinyData()) {
                    if (NsmeBridgeFabricMember.tinyMappings(tiny)) {
                        Outcome t4 = resolveDiagnostic("java.lang.NoSuchFieldError: Class dga"
                                + " does not have member field 'dfy field_10369'", ctx);
                        if (t4 == null || !t4.resolved || !"kN".equals(t4.hostName)) {
                            fails.add("TOP4 intermediary field_10369: "
                                    + (t4 == null ? "null" : t4.toLog(null)));
                        }
                    } else {
                        fails.add("TOP4 tiny mount failed: " + tiny.getFileName());
                    }
                } else {
                    NexusLogger.info(LOG_PREFIX + " selftest: SKIP intermediary checks"
                            + " (tiny absent or another version already mounted)");
                }
            } else {
                NexusLogger.info(LOG_PREFIX + " selftest: SKIP mapping-backed checks"
                        + " (data/mappings/1.21.1_server_mappings.txt absent)");
            }
        } catch (Throwable t) {
            fails.add("exception: " + t);
        }
        String line = LOG_PREFIX + " self-test: " + (fails.isEmpty() ? "PASS" : "FAIL")
                + (fails.isEmpty() ? "" : " " + fails);
        NexusLogger.info(line);
        return line;
    }

    public static void main(String[] args) {
        selfTest(args.length > 0 ? java.nio.file.Path.of(args[0]) : java.nio.file.Path.of("."));
    }

    private NsmeTopPatternResolver() {
    }
}
