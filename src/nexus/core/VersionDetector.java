package nexus.core;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.CodeSource;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import nexus.net.MiniJson;

/**
 * VersionDetector：Minecraft 基础游戏版本 8 级回退检测（V9）。
 *
 * 历史红线：本检测器绝不返回 "unknown"（V8 之前 baseVersion=unknown 曾被
 * 报告/翻译链当作真实版本号使用）。全部 8 级无证据时返回 {@link #UNRESOLVED}，
 * 由 diagnostics() 逐级给出证据或未命中原因（来源、路径、匹配到什么），
 * 调用方（NexusKernel.readBaseVersion）负责日志留痕。
 *
 * 8 级回退（detect 语义：依序取优先级最高的首个命中；为让 diagnostics()
 * 逐级留痕，管线内部 8 级全部执行；L4/L5 命中即精确值，L6 仅家族级标签）：
 *   L1 系统属性 nexus.baseGameVersion
 *   L2 环境变量 NEXUS_BASE_GAME_VERSION
 *   L3 启动命令行 sun.java.command（--gameVersion X / -Dnexus.baseGameVersion=X）
 *   L4 classpath 条目文件名版本特征（正式版 \d+.\d+(.\d+)?(-pre|-rc)? /
 *      快照 (?:2\d)w\d{2}[a-z]，如 minecraft-1.20.4-server.jar、24w06a-client.jar）
 *   L5 cwd/上级及其 data、dist、dist/fixtures、fixtures 下 version.json 或
 *      version_manifest（读 id/snapshot/latest 字段）
 *   L6 Minecraft 类特征探测（Class.forName 存在性对，仅给家族级标签如
 *      "1.16-family"，在 diagnostics 如实标注为类特征估计，绝不虚构精确号）
 *   L7 兄弟 versions/ 子目录名扫描（.minecraft 惯例布局）
 *   L8 dist/fixtures 与 data 下 jar 文件名版本特征
 *
 * 纯函数式：不写日志、不落盘、无副作用；diagnostics()/detectedFrom() 反映
 * 最近一次 detect() 的逐级证据（从未调用过则现场补跑一次，绝不返回空列表）。
 */
public final class VersionDetector {

    /** 全部 8 级无证据时的返回值（绝不返回 "unknown"）。 */
    public static final String UNRESOLVED = "unresolved";

    private static final String PROP = "nexus.baseGameVersion";
    private static final String ENV = "NEXUS_BASE_GAME_VERSION";
    private static final String CMD_PROP_PREFIX = "-Dnexus.baseGameVersion=";
    private static final String CMD_GAME_VERSION = "--gameVersion";
    /** V9.2：vanilla 启动器的版本参数（net.minecraft.client.main.Main --version <id>）。 */
    private static final String CMD_VERSION = "--version";

    /** 正式版形态：1.20.4 / 1.20 / 1.21-pre2 / 1.20.4-rc1（V9 共享契约原文）。 */
    private static final Pattern RELEASE_PATTERN =
            Pattern.compile("(\\d+\\.\\d+(?:\\.\\d+)?)(-pre\\d+|-rc\\d+)?");

    /** 快照形态：24w06a 等（V9 共享契约原文）。 */
    private static final Pattern SNAPSHOT_PATTERN = Pattern.compile("(?:2\\d)w\\d{2}[a-z]");

    /** 完整版本 token（L5 字段值 / L7 目录名校验：正式版或快照）。 */
    private static final Pattern VERSION_TOKEN =
            Pattern.compile("^\\d+\\.\\d+(?:\\.\\d+)?(-pre\\d+|-rc\\d+)?$|^(?:2\\d)w\\d{2}[a-z]$");

    /**
     * L4/L8 正式版命名的消歧标记：文件名按 [-_. ] 切分后必须含完整标记 token，
     * 避免把 httpclient-4.5.13.jar（含子串 "client"）之类的库版本号误报为 MC 版本；
     * 纯版本文件名（1.20.4.jar）免标记。快照形态自身足够特异，无需标记。
     * V9.2 根因修复：旧实现用 contains("client") 判定，httpclient 命中 -> 4.5.13 误报。
     */
    private static final java.util.Set<String> RELEASE_MARKER_TOKENS = java.util.Set.of(
            "minecraft", "minecraftforge", "forge", "neoforge", "fml",
            "server", "client", "paper", "spigot", "bukkit");

    /**
     * L6 类特征探针对（{类名, 家族标签}，从新到旧排列，首个"外来"命中定档）。
     * 语义：net.minecraft.world.item.Items=1.17 包迁移；
     * com.mojang.blaze3d.systems.RenderSystem=1.16；
     * com.mojang.blaze3d.platform.GlStateManager=1.14+；
     * net.minecraft.world.level.block.Blocks=1.13+ 扁平化；
     * net.minecraft.block.Block=老版。只给家族级标签（类特征估计）。
     */
    private static final String[][] FAMILY_PROBES = {
            {"net.minecraft.world.item.Items", "1.17-family"},
            {"net.minecraft.client.gui.screens.Screen", "1.17-family"},
            {"com.mojang.blaze3d.systems.RenderSystem", "1.16-family"},
            {"com.mojang.blaze3d.platform.GlStateManager", "1.14-family"},
            {"net.minecraft.world.level.block.Blocks", "1.13-family"},
            {"com.mojang.brigadier.CommandDispatcher", "1.13-family"},
            {"net.minecraft.block.Block", "pre-1.13-family"},
            {"net.minecraft.client.renderer.GlStateManager", "pre-1.14-family"},
    };

    /** L5 搜索的相对子目录（cwd 与上级两根各扫一遍）。 */
    private static final String[] PROBE_SUBDIRS = {"", "data", "dist", "dist/fixtures", "fixtures"};

    /** L8 搜索 jar 的相对子目录。 */
    private static final String[] JAR_SUBDIRS = {"dist/fixtures", "data"};

    /** L5 读取清单的大小护栏（防病态大文件拖垮启动）。 */
    private static final long MAX_MANIFEST_BYTES = 8L * 1024 * 1024;

    /** 最近一次检测结果（安全发布：构造完成后才赋值；null = 尚未检测过）。 */
    private static volatile Detection LAST;

    private VersionDetector() {
    }

    /**
     * 8 级依序回退检测基础游戏版本（no-throw；绝不返回 null 或 "unknown"）。
     * 全部未命中返回 {@link #UNRESOLVED}，逐级证据见 {@link #diagnostics()}。
     */
    public static String detect() {
        Detection d = safeRun();
        LAST = d;
        return d.value;
    }

    /**
     * 最近一次 detect() 的逐级诊断（每级一条证据或未命中原因，来源/路径/
     * 匹配内容，末尾 RESULT 行；从未检测过则现场补跑一次）。永不为空。
     */
    public static List<String> diagnostics() {
        Detection d = LAST;
        if (d == null) {
            d = safeRun();
            LAST = d;
        }
        return new ArrayList<>(d.lines);
    }

    /** 命中级别名："L1".."L8"；全部未命中（UNRESOLVED）为 "none"。 */
    public static String detectedFrom() {
        Detection d = LAST;
        if (d == null) {
            d = safeRun();
            LAST = d;
        }
        return d.from;
    }

    // ==================== 8 级探测管线 ====================

    /** L1 系统属性。 */
    private static boolean l1(Detection d) {
        String raw = System.getProperty(PROP);
        String v = sanitizeExplicit(raw);
        if (v != null) {
            d.hit("L1", v, "系统属性 " + PROP + ": 命中 " + v);
            return true;
        }
        d.miss("L1", "系统属性 " + PROP + ": 未命中（"
                + (raw == null || raw.isEmpty() ? "未设置" : "无效值 '" + abbreviate(raw) + "'（空/unknown 不采信）") + "）");
        return false;
    }

    /** L2 环境变量。 */
    private static boolean l2(Detection d) {
        String raw = System.getenv(ENV);
        String v = sanitizeExplicit(raw);
        if (v != null) {
            d.hit("L2", v, "环境变量 " + ENV + ": 命中 " + v);
            return true;
        }
        d.miss("L2", "环境变量 " + ENV + ": 未命中（"
                + (raw == null || raw.isEmpty() ? "未设置" : "无效值 '" + abbreviate(raw) + "'（空/unknown 不采信）") + "）");
        return false;
    }

    /** L3 启动命令行。 */
    private static boolean l3(Detection d) {
        String cmd = System.getProperty("sun.java.command", "");
        String v = parseCommandLine(cmd);
        if (v != null) {
            d.hit("L3", v, "启动命令行 sun.java.command: 命中 -> " + v + "（" + abbreviate(cmd) + "）");
            return true;
        }
        d.miss("L3", "启动命令行 sun.java.command: 未命中（无 --gameVersion/-Dnexus.baseGameVersion 证据"
                + (cmd == null || cmd.isEmpty() ? "，属性未设置" : "：" + abbreviate(cmd)) + "）");
        return false;
    }

    /** L3 主体：识别 --gameVersion X / --gameVersion=X / -Dnexus.baseGameVersion=X。 */
    private static String parseCommandLine(String cmd) {
        if (cmd == null || cmd.isEmpty()) {
            return null;
        }
        String[] tokens = cmd.trim().split("\\s+");
        for (int i = 0; i < tokens.length; i++) {
            String t = tokens[i];
            if (t.startsWith(CMD_PROP_PREFIX)) {
                String v = sanitizeExplicit(t.substring(CMD_PROP_PREFIX.length()));
                if (v != null) {
                    return v;
                }
            }
            if (t.startsWith(CMD_GAME_VERSION + "=")) {
                String v = sanitizeExplicit(t.substring(CMD_GAME_VERSION.length() + 1));
                if (v != null) {
                    return v;
                }
            }
            if (t.equals(CMD_GAME_VERSION) && i + 1 < tokens.length) {
                String v = sanitizeExplicit(tokens[i + 1]);
                if (v != null && !v.startsWith("-")) {
                    return v;
                }
            }
            // V9.2：vanilla 启动命令行 --version <id> / --version=<id>（真实启动器形态）
            if (t.startsWith(CMD_VERSION + "=")) {
                String v = sanitizeExplicit(t.substring(CMD_VERSION.length() + 1));
                if (v != null) {
                    return v;
                }
            }
            if (t.equals(CMD_VERSION) && i + 1 < tokens.length) {
                String v = sanitizeExplicit(tokens[i + 1]);
                if (v != null && !v.startsWith("-") && VERSION_TOKEN.matcher(v).matches()) {
                    return v;
                }
            }
        }
        return null;
    }

    /** L4 classpath 条目文件名版本特征。 */
    private static boolean l4(Detection d) {
        String cp = System.getProperty("java.class.path");
        if (cp == null || cp.isEmpty()) {
            d.miss("L4", "classpath 文件名: 未命中（java.class.path 未设置或为空）");
            return false;
        }
        int entries = 0;
        String bestValue = null;
        String bestBase = null;
        int bestScore = -1;
        for (String entry : cp.split(Pattern.quote(File.pathSeparator))) {
            String base = basename(entry);
            if (base.isEmpty()) {
                continue;
            }
            entries++;
            // V9.2：优先读取 jar 内嵌 version.json 的 id（Mojang 官方 server/client
            // jar 均携带，与文件名无关——server.jar 改名也不会误判）
            String embedded = readJarVersionId(entry);
            if (embedded != null && bestScore < 5) {
                bestScore = 5;
                bestValue = embedded;
                bestBase = base + "(version.json id)";
                continue;
            }
            String snap = findSnapshot(base);
            if (snap != null && bestScore < 4) {
                bestScore = 4;
                bestValue = snap;
                bestBase = base;
                continue;
            }
            String rel = findRelease(base);
            if (rel != null) {
                int score = releaseScore(base);
                if (score > bestScore) {
                    bestScore = score;
                    bestValue = rel;
                    bestBase = base;
                }
            }
        }
        if (bestValue != null) {
            d.hit("L4", bestValue, "classpath 文件名: 命中 " + bestBase + " -> " + bestValue
                    + "（候选评分 " + bestScore + "，共扫描 " + entries + " 个条目）");
            return true;
        }
        d.miss("L4", "classpath 文件名: 未命中（扫描 " + entries
                + " 个条目无版本特征；正式版需 minecraft/server/client/forge 等 token 标记或纯版本文件名）");
        return false;
    }

    /** L5 cwd/上级及子目录下 version.json / version_manifest。 */
    private static boolean l5(Detection d) {
        int scanned = 0;
        List<String> invalid = new ArrayList<>();
        for (Path root : searchRoots()) {
            for (String sub : PROBE_SUBDIRS) {
                Path dir = sub.isEmpty() ? root : root.resolve(sub);
                scanned++;
                Path found = findVersionFile(dir);
                if (found == null) {
                    continue;
                }
                String v = readVersionFile(found);
                if (v != null) {
                    d.hit("L5", v, "version 清单: 命中 " + found + " -> " + v);
                    return true;
                }
                invalid.add(found.getFileName().toString());
            }
        }
        d.miss("L5", "version 清单: 未命中（扫描 " + scanned + " 处无 version.json/version_manifest"
                + (invalid.isEmpty() ? "" : "；字段无效: " + abbreviate(String.join(", ", invalid))) + "）");
        return false;
    }

    /** L5 目录下找 version.json / version_manifest*.json（version.json 优先）。 */
    private static Path findVersionFile(Path dir) {
        if (!Files.isDirectory(dir)) {
            return null;
        }
        List<Path> candidates = new ArrayList<>();
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir, "*.json")) {
            for (Path p : ds) {
                String n = p.getFileName().toString().toLowerCase(Locale.ROOT);
                // V9.2：只认实例级 version.json 的 id。version_manifest*.json 的
                // latest.release 是“当前最新版”而非“正在运行的版本”，曾导致真实
                // 1.21.1 服务端被误报为 26.4.1（用户实测同类错误），故不再读取。
                if (n.equals("version.json")) {
                    candidates.add(p);
                }
            }
        } catch (Throwable t) {
            return null;
        }
        Collections.sort(candidates); // 字典序天然令 version.json 先于 version_manifest
        return candidates.isEmpty() ? null : candidates.get(0);
    }

    /** L5 读取字段：仅 id（实例级 version.json 的确定性字段，须为版本 token）。 */
    private static String readVersionFile(Path f) {
        try {
            if (Files.size(f) > MAX_MANIFEST_BYTES) {
                return null;
            }
            String text = Files.readString(f, StandardCharsets.UTF_8);
            Object o = MiniJson.parse(text);
            if (!(o instanceof Map)) {
                return null;
            }
            @SuppressWarnings("unchecked")
            Map<String, Object> m = (Map<String, Object>) o;
            return versionTokenOrNull(MiniJson.str(m, "id"));
        } catch (Throwable t) {
            return null;
        }
    }

    /** L6 Minecraft 类特征探测（家族级估计）。 */
    private static boolean l6(Detection d) {
        StringBuilder ownStubs = new StringBuilder();
        for (String[] probe : FAMILY_PROBES) {
            String[] r = probeClass(probe[0]);
            if ("foreign".equals(r[0])) {
                d.hit("L6", probe[1], "MC 类特征: 命中 " + probe[0] + " 可解析（" + r[1]
                        + "）-> " + probe[1] + "【家族级类特征估计，非精确版本号】");
                return true;
            }
            if ("own".equals(r[0]) && ownStubs.length() < 80) {
                if (ownStubs.length() > 0) {
                    ownStubs.append(", ");
                }
                ownStubs.append(shortName(probe[0]));
            }
        }
        d.miss("L6", "MC 类特征: 未命中（" + FAMILY_PROBES.length + " 对探针无外来类"
                + (ownStubs.length() > 0 ? "；自身垫片已剔除: " + ownStubs : "")
                + "；宿主可能为混淆环境或无 MC 类）");
        return false;
    }

    /**
     * 探测一个类 FQN：返回 {状态, 描述}，状态 foreign=外来证据 / own=自身垫片 /
     * missing=不可解析。自身垫片（与 VersionDetector 同代码源，即 fat-jar 内
     * 7133 个桥接 stub）不是宿主证据，必须剔除。
     */
    private static String[] probeClass(String fqn) {
        for (ClassLoader loader : probeLoaders()) {
            Class<?> c;
            try {
                c = Class.forName(fqn, false, loader);
            } catch (Throwable notFound) {
                continue;
            }
            return foreignToOwnRuntime(c) ? new String[]{"foreign", describe(c, loader)}
                    : new String[]{"own", describe(c, loader)};
        }
        return new String[]{"missing", null};
    }

    /** L7 兄弟 versions/ 子目录名扫描（.minecraft 惯例布局）。 */
    private static boolean l7(Detection d) {
        for (Path root : searchRoots()) {
            Path versions = root.resolve("versions");
            if (!Files.isDirectory(versions)) {
                continue;
            }
            List<String> names = new ArrayList<>();
            try (DirectoryStream<Path> ds = Files.newDirectoryStream(versions)) {
                for (Path p : ds) {
                    if (!Files.isDirectory(p)) {
                        continue;
                    }
                    String n = p.getFileName().toString();
                    if (VERSION_TOKEN.matcher(n).matches()) {
                        names.add(n);
                    }
                }
            } catch (Throwable t) {
                continue;
            }
            if (names.isEmpty()) {
                continue;
            }
            Collections.sort(names);
            // 有同名 jar 或 version.json 在场的目录是强证据；无佐证时退目录名
            List<String> evidenced = new ArrayList<>();
            for (String n : names) {
                if (Files.isRegularFile(versions.resolve(n).resolve(n + ".jar"))
                        || Files.isRegularFile(versions.resolve(n).resolve("version.json"))) {
                    evidenced.add(n);
                }
            }
            List<String> pool = evidenced.isEmpty() ? names : evidenced;
            String pick = pool.get(0);
            String note = evidenced.isEmpty()
                    ? "（子目录内无同名 jar/version.json 佐证，仅目录名；候选 " + names + " 按字典序取首）"
                    : "（佐证 " + pick + ".jar/version.json 在场；候选 " + pool + " 取首）";
            d.hit("L7", pick, "versions 目录: 命中 " + versions.resolve(pick) + abbreviate(note));
            return true;
        }
        d.miss("L7", "versions 目录: 未命中（cwd/上级无 versions 目录或子目录名非版本形态）");
        return false;
    }

    /** L8 dist/fixtures 与 data 下 jar 文件名版本特征。 */
    private static boolean l8(Detection d) {
        int jars = 0;
        for (Path root : searchRoots()) {
            for (String sub : JAR_SUBDIRS) {
                Path dir = root.resolve(sub);
                if (!Files.isDirectory(dir)) {
                    continue;
                }
                List<String> names = new ArrayList<>();
                try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir, "*.jar")) {
                    for (Path p : ds) {
                        names.add(p.getFileName().toString());
                    }
                } catch (Throwable t) {
                    continue;
                }
                Collections.sort(names);
                for (String n : names) {
                    jars++;
                    String snap = findSnapshot(n);
                    if (snap != null) {
                        d.hit("L8", snap, "jar 文件名: 命中 " + dir.resolve(n) + " -> 快照 " + snap);
                        return true;
                    }
                    String rel = findRelease(n);
                    if (rel != null) {
                        d.hit("L8", rel, "jar 文件名: 命中 " + dir.resolve(n) + " -> " + rel);
                        return true;
                    }
                }
            }
        }
        d.miss("L8", "jar 文件名: 未命中（扫描 " + jars + " 个 jar 无版本特征）");
        return false;
    }

    // ==================== 调度与工具 ====================

    private static Detection runDetection() {
        Detection d = new Detection();
        // 8 级全跑（diagnostics 每级一条证据/未命中原因，永不为空）；
        // detect() 的取值由 Detection.hit 只记"首个命中"保证——与依序回退、
        // 高优先级命中不被低级覆盖的语义完全等价。
        l1(d);
        l2(d);
        l3(d);
        l4(d);
        l5(d);
        l6(d);
        l7(d);
        l8(d);
        return finish(d);
    }

    /** 最外层兜底（各级内部已自带 catch）：任何崩溃都归一为 UNRESOLVED，绝不抛出。 */
    private static Detection safeRun() {
        try {
            return runDetection();
        } catch (Throwable t) {
            Detection crash = new Detection();
            crash.lines.add("FATAL: 检测管线崩溃 " + t.getClass().getName() + ": " + t.getMessage()
                    + "（兜底 " + UNRESOLVED + "，绝不抛出）");
            return finish(crash);
        }
    }

    /** 终态归一：null/unknown 一律 UNRESOLVED（双保险），追加 RESULT 行。 */
    private static Detection finish(Detection d) {
        if (d.value == null || d.value.isEmpty() || "unknown".equalsIgnoreCase(d.value)) {
            d.value = UNRESOLVED;
            d.from = "none";
        }
        d.lines.add("RESULT: " + d.value + " from " + d.from
                + (UNRESOLVED.equals(d.value) ? "（8 级回退全部未命中——绝不返回 unknown）" : ""));
        return d;
    }

    /** 搜索根：cwd 与其上级（去重；cwd 不可解析时返回空列表）。 */
    private static List<Path> searchRoots() {
        List<Path> roots = new ArrayList<>(2);
        try {
            Path cwd = Paths.get("").toAbsolutePath();
            roots.add(cwd);
            Path parent = cwd.getParent();
            if (parent != null && !parent.equals(cwd)) {
                roots.add(parent);
            }
        } catch (Throwable t) {
            // cwd 不可解析：无根可扫（L5/L7/L8 各自报未命中）
        }
        return roots;
    }

    /** 显式声明值净化：trim；null/空/"unknown" 一律不采信。 */
    private static String sanitizeExplicit(String raw) {
        if (raw == null) {
            return null;
        }
        String v = raw.trim();
        if (v.isEmpty() || "unknown".equalsIgnoreCase(v)) {
            return null;
        }
        return v;
    }

    /** 清单字段净化：须为完整版本 token（正式版或快照），否则不采信。 */
    private static String versionTokenOrNull(String raw) {
        String v = sanitizeExplicit(raw);
        return v != null && VERSION_TOKEN.matcher(v).matches() ? v : null;
    }

    /** 路径条目取文件名（兼容两种分隔符）。 */
    private static String basename(String entry) {
        if (entry == null || entry.isEmpty()) {
            return "";
        }
        String e = entry.replace('\\', '/');
        int slash = e.lastIndexOf('/');
        return slash >= 0 ? e.substring(slash + 1) : e;
    }

    /** 文件名中的快照 token（快照形态自身特异，无需消歧标记）。 */
    private static String findSnapshot(String name) {
        if (name == null || name.isEmpty()) {
            return null;
        }
        Matcher mt = SNAPSHOT_PATTERN.matcher(name);
        return mt.find() ? mt.group() : null;
    }

    /**
     * V9.2：读取 classpath jar 内嵌 Mojang version.json 的 id 字段（须为版本 token）。
     * server.jar / client.jar 均携带该文件；文件名被启动器改名时仍能精确命中。
     */
    private static String readJarVersionId(String entry) {
        if (entry == null || !entry.toLowerCase(Locale.ROOT).endsWith(".jar")) {
            return null;
        }
        Path p = Paths.get(entry);
        if (!Files.isRegularFile(p)) {
            return null;
        }
        java.util.zip.ZipFile zf = null;
        try {
            zf = new java.util.zip.ZipFile(p.toFile());
            java.util.zip.ZipEntry e = zf.getEntry("version.json");
            if (e == null || e.getSize() > MAX_MANIFEST_BYTES) {
                return null;
            }
            try (java.io.InputStream in = zf.getInputStream(e)) {
                String text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
                Object o = MiniJson.parse(text);
                if (o instanceof Map) {
                    @SuppressWarnings("unchecked")
                    Map<String, Object> m = (Map<String, Object>) o;
                    return versionTokenOrNull(MiniJson.str(m, "id"));
                }
            }
            return null;
        } catch (Throwable t) {
            return null;
        } finally {
            if (zf != null) {
                try {
                    zf.close();
                } catch (Throwable ignored) {
                    // 关闭失败不影响检测
                }
            }
        }
    }

    /** 正式版候选评分：minecraft 命名 > server/client/forge > paper/spigot > 纯版本名。 */
    private static int releaseScore(String name) {
        String stem = name.toLowerCase(Locale.ROOT);
        if (stem.endsWith(".jar")) {
            stem = stem.substring(0, stem.length() - 4);
        }
        boolean pureVersion = VERSION_TOKEN.matcher(stem).matches();
        for (String token : stem.split("[-_. ]+")) {
            if ("minecraft".equals(token) || "minecraftforge".equals(token)) {
                return 4;
            }
        }
        for (String token : stem.split("[-_. ]+")) {
            if ("server".equals(token) || "client".equals(token)
                    || "forge".equals(token) || "neoforge".equals(token)) {
                return 3;
            }
            if ("paper".equals(token) || "spigot".equals(token) || "bukkit".equals(token)) {
                return 2;
            }
        }
        return pureVersion ? 1 : 0;
    }

    /** 文件名中的正式版 token（需完整 token 标记或纯版本文件名，防库版本号误报）。 */
    private static String findRelease(String name) {
        if (name == null || name.isEmpty()) {
            return null;
        }
        String stem = name.toLowerCase(Locale.ROOT).endsWith(".jar")
                ? name.substring(0, name.length() - 4) : name;
        if (!hasReleaseMarker(name) && !VERSION_TOKEN.matcher(stem).matches()) {
            return null;
        }
        Matcher mt = RELEASE_PATTERN.matcher(name);
        return mt.find() ? mt.group() : null;
    }

    /** 文件名按 [-_. ] 切分后是否含完整消歧标记 token（绝不使用子串匹配）。 */
    private static boolean hasReleaseMarker(String name) {
        String stem = name.toLowerCase(Locale.ROOT);
        if (stem.endsWith(".jar")) {
            stem = stem.substring(0, stem.length() - 4);
        }
        for (String token : stem.split("[-_. ]+")) {
            if (RELEASE_MARKER_TOKENS.contains(token)) {
                return true;
            }
        }
        return false;
    }

    /** 类特征探针的候选加载链（自身/线程上下文/系统；去重保序）。 */
    private static List<ClassLoader> probeLoaders() {
        List<ClassLoader> loaders = new ArrayList<>(3);
        ClassLoader own = VersionDetector.class.getClassLoader();
        if (own != null) {
            loaders.add(own);
        }
        ClassLoader ctx = Thread.currentThread().getContextClassLoader();
        if (ctx != null && !loaders.contains(ctx)) {
            loaders.add(ctx);
        }
        ClassLoader sys = ClassLoader.getSystemClassLoader();
        if (sys != null && !loaders.contains(sys)) {
            loaders.add(sys);
        }
        return loaders;
    }

    /** 判定目标类是否外来（非自身代码源 = 非自家垫片 stub）。 */
    private static boolean foreignToOwnRuntime(Class<?> c) {
        try {
            CodeSource own = VersionDetector.class.getProtectionDomain().getCodeSource();
            CodeSource cs = c.getProtectionDomain().getCodeSource();
            if (own == null || cs == null) {
                return true; // 无法比较：按宿主证据计（尽力而为）
            }
            return !Objects.equals(String.valueOf(own.getLocation()), String.valueOf(cs.getLocation()));
        } catch (Throwable t) {
            return true;
        }
    }

    /** 探针命中描述（加载器 + 代码源）。 */
    private static String describe(Class<?> c, ClassLoader loader) {
        String src;
        try {
            CodeSource cs = c.getProtectionDomain().getCodeSource();
            src = cs == null || cs.getLocation() == null ? "?" : cs.getLocation().toString();
        } catch (Throwable t) {
            src = "?";
        }
        return "loader=" + (loader == null ? "bootstrap" : loader.getClass().getSimpleName()) + " source=" + src;
    }

    private static String shortName(String fqn) {
        int dot = fqn.lastIndexOf('.');
        return dot >= 0 ? fqn.substring(dot + 1) : fqn;
    }

    /** 长文本截断（诊断行防溢出，惯例 120 字符）。 */
    private static String abbreviate(String s) {
        if (s == null) {
            return "";
        }
        return s.length() <= 120 ? s : s.substring(0, 117) + "...";
    }

    /** 单次检测结果（lines 每级一条 + RESULT；构造完成后才发布到 LAST）。 */
    private static final class Detection {
        final List<String> lines = new ArrayList<>(9);
        String value;
        String from = "none";

        void hit(String level, String hitValue, String evidence) {
            if (this.value == null) { // 首个命中优先（8 级回退序），低级不覆盖
                this.value = hitValue;
                this.from = level;
            }
            lines.add(level + " " + evidence);
        }

        void miss(String level, String reason) {
            lines.add(level + " " + reason);
        }
    }
}
