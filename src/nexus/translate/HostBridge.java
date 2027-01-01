package nexus.translate;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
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
            ClassLoader hostLoader = null;
            ClassLoader hooksLoader = hostLoader != null ? hostLoader : ClassLoader.getSystemClassLoader();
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
}
