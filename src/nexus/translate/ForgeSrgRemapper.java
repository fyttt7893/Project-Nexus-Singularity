package nexus.translate;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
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
                return mapped != null ? mapped : internalName;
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
     *    accessor 名）——覆盖方法行缺失/build 期宿主未解的残余形态 */
    public String resolveMethod(String owner, String name, String desc) {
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
                recordMiss("method", owner, name, desc);
            }
            return mapped;
        } catch (Throwable t) {
            // 运行时容错（R1-6）：映射缺陷不允许中断加载，回退原名
            recordMiss("method(err)", owner, name, desc);
            return null;
        }
    }

    /** R1-6 运行时字段名解析全链（语义同 resolveMethod）。 */
    public String resolveField(String owner, String name, String desc) {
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
                mapped = resolveViaMojmapField(owner, name);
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
        if (hostMappingsRef == null || owner == null) {
            return null;
        }
        String mojmapOwner = modClassToMojmap.get(owner);
        if (mojmapOwner == null) {
            if (!tsrg2Era || !owner.startsWith("net/minecraft/")) {
                return null;
            }
            mojmapOwner = owner;
        }
        String argsMojmap = argsOnly(modDescToMojmap(desc));
        return hostMappingsRef.memberToObf.get(ProguardMappings.memberKey(
                mojmapOwner.replace('/', '.'), name, argsMojmap));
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
        String argsMojmap = argsOnly(modDescToMojmap(desc));
        // ① 宿主 record accessor 方法（组件名 = accessor 名，Java record 语义）
        String hostMethod = hostMappingsRef.memberToObf.get(ProguardMappings.memberKey(
                ownerDot, component, argsMojmap));
        if (hostMethod != null) {
            return hostMethod;
        }
        // ② R3-5 建议：宿主 record 字段 obf 名即 accessor 方法名（末级兜底）
        return hostMappingsRef.memberToObf.get(ProguardMappings.memberKey(
                ownerDot, component, ""));
    }

    /** mojmap 回退阶段（字段）。 */
    private String resolveViaMojmapField(String owner, String name) {
        if (hostMappingsRef == null || owner == null) {
            return null;
        }
        String mojmapOwner = modClassToMojmap.get(owner);
        if (mojmapOwner == null) {
            if (!tsrg2Era || !owner.startsWith("net/minecraft/")) {
                return null;
            }
            mojmapOwner = owner;
        }
        return hostMappingsRef.memberToObf.get(ProguardMappings.memberKey(
                mojmapOwner.replace('/', '.'), name, ""));
    }

    /** desc 内部类名自 mod 命名空间译为 mojmap（Lnet/minecraft/...; 内部名替换；
     * 未映射类保留原名——java/lang 等两侧同名，安全）。 */
    private String modDescToMojmap(String desc) {
        if (desc == null || desc.indexOf('L') < 0) {
            return desc;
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
        return sb.toString();
    }

    /** mojmap 描述符 -> 宿主 obf 描述符（逐 L-名经宿主 ProGuard classToObf；未映射
     * 保留原名——client-only 类不在 server_mappings，变体键失配只是不命中，无错配）。 */
    static String translateDescToHost(String mojmapDesc, ProguardMappings hostMappings) {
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
                String host = hostMappings.obfInternal(mojmap.replace('/', '.'));
                sb.append('L').append(host != null ? host : mojmap).append(';');
                i = end + 1;
            } else {
                sb.append(ch);
                i++;
            }
        }
        return sb.toString();
    }

    /** R1-6：运行时描述符桥——desc 内部类名经 classMap 译为宿主 obf
     * （Lnet/minecraft/...; -> Lobf;）。供加载期/反射路径直接调用；绝不抛异常。 */
    public String mapDescRuntime(String desc) {
        if (desc == null || desc.indexOf('L') < 0) {
            return desc;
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
                sb.append('L').append(mapped != null ? mapped : internal).append(';');
                i = end + 1;
            } else {
                sb.append(ch);
                i++;
            }
        }
        return sb.toString();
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
                    NexusLogger.warn("ForgeSrgRemapper: SRG " + kind + " mapping miss"
                            + " owner=" + owner + " name=" + name + " desc=" + desc
                            + " (chain srg->mojmap exhausted, original name kept;"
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

    /** srg 成员名形态（TSRG1 func_/field_，TSRG2 m_/f_）。 */
    static boolean isSrgMemberName(String name) {
        return name.startsWith("func_") || name.startsWith("field_")
                || name.startsWith("m_") || name.startsWith("f_");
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
