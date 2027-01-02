package nexus.translate.nsme;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.lang.reflect.Field;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import nexus.core.NexusLogger;
import nexus.translate.ProguardMappings;

/**
 * NsmeBridgeFabricMember（T3-Q / R1-5）：Fabric intermediary / NeoForge mojmap
 * 成员名残留于 obf 类的运行期解析桥（V9.6 R1 新建，SA-1.5 名下）。
 *
 * 真实失败面（results_v8_0 十六轮运行时诊断原文）：
 *  - fabric-carpet-1.20-1.4.112+v230608：NSFE "Class dga/cws/dac does not have member
 *    field 'dfy/cwq/daa field_10369'"（CarpetSettings.&lt;clinit&gt;:58；每宿主 obf 名不同，
 *    ×10 槽）——intermediary 字段名未随类翻译。
 *    语料实证：data/component_pool/fabric-carpet-1.16.5 jar 内 CarpetSettings 引用
 *    `net/minecraft/class_2246.field_10369`（intermediary 完整形态）。
 *  - balm-neoforge-1.21.1-21.0.68：NSME 'ahg/ajh/vk/yt.fromNamespaceAndPath(
 *    java.lang.String, java.lang.String)'（×12 槽）——NeoForge 1.21.1 生产字节码为 mojmap
 *    命名空间，类已译宿主 obf、成员名（mojmap 形）未译。
 *
 * 根因：intermediary→official 预重映射（TinyRemapperIntegration.remapForHost）与
 * SRG 链（ForgeSrgRemapper）同病——tiny-remapper 成员改名要求 owner 类在其类模型中，
 * mod 版 MC 类不在 → 成员映射被静默丢弃（类链不依赖类模型故类名已译）。
 *
 * 解析链（本桥核心设计——intermediary id 是稳定枢纽，全部在宿主版映射内闭环）：
 *   A. intermediary 成员：运行期 obf owner --[宿主版 official<->intermediary tiny]-->
 *      intermediary 类 id；在该类行下按 intermediary 成员名取 official 列 = 宿主 obf
 *      成员名。intermediary id 跨版本不重用（Fabric 官方承诺），跨版本安全。
 *   B. mojmap 成员（NeoForge 1.20.5+/1.21+ 生产格式）：obf owner --[宿主 ProguardMappings
 *      obfToClass]--> mojmap owner；desc 反译 obf→mojmap；memberToObf 查得宿主 obf
 *      成员名（与 LegacyApiBridge 的映射驱动原则一致：绝不硬编码混淆名）。
 *
 * tiny v2 数据源：宿主版 net/fabricmc/intermediary/&lt;ver&gt;/intermediary-&lt;ver&gt;-v2.jar
 * （scripts/fetch_mappings.py 下载；TinyRemapperIntegration.boot 同源）——本类自适应
 * plain/.gz/.jar 三形态，懒加载 + 双向缓存。R2-6 已接线（R1-5 REQUEST #4）：
 * TinyRemapperIntegration.remapForHost 进入时把已 staged 的宿主版 tiny 透传本类
 * tinyMappings(path)；内核侧 BridgeContext/反射重试消费点见 REQUESTS（SA-2.4 名下）。
 *
 * SA-4.6（Round 4，Dynmap obf 字段 NSFE 根修）：NSFE 原文 "Class dfy does not have member
 * field 'net.minecraft.core.RegistryBlockID q'"（Dynmap-3.7-beta-8-spigot，1.21.1）。classify 归
 * MOJMAP_MEMBER_ON_OBF_OWNER，但 name=q 已是宿主 obf（非 mojmap 名）→ 链 B 的 hostMemberOf /
 * mapFieldName 对 "q" 必 miss → 桥 "none"；且 BridgeContext 无加载器无法反射。本类补
 * {@link #findHostFieldDeep} 字段门面：① mojmap 名形态走链 B 取宿主 obf 名后精确定位；
 * ② 纯 obf 形态（owner/name 已宿主化，仅 desc 残留 Spigot 类名 RegistryBlockID）转
 * NsmeBridgeSrgMember.findHostFieldDeep 容差直查（同名唯一 + desc 判泄漏）。resolve() 的
 * BridgePlan 语义不变（无 desc 字段，不能把 "q→q" 伪装成已解决——见 REQUESTS hostDesc）。
 */
public final class NsmeBridgeFabricMember implements NsmeBridgeRegistry.Bridge {

    // ================= tiny v2 双向索引（懒加载缓存） =================

    /** key = intermediary 类 id（class_XXXX）或 official obf 类名 -> 类内成员双向表。 */
    private static final Map<String, MemberTable> TINY_CLASS_BY_OFFICIAL =
            new ConcurrentHashMap<>();
    private static final Map<String, MemberTable> TINY_CLASS_BY_INTERMEDIARY =
            new ConcurrentHashMap<>();
    private static volatile String loadedTinySource;

    /** 一个类的成员双向表（official<->intermediary）。 */
    static final class MemberTable {
        final String officialClass;
        final String intermediaryClass;
        /** intermediaryName -> official(obf) 名；方法键附 desc 消歧。 */
        final Map<String, String> fieldByIntermediary = new ConcurrentHashMap<>();
        final Map<String, String> methodByIntermediary = new ConcurrentHashMap<>();
        final Map<String, String> fieldByOfficial = new ConcurrentHashMap<>();
        final Map<String, String> methodByOfficial = new ConcurrentHashMap<>();

        MemberTable(String officialClass, String intermediaryClass) {
            this.officialClass = officialClass;
            this.intermediaryClass = intermediaryClass;
        }
    }

    /** tiny 成员表键：intermediary/official 名 + desc（desc 形变时退化为裸名覆盖）。 */
    private static String memberKey(String name, String desc) {
        return desc == null || desc.isEmpty() ? name : name + desc;
    }

    /**
     * 挂载 tiny 映射（幂等；plain/.gz/.jar 三形态自适应）。
     * 解析失败/无条目时保留空表——解析失败返回 false（调用方记真实日志）。
     * R2-6 修正：成员行按官方 tiny v2 真实格式解析（实测 data/mappings/
     * fabric_intermediary_*.tiny 为短形 "\tf\t<desc>\t<official>\t<intermediary>"，
     * desc 紧随标记符；旧实现按 "\tFIELD\t<official>\t<desc>..." 假想序解析，
     * 对真实文件成员零命中）；命名空间顺序从 header（tiny\t2\t0\t<ns1>\t<ns2>）自适应。
     */
    public static synchronized boolean tinyMappings(Path tinyFile) {
        if (tinyFile == null) {
            return false;
        }
        String source = tinyFile.toString();
        if (source.equals(loadedTinySource)) {
            return !TINY_CLASS_BY_OFFICIAL.isEmpty();
        }
        try (BufferedReader br = openTiny(tinyFile)) {
            String line;
            MemberTable current = null;
            boolean first = true;
            boolean officialFirst = true; // header ns1 非 intermediary 则 official 在前
            int members = 0;
            while ((line = br.readLine()) != null) {
                if (line.isEmpty()) {
                    continue;
                }
                if (first) {
                    first = false;
                    if (!line.startsWith("tiny\t2\t")) {
                        NexusLogger.warn("NsmeBridgeFabricMember: not a tiny v2 file: "
                                + tinyFile.getFileName() + " (header=" + line.split("\t")[0] + ")");
                        return false;
                    }
                    String[] h = line.split("\t");
                    if (h.length >= 4 && h[3].equalsIgnoreCase("intermediary")) {
                        officialFirst = false; // intermediary\tofficial 序
                    }
                    continue;
                }
                if (line.charAt(0) == 'c' && line.startsWith("c\t")) {
                    // 类行："c\t<ns1 类名>\t<ns2 类名>"（多余命名空间列忽略）
                    String[] p = line.split("\t");
                    if (p.length >= 3) {
                        String officialName = officialFirst ? p[1] : p[2];
                        String intermediaryName = officialFirst ? p[2] : p[1];
                        current = new MemberTable(officialName, intermediaryName);
                        TINY_CLASS_BY_OFFICIAL.putIfAbsent(officialName, current);
                        TINY_CLASS_BY_INTERMEDIARY.putIfAbsent(intermediaryName, current);
                    }
                } else if (line.startsWith("\tf\t") || line.startsWith("\tm\t")
                        || line.startsWith("\tFIELD\t") || line.startsWith("\tMETHOD\t")) {
                    if (current == null) {
                        continue;
                    }
                    // 成员行（官方 tiny v2 短形 + 长形兼容）：
                    // "\tf\t<desc>\t<ns1 名>\t<ns2 名>"（方法同形 m/METHOD）
                    String[] p = line.split("\t");
                    if (p.length < 5) {
                        continue;
                    }
                    boolean isMethod = p[1].equals("m") || p[1].equals("METHOD");
                    String desc = p[2];
                    String officialName = officialFirst ? p[3] : p[4];
                    String intermediaryName = officialFirst ? p[4] : p[3];
                    storeMember(current, isMethod, desc, officialName, intermediaryName);
                    members++;
                }
                // 其余行（p/v/cmt 参数/局部变量/注释）按 tiny v2 规范跳过
            }
            loadedTinySource = source;
            NexusLogger.info("NsmeBridgeFabricMember: tiny loaded " + tinyFile.getFileName()
                    + " classes=" + TINY_CLASS_BY_OFFICIAL.size() + " members=" + members);
            return members > 0;
        } catch (Throwable t) {
            NexusLogger.error("NsmeBridgeFabricMember: tiny load FAILED for "
                    + tinyFile, t);
            return false;
        }
    }

    /** 成员入表：裸名键（intermediary id 类内唯一）+ desc 键（resolveWithin 首探命中）+ 反向表。 */
    private static void storeMember(MemberTable table, boolean isMethod, String desc,
            String officialName, String intermediaryName) {
        if (officialName == null || intermediaryName == null
                || officialName.isEmpty() || intermediaryName.isEmpty()) {
            return;
        }
        Map<String, String> byInt = isMethod
                ? table.methodByIntermediary : table.fieldByIntermediary;
        Map<String, String> byOff = isMethod
                ? table.methodByOfficial : table.fieldByOfficial;
        byInt.put(intermediaryName, officialName);
        byInt.put(memberKey(intermediaryName, desc), officialName);
        byOff.put(officialName, intermediaryName);
    }

    /** plain / zip（intermediary-*-v2.jar 内 mappings/*.tiny）自适应打开。 */
    private static BufferedReader openTiny(Path p) throws Exception {
        String name = p.getFileName().toString();
        if (name.endsWith(".jar") || name.endsWith(".zip")) {
            ZipFile zip = new ZipFile(p.toFile());
            String found = null;
            for (java.util.Enumeration<? extends ZipEntry> e = zip.entries();
                    e.hasMoreElements();) {
                String n = e.nextElement().getName();
                if (n.endsWith(".tiny")) {
                    found = n;
                    break;
                }
            }
            if (found == null) {
                zip.close();
                throw new IllegalStateException("no .tiny entry in " + name);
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
        if (name.endsWith(".gz")) {
            return new BufferedReader(new InputStreamReader(
                    new java.util.zip.GZIPInputStream(Files.newInputStream(p)),
                    StandardCharsets.UTF_8));
        }
        return Files.newBufferedReader(p, StandardCharsets.UTF_8);
    }

    // ================= 解析链 A：intermediary 成员（carpet 实证面） =================

    /**
     * intermediary 成员名 -> 宿主 obf 成员名。
     *
     * @param hostMappings 宿主 ProguardMappings（obf owner 反译辅助，可空）
     * @param ownerInternal 运行期 owner（宿主 obf，如 dga；或 intermediary class_XXXX）
     * @param intermediaryName intermediary 成员名（field_10369 / method_XXXX）
     * @param desc 成员 desc（可空——desc 形变时退化为裸名）
     */
    public static String resolveIntermediaryMember(ProguardMappings hostMappings,
            String ownerInternal, String intermediaryName, String desc) {
        if (ownerInternal == null || intermediaryName == null
                || (!intermediaryName.startsWith("field_")
                        && !intermediaryName.startsWith("method_"))) {
            return null;
        }
        MemberTable table = TINY_CLASS_BY_INTERMEDIARY.get(ownerInternal);
        if (table == null && ownerInternal.startsWith("class_")) {
            // 裸 intermediary 类 id（无 net/minecraft/ 前缀）防御形态
            table = TINY_CLASS_BY_INTERMEDIARY.get("net/minecraft/" + ownerInternal);
        }
        if (table == null) {
            // owner 是宿主 obf 形态：宿主 tiny 的 official 列即 obf 名，直接查
            table = TINY_CLASS_BY_OFFICIAL.get(ownerInternal);
        }
        if (table == null) {
            return null; // 两种形态均未命中——调用方保留真实诊断
        }
        return resolveWithin(table, intermediaryName, desc);
    }

    private static String resolveWithin(MemberTable table, String intermediaryName,
            String desc) {
        if (table == null || intermediaryName == null) {
            return null;
        }
        boolean method = intermediaryName.startsWith("method_");
        Map<String, String> direct = method
                ? table.methodByIntermediary : table.fieldByIntermediary;
        String hit = desc == null ? null : direct.get(memberKey(intermediaryName, desc));
        return hit != null ? hit : direct.get(intermediaryName);
    }

    // ========== 解析链 A+：inherited-member 层级上溯（R5-10 / R4-12 REQUEST #2 落地） ==========

    /**
     * intermediary 成员名 -> 宿主 obf 成员名（沿继承链上溯版，字段门面）。
     * R5-10 背景（carpet 语料实证，R4-12 §1）：6601 条真实引用中 1325 条成员 id
     * 声明在父类/接口（调用点 owner ≠ 声明类）——单类解析（resolveIntermediaryMember）
     * 对该面 miss，由本组方法沿 class_ 层级上溯解析。
     *
     * <p>数据源决策：staged tiny v2 无类层级信息（规范无 superclass 行；data/
     * mappings/fabric_intermediary_*.tiny 数据面复核：全部行仅 header/c/\tf/\tm 四
     * 形态，无任何层级条目）→ 宿主 Class 反射兜底（getSuperclass + getInterfaces
     * BFS；与 NsmeBridgeSrgMember.findHostMethod/findHostField 同款遍历模式）。
     * 上溯各父类 obf 名回查 TINY_CLASS_BY_OFFICIAL 取表解析；hostLoader 为 null /
     * 类不可达时退化为单类语义（桥内 BridgeContext 无加载器，resolve() 既有路径
     * 行为不变——宿主侧反射重试点持加载器调本组重载）。</p>
     */
    public static String resolveFieldName(String ownerInternal, String intermediaryName,
            String desc) {
        return resolveInheritedMember(null, ownerInternal, intermediaryName, desc);
    }

    /** 层级上溯版（hostLoader 形态）：宿主加载器可达时沿真实类层级上溯。 */
    public static String resolveFieldName(ClassLoader hostLoader, String ownerInternal,
            String intermediaryName, String desc) {
        return resolveInheritedMember(hostLoader, ownerInternal, intermediaryName, desc);
    }

    /** intermediary 成员名 -> 宿主 obf 成员名（沿继承链上溯版，方法门面）。 */
    public static String resolveMethodName(String ownerInternal, String intermediaryName,
            String desc) {
        return resolveInheritedMember(null, ownerInternal, intermediaryName, desc);
    }

    /** 层级上溯版（hostLoader 形态）：宿主加载器可达时沿真实类层级上溯。 */
    public static String resolveMethodName(ClassLoader hostLoader, String ownerInternal,
            String intermediaryName, String desc) {
        return resolveInheritedMember(hostLoader, ownerInternal, intermediaryName, desc);
    }

    /** 上溯核心：① owner 自身表直查（R2-6 单类语义不变）→ ② miss 时宿主反射 BFS 上溯。 */
    private static String resolveInheritedMember(ClassLoader hostLoader, String ownerInternal,
            String intermediaryName, String desc) {
        if (intermediaryName == null || ownerInternal == null
                || (!intermediaryName.startsWith("field_")
                        && !intermediaryName.startsWith("method_"))) {
            return null;
        }
        String direct = resolveIntermediaryMember(null, ownerInternal, intermediaryName, desc);
        if (direct != null || hostLoader == null) {
            return direct;
        }
        // owner 形态归一：intermediary id → official obf（宿主 tiny official 列即 obf 名）；
        // 非 tiny 类（mod 命名空间 owner）原样加载——其父链上的 MC 类仍可回查 tiny 表
        MemberTable ownerTable = lookupOwnerTable(ownerInternal);
        Class<?> root = loadHostClass(hostLoader,
                ownerTable != null ? ownerTable.officialClass : ownerInternal);
        if (root == null) {
            return null;
        }
        // BFS 上溯（seen 集防菱形接口/父接口重复入队；类层级有限，天然终止）
        java.util.Set<String> seen = new java.util.HashSet<>();
        java.util.ArrayDeque<Class<?>> queue = new java.util.ArrayDeque<>();
        queue.add(root);
        seen.add(root.getName());
        while (!queue.isEmpty()) {
            Class<?> c = queue.poll();
            MemberTable table = TINY_CLASS_BY_OFFICIAL.get(c.getName().replace('.', '/'));
            String hit = table != null
                    ? resolveWithin(table, intermediaryName, desc) : null;
            if (hit != null) {
                return hit;
            }
            Class<?> sup = c.getSuperclass();
            if (sup != null && seen.add(sup.getName())) {
                queue.add(sup);
            }
            for (Class<?> itf : c.getInterfaces()) {
                if (seen.add(itf.getName())) {
                    queue.add(itf);
                }
            }
        }
        return null; // 全层级未命中——调用方保留真实诊断
    }

    /** owner → tiny 表查找（intermediary 完整形 / 裸 class_ id 防御前缀 / official obf）。 */
    private static MemberTable lookupOwnerTable(String ownerInternal) {
        MemberTable table = TINY_CLASS_BY_INTERMEDIARY.get(ownerInternal);
        if (table == null && ownerInternal.startsWith("class_")) {
            table = TINY_CLASS_BY_INTERMEDIARY.get("net/minecraft/" + ownerInternal);
        }
        return table != null ? table : TINY_CLASS_BY_OFFICIAL.get(ownerInternal);
    }

    /** 宿主类加载（不初始化；失败返回 null——调用方保留真实诊断）。 */
    private static Class<?> loadHostClass(ClassLoader loader, String internal) {
        try {
            return Class.forName(internal.replace('/', '.'), false, loader);
        } catch (Throwable t) {
            return null;
        }
    }

    // ================= 解析链 B：mojmap 成员残留（balm-neoforge 实证面） =================

    /**
     * mojmap 成员名（NeoForge 1.20.5+ 生产格式）-> 宿主 obf 成员名。
     * 链：obf owner →[宿主 ProguardMappings.obfToClass]→ mojmap owner；
     * runtime desc（obf 限定）→ 反译 → mojmap desc；memberToObf 精确键。
     */
    public static String resolveMojmapMemberOnObf(ProguardMappings hostMappings,
            String obfOwnerInternal, String mojmapMemberName, String runtimeDesc,
            boolean isField) {
        if (hostMappings == null || obfOwnerInternal == null || mojmapMemberName == null) {
            return null;
        }
        String mojmapOwner = hostMappings.obfToClass.get(obfOwnerInternal);
        if (mojmapOwner == null) {
            return null;
        }
        String mojmapDesc = NsmeBridgeSrgMember.backTranslateDesc(hostMappings, runtimeDesc);
        String argsOnly = isField ? "" : argsOnly(mojmapDesc);
        String hostMember = hostMappings.memberToObf.get(ProguardMappings.memberKey(
                mojmapOwner, mojmapMemberName, argsOnly));
        if (hostMember == null && !isField && mojmapDesc != null
                && !mojmapDesc.equals(runtimeDesc)) {
            // desc 反译失败形态兜底：以 runtime desc 的 args 前缀重试
            hostMember = hostMappings.memberToObf.get(ProguardMappings.memberKey(
                    mojmapOwner, mojmapMemberName, argsOnly(runtimeDesc)));
        }
        return hostMember;
    }

    /**
     * SA-1.5 R1：链 B 第二数据源——宿主 ProguardMappings 视图缺席/未命中（内核重试面
     * BridgeContext(null,null,tiny) 即此形态）时，经运行时 {@link nexus.translate.NexusIRemapper}
     * 解析：obf owner --[unmap]--&gt; mojmap owner；mojmap 名 --[mapMethodName/mapFieldName]--&gt;
     * 宿主 obf 名。IRemapper 未挂载 / 任一步 miss 返回 null（绝不抛出；绝不硬编码混淆名）。
     */
    public static String resolveMojmapMemberOnObfFallback(String obfOwnerInternal,
            String mojmapMemberName, String runtimeDesc, boolean isField) {
        if (obfOwnerInternal == null || mojmapMemberName == null) {
            return null;
        }
        try {
            nexus.translate.NexusIRemapper ir = nexus.translate.NexusIRemapper.active();
            if (ir == null) {
                return null;
            }
            String mojmapOwner = ir.unmap(obfOwnerInternal);
            if (mojmapOwner == null || mojmapOwner.equals(obfOwnerInternal)) {
                return null; // 非 MC 类或表缺项：原样返回即 miss
            }
            String mojmapDesc = ir.unmapDesc(runtimeDesc);
            String hit = isField
                    ? ir.mapFieldName(mojmapOwner, mojmapMemberName, mojmapDesc)
                    : ir.mapMethodName(mojmapOwner, mojmapMemberName, mojmapDesc);
            return hit != null && !hit.equals(mojmapMemberName) ? hit : null;
        } catch (Throwable t) {
            return null;
        }
    }

    // ========== SA-4.6：obf 字段直查门面（链 B 反射落地 + 纯 obf 形态直查） ==========

    /**
     * 宿主字段反射定位（mojmap-on-obf 成员亚族的字段面；不初始化类、全程吞异常、未命中返回 null）。
     * <ol>
     *  <li>mojmap 名形态（balm 实证面的字段版）：obf owner --[视图 mojmapOf / IRemapper.unmap]--&gt;
     *      mojmap owner；成员名 --[hostMemberOf / mapFieldName]--&gt; 宿主 obf 名；按 obf 名精确/容差定位。</li>
     *  <li>纯 obf 形态（Dynmap dfy.q 实证：名已是宿主 obf，步骤 1 对其 miss）：按原名走
     *      {@link NsmeBridgeSrgMember#findHostFieldDeep}（精确 → 同名唯一 + desc 泄漏容差）。</li>
     * </ol>
     * 字段身份链（mojmap owner/名/desc）用 {@link NsmeBridgeSrgMember#findHostFieldObfDirect} 取。
     */
    public static Field findHostFieldDeep(ClassLoader hostLoader,
            NsmeBridgeRegistry.ProguardMappingsHost host, String obfOwnerInternal,
            String memberName, String desc) {
        if (hostLoader == null || obfOwnerInternal == null || memberName == null || desc == null) {
            return null;
        }
        java.util.List<String> owners = java.util.Collections.singletonList(obfOwnerInternal);
        if (!isOtherNamespaceMember(memberName)) {
            String hostName = hostMemberName(host, obfOwnerInternal, memberName, desc);
            if (hostName != null && !hostName.equals(memberName)) {
                Field mapped = NsmeBridgeSrgMember.findHostFieldDeep(hostLoader, owners, hostName, desc);
                if (mapped != null) {
                    return mapped;
                }
            }
        }
        return NsmeBridgeSrgMember.findHostFieldDeep(hostLoader, owners, memberName, desc);
    }

    /** 宿主 obf 字段名解析（链 B：视图 hostMemberOf → IRemapper 兜底；两源均 miss 返回 null）。 */
    private static String hostMemberName(NsmeBridgeRegistry.ProguardMappingsHost host,
            String obfOwnerInternal, String memberName, String desc) {
        if (host != null) {
            String mojmapOwner = host.mojmapOf(obfOwnerInternal);
            if (mojmapOwner != null) {
                String hit = host.hostMemberOf(mojmapOwner, memberName, "");
                if (hit != null) {
                    return hit;
                }
            }
        }
        return resolveMojmapMemberOnObfFallback(obfOwnerInternal, memberName, desc, true);
    }

    /** 其它命名空间成员名（SRG m_/f_/func_/field_、intermediary field_/method_）不属链 B。 */
    private static boolean isOtherNamespaceMember(String name) {
        return NsmeBridgeSrgMember.isSrgMemberName(name)
                || name.startsWith("field_") || name.startsWith("method_");
    }

    // ================= 桥接口 =================

    static {
        NsmeBridgeRegistry.register(new NsmeBridgeFabricMember());
    }

    /** 触发类初始化（幂等）。
     * @return 装配完成后回读注册表确认的桥 id */
    public static String install() {
        NsmeBridgeFabricMember bridge = new NsmeBridgeFabricMember();
        NsmeBridgeRegistry.register(bridge);
        return bridge.id();
    }

    @Override
    public String id() {
        return "fabric-member";
    }

    @Override
    public NsmeBridgeRegistry.BridgePlan resolve(NsmeBridgeRegistry.MissingSymbol symbol,
            NsmeBridgeRegistry.BridgeContext context) {
        if (symbol == null || context == null) {
            return null;
        }
        NsmeBridgeRegistry.Namespace ns = NsmeBridgeRegistry.classify(symbol);
        if (ns == NsmeBridgeRegistry.Namespace.FABRIC_INTERMEDIARY_MEMBER) {
            if (context.tinyMappings != null) {
                tinyMappings(context.tinyMappings);
            }
            // R2-6：数据已由 TinyRemapperIntegration.remapForHost 接线挂载时，
            // context.tinyMappings 为空的调用方（BridgeContext.empty）同样可解析。
            String host = resolveIntermediaryMember(null, symbol.owner, symbol.name,
                    symbol.desc);
            if (host != null) {
                return new NsmeBridgeRegistry.BridgePlan(id(), symbol.owner, host,
                        "tiny-intermediary");
            }
            return null;
        }
        if (ns == NsmeBridgeRegistry.Namespace.MOJMAP_MEMBER_ON_OBF_OWNER) {
            if (context.hostMappings != null) {
                NsmeBridgeRegistry.ProguardMappingsHost host = context.hostMappings;
                String mojmapOwner = host.mojmapOf(symbol.owner);
                if (mojmapOwner != null) {
                    String argsOnly = symbol.field ? "" : argsOnly(
                            NsmeBridgeSrgMember.backTranslateDesc(host, symbol.desc));
                    String hostMember = host.hostMemberOf(mojmapOwner, symbol.name, argsOnly);
                    if (hostMember != null) {
                        return new NsmeBridgeRegistry.BridgePlan(id(), symbol.owner, hostMember,
                                "proguard-mojmap-on-obf");
                    }
                }
            }
            // SA-1.5 R1：宿主映射视图缺席/未命中 → 运行时 IRemapper 第二数据源
            // （内核重试面 BridgeContext(null,null,tiny) 即此形态；TOP3 balm
            // fromNamespaceAndPath 实证面在此可解析）。
            String viaRemapper = resolveMojmapMemberOnObfFallback(symbol.owner, symbol.name,
                    symbol.desc, symbol.field);
            if (viaRemapper != null) {
                return new NsmeBridgeRegistry.BridgePlan(id(), symbol.owner, viaRemapper,
                        "iremapper-mojmap-on-obf");
            }
        }
        return null;
    }

    /** args-only：镜像 NsmeBridgeSrgMember.argsOnly（包内复用语义）。 */
    static String argsOnly(String desc) {
        if (desc == null) {
            return "";
        }
        int close = desc.indexOf(')');
        return close >= 0 ? desc.substring(0, close + 1) : desc;
    }

    // ========== R2-6：接线后的桥消费辅助（内核 runProbes 消费点用，见 REQUESTS） ==========

    /** 当前已挂载的 tiny 数据源路径（未挂载返回 null——BridgeContext 构造方直接透传）。 */
    public static Path stagedTinyPath() {
        String src = loadedTinySource;
        return src == null ? null : Paths.get(src);
    }

    /** tiny 成员数据是否已挂载（接线诊断/桥内 gate 用）。 */
    public static boolean hasTinyData() {
        return loadedTinySource != null && !TINY_CLASS_BY_OFFICIAL.isEmpty();
    }

    /**
     * R2-6 一站式消费点（NexusKernel.runProbes 探针重试/诊断增强用）
     * NSFE/NSME 诊断原文 -> 桥方案（解析 + 分发，tiny 源自动携带；链 B 的宿主映射
     * 由调用方经 dispatch 自行补充——本方法覆盖链 A，即 carpet field_10369 实证面）。
     * 无法解析返回 null；桥不受理返回 bridgeId="none"（调用方保留原始诊断）。
     */
    public static NsmeBridgeRegistry.BridgePlan resolveDiagnostic(String diagnostic) {
        NsmeBridgeRegistry.MissingSymbol symbol = NsmeBridgeRegistry.parse(diagnostic);
        if (symbol == null) {
            return null;
        }
        return NsmeBridgeRegistry.dispatch(symbol, new NsmeBridgeRegistry.BridgeContext(
                null, null, stagedTinyPath()));
    }

    /** 自检（无 tiny 数据时链 A 空跑；链 B 无宿主映射空跑——接线后以真实数据验证）。 */
    public static String selfTest() {
        // 构造内存态 tiny 表（不落盘）：验证双向表 + 解析语义
        MemberTable t = new MemberTable("dga-selftest", "class_2246-selftest");
        t.fieldByIntermediary.put("field_10369", "q");
        TINY_CLASS_BY_OFFICIAL.put("dga-selftest", t);
        TINY_CLASS_BY_INTERMEDIARY.put("class_2246-selftest", t);
        boolean ok = "q".equals(resolveWithin(
                TINY_CLASS_BY_INTERMEDIARY.get("class_2246-selftest"), "field_10369", null))
                && resolveIntermediaryMember(null, "class_999999", "method_1", null) == null;
        // 清理自检残留（幂等）
        TINY_CLASS_BY_OFFICIAL.remove("dga-selftest");
        TINY_CLASS_BY_INTERMEDIARY.remove("class_2246-selftest");
        NsmeBridgeRegistry.BridgePlan bridgePlan = NsmeBridgeRegistry.dispatch(
                new NsmeBridgeRegistry.MissingSymbol("dga", "field_10369", "Ldfy;", true),
                NsmeBridgeRegistry.BridgeContext.empty());
        boolean bridgeOk;
        if (hasTinyData()) {
            // R2-6 后数据已接线（remapForHost 静态挂载先于本自检）：field_10369
            // 可解析属正确行为（hit 面）；未挂载时仍须 "none"（冷面）。
            bridgeOk = bridgePlan.bridgeId.equals("none")
                    || (bridgePlan.bridgeId.equals("fabric-member") && bridgePlan.resolved());
        } else {
            bridgeOk = bridgePlan.bridgeId.equals("none");
        }
        return "NsmeBridgeFabricMember self-test: " + (ok && bridgeOk ? "PASS" : "FAIL");
    }

    private NsmeBridgeFabricMember() {
    }
}
