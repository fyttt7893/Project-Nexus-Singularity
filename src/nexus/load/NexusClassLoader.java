package nexus.load;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.security.CodeSource;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import nexus.mixin.MixinSupport;
import nexus.translate.TranslationEngine;

/**
 * NexusClassLoader（v3：原 IsolatedModClassLoader 重命名，用户指定交付名）：
 * 隔离舱类加载器（R-02/R-05 修复版）。
 *
 * 结构与 Fabric KnotClassLoader 同构（nexus-design-reference.md §1.3）：
 *  - 子优先（child-first）加载本 jar 内的类
 *  - 平台类与共享 API（nexus.api / nexus.core.NexusLogger / nexus.translate /
 *    nexus.hooks / org.bukkit.* / net.minecraftforge.* / net.neoforged.* /
 *    org.quiltmc.* 由内核 jar 提供）强制委派父加载器
 *  - parallelCapable + 单次资源定位（R-05：三次 findResource 修复为一次）
 *
 * 织入管线（defineClass 前）：
 *   ExitGuard（System.exit 防护，LoaderAwareClassWriter 修复帧计算 R-03）
 *   -> Mixin（白名单目标）
 *   -> TranslationEngine.rewrite（配方拦截 + 命名空间重映射，跨版本功能转换）
 *   define 失败重试面：FinalSuperclassBreaker（final 超类降级）/ SA-5.6 ICCE 接口形态
 *   剔除重试（接口→class/record 跨版变化，主动面为 TranslationEngine [C]）/ CastShim。
 *
 * 卸载支持（R-02）：unload() 反注册 EventBus 订阅、关闭句柄；所有生成的类
 * （NxAdapters / 旧版 Material 面）按本加载器记账，不污染宿主。
 *
 * <p>SA-2.8（SA-1.9 REQUESTS 兑现）：drop-in 沙箱策略接线——dropInSandbox=true 时
 * ① URL 序由 {@link DropInSandbox#sandboxUrls} 构造（modJar 首位子优先）；
 * ② P1/P2 全部舱内 define 经 {@link DropInSandbox#gateBayDefine} 唯一闸门
 * （白名单外 net.minecraft.** 拒绝 / 白名单内强制 Mixin 管线）；
 * ③ unload() 先经 {@link DropInSandbox#releaseBayState} 清算证据台账再走既有卸载序。
 * 非 drop-in 路径行为完全不变。
 */
public final class NexusClassLoader extends URLClassLoader
        implements TranslationEngine.IsolatedLoaderApi {

    static {
        registerAsParallelCapable();
    }

    /** 必须由父加载器提供的共享前缀（Mixin 单实例 / Bukkit API / 翻译桥 / 日志共享内存
     *  / Forge / NeoForge / Quilt 内核 API 面——v3 生态补全）。 */
    private static final String[] PARENT_FIRST_PREFIXES = {
            "java.", "javax.", "jdk.", "sun.", "com.sun.",
            "org.spongepowered.asm.",
            "org.bukkit.",
            "nexus.api.",
            "nexus.core.NexusLogger",
            "nexus.translate.",
            "nexus.hooks.",
            // V9（T2-E）：行为探针运行时必须 parent-first —— BehaviorProbe 由内核
            // 提供，若被 mod 隔离域子优先定义会产生"双探针"（各舱留痕互不可见、
            // recordedCount/tail 记账分裂），故强制委派父链（与 nexus.hooks 同语义）。
            "nexus.runtime.",
            "net.minecraftforge.",
            "net.neoforged.",
            "org.quiltmc.",
            "com.google.gson.",
            "org.slf4j.",
            "org.apache.logging.log4j.",
            "com.mojang.logging.",
            "com.google.common.", // guava：宿主服务端真实提供（热修复 #18：ViaVersion NCDFE）
            "com.mojang.brigadier.",
            // R8-3（E 簇）：net.kyori.adventure 为服务器保留前缀——真实 Paper
            // PluginClassLoader 对 org.bukkit./net.kyori.adventure./io.papermc.paper. 一律
            // 委派服务端加载器（插件不得 shade 遮蔽）。内核 KERNEL_LIBS 已挂 adventure 族
            // （NexusAgent R8-3），parent-first 保证跨舱单一 Class 身份（内核 org.bukkit
            // 签名面与插件实参解析到同一 Component，防 NoSuchMethodError 分裂）。组件池
            // 38 jar 实测零 net/kyori 打包——无既有遮蔽方。
            "net.kyori.adventure.",
    };

    /** 引擎生成类：定义在本加载器（绝不能被父优先委派吞掉）。 */
    private static final String[] SELF_DEFINED_PREFIXES = {
            "nexus.translate.generated.",
            "net.minecraft.world.level.material.Material",
    };

    private final TranslationEngine.TranslationSession session;
    /** 翻译会话激活标记（TRUE = 启用宿主回退；null = 禁用）。 */
    private final Boolean hostFallback;
    /** v4 F6：drop-in 沙箱模式（net.minecraft.* 替换类重定向到宿主，永不舱内 define）。 */
    private final boolean dropInSandbox;
    private volatile ClassLoader resolvedHostLoader;
    /** 本加载器定义的生成类（internal name -> bytes）。 */
    private final Map<String, byte[]> generatedClasses = new ConcurrentHashMap<>();
    private volatile boolean closed;
    /** 已记录过的 defineClass 失败（避免重复刷屏）。 */
    private final java.util.Set<String> defineFailureLog =
            java.util.Collections.newSetFromMap(new java.util.concurrent.ConcurrentHashMap<>());
    /** v4 F6：沙箱重定向记录（每类一次）。 */
    private final java.util.Set<String> sandboxRedirectLog =
            java.util.Collections.newSetFromMap(new java.util.concurrent.ConcurrentHashMap<>());
    /** R8-9①：$ 合成类直读回退留痕（每类一次，闭环可观测）。 */
    private final java.util.Set<String> syntheticDirectReadLog =
            java.util.Collections.newSetFromMap(new java.util.concurrent.ConcurrentHashMap<>());
    /** R8-9②：InnerClasses 引导预载在途标记（防递归环：A -> A$1 -> A$1$1 级联互引）。 */
    private static final java.util.Set<String> SYNTHETIC_PRELOAD_IN_FLIGHT =
            java.util.Collections.newSetFromMap(new java.util.concurrent.ConcurrentHashMap<>());
    /** R8-9②：单外类预载上限（病态 InnerClasses 表防护）。 */
    private static final int SYNTHETIC_PRELOAD_MAX = 32;
    /** R8-4（SA-8.4）：HostFieldBridge 跨 loader 非公有字段访问桥的每舱判定缓存
     * （owner|name|desc -> 是否桥接）。生命周期与本舱绑定（每舱 jar 面独立），
     * 避免跨舱/跨轮串账。 */
    final java.util.Map<String, Boolean> hostFieldBridgeDecisions =
            new java.util.concurrent.ConcurrentHashMap<>();

    public NexusClassLoader(Path jar, Path... extraJars) {
        this("nexus-isolated", jar, null, extraJars);
    }

    public NexusClassLoader(String name, Path jar, TranslationEngine.TranslationSession session,
            Path... extraJars) {
        this(name, jar, session, false, extraJars);
    }

    /** v4 F6：drop-in 沙箱构造器（替换类重定向宿主，附加类隔离加载）。
     *
     * <p>SA-2.8（SA-1.9 REQUESTS #1 兑现）：dropInSandbox=true 时 URL 序改由
     * {@link DropInSandbox#sandboxUrls} 构造（策略源固化"modJar 首位、extras 在后"
     * 的子优先序；modJar URL 构造失败返回空序而非以 extras 充数）。非 drop-in 路径
     * 仍走 {@link #toUrls}，行为一字不变。</p> */
    public NexusClassLoader(String name, Path jar, TranslationEngine.TranslationSession session,
            boolean dropInSandbox, Path... extraJars) {
        super(name, dropInSandbox
                ? DropInSandbox.sandboxUrls(jar, extraJars)
                : toUrls(jar, extraJars), NexusClassLoader.class.getClassLoader());
        this.session = session;
        this.hostFallback = session != null && session.active ? Boolean.TRUE : null;
        this.dropInSandbox = dropInSandbox;
    }

    /**
     * 宿主回退加载器：每次动态解析（绝不缓存！Round 1 真实案例：会话挂接时的
     * rewriteGenerated 在 DedicatedServer 捕获前触发了首次解析，把系统加载器
     * 缓存住，此后 cws/Blocks 等宿主类永远查错加载器 -> NoClassDefFoundError: cws。
     * 桥的 hostLoader 在捕获 DedicatedServer 后自动切换为宿主（bundler）加载器）。
     */
    private ClassLoader hostFallback() {
        if (hostFallback == null) {
            return null;
        }
        TranslationEngine engine = TranslationEngine.get();
        return engine != null && engine.bridge() != null
                ? engine.bridge().hostLoader() : ClassLoader.getSystemClassLoader();
    }

    private static URL[] toUrls(Path jar, Path... extra) {
        try {
            URL[] urls = new URL[1 + (extra == null ? 0 : extra.length)];
            urls[0] = jar.toUri().toURL();
            for (int i = 0; extra != null && i < extra.length; i++) {
                urls[1 + i] = extra[i].toUri().toURL();
            }
            return urls;
        } catch (IOException e) {
            throw new IllegalStateException("bad jar url", e);
        }
    }

    private static boolean isSelfDefined(String name) {
        for (String p : SELF_DEFINED_PREFIXES) {
            if (name.equals(p) || name.startsWith(p.endsWith(".") ? p : p + "$")) {
                return true;
            }
            if (p.endsWith(".") && name.startsWith(p)) {
                return true;
            }
        }
        return false;
    }

    /** R8-4（SA-8.4）：放宽为包私有（HostFieldBridge 探测用，单一策略源）——
     * parent-first 名运行时经父链解析，其宿主副本 ≠ 运行时副本，跨 loader 字段
     * 桥判定面对此类名必须失真放行（不改写）。 */
    static boolean isParentFirst(String name) {
        if (isSelfDefined(name)) {
            return false;
        }
        for (String prefix : PARENT_FIRST_PREFIXES) {
            if (name.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public ClassLoader asClassLoader() {
        return this;
    }

    @Override
    protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
        synchronized (getClassLoadingLock(name)) {
            Class<?> c = findLoadedClass(name);
            if (c != null) {
                return resolve ? resolveAndReturn(c) : c;
            }
            // 引擎生成类（NxAdapters / 旧版 API 面）。T3-L 防御纵深：dropin 舱内
            // net.minecraft.* 即便被注册进 generatedClasses 也不得定义（注册入口
            // defineGenerated 已拒收，此处双重封死——所有 defineClass 调用点检查前置）。
            byte[] generated = DropInSandbox.isVanillaSlot(dropInSandbox, name)
                    ? null : generatedClasses.get(name.replace('.', '/'));
            if (generated != null) {
                Class<?> defined = defineClass(name, generated, 0, generated.length,
                        codeSourceForSelf(name));
                return resolve ? resolveAndReturn(defined) : defined;
            }
            if (!isParentFirst(name)) {
                // T3-L：沙箱谓词统一收拢至 DropInSandbox（三处定义路径唯一策略源，
                // 消除重复硬编码的回归面；v4 F6 语义不变）。
                // SA-2.8（SA-1.9 REQUESTS #1 兑现）：谓词升级为 isParentDelegated
                // （= isVanillaSlot 且不在白名单）——白名单默认空集，判定与 v4 F6 /
                // T3-L 逐字等价；未来白名单放行的槽位从此处放行到
                // defineThroughPipeline 的 gateBayDefine（Mixin 管线强制）。
                boolean sandboxRedirect = DropInSandbox.isParentDelegated(dropInSandbox, name);
                if (sandboxRedirect) {
                    DropInSandbox.logRedirect(sandboxRedirectLog, name,
                            "drop-in replacement class NOT defined in bay");
                }
                String resource = sandboxRedirect ? null : name.replace('.', '/') + ".class";
                // R-05：单次定位（旧版三次 findResource 的修复）；v6：瞬时 IO 失败重试一次
                byte[] bytes = resource == null ? null : readResourceWithRetry(resource);
                if (bytes != null) {
                    Class<?> viaPipeline = defineThroughPipeline(name, resource, bytes);
                    // R8-9②：外类 define 成功即引导装载其匿名/合成内部类（趁舱开放）。
                    preloadSyntheticInnerClasses(name, bytes);
                    return resolve ? resolveAndReturn(viaPipeline) : viaPipeline;
                }
                // 宿主类回退：翻译会话激活时，重映射后的宿主 obf 类
                // （如 Blocks->bup、BlockBehaviour$BlockStateBase->djg$a）解析到宿主加载器。
                if (hostFallback() != null) {
                    try {
                        Class<?> hostClass = Class.forName(name, false, hostFallback());
                        if (hostClass != null && hostClass.getClassLoader() == hostFallback()) {
                            return resolve ? resolveAndReturn(hostClass) : hostClass;
                        }
                    } catch (ClassNotFoundException expectedInHost) {
                        // 宿主也没有：落入父链（保持原诊断路径）
                    }
                }
            }
            // v6 核心架构修复（v5 "Bad return type/operand stack" 家族根因）：
            // 绝不调用 super.loadClass —— 它会在父链 CNFE 后经 URLClassLoader.findClass
            // 从本舱 URL 裸定义（无 ExitGuard/Mixin/重映射管线）：parent-first API 名
            // （ForgeRegistries$Keys 等已下沉 nexus-api.jar）曾被 mojmap 原样 define，
            // 与 mod 侧重映射后的 obf 引用描述符冲突 -> VerifyError/NoSuchFieldError。
            // 新序：父链（内核）优先解析；父链缺失 -> 舱内字节经完整管线定义（重映射）。
            Class<?> fromParentChain = null;
            try {
                fromParentChain = getParent().loadClass(name);
            } catch (ClassNotFoundException parentMiss) {
                fromParentChain = null;
            }
            if (fromParentChain != null) {
                return resolve ? resolveAndReturn(fromParentChain) : fromParentChain;
            }
            // 父链（内核）缺失：本舱 URL 的字节经完整管线（ExitGuard -> Mixin -> 翻译）
            // 定义 —— mod 携带的 net.minecraftforge.* 扩展类与 nexus-api.jar 下沉面在此
            // 获得与调用点同一命名空间的定义。
            // V4-07 根因修复（dropin 沙箱泄漏）：此"第二定义路径"此前只查
            // !isSelfDefined —— drop-in 沙箱下 net.minecraft.* 类在父链 CNFE 后仍会
            // 从这里直接读本舱 URL 字节并 defineClass，把替换类定义泄漏进隔离域
            // （v4 F6 的 findClass 层封死与第一路径的 SANDBOX-REDIRECT 都拦不住
            // 这里），宿主原版类被舱内副本遮蔽 -> drop-in 场景瞬崩。守卫语义：
            // dropInSandbox 中 net.minecraft.* 不得经第二路径定义（只认宿主/父链）。
            // T3-L：谓词收拢至 DropInSandbox（V4-07 回归防护唯一策略源，语义不变）。
            // SA-2.8：与 P1 同步升级 isParentDelegated（白名单默认空集 -> 等价）；
            // 白名单放行槽位抵达 defineThroughPipeline 后由 gateBayDefine 强制 Mixin 管线。
            if (!isSelfDefined(name)
                    && !DropInSandbox.isParentDelegated(dropInSandbox, name)) {
                String resource = name.replace('.', '/') + ".class";
                byte[] bytes = readResourceWithRetry(resource);
                if (bytes != null) {
                    Class<?> viaPipeline = defineThroughPipeline(name, resource, bytes);
                    // R8-9②：第二定义路径同构引导（内核链缺失的 mod 侧扩展类面）。
                    preloadSyntheticInnerClasses(name, bytes);
                    return resolve ? resolveAndReturn(viaPipeline) : viaPipeline;
                }
            }
            // 热修复 #23（Round 5 真实案例：guava 等"宿主提供"库标记 parent-first，
            // 但内核链（system/agent + kernel libs）没有 guava —— parent-first 名字
            // 此前永远到不了 hostFallback -> ViaVersion NCDFE Preconditions）：
            // 内核链缺失时的最后手段：宿主加载器解析（com.google.common / 宿主自带库）。
            if (hostFallback() != null) {
                try {
                    Class<?> hostClass = Class.forName(name, false, hostFallback());
                    if (hostClass != null && hostClass.getClassLoader() == hostFallback()) {
                        return resolve ? resolveAndReturn(hostClass) : hostClass;
                    }
                } catch (ClassNotFoundException alsoMissingInHost) {
                    // 宿主同样没有：抛真实缺失（诊断友好）
                }
            }
            throw new ClassNotFoundException(name + " (nexus bay " + getName()
                    + ": not in own jars, kernel chain, or host loader)");
        }
    }

    /**
     * v6：统一管线定义（ExitGuard -> Mixin -> Translation 重映射）。
     * 全部 defineClass 都在 getClassLoadingLock(name) 持有期间执行（loadClass 调用方），
     * 且 define 前二次 findLoadedClass 校验（双保险：任何并发重入都不会重复定义）。
     * define 失败首因必落日志（热修复 #27 语义保留）。
     * 含 FinalSuperclassBreaker：宿主 final 类被 mod 继承（跨版本语义冲突，
     * 如 1.20.1 ItemPredicate->1.21.1 final cs）时改写超类为 Object 并降级装载。
     */
    private Class<?> defineThroughPipeline(String name, String resource, byte[] bytes)
            throws ClassNotFoundException {
        Class<?> already = findLoadedClass(name);
        if (already != null) {
            return already;
        }
        // SA-2.8（SA-1.9 REQUESTS #1 兑现）：舱内 define 唯一闸门——P1/P2 两路
        // 的全部 defineClass 都必须先经 gateBayDefine 裁决：
        //   - 非 drop-in 舱 / 非 net.minecraft 槽位：原字节码直通（零行为变化）；
        //   - drop-in 舱 + 白名单外 net.minecraft.**：拒绝（返回 null -> CNFE，
        //     替换类不得遮蔽宿主真类；P1/P2 前置谓词已拦截，此处为防御纵深——
        //     新增定义路径不得绕过本闸门）；
        //   - drop-in 舱 + 白名单内槽位：放行但强制 MixinSupport.transform 管线
        //     （注入不因沙箱绕过；白名单当前为空集，见 DropInSandbox 白名单治理）。
        byte[] gated = DropInSandbox.gateBayDefine(dropInSandbox, name, bytes, getName());
        if (gated == null) {
            throw new ClassNotFoundException(name
                    + " (drop-in sandbox: gateBayDefine refused bay define;"
                    + " host original preserved)");
        }
        bytes = gated;
        // v8 F11：Java 跨版本字节码转译（必须先于 ExitGuard——ExitGuard 对
        // "过新"字节码会拒绝解析；版本头改写后 ASM 验证、JVM Verifier 全链放行）
        bytes = nexus.load.JavaVersionTranspiler.transpileIfNeeded(name, bytes);
        byte[] transformed = nexus.load.ExitGuardTransformer.transform(name, bytes, this);
        if (transformed == null) {
            throw new ClassNotFoundException(name
                    + " (Nexus ExitGuard refused: bytecode unparsable or too new)");
        }
        transformed = nexus.mixin.MixinConflictGuard.safeTransform(name, transformed, getName());
        byte[] afterMixin = transformed;
        if (session != null && session.active) {
            TranslationEngine engine = TranslationEngine.get();
            if (engine != null) {
                transformed = engine.rewrite(name, transformed, session);
            }
            // R9-3（SA-9.3，#R8-6-1 承接）：Forge 补丁成员调用点桩重定向——真实案例
            // Mekanism-1.20.1 commonSetup `ItemPredicate.register(RL,Function)`（Forge 对
            // vanilla 类的补丁成员，宿主 vanilla jar 恒无此成员）经 SRG 预重映射后为
            // `cs.register(Lakr;Function;)V`，运行期 NSME（R8-6 lambda 返回桥翻过 VE 层
            // 后的下一残层面）。重定向 bay 桩 Object 容忍重载（装载优先，桩语义 =
            // BehaviorProbe 观测 + no-op 注册）；无命中返回 null 零改写。
            byte[] patchMemberBridged = nexus.translate.nsme.ForgePatchMemberBridge.rewrite(
                    name, transformed, engine);
            if (patchMemberBridged != null) {
                transformed = patchMemberBridged;
            }
            // R8-4（SA-8.4）：跨 loader 非公有字段访问桥——真实案例 create-1.20.1
            // AbstractRegistrate:181 GETSTATIC ctb.i（宿主 obf CreativeModeTabs.SEARCH，
            // vanilla 宿主无 Forge AT，官方映射即 private static final）在 unnamed
            // module 跨加载器边界抛 IllegalAccessError。翻译重映射后（owner 已是宿主
            // 运行时名）统一改写为 HostFieldBridge 反射访问（setAccessible），
            // bay 自有类与 parent-first 面零影响。
            transformed = HostFieldBridge.rewrite(name, transformed, this);
        }
        // v6 插桩：API 面类（forge/neoforge/bukkit）经管线定义时记录来源 URL 与
        // 是否被重映射改写（supplementaries Keys 描述符之谜的决定性证据）。
        if (name.startsWith("net.minecraftforge.") || name.startsWith("net.neoforged.")) {
            java.net.URL src = findResource(resource);
            boolean remapChanged = !java.util.Arrays.equals(afterMixin, transformed);
            nexus.core.NexusLogger.info("API-DEFINE: " + name + " @ " + getName()
                    + " from " + (src == null ? "?" : src.toString())
                    + " remapChanged=" + remapChanged);
        }
        // R8-6 lambda 返回桥（v6 CastShim 的主动形态）：lambda$* areturn 跨版本返回型
        // VE 家族的管线期预防。该家族的 VerifyError 延迟到 Class.forName 链接期才抛出
        // （ForgeKernel.loadMod L137），defineClass 期 catch 内的 CastShim.apply 重试
        // 永不触发——必须 define 之前补桥（对合法代码 checkcast 声明返回型恒无操作；
        // 断链路径降级为真实 CCE，装载优先）。
        byte[] lambdaBridged = CastShim.bridgeLambdaReturns(name, transformed);
        if (lambdaBridged != null) {
            transformed = lambdaBridged;
        }
        try {
            Class<?> defined = defineClass(name, transformed, 0, transformed.length,
                    codeSource(resource));
            // T3-L（risk 2c）：dropin 舱内同名遮蔽记账（主 jar + jarjar extras 按 URL
            // 数组序先到先得，>1 提供方时落 SANDBOX-SHADOW；枚举失败不影响装载）。
            if (dropInSandbox) {
                try {
                    DropInSandbox.noteIntraBayShadowing(findResources(resource),
                            name, getName());
                } catch (java.io.IOException shadowLedgerFailure) {
                    // 记账失败静默：装载主路径不受影响
                }
            }
            return defined;
        } catch (Throwable defineFailure) {
            // F1 FinalSuperclassBreaker："cannot inherit from final class X" ——
            // 跨版本 mod 继承了宿主 final 化的 MC 类。ASM 改写超类为 Object 后重定义
            // （装载成功、继承链降级；对应覆写方法退化为普通方法，行为面如实标注）。
            String superName = finalSuperclassOf(defineFailure);
            if (superName != null && !superName.equals("java/lang/Object")) {
                try {
                    byte[] broken = nexus.load.FinalSuperclassBreaker.breakSuperclass(
                            name, transformed, superName);
                    if (broken != null) {
                        Class<?> defined = defineClass(name, broken, 0, broken.length,
                                codeSource(resource));
                        nexus.core.NexusLogger.result("F1-FINAL-SUPERCLASS-BROKEN: " + name
                                + " extends final host class " + superName.replace('/', '.')
                                + " -> superclass rewritten to java.lang.Object "
                                + "(cross-version inheritance degraded, overrides now ordinary methods)");
                        return defined;
                    }
                } catch (Throwable breakerFailure) {
                    nexus.core.NexusLogger.error("FinalSuperclassBreaker failed for " + name
                            + ": " + breakerFailure, breakerFailure);
                }
            }
            if (defineFailureLog.add(name)) {
                nexus.core.NexusLogger.error("defineClass FAILED (first cause) for "
                        + name + " [bytes=" + transformed.length + "B]: " + defineFailure,
                        defineFailure);
            }
            // SA-5.6（SA-4.4 REQUESTS #1 兜底面）：ICCE "class X can not implement Y, because
            // it is not an interface" —— 跨版 interface→class/record 形态变化（Botania@1.20.1
            // BotaniaAPI$2 implements ArmorMaterial -> 宿主 1.21.1 final record csg）。主动守卫在
            // TranslationEngine [C] InterfaceKindFilter（按宿主字节形态预判）；会话未激活 /
            // 宿主资源面全 miss 时主动面不命中，此处按 JVM 报文的精确接口名剔除后重定义
            // （装载优先；原实现方法退化为普通方法，见 [INTERFACE_KIND_CHANGE] 诊断行）。
            String nonInterface = nonInterfaceTargetOf(defineFailure);
            if (nonInterface != null) {
                String targetInternal = nonInterface.replace('.', '/');
                byte[] kindFixed = TranslationEngine.dropInterfaces(transformed,
                        java.util.Collections.singleton(targetInternal));
                if (kindFixed != null) {
                    try {
                        Class<?> defined = defineClass(name, kindFixed, 0, kindFixed.length,
                                codeSource(resource));
                        nexus.core.NexusLogger.warn("[INTERFACE_KIND_CHANGE] " + name
                                + " 剔除 " + targetInternal + " (宿主形态=class; "
                                + "via=defineClass-ICCE-retry) implements 表剔除后重定义成功，"
                                + "装载不阻断 :: " + defineFailure);
                        return defined;
                    } catch (Throwable kindRetryFailure) {
                        nexus.core.NexusLogger.error("InterfaceKindChange retry failed for "
                                + name + ": " + kindRetryFailure, kindRetryFailure);
                    }
                }
            }
            // v6 F1 CastShim：VerifyError "not assignable"（跨版本 final 继承降级后的
            // lambda 返回 / 静态存储槽类型不匹配）—— 在目标方法插入 checkcast 期望类型
            // 后重定义（装载通过；对应执行路径降级为真实 ClassCastException）。
            if (defineFailure instanceof VerifyError) {
                CastShim.Patch patch = CastShim.parse(name,
                        String.valueOf(defineFailure.getMessage()));
                if (patch != null) {
                    try {
                        byte[] shimmed = CastShim.apply(transformed, patch);
                        if (shimmed != null) {
                            Class<?> defined = defineClass(name, shimmed, 0, shimmed.length,
                                    codeSource(resource));
                            nexus.core.NexusLogger.result("F1-CAST-SHIM: " + name
                                    + " method " + patch.method + " patched with checkcast "
                                    + patch.expectedInternal.replace('/', '.')
                                    + " (cross-version slot mismatch degraded, real CCE"
                                    + " only on that path)");
                            return defined;
                        }
                    } catch (Throwable shimFailure) {
                        nexus.core.NexusLogger.error("CastShim retry failed for " + name
                                + ": " + shimFailure, shimFailure);
                    }
                }
            }
            throw (defineFailure instanceof ClassNotFoundException)
                    ? (ClassNotFoundException) defineFailure
                    : new ClassNotFoundException(name + " (" + defineFailure + ")", defineFailure);
        }
    }

    /** 从 IncompatibleClassChangeError "cannot inherit from final class X" 提取 X。 */
    private static String finalSuperclassOf(Throwable t) {
        for (String pattern : new String[]{"cannot inherit from final class ",
                "cannot be cast to "}) {
            String msg = t.getMessage();
            if (msg == null) {
                return null;
            }
            int at = msg.indexOf(pattern);
            if (at >= 0) {
                String rest = msg.substring(at + pattern.length()).trim();
                int end = rest.indexOf(' ');
                return end > 0 ? rest.substring(0, end) : rest;
            }
        }
        return null;
    }

    /**
     * SA-5.6：从 IncompatibleClassChangeError "class X can not implement Y, because it is
     * not an interface" 提取 Y（JVM external 名，点分）。非该形态返回 null。
     */
    static String nonInterfaceTargetOf(Throwable t) {
        if (!(t instanceof IncompatibleClassChangeError)) {
            return null;
        }
        String msg = t.getMessage();
        if (msg == null) {
            return null;
        }
        for (String pattern : new String[] {"can not implement ", "cannot implement "}) {
            int at = msg.indexOf(pattern);
            if (at >= 0) {
                String rest = msg.substring(at + pattern.length()).trim();
                int end = rest.indexOf(',');
                if (end < 0) {
                    end = rest.indexOf(' ');
                }
                String target = end > 0 ? rest.substring(0, end) : rest;
                return target.isEmpty() ? null : target;
            }
        }
        return null;
    }

    /** v6：读资源，瞬时 IO 失败（jar 连接抖动，WorldEdit/piston 案例）重试一次。 */
    private byte[] readResourceWithRetry(String resource) {
        byte[] first = readResource(resource);
        if (first != null) {
            return first;
        }
        try {
            Thread.sleep(5);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        }
        byte[] second = readResource(resource);
        if (second != null) {
            return second;
        }
        // R8-9①（G 簇 Morph$1 家族根修，查找面段）：$ 合成类条目在 URLClassPath
        // 查找两次失败后，按本舱 URL 直开 JarFile 读字节兜底。
        // 真实缺陷面（R01-R05 五轮 ×9 CNFE 实证）：舱 unload() 后泄漏的 MOD 总线
        // lambda 惰性触发 `new Outer$1` -> 已关闭 URLClassPath 的 findResource 恒
        // null（JDK21 实证），条目明明在舱 URL jar 内却报 "not in own jars"。
        // 语义边界：仅限 $ 合成类名（外类/普通类保持原语义——关舱后不服务是
        // 预期卸载序）；每类首例留痕可观测。
        if (resource.indexOf('$') >= 0) {
            return readSyntheticEntryDirect(resource);
        }
        return null;
    }

    /**
     * R8-9①：$ 合成类条目直读——绕过（可能已关闭的）URLClassPath，按本舱 URL
     * 逐 jar 以 JarFile 直开定位 entry 读字节。坏 jar/坏条目跳过（不阻断后续 URL）。
     */
    private byte[] readSyntheticEntryDirect(String resource) {
        for (URL url : getURLs()) {
            if (!"file".equalsIgnoreCase(url.getProtocol())) {
                continue;
            }
            try {
                Path jarPath = Path.of(url.toURI());
                if (!java.nio.file.Files.isRegularFile(jarPath)) {
                    continue;
                }
                try (java.util.jar.JarFile jar = new java.util.jar.JarFile(jarPath.toFile())) {
                    java.util.jar.JarEntry entry = jar.getJarEntry(resource);
                    if (entry == null) {
                        continue;
                    }
                    byte[] bytes;
                    try (InputStream in = jar.getInputStream(entry)) {
                        bytes = in.readAllBytes();
                    }
                    if (bytes.length > 0 && syntheticDirectReadLog.add(resource)) {
                        nexus.core.NexusLogger.warn("SYNTHETIC-DIRECT-READ: " + resource
                                + " served by direct jar read in bay " + getName()
                                + " (URLClassPath lookup unavailable; entry in "
                                + jarPath.getFileName() + ")");
                    }
                    return bytes;
                }
            } catch (Throwable unreadable) {
                // 下一个 URL（直读兜底永不抛出：失败即 miss）
            }
        }
        return null;
    }

    /**
     * R8-9②：InnerClasses 属性引导的合成类装载链。
     *
     * 根因背景（G 簇 Morph-1.16.5，R01-R05 五轮在案 ×9）：
     * `ClassNotFoundException: me.ichun.mods.morph.common.Morph$1 (nexus bay
     * nexus-probe-morph: not in own jars, kernel chain, or host loader)`——
     * Morph 构造器经共享 MOD 总线 addListener 注册 `this::onCommonSetup` 后半途
     * NCDFE，舱被 runProbes finally unload()（jar 句柄全关）；泄漏的 lambda 在
     * 后续事件投递中惰性触发 `new Morph$1`——匿名合成类此前从未被请求，此刻对
     * 已关舱做首次装载，own jars（closed ucp）/ kernel chain（split 后合成类
     * 仅在 nexus-api.jar=舱 URL）/ host 三面全 miss。对照实证：具名内部类
     * （Morph$Sounds 等）均在舱开放期被业务代码直接触碰，从未失败——受害面
     * 恰为"仅在 lambda 回调里才实例化的匿名 $N 合成类"。
     *
     * 修复语义：外类经管线 define 成功后，轻扫（SKIP_CODE）其 InnerClasses
     * 属性，把**直接**匿名（innerName==null）或 ACC_SYNTHETIC 的内部类（
     * inner = outer + "$" + 无嵌套 $ 后缀）趁舱开放 eagerly define——
     * `new Outer$1` 类惰性请求届时 findLoadedClass 直接命中，不再依赖任何
     * 资源查找面。best-effort：单类预载失败不阻断外类与其余候选（后续按需
     * 装载时报真实可诊断错误）；具名非合成嵌套类维持惰性（非失败族，不放大
     * 预载面）；in-flight 标记 + 32 上限防环防病态表。
     */
    private void preloadSyntheticInnerClasses(String outerName, byte[] outerBytes) {
        if (outerName == null || outerBytes == null || outerBytes.length < 8) {
            return;
        }
        if (!SYNTHETIC_PRELOAD_IN_FLIGHT.add(outerName)) {
            return; // 预载级联环（A$1 触发 A 装载再触发 A$1）——已在本线程链上覆盖
        }
        try {
            String outerInternal = outerName.replace('.', '/');
            java.util.List<String> targets = new java.util.ArrayList<>();
            try {
                org.objectweb.asm.ClassReader reader =
                        new org.objectweb.asm.ClassReader(outerBytes);
                reader.accept(new org.objectweb.asm.ClassVisitor(
                        org.objectweb.asm.Opcodes.ASM9) {
                    @Override
                    public void visitInnerClass(String inner, String outer,
                            String innerName, int access) {
                        if (inner == null || targets.size() >= SYNTHETIC_PRELOAD_MAX) {
                            return;
                        }
                        if (!inner.startsWith(outerInternal + "$")) {
                            return; // 他类内部关系（如 java/lang/invoke/MethodHandles$Lookup）
                        }
                        String suffix = inner.substring(outerInternal.length() + 1);
                        if (suffix.isEmpty() || suffix.indexOf('$') >= 0) {
                            return; // 仅直接子代（深层由其直接外类装载时覆盖）
                        }
                        boolean anonymous = innerName == null;
                        boolean synthetic =
                                (access & org.objectweb.asm.Opcodes.ACC_SYNTHETIC) != 0;
                        if (!anonymous && !synthetic) {
                            return; // 具名非合成：按需惰性（从未出现在失败族）
                        }
                        targets.add(inner.replace('/', '.'));
                    }
                }, org.objectweb.asm.ClassReader.SKIP_CODE
                        | org.objectweb.asm.ClassReader.SKIP_DEBUG
                        | org.objectweb.asm.ClassReader.SKIP_FRAMES);
            } catch (Throwable unparsable) {
                return; // 坏字节：预载跳过（管线定义处已/将报真实错误）
            }
            int loaded = 0;
            StringBuilder names = new StringBuilder();
            for (String candidate : targets) {
                try {
                    if (findLoadedClass(candidate) != null) {
                        continue;
                    }
                    loadClass(candidate, false);
                    loaded++;
                    if (names.length() > 0) {
                        names.append(", ");
                    }
                    names.append(candidate);
                } catch (Throwable preloadFailure) {
                    // best-effort：单类失败不外溢（按需路径仍会尝试并报真实错误）
                }
            }
            if (loaded > 0) {
                nexus.core.NexusLogger.result("SYNTHETIC-PRELOAD: " + loaded
                        + " anonymous/synthetic inner classes of " + outerName
                        + " defined eagerly in bay " + getName()
                        + " [" + names + "]");
            }
        } finally {
            SYNTHETIC_PRELOAD_IN_FLIGHT.remove(outerName);
        }
    }

    /**
     * v4 F6：drop-in 沙箱 —— URLClassLoader 的 super.loadClass 回退会在自定义
     * loadClass 跳过舱内字节后仍从本 jar 的 URL 定义 net.minecraft.* 类。
     * 本重载把替换类槽位在 findClass 层一并封死（vanilla 类只能来自宿主/父链）。
     */
    @Override
    protected Class<?> findClass(String name) throws ClassNotFoundException {
        // T3-L：谓词收拢至 DropInSandbox（与 loadClass 两路同源，消除硬编码重复）。
        // SA-2.8：此处刻意保持 isVanillaSlot（不随 P1/P2 升级 isParentDelegated）——
        // P3 是 URLClassLoader 裸定义回退面，白名单槽位的合法 define 只能走
        // defineThroughPipeline（经 gateBayDefine 强制 Mixin 管线），裸定义面恒封死。
        if (DropInSandbox.isVanillaSlot(dropInSandbox, name)) {
            throw new ClassNotFoundException(name
                    + " (drop-in sandbox: vanilla replacement slots never defined in bay)");
        }
        return super.findClass(name);
    }

    /** 引擎生成类注册（defineGenerated 首次被请求时定义）。
     * T3-L（P4 第 4 定义路径补守卫，V4-07 精神闭环）：dropin 舱内 net.minecraft.*
     * 引擎垫片（如 LEGACY_MOJMAP 会话预定义的旧版 Material 面）同样不得占用原版槽位
     * ——1.17+ 宿主有真类，舱内垫片会造成跨界类型分裂（dual_end 日志实证：dropin 舱
     * 亦挂 LEGACY_MOJMAP 会话）。拒收 = 不注册不定义，留痕一次；非 dropin 舱不受影响。 */
    @Override
    public void defineGenerated(String internalName, byte[] bytes) throws Exception {
        String binary = internalName.replace('/', '.');
        if (DropInSandbox.isVanillaSlot(dropInSandbox, binary)) {
            DropInSandbox.logRedirect(sandboxRedirectLog, binary,
                    "engine shim defineGenerated refused");
            return;
        }
        synchronized (getClassLoadingLock(binary)) {
            if (findLoadedClass(binary) != null) {
                return;
            }
            generatedClasses.put(internalName, bytes);
            defineClass(binary, bytes, 0, bytes.length, codeSourceForSelf(binary));
        }
    }

    /**
     * R-02 修复：真实卸载序。调用方（NexusKernel.runProbes 的 finally / BukkitKernel
     * 卸载路径）负责保证此后不再有类请求。
     */
    public void unload() {
        closed = true;
        // SA-2.8（SA-1.9 REQUESTS #3 兑现）：dropin 舱卸载语义 = unloadBay——
        // 证据台账清算必须先于 close()（关舱后 jar 条目不可读，证据先落袋）。
        // 反注册（EventBus / Forge 总线）与 close() 由下方既有卸载序承担；
        // unloadBay 对 NexusClassLoader 舱正是回调本 unload()，故此处只接其
        // 不递归子集 releaseBayState（证据清算 + Mixin 留痕按舱清理），防互相递归。
        // 非 drop-in 舱零调用、零行为变化。
        if (dropInSandbox) {
            DropInSandbox.releaseBayState(getName());
        }
        // 1) 反注册本加载器在共享 EventBus 的全部订阅（R-02 泄漏链 A 的根治）
        try {
            Class.forName("nexus.api.NexusEventBus", true, getParent())
                    .getMethod("unregisterAll", ClassLoader.class)
                    .invoke(null, this);
        } catch (Throwable ignored) {
            // EventBus 不可达（极早期卸载）：无可反注册
        }
        // 1b) R9-8（SA-9.8，R8-9 REQUEST #2 承接）：反注册本加载器在共享单例
        // FORGE/NEOFORGE 总线（game + MOD 四面）的全部订阅——Morph 构造器
        // addListener(this::onCommonSetup) 后续行 NCDFE 半途中止、runProbes
        // finally 卸舱后，泄漏 lambda 仍留共享 MOD 总线；后续 mod postSetup 投递
        // FMLCommonSetupEvent -> 泄漏 handler 对已关舱惰性装载合成类（Morph$1
        // CNFE ×9 根因链第 3 段）。与 R-02 同构按加载器归属清理；反射与上方
        // 同风格（容忍 split 后的类面漂移）。
        unregisterFromSharedForgeBuses();
        // 2) 释放 jar 句柄
        try {
            close();
        } catch (Exception ignored) {
            // close 失败不阻断卸载
        }
    }

    /** R9-8：四面总线（FORGE game/MOD + NEOFORGE game/MOD）按本舱归属清订阅。
     *  各面经 engine() 解包 nexus.forge.ForgeEventBus 后调 unregisterAll(ClassLoader)；
     *  单面不可达（生态缺面/极早期卸载）静默跳过，不阻断卸载序。 */
    private void unregisterFromSharedForgeBuses() {
        String[][] faces = {
            {"net.minecraftforge.common.MinecraftForge", "EVENT_BUS", null},
            {"net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext", null, "MOD"},
            {"net.neoforged.neoforge.common.NeoForge", "EVENT_BUS", null},
            {"net.neoforged.fml.javafmlmod.FMLJavaModLoadingContext", null, "MOD"},
        };
        for (String[] face : faces) {
            try {
                Class<?> holder = Class.forName(face[0], true, getParent());
                Object bus;
                if (face[1] != null) {
                    bus = holder.getField(face[1]).get(null);
                } else {
                    bus = holder.getMethod("get").invoke(null);
                    bus = bus.getClass().getMethod("getModEventBus").invoke(bus);
                }
                Object engine = bus.getClass().getMethod("engine").invoke(bus);
                engine.getClass().getMethod("unregisterAll", ClassLoader.class).invoke(engine, this);
            } catch (Throwable ignored) {
                // 该总线面不可达：跳过（其余面继续）
            }
        }
    }

    public boolean isClosed() {
        return closed;
    }

    public TranslationEngine.TranslationSession session() {
        return session;
    }

    /** R8-4（SA-8.4）：本舱是否会在自身命名空间定义该类（HostFieldBridge 探测用）。
     * 含引擎生成类注册面与已定义类——此类字段访问为同 loader 语义，无需跨 loader 桥。 */
    boolean definesInBay(String binaryName) {
        String internal = binaryName.replace('.', '/');
        if (generatedClasses.containsKey(internal)) {
            return true;
        }
        if (findResource(internal + ".class") != null) {
            return true;
        }
        Class<?> already = findLoadedClass(binaryName);
        return already != null && already.getClassLoader() == this;
    }

    private Class<?> resolveAndReturn(Class<?> c) {
        resolveClass(c);
        return c;
    }

    private byte[] readResource(String resource) {
        URL url = findResource(resource);
        if (url == null) {
            return null;
        }
        try (InputStream in = url.openStream(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        } catch (IOException e) {
            return null;
        }
    }

    private CodeSource codeSource(String resource) {
        // R-05：复用 readResource 已定位的 url 语义（codeSource 仅描述来源，不重复扫 jar）
        URL url = findResource(resource);
        try {
            return url == null ? null : new CodeSource(url, (java.security.CodeSigner[]) null);
        } catch (Exception e) {
            return null;
        }
    }

    private CodeSource codeSourceForSelf(String className) {
        try {
            URL self = NexusClassLoader.class.getProtectionDomain().getCodeSource().getLocation();
            return new CodeSource(self, (java.security.CodeSigner[]) null);
        } catch (Exception e) {
            return null;
        }
    }
}
