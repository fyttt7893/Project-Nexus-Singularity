package nexus.selftest;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PrintStream;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.spongepowered.asm.mixin.MixinEnvironment;
import org.spongepowered.asm.mixin.Mixins;
import org.spongepowered.asm.mixin.extensibility.IRemapper;
import org.spongepowered.asm.mixin.refmap.IReferenceMapper;
import org.spongepowered.asm.mixin.refmap.RemappingReferenceMapper;

import nexus.core.NexusLogger;
import nexus.mixin.MixinSupport;
import nexus.mixin.TitleScreenMappings;
import nexus.translate.NexusIRemapper;

/**
 * SA-2.1：IRemapper 目标重映射端到端自检（纯 JVM，不启动游戏客户端）。
 *
 * <p>背景：V9.7 已落地 {@code mixin.env.remapRefMap=true} +
 * {@code resources/nexus-title-mojmap.refmap.json} + {@link NexusIRemapper}
 * 全量表（119771 条）。真实客户端日志出现 {@code [NEXUS] Mixin applied to fof}。本自检把
 * 同一条链路在纯 JVM 内可重复地跑一遍——真实 client jar（混淆宿主）只作为<b>类字节码
 * 资源</b>挂入隔离加载器（绝不定义 MC 类、绝不启动游戏），并<b>穿透到字节码层面</b>
 * 核验织入是否真正发生，而不只看 "bytes changed" 日志。</p>
 *
 * <p>运行方式：</p>
 * <pre>
 * java -cp "&lt;classes&gt;:dist/nexus-loader.jar:lib/*" -Dnexus.side=client \
 *      -Dnexus.selftest.clientJar=real_client/1.21.1/client-1.21.1.jar \
 *      nexus.selftest.IRemapperTargetRemapSelfTest
 * </pre>
 *
 * <p>断言面（任一失败 → {@code FAIL} + exit 1；属性缺失 → {@code SKIP} + exit 0）：</p>
 * <ol>
 *   <li>隔离环境：client jar 挂入 {@code URLClassLoader(parent=平台加载器)} 并设为 TCCL
 *       （MixinSupport/TitleScreenConfigPlugin/NexusMixinService 的宿主资源可见性均经 TCCL
 *       判定）；{@code -Dnexus.side=client}（若未设）；宿主版本取 jar 内 {@code version.json}
 *       的 {@code id}（回退文件名特征），{@code nexus.baseGameVersion} 未设时据此预置；boot 前
 *       确认混淆 TitleScreen 类资源可见；</li>
 *   <li>{@code MixinSupport.boot()}（幂等守卫，仅一次）后 {@code isActive()} 必须为 true
 *       （boot 失败会降级为仅隔离模式，此处直接 FAIL）；</li>
 *   <li>{@code NexusIRemapper.active() != null} 且 {@code mappingCount() >= 1000}；</li>
 *   <li>{@code MixinEnvironment.getCurrentEnvironment().getRemappers()} 链（反射遍历
 *       {@code RemapperChain.remappers}）含同一 {@code NexusIRemapper} 实例（任务规格断言）；
 *       另报告 PREINIT/INIT/DEFAULT 各 phase 链的挂载情况，并在<b>实际挂载</b>的链上核验
 *       {@code map/mapMethodName} 链式分发结果与直接调用一致；</li>
 *   <li>{@code NexusIRemapper.active().map(TitleScreen) == "fof"}、
 *       {@code mapMethodName(TitleScreen|"fof", "init", "()V") == "aT_"}（期望值按宿主版本取自
 *       {@link TitleScreenMappings}，1.21.1 即 fof/aT_）；</li>
 *   <li>织入（先行，因首次 transform 同时触发 Mixin 懒 PREPARE）：从 client jar 读
 *       {@code fof.class} 原始字节 → {@code MixinSupport.transform("fof", bytes)} → 断言输出
 *       字节 != 输入、仍是合法 class 文件、含注入处理器 {@code nexus$onInit}，日志（内存标记 +
 *       stdout 捕获双证据）含 {@code "[NEXUS] Mixin applied to fof"}；<b>穿透核验</b>：用
 *       JDK-only 的 class 文件扫描器确认输出中 init 方法（{@code aT_()V}）的 code 里确实存在
 *       对合并后的 {@code handler$...$nexus$onInit} 的 invoke 调用——"处理器被合并进类"不等于
 *       "注入点被织入"，{@code defaultRequire=0} 会让目标方法未解析时静默零注入；非白名单类
 *       对照直通（同一 byte[] 引用）；</li>
 *   <li>Mixin 真实注册面：title shard {@code nexus-title-mojmap.mixins.json} 已注册、obf shard
 *       未注册（单注入不变量）；其 refMapper 为 {@link RemappingReferenceMapper}（remapRefMap=true
 *       + 非默认 refmap JSON 的包装证据）；反射调用已注册配置的
 *       {@code MixinConfig.remapClassName(<mixin 类名>, TitleScreen)}（与
 *       {@code MixinInfo.remapClassName} 完全同一入口/同一 context）须得 {@code "fof"}；
 *       PREPARE 期 mixin 目标须解析到 obf 类（{@code getMixinsFor("fof")} 非空）；</li>
 *   <li>幂等：二次 {@code boot()} 无副作用（同一 remapper 实例、链长度不变）。</li>
 * </ol>
 *
 * <p>约束：JDK-only + nexus/mixin 类（字节码核验为只读扫描，不手写 ASM、不修改任何
 * net/minecraft 类）；不启动游戏。</p>
 */
public final class IRemapperTargetRemapSelfTest {

    private static final String TAG = "[IREMAPPER-TARGET-REMAP] ";
    private static final String JAR_PROPERTY = "nexus.selftest.clientJar";
    private static final String MOJMAP_TITLE = "net.minecraft.client.gui.screens.TitleScreen";
    private static final String MOJMAP_TITLE_INTERNAL = "net/minecraft/client/gui/screens/TitleScreen";
    private static final String TITLE_SHARD = "nexus-title-mojmap.mixins.json";
    private static final String OBF_SHARD = "nexus-title-obf.mixins.json";
    /** title shard 内唯一的 mixin（{@code MixinInfo.remapClassName} 以 mixin 类名作 refmap context）。 */
    private static final String TITLE_MIXIN = "nexus.mixin.client.MixinTitleScreen";
    private static final String INJECTED_HANDLER_SUFFIX = "nexus$onInit";
    private static final byte[] INJECTED_HANDLER = INJECTED_HANDLER_SUFFIX.getBytes(StandardCharsets.UTF_8);
    /** 1.21.1 官方混淆宿主的任务规格值（TitleScreen→fof，init→aT_）。 */
    private static final String EXPECTED_OBF_TITLE_1_21_1 = "fof";
    private static final String EXPECTED_OBF_INIT_1_21_1 = "aT_";
    private static final String APPLIED_MARKER_PREFIX = "[NEXUS] Mixin applied to ";

    private static final Pattern VERSION_JSON_ID = Pattern.compile("\"id\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern FILE_VERSION =
            Pattern.compile("(\\d+\\.\\d+(?:\\.\\d+)?)(-pre\\d+|-rc\\d+)?");

    private final List<String> failures = new ArrayList<>();
    private int passed;

    private IRemapperTargetRemapSelfTest() {
    }

    public static void main(String[] args) {
        int code = new IRemapperTargetRemapSelfTest().run();
        System.exit(code);
    }

    // ==================== 主流程 ====================

    private int run() {
        String jarProp = System.getProperty(JAR_PROPERTY);
        if (jarProp == null || jarProp.trim().isEmpty()) {
            info("SKIP: -D" + JAR_PROPERTY + "=<client jar> not set "
                    + "(point it at a real obfuscated client jar, e.g. "
                    + "real_client/1.21.1/client-1.21.1.jar, to run this check)");
            System.out.println("IREMAPPER-TARGET-REMAP SELFTEST: SKIP");
            return 0;
        }
        Path clientJar = Paths.get(jarProp.trim()).toAbsolutePath().normalize();
        if (!check(Files.isRegularFile(clientJar), "client jar exists: " + clientJar)) {
            return finish("client-jar-missing");
        }
        ClassLoader previousTccl = Thread.currentThread().getContextClassLoader();
        PrintStream previousOut = System.out;
        try (ClientJarLoader clientLoader = new ClientJarLoader(clientJar)) {
            // 隔离宿主：client jar 仅作为资源/字节码源对 TCCL 可见（绝不定义 MC 类）
            Thread.currentThread().setContextClassLoader(clientLoader);
            return runInIsolation(clientJar, clientLoader, previousOut);
        } catch (Throwable t) {
            failures.add("unexpected exception: " + t);
            t.printStackTrace(previousOut);
            return finish("exception");
        } finally {
            System.setOut(previousOut);
            Thread.currentThread().setContextClassLoader(previousTccl);
        }
    }

    private int runInIsolation(Path clientJar, ClientJarLoader clientLoader, PrintStream previousOut)
            throws Exception {
        // ---- 1. 隔离环境 ----
        if (System.getProperty("nexus.side") == null) {
            System.setProperty("nexus.side", "client");
        }
        String[] version = resolveHostVersion(clientJar);
        if (System.getProperty("nexus.baseGameVersion") == null && version[0] != null) {
            System.setProperty("nexus.baseGameVersion", version[0]);
        }
        String hostVersion = System.getProperty("nexus.baseGameVersion");
        String expectedTarget = TitleScreenMappings.target(hostVersion);
        String expectedInit = TitleScreenMappings.init(hostVersion);
        if (expectedTarget == null || expectedInit == null) {
            expectedTarget = EXPECTED_OBF_TITLE_1_21_1;
            expectedInit = EXPECTED_OBF_INIT_1_21_1;
        }
        info("isolated host: clientJar=" + clientJar.getFileName()
                + ", version=" + hostVersion + " (" + version[1] + ")"
                + ", side=" + System.getProperty("nexus.side")
                + ", expected TitleScreen=" + expectedTarget + ", init=" + expectedInit
                + ", remapRefMap(before boot)=" + System.getProperty("mixin.env.remapRefMap"));
        byte[] input = clientLoader.readClassBytes(expectedTarget + ".class");
        check(input != null && input.length > 0, "obfuscated host class visible via isolated "
                + "loader before boot: " + expectedTarget + ".class ("
                + (input == null ? 0 : input.length) + "B)");
        if (input == null) {
            return finish("host-class-invisible");
        }
        // 字节码扫描器自检（阳性对照：原始 fof 的 init 方法内不含 handler 调用；能识别已有调用）
        Set<String> originalCalls = invokedInMethod(input, expectedInit, "()V");
        check(originalCalls != null && !originalCalls.isEmpty(), "classfile scanner parsed original "
                + expectedTarget + "." + expectedInit + "()V (" + originalCalls.size() + " distinct call sites)");
        check(originalCalls != null && !hasHandlerCall(originalCalls), "original " + expectedInit
                + "()V has no nexus$onInit handler call (pre-condition)");

        // ---- 2. Mixin 引导（幂等守卫：全程仅此一次有效 boot）----
        MixinSupport.boot();
        if (!check(MixinSupport.isActive(), "MixinSupport.boot() -> isActive() (transformer captured, "
                + "boot not degraded)")) {
            return finish("mixin-inactive");
        }

        // ---- 3a. IRemapper 已挂载且为全量表 ----
        NexusIRemapper remapper = NexusIRemapper.active();
        check(remapper != null, "NexusIRemapper.active() != null");
        if (remapper == null) {
            return finish("remapper-null");
        }
        check(remapper.mappingCount() >= 1000, "NexusIRemapper.mappingCount() = "
                + remapper.mappingCount() + " (>= 1000, SA-1.1 full table expected)");

        // ---- 3e（先行）. 织入：fof.class 原始字节 -> MixinSupport.transform ----
        // 首次 transformClassBytes 同时触发 Mixin 的懒 PREPARE（Preparing mixins for
        // MixinEnvironment[DEFAULT] -> 配置 onLoad/refmap 读取 -> MixinInfo 目标解析），
        // 因此必须先于 3d 的配置面反射断言。
        String marker = APPLIED_MARKER_PREFIX + expectedTarget;
        check(!NexusLogger.containsMarker(marker), "marker absent before transform: " + marker);
        ByteArrayOutputStream stdoutCapture = new ByteArrayOutputStream();
        System.setOut(new PrintStream(new TeeOutputStream(previousOut, stdoutCapture), true));
        byte[] output;
        try {
            output = MixinSupport.transform(expectedTarget, input);
            System.out.flush();
        } finally {
            System.setOut(previousOut);
        }
        check(output != null && output != input && !Arrays.equals(output, input),
                "MixinSupport.transform(" + expectedTarget + ") rewrote bytecode: "
                + input.length + "B -> " + (output == null ? 0 : output.length) + "B");
        check(NexusLogger.containsMarker(marker), "log marker present after transform ("
                + "NexusLogger.containsMarker): " + marker);
        String captured = new String(stdoutCapture.toByteArray(), StandardCharsets.UTF_8);
        check(captured.contains(marker), "stdout capture contains: " + marker);
        if (output != null) {
            check(isClassFile(output), "output is a class file (magic CAFEBABE)");
            check(contains(output, INJECTED_HANDLER), "output constant pool contains injected handler"
                    + " name " + INJECTED_HANDLER_SUFFIX + " (handler method merged from " + TITLE_MIXIN + ")");
            // 穿透核验：init 方法 code 内必须真正出现对 handler 的 invoke（仅合并 handler 不算织入）
            Set<String> initCalls = invokedInMethod(output, expectedInit, "()V");
            check(initCalls != null && hasHandlerCall(initCalls), "INJECTION VERIFIED IN BYTECODE: "
                    + expectedTarget + "." + expectedInit + "()V invokes a merged handler$...$"
                    + INJECTED_HANDLER_SUFFIX + " (actual call sites in " + expectedInit + "()V: "
                    + (initCalls == null ? "<unparsed>" : initCalls) + ")");
        }
        check(NexusLogger.containsMarker("F3 GUI mixin applied: " + TITLE_MIXIN + " -> " + expectedTarget),
                "TitleScreenConfigPlugin postApply marker: F3 GUI mixin applied: " + TITLE_MIXIN
                + " -> " + expectedTarget);
        byte[] control = MixinSupport.transform("com.example.NotATransformTarget", input);
        check(control == input, "control: non-whitelisted class passes through unchanged "
                + "(same byte[] reference)");

        // ---- 3b. RemapperChain 挂载面（反射遍历）----
        MixinEnvironment current = MixinEnvironment.getCurrentEnvironment();
        Object currentChain = current.getRemappers();
        List<?> currentRemappers = chainRemappers(currentChain);
        check(currentRemappers.contains(remapper), "MixinEnvironment.getCurrentEnvironment() [phase="
                + current.getPhase() + "].getRemappers() contains NexusIRemapper instance (chain size="
                + currentRemappers.size() + ") -- configs/injectors read THIS chain");
        Object mountedChain = null;
        List<?> mountedRemappers = new ArrayList<>();
        String mountedPhase = "none";
        for (MixinEnvironment.Phase phase : new MixinEnvironment.Phase[] {
                MixinEnvironment.Phase.PREINIT, MixinEnvironment.Phase.INIT,
                MixinEnvironment.Phase.DEFAULT}) {
            try {
                Object chain = MixinEnvironment.getEnvironment(phase).getRemappers();
                List<?> list = chainRemappers(chain);
                info("phase " + phase + " remapper chain: size=" + list.size()
                        + ", contains NexusIRemapper=" + list.contains(remapper));
                if (list.contains(remapper) && mountedChain == null) {
                    mountedChain = chain;
                    mountedRemappers = list;
                    mountedPhase = phase.toString();
                }
            } catch (Throwable t) {
                info("phase " + phase + " has no environment (" + t.getClass().getSimpleName() + ")");
            }
        }
        check(mountedChain != null, "NexusIRemapper mounted on a MixinEnvironment RemapperChain "
                + "(mounted phase=" + mountedPhase + ")");
        if (mountedChain != null) {
            IRemapper chain = (IRemapper) mountedChain;
            String chainClass = chain.map(MOJMAP_TITLE);
            check(expectedTarget.equals(chainClass), "mounted chain [" + mountedPhase + "].map("
                    + MOJMAP_TITLE + ") = " + chainClass + " (expected " + expectedTarget + ")");
            String chainInit = chain.mapMethodName(expectedTarget, "init", "()V");
            check(expectedInit.equals(chainInit), "mounted chain [" + mountedPhase + "].mapMethodName("
                    + expectedTarget + ", init, ()V) = " + chainInit + " (expected " + expectedInit + ")");
        }

        // ---- 3c. 直接调用语义（MixinConfig.remapClassName 的等价物）----
        String mappedClass = remapper.map(MOJMAP_TITLE);
        check(expectedTarget.equals(mappedClass), "NexusIRemapper.map(" + MOJMAP_TITLE + ") = "
                + mappedClass + " (expected " + expectedTarget + ")");
        check(expectedTarget.equals(remapper.map(MOJMAP_TITLE_INTERNAL)),
                "NexusIRemapper.map(internal form) = " + expectedTarget);
        String mappedInit = remapper.mapMethodName(MOJMAP_TITLE, "init", "()V");
        check(expectedInit.equals(mappedInit), "NexusIRemapper.mapMethodName(" + MOJMAP_TITLE
                + ", init, ()V) = " + mappedInit + " (expected " + expectedInit + ")");
        String mappedInitObfOwner = remapper.mapMethodName(expectedTarget, "init", "()V");
        check(expectedInit.equals(mappedInitObfOwner), "NexusIRemapper.mapMethodName("
                + expectedTarget + ", init, ()V) = " + mappedInitObfOwner + " (obf-owner key)");

        // ---- 3d. Mixin 真实注册面：title shard + RemappingReferenceMapper + MixinConfig.remapClassName ----
        Map<String, Object> configs = registeredConfigs();
        info("registered mixin configs: " + configs.keySet());
        Object titleConfig = configs.get(TITLE_SHARD);
        check(titleConfig != null, "title shard registered: " + TITLE_SHARD + " (V9.7 IRemapper path)");
        check(!configs.containsKey(OBF_SHARD), "obf shard NOT registered: " + OBF_SHARD
                + " (single-injection invariant)");
        if (titleConfig != null) {
            IReferenceMapper refMapper = (IReferenceMapper) invoke(titleConfig, "getReferenceMapper",
                    new Class<?>[0]);
            check(refMapper instanceof RemappingReferenceMapper, "title shard refMapper is "
                    + RemappingReferenceMapper.class.getSimpleName() + " (remapRefMap=true + non-default "
                    + "refmap JSON): actual=" + (refMapper == null ? "null" : refMapper.getClass().getName())
                    + ", status=" + (refMapper == null ? "?" : refMapper.getStatus()));
            Object effectiveChain = refMapper instanceof RemappingReferenceMapper
                    ? field(refMapper, "remapper") : null;
            info("RemappingReferenceMapper delegates to the " + phaseOf(effectiveChain)
                    + " environment's RemapperChain (identity=" + (effectiveChain == currentChain)
                    + " of current)");
            String viaConfig = (String) invoke(titleConfig, "remapClassName",
                    new Class<?>[] {String.class, String.class}, TITLE_MIXIN, MOJMAP_TITLE);
            check(expectedTarget.equals(viaConfig), "MixinConfig.remapClassName(" + TITLE_MIXIN
                    + ", " + MOJMAP_TITLE + ") = " + viaConfig + " (expected " + expectedTarget
                    + "; same entry/context as MixinInfo.remapClassName during PREPARE)");
            List<?> mixinsForObf = (List<?>) invoke(titleConfig, "getMixinsFor",
                    new Class<?>[] {String.class}, expectedTarget);
            check(mixinsForObf != null && !mixinsForObf.isEmpty(), "PREPARE resolved mixin target: "
                    + "getMixinsFor(" + expectedTarget + ") = " + size(mixinsForObf) + " (expected >= 1)");
        }

        // ---- 4. boot 幂等 ----
        MixinSupport.boot();
        check(MixinSupport.isActive() && NexusIRemapper.active() == remapper, "second boot() is a "
                + "no-op (same remapper instance, mixin still active)");
        check(chainRemappers(MixinEnvironment.getCurrentEnvironment().getRemappers()).size()
                == currentRemappers.size(), "current RemapperChain size unchanged after second boot() ("
                + currentRemappers.size() + ")");
        return finish(null);
    }

    // ==================== 结果 ====================

    private int finish(String reason) {
        if (failures.isEmpty()) {
            NexusIRemapper r = NexusIRemapper.active();
            System.out.println("IREMAPPER-TARGET-REMAP SELFTEST: PASS (checks=" + passed
                    + ", mappings=" + (r == null ? -1 : r.mappingCount())
                    + ", host=" + System.getProperty("nexus.baseGameVersion") + ")");
            return 0;
        }
        for (String f : failures) {
            System.out.println(TAG + "FAIL : " + f);
        }
        System.out.println("IREMAPPER-TARGET-REMAP SELFTEST: FAIL (checks=" + (passed + failures.size())
                + ", failed=" + failures.size() + (reason == null ? "" : ", stage=" + reason) + ")");
        return 1;
    }

    private boolean check(boolean ok, String what) {
        if (ok) {
            passed++;
            System.out.println(TAG + "ok   : " + what);
        } else {
            failures.add(what);
        }
        return ok;
    }

    private static void info(String what) {
        System.out.println(TAG + "info : " + what);
    }

    // ==================== Mixin 反射工具 ====================

    /** 反射遍历 RemapperChain 的私有 remappers 列表（失败返回空表并记录原因）。 */
    private List<?> chainRemappers(Object chain) {
        try {
            return (List<?>) field(chain, "remappers");
        } catch (Throwable t) {
            failures.add("RemapperChain traversal failed: " + t);
            return new ArrayList<>();
        }
    }

    /** 已注册 mixin 配置：name -> MixinConfig（优先 Config.allConfigs，回退 Mixins.getConfigs()）。 */
    @SuppressWarnings("unchecked")
    private static Map<String, Object> registeredConfigs() throws Exception {
        Map<String, Object> out = new java.util.LinkedHashMap<>();
        try {
            Field all = Class.forName("org.spongepowered.asm.mixin.transformer.Config")
                    .getDeclaredField("allConfigs");
            all.setAccessible(true);
            for (Map.Entry<?, ?> e : ((Map<?, ?>) all.get(null)).entrySet()) {
                out.put(String.valueOf(e.getKey()), invoke(e.getValue(), "getConfig", new Class<?>[0]));
            }
        } catch (Throwable t) {
            info("Config.allConfigs unavailable (" + t.getClass().getSimpleName() + "), falling back"
                    + " to Mixins.getConfigs()");
        }
        for (Object c : Mixins.getConfigs()) {
            String name = (String) invoke(c, "getName", new Class<?>[0]);
            out.put(name, invoke(c, "getConfig", new Class<?>[0]));
        }
        return out;
    }

    private static String phaseOf(Object chain) {
        for (MixinEnvironment.Phase phase : new MixinEnvironment.Phase[] {
                MixinEnvironment.Phase.PREINIT, MixinEnvironment.Phase.INIT,
                MixinEnvironment.Phase.DEFAULT}) {
            try {
                if (MixinEnvironment.getEnvironment(phase).getRemappers() == chain) {
                    return phase.toString();
                }
            } catch (Throwable ignored) {
                // NOT_INITIALISED 等无环境 phase
            }
        }
        return "<unknown>";
    }

    private static Object field(Object target, String name) throws Exception {
        Field f = target.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(target);
    }

    private static Object invoke(Object target, String name, Class<?>[] types, Object... args)
            throws Exception {
        Method m = target.getClass().getDeclaredMethod(name, types);
        m.setAccessible(true);
        try {
            return m.invoke(target, args);
        } catch (InvocationTargetException e) {
            Throwable cause = e.getCause();
            throw cause instanceof Exception ? (Exception) cause : e;
        }
    }

    private static int size(List<?> list) {
        return list == null ? -1 : list.size();
    }

    // ==================== JDK-only class 文件扫描（只读） ====================

    /**
     * 收集类文件中指定方法 code 内全部 {@code invoke*} 调用点（"owner.name"）。JDK-only 的
     * 最小 class 文件解析：常量池 + 方法表 + Code 属性 + 指令长度表遍历；任何解析失败返回
     * null（调用方按 FAIL 处理，绝不误判为"无调用"）。
     */
    private static Set<String> invokedInMethod(byte[] clazz, String methodName, String methodDesc) {
        try {
            DataInputStream in = new DataInputStream(new ByteArrayInputStream(clazz));
            in.readInt();                                   // magic
            in.readUnsignedShort();                         // minor
            in.readUnsignedShort();                         // major
            int cpCount = in.readUnsignedShort();
            String[] utf8 = new String[cpCount];
            int[] classRef = new int[cpCount];
            int[] natName = new int[cpCount];
            int[] memberClass = new int[cpCount];
            int[] memberNat = new int[cpCount];
            for (int i = 1; i < cpCount; i++) {
                int tag = in.readUnsignedByte();
                switch (tag) {
                    case 1:
                        utf8[i] = in.readUTF();
                        break;
                    case 3:
                    case 4:
                        in.skipBytes(4);
                        break;
                    case 5:
                    case 6:
                        in.skipBytes(8);
                        i++;                                // long/double 占两个槽
                        break;
                    case 7:
                        classRef[i] = in.readUnsignedShort();
                        break;
                    case 8:
                    case 16:
                    case 19:
                    case 20:
                        in.skipBytes(2);
                        break;
                    case 9:
                    case 10:
                    case 11:
                        memberClass[i] = in.readUnsignedShort();
                        memberNat[i] = in.readUnsignedShort();
                        break;
                    case 12:
                        natName[i] = in.readUnsignedShort();
                        in.skipBytes(2);                    // descriptor index
                        break;
                    case 15:
                        in.skipBytes(3);
                        break;
                    case 17:
                    case 18:
                        in.skipBytes(4);
                        break;
                    default:
                        return null;                       // 未知常量池标签：拒绝猜测
                }
            }
            in.skipBytes(2);                                // access_flags
            in.skipBytes(2);                                // this_class
            in.skipBytes(2);                                // super_class
            int interfaces = in.readUnsignedShort();
            in.skipBytes(2 * interfaces);
            skipMembers(in, in.readUnsignedShort());        // fields
            int methods = in.readUnsignedShort();
            for (int i = 0; i < methods; i++) {
                in.skipBytes(2);                            // access_flags
                int nameIdx = in.readUnsignedShort();
                int descIdx = in.readUnsignedShort();
                boolean wanted = methodName.equals(utf8[nameIdx]) && methodDesc.equals(utf8[descIdx]);
                int attributes = in.readUnsignedShort();
                for (int j = 0; j < attributes; j++) {
                    String attrName = utf8[in.readUnsignedShort()];
                    int len = in.readInt();
                    if (wanted && "Code".equals(attrName)) {
                        in.skipBytes(4);                    // max_stack, max_locals
                        byte[] code = new byte[in.readInt()];
                        in.readFully(code);
                        return scanInvokes(code, utf8, classRef, natName, memberClass, memberNat);
                    }
                    in.skipBytes(len);
                }
            }
            return null;                                   // 方法不存在
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    private static void skipMembers(DataInputStream in, int count) throws IOException {
        for (int i = 0; i < count; i++) {
            in.skipBytes(6);                                // access, name, descriptor
            int attributes = in.readUnsignedShort();
            for (int j = 0; j < attributes; j++) {
                in.skipBytes(2);                            // attribute name index
                in.skipBytes(in.readInt());
            }
        }
    }

    private static Set<String> scanInvokes(byte[] code, String[] utf8, int[] classRef, int[] natName,
            int[] memberClass, int[] memberNat) {
        Set<String> calls = new HashSet<>();
        int pc = 0;
        while (pc < code.length) {
            int op = code[pc] & 0xFF;
            int len = instructionLength(op, code, pc);
            if (len <= 0) {
                return calls;                               // 不可解析指令：返回已收集部分（保守）
            }
            if (op >= 0xB6 && op <= 0xB9) {                 // invokevirtual/special/static/interface
                int idx = ((code[pc + 1] & 0xFF) << 8) | (code[pc + 2] & 0xFF);
                String owner = utf8[classRef[memberClass[idx]]];
                String name = utf8[natName[memberNat[idx]]];
                if (owner != null && name != null) {
                    calls.add(owner + "." + name);
                }
            }
            pc += len;
        }
        return calls;
    }

    /** JVM 指令长度（含 tableswitch/lookupswitch 对齐与 wide 变长）。 */
    private static int instructionLength(int op, byte[] code, int pc) {
        switch (op) {
            case 0x10:                                     // bipush
            case 0x12:                                     // ldc
            case 0x15: case 0x16: case 0x17: case 0x18: case 0x19: // iload..aload
            case 0x36: case 0x37: case 0x38: case 0x39: case 0x3A: // istore..astore
            case 0xA9:                                     // ret
                return 2;
            case 0x11:                                     // sipush
            case 0x13: case 0x14:                          // ldc_w, ldc2_w
            case 0x84:                                     // iinc
            case 0x99: case 0x9A: case 0x9B: case 0x9C: case 0x9D: case 0x9E: // ifeq..ifle
            case 0x9F: case 0xA0: case 0xA1: case 0xA2: case 0xA3: case 0xA4: // if_icmpeq..if_icmple
            case 0xA5: case 0xA6:                          // if_acmpeq, if_acmpne
            case 0xA7: case 0xA8:                          // goto, jsr
            case 0xB2: case 0xB3: case 0xB4: case 0xB5:    // getstatic..putfield
            case 0xB6: case 0xB7: case 0xB8:               // invokevirtual/special/static
            case 0xBB:                                     // new
            case 0xBD: case 0xC0: case 0xC1:               // anewarray, checkcast, instanceof
            case 0xC6: case 0xC7:                          // ifnull, ifnonnull
                return 3;
            case 0xB9: case 0xBA:                          // invokeinterface, invokedynamic
                return 5;
            case 0xC5:                                     // multianewarray (index, dimensions)
                return 4;
            case 0xC8: case 0xC9:                          // goto_w, jsr_w
                return 5;
            case 0xAA: {                                   // tableswitch: pad to 4, default, low, high, offsets
                int p = (pc + 4) & ~3;
                int low = ints(code, p + 4);
                int high = ints(code, p + 8);
                return p - pc + 12 + 4 * (high - low + 1);
            }
            case 0xAB: {                                   // lookupswitch: pad to 4, default, npairs, pairs
                int p = (pc + 4) & ~3;
                int npairs = ints(code, p + 4);
                return p - pc + 8 + 8 * npairs;
            }
            case 0xC4: {                                   // wide
                int next = code[pc + 1] & 0xFF;
                return next == 0x84 ? 6 : 4;               // iinc: 2 bytes index + 2 bytes const
            }
            default:
                return 1;                                  // 其余均为无操作数单字节指令
        }
    }

    private static int ints(byte[] code, int off) {
        return ((code[off] & 0xFF) << 24) | ((code[off + 1] & 0xFF) << 16)
                | ((code[off + 2] & 0xFF) << 8) | (code[off + 3] & 0xFF);
    }

    private static boolean hasHandlerCall(Set<String> calls) {
        if (calls == null) {
            return false;
        }
        for (String c : calls) {
            if (c.endsWith("." + INJECTED_HANDLER_SUFFIX) || c.contains("$" + INJECTED_HANDLER_SUFFIX)) {
                return true;
            }
        }
        return false;
    }

    // ==================== 通用工具 ====================

    /** 隔离宿主加载器：client jar 对其可见（parent = 平台加载器），仅作资源/字节码源。 */
    private static final class ClientJarLoader extends URLClassLoader {
        ClientJarLoader(Path jar) throws IOException {
            super(new URL[] {jar.toUri().toURL()}, ClassLoader.getPlatformClassLoader());
        }

        byte[] readClassBytes(String resource) {
            try (InputStream in = getResourceAsStream(resource)) {
                return in == null ? null : readAll(in);
            } catch (IOException e) {
                return null;
            }
        }
    }

    /** stdout 双路输出：原 stdout + 内存捕获（供日志标记断言）。 */
    private static final class TeeOutputStream extends OutputStream {
        private final OutputStream original;
        private final OutputStream capture;

        TeeOutputStream(OutputStream original, OutputStream capture) {
            this.original = original;
            this.capture = capture;
        }

        @Override
        public void write(int b) throws IOException {
            original.write(b);
            capture.write(b);
        }

        @Override
        public void write(byte[] b, int off, int len) throws IOException {
            original.write(b, off, len);
            capture.write(b, off, len);
        }

        @Override
        public void flush() throws IOException {
            original.flush();
            capture.flush();
        }
    }

    private static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) {
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }

    private static boolean isClassFile(byte[] data) {
        return data != null && data.length >= 8 && (data[0] & 0xFF) == 0xCA && (data[1] & 0xFF) == 0xFE
                && (data[2] & 0xFF) == 0xBA && (data[3] & 0xFF) == 0xBE;
    }

    private static boolean contains(byte[] data, byte[] pattern) {
        if (data == null || pattern == null || pattern.length == 0 || data.length < pattern.length) {
            return false;
        }
        outer:
        for (int i = 0; i <= data.length - pattern.length; i++) {
            for (int j = 0; j < pattern.length; j++) {
                if (data[i + j] != pattern[j]) {
                    continue outer;
                }
            }
            return true;
        }
        return false;
    }

    /** 宿主版本：jar 内 version.json 的 id（权威）→ 回退文件名版本特征（VersionDetector L4 同型）。 */
    private static String[] resolveHostVersion(Path jar) {
        try (JarFile jf = new JarFile(jar.toFile())) {
            JarEntry entry = jf.getJarEntry("version.json");
            if (entry != null) {
                try (InputStream in = jf.getInputStream(entry)) {
                    Matcher m = VERSION_JSON_ID.matcher(new String(readAll(in), StandardCharsets.UTF_8));
                    if (m.find()) {
                        return new String[] {m.group(1), "version.json id"};
                    }
                }
            }
        } catch (IOException ignored) {
            // 无 version.json：回退文件名特征
        }
        Matcher m = FILE_VERSION.matcher(jar.getFileName().toString());
        if (m.find()) {
            return new String[] {m.group(1), "jar file name"};
        }
        return new String[] {null, "unresolved"};
    }
}
