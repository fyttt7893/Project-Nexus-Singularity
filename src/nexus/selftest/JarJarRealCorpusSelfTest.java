package nexus.selftest;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import nexus.core.NexusLogger;
import nexus.load.JarJarExtractor;

/**
 * SA-2.7（Round 2）：{@link JarJarExtractor} 真实语料验证自检。
 *
 * <p>语料：{@code data/component_pool/*.jar} + {@code data/heavy_pool/*.jar}。目录缺失或一个 jar
 * 都没有时，退化为程序内合成的 jar（Forge {@code metadata.json} 声明集 + 声明 sha256 校验 +
 * 嵌套再嵌套 + Fabric jij + 未声明条目 + {@code ../} 穿越条目 + 无清单兜底 + 无内嵌的普通 jar）。
 * 对每个 jar 直接调用 {@link JarJarExtractor#collectJarJar(Path, Path, List, Set)}
 * 提取到 {@code /tmp/jarjar_selftest_<ts>/}（产物按既有路径契约落在
 * {@code <home>/nexus-remapped/jarjar/<容器jar名>/}）。</p>
 *
 * <p>断言（任一失败即 FAIL，退出码 1）：
 * <ol>
 *   <li>每个 jar 的 {@code collectJarJar} 调用不抛任何异常（{@link Throwable} 捕获即 FAIL）；</li>
 *   <li>返回的全部提取产物：规范化绝对路径以 {@code <home>} 为前缀（无穿越）、位于
 *       {@code <home>/nexus-remapped/jarjar/} 根内、是非常规文件之外的常规文件（非符号链接、非目录）；</li>
 *   <li>整棵 {@code <home>} 树内无符号链接；{@code <home>} 下除语料 / 日志外不存在
 *       {@code nexus-remapped/jarjar/} 以外的落盘文件（穿越写入兜底检测）；</li>
 *   <li>每个产物具备 zip 魔数（{@code PK} + 0x03 0x04），证明落盘的是完整的内嵌 jar；</li>
 *   <li>第二轮同语料重放（同 home）：SA-1.8 CRC32 缓存应命中，累计解压字节零增长、
 *       条目数与第一轮一致——真实语料上的缓存验证；</li>
 *   <li>合成模式额外断言：声明集过滤（未声明条目被忽略）、{@code ../} 穿越条目零落盘、
 *       无清单容器走目录扫描兜底、嵌套再嵌套递归到位。</li>
 * </ol>
 * 每个 jar 打印一行提取条目数；全部通过打印
 * {@code JARJAR-CORPUS SELFTEST: PASS (N jars, M entries)}。</p>
 *
 * <p>用法：{@code java -cp "/tmp/sa2_7_classes:build/classes:lib/*"
 * nexus.selftest.JarJarRealCorpusSelfTest [repoRoot]}（repoRoot 缺省为当前目录）。
 * 不启动游戏、不触碰仓库内文件；所有产物只写 {@code /tmp/jarjar_selftest_<ts>/}。</p>
 */
public final class JarJarRealCorpusSelfTest {

    /** 真实语料目录（相对 repoRoot），按任务约定只取 {@code *.jar}。 */
    private static final String[] CORPUS_DIRS = {"data/component_pool", "data/heavy_pool"};

    /** 产物根（JarJarExtractor 路径契约）：<home>/nexus-remapped/jarjar。 */
    private static final String PRODUCT_ROOT = "nexus-remapped/jarjar";

    private JarJarRealCorpusSelfTest() {
    }

    public static void main(String[] args) throws Exception {
        Path repo = args.length > 0
                ? Path.of(args[0]).toAbsolutePath().normalize()
                : Path.of(".").toAbsolutePath().normalize();
        Path home = Path.of("/tmp", "jarjar_selftest_" + System.currentTimeMillis());
        Files.createDirectories(home);
        // 日志证据文件落在 <home>/nexus-loader.log（NexusLogger 双写 stdout + 文件）
        NexusLogger.init(home);
        System.out.println("[JARJAR-CORPUS] repo=" + repo + " home=" + home);

        List<Path> corpus = discoverCorpus(repo);
        boolean synthetic = false;
        if (corpus.isEmpty()) {
            synthetic = true;
            System.out.println("[JARJAR-CORPUS] no *.jar under " + String.join(" / ", CORPUS_DIRS)
                    + " (dir missing or empty); falling back to SYNTHETIC corpus");
            corpus = buildSyntheticCorpus(home.resolve("corpus"));
        }
        System.out.println("[JARJAR-CORPUS] corpus: " + corpus.size() + " jar(s)"
                + (synthetic ? " (SYNTHETIC)" : " (REAL)"));

        List<String> failures = new ArrayList<>();
        Map<String, Integer> perJar = new LinkedHashMap<>();

        // ---------- 第一轮：逐 jar 提取 + 产物 containment / 完整性断言 ----------
        int jars = 0;
        int entries = 0;
        for (Path jar : corpus) {
            String name = String.valueOf(jar.getFileName());
            List<Path> out = new ArrayList<>();
            Set<Path> seen = new HashSet<>();
            try {
                JarJarExtractor.collectJarJar(jar, home, out, seen);
            } catch (Throwable t) {
                failures.add("exception from " + name + ": " + t);
                perJar.put(name, -1);
                continue;
            }
            jars++;
            failures.addAll(auditProducts(home, out, name));
            perJar.put(name, out.size());
            entries += out.size();
            System.out.println("[JARJAR-CORPUS] " + name + " -> " + out.size()
                    + " nested extracted (visited=" + seen.size() + ")");
        }
        failures.addAll(auditHomeTree(home, synthetic));

        // ---------- 合成语料的精确语义断言 ----------
        if (synthetic) {
            expect(perJar, failures, "synthetic-forge-metadata.jar", 3,
                    "declared inner-a.jar + its nested inner-b.jar (recursion) + Fabric jij fabric-lib.jar");
            expect(perJar, failures, "synthetic-forge-nometa.jar", 2,
                    "directory-scan fallback: fabric-lib.jar + inner-b.jar");
            expect(perJar, failures, "synthetic-plain.jar", 0, "no nested jars");
            for (String escaped : new String[] {"escape.jar", "undeclared.jar"}) {
                for (Path hit : findNamed(home, escaped)) {
                    failures.add("entry that must never land on disk was extracted: " + hit);
                }
            }
        }

        // ---------- 第二轮：同语料重放，验证 SA-1.8 CRC32 缓存（零解压、零条目漂移） ----------
        long decompressed1 = JarJarExtractor.decompressedBytes();
        int cacheHits1 = JarJarExtractor.cacheHitCount();
        int entries2 = 0;
        for (Path jar : corpus) {
            String name = String.valueOf(jar.getFileName());
            List<Path> out = new ArrayList<>();
            Set<Path> seen = new HashSet<>();
            long before = JarJarExtractor.decompressedBytes();
            try {
                JarJarExtractor.collectJarJar(jar, home, out, seen);
            } catch (Throwable t) {
                failures.add("pass-2 exception from " + name + ": " + t);
                continue;
            }
            long delta = JarJarExtractor.decompressedBytes() - before;
            if (delta != 0) {
                System.out.println("[JARJAR-CORPUS] pass-2 re-decompressed " + delta
                        + " bytes for " + name + " (cache miss on replay)");
            }
            failures.addAll(auditProducts(home, out, name + " (pass-2)"));
            entries2 += out.size();
        }
        long decompressed2 = JarJarExtractor.decompressedBytes();
        int cacheHits2 = JarJarExtractor.cacheHitCount();
        System.out.println("[JARJAR-CORPUS] pass-1: entries=" + entries + " decompressed=" + decompressed1
                + " bytes cacheHits=" + cacheHits1 + " | pass-2: entries=" + entries2
                + " decompressed-delta=" + (decompressed2 - decompressed1)
                + " bytes cacheHits-delta=" + (cacheHits2 - cacheHits1)
                + " extracted-total=" + JarJarExtractor.extractedCount());
        if (entries > 0 && decompressed2 != decompressed1) {
            failures.add("pass-2 re-decompressed " + (decompressed2 - decompressed1)
                    + " bytes; SA-1.8 CRC32 cache did not cover real-corpus replay");
        }
        if (entries > 0 && cacheHits2 <= cacheHits1) {
            failures.add("pass-2 cache hits did not increase (" + cacheHits1 + " -> " + cacheHits2 + ")");
        }
        if (entries2 != entries) {
            failures.add("pass-2 extracted " + entries2 + " entries vs pass-1 " + entries);
        }
        failures.addAll(auditHomeTree(home, synthetic));

        // ---------- 提取器 WARN 摘要（信息行，不断言：真实语料允许存在被逐条容错跳过的条目） ----------
        printWarnDigest();

        // ---------- 结论 ----------
        if (failures.isEmpty()) {
            System.out.println("JARJAR-CORPUS SELFTEST: PASS (" + jars + " jars, " + entries + " entries)");
            return;
        }
        for (String f : failures) {
            System.out.println("[JARJAR-CORPUS] FAIL: " + f);
        }
        System.out.println("JARJAR-CORPUS SELFTEST: FAIL (" + failures.size() + " failure(s), "
                + jars + " jars, " + entries + " entries)");
        System.exit(1);
    }

    // ------------------------------------------------------------------
    // 语料发现 / 合成
    // ------------------------------------------------------------------

    /** 收集真实语料（仅 *.jar 常规文件，按文件名排序保证输出稳定）。 */
    private static List<Path> discoverCorpus(Path repo) throws IOException {
        List<Path> out = new ArrayList<>();
        for (String dir : CORPUS_DIRS) {
            Path p = repo.resolve(dir);
            if (!Files.isDirectory(p)) {
                System.out.println("[JARJAR-CORPUS] corpus dir missing: " + p);
                continue;
            }
            try (Stream<Path> s = Files.list(p)) {
                s.filter(Files::isRegularFile)
                        .filter(x -> x.getFileName().toString().endsWith(".jar"))
                        .sorted()
                        .forEach(out::add);
            }
        }
        return out;
    }

    /**
     * 合成语料（真实语料缺失时的退化验证）：
     * <ul>
     *   <li>{@code synthetic-forge-metadata.jar}：metadata.json 声明 inner-a.jar（带正确 sha256）
     *       + 一条声明了但不存在的 missing.jar；inner-a.jar 内再嵌 inner-b.jar（无清单，走兜底递归）；
     *       另含 Fabric jij {@code META-INF/jars/fabric-lib.jar}、未声明的 {@code undeclared.jar}
     *       （应被忽略）、{@code META-INF/jarjar/../escape.jar}（穿越，应被拒绝）。</li>
     *   <li>{@code synthetic-forge-nometa.jar}：无 metadata.json，仅两个 {@code META-INF/jarjar/*.jar}
     *       （目录扫描兜底）。</li>
     *   <li>{@code synthetic-plain.jar}：无任何内嵌（0 条目）。</li>
     * </ul>
     */
    private static List<Path> buildSyntheticCorpus(Path corpusDir) throws IOException {
        Files.createDirectories(corpusDir);
        byte[] innerB = zip(Map.of("inner-b.txt", bytes("inner-b")));
        byte[] innerA = zip(ordered("META-INF/jarjar/inner-b.jar", innerB, "a.txt", bytes("a")));
        byte[] fabricLib = zip(Map.of("fabric.txt", bytes("fabric-lib")));
        String metadata = "{\"jars\":[{\"path\":\"META-INF/jarjar/inner-a.jar\",\"sha256\":\""
                + sha256(innerA) + "\"},{\"path\":\"META-INF/jarjar/missing.jar\"}]}";
        List<Path> out = new ArrayList<>();
        out.add(write(corpusDir, "synthetic-forge-metadata.jar", zip(ordered(
                "META-INF/jarjar/metadata.json", bytes(metadata),
                "META-INF/jarjar/inner-a.jar", innerA,
                "META-INF/jarjar/undeclared.jar", bytes("must be ignored: not declared"),
                "META-INF/jars/fabric-lib.jar", fabricLib,
                "META-INF/jarjar/../escape.jar", bytes("must be rejected: traversal")))));
        out.add(write(corpusDir, "synthetic-forge-nometa.jar", zip(ordered(
                "META-INF/jarjar/fabric-lib.jar", fabricLib,
                "META-INF/jarjar/inner-b.jar", innerB))));
        out.add(write(corpusDir, "synthetic-plain.jar", zip(Map.of("plain.txt", bytes("plain")))));
        return out;
    }

    private static Path write(Path dir, String name, byte[] content) throws IOException {
        Path p = dir.resolve(name);
        Files.write(p, content);
        return p;
    }

    /** 构造 zip 字节（内存，条目顺序稳定）。 */
    private static byte[] zip(Map<String, byte[]> entries) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(bos)) {
            for (Map.Entry<String, byte[]> e : entries.entrySet()) {
                zos.putNextEntry(new ZipEntry(e.getKey()));
                zos.write(e.getValue());
                zos.closeEntry();
            }
        }
        return bos.toByteArray();
    }

    /** 有序条目表（LinkedHashMap，保证合成 zip 字节稳定 -> sha256 / CRC32 稳定）。 */
    @SafeVarargs
    private static Map<String, byte[]> ordered(Object... kv) {
        Map<String, byte[]> m = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            m.put((String) kv[i], (byte[]) kv[i + 1]);
        }
        return m;
    }

    private static byte[] bytes(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }

    private static String sha256(byte[] data) throws IOException {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new IOException("SHA-256 unavailable", impossible);
        }
    }

    // ------------------------------------------------------------------
    // 断言辅助
    // ------------------------------------------------------------------

    /** 产物逐条审计：home 内 / jarjar 根内 / 常规文件 / 非符号链接 / zip 魔数。 */
    private static List<String> auditProducts(Path home, List<Path> products, String label) {
        List<String> bad = new ArrayList<>();
        Path jarjarRoot = home.resolve(PRODUCT_ROOT);
        for (Path p : products) {
            Path abs = p.toAbsolutePath().normalize();
            if (!abs.startsWith(home)) {
                bad.add("ESCAPED target dir: " + p + " (" + label + ")");
                continue;
            }
            if (!abs.startsWith(jarjarRoot)) {
                bad.add("outside " + PRODUCT_ROOT + ": " + p + " (" + label + ")");
            }
            if (Files.isSymbolicLink(abs)) {
                bad.add("symlink product: " + p + " (" + label + ")");
                continue;
            }
            if (!Files.isRegularFile(abs, LinkOption.NOFOLLOW_LINKS)) {
                bad.add("not a regular file: " + p + " (" + label + ")");
                continue;
            }
            if (!hasZipMagic(abs)) {
                bad.add("no zip magic (corrupt nested jar?): " + p + " (" + label + ")");
            }
        }
        return bad;
    }

    /** 整树审计：无符号链接；home 下除 corpus/ 与 nexus-loader.log 外，所有落盘文件必须在 jarjar 根内。 */
    private static List<String> auditHomeTree(Path home, boolean synthetic) {
        List<String> bad = new ArrayList<>();
        Path jarjarRoot = home.resolve(PRODUCT_ROOT);
        Path remapped = home.resolve("nexus-remapped");
        Path corpusDir = home.resolve("corpus");
        Path log = home.resolve("nexus-loader.log");
        List<Path> all;
        try (Stream<Path> w = Files.walk(home)) {
            all = w.toList();
        } catch (IOException e) {
            bad.add("cannot walk " + home + ": " + e);
            return bad;
        }
        for (Path p : all) {
            if (Files.isSymbolicLink(p)) {
                bad.add("symlink inside target dir: " + p);
                continue;
            }
            if (p.equals(home) || p.equals(remapped)) {
                // home 自身与 nexus-remapped 根目录由 createDirectories 合法创建，不是漂移产物
                continue;
            }
            boolean allowedOutside = (synthetic && p.startsWith(corpusDir)) || p.equals(log);
            if (!allowedOutside && p.startsWith(remapped) && !p.startsWith(jarjarRoot)) {
                bad.add("stray path under nexus-remapped outside jarjar root: " + p);
                continue;
            }
            if (!allowedOutside && !p.startsWith(jarjarRoot)
                    && Files.isRegularFile(p, LinkOption.NOFOLLOW_LINKS)) {
                bad.add("file landed outside " + PRODUCT_ROOT + ": " + p);
            }
        }
        return bad;
    }

    /** NexusLogger 内存快照里的 [JARJAR] WARN 去重计数（去时间戳），供真实语料告警噪声评估。 */
    private static void printWarnDigest() {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (String line : NexusLogger.tail()) {
            int i = line.indexOf("] [WARN] [NexusLoader] ");
            if (i < 0 || !line.contains("[JARJAR]")) {
                continue;
            }
            String msg = line.substring(i + "] [WARN] [NexusLoader] ".length());
            counts.merge(msg, 1, Integer::sum);
        }
        if (counts.isEmpty()) {
            System.out.println("[JARJAR-CORPUS] extractor WARN digest: none");
            return;
        }
        for (Map.Entry<String, Integer> e : counts.entrySet()) {
            System.out.println("[JARJAR-CORPUS] extractor WARN digest: " + e.getValue() + " x " + e.getKey());
        }
    }

    /** 在 home 树内按文件名查找（合成断言：穿越 / 未声明条目不得落盘）。 */
    private static List<Path> findNamed(Path home, String fileName) throws IOException {
        List<Path> hits = new ArrayList<>();
        try (Stream<Path> w = Files.walk(home)) {
            w.filter(p -> p.getFileName() != null && fileName.equals(p.getFileName().toString()))
                    .forEach(hits::add);
        }
        return hits;
    }

    private static void expect(Map<String, Integer> perJar, List<String> failures,
            String jar, int expected, String why) {
        Integer got = perJar.get(jar);
        if (got == null || got != expected) {
            failures.add(jar + " extracted " + got + " entries, expected " + expected + " (" + why + ")");
        }
    }

    private static boolean hasZipMagic(Path file) {
        byte[] head = new byte[4];
        try (InputStream in = Files.newInputStream(file)) {
            int off = 0;
            while (off < head.length) {
                int r = in.read(head, off, head.length - off);
                if (r < 0) {
                    break;
                }
                off += r;
            }
        } catch (IOException e) {
            return false;
        }
        return (head[0] & 0xFF) == 'P' && (head[1] & 0xFF) == 'K'
                && (head[2] & 0xFF) == 0x03 && (head[3] & 0xFF) == 0x04;
    }
}
