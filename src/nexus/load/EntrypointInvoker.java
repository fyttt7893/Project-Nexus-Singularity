package nexus.load;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.net.URLClassLoader;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import nexus.api.NexusContext;
import nexus.api.NexusMod;
import nexus.core.CompatVerdict;
import nexus.core.ModArtifact;

/**
 * 入口点探测执行器。
 *
 * 承袭 Paperclip 的「专线程 + setContextClassLoader + 反射调入口」模式
 * （nexus-design-reference.md §4），并叠加看门狗：每个探测在独立单线程
 * executor 中执行，超时即放弃（守护线程留存但宿主进程无恙）。
 */
public final class EntrypointInvoker {

    public static final class ProbeResult {
        public final CompatVerdict verdict;
        public final String diagnostic;

        ProbeResult(CompatVerdict verdict, String diagnostic) {
            this.verdict = verdict;
            this.diagnostic = diagnostic;
        }
    }

    private EntrypointInvoker() {
    }

    /**
     * 在隔离舱中真实调用 mod 入口。
     *
     * @param artifact      元数据
     * @param loader        隔离类加载器（mod jar + 基础设施 jar）
     * @param context       交给 NexusMod 实现的上下文
     * @param timeoutMs     看门狗超时
     * @param selfJar       NexusLoader 自身 jar（供 NexusMod 探测）
     */
    public static ProbeResult probe(ModArtifact artifact, URLClassLoader loader,
            NexusContext context, long timeoutMs, java.nio.file.Path selfJar) {
        List<String> entries = entriesFor(artifact);
        if (entries.isEmpty()) {
            return new ProbeResult(CompatVerdict.RECOGNIZED_ISOLATED,
                    "no entrypoint in metadata (recognized, isolated)");
        }
        ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "nexus-probe-" + artifact.modId);
            t.setDaemon(true);
            return t;
        });
        try {
            Future<ProbeResult> future = executor.submit((Callable<ProbeResult>) () -> invoke(artifact, entries, loader, context, selfJar));
            return future.get(timeoutMs, TimeUnit.MILLISECONDS);
        } catch (TimeoutException te) {
            return new ProbeResult(CompatVerdict.TIMEOUT,
                    "entrypoint watchdog timeout after " + timeoutMs + "ms");
        } catch (Exception e) {
            Throwable cause = e.getCause() != null ? e.getCause() : e;
            return new ProbeResult(CompatVerdict.ISOLATED_PROBED,
                    diagnosticOf(cause));
        } finally {
            executor.shutdownNow();
        }
    }

    /** 按生态挑选探测入口顺序（v4 F7：侧别感知——client 入口仅客户端环境、server 入口仅服务端环境）。 */
    private static List<String> entriesFor(ModArtifact artifact) {
        List<String> out = new ArrayList<>();
        if (artifact.ecosystem.isFabricLike()) {
            out.addAll(artifact.entrypoints);
        } else if (artifact.ecosystem.isBukkitLike()) {
            out.addAll(artifact.entrypoints);
        } else if (artifact.ecosystem.isForgeLike()) {
            out.addAll(artifact.modAnnotatedClasses);
        } else {
            // V9.4：RIFT/Meddle/Kaolin 等历史加载器的监听器/tweak 类也必须执行
            out.addAll(artifact.entrypoints);
            // V9.6 R1-9 接线：UNKNOWN/drop-in 工件并入远古入口候选（mod_<Name>/
            // BaseMod/cpw.mods.fml 等字节码级扫描，去重、原版槽位不入表）
            try {
                out.addAll(nexus.load.DropInSandbox.legacyEntryCandidates(artifact.file));
            } catch (Throwable legacyScanFailure) {
                nexus.core.NexusLogger.warn("legacy entry scan failed for "
                        + artifact.file.getFileName() + ": "
                        + legacyScanFailure.getClass().getSimpleName());
            }
        }
        // v4 F7：双端入口真实选择（与 Fabric Loader 环境语义一致）
        nexus.load.SideDetector.Env env = nexus.load.SideDetector.env();
        if (env == nexus.load.SideDetector.Env.CLIENT) {
            out.addAll(artifact.clientEntrypoints);
        }
        if (env == nexus.load.SideDetector.Env.SERVER_DEDICATED) {
            out.addAll(artifact.serverEntrypoints);
        }
        if (!artifact.clientEntrypoints.isEmpty() && env != nexus.load.SideDetector.Env.CLIENT) {
            nexus.core.NexusLogger.info("EntrypointInvoker: " + artifact.file.getFileName()
                    + " client entrypoints " + artifact.clientEntrypoints
                    + " skipped on " + env.label + " env (real env gating)");
        }
        if (!artifact.serverEntrypoints.isEmpty()
                && env != nexus.load.SideDetector.Env.SERVER_DEDICATED) {
            // 注意：server 键入口在 v3 曾并入 entrypoints 主列表（carpet 案例语义）；
            // v4 语义修正：主列表保留（服务端探测路径），客户端环境跳过由上面 env 判定
        }
        return out;
    }

    private static ProbeResult invoke(ModArtifact artifact, List<String> entries,
            URLClassLoader loader, NexusContext context, java.nio.file.Path selfJar) throws Exception {
        Thread.currentThread().setContextClassLoader(loader);
        // v5 修复：真实 fabric-loader 的 ModContainer 注入（lithium/carpet/c2me 的
        // getModContainer(id).orElseThrow() 空容器 NPE —— v4 轮真实堆栈）
        if (artifact.ecosystem.isFabricLike()) {
            try {
                String hostVer = null;
                nexus.translate.TranslationEngine engine = nexus.translate.TranslationEngine.get();
                if (engine != null) {
                    hostVer = engine.hostVersion();
                }
                nexus.load.FabricModRegistry.registerHost(hostVer);
                nexus.load.FabricModRegistry.register(artifact.modId, artifact.version,
                        artifact.file);
            } catch (Throwable injectFailed) {
                nexus.core.NexusLogger.warn("FabricModRegistry inject skipped: "
                        + injectFailed.getClass().getSimpleName());
            }
        }
        preloadMixinPlugins(artifact, loader);
        // v5 取证：入口调用前在 mod 上下文读回容器（区分注入丢失 vs 上下文差异）
        if (artifact.ecosystem.isFabricLike()) {
            try {
                Class<?> fl = Class.forName("net.fabricmc.loader.api.FabricLoader",
                        true, loader);
                Object inst = fl.getMethod("getInstance").invoke(null);
                Object opt = inst.getClass().getMethod("getModContainer", String.class)
                        .invoke(inst, artifact.modId);
                nexus.core.NexusLogger.info("FabricModRegistry pre-invoke: '"
                        + artifact.modId + "' via mod-loader=" + inst.getClass().getClassLoader()
                        + " -> " + (String.valueOf(opt).contains("Optional[") ? "PRESENT" : "ABSENT"));
            } catch (Throwable preCheck) {
                nexus.core.NexusLogger.warn("FabricModRegistry pre-invoke check failed: "
                        + preCheck.getClass().getSimpleName() + ": " + preCheck.getMessage());
            }
        }
        int invoked = 0;
        List<String> notes = new ArrayList<>();
        for (String entry : entries) {
            // 热修复 #4（Round 1 真实案例）：fabric "Class::method" 方法引用入口形态
            if (entry.contains("::")) {
                try {
                    String[] parts = entry.split("::");
                    Class<?> refClass = Class.forName(parts[0], true, loader);
                    Method ref = null;
                    // 热修复 #6（Round 2：carpet SERVER_INITIALIZER 形态）：
                    // 同名方法优先 0 参静态，其次任意参数的静态（可空实参），
                    // 最后实例方法（先构造实例）。
                    for (Method m : refClass.getDeclaredMethods()) {
                        if (m.getName().equals(parts[1]) && m.getParameterCount() == 0) {
                            ref = m;
                            break;
                        }
                    }
                    Object target = null;
                    if (ref == null) {
                        for (Method m : refClass.getDeclaredMethods()) {
                            if (m.getName().equals(parts[1])) {
                                ref = m;
                                if (!Modifier.isStatic(m.getModifiers())) {
                                    target = refClass.getDeclaredConstructor().newInstance();
                                }
                                break;
                            }
                        }
                    }
                    if (ref == null) {
                        // 热修复 #10（Round 3 实查：carpet.CarpetServer::SERVER_INITIALIZER
                        // 是 net.fabricmc.api.DedicatedServerModInitializer 类型的静态字段，
                        // 非方法引用）：静态字段入口——读字段实例并调用其 onInitialize 形态
                        try {
                            java.lang.reflect.Field field = null;
                            for (java.lang.reflect.Field f : refClass.getDeclaredFields()) {
                                if (f.getName().equals(parts[1]) && Modifier.isStatic(f.getModifiers())) {
                                    field = f;
                                    break;
                                }
                            }
                            if (field == null) {
                                notes.add(entry + " -> method-ref/field not found");
                                continue;
                            }
                            field.setAccessible(true);
                            Object initializer = field.get(null);
                            invoked++;
                            invokeInitializer(initializer, notes, entry);
                            continue;
                        } catch (Throwable t) {
                            notes.add(entry + " -> field-ref failed: " + diagnosticOf(t));
                            continue;
                        }
                    }
                    ref.setAccessible(true);
                    Object[] args = new Object[ref.getParameterCount()];
                    invoked++;
                    ref.invoke(target, args);
                    notes.add(entry + " -> method-ref invoked OK (" + ref + ")");
                    continue;
                } catch (Throwable t) {
                    notes.add(entry + " -> method-ref failed: " + diagnosticOf(t));
                    continue;
                }
            }
            Class<?> clazz;
            try {
                clazz = Class.forName(entry, true, loader);
            } catch (nexus.api.NexusProbeExitException blocked) {
                notes.add(entry + " -> exit attempt blocked by Nexus ExitGuard");
                continue;
            } catch (Throwable t) {
                notes.add(entry + " -> classload failed: " + diagnosticOf(t));
                continue;
            }
            // Nexus Shim 优先：实现了 nexus.api.NexusMod 即真实初始化
            if (NexusMod.class.isAssignableFrom(clazz)) {
                NexusMod mod = (NexusMod) clazz.getDeclaredConstructor().newInstance();
                String status = mod.onNexusLoad(context);
                invoked++;
                notes.add(entry + " -> NexusMod.onNexusLoad OK: " + status);
                continue;
            }
            // Fabric ModInitializer 形态：无参构造 + onInitialize()
            try {
                Object instance = clazz.getDeclaredConstructor().newInstance();
                Method onInit = null;
                for (Method m : clazz.getMethods()) {
                    if (m.getName().equals("onInitialize") && m.getParameterCount() == 0
                            && Modifier.isPublic(m.getModifiers())) {
                        onInit = m;
                        break;
                    }
                }
                boolean serverInit = false;
                if (onInit != null) {
                    onInit.invoke(instance);
                    invoked++;
                    notes.add(entry + " -> onInitialize OK");
                } else if (nexus.load.SideDetector.env()
                        == nexus.load.SideDetector.Env.SERVER_DEDICATED) {
                    // V9.5-R2：DedicatedServerModInitializer.onInitializeServer 此前从不
                    // 被调用（fabric.mod.json "server" 键入口类通常只实现该接口）。
                    for (Method m : clazz.getMethods()) {
                        if (m.getName().equals("onInitializeServer")
                                && m.getParameterCount() == 0
                                && Modifier.isPublic(m.getModifiers())) {
                            m.invoke(instance);
                            invoked++;
                            notes.add(entry + " -> onInitializeServer OK (dedicated env)");
                            serverInit = true;
                            break;
                        }
                    }
                }
                if (onInit != null || serverInit) {
                    continue;
                }
                // v3 生态补全：Quilt QSL ModInitializer（onInitialize(ModContainer)，真实签名）
                Method quiltInit = null;
                for (Method m : clazz.getMethods()) {
                    if (m.getName().equals("onInitialize") && m.getParameterCount() == 1
                            && Modifier.isPublic(m.getModifiers())
                            && m.getParameterTypes()[0].getName()
                                    .equals("org.quiltmc.loader.api.ModContainer")) {
                        quiltInit = m;
                        break;
                    }
                }
                if (quiltInit != null) {
                    Class<?> containerClass = quiltInit.getParameterTypes()[0];
                    // V9（T2-E）Quilt 垫片：留痕 + 语义默认值，绝不抛 UOE。
                    // 历史根因：v3-v8 的裸代理对 id() 之外的任何方法（metadata()/
                    // getRootPaths()/…）一律抛 UnsupportedOperationException，
                    // Quilt 模组在 onInitialize(ModContainer) 内首次触碰容器即瞬崩。
                    // 现按 V9 共享契约引用 nexus.runtime.BehaviorProbe（全 no-throw）：
                    // record("nexus.load.EntrypointInvoker.quiltModContainer", …) 留痕后
                    // 返回 instance()/typedDefault() 语义默认值。
                    Object container = java.lang.reflect.Proxy.newProxyInstance(
                            containerClass.getClassLoader(), new Class[] {containerClass},
                            (proxy, method, args) ->
                                    quiltContainerInvoke(artifact, proxy, method, args));
                    quiltInit.invoke(instance, container);
                    invoked++;
                    notes.add(entry + " -> QSL ModInitializer.onInitialize(ModContainer) OK");
                    continue;
                }
                invoked++;
                notes.add(entry + " -> instantiated (no onInitialize method)");
            } catch (Throwable t) {
                notes.add(entry + " -> init failed: " + diagnosticOf(t));
            }
        }
        if (invoked == 0) {
            return new ProbeResult(CompatVerdict.ISOLATED_PROBED, String.join("; ", notes));
        }
        boolean anyFailure = notes.stream().anyMatch(n -> n.contains("failed"));
        return new ProbeResult(anyFailure ? CompatVerdict.ISOLATED_PROBED : CompatVerdict.NEXUS_LOADED,
                String.join("; ", notes));
    }

    /**
     * V9（T2-E）：Quilt ModContainer 垫片回调 —— 留痕 + 语义默认值，绝不抛 UOE。
     *
     * 语义分层：
     *  - id()：真实 modId（真实数据，非垫片）；
     *  - Object 方法：hashCode/equals/toString 常规语义；
     *  - 其余方法：nexus.runtime.BehaviorProbe.record("nexus.load.
     *    EntrypointInvoker.quiltModContainer", 方法名->返回类型) 留痕后返回
     *    instance()/typedDefault() 语义默认值（全 no-throw 契约）。
     */
    private static Object quiltContainerInvoke(ModArtifact artifact, Object proxy,
            Method method, Object[] args) {
        String name = method.getName();
        if (name.equals("id")) {
            return artifact.modId;
        }
        if (method.getDeclaringClass() == Object.class) {
            if (name.equals("hashCode")) {
                return System.identityHashCode(proxy);
            }
            if (name.equals("equals")) {
                return proxy == args[0];
            }
            if (name.equals("toString")) {
                return "NexusQuiltModContainer(" + artifact.modId + ")";
            }
        }
        try {
            nexus.runtime.BehaviorProbe.record(
                    "nexus.load.EntrypointInvoker.quiltModContainer",
                    name + " -> " + method.getReturnType().getName());
        } catch (Throwable probeDown) {
            // 契约上 record 全 no-throw；此 catch 仅为极端防御（探针缺失/早期阶段），
            // 绝不改变垫片行为（仍返回语义默认值）。
            nexus.core.NexusLogger.warn("BehaviorProbe.record unavailable on Quilt shim: "
                    + probeDown.getClass().getSimpleName());
        }
        return quiltShimDefault(method.getReturnType());
    }

    /**
     * V9：返回类型的语义默认值。
     * 主径 typedDefault()（原生/包装零值、零长数组、List/Set/Map 空集合、
     * Optional.empty、其余类型内部本身会委托 instance() 反射尽力构造）；
     * 兜底径 instance()；契约上全 no-throw，双重 catch 后最终退 null
     * （引用类型 null 即 ABSENT 语义默认值，绝不抛）。
     * 原生类型本地零值兜底：代理层对原生返回 null 会直接 NPE，违反绝不抛铁律。
     */
    private static Object quiltShimDefault(Class<?> type) {
        if (type == void.class) {
            return null;
        }
        Object v = null;
        try {
            v = nexus.runtime.BehaviorProbe.typedDefault(type);
        } catch (Throwable primaryDown) {
            try {
                v = nexus.runtime.BehaviorProbe.instance(type);
            } catch (Throwable downToo) {
                v = null;
            }
        }
        if (v != null || !type.isPrimitive()) {
            return v;
        }
        if (type == boolean.class) {
            return Boolean.FALSE;
        }
        if (type == byte.class) {
            return (byte) 0;
        }
        if (type == short.class) {
            return (short) 0;
        }
        if (type == int.class) {
            return Integer.valueOf(0);
        }
        if (type == long.class) {
            return Long.valueOf(0L);
        }
        if (type == float.class) {
            return Float.valueOf(0f);
        }
        if (type == double.class) {
            return Double.valueOf(0d);
        }
        if (type == char.class) {
            return Character.valueOf('\0');
        }
        return Integer.valueOf(0);
    }

    /** 字段/方法引用持有的初始化器真实调用（onInitialize / onServerStartup / accept 形态探测）。 */
    private static void invokeInitializer(Object initializer, List<String> notes, String entry) {
        if (initializer == null) {
            notes.add(entry + " -> initializer field is null");
            return;
        }
        Class<?> c = initializer.getClass();
        for (Class<?> iface = c; iface != null; iface = iface.getSuperclass()) {
            for (Method m : iface.getMethods()) {
                String n = m.getName();
                if ((n.equals("onInitialize") || n.equals("onServerStartup"))
                        && m.getParameterCount() == 0) {
                    try {
                        m.invoke(initializer);
                        notes.add(entry + " -> initializer " + n + "() OK (" + c.getName() + ")");
                        return;
                    } catch (Throwable t) {
                        notes.add(entry + " -> initializer " + n + "() failed: " + diagnosticOf(t));
                        return;
                    }
                }
            }
        }
        notes.add(entry + " -> initializer has no onInitialize/onServerStartup");
    }

    /**
     * 热修复 #7（Round 2 真实案例：lithium "The mixin plugin did not initialize
     * the config!"）：mixin 配置的 plugin 类在入口点执行前真实预载——
     * 反射调用其 onLoad(String)（真实 mod 代码执行，配置状态由插件自身初始化，
     * 非任何伪造）。解析失败/无 plugin 静默跳过（真实路径维持）。
     *
     * <p>R4-9（R3-10 REQUESTS 1 落地）：本方法是第三方 mod mixin 配置的唯一
     * 流入点（artifact.mixinConfigs）——每个配置在插件预载前先经
     * MixinSupport.registerThirdPartyConfig 统一注册面（全仓唯一
     * Mixins.addConfiguration 收敛点，注册前 isRegistrationBlocked 门禁：
     * 冲突败方 MIXIN-SKIP 真跳过）。探测时序天然晚于 Guard.collect/analyze +
     * Handler.reconcile（NexusKernel boot 先扫描分析后启动探测线程），门禁对
     * 第三方同时可见持久化决策与本会话首轮仲裁败方；fabric 宿主委托形态由
     * 包装内 booted 判定自守（不重复注册宿主自管配置）。</p>
     */
    private static void preloadMixinPlugins(ModArtifact artifact, URLClassLoader loader) {
        for (String configName : artifact.mixinConfigs) {
            // R4-9：第三方 mixin 配置统一注册（addConfig 门禁 + MIXIN-SKIP 败方真跳过）
            nexus.mixin.MixinSupport.registerThirdPartyConfig(configName);
            try {
                java.io.InputStream in = loader.getResourceAsStream(configName);
                if (in == null) {
                    continue;
                }
                byte[] all = in.readAllBytes();
                in.close();
                String json = new String(all, java.nio.charset.StandardCharsets.UTF_8);
                // 极简提取 "plugin": "com.foo.Bar"（gson 不引入依赖面）
                java.util.regex.Matcher m = java.util.regex.Pattern
                        .compile("\"plugin\"\\s*:\\s*\"([^\"]+)\"").matcher(json);
                if (!m.find()) {
                    continue;
                }
                Class<?> pluginClass = Class.forName(m.group(1), true, loader);
                java.lang.reflect.Method onLoad = null;
                for (Method mm : pluginClass.getDeclaredMethods()) {
                    if (mm.getName().equals("onLoad") && mm.getParameterCount() == 1
                            && Modifier.isStatic(mm.getModifiers())) {
                        onLoad = mm;
                        break;
                    }
                }
                Object target = null;
                if (onLoad == null) {
                    for (Method mm : pluginClass.getDeclaredMethods()) {
                        if (mm.getName().equals("onLoad") && mm.getParameterCount() == 1) {
                            onLoad = mm;
                            if (!Modifier.isStatic(mm.getModifiers())) {
                                target = pluginClass.getDeclaredConstructor().newInstance();
                            }
                            break;
                        }
                    }
                }
                if (onLoad != null) {
                    onLoad.setAccessible(true);
                    onLoad.invoke(target, configName);
                    System.out.println("[NexusLoader] MixinPlugin preloaded for real: "
                            + pluginClass.getName() + ".onLoad(" + configName + ") static="
                            + Modifier.isStatic(onLoad.getModifiers()));
                }
            } catch (Throwable t) {
                System.out.println("[NexusLoader] MixinPlugin preload diagnostic (real state): "
                        + configName + " -> " + diagnosticOf(t));
            }
        }
    }

    /**
     * v6：诊断串（VerifyError 详情保真版）。
     * VerifyError 的 Location/Reason/Expected/Found 是多行消息——v5 只取首行导致
     * “Bad return type”定位无从下手（create/Jade/Mekanism-1.21 全家族卡在这）。
     * 现保留完整消息（去换行压缩为 "; "，上限 700 字），前几层跟因帧数加大。
     */
    public static String diagnosticOf(Throwable t) {
        if (t == null) {
            return "unknown";
        }
        // 热修复 #4b/#24（Round 1：InvocationTargetException 解包；Round 6：
        // servercore 的 ServiceConfigurationError 深链根因被吞）：全链跟因至根，
        // 输出按"层因"逐层拼接（绝不只留一层）。
        StringBuilder chain = new StringBuilder();
        Throwable cur = t;
        int depth = 0;
        while (cur != null && depth < 10) {
            if (chain.length() > 0) {
                chain.append(" <- ");
            }
            chain.append(classAndMsg(cur));
            chain.append(frames(cur, depth >= 3 ? 4 : (depth == 0 ? 6 : 2)));
            cur = cur.getCause();
            depth++;
        }
        return chain.toString();
    }

    /** v6：完整消息（多行压缩为 "; "，上限 700 字——VerifyError 的
     *  Location/Reason/Expected/Found 段全部保留）。 */
    private static String classAndMsg(Throwable t) {
        String msg = String.valueOf(t.getMessage()).replace("\r\n", "\n");
        int nl = msg.indexOf('\n');
        if (nl >= 0) {
            msg = msg.replace('\n', ';');
        }
        if (msg.length() > 700) {
            msg = msg.substring(0, 700);
        }
        return t.getClass().getName() + ": " + msg;
    }

    private static String frames(Throwable t, int n) {
        StringBuilder sb = new StringBuilder();
        StackTraceElement[] frames = t.getStackTrace();
        for (int i = 0; i < Math.min(n, frames.length); i++) {
            sb.append(" | ").append(frames[i]);
        }
        return sb.toString();
    }

    /** 兼容旧调用点（BukkitKernel 等经反射使用）。 */
    private static String legacySingleDiagnostic(Throwable t) {
        if (t == null) {
            return "unknown";
        }
        String msg = String.valueOf(t.getMessage());
        int nl = msg.indexOf('\n');
        if (nl >= 0) {
            msg = msg.substring(0, nl);
        }
        if (msg.length() > 180) {
            msg = msg.substring(0, 180);
        }
        StringBuilder sb = new StringBuilder(t.getClass().getName()).append(": ").append(msg);
        StackTraceElement[] frames = t.getStackTrace();
        for (int i = 0; i < Math.min(5, frames.length); i++) {
            sb.append(" | ").append(frames[i]);
        }
        return sb.toString();
    }
}
