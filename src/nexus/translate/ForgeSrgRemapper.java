package nexus.translate;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.zip.ZipFile;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.Remapper;

import nexus.core.NexusLogger;

/**
 * ForgeSrgRemapper（v3 生态补全）：Forge 1.20.1- 生产 mod 的 SRG 命名空间
 * 三段映射链。
 *
 * 真实事实链（全部官方数据源 + 语料 jar 勘验，无一臆造）：
 *   mod 字节码命名空间随时代不同（语料实证：TConstruct-1.16.5 与
 *   Mekanism-1.20.1 javap 勘验）——
 *     TSRG1 时代（1.16.5，SRG 运行时）：类引用 = SRG 类名
 *       （net/minecraft/block/...，joined.tsrg 第 2 列），成员 = func_/field_，
 *       描述符 = SRG 类名限定
 *     TSRG2 时代（1.17+，official 运行时）：类引用 = mojmap 类名
 *       （net/minecraft/world/...），成员 = m_/f_，描述符 = mojmap 类名限定；
 *       joined.tsrg 第 2 列的 net/minecraft/src/C_XXXXX_ 类名在生产 mod 字节码中
 *       零引用（Mekanism 全 jar 勘验 0 处）。
 *   跨版本宿主加载需要：
 *     类：  obf(mod 版) -> [mod 版官方 ProGuard 逆映射] -> mojmap
 *            -> [宿主版官方 ProGuard] -> obf(宿主)
 *     成员： srg -> [mod 版 MCPConfig joined.tsrg：srg -> obf(mod版)+obfDesc]
 *            -> [obfDesc 译为 mojmapDesc 后查 mod 版 ProGuard 逆索引] -> mojmapName
 *            -> [宿主 ProGuard] -> obf(宿主)
 *   成员键位（T3-O 修复）：tiny-remapper Member(owner, name, desc) 必须以
 *   MOD 字节码命名空间成键，否则三键全不命中、成员重映射 100% 空转。
 *   ——按 tsrg2 头行自适应：TSRG1→SRG 命名空间键，TSRG2→mojmap 命名空间键。
 *
 * 数据源（SHA1 校验下载）：
 *   tsrg  : maven.minecraftforge.net de.oceanlabs.mcp:mcp_config 的 config/joined.tsrg
 *           （实测行格式：类行 "obfInternal srgFqcn"；字段行 "obfName srgName"；
 *             方法行 "obfName obfDesc srgName"——列序由真实文件勘验，非猜测；
 *             TSRG2 变体各行尾多一列 id，另有 "tsrg2 obf srg id" 头行与
 *             "\t\tstatic"/"\t\t<lv> <obf> p_XXX_ <id>" 元行——均无害跳过）
 *   proguard : Mojang 官方 server_mappings（ProguardMappings 解析）
 *
 * R1-6 运行时链路强化（v9.6）：
 *   - 成员解析全链 resolveMethod/resolveField：SRG owner 精确键 -> SRG 全局
 *     desc 键 -> SRG 名称全局键（srg id 唯一，desc 失配兜底）-> mojmap 阶段
 *     （owner/desc 译 mojmap 后查宿主 ProGuard）-> 原名。任一级 miss 只记
 *     日志（owner/name/desc 三元组，去重限量防风暴），绝不抛异常中断加载。
 *   - 全局键 desc 形态变体：同一成员预置 SRG 时代 / mojmap / mod 版 obf /
 *     宿主 obf 四形态 desc 键——jar 级重映射后残留 SRG 名的二遍扫描调用点
 *     （owner/desc 已是宿主 obf 形态，NSME 实证 x.m_137492_(...Lvk;)）与
 *     语料 desc 内嵌 obf 名的噪声形态均可命中。
 *   - 名称全局键：ProGuard 复杂类型行使字段 desc 缺失时全局部键零条目
 *     （create f_256750_ NSFE 实证路径），srg id 全局唯一故名称级解析无歧义。
 *   - 链懒加载缓存：同 (tsrg, mod 版 ProGuard, 宿主 ProGuard) 只构建一次
 *     （此前 remapForgeSrgForHost 对主 jar + 每个 JarJar 内嵌库各全量重建）。
 * R4-3（SRG 缺口数据源 + L4 桥）：
 *   - TSRG2 record 组件 accessor 的 tsrg 方法行（srg 名 = 组件 id，f_ 前缀；
 *     mcp_config 1.18.2/1.19.2/1.20.1 分别 425/726/1076 行）自本版入方法键——
 *     旧守卫整类丢弃是 R3-5 的 114 条 RESOLVER_FORM_MISS 根因；
 *   - resolveMethod ⑤ 级回退 resolveRecordAccessor：方法行缺失/build 期宿主
 *     未解的残余形态按组件 mojmap 名查宿主 record accessor（Java record 语义）。
 * R6-5（mcp_config 1.20.4 补拉，dispatch_plan R6-6）：
 *   - 数据源版本登记：tsrg 面扩至 1.20.4（scripts/fetch_srg_1204.sh 落
 *     data/mappings/mcp_config_1.20.4.zip，1.20.4-20231207.112700，内层
 *     config/joined.tsrg 224,400 行：m_ 50,945 / f_ 字段 32,991 / f_ accessor
 *     方法行 1,625）——findTsrg 命名约定 mcp_config_<ver>.zip 自动命中，
 *     加载逻辑零改动（本版仅此登记注释）。
 *   - create @1.20.4 NSFE 槽实证（f_256750_ = CreativeModeTabs.SEARCH）：
 *     1.20.4 tsrg 行 73480（owner clf = C_243506_，field g），1.20.1 对照行
 *     66056（owner ceg，同 id 256750 跨版稳定）；1.20.4→1.20.4 与 1.20.1→1.20.4
 *     链实测 f_256750_ → 宿主 obf 'g'（/home/z/r6a5_selftest，8 checks PASS）。
 *
 * SA-1.6（Round 1 运行时映射加固）：
 *   - 链式 remap 补全：NexusIRemapper.active() 非 null（Mixin 运行时 mojmap->obf
 *     表已挂载）时，SRG->mojmap 之后的 mojmap->obf 第二段在宿主 ProGuard 缺失/
 *     未命中处必须再走该链（chained remap）——否则混淆宿主上 mojmap 名仍解析
 *     失败（Mekanism NSME 复跑根因之一：SRG 链只到 mojmap 便停）。覆盖面：
 *     成员 mojmap 阶段（resolveViaMojmap*）、R6-6 两段链（twoStage*）、record
 *     accessor 桥（③ 级）、类链（asmRemapper.map / mapDescRuntime）。
 *   - 映射表缺口前置诊断：tsrg 缺失 / 两侧 ProGuard 为 null 时打一行 [SRG] WARN
 *     说明缺口（同缺口形态去重），空表降级构建或空链直返，绝不抛异常中断加载。
 *   - 查找路径全缓存（ConcurrentHashMap）：resolveMethod/resolveField 结果（含负
 *     缓存哨兵）、desc 翻译（mod->mojmap / mojmap 双优先序 / 运行时桥 / 宿主
 *     变体键预译）、owner 候选形态、类名链式解析——原实现每次调用逐字符重建
 *     desc、分配候选 List；缓存键含链尾身份戳（NexusIRemapper 挂载状态变化
 *     自动分离新旧缓存，旧链尾负缓存不污染新链尾）。
 *
 * SA-2.5（Round 2 链式重映射自检入口）：
 *   - {@link #selfTest()}：纯 JVM 可重复自检（不触碰 MixinEnvironment、不启动游戏、
 *     不修改任何 net/minecraft 类）。A 段：无 tsrg 表 → 空链 + 同形态单行 WARN、
 *     全解析 null/恒等、绝不抛异常；B 段：最小 SRG 内存表（func_12345_a→init 等
 *     3 条核心 + 1 条 L-desc 样本）在宿主 ProGuard 缺失形态下，经反射注入伪
 *     NexusIRemapper（active()==null 时 load("1.21.1")，包内可见；finally 还原）
 *     验证 SRG 名→mojmap→obf 两段均命中——mapMethodName / mapFieldName / desc 三面；
 *     C 段：产线 build() 路径（临时最小 tsrg + 内存 mod ProGuard + 宿主 ProGuard
 *     缺失）复验构建期类链与 SRG 时代 desc 经链尾补全。
 *   - {@link #main(String[])}：命令行入口，打印 selfTest 单行结果（FAIL 退出码 2）。
 */

public final class ForgeSrgRemapper {

    /** mod 字节码类引用 -> 宿主 obf internal（类链）。TSRG1 语料键 = SRG 类名
     * （tsrg 第 2 列）；TSRG2 语料键 = mojmap 类名（真实 1.17+ mod 字节码引用形态，
     * tsrg 第 2 列的 C_XXXXXX_ 类名在语料中零引用）。 */
    public final Map<String, String> classMap = new HashMap<>();
    /** 结构化方法映射（描述符内嵌字符串键在 Round 4 引发 substring 越界——真实教训）。 */
    public final java.util.List<SrgMember> methods = new java.util.ArrayList<>();
    /** 结构化字段映射（srcOwner/srgName -> 宿主名 + mod 命名空间描述符）。 */
    public final java.util.List<SrgField> fields = new java.util.ArrayList<>();
    /** 成员平键索引：owner + "/" + name + desc -> 宿主 obf 名（方法 desc 含返回类型；
     * 字段 desc 为字段类型）。与 tiny-remapper methodMap/fieldMap 同构的平键语义，
     * 但不要求 owner 类在类模型中已知——tiny-remapper 0.15.0 的 AsmRemapper.mapMethodName
     * 对未知 owner 类直接返回原名（javap 勘验 TinyRemapper$4/AsmRemapper 字节码坐实），
     * 而 mod 版 MC 类不在输入也不在宿主 classpath → 成员重映射全部被丢弃（T3-O 端到端
     * 回测坐实：TConstruct/Mekanism 成员引用 0 改写）。 */
    public final Map<String, String> methodKeys = new HashMap<>();
    /** 字段平键索引（同 methodKeys）。 */
    public final Map<String, String> fieldKeys = new HashMap<>();
    /** 方法全局部键：srg 名 + desc -> 宿主 obf 名（srg id 全局唯一，与 owner 无关）。
     * 用逾：（1）mod 自有类对 MC 方法的覆写声明（owner=mod 类，平键 owner 维度
     * 查不到，但覆写必须改名才能链接到宿主虚方法）；（2）经由子类 owner 引用的
     * 继承成员（声明在父类，mod 字节码 owner=子类）。 */
    public final Map<String, String> methodGlobalKeys = new HashMap<>();
    /** 字段全局部键（同 methodGlobalKeys）。 */
    public final Map<String, String> fieldGlobalKeys = new HashMap<>();
    /** R1-6：SRG 名 -> 宿主 obf 名（无 desc 维度；srg id 全局唯一，重载各有
     * 独立 id 故无歧义）——desc 失配 / ProGuard 复杂类型行 desc 缺失时的
     * 名称级最后防线。 */
    public final Map<String, String> methodNameGlobal = new HashMap<>();
    /** R1-6：字段名称全局键（同 methodNameGlobal）。 */
    public final Map<String, String> fieldNameGlobal = new HashMap<>();
    /** R4-3（L4 record-accessor 桥）：srg 字段名 -> mojmap 组件/字段名（tsrg 字段
     * 行逆译，build 期入表，与宿主可解析性无关）。Java record 语义：组件名即
     * accessor 方法名——mod 字节码以组件 id（f_ 前缀）调 accessor 时的回退解析源。 */
    final Map<String, String> srgFieldToMojmap = new HashMap<>();
    /** R6-6：srg 方法名 -> mojmap 方法名（tsrg 方法行逆译，build 期入表，与宿主
     * 可解析性无关——跨版两段链方法侧回退解析源；record accessor 的 f_ 形
     * 方法行（R4-3 放行）同入此表）。 */
    final Map<String, String> srgMethodToMojmap = new HashMap<>();
    /** R6-6：build 期回填的映射目录（跨版桥静态登记的数据源定位）。 */
    private volatile Path bridgeMappingsDir;
    /** R6-6：mod 版 ProGuard 回填（两段链的 desc/owner mojmap 翻译源——mod 版
     * obf 形态：R1-6 实证的语料 desc 内嵌 obf 名噪声形态）。 */
    private volatile ProguardMappings modMappingsRef;
    /** R1-6：mod 命名空间类(internal /) -> mojmap internal（/）——mojmap 回退
     * 阶段的 owner/desc 翻译源（TSRG1: SRG 类名->mojmap；TSRG2: 恒等）。 */
    public final Map<String, String> modClassToMojmap = new HashMap<>();
    /** R1-6：mojmap 回退阶段数据源（构建期回填）。 */
    private volatile ProguardMappings hostMappingsRef;
    /** R1-6：tsrg2 时代标记（true = mod 类引用为 mojmap 形态）。 */
    private volatile boolean tsrg2Era;
    /** R1-6：成员 miss 计数（诊断聚合，跨 jar 累计）。 */
    private final java.util.concurrent.atomic.AtomicLong missCount =
            new java.util.concurrent.atomic.AtomicLong();
    /** R1-6：miss 去重（限量；防整 jar 千级残留 srg 引用日志风暴）。 */
    private final java.util.Set<String> missSeen = java.util.Collections.newSetFromMap(
            new java.util.LinkedHashMap<String, Boolean>());
    private int missLogged;

    // ==================== SA-1.6：运行时查找缓存（ConcurrentHashMap） ====================
    /** SA-1.6：方法解析结果缓存（key = 链尾身份戳|owner|name|desc；负缓存用
     * NULL_SENTINEL——同三元组重复调用零重解析，miss 日志首记后不重复计）。 */
    private final ConcurrentHashMap<String, String> methodResolveCache =
            new ConcurrentHashMap<>();
    /** SA-1.6：字段解析结果缓存（语义同 methodResolveCache）。 */
    private final ConcurrentHashMap<String, String> fieldResolveCache =
            new ConcurrentHashMap<>();
    /** SA-1.6：类名链式解析缓存（classMap miss -> NexusIRemapper 链尾；key 含链尾戳）。 */
    private final ConcurrentHashMap<String, String> classChainCache =
            new ConcurrentHashMap<>();
    /** SA-1.6：运行时 desc 桥缓存（mapDescRuntime；key 含链尾戳）。 */
    private final ConcurrentHashMap<String, String> descRuntimeCache =
            new ConcurrentHashMap<>();
    /** SA-1.6：mod 命名空间 desc -> mojmap 缓存（modDescToMojmap 热路径）。 */
    private final ConcurrentHashMap<String, String> modDescCache = new ConcurrentHashMap<>();
    /** SA-1.6：desc -> mojmap 缓存（宿主 obf 优先序，descToMojmap(false)）。 */
    private final ConcurrentHashMap<String, String> descMojmapHostFirstCache =
            new ConcurrentHashMap<>();
    /** SA-1.6：desc -> mojmap 缓存（mod 版 obf 优先序，descToMojmap(true)）。 */
    private final ConcurrentHashMap<String, String> descMojmapModFirstCache =
            new ConcurrentHashMap<>();
    /** SA-1.6：owner -> mojmap 候选形态缓存（ownerCandidates 原为每次分配 List；
     * 表为构建期定长，缓存安全；返回列表只读约定——调用方仅迭代，勿改）。 */
    private final ConcurrentHashMap<String, java.util.List<String>> ownerCandidatesCache =
            new ConcurrentHashMap<>();
    /** SA-1.6：translateDescToHost 静态缓存（key = 宿主表身份戳 + desc；构建期
     * ~10^5 成员行的变体键预译热路径）。 */
    private static final ConcurrentHashMap<String, String> DESC_TO_HOST_CACHE =
            new ConcurrentHashMap<>();
    /** SA-1.6：负缓存哨兵（ConcurrentHashMap 不容 null value）。 */
    private static final String NULL_SENTINEL = "<srg-null-sentinel>";
    /** SA-1.6：映射表缺口 WARN 去重（同缺口形态只打一行）。 */
    private static final java.util.Set<String> GAP_WARNED =
            ConcurrentHashMap.newKeySet();
    /** SA-1.6：链式 remap 首次命中日志去重（按 kind 一行，结构化 [SRG] 前缀）。 */
    private static final java.util.Set<String> CHAIN_HIT_LOGGED =
            ConcurrentHashMap.newKeySet();
    /** SA-1.6：空 ProGuard 表（build 入参 null 时的降级替代——全表 miss 安全；
     * 单例保证 ChainKey 身份稳定，降级构建同样命中链缓存）。 */
    private static final ProguardMappings EMPTY_PROGUARD = new ProguardMappings();
    /** SA-1.6：空链（tsrg 数据源缺失时的返回值——全解析 miss、原名保留、
     * remapClass 恒等，加载不中断）。 */
    private static final ForgeSrgRemapper EMPTY_CHAIN = new ForgeSrgRemapper();

    /** 一个方法映射：srcOwner + srg 名 + mod 命名空间描述符 -> 宿主 obf 名。
     * srcOwner/srcDesc 必须是 MOD 字节码引用形态（tiny-remapper 匹配键），
     * 不是 tsrg 的 obf 列（T3-O 修复：原 obfOwner/obfDesc 键三键全不命中）。 */
    public static final class SrgMember {
        public final String srcOwner;
        public final String srgName;
        public final String srcDesc;
        public final String hostName;

        SrgMember(String srcOwner, String srgName, String srcDesc, String hostName) {
            this.srcOwner = srcOwner;
            this.srgName = srgName;
            this.srcDesc = srcDesc;
            this.hostName = hostName;
        }
    }

    /** 一个字段映射（键位语义同 SrgMember）。 */
    public static final class SrgField {
        public final String srcOwner;
        public final String srgName;
        public final String srcDesc;
        public final String hostName;

        SrgField(String srcOwner, String srgName, String srcDesc, String hostName) {
            this.srcOwner = srcOwner;
            this.srgName = srgName;
            this.srcDesc = srcDesc;
            this.hostName = hostName;
        }
    }

    private ForgeSrgRemapper() {
    }

    /** R1-6：链缓存（懒加载）——remapForgeSrgForHost 对主 jar 与每个 JarJar
     * 内嵌库逐一调用 build；无缓存时每次全量重读 tsrg（两遍扫描）+ 重建
     * ~10^5 级成员逆索引。同输入组合只构建一次，后续调用直取。 */
    private static final java.util.Map<ChainKey, ForgeSrgRemapper> CHAIN_CACHE =
            new java.util.concurrent.ConcurrentHashMap<>();

    /** 链缓存键：tsrg 路径 + 内容指纹（size/mtime）+ 两侧 ProGuard 实例同一性。 */
    private static final class ChainKey {
        final Path tsrg;
        final ProguardMappings mod;
        final ProguardMappings host;
        final long size;
        final long mtime;

        ChainKey(Path tsrg, ProguardMappings mod, ProguardMappings host)
                throws java.io.IOException {
            this.tsrg = tsrg.toAbsolutePath();
            this.mod = mod;
            this.host = host;
            this.size = Files.size(tsrg);
            this.mtime = Files.getLastModifiedTime(tsrg).toMillis();
        }

        @Override
        public boolean equals(Object o) {
            if (!(o instanceof ChainKey)) {
                return false;
            }
            ChainKey k = (ChainKey) o;
            return tsrg.equals(k.tsrg) && mod == k.mod && host == k.host
                    && size == k.size && mtime == k.mtime;
        }

        @Override
        public int hashCode() {
            int h = tsrg.hashCode();
            h = h * 31 + System.identityHashCode(mod);
            h = h * 31 + System.identityHashCode(host);
            h = h * 31 + (int) size;
            h = h * 31 + (int) mtime;
            return h;
        }
    }

    public static ForgeSrgRemapper build(Path modTsrg, ProguardMappings modMappings,
            ProguardMappings hostMappings) throws Exception {
        // SA-1.6：映射表缺口前置诊断（打一行 [SRG] WARN，绝不抛异常）——
        // ① tsrg 数据源缺失：无法构建任何 SRG 表，返回空链（全解析 miss →
        //    SRG 名原样保留，运行期报真实可诊断错误，加载不中断）；
        // ② 两侧 ProGuard 为 null：以空表替代降级构建——srg->mojmap 名表照常
        //    建立，mojmap->obf 第二段此后由 NexusIRemapper 链尾补全（active 时）。
        if (modTsrg == null || !Files.isRegularFile(modTsrg)) {
            warnGapOnce("tsrg:" + modTsrg, "tsrg=" + modTsrg
                    + " — SRG chain NOT built (empty chain returned, srg names"
                    + " kept as-is; load NOT interrupted)");
            return EMPTY_CHAIN;
        }
        if (modMappings == null || hostMappings == null) {
            // 缺口形态键区分 mod/host 侧（同形态只打一行）
            warnGapOnce("proguard-null:mod=" + (modMappings == null)
                    + ",host=" + (hostMappings == null),
                    "modProguard=" + (modMappings == null ? "MISSING" : "ok")
                    + " hostProguard=" + (hostMappings == null ? "MISSING" : "ok")
                    + " — substituting EMPTY tables (degraded build; mojmap->obf"
                    + " falls back to NexusIRemapper when active; load NOT interrupted)");
            if (modMappings == null) {
                modMappings = EMPTY_PROGUARD;
            }
            if (hostMappings == null) {
                hostMappings = EMPTY_PROGUARD;
            }
        }
        ChainKey key = new ChainKey(modTsrg, modMappings, hostMappings);
        ForgeSrgRemapper hit = CHAIN_CACHE.get(key);
        if (hit != null) {
            return hit;
        }
        synchronized (CHAIN_CACHE) {
            hit = CHAIN_CACHE.get(key);
            if (hit != null) {
                return hit;
            }
            ForgeSrgRemapper out = buildUncached(modTsrg, modMappings, hostMappings);
            CHAIN_CACHE.put(key, out);
            return out;
        }
    }

    private static ForgeSrgRemapper buildUncached(Path modTsrg, ProguardMappings modMappings,
            ProguardMappings hostMappings) throws Exception {
        ForgeSrgRemapper out = new ForgeSrgRemapper();
        // ---- 类链：mod 字节码类引用 -> obf(mod) -> mojmap -> obf(host) ----
        int classesMapped = 0;
        // SA-1.6：经 NexusIRemapper 链尾补全的类映射计数（宿主 ProGuard 缺口面）。
        int classesChained = 0;
        // ---- Pass 1：tsrg 版本探测 + obf->srg 类名表（v1 描述符译名与键位需要全表，
        //      而类行按 obf 字典序排列，成员行可能引用后文类——两遍扫描必须）----
        Map<String, String> obfToSrg = new HashMap<>(8192);
        boolean tsrg2 = false;
        try (BufferedReader br = openTsrg(modTsrg)) {
            String line;
            boolean first = true;
            while ((line = br.readLine()) != null) {
                if (line.isEmpty()) {
                    continue;
                }
                if (first) {
                    first = false;
                    // TSRG2 头行："tsrg2 obf srg id"（实测 1.19.2/1.20.1 MCPConfig）。
                    // TSRG2 = 1.17+ official 运行时 → mod 类引用为 mojmap 形态；
                    // TSRG1（无头）= 1.16.5 SRG 运行时 → mod 类引用为 SRG 形态。
                    tsrg2 = line.startsWith("tsrg2 ");
                }
                if (line.charAt(0) != '\t') {
                    int sp = line.indexOf(' ');
                    if (sp <= 0) {
                        continue;
                    }
                    String obf = line.substring(0, sp);
                    String rest = line.substring(sp + 1);
                    String srg = rest.contains(" ")
                            ? rest.substring(0, rest.indexOf(' ')) : rest;
                    obfToSrg.put(obf, srg);
                }
            }
        }
        // R1-6：运行时回退阶段数据源回填（mojmap 阶段 + 时代标记）。
        out.tsrg2Era = tsrg2;
        out.hostMappingsRef = hostMappings;
        out.bridgeMappingsDir = modTsrg.toAbsolutePath().getParent();
        out.modMappingsRef = modMappings;
        // ---- 成员链逆索引：(mojmapOwner, obfMember, mojmapDesc) -> mojmapName ----
        Map<String, String> modMemberReverse = new HashMap<>(modMappings.memberToObf.size() + 16);
        for (Map.Entry<String, String> e : modMappings.memberToObf.entrySet()) {
            String key = e.getKey(); // "mojmapOwner/name(argsDesc)"
            int slash = key.indexOf('/');
            int paren = key.indexOf('(');
            if (slash <= 0) {
                continue;
            }
            String owner = key.substring(0, slash);
            String name = paren > 0 ? key.substring(slash + 1, paren) : key.substring(slash + 1);
            String desc = paren > 0 ? key.substring(paren) : "";
            modMemberReverse.put(owner + "/" + e.getValue() + desc, name);
        }
        int methodsMapped = 0;
        int fieldsMapped = 0;
        int unmapped = 0;
        try (BufferedReader br = openTsrg(modTsrg)) {
            String line;
            String curMojmapOwner = null;
            String curObfOwner = null;
            String curSrgOwner = null;
            while ((line = br.readLine()) != null) {
                if (line.isEmpty()) {
                    continue;
                }
                if (line.charAt(0) != '\t') {
                    // 类行（热修复 #14：TSRG v2 为 "obf srg id" 三列，v1 为两列——
                    // 统一按前两列解析，多余列忽略；首行 "tsrg2 obf srg id" 头无害跳过）
                    if (line.startsWith("tsrg2 ")) {
                        continue;
                    }
                    int sp = line.indexOf(' ');
                    if (sp <= 0) {
                        continue;
                    }
                    curObfOwner = line.substring(0, sp);
                    String restOfLine = line.substring(sp + 1);
                    curSrgOwner = restOfLine.contains(" ")
                            ? restOfLine.substring(0, restOfLine.indexOf(' ')) : restOfLine;
                    String mojmap = modMappings.obfToClass.get(curObfOwner.replace('.', '/'));
                    curMojmapOwner = mojmap;
                    if (mojmap != null) {
                        // 键位（T3-O）：类链键 = mod 字节码真实引用形态。
                        // TSRG1 时代 mod 引用 SRG 类名；TSRG2 时代引用 mojmap 类名
                        //（tsrg 第 2 列 C_XXXXXX_ 在生产 mod 字节码零引用，勘验实证）。
                        String modKey = tsrg2 ? mojmap.replace('.', '/') : curSrgOwner;
                        // R1-6：mod 命名空间 -> mojmap 类表先行入表（mojmap 回退
                        // 阶段的 owner/desc 翻译源；与宿主是否可解析无关）。
                        out.modClassToMojmap.putIfAbsent(modKey, mojmap.replace('.', '/'));
                        String hostObf = hostMappings.obfInternal(mojmap);
                        if (hostObf == null) {
                            // SA-1.6：宿主 ProGuard 未覆盖（server 表缺 client-only 类 /
                            // 宿主表整体缺失）时接 NexusIRemapper 链尾（mojmap->obf
                            // chained remap）——混淆宿主上 mojmap 类名同样不可解析。
                            hostObf = chainClassViaIRemapper(mojmap.replace('.', '/'));
                            if (hostObf != null) {
                                classesChained++;
                            }
                        }
                        if (hostObf != null) {
                            if (!hostObf.equals(modKey)
                                    && !hostObf.equals(out.classMap.get(modKey))) {
                                out.classMap.put(modKey, hostObf);
                                classesMapped++;
                            }
                        }
                    }
                } else if (curMojmapOwner != null) {
                    String body = line.trim();
                    int sp1 = body.indexOf(' ');
                    if (sp1 <= 0) {
                        continue;
                    }
                    String first = body.substring(0, sp1);
                    String rest = body.substring(sp1 + 1);
                    if (rest.startsWith("(")) {
                        // 方法行: v1 "obf obfDesc srg"、v2 "obf obfDesc srg id"（多余列忽略）
                        int sp2 = rest.indexOf(' ');
                        if (sp2 < 0) {
                            continue;
                        }
                        String obfDesc = rest.substring(0, sp2);
                        String srgRest = rest.substring(sp2 + 1);
                        String srgName = srgRest.contains(" ")
                                ? srgRest.substring(0, srgRest.indexOf(' ')) : srgRest;
                        // v6 修复：TSRG2（MCPConfig 1.19.2+）SRG 方法前缀是 m_（非 func_）——
                        // v5 前缀守卫导致 1.19.2+ 链 methods=0（create-1.20.1 f_256750_
                        // NoSuchFieldError 真实根因）。
                        // R4-3（L4 桥）：TSRG2 record 组件 accessor 的 tsrg 方法行 srg 名
                        // = 组件 id（f_ 前缀，与字段行同 id；实测 mcp_config 1.18.2/
                        // 1.19.2/1.20.1 joined.tsrg 分别 425/726/1076 行，如 1.18.2 行
                        // "b ()Lyt; f_203868_ 203885" = TagKey.location()）。旧守卫
                        // （func_/m_ only）整类丢弃 → R3-5 的 114 条 RESOLVER_FORM_MISS
                        // （TagKey.f_203868_() 等）根因。TSRG1 无 record（Java 16+ 语义），
                        // f_ 方法行仅 tsrg2 放行。
                        if (!srgName.startsWith("func_") && !srgName.startsWith("m_")
                                && !(tsrg2 && (srgName.startsWith("f_")
                                || srgName.startsWith("field_")))) {
                            continue;
                        }
                        // 热修复 #9（Round 3 离线复算坐实）：tsrg 描述符含返回类型（"(F)V"），
                        // ProguardMappings 键为 args-only（"(F)"）——查找键一律 argsOnly。
                        String mojmapDesc = translateDesc(obfDesc, modMappings);
                        String argsOnlyMojmap = argsOnly(mojmapDesc);
                        String mojmapName = modMemberReverse.get(
                                curMojmapOwner + "/" + first + argsOnlyMojmap);
                        // R6-6：方法侧 srg->mojmap 名表（跨版两段链回退源；与宿主
                        // 可解析性无关——hostMember miss 的行同样入表）。
                        if (mojmapName != null) {
                            out.srgMethodToMojmap.putIfAbsent(srgName, mojmapName);
                        }
                        String hostMember = null;
                        if (mojmapName != null) {
                            hostMember = hostMappings.memberToObf.get(ProguardMappings.memberKey(
                                    curMojmapOwner, mojmapName, argsOnlyMojmap));
                        }
                        if (hostMember != null) {
                            // 键位（T3-O 修复）：成员键必须以 mod 字节码命名空间成键——
                            // TSRG1 时代 owner=SRG 类名、desc=SRG 类名限定（tsrg 全类表
                            // obf->srg 译出）；TSRG2 时代 owner=mojmap 类名、desc=mojmap
                            // 限定（translateDesc 已译出）。原 obfOwner/obfDesc 键在
                            // 真实模组字节码上零命中（TConstruct/Mekanism 回测坐实）。
                            String keyOwner = tsrg2
                                    ? curMojmapOwner.replace('.', '/') : curSrgOwner;
                            String srgDesc = translateDesc(obfDesc, obfToSrg);
                            String keyDesc = tsrg2 ? mojmapDesc : srgDesc;
                            out.methods.add(new SrgMember(keyOwner, srgName, keyDesc, hostMember));
                            out.methodKeys.put(keyOwner + "/" + srgName + keyDesc, hostMember);
                            // srg id 全局唯一：同名同 desc 跨 owner 仅在映射数据异常时出现，保留首个
                            out.methodGlobalKeys.putIfAbsent(srgName + keyDesc, hostMember);
                            // R1-6：desc 形态变体（同名同成员，putIfAbsent 语义安全）——
                            // jar 级重映射后残留 SRG 名的调用点 desc 已是宿主 obf 形态
                            //（NSME 实证 x.m_137492_(...Lvk;)）；语料噪声 desc 内嵌
                            // mod 版 obf 名；SRG/mojmap 双时代形态覆盖混装 jar。全部
                            // 预译入全局部键。
                            out.methodGlobalKeys.putIfAbsent(srgName + srgDesc, hostMember);
                            out.methodGlobalKeys.putIfAbsent(srgName + mojmapDesc, hostMember);
                            out.methodGlobalKeys.putIfAbsent(srgName + obfDesc, hostMember);
                            out.methodGlobalKeys.putIfAbsent(
                                    srgName + translateDescToHost(mojmapDesc, hostMappings),
                                    hostMember);
                            // R1-6：名称全局键（desc 不可得/形变最后防线）。
                            out.methodNameGlobal.putIfAbsent(srgName, hostMember);
                            methodsMapped++;
                        } else {
                            unmapped++;
                        }
                    } else {
                        // 字段行: v1 "obf srg"、v2 "obf srg id"（多余列忽略）
                        String srgName = rest.contains(" ")
                                ? rest.substring(0, rest.indexOf(' ')) : rest;
                        // v6 修复：TSRG2 SRG 字段前缀是 f_（非 field_）。
                        if (!srgName.startsWith("field_") && !srgName.startsWith("f_")) {
                            continue;
                        }
                        String mojmapName = modMemberReverse.get(curMojmapOwner + "/" + first);
                        // R4-3（L4 桥）：srg 字段名 -> mojmap 组件名表（record accessor
                        // 回退解析源；与宿主可解析性无关，先行入表——client-only
                        // hostMember 缺失的类同样需要组件名）。
                        if (mojmapName != null) {
                            out.srgFieldToMojmap.putIfAbsent(srgName, mojmapName);
                        }
                        String hostMember = mojmapName == null ? null
                                : hostMappings.memberToObf.get(ProguardMappings.memberKey(
                                        curMojmapOwner, mojmapName, ""));
                        if (hostMember != null) {
                            // 字段描述符（tiny-remapper acceptField 需要非 null 描述符，
                            // Round 3 真实案例 NPE）：mod 版 ProGuard 字段类型（mojmap）。
                            // 键位（T3-O）：TSRG1 时代译为 SRG 类名限定（mojmap->obf->srg
                            // 两跳）；TSRG2 时代 mod 描述符本就是 mojmap 限定，直接使用。
                            String mojmapFieldDesc = modMappings.fieldDesc.get(
                                    ProguardMappings.memberKey(curMojmapOwner, mojmapName, ""));
                            String keyDesc = tsrg2 ? mojmapFieldDesc
                                    : mojmapDescToSrg(mojmapFieldDesc, modMappings, obfToSrg);
                            String keyOwner = tsrg2
                                    ? curMojmapOwner.replace('.', '/') : curSrgOwner;
                            out.fields.add(new SrgField(keyOwner, srgName, keyDesc, hostMember));
                            if (keyDesc != null) {
                                out.fieldKeys.put(keyOwner + "/" + srgName + keyDesc, hostMember);
                                out.fieldGlobalKeys.putIfAbsent(srgName + keyDesc, hostMember);
                            }
                            // R1-6：字段 desc 形态变体（mojmap / 宿主 obf）+ 名称全局键。
                            // ProGuard 复杂类型行可令 fieldDesc 缺失（parse 侧跳过）——
                            // keyDesc 为 null 时全局部键原本零条目（create f_256750_
                            // NSFE 实证路径），名称全局键兜底；tsrg 字段行无 desc，
                            // mod 版 obf 形态不可得，故仅此三形态。
                            if (mojmapFieldDesc != null) {
                                out.fieldGlobalKeys.putIfAbsent(
                                        srgName + mojmapFieldDesc, hostMember);
                                out.fieldGlobalKeys.putIfAbsent(
                                        srgName + translateDescToHost(mojmapFieldDesc, hostMappings),
                                        hostMember);
                            }
                            out.fieldNameGlobal.putIfAbsent(srgName, hostMember);
                            fieldsMapped++;
                        } else {
                            unmapped++;
                        }
                    }
                }
            }
        }
        NexusLogger.info("ForgeSrgRemapper: chain built tsrg=" + (tsrg2 ? "v2" : "v1")
                + " classes=" + classesMapped
                + " chainedViaIRemapper=" + classesChained
                + " methods=" + methodsMapped + " fields=" + fieldsMapped
                + " unmapped=" + unmapped
                + " nameGlobal=" + out.methodNameGlobal.size() + "/" + out.fieldNameGlobal.size()
                + " (tsrg=" + modTsrg.getFileName() + ")");
        return out;
    }

    /** 描述符取 args-only 部分（"(La/b/C;I)V" -> "(La/b/C;I)"）。 */
    static String argsOnly(String desc) {
        int close = desc.indexOf(')');
        return close >= 0 ? desc.substring(0, close + 1) : desc;
    }

    /** mojmap 描述符 -> SRG 描述符（TSRG1 时代 mod 字节码 desc 为 SRG 类名限定）。
     * mojmap L-名 -> [mod 版 ProGuard classToObf（点号键）] -> obf ->
     * [tsrg obf->srg 类名表] -> srg；任一跳缺失保留原名（未混淆类两侧同名，安全）。 */
    static String mojmapDescToSrg(String mojmapDesc, ProguardMappings modMappings,
            Map<String, String> obfToSrg) {
        if (mojmapDesc == null || mojmapDesc.indexOf('L') < 0) {
            return mojmapDesc;
        }
        StringBuilder sb = new StringBuilder(mojmapDesc.length());
        for (int i = 0; i < mojmapDesc.length();) {
            char ch = mojmapDesc.charAt(i);
            if (ch == 'L') {
                int end = mojmapDesc.indexOf(';', i);
                if (end < 0) {
                    return mojmapDesc;
                }
                String mojmap = mojmapDesc.substring(i + 1, end);
                String obf = modMappings.classToObf.get(mojmap.replace('/', '.'));
                String srg = obf != null ? obfToSrg.get(obf) : null;
                sb.append('L').append(srg != null ? srg : mojmap).append(';');
                i = end + 1;
            } else {
                sb.append(ch);
                i++;
            }
        }
        return sb.toString();
    }

    /** obf 描述符 -> mojmap 描述符（逐 L-名经 obfToClass 翻译）。 */
    private static String translateDesc(String obfDesc, ProguardMappings modMappings) {
        if (obfDesc.indexOf('L') < 0) {
            return obfDesc;
        }
        StringBuilder sb = new StringBuilder(obfDesc.length());
        for (int i = 0; i < obfDesc.length();) {
            char ch = obfDesc.charAt(i);
            if (ch == 'L') {
                int end = obfDesc.indexOf(';', i);
                if (end < 0) {
                    return obfDesc;
                }
                String obf = obfDesc.substring(i + 1, end);
                String mojmap = modMappings.obfToClass.getOrDefault(obf, obf);
                sb.append('L').append(mojmap.replace('.', '/')).append(';');
                i = end + 1;
            } else {
                sb.append(ch);
                i++;
            }
        }
        return sb.toString();
    }

    /** obf 描述符 -> SRG 描述符（TSRG1 时代成员键 desc：逐 L-名经 tsrg obf->srg 类名表）。
     * obf 名不在 tsrg（未混淆类，如 java/lang、org/joml）时两侧同名，保留安全。 */
    private static String translateDesc(String obfDesc, Map<String, String> obfToSrg) {
        if (obfDesc.indexOf('L') < 0) {
            return obfDesc;
        }
        StringBuilder sb = new StringBuilder(obfDesc.length());
        for (int i = 0; i < obfDesc.length();) {
            char ch = obfDesc.charAt(i);
            if (ch == 'L') {
                int end = obfDesc.indexOf(';', i);
                if (end < 0) {
                    return obfDesc;
                }
                String obf = obfDesc.substring(i + 1, end);
                String srg = obfToSrg.get(obf);
                sb.append('L').append(srg != null ? srg : obf).append(';');
                i = end + 1;
            } else {
                sb.append(ch);
                i++;
            }
        }
        return sb.toString();
    }

    /** tsrg 可能是 zip（MCPConfig 原始包）或已解出的 .tsrg。 */
    private static BufferedReader openTsrg(Path p) throws Exception {
        String name = p.getFileName().toString();
        if (name.endsWith(".zip")) {
            ZipFile zip = new ZipFile(p.toFile());
            String found = null;
            for (java.util.Enumeration<? extends java.util.zip.ZipEntry> e = zip.entries();
                    e.hasMoreElements();) {
                String n = e.nextElement().getName();
                if (n.endsWith("joined.tsrg")) {
                    found = n;
                    break;
                }
            }
            if (found == null) {
                zip.close();
                throw new IllegalStateException("joined.tsrg not in " + name);
            }
            return new BufferedReader(new InputStreamReader(zip.getInputStream(zip.getEntry(found)),
                    StandardCharsets.UTF_8)) {
                @Override
                public void close() throws java.io.IOException {
                    super.close();
                    zip.close();
                }
            };
        }
        return Files.newBufferedReader(p, StandardCharsets.UTF_8);
    }

    public int sizeSummary() {
        return classMap.size();
    }

    /** ASM Remapper：类/方法/字段三维平键直查（无类模型依赖，纯改名语义）。
     * 成员查找经 resolveMethod/resolveField 全链（R1-6）：SRG owner 精确键 ->
     * SRG 全局 desc 键（含形态变体）-> SRG 名称全局键 -> mojmap 阶段 -> 原名；
     * miss 记日志（owner/name/desc 三元组），绝不抛异常中断加载。 */
    public Remapper asmRemapper() {
        return new Remapper() {
            @Override
            public String map(String internalName) {
                String mapped = classMap.get(internalName);
                if (mapped != null) {
                    return mapped;
                }
                // SA-1.6：classMap 未命中（宿主 ProGuard 缺口）时接 NexusIRemapper
                // 链尾（mojmap->obf；带缓存）。链尾未挂载/未命中时原名直通（同旧行为）。
                return mapClassChained(internalName);
            }

            @Override
            public String mapMethodName(String owner, String name, String desc) {
                String mapped = resolveMethod(owner, name, desc);
                return mapped != null ? mapped : name;
            }

            @Override
            public String mapFieldName(String owner, String name, String desc) {
                String mapped = resolveField(owner, name, desc);
                return mapped != null ? mapped : name;
            }
        };
    }

    /** R1-6 运行时方法名解析全链（SRG -> mojmap -> 原名）。返回 null = 未解析
     * （调用方保留原名，加载不中断）；SRG 形成员名 miss 记日志。
     * ① methodKeys：owner 精确键（mod 命名空间）
     * ② methodGlobalKeys：srg 名 + desc（任一预置 desc 形态变体均可命中——
     *    覆盖宿主 obf 形态的二遍扫描调用点与 desc 内嵌 obf 名的噪声形态）
     * ③ methodNameGlobal：srg 名（id 全局唯一——跨版本签名形变/desc 不可得兜底）
     * ④ mojmap 阶段：owner/desc 译 mojmap 后查宿主 ProGuard 成员表（覆盖
     *    mod 字节码中已是 mojmap 形态的成员名）
     * ⑤ R4-3 L4 record-accessor 桥：f_ 形方法名 + tsrg 字段行（组件）命中时按
     *    组件 mojmap 名查宿主 record accessor（Java record 语义：组件名即
     *    accessor 名）——覆盖方法行缺失/build 期宿主未解的残余形态
     * ⑥ R6-6 跨版两段链（尾部）：srg id ->（1.20.1 tsrg 逆译）mojmap 名
     *    ->（宿主 ProGuard）obf——覆盖本链 tsrg 代际外的 id（无 tsrg 版本的
     *    残余 SRG 形态）与 build 期宿主键 miss 的重试 */
    public String resolveMethod(String owner, String name, String desc) {
        // SA-1.6：解析结果缓存——同 (owner,name,desc,链尾身份) 重复调用直取，
        // 零重解析（负缓存哨兵：未解析三元组亦缓存，miss 日志首记后不重复计）。
        String cacheKey = chainStamp() + '|' + owner + '|' + name + '|'
                + (desc == null ? "" : desc);
        String cached = methodResolveCache.get(cacheKey);
        if (cached != null) {
            return NULL_SENTINEL.equals(cached) ? null : cached;
        }
        String mapped = resolveMethodUncached(owner, name, desc);
        methodResolveCache.put(cacheKey, mapped == null ? NULL_SENTINEL : mapped);
        return mapped;
    }

    private String resolveMethodUncached(String owner, String name, String desc) {
        try {
            String d = desc == null ? "" : desc;
            String mapped = methodKeys.get(owner + "/" + name + d);
            if (mapped == null && isSrgMemberName(name)) {
                mapped = methodGlobalKeys.get(name + d);
                if (mapped == null) {
                    mapped = methodNameGlobal.get(name);
                }
            }
            if (mapped == null) {
                mapped = resolveViaMojmapMethod(owner, name, d);
            }
            if (mapped == null) {
                mapped = resolveRecordAccessor(owner, name, d);
            }
            if (mapped == null && isSrgMemberName(name)) {
                // R6-6：跨版两段链（回退链尾部——直连键/⑤ 级未及的残余 SRG 形态）
                mapped = resolveViaCrossVersionMethod(owner, name, d);
            }
            if (mapped == null && isSrgMemberName(name)) {
                recordMiss("method", owner, name, desc);
            }
            return mapped;
        } catch (Throwable t) {
            // 运行时容错（R1-6）：映射缺陷不允许中断加载，回退原名
            recordMiss("method(err)", owner, name, desc);
            return null;
        }
    }

    /** R1-6 运行时字段名解析全链（语义同 resolveMethod：①-④ 后接 R6-6 跨版
     * 两段链尾部）。 */
    public String resolveField(String owner, String name, String desc) {
        // SA-1.6：解析结果缓存（语义同 resolveMethod——含负缓存哨兵与链尾身份戳）。
        String cacheKey = chainStamp() + '|' + owner + '|' + name + '|'
                + (desc == null ? "" : desc);
        String cached = fieldResolveCache.get(cacheKey);
        if (cached != null) {
            return NULL_SENTINEL.equals(cached) ? null : cached;
        }
        String mapped = resolveFieldUncached(owner, name, desc);
        fieldResolveCache.put(cacheKey, mapped == null ? NULL_SENTINEL : mapped);
        return mapped;
    }

    private String resolveFieldUncached(String owner, String name, String desc) {
        try {
            String d = desc == null ? "" : desc;
            String mapped = fieldKeys.get(owner + "/" + name + d);
            if (mapped == null && isSrgMemberName(name)) {
                mapped = fieldGlobalKeys.get(name + d);
                if (mapped == null) {
                    mapped = fieldNameGlobal.get(name);
                }
            }
            if (mapped == null) {
                mapped = resolveViaMojmapField(owner, name, d);
            }
            if (mapped == null && isSrgMemberName(name)) {
                // R6-6：跨版两段链（回退链尾部）
                mapped = resolveViaCrossVersionField(owner, name);
            }
            if (mapped == null && isSrgMemberName(name)) {
                recordMiss("field", owner, name, desc);
            }
            return mapped;
        } catch (Throwable t) {
            recordMiss("field(err)", owner, name, desc);
            return null;
        }
    }

    /** mojmap 回退阶段（方法）：owner/desc 自 mod 命名空间译为 mojmap 后查宿主
     * ProGuard 成员表（其键空间 = 宿主版 mojmap）。TSRG2 时代类引用本就是
     * mojmap（恒等直入）；类不在表（client-only 类）时按 net/minecraft/ 前缀直判。 */
    private String resolveViaMojmapMethod(String owner, String name, String desc) {
        if (owner == null) {
            return null;
        }
        // SA-1.6：早退放宽——宿主 ProGuard 缺失时仍可走 NexusIRemapper 链尾
        //（chained remap：mojmap 名之后必须再走 mojmap->obf 第二段）。
        if (hostMappingsRef == null && activeIRemapper() == null) {
            return null;
        }
        String mojmapOwner = modClassToMojmap.get(owner);
        if (mojmapOwner == null) {
            if (!tsrg2Era || !owner.startsWith("net/minecraft/")) {
                return null;
            }
            mojmapOwner = owner;
        }
        String fullMojmap = modDescToMojmap(desc);
        String argsMojmap = argsOnly(fullMojmap);
        String ownerDot = mojmapOwner.replace('/', '.');
        // ① 宿主 ProGuard（args-only 键，原行为）
        if (hostMappingsRef != null) {
            String obf = hostMappingsRef.memberToObf.get(
                    ProguardMappings.memberKey(ownerDot, name, argsMojmap));
            if (obf != null) {
                return obf;
            }
        }
        // ② SA-1.6：NexusIRemapper 链尾（全 mojmap desc 精确匹配；未挂载/miss 返回 null）
        return chainMethodViaIRemapper(ownerDot, name, fullMojmap);
    }

    /** R4-3（L4 record-accessor 桥）：TSRG2 record 组件 accessor 的解析回退。
     * mod 字节码以组件 id 调 accessor（Botania INVOKEVIRTUAL TagKey.f_203868_()
     * 实证）；tsrg 对 record 组件同时有字段行（"b f_203868_"）与 accessor
     * 方法行（"b ()Lyt; f_203868_"，1.18.2 实测在位）——方法行经 build 期方法键
     * 直接命中（本修复的守卫放行）；此回退覆盖方法行缺失/build 期宿主未解的
     * 残余形态：组件 mojmap 名即 accessor 方法名（Java record 语义），经宿主
     * ProGuard 取 accessor obf 名；再退而以宿主 record 字段 obf 名为方法名
     * （TagKey 双版勘验：1.20.1/1.21.1 location 字段与方法 obf 同名 b）。
     * 严格 f_/field_ 前缀 + tsrg2 时代门控，对普通方法名零误伤。 */
    private String resolveRecordAccessor(String owner, String name, String desc) {
        if (hostMappingsRef == null || owner == null || !tsrg2Era) {
            return null;
        }
        if (!(name.startsWith("f_") || name.startsWith("field_"))) {
            return null;
        }
        String component = srgFieldToMojmap.get(name);
        if (component == null) {
            return null;
        }
        String mojmapOwner = modClassToMojmap.get(owner);
        if (mojmapOwner == null) {
            if (!owner.startsWith("net/minecraft/")) {
                return null;
            }
            mojmapOwner = owner;
        }
        String ownerDot = mojmapOwner.replace('/', '.');
        String fullMojmap = modDescToMojmap(desc);
        String argsMojmap = argsOnly(fullMojmap);
        // ① 宿主 record accessor 方法（组件名 = accessor 名，Java record 语义）
        String hostMethod = hostMappingsRef.memberToObf.get(ProguardMappings.memberKey(
                ownerDot, component, argsMojmap));
        if (hostMethod != null) {
            return hostMethod;
        }
        // ② R3-5 建议：宿主 record 字段 obf 名即 accessor 方法名（末级兜底）
        String hostField = hostMappingsRef.memberToObf.get(ProguardMappings.memberKey(
                ownerDot, component, ""));
        if (hostField != null) {
            return hostField;
        }
        // ③ SA-1.6：NexusIRemapper 链尾（宿主 ProGuard 双键均 miss 时的 mojmap->obf）
        return chainMethodViaIRemapper(ownerDot, component, fullMojmap);
    }

    /** mojmap 回退阶段（字段）。 */
    private String resolveViaMojmapField(String owner, String name, String desc) {
        if (owner == null) {
            return null;
        }
        // SA-1.6：早退放宽（语义同 resolveViaMojmapMethod——链尾可用时不裸退）。
        if (hostMappingsRef == null && activeIRemapper() == null) {
            return null;
        }
        String mojmapOwner = modClassToMojmap.get(owner);
        if (mojmapOwner == null) {
            if (!tsrg2Era || !owner.startsWith("net/minecraft/")) {
                return null;
            }
            mojmapOwner = owner;
        }
        String ownerDot = mojmapOwner.replace('/', '.');
        // ① 宿主 ProGuard（字段键无 desc 维度，原行为）
        if (hostMappingsRef != null) {
            String obf = hostMappingsRef.memberToObf.get(
                    ProguardMappings.memberKey(ownerDot, name, ""));
            if (obf != null) {
                return obf;
            }
        }
        // ② SA-1.6：NexusIRemapper 链尾（字段 desc 取 mojmap 形态；null 时按名匹配）
        return chainFieldViaIRemapper(ownerDot, name, modDescToMojmap(desc));
    }

    // ==================== R6-6：跨版 SRG 两段链（dispatch_plan R6-7） ====================
    //
    // 场景：SRG 数据源按版本登记（mcp_config_<ver>.zip），但快照版（24w06a 等）
    // 永无 MCPConfig——无 tsrg 的版本上 SRG id 无法经产线直连链解析。然而 SRG
    // id 体系跨版稳定（MCP 指派、不复用），同 id 在任意 tsrg 代际逆译出的 mojmap
    // 名一致（勘验：f_256750_ = CreativeModeTabs.SEARCH / m_137492_ =
    // Util.makeDescriptionId——1.20.1 tsrg 逆译与 24w06a server 映射的 mojmap
    // 名逐字相同，24w06a_server_mappings.txt 58351/628 行）。故走两段链：
    //   SRG id --(1.20.1 tsrg + 1.20.1 client ProGuard 逆译)--> mojmap 名
    //         --(宿主 ProGuard memberToObf)--> obf(宿主)
    // 挂载位：resolveMethod/resolveField 回退链尾部（⑥ 级）——直连键命中的成员
    // 零参与（优先级不变）；两段链数据源链 = 本链自身表（tsrg 在位时）或静态
    // 跨版桥（1.20.1 tsrg 锚定，按 mappings 目录懒构建缓存，无链场景可独立解析）。

    /** R6-6：resolveMethod 回退链尾部——本链两段链 → 跨版桥链。绝不抛异常。 */
    private String resolveViaCrossVersionMethod(String owner, String name, String desc) {
        try {
            String mapped = twoStageMethod(owner, name, desc, this);
            if (mapped == null) {
                ForgeSrgRemapper bridge = crossVersionBridge();
                if (bridge != null && bridge != this) {
                    mapped = twoStageMethod(owner, name, desc, bridge);
                }
            }
            return mapped;
        } catch (Throwable t) {
            return null; // 回退链绝不抛（R1-6 容错语义）
        }
    }

    /** R6-6：resolveField 回退链尾部（语义同 resolveViaCrossVersionMethod）。 */
    private String resolveViaCrossVersionField(String owner, String name) {
        try {
            String mapped = twoStageField(owner, name, this);
            if (mapped == null) {
                ForgeSrgRemapper bridge = crossVersionBridge();
                if (bridge != null && bridge != this) {
                    mapped = twoStageField(owner, name, bridge);
                }
            }
            return mapped;
        } catch (Throwable t) {
            return null;
        }
    }

    /** R6-6：两段链方法侧（src = 数据源链——本链或跨版桥链）。SRG id（m_/func_，
     * 含 record accessor 的 f_ 形）→ mojmap 名 → 宿主 obf。desc 缺失时仅 f_ 形
     * accessor 的字段名兜底可命中（方法表按 args 键，无 desc 不解析——防跨重载
     * 误配）。owner/desc 各取双候选形态（宿主 obf 优先 / mod 版 obf 优先——
     * 全链一致命名空间翻译，候选间均为精确键查找，错候选只 miss 不错配）。 */
    private String twoStageMethod(String owner, String name, String desc,
            ForgeSrgRemapper src) {
        if (owner == null) {
            return null;
        }
        // SA-1.6：早退放宽——宿主 ProGuard 缺失时两段链第二段改走 NexusIRemapper
        // 链尾（SRG id -> mojmap 名之后的 mojmap->obf chained remap）。
        if (src.hostMappingsRef == null && activeIRemapper() == null) {
            return null;
        }
        String mojmapName = src.srgMethodToMojmap.get(name);
        boolean accessorForm = name.startsWith("f_") || name.startsWith("field_");
        if (mojmapName == null && accessorForm) {
            // record accessor：组件 id 的方法行缺失时以字段组件名充任（Java record 语义）
            mojmapName = src.srgFieldToMojmap.get(name);
        }
        if (mojmapName == null) {
            return null;
        }
        for (String mojmapOwner : src.ownerCandidates(owner)) {
            String ownerDot = mojmapOwner.replace('/', '.');
            if (desc != null) {
                // 双候选 desc：宿主 obf 优先（full1）与 mod 版 obf 优先（full2）
                String full1 = src.descToMojmap(desc, false);
                String full2 = src.descToMojmap(desc, true);
                String a1 = argsOnly(full1); // 宿主 obf 优先
                if (src.hostMappingsRef != null) {
                    String hostObf = src.hostMappingsRef.memberToObf.get(
                            ProguardMappings.memberKey(ownerDot, mojmapName, a1));
                    if (hostObf != null) {
                        return hostObf;
                    }
                }
                String a2 = argsOnly(full2); // mod 版 obf 优先
                if (!a2.equals(a1) && src.hostMappingsRef != null) {
                    String hostObf = src.hostMappingsRef.memberToObf.get(
                            ProguardMappings.memberKey(ownerDot, mojmapName, a2));
                    if (hostObf != null) {
                        return hostObf;
                    }
                }
                // SA-1.6：两候选 desc 各走一次 NexusIRemapper 链尾（全 mojmap desc
                // 精确匹配；错候选只 miss 不错配——优先序保持 ProGuard 先行）
                String chained = chainMethodViaIRemapper(ownerDot, mojmapName, full1);
                if (chained == null && !full2.equals(full1)) {
                    chained = chainMethodViaIRemapper(ownerDot, mojmapName, full2);
                }
                if (chained != null) {
                    return chained;
                }
            }
            if (accessorForm) {
                // 末级兜底：宿主 record 字段 obf 名即 accessor 方法名（R4-3 ② 同型）
                if (src.hostMappingsRef != null) {
                    String hostObf = src.hostMappingsRef.memberToObf.get(
                            ProguardMappings.memberKey(ownerDot, mojmapName, ""));
                    if (hostObf != null) {
                        return hostObf;
                    }
                }
                // SA-1.6：accessor 无 desc 形态的链尾（按名匹配，IRemapper 内部消歧）
                String chained = chainMethodViaIRemapper(ownerDot, mojmapName, null);
                if (chained != null) {
                    return chained;
                }
            }
        }
        return null;
    }

    /** R6-6：两段链字段侧（owner 双候选，同 twoStageMethod）。 */
    private String twoStageField(String owner, String name, ForgeSrgRemapper src) {
        if (owner == null) {
            return null;
        }
        // SA-1.6：早退放宽（语义同 twoStageMethod——链尾可用时不裸退）。
        if (src.hostMappingsRef == null && activeIRemapper() == null) {
            return null;
        }
        String mojmapName = src.srgFieldToMojmap.get(name);
        if (mojmapName == null) {
            // 同 id 的 accessor 方法行兜底（组件 id 双行登记，R4-3）
            mojmapName = src.srgMethodToMojmap.get(name);
        }
        if (mojmapName == null) {
            return null;
        }
        for (String mojmapOwner : src.ownerCandidates(owner)) {
            String ownerDot = mojmapOwner.replace('/', '.');
            // ① 宿主 ProGuard（字段键无 desc 维度，原行为）
            if (src.hostMappingsRef != null) {
                String hostObf = src.hostMappingsRef.memberToObf.get(
                        ProguardMappings.memberKey(ownerDot, mojmapName, ""));
                if (hostObf != null) {
                    return hostObf;
                }
            }
            // ② SA-1.6：NexusIRemapper 链尾（owner+名匹配；宿主 ProGuard 缺口补全）
            String chained = chainFieldViaIRemapper(ownerDot, mojmapName, null);
            if (chained != null) {
                return chained;
            }
        }
        return null;
    }

    /** R6-6：owner 的 mojmap 候选形态（序：① 本链 mod 命名空间表——TSRG2=mojmap
     * 恒等/TSRG1=SRG 类名，确定性命中；② 宿主 obf 表（二遍扫描残留的宿主 obf
     * owner 形态）；③ mod 版 obf 表（语料噪声形态）；④ mojmap 直通（快照代
     * mod 的类引用即 mojmap——NeoForm 运行时））。 */
    private java.util.List<String> ownerCandidates(String owner) {
        // SA-1.6：候选形态缓存——原实现每次调用分配 List + 3 次表查询；表为构建期
        // 定长（modClassToMojmap/两侧 ProGuard 构建后不变），缓存安全。返回列表
        // 只读约定（调用方仅迭代，勿改）。
        java.util.List<String> cachedCandidates = ownerCandidatesCache.get(owner);
        if (cachedCandidates != null) {
            return cachedCandidates;
        }
        java.util.List<String> out = new java.util.ArrayList<>(3);
        String viaModNs = modClassToMojmap.get(owner);
        if (viaModNs != null) {
            out.add(viaModNs);
        }
        if (hostMappingsRef != null) {
            String viaHost = hostMappingsRef.obfToClass.get(owner);
            if (viaHost != null) {
                addCandidate(out, viaHost.replace('/', '.'));
            }
        }
        if (modMappingsRef != null) {
            String viaModObf = modMappingsRef.obfToClass.get(owner);
            if (viaModObf != null) {
                addCandidate(out, viaModObf);
            }
        }
        if (out.isEmpty() && owner.startsWith("net/minecraft/")) {
            out.add(owner);
        }
        ownerCandidatesCache.put(owner, out);
        return out;
    }

    /** 候选去重入表（点号形态统一）。 */
    private static void addCandidate(java.util.List<String> out, String mojmapDots) {
        if (mojmapDots == null || out.contains(mojmapDots)) {
            return;
        }
        out.add(mojmapDots);
    }

    /** R6-6：desc 整体的 mojmap 形态翻译（全链单一命名空间优先序——不逐名混序，
     * 防跨命名空间拼出实不存在的中问形态；未映射 L 名保留原名——java/lang 等
     * 两侧同名，安全）。modObfFirst：mod 版 obf 表先于宿主 obf 表（两候选各译
     * 一遍，由 twoStage* 逐候选精确键查找）。 */
    private String descToMojmap(String desc, boolean modObfFirst) {
        if (desc == null || desc.indexOf('L') < 0) {
            return desc;
        }
        // SA-1.6：翻译缓存——两优先序各自成表（依赖均为构建期定长：modClassToMojmap
        // 与两侧 ProGuard 构建后不再变化，缓存安全）；热路径原为每次逐字符重建。
        ConcurrentHashMap<String, String> cache = modObfFirst
                ? descMojmapModFirstCache : descMojmapHostFirstCache;
        String cachedDesc = cache.get(desc);
        if (cachedDesc != null) {
            return cachedDesc;
        }
        StringBuilder sb = new StringBuilder(desc.length());
        for (int i = 0; i < desc.length();) {
            char ch = desc.charAt(i);
            if (ch == 'L') {
                int end = desc.indexOf(';', i);
                if (end < 0) {
                    return desc;
                }
                String internal = desc.substring(i + 1, end);
                String mojmap = modClassToMojmap.get(internal);
                if (mojmap == null) {
                    String obf = null;
                    if (modObfFirst) {
                        obf = modMappingsRef != null
                                ? modMappingsRef.obfToClass.get(internal) : null;
                        if (obf == null && hostMappingsRef != null) {
                            obf = hostMappingsRef.obfToClass.get(internal);
                        }
                    } else if (hostMappingsRef != null) {
                        obf = hostMappingsRef.obfToClass.get(internal);
                        if (obf == null && modMappingsRef != null) {
                            obf = modMappingsRef.obfToClass.get(internal);
                        }
                    }
                    mojmap = obf != null ? obf : internal;
                }
                sb.append('L').append(mojmap.replace('.', '/')).append(';');
                i = end + 1;
            } else {
                sb.append(ch);
                i++;
            }
        }
        String translated = sb.toString();
        cache.put(desc, translated);
        return translated;
    }

    /** R6-6：跨版桥缓存（key = mappings 目录 + 宿主 ProGuard 身份）。 */
    private static final java.util.Map<String, ForgeSrgRemapper> CROSS_BRIDGES =
            new java.util.concurrent.ConcurrentHashMap<>();
    /** R6-6：桥数据源缺失/构建失败的防重复告警（同 key 只试一次）。 */
    private static final java.util.Set<String> CROSS_BRIDGE_FAILED =
            java.util.Collections.newSetFromMap(
                    new java.util.concurrent.ConcurrentHashMap<>());

    /** R6-6：跨版桥数据源定位。优先 1.20.1（SRG id→mojmap 名锚定版；可经
     * -Dnexus.srgBridgeVersion 覆盖），缺则取目录内字典序最新的 mcp_config_<ver>.zip；
     * 且要求配对的 <ver>_client_mappings.txt 在位（tsrg 与 ProGuard 必须同版——
     * obf 名逐版不同，跨版配对会使阶段一逆译全 miss）。返回 [tsrg, proguard]
     * 或 null。 */
    static Path[] locateBridgeSources(Path mappingsDir) {
        try {
            if (mappingsDir == null || !Files.isDirectory(mappingsDir)) {
                return null;
            }
            java.util.TreeSet<String> versions = new java.util.TreeSet<>();
            try (java.util.stream.Stream<Path> s = Files.list(mappingsDir)) {
                for (Path p : (Iterable<Path>) s::iterator) {
                    String fn = p.getFileName().toString();
                    if (fn.startsWith("mcp_config_") && fn.endsWith(".zip")) {
                        versions.add(fn.substring("mcp_config_".length(),
                                fn.length() - ".zip".length()));
                    }
                }
            }
            if (versions.isEmpty()) {
                return null;
            }
            java.util.List<String> ordered = new java.util.ArrayList<>(versions);
            java.util.Collections.reverse(ordered); // 新 → 旧（字典序）
            String pinned = System.getProperty("nexus.srgBridgeVersion", "1.20.1");
            ordered.remove(pinned);
            ordered.add(0, pinned); // 锚定版优先（任务规格：1.20.1 tsrg）
            for (String v : ordered) {
                Path tsrg = mappingsDir.resolve("mcp_config_" + v + ".zip");
                Path proguard = mappingsDir.resolve(v + "_client_mappings.txt");
                if (Files.isRegularFile(tsrg) && Files.isRegularFile(proguard)) {
                    return new Path[] {tsrg, proguard};
                }
            }
            return null;
        } catch (Throwable t) {
            return null;
        }
    }

    /** R6-6：跨版桥链（(mappingsDir, 宿主 ProGuard) 懒构建缓存；数据源缺失返回
     * null）。桥链 = 完整 ForgeSrgRemapper（1.20.1 tsrg + 1.20.1 client ProGuard
     * + 宿主 ProGuard；同输入组合与产线 1.20.1 链共享 CHAIN_CACHE 实例）——
     * 两段链只消费其 srg*ToMojmap 名表 + 宿主表，不依赖桥链直连键。 */
    public static ForgeSrgRemapper crossVersionBridge(Path mappingsDir,
            ProguardMappings hostMappings) {
        if (mappingsDir == null || hostMappings == null) {
            return null;
        }
        String key = mappingsDir.toAbsolutePath() + "@"
                + System.identityHashCode(hostMappings);
        ForgeSrgRemapper hit = CROSS_BRIDGES.get(key);
        if (hit != null) {
            return hit;
        }
        if (CROSS_BRIDGE_FAILED.contains(key)) {
            return null;
        }
        try {
            Path[] src = locateBridgeSources(mappingsDir);
            if (src == null) {
                CROSS_BRIDGE_FAILED.add(key);
                NexusLogger.warn("[SRG] cross-version bridge UNAVAILABLE"
                        + " (no paired mcp_config_<ver>.zip + <ver>_client_mappings.txt in "
                        + mappingsDir + "; srg ids stay unresolved on this chain)"
                        + " — load NOT interrupted");
                return null;
            }
            ForgeSrgRemapper bridge = build(src[0],
                    ProguardMappings.loadCached(src[1]), hostMappings);
            CROSS_BRIDGES.put(key, bridge);
            NexusLogger.info("[SRG] cross-version bridge armed"
                    + " (tsrg=" + src[0].getFileName() + " proguard=" + src[1].getFileName()
                    + " -> host obf)");
            return bridge;
        } catch (Throwable t) {
            CROSS_BRIDGE_FAILED.add(key);
            NexusLogger.warn("[SRG] cross-version bridge build failed"
                    + " (" + t + ") — load NOT interrupted");
            return null;
        }
    }

    /** R6-6：本链的跨版桥（build 期回填的 mappings 目录 + 本链宿主 ProGuard）。 */
    private ForgeSrgRemapper crossVersionBridge() {
        return crossVersionBridge(bridgeMappingsDir, hostMappingsRef);
    }

    /** R6-6：无链场景的独立解析面（伪场景/后续挂载面消费）：SRG id 两段链解析为
     * 宿主 obf 名。methodForm=false 为字段语义；返回 null = 未解析（不抛异常）。
     * 伪场景验证靶（宿主=24w06a，grep 交叉核对）：
     *   f_256750_（owner mojmap CreativeModeTabs / obf cou）→ 'g'（SEARCH）
     *   m_137492_（owner mojmap Util / obf ac，desc 双形态）→ 'a'（makeDescriptionId） */
    public static String resolveSrgCrossVersion(Path mappingsDir,
            ProguardMappings hostMappings, String owner, String name,
            String desc, boolean methodForm) {
        if (name == null || !isSrgMemberName(name)) {
            return null;
        }
        ForgeSrgRemapper bridge = crossVersionBridge(mappingsDir, hostMappings);
        if (bridge == null) {
            return null;
        }
        try {
            return methodForm
                    ? bridge.twoStageMethod(owner, name, desc, bridge)
                    : bridge.twoStageField(owner, name, bridge);
        } catch (Throwable t) {
            return null;
        }
    }

    /** desc 内部类名自 mod 命名空间译为 mojmap（Lnet/minecraft/...; 内部名替换；
     * 未映射类保留原名——java/lang 等两侧同名，安全）。 */
    private String modDescToMojmap(String desc) {
        if (desc == null || desc.indexOf('L') < 0) {
            return desc;
        }
        // SA-1.6：mod 命名空间 desc -> mojmap 翻译缓存（resolve* 热路径，每次调用
        // 原为逐字符重建；仅依赖构建期定长的 modClassToMojmap，缓存安全）。
        String cachedDesc = modDescCache.get(desc);
        if (cachedDesc != null) {
            return cachedDesc;
        }
        StringBuilder sb = new StringBuilder(desc.length());
        for (int i = 0; i < desc.length();) {
            char ch = desc.charAt(i);
            if (ch == 'L') {
                int end = desc.indexOf(';', i);
                if (end < 0) {
                    return desc;
                }
                String internal = desc.substring(i + 1, end);
                String mojmap = modClassToMojmap.get(internal);
                sb.append('L').append(mojmap != null ? mojmap : internal).append(';');
                i = end + 1;
            } else {
                sb.append(ch);
                i++;
            }
        }
        String translated = sb.toString();
        modDescCache.put(desc, translated);
        return translated;
    }

    /** mojmap 描述符 -> 宿主 obf 描述符（逐 L-名经宿主 ProGuard classToObf；未映射
     * 保留原名——client-only 类不在 server_mappings，变体键失配只是不命中，无错配）。 */
    static String translateDescToHost(String mojmapDesc, ProguardMappings hostMappings) {
        if (mojmapDesc == null || mojmapDesc.indexOf('L') < 0) {
            return mojmapDesc;
        }
        // SA-1.6：静态缓存（key = 宿主表身份戳 + desc；构建期 ~10^5 成员行的变体键
        // 预译热路径）。身份戳碰撞最坏多生成一个等价变体键（值由 srg 名决定，无错配面）。
        String cacheKey = System.identityHashCode(hostMappings) + "|" + mojmapDesc;
        String cached = DESC_TO_HOST_CACHE.get(cacheKey);
        if (cached != null) {
            return cached;
        }
        StringBuilder sb = new StringBuilder(mojmapDesc.length());
        for (int i = 0; i < mojmapDesc.length();) {
            char ch = mojmapDesc.charAt(i);
            if (ch == 'L') {
                int end = mojmapDesc.indexOf(';', i);
                if (end < 0) {
                    return mojmapDesc;
                }
                String mojmap = mojmapDesc.substring(i + 1, end);
                String host = hostMappings.obfInternal(mojmap.replace('/', '.'));
                sb.append('L').append(host != null ? host : mojmap).append(';');
                i = end + 1;
            } else {
                sb.append(ch);
                i++;
            }
        }
        String translated = sb.toString();
        DESC_TO_HOST_CACHE.put(cacheKey, translated);
        return translated;
    }

    /** R1-6：运行时描述符桥——desc 内部类名经 classMap 译为宿主 obf
     * （Lnet/minecraft/...; -> Lobf;）。供加载期/反射路径直接调用；绝不抛异常。 */
    public String mapDescRuntime(String desc) {
        if (desc == null || desc.indexOf('L') < 0) {
            return desc;
        }
        // SA-1.6：运行时 desc 桥缓存（反射路径重复 desc 零重译；key 含链尾身份戳——
        // NexusIRemapper 后挂载时自动分离旧缓存）。
        String cacheKey = chainStamp() + '|' + desc;
        String cached = descRuntimeCache.get(cacheKey);
        if (cached != null) {
            return cached;
        }
        StringBuilder sb = new StringBuilder(desc.length());
        for (int i = 0; i < desc.length();) {
            char ch = desc.charAt(i);
            if (ch == 'L') {
                int end = desc.indexOf(';', i);
                if (end < 0) {
                    return desc;
                }
                String internal = desc.substring(i + 1, end);
                String mapped = classMap.get(internal);
                if (mapped == null) {
                    // SA-1.6：classMap 未命中接 NexusIRemapper 链尾（mojmap->obf）——
                    // 反射路径的 desc 桥与字节码重映射共用同一链式语义。
                    mapped = chainClassViaIRemapper(internal);
                }
                sb.append('L').append(mapped != null ? mapped : internal).append(';');
                i = end + 1;
            } else {
                sb.append(ch);
                i++;
            }
        }
        String translated = sb.toString();
        descRuntimeCache.put(cacheKey, translated);
        return translated;
    }

    /** R1-6：SRG 成员 miss 诊断日志（owner/name/desc 三元组）。去重限量：
     * 最多记录 256 个不同 miss、warn 打印前 32 条（T3-O 实测整 jar 残留 srg
     * 引用可达千级，防日志风暴）；计数全量。绝不抛异常。 */
    private void recordMiss(String kind, String owner, String name, String desc) {
        missCount.incrementAndGet();
        try {
            synchronized (missSeen) {
                if (missSeen.size() >= 256
                        || !missSeen.add(kind + "|" + owner + "|" + name + "|" + desc)) {
                    return;
                }
                if (missLogged < 32) {
                    missLogged++;
                    NexusLogger.warn("[SRG] mapping miss kind=" + kind
                            + " owner=" + owner + " name=" + name + " desc=" + desc
                            + " (chain srg->mojmap->obf exhausted, original name kept;"
                            + " load NOT interrupted)");
                }
            }
        } catch (Throwable ignored) {
            // 诊断路径绝不抛
        }
    }

    /** R1-6：成员 miss 总数（诊断聚合，跨 jar 累计）。 */
    public long missTotal() {
        return missCount.get();
    }

    /** R1-6：tsrg2 时代标记（true = mod 类引用为 mojmap 形态）。 */
    public boolean isTsrg2Era() {
        return tsrg2Era;
    }

    // ==================== SA-1.6：运行时映射加固（chained remap 链尾 / 缺口诊断 / 缓存） ====================
    //
    // 语义：SRG 链产出的中间名是 mojmap；宿主 ProGuard（hostMappingsRef）是其
    // mojmap->obf 第二段的原生数据源，但该表可缺失（engine.hostMappings() 为 null）
    // 或未覆盖（server 表缺 client-only 类/成员）。NexusIRemapper.active() 是
    // Mixin 运行时挂载的 mojmap->obf 表（tiny），active 非 null 时作为第二段的
    // 链式回退（chained remap）——否则混淆宿主上残留 mojmap 名必然解析失败。

    /** SA-1.6：活跃 NexusIRemapper（mojmap->obf 链尾数据源）；绝不抛异常。 */
    private static NexusIRemapper activeIRemapper() {
        try {
            return NexusIRemapper.active();
        } catch (Throwable t) {
            return null;
        }
    }

    /** SA-1.6：链尾身份戳——参与全部含链尾语义的缓存键（IRemapper 后挂载/换实例
     * 时键自动分离，旧链尾（null）下的负缓存不会污染新链尾）。 */
    private static String chainStamp() {
        NexusIRemapper ir = activeIRemapper();
        return ir == null ? "0" : Integer.toString(System.identityHashCode(ir));
    }

    /** SA-1.6：类名 mojmap->obf 链尾（internal 形态进/出）。未挂载/未命中（含
     * mojmap==obf 的未混淆类）返回 null；绝不抛异常。 */
    static String chainClassViaIRemapper(String internalName) {
        NexusIRemapper ir = activeIRemapper();
        if (ir == null || internalName == null) {
            return null;
        }
        try {
            String obf = ir.map(internalName);
            if (obf != null && !obf.equals(internalName)) {
                chainHitLogOnce("class", internalName + " -> " + obf);
                return obf;
            }
            return null;
        } catch (Throwable t) {
            return null; // 链尾绝不抛（R1-6 容错语义）
        }
    }

    /** SA-1.6：方法名 mojmap->obf 链尾（owner 点号 + 全 mojmap desc 精确匹配——
     * IRemapper 的 tiny 成员行 desc 为全描述符；desc 为 null 时其内部跳过 desc
     * 校验按 owner+名匹配）。未挂载/miss 返回 null。 */
    static String chainMethodViaIRemapper(String mojmapOwnerDot, String mojmapName,
            String fullMojmapDesc) {
        NexusIRemapper ir = activeIRemapper();
        if (ir == null || mojmapName == null) {
            return null;
        }
        try {
            String obf = ir.mapMethodName(mojmapOwnerDot, mojmapName, fullMojmapDesc);
            if (obf != null && !obf.equals(mojmapName)) {
                chainHitLogOnce("method", mojmapOwnerDot + "/" + mojmapName + " -> " + obf);
                return obf;
            }
            return null;
        } catch (Throwable t) {
            return null;
        }
    }

    /** SA-1.6：字段名 mojmap->obf 链尾（desc 可空——tiny 字段行无 desc 列时按名匹配）。 */
    static String chainFieldViaIRemapper(String mojmapOwnerDot, String mojmapName,
            String mojmapFieldDesc) {
        NexusIRemapper ir = activeIRemapper();
        if (ir == null || mojmapName == null) {
            return null;
        }
        try {
            String obf = ir.mapFieldName(mojmapOwnerDot, mojmapName, mojmapFieldDesc);
            if (obf != null && !obf.equals(mojmapName)) {
                chainHitLogOnce("field", mojmapOwnerDot + "/" + mojmapName + " -> " + obf);
                return obf;
            }
            return null;
        } catch (Throwable t) {
            return null;
        }
    }

    /** SA-1.6：类名链式解析的缓存包装（asmRemapper.map 的 classMap miss 路径；
     * 负缓存哨兵 + 链尾身份戳）。未配置链尾/未命中返回原 internalName（同旧行为）。 */
    private String mapClassChained(String internalName) {
        if (internalName == null) {
            return null;
        }
        String cacheKey = chainStamp() + '|' + internalName;
        String cached = classChainCache.get(cacheKey);
        if (cached != null) {
            return NULL_SENTINEL.equals(cached) ? internalName : cached;
        }
        String chained = chainClassViaIRemapper(internalName);
        classChainCache.put(cacheKey, chained == null ? NULL_SENTINEL : chained);
        return chained != null ? chained : internalName;
    }

    /** SA-1.6：映射表缺口 WARN——同缺口形态只打一行（[SRG] 结构化前缀），绝不抛异常。 */
    private static void warnGapOnce(String gapKey, String detail) {
        try {
            if (GAP_WARNED.add(gapKey)) {
                NexusLogger.warn("[SRG] WARN mapping table missing: " + detail);
            }
        } catch (Throwable ignored) {
            // 诊断路径绝不抛
        }
    }

    /** SA-1.6：链式 remap 首次命中日志（每 kind 一行，[SRG] 结构化前缀——供
     * grep 验证 NexusIRemapper 链尾真实生效；去重防日志风暴）。 */
    private static void chainHitLogOnce(String kind, String detail) {
        try {
            if (CHAIN_HIT_LOGGED.add(kind)) {
                NexusLogger.info("[SRG] chained remap engaged via NexusIRemapper"
                        + " (mojmap->obf fallback): kind=" + kind + " " + detail);
            }
        } catch (Throwable ignored) {
            // 诊断路径绝不抛
        }
    }

    /** srg 成员名形态（TSRG1 func_/field_，TSRG2 m_/f_）。SA-1.6：null 入参防
     * NPE（红线：任何输入不抛异常）。 */
    static boolean isSrgMemberName(String name) {
        return name != null && (name.startsWith("func_") || name.startsWith("field_")
                || name.startsWith("m_") || name.startsWith("f_"));
    }

    // ==================== SA-2.5（Round 2）：链式重映射自检入口（纯 JVM） ====================
    //
    // 语义：SA-1.6 的链式 remap（SRG -> mojmap -> obf，NexusIRemapper 链尾）需要可重复
    // 自检。selfTest() 不触碰 MixinEnvironment、不启动游戏、不修改任何 net/minecraft
    // 类；仅在 NexusIRemapper.active()==null 时反射注入一个「伪」NexusIRemapper
    //（load("1.21.1") 内置表，package-private 同包可调）并在 finally 还原——已有
    // 挂载实例时直接复用，不写静态字段。任何环境缺口（内置表缺失/锚定样本不在表内）
    // 返回单行 [SRG] selftest WARN，不抛异常。

    /** SA-2.5：自检锚定样本（TSRG1 时代 mod 字节码类引用形态 net/minecraft/src/C_XXXX_）。 */
    private static final String ST_SRG_OWNER = "net/minecraft/src/C_1234_";
    /** SA-2.5：desc 内嵌 L 类型样本（验证 SRG 时代 desc -> mojmap desc 翻译段喂给链尾）。 */
    private static final String ST_SRG_ARG_OWNER = "net/minecraft/src/C_2345_";
    private static final String ST_MOJMAP_OWNER = "net/minecraft/client/gui/screens/TitleScreen";
    private static final String ST_MOJMAP_ARG = "net/minecraft/client/gui/GuiGraphics";
    /** ProguardMappings / IRemapper owner 键为 mojmap FQCN 点号形态（与产线 ownerDot 一致）。 */
    private static final String ST_MOJMAP_OWNER_DOT = ST_MOJMAP_OWNER.replace('/', '.');
    private static final String ST_MOJMAP_ARG_DOT = ST_MOJMAP_ARG.replace('/', '.');
    private static final String ST_SRG_DESC = "(L" + ST_SRG_ARG_OWNER + ";IIF)V";
    private static final String ST_MOJMAP_DESC = "(L" + ST_MOJMAP_ARG + ";IIF)V";

    /** SA-2.5：自检断言聚合（checks 全量计数；fails/ok 标签拼入单行结果）。 */
    private static final class SelfTestReport {
        int checks;
        final java.util.List<String> fails = new java.util.ArrayList<>();
        final java.util.List<String> ok = new java.util.ArrayList<>();

        void check(boolean cond, String failDetail, String okLabel) {
            checks++;
            if (cond) {
                ok.add(okLabel);
            } else {
                fails.add(failDetail);
            }
        }
    }

    /** SA-2.5：NexusLogger 内存快照中含指定子串的行数（WARN 单行去重断言用）。 */
    private static int countLogLine(String needle) {
        int n = 0;
        for (String line : NexusLogger.tail()) {
            if (line.contains(needle)) {
                n++;
            }
        }
        return n;
    }

    /**
     * SA-2.5：链式重映射自检（纯 JVM，不触碰 MixinEnvironment；绝不抛异常）。
     * <ul>
     *   <li>A 段（无 tsrg 表）：build(null/缺失路径) 返回 EMPTY_CHAIN，同缺口形态只打
     *       一行 [SRG] WARN；空链 resolve* 为 null、asmRemapper/mapDescRuntime 恒等；</li>
     *   <li>B 段（最小 SRG 内存表）：TSRG1 形态——类引用 net/minecraft/src/C_1234_、
     *       func_12345_a→init、field_12346_b→fading、func_12347_c→renderBackground
     *       （desc 含 L 类型 C_2345_→GuiGraphics）；宿主/mod ProGuard 均 null（纯链尾
     *       场景）。链尾未挂载时原名保留；注入伪 NexusIRemapper 后 mapMethodName /
     *       mapFieldName / desc 三面均经「SRG→mojmap→obf」两段命中，desc 失配保持原名；</li>
     *   <li>C 段（产线 build() 路径）：临时最小 tsrg + 内存 mod ProGuard + 宿主 ProGuard
     *       缺失 → 构建期类链经链尾补全（classMap）、SRG 时代 desc 桥、成员两段链。</li>
     * </ul>
     * 返回单行 {@code "[SRG] selftest PASS: ..."} / {@code FAIL: ...} / {@code WARN: ...}
     * （环境缺口：内置表缺失或锚定样本不在当前挂载表内）。
     */
    public static String selfTest() {
        SelfTestReport rep = new SelfTestReport();
        String tailDesc = "none";
        String warnLine = null;
        ForgeSrgRemapper mini = null;
        NexusIRemapper prev = activeIRemapper();
        java.lang.reflect.Field activeField = null;
        boolean injected = false;
        try {
            // ---- A. 无 tsrg 表：空链 + 同形态单行 WARN，任何输入不抛异常 ----
            Path missing = Path.of(System.getProperty("java.io.tmpdir", "."),
                    "nexus-srg-selftest-missing-" + System.nanoTime() + ".tsrg");
            int warnBefore = countLogLine(missing.toString());
            ForgeSrgRemapper emptyNull = build(null, null, null);
            ForgeSrgRemapper emptyMissing = build(missing, null, null);
            ForgeSrgRemapper emptyAgain = build(missing, null, null);
            int warnAfter = countLogLine(missing.toString());
            rep.check(emptyNull == EMPTY_CHAIN && emptyMissing == EMPTY_CHAIN
                    && emptyAgain == EMPTY_CHAIN,
                    "no-tsrg build must return EMPTY_CHAIN (null=" + (emptyNull == EMPTY_CHAIN)
                    + " missing=" + (emptyMissing == EMPTY_CHAIN) + ")",
                    "noTsrg=EMPTY_CHAIN");
            rep.check(warnAfter - warnBefore == 1,
                    "no-tsrg WARN lines for same gap shape=" + (warnAfter - warnBefore)
                    + " (expected exactly 1: deduped)", "noTsrg=warnOncePerShape");
            rep.check(emptyMissing.sizeSummary() == 0
                    && emptyMissing.resolveMethod(ST_SRG_OWNER, "func_12345_a", "()V") == null
                    && emptyMissing.resolveField(ST_SRG_OWNER, "field_12346_b", "Z") == null,
                    "empty chain must resolve method/field to null", "noTsrg=resolveNull");
            Remapper emptyRm = emptyMissing.asmRemapper();
            rep.check(ST_SRG_OWNER.equals(emptyRm.map(ST_SRG_OWNER))
                    && "func_12345_a".equals(emptyRm.mapMethodName(ST_SRG_OWNER, "func_12345_a", "()V"))
                    && "field_12346_b".equals(emptyRm.mapFieldName(ST_SRG_OWNER, "field_12346_b", "Z"))
                    && ST_SRG_DESC.equals(emptyRm.mapDesc(ST_SRG_DESC))
                    && ST_SRG_DESC.equals(emptyMissing.mapDescRuntime(ST_SRG_DESC)),
                    "empty chain must be identity (class/method/field/desc)", "noTsrg=identity");

            // ---- B. 最小 SRG 内存表（3 条核心 + 1 条 L-desc 样本），宿主/mod ProGuard 缺失 ----
            mini = new ForgeSrgRemapper(); // 私有构造：同类内直接实例化，不触碰任何数据源
            mini.tsrg2Era = false; // TSRG1：mod 类引用 = SRG 类名
            mini.modClassToMojmap.put(ST_SRG_OWNER, ST_MOJMAP_OWNER);
            mini.modClassToMojmap.put(ST_SRG_ARG_OWNER, ST_MOJMAP_ARG);
            mini.srgMethodToMojmap.put("func_12345_a", "init");
            mini.srgMethodToMojmap.put("func_12347_c", "renderBackground");
            mini.srgFieldToMojmap.put("field_12346_b", "fading");
            String mojmapOwnerInternal = ST_MOJMAP_OWNER;
            String mojmapDesc = "(L" + mojmapOwnerInternal + ";)V";

            if (prev == null) {
                // B1. 链尾未挂载：全链 miss → 原名保留 / null（不抛异常）
                Remapper miniRm0 = mini.asmRemapper();
                rep.check(mini.resolveMethod(ST_SRG_OWNER, "func_12345_a", "()V") == null
                        && "func_12345_a".equals(miniRm0.mapMethodName(ST_SRG_OWNER, "func_12345_a", "()V"))
                        && "field_12346_b".equals(miniRm0.mapFieldName(ST_SRG_OWNER, "field_12346_b", "Z"))
                        && mojmapOwnerInternal.equals(miniRm0.map(mojmapOwnerInternal)),
                        "without chain tail the mini table must keep original names", "noTail=identity");
            }

            // ---- 链尾注入（active()==null 时 load("1.21.1")，反射写私有静态 active，finally 还原） ----
            NexusIRemapper tail = prev;
            if (tail == null) {
                tail = NexusIRemapper.load("1.21.1"); // package-private：同包可调
                if (tail == null || tail.mappingCount() == 0) {
                    warnLine = "[SRG] selftest WARN: NexusIRemapper builtin table unavailable"
                            + " (entryCount=0; need nexus/obf/runtime_mappings.tiny on classpath)"
                            + " — chain tail NOT verifiable, chained checks skipped; load NOT interrupted";
                    tail = null;
                } else {
                    activeField = NexusIRemapper.class.getDeclaredField("active");
                    if (!activeField.trySetAccessible()) {
                        activeField.setAccessible(true);
                    }
                    activeField.set(null, tail);
                    injected = true;
                    tailDesc = "selfloaded-1.21.1(entries=" + tail.mappingCount() + ")";
                }
            } else {
                tailDesc = "premounted-active(entries=" + tail.mappingCount() + ")";
            }

            if (tail != null) {
                // 锚定样本必须被链尾自身认识（否则该表无法验证链式——WARN 语义，不抛）
                String expMethod = tail.mapMethodName(ST_MOJMAP_OWNER_DOT, "init", "()V");
                String expMethodDesc = tail.mapMethodName(ST_MOJMAP_OWNER_DOT, "renderBackground", ST_MOJMAP_DESC);
                String expField = tail.mapFieldName(ST_MOJMAP_OWNER_DOT, "fading", null);
                String expClass = tail.map(mojmapOwnerInternal);
                boolean anchorOk = expMethod != null && !"init".equals(expMethod)
                        && expMethodDesc != null && !"renderBackground".equals(expMethodDesc)
                        && expField != null && !"fading".equals(expField)
                        && expClass != null && !expClass.equals(mojmapOwnerInternal);
                if (!anchorOk) {
                    warnLine = "[SRG] selftest WARN: active NexusIRemapper table (" + tailDesc
                            + ") lacks anchor sample TitleScreen/init/renderBackground/fading"
                            + " — chain tail NOT verifiable on this table; load NOT interrupted";
                } else {
                    if (injected) {
                        // 自加载 1.21.1 表：独立硬编码真值（非循环自证）
                        rep.check("aT_".equals(expMethod) && "b".equals(expMethodDesc)
                                && "y".equals(expField) && "fof".equals(expClass),
                                "1.21.1 anchor ground truth mismatch: init=" + expMethod
                                + " renderBackground=" + expMethodDesc + " fading=" + expField
                                + " TitleScreen=" + expClass,
                                "anchor=1.21.1 ground truth (aT_/b/y/fof)");
                    }

                    // B2. 方法面：SRG 名 --(srgMethodToMojmap)--> init --(链尾)--> obf
                    Remapper miniRm = mini.asmRemapper();
                    String m = miniRm.mapMethodName(ST_SRG_OWNER, "func_12345_a", "()V");
                    String mResolved = mini.resolveMethod(ST_SRG_OWNER, "func_12345_a", "()V");
                    rep.check(expMethod.equals(m) && expMethod.equals(mResolved),
                            "mapMethodName(func_12345_a,()V)=" + m + " resolve=" + mResolved
                            + " (expected " + expMethod + ")", "chain method func_12345_a->init->" + expMethod);
                    // desc 面（方法）：SRG 时代 desc --(modClassToMojmap)--> mojmap desc --(链尾精确匹配)--> obf
                    String md = miniRm.mapMethodName(ST_SRG_OWNER, "func_12347_c", ST_SRG_DESC);
                    rep.check(expMethodDesc.equals(md),
                            "mapMethodName(func_12347_c," + ST_SRG_DESC + ")=" + md
                            + " (expected " + expMethodDesc + ")", "chain methodDesc func_12347_c->renderBackground->" + expMethodDesc);
                    // desc 失配：宁可不映射，绝不映射错（链尾 desc 精确匹配语义）
                    String mm = miniRm.mapMethodName(ST_SRG_OWNER, "func_12345_a", "(I)V");
                    rep.check("func_12345_a".equals(mm),
                            "desc-mismatch must keep original name, got " + mm, "chain descMismatch=(I)V kept");
                    // 字段面：SRG 名 --(srgFieldToMojmap)--> fading --(链尾)--> obf
                    String f = miniRm.mapFieldName(ST_SRG_OWNER, "field_12346_b", "Z");
                    String fResolved = mini.resolveField(ST_SRG_OWNER, "field_12346_b", "Z");
                    rep.check(expField.equals(f) && expField.equals(fResolved),
                            "mapFieldName(field_12346_b,Z)=" + f + " resolve=" + fResolved
                            + " (expected " + expField + ")", "chain field field_12346_b->fading->" + expField);
                    // 类面：classMap miss --(mapClassChained/链尾)--> obf
                    String c = miniRm.map(mojmapOwnerInternal);
                    String cRt = mini.asmRemapper().map(mojmapOwnerInternal.replace('/', '.'));
                    rep.check(expClass.equals(c) && expClass.equals(cRt),
                            "map(TitleScreen)=" + c + " dots-form=" + cRt + " (expected " + expClass + ")",
                            "chain class TitleScreen->" + expClass);
                    // desc 面：运行时 desc 桥 + ASM mapDesc 逐 L 名经链尾
                    String d1 = mini.mapDescRuntime(mojmapDesc);
                    String d2 = miniRm.mapDesc(mojmapDesc);
                    String expDesc = "(L" + expClass + ";)V";
                    rep.check(expDesc.equals(d1) && expDesc.equals(d2),
                            "desc bridge mapDescRuntime=" + d1 + " asm.mapDesc=" + d2
                            + " (expected " + expDesc + ")", "chain desc " + mojmapDesc + "->" + expDesc);

                    // ---- C. 产线 build() 路径：临时最小 tsrg + 内存 mod ProGuard + 宿主 ProGuard 缺失 ----
                    Path tmpDir = Files.createTempDirectory("nexus-srg-selftest");
                    Path tsrg = tmpDir.resolve("joined.tsrg");
                    Files.writeString(tsrg, "abc " + ST_SRG_OWNER + "\n"
                            + "\taq ()V func_12345_a\n"
                            + "\tas field_12346_b\n"
                            + "\tar (Ldef;IIF)V func_12347_c\n"
                            + "def " + ST_SRG_ARG_OWNER + "\n", StandardCharsets.UTF_8);
                    try {
                        ProguardMappings modPg = new ProguardMappings();
                        modPg.obfToClass.put("abc", ST_MOJMAP_OWNER_DOT);
                        modPg.classToObf.put(ST_MOJMAP_OWNER_DOT, "abc");
                        modPg.obfToClass.put("def", ST_MOJMAP_ARG_DOT);
                        modPg.classToObf.put(ST_MOJMAP_ARG_DOT, "def");
                        // ProguardMappings 键为 args-only 描述符（热修复 #9 语义；与真实 parse 一致）
                        modPg.memberToObf.put(ST_MOJMAP_OWNER_DOT + "/init" + argsOnly("()V"), "aq");
                        modPg.memberToObf.put(ST_MOJMAP_OWNER_DOT + "/renderBackground" + argsOnly(ST_MOJMAP_DESC), "ar");
                        modPg.memberToObf.put(ST_MOJMAP_OWNER_DOT + "/fading", "as");
                        modPg.fieldDesc.put(ST_MOJMAP_OWNER_DOT + "/fading", "Z");
                        // hostMappings=null → 缺口 WARN + EMPTY 表降级；类链/成员第二段全部经链尾
                        ForgeSrgRemapper built = build(tsrg, modPg, null);
                        Remapper builtRm = built.asmRemapper();
                        String bc = builtRm.map(ST_SRG_OWNER);
                        String bm = builtRm.mapMethodName(ST_SRG_OWNER, "func_12345_a", "()V");
                        String bf = builtRm.mapFieldName(ST_SRG_OWNER, "field_12346_b", "Z");
                        String bd = built.mapDescRuntime("(L" + ST_SRG_OWNER + ";)V");
                        String bmd = builtRm.mapMethodName(ST_SRG_OWNER, "func_12347_c", ST_SRG_DESC);
                        rep.check(!built.isTsrg2Era() && expClass.equals(bc) && expMethod.equals(bm)
                                && expField.equals(bf) && ("(L" + expClass + ";)V").equals(bd)
                                && expMethodDesc.equals(bmd),
                                "build-path mismatch: tsrg2=" + built.isTsrg2Era() + " class=" + bc
                                + " method=" + bm + " field=" + bf + " desc=" + bd
                                + " methodDesc=" + bmd,
                                "buildPath tsrg1 class/method/field/desc via chain tail");
                    } finally {
                        Files.deleteIfExists(tsrg);
                        Files.deleteIfExists(tmpDir);
                    }
                }
            }
        } catch (Throwable t) {
            rep.fails.add("unexpected exception: " + t);
        } finally {
            if (injected) {
                try {
                    activeField.set(null, prev); // 还原（prev == null）
                } catch (Throwable restoreErr) {
                    rep.fails.add("active IRemapper restore failed: " + restoreErr);
                }
            }
        }
        // 链尾还原 + 缓存键链尾身份戳分离（还原后同三元组回到未挂载形态的结果）
        rep.check(activeIRemapper() == prev, "active IRemapper not restored (prev=" + prev + ")",
                "tailRestored");
        if (mini != null && prev == null) {
            String after = mini.resolveMethod(ST_SRG_OWNER, "func_12345_a", "()V");
            rep.check(after == null, "after tail restore resolve must be null again, got " + after,
                    "cacheStampSeparated");
        }
        // 环境缺口 WARN 仅在无断言失败时作为结果行（A 段失败仍须报 FAIL，不被 WARN 掩盖）
        if (warnLine != null && rep.fails.isEmpty()) {
            return warnLine + " | passed checks=" + rep.checks + " fails=0";
        }
        String line = rep.fails.isEmpty()
                ? "[SRG] selftest PASS: checks=" + rep.checks + " tail=" + tailDesc
                + "; " + String.join("; ", rep.ok)
                : "[SRG] selftest FAIL: checks=" + rep.checks + " failed=" + rep.fails.size()
                + "; " + String.join("; ", rep.fails) + " | ok: " + String.join("; ", rep.ok)
                + (warnLine == null ? "" : " | env: " + warnLine);
        return line;
    }

    /** SA-2.5：命令行自检入口（纯 JVM）：
     * {@code java -cp "/tmp/sa2_5_classes:build/classes:lib/*" nexus.translate.ForgeSrgRemapper}
     * 打印 selfTest 单行结果；退出码 0 = PASS/WARN（环境缺口非失败），2 = FAIL。 */
    public static void main(String[] args) {
        String line = selfTest();
        System.out.println(line);
        if (line.contains(" selftest FAIL")) {
            System.exit(2);
        }
    }

    /** 用本链重映射单个 class 字节（ASM ClassRemapper 纯改名：类名/成员名/描述符/
     * 栈帧类型/泛型签名一致换名，帧结构保持原样——改名是双射，语义等价安全）。 */
    public byte[] remapClass(byte[] classBytes) {
        ClassReader reader = new ClassReader(classBytes);
        ClassWriter writer = new ClassWriter(0);
        reader.accept(new ClassRemapper(writer, asmRemapper()), 0);
        return writer.toByteArray();
    }
}
