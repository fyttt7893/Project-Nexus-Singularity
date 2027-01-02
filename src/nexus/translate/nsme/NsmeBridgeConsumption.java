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
 *
 * <p><b>R4-5 / SA-4.5：MODLIB_API 第三族 modconfigspec-definelist</b>。FarmersDelight-1.21.1-1.3.4
 * 服务端实录 {@code MODLIB_API: load failed at CONSTRUCT [LINKAGE_MEMBER_MISSING]: all 1
 * injectable constructor(s) threw; first failure: NoSuchMethodError: ...}（报告面截断）——纯净
 * JVM 复现全文：{@code NoSuchMethodError: 'net.neoforged.neoforge.common.ModConfigSpec$ConfigValue
 * net.neoforged.neoforge.common.ModConfigSpec$Builder.defineList(java.lang.String, java.util.List,
 * java.util.function.Supplier, java.util.function.Predicate)' @
 * vectorwing.farmersdelight.common.Configuration.<clinit>(Configuration.java:66)}。缺员在内核桩
 * ModConfigSpec.Builder（src/net/neoforged——非本代理领地，禁改）：本族影子 = 桩字节副本 +
 * 真实签名 defineList（BehaviorProbe 观测 + {@link #defineListDefault} 有效默认值 + 委托桩自身
 * define(String,Object) 记账/构造 ConfigValue——与桩 define 同一路径，绝不臆造容器）；整巢
 * （ModConfigSpec + ConfigValue/BooleanValue/... 兄弟）同舱复制（R6-3 巢完整性）。桩真成员
 * 落地后由 memberResolvable 真类优先守卫自动让位。defineList 消解后同构造链的下一缺口
 * {@code 'DeferredHolder DeferredRegister$DataComponents.registerComponentType(String, UnaryOperator)'}
 * （ModDataComponents.&lt;clinit&gt; L24）同理入第四族 deferredregister-componenttype：影子 =
 * DataComponents 桩副本 + 真实签名 registerComponentType（BehaviorProbe 观测 +
 * {@link #componentTypeSupplier} 惰性 builder→UnaryOperator→build + 委托桩自身
 * register(String,Supplier) 记账/返回 DeferredHolder）。
 */
public final class NsmeBridgeConsumption {

    // ================= 缺员定义（R4-2 两桥的 stubSignatureSpec 消费） =================

    /** 可预定义缺员：bridgeId -> 定义（owner internal + 成员名 + 真实签名 desc）。 */
    private static final Map<String, GapDef> GAP_DEFS = new LinkedHashMap<>();

    /** R4-5（SA-4.5）：NeoForge ModConfigSpec$Builder.defineList 缺员（FarmersDelight-1.21.1 实证）。 */
    static final String MODCONFIG_BUILDER_OWNER =
            "net.neoforged.neoforge.common.ModConfigSpec$Builder";

    /** 缺员 owner（internal 形态，NsmeBridgeRegistry.MissingSymbol.owner 同口径）。 */
    static final String MODCONFIG_BUILDER_OWNER_INTERNAL =
            "net/neoforged/neoforge/common/ModConfigSpec$Builder";

    /** 真实 NeoForge 成员签名（泛型擦除形态；JVM NSME 消息逐字一致）。 */
    static final String DEFINE_LIST_DESC = "(Ljava/lang/String;Ljava/util/List;"
            + "Ljava/util/function/Supplier;Ljava/util/function/Predicate;)"
            + "Lnet/neoforged/neoforge/common/ModConfigSpec$ConfigValue;";

    /** 影子委托目标：桩 Builder 既有真实成员 define(String,T) 的擦除形态（缺失即拒装）。 */
    static final String DEFINE_OBJECT_DESC = "(Ljava/lang/String;Ljava/lang/Object;)"
            + "Lnet/neoforged/neoforge/common/ModConfigSpec$ConfigValue;";

    /** R4-5（SA-4.5）：DeferredRegister$DataComponents.registerComponentType 缺员（FarmersDelight-1.21.1
     * ModDataComponents.&lt;clinit&gt; L24 实证——defineList 消解后的同链下一缺口）。 */
    static final String DATA_COMPONENTS_OWNER =
            "net.neoforged.neoforge.registries.DeferredRegister$DataComponents";

    /** 缺员 owner（internal 形态）。 */
    static final String DATA_COMPONENTS_OWNER_INTERNAL =
            "net/neoforged/neoforge/registries/DeferredRegister$DataComponents";

    /** 真实 NeoForge 成员签名（泛型擦除形态；JVM NSME 消息逐字一致）。 */
    static final String REGISTER_COMPONENT_TYPE_DESC = "(Ljava/lang/String;Ljava/util/function/UnaryOperator;)"
            + "Lnet/neoforged/neoforge/registries/DeferredHolder;";

    /** 影子委托目标：桩 DeferredRegister.register(String,Supplier)（父类真实成员；缺失即拒装）。 */
    static final String REGISTER_SUPPLIER_DESC = "(Ljava/lang/String;Ljava/util/function/Supplier;)"
            + "Lnet/neoforged/neoforge/registries/DeferredHolder;";


    /** 已学习缺员（舱间跨舱存活 + data/nsme_decisions.json 跨 JVM 存活——R9-10）。 */
    private static final Set<String> LEARNED_GAPS = ConcurrentHashMap.newKeySet();

    /**
     * R5-3（SA-5.3 重派）：已实证缺员种子（冷启动根修）。学习面（{@link #LEARNED_GAPS}）只在
     * 诊断发生后才生效，而 Forge 系舱的 NSME 诊断要到批次收尾（全部舱已 buildLoader 之后）
     * 才进入 {@link #learnFromDiagnostic}——同 JVM 内首个舱永远享受不到影子，落盘决策也只
     * 惠及下一次 JVM。FarmersDelight-1.21.1 每轮冷启动必现 {@code defineList} NSME 的根因
     * 即此（纯净 JVM 复现：PREDEFINED=0 → NoSuchMethodError）。种子 = 纯净 JVM 对内核桩
     * 实证缺失的真实签名成员（{@link #GAP_DEFS} 子集），在 predefineInto 时按「本舱 mod
     * 字节码是否引用该缺员 owner+成员名」需求门控注入——未引用的舱零注入零扰动；桩 owner
     * 根修落地后由 memberResolvable 真类优先守卫自动让位。
     */
    static final List<String> SEED_GAPS = List.of(
            "modconfigspec-definelist", "deferredregister-componenttype");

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
        // R4-5（SA-4.5）：FarmersDelight-1.21.1 Configuration.<clinit> 真实缺员
        // （DEFINE_LIST_DESC = 纯净 JVM 复现的 NSME 全文逐字描述符）。
        GAP_DEFS.put("modconfigspec-definelist", new GapDef("modconfigspec-definelist",
                MODCONFIG_BUILDER_OWNER_INTERNAL, "defineList", DEFINE_LIST_DESC));
        // R4-5：defineList 消解后的同链下一缺口（纯净 JVM 同 JVM 复跑实证）。
        GAP_DEFS.put("deferredregister-componenttype", new GapDef("deferredregister-componenttype",
                DATA_COMPONENTS_OWNER_INTERNAL, "registerComponentType", REGISTER_COMPONENT_TYPE_DESC));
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

    /** R4-5（SA-4.5）：NeoForge ModConfigSpec$Builder.defineList 缺员桥（FarmersDelight-1.21.1）。 */
    private static final class ModConfigDefineListGapBridge implements NsmeBridgeRegistry.Bridge {
        @Override
        public String id() {
            return "modconfigspec-definelist";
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

    /** R4-5（SA-4.5）：DeferredRegister$DataComponents.registerComponentType 缺员桥。 */
    private static final class DeferredRegisterComponentTypeGapBridge
            implements NsmeBridgeRegistry.Bridge {
        @Override
        public String id() {
            return "deferredregister-componenttype";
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

    /** 装配四族桥到 NsmeBridgeRegistry（幂等；静态方法调用触发本类 &lt;clinit&gt;）。 */
    public static void installBridges() {
        NsmeBridgeRegistry.register(new ConfigSpecConfigureGapBridge());
        NsmeBridgeRegistry.register(new ForgeLazyOfGapBridge());
        NsmeBridgeRegistry.register(new ModConfigDefineListGapBridge());
        NsmeBridgeRegistry.register(new DeferredRegisterComponentTypeGapBridge());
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
                // R4-5：截断/拼接容错解析（ForgeDiagnostics.shortCause 截 240 字时长 NSME
                // 的首个开引号会配对到后文完整签名的开引号——原 parse 得到跨段乱码 desc）。
                NsmeBridgeRegistry.MissingSymbol symbol =
                        NsmeTopPatternResolver.parseWellFormed(diagnostic);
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
        NsmeBridgeRegistry.MissingSymbol symbol = NsmeTopPatternResolver.parseWellFormed(diagnostic);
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

    /**
     * 可预定义缺员 id 直查（R4-5；NsmeTopPatternResolver.api-face MISS 提示消费）：按
     * owner/name/desc 精确匹配 GAP_DEFS，不经 dispatch——dispatch 会重新进入 api-face 桥
     * 的 resolve（提示面递归，R4-5 自检 StackOverflowError 实证）。
     */
    static String predefinableGapId(NsmeBridgeRegistry.MissingSymbol symbol) {
        if (symbol == null || symbol.field) {
            return null;
        }
        for (GapDef def : GAP_DEFS.values()) {
            if (def.memberName.equals(symbol.name)
                    && def.ownerInternal.equals(symbol.owner)
                    && def.memberDesc.equals(symbol.desc)) {
                return def.bridgeId;
            }
        }
        return null;
    }

    /** 已学习缺员快照（只读；报告/自检用）。 */
    public static List<String> learnedGapIds() {
        return new ArrayList<>(LEARNED_GAPS);
    }

    // ================= 消费点 2：舱 define 时 → 预定义影子 =================

    /**
     * 把已学习缺员（+ R5-3 需求命中种子）的桥类影子定义进隔离舱（buildLoader define 时
     * 调用；NxAdapters 同通道）。每缺员独立 try/catch，单败不阻断装载。返回实际预定义数。
     */
    public static int predefineInto(TranslationEngine.IsolatedLoaderApi bay) {
        if (bay == null) {
            return 0;
        }
        ClassLoader bayLoader = bay.asClassLoader();
        // R5-3（SA-5.3 重派）：目标 = 已学习缺员 ∪ 本舱 mod 字节码需求命中的实证种子
        // （冷启动首舱根修；需求门控 = 常量池 UTF8 owner 名 + 成员名在同一类文件共现）。
        Set<String> demanded = demandedSeeds(bayLoader);
        Set<String> targets = new java.util.LinkedHashSet<>(LEARNED_GAPS);
        targets.addAll(demanded);
        if (!demanded.isEmpty()) {
            // 日志面用逗号拼接（NexusLogger 对 "[m" 开头片段有 ANSI 剥离副作用，集合 toString 的
            // "[modconfigspec…" 会被吃成 "odconfigspec…"）。
            String demandedText = String.join(",", demanded);
            NexusLogger.info("NSME-BRIDGE-SEED-DEMANDED: " + demandedText
                    + " (mod bytecode references the gap(s); predefined into this cabin"
                    + " without waiting for a first-run failure)");
        }
        if (targets.isEmpty()) {
            return 0;
        }
        int installed = 0;
        List<String> installedNames = new ArrayList<>();
        for (String bridgeId : targets.toArray(new String[0])) {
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
                    + " (learned gaps: " + LEARNED_GAPS + "; demanded seeds: "
                    + String.join(",", demanded) + ")");
        }
        return installed;
    }

    // ================= 消费点 2b：客户端 forge-like 生命周期入口 → 预注入（SA-7.6） =================

    /**
     * SA-7.6（SA-6.16 R6-16-3(b) 兑现）：客户端 forge-like 生命周期的预注入入口——
     * {@code EntrypointInvoker.invokeForgeClientLifecycle} 在 {@code ForgeKernel.loadModClient}
     * 之前调用。缺口根因：SA-5.3 的 {@link #predefineInto} 只挂在服务端
     * {@code NexusKernel.buildLoader}（批次建舱 define 时），ClientHarness 单舱 JVM 从不
     * 经过 buildLoader → 种子面全冷，FarmersDelight-1.21.1 客户端 defineList /
     * registerComponentType NSME 每轮冷启动必现。
     *
     * <p>语义与服务端消费点 2 对齐：① 跨 JVM 学习面恢复——{@code -Dnexus.home} 在位且本
     * JVM 尚未 arm 时经 {@link #init} 幂等恢复 {@code data/nsme_decisions.json}（服务端
     * boot 同调；属性缺席 / 文件缺席 = 零决策静默，仅种子面）；② {@link #predefineInto}
     * （已学习缺员 ∪ 本舱 mod 字节需求命中的实证种子；需求门控 / 真类优先 / 巢集群语义
     * 完全同服务端）。调用方必须保证先于任何舱内类解析（父链副本一旦入舱字典，影子
     * 静默失效——见 predefineInto 注释）。</p>
     *
     * <p>全量容错：任何失败只 warn，绝不阻断客户端生命周期（服务端 buildLoader 同口径）。
     * 返回实际预定义影子数（bay 为 null / 入口级失败 = 0）。</p>
     */
    public static int predefineIntoClientLifecycle(TranslationEngine.IsolatedLoaderApi bay,
            String fileName) {
        if (bay == null) {
            return 0;
        }
        String modLabel = fileName == null ? String.valueOf(bay.asClassLoader().getName()) : fileName;
        // ① 学习面恢复（幂等；-Dnexus.home 缺席 = 会话内模式，仅种子面）
        try {
            if (decisionsFile == null) {
                String home = System.getProperty("nexus.home");
                if (home != null && !home.isBlank()) {
                    init(Path.of(home));
                }
            }
        } catch (Throwable restoreFailure) {
            NexusLogger.warn("NsmeBridgeConsumption: client learning-surface restore skipped for "
                    + modLabel + ": " + restoreFailure.getClass().getSimpleName());
        }
        // ② 影子预定义（同服务端消费点 2：已学习缺员 ∪ 需求命中种子）
        int installed = 0;
        try {
            installed = predefineInto(bay);
        } catch (Throwable predefineFailure) {
            NexusLogger.warn("NSME bridge client predefine skipped for " + modLabel + ": "
                    + predefineFailure.getClass().getSimpleName());
        }
        NexusLogger.result("NSME-BRIDGE-CLIENT-PREDEFINE: file=" + modLabel
                + " installed=" + installed + " learned=" + LEARNED_GAPS
                + " bay=" + bay.asClassLoader().getName());
        return installed;
    }

    /**
     * R5-3（SA-5.3 重派）：本舱 mod 字节码需求命中的种子缺员集合。扫描舱的首个 URL
     * （mod jar；URLClassLoader 形态——NexusClassLoader 建舱序 jar 首位）全部 .class 条目的
     * 原始字节（不经 ASM 解析，常量池 UTF8 即 ASCII），仅当某类同时含缺员 owner internal 名
     * 与成员名才计为需求。非 URLClassLoader 舱（自检 SelfTestBay）/ 非 jar URL / 不可读 →
     * 空集（零注入零扰动）；扫描异常 warn 后按空集继续（绝不阻断建舱）。
     */
    static Set<String> demandedSeeds(ClassLoader bayLoader) {
        Set<String> demanded = new java.util.LinkedHashSet<>();
        if (!(bayLoader instanceof java.net.URLClassLoader urlLoader)) {
            return demanded;
        }
        java.net.URL[] urls = urlLoader.getURLs();
        if (urls.length == 0) {
            return demanded;
        }
        Path jar;
        try {
            jar = Path.of(urls[0].toURI());
        } catch (Throwable notAFileUrl) {
            return demanded;
        }
        if (!Files.isRegularFile(jar) || !jar.getFileName().toString().endsWith(".jar")) {
            return demanded;
        }
        try (java.util.jar.JarFile jf = new java.util.jar.JarFile(jar.toFile())) {
            java.util.Enumeration<java.util.jar.JarEntry> entries = jf.entries();
            while (entries.hasMoreElements() && demanded.size() < SEED_GAPS.size()) {
                java.util.jar.JarEntry entry = entries.nextElement();
                if (!entry.getName().endsWith(".class")) {
                    continue;
                }
                byte[] bytes;
                try (InputStream in = jf.getInputStream(entry)) {
                    bytes = in.readAllBytes();
                }
                for (String seed : SEED_GAPS) {
                    if (demanded.contains(seed)) {
                        continue;
                    }
                    GapDef def = GAP_DEFS.get(seed);
                    if (def != null && containsAscii(bytes, def.ownerInternal)
                            && containsAscii(bytes, def.memberName)) {
                        demanded.add(seed);
                    }
                }
            }
        } catch (Throwable scanFailure) {
            NexusLogger.warn("NsmeBridgeConsumption.demandedSeeds: scan failed for "
                + jar.getFileName() + " (no seeds predefined): " + scanFailure);
            demanded.clear();
        }
        return demanded;
    }

    /** 原始字节是否含 ASCII 字面量（常量池 UTF8 与 ASCII 同形；朴素匹配，仅作需求门控）。 */
    static boolean containsAscii(byte[] data, String ascii) {
        byte[] pattern = ascii.getBytes(StandardCharsets.US_ASCII);
        outer:
        for (int i = 0; i + pattern.length <= data.length; i++) {
            for (int j = 0; j < pattern.length; j++) {
                if (data[i + j] != pattern[j]) {
                    continue outer;
                }
            }
            return true;
        }
        return false;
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
        Map<String, byte[]> cluster = new LinkedHashMap<>();
        if (host != null && !host.equals(ownerInternal)) {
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
        }
        cluster.put(ownerInternal, ownerShadow);
        // R4-5（SA-4.5）签名闭包：父链类成员描述符引用簇内类（如 DeferredRegister
        // .createDataComponents(...) 返回 DataComponents）时必须同舱复制——否则 mod 解析
        // 该父链方法时两侧 DataComponents 为不同 Class（loader constraint violation，
        // FarmersDelight-1.21.1 舱 3 实证 LinkageError）。
        growSignatureClosure(cluster);
        if (cluster.size() == 1) {
            bay.defineGenerated(ownerInternal, ownerShadow); // 顶层类（Lazy 形态）
            return 0;
        }
        int copies = 0;
        for (String name : topologicallyByCluster(cluster)) {
            if (name.equals(ownerInternal)) {
                bay.defineGenerated(name, cluster.get(name));
            } else if (defineNestCopy(bay, name, cluster.get(name))) {
                copies++;
            }
        }
        if (copies > 0) {
            // R4-5：顶层 owner（无巢）经签名闭包亦可有副本（DeferredRegister 形态）——
            // 日志归属取簇首键（host 为 null 时不得解引用，R4-5 冒烟 NPE 实证）。
            String nestName = host != null ? host : cluster.keySet().iterator().next();
            NexusLogger.info("NsmeBridgeConsumption: nest cluster copied into bay: "
                    + copies + " class(es) of nest " + nestName.replace('/', '.')
                    + " (nest integrity/signature closure for "
                    + ownerInternal.replace('/', '.') + " shadow, superclass-first order)");
        }
        return copies;
    }

    /**
     * 签名闭包增长（不动点）：对簇内每个类的直接父类/接口，若其桩字节存在且任一成员描述符
     * 引用簇内类名（{@code L<name>;}），则把该父类/接口复制进簇；重复直至无增长。
     * 返回新增副本数。
     */
    private static int growSignatureClosure(Map<String, byte[]> cluster) {
        int added = 0;
        boolean progress = true;
        while (progress) {
            progress = false;
            for (String name : new ArrayList<>(cluster.keySet())) {
                byte[] bytes = cluster.get(name);
                List<String> parents = new ArrayList<>();
                String sup = superNameOf(bytes);
                if (sup != null) {
                    parents.add(sup);
                }
                parents.addAll(interfaceNamesOf(bytes));
                for (String parent : parents) {
                    if (parent == null || cluster.containsKey(parent)) {
                        continue;
                    }
                    byte[] parentBytes = readStub(parent);
                    if (parentBytes == null) {
                        continue;
                    }
                    if (memberDescriptorsReferenceAny(parentBytes, cluster.keySet())) {
                        cluster.put(parent, parentBytes);
                        added++;
                        progress = true;
                    }
                }
            }
            // 包内非公有访问闭包：簇内副本（如 DeferredRegister.register）调用/构造同包非公有
            // 成员（DeferredHolder.<init>(String,Supplier) 包私有）时，目标类必须同舱定义
            // ——跨加载器同名包即不同运行时包，访问即 IllegalAccessError（R4-5 舱 3 实证）。
            for (String name : new ArrayList<>(cluster.keySet())) {
                for (String target : packagePrivateAccessTargets(cluster.get(name))) {
                    if (cluster.containsKey(target)) {
                        continue;
                    }
                    byte[] targetBytes = readStub(target);
                    if (targetBytes != null) {
                        cluster.put(target, targetBytes);
                        added++;
                        progress = true;
                    }
                }
            }
        }
        return added;
    }

    /** 类成员描述符（方法/字段）是否引用任一给定 internal 名（{@code L<name>;} 形态）。 */
    static boolean memberDescriptorsReferenceAny(byte[] bytes, final Set<String> namesInternal) {
        try {
            boolean[] hit = {false};
            new ClassReader(bytes).accept(new ClassVisitor(Opcodes.ASM9, null) {
                @Override
                public MethodVisitor visitMethod(int access, String name, String desc,
                        String signature, String[] exceptions) {
                    if (desc != null && references(desc)) {
                        hit[0] = true;
                    }
                    return null;
                }

                @Override
                public org.objectweb.asm.FieldVisitor visitField(int access, String name,
                        String desc, String signature, Object value) {
                    if (desc != null && references(desc)) {
                        hit[0] = true;
                    }
                    return null;
                }

                private boolean references(String desc) {
                    for (String n : namesInternal) {
                        if (desc.contains("L" + n + ";")) {
                            return true;
                        }
                    }
                    return false;
                }
            }, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG);
            return hit[0];
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * 包内非公有访问目标类（internal；去重）：扫描类字节全部方法体内的成员访问指令
     * （INVOKEVIRTUAL/SPECIAL/STATIC/INTERFACE、GET/PUTFIELD），对与访问方同包的目标类读取
     * 其桩字节，仅当被访问成员在目标上非 public/非 protected（包私有）时计入——这些目标
     * 必须与访问方同舱定义，否则跨加载器同名包即不同运行时包 → IllegalAccessError。
     * 私有目标由巢完整性处理（NestHost/NestMembers 同舱）；不同包目标不计（包私有不可跨包）。
     */
    static Set<String> packagePrivateAccessTargets(byte[] bytes) {
        Set<String> out = new HashSet<>();
        try {
            String self = new ClassReader(bytes).getClassName();
            Map<String, Set<String>> refs = new LinkedHashMap<>();
            new ClassReader(bytes).accept(new ClassVisitor(Opcodes.ASM9, null) {
                @Override
                public MethodVisitor visitMethod(int access, String name, String desc,
                        String signature, String[] exceptions) {
                    return new MethodVisitor(Opcodes.ASM9) {
                        @Override
                        public void visitMethodInsn(int opcode, String owner, String mName,
                                String mDesc, boolean isInterface) {
                            note(owner, mName + mDesc);
                        }

                        @Override
                        public void visitFieldInsn(int opcode, String owner, String fName,
                                String fDesc) {
                            note(owner, fName + fDesc);
                        }

                        private void note(String owner, String member) {
                            if (owner != null && !owner.equals(self) && !owner.startsWith("[")) {
                                refs.computeIfAbsent(owner, k -> new HashSet<>()).add(member);
                            }
                        }
                    };
                }
            }, 0);
            String selfPkg = pkgOf(self);
            for (Map.Entry<String, Set<String>> e : refs.entrySet()) {
                String owner = e.getKey();
                if (!selfPkg.equals(pkgOf(owner)) || out.contains(owner)) {
                    continue;
                }
                byte[] target = readStub(owner);
                if (target != null && hasPackagePrivateMember(target, e.getValue())) {
                    out.add(owner);
                }
            }
        } catch (Throwable t) {
            // 防御：扫描失败 = 无目标
        }
        return out;
    }

    private static String pkgOf(String internal) {
        int slash = internal.lastIndexOf('/');
        return slash < 0 ? "" : internal.substring(0, slash);
    }

    /** 类字节是否声明了给定成员（name+desc）之一的包私有形态（非 public/protected）。 */
    static boolean hasPackagePrivateMember(byte[] bytes, final Set<String> members) {
        try {
            boolean[] hit = {false};
            new ClassReader(bytes).accept(new ClassVisitor(Opcodes.ASM9, null) {
                @Override
                public MethodVisitor visitMethod(int access, String name, String desc,
                        String signature, String[] exceptions) {
                    if ((access & (Opcodes.ACC_PUBLIC | Opcodes.ACC_PROTECTED)) == 0
                            && members.contains(name + desc)) {
                        hit[0] = true;
                    }
                    return null;
                }

                @Override
                public org.objectweb.asm.FieldVisitor visitField(int access, String name,
                        String desc, String signature, Object value) {
                    if ((access & (Opcodes.ACC_PUBLIC | Opcodes.ACC_PROTECTED)) == 0
                            && members.contains(name + desc)) {
                        hit[0] = true;
                    }
                    return null;
                }
            }, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG);
            return hit[0];
        } catch (Throwable t) {
            return false;
        }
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
        String bridgeId = def.bridgeId;
        boolean lazy = "forge-lazy-of".equals(bridgeId);
        boolean configure = "configspec-configure".equals(bridgeId);
        boolean defineList = "modconfigspec-definelist".equals(bridgeId);
        boolean componentType = "deferredregister-componenttype".equals(bridgeId);
        if (componentType
                && !stubChainHasMember(def.ownerInternal, "register", REGISTER_SUPPLIER_DESC)) {
            NexusLogger.warn("NsmeBridgeConsumption: stub chain of "
                    + def.ownerInternal.replace('/', '.')
                    + " lacks register(String,Supplier) (shadow delegate target);"
                    + " registerComponentType shadow refused (no fabricated construction)");
            return null;
        }
        if (configure && !pairResolvable()) {
            NexusLogger.warn("NsmeBridgeConsumption: commons-lang3 Pair unreachable"
                    + " in stub domain chain; configure shadow refused"
                    + " (no fabricated container)");
            return null;
        }
        // R4-5：defineList 影子委托桩自身 define(String,Object)（values 记账 +
        // ConfigValue 构造的真实路径）；委托目标缺失即拒装（绝不臆造容器）。
        if (defineList && !stubHasMember(stubBytes, "define", DEFINE_OBJECT_DESC)) {
            NexusLogger.warn("NsmeBridgeConsumption: stub "
                    + def.ownerInternal.replace('/', '.')
                    + " lacks define(String,Object) (shadow delegate target);"
                    + " defineList shadow refused (no fabricated construction)");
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

    /** 桩字节是否已含指定成员（name + desc 精确；SKIP_CODE 扫描）。 */
    static boolean stubHasMember(byte[] stubBytes, String memberName, String memberDesc) {
        try {
            boolean[] found = {false};
            new ClassReader(stubBytes).accept(new ClassVisitor(Opcodes.ASM9, null) {
                @Override
                public MethodVisitor visitMethod(int access, String name, String desc,
                        String signature, String[] exceptions) {
                    if (memberName.equals(name) && memberDesc.equals(desc)) {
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

    /** 桩字节是否已含缺员成员（name + desc 精确；SKIP_CODE 扫描）。 */
    private static boolean stubHasMember(byte[] stubBytes, GapDef def) {
        return stubHasMember(stubBytes, def.memberName, def.memberDesc);
    }

    /**
     * 桩链（owner → 父类，≤8 级）是否声明指定成员（自身声明面；SKIP_CODE 扫描）。影子委托
     * 目标在父类桩上时使用（如 DataComponents → DeferredRegister.register）。
     */
    static boolean stubChainHasMember(String ownerInternal, String memberName, String memberDesc) {
        String current = ownerInternal;
        for (int depth = 0; current != null && depth < 8; depth++) {
            byte[] bytes = readStub(current);
            if (bytes == null) {
                return false;
            }
            if (stubHasMember(bytes, memberName, memberDesc)) {
                return true;
            }
            current = superNameOf(bytes);
        }
        return false;
    }

    // ================= R4-5：registerComponentType 行为实现（影子委托的桩域静态面） =================

    /**
     * registerComponentType 的惰性值源（真实 NeoForge 语义：DeferredHolder 惰性求值
     * {@code builder.apply(DataComponentType.builder()).build()}）：首次 get() 才构造——
     * UnaryOperator 施加于桩 DataComponentType.Builder；施加结果为 Builder 则 build()，
     * 已是 DataComponentType 则原样返回；operator 为 null/抛出/形态异常 → 退回
     * 未施加的 Builder.build()（warn 落盘，no-throw）。
     *
     * @param name    组件名（日志归属）
     * @param builder mod 侧 Builder 装配函数（可为 null）
     * @return 惰性 Supplier（交桩 DeferredRegister.register(String,Supplier) 持有）
     */
    @SuppressWarnings({"rawtypes", "unchecked"})
    public static java.util.function.Supplier<?> componentTypeSupplier(String name,
            java.util.function.UnaryOperator builder) {
        return () -> {
            Object b;
            try {
                b = Class.forName("net.minecraft.core.component.DataComponentType", false,
                        Thread.currentThread().getContextClassLoader())
                        .getMethod("builder").invoke(null);
            } catch (Throwable builderFailure) {
                NexusLogger.warn("NsmeBridgeConsumption.componentTypeSupplier: builder resolution failed for "
                        + name + " (" + builderFailure.getClass().getSimpleName() + ")");
                return null;
            }
            Class<?> builderClass = dataComponentBuilderClass(); // 桩 Builder 为独立顶层类（$ 命名），按名解析
            Object applied = b;
            if (builder != null) {
                try {
                    applied = builder.apply(b);
                } catch (Throwable operatorFailure) {
                    NexusLogger.warn("NsmeBridgeConsumption.componentTypeSupplier: operator threw for "
                            + name + " (" + operatorFailure.getClass().getSimpleName()
                            + "); using unapplied builder");
                    applied = b;
                }
            }
            Object target = applied != null ? applied : b;
            try {
                if (target != null && "net.minecraft.core.component.DataComponentType"
                        .equals(target.getClass().getName())) {
                    return target;
                }
                if (builderClass != null && builderClass.isInstance(target)) {
                    return builderClass.getMethod("build").invoke(target);
                }
            } catch (Throwable buildFailure) {
                NexusLogger.warn("NsmeBridgeConsumption.componentTypeSupplier: build() failed for "
                        + name + " (" + buildFailure.getClass().getSimpleName() + ")");
            }
            return null;
        };
    }

    /** 桩 DataComponentType$Builder 类（独立顶层类文件，$ 命名——源码不可嵌套引用；按名解析）。 */
    private static Class<?> dataComponentBuilderClass() {
        try {
            return Class.forName("net.minecraft.core.component.DataComponentType$Builder", false,
                    stubDomainLoader());
        } catch (Throwable unreachable) {
            return null;
        }
    }

    /**
     * R4-5 桩签名修正规格（第四族；形态同 {@link #modConfigDefineListSpec()}）：
     * [stubOwner, methodName, missingRealDesc, bridgeObjectDesc]。missingRealDesc = 应在内核桩
     * DeferredRegister.DataComponents 补的真实成员
     * {@code <T> DeferredHolder<DataComponentType<?>, DataComponentType<T>> registerComponentType(
     * String, UnaryOperator<DataComponentType.Builder<T>>)} 的擦除形态。
     */
    public static List<String> deferredRegisterComponentTypeSpec() {
        List<String> spec = new ArrayList<>();
        spec.add(DATA_COMPONENTS_OWNER);
        spec.add("registerComponentType");
        spec.add(REGISTER_COMPONENT_TYPE_DESC);
        spec.add("(Ljava/lang/String;Ljava/util/function/UnaryOperator;)Ljava/util/function/Supplier;");
        return spec;
    }

    // ================= R4-5：defineList 行为实现（影子委托的桩域静态面） =================

    /**
     * defineList 有效默认值（真实 NeoForge Builder.defineList 语义的桩域行为实现）：
     * supplier 惰性提供默认列表（真实 API 以 supplier 为默认源），元素经 validator
     * 逐个校验——任一非法元素则整源弃用；回退 defaultValue（同样校验，仍含非法元素则
     * 剔除非法元素）；两者皆不可得 → 空列表（列表配置的 ABSENT 语义，warn 落盘）。
     * 返回防御性副本（mod 侧改动不污染 spec 记账）。supplier/validator 抛出均降级，
     * 绝不向调用点扩散（no-throw；影子方法位于 mod 构造链首行）。
     *
     * @param builder     影子 Builder 实例（任意加载器；仅用于日志归属）
     * @param path        配置路径（Builder 当前 push 栈上下文由此处的 define 施加）
     * @param defaultValue mod 侧字面默认列表（可为 null）
     * @param supplier    mod 侧惰性默认源（可为 null）
     * @param validator   元素校验器（可为 null = 不校验）
     * @return 有效默认列表（非 null；防御性副本）
     */
    public static List<?> defineListDefault(Object builder, String path, List<?> defaultValue,
            java.util.function.Supplier<?> supplier, java.util.function.Predicate<?> validator) {
        List<?> supplied = null;
        if (supplier != null) {
            try {
                Object got = supplier.get();
                if (got instanceof List<?> list) {
                    supplied = list;
                }
            } catch (Throwable supplierFailure) {
                NexusLogger.warn("NsmeBridgeConsumption.defineListDefault: supplier threw for "
                    + path + " (" + supplierFailure.getClass().getSimpleName()
                    + "); falling back to defaultValue");
            }
        }
        String source;
        List<?> effective;
        if (supplied != null && allValid(supplied, validator)) {
            effective = supplied;
            source = "supplier";
        } else if (defaultValue != null && allValid(defaultValue, validator)) {
            effective = defaultValue;
            source = "default";
        } else if (defaultValue != null) {
            effective = filterValid(defaultValue, validator);
            source = "default-filtered";
        } else {
            effective = java.util.Collections.emptyList();
            source = "empty";
        }
        List<Object> copy = new ArrayList<>(effective);
        NexusLogger.info("NSME-BRIDGE-DEFINE-LIST: path=" + path + " source=" + source
                + " size=" + copy.size() + " builder="
                + (builder == null ? "null" : builder.getClass().getName()));
        return copy;
    }

    /** 全部元素通过校验（validator 为 null = 恒真；元素校验抛出 = 非法）。 */
    @SuppressWarnings({"rawtypes", "unchecked"})
    private static boolean allValid(List<?> list, java.util.function.Predicate validator) {
        if (validator == null) {
            return true;
        }
        for (Object e : list) {
            try {
                if (!validator.test(e)) {
                    return false;
                }
            } catch (Throwable invalid) {
                return false;
            }
        }
        return true;
    }

    /** 剔除非法元素（校验抛出亦剔除；warn 落盘）。 */
    @SuppressWarnings({"rawtypes", "unchecked"})
    private static List<?> filterValid(List<?> list, java.util.function.Predicate validator) {
        List<Object> kept = new ArrayList<>();
        int dropped = 0;
        for (Object e : list) {
            boolean ok = true;
            try {
                ok = validator == null || validator.test(e);
            } catch (Throwable invalid) {
                ok = false;
            }
            if (ok) {
                kept.add(e);
            } else {
                dropped++;
            }
        }
        NexusLogger.warn("NsmeBridgeConsumption.defineListDefault: " + dropped
                + " invalid default element(s) dropped (validator)");
        return kept;
    }

    /**
     * R4-5 桩签名修正规格（桩 owner/主代理消费；形态与 R4-2 两桥 stubSignatureSpec 一致）：
     * [stubOwner, methodName, missingRealDesc, bridgeObjectDesc]。
     * missingRealDesc = 应在内核桩 ModConfigSpec.Builder 补的真实泛型成员
     * {@code <T> ConfigValue<List<T>> defineList(String, List<T>, Supplier<List<T>>, Predicate<Object>)}
     * 的擦除形态；桥影子在此之前按本规格注入舱（真类优先：桩落地后影子自动让位）。
     */
    public static List<String> modConfigDefineListSpec() {
        List<String> spec = new ArrayList<>();
        spec.add(MODCONFIG_BUILDER_OWNER);
        spec.add("defineList");
        spec.add(DEFINE_LIST_DESC);
        spec.add("(Ljava/lang/Object;Ljava/lang/String;Ljava/util/List;"
                + "Ljava/util/function/Supplier;Ljava/util/function/Predicate;)Ljava/util/List;");
        return spec;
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
        } else if ("deferredregister-componenttype".equals(def.bridgeId)) {
            // R4-5：public DeferredHolder registerComponentType(String, UnaryOperator) —
            // BehaviorProbe 观测平价 → componentTypeSupplier 惰性（builder → UnaryOperator →
            // build）→ 委托父类桩 register(String,Supplier)（登记 + DeferredHolder 真实构造）。
            MethodVisitor mv = writer.visitMethod(Opcodes.ACC_PUBLIC,
                    def.memberName, def.memberDesc, null, null);
            mv.visitCode();
            mv.visitLdcInsn(DATA_COMPONENTS_OWNER + ".registerComponentType");
            mv.visitLdcInsn("registerComponentType(String,UnaryOperator)");
            mv.visitMethodInsn(Opcodes.INVOKESTATIC, "nexus/runtime/BehaviorProbe",
                    "record", "(Ljava/lang/String;Ljava/lang/String;)V", false);
            mv.visitVarInsn(Opcodes.ALOAD, 1);
            mv.visitVarInsn(Opcodes.ALOAD, 2);
            mv.visitMethodInsn(Opcodes.INVOKESTATIC, "nexus/translate/nsme/NsmeBridgeConsumption",
                    "componentTypeSupplier",
                    "(Ljava/lang/String;Ljava/util/function/UnaryOperator;)Ljava/util/function/Supplier;",
                    false);
            mv.visitVarInsn(Opcodes.ASTORE, 3);
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitVarInsn(Opcodes.ALOAD, 1);
            mv.visitVarInsn(Opcodes.ALOAD, 3);
            mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL,
                    "net/neoforged/neoforge/registries/DeferredRegister", "register",
                    REGISTER_SUPPLIER_DESC, false);
            mv.visitInsn(Opcodes.ARETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
        } else if ("modconfigspec-definelist".equals(def.bridgeId)) {
            // R4-5：public ConfigValue defineList(String, List, Supplier, Predicate) —
            // BehaviorProbe 观测平价 → defineListDefault 有效默认值（静态面）→ 委托
            // this.define(path, effective)（桩自身记账 + ConfigValue 构造；真实签名返回
            // ConfigValue 与 define 擦除返回型一致，无需 checkcast）。
            MethodVisitor mv = writer.visitMethod(Opcodes.ACC_PUBLIC,
                    def.memberName, def.memberDesc, null, null);
            mv.visitCode();
            mv.visitLdcInsn(MODCONFIG_BUILDER_OWNER + ".defineList");
            mv.visitLdcInsn("defineList(String,List,Supplier,Predicate)");
            mv.visitMethodInsn(Opcodes.INVOKESTATIC, "nexus/runtime/BehaviorProbe",
                    "record", "(Ljava/lang/String;Ljava/lang/String;)V", false);
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitVarInsn(Opcodes.ALOAD, 1);
            mv.visitVarInsn(Opcodes.ALOAD, 2);
            mv.visitVarInsn(Opcodes.ALOAD, 3);
            mv.visitVarInsn(Opcodes.ALOAD, 4);
            mv.visitMethodInsn(Opcodes.INVOKESTATIC, "nexus/translate/nsme/NsmeBridgeConsumption",
                    "defineListDefault",
                    "(Ljava/lang/Object;Ljava/lang/String;Ljava/util/List;"
                            + "Ljava/util/function/Supplier;Ljava/util/function/Predicate;)"
                            + "Ljava/util/List;",
                    false);
            mv.visitVarInsn(Opcodes.ASTORE, 5);
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitVarInsn(Opcodes.ALOAD, 1);
            mv.visitVarInsn(Opcodes.ALOAD, 5);
            mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, def.ownerInternal, "define",
                    DEFINE_OBJECT_DESC, false);
            mv.visitInsn(Opcodes.ARETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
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

    /** 自检：桥注册（dispatch 三族解析/负例）+ 学习解析（真实正例多形态）+ 影子生成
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
        // R4-5（SA-4.5）：FarmersDelight-1.21.1 真实诊断（ForgeKernel.loadMod 口径：
        // shortCause 全文 + [FORGE] 行）→ modconfigspec-definelist 学习；截断形态（shortCause
        // 截 240 字 → 首个开引号无闭引号）→ parseWellFormed 提取后文完整签名仍学习；
        // 负例（同名单参重载）不学习。
        String fdNsme = "java.lang.NoSuchMethodError: 'net.neoforged.neoforge.common."
                + "ModConfigSpec$ConfigValue net.neoforged.neoforge.common.ModConfigSpec$Builder"
                + ".defineList(java.lang.String, java.util.List, java.util.function.Supplier,"
                + " java.util.function.Predicate)'";
        String fdDiag = "load failed at CONSTRUCT [LINKAGE_MEMBER_MISSING]: all 1 injectable"
                + " constructor(s) threw; first failure: " + fdNsme + " | [FORGE] mod=farmersdelight"
                + " stage=CONSTRUCT verdict=LINKAGE_MEMBER_MISSING class=vectorwing.farmersdelight"
                + ".FarmersDelight cause=" + fdNsme + " at vectorwing.farmersdelight.common."
                + "Configuration.<clinit>(Configuration.java:66) | ; ctor=#1(IEventBus,ModContainer)";
        // 截断形态模拟：仅首个 NSME（shortCause 段）的闭括号+闭引号被截掉（240 字上限对
        // 更长签名即触发——defineList 四参形态 239 字恰在临界）；后文 diagnosticOf 全链 /
        // [FORGE] cause 段仍保留完整签名（生产形态）。
        int fdCut = fdDiag.indexOf(fdNsme);
        String fdTruncated = fdDiag.substring(0, fdCut)
                + fdNsme.substring(0, fdNsme.length() - 2) + "..."
                + fdDiag.substring(fdCut + fdNsme.length());
        boolean defineListDispatch = "modconfigspec-definelist".equals(resolvePredefinableGap(fdDiag))
                && "modconfigspec-definelist".equals(resolvePredefinableGap(fdTruncated))
                && DEFINE_LIST_DESC.equals(NsmeTopPatternResolver.parseWellFormed(fdTruncated).desc)
                && resolvePredefinableGap("java.lang.NoSuchMethodError: 'java.lang.Object net."
                        + "neoforged.neoforge.common.ModConfigSpec$Builder.defineList("
                        + "java.lang.String)'") == null;
        // R4-5：defineListDefault 行为面（supplier 优先 → validator 整源否决 → default 回退
        // → 非法元素剔除；null supplier/全 null 降级；防御性副本）。
        boolean defineListBehavior = false;
        String defineListBehaviorNote;
        try {
            // 校验器：放行 a/x，否决 bad/y。
            java.util.function.Predicate<Object> validator = e -> !"bad".equals(e) && !"y".equals(e);
            List<?> a = defineListDefault(null, "p", List.of("a", "bad"),
                    (java.util.function.Supplier<List<?>>) () -> List.of("x", "y"), validator);
            List<?> b = defineListDefault(null, "p", List.of("a", "bad"),
                    (java.util.function.Supplier<List<?>>) () -> List.of("x"), validator);
            List<?> c = defineListDefault(null, "p", null, null, validator);
            List<?> d = defineListDefault(null, "p", List.of("a"),
                    () -> { throw new IllegalStateException("boom"); }, null);
            a.clear(); // 返回值为防御性副本：清空不影响后续同参结果
            List<?> a2 = defineListDefault(null, "p", List.of("a", "bad"),
                    (java.util.function.Supplier<List<?>>) () -> List.of("x", "y"), validator);
            defineListBehavior = a2.equals(List.of("a")) && b.equals(List.of("x"))
                    && c.isEmpty() && d.equals(List.of("a"));
            defineListBehaviorNote = defineListBehavior
                    ? "exercised (supplier/default/filtered/empty/defensive-copy)"
                    : "failed (a=" + a2 + " b=" + b + " c=" + c + " d=" + d + ")";
        } catch (Throwable t) {
            defineListBehaviorNote = "failed (" + t + ")";
        }
        // R4-5：defineList 影子生成 + 舱内行为实证（predefineInto 整巢同舱 → 影子
        // Builder.defineList 反射调用 → 委托桩 define → ConfigValue.get()）。桩已根修
        // （含 defineList）时重复成员守卫拒装 / 真类优先跳过均为正确形态。
        boolean defineListShadowOk = true;
        String defineListShadowNote = "skipped (stub bytes unreachable)";
        GapDef dlDef = GAP_DEFS.get("modconfigspec-definelist");
        byte[] dlStub = readStub(dlDef.ownerInternal);
        if (dlStub != null) {
            if (stubHasMember(dlStub, dlDef)) {
                defineListShadowOk = generateShadow(dlDef, dlStub,
                        NsmeBridgeConsumption.class.getClassLoader()) == null;
                defineListShadowNote = defineListShadowOk
                        ? "exercised (duplicate-member guard: stub already has defineList)"
                        : "failed (guard should refuse stub with real defineList)";
            } else {
                byte[] shadow = generateShadow(dlDef, dlStub,
                        NsmeBridgeConsumption.class.getClassLoader());
                boolean generated = shadow != null && stubHasMember(shadow, dlDef)
                        && stubHasMember(shadow, "define", DEFINE_OBJECT_DESC);
                defineListShadowOk = generated;
                defineListShadowNote = generated ? "exercised (defineList shadow generated)"
                        : "failed (shadow generation)";
                if (generated) {
                    Set<String> liveSnapshot = new HashSet<>(LEARNED_GAPS);
                    try {
                        LEARNED_GAPS.clear();
                        LEARNED_GAPS.add("modconfigspec-definelist");
                        SelfTestBay bay = new SelfTestBay();
                        int installed = predefineInto(bay);
                        if (installed == 1) {
                            Class<?> builderClass = Class.forName(MODCONFIG_BUILDER_OWNER, true,
                                    bay.asClassLoader());
                            Object builder = builderClass.getDeclaredConstructor().newInstance();
                            java.util.function.Supplier<List<String>> supplied =
                                    () -> List.of("x", "y");
                            java.util.function.Predicate<Object> validator =
                                    e -> !"bad".equals(e) && !"y".equals(e);
                            Object cv = builderClass.getMethod("defineList", String.class, List.class,
                                    java.util.function.Supplier.class, java.util.function.Predicate.class)
                                    .invoke(builder, "r45.probe", List.of("a", "bad"),
                                            supplied, validator);
                            Object got = cv.getClass().getMethod("get").invoke(cv);
                            boolean valueOk = got instanceof List && ((List<?>) got).equals(List.of("a"));
                            defineListShadowOk = valueOk;
                            defineListShadowNote = valueOk
                                    ? "exercised (bay shadow defineList -> validator fallback"
                                            + " default-filtered -> ConfigValue.get())"
                                    : "failed (ConfigValue.get()=" + got + ")";
                        } else {
                            defineListShadowOk = memberResolvable(dlDef); // 真类优先：桩已含真成员
                            defineListShadowNote = defineListShadowOk
                                    ? "exercised (real stub member covers gap; shadow skipped)"
                                    : "failed (predefine installed=" + installed + ")";
                        }
                    } catch (Throwable t) {
                        defineListShadowOk = false;
                        defineListShadowNote = "failed (" + t + ")";
                    } finally {
                        LEARNED_GAPS.clear();
                        LEARNED_GAPS.addAll(liveSnapshot); // 零污染退场
                    }
                }
            }
        }
        // R4-5：第四族 deferredregister-componenttype（defineList 消解后的同链下一缺口，
        // 纯净 JVM 同 JVM 复跑实证）——学习解析 + 影子生成 + 舱内行为（影子
        // registerComponentType → 父类桩 register(String,Supplier) → DeferredHolder.get()
        // 惰性 builder→operator→build → DataComponentType）。桩已根修时守卫拒装为正确形态。
        String dcNsme = "java.lang.NoSuchMethodError: 'net.neoforged.neoforge.registries.DeferredHolder "
                + "net.neoforged.neoforge.registries.DeferredRegister$DataComponents.registerComponentType("
                + "java.lang.String, java.util.function.UnaryOperator)'";
        boolean componentTypeDispatch = "deferredregister-componenttype".equals(
                resolvePredefinableGap(dcNsme))
                && resolvePredefinableGap("java.lang.NoSuchMethodError: 'java.lang.Object net.neoforged."
                        + "neoforge.registries.DeferredRegister$DataComponents.registerComponentType("
                        + "java.lang.String, java.util.function.Function)'") == null;
        boolean componentTypeShadowOk = true;
        String componentTypeShadowNote = "skipped (stub bytes unreachable)";
        GapDef ctDef = GAP_DEFS.get("deferredregister-componenttype");
        byte[] ctStub = readStub(ctDef.ownerInternal);
        if (ctStub != null) {
            if (stubHasMember(ctStub, ctDef)) {
                componentTypeShadowOk = generateShadow(ctDef, ctStub,
                        NsmeBridgeConsumption.class.getClassLoader()) == null;
                componentTypeShadowNote = componentTypeShadowOk
                        ? "exercised (duplicate-member guard: stub already has registerComponentType)"
                        : "failed (guard should refuse stub with real registerComponentType)";
            } else {
                byte[] shadow = generateShadow(ctDef, ctStub,
                        NsmeBridgeConsumption.class.getClassLoader());
                boolean generated = shadow != null && stubHasMember(shadow, ctDef);
                componentTypeShadowOk = generated;
                componentTypeShadowNote = generated ? "exercised (registerComponentType shadow generated)"
                        : "failed (shadow generation)";
                if (generated) {
                    Set<String> liveSnapshot = new HashSet<>(LEARNED_GAPS);
                    try {
                        LEARNED_GAPS.clear();
                        LEARNED_GAPS.add("deferredregister-componenttype");
                        SelfTestBay bay = new SelfTestBay();
                        int installed = predefineInto(bay);
                        if (installed == 1) {
                            Class<?> dcClass = Class.forName(DATA_COMPONENTS_OWNER, true,
                                    bay.asClassLoader());
                            Object dc = dcClass.getDeclaredConstructor().newInstance();
                            Object holder = dcClass.getMethod("registerComponentType", String.class,
                                    java.util.function.UnaryOperator.class)
                                    .invoke(dc, "r45.probe", (java.util.function.UnaryOperator<Object>) b -> b);
                            // 结构契约：返回桩 DeferredHolder（惰性 Supplier 持有）。值面：
                            // MC 桩 DataComponentType.builder() 为 null 桩（auto-generated，
                            // ctors=0）→ get() 为 null 属桩域既定语义（REQUESTS 根修项）；
                            // 桩根修后同一断言自然升级为 DataComponentType 实例。
                            // V9.7 R4：按 Class 名判定（内核域不得编译期引用可下沉的
                            // DeferredHolder——split-kernel-api 硬冲突审计，Holder 泛型面 MC 引用）
                            boolean holderOk = holder != null && "net.neoforged.neoforge.registries.DeferredHolder"
                                    .equals(holder.getClass().getName());
                            Object value = holder.getClass().getMethod("get").invoke(holder);
                            boolean valueOk = value != null && "net.minecraft.core.component.DataComponentType"
                                    .equals(value.getClass().getName());
                            componentTypeShadowOk = holderOk && (valueOk || value == null);
                            componentTypeShadowNote = componentTypeShadowOk
                                    ? (valueOk ? "exercised (bay shadow registerComponentType ->"
                                            + " DeferredHolder.get() -> DataComponentType)"
                                              : "exercised (bay shadow registerComponentType ->"
                                            + " DeferredHolder with lazy supplier; value=null because MC"
                                            + " stub DataComponentType.builder() is a null stub — REQUESTS)")
                                    : "failed (holder=" + holder + " get()=" + value + ")";
                        } else {
                            componentTypeShadowOk = memberResolvable(ctDef); // 真类优先：桩已含真成员
                            componentTypeShadowNote = componentTypeShadowOk
                                    ? "exercised (real stub member covers gap; shadow skipped)"
                                    : "failed (predefine installed=" + installed + ")";
                        }
                    } catch (Throwable t) {
                        componentTypeShadowOk = false;
                        componentTypeShadowNote = "failed (" + t + ")";
                    } finally {
                        LEARNED_GAPS.clear();
                        LEARNED_GAPS.addAll(liveSnapshot); // 零污染退场
                    }
                }
            }
        }
        // R5-3（SA-5.3 重派）：种子需求门控——非 URL 舱（SelfTestBay）零需求；真实
        // FarmersDelight-1.21.1 jar 舱（纯 URLClassLoader，与舱类型无关）→ defineList +
        // registerComponentType 两种子均命中；无引用 jar（gson）→ 空（零注入零扰动）。
        boolean seedGateOk = demandedSeeds(new SelfTestBay()).isEmpty();
        String seedGateNote = "exercised (non-URL bay -> no demand)";
        Path fdJar = Path.of("data/component_pool/FarmersDelight-1.21.1-1.3.4.jar");
        if (Files.isRegularFile(fdJar)) {
            try (java.net.URLClassLoader fdBay = new java.net.URLClassLoader(
                    new java.net.URL[] {fdJar.toUri().toURL()},
                    NsmeBridgeConsumption.class.getClassLoader())) {
                Set<String> hit = demandedSeeds(fdBay);
                boolean negative;
                Path gson = Path.of("lib/gson.jar");
                try (java.net.URLClassLoader gsonBay = Files.isRegularFile(gson)
                        ? new java.net.URLClassLoader(new java.net.URL[] {gson.toUri().toURL()},
                                NsmeBridgeConsumption.class.getClassLoader()) : null) {
                    negative = gsonBay == null || demandedSeeds(gsonBay).isEmpty();
                }
                seedGateOk = hit.contains("modconfigspec-definelist")
                        && hit.contains("deferredregister-componenttype") && negative;
                seedGateNote = seedGateOk
                        ? "exercised (FD jar -> " + hit + "; gson jar -> none)"
                        : "failed (FD jar -> " + hit + ", negative=" + negative + ")";
            } catch (Throwable t) {
                seedGateOk = false;
                seedGateNote = "failed (" + t + ")";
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
                && generationOk && persistenceOk && defineListDispatch && defineListBehavior
                && defineListShadowOk && componentTypeDispatch && componentTypeShadowOk
                && seedGateOk
                ? "PASS" : "FAIL")
                + " (dispatch=" + dispatchOk
                + " registered=" + registered + " generation=" + generationOk
                + " persistence=" + persistenceOk
                + " defineListDispatch=" + defineListDispatch
                + " defineListBehavior=" + defineListBehavior
                + " defineListShadow=" + defineListShadowOk
                + " seedGate=" + seedGateOk
                + "; " + generationNote + "; " + persistenceNote
                + " componentTypeDispatch=" + componentTypeDispatch
                + " componentTypeShadow=" + componentTypeShadowOk
                + "; " + defineListBehaviorNote + "; " + defineListShadowNote
                + "; " + componentTypeShadowNote + "; " + seedGateNote
                + "; learned=" + LEARNED_GAPS + ")";
    }

    /** 自检用最小隔离舱（父 = 桩域链；defineGenerated 即定义——generated 优先语义的
     * 最小同构；生产舱为 NexusClassLoader）。 */
    private static final class SelfTestBay extends ClassLoader
            implements TranslationEngine.IsolatedLoaderApi {
        SelfTestBay() {
            super(NsmeBridgeConsumption.class.getClassLoader());
        }

        @Override
        public ClassLoader asClassLoader() {
            return this;
        }

        @Override
        public void defineGenerated(String internalName, byte[] bytes) {
            String binary = internalName.replace('/', '.');
            if (findLoadedClass(binary) != null) {
                return;
            }
            defineClass(binary, bytes, 0, bytes.length);
        }
    }

    private NsmeBridgeConsumption() {
    }
}
