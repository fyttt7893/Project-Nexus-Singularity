package nexus.load;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.zip.ZipException;

import nexus.core.NexusLogger;

/**
 * R1-8：JarJar 内嵌依赖运行时提取（Forge jar-in-jar + Fabric jij 双语义）强化版。
 *
 * <p>与 NexusKernel 内嵌的旧实现（v4/V9.4）行为兼容（同目标目录、同挂载顺序），
 * 公有方法签名与内核调用点完全一致，接线只需把
 * {@code NexusKernel.collectJarJar / extractJarJar} 方法体替换为本类委托。</p>
 *
 * <p>强化点（混沌测试嵌套 in.jar 失败槽位治理）：
 * <ol>
 *   <li>嵌套 in.jar（jar 里的 jar 里的 jar）递归深度上限 {@link #MAX_NESTING_DEPTH}
 *       + 路径环检测（同一物理 jar 只访问一次，符号链接解析为真实路径参与判重）。</li>
 *   <li>提取冲突：同路径不同内容按 SHA-256 去重决策——保留首个，日志记录被丢弃项。</li>
 *   <li>损坏条目（{@link ZipException} 等）逐条容错：跳过并记录，不中断整轮提取。</li>
 *   <li>提取清单：每个成功提取槽位打印一行 {@code [JARJAR] extracted <path> (<bytes> bytes)}。</li>
 *   <li>符号链接 / 路径穿越（{@code ..}、绝对路径、空字节）防护，目标必须落在
 *       {@code <home>/nexus-remapped/jarjar/} 根内。</li>
 * </ol>
 */
public final class JarJarExtractor {

    /** 嵌套 in.jar 最大递归深度（含最外层容器）。zip-bomb / 自引用链保险丝。 */
    public static final int MAX_NESTING_DEPTH = 8;

    /** Forge JarJar 与 Fabric jij 内嵌依赖前缀。 */
    private static final String FORGE_PREFIX = "META-INF/jarjar/";
    private static final String FABRIC_PREFIX = "META-INF/jars/";

    /** 槽位内容注册表：目标绝对路径 -> 已落盘内容 SHA-256（hex，小写）。 */
    private static final ConcurrentHashMap<String, String> SLOT_SHA = new ConcurrentHashMap<>();

    /** 成功提取的槽位计数（R2-12 自检面；含同内容去重复用）。 */
    private static final AtomicInteger EXTRACTED = new AtomicInteger();

    private JarJarExtractor() {
    }

    // ------------------------------------------------------------------
    // 对外 API（与 NexusKernel 旧私有方法一一对应）
    // ------------------------------------------------------------------

    /**
     * 递归收集 JarJar（含嵌套的嵌套），先到先得顺序写入 {@code out}。
     * 与内核旧签名兼容；深度与环检测内建。
     */
    public static void collectJarJar(Path jar, Path home, List<Path> out, Set<Path> seen) {
        collect(jar, home, out, seen, 0);
    }

    /**
     * 提取单容器内全部内嵌依赖：{@code META-INF/jarjar/*.jar}（Forge）
     * + {@code META-INF/jars/*.jar}（Fabric jij）
     * -> {@code <home>/nexus-remapped/jarjar/<modjar名>/} 展开。
     * 逐条容错：单条损坏/冲突不中断其余条目。
     */
    public static List<Path> extractJarJar(Path modJar, Path home) {
        List<Path> out = new ArrayList<>();
        if (modJar == null || home == null) {
            return out;
        }
        Path root = jarJarRoot(home);
        String dirName = safeDirName(modJar);
        try (JarFile jf = new JarFile(modJar.toFile())) {
            Enumeration<JarEntry> entries = jf.entries();
            while (entries.hasMoreElements()) {
                JarEntry je = entries.nextElement();
                String n = je.getName();
                boolean forgeJarJar = n.startsWith(FORGE_PREFIX) && n.endsWith(".jar");
                boolean fabricJij = n.startsWith(FABRIC_PREFIX) && n.endsWith(".jar");
                if (je.isDirectory() || !(forgeJarJar || fabricJij)) {
                    continue;
                }
                // R1-8：路径穿越 / 符号链接条目名防护
                if (!isSafeEntryName(n)) {
                    NexusLogger.warn("[JARJAR] unsafe entry name rejected: " + n
                            + " in " + modJar.getFileName());
                    continue;
                }
                String top = n.substring(n.lastIndexOf('/') + 1);
                Path target = root.resolve(dirName).resolve(top);
                if (!isUnderRoot(target, root)) {
                    NexusLogger.warn("[JARJAR] path traversal blocked: entry " + n
                            + " in " + modJar.getFileName() + " resolves outside jarjar root");
                    continue;
                }
                // R1-8：逐条容错——损坏条目跳过并记录，不中断整体提取
                try {
                    extractEntry(jf, je, target, root, n, modJar, out);
                } catch (ZipException ze) {
                    NexusLogger.warn("[JARJAR] corrupt entry skipped: " + n + " in "
                            + modJar.getFileName() + " (ZipException"
                            + (ze.getMessage() != null ? ": " + ze.getMessage() : "") + ")");
                } catch (IOException ioe) {
                    NexusLogger.warn("[JARJAR] entry extraction failed, skipped: " + n
                            + " in " + modJar.getFileName() + " (" + ioe.getClass().getSimpleName()
                            + (ioe.getMessage() != null ? ": " + ioe.getMessage() : "") + ")");
                }
            }
        } catch (ZipException ze) {
            NexusLogger.warn("jarjar extraction failed for " + modJar.getFileName()
                    + " (ZipException" + (ze.getMessage() != null ? ": " + ze.getMessage() : "")
                    + ")");
        } catch (Throwable t) {
            NexusLogger.warn("jarjar extraction failed for " + modJar.getFileName() + ": "
                    + t.getClass().getSimpleName());
        }
        if (!out.isEmpty()) {
            List<String> names = new ArrayList<>();
            for (Path p : out) {
                names.add(p.getFileName().toString());
            }
            NexusLogger.result("JARJAR-EXTRACTED: " + modJar.getFileName() + " -> " + names
                    + " (mounted as bay extras, real Forge jar-in-jar semantics)");
        }
        return out;
    }

    // ------------------------------------------------------------------
    // 递归（深度上限 + 路径环检测）
    // ------------------------------------------------------------------

    private static void collect(Path jar, Path home, List<Path> out, Set<Path> seen, int depth) {
        if (jar == null) {
            return;
        }
        if (depth >= MAX_NESTING_DEPTH) {
            NexusLogger.warn("[JARJAR] max nesting depth " + MAX_NESTING_DEPTH
                    + " reached at " + jar.getFileName() + "; deeper in.jar skipped");
            return;
        }
        // R1-8：路径环检测——真实路径判重（符号链接/硬链接指向同一物理 jar 视为同一节点）
        if (!seen.add(visitKey(jar))) {
            return;
        }
        for (Path nested : extractJarJar(jar, home)) {
            out.add(nested);
            collect(nested, home, out, seen, depth + 1);
        }
    }

    /** 访问键：优先 toRealPath（解析符号链接，天然识别链接环）；不可解析回退绝对规范化路径。 */
    private static Path visitKey(Path p) {
        try {
            return p.toRealPath();
        } catch (IOException unresolved) {
            return p.toAbsolutePath().normalize();
        }
    }

    // ------------------------------------------------------------------
    // 单条目提取（SHA-256 去重决策 + 清单行）
    // ------------------------------------------------------------------

    private static void extractEntry(JarFile jf, JarEntry je, Path target, Path root,
            String entryName, Path modJar, List<Path> out) throws IOException {
        if (Files.isSymbolicLink(target)) {
            // R1-8：拒绝经符号链接落盘（防穿越写）
            NexusLogger.warn("[JARJAR] symlink target refused: " + target.toAbsolutePath());
            return;
        }
        if (Files.isDirectory(target)) {
            NexusLogger.warn("[JARJAR] conflict: target is a directory, entry discarded: "
                    + entryName + " -> " + target.toAbsolutePath());
            return;
        }
        // R1-8：目标目录链上的符号链接防护（root -> ... -> target 父目录逐级检查）
        Path parent = target.toAbsolutePath().normalize().getParent();
        if (parent == null || containsSymlink(root, parent)) {
            NexusLogger.warn("[JARJAR] symlink in target path refused: " + target.toAbsolutePath());
            return;
        }
        Files.createDirectories(target.getParent());

        // 先落临时文件（边拷边算 SHA-256），避免为哈希把条目读两遍
        Path tmp = target.resolveSibling(target.getFileName() + ".tmp-"
                + Long.toHexString(System.nanoTime()));
        long bytes;
        String sha;
        try {
            MessageDigest md = sha256Digest();
            try (InputStream in = jf.getInputStream(je)) {
                if (in == null) {
                    throw new ZipException("unreadable entry");
                }
                try (DigestInputStream din = new DigestInputStream(in, md);
                        OutputStream os = Files.newOutputStream(tmp)) {
                    bytes = din.transferTo(os);
                }
            }
            sha = HexFormat.of().formatHex(md.digest());
        } catch (IOException | RuntimeException failure) {
            deleteQuietly(tmp);
            throw failure;
        }

        // R1-8：SHA-256 冲突决策——同路径不同内容保留首个，记录被丢弃项
        if (Files.isRegularFile(target)) {
            String existingSha = slotSha(target);
            if (existingSha.equals(sha)) {
                deleteQuietly(tmp); // 内容相同：复用首个（等价于去重，非冲突）
                out.add(target);
                EXTRACTED.incrementAndGet();
                NexusLogger.result("[JARJAR] extracted " + target.toAbsolutePath()
                        + " (" + Files.size(target) + " bytes)");
                return;
            }
            deleteQuietly(tmp);
            NexusLogger.warn("[JARJAR] conflict: keep first " + target.getFileName()
                    + " (sha256 " + shortSha(existingSha) + "), discard entry " + entryName
                    + " from " + modJar.getFileName() + " (sha256 " + shortSha(sha) + ")");
            return;
        }
        try {
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException moveFailure) {
            deleteQuietly(tmp);
            throw moveFailure;
        }
        SLOT_SHA.put(slotKey(target), sha);
        out.add(target);
        EXTRACTED.incrementAndGet();
        // R1-8：提取清单行（测试断言锚点）
        NexusLogger.result("[JARJAR] extracted " + target.toAbsolutePath()
                + " (" + bytes + " bytes)");
    }

    /** 成功提取的内嵌依赖槽位计数（R2-12 V8SelfTest 汇总面；含去重复用）。 */
    public static int extractedCount() {
        return EXTRACTED.get();
    }

    /** 槽位内容 SHA-256（注册表缓存；未命中则读盘计算并回填）。 */
    private static String slotSha(Path target) throws IOException {
        String key = slotKey(target);
        String cached = SLOT_SHA.get(key);
        if (cached != null) {
            return cached;
        }
        try (InputStream in = Files.newInputStream(target)) {
            MessageDigest md = sha256Digest();
            byte[] buf = new byte[8192];
            int r;
            while ((r = in.read(buf)) > 0) {
                md.update(buf, 0, r);
            }
            String sha = HexFormat.of().formatHex(md.digest());
            SLOT_SHA.put(key, sha);
            return sha;
        }
    }

    private static String slotKey(Path target) {
        return target.toAbsolutePath().normalize().toString();
    }

    private static MessageDigest sha256Digest() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 unavailable", impossible);
        }
    }

    private static String shortSha(String sha) {
        return sha.length() > 12 ? sha.substring(0, 12) : sha;
    }

    private static void deleteQuietly(Path p) {
        try {
            Files.deleteIfExists(p);
        } catch (IOException ignored) {
            // 临时文件清理失败不影响提取决策
        }
    }

    // ------------------------------------------------------------------
    // 路径安全
    // ------------------------------------------------------------------

    /** jarjar 提取根：<home>/nexus-remapped/jarjar。 */
    private static Path jarJarRoot(Path home) {
        return home.resolve("nexus-remapped").resolve("jarjar");
    }

    /** 条目名安全：无空字节、非绝对、不含反斜杠、无 {@code ..} 路径段。 */
    static boolean isSafeEntryName(String name) {
        if (name == null || name.isEmpty() || name.indexOf('\u0000') >= 0
                || name.charAt(0) == '/' || name.indexOf('\\') >= 0) {
            return false;
        }
        int segStart = 0;
        int len = name.length();
        for (int i = 0; i <= len; i++) {
            if (i == len || name.charAt(i) == '/') {
                int segLen = i - segStart;
                if (segLen == 0) {
                    return false; // "a//b" 规避 basename 剥离
                }
                if (segLen == 2 && name.charAt(segStart) == '.'
                        && name.charAt(segStart + 1) == '.') {
                    return false;
                }
                if (segLen == 1 && name.charAt(segStart) == '.') {
                    return false; // "." 段
                }
                segStart = i + 1;
            }
        }
        return true;
    }

    /** 目标规范化后必须仍位于 jarjar 根内。 */
    static boolean isUnderRoot(Path target, Path root) {
        return target.toAbsolutePath().normalize()
                .startsWith(root.toAbsolutePath().normalize());
    }

    /** root（含）到 dir（含）之间任一组件为符号链接即视为不安全。 */
    static boolean containsSymlink(Path root, Path dir) {
        Path r = root.toAbsolutePath().normalize();
        Path d = dir.toAbsolutePath().normalize();
        if (!d.startsWith(r)) {
            return true; // 根外 = 不安全
        }
        Path cur = r;
        for (int i = r.getNameCount(); i < d.getNameCount(); i++) {
            cur = cur.resolve(d.getName(i));
            if (Files.isSymbolicLink(cur)) {
                return true;
            }
        }
        return false;
    }

    /** 提取子目录名（容器 jar 文件名）：拒绝 {@code .}/{@code ..}/空，剔除分隔符。 */
    static String safeDirName(Path modJar) {
        String name = modJar.getFileName() == null ? "" : modJar.getFileName().toString();
        if (name.isEmpty() || ".".equals(name) || "..".equals(name)) {
            return "unnamed-mod";
        }
        String cleaned = name.replace('/', '_').replace('\\', '_');
        if (cleaned.isEmpty() || ".".equals(cleaned) || "..".equals(cleaned)) {
            return "unnamed-mod";
        }
        return cleaned;
    }
}
