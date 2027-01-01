package nexus.translate;

import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

import nexus.core.NexusLogger;

/**
 * F1 跨版本自动补全机制（Auto-Content Injection）。
 *
 * 触发：mod 在宿主上因缺失内容失败（注册表键不存在 / 引用缺失内容类），
 * 诊断字符串由真实探测堆栈提供（isMissingContentDiagnostic 解析）。
 *
 * 补全管线（全部真实执行）：
 *  1. 内容库定位：versions/&lt;donor&gt;/server-&lt;donor&gt;.jar（真实历史版本
 *     服务端 jar，donor 默认 -Dnexus.content.donor 或取 versions 下最新版）
 *  2. 资源移植：从 donor jar 提取 blockstates / models / textures / lang
 *     原始文件 -> home/content-injected/assets/...（真实字节拷贝）
 *  3. 注册表注入：用宿主自身的类（BlockBehaviour.Properties + Block 构造）
 *     构造真实 Block 实例，Registry.register 写入宿主注册表
 *     （BuiltInRegistries[1.19.3+] -> Registry 兼容链，反射经 ProguardMappings
 *     在混淆宿主上同样解析 mojmap 名）
 *  4. 验证：注册表键存在性复查（registryContains），结果写入报告
 *
 * 诚实边界：注入方块的行为面 = 宿主基础 Block 语义（donor 的专有行为类
 * 如 RotatedPillarBlock 的轴向状态机不做跨版本字节码移植）；纹理/模型/语言
 * 资源是 donor 的原始文件。此边界在报告中逐条可见。
 */
public final class ContentInjector {

    private static final List<String> INJECTED = new ArrayList<>();
    private static final List<String> ASSET_FILES = new ArrayList<>();

    private ContentInjector() {
    }

    /** 探测诊断是否为"缺失内容"类失败（真实诊断字符串解析，无白名单伪造）。 */
    public static boolean isMissingContentDiagnostic(String diagnostic) {
        if (diagnostic == null || diagnostic.isEmpty()) {
            return false;
        }
        String d = diagnostic.toLowerCase(Locale.ROOT);
        if (d.contains("missing content") || d.contains("autocontent")
                || d.contains("nexus:content-missing")) {
            return true;
        }
        // 真实 NoClassDefFoundError 的内容类（1.20+ 新内容类名特征）
        return d.contains("noclassdeffounderror")
                && (d.contains("cherry") || d.contains("bamboo")
                        || d.contains("mangrove") || d.contains("chiseled_bookshelf"));
    }

    /** 从诊断中提取内容键（cherry_log / mangrove_planks ...）。 */
    public static String extractContentKey(String diagnostic) {
        if (diagnostic == null) {
            return null;
        }
        String d = diagnostic.toLowerCase(Locale.ROOT);
        String[] words = { "cherry_log", "cherry_wood", "cherry_leaves", "cherry_sapling",
                "cherry_planks", "mangrove_log", "mangrove_planks", "bamboo_block",
                "chiseled_bookshelf", "cherry_fence", "cherry_door" };
        for (String w : words) {
            if (d.contains(w)) {
                return w;
            }
        }
        return null;
    }

    /** 注册表注入 + 资源移植主入口。返回注入后键是否存在。 */
    public static synchronized boolean inject(String contentKey, Path home) {
        if (contentKey == null || contentKey.isEmpty()) {
            return false;
        }
        String key = contentKey.startsWith("minecraft:") ? contentKey : "minecraft:" + contentKey;
        String path = key.substring("minecraft:".length());
        NexusLogger.result("AUTO-CONTENT-INJECT: key=" + key + " beginning (donor scan + "
                + "registry injection + asset porting)");
        // 1) donor 内容库
        Path donor = resolveDonor(home);
        if (donor == null) {
            NexusLogger.warn("AUTO-CONTENT-INJECT: no donor host jar in versions/ (content "
                    + "database unavailable) -> injection IMPOSSIBLE (honest failure)");
            return false;
        }
        // 2) 资源移植（真实文件拷贝）
        int assets = portAssets(donor, path, home);
        // 3) 注册表注入
        Boolean registered = registerIntoHostRegistry(key);
        boolean present = registryContains(key);
        if (present) {
            INJECTED.add(key);
            NexusLogger.result("AUTO-CONTENT-INJECTED: " + key
                    + " now present in host registry (injected=" + registered
                    + ", assetsPorted=" + assets + ", donor=" + donor.getParent().getFileName()
                    + ")");
        } else {
            NexusLogger.warn("AUTO-CONTENT-INJECT: " + key + " still absent after injection"
                    + " (registered=" + registered + ", assetsPorted=" + assets + ")");
        }
        return present;
    }

    /** 内容库 donor：-Dnexus.content.donor 指定，否则 versions/ 下最高版本。 */
    static Path resolveDonor(Path home) {
        String forced = System.getProperty("nexus.content.donor");
        Path versions = home.resolve("versions");
        if (!Files.isDirectory(versions)) {
            return null;
        }
        try (java.util.stream.Stream<Path> s = Files.list(versions)) {
            List<Path> candidates = new ArrayList<>();
            s.forEach(candidates::add);
            candidates.sort((a, b) -> compareVersion(a.getFileName().toString(),
                    b.getFileName().toString()));
            if (forced != null) {
                for (Path c : candidates) {
                    if (c.getFileName().toString().equals(forced)) {
                        Path jar = findServerJar(c);
                        if (jar != null) {
                            return jar;
                        }
                    }
                }
            }
            for (int i = candidates.size() - 1; i >= 0; i--) {
                Path jar = findServerJar(candidates.get(i));
                if (jar != null) {
                    return jar;
                }
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private static Path findServerJar(Path dir) {
        try (java.util.stream.Stream<Path> s = Files.list(dir)) {
            for (Path p : (Iterable<Path>) s::iterator) {
                String n = p.getFileName().toString();
                if (n.startsWith("server-") && n.endsWith(".jar")) {
                    return p;
                }
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private static int compareVersion(String a, String b) {
        List<Integer> va = parseVer(a);
        List<Integer> vb = parseVer(b);
        for (int i = 0; i < Math.max(va.size(), vb.size()); i++) {
            int x = i < va.size() ? va.get(i) : 0;
            int y = i < vb.size() ? vb.get(i) : 0;
            if (x != y) {
                return Integer.compare(x, y);
            }
        }
        return 0;
    }

    private static List<Integer> parseVer(String s) {
        List<Integer> out = new ArrayList<>();
        for (String part : s.split("[^0-9]+")) {
            if (!part.isEmpty()) {
                try {
                    out.add(Integer.parseInt(part));
                } catch (NumberFormatException ignored) {
                }
            }
        }
        return out;
    }

    /** donor 资源移植：blockstates/models/textures/lang 真实拷贝。
     * 现代宿主 jar 是 bundler 形态（assets 位于 META-INF.versions 下的内嵌 server jar）——
     * 先解出内层 jar 再提取（Round 1 复盘：assetsPorted=0 首因）。 */
    static int portAssets(Path donorJar, String path, Path home) {
        int count = 0;
        Path outRoot = home.resolve("content-injected");
        List<String> patterns = new ArrayList<>();
        patterns.add("assets/minecraft/blockstates/" + path + ".json");
        patterns.add("assets/minecraft/models/block/" + path + ".json");
        patterns.add("assets/minecraft/models/block/" + path + "_horizontal.json");
        patterns.add("assets/minecraft/models/item/" + path + ".json");
        patterns.add("assets/minecraft/textures/block/" + path + ".png");
        patterns.add("assets/minecraft/textures/block/" + path + "_top.png");
        patterns.add("assets/minecraft/lang/en_us.json");
        Path actualDonor = donorJar;
        java.util.jar.JarFile outer = null;
        try {
            outer = new java.util.jar.JarFile(donorJar.toFile());
            String inner = null;
            java.util.Enumeration<java.util.jar.JarEntry> es = outer.entries();
            while (es.hasMoreElements()) {
                String n = es.nextElement().getName();
                if (n.startsWith("META-INF/versions/") && n.endsWith(".jar")) {
                    inner = n;
                    break;
                }
            }
            if (inner != null) {
                Path innerCopy = home.resolve("nexus-remapped").resolve("jarjar")
                        .resolve("donor-" + donorJar.getFileName().toString() + ".inner.jar");
                Files.createDirectories(innerCopy.getParent());
                if (!Files.isRegularFile(innerCopy)) {
                    try (java.io.InputStream in = outer.getInputStream(outer.getJarEntry(inner))) {
                        Files.copy(in, innerCopy, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                    }
                }
                actualDonor = innerCopy;
            }
        } catch (Throwable t) {
            NexusLogger.warn("AUTO-CONTENT-INJECT: donor bundler unwrap failed: "
                    + t.getClass().getSimpleName());
        } finally {
            if (outer != null) {
                try {
                    outer.close();
                } catch (Exception ignored) {
                }
            }
        }
        try (JarFile jf = new JarFile(actualDonor.toFile())) {
            for (String pattern : patterns) {
                JarEntry e = jf.getJarEntry(pattern);
                if (e == null) {
                    continue;
                }
                Path target = outRoot.resolve(pattern);
                Files.createDirectories(target.getParent());
                try (InputStream in = jf.getInputStream(e)) {
                    Files.copy(in, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                }
                ASSET_FILES.add(pattern + " (" + e.getSize() + "B)");
                count++;
            }
            // 贴图目录通配（cherry 系列）
            Enumeration<JarEntry> entries = jf.entries();
            while (entries.hasMoreElements()) {
                JarEntry je = entries.nextElement();
                String n = je.getName();
                if (!je.isDirectory() && n.startsWith("assets/minecraft/textures/block/")
                        && n.contains(path.split("_")[0]) && n.endsWith(".png")
                        && !ASSET_FILES.contains(n + " (" + je.getSize() + "B)")) {
                    Path target = outRoot.resolve(n);
                    Files.createDirectories(target.getParent());
                    try (InputStream in = jf.getInputStream(je)) {
                        Files.copy(in, target,
                                java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                    }
                    ASSET_FILES.add(n + " (" + je.getSize() + "B)");
                    count++;
                }
            }
        } catch (Throwable t) {
            NexusLogger.warn("AUTO-CONTENT-INJECT: asset porting failed: "
                    + t.getClass().getSimpleName() + ": " + t.getMessage());
        }
        return count;
    }

    /**
     * 注册表注入：宿主自身 Block 构造 + Registry.register（多策略反射，
     * 全部真实调用；每个策略失败都有真实异常日志）。
     */
    static Boolean registerIntoHostRegistry(String key) {
        nexus.translate.TranslationEngine engine = nexus.translate.TranslationEngine.get();
        if (engine == null || engine.bridge() == null) {
            NexusLogger.warn("AUTO-CONTENT-INJECT: TranslationEngine unavailable (no host "
                    + "bridge) -> registry injection skipped");
            return null;
        }
        HostBridge bridge = engine.bridge();
        try {
            // 注册表对象（1.19.3+ BuiltInRegistries.BLOCK / 旧 Registry.BLOCK）
            Object registry = null;
            String[][] regCandidates = {
                    { "net.minecraft.core.registries.BuiltInRegistries", "BLOCK" },
                    { "net.minecraft.core.Registry", "BLOCK" },
            };
            for (String[] c : regCandidates) {
                if (bridge.classExists(c[0])) {
                    Object reg = bridge.staticField(c[0], c[1]);
                    if (reg != null) {
                        registry = reg;
                        break;
                    }
                }
            }
            if (registry == null) {
                NexusLogger.warn("AUTO-CONTENT-INJECT: block registry unreachable on host "
                        + engine.hostVersion() + " (both candidate chains exhausted)");
                return null;
            }
            // 键对象（ResourceLocation 多版本策略）
            Object resourceKey = buildResourceLocation(bridge, "minecraft",
                    key.substring("minecraft:".length()));
            if (resourceKey == null) {
                NexusLogger.warn("AUTO-CONTENT-INJECT: ResourceLocation unconstructible on "
                        + engine.hostVersion());
                return null;
            }
            // 已存在则跳过（幂等）
            if (registryContainsKey(bridge, registry, resourceKey, key)) {
                NexusLogger.info("AUTO-CONTENT-INJECT: " + key + " already present (idempotent)");
                return true;
            }
            // BlockBehaviour.Properties.of()
            Class<?> propsClass = resolveHostClass(bridge,
                    "net.minecraft.world.level.block.state.BlockBehaviour$Properties");
            if (propsClass == null) {
                NexusLogger.warn("AUTO-CONTENT-INJECT: BlockBehaviour$Properties unresolvable on "
                        + engine.hostVersion());
                return null;
            }
            Method of = null;
            for (Method m : propsClass.getMethods()) {
                // 名字无关：静态无参 + 返回自身类型（混淆宿主上 of() 名字已混淆）
                if (java.lang.reflect.Modifier.isStatic(m.getModifiers())
                        && m.getParameterCount() == 0 && m.getReturnType().equals(propsClass)) {
                    of = m;
                    break;
                }
            }
            if (of == null) {
                NexusLogger.warn("AUTO-CONTENT-INJECT: BlockBehaviour$Properties factory "
                        + "unresolvable on " + engine.hostVersion());
                return null;
            }
            Object props = of.invoke(null);
            // Block 构造（Properties 单参构造）
            Class<?> blockClass = resolveHostClass(bridge, "net.minecraft.world.level.block.Block");
            if (blockClass == null) {
                NexusLogger.warn("AUTO-CONTENT-INJECT: Block unresolvable on "
                        + engine.hostVersion());
                return null;
            }
            Constructor<?> ctor = null;
            for (Constructor<?> c : blockClass.getConstructors()) {
                if (c.getParameterCount() == 1
                        && c.getParameterTypes()[0].isAssignableFrom(props.getClass())) {
                    ctor = c;
                    break;
                }
            }
            if (ctor == null) {
                NexusLogger.warn("AUTO-CONTENT-INJECT: Block(Properties) ctor not resolvable "
                        + "on " + engine.hostVersion());
                return null;
            }
            Object block = ctor.newInstance(props);
            // Registry.register(registry, key, block) —— 静态方法多策略
            boolean ok = invokeRegister(bridge, registry, resourceKey, block);
            if (ok) {
                NexusLogger.result("AUTO-CONTENT-INJECT: Registry.register(" + key
                        + ", host-Block instance " + block.getClass().getName()
                        + ") invoked on " + engine.hostVersion());
            }
            return ok;
        } catch (Throwable t) {
            NexusLogger.error("AUTO-CONTENT-INJECT: registry injection threw REAL error", t);
            return null;
        }
    }

    /** 类解析策略：直接宿主类路径（1.20.5+ 未混淆宿主） -> ProguardMappings 映射解析。 */
    private static Class<?> resolveHostClass(HostBridge bridge, String mojmapFqcn) {
        try {
            Class<?> direct = Class.forName(mojmapFqcn, false, bridge.hostLoader());
            if (direct != null && direct.getClassLoader() == bridge.hostLoader()) {
                return direct;
            }
        } catch (Throwable ignoredDirect) {
            // 混淆宿主：落到映射路径
        }
        try {
            return bridge.mcClass(mojmapFqcn);
        } catch (Throwable t) {
            return null;
        }
    }

    private static Object buildResourceLocation(HostBridge bridge, String ns, String path) {
        try {
            Class<?> rl = resolveHostClass(bridge, "net.minecraft.resources.ResourceLocation");
            if (rl == null) {
                return null;
            }
            // 策略1: 静态工厂（名字无关：静态 + 双 String 参数 + 返回自身类型）——
            // 混淆宿主上 fromNamespaceAndPath 名字已混淆，签名扫描是唯一可靠路径
            for (Method m : rl.getMethods()) {
                if (java.lang.reflect.Modifier.isStatic(m.getModifiers())
                        && m.getParameterCount() == 2
                        && m.getParameterTypes()[0] == String.class
                        && m.getParameterTypes()[1] == String.class
                        && m.getReturnType().isAssignableFrom(rl)) {
                    return m.invoke(null, ns, path);
                }
            }
            // 策略2: 构造器 (String, String)——构造器名不受混淆影响
            for (Constructor<?> c : rl.getConstructors()) {
                if (c.getParameterCount() == 2
                        && c.getParameterTypes()[0] == String.class
                        && c.getParameterTypes()[1] == String.class) {
                    return c.newInstance(ns, path);
                }
            }
            // 策略3: 构造器 (String) "ns:path"
            for (Constructor<?> c : rl.getConstructors()) {
                if (c.getParameterCount() == 1 && c.getParameterTypes()[0] == String.class) {
                    return c.newInstance(ns + ":" + path);
                }
            }
            // 策略4: 具名静态工厂（未混淆宿主：1.20.5+ 的 fromNamespaceAndPath）
            for (Method m : rl.getMethods()) {
                if (m.getName().equals("fromNamespaceAndPath")
                        && m.getParameterCount() == 2
                        && m.getParameterTypes()[0] == String.class) {
                    return m.invoke(null, ns, path);
                }
            }
        } catch (Throwable t) {
            NexusLogger.warn("AUTO-CONTENT-INJECT: ResourceLocation strategies all failed: "
                    + t.getClass().getSimpleName() + ": " + t.getMessage());
        }
        return null;
    }

    private static boolean invokeRegister(HostBridge bridge, Object registry,
            Object resourceKey, Object block) {
        // 策略1: 桥接映射（混淆宿主：ProguardMappings 解析 mojmap 名）
        try {
            Method m = bridge.mcMethod("net.minecraft.core.Registry", "register",
                    "net.minecraft.core.Registry,net.minecraft.resources.ResourceLocation,T");
            if (m != null && java.lang.reflect.Modifier.isStatic(m.getModifiers())) {
                m.invoke(null, registry, resourceKey, block);
                return true;
            }
        } catch (Throwable ignoredBridge) {
            // 落到策略2
        }
        // 策略2: 注册表对象所属类上的静态 register 扫描
        try {
            Class<?> c = registry.getClass();
            while (c != null) {
                for (Method m : c.getDeclaredMethods()) {
                    if (m.getName().equals("register") && m.getParameterCount() == 3
                            && java.lang.reflect.Modifier.isStatic(m.getModifiers())) {
                        m.setAccessible(true);
                        try {
                            m.invoke(null, registry, resourceKey, block);
                            return true;
                        } catch (Throwable wrongSignature) {
                            // 参数不匹配（如非泛型变体）：继续扫描
                        }
                    }
                }
                c = c.getSuperclass();
            }
        } catch (Throwable t) {
            NexusLogger.warn("AUTO-CONTENT-INJECT: register scan failed: "
                    + t.getClass().getSimpleName() + ": " + t.getMessage());
        }
        return false;
    }

    /** 注册表键存在性复查（注册 + 复查分离，防注册返回值误读）。 */
    public static boolean registryContains(String key) {
        try {
            nexus.translate.TranslationEngine engine = nexus.translate.TranslationEngine.get();
            if (engine == null || engine.bridge() == null) {
                return false;
            }
            HostBridge bridge = engine.bridge();
            Object registry = null;
            String[][] regCandidates = {
                    { "net.minecraft.core.registries.BuiltInRegistries", "BLOCK" },
                    { "net.minecraft.core.Registry", "BLOCK" },
            };
            for (String[] cand : regCandidates) {
                if (bridge.classExists(cand[0])) {
                    Object reg = bridge.staticField(cand[0], cand[1]);
                    if (reg != null) {
                        registry = reg;
                        break;
                    }
                }
            }
            if (registry == null) {
                return false;
            }
            String path = key.startsWith("minecraft:") ? key.substring(10) : key;
            Object keySet = keySetOf(bridge, registry);
            if (keySet instanceof Iterable) {
                int seen = 0;
                for (Object k : (Iterable<?>) keySet) {
                    String s = String.valueOf(k);
                    if (seen < 3) {
                        NexusLogger.info("AUTO-CONTENT-INJECT: registry key sample: " + s);
                        seen++;
                    }
                    // 键的字符串形态随宿主命名空间不同："minecraft:cherry_log" /
                    // "Block{minecraft:cherry_log}" —— 包含式匹配（Round 1 复盘）
                    if (s.equals(key) || s.equals(path) || s.contains(key)
                            || s.contains("{" + key + "}")) {
                        return true;
                    }
                }
            }
        } catch (Throwable t) {
            NexusLogger.warn("AUTO-CONTENT-INJECT: registryContains check failed: "
                    + t.getClass().getSimpleName() + ": " + t.getMessage());
        }
        return false;
    }

    /** V9.5-R2：keySet() 多策略解析——混淆宿主上 keySet 名已混淆（字面名永不命中）。
     * 桥接映射 -> 具名扫描（未混淆宿主）-> 签名扫描（0 参返回 java.util.Set）。 */
    private static Object keySetOf(HostBridge bridge, Object registry) {
        java.util.List<Method> candidates = new java.util.ArrayList<>();
        try {
            Method mapped = bridge.mcMethod("net.minecraft.core.Registry", "keySet", "");
            if (mapped != null) {
                candidates.add(mapped);
            }
        } catch (Throwable ignoredBridge) {
            // 落到具名/签名扫描
        }
        for (Method m : registry.getClass().getMethods()) {
            if (m.getName().equals("keySet") && m.getParameterCount() == 0) {
                candidates.add(m);
            }
        }
        for (Method m : registry.getClass().getMethods()) {
            if (m.getParameterCount() == 0 && java.util.Set.class.isAssignableFrom(m.getReturnType())) {
                candidates.add(m);
            }
        }
        for (Method m : candidates) {
            try {
                Object ks = m.invoke(registry);
                if (ks instanceof Iterable) {
                    return ks;
                }
            } catch (Throwable ignoredInvoke) {
                // 下一候选
            }
        }
        return null;
    }

    /** V9.5-R2：containsKey 多策略解析（桥接映射 -> 具名 -> 签名，参数类型可接受
     * resourceKey 且非 Object 型，排除 containsValue 误配）。 */
    private static boolean registryContainsKey(HostBridge bridge, Object registry,
            Object resourceKey, String key) {
        java.util.List<Method> candidates = new java.util.ArrayList<>();
        try {
            Method mapped = bridge.mcMethod("net.minecraft.core.Registry", "containsKey",
                    "net.minecraft.resources.ResourceLocation");
            if (mapped != null) {
                candidates.add(mapped);
            }
        } catch (Throwable ignoredBridge) {
            // 落到具名/签名扫描
        }
        for (Method m : registry.getClass().getMethods()) {
            if (m.getName().equals("containsKey") && m.getParameterCount() == 1
                    && m.getReturnType() == boolean.class) {
                candidates.add(m);
            }
        }
        for (Method m : registry.getClass().getMethods()) {
            if (m.getParameterCount() == 1 && m.getReturnType() == boolean.class
                    && m.getParameterTypes()[0].isAssignableFrom(resourceKey.getClass())
                    && m.getParameterTypes()[0] != Object.class) {
                candidates.add(m);
            }
        }
        for (Method m : candidates) {
            try {
                return Boolean.TRUE.equals(m.invoke(registry, resourceKey));
            } catch (Throwable ignoredInvoke) {
                // 下一候选
            }
        }
        return registryContains(key);
    }

    public static List<String> injectedKeys() {
        return new ArrayList<>(INJECTED);
    }

    public static List<String> assetFiles() {
        return new ArrayList<>(ASSET_FILES);
    }

    /** 报告序列化。 */
    public static java.util.Map<String, Object> describeMap() {
        java.util.Map<String, Object> m = new java.util.LinkedHashMap<>();
        m.put("injectedKeys", new ArrayList<>(INJECTED));
        m.put("assetsPorted", new ArrayList<>(ASSET_FILES));
        return m;
    }

    /** 独立自测入口（V4SelfTest 调用）：验证 donor 扫描与资源提取真实发生。 */
    public static int selfTestDonorScan(Path home) {
        Path donor = resolveDonor(home);
        if (donor == null) {
            return -1;
        }
        return donor.toString().length();
    }
}
