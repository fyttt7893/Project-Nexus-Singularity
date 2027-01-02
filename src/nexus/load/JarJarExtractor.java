package nexus.load;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.zip.CRC32;
import java.util.zip.ZipException;

import nexus.core.NexusLogger;

/**
 * R1-8 / SA-1.8：JarJar 内嵌依赖运行时提取（Forge jar-in-jar + Fabric jij 双语义）强化版。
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
 *
 * <p>SA-1.8 递归提取加固（真实变体四项）：
 * <ol>
 *   <li><b>metadata.json 缺失兜底</b>：{@code META-INF/jarjar/metadata.json} 在位时按其
 *       声明集（{@code path} + {@code sha256}）装载并做完整性校验；缺失 / 不可解析 /
 *       无可用声明时回退为目录扫描（{@code META-INF/jarjar/*.jar} 全量），日志标明兜底原因。</li>
 *   <li><b>嵌套再嵌套 + zip-bomb 保险丝</b>：递归深度上限 {@link #MAX_NESTING_DEPTH}（8），
 *       单条目解压上限 {@link #MAX_ENTRY_BYTES}（64MB）、累计解压上限
 *       {@link #MAX_TOTAL_BYTES}（512MB），流式计数熔断（谎报 size 的条目同样被拦）。</li>
 *   <li><b>路径穿越规范化拒绝</b>：条目名先规范化（折叠 {@code ./}、重复分隔符），含
 *       {@code ../}、绝对路径、反斜杠、空字节的条目规范化失败即拒绝并打 {@code [JARJAR]} 日志。</li>
 *   <li><b>已提取缓存</b>：以条目 {@code CRC32:size:条目名} 为键记录已落盘槽位；命中则
 *       直接复用（跨 JVM 冷启动时以磁盘 CRC32 校验代替解压），避免重复解压。</li>
 * </ol>
 */
public final class JarJarExtractor {

    /** 嵌套 in.jar 最大递归深度（含最外层容器）。zip-bomb / 自引用链保险丝。 */
    public static final int MAX_NESTING_DEPTH = 8;

    /** SA-1.8：单条目解压上限 64MB（谎报 size 的条目在流式计数处熔断）。 */
    public static final long MAX_ENTRY_BYTES = 64L * 1024L * 1024L;

    /** SA-1.8：单次 JVM 运行内 jarjar 解压总量上限 512MB（跨容器 / 跨深度累计）。 */
    public static final long MAX_TOTAL_BYTES = 512L * 1024L * 1024L;

    /** SA-1.8：metadata.json 自身读取上限（元数据也可能被塞爆）。 */
    private static final long MAX_METADATA_BYTES = 1024L * 1024L;

    /** Forge JarJar 与 Fabric jij 内嵌依赖前缀。 */
    private static final String FORGE_PREFIX = "META-INF/jarjar/";
    private static final String FABRIC_PREFIX = "META-INF/jars/";

    /** SA-1.8：Forge jarjar 声明清单（缺失即走目录扫描兜底）。 */
    private static final String METADATA_PATH = FORGE_PREFIX + "metadata.json";

    /** 槽位内容注册表：目标绝对路径 -> 已落盘内容 SHA-256（hex，小写）。 */
    private static final ConcurrentHashMap<String, String> SLOT_SHA = new ConcurrentHashMap<>();

    /** SA-1.8 提取缓存：条目指纹（CRC32:size:条目名）-> 已落盘槽位绝对路径。 */
    private static final ConcurrentHashMap<String, Path> EXTRACT_CACHE = new ConcurrentHashMap<>();

    /** SA-1.8 累计解压字节（预算熔断判据；被拒条目已写入的部分同样计入）。 */
    private static final AtomicLong TOTAL_UNCOMPRESSED = new AtomicLong();

    /** SA-1.8 预算熔断一次性日志闸（防同一轮提取刷屏）。 */
    private static final AtomicBoolean BUDGET_WARNED = new AtomicBoolean();

    /** 成功提取的槽位计数（R2-12 自检面；含同内容去重复用与 SA-1.8 缓存命中）。 */
    private static final AtomicInteger EXTRACTED = new AtomicInteger();

    /** SA-1.8 缓存命中计数（自检面：重复提取同一 jar 应命中且解压量为 0）。 */
    private static final AtomicInteger CACHE_HITS = new AtomicInteger();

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
     * 逐条容错：单条损坏 / 冲突 / 预算超限不中断其余条目。
     */
    public static List<Path> extractJarJar(Path modJar, Path home) {
        List<Path> out = new ArrayList<>();
        if (modJar == null || home == null) {
            return out;
        }
        Path root = jarJarRoot(home);
        String dirName = safeDirName(modJar);
        try (JarFile jf = new JarFile(modJar.toFile())) {
            // SA-1.8：metadata.json 优先（Forge jarjar 声明集 + sha256 完整性），
            // 缺失 / 不可解析 / 无可用声明 -> null，由目录扫描兜底
            Map<String, String> declared = readDeclared(jf);
            List<JarEntry> candidates = new ArrayList<>();
            List<String> candidateNames = new ArrayList<>();
            Enumeration<JarEntry> entries = jf.entries();
            while (entries.hasMoreElements()) {
                JarEntry je = entries.nextElement();
                if (je.isDirectory()) {
                    continue;
                }
                String n;
                try {
                    n = normalizeEntryName(je.getName());
                } catch (IllegalArgumentException unsafe) {
                    // SA-1.8：规范化即拒绝 ../、绝对路径、反斜杠、空字节等穿越形态
                    NexusLogger.warn("[JARJAR] path traversal rejected: entry " + je.getName()
                            + " in " + modJar.getFileName() + " (" + unsafe.getMessage() + ")");
                    continue;
                }
                if (!isSafeEntryName(n)) {
                    NexusLogger.warn("[JARJAR] unsafe entry name rejected: " + n
                            + " in " + modJar.getFileName());
                    continue;
                }
                boolean forgeJarJar = n.startsWith(FORGE_PREFIX) && n.endsWith(".jar");
                boolean fabricJij = n.startsWith(FABRIC_PREFIX) && n.endsWith(".jar");
                if (!(forgeJarJar || fabricJij)) {
                    continue;
                }
                // SA-1.8：Forge 侧按 metadata.json 声明集过滤（Forge 运行时语义：
                // 未声明条目不装载）；Fabric jij 无声明清单概念，始终全量
                if (forgeJarJar && declared != null && !declared.containsKey(n)) {
                    NexusLogger.info("[JARJAR] undeclared nested jar ignored: " + n
                            + " in " + modJar.getFileName());
                    continue;
                }
                candidates.add(je);
                candidateNames.add(n);
            }
            reportMissingDeclarations(declared, candidateNames, modJar);
            if (declared == null && hasForgeCandidate(candidateNames)) {
                // SA-1.8：metadata.json 缺失兜底——按目录扫描提取（真实变体：
                // 只打包了 *.jar 却漏写 / 写坏声明清单）。Fabric jij 本就无清单
                // 概念，不在此告警，避免每个 Fabric mod 都刷一条噪音
                NexusLogger.warn("[JARJAR] metadata.json missing or unusable in "
                        + modJar.getFileName() + "; directory-scan fallback for "
                        + candidates.size() + " nested jar(s)");
            }
            for (int i = 0; i < candidates.size(); i++) {
                JarEntry je = candidates.get(i);
                String n = candidateNames.get(i);
                String top = n.substring(n.lastIndexOf('/') + 1);
                Path target = root.resolve(dirName).resolve(top);
                if (!isUnderRoot(target, root)) {
                    NexusLogger.warn("[JARJAR] path traversal blocked: entry " + n
                            + " in " + modJar.getFileName() + " resolves outside jarjar root");
                    continue;
                }
                try {
                    extractEntry(jf, je, target, root, n, modJar, out,
                            declared == null ? null : declared.get(n));
                } catch (BudgetExceededException budget) {
                    // SA-1.8：zip-bomb 保险丝熔断——条目跳过，日志带具体上限
                    NexusLogger.warn("[JARJAR] decompression budget exceeded, entry skipped: "
                            + n + " in " + modJar.getFileName() + " (" + budget.getMessage()
                            + ")");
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
    // metadata.json（SA-1.8：声明集解析 + 缺失兜底判定）
    // ------------------------------------------------------------------

    /**
     * SA-1.8：读取 Forge jarjar 声明清单。
     *
     * @return 声明路径（已规范化）-> sha256（清单未给出时为 null 值）；
     *         清单缺失 / 不可读 / 不可解析 / 无可用声明时返回 {@code null}（目录扫描兜底）
     */
    private static Map<String, String> readDeclared(JarFile jf) {
        JarEntry meta = jf.getJarEntry(METADATA_PATH);
        if (meta == null) {
            return null;
        }
        try (InputStream in = jf.getInputStream(meta)) {
            if (in == null) {
                NexusLogger.warn("[JARJAR] metadata.json has no readable stream; "
                        + "falling back to directory scan");
                return null;
            }
            String json = new String(readBounded(in, MAX_METADATA_BYTES), StandardCharsets.UTF_8);
            Map<String, String> declared = parseDeclarations(json);
            if (declared.isEmpty()) {
                NexusLogger.warn("[JARJAR] metadata.json has no usable path declarations; "
                        + "falling back to directory scan");
                return null;
            }
            NexusLogger.info("[JARJAR] metadata.json declared " + declared.size()
                    + " nested jar(s)");
            return declared;
        } catch (IOException | RuntimeException bad) {
            NexusLogger.warn("[JARJAR] metadata.json unreadable ("
                    + bad.getClass().getSimpleName() + "); falling back to directory scan");
            return null;
        }
    }

    /** SA-1.8：候选集中是否存在 Forge jarjar 侧条目（兜底告警只在 Forge 语义下有意义）。 */
    private static boolean hasForgeCandidate(List<String> candidateNames) {
        for (String n : candidateNames) {
            if (n.startsWith(FORGE_PREFIX)) {
                return true;
            }
        }
        return false;
    }

    /** SA-1.8：清单声明了但容器内不存在的条目 -> 记录（清单与 zip 内容漂移）。 */
    private static void reportMissingDeclarations(Map<String, String> declared,
            List<String> present, Path modJar) {
        if (declared == null || declared.isEmpty()) {
            return;
        }
        Set<String> have = new HashSet<>(present);
        for (String path : declared.keySet()) {
            if (!have.contains(path)) {
                NexusLogger.warn("[JARJAR] declared but absent in container: " + path
                        + " in " + modJar.getFileName());
            }
        }
    }

    /**
     * SA-1.8：从 metadata.json 文本提取 {@code {"path": ..., "sha256": ...}} 声明对。
     * 极简 JSON 解析（JDK-only，不引第三方），兼容 {@code {"jars":[...]}} 与任意嵌套形态。
     */
    static Map<String, String> parseDeclarations(String json) {
        Map<String, String> out = new LinkedHashMap<>();
        if (json == null || json.isBlank()) {
            return out;
        }
        Object root;
        try {
            root = new JsonCursor(json).value();
        } catch (RuntimeException malformed) {
            NexusLogger.warn("[JARJAR] metadata.json malformed: " + malformed.getMessage());
            return out;
        }
        collectDeclarations(root, out);
        return out;
    }

    /** 递归收集声明对；声明路径同样走规范化安全校验（清单本身不可信）。 */
    private static void collectDeclarations(Object node, Map<String, String> out) {
        if (node instanceof Map<?, ?> obj) {
            Object pathValue = obj.get("path");
            if (pathValue instanceof String rawPath && !rawPath.isBlank()) {
                try {
                    String normalized = normalizeEntryName(rawPath.trim());
                    if (isSafeEntryName(normalized)) {
                        Object sha = obj.get("sha256");
                        out.put(normalized, sha instanceof String hex ? hex : null);
                    }
                } catch (IllegalArgumentException unsafe) {
                    NexusLogger.warn("[JARJAR] metadata.json declares unsafe path, ignored: "
                            + rawPath + " (" + unsafe.getMessage() + ")");
                }
            }
            for (Object child : obj.values()) {
                collectDeclarations(child, out);
            }
        } else if (node instanceof List<?> array) {
            for (Object child : array) {
                collectDeclarations(child, out);
            }
        }
    }

    /** SA-1.8：极简 JSON 游标解析器（对象 / 数组 / 字符串 / 数字 / 布尔 / null）。 */
    private static final class JsonCursor {

        private final String text;
        private int pos;

        JsonCursor(String text) {
            this.text = text;
        }

        Object value() {
            skipWhitespace();
            char c = peek();
            switch (c) {
                case '{':
                    return object();
                case '[':
                    return array();
                case '"':
                    return string();
                case 't':
                    literal("true");
                    return Boolean.TRUE;
                case 'f':
                    literal("false");
                    return Boolean.FALSE;
                case 'n':
                    literal("null");
                    return null;
                default:
                    return number();
            }
        }

        private Map<String, Object> object() {
            Map<String, Object> obj = new LinkedHashMap<>();
            pos++; // '{'
            skipWhitespace();
            if (peek() == '}') {
                pos++;
                return obj;
            }
            while (true) {
                skipWhitespace();
                if (peek() != '"') {
                    throw new IllegalStateException("expected key at offset " + pos);
                }
                String key = string();
                skipWhitespace();
                if (peek() != ':') {
                    throw new IllegalStateException("expected ':' at offset " + pos);
                }
                pos++;
                obj.put(key, value());
                skipWhitespace();
                char c = peek();
                if (c == ',') {
                    pos++;
                    continue;
                }
                if (c == '}') {
                    pos++;
                    return obj;
                }
                throw new IllegalStateException("expected ',' or '}' at offset " + pos);
            }
        }

        private List<Object> array() {
            List<Object> list = new ArrayList<>();
            pos++; // '['
            skipWhitespace();
            if (peek() == ']') {
                pos++;
                return list;
            }
            while (true) {
                list.add(value());
                skipWhitespace();
                char c = peek();
                if (c == ',') {
                    pos++;
                    continue;
                }
                if (c == ']') {
                    pos++;
                    return list;
                }
                throw new IllegalStateException("expected ',' or ']' at offset " + pos);
            }
        }

        private String string() {
            pos++; // 开引号
            StringBuilder sb = new StringBuilder();
            while (true) {
                char c = peek();
                pos++;
                if (c == '"') {
                    return sb.toString();
                }
                if (c != '\\') {
                    sb.append(c);
                    continue;
                }
                char esc = peek();
                pos++;
                switch (esc) {
                    case '"' -> sb.append('"');
                    case '\\' -> sb.append('\\');
                    case '/' -> sb.append('/');
                    case 'b' -> sb.append('\b');
                    case 'f' -> sb.append('\f');
                    case 'n' -> sb.append('\n');
                    case 'r' -> sb.append('\r');
                    case 't' -> sb.append('\t');
                    case 'u' -> {
                        if (pos + 4 > text.length()) {
                            throw new IllegalStateException("truncated \\u escape at " + pos);
                        }
                        sb.append((char) Integer.parseInt(text.substring(pos, pos + 4), 16));
                        pos += 4;
                    }
                    default -> throw new IllegalStateException("bad escape \\" + esc);
                }
            }
        }

        private Object number() {
            int start = pos;
            while (pos < text.length() && "+-0123456789.eE".indexOf(text.charAt(pos)) >= 0) {
                pos++;
            }
            String raw = text.substring(start, pos);
            if (raw.isEmpty()) {
                throw new IllegalStateException("unexpected token at offset " + start);
            }
            try {
                return Long.valueOf(raw);
            } catch (NumberFormatException notIntegral) {
                try {
                    return Double.valueOf(raw);
                } catch (NumberFormatException stillBad) {
                    return raw;
                }
            }
        }

        private void literal(String word) {
            if (!text.startsWith(word, pos)) {
                throw new IllegalStateException("bad literal at offset " + pos);
            }
            pos += word.length();
        }

        private void skipWhitespace() {
            while (pos < text.length() && Character.isWhitespace(text.charAt(pos))) {
                pos++;
            }
        }

        private char peek() {
            if (pos >= text.length()) {
                throw new IllegalStateException("unexpected end of json at offset " + pos);
            }
            return text.charAt(pos);
        }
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
    // 单条目提取（SA-1.8 缓存命中 + 预算熔断 + SHA-256 去重决策）
    // ------------------------------------------------------------------

    private static void extractEntry(JarFile jf, JarEntry je, Path target, Path root,
            String entryName, Path modJar, List<Path> out, String expectedSha) throws IOException {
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

        // SA-1.8：已提取缓存命中——指纹一致即复用槽位，完全跳过解压
        if (cacheHit(je, target, entryName, out)) {
            return;
        }

        // SA-1.8：声明尺寸超限的条目在解压前快速否决（避免先膨胀再判定）
        if (je.getSize() > MAX_ENTRY_BYTES) {
            throw new BudgetExceededException("entry " + entryName + " declares "
                    + je.getSize() + " bytes > " + (MAX_ENTRY_BYTES >> 20) + "MB cap");
        }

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
                    bytes = transferWithBudget(din, os, entryName);
                }
            }
            sha = HexFormat.of().formatHex(md.digest());
        } catch (IOException | RuntimeException failure) {
            deleteQuietly(tmp);
            throw failure;
        }

        // SA-1.8：metadata.json 声明的 sha256 完整性校验——不一致视为损坏/被替换，拒绝落盘
        if (expectedSha != null && !expectedSha.isBlank()
                && !expectedSha.trim().equalsIgnoreCase(sha)) {
            deleteQuietly(tmp);
            NexusLogger.warn("[JARJAR] sha256 mismatch, entry rejected: " + entryName
                    + " in " + modJar.getFileName() + " (declared "
                    + shortSha(expectedSha.trim()) + ", actual " + shortSha(sha) + ")");
            return;
        }

        // R1-8：SHA-256 冲突决策——同路径不同内容保留首个，记录被丢弃项
        if (Files.isRegularFile(target)) {
            String existingSha = slotSha(target);
            if (existingSha.equals(sha)) {
                deleteQuietly(tmp); // 内容相同：复用首个（等价于去重，非冲突）
                registerCache(je, entryName, target);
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
        registerCache(je, entryName, target);
        out.add(target);
        EXTRACTED.incrementAndGet();
        // R1-8：提取清单行（测试断言锚点）
        NexusLogger.result("[JARJAR] extracted " + target.toAbsolutePath()
                + " (" + bytes + " bytes)");
    }

    /**
     * SA-1.8：缓存命中判定（两级）。
     * <ol>
     *   <li>同 JVM 内存表命中且槽位仍在、尺寸一致 -> 直接复用（零解压、零哈希）。</li>
     *   <li>跨 JVM 冷启动：槽位尺寸 == 条目声明尺寸且磁盘 CRC32 == 条目 CRC32
     *       -> 复用（只读磁盘算 CRC，不解压 zip 条目）。</li>
     * </ol>
     * 条目无指纹（CRC / size 未知）或槽位内容不符时按未命中处理，交由完整解压 + SHA 决策。
     */
    private static boolean cacheHit(JarEntry je, Path target, String entryName, List<Path> out)
            throws IOException {
        long crc = je.getCrc();
        long size = je.getSize();
        if (crc < 0 || size < 0 || !Files.isRegularFile(target) || Files.size(target) != size) {
            return false;
        }
        String key = cacheKey(je, entryName);
        Path slot = slotPath(target);
        boolean memoryHit = slot.equals(EXTRACT_CACHE.get(key));
        if (!memoryHit && crc32Of(target) != crc) {
            // 同名异内容：不误判为缓存命中，回落到 SHA-256 冲突决策
            return false;
        }
        CACHE_HITS.incrementAndGet();
        EXTRACTED.incrementAndGet();
        EXTRACT_CACHE.put(key, slot);
        out.add(target);
        NexusLogger.result("[JARJAR] cache hit " + slot + " (" + size + " bytes, crc32 "
                + Long.toHexString(crc) + ") — reuse extracted slot, decompression skipped");
        return true;
    }

    /** SA-1.8：缓存键 = CRC32 + size + 规范化条目名（同名异内容 / 同内容异名均可区分）。 */
    private static String cacheKey(JarEntry je, String entryName) {
        return Long.toHexString(je.getCrc()) + ':' + je.getSize() + ':' + entryName;
    }

    private static void registerCache(JarEntry je, String entryName, Path target) {
        if (je.getCrc() >= 0 && je.getSize() >= 0) {
            EXTRACT_CACHE.put(cacheKey(je, entryName), slotPath(target));
        }
    }

    /** SA-1.8：磁盘槽位 CRC32（只读文件，不触碰 zip 解压流）。 */
    private static long crc32Of(Path file) throws IOException {
        CRC32 crc = new CRC32();
        try (InputStream in = Files.newInputStream(file)) {
            byte[] buf = new byte[64 * 1024];
            int r;
            while ((r = in.read(buf)) > 0) {
                crc.update(buf, 0, r);
            }
        }
        return crc.getValue();
    }

    /**
     * SA-1.8：带预算的流式拷贝（边拷边喂 SHA-256）。
     * 双保险丝：单条目 {@link #MAX_ENTRY_BYTES}、累计 {@link #MAX_TOTAL_BYTES}；
     * 流式计数意味着谎报 size 的 zip-bomb 同样在写入过程中被熔断。
     */
    private static long transferWithBudget(InputStream in, OutputStream os, String entryName)
            throws IOException {
        byte[] buf = new byte[64 * 1024];
        long entryBytes = 0;
        int r;
        while ((r = in.read(buf)) > 0) {
            entryBytes += r;
            if (entryBytes > MAX_ENTRY_BYTES) {
                throw new BudgetExceededException("entry " + entryName + " exceeds "
                        + (MAX_ENTRY_BYTES >> 20) + "MB decompression cap");
            }
            if (TOTAL_UNCOMPRESSED.addAndGet(r) > MAX_TOTAL_BYTES) {
                if (BUDGET_WARNED.compareAndSet(false, true)) {
                    NexusLogger.warn("[JARJAR] total jarjar decompression budget "
                            + (MAX_TOTAL_BYTES >> 20)
                            + "MB exhausted — remaining nested jar(s) skipped (zip-bomb fuse)");
                }
                throw new BudgetExceededException("total jarjar decompression budget "
                        + (MAX_TOTAL_BYTES >> 20) + "MB exhausted");
            }
            os.write(buf, 0, r);
        }
        return entryBytes;
    }

    /** SA-1.8：带上限读取（超限抛 {@link BudgetExceededException}，防元数据自身当炸弹）。 */
    private static byte[] readBounded(InputStream in, long cap) throws IOException {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        byte[] chunk = new byte[8192];
        long total = 0;
        int r;
        while ((r = in.read(chunk)) > 0) {
            total += r;
            if (total > cap) {
                throw new BudgetExceededException("entry exceeds "
                        + (cap >> 20) + "MB read cap");
            }
            buf.write(chunk, 0, r);
        }
        return buf.toByteArray();
    }

    /** SA-1.8：解压预算熔断（zip-bomb 保险丝），按条目级损坏同路径容错跳过。 */
    static final class BudgetExceededException extends IOException {

        private static final long serialVersionUID = 1L;

        BudgetExceededException(String message) {
            super(message);
        }
    }

    /** 成功提取的内嵌依赖槽位计数（R2-12 V8SelfTest 汇总面；含去重复用与缓存命中）。 */
    public static int extractedCount() {
        return EXTRACTED.get();
    }

    /** SA-1.8：缓存命中次数（自检面：重复提取同一 jar 应命中且累计解压量不增长）。 */
    public static int cacheHitCount() {
        return CACHE_HITS.get();
    }

    /** SA-1.8：本 JVM 内 jarjar 累计解压字节（预算熔断自检面）。 */
    public static long decompressedBytes() {
        return TOTAL_UNCOMPRESSED.get();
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
        return slotPath(target).toString();
    }

    private static Path slotPath(Path target) {
        return target.toAbsolutePath().normalize();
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

    /**
     * SA-1.8：条目名规范化——折叠 {@code ./} 段与重复分隔符，剥离尾随斜杠。
     * 遇 {@code ..} 段、绝对路径、反斜杠、空字节、空名等穿越 / 畸形形态直接抛出
     * {@link IllegalArgumentException}（调用方拒绝该条目并记录日志）。
     */
    static String normalizeEntryName(String name) {
        if (name == null || name.isEmpty()) {
            throw new IllegalArgumentException("empty entry name");
        }
        if (name.indexOf('\\') >= 0) {
            throw new IllegalArgumentException("backslash separator in entry name");
        }
        if (name.indexOf('\u0000') >= 0) {
            throw new IllegalArgumentException("NUL byte in entry name");
        }
        if (name.charAt(0) == '/') {
            throw new IllegalArgumentException("absolute entry name");
        }
        StringBuilder sb = new StringBuilder(name.length());
        String[] segments = name.split("/", -1);
        for (String segment : segments) {
            if (segment.isEmpty() || ".".equals(segment)) {
                continue; // 折叠重复分隔符与当前目录段
            }
            if ("..".equals(segment)) {
                throw new IllegalArgumentException("'..' segment in entry name");
            }
            if (sb.length() > 0) {
                sb.append('/');
            }
            sb.append(segment);
        }
        if (sb.length() == 0) {
            throw new IllegalArgumentException("entry name normalizes to empty");
        }
        return sb.toString();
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
        return slotPath(target).startsWith(slotPath(root));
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
