package nexus.translate.nsme;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;

import nexus.core.NexusLogger;
import nexus.translate.TranslationEngine;

/**
 * NsmeBridgeConsumption（R5-3 / SA-5.3）：NSME 桥运行期消费接线（R4-2 产物落地）。
 *
 * <p>问题（R4-2 遗留）：NsmeBridgeConfigSpec（Builder.configure 缺员桥）与
 * NsmeBridgeForgeLazy（Lazy.of 缺员桥）只有检测器 + Object 容忍实现 + 桩签名规格 +
 * selfTest，{@link NsmeBridgeRegistry#dispatch} 的 BridgePlan 无运行期执行路径
 * （既有消费者仅 R3-6 的 nsmeFabricMemberRetry——Fabric tiny 桥，与本两族无关）。
 *
 * <p>消费链路（本轮接通，全链静态入口，kernel 只两处一行级消费点）：
 * <ol>
 *   <li><b>诊断发生</b>：NexusKernel.runProbes 的 FAILED 诊断（TConstruct
 *       Builder.configure NSME / create Lazy.of ICCE|NSME）进入
 *       annotateNsmeSubfamily；</li>
 *   <li><b>学习</b>：{@link #learnFromDiagnostic} → parse + dispatch（本类静态装配
 *       时把两族注册为 {@link NsmeBridgeRegistry.Bridge}，BridgeContext.empty 下
 *       唯一可解析）→ BridgePlan resolved 且属于可预定义族 → 记入学习集；</li>
 *   <li><b>预定义</b>：后续隔离舱 buildLoader define 时
 *       {@link #predefineInto(TranslationEngine.IsolatedLoaderApi)}——对每个已学习
 *       缺员生成「影子类」（内核桩字节码副本 + 真实签名缺员成员；嵌套类缺员时
 *       巢完整性要求其原巢 NestHost 宿主 + NestMembers 兄弟一并整巢复制进舱，
 *       R6-3——否则跨加载器 nestmate 私有访问 IllegalAccessError）经
 *       IsolatedLoaderApi.defineGenerated 注入舱内 generated 缓存
 *       （NxAdapters 模式：NexusClassLoader.loadClass 的 generatedClasses 查询先于
 *       net.minecraftforge.* 父优先委派——影子优先于内核桩，舱内一致）；</li>
 *   <li><b>消解</b>：本舱（同 JVM 后续舱：chaos 多轮/后续 mod）mod 字节码的
 *       configure/of 成员引用命中影子，NSME 消解。首轮舱内已失败的常量池解析负缓存
 *       由后续新舱（新加载器）天然规避。</li>
 * </ol>
 *
 * <p>影子成员语义（全部真实实现，绝不臆造）：
 * <ul>
 *   <li>Builder.configure：委托 {@link NsmeBridgeConfigSpec#configureBridge}（Object
 *       容忍桥——apply 消费者 → 反射 build() → commons-lang3 Pair.of；R4-2 selfTest
 *       已验证行为面）。</li>
 *   <li>Lazy.of：内联 {@code new Lazy()} + $bridgeSupplier 持有（R4-2 ofBridge 的
 *       TCCL 反射路径在舱内会构造出父链实例、checkcast 影子类即 CCE——故内联；真实
 *       Forge 语义：惰性容器持有 supplier 不预求值），get() 改写为持有 supplier 时
 *       委托求值（含 BehaviorProbe.record 观测面平价），未持有回退桩语义 null。</li>
 * </ul>
 *
 * <p>红线遵守：不修改既有桩（ForgeConfigSpec.java / Lazy.java 归桩 owner）；影子仅
 * 注入舱内（kernel 桩不动，父链他舱不受影响）；真类优先——可解析副本已含该成员
 * （R4-2 REQUESTS #1/#2 桩根修落地后）自动跳过影子；commons-lang3 Pair 不可达时
 * configure 影子拒装（warn，绝不替代容器）。
 *
 * <p>同舱即时重试（诊断 → 重建舱 + 预定义 → 重探测，对齐 AUTO-CONTENT-INJECTED
 * 重试缝）超出本轮最小可行——见 progress/round_5_agent_3.md ## REQUESTS。
 *
 * <p><b>跨 JVM 学习面（R9-10 / SA-9.10）</b>：R5-3 原实现 LEARNED_GAPS 为 JVM 会话内
 * 静态 Set——chaos 每轮独立 server JVM（master_test_runner 每轮新启 java），学习面
 * 跨轮/跨 JVM 即失效（实证：GAP-LEARNED forge-lazy-of 在 chaos R01/R03/R09 各自
 * 重新出现，恰为 create-1.20.1 ICCE 出现轮）。本轮补 {@link #init(Path)}：boot 时从
 * {@code data/nsme_decisions.json} 幂等恢复（GAP_DEFS 白名单过滤旧引擎决策），
 * {@link #learnFromDiagnostic} 新学习即落盘（temp + 原子移动）。恢复行
 * NSME-BRIDGE-GAP-RESTORED；真类优先守卫使过期决策在新引擎上自然让位。
 * 未 init（selfTest/单元语境）= 会话内模式，行为与 R5-3 完全兼容。
 */
public final class NsmeBridgeConsumption {

    // ================= 缺员定义（R4-2 两桥的 stubSignatureSpec 消费） =================

    /** 可预定义缺员：bridgeId -> 定义（owner internal + 成员名 + 真实签名 desc）。 */
    private static final Map<String, GapDef> GAP_DEFS = new LinkedHashMap<>();

    /** 已学习缺员（舱间跨舱存活 + data/nsme_decisions.json 跨 JVM 存活——R9-10）。 */
    private static final Set<String> LEARNED_GAPS = ConcurrentHashMap.newKeySet();

    // ================= 跨 JVM 学习面（R9-10 / SA-9.10 落盘持久化） =================

    /** 学习决策落盘文件（home/data/nsme_decisions.json）；null = 未 init（会话内模式）。 */
    private static volatile Path decisionsFile;

    /** 落盘 GSON（确定性序列化：禁 HTML 转义 + 排序键，幂等字节面）。 */
    private static final Gson DISK_GSON = new GsonBuilder().disableHtmlEscaping()
            .setPrettyPrinting().create();

    static final class GapDef {
        final String bridgeId;
        final String ownerInternal;
        final String memberName;
        final String memberDesc;

        GapDef(String bridgeId, String ownerInternal, String memberName, String memberDesc) {
            this.bridgeId = bridgeId;
            this.ownerInternal = ownerInternal;
            this.memberName = memberName;
            this.memberDesc = memberDesc;
        }
    }

    static {
        // R4-2 规格 → 消费定义（stubSignatureSpec().get(2) = missingRealDesc）。
        GAP_DEFS.put("configspec-configure", new GapDef("configspec-configure",
                NsmeBridgeConfigSpec.BUILDER_OWNER_INTERNAL, "configure",
                NsmeBridgeConfigSpec.stubSignatureSpec().get(2)));
        GAP_DEFS.put("forge-lazy-of", new GapDef("forge-lazy-of",
                NsmeBridgeForgeLazy.LAZY_OWNER_INTERNAL, "of",
                NsmeBridgeForgeLazy.stubSignatureSpec().get(2)));
        // 静态装配两族桥（dispatch 的执行路径；register 幂等）。任何本类静态方法
        // 调用先触发本 <clinit>——R4-2 ".class 字面量不初始化"教训的对偶面。
        installBridges();
    }

    // ================= 桥注册（dispatch 的两族执行路径） =================

    private static final class ConfigSpecConfigureGapBridge
            implements NsmeBridgeRegistry.Bridge {
        @Override
        public String id() {
            return "configspec-configure";
        }

        @Override
        public NsmeBridgeRegistry.BridgePlan resolve(
                NsmeBridgeRegistry.MissingSymbol symbol,
                NsmeBridgeRegistry.BridgeContext context) {
            GapDef def = GAP_DEFS.get(id());
            if (symbol == null || symbol.field
                    || !def.memberName.equals(symbol.name)
                    || !def.ownerInternal.equals(symbol.owner)
                    || !def.memberDesc.equals(symbol.desc)) {
                return null;
            }
            return new NsmeBridgeRegistry.BridgePlan(id(), symbol.owner, symbol.name,
                    "predefinable gap: cabin shadow at define time"
                            + " (NsmeBridgeConsumption)");
        }
    }

    private static final class ForgeLazyOfGapBridge implements NsmeBridgeRegistry.Bridge {
        @Override
        public String id() {
            return "forge-lazy-of";
        }

        @Override
        public NsmeBridgeRegistry.BridgePlan resolve(
                NsmeBridgeRegistry.MissingSymbol symbol,
                NsmeBridgeRegistry.BridgeContext context) {
            GapDef def = GAP_DEFS.get(id());
            if (symbol == null || symbol.field
                    || !def.memberName.equals(symbol.name)
                    || !def.ownerInternal.equals(symbol.owner)
                    || !def.memberDesc.equals(symbol.desc)) {
                return null;
            }
            return new NsmeBridgeRegistry.BridgePlan(id(), symbol.owner, symbol.name,
                    "predefinable gap: cabin shadow at define time"
                            + " (NsmeBridgeConsumption)");
        }
    }

    /** 装配两族桥到 NsmeBridgeRegistry（幂等；静态方法调用触发本类 &lt;clinit&gt;）。 */
    public static void installBridges() {
        NsmeBridgeRegistry.register(new ConfigSpecConfigureGapBridge());
        NsmeBridgeRegistry.register(new ForgeLazyOfGapBridge());
    }

    // ================= 消费点 1：诊断 → 学习 =================

    /**
     * 跨 JVM 学习面装配（R9-10）：把已落盘学习决策（data/nsme_decisions.json）
     * 幂等恢复进 {@link #LEARNED_GAPS}。幂等语义：重复 init 同 home 不重读不重
     * 复日志；文件缺席 = 冷启动常态（零决策，无行）；损坏 = warn + 空面继续
     * （绝不阻断 boot）；文件内未知 bridgeId（旧引擎决策）按 GAP_DEFS 白名单
     * 剔除——不复活本引擎不存在/已改签名的历史缺员。必须在 runProbes 前调
     * （NexusKernel.boot，ConflictResolver.init 之后同批次），否则首个舱享受不到
     * 恢复面。init 未调（selfTest/单元语境）= decisionsFile 保持 null，全部行为
     * 退化为 R5-3 原会话内语义。
     */
    public static synchronized void init(Path home) {
        if (home == null) {
            return; // 防御：null home 维持会话内模式
        }
        Path file = home.resolve("data").resolve("nsme_decisions.json");
        if (decisionsFile != null) {
            if (!decisionsFile.equals(file)) {
                NexusLogger.warn("NsmeBridgeConsumption.init: home changed ("
                        + decisionsFile + " -> " + file + "); keep first");
            }
            return; // 幂等：同 home 重入不重读不重复日志
        }
        decisionsFile = file;
        try {
            if (!Files.isRegularFile(file)) {
                return; // 冷启动：零决策，无日志噪声
            }
            List<String> persisted = DISK_GSON.fromJson(
                    new String(Files.readAllBytes(file), StandardCharsets.UTF_8),
                    new TypeToken<List<String>>() { }.getType());
            if (persisted == null) {
                return;
            }
            int restored = 0;
            int dropped = 0;
            for (String gapId : persisted) {
                if (gapId == null) {
                    continue;
                }
                if (!GAP_DEFS.containsKey(gapId)) {
                    dropped++; // 旧引擎决策：白名单剔除，不复活
                    continue;
                }
                if (LEARNED_GAPS.add(gapId)) {
                    restored++;
                }
            }
            if (dropped > 0) {
                NexusLogger.warn("NsmeBridgeConsumption.init: " + dropped
                        + " persisted gap id(s) unknown to this engine (dropped): "
                        + file.getFileName());
            }
            if (restored > 0) {
                NexusLogger.info("NSME-BRIDGE-GAP-RESTORED: " + restored
                        + " gap decision(s) restored from " + file
                        + " (cross-JVM learning surface; " + LEARNED_GAPS + ")");
            }
        } catch (Throwable t) {
            NexusLogger.warn("NsmeBridgeConsumption.init: restore failed for "
                    + file + " (continuing with empty learning surface): " + t);
        }
    }

    /**
     * 学习决策落盘（temp + 原子移动，崩溃安全；全量 LEARNED_GAPS 快照写入——
     * Set 语义去重使重复写幂等）。decisionsFile==null（未 init）= 会话内模式，
     * 静默跳过。绝不抛出（调用点处于 kernel 诊断路径）。
     */
    private static void persistLearned() {
        Path file = decisionsFile;
        if (file == null) {
            return; // 会话内模式（selfTest/未 init 语境）
        }
        try {
            Files.createDirectories(file.getParent());
            List<String> snapshot = new ArrayList<>(LEARNED_GAPS);
            Collections.sort(snapshot); // 确定性序：幂等字节面
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.write(tmp, DISK_GSON.toJson(snapshot).getBytes(StandardCharsets.UTF_8));
            try {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING,
                        StandardCopyOption.ATOMIC_MOVE);
            } catch (Throwable atomicUnsupported) {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (Throwable t) {
            NexusLogger.warn("NsmeBridgeConsumption: gap decision persist failed for "
                    + file + " (in-memory learning unaffected): " + t);
        }
    }

    /**
     * 学习可桥接缺员：诊断解析（NSME 形态 A/E、NSFE 形态 B、ICCE 引号形态均可
     * parse——R4-2 双形态实证）→ dispatch（空上下文，仅可预定义族可解析）→
     * 命中记入学习集。返回学习到的 bridgeId；非本两族/不可解析返回 null（诊断不吞，
     * 由调用方保留原样）。绝不抛出（消费点处于 kernel 诊断路径）。
     */
    public static String learnFromDiagnostic(String diagnostic) {
        try {
            // SA-1.5 R1：Top-5 攻坚统一解析梯（生产日志面）——NSME/NSFE 可解析符号
            // 恰好一行 [NSME-RESOLVE] 结构化日志（owner/name/desc 多命名空间归一 +
            // TSRG 链/适配表/tiny/IRemapper/反射深查；宿主映射与宿主加载器经
            // HostContext.live 取自 TranslationEngine，未 boot 自动降级）。
            // 不可解析诊断零日志零扰动；本调用自带全量 try/catch。
            NsmeTopPatternResolver.resolveDiagnostic(diagnostic, NsmeTopPatternResolver.HostContext.live());
            String gapId = resolvePredefinableGap(diagnostic);
            if (gapId == null) {
                return null;
            }
            if (LEARNED_GAPS.add(gapId)) {
                NsmeBridgeRegistry.MissingSymbol symbol =
                        NsmeBridgeRegistry.parse(diagnostic);
                NexusLogger.info("NSME-BRIDGE-GAP-LEARNED: " + gapId + " for " + symbol
                        + " (will be predefined into subsequent cabins at define time)");
                persistLearned(); // R9-10：新学习即落盘（跨 JVM 复活在下一 boot 的 init）
            }
            return gapId;
        } catch (Throwable t) {
            NexusLogger.warn("NsmeBridgeConsumption.learnFromDiagnostic: " + t);
            return null;
        }
    }

    /** 无副作用解析（selfTest 用）：返回可预定义 bridgeId 或 null。 */
    static String resolvePredefinableGap(String diagnostic) {
        if (diagnostic == null
                || !(diagnostic.contains("NoSuchMethodError")
                        || diagnostic.contains("NoSuchFieldError")
                        || diagnostic.contains("IncompatibleClassChangeError"))) {
            return null;
        }
        NsmeBridgeRegistry.MissingSymbol symbol = NsmeBridgeRegistry.parse(diagnostic);
        if (symbol == null) {
            return null;
        }
        NsmeBridgeRegistry.BridgePlan plan = NsmeBridgeRegistry.dispatch(symbol,
                NsmeBridgeRegistry.BridgeContext.empty());
        if (plan == null || !plan.resolved() || !GAP_DEFS.containsKey(plan.bridgeId)) {
            return null;
        }
        return plan.bridgeId;
    }

    /** 已学习缺员快照（只读；报告/自检用）。 */
    public static List<String> learnedGapIds() {
        return new ArrayList<>(LEARNED_GAPS);
    }

    // ================= 消费点 2：舱 define 时 → 预定义影子 =================

    /**
     * 把已学习缺员的桥类影子定义进隔离舱（buildLoader define 时调用；NxAdapters
     * 同通道）。每缺员独立 try/catch，单败不阻断装载。返回实际预定义数。
     */
    public static int predefineInto(TranslationEngine.IsolatedLoaderApi bay) {
        if (bay == null || LEARNED_GAPS.isEmpty()) {
            return 0;
        }
        ClassLoader bayLoader = bay.asClassLoader();
        int installed = 0;
        List<String> installedNames = new ArrayList<>();
        for (String bridgeId : LEARNED_GAPS.toArray(new String[0])) {
            GapDef def = GAP_DEFS.get(bridgeId);
            if (def == null) {
                continue;
            }
            try {
                // 真类优先：桩域副本已含该成员（桩 owner 根修落地后）→ 影子让位。
                // 注意：检查必须绕开舱链（stubDomainLoader）——舱内解析会把父链副本
                // 记入舱字典，随后 defineGenerated 静默跳过，影子失效。
                if (memberResolvable(def)) {
                    NexusLogger.info("NsmeBridgeConsumption: gap " + bridgeId
                            + " already covered by resolvable real member on "
                            + def.ownerInternal.replace('/', '.') + " (shadow skipped)");
                    continue;
                }
                byte[] stubBytes = readStub(def.ownerInternal);
                if (stubBytes == null) {
                    NexusLogger.warn("NsmeBridgeConsumption: stub bytes unreachable for "
                            + def.ownerInternal.replace('/', '.') + "; shadow skipped");
                    continue;
                }
                byte[] shadow = generateShadow(def, stubBytes, bayLoader);
                if (shadow == null) {
                    continue;
                }
                // R6-3 巢完整性（拓扑序）：影子 owner 为嵌套类时，其原巢（NestHost
                // 宿主 + 全部 NestMembers 兄弟）的桩字节与影子统一按「直接父类/
                // 接口先定义」序注入舱。两层原因（R6-3 双实证）：
                //  a) 巢完整性：影子副本定义在舱，而巢宿主在父链时，跨加载器
                //     nestmate 私有访问 IllegalAccessError（影子 Builder.define
                //     → ForgeConfigSpec.putDefault 私有巢成员调用）；整巢同舱定义
                //     后巢属性在舱内自洽。
                //  b) 定义序：defineClass 会经舱解析并记账直接父类/接口——若子类
                //     先定义（NestMembers 属性逆序迭代即触发），其父类经父链记账
                //     即毒化舱字典，findLoadedClass 守卫使命后父类副本被永久跳过
                //     （EnumValue 先定义 → 父 ConfigValue 走父加载器 → 副本静默
                //     跳过 → 巢内私有访问仍破缺）。
                int nestCopies = defineShadowCluster(def.ownerInternal, shadow, bay);
                // 装载实证（R6-3）：defineGenerated 的 findLoadedClass 守卫对
                // 「舱已先载父链副本」静默跳过（防御性边界——生产序 predefine 先于
                // 任何舱加载，仅异常形态触达）。静默跳过时影子未生效，不得计数：
                // 经舱解析 owner 并核对定义加载器（定义在先，本查询命中舱内
                // generated，绝不新增父链记账——R5-3 毒化教训的对偶安全序）。
                Class<?> defined = Class.forName(
                        def.ownerInternal.replace('/', '.'), false, bayLoader);
                if (defined.getClassLoader() != bayLoader) {
                    NexusLogger.warn("NsmeBridgeConsumption: shadow not effective"
                            + " for " + def.ownerInternal.replace('/', '.')
                            + " (bay dictionary already holds parent copy);"
                            + " not counted");
                    continue;
                }
                installed++;
                installedNames.add(def.ownerInternal.replace('/', '.')
                        + "+" + def.memberName);
            } catch (Throwable perGap) {
                NexusLogger.warn("NsmeBridgeConsumption: predefine failed for "
                        + bridgeId + ": " + perGap);
            }
        }
        if (installed > 0) {
            NexusLogger.result("NSME-BRIDGE-PREDEFINED: " + installed
                    + " gap shadow(s) defined into bay " + installedNames
                    + " (learned gaps: " + LEARNED_GAPS + ")");
        }
        return installed;
    }

    /**
     * 影子+巢集群拓扑序定义（R6-3 巢完整性修复）：owner 影子与其原巢（宿主 +
     * 全部 NestMembers 兄弟）按直接父类/接口先定义的顺序注入舱。返回巢副本数
     * （owner 影子除外；0 = 顶层类无巢 / 宿主字节不可达仅影子）。owner 影子定义
     * 失败向上抛（predefineInto per-gap catch 兜底）；巢成员单败静默让位。
     */
    private static int defineShadowCluster(String ownerInternal, byte[] ownerShadow,
            TranslationEngine.IsolatedLoaderApi bay) throws Exception {
        String host = nestHostOf(ownerInternal);
        if (host == null || host.equals(ownerInternal)) {
            bay.defineGenerated(ownerInternal, ownerShadow); // 顶层类（Lazy 形态）
            return 0;
        }
        Map<String, byte[]> cluster = new LinkedHashMap<>();
        byte[] hostBytes = readStub(host);
        if (hostBytes != null) {
            cluster.put(host, hostBytes);
        }
        for (String member : nestMembersOf(host)) {
            if (member.equals(ownerInternal)) {
                continue; // owner 由影子字节（含缺员成员）定义，不覆盖
            }
            byte[] memberBytes = readStub(member);
            if (memberBytes != null) {
                cluster.put(member, memberBytes);
            }
        }
        cluster.put(ownerInternal, ownerShadow);
        int copies = 0;
        for (String name : topologicallyByCluster(cluster)) {
            if (name.equals(ownerInternal)) {
                bay.defineGenerated(name, cluster.get(name));
            } else if (defineNestCopy(bay, name, cluster.get(name))) {
                copies++;
            }
        }
        if (copies > 0) {
            NexusLogger.info("NsmeBridgeConsumption: nest cluster copied into bay: "
                    + copies + " class(es) of nest " + host.replace('/', '.')
                    + " (nest integrity for " + ownerInternal.replace('/', '.')
                    + " shadow, superclass-first order)");
        }
        return copies;
    }

    /**
     * 集群拓扑序：直接父类/接口（在簇内者）先于本类（不动点迭代；环/异常形态
     * 兜底任意序）。定义序错误会毒化舱字典——defineClass 经舱解析并记账直接
     * 父类/接口（R6-3 实证，见 predefineInto 注释 b）。
     */
    private static List<String> topologicallyByCluster(Map<String, byte[]> cluster) {
        List<String> order = new ArrayList<>(cluster.size());
        Set<String> defined = new HashSet<>();
        boolean progress = true;
        while (order.size() < cluster.size() && progress) {
            progress = false;
            for (Map.Entry<String, byte[]> entry : cluster.entrySet()) {
                if (defined.contains(entry.getKey())) {
                    continue;
                }
                String sup = superNameOf(entry.getValue());
                if (sup != null && cluster.containsKey(sup) && !defined.contains(sup)) {
                    continue;
                }
                boolean interfacesReady = true;
                for (String iface : interfaceNamesOf(entry.getValue())) {
                    if (cluster.containsKey(iface) && !defined.contains(iface)) {
                        interfacesReady = false;
                        break;
                    }
                }
                if (interfacesReady) {
                    order.add(entry.getKey());
                    defined.add(entry.getKey());
                    progress = true;
                }
            }
        }
        for (String name : cluster.keySet()) {
            if (!defined.contains(name)) {
                order.add(name); // 环/不可解析形态兜底（类文件不可能环，防御性）
            }
        }
        return order;
    }

    private static String superNameOf(byte[] bytes) {
        try {
            return new ClassReader(bytes).getSuperName();
        } catch (Throwable t) {
            return null;
        }
    }

    /** 单巢成员副本定义（字节原样；已定义/失败均静默让位——防御性）。 */
    private static boolean defineNestCopy(TranslationEngine.IsolatedLoaderApi bay,
            String internalName, byte[] bytes) {
        try {
            if (bytes == null) {
                return false;
            }
            bay.defineGenerated(internalName, bytes);
            return true;
        } catch (Throwable perMember) {
            NexusLogger.warn("NsmeBridgeConsumption: nest copy failed for "
                    + internalName + ": " + perMember);
            return false;
        }
    }

    private static List<String> interfaceNamesOf(byte[] bytes) {
        try {
            return Arrays.asList(new ClassReader(bytes).getInterfaces());
        } catch (Throwable t) {
            return Collections.emptyList();
        }
    }

    /** 巢宿主（NestHost 属性；无属性返回 null——顶层类/无巢）。 */
    private static String nestHostOf(String internalName) {
        byte[] bytes = readStub(internalName);
        if (bytes == null) {
            return null;
        }
        try {
            String[] host = {null};
            new ClassReader(bytes).accept(new ClassVisitor(Opcodes.ASM9, null) {
                @Override
                public void visitNestHost(String nestHost) {
                    host[0] = nestHost;
                }
            }, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG);
            return host[0];
        } catch (Throwable t) {
            return null;
        }
    }

    /** 巢成员清单（宿主的 NestMembers 属性；无属性返回空）。 */
    private static List<String> nestMembersOf(String hostInternal) {
        byte[] bytes = readStub(hostInternal);
        if (bytes == null) {
            return new ArrayList<>();
        }
        List<String> members = new ArrayList<>();
        try {
            new ClassReader(bytes).accept(new ClassVisitor(Opcodes.ASM9, null) {
                @Override
                public void visitNestMember(String nestMember) {
                    members.add(nestMember);
                }
            }, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG);
        } catch (Throwable t) {
            // 宿主无 NestMembers（防御性）：仅复制宿主自身
        }
        return members;
    }

    /**
     * 桩域加载器（本类所在链——生产=kernel jar；伪场景=伪桩同链）：真类优先检查与
     * Pair 可达性检查均在本链完成，绝不在舱（bay）链解析——舱内 Class.forName 会把
     * 父链副本记入舱字典（initiating loader 记账），随后 defineGenerated 的
     * findLoadedClass 命中即静默跳过（NexusClassLoader.defineGenerated 语义），
     * 影子永不生效——R5-3 伪场景 STEP3 实证教训。
     */
    private static ClassLoader stubDomainLoader() {
        return NsmeBridgeConsumption.class.getClassLoader();
    }

    /**
     * 可解析副本是否已含缺员（name + desc 精确）。检查在桩域链（父链真副本）完成；
     * net.minecraftforge.* 为舱父优先前缀，舱内可见副本即本副本。
     */
    private static boolean memberResolvable(GapDef def) {
        try {
            Class<?> owner = Class.forName(def.ownerInternal.replace('/', '.'), false,
                    stubDomainLoader());
            for (Method m : owner.getDeclaredMethods()) {
                if (def.memberName.equals(m.getName())
                        && def.memberDesc.equals(org.objectweb.asm.Type.getMethodDescriptor(m))) {
                    return true;
                }
            }
            return false;
        } catch (Throwable unresolved) {
            return false;
        }
    }

    /** 读内核桩字节（本类加载器资源流——生产=kernel jar 内桩，伪场景=伪桩）。 */
    private static byte[] readStub(String internalName) {
        try (InputStream in = NsmeBridgeConsumption.class.getClassLoader()
                .getResourceAsStream(internalName + ".class")) {
            if (in == null) {
                return null;
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        } catch (IOException io) {
            return null;
        }
    }

    // ================= 影子生成（ASM9；COMPUTE_MAXS，帧透传/手工，绝不递归定义） =================

    /**
     * 影子类生成：内核桩字节副本 + 缺员成员（真实签名 desc——mod 常量池精确解析）。
     * Lazy 族额外：$bridgeSupplier 字段 + of() 持有 + get() 桥接求值改写。
     * 返回 null = 拒装（Pair 不可达 / 无参 &lt;init&gt; 缺失——绝不臆造）。
     * Pair 检查在桩域链（不经舱，见 stubDomainLoader 注释）。
     */
    static byte[] generateShadow(GapDef def, byte[] stubBytes, ClassLoader bayLoader) {
        boolean lazy = "forge-lazy-of".equals(def.bridgeId);
        if (!lazy && !pairResolvable()) {
            NexusLogger.warn("NsmeBridgeConsumption: commons-lang3 Pair unreachable"
                    + " in stub domain chain; configure shadow refused"
                    + " (no fabricated container)");
            return null;
        }
        // R6-3 重复成员守卫：桩字节已含同签名成员（真成员落地/desc 对齐形态）时
        // 拒绝注入桥成员——否则副本出现同名同描述符双方法，defineClass 时
        // ClassFormatError（R6-3 实证：真桩 Lazy/Builder 字节生成影子 of/configure
        // 计数=2）。此形态由 memberResolvable 真类优先 gate 常规拦截，本守卫为其
        // desc 漂移/竞态下的纵深防线。返回 null = 拒装（拒装优于坏装）。
        if (stubHasMember(stubBytes, def)) {
            NexusLogger.warn("NsmeBridgeConsumption: stub bytes already contain "
                    + def.ownerInternal.replace('/', '.') + "." + def.memberName
                    + def.memberDesc + "; shadow refused (duplicate member guard)");
            return null;
        }
        boolean[] sawNoArgCtor = {false};
        ClassReader reader = new ClassReader(stubBytes);
        ClassWriter writer = new ClassWriter(reader, ClassWriter.COMPUTE_MAXS);
        reader.accept(new ClassVisitor(Opcodes.ASM9, writer) {
            @Override
            public MethodVisitor visitMethod(int access, String name, String desc,
                    String signature, String[] exceptions) {
                if (lazy && "get".equals(name) && "()Ljava/lang/Object;".equals(desc)) {
                    return null; // 原始 get() 摘除，由桥接求值版替换
                }
                if (lazy && "<init>".equals(name) && "()V".equals(desc)) {
                    sawNoArgCtor[0] = true;
                }
                return super.visitMethod(access, name, desc, signature, exceptions);
            }

            @Override
            public void visitEnd() {
                addBridgeMembers(writer, def, sawNoArgCtor[0]);
                super.visitEnd();
            }
        }, 0);
        if (lazy && !sawNoArgCtor[0]) {
            NexusLogger.warn("NsmeBridgeConsumption: stub Lazy lacks no-arg <init>"
                    + "; shadow refused (no fabricated construction)");
            return null;
        }
        return writer.toByteArray();
    }

    private static boolean pairResolvable() {
        try {
            Class.forName("org.apache.commons.lang3.tuple.Pair", false,
                    stubDomainLoader());
            return true;
        } catch (Throwable unreachable) {
            return false;
        }
    }

    /** 桩字节是否已含缺员成员（name + desc 精确；SKIP_CODE 扫描）。 */
    private static boolean stubHasMember(byte[] stubBytes, GapDef def) {
        try {
            boolean[] found = {false};
            new ClassReader(stubBytes).accept(new ClassVisitor(Opcodes.ASM9, null) {
                @Override
                public MethodVisitor visitMethod(int access, String name, String desc,
                        String signature, String[] exceptions) {
                    if (def.memberName.equals(name) && def.memberDesc.equals(desc)) {
                        found[0] = true;
                    }
                    return null;
                }
            }, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG);
            return found[0];
        } catch (Throwable t) {
            return false;
        }
    }

    /** 影子成员注入（visitEnd 时机——此时全部原方法已过访，标志位已定）。 */
    private static void addBridgeMembers(ClassWriter writer, GapDef def,
            boolean noArgCtor) {
        if ("forge-lazy-of".equals(def.bridgeId)) {
            if (!noArgCtor) {
                return; // generateShadow 外层已拒（双保险）
            }
            writer.visitField(Opcodes.ACC_PRIVATE, "$bridgeSupplier",
                    "Ljava/util/function/Supplier;", null, null).visitEnd();
            // public static Lazy of(Supplier) — new Lazy + <init> + 持有 supplier
            // （不预求值）。字节序：NEW/DUP/INVOKESPECIAL <init>/DUP/ALOAD/PUTFIELD
            // ——putfield 前必须完成 <init>（R5-3 伪场景 ScenarioB STEP4 VerifyError
            // "Bad type on operand stack in putfield: uninitialized 0" 实证教训）。
            MethodVisitor of = writer.visitMethod(
                    Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC,
                    def.memberName, def.memberDesc, null, null);
            of.visitCode();
            of.visitTypeInsn(Opcodes.NEW, def.ownerInternal);
            of.visitInsn(Opcodes.DUP);
            of.visitMethodInsn(Opcodes.INVOKESPECIAL, def.ownerInternal,
                    "<init>", "()V", false);
            of.visitInsn(Opcodes.DUP);
            of.visitVarInsn(Opcodes.ALOAD, 0);
            of.visitFieldInsn(Opcodes.PUTFIELD, def.ownerInternal, "$bridgeSupplier",
                    "Ljava/util/function/Supplier;");
            of.visitInsn(Opcodes.ARETURN);
            of.visitMaxs(0, 0);
            of.visitEnd();
            // public Object get() — 持有 supplier 时委托求值；BehaviorProbe 观测平价
            MethodVisitor get = writer.visitMethod(Opcodes.ACC_PUBLIC, "get",
                    "()Ljava/lang/Object;", null, null);
            get.visitCode();
            get.visitLdcInsn("net.minecraftforge.common.util.Lazy.get");
            get.visitLdcInsn("get()");
            get.visitMethodInsn(Opcodes.INVOKESTATIC, "nexus/runtime/BehaviorProbe",
                    "record", "(Ljava/lang/String;Ljava/lang/String;)V", false);
            get.visitVarInsn(Opcodes.ALOAD, 0);
            get.visitFieldInsn(Opcodes.GETFIELD, def.ownerInternal, "$bridgeSupplier",
                    "Ljava/util/function/Supplier;");
            Label noSupplier = new Label();
            get.visitJumpInsn(Opcodes.IFNULL, noSupplier);
            get.visitVarInsn(Opcodes.ALOAD, 0);
            get.visitFieldInsn(Opcodes.GETFIELD, def.ownerInternal, "$bridgeSupplier",
                    "Ljava/util/function/Supplier;");
            get.visitMethodInsn(Opcodes.INVOKEINTERFACE, "java/util/function/Supplier",
                    "get", "()Ljava/lang/Object;", true);
            get.visitInsn(Opcodes.ARETURN);
            get.visitLabel(noSupplier);
            get.visitFrame(Opcodes.F_NEW, 1, new Object[] {def.ownerInternal}, 0,
                    new Object[0]);
            get.visitInsn(Opcodes.ACONST_NULL);
            get.visitInsn(Opcodes.ARETURN);
            get.visitMaxs(0, 0);
            get.visitEnd();
        } else {
            // public Pair configure(Function) — 委托 R4-2 Object 容忍桥
            // （apply → 反射 build() → TCCL Pair.of；签名=真实 Forge 擦除形态）
            MethodVisitor mv = writer.visitMethod(Opcodes.ACC_PUBLIC,
                    def.memberName, def.memberDesc, null, null);
            mv.visitCode();
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitVarInsn(Opcodes.ALOAD, 1);
            mv.visitMethodInsn(Opcodes.INVOKESTATIC,
                    "nexus/translate/nsme/NsmeBridgeConfigSpec", "configureBridge",
                    "(Ljava/lang/Object;Ljava/util/function/Function;)"
                            + "Ljava/lang/Object;",
                    false);
            mv.visitTypeInsn(Opcodes.CHECKCAST, "org/apache/commons/lang3/tuple/Pair");
            mv.visitInsn(Opcodes.ARETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
        }
    }

    // ================= 自检 =================

    /** 自检：桥注册（dispatch 两族解析/负例）+ 学习解析（真实正例双形态）+ 影子生成
     * + R9-10 持久化往返（落盘→恢复→白名单剔除→幂等，仅未 init 语境下执行，
     * 生产 boot（已 init）跳过以免污染 LEARNED_GAPS/decisionsFile）。 */
    public static String selfTest() {
        boolean dispatchOk = "configspec-configure".equals(resolvePredefinableGap(
                "load failed: java.lang.NoSuchMethodError: 'org.apache.commons."
                        + "lang3.tuple.Pair net.minecraftforge.common.ForgeConfigSpec"
                        + "$Builder.configure(java.util.function.Function)'"))
                && "forge-lazy-of".equals(resolvePredefinableGap(
                        "java.lang.IncompatibleClassChangeError: Method 'net."
                                + "minecraftforge.common.util.Lazy net.minecraftforge."
                                + "common.util.Lazy.of(java.util.function.Supplier)'"
                                + " must be Methodref constant"))
                && resolvePredefinableGap("java.lang.NoSuchMethodError: 'int org."
                        + "bukkit.scheduler.BukkitScheduler.scheduleSyncDelayedTask("
                        + "org.bukkit.plugin.Plugin, java.lang.Runnable)'") == null
                && resolvePredefinableGap("nonsense without quotes") == null
                && resolvePredefinableGap(null) == null;
        boolean registered = false;
        try {
            NsmeBridgeRegistry.MissingSymbol symbol = NsmeBridgeRegistry.parse(
                    "java.lang.NoSuchMethodError: 'org.apache.commons.lang3.tuple.Pair "
                            + "net.minecraftforge.common.ForgeConfigSpec$Builder."
                            + "configure(java.util.function.Function)'");
            NsmeBridgeRegistry.BridgePlan plan = NsmeBridgeRegistry.dispatch(symbol,
                    NsmeBridgeRegistry.BridgeContext.empty());
            registered = plan != null && "configspec-configure".equals(plan.bridgeId)
                    && plan.resolved();
        } catch (Throwable t) {
            registered = false;
        }
        boolean generationOk = true;
        String generationNote = "skipped (stub bytes unreachable)";
        GapDef lazyDef = GAP_DEFS.get("forge-lazy-of");
        byte[] lazyStub = readStub(lazyDef.ownerInternal);
        if (lazyStub != null) {
            if (stubHasMember(lazyStub, lazyDef)) {
                // R6-3 重复成员守卫命中（真桩已含 of——R6-2 后常态）：拒装即正确行为。
                generationOk = generateShadow(lazyDef, lazyStub,
                        NsmeBridgeConsumption.class.getClassLoader()) == null;
                generationNote = generationOk
                        ? "exercised (duplicate-member guard: stub already has of)"
                        : "failed (guard should refuse stub with real member)";
            } else {
                byte[] shadow = generateShadow(lazyDef, lazyStub,
                        NsmeBridgeConsumption.class.getClassLoader());
                generationOk = shadow != null && shadow.length > lazyStub.length
                        && new ClassReader(shadow).getClassName()
                                .equals(lazyDef.ownerInternal);
                generationNote = generationOk ? "exercised (gap-form Lazy stub shadow)"
                        : "failed (shadow generation)";
            }
        }
        // R9-10 持久化往返自检（仅会话内语境；生产 boot 已 init 则跳过）：
        // 落盘 → 新 init 恢复（未知 id 白名单剔除）→ 重复 init 幂等（不重复恢复）。
        boolean persistenceOk = true;
        String persistenceNote = "skipped (init armed: " + decisionsFile + ")";
        if (decisionsFile == null) {
            java.nio.file.Path tmpHome = null;
            Set<String> liveSnapshot = new HashSet<>(LEARNED_GAPS);
            try {
                tmpHome = Files.createTempDirectory("nsme-decisions-selftest");
                Path tmpFile = tmpHome.resolve("data").resolve("nsme_decisions.json");
                Files.createDirectories(tmpFile.getParent());
                Files.write(tmpFile, DISK_GSON.toJson(Arrays.asList(
                        "forge-lazy-of", "bogus-legacy-gap", null))
                        .getBytes(StandardCharsets.UTF_8));
                LEARNED_GAPS.clear();
                init(tmpHome); // 恢复：forge-lazy-of 入集，bogus 被白名单剔除
                boolean restoredOk = LEARNED_GAPS.contains("forge-lazy-of")
                        && LEARNED_GAPS.size() == 1;
                int sizeAfterFirstInit = LEARNED_GAPS.size();
                init(tmpHome); // 幂等：同 home 重入不重读
                persistenceOk = restoredOk && LEARNED_GAPS.size() == sizeAfterFirstInit;
                persistenceNote = persistenceOk
                        ? "exercised (restore+whitelist+idempotent-reinit)"
                        : "failed (restore=" + restoredOk + ", learned=" + LEARNED_GAPS + ")";
            } catch (Throwable t) {
                persistenceOk = false;
                persistenceNote = "failed (" + t + ")";
            } finally {
                if (tmpHome != null) {
                    try { // 自清理（尽力而为；失败不判负）
                        Files.walk(tmpHome)
                                .sorted(java.util.Comparator.reverseOrder())
                                .forEach(p -> {
                                    try {
                                        java.nio.file.Files.deleteIfExists(p);
                                    } catch (IOException ignored) {
                                        // 尽力而为
                                    }
                                });
                    } catch (Throwable ignored) {
                        // 尽力而为
                    }
                }
                decisionsFile = null; // 还原会话内模式
                LEARNED_GAPS.clear();
                LEARNED_GAPS.addAll(liveSnapshot); // 还原活集（零污染退场）
            }
        }
        return "NsmeBridgeConsumption self-test: " + (dispatchOk && registered
                && generationOk && persistenceOk ? "PASS" : "FAIL")
                + " (dispatch=" + dispatchOk
                + " registered=" + registered + " generation=" + generationOk
                + " persistence=" + persistenceOk
                + "; " + generationNote + "; " + persistenceNote
                + "; learned=" + LEARNED_GAPS + ")";
    }

    private NsmeBridgeConsumption() {
    }
}
