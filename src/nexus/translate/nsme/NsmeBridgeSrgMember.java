package nexus.translate.nsme;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;

import nexus.core.NexusLogger;
import nexus.translate.ForgeSrgRemapper;
import nexus.translate.ForgeSrgRemapper.SrgField;
import nexus.translate.ForgeSrgRemapper.SrgMember;
import nexus.translate.ProguardMappings;

/**
 * NsmeBridgeSrgMember（T3-Q / R1-5）：Forge SRG member-id（m_/f_，TSRG2；
 * func_/field_，TSRG1）跨命名空间运行期解析桥（V9.6 R1 新建，SA-1.5 名下）。
 *
 * 真实失败面（results_v8_0 十六轮 + T3-C 双端报告，全部运行时诊断原文）：
 *  - Mekanism-1.20.1-10.4.16.80：NSME 'java.lang.String x.m_137492_(java.lang.String, vk)'
 *    （mod 原始引用 net.minecraft.Util.m_137492_(String, ResourceLocation)，Forge 1.20.1
 *    TSRG2 运行时格式 = mojmap 类名 + SRG 成员 id + mojmap 限定 desc）
 *  - balm-forge-1.20.1-7.3.44：NSME 'java.lang.String akr.m_135827_()'
 *  - waystones-forge-1.20.1-14.1.21：NSME 'vw vw.m_130070_(java.lang.String)'
 *  - create-1.20.1-6.0.8：NSFE Class ctb/clf/cou/CreativeModeTabs ... 'f_256750_'
 *    （经 META-INF/jarjar Registrate 内嵌 jar——V9.4 已提取重映射，此处为残留兜底）
 *
 * 根因（T3-O/T3-C 实证）：类名/描述符链生效（ForgeSrgRemapper 类链不依赖类模型），
 * 成员名翻译被 tiny-remapper 静默丢弃（owner 类不在其类模型，AsmRemapper.mapMethodName
 * 对未知 owner 返回原名；TConstruct/Mekanism 回测成员引用 0 改写坐实）。V9.5-R2 已入
 * NamespaceRemapper 加载期全局键回退（单键直查），本桥把覆盖面扩到三级：
 *   L1 全局键直查（srg 名 + 完整 desc——R2 等价面）
 *   L2 desc 反译再查（运行期 desc 可能已是宿主 obf 限定：经宿主 ProguardMappings
 *      obfToClass 反译回 mojmap 限定再查 TSRG2 键；宿主 desc 键即类链换名产物）
 *   L3 owner 局部键 + args-only 容差扫描（继承成员 desc 形变/泛型擦除场景；
 *      SRG id 全局唯一——同名单候选即采信，多候选按 desc 精确度择优）
 *
 * 附加反射门面：resolve 后按宿主加载器定位真实 Method/Field（供运行期兜底重试路径）。
 * 接线点见 progress/round_1_agent_5.md ## REQUESTS（本类不自行接线）。
 */
public final class NsmeBridgeSrgMember implements NsmeBridgeRegistry.Bridge {

    // ================= 桥接口（注册到 NsmeBridgeRegistry） =================

    static {
        NsmeBridgeRegistry.register(new NsmeBridgeSrgMember());
    }

    /** 触发类初始化（幂等；NsmeBridgeRegistry 静态装配用）。
     * @return 装配完成后回读注册表确认的桥 id */
    public static String install() {
        NsmeBridgeSrgMember bridge = new NsmeBridgeSrgMember();
        NsmeBridgeRegistry.register(bridge);
        return bridge.id();
    }

    @Override
    public String id() {
        return "srg-member";
    }

    @Override
    public NsmeBridgeRegistry.BridgePlan resolve(NsmeBridgeRegistry.MissingSymbol symbol,
            NsmeBridgeRegistry.BridgeContext context) {
        if (symbol == null || context == null || context.srgChain == null) {
            return null;
        }
        NsmeBridgeRegistry.SrgChain chain = context.srgChain;
        NsmeBridgeRegistry.ProguardMappingsHost host = context.hostMappings;
        String desc = symbol.desc;
        String backTranslated = host != null ? backTranslateDesc(host, desc) : desc;
        // L1/L2：全局键（srg id 全局唯一，与 owner 无关）
        if (!symbol.field) {
            String hit = chain.methodGlobalKey(symbol.name, desc);
            if (hit == null && !desc.equals(backTranslated)) {
                hit = chain.methodGlobalKey(symbol.name, backTranslated);
            }
            if (hit != null) {
                return plan(symbol.owner, hit, "global-key");
            }
            // L3：owner 局部键
            hit = chain.methodOwnerKey(symbol.owner, symbol.name, desc);
            if (hit == null && !desc.equals(backTranslated)) {
                hit = chain.methodOwnerKey(symbol.owner, symbol.name, backTranslated);
            }
            if (hit != null) {
                return plan(symbol.owner, hit, "owner-key");
            }
        } else {
            String hit = chain.fieldGlobalKey(symbol.name, desc);
            if (hit == null && !desc.equals(backTranslated)) {
                hit = chain.fieldGlobalKey(symbol.name, backTranslated);
            }
            if (hit != null) {
                return plan(symbol.owner, hit, "global-key");
            }
            hit = chain.fieldOwnerKey(symbol.owner, symbol.name, desc);
            if (hit == null && !desc.equals(backTranslated)) {
                hit = chain.fieldOwnerKey(symbol.owner, symbol.name, backTranslated);
            }
            if (hit != null) {
                return plan(symbol.owner, hit, "owner-key");
            }
        }
        return null;
    }

    private NsmeBridgeRegistry.BridgePlan plan(String owner, String member, String path) {
        return new NsmeBridgeRegistry.BridgePlan(id(), owner, member, path);
    }

    // ================= 直连解析（深三级：真实 ForgeSrgRemapper 数据结构） =================

    /**
     * SRG 方法名解析（L1→L2→L3；owner/desc 为运行期实际形态——可能是宿主 obf，也可能是
     * mod 命名空间残留）。未命中返回 null（调用方保留真实诊断）。
     */
    public static String resolveMethodName(ForgeSrgRemapper chain, ProguardMappings host,
            String ownerInternal, String srgName, String desc) {
        if (chain == null || srgName == null || !isSrgMemberName(srgName)) {
            return null;
        }
        // L1：全局键直查（与 TranslationEngine.NamespaceRemapper V9.5-R2 回退同面）
        String hit = chain.methodGlobalKeys.get(srgName + desc);
        if (hit != null) {
            return hit;
        }
        // L2：desc 反译（运行期宿主 obf 限定 -> mojmap 限定；TSRG2 键为 mojmap 限定）
        String mojmapDesc = backTranslateDesc(host, desc);
        if (mojmapDesc != null && !mojmapDesc.equals(desc)) {
            hit = chain.methodGlobalKeys.get(srgName + mojmapDesc);
            if (hit != null) {
                return hit;
            }
        }
        // L3a：owner 局部键（owner 可能已是宿主 obf：反译 owner 双试）
        String mojmapOwner = backTranslateOwner(host, ownerInternal);
        for (String owner : new String[] {ownerInternal, mojmapOwner}) {
            if (owner == null) {
                continue;
            }
            String byOwner = chain.methodKeys.get(owner + "/" + srgName + desc);
            if (byOwner == null && mojmapDesc != null) {
                byOwner = chain.methodKeys.get(owner + "/" + srgName + mojmapDesc);
            }
            if (byOwner != null) {
                return byOwner;
            }
        }
        // L3b：args-only 容差扫描（继承成员/泛型擦除 desc 形变；SRG id 全局唯一）
        return scanMethods(chain.methods, srgName, desc, mojmapDesc);
    }

    /** SRG 字段名解析（键位语义同方法；字段 desc 为字段类型）。 */
    public static String resolveFieldName(ForgeSrgRemapper chain, ProguardMappings host,
            String ownerInternal, String srgName, String desc) {
        if (chain == null || srgName == null || !isSrgMemberName(srgName)) {
            return null;
        }
        String hit = chain.fieldGlobalKeys.get(srgName + desc);
        if (hit != null) {
            return hit;
        }
        String mojmapDesc = backTranslateDesc(host, desc);
        if (mojmapDesc != null && !mojmapDesc.equals(desc)) {
            hit = chain.fieldGlobalKeys.get(srgName + mojmapDesc);
            if (hit != null) {
                return hit;
            }
        }
        String mojmapOwner = backTranslateOwner(host, ownerInternal);
        for (String owner : new String[] {ownerInternal, mojmapOwner}) {
            if (owner == null) {
                continue;
            }
            String byOwner = chain.fieldKeys.get(owner + "/" + srgName + desc);
            if (byOwner == null && mojmapDesc != null) {
                byOwner = chain.fieldKeys.get(owner + "/" + srgName + mojmapDesc);
            }
            if (byOwner != null) {
                return byOwner;
            }
        }
        return scanFields(chain.fields, srgName, desc, mojmapDesc);
    }

    /** args-only 容差扫描：同名（SRG id 唯一）单候选直接采信；多候选按 desc 匹配度择优。 */
    private static String scanMethods(List<SrgMember> methods, String srgName,
            String desc, String mojmapDesc) {
        String exact = null;
        String argsOnly = null;
        String anyDesc = null;
        String argsOnlyMoj = null;
        String argsOnlyRaw = argsOnly(desc);
        String argsOnlyMojDesc = mojmapDesc == null ? null : argsOnly(mojmapDesc);
        for (SrgMember m : methods) {
            if (!m.srgName.equals(srgName)) {
                continue;
            }
            if (desc != null && m.srcDesc != null && m.srcDesc.equals(desc)) {
                return m.hostName; // 完整 desc 命中——最优先
            }
            if (mojmapDesc != null && m.srcDesc != null && m.srcDesc.equals(mojmapDesc)) {
                exact = m.hostName;
                continue;
            }
            if (argsOnlyRaw != null && m.srcDesc != null
                    && m.srcDesc.startsWith(argsOnlyRaw)) {
                argsOnly = m.hostName;
                continue;
            }
            if (argsOnlyMojDesc != null && m.srcDesc != null
                    && m.srcDesc.startsWith(argsOnlyMojDesc)) {
                argsOnlyMoj = m.hostName;
                continue;
            }
            anyDesc = m.hostName; // 同 srg id 残余候选（唯一性兜底）
        }
        if (exact != null) {
            return exact;
        }
        if (argsOnly != null) {
            return argsOnly;
        }
        if (argsOnlyMoj != null) {
            return argsOnlyMoj;
        }
        return anyDesc;
    }

    /** 字段容差扫描：SRG id 唯一，单候选采信；多候选按类型 desc 精确匹配。 */
    private static String scanFields(List<SrgField> fields, String srgName,
            String desc, String mojmapDesc) {
        String typed = null;
        String anyDesc = null;
        for (SrgField f : fields) {
            if (!f.srgName.equals(srgName)) {
                continue;
            }
            if (desc != null && desc.equals(f.srcDesc)) {
                return f.hostName;
            }
            if (typed == null && mojmapDesc != null && mojmapDesc.equals(f.srcDesc)) {
                typed = f.hostName;
                continue;
            }
            anyDesc = f.hostName;
        }
        return typed != null ? typed : anyDesc;
    }

    // ================= 反射门面（运行期兜底重试） =================

    /** 宿主加载器上定位方法（名称 + 完整 desc；找不到返回 null——调用方保留真实诊断）。
     * SA-1.5 R1：委托深化版（superclass + 接口 BFS，默认方法/父接口声明可达；
     * 旧语义为其子集——精确 desc、不初始化类、异常全吞）。 */
    public static Method findHostMethod(ClassLoader hostLoader, String ownerInternal,
            String memberName, String desc) {
        return findHostMethodDeep(hostLoader, java.util.Collections.singletonList(ownerInternal),
                memberName, desc);
    }

    /** 宿主加载器上定位字段（类型 desc 匹配；找不到返回 null）。
     * SA-1.5 R1：委托深化版（superclass + 接口 BFS，接口常量字段可达）。 */
    public static Field findHostField(ClassLoader hostLoader, String ownerInternal,
            String fieldName, String desc) {
        return findHostFieldDeep(hostLoader, java.util.Collections.singletonList(ownerInternal),
                fieldName, desc);
    }

    // ========== SA-1.5 R1：继承链查找加深（接口默认方法回退 + 多 owner 候选） ==========

    /** BFS 节点上限（类层级有限；防御性防异常形态下的无界扫描）。 */
    private static final int HIERARCHY_NODE_LIMIT = 4096;

    /**
     * 深化方法定位：对每个 owner 候选（obf / mojmap / 前向映射形态）加载后，沿
     * superclass + 接口 BFS（seen 集防菱形重复）查找 name + 完整 desc 精确成员——
     * 接口默认方法、父接口声明（如 DataComponentGetter.get(kp)）、父类声明成员
     * 均可达。只读（initialize=false）、setAccessible、全程吞异常；未命中返回 null。
     */
    public static Method findHostMethodDeep(ClassLoader hostLoader, List<String> ownerCandidates,
            String memberName, String desc) {
        if (memberName == null || desc == null || ownerCandidates == null) {
            return null;
        }
        try {
            java.util.Set<String> seen = new java.util.HashSet<>();
            java.util.ArrayDeque<Class<?>> queue = new java.util.ArrayDeque<>();
            for (String owner : ownerCandidates) {
                Class<?> c = load(hostLoader, owner);
                if (c != null && seen.add(c.getName())) {
                    queue.add(c);
                }
            }
            int nodes = 0;
            while (!queue.isEmpty() && nodes++ < HIERARCHY_NODE_LIMIT) {
                Class<?> c = queue.poll();
                for (Method m : c.getDeclaredMethods()) {
                    if (m.getName().equals(memberName)
                            && org.objectweb.asm.Type.getMethodDescriptor(m).equals(desc)) {
                        m.setAccessible(true);
                        return m;
                    }
                }
                enqueueParents(c, seen, queue);
            }
        } catch (Throwable t) {
            // 绝不抛出：未命中语义
        }
        return null;
    }

    /** 深化字段定位（同 {@link #findHostMethodDeep}；类型 desc 用 ASM Type 精确比较）。 */
    public static Field findHostFieldDeep(ClassLoader hostLoader, List<String> ownerCandidates,
            String fieldName, String desc) {
        if (fieldName == null || desc == null || ownerCandidates == null) {
            return null;
        }
        try {
            java.util.Set<String> seen = new java.util.HashSet<>();
            java.util.ArrayDeque<Class<?>> queue = new java.util.ArrayDeque<>();
            for (String owner : ownerCandidates) {
                Class<?> c = load(hostLoader, owner);
                if (c != null && seen.add(c.getName())) {
                    queue.add(c);
                }
            }
            int nodes = 0;
            while (!queue.isEmpty() && nodes++ < HIERARCHY_NODE_LIMIT) {
                Class<?> c = queue.poll();
                for (Field f : c.getDeclaredFields()) {
                    if (f.getName().equals(fieldName)
                            && org.objectweb.asm.Type.getDescriptor(f.getType()).equals(desc)) {
                        f.setAccessible(true);
                        return f;
                    }
                }
                enqueueParents(c, seen, queue);
            }
        } catch (Throwable t) {
            // 绝不抛出：未命中语义
        }
        return null;
    }

    /** 父类 + 接口入队（seen 去重；单点异常不扩散）。 */
    private static void enqueueParents(Class<?> c, java.util.Set<String> seen,
            java.util.ArrayDeque<Class<?>> queue) {
        try {
            Class<?> sup = c.getSuperclass();
            if (sup != null && seen.add(sup.getName())) {
                queue.add(sup);
            }
            for (Class<?> itf : c.getInterfaces()) {
                if (seen.add(itf.getName())) {
                    queue.add(itf);
                }
            }
        } catch (Throwable ignored) {
            // 直通
        }
    }

    /** SRG 方法名解析 + 宿主定位一步完成（findHostMethod(resolveMethodName(...))）。 */
    public static Method resolveAndFindMethod(ForgeSrgRemapper chain, ProguardMappings host,
            ClassLoader hostLoader, String ownerInternal, String srgName, String desc) {
        String member = resolveMethodName(chain, host, ownerInternal, srgName, desc);
        if (member == null) {
            return null;
        }
        Method m = findHostMethod(hostLoader, ownerInternal, member, desc);
        if (m == null) {
            // owner 也可能是 mod 命名空间残留：经类链译回宿主 obf 再试
            String hostOwner = chain.classMap.get(ownerInternal);
            if (hostOwner != null) {
                m = findHostMethod(hostLoader, hostOwner, member, desc);
            }
        }
        if (m == null) {
            NexusLogger.warn("NsmeBridgeSrgMember: resolved member " + member
                    + " but host lookup failed for " + ownerInternal + desc);
        }
        return m;
    }

    private static Class<?> load(ClassLoader loader, String internal) {
        if (internal == null) {
            return null;
        }
        try {
            return Class.forName(internal.replace('/', '.'), false, loader);
        } catch (Throwable t) {
            return null;
        }
    }

    // ================= 私有工具 =================

    /**
     * 运行期 desc 反译：宿主 obf 限定 -> mojmap 限定（经宿主 ProguardMappings
     * obfToClass 逐 L-名翻译；未混淆类型两侧同名，安全保留）。
     * 例（Mekanism 实证链）：'(Ljava/lang/String;Lvk;)Ljava/lang/String;'
     *   -> '(Ljava/lang/String;Lnet/minecraft/resources/ResourceLocation;)Ljava/lang/String;'
     */
    static String backTranslateDesc(ProguardMappings host, String desc) {
        if (host == null || desc == null || desc.indexOf('L') < 0) {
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
                String obf = desc.substring(i + 1, end);
                String mojmap = host.obfToClass.get(obf);
                sb.append('L').append(mojmap != null ? mojmap.replace('.', '/') : obf).append(';');
                i = end + 1;
            } else {
                sb.append(ch);
                i++;
            }
        }
        return sb.toString();
    }

    /** 桥视图版 desc 反译（最小视图；与 ProguardMappings 版语义一致）。 */
    static String backTranslateDesc(NsmeBridgeRegistry.ProguardMappingsHost host, String desc) {
        if (host == null || desc == null || desc.indexOf('L') < 0) {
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
                String obf = desc.substring(i + 1, end);
                String mojmap = host.mojmapOf(obf);
                sb.append('L').append(mojmap != null ? mojmap.replace('.', '/') : obf).append(';');
                i = end + 1;
            } else {
                sb.append(ch);
                i++;
            }
        }
        return sb.toString();
    }

    /** obf owner -> mojmap owner（点号形态反译；未混淆保留 null 语义由调用方处理）。 */
    static String backTranslateOwner(ProguardMappings host, String ownerInternal) {
        if (host == null || ownerInternal == null) {
            return null;
        }
        String mojmap = host.obfToClass.get(ownerInternal);
        return mojmap != null ? mojmap.replace('.', '/') : null;
    }

    /** args-only："(La/b/C;I)V" -> "(La/b/C;I)"。 */
    static String argsOnly(String desc) {
        int close = desc.indexOf(')');
        return close >= 0 ? desc.substring(0, close + 1) : desc;
    }

    /**
     * SRG 成员名形态（镜像 ForgeSrgRemapper.isSrgMemberName——彼方法为包私有，
     * 本包不可见；两处必须保持同步：func_/field_（TSRG1）+ m_/f_（TSRG2））。
     */
    static boolean isSrgMemberName(String name) {
        return name != null && (name.startsWith("func_") || name.startsWith("field_")
                || name.startsWith("m_") || name.startsWith("f_"));
    }

    /** 自检（无宿主/无链数据下退化为空跑——真实验证由接线后运行期日志承担）。 */
    public static String selfTest() {
        boolean classifyOk = isSrgMemberName("m_137492_") && isSrgMemberName("f_256750_")
                && !isSrgMemberName("fromNamespaceAndPath");
        boolean descOk = "(I)".equals(argsOnly("(I)V"))
                && "(Ljava/lang/String;Lvk;)".equals(
                        argsOnly("(Ljava/lang/String;Lvk;)Ljava/lang/String;"));
        boolean bridgeOk = NsmeBridgeRegistry.dispatch(
                new NsmeBridgeRegistry.MissingSymbol("net/minecraft/Util", "m_137492_",
                        "(Ljava/lang/String;Lnet/minecraft/resources/ResourceLocation;)Ljava/lang/String;",
                        false),
                NsmeBridgeRegistry.BridgeContext.empty()).bridgeId.equals("none");
        return "NsmeBridgeSrgMember self-test: " + (classifyOk && descOk && bridgeOk
                ? "PASS" : "FAIL");
    }

    private NsmeBridgeSrgMember() {
    }
}
