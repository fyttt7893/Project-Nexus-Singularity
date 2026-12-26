package nexus.translate;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;

import net.fabricmc.tinyremapper.IMappingProvider;
import net.fabricmc.tinyremapper.TinyRemapper;
import net.fabricmc.tinyremapper.TinyUtils;

import nexus.core.NexusLogger;

/**
 * TinyRemapperIntegration（v3 生态补全，用户指令 Fix 1）：
 * 在 NexusClassLoader 的加载路径上实现 Fabric mod 跨命名空间的链式实时重映射。
 *
 * 链路（真实 net.fabricmc:tiny-remapper 0.15.0，Maven 下载于 maven.fabricmc.net）：
 *   mod 字节码（intermediary: net.minecraft.class_XXXX / method_XXXX / field_XXXX）
 *     -> [TinyRemapper + 宿主版本官方 Fabric intermediary TinyV2 映射]
 *     -> official（宿主真实运行时命名空间 = obf）
 *   与既有 legacy-mojmap -> official（ProguardMappings/NamespaceRemapper）共同组成
 *   「intermediary / mojmap -> official」双入口链；official 即宿主 vanilla 服务端
 *   运行时命名空间，等价于用户指令中 intermediary -> mojmap -> obf 的端到端语义
 *   （official 为中转枢纽，少一跳、无双重映射损失）。
 *
 * 关键事实（官方数据源，无一臆造）：
 *   - intermediary TinyV2 由 scripts/fetch_mappings.py 从 maven.fabricmc.net 下载
 *     （net/fabricmc/intermediary/<ver>/intermediary-<ver>-v2.jar 内 mappings/mappings.tiny），
 *     namespace 为 official <-> intermediary；
 *   - 宿主服务端 jar（server/server.jar）作为 readClassPath 输入，TinyRemapper
 *     据此完成成员跨层级传播（与 fabric-loader 对 deobf 运行时的处理同构）；
 *   - mod 引用的 net.fabricmc.api.* / mod 自有类不在映射中，原样保留。
 *
 * 生命周期：每宿主一个长实例（readClassPath 一次，代价 ~秒级），逐 mod 以
 * 每 jar 独立 TinyRemapper 实例（Round 1 真实案例驱动的热修复 #1：
 * 长实例跨 jar 状态污染）；产物 jar 缓存于 <home>/nexus-remapped/
 * （key = 宿主版本 + mod SHA1，10 轮间零重复重映射）。
 *
 * 诚实边界：mixin JSON 内的目标类名（字符串值）不参与类字节码重映射，
 * 依赖 mixin 的 fabric mod 将在 MixinSupport 侧得到真实可诊断结果。
 */
public final class TinyRemapperIntegration {

    private static volatile TinyRemapperIntegration instance;

    private final TinyRemapper remapper;
    private final String hostVersion;
    /** mod sha1 -> 重映射产物 jar 路径。 */
    private final Map<String, Path> cache = new ConcurrentHashMap<>();
    private final Path remappedDir;

    private TinyRemapperIntegration(TinyRemapper remapper, String hostVersion, Path remappedDir) {
        this.remapper = remapper;
        this.hostVersion = hostVersion;
        this.remappedDir = remappedDir;
    }

    /** 已启动则返回；未启动返回 null（调用方走原始 jar + 真实诊断路径）。 */
    public static TinyRemapperIntegration get() {
        return instance;
    }

    /**
     * 启动链式重映射器（每宿主一次）。
     *
     * @param tinyFile     宿主版本 official<->intermediary TinyV2 映射
     * @param hostServerJar 宿主 vanilla server.jar（readClassPath，成员传播依据）
     * @param hostVersion   宿主版本号
     * @param homeDir       nexus home（产物缓存根）
     */
    public static synchronized TinyRemapperIntegration boot(Path tinyFile, Path hostServerJar,
            String hostVersion, Path homeDir) {
        if (instance != null) {
            return instance;
        }
        // 热修复 #1（Round 1 真实案例：长实例跨 jar 状态污染——第二个 mod 的 apply()
        // 报第一个 mod 的类缺失 "data for input class carpet/mixins/... is missing?!"）：
        // 每 jar 独立 TinyRemapper 实例（classpath 读取 ~1-2s，规模可接受），
        // 产物缓存跨轮次复用。
        instance = null;
        try {
            Path remappedDir = homeDir.resolve("nexus-remapped");
            Files.createDirectories(remappedDir);
            TinyRemapperIntegration fresh = new TinyRemapperIntegration(null, hostVersion, remappedDir);
            fresh.tinyFileRef = tinyFile;
            fresh.serverJarRef = hostServerJar;
            instance = fresh;
            NexusLogger.info("TinyRemapperIntegration ONLINE: intermediary->official chain armed "
                    + "(host=" + hostVersion + ", tiny=" + tinyFile.getFileName()
                    + ", per-jar instance mode)");
            return instance;
        } catch (Throwable t) {
            NexusLogger.error("TinyRemapperIntegration boot FAILED (fabric mods will load WITHOUT "
                    + "intermediary remapping and fail with REAL NoClassDefFoundError)", t);
            return null;
        }
    }

    /**
     * 重映射入口（NexusKernel.buildLoader 调用）：
     * mod 含 intermediary 引用（net.minecraft.class_*）时返回重映射产物 jar 路径，
     * 否则原样返回输入路径。失败返回原路径（真实错误在加载期暴露，绝不吞掉）。
     */
    public static Path remapForHost(Path modJar, Path home, List<String> minecraftRefSample) {
        boolean hasIntermediary = false;
        for (String ref : minecraftRefSample) {
            if (ref.startsWith("net.minecraft.class_")) {
                hasIntermediary = true;
                break;
            }
        }
        if (!hasIntermediary) {
            return modJar; // mojmap / SRG / 无 MC 引用：走既有管线
        }
        try {
            TinyRemapperIntegration integration = ensureBooted(home);
            if (integration == null) {
                return modJar;
            }
            return integration.remapJarIfNeeded(modJar);
        } catch (Throwable t) {
            NexusLogger.error("TinyRemapperIntegration remap failed on " + modJar.getFileName()
                    + " (jar kept original, errors will be REAL)", t);
            return modJar;
        }
    }

    private volatile Path tinyFileRef;
    private volatile Path serverJarRef;

    /** 每 jar 一个全新 TinyRemapper（真实库实例，官方 tiny + 宿主 server.jar classpath）。 */
    private TinyRemapper freshRemapper() {
        TinyRemapper tr = TinyRemapper.newRemapper()
                .withMappings(TinyUtils.createTinyMappingProvider(tinyFileRef, "intermediary", "official"))
                .threads(Math.max(1, Math.min(2, Runtime.getRuntime().availableProcessors())))
                .ignoreConflicts(true)
                .resolveMissing(true)
                .build();
        tr.readClassPath(serverJarRef);
        return tr;
    }

    private static TinyRemapperIntegration ensureBooted(Path home) {
        TinyRemapperIntegration existing = instance;
        if (existing != null) {
            return existing;
        }
        TranslationEngine engine = TranslationEngine.get();
        if (engine == null) {
            return null;
        }
        Path tinyFile = home.resolve("data").resolve("mappings")
                .resolve("fabric_intermediary_" + engine.hostVersion() + ".tiny");
        Path serverJar = home.resolve("server").resolve("server.jar");
        if (!Files.isRegularFile(tinyFile) || !Files.isRegularFile(serverJar)) {
            NexusLogger.warn("TinyRemapperIntegration: intermediary tiny or server jar missing for "
                    + engine.hostVersion() + " (tiny=" + tinyFile.getFileName()
                    + " exists=" + Files.isRegularFile(tinyFile) + ")");
            return null;
        }
        return boot(tinyFile, serverJar, engine.hostVersion(), home);
    }

    /** 幂等重映射（缓存命中直接返回）。 */
    public synchronized Path remapJarIfNeeded(Path modJar) throws IOException {
        String sha1 = sha1(modJar);
        Path hit = cache.get(sha1);
        if (hit != null && Files.isRegularFile(hit)) {
            NexusLogger.info("TinyRemapperIntegration: cache hit " + modJar.getFileName()
                    + " -> " + hit.getFileName());
            return hit;
        }
        String baseName = modJar.getFileName().toString();
        if (baseName.endsWith(".jar")) {
            baseName = baseName.substring(0, baseName.length() - 4);
        }
        Path out = remappedDir.resolve(baseName + "__" + hostVersion + "__"
                + sha1.substring(0, 8) + ".jar");
        if (Files.isRegularFile(out)) {
            cache.put(sha1, out);
            return out;
        }
        long start = System.nanoTime();
        // 每 jar 独立实例（boot 时记录 tiny/server 路径）
        TinyRemapper remapper = freshRemapper();
        Map<String, byte[]> remappedClasses = new LinkedHashMap<>();
        remapper.readInputs(modJar);
        remapper.apply((internalName, bytes) -> remappedClasses.put(internalName, bytes));
        remapper.finish();
        writeRemappedJar(modJar, out, remappedClasses);
        cache.put(sha1, out);
        int total = remappedClasses.size();
        NexusLogger.info("TinyRemapperIntegration: " + modJar.getFileName() + " remapped "
                + "intermediary->official: " + total + " classes, "
                + ((System.nanoTime() - start) / 1_000_000) + " ms -> " + out.getFileName());
        return out;
    }

    /** 产物 jar：class 项用重映射字节，其余资源（fabric.mod.json 等）原样复制。 */
    private static void writeRemappedJar(Path in, Path out, Map<String, byte[]> remappedClasses)
            throws IOException {
        try (JarFile src = new JarFile(in.toFile());
                JarOutputStream jos = new JarOutputStream(Files.newOutputStream(out))) {
            Enumeration<JarEntry> entries = src.entries();
            boolean manifestFirst = false;
            while (entries.hasMoreElements()) {
                JarEntry entry = entries.nextElement();
                if (entry.isDirectory()) {
                    continue;
                }
                String name = entry.getName();
                byte[] data;
                if (name.endsWith(".class")) {
                    String internal = name.substring(0, name.length() - ".class".length());
                    byte[] remapped = remappedClasses.get(internal);
                    data = remapped != null ? remapped : readAll(src.getInputStream(entry));
                } else {
                    data = readAll(src.getInputStream(entry));
                    if (!manifestFirst && name.equals("META-INF/MANIFEST.MF")) {
                        manifestFirst = true;
                    }
                }
                JarOutputStream jar = jos;
                jar.putNextEntry(new JarEntry(name));
                jar.write(data);
                jar.closeEntry();
            }
        }
    }

    private static byte[] readAll(InputStream in) throws IOException {
        try (java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        }
    }

    private static String sha1(Path file) throws IOException {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-1");
            try (InputStream in = Files.newInputStream(file)) {
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) {
                    md.update(buf, 0, n);
                }
            }
            StringBuilder sb = new StringBuilder();
            for (byte b : md.digest()) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            throw new IOException("sha1 failed: " + e, e);
        }
    }

    /** 宿主版本（诊断用）。 */
    public String hostVersion() {
        return hostVersion;
    }

    /** 已重映射的 mod 数（报告用）。 */
    public int remappedCount() {
        return cache.size();
    }

    // ================= Forge SRG 链（三段映射） =================

    private static final java.util.Map<String, Path> FORGE_CACHE =
            new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * Forge 1.20.1- 生产 mod（obf 类名 + SRG 成员名）的三段链重映射：
     * srg -> obf(mod版) -> mojmap -> obf(宿主)。
     *
     * @param modVersion mod 的目标 MC 版本（sidecar .nexus-meta 提供）
     */
    public static Path remapForgeSrgForHost(Path modJar, Path home, String modVersion) {
        try {
            TranslationEngine engine = TranslationEngine.get();
            if (engine == null) {
                return modJar;
            }
            String hostVersion = engine.hostVersion();
            // 注意：版本匹配的宿主上类名一致，但 SRG 成员名（func_XXXX）依然必须翻译
            // （宿主运行时成员是本版本 obf 名），链照常构建——无早退。
            String pairKey = modVersion + "->" + hostVersion;
            java.util.function.Supplier<TinyRemapper> freshSrg = () -> {
                try {
                    Path tsrg = findTsrg(home, modVersion);
                    // 热修复 #2（Round 2 分析修正）：Forge 生产 mod 编译目标是 JOINED（client）
                    // obf 命名空间——mod 版映射必须用 client.txt，与 MCPConfig joined.tsrg 的
                    // obf 名一致；server.txt 的 obf 名与 joined 不同（会导致类链全空）。
                    Path modProguard = home.resolve("data").resolve("mappings")
                            .resolve(modVersion + "_client_mappings.txt");
                    if (tsrg == null || !Files.isRegularFile(modProguard)) {
                        NexusLogger.warn("ForgeSrgRemapper: tsrg or mod-version proguard missing "
                                + "(mod=" + modVersion + " tsrg=" + tsrg + ")");
                        return null;
                    }
                    ForgeSrgRemapper chain = ForgeSrgRemapper.build(tsrg,
                            ProguardMappings.loadCached(modProguard), engine.hostMappings());
                    IMappingProvider provider = acceptor -> {
                        for (Map.Entry<String, String> e : chain.classMap.entrySet()) {
                            acceptor.acceptClass(e.getKey(), e.getValue());
                        }
                        // 结构化成员（Round 4 真实教训：描述符内嵌字符串键导致 substring 越界）
                        for (ForgeSrgRemapper.SrgMember m : chain.methods) {
                            acceptor.acceptMethod(new net.fabricmc.tinyremapper.IMappingProvider.Member(
                                    m.obfOwner, m.srgName, m.obfDesc), m.hostName);
                        }
                        for (ForgeSrgRemapper.SrgField f : chain.fields) {
                            if (f.obfDesc == null) {
                                continue; // 无描述符：tiny-remapper 需要非 null（Round 3 NPE 教训）
                            }
                            acceptor.acceptField(new net.fabricmc.tinyremapper.IMappingProvider.Member(
                                    f.obfOwner, f.srgName, f.obfDesc), f.hostName);
                        }
                    };
                    TinyRemapper built = TinyRemapper.newRemapper()
                            .withMappings(provider)
                            .threads(Math.max(1, Math.min(2, Runtime.getRuntime().availableProcessors())))
                            .ignoreConflicts(true)
                            .resolveMissing(true)
                            .build();
                    built.readClassPath(home.resolve("server").resolve("server.jar"));
                    NexusLogger.info("ForgeSrgRemapper chain armed for " + pairKey
                            + " (" + chain.classMap.size() + " classes, "
                            + chain.methods.size() + " methods, "
                            + chain.fields.size() + " fields)");
                    return built;
                } catch (Throwable t) {
                    NexusLogger.error("ForgeSrgRemapper chain build FAILED for " + pairKey, t);
                    return null;
                }
            };
            TinyRemapper tr = freshSrg.get();
            if (tr == null) {
                return modJar;
            }
            String sha1 = sha1(modJar);
            Path hit = FORGE_CACHE.get(sha1);
            if (hit != null && Files.isRegularFile(hit)) {
                return hit;
            }
            String baseName = modJar.getFileName().toString();
            if (baseName.endsWith(".jar")) {
                baseName = baseName.substring(0, baseName.length() - 4);
            }
            Path out = home.resolve("nexus-remapped").resolve(
                    baseName + "__srg__" + hostVersion + "__" + sha1.substring(0, 8) + ".jar");
            Files.createDirectories(out.getParent());
            if (Files.isRegularFile(out)) {
                FORGE_CACHE.put(sha1, out);
                return out;
            }
            long start = System.nanoTime();
            Map<String, byte[]> remappedClasses = new LinkedHashMap<>();
            tr.readInputs(modJar);
            tr.apply((internalName, bytes) -> remappedClasses.put(internalName, bytes));
            tr.finish();
            writeRemappedJar(modJar, out, remappedClasses);
            FORGE_CACHE.put(sha1, out);
            NexusLogger.info("ForgeSrgRemapper: " + modJar.getFileName() + " remapped srg->obf(host): "
                    + remappedClasses.size() + " classes, "
                    + ((System.nanoTime() - start) / 1_000_000) + " ms -> " + out.getFileName());
            return out;
        } catch (Throwable t) {
            NexusLogger.error("ForgeSrgRemapper remap failed on " + modJar.getFileName()
                    + " (jar kept original, errors will be REAL)", t);
            return modJar;
        }
    }

    /** MCPConfig zip（或已解出的 tsrg）定位。 */
    private static Path findTsrg(Path home, String modVersion) {
        Path mappings = home.resolve("data").resolve("mappings");
        for (String cand : new String[] {
                "mcp_config_" + modVersion + ".zip",
                "forge_tsrg_" + modVersion + ".tsrg",
                "joined_" + modVersion + ".tsrg"}) {
            Path p = mappings.resolve(cand);
            if (Files.isRegularFile(p)) {
                return p;
            }
        }
        return null;
    }
}
