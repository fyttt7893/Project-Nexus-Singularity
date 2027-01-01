package nexus.load;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.Manifest;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import nexus.core.Ecosystem;
import nexus.scan.MiniToml;
import nexus.scan.MiniYaml;

/**
 * v9.6 R1-11：EcosystemDetector —— 模组来源生态指纹识别器（nexus.load 侧，行为级）。
 *
 * <p>每个识别分支都真实读取 jar 结构（条目枚举）/ 清单（MANIFEST.MF 主属性）/
 * 入口文件（根级 JSON/YAML/TOML 元数据），不做任何基于文件名的猜测。</p>
 *
 * <p><b>指纹库</b>（置信度：verified=真实样本已验证 / candidate=源码或派生线索核实、
 * 待语料闭环；数据来源逐条注明）：</p>
 * <table border="1">
 *   <tr><th>生态</th><th>指纹（真读内容）</th><th>置信度</th><th>数据来源</th></tr>
 *   <tr><td>Bukkit</td><td>根 plugin.yml / paper-plugin.yml：main 键必填（MiniYaml 实解析）</td>
 *       <td>verified</td><td>upload/slimefun-united-4.10-alpha+050decd.jar 实测（name/main/api-version）</td></tr>
 *   <tr><td>Fabric</td><td>根 fabric.mod.json：id/name/version/depends/entrypoints/mixins</td>
 *       <td>verified</td><td>component_pool/Literally-Nothing.jar 实测</td></tr>
 *   <tr><td>Quilt</td><td>根 quilt.mod.json：quilt_loader.id/version/minecraft/entrypoints</td>
 *       <td>verified</td><td>nexus/scan/ModScanner.readQuilt 同型格式（T3-H 真机回测 1 件 qfapi）</td></tr>
 *   <tr><td>NeoForge</td><td>META-INF/neoforge.mods.toml（[[mods]] modId/displayName/version）</td>
 *       <td>verified</td><td>ModScanner 既有 verified 路径（T3-H 主池 14 件）</td></tr>
 *   <tr><td>Forge（现代）</td><td>META-INF/mods.toml；容忍真实损坏表头（Morph-1.16.5
 *       实测 "[ods]]"——[[mods]] 头部缺字）；"${file.jarVersion}" 按 FML 真实行为回填
 *       MANIFEST Implementation-Version</td>
 *       <td>verified</td><td>upload/Morph-1.16.5-10.2.1.jar 实测（modId=morph、
 *       Implementation-Version=10.2.1、dependencies.morph→ichunutil）</td></tr>
 *   <tr><td>Forge（旧线）</td><td>根 mcmod.info（JSON 数组：modid/name/version/mcversion）；
 *       佐证信号：cpw/mods/fml/** 或 net/minecraftforge/fml/** 类条目（旧 jar 常见内嵌 FML）。
 *       无 mcmod.info 但有上述 FML 包前缀 → 包前缀候选路径</td>
 *       <td>verified（mcmod.info）/ candidate（包前缀）</td>
 *       <td>upload/SRParasites-1.12.2v1.9.21.jar、upload/PortalGun-1.12.2-7.1.0.jar
 *       实测（两件均无 FML 内嵌类——FML 包仅作佐证/备选信号，不作为必要条件）</td></tr>
 *   <tr><td>LiteLoader</td><td>根 litemod.json（name 充当 modId，mcversion/version）；
 *       或 .litemod 扩展名（LiteLoader 官方分发惯例：zip 结构，根内同 litemod.json）</td>
 *       <td>verified</td><td>component_pool/Literally-Nothing.jar litemod.json 实测
 *       （name/version/mcversion/author）</td></tr>
 *   <tr><td>Rift</td><td>根 riftmod.json（id/name/version/listeners→entrypoints）；
 *       或 net/rift/** 类条目（Rift API 包引用）</td>
 *       <td>verified（riftmod.json）/ candidate（net.rift 包）</td>
 *       <td>riftmod.json：component_pool/Literally-Nothing.jar 实测
 *       （schemaVersion/id/version/name/authors）；net.rift：R1-11 派发单指纹规格</td></tr>
 *   <tr><td>Meddle</td><td>meddle.json；或 .meddle 标记 / meddle/ 顶层包；或
 *       MANIFEST.MF 主属性 TweakClass/TransformerClass（非 Meddle tweaker 黑名单排除：
 *       Forge/OptiFine/LiteLoader/Rift 等已知 tweaker）</td>
 *       <td>candidate</td><td>FyberOptic/Meddle 源码核实（T2-D 记录：
 *       Meddle.java:151/181 attr.getValue("TweakClass")/("TransformerClass")），
 *       语料 0 件（T3-H 实证），分支由合成样本结构测试</td></tr>
 *   <tr><td>FishModLoader</td><td>fabric.mod.json 且 depends 引用 loader modid
 *       fishmodloader（连字符归一化 equals）；或 fabric.mod.json id == fishmodloader（加载器本体 jar）</td>
 *       <td>candidate</td><td>Ecosystem.java T2-D 源码核实线索：FishModLoader v2+
 *       复用 fabric-loader 发现机制、Constants.MOD_ID="fishmodloader"。仓库无样本
 *       （MITE 1.6.4 R196.zip 为 2017 年原始 class 分发，先于 FishModLoader；
 *       component_pool depends 键清单无 fishmodloader——T3-H 实证）</td></tr>
 * </table>
 *
 * <p><b>识别链优先级</b>（与 nexus/scan/ModScanner.scanDeep 对齐——多生态打包 jar
 * Bukkit 优先，vanilla 宿主上 BukkitKernel 才能提供真实功能；历史加载器先于
 * 旧 Forge 兜底，避免 Rift 等形态被 mcmod.info 吞掉）：
 * bukkit → fabric(+FishModLoader 细分) → quilt → neoforge.mods.toml → mods.toml
 * → liteloader → rift → meddle → 旧 Forge(mcmod.info) → FML 包前缀 → UNKNOWN。</p>
 *
 * <p>不可读 jar 不抛异常：返回 UNKNOWN + source="unreadable: ..."（交由内核判定
 * UNREADABLE 语义）。Fabric 家族中 Cursed/Legacy Fabric 的版本约束细分归
 * ModScanner.refineFabricFamily（T3-H 修复面），本类不重复实现，见 ## REQUESTS。</p>
 */
public final class EcosystemDetector {

    private EcosystemDetector() {
    }

    /** 指纹置信度：verified=真实样本验证；candidate=源码线索核实待语料闭环。 */
    public enum Confidence {
        VERIFIED, CANDIDATE
    }

    /** 单个 jar 的识别结果（不可变；source 记录命中的指纹证据链）。 */
    public static final class Detection {
        public final Ecosystem ecosystem;
        /** 命中指纹描述：元数据文件名 / 清单属性 / 包前缀（含佐证信号备注）。 */
        public final String source;
        public final Confidence confidence;
        public final String modId;
        public final String name;
        public final String version;
        /** 精确 MC 版本声明（fabric depends.minecraft 精确项 / bukkit api-version / mcversion）。 */
        public final List<String> declaredMcVersions;
        /** MC 版本区间声明（forge versionRange，如 "[1.16,1.17)"）。 */
        public final List<String> versionRanges;
        /** 主入口点（bukkit main / fabric main+server / rift listeners / meddle tweaker）。 */
        public final List<String> entrypoints;
        /** fabric entrypoints.client（客户端环境生效）。 */
        public final List<String> clientEntrypoints;
        /** fabric entrypoints.server（服务端环境生效）。 */
        public final List<String> serverEntrypoints;
        /** fabric.mod.json mixins 声明（字符串或 {"config": ...} 对象形态）。 */
        public final List<String> mixinConfigs;
        /** 同生态 mod 依赖（mods.toml dependencies 非 minecraft/forge/neoforge/java 项）。 */
        public final List<String> modDependencies;

        private Detection(Builder b) {
            this.ecosystem = b.ecosystem;
            this.source = b.source;
            this.confidence = b.confidence;
            this.modId = b.modId;
            this.name = b.name;
            this.version = b.version;
            this.declaredMcVersions = unmodifiable(b.declaredMcVersions);
            this.versionRanges = unmodifiable(b.versionRanges);
            this.entrypoints = unmodifiable(b.entrypoints);
            this.clientEntrypoints = unmodifiable(b.clientEntrypoints);
            this.serverEntrypoints = unmodifiable(b.serverEntrypoints);
            this.mixinConfigs = unmodifiable(b.mixinConfigs);
            this.modDependencies = unmodifiable(b.modDependencies);
        }

        private static List<String> unmodifiable(List<String> l) {
            return java.util.Collections.unmodifiableList(new ArrayList<>(l));
        }

        @Override
        public String toString() {
            return ecosystem.modrinthId + " [" + confidence + "] via " + source
                    + " modId=" + modId + " version=" + version
                    + " mc=" + declaredMcVersions + " ranges=" + versionRanges
                    + " entrypoints=" + entrypoints;
        }
    }

    /** 内部构建器（对齐 ModArtifact.Builder 的公开字段风格）。 */
    private static final class Builder {
        final Path file;
        Ecosystem ecosystem = Ecosystem.UNKNOWN;
        String source = "no ecosystem fingerprint matched";
        Confidence confidence = Confidence.VERIFIED;
        String modId = "";
        String name = "";
        String version = "";
        final List<String> declaredMcVersions = new ArrayList<>();
        final List<String> versionRanges = new ArrayList<>();
        final List<String> entrypoints = new ArrayList<>();
        final List<String> clientEntrypoints = new ArrayList<>();
        final List<String> serverEntrypoints = new ArrayList<>();
        final List<String> mixinConfigs = new ArrayList<>();
        final List<String> modDependencies = new ArrayList<>();

        Builder(Path file) {
            this.file = file;
        }

        Detection build() {
            return new Detection(this);
        }
    }

    /**
     * 识别 jar 的来源生态（主入口）。逐链真读 jar 内容，永不抛异常：
     * 不可读/非 zip → UNKNOWN + source="unreadable: ..."。
     */
    public static Detection detect(Path jar) {
        Builder b = new Builder(jar);
        try (JarFile jf = new JarFile(jar.toFile())) {
            if (!readBukkit(jf, b)
                    && !readFabric(jf, b)
                    && !readQuilt(jf, b)
                    && !readForgeToml(jf, "META-INF/neoforge.mods.toml", b)
                    && !readForgeToml(jf, "META-INF/mods.toml", b)
                    && !readLiteLoader(jf, jar, b)
                    && !readRift(jf, b)
                    && !readMeddle(jf, b)
                    && !readLegacyForge(jf, b)
                    && !readForgeByFmlPackages(jf, b)) {
                // 全链未命中：保持 UNKNOWN 默认（source=no ecosystem fingerprint matched）
            }
        } catch (Exception e) {
            b.ecosystem = Ecosystem.UNKNOWN;
            b.source = "unreadable: " + e;
        }
        return b.build();
    }

    // ---------- BUKKIT（verified） ----------

    /**
     * Bukkit 系：根 plugin.yml / paper-plugin.yml，main 键必填（MiniYaml 实解析；
     * main 缺失视为非 Bukkit 元数据，不猜测）。标量过 sanitizeBukkitScalar
     * （JSON 形态 paper-plugin.yml 的引号+行尾逗号残留，T3-H dpshim 真实案例）。
     */
    private static boolean readBukkit(JarFile jf, Builder b) throws IOException {
        JarEntry e = jf.getJarEntry("plugin.yml");
        boolean paper = false;
        if (e == null) {
            e = jf.getJarEntry("paper-plugin.yml");
            paper = true;
        }
        if (e == null) {
            return false;
        }
        MiniYaml yml = MiniYaml.parse(new InputStreamReader(jf.getInputStream(e), StandardCharsets.UTF_8));
        String main = sanitizeBukkitScalar(yml.get("main"));
        if (main == null || main.isEmpty()) {
            return false;
        }
        b.ecosystem = Ecosystem.BUKKIT;
        b.source = paper ? "paper-plugin.yml" : "plugin.yml";
        String name = sanitizeBukkitScalar(yml.get("name"));
        b.modId = name == null || name.isEmpty() ? jarNameFallback(b) : name;
        b.name = b.modId;
        b.version = orEmpty(sanitizeBukkitScalar(yml.get("version")));
        b.entrypoints.add(main);
        String api = sanitizeBukkitScalar(yml.get("api-version"));
        if (api != null && !api.isEmpty()) {
            b.declaredMcVersions.add(api);
        }
        return true;
    }

    /** JSON 形态 paper-plugin.yml 的标量残留剥离（T3-H：\"x\", 形态手术式处理，普通 YAML 标量零影响）。 */
    private static String sanitizeBukkitScalar(String v) {
        if (v == null) {
            return null;
        }
        String s = v.trim();
        if (s.length() >= 3 && s.startsWith("\"") && s.endsWith("\",")) {
            return s.substring(1, s.length() - 2);
        }
        return s;
    }

    // ---------- FABRIC + FishModLoader 细分 ----------

    /** Fabric：根 fabric.mod.json（id/name/version/depends/entrypoints/mixins 全量实读）。 */
    private static boolean readFabric(JarFile jf, Builder b) throws IOException {
        JarEntry e = jf.getJarEntry("fabric.mod.json");
        if (e == null) {
            return false;
        }
        JsonObject o = parseJsonObject(jf.getInputStream(e));
        if (o == null) {
            return false;
        }
        b.ecosystem = Ecosystem.FABRIC;
        b.source = "fabric.mod.json";
        b.modId = str(o, "id");
        b.name = str(o, "name", b.modId);
        b.version = str(o, "version");
        JsonObject depends = obj(o, "depends");
        if (depends != null) {
            addVersionSpec(b, depends.get("minecraft"));
        }
        // R1-11 FishModLoader 细分（candidate）：depends 引用 loader modid fishmodloader
        // 或 fabric.mod.json id 即加载器本体（Constants.MOD_ID）
        if (isFishModLoader(o, depends)) {
            b.ecosystem = Ecosystem.FISH_MOD_LOADER;
            b.confidence = Confidence.CANDIDATE;
            b.source = "fabric.mod.json depends fishmodloader [candidate]";
        }
        JsonObject entrypoints = obj(o, "entrypoints");
        if (entrypoints != null) {
            for (String ep : stringList(entrypoints.get("main"))) {
                b.entrypoints.add(ep);
            }
            for (String ep : stringList(entrypoints.get("server"))) {
                b.entrypoints.add(ep);
                b.serverEntrypoints.add(ep);
            }
            for (String ep : stringList(entrypoints.get("client"))) {
                b.clientEntrypoints.add(ep);
            }
        }
        JsonElement mixins = o.get("mixins");
        if (mixins != null && mixins.isJsonArray()) {
            for (JsonElement me : mixins.getAsJsonArray()) {
                if (me.isJsonPrimitive()) {
                    b.mixinConfigs.add(me.getAsString());
                } else if (me.isJsonObject()) {
                    String cfg = str(me.getAsJsonObject(), "config");
                    if (cfg != null && !cfg.isEmpty()) {
                        b.mixinConfigs.add(cfg);
                    }
                }
            }
        }
        return true;
    }

    /**
     * FishModLoader 清单特征（candidate，数据来源：Ecosystem.java T2-D 源码核实——
     * FishModLoader v2+ 复用 fabric-loader 发现机制，mod 携带 fabric.mod.json 且
     * depends 引用 loader modid "fishmodloader"（Constants.MOD_ID））：
     *   1. depends 键（连字符归一化 equals）== fishmodloader / fish-mod-loader；
     *   2. fabric.mod.json id == fishmodloader（加载器本体 jar 的自描述）。
     * 仓库无真实样本（MITE zip 为 2017 原始分发；component_pool depends 键无该键——T3-H 实证）。
     */
    private static boolean isFishModLoader(JsonObject fabricMod, JsonObject depends) {
        if (depends != null) {
            for (String key : depends.keySet()) {
                String k = key.toLowerCase(Locale.ROOT).replace("-", "").replace("_", "");
                if (k.equals("fishmodloader")) {
                    return true;
                }
            }
        }
        return "fishmodloader".equalsIgnoreCase(str(fabricMod, "id"));
    }

    // ---------- QUILT（verified） ----------

    /** Quilt：根 quilt.mod.json 的 quilt_loader 表（id/version/minecraft/entrypoints）。 */
    private static boolean readQuilt(JarFile jf, Builder b) throws IOException {
        JarEntry e = jf.getJarEntry("quilt.mod.json");
        if (e == null) {
            return false;
        }
        JsonObject o = parseJsonObject(jf.getInputStream(e));
        if (o == null) {
            return false;
        }
        JsonObject loader = obj(o, "quilt_loader");
        if (loader == null) {
            return false;
        }
        b.ecosystem = Ecosystem.QUILT;
        b.source = "quilt.mod.json";
        b.modId = str(loader, "id");
        b.version = str(loader, "version");
        b.name = str(loader, "name", b.modId);
        addVersionSpec(b, loader.get("minecraft"));
        JsonObject entrypoints = obj(loader, "entrypoints");
        if (entrypoints == null) {
            entrypoints = obj(o, "entrypoints");
        }
        if (entrypoints != null) {
            for (String ep : stringList(entrypoints.get("init"))) {
                b.entrypoints.add(ep);
            }
            for (String ep : stringList(entrypoints.get("main"))) {
                b.entrypoints.add(ep);
            }
            for (String ep : stringList(entrypoints.get("client"))) {
                b.clientEntrypoints.add(ep);
            }
            for (String ep : stringList(entrypoints.get("server"))) {
                b.serverEntrypoints.add(ep);
            }
        }
        return true;
    }

    // ---------- FORGE / NEOFORGE（verified） ----------

    /**
     * Forge/NeoForge：META-INF/mods.toml 或 META-INF/neoforge.mods.toml。
     * 真实语料容错（upload/Morph-1.16.5-10.2.1.jar 实测）：[[mods]] 表头存在
     * 缺字损坏（"[ods]]"）——MiniToml 将其登记为 "ods]" 表。此处做容忍回退：
     * firstTable("mods") 为空时，取第一个含 modId 标量且表名不以 dependencies
     * 开头的表作为 mods 表（不虚构字段，仅回退表定位）。
     * "${file.jarVersion}" 按 FML 真实行为回填 MANIFEST Implementation-Version
     * （Morph 实测：Implementation-Version: 10.2.1）。
     */
    private static boolean readForgeToml(JarFile jf, String entryName, Builder b) throws IOException {
        JarEntry e = jf.getJarEntry(entryName);
        if (e == null) {
            return false;
        }
        MiniToml toml = MiniToml.parse(new InputStreamReader(jf.getInputStream(e), StandardCharsets.UTF_8));
        Map<String, String> mods = toml.firstTable("mods");
        if (mods == null) {
            mods = firstModsTableTolerant(toml);
        }
        if (mods == null) {
            // mods.toml 存在但无任何可定位的 mods 表（连容忍回退也失败）：
            // 文件存在本身即 Forge 生态信号（真实分发包不会缺失 [[mods]] 到不可辨认）
            b.ecosystem = entryName.contains("neoforge") ? Ecosystem.NEOFORGE : Ecosystem.FORGE;
            b.source = entryName + " (mods table unlocatable)";
            b.modId = jarNameFallback(b);
            b.name = b.modId;
            return true;
        }
        b.ecosystem = entryName.contains("neoforge") ? Ecosystem.NEOFORGE : Ecosystem.FORGE;
        b.source = entryName;
        b.modId = mods.getOrDefault("modId", "");
        b.name = mods.getOrDefault("displayName", b.modId);
        b.version = resolveJarVersion(jf, mods.getOrDefault("version", ""));
        for (Map<String, String> dep : toml.tables("dependencies." + b.modId)) {
            collectForgeDependency(dep, b);
        }
        // 容忍回退路径（表头损坏）下 dependencies.<modId> 键不可知：遍历全部
        // dependencies.* 表收集 minecraft 区间与同生态依赖，避免丢失真实声明
        if (toml.firstTable("mods") == null) {
            for (String header : toml.arrayTables.keySet()) {
                if (header.startsWith("dependencies.")) {
                    for (Map<String, String> dep : toml.tables(header)) {
                        collectForgeDependency(dep, b);
                    }
                }
            }
        }
        return true;
    }

    /** mods.toml 单个依赖表项收集：minecraft→versionRange；其他 modId→modDependencies。 */
    private static void collectForgeDependency(Map<String, String> dep, Builder b) {
        String depMod = dep.get("modId");
        if ("minecraft".equals(depMod)) {
            String range = dep.get("versionRange");
            if (range != null && !range.isEmpty()) {
                b.versionRanges.add(range);
            }
        } else if (depMod != null && !depMod.isEmpty()
                && !"forge".equals(depMod) && !"neoforge".equals(depMod)
                && !"java".equals(depMod)) {
            b.modDependencies.add(depMod);
        }
    }

    /** 损坏 [[mods]] 表头的容忍定位：第一个含 modId 标量且非 dependencies.* 的表。 */
    private static Map<String, String> firstModsTableTolerant(MiniToml toml) {
        for (String header : toml.arrayTables.keySet()) {
            if (header.startsWith("dependencies.")) {
                continue;
            }
            for (Map<String, String> table : toml.tables(header)) {
                if (table.containsKey("modId")) {
                    return table;
                }
            }
        }
        return null;
    }

    /** "${file.jarVersion}" 回填：FML 以 MANIFEST Implementation-Version 实现（真实行为）。 */
    private static String resolveJarVersion(JarFile jf, String version) {
        if (!"${file.jarVersion}".equals(version)) {
            return version;
        }
        try {
            Manifest mf = jf.getManifest();
            if (mf != null) {
                String impl = mf.getMainAttributes().getValue("Implementation-Version");
                if (impl != null && !impl.isEmpty()) {
                    return impl;
                }
            }
        } catch (IOException ignored) {
            // 清单不可读时保留字面量
        }
        return version;
    }

    // ---------- LITELOADER（verified） ----------

    /**
     * LiteLoader：① 根 litemod.json（name 充当 modId——格式无 id 字段，
     * Literally-Nothing 实测 name/version/mcversion）；② .litemod 扩展名
     * （官方分发惯例：zip 结构、根内 litemod.json——扩展名本身即生态标记，
     * 内部 litemod.json 仍尽力读取字段）。
     */
    private static boolean readLiteLoader(JarFile jf, Path jar, Builder b) throws IOException {
        JarEntry e = jf.getJarEntry("litemod.json");
        boolean litemodExt = jar != null
                && jar.getFileName() != null
                && jar.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".litemod");
        if (e == null && !litemodExt) {
            return false;
        }
        b.ecosystem = Ecosystem.LITELOADER;
        b.confidence = Confidence.VERIFIED;
        if (e != null) {
            JsonObject o = parseJsonObject(jf.getInputStream(e));
            if (o != null) {
                b.source = "litemod.json";
                b.name = str(o, "name", "");
                b.modId = b.name.isEmpty() ? jarNameFallback(b) : b.name;
                b.version = str(o, "version", "");
                String mcVersion = str(o, "mcversion", "");
                if (!mcVersion.isEmpty()) {
                    b.declaredMcVersions.add(mcVersion);
                }
                return true;
            }
        }
        // .litemod 扩展名（无/坏 litemod.json）：modId 回退文件名
        b.source = litemodExt ? "filename .litemod extension" : "litemod.json (unparseable)";
        b.modId = jarNameFallback(b);
        b.name = b.modId;
        return true;
    }

    // ---------- RIFT（riftmod.json verified / net.rift candidate） ----------

    /**
     * Rift：① 根 riftmod.json（verified；Literally-Nothing 实测
     * schemaVersion/id/version/name/authors；listeners 为字符串或 {"class": ...} 形态
     * ——RiftLoader 源码 "jars containing a 'riftmod.json' at their root"）；
     * ② net/rift/** 类条目（candidate；R1-11 派发单指纹规格：net.rift API 类引用）。
     */
    private static boolean readRift(JarFile jf, Builder b) throws IOException {
        JarEntry riftmod = jf.getJarEntry("riftmod.json");
        if (riftmod != null) {
            JsonObject o = parseJsonObject(jf.getInputStream(riftmod));
            if (o != null) {
                b.ecosystem = Ecosystem.RIFT;
                b.source = "riftmod.json";
                b.modId = str(o, "id", "");
                b.name = str(o, "name", b.modId);
                b.version = str(o, "version", "");
                for (String listener : stringList(o.get("listeners"))) {
                    b.entrypoints.add(listener);
                }
                return true;
            }
        }
        if (hasClassEntriesUnder(jf, "net/rift/")) {
            b.ecosystem = Ecosystem.RIFT;
            b.confidence = Confidence.CANDIDATE;
            b.source = "net.rift class entries [candidate]";
            b.modId = jarNameFallback(b);
            b.name = b.modId;
            return true;
        }
        return false;
    }

    // ---------- MEDDLE（candidate） ----------

    /**
     * Meddle：① meddle.json（id/name/version/mcversion 尽力读）；② .meddle 标记 /
     * meddle/ 顶层包；③ MANIFEST.MF 主属性 TweakClass/TransformerClass
     * （FyberOptic/Meddle 源码核实 Meddle.java:151/181；非 Meddle tweaker 黑名单
     * 排除——Forge/OptiFine/LiteLoader/Rift/Sponge 及 Meddle 加载器自身）。
     * 三路径均 candidate（语料 0 件，T3-H 实证）。
     */
    private static boolean readMeddle(JarFile jf, Builder b) throws IOException {
        JarEntry meddleJson = jf.getJarEntry("meddle.json");
        if (meddleJson != null) {
            b.ecosystem = Ecosystem.MEDDLE;
            b.confidence = Confidence.CANDIDATE;
            b.source = "meddle.json [candidate]";
            JsonObject o = parseJsonObject(jf.getInputStream(meddleJson));
            if (o != null) {
                b.modId = str(o, "id", jarNameFallback(b));
                b.name = str(o, "name", b.modId);
                b.version = str(o, "version", "");
                String mcVersion = str(o, "mcversion", "");
                if (!mcVersion.isEmpty()) {
                    b.declaredMcVersions.add(mcVersion);
                }
            } else {
                b.modId = jarNameFallback(b);
                b.name = b.modId;
            }
            return true;
        }
        if (jf.getJarEntry(".meddle") != null || hasTopLevelDir(jf, "meddle/")) {
            b.ecosystem = Ecosystem.MEDDLE;
            b.confidence = Confidence.CANDIDATE;
            b.source = ".meddle / meddle package marker [candidate]";
            b.modId = jarNameFallback(b);
            b.name = b.modId;
            return true;
        }
        Manifest mf = jf.getManifest();
        if (mf != null) {
            Attributes attr = mf.getMainAttributes();
            String tweak = attr.getValue("TweakClass");
            String transformer = attr.getValue("TransformerClass");
            String cls = null;
            String attrName = null;
            if (tweak != null && !tweak.isEmpty() && !isNonMeddleTweak(tweak)) {
                cls = tweak;
                attrName = "TweakClass";
            } else if (transformer != null && !transformer.isEmpty() && !isNonMeddleTweak(transformer)) {
                cls = transformer;
                attrName = "TransformerClass";
            }
            if (cls != null) {
                b.ecosystem = Ecosystem.MEDDLE;
                b.confidence = Confidence.CANDIDATE;
                b.source = "MANIFEST.MF " + attrName + " [candidate]";
                b.modId = jarNameFallback(b);
                b.name = b.modId;
                // tweak/transformer 类是 Meddle 唯一入口信号，必须进入入口表
                b.entrypoints.add(cls);
                return true;
            }
        }
        return false;
    }

    /** 已知非 Meddle 的 launchwrapper tweaker 前缀黑名单（candidate 路径误报排除；与 ModScanner 同名单）。 */
    private static boolean isNonMeddleTweak(String tweakClass) {
        String t = tweakClass.toLowerCase(Locale.ROOT);
        return t.startsWith("cpw.mods.fml") // Forge FML
                || t.startsWith("net.minecraftforge") // Forge/NeoForge
                || t.startsWith("net.neoforged")
                || t.startsWith("org.spongepowered")
                || t.startsWith("optifine") // OptiFine
                || t.startsWith("net.fybertech.meddle") // Meddle 加载器自身
                || t.startsWith("com.mumfrey.liteloader") // LiteLoader 启动 tweaker
                || t.startsWith("org.dimdev.riftloader"); // Rift 加载器自身
    }

    // ---------- 旧 FORGE（mcmod.info verified / FML 包前缀 candidate） ----------

    /**
     * 旧 Forge（1.5.2-1.12.2 线）：根 mcmod.info（JSON 数组，字段
     * modid/name/version/mcversion；SRParasites/PortalGun-1.12.2 实测）。
     * 佐证信号（非必要条件——SRParasites/PortalGun 均无内嵌 FML 类）：
     * cpw/mods/fml/** 或 net/minecraftforge/fml/** 类条目（旧 jar 常见内嵌）。
     */
    private static boolean readLegacyForge(JarFile jf, Builder b) throws IOException {
        JarEntry e = jf.getJarEntry("mcmod.info");
        if (e == null) {
            return false;
        }
        JsonObject o = firstMcmodInfoObject(jf, e);
        if (o == null) {
            return false;
        }
        b.ecosystem = Ecosystem.FORGE;
        b.confidence = Confidence.VERIFIED;
        b.source = hasFmlClassEntries(jf)
                ? "mcmod.info (+cpw.mods.fml/net.minecraftforge.fml class entries)"
                : "mcmod.info";
        b.modId = str(o, "modid");
        b.name = str(o, "name", b.modId);
        b.version = str(o, "version", "");
        String mcVersion = str(o, "mcversion", "");
        if (!mcVersion.isEmpty()) {
            b.declaredMcVersions.add(mcVersion);
        }
        return true;
    }

    /** 无 mcmod.info 但内嵌 FML 类（cpw/mods/fml/ 或 net/minecraftforge/fml/ 前缀）→ 包前缀候选路径。 */
    private static boolean readForgeByFmlPackages(JarFile jf, Builder b) {
        boolean cpw = hasClassEntriesUnder(jf, "cpw/mods/fml/");
        boolean mcforge = hasClassEntriesUnder(jf, "net/minecraftforge/fml/");
        if (!cpw && !mcforge) {
            return false;
        }
        b.ecosystem = Ecosystem.FORGE;
        b.confidence = Confidence.CANDIDATE;
        b.source = (cpw ? "cpw.mods.fml" : "net.minecraftforge.fml") + " package prefix [candidate]";
        b.modId = jarNameFallback(b);
        b.name = b.modId;
        return true;
    }

    /** mcmod.info 首对象（JSON 数组首元素；兼容单对象形态）。 */
    private static JsonObject firstMcmodInfoObject(JarFile jf, JarEntry e) throws IOException {
        try {
            JsonElement el = JsonParser.parseReader(
                    new InputStreamReader(jf.getInputStream(e), StandardCharsets.UTF_8));
            if (el.isJsonArray() && el.getAsJsonArray().size() > 0) {
                JsonElement first = el.getAsJsonArray().get(0);
                return first.isJsonObject() ? first.getAsJsonObject() : null;
            }
            return el.isJsonObject() ? el.getAsJsonObject() : null;
        } catch (RuntimeException malformed) {
            return null;
        }
    }

    // ---------- 条目结构扫描 ----------

    /** 判定 jar 内是否存在指定前缀的类条目（如 "net/rift/"、"cpw/mods/fml/"）。 */
    private static boolean hasClassEntriesUnder(JarFile jf, String prefix) {
        Enumeration<JarEntry> entries = jf.entries();
        while (entries.hasMoreElements()) {
            String name = entries.nextElement().getName();
            if (name.startsWith(prefix) && name.endsWith(".class")) {
                return true;
            }
        }
        return false;
    }

    /** 判定 jar 内是否同时存在两类 FML 包前缀类条目之一（旧 Forge 佐证信号）。 */
    private static boolean hasFmlClassEntries(JarFile jf) {
        return hasClassEntriesUnder(jf, "cpw/mods/fml/") || hasClassEntriesUnder(jf, "net/minecraftforge/fml/");
    }

    /** 枚举 jar 条目判定顶层包目录（如 "meddle/"）是否存在。 */
    private static boolean hasTopLevelDir(JarFile jf, String dir) {
        Enumeration<JarEntry> entries = jf.entries();
        while (entries.hasMoreElements()) {
            String name = entries.nextElement().getName();
            if (name.startsWith(dir) && name.length() > dir.length()) {
                return true;
            }
        }
        return false;
    }

    // ---------- 工具（与 ModScanner 同型） ----------

    /** 文件名回退 modId（去扩展名小写；ModScanner 同型实现）。 */
    private static String jarNameFallback(Builder b) {
        String fn = b.file == null ? "" : b.file.getFileName().toString();
        int dot = fn.lastIndexOf('.');
        return dot > 0 ? fn.substring(0, dot).toLowerCase(Locale.ROOT) : fn.toLowerCase(Locale.ROOT);
    }

    private static String orEmpty(String s) {
        return s == null ? "" : s;
    }

    private static JsonObject parseJsonObject(InputStream in) {
        try {
            JsonElement el = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            return el.isJsonObject() ? el.getAsJsonObject() : null;
        } catch (RuntimeException malformed) {
            return null;
        }
    }

    private static JsonObject obj(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e != null && e.isJsonObject() ? e.getAsJsonObject() : null;
    }

    private static String str(JsonObject o, String key) {
        return str(o, key, "");
    }

    private static String str(JsonObject o, String key, String def) {
        JsonElement e = o.get(key);
        return e != null && e.isJsonPrimitive() ? e.getAsString() : def;
    }

    /** fabric 版本规格：字符串 / 字符串数组 / {"compatible"|"equals"|"version": "..."} 形态。 */
    private static void addVersionSpec(Builder b, JsonElement e) {
        if (e == null) {
            return;
        }
        if (e.isJsonPrimitive()) {
            addOneVersionSpec(b, e.getAsString());
        } else if (e.isJsonArray()) {
            for (JsonElement el : e.getAsJsonArray()) {
                if (el.isJsonPrimitive()) {
                    addOneVersionSpec(b, el.getAsString());
                }
            }
        } else if (e.isJsonObject()) {
            JsonObject o = e.getAsJsonObject();
            for (String key : new String[] {"compatible", "equals", "version"}) {
                JsonElement el = o.get(key);
                if (el != null && el.isJsonPrimitive()) {
                    addOneVersionSpec(b, el.getAsString());
                }
            }
        }
    }

    /** 精确/通配版本进 declaredMcVersions；区间（>=/>/</<= 前缀）进 versionRanges。 */
    private static void addOneVersionSpec(Builder b, String spec) {
        if (spec == null || spec.isEmpty()) {
            return;
        }
        String s = spec.trim();
        if (s.startsWith(">=") || s.startsWith("<=") || s.startsWith(">") || s.startsWith("<")) {
            b.versionRanges.add(s);
        } else {
            b.declaredMcVersions.add(s);
        }
    }

    /** entrypoints/listeners 三种真实形态：字符串、字符串数组、对象数组（取 value/class 字段）。 */
    private static List<String> stringList(JsonElement e) {
        List<String> out = new ArrayList<>();
        if (e == null) {
            return out;
        }
        if (e.isJsonPrimitive()) {
            out.add(e.getAsString());
        } else if (e.isJsonArray()) {
            for (JsonElement el : e.getAsJsonArray()) {
                if (el.isJsonPrimitive()) {
                    out.add(el.getAsString());
                } else if (el.isJsonObject()) {
                    JsonObject o = el.getAsJsonObject();
                    String v = str(o, "value");
                    if (v == null || v.isEmpty()) {
                        v = str(o, "class"); // rift listeners {"class": "..."} 形态
                    }
                    if (v != null && !v.isEmpty()) {
                        out.add(v);
                    }
                }
            }
        } else if (e.isJsonObject()) {
            String v = str(e.getAsJsonObject(), "value");
            if (v == null || v.isEmpty()) {
                v = str(e.getAsJsonObject(), "class");
            }
            if (v != null && !v.isEmpty()) {
                out.add(v);
            }
        }
        return out;
    }
}
