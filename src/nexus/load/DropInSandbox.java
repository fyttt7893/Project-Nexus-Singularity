package nexus.load;

import java.net.URL;
import java.util.Enumeration;
import java.util.Set;

import nexus.core.NexusLogger;

/**
 * Drop-in（文件替换类模组，Risugami's ModLoader 时代经典形态）沙箱策略中枢。
 *
 * <p>T3-L 前史：drop-in 沙箱逻辑自 v4 F6 起内嵌于 {@link NexusClassLoader}（布尔字段
 * {@code dropInSandbox}），V4-07 曾修复"第二定义路径"泄漏；谓词
 * {@code dropInSandbox && name.startsWith("net.minecraft.")} 在 loadClass 第一定义路径、
 * 第二定义路径（V4-07 守卫）、findClass 三处重复硬编码。本类（T3-L）将其收拢为唯一
 * 策略源，新增第 4 定义路径（defineGenerated/generatedClasses）守卫与舱内同名遮蔽记账。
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
 *       真类，舱内垫片会造成跨界类型分裂）。</li>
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
}
