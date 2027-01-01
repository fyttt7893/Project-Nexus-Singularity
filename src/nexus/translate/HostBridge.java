package nexus.translate;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 宿主桥：mojmap 名称 -> 宿主 obfuscated 运行时类的反射门面。
 *
 * 一切方法/字段名均来自宿主版本官方 ProGuard 映射（ProguardMappings），
 * 解析失败即返回 null / 抛 IllegalStateException（绝不臆造名字）。
 */
public final class HostBridge {

    private final ProguardMappings mappings;
    private volatile ClassLoader hostLoader;
    /** mojmap FQCN -> Class（宿主 obf 类）。 */
    private final Map<String, Class<?>> classCache = new ConcurrentHashMap<>();
    /** 调用方法句柄缓存：key = class/method/desc。 */
    private final Map<String, Method> methodCache = new ConcurrentHashMap<>();

    private volatile Object dedicatedServer;
    private volatile Object commands; // net.minecraft.commands.Commands 实例
    static int diagN;

    public HostBridge(ProguardMappings mappings) {
        this(mappings, ClassLoader.getSystemClassLoader());
    }

    public HostBridge(ProguardMappings mappings, ClassLoader hostLoader) {
        this.mappings = mappings;
        this.hostLoader = hostLoader;
    }

    // ---------- 类解析 ----------

    /** mojmap FQCN -> 宿主 obf Class；缺失返回 null（不抛异常，便于配方探测）。 */
    public Class<?> mcClass(String mojmapFqcn) {
        Class<?> hit = classCache.get(mojmapFqcn);
        if (hit != null) {
            return hit == NullType.class ? null : hit;
        }
        Class<?> resolved;
        String obf = mappings.obfInternal(mojmapFqcn);
        if (obf == null) {
            resolved = NullType.class;
        } else {
            try {
                resolved = Class.forName(obf.replace('/', '.'), false, hostLoader);
            } catch (Throwable t) {
                resolved = NullType.class;
            }
        }
        Class<?> prev = classCache.putIfAbsent(mojmapFqcn, resolved);
        if (prev != null) {
            return prev == NullType.class ? null : prev;
        }
        return resolved == NullType.class ? null : resolved;
    }

    /** mcClass 的内部哨兵类型（区分"映射中不存在"与"加载失败"）。 */
    private static final class NullType {
        private NullType() {
        }
    }

    public boolean classExists(String mojmapFqcn) {
        return mcClass(mojmapFqcn) != null;
    }

    // ---------- 方法解析 ----------

    /** mojmap owner/name/args -> 宿主 Method。args 用 ProGuard 形态（如 "net.minecraft.world.level.BlockGetter,net.minecraft.core.BlockPos"）。 */
    public Method mcMethod(String mojmapOwner, String name, String proguardArgs) {
        String key = mojmapOwner + "/" + name + proguardArgs;
        Method cached = methodCache.get(key);
        if (cached == RESOLUTION_FAILED) {
            return null;
        }
        if (cached != null) {
            return cached;
        }
        Method resolved = resolveMethod(mojmapOwner, name, proguardArgs);
        methodCache.put(key, resolved == null ? RESOLUTION_FAILED : resolved);
        return resolved;
    }

    private static final Method RESOLUTION_FAILED;

    static {
        try {
            RESOLUTION_FAILED = Object.class.getDeclaredMethod("hashCode");
        } catch (Exception e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    private Method resolveMethod(String mojmapOwner, String name, String proguardArgs) {
        // 与 ProguardMappings.parse 的 key 形态严格一致：owner/name + 实参描述符（不含返回类型，
        // 与 ProGuard 映射的重载语义一致；运行时 Method 匹配按参数前缀）。
        String argsOnly = ProguardMappings.proguardArgsToDescriptor("(" + proguardArgs + ")");
        String obfMember = mappings.memberToObf.get(ProguardMappings.memberKey(mojmapOwner, name, argsOnly));
        if (obfMember == null) {
            // 声明者可能在父类/父接口：宿主真实层级回退解析（接口 BFS + 父类链）
            obfMember = walkHierarchy(mojmapOwner, name, argsOnly, new java.util.HashSet<>());
        }
        if (obfMember == null) {
            return null;
        }
        Class<?> c = mcClass(mojmapOwner);
        java.util.ArrayDeque<Class<?>> queue = new java.util.ArrayDeque<>();
        while (c != null) {
            for (Method m : c.getDeclaredMethods()) {
                if (m.getName().equals(obfMember)
                        && mojmapDescriptor(org.objectweb.asm.Type.getMethodDescriptor(m))
                                .startsWith(argsOnly)) {
                    m.setAccessible(true);
                    return m;
                }
            }
            for (Class<?> ifc : c.getInterfaces()) {
                queue.add(ifc);
            }
            c = c.getSuperclass();
        }
        while ((c = queue.poll()) != null) {
            for (Method m : c.getDeclaredMethods()) {
                if (m.getName().equals(obfMember)
                        && mojmapDescriptor(org.objectweb.asm.Type.getMethodDescriptor(m))
                                .startsWith(argsOnly)) {
                    m.setAccessible(true);
                    return m;
                }
            }
            for (Class<?> ifc : c.getInterfaces()) {
                queue.add(ifc);
            }
        }
        return null;
    }

    /** 运行时描述符（obf 类型名）反译为 mojmap 描述符（与映射 key 同一命名空间）。 */
    private String mojmapDescriptor(String runtimeDesc) {
        if (runtimeDesc.indexOf('L') < 0) {
            return runtimeDesc; // 无引用类型参数（primitive-only，obf 与 mojmap 描述符一致）
        }
        StringBuilder sb = new StringBuilder(runtimeDesc.length());
        for (int i = 0; i < runtimeDesc.length(); ) {
            char ch = runtimeDesc.charAt(i);
            if (ch == 'L') {
                int end = runtimeDesc.indexOf(';', i);
                String obf = runtimeDesc.substring(i + 1, end);
                String mojmap = mappings.obfToClass.getOrDefault(obf, obf);
                sb.append('L').append(mojmap.replace('.', '/')).append(';');
                i = end + 1;
            } else {
                sb.append(ch);
                i++;
            }
        }
        return sb.toString();
    }

    private String walkHierarchy(String mojmapOwner, String name, String desc, java.util.Set<String> visited) {
        if (!visited.add(mojmapOwner)) {
            return null;
        }
        String obfInternal = mappings.obfInternal(mojmapOwner);
        if (obfInternal == null) {
            return null;
        }
        try {
            Class<?> c = Class.forName(obfInternal.replace('/', '.'), false, hostLoader());
            java.util.ArrayDeque<Class<?>> queue = new java.util.ArrayDeque<>();
            Class<?> sup = c.getSuperclass();
            if (sup != null) {
                queue.add(sup);
            }
            for (Class<?> ifc : c.getInterfaces()) {
                queue.add(ifc);
            }
            while (!queue.isEmpty()) {
                Class<?> p = queue.poll();
                String pInternal = p.getName().replace('.', '/');
                String pMojmap = mappings.obfToClass.get(pInternal);
                if (pMojmap != null) {
                    String obf = mappings.memberToObf.get(ProguardMappings.memberKey(pMojmap, name, desc));
                    if (obf != null) {
                        return obf;
                    }
                }
                Class<?> ps = p.getSuperclass();
                if (ps != null) {
                    queue.add(ps);
                }
                for (Class<?> ifc : p.getInterfaces()) {
                    queue.add(ifc);
                }
            }
        } catch (Throwable ignored) {
            // 宿主类不可达：返回 null，调用方保留真实诊断
        }
        return null;
    }

    // ---------- 字段解析 ----------

    /** 宿主静态字段读取（mojmap 类名 + mojmap 字段名）。 */
    public Object staticField(String mojmapOwner, String fieldName) {
        Class<?> c = mcClass(mojmapOwner);
        if (c == null) {
            return null;
        }
        String obf = mappings.memberToObf.get(ProguardMappings.memberKey(mojmapOwner, fieldName, ""));
        if (obf == null) {
            return null;
        }
        try {
            Field f = c.getDeclaredField(obf);
            f.setAccessible(true);
            return f.get(null);
        } catch (Throwable t) {
            return null;
        }
    }

    // ---------- DedicatedServer 捕获（MixinDedicatedServer_V* 版本化 Mixin 注入的钩子） ----------

    /** 反射读取系统类路径副本 NexusHooks.dedicatedServer（跨加载器静态态）。 */
    public Object dedicatedServer() {
        if (dedicatedServer != null) {
            return dedicatedServer;
        }
        try {
            // R1-1：HostWeaver 已删除（红线 1：MC/混淆类只允许 Mixin 织入）。
            // 钩子调用点来自 nexus-server-obf.mixins.json 的版本化 Mixin，
            // NexusHooks 按宿主（bundler）加载器可见链解析；宿主加载器在首次
            // 捕获后由服务端实例的真实加载器自动接管（见下）。
            // R8-13：原实现此处声明局部变量 ClassLoader hostLoader = null 遮蔽了
            // 同名字段——首次捕获时 hostLoader = real 只写局部，字段从未切换
            // （NexusClassLoader.hostFallback() 注释承诺的"捕获 DedicatedServer 后
            // 自动切换为宿主（bundler）加载器"落空；字段唯一正确更新点 commands()
            // 依赖 awaitAndFire ≥1s 轮询——needsHostCapture 门以 dedicatedServer()
            // !=null 放行后字段可能仍为 system CL，Clumps@24w06a NCDFE: bow/cis
            // 家族即此窗口：obf 类经 hostFallback 解析到 system CL 必 CNFE）。
            // 改为以字段为真源：首次捕获即切换字段（hooks 解析仍走 system CL
            // 可见链，bundler 子加载器双亲委派下同一 NexusHooks 类，语义不变）。
            ClassLoader hooksLoader = ClassLoader.getSystemClassLoader();
            Class<?> hooks = Class.forName("nexus.hooks.NexusHooks", true, hooksLoader);
            // 字段为 private（getField 只查公共字段 —— Round 1 真实案例
            // NoSuchFieldException: dedicatedServer）：改走公共 getter 方法
            Object server = hooks.getMethod("dedicatedServer").invoke(null);
            if (server == null && HostBridge.diagN++ % 15 == 0) {
                System.out.println("[NexusLoader] HostBridge.dedicatedServer(): still null (hooksLoader="
                        + hooksLoader.getClass().getName() + ", hooksLoaderIdentity="
                        + System.identityHashCode(hooksLoader) + ", weaverServerLoader="
                        + (hostLoader == null ? "null" : System.identityHashCode(hostLoader))
                        + ", hooksCopy=" + System.identityHashCode(hooks) + ")");
            }
            if (server != null) {
                this.dedicatedServer = server;
                // 宿主加载器 = 服务端实例的类加载器（brigadier/Component 等从它解析）
                ClassLoader real = server.getClass().getClassLoader();
                if (real != null && real != hostLoader) {
                    hostLoader = real;
                    classCache.clear();
                    methodCache.clear();
                }
            }
            return server;
        } catch (Throwable t) {
            if (HostBridge.diagN++ % 10 == 0) {
                System.out.println("[NexusLoader] HostBridge.dedicatedServer() EXCEPTION: " + t);
            }
            return null;
        }
    }

    /** Commands 实例（MinecraftServer.getCommands()，映射驱动 + 类型扫字段兜底）。 */
    public Object commands() {
        if (commands != null) {
            return commands;
        }
        Object server = dedicatedServer();
        if (server == null) {
            return null;
        }
        // 防御性强同步：以服务端实例的真实加载器为准（首次捕获后的解析必须走 bundler 加载器）
        ClassLoader real = server.getClass().getClassLoader();
        if (real != null && real != hostLoader) {
            hostLoader = real;
            classCache.clear();
            methodCache.clear();
        }
        try {
            Method getCommands = mcMethod("net.minecraft.server.MinecraftServer", "getCommands", "");
            if (getCommands != null) {
                Object cmds = getCommands.invoke(server);
                if (cmds != null) {
                    this.commands = cmds;
                    return cmds;
                }
                System.out.println("[NexusLoader] HostBridge.commands(): getCommands returned null");
            } else {
                String key = ProguardMappings.memberKey(
                        "net.minecraft.server.MinecraftServer", "getCommands", "()");
                Class<?> mcs = mcClass("net.minecraft.server.MinecraftServer");
                System.out.println("[NexusLoader] HostBridge.commands(): getCommands=null; memberToObf["
                        + key + "]=" + mappings.memberToObf.get(key)
                        + "; mcClass=" + (mcs == null ? "null" : mcs.getName() + "@" + mcs.getClassLoader())
                        + "; hostLoader=" + hostLoader());
            }
        } catch (Exception e) {
            System.out.println("[NexusLoader] HostBridge.commands(): getCommands invoke failed: " + e);
        }
        // 兜底：server 对象中类型为 Commands 的字段（映射驱动的类型名）
        try {
            Class<?> commandsClass = mcClass("net.minecraft.commands.Commands");
            if (commandsClass != null) {
                Class<?> c = server.getClass();
                while (c != null) {
                    for (java.lang.reflect.Field f : c.getDeclaredFields()) {
                        if (commandsClass.isAssignableFrom(f.getType())) {
                            f.setAccessible(true);
                            Object cmds = f.get(server);
                            if (cmds != null) {
                                this.commands = cmds;
                                return cmds;
                            }
                        }
                    }
                    c = c.getSuperclass();
                }
            }
        } catch (Exception e) {
            System.out.println("[NexusLoader] HostBridge.commands(): type-scan fallback failed: " + e);
        }
        return null;
    }

    /** Brigadier CommandDispatcher（Commands.dispatcher 字段，映射驱动）。 */
    public Object dispatcher() {
        Object cmds = commands();
        if (cmds == null) {
            return null;
        }
        String obfField = mappings.memberToObf.get(
                ProguardMappings.memberKey("net.minecraft.commands.Commands", "dispatcher", ""));
        if (obfField == null) {
            return null;
        }
        try {
            Field f = cmds.getClass().getDeclaredField(obfField);
            f.setAccessible(true);
            return f.get(cmds);
        } catch (Exception e) {
            return null;
        }
    }

    /** 宿主 app 类加载器（用于解析 brigadier 等 com.mojang 类）。 */
    public ClassLoader hostLoader() {
        return hostLoader;
    }

    public List<String> diagnostics() {
        List<String> out = new ArrayList<>();
        out.add("mappings=" + mappings.sizeSummary() + " classes");
        out.add("dedicatedServer=" + (dedicatedServer() != null));
        out.add("commands=" + (commands() != null));
        return out;
    }

    // ---------- R5-14：dedicatedServer 捕获链六层自检面（/nexus diag 接线） ----------

    /**
     * R5-14：捕获链分层自检（纯 JVM 可跑，任何一层断链只标注 BROKEN/unknown，绝不抛出）。
     *
     * <p>背景：{@link #dedicatedServer()} 反射读系统类路径副本 NexusHooks 静态态
     * （跨加载器），13:09 真实日志出现「读到了 hooks 类但值为 null」——本方法按
     * 捕获链的六层依赖逐层输出，捕获失败时一眼定位断点：</p>
     * <ol>
     *   <li>L1 NexusHooks 类由哪个 loader 解析（系统/TCCL/桥加载器副本分裂检测）；</li>
     *   <li>L2 NexusHooks.dedicatedServer() 静态字段值（mixin 织入侧是否真的写入）；</li>
     *   <li>L3 MixinSupport 是否注册了 server-obf 分片（读其公共状态面/静态标记，
     *       反射失败降级 unknown——HostBridge 与 nexus.mixin 无编译期耦合）；</li>
     *   <li>L4 DedicatedServerMappings.target(当前版本)（版本化 mixin 目标解析）；</li>
     *   <li>L5 SideDetector 服务端判定（env + 证据链 + presence 通道）；</li>
     *   <li>L6 NexusMixinService.getResourceAsStream("apn.class") 可见性
     *       （Mixin PREPARE 的目标字节码解析面；含 SA-5-1 内层 jar 查找能力探测，
     *       未合入/NoSuchMethodError 时优雅降级标注 unknown）。</li>
     * </ol>
     */
    public String captureDiagnostics() {
        StringBuilder out = new StringBuilder("== HostBridge capture diagnostics (R5-14) ==");
        out.append('\n').append("[L1] hooks class/loader:     ").append(diagHooksLoaderLayer());
        out.append('\n').append("[L2] hooks dedicatedServer: ").append(diagHooksValueLayer());
        out.append('\n').append("[L3] server-obf shard:      ").append(diagMixinShardLayer());
        out.append('\n').append("[L4] DS target(version):    ").append(diagTargetMappingLayer());
        out.append('\n').append("[L5] side detection:         ").append(diagSideLayer());
        out.append('\n').append("[L6] apn.class visibility:   ").append(diagResourceLayer());
        return out.toString();
    }

    /** L1：NexusHooks 类的 loader 来源（跨加载器静态态分裂检测）。 */
    private String diagHooksLoaderLayer() {
        try {
            ClassLoader sys = ClassLoader.getSystemClassLoader();
            ClassLoader tccl = Thread.currentThread().getContextClassLoader();
            ClassLoader self = HostBridge.class.getClassLoader();
            StringBuilder sb = new StringBuilder();
            sb.append("bridge.self=").append(describeLoader(self))
                    .append("; system=").append(describeLoader(sys))
                    .append("; tccl=").append(describeLoader(tccl))
                    .append("; bridge.hostLoader=").append(describeLoader(hostLoader()));
            Class<?> viaSys = Class.forName("nexus.hooks.NexusHooks", false, sys);
            sb.append("; hooks(sys)=").append(System.identityHashCode(viaSys))
                    .append(" by ").append(describeLoader(viaSys.getClassLoader()));
            if (tccl != null && tccl != sys) {
                Class<?> viaTccl = Class.forName("nexus.hooks.NexusHooks", false, tccl);
                if (viaTccl != viaSys) {
                    sb.append("; SPLIT-RISK hooks(tccl)=").append(System.identityHashCode(viaTccl))
                            .append(" by ").append(describeLoader(viaTccl.getClassLoader()))
                            .append(" (system/tccl copies differ -> static state split)");
                } else {
                    sb.append("; hooks(tccl)=same-copy");
                }
            }
            return sb.toString();
        } catch (Throwable t) {
            return "BROKEN: " + t;
        }
    }

    /** L2：NexusHooks.dedicatedServer() 静态字段值（与桥内缓存并排对账）。 */
    private String diagHooksValueLayer() {
        try {
            Class<?> hooks = Class.forName("nexus.hooks.NexusHooks", true,
                    ClassLoader.getSystemClassLoader());
            Object value = hooks.getMethod("dedicatedServer").invoke(null);
            Object everSaw = null;
            try {
                everSaw = hooks.getMethod("everSawServer").invoke(null);
            } catch (Throwable ignoredEver) {
                // 旧 agent 副本无该 getter：不影响主诊断
            }
            return "static=" + describeServer(value)
                    + "; everSawServer=" + everSaw
                    + "; bridge.cached=" + describeServer(dedicatedServer)
                    + " (hooks copy @" + System.identityHashCode(hooks) + ")";
        } catch (Throwable t) {
            return "BROKEN: " + t;
        }
    }

    /** L3：MixinSupport 的 server-obf 分片注册态（公共状态面 isActive + 静态标记账本，反射降级）。 */
    private String diagMixinShardLayer() {
        try {
            Class<?> ms = Class.forName("nexus.mixin.MixinSupport", false,
                    HostBridge.class.getClassLoader());
            Set<?> registered = (Set<?>) staticFieldValue(ms, "REGISTERED_CONFIGS");
            Set<?> skipped = (Set<?>) staticFieldValue(ms, "SKIPPED_CONFIGS");
            Set<?> transformTargets = (Set<?>) staticFieldValue(ms, "TRANSFORM_TARGETS");
            boolean active = (Boolean) staticFieldValue(ms, "active");
            boolean booted = (Boolean) staticFieldValue(ms, "booted");
            boolean shard = registered.contains("nexus-server-obf.mixins.json");
            boolean shardSkipped = skipped.contains("nexus-server-obf.mixins.json");
            return "serverObfShard=" + (shard ? "registered" : shardSkipped
                    ? "MIXIN-SKIPPED (conflict decision active!)" : "NOT-registered")
                    + "; isActive=" + active + "; booted=" + booted
                    + "; registeredConfigs=" + registered
                    + "; skippedConfigs=" + (skipped.isEmpty() ? "[]" : skipped.toString())
                    + "; transformTargets=" + transformTargets;
        } catch (Throwable t) {
            return "unknown (" + t + ")";
        }
    }

    /** L4：DedicatedServerMappings.target(当前版本)（版本化 mixin 目标解析）。 */
    private String diagTargetMappingLayer() {
        String[] versionAndSource = resolveCurrentVersion();
        String version = versionAndSource[0];
        String source = versionAndSource[1];
        String target = resolveDsTarget(version);
        if (target == null) {
            return "version=" + version + " (" + source + ")"
                    + "; DedicatedServerMappings.target=null (no mapping for this version)";
        }
        return "version=" + version + " (" + source + ")"
                + "; DedicatedServerMappings.target=" + target;
    }

    /** L5：SideDetector 服务端判定（env + 证据链 + presence mixin 通道）。 */
    private String diagSideLayer() {
        try {
            Class<?> sd = Class.forName("nexus.load.SideDetector", false,
                    HostBridge.class.getClassLoader());
            String describe = (String) sd.getMethod("describe").invoke(null);
            Object mixinConfirmed = null;
            try {
                mixinConfirmed = sd.getMethod("mixinConfirmed").invoke(null);
            } catch (Throwable ignoredConfirmed) {
                // 无该公共面：describe 已含 env 证据
            }
            return "SideDetector.describe()=[" + describe + "]"
                    + "; mixinConfirmed=" + mixinConfirmed;
        } catch (Throwable t) {
            return "unknown (" + t + ")";
        }
    }

    /**
     * L6：NexusMixinService.getResourceAsStream("apn.class") 可见性
     * （Mixin PREPARE 的目标字节码解析面：APP -> host 回退 -> IRemapper 别名链）。
     *
     * <p>含 SA-5-1 内层 jar（bundler）查找能力探测：其尚未合入/签名变更时
     * 以 NoSuchMethodError 优雅降级标注 unknown，绝不崩溃。</p>
     */
    private String diagResourceLayer() {
        try {
            Class<?> svc = Class.forName("nexus.mixin.NexusMixinService", false,
                    HostBridge.class.getClassLoader());
            Object instance = svc.getDeclaredConstructor().newInstance();
            StringBuilder sb = new StringBuilder();
            sb.append("getResourceAsStream(\"apn.class\")=")
                    .append(probeResource(svc, instance, "apn.class"));
            // 版本化目标衍生的资源名（当前版本 != 1.21.1 时另测，如 ama.class）
            String target = resolveDsTarget(resolveCurrentVersion()[0]);
            if (target != null && !target.isEmpty() && !"apn".equals(target)) {
                sb.append("; getResourceAsStream(\"").append(target).append(".class\")=")
                        .append(probeResource(svc, instance, target + ".class"));
            }
            sb.append("; inner-jar-lookup=").append(describeInnerJarLookup(svc));
            return sb.toString();
        } catch (NoSuchMethodError nme) {
            // SA-5-1 变更中的签名形态：未合入/形态不同 -> unknown 降级
            return "unknown (NoSuchMethodError: " + nme.getMessage() + ")";
        } catch (Throwable t) {
            return "unknown (" + t + ")";
        }
    }

    /** 当前宿主版本（显式属性 > 引擎 hostVersion > VersionDetector；全部失败标 unresolved）。 */
    private static String[] resolveCurrentVersion() {
        String forced = System.getProperty("nexus.baseGameVersion");
        if (forced != null && !forced.isEmpty()) {
            return new String[] {forced, "-Dnexus.baseGameVersion"};
        }
        try {
            TranslationEngine engine = TranslationEngine.get();
            if (engine != null && engine.hostVersion() != null
                    && !engine.hostVersion().isEmpty()) {
                return new String[] {engine.hostVersion(), "TranslationEngine.hostVersion()"};
            }
        } catch (Throwable ignoredEngine) {
            // 引擎未启动：继续 VersionDetector
        }
        try {
            Class<?> vd = Class.forName("nexus.core.VersionDetector", false,
                    HostBridge.class.getClassLoader());
            String version = (String) vd.getMethod("detect").invoke(null);
            return new String[] {version == null || version.isEmpty() ? "unresolved" : version,
                    "VersionDetector.detect()"};
        } catch (Throwable t) {
            return new String[] {"unresolved",
                    "VersionDetector unavailable (" + t.getClass().getSimpleName() + ")"};
        }
    }

    /** DedicatedServerMappings.target(version)（nexus.mixin 无编译期耦合，反射可达性由调用方保证）。 */
    private static String resolveDsTarget(String version) {
        try {
            Class<?> dsm = Class.forName("nexus.mixin.DedicatedServerMappings", false,
                    HostBridge.class.getClassLoader());
            return (String) dsm.getMethod("target", String.class).invoke(null, version);
        } catch (Throwable t) {
            return null;
        }
    }

    /** 单资源可见性探测（VISIBLE / null；流即时关闭）。 */
    private static String probeResource(Class<?> svc, Object instance, String resource) {
        try {
            Object in = svc.getMethod("getResourceAsStream", String.class).invoke(instance, resource);
            if (in == null) {
                return "null (not resolvable via APP/host-fallback/IRemapper chain)";
            }
            try {
                ((java.io.InputStream) in).close();
            } catch (Throwable ignoredClose) {
                // 关闭失败不影响可见性结论
            }
            return "VISIBLE";
        } catch (NoSuchMethodError nme) {
            throw nme; // 上层统一 unknown 降级（SA-5-1 未合入形态）
        } catch (Throwable t) {
            return "error (" + t.getClass().getSimpleName() + ": " + t.getMessage() + ")";
        }
    }

    /** SA-5-1 内层 jar 查找能力探测：声明方法名含 "inner" 即视为已合入，否则标注未合入。 */
    private static String describeInnerJarLookup(Class<?> svc) {
        try {
            for (Method m : svc.getDeclaredMethods()) {
                if (m.getName().toLowerCase(java.util.Locale.ROOT).contains("inner")) {
                    return "present (SA-5-1): " + m.getName();
                }
            }
            return "unknown (SA-5-1 inner-jar lookup NOT merged)";
        } catch (Throwable t) {
            return "unknown (" + t.getClass().getSimpleName() + ")";
        }
    }

    /** 反射读取静态字段值（字段不存在/不可达由调用方统一降级）。 */
    private static Object staticFieldValue(Class<?> owner, String field) throws Exception {
        Field f = owner.getDeclaredField(field);
        f.setAccessible(true);
        return f.get(null);
    }

    private static String describeLoader(ClassLoader cl) {
        if (cl == null) {
            return "null";
        }
        String name = cl.getName();
        return (name == null || name.isEmpty() ? cl.getClass().getSimpleName() : name)
                + "@" + System.identityHashCode(cl);
    }

    private static String describeServer(Object server) {
        if (server == null) {
            return "null";
        }
        return server.getClass().getName() + "@" + System.identityHashCode(server)
                + " by " + describeLoader(server.getClass().getClassLoader());
    }
}
