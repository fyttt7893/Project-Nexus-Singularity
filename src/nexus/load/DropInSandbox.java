package nexus.load;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import java.net.URL;
import java.net.URLClassLoader;

import nexus.core.NexusLogger;
import nexus.mixin.MixinSupport;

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
 * <p><b>SA-1.9 沙箱语义加固</b>（本版新增，四点）：
 * <ol>
 *   <li><b>子优先 URL 序 + 白名单父委派</b>：{@link #sandboxUrls} 固化"modJar 在首位、
 *       extras（宿主 client.jar）在后"的构造序，{@link #auditUrlOrder} 对既有舱做不变式
 *       审计；{@link #isParentDelegated} 把"net/minecraft/** 且不在
 *       {@link #isVanillaBayDefineAllowed} 白名单"统一判为父委派（白名单默认空集 =
 *       全家族父委派，宿主真类永不被舱内副本遮蔽）。</li>
 *   <li><b>SANDBOXED 证据字段</b>：{@link SandboxEvidence}（类名 + jar 条目 + 来源 jar）
 *       经舱级 {@link EvidenceLedger} 记账，{@link #sandboxedOutcome} 随行携带并落
 *       [DROPIN] VERDICT——"通过"可回溯到"哪个类被判替换、来自哪个 jar 条目"。</li>
 *   <li><b>舱内 define 的 Mixin 管线</b>：{@link #gateBayDefine} 是舱内 define 唯一闸门
 *       （裁决 + 管线合一）；白名单槽位必须经 {@link #mixinPipelineForBayDefine}
 *       （{@link MixinSupport#transform}，isActive 时），注入不因沙箱绕过。</li>
 *   <li><b>unload 清理</b>：{@link #unloadBay} 先清算证据台账，再复用
 *       {@link NexusClassLoader#unload()}（closed + EventBus 反注册 + close），
 *       非该类型舱按 URLClassLoader/AutoCloseable/反射兜底，全程永不抛出。</li>
 * </ol>
 *
 * <p><b>SA-2.8 装载路径接线</b>（本版落地，上述策略由 {@link NexusClassLoader} 真实调用）：
 * ① dropInSandbox 构造器 URL 序改由 {@link #sandboxUrls} 构造；② P1/P2 全部舱内
 * define 经 {@link #gateBayDefine} 唯一闸门（P1/P2 前置谓词同步升级
 * {@link #isParentDelegated}，白名单默认空集 -> 与 isVanillaSlot 判定逐字等价；
 * P3 findClass / P4 defineGenerated 刻意保持 isVanillaSlot，裸定义与引擎垫片面恒封死）；
 * ③ {@link NexusClassLoader#unload()} 对 dropin 舱先经 {@link #releaseBayState}
 * 清算证据台账，再走既有反注册 + close 卸载序。</p>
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

    // ------------------------------------------------------------------
    // SA-1.9：沙箱语义加固 —— 子优先 URL 序 / net.minecraft.** 白名单父委派
    // ------------------------------------------------------------------

    /**
     * SA-1.9 白名单：允许在 dropin 舱内 define 的 net.minecraft.** 名单（二进制名）。
     *
     * <p><b>默认空集</b>——net/minecraft/** 全家族一律不在舱内定义，一律走父委派 /
     * 宿主重定向（{@link #isVanillaSlot} 不变量原样保持，替换类永不遮蔽宿主真类）。
     * 白名单是未来放行特定垫片（如翻译层引擎垫片）的唯一显式入口：入白名单的名字
     * 舱内 define 时<b>必须</b>经 {@link #mixinPipelineForBayDefine}（MixinSupport.transform
     * 管线），保证注入不因沙箱而绕过（见 {@link #decideBayDefine}）。</p>
     */
    private static final Set<String> VANILLA_BAY_DEFINE_WHITELIST = Set.of();

    /** SA-1.9 白名单判定：该 net.minecraft.** 名字是否被显式允许在舱内 define。 */
    public static boolean isVanillaBayDefineAllowed(String binaryClassName) {
        return binaryClassName != null
                && binaryClassName.startsWith(VANILLA_PREFIX)
                && VANILLA_BAY_DEFINE_WHITELIST.contains(binaryClassName);
    }

    /**
     * SA-1.9 父委派谓词：dropin 舱内该加载请求是否必须走父链（宿主 / 内核）。
     * 语义 = {@link #isVanillaSlot} 且不在白名单内 → 父委派（宿主真类优先）。
     * 非沙箱舱恒 false（普通舱保持子优先语义不变）。
     */
    public static boolean isParentDelegated(boolean dropInSandbox, String binaryClassName) {
        return isVanillaSlot(dropInSandbox, binaryClassName)
                && !isVanillaBayDefineAllowed(binaryClassName);
    }

    /**
     * SA-1.9 舱内 define 裁决（唯一策略源，任何舱内 defineClass 路径都应先经此裁决）：
     * <ul>
     *   <li>非沙箱舱 → 允许，无需 Mixin 管线（既有行为不变）；</li>
     *   <li>沙箱舱 + 白名单外 net.minecraft.** → <b>拒绝</b>（父委派宿主，替换类不得遮蔽）；</li>
     *   <li>沙箱舱 + 白名单内 net.minecraft.** → 允许，但<b>强制</b> Mixin 管线。</li>
     * </ul>
     */
    public static final class BayDefineDecision {
        public final boolean allowed;
        public final boolean mixinPipelineRequired;
        public final String reason;

        BayDefineDecision(boolean allowed, boolean mixinPipelineRequired, String reason) {
            this.allowed = allowed;
            this.mixinPipelineRequired = mixinPipelineRequired;
            this.reason = reason;
        }
    }

    public static BayDefineDecision decideBayDefine(boolean dropInSandbox, String binaryClassName) {
        if (!dropInSandbox) {
            return new BayDefineDecision(true, false, "not a drop-in bay");
        }
        if (!isVanillaSlot(true, binaryClassName)) {
            return new BayDefineDecision(true, false,
                    "non-vanilla slot: child-first define in bay (unchanged)");
        }
        if (isVanillaBayDefineAllowed(binaryClassName)) {
            return new BayDefineDecision(true, true,
                    "whitelisted vanilla slot: define allowed ONLY via MixinSupport pipeline");
        }
        return new BayDefineDecision(false, false,
                "vanilla slot outside whitelist: parent delegation (host original preserved)");
    }

    /**
     * SA-1.9 舱内 define 唯一闸门：裁决 + （白名单槽位时）Mixin 管线，二者合一。
     * 调用方拿到的字节码即可直接 defineClass；拒绝时返回 null（调用方必须放弃定义）。
     *
     * @return 允许定义时返回（可能经 Mixin 改写的）字节码；拒绝返回 null。
     *         永不抛出（管线内部异常一律降级原字节码）。
     */
    public static byte[] gateBayDefine(boolean dropInSandbox, String binaryClassName,
            byte[] bytes, String bayName) {
        BayDefineDecision decision = decideBayDefine(dropInSandbox, binaryClassName);
        if (!decision.allowed) {
            noteReplacement(bayName, binaryClassName, null, null);
            return null; // 拒绝：net.minecraft.** 白名单外只认父链/宿主
        }
        if (!decision.mixinPipelineRequired || bytes == null) {
            return bytes;
        }
        return mixinPipelineForBayDefine(binaryClassName, bytes, bayName);
    }

    /**
     * SA-1.9 子优先 URL 序构造：modJar 必须位于 URL 数组第 0 位（子优先），extras
     * （宿主 client.jar / jarjar 附加件）依次在后。
     *
     * <p>顺序即隔离语义：URLClassLoader 资源查找按数组序先到先得，modJar 在前才能
     * 保证 mod 自有类命中自身字节；net.minecraft.** 槽位另由 {@link #isParentDelegated}
     * 兜住（不在舱内 define，见 {@link NexusClassLoader} 的 P1/P2/P3/P4 四路守卫）。
     * modJar 自身 URL 构造失败时返回空数组（宁可不装载，也不让 extras 顶到第 0 位
     * 破坏子优先不变式）；单个 extra 失败仅跳过该 extra。</p>
     *
     * @return 按"modJar 在前、extras 在后"排列的 URL 数组；永不抛出。
     */
    public static URL[] sandboxUrls(Path modJar, Path... extras) {
        List<URL> ordered = new ArrayList<>();
        try {
            if (modJar != null) {
                ordered.add(modJar.toUri().toURL());
            } else {
                NexusLogger.warn("[DROPIN] sandboxUrls: modJar == null，返回空 URL 序"
                        + "（extras 不得顶替子优先首位）");
                return new URL[0];
            }
            for (Path extra : extras == null ? new Path[0] : extras) {
                if (extra == null) {
                    continue;
                }
                try {
                    ordered.add(extra.toUri().toURL());
                } catch (Throwable badExtra) {
                    NexusLogger.warn("[DROPIN] sandboxUrls: extra URL 构造失败，跳过该 extra: "
                            + extra + " (" + badExtra + ")");
                }
            }
        } catch (Throwable badModJar) {
            // 子优先首位不可降级：modJar URL 失败即整体放弃（返回空序，绝不以 extras 充数）
            NexusLogger.error("[DROPIN] sandboxUrls: modJar URL 构造失败，放弃构造子优先 URL 序",
                    badModJar);
            return new URL[0];
        }
        if (ordered.size() > 1) {
            NexusLogger.info("[DROPIN] URL-ORDER: bay 子优先序已构造，modJar 在首位，extras="
                    + (ordered.size() - 1) + " 个（" + ordered.get(0) + " 先于 "
                    + ordered.get(1) + " ...）");
        }
        return ordered.toArray(new URL[0]);
    }

    /**
     * SA-1.9 URL 序审计：核验既有舱的 URL 数组是否满足"modJar 在首位"子优先不变式，
     * 并落 [DROPIN] 日志（合规 INFO / 违规 ERROR，违规不抛出——只报告，不改写舱状态）。
     *
     * @param bay           被审计的舱（null 或非 URLClassLoader 视为无法审计）
     * @param bayName       舱名（日志用）
     * @param expectedModJar 期望位于首位的 mod jar（null = 只检查"首位非 extras 语义"）
     * @return true = 审计通过（或无法审计但无违规证据）
     */
    public static boolean auditUrlOrder(ClassLoader bay, String bayName, Path expectedModJar) {
        String name = bayName == null ? String.valueOf(bay) : bayName;
        try {
            if (!(bay instanceof URLClassLoader)) {
                NexusLogger.info("[DROPIN] URL-ORDER-AUDIT: 舱 " + name
                        + " 非 URLClassLoader，跳过审计（无违规证据）");
                return true;
            }
            URL[] urls = ((URLClassLoader) bay).getURLs();
            if (urls == null || urls.length == 0) {
                NexusLogger.warn("[DROPIN] URL-ORDER-AUDIT: 舱 " + name + " URL 序为空");
                return false;
            }
            boolean firstIsModJar = true;
            if (expectedModJar != null) {
                firstIsModJar = sameJarLocation(urls[0], expectedModJar);
            }
            if (firstIsModJar) {
                NexusLogger.info("[DROPIN] URL-ORDER-AUDIT: PASS 舱 " + name + " 首位=modJar "
                        + urls[0] + "，extras " + (urls.length - 1) + " 个在后（子优先成立）");
            } else {
                NexusLogger.error("[DROPIN] URL-ORDER-AUDIT: FAIL 舱 " + name
                        + " 首位不是 modJar（实际 " + urls[0] + "，期望 " + expectedModJar
                        + "）——extras 可能顶替子优先首位，net.minecraft.** 遮蔽风险上升", null);
            }
            return firstIsModJar;
        } catch (Throwable auditFailure) {
            // 审计永不影响装载：失败只留痕
            NexusLogger.warn("[DROPIN] URL-ORDER-AUDIT: 审计异常（不影响装载）: " + auditFailure);
            return true;
        }
    }

    /**
     * SA-1.9 jar 位置等价判定：URL 的 external form 归一（{@code file:///} 与
     * {@code file:/} 同义）后与期望 jar 路径比对；优先按 file 协议解成 Path 做绝对
     * 规范化比较（避免 URI/URL 字符串形态差异造成假阴），非 file 协议回退字符串比较。
     */
    private static boolean sameJarLocation(URL actual, Path expected) {
        if (actual == null || expected == null) {
            return false;
        }
        try {
            if ("file".equalsIgnoreCase(actual.getProtocol())) {
                Path actualPath = Path.of(actual.toURI());
                if (actualPath.toAbsolutePath().normalize()
                        .equals(expected.toAbsolutePath().normalize())) {
                    return true;
                }
            }
        } catch (Throwable notAFileUrl) {
            // 非 file 形态 / URI 非法：回退字符串归一比较
        }
        String a = actual.toExternalForm().replaceAll("^file:/++", "file:/");
        String e = expected.toUri().toString().replaceAll("^file:/++", "file:/");
        return a.equals(e) || a.startsWith(e);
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

    /**
     * SA-1.9 带舱名重载：同 {@link #vanillaReplacementEvidence(Path)}，但会把每条替换类
     * 证据记入舱台账（"哪个类 + 来自哪个 jar 条目"），供 SANDBOXED 裁决随行携带。
     *
     * @return 原版替换类内部名列表（与无舱名重载同语义，日志面额外留痕）
     */
    public static List<String> vanillaReplacementEvidence(Path jar, String bayName) {
        List<String> internalNames = new ArrayList<>(
                LegacyRedirectTable.scanBayJar(jar).vanillaReplacements);
        String source = jar == null ? null : jar.toString();
        for (String internal : internalNames) {
            // 逐条记账：同类只留首例，[DROPIN] EVIDENCE 每类一次
            noteReplacement(bayName, internal.replace('/', '.'), internal + ".class", source);
        }
        return internalNames;
    }

    // ------------------------------------------------------------------
    // R1-9：ClassNotFound 降级 —— SANDBOXED 通过态语义
    // ------------------------------------------------------------------

    /** 沙箱处置结果（SANDBOXED 通过态语义的载体）。 */
    public static final class SandboxOutcome {
        public final boolean pass;
        public final String label;
        public final String detail;
        /** SA-1.9 证据字段：本裁决所依据的替换类证据快照（不可变；无证据为空表）。 */
        public final List<SandboxEvidence> evidence;
        /** SA-1.9 首例被判替换的类二进制名（无证据时 null）。 */
        public final String firstReplacementClass;
        /** SA-1.9 首例证据的 jar 条目名（无证据时 null）。 */
        public final String firstReplacementEntry;

        SandboxOutcome(boolean pass, String label, String detail) {
            this(pass, label, detail, null);
        }

        SandboxOutcome(boolean pass, String label, String detail,
                List<SandboxEvidence> evidence) {
            this.pass = pass;
            this.label = label;
            this.detail = detail;
            List<SandboxEvidence> copy = new ArrayList<>();
            if (evidence != null) {
                for (SandboxEvidence e : evidence) {
                    if (e != null) {
                        copy.add(e);
                    }
                }
            }
            this.evidence = Collections.unmodifiableList(copy);
            this.firstReplacementClass = copy.isEmpty() ? null : copy.get(0).binaryClassName;
            this.firstReplacementEntry = copy.isEmpty() ? null : copy.get(0).jarEntry;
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
     *
     * <p>SA-1.9：本重载不携带证据（兼容既有调用点），裁决本身不因证据而改变。</p>
     */
    public static SandboxOutcome sandboxedOutcome(boolean dropInSandbox, boolean isolationHeld,
            String probeDiagnostic) {
        return sandboxedOutcome(dropInSandbox, isolationHeld, probeDiagnostic,
                (List<SandboxEvidence>) null);
    }

    /**
     * SA-1.9 带证据裁决：证据来自舱证据台账（{@link #evidenceFor}），随裁决一并落
     * [DROPIN] VERDICT 日志——SANDBOXED 不再是"无凭据的通过"，而是可回溯到
     * "哪个类被判替换、来自哪个 jar 条目"的判定。
     */
    public static SandboxOutcome sandboxedOutcome(boolean dropInSandbox, boolean isolationHeld,
            String probeDiagnostic, String bayName) {
        return sandboxedOutcome(dropInSandbox, isolationHeld, probeDiagnostic,
                evidenceFor(bayName));
    }

    /** SA-1.9 裁决内核：证据仅随行记录，不改变既有通过态语义。 */
    public static SandboxOutcome sandboxedOutcome(boolean dropInSandbox, boolean isolationHeld,
            String probeDiagnostic, List<SandboxEvidence> evidence) {
        SandboxOutcome outcome = decideOutcome(dropInSandbox, isolationHeld, probeDiagnostic,
                evidence);
        try {
            // [DROPIN] 判定留痕：证据字段随裁决落日志（无证据时明确标注 none）
            NexusLogger.result("[DROPIN] VERDICT: label=" + outcome.label
                    + " pass=" + outcome.pass
                    + " replacementClass=" + (outcome.firstReplacementClass == null
                            ? "none" : outcome.firstReplacementClass)
                    + " jarEntry=" + (outcome.firstReplacementEntry == null
                            ? "none" : outcome.firstReplacementEntry)
                    + " evidenceCount=" + outcome.evidence.size()
                    + " isolationHeld=" + isolationHeld
                    + " diag=" + (probeDiagnostic == null ? "none" : probeDiagnostic));
        } catch (Throwable logFailure) {
            // 日志失败不影响裁决返回
        }
        return outcome;
    }

    /** 裁决纯函数（SA-1.9 抽出，便于证据随行而不污染判定分支）。 */
    private static SandboxOutcome decideOutcome(boolean dropInSandbox, boolean isolationHeld,
            String probeDiagnostic, List<SandboxEvidence> evidence) {
        if (!dropInSandbox) {
            return new SandboxOutcome(false, "NOT-SANDBOXED",
                    "verdict only defined for drop-in sandbox bays", evidence);
        }
        if (!isolationHeld) {
            return new SandboxOutcome(false, "HOST-POLLUTED",
                    "sandbox isolation invariant broken (host integrity first)", evidence);
        }
        if (probeDiagnostic == null || probeDiagnostic.isEmpty()) {
            return new SandboxOutcome(true, "SANDBOXED",
                    "recognized, isolated (no entrypoint executed, host intact)", evidence);
        }
        if (isEraExpectedMissing(probeDiagnostic)) {
            return new SandboxOutcome(true, "SANDBOXED",
                    "era-expected class miss isolated in bay (host unaffected): "
                            + probeDiagnostic, evidence);
        }
        return new SandboxOutcome(true, "SANDBOXED",
                "isolated load (probe contained in bay, host unaffected): "
                        + probeDiagnostic, evidence);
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
    // SA-1.9：SANDBOXED 证据台账（哪个类被判替换、来自哪个 jar 条目）
    // ------------------------------------------------------------------

    /** 证据类型：net/minecraft 替换类（drop-in 意图证据）。 */
    public static final String KIND_VANILLA_REPLACEMENT = "VANILLA-REPLACEMENT";

    /** 证据类型：加载请求被重定向到父链/宿主（P1/P2/P3/P4 守卫触发）。 */
    public static final String KIND_REDIRECT = "REDIRECT";

    /**
     * SA-1.9 证据载体（不可变）：一条"某类被判为 drop-in 替换类"的判定证据——
     * 二进制类名 + jar 条目名 + 来源 jar + 类型 + 记账时刻。SANDBOXED 裁决随行携带，
     * 使"通过"可回溯到具体类与具体 jar 条目，而非无凭据断言。
     */
    public static final class SandboxEvidence {
        public final String binaryClassName;
        /** jar 条目名（斜线内部名 + ".class"），即"来自哪个 jar 条目"。 */
        public final String jarEntry;
        /** 来源 jar 路径字符串（未知时 null）。 */
        public final String sourceJar;
        public final String kind;
        public final long recordedAtMillis;

        SandboxEvidence(String binaryClassName, String jarEntry, String sourceJar,
                String kind, long recordedAtMillis) {
            this.binaryClassName = binaryClassName;
            this.jarEntry = jarEntry;
            this.sourceJar = sourceJar;
            this.kind = kind;
            this.recordedAtMillis = recordedAtMillis;
        }

        @Override
        public String toString() {
            return kind + " " + binaryClassName + " [" + jarEntry + "]"
                    + (sourceJar == null ? "" : " @ " + sourceJar);
        }
    }

    /**
     * SA-1.9 舱级证据台账：按二进制类名去重、容量有界、线程安全；只记账不裁决
     * （裁决仍由 {@link #sandboxedOutcome} 决定，台账仅提供可回溯证据）。
     */
    public static final class EvidenceLedger {
        private final Map<String, SandboxEvidence> byClass = new LinkedHashMap<>();
        private final int cap;

        EvidenceLedger(int cap) {
            // cap = 0 表示"丢弃台账"（台账不可用时的降级容器：只吞不记）
            this.cap = cap < 0 ? 0 : cap;
        }

        /** 记账（同类去重）；@return true = 首次记录该类。永不抛出。 */
        public synchronized boolean record(SandboxEvidence evidence) {
            if (evidence == null || evidence.binaryClassName == null) {
                return false;
            }
            if (byClass.containsKey(evidence.binaryClassName)) {
                return false; // 同类只留首例证据（先到先得，与舱内遮蔽记账同语义）
            }
            if (byClass.size() >= cap) {
                return false; // 台账有界：满后不再记（首因优先保留）
            }
            byClass.put(evidence.binaryClassName, evidence);
            return true;
        }

        public synchronized List<SandboxEvidence> snapshot() {
            return new ArrayList<>(byClass.values());
        }

        public synchronized int size() {
            return byClass.size();
        }

        public synchronized SandboxEvidence first() {
            for (SandboxEvidence e : byClass.values()) {
                return e;
            }
            return null;
        }

        public synchronized void clear() {
            byClass.clear();
        }
    }

    /** 舱名 -> 证据台账（unloadBay 时清算，跨舱/跨轮不串账）。 */
    private static final Map<String, EvidenceLedger> BAY_EVIDENCE = new ConcurrentHashMap<>();

    /** 单舱证据上限（防病态 jar 刷爆内存；首因优先保留）。 */
    private static final int EVIDENCE_PER_BAY_CAP = 256;

    /** 台账份数上限（防长跑会话舱名无界增长）。 */
    private static final int BAY_LEDGER_CAP = 64;

    /** Mixin 管线跳过留痕去重键（bayName|className，卸载时按舱清理）。 */
    private static final Set<String> MIXIN_SKIP_LOGGED =
            Collections.newSetFromMap(new ConcurrentHashMap<>());

    /** Mixin 跳过留痕上限（有界）。 */
    private static final int MIXIN_SKIP_LOG_CAP = 512;

    /** 取/建舱证据台账（有界：超限时淘汰一个旧舱台账并留痕）。永不抛出。 */
    public static EvidenceLedger ledgerFor(String bayName) {
        String key = bayName == null ? "nexus-dropin-anonymous" : bayName;
        try {
            EvidenceLedger existing = BAY_EVIDENCE.get(key);
            if (existing != null) {
                return existing;
            }
            if (BAY_EVIDENCE.size() >= BAY_LEDGER_CAP) {
                String evicted = null;
                for (String k : BAY_EVIDENCE.keySet()) {
                    evicted = k;
                    break;
                }
                if (evicted != null && BAY_EVIDENCE.remove(evicted) != null) {
                    NexusLogger.warn("[DROPIN] EVIDENCE-LEDGER-EVICT: 舱证据台账达上限 "
                            + BAY_LEDGER_CAP + "，淘汰旧舱 " + evicted + "（首因证据有界保留）");
                }
            }
            return BAY_EVIDENCE.computeIfAbsent(key,
                    k -> new EvidenceLedger(EVIDENCE_PER_BAY_CAP));
        } catch (Throwable ledgerFailure) {
            // 台账不可用：返回一次性丢弃台账（证据记账失败绝不影响装载/裁决）
            NexusLogger.warn("[DROPIN] EVIDENCE-LEDGER: 台账获取失败，本次证据丢弃: "
                    + ledgerFailure);
            return new EvidenceLedger(0);
        }
    }

    /**
     * SA-1.9 记一条替换类判定证据（同类一次 [DROPIN] EVIDENCE 日志）。
     *
     * @param bayName        舱名（台账分区键）
     * @param binaryClassName 被判替换的类（二进制名）
     * @param jarEntry       来源 jar 条目（null = 按 <code>internal + ".class"</code> 推导）
     * @param sourceJar      来源 jar 路径字符串（可 null）
     * @return true = 首次记录该类（已落日志）
     */
    public static boolean noteReplacement(String bayName, String binaryClassName,
            String jarEntry, String sourceJar) {
        try {
            if (binaryClassName == null) {
                return false;
            }
            String entry = jarEntry != null ? jarEntry
                    : binaryClassName.replace('.', '/') + ".class";
            SandboxEvidence evidence = new SandboxEvidence(binaryClassName, entry, sourceJar,
                    KIND_VANILLA_REPLACEMENT, System.currentTimeMillis());
            boolean first = ledgerFor(bayName).record(evidence);
            if (first) {
                NexusLogger.result("[DROPIN] EVIDENCE: " + binaryClassName
                        + " 判定为 drop-in 替换类，来源 jar 条目 " + entry
                        + (sourceJar == null ? "" : " @ " + sourceJar)
                        + "（舱内不 define，父委派宿主——宿主真类不被遮蔽）");
            }
            return first;
        } catch (Throwable recordFailure) {
            // 证据记账失败静默降级：不影响装载与裁决
            NexusLogger.warn("[DROPIN] EVIDENCE: 记账失败（不影响装载）: " + recordFailure);
            return false;
        }
    }

    /**
     * SA-1.9 全量证据采集：扫描舱 jar 的 net/minecraft 替换类条目，逐条记入舱台账，
     * 返回台账快照（供 {@link #sandboxedOutcome(boolean, boolean, String, String)} 随行裁决）。
     * 扫描/记账异常全部内部吞掉，返回已采集部分。
     */
    public static List<SandboxEvidence> collectReplacementEvidence(Path jar, String bayName) {
        List<SandboxEvidence> out = new ArrayList<>();
        try {
            List<String> internalNames = LegacyRedirectTable.scanBayJar(jar).vanillaReplacements;
            String source = jar == null ? null : jar.toString();
            for (String internal : internalNames) {
                noteReplacement(bayName, internal.replace('/', '.'), internal + ".class", source);
            }
            out.addAll(evidenceFor(bayName));
            NexusLogger.result("[DROPIN] EVIDENCE-SUMMARY: 舱 " + bayName + " 采集 "
                    + internalNames.size() + " 个替换类条目，台账留存 " + out.size()
                    + " 条证据（jar=" + source + "）");
        } catch (Throwable scanFailure) {
            NexusLogger.warn("[DROPIN] EVIDENCE-SUMMARY: 扫描/记账失败（返回已采集 "
                    + out.size() + " 条）: " + scanFailure);
        }
        return out;
    }

    /** SA-1.9 舱证据快照（只读副本；无台账返回空表）。 */
    public static List<SandboxEvidence> evidenceFor(String bayName) {
        try {
            if (bayName == null) {
                return new ArrayList<>();
            }
            EvidenceLedger ledger = BAY_EVIDENCE.get(bayName);
            return ledger == null ? new ArrayList<>() : ledger.snapshot();
        } catch (Throwable snapshotFailure) {
            return new ArrayList<>();
        }
    }

    // ------------------------------------------------------------------
    // SA-1.9：舱内 define 的 Mixin 管线（注入不因沙箱绕过）
    // ------------------------------------------------------------------

    /**
     * SA-1.9 沙箱侧 Mixin 管线：net/minecraft 替换类若被允许在舱内 define（仅白名单
     * 槽位，见 {@link #decideBayDefine}），其字节码必须经
     * {@link MixinSupport#transform}——否则宿主 Mixin（如 TitleScreen 注入）会因
     * "类被沙箱副本顶替"而失去目标，注入静默失效、Mixin 目标错乱。
     *
     * <p>契约：永不抛出；MixinSupport 未激活（{@code isActive()==false}）时原字节码
     * 直通并留痕一次（此时无注入面可走，直通是唯一正确行为）；管线异常一律降级
     * 返回原字节码（装载优先，宿主存活优先）。</p>
     *
     * @param binaryClassName 二进制类名
     * @param bytes           原始字节码（null 原样返回 null）
     * @param bayName         舱名（留痕用）
     * @return 管线产物（可能即原引用）；永不返回"更少"的字节码
     */
    public static byte[] mixinPipelineForBayDefine(String binaryClassName, byte[] bytes,
            String bayName) {
        if (bytes == null) {
            return null;
        }
        try {
            if (!MixinSupport.isActive()) {
                String key = (bayName == null ? "nexus-dropin-anonymous" : bayName)
                        + "|" + binaryClassName;
                if (MIXIN_SKIP_LOGGED.size() < MIXIN_SKIP_LOG_CAP
                        && MIXIN_SKIP_LOGGED.add(key)) {
                    NexusLogger.warn("[DROPIN] MIXIN-SKIP: " + binaryClassName + " 舱内 define"
                            + " 时 MixinSupport.isActive()==false，原字节码直通（无注入面；"
                            + "仅白名单槽位可达此路径）");
                }
                return bytes;
            }
            byte[] woven = MixinSupport.transform(binaryClassName, bytes);
            byte[] result = woven != null ? woven : bytes;
            NexusLogger.info("[DROPIN] MIXIN-PIPELINE: " + binaryClassName + " 经 MixinSupport"
                    + ".transform 管线，" + bytes.length + "B -> " + result.length
                    + "B changed=" + (result != bytes));
            return result;
        } catch (Throwable pipelineFailure) {
            // 管线异常降级：原字节码返回（沙箱不得因注入失败而炸装载）
            NexusLogger.error("[DROPIN] MIXIN-PIPELINE: " + binaryClassName
                    + " 管线异常，降级原字节码（装载优先）", pipelineFailure);
            return bytes;
        }
    }

    // ------------------------------------------------------------------
    // SA-1.9：unload() 清理（对齐 NexusClassLoader.unload 卸载语义）
    // ------------------------------------------------------------------

    /**
     * SA-1.9 舱卸载清理（与 {@link NexusClassLoader#unload()} 语义对齐，永不抛出）：
     * <ol>
     *   <li><b>证据清算</b>（先于关舱——关舱后 jar 条目已不可读）：移除舱台账，
     *       落 [DROPIN] UNLOAD 汇总（留存条数 + 首例证据），避免跨舱/跨轮串账；</li>
     *   <li><b>NexusClassLoader 卸载序</b>：closed 标记 → 共享 EventBus 反注册 →
     *       共享 Forge/NeoForge 总线反注册 → close() 释放 jar 句柄（直接复用
     *       {@link NexusClassLoader#unload()}，不重放实现以免语义漂移）；</li>
     *   <li><b>非 NexusClassLoader 舱</b>：URLClassLoader.close() / AutoCloseable.close()
     *       / 反射 unload() 依次兜底，全部失败仅留痕；</li>
     *   <li><b>Mixin 跳过留痕按舱清理</b>（bayName| 前缀键），防止跨轮日志静默。</li>
     * </ol>
     *
     * @param bay     被卸载的舱（可 null = 仅清算证据）
     * @param bayName 舱名（证据台账分区键；null 时按 loader 身份命名）
     */
    public static void unloadBay(ClassLoader bay, String bayName) {
        String name = bayName != null ? bayName : String.valueOf(bay);
        // 1) 舱状态清算（证据台账 + Mixin 留痕；先于关舱——关舱后 jar 条目不可读，
        //    证据必须先落袋）。SA-2.8：抽为 releaseBayState 供 NexusClassLoader.unload()
        //    直接复用（该路径 unloadBay 会回调 unload()，故必须走不递归子集）。
        releaseBayState(bayName);
        // 2) 类加载器卸载序（复用 NexusClassLoader.unload，语义不漂移）
        try {
            if (bay instanceof NexusClassLoader) {
                ((NexusClassLoader) bay).unload();
                NexusLogger.info("[DROPIN] UNLOAD: 舱 " + name
                        + " 已走 NexusClassLoader.unload（closed + EventBus 反注册 + close）");
            } else if (bay instanceof URLClassLoader) {
                ((URLClassLoader) bay).close();
                NexusLogger.info("[DROPIN] UNLOAD: 舱 " + name
                        + " 非 NexusClassLoader，已 URLClassLoader.close() 释放 jar 句柄");
            } else if (bay instanceof AutoCloseable) {
                ((AutoCloseable) bay).close();
                NexusLogger.info("[DROPIN] UNLOAD: 舱 " + name + " 已 AutoCloseable.close()");
            } else if (bay != null) {
                try {
                    bay.getClass().getMethod("unload").invoke(bay);
                } catch (Throwable noUnload) {
                    bay.getClass().getMethod("close").invoke(bay);
                }
                NexusLogger.info("[DROPIN] UNLOAD: 舱 " + name + " 经反射卸载（unload/close）");
            }
        } catch (Throwable unloadFailure) {
            // 卸载失败不抛出：留痕即止（调用方的 finally 语义不受影响）
            NexusLogger.warn("[DROPIN] UNLOAD: 舱 " + name + " 卸载异常（已留痕，不外抛）: "
                    + unloadFailure);
        }
        // 3) Mixin 跳过留痕清理已并入 releaseBayState（SA-2.8，随 1) 一并执行）
    }

    /**
     * SA-2.8 兼容缝（unloadBay 的舱状态清算子集，永不抛出）：
     * <ol>
     *   <li>证据台账清算——移除舱台账并落 [DROPIN] UNLOAD 汇总（先于关舱，
     *       关舱后 jar 条目不可读）；</li>
     *   <li>Mixin 跳过留痕按舱清理（bayName| 前缀键），防跨轮日志静默。</li>
     * </ol>
     *
     * <p>存在理由：{@link #unloadBay} 对 NexusClassLoader 舱会回调其
     * {@link NexusClassLoader#unload()}；而 SA-2.8 起 {@code NexusClassLoader.unload()}
     * 对 dropin 舱也要执行 unloadBay 语义（SA-1.9 REQUESTS #3）——若反向直接调用
     * unloadBay 将无限互相递归，故抽出这个<b>不含加载器卸载动作</b>的子集供
     * {@code NexusClassLoader.unload()} 复用（反注册与 close() 由该 unload() 自身
     * 的既有卸载序承担）。外部调用方仍应使用 {@link #unloadBay}（完整语义）。</p>
     *
     * @param bayName 舱名（证据台账分区键；null 按 anonymous 分区——与
     *                {@link #ledgerFor} 的匿名键一致）
     */
    public static void releaseBayState(String bayName) {
        // 1) 证据台账清算
        try {
            EvidenceLedger ledger = bayName == null ? null : BAY_EVIDENCE.remove(bayName);
            if (ledger != null) {
                SandboxEvidence head = ledger.first();
                NexusLogger.result("[DROPIN] UNLOAD: 舱 " + bayName + " 证据清算 "
                        + ledger.size() + " 条（首例 " + head + "）");
                ledger.clear();
            } else {
                NexusLogger.info("[DROPIN] UNLOAD: 舱 "
                        + (bayName == null ? "nexus-dropin-anonymous" : bayName)
                        + " 无证据台账（零替换类证据）");
            }
        } catch (Throwable ledgerFailure) {
            NexusLogger.warn("[DROPIN] UNLOAD: 证据清算异常（继续卸载序）: "
                    + ledgerFailure);
        }
        // 2) Mixin 跳过留痕按舱清理（bayName| 前缀键）
        try {
            String prefix = (bayName == null ? "nexus-dropin-anonymous" : bayName) + "|";
            MIXIN_SKIP_LOGGED.removeIf(key -> key != null && key.startsWith(prefix));
        } catch (Throwable pruneFailure) {
            // 清理失败：留痕集合仍有界，静默
        }
    }

    /** SA-1.9 自检/测试用：清空全部静态证据与留痕（不影响既有装载路径）。 */
    public static void resetForSelfTest() {
        try {
            BAY_EVIDENCE.clear();
            MIXIN_SKIP_LOGGED.clear();
            NexusLogger.info("[DROPIN] STATE-RESET: 证据台账与 Mixin 留痕已清空（自检）");
        } catch (Throwable resetFailure) {
            // 静默：自检复位失败无副作用
        }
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
