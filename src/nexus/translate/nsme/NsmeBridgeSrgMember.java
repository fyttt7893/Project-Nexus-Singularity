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
 *
 * SA-4.6（Round 4，Dynmap obf 字段 NSFE 根修）：真实诊断原文
 * "NoSuchFieldError: Class dfy does not have member field 'net.minecraft.core.RegistryBlockID q'"
 * （Dynmap-3.7-beta-8-spigot，双端 1.21.1）。实证链：dfy = net.minecraft.world.level.block.Block
 * @1.21.1（client 100259 / server 70012 行），q = BLOCK_STATE_REGISTRY : Lnet/minecraft/core/IdMapper;
 * （宿主 obf 类型 js）。Dynmap Spigot 版字节原本即 "Block.q : Lnet/minecraft/core/RegistryBlockID;"
 * （Spigot 类名 + obf 成员名；javap BukkitVersionHelperSpigot121 实证），类链把 owner 译成 dfy、
 * 成员名 q 直通（与 1.21.1 宿主 obf 名恰好一致），但 desc 的 Spigot 类名 RegistryBlockID 既非
 * mojmap 也非 obf → 反译/类链均不认 → 原样泄漏。JVM 字段解析要求 desc 精确相等 → NSFE。
 * 即：owner/name 已在宿主可达，只有 desc 异构——本类 findHostFieldDeep 追加「obf-owner +
 * obf-name 直查」容差 pass（同名唯一 + desc 判定为命名空间泄漏时采信宿主字段），
 * findHostFieldObfDirect 给出 (a) unmap(owner) (b) obf 名反查 mojmap 名 (c) 宿主直达 的完整身份链。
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

    /** 宿主加载器上定位字段（类型 desc 精确优先；找不到返回 null）。
     * SA-1.5 R1：委托深化版（superclass + 接口 BFS，接口常量字段可达）。
     * SA-4.6：精确 pass 全 miss 后追加 obf-owner + obf-name 容差直查（见
     * {@link #findHostFieldDeep}）。 */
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

    /**
     * 深化字段定位（同 {@link #findHostMethodDeep}；类型 desc 用 ASM Type 精确比较）。
     *
     * <p>SA-4.6 两 pass：① 精确 pass（name + desc 全等，语义与旧版一致，覆盖全部既有调用方）；
     * ② 精确 pass 对全部 owner 候选全 miss 时，追加「obf-owner + obf-name 直查」容差 pass——
     * 该类上同名声明字段唯一、且请求 desc 经 {@link #isForeignDescriptor} 判定为异构命名空间
     * 泄漏（Dynmap 实证：owner dfy / name q 已是宿主 obf，desc 残留 Spigot 类名
     * {@code Lnet/minecraft/core/RegistryBlockID;}，宿主真实类型 {@code Ljs;}）时采信宿主字段。
     * 真实类型冲突（请求类型在宿主可达且与字段类型同命名空间）仍判 miss——绝不放行。</p>
     */
    public static Field findHostFieldDeep(ClassLoader hostLoader, List<String> ownerCandidates,
            String fieldName, String desc) {
        Field exact = findHostFieldBfs(hostLoader, ownerCandidates, fieldName, desc, false);
        return exact != null ? exact
                : findHostFieldBfs(hostLoader, ownerCandidates, fieldName, desc, true);
    }

    /** 字段 BFS 主体（tolerant=false 精确；true 时启用 SA-4.6 容差采信）。 */
    private static Field findHostFieldBfs(ClassLoader hostLoader, List<String> ownerCandidates,
            String fieldName, String desc, boolean tolerant) {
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
                Field soleSameName = null;
                int sameName = 0;
                for (Field f : c.getDeclaredFields()) {
                    if (!f.getName().equals(fieldName)) {
                        continue;
                    }
                    if (org.objectweb.asm.Type.getDescriptor(f.getType()).equals(desc)) {
                        f.setAccessible(true);
                        return f;
                    }
                    soleSameName = f;
                    sameName++;
                }
                if (tolerant && sameName == 1
                        && isForeignDescriptor(hostLoader, soleSameName.getType(), desc)) {
                    soleSameName.setAccessible(true);
                    return soleSameName;
                }
                enqueueParents(c, seen, queue);
            }
        } catch (Throwable t) {
            // 绝不抛出：未命中语义
        }
        return null;
    }

    /**
     * SA-4.6：请求 desc 是否为「异构命名空间泄漏」（与宿主字段真实类型不同名但可采信）。
     * 仅处理引用类型且数组维数一致（原语/维数不一致只认精确）：
     *  ① 请求类型在宿主加载器不可达 → 泄漏（Spigot 类名 RegistryBlockID 在 obf 宿主上不存在）；
     *  ② 请求类型可达但 ≠ 字段类型：仅当请求名为 MC 命名空间（net/minecraft|com/mojang）而字段
     *     真实类型为宿主 obf（非 MC 命名空间）时判为桩域/mojmap/Spigot 泄漏（隔离舱双域并存形态）。
     * 其余（请求类型与字段类型同为宿主可达的真实类型）= 真实类型冲突 → false。
     */
    static boolean isForeignDescriptor(ClassLoader hostLoader, Class<?> hostFieldType, String desc) {
        if (hostFieldType == null || desc == null || desc.isEmpty()) {
            return false;
        }
        int dims = 0;
        while (dims < desc.length() && desc.charAt(dims) == '[') {
            dims++;
        }
        Class<?> actual = hostFieldType;
        int actualDims = 0;
        while (actual.isArray()) {
            actual = actual.getComponentType();
            actualDims++;
        }
        if (dims != actualDims || dims >= desc.length() || desc.charAt(dims) != 'L') {
            return false;
        }
        int end = desc.indexOf(';', dims);
        if (end < 0) {
            return false;
        }
        String wanted = desc.substring(dims + 1, end);
        String actualName = actual.getName().replace('.', '/');
        if (wanted.equals(actualName)) {
            return false; // 同名仅可能因维数差异到达（上方已排除）——保守不采信
        }
        Class<?> resolved = load(hostLoader, wanted);
        if (resolved == null) {
            return true; // ① 宿主不可达：命名空间泄漏
        }
        if (resolved == actual) {
            return false;
        }
        return isMinecraftNamespace(wanted) && !isMinecraftNamespace(actualName); // ②
    }

    /** MC 命名空间（mojmap/Spigot/桩域类名均落于此；宿主 obf 类名为无包短名）。 */
    static boolean isMinecraftNamespace(String internalName) {
        return internalName != null && (internalName.startsWith("net/minecraft/")
                || internalName.startsWith("com/mojang/"));
    }

    // ========== SA-4.6：obf 字段直查身份链（a 反查 owner → b 反查 mojmap 名 → c 宿主直达） ==========

    /** obf 字段直查结果：宿主 Field + 命名空间身份链（日志/接线消费；全部只读）。 */
    public static final class ObfDirectField {
        /** 宿主真实字段（已 setAccessible；所在类未被初始化）。 */
        public final Field field;
        /** 字段声明类（internal，宿主 obf，如 dfy）。 */
        public final String hostOwner;
        /** 宿主字段名（如 q）。 */
        public final String hostName;
        /** 宿主真实字段描述符（如 Ljs;）——消费方应把引用 desc 改写到此值。 */
        public final String hostDesc;
        /** (a) unmap(owner) 得到的 mojmap owner（internal；无宿主映射时 null）。 */
        public final String mojmapOwner;
        /** (b) 经宿主映射反查得到的 mojmap 字段名（如 BLOCK_STATE_REGISTRY；不可得时 null）。 */
        public final String mojmapName;
        /** mojmap 字段描述符（如 Lnet/minecraft/core/IdMapper;；不可得时 null）。 */
        public final String mojmapDesc;
        /** 解析路径说明。 */
        public final String path;

        ObfDirectField(Field field, String hostOwner, String hostName, String hostDesc,
                String mojmapOwner, String mojmapName, String mojmapDesc, String path) {
            this.field = field;
            this.hostOwner = hostOwner;
            this.hostName = hostName;
            this.hostDesc = hostDesc;
            this.mojmapOwner = mojmapOwner;
            this.mojmapName = mojmapName;
            this.mojmapDesc = mojmapDesc;
            this.path = path;
        }

        /** 请求 desc 与宿主真实 desc 不一致（即 NSFE 的直接成因：desc 泄漏）。 */
        public boolean descLeaked(String requestedDesc) {
            return requestedDesc != null && !requestedDesc.equals(hostDesc);
        }

        @Override
        public String toString() {
            return path + " " + hostOwner + "." + hostName + ":" + hostDesc + " <- "
                    + mojmapOwner + "." + mojmapName + ":" + mojmapDesc;
        }
    }

    /**
     * obf 字段直查（完整宿主映射 {@link ProguardMappings} 形态）：
     * (c) {@link #findHostFieldDeep}（精确 → 容差）定位宿主字段 → (a) obfToClass 反查 mojmap owner
     * → (b) memberToObf 反向索引（obf owner/obf 名 → mojmap 名，懒建）→ fieldDesc 取 mojmap desc。
     * 任一步不可得仅置空对应字段（不失败）；宿主字段定位失败返回 null。
     */
    public static ObfDirectField findHostFieldObfDirect(ClassLoader hostLoader, ProguardMappings host,
            String obfOwnerInternal, String fieldName, String desc) {
        Field f = findHostField(hostLoader, obfOwnerInternal, fieldName, desc);
        if (f == null) {
            return null;
        }
        // 以字段声明类为准（BFS 可能上溯到父类）：(a) obfToClass 反查 mojmap owner
        String declOwner = f.getDeclaringClass().getName().replace('.', '/');
        String mojmapOwner = backTranslateOwner(host, declOwner);
        // (b) obf owner + obf 名 → mojmap 名（memberToObf 反向索引，懒建）
        String mojmapName = reverseFieldName(host, declOwner, f.getName());
        String mojmapDesc = mojmapName == null ? null
                : host.fieldDesc.get(ProguardMappings.memberKey(
                        mojmapOwner.replace('/', '.'), mojmapName, ""));
        return newObfDirect(f, desc, mojmapOwner, mojmapName, mojmapDesc);
    }

    /**
     * obf 字段直查（桥视图 {@link NsmeBridgeRegistry.ProguardMappingsHost} 形态）：
     * (a) mojmapOf 反查 owner；(b) 视图接口无 obf→mojmap 成员反查（见 REQUESTS）故 mojmap 名/desc 置空；
     * (c) 宿主直达同上。
     */
    public static ObfDirectField findHostFieldObfDirect(ClassLoader hostLoader,
            NsmeBridgeRegistry.ProguardMappingsHost host, String obfOwnerInternal,
            String fieldName, String desc) {
        Field f = findHostField(hostLoader, obfOwnerInternal, fieldName, desc);
        if (f == null) {
            return null;
        }
        String declOwner = f.getDeclaringClass().getName().replace('.', '/');
        String mojmapOwner = host == null ? null : host.mojmapOf(declOwner);
        return newObfDirect(f, desc,
                mojmapOwner == null ? null : mojmapOwner.replace('.', '/'), null, null);
    }

    private static ObfDirectField newObfDirect(Field f, String requestedDesc, String mojmapOwner,
            String mojmapName, String mojmapDesc) {
        String hostDesc = org.objectweb.asm.Type.getDescriptor(f.getType());
        boolean leaked = requestedDesc != null && !requestedDesc.equals(hostDesc);
        return new ObfDirectField(f, f.getDeclaringClass().getName().replace('.', '/'),
                f.getName(), hostDesc, mojmapOwner, mojmapName, mojmapDesc,
                leaked ? "obf-owner+obf-name-direct(desc-leak)" : "obf-owner+obf-name-direct");
    }

    /** 反向索引缓存：按 ProguardMappings 实例弱持有（obf owner internal → obf 名 → mojmap 名）。 */
    private static final java.util.Map<ProguardMappings, java.util.Map<String, java.util.Map<String, String>>>
            REVERSE_FIELD_INDEX = new java.util.WeakHashMap<>();

    /** (b) obf owner(internal，如 dfy) + obf 字段名 → mojmap 字段名（宿主映射无此字段返回 null）。 */
    static String reverseFieldName(ProguardMappings host, String obfOwnerInternal,
            String obfFieldName) {
        if (host == null || obfOwnerInternal == null || obfFieldName == null) {
            return null;
        }
        java.util.Map<String, String> byName;
        synchronized (REVERSE_FIELD_INDEX) {
            java.util.Map<String, java.util.Map<String, String>> idx = REVERSE_FIELD_INDEX.get(host);
            if (idx == null) {
                idx = buildReverseFieldIndex(host);
                REVERSE_FIELD_INDEX.put(host, idx);
            }
            byName = idx.get(obfOwnerInternal);
        }
        return byName == null ? null : byName.get(obfFieldName);
    }

    /** memberToObf 字段键（owner/name，无括号）→ obf owner/obf 名 反向表（一次构建）。 */
    private static java.util.Map<String, java.util.Map<String, String>> buildReverseFieldIndex(
            ProguardMappings host) {
        java.util.Map<String, java.util.Map<String, String>> idx = new java.util.HashMap<>();
        for (java.util.Map.Entry<String, String> e : host.memberToObf.entrySet()) {
            String key = e.getKey();
            int slash = key.indexOf('/');
            if (slash <= 0 || key.indexOf('(') >= 0) {
                continue; // 方法键（含括号）/异常键跳过——仅字段
            }
            String obfOwner = host.classToObf.get(key.substring(0, slash));
            if (obfOwner == null) {
                continue;
            }
            idx.computeIfAbsent(obfOwner, k -> new java.util.HashMap<>())
                    .put(e.getValue(), key.substring(slash + 1));
        }
        return idx;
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
        // SA-4.6：desc 泄漏判定——宿主不可达的 Spigot 类名 = 泄漏；宿主可达的 JDK 类型 = 真实冲突；
        // 维数不一致 = 只认精确；MC 命名空间请求名 vs obf 宿主字段类型 = 桩域泄漏
        ClassLoader cl = NsmeBridgeSrgMember.class.getClassLoader();
        boolean foreignOk = isForeignDescriptor(cl, java.util.List.class, "Lnet/minecraft/core/RegistryBlockID;")
                && !isForeignDescriptor(cl, java.util.List.class, "Ljava/lang/String;")
                && !isForeignDescriptor(cl, java.util.List.class, "[Ljava/lang/String;")
                && !isForeignDescriptor(cl, java.util.List.class, "Ljava/util/List;")
                && isForeignDescriptor(cl, String.class, "Lnet/minecraft/core/RegistryBlockID;")
                && !isForeignDescriptor(cl, String.class, "Ljava/lang/CharSequence;");
        boolean bridgeOk = NsmeBridgeRegistry.dispatch(
                new NsmeBridgeRegistry.MissingSymbol("net/minecraft/Util", "m_137492_",
                        "(Ljava/lang/String;Lnet/minecraft/resources/ResourceLocation;)Ljava/lang/String;",
                        false),
                NsmeBridgeRegistry.BridgeContext.empty()).bridgeId.equals("none");
        return "NsmeBridgeSrgMember self-test: " + (classifyOk && descOk && foreignOk && bridgeOk
                ? "PASS" : "FAIL");
    }

    private NsmeBridgeSrgMember() {
    }
}
