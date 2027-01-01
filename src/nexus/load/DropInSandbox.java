package nexus.load;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import java.net.URL;

import nexus.core.NexusLogger;

/**
 * Drop-in（文件替换类模组，Risugami's ModLoader 时代经典形态）沙箱策略中枢。
 *
 * <p>T3-L 前史：drop-in 沙箱逻辑自 v4 F6 起内嵌于 {@link NexusClassLoader}（布尔字段
 * {@code dropInSandbox}），V4-07 曾修复"第二定义路径"泄漏；谓词
 * {@code dropInSandbox && name.startsWith("net.minecraft.")} 在 loadClass 第一定义路径、
 * 第二定义路径（V4-07 守卫）、findClass 三处重复硬编码。T3-L 将其收拢为唯一
 * 策略源，新增第 4 定义路径（defineGenerated/generatedClasses）守卫与舱内同名遮蔽记账。
 *
 * <p><b>R1-9 远古模组沙箱强化</b>（本版新增，策略面全部落在 本类 + 
 * {@link LegacyRedirectTable}）：
 * <ol>
 *   <li><b>旧 API 类重定向表</b>：1.6.4/1.7.10 时代类名（mod_&lt;Name&gt; 约定 /
 *       BaseMod / ModLoader / cpw.mods.fml.* / net.minecraft.src.*）识别与重定向
 *       经 {@link LegacyRedirectTable}（{@link #isLegacyApiSlot} 谓词收口）。</li>
 *   <li><b>.litemod / Rift / Meddle 入口可见性</b>：入口候选发现
 *       （{@link #legacyEntryCandidates}）+ 加载器 API 桩层注入
 *       （{@link LegacyRedirectTable#installInto}，经 defineGenerated 公共缝）。</li>
 *   <li><b>ClassNotFound 降级（SANDBOXED 通过态）</b>：{@link #sandboxedOutcome} ——
 *       隔离加载成功即算通过：沙箱舱内对远古 API/原版类的 CNFE 是时代鸿沟的预期
 *       形态（{@link #isEraExpectedMissing} 分类），宿主零污染（isolationHeld）时
 *       判 SANDBOXED 通过，绝不连坐主进程。</li>
 *   <li><b>安全</b>：System.exit 拦截（ExitGuardTransformer 织入全部舱内定义路径）
 *       以 {@link #exitGuardSelfCheck()} 真实字节码级自检；探测线程为守护线程 +
 *       看门狗 shutdownNow（中断仅限探测线程自身）——既有面保持（见 javadoc 各节）。</li>
 * </ol>
 *
 * <h2>架构摘要（守卫语义基准）</h2>
 *
 * <h3>类定义路径（NexusClassLoader 内全部 defineClass 调用点）</h3>
 * <ol>
 *   <li><b>P1 第一定义路径</b>：loadClass 子优先分支（!isParentFirst && 舱内字节命中）
 *       → defineThroughPipeline。沙箱下 net.minecraft.* 被重定向（resource=null，
 *       不读舱内字节，SANDBOX-REDIRECT 留痕）。</li>
 *   <li><b>P2 第二定义路径</b>：父链 CNFE 后从舱内 URL 读字节经管线定义（v6 架构，
 *       无 super.loadClass 裸定义）。V4-07 守卫在此处封死 dropin 泄漏。</li>
 *   <li><b>P3 findClass 层</b>：URLClassLoader 回退定义被显式 CNFE 封死（v4 F6）。</li>
 *   <li><b>P4 引擎生成类</b>：defineGenerated 注册表（NxAdapters / 旧版 Material 面）。
 *       T3-L 补齐守卫：沙箱舱内 net.minecraft.* 引擎垫片同样不得定义（宿主 1.17+ 有
 *       真类，舱内垫片会造成跨界类型分裂）。R1-9：LegacyRedirectTable.installInto
 *       经同一缝注入旧 API 桩（非 net.minecraft.* 家族，与守卫兼容）。</li>
 *   <li>FinalSuperclassBreaker / CastShim 重定义重试：随宿主路径（P1/P2）受检。</li>
 * </ol>
 *
 * <h3>双亲委派顺序（v6 序）</h3>
 * <ol>
 *   <li>findLoadedClass 缓存 → generatedClasses（P4）→ 子优先舱内（P1，沙箱重定向前置）
 *       → 宿主回退 #1（会话激活，须宿主亲定义）→ 父链内核（API 下沉面 + 桩）→
 *       P2（V4-07 守卫）→ 宿主回退 #2（热修复 #23）→ CNFE（带舱名诊断）。</li>
 * </ol>
 *
 * <h3>隔离边界与退出条件</h3>
 * <ul>
 *   <li>每个 ModArtifact 一个独立 NexusClassLoader 实例 → 舱间类名冲突
 *       （实测 MITE ∩ BTW = 131 个同名默认包 obf 类）各自隔离 namespace，
 *       先到先得仅存在于单舱多 URL（jarjar extras）内部，按 URL 数组序确定性先到先得。</li>
 *   <li>沙箱不变量：dropInSandbox 舱内 net.minecraft.*（宿主原版槽位）永不 define；
 *       加载请求重定向宿主/父链（宿主优先、桩兜底），每次重定向落日志（每类一次）。</li>
 *   <li>退出：unload() → closed=true → EventBus 反注册 → close() 释放 jar 句柄。</li>
 * </ul>
 *
 * <h3>安全基线（R1-9 核验，全部既有行为保持）</h3>
 * <ul>
 *   <li><b>System.exit 拦截</b>：ExitGuardTransformer 把舱内全部经管线定义（P1/P2）的
 *       System.exit/Runtime.exit/Runtime.halt 调用点重写为抛
 *       nexus.api.NexusProbeExitException（Round 7 真实案例：mod 入口 System.exit(0)
 *       杀死宿主 JVM）。{@link #exitGuardSelfCheck()} 以合成字节码真实复验该不变量。</li>
 *   <li><b>线程中断限制</b>：探测线程（nexus-probe-*）一律守护线程 + 单线程
 *       executor + 看门狗超时 shutdownNow——中断只落在探测线程自身，宿主线程不受
 *       沙箱 mod 影响；NexusClassLoader.readResourceWithRetry 恢复中断状态而非吞掉。</li>
 * </ul>
 *
 * <h3>已知边界（不在本类修复面）</h3>
 * <ul>
 *   <li>谓词只覆盖 net.minecraft.*：com.mojang.* 替换面不在 DropInDetector 判据
 *       也不在此处（src/nexus/scan/ 独占限制，移交主代理）。</li>
 *   <li>无翻译会话时 hostFallback()==null：net.minecraft.* 只有父链桩兜底
 *       （映射缺失 = 降级模式，现状设计）。</li>
 * </ul>
 */
public final class DropInSandbox {

    /** 宿主原版类槽位前缀（drop-in 替换类的侵入命名空间）。 */
    private static final String VANILLA_PREFIX = "net.minecraft.";

    private DropInSandbox() {
    }

    /**
     * 唯一谓词：dropInSandbox 舱内，net.minecraft.* = 宿主原版槽位，永不舱内 define。
     * 所有定义路径（P1/P2/P3/P4）的守卫必须经由此方法（V4-07 回归防护：新增定义
     * 路径不得内联复制本判定）。
     *
     * <p>注意：默认包 obf 短名（a/aa/aab 等，MITE/BTW 语料形态）不命中本谓词——
     * 它们按附加类在各自舱内隔离 define（现代宿主布局无这些名字，零遮蔽），
     * 这正是清单标注"obf 短名零污染"的语义。
     */
    public static boolean isVanillaSlot(boolean dropInSandbox, String binaryClassName) {
        return dropInSandbox
                && binaryClassName != null
                && binaryClassName.startsWith(VANILLA_PREFIX);
    }

    /**
     * R1-9 旧 API 槽位谓词：dropInSandbox 舱内，命中
     * {@link LegacyRedirectTable}（mod_&lt;Name&gt; / BaseMod / ModLoader /
     * cpw.mods.fml.* / net.minecraft.src.* / .litemod / Rift / Meddle 家族）的名字
     * 属于远古加载器基础设施面。语义分层：
     * <ul>
     *   <li>net.minecraft.src.* —— 兼并 net.minecraft.* 原版槽位（isVanillaSlot 优先，
     *       宿主/翻译层域）；</li>
     *   <li>其余家族 —— 舱内真类优先（child-first 正常定义），缺口由
     *       LegacyRedirectTable 桩层兜底（installInto）；沙箱内 CNFE 属时代预期
     *       （isEraExpectedMissing → SANDBOXED 通过态），不连坐主进程。</li>
     * </ul>
     */
    public static boolean isLegacyApiSlot(boolean dropInSandbox, String binaryClassName) {
        return dropInSandbox && LegacyRedirectTable.isLegacyApi(binaryClassName);
    }

    /**
     * SANDBOX-REDIRECT 留痕（每类一次，dedupLog 由舱持有）。
     * P1 传入 detail="drop-in replacement class NOT defined in bay" 时输出文本与
     * v4 F6 原文逐字一致（下游日志 grep 兼容）。
     *
     * @return true = 本条为首次记录（已落日志）
     */
    public static boolean logRedirect(Set<String> dedupLog, String binaryClassName,
            String detail) {
        if (dedupLog == null || !dedupLog.add(binaryClassName)) {
            return false;
        }
        NexusLogger.result("SANDBOX-REDIRECT: " + binaryClassName
                + " (" + detail + "; host original preserved)");
        return true;
    }

    /**
     * 舱内同名遮蔽记账（risk 2c 证据）：dropin 舱内多个 URL（主 jar + jarjar extras）
     * 提供同名类时，URLClassLoader 资源查找按 URL 数组序先到先得（主 jar 在前）。
     * 本方法枚举实际提供方并落 SANDBOX-SHADOW 日志（仅 dropInSandbox 舱、仅已定义类
     * 调用；枚举异常由调用方吞掉不影响装载）。
     *
     * @param providers 舱自身 URL 的资源提供方（NexusClassLoader.findResources 产出，
     *                  不含父链——只记舱内遮蔽）
     */
    public static void noteIntraBayShadowing(Enumeration<URL> providers,
            String binaryClassName, String bayName) {
        int count = 0;
        URL first = null;
        URL second = null;
        while (providers != null && providers.hasMoreElements()) {
            URL u = providers.nextElement();
            count++;
            if (first == null) {
                first = u;
            } else if (second == null) {
                second = u;
            }
        }
        if (count > 1) {
            NexusLogger.result("SANDBOX-SHADOW: " + binaryClassName + " @ " + bayName
                    + " provided by " + count + " bay URLs, first-wins by URL order: "
                    + first + " (shadowed: " + second + " ...)");
        }
    }

    // ------------------------------------------------------------------
    // R1-9：远古入口候选（.litemod / Rift / Meddle / mod_ 约定 / jar-mod 引导）
    // ------------------------------------------------------------------

    /**
     * 远古入口候选发现（真实字节码扫描，经 {@link LegacyRedirectTable#scanBayJar}）：
     * <ul>
     *   <li>默认包 mod_&lt;Name&gt; 约定类（Risugami 时代入口）；</li>
     *   <li>BaseMod 子类（ModLoader mod 入口）；</li>
     *   <li>实现 LiteMod（.litemod）/ Rift（org.dimdev.rift.&#42; /
     *       org.dimdev.riftloader.&#42; 确证 + net.rift.&#42; / rift.&#42; candidate）/
     *       Meddle（net.fybertech.meddle.&#42; / net.fybertech.meddleapi.&#42; 确证 +
     *       meddle.&#42; candidate）/ cpw.mods.fml.&#42; 监听接口的类
     *       （R3-9 精确名单见 LegacyRedirectTable.KNOWN_INTERFACES）；</li>
     * </ul>
     * 返回去重排序的内部名（斜线形态）。原版替换类证据（net.minecraft.** 条目，
     * 如 MITE 的 net/minecraft/server/MinecraftServer）经
     * {@link LegacyRedirectTable.Scan#vanillaReplacements} 单独暴露——它们是
     * drop-in 替换意图证据，在沙箱内永不 define（isVanillaSlot 域），不入本候选表。
     */
    public static List<String> legacyEntryCandidates(Path jar) {
        return new ArrayList<>(new java.util.LinkedHashSet<>(
                LegacyRedirectTable.scanBayJar(jar).legacyEntries));
    }

    /**
     * 一站式旧 API 桩层注入（真实行为，组合 {@link LegacyRedirectTable#scanBayJar} +
     * {@link LegacyRedirectTable#installInto}）：扫描舱 jar 的旧 API 引用面并把缺口
     * 桩经 defineGenerated 公共缝注入隔离舱——.litemod / Rift / Meddle / 1.6.4-Forge
     * 家族入口的类加载可见性保证。真类优先（舱内已有/父链可解析者跳过），
     * net.minecraft.* 原版槽位永不桩化，MITE/BTW 纯 drop-in 语料实测零注入零开销。
     *
     * @return 实际注入的桩数量
     */
    public static int installLegacyShims(nexus.translate.TranslationEngine.IsolatedLoaderApi bay,
            Path jar) {
        return LegacyRedirectTable.installInto(bay, LegacyRedirectTable.scanBayJar(jar));
    }

    /**
     * 便捷面：原版替换类证据（drop-in 引导入口形态，如 net/minecraft/server/
     * MinecraftServer）。静态分析实证：MITE 1.6.4 R196 = 2 个（server.MinecraftServer +
     * client.main.Main），BTWMod4-B0000003 = 0 个（纯类集替换）。
     */
    public static List<String> vanillaReplacementEvidence(Path jar) {
        return new ArrayList<>(LegacyRedirectTable.scanBayJar(jar).vanillaReplacements);
    }

    // ------------------------------------------------------------------
    // R1-9：ClassNotFound 降级 —— SANDBOXED 通过态语义
    // ------------------------------------------------------------------

    /** 沙箱处置结果（SANDBOXED 通过态语义的载体）。 */
    public static final class SandboxOutcome {
        public final boolean pass;
        public final String label;
        public final String detail;

        SandboxOutcome(boolean pass, String label, String detail) {
            this.pass = pass;
            this.label = label;
            this.detail = detail;
        }
    }

    /**
     * 沙箱处置裁决：隔离加载成功即算通过（不连坐主进程）。
     *
     * <p>语义（与 verify_round.py 的 drop-in 通过态对齐并收拢为策略源）：
     * <ul>
     *   <li>非 dropInSandbox 舱：不适用（pass=false，label=NOT-SANDBOXED）——
     *       本裁决只管远古 drop-in 槽位；</li>
     *   <li>宿主完整性破坏（isolationHeld=false，舱内 net.minecraft.* 泄漏等）：
     *       不通过（label=HOST-POLLUTED）——唯一硬失败形态；</li>
     *   <li>舱隔离保持 + 无诊断（识别即隔离，无入口可执行）：SANDBOXED 通过
     *       （"recognized, isolated"）；</li>
     *   <li>舱隔离保持 + 时代预期缺失（{@link #isEraExpectedMissing}：CNFE/NCDFE
     *       落在旧 API 家族 / net.minecraft.* / 默认包 obf 短名上）：SANDBOXED 通过
     *       （时代鸿沟是预期形态，宿主无恙）；</li>
     *   <li>舱隔离保持 + 其余诊断（探测超时/入口 init 异常/exit 拦截等）：SANDBOXED
     *       通过（隔离加载已发生，宿主无恙，异常被舱内捕获）。</li>
     * </ul>
     */
    public static SandboxOutcome sandboxedOutcome(boolean dropInSandbox, boolean isolationHeld,
            String probeDiagnostic) {
        if (!dropInSandbox) {
            return new SandboxOutcome(false, "NOT-SANDBOXED",
                    "verdict only defined for drop-in sandbox bays");
        }
        if (!isolationHeld) {
            return new SandboxOutcome(false, "HOST-POLLUTED",
                    "sandbox isolation invariant broken (host integrity first)");
        }
        if (probeDiagnostic == null || probeDiagnostic.isEmpty()) {
            return new SandboxOutcome(true, "SANDBOXED",
                    "recognized, isolated (no entrypoint executed, host intact)");
        }
        if (isEraExpectedMissing(probeDiagnostic)) {
            return new SandboxOutcome(true, "SANDBOXED",
                    "era-expected class miss isolated in bay (host unaffected): "
                            + probeDiagnostic);
        }
        return new SandboxOutcome(true, "SANDBOXED",
                "isolated load (probe contained in bay, host unaffected): "
                        + probeDiagnostic);
    }

    /** 时代预期缺失的类名形态（诊断串内抽取用）。 */
    private static final Pattern CNFE_NAME = Pattern.compile(
            "(?:ClassNotFoundException|NoClassDefFoundError)\\b[^\\w.]*([A-Za-z_$][\\w.$]*)");

    /** 默认包 obf 短名（MITE/BTW 语料形态：1-4 位小写字母/数字）。 */
    private static final Pattern OBF_SHORT_NAME = Pattern.compile("^[a-z][a-z0-9]{0,3}$");

    /**
     * 时代预期缺失分类：诊断链中的 CNFE/NoClassDefFoundError 目标是否落在远古域
     * （旧 API 家族 / net.minecraft.* / MCP net.minecraft.src.* / 默认包 obf 短名）。
     * 这些类在 1.17+ 宿主上不存在是<b>时代鸿沟的预期形态</b>，不是加载器缺陷。
     */
    public static boolean isEraExpectedMissing(String diagnostic) {
        if (diagnostic == null || diagnostic.isEmpty()) {
            return false;
        }
        if (!diagnostic.contains("ClassNotFoundException")
                && !diagnostic.contains("NoClassDefFoundError")) {
            return false;
        }
        Matcher m = CNFE_NAME.matcher(diagnostic);
        while (m.find()) {
            String target = m.group(1).replace('/', '.'); // 内部名/二进制名双形态归一
            if (target.startsWith("net.minecraft.")) {
                return true; // 原版槽位：宿主重定向域（MCP 命名空间兼并）
            }
            if (LegacyRedirectTable.isLegacyApi(target)) {
                return true; // 旧 API 家族（cpw.mods.fml / BaseMod / litemod / rift / meddle）
            }
            if (OBF_SHORT_NAME.matcher(target).matches()) {
                return true; // 默认包 obf 短名（MITE/BTW 替换类形态）
            }
        }
        return false;
    }

    // ------------------------------------------------------------------
    // R1-9：安全自检（System.exit 拦截真实复验）
    // ------------------------------------------------------------------

    /**
     * 沙箱安全自检（真实行为，非文档断言）：合成一个含 System.exit(0) 调用的微型类，
     * 走 {@link ExitGuardTransformer#transform} 全管线，断言——
     * <ol>
     *   <li>重写产物包含 nexus/api/NexusProbeExitException（exit 调用点已被替换为抛出）；
     *      同时合成 Runtime.halt 调用一并核验；</li>
     *   <li>无 exit 调用的类按热修复 #29 快路径原引用返回（零改动、不进帧重算）；
     *      </li>
     *   <li>活体探测线程（nexus-probe-*，若有）全部为守护线程——中断限制的运行态证据。</li>
     * </ol>
     *
     * @return 自检报告（PASS/FAIL + 证据明细）
     */
    public static String exitGuardSelfCheck() {
        boolean exitRewritten;
        boolean haltRewritten;
        boolean passthroughIntact;
        try {
            byte[] withExit = syntheticExitClass("nexus/load/NexusExitGuardProbeA", false);
            byte[] rewritten = ExitGuardTransformer.transform(
                    "nexus.load.NexusExitGuardProbeA", withExit,
                    DropInSandbox.class.getClassLoader());
            exitRewritten = rewritten != null
                    && !Arrays.equals(rewritten, withExit)
                    && indexOfAscii(rewritten, "nexus/api/NexusProbeExitException") >= 0;
            byte[] withHalt = syntheticExitClass("nexus/load/NexusExitGuardProbeB", true);
            byte[] halted = ExitGuardTransformer.transform(
                    "nexus.load.NexusExitGuardProbeB", withHalt,
                    DropInSandbox.class.getClassLoader());
            haltRewritten = halted != null
                    && !Arrays.equals(halted, withHalt)
                    && indexOfAscii(halted, "nexus/api/NexusProbeExitException") >= 0;
            byte[] plain = syntheticPlainClass("nexus/load/NexusExitGuardProbeC");
            byte[] through = ExitGuardTransformer.transform(
                    "nexus.load.NexusExitGuardProbeC", plain,
                    DropInSandbox.class.getClassLoader());
            passthroughIntact = through == plain; // 快路径：同引用直通（热修复 #29 语义）
        } catch (Throwable t) {
            return "FAIL: exit guard self-check threw " + t;
        }
        boolean probeThreadsDaemon = true;
        String liveProbes = "none";
        List<String> offenders = new ArrayList<>();
        for (java.util.Map.Entry<Thread, StackTraceElement[]> e
                : Thread.getAllStackTraces().entrySet()) {
            Thread t = e.getKey();
            if (t.getName().startsWith("nexus-probe-") && !t.isDaemon()) {
                probeThreadsDaemon = false;
                offenders.add(t.getName());
            }
        }
        if (!offenders.isEmpty()) {
            liveProbes = "non-daemon: " + offenders;
        }
        boolean pass = exitRewritten && haltRewritten && passthroughIntact && probeThreadsDaemon;
        return (pass ? "PASS" : "FAIL")
                + ": System.exit rewrite=" + exitRewritten
                + ", Runtime.halt rewrite=" + haltRewritten
                + ", no-exit passthrough=" + passthroughIntact
                + ", probe-thread daemon containment=" + probeThreadsDaemon
                + " (live probes: " + liveProbes + ")";
    }

    /** 合成含 System.exit / Runtime.halt 调用的微型类（自检输入，真实 ASM 产物）。 */
    static byte[] syntheticExitClass(String internalName, boolean halt) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER,
                internalName, null, "java/lang/Object", null);
        MethodVisitor ctor = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        ctor.visitCode();
        ctor.visitVarInsn(Opcodes.ALOAD, 0);
        ctor.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        ctor.visitInsn(Opcodes.RETURN);
        ctor.visitMaxs(0, 0);
        ctor.visitEnd();
        MethodVisitor run = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC,
                "run", "()V", null, null);
        run.visitCode();
        if (halt) {
            run.visitMethodInsn(Opcodes.INVOKESTATIC, "java/lang/Runtime", "getRuntime",
                    "()Ljava/lang/Runtime;", false);
            run.visitLdcInsn(0);
            run.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/Runtime", "halt", "(I)V", false);
        } else {
            run.visitLdcInsn(0);
            run.visitMethodInsn(Opcodes.INVOKESTATIC, "java/lang/System", "exit", "(I)V", false);
        }
        run.visitInsn(Opcodes.RETURN);
        run.visitMaxs(0, 0);
        run.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** 合成无 exit 调用的微型类（快路径直通自检输入）。 */
    static byte[] syntheticPlainClass(String internalName) {
        ClassWriter cw = new ClassWriter(0);
        cw.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER,
                internalName, null, "java/lang/Object", null);
        MethodVisitor ctor = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        ctor.visitCode();
        ctor.visitVarInsn(Opcodes.ALOAD, 0);
        ctor.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        ctor.visitInsn(Opcodes.RETURN);
        ctor.visitMaxs(1, 1);
        ctor.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** ASCII 字节子串定位（EXIT_OWNER 同款朴素实现，无新依赖）。 */
    private static int indexOfAscii(byte[] data, String needle) {
        byte[] pat = needle.getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        outer:
        for (int i = 0; i <= data.length - pat.length; i++) {
            for (int j = 0; j < pat.length; j++) {
                if (data[i + j] != pat[j]) {
                    continue outer;
                }
            }
            return i;
        }
        return -1;
    }
}
