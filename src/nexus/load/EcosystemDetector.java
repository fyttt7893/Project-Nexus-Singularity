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
 * <p><b>与 ModScanner 的双层判定语义边界</b>（v9.6 R3-11，R2-9 REQUEST 固化）：</p>
 * <table border="1">
 *   <tr><th>层</th><th>职责</th><th>顺序与置信度传递</th></tr>
 *   <tr><td>第一层 nexus.scan.ModScanner.scanDeep（主链）</td>
 *       <td>元数据识别 + ASM 内省 + 生态细分（refineFabricFamily），产出完整 ModArtifact</td>
 *       <td><b>先跑</b>。主链命中（fabric/quilt/forge/bukkit/历史加载器）时本类不参与，
 *           两层识别链同序（bukkit→fish(fml.mod.json)→fabric(+细分)→quilt→…），保证同源判定。</td></tr>
 *   <tr><td>第二层 EcosystemDetector.detect（本类，统一兑底）</td>
 *       <td>独立识别器：① ModScanner 主链判 UNKNOWN / 异常时由
 *           ModScanner.backfillFromEcosystemDetector 兑底；② nexus.load 侧直调（独立
 *           调用方）</td>
 *       <td><b>后跑</b>。置信度单向传递：仅 <code>VERIFIED</code> 且非 UNKNOWN 的 Detection
 *           才回填 ModArtifact（CANDIDATE / UNKNOWN 一律不回填，保持 UNKNOWN 不臆造）；
 *           回灌成功 source 带 " [EcosystemDetector backfill]" 尾标。直调方则拿到全部
 *           CANDIDATE/VERIFIED 结果自行决策。</td></tr>
 * </table>
 * <p>双层职责分工：主链可读元数据时绝不依赖本类（避免双重收集）；本类仅覆盖主链不可达的
 * 形态（如 mods.toml 损坏表头的容忍回退、fml.mod.json 等主链未直读的入口）。两层
 * fabric 家族细分规则保持同口径（键归一化 equals + 版本上界比较），差异仅在本类多出
 * 置信度分级。</p>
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
 *   <tr><td>FishModLoader</td><td><b>根 fml.mod.json</b>（加载器 fork 将 fabric.mod.json 改名
 *       fml.mod.json——ModDiscoverer.computeJarFile 源码核实 zf.getEntry("fml.mod.json")）
 *       且 depends 引用 loader modid <code>fishmodloader</code>（连字符归一化 equals）
 *       → verified；fml.mod.json 无该键（fork 专属入口名，无样本）→ candidate；
 *       旧线 fabric.mod.json + depends.fishmodloader（v2 时代形态，T2-D 源码核实）→ candidate。
 *       加载器自描述 fabric.mod.json id==fishmodloader 探针已由真实加载器 jar 证伪移除
 *       （见下）</td>
 *       <td>verified（fml.mod.json+depends 键）/ candidate（其余两臂）</td>
 *       <td>R3-11 真实语料闭环：MITE-ITE/mite-renewed libs 下的 jeffy-lib-1.0.0.jar、
 *       OhMyCommands-3.0.jar（真实编译 jar，depends.fishmodloader ">=3.4.0"/">=3.4.1"、
 *       depends.minecraft "1.6.4-mite"）+ mite-renewed/spark-mite fml.mod.json 源模板
 *       （">=3.4.2"）；XiaoYuOvO/FishModLoader HEAD 源码（Constants.MOD_ID、
 *       discovery 三处 fml.mod.json、ChangeLogCN v3.3.3 “MITE 的 modid 修改为 minecraft，
 *       版本修改为 1.6.4-mite”）。</td></tr>
 *   <tr><td>FishModLoader 加载器本体</td><td>fabric.mod.json id==fishmodloader 探针
 *       <b>已证伪删除</b>：真实 FishModLoader-v3.4.3.jar 根 fabric.mod.json 是内嵌
 *       Manningham Mills（id "mm"，depends fabricloader &gt;=0.7.0），加载器自身以 builtin
 *       方式注册（FishModLoader.java BuiltinModMetadata.Builder(MOD_ID,...)），
 *       不携带自描述元数据文件；<b>R4-12 新增候选臂</b>：包前缀
 *       <code>net/xiaoyu233/fml/</code>（真实加载器 jar 294 条目、mod 0 条目实测）
 *       → FISH_MOD_LOADER CANDIDATE（细分未命中时才探测，CANDIDATE 不回填）
 *       </td><td>candidate（包前缀）</td>
 *       <td>R3-11：mite-renewed/libs/FishModLoader-v3.4.3.jar 实测（294 件
 *       net/xiaoyu233/fml/ 类条目；fml.mod.json 不存在）；R4-12：GitHub README
 *       net.xiaoyu233.fml.util 工具位交叉确证</td></tr>
 *   <tr><td>Cursed Fabric</td><td>fabric.mod.json depends 键 <code>legacy-api-base</code>
 *       （Cursed Legacy API 基座模块 modid，与 Legacy Fabric 的 legacy-fabric-api-base
 *       归一化后不碰撞）→ verified；cursed-* 键（T2-D 源码核实，真实 mod depends
 *       fabricloader，0 语料）→ candidate；minecraft 精确/上界 beta 两段尾
 *       （"1.0.0-beta.7.3"）或 b1./a1./c0. 前缀 → verified（beta 尾）/ candidate（前缀）；
 *       <b>R4-12 新增</b>：fabricloader 版本值 "-babric." 段（Babric fork 发布签名，
 *       GitHub gradle.properties 源码面确证，真实 jar 同形）→ verified（Babric 无独立
 *       Ecosystem 常量，归本家族，溯源标注 fork）；
 *       <b>R5-10 新增</b>：id==fabricloader 且 version 含 "-babric."（Babric loader
 *       本体 jar——无 depends/minecraft 键，此前漏检为泛 FABRIC；真实 jar
 *       maven.glass-launcher.net 0.15.6-babric.2 确证，官方 loader 纯数字版本
 *       0.16.14 负面对照不误触发）→ verified（同上归家族溯源 fork）</td>
 *       <td>verified / candidate 分级如左</td><td>R3-11 真实语料：minecraft-cursed-legacy
 *       /Cursed-Legacy-API 16 份 manifest（minecraft 全部 "1.0.0-beta.7.3"，13 个
 *       legacy-* 模块键）+ Example-Mod 模板；/tmp/nexus_modpack BetaHorizonsPack 16 件
 *       Babric/StationAPI jar 同形态（1.0.0-beta.7.3）——Babric 无独立 Ecosystem 常量，
 *       归 CURSED_FABRIC 家族（与 ModScanner 同口径）。</td></tr>
 *   <tr><td>Legacy Fabric</td><td>fabric.mod.json depends 键 <code>legacy-fabric</code> /
 *       <code>legacy-fabric-api</code>（官方 API modid）→ verified；id 归一化 equals
 *       legacy-fabric-api / legacy-fabric（官方 API 聚合 jar 自描述，其 depends 仅
 *       fabricloader+osl、无 minecraft 键，键/版本探针均不可达）→ verified；
 *       minecraft 正式版号上界 ≤1.13.2（如 ">=1.3 &lt;=1.13.2"）→ verified</td>
 *       <td>verified</td><td>R3-11 真实语料：Modrinth legacy-fabric-api-1.25.0.jar
 *       （外层 id=legacy-fabric-api，depends {fabricloader ">=0.18.4", osl
 *       ">=0.27.0-alpha.7"}）+ 内嵌 legacy-fabric-api-base-2.2.0.jar（depends.minecraft
 *       ">=1.3 &lt;=1.13.2"、provides 字段）；Legacy-Fabric/fabric-example-mod-kotlin 模板
 *       （depends fabricloader ">=0.16.0" + minecraft "1.8.9"）。</td></tr>
 * </table>
 *
 * <p><b>识别链优先级</b>（与 nexus/scan/ModScanner.scanDeep 对齐——多生态打包 jar
 * Bukkit 优先，vanilla 宿主上 BukkitKernel 才能提供真实功能；历史加载器先于
 * 旧 Forge 兜底，避免 Rift 等形态被 mcmod.info 吞掉）：
 * bukkit → fml.mod.json(FishModLoader) → fabric(+Cursed/Legacy/Fish 细分) → quilt
 * → neoforge.mods.toml → mods.toml → liteloader → rift → meddle → 旧 Forge(mcmod.info)
 * → FML 包前缀 → UNKNOWN。fml.mod.json 先于 fabric.mod.json：该入口名为加载器
 * fork 专属（ModDiscoverer 仅识别 fml.mod.json），携带它的 jar 以 FishModLoader
 * 生态为先。</p>
 *
 * <p>不可读 jar 不抛异常：返回 UNKNOWN + source="unreadable: ..."（交由内核判定
 * UNREADABLE 语义）。fabric.mod.json 的 Cursed/Legacy Fabric 细分与 ModScanner.
 * refineFabricFamily 同口径（R1-11 REQUEST #3 落地；差异：本类带置信度分级，且新增
 * R3-11 语料确证的 legacy-api-base 键与 legacy-fabric-api id 探针）。</p>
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
                    && !readFishModLoader(jf, b)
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

    // ---------- FISH MOD LOADER（fml.mod.json verified / 旧线 fabric 形态 candidate） ----------

    /**
     * FishModLoader（v3.3.3+）：根 fml.mod.json（加载器 fork 将 fabric.mod.json 改名——
     * XiaoYuOvO/FishModLoader ModDiscoverer.computeJarFile zf.getEntry("fml.mod.json")
     * 源码核实；真实编译 jar jeffy-lib-1.0.0 / OhMyCommands-3.0 实测同形态）。
     * depends 引用 loader modid fishmodloader（Constants.MOD_ID，连字符归一化 equals）
     * → VERIFIED（4 件真实样本：jeffy-lib ">=3.4.0"、OhMyCommands ">=3.4.1"、
     * mite-renewed/spark-mite 模板 ">=3.4.2"）；depends 无该键但入口名存在 →
     * CANDIDATE（fork 专属入口名，源码核实，无不含该键样本）。
     * depends.minecraft 真实形态 "1.6.4-mite"（ChangeLogCN v3.3.3，jeffy-lib 实测）。
     * 注意：加载器本体 jar 无 fml.mod.json，根 fabric.mod.json 是内嵌 Manningham
     * Mills（id "mm"）——id==fishmodloader 自描述探针已由真实加载器 jar 证伪移除。
     */
    private static boolean readFishModLoader(JarFile jf, Builder b) throws IOException {
        JarEntry e = jf.getJarEntry("fml.mod.json");
        if (e == null) {
            return false;
        }
        JsonObject o = parseJsonObject(jf.getInputStream(e));
        if (o == null) {
            return false;
        }
        b.ecosystem = Ecosystem.FISH_MOD_LOADER;
        b.modId = str(o, "id");
        b.name = str(o, "name", b.modId);
        b.version = str(o, "version");
        JsonObject depends = obj(o, "depends");
        if (depends != null && hasDependsKey(depends, "fishmodloader", "fish-mod-loader")) {
            b.confidence = Confidence.VERIFIED;
            b.source = "fml.mod.json depends fishmodloader";
        } else {
            b.confidence = Confidence.CANDIDATE;
            b.source = "fml.mod.json (no loader depends) [candidate]";
        }
        if (depends != null) {
            addVersionSpec(b, depends.get("minecraft"));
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

    // ---------- FABRIC + Cursed/Legacy/Fish 细分 ----------

    /** Fabric：根 fabric.mod.json（id/name/version/depends/entrypoints/mixins 全量实读）。
     *  Cursed/Legacy/Fish 家族细分见 refineFabricFamily（R3-11 与 ModScanner 同口径 +
     *  语料新增键/id 探针 + 置信度分级）。 */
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
        JsonElement mc = depends == null ? null : depends.get("minecraft");
        if (mc != null) {
            addVersionSpec(b, mc);
        }
        // R3-11：Cursed/Legacy/Fish 家族细分（与 ModScanner.refineFabricFamily 同口径
        // + R3-11 语料新增探针，带置信度分级；R5-10 增 loader 本体版本签名探针）
        refineFabricFamily(b, depends, mc, b.modId, b.version);
        // R4-12（R3-11 REQUEST #3 落地）：FishModLoader 加载器本体 jar 识别臂——
        // 细分未命中（仍 FABRIC）时按包前缀 net/xiaoyu233/fml/ 识别：真实加载器 jar
        // （FishModLoader-v3.4.3）根 fabric.mod.json 是内嵌 Manningham Mills 元数据
        // （id "mm"、depends 仅 fabricloader、无 minecraft 键——键/id/版本探针均不可达）
        // 但携 294 条 net/xiaoyu233/fml/ 类条目；mod 不内嵌该包（jeffy-lib/
        // OhMyCommands 均 0 条目；GitHub README 亦证 net.xiaoyu233.fml.util 工具位）。
        // 弱证据 → CANDIDATE（按双层语义不回填 ModScanner 主链，CANDIDATE 不臆造）。
        if (b.ecosystem == Ecosystem.FABRIC
                && hasClassEntriesUnder(jf, "net/xiaoyu233/fml/")) {
            b.ecosystem = Ecosystem.FISH_MOD_LOADER;
            b.confidence = Confidence.CANDIDATE;
            b.source = "net/xiaoyu233/fml/ package prefix (loader jar) [candidate]";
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
     * fabric 家族细分（R3-11；规则与 ModScanner.refineFabricFamily 同口径 + 置信度分级
     * + 语料新增探针）。仅当细分命中时改写 b.ecosystem/source/confidence：
     * <ol>
     *   <li>loader 本体版本签名（R5-10）：id==fabricloader 且 version 含 "-babric."
     *       （Babric fork 发布的 fabric-loader 本体 jar——无 depends/minecraft 键，
     *       真实 jar 确证 0.15.6-babric.2；官方 loader 纯数字版本不误触发）→
     *       CURSED_FABRIC VERIFIED，溯源标注 fork。</li>
     *   <li>depends 键精确匹配（连字符/下划线归一化 equals，不用 contains——两个 fork
     *       的 API 模块均以 legacy- 前缀命名，contains 会交叉误伤）：
     *       legacy-fabric / legacy-fabric-api（Legacy Fabric 官方 API modid，T2-D 源码
     *       核实；真实构建 jar legacy-fabric-api-1.25.0 外层 id 同名）→ LEGACY_FABRIC
     *       VERIFIED；legacy-api-base（Cursed Legacy API 基座，16 份真实 manifest 实证）
     *       → CURSED_FABRIC VERIFIED；cursed-fabric-loader / cursed-*（T2-D 源码核实；
     *       真实加载器自描述 id=fabricloader，mod depends 不出现该键，0 语料）
     *       → CURSED_FABRIC CANDIDATE；fishmodloader / fish-mod-loader（v2 旧线形态，
     *       T2-D 源码核实，现役 fml.mod.json 语料 0）→ FISH_MOD_LOADER CANDIDATE。</li>
     *   <li>id 归一化 equals legacy-fabric-api / legacy-fabric（官方 API 聚合 jar 自描述，
     *       其 depends 仅 fabricloader+osl 无 minecraft 键——键/版本探针均不可达）
     *       → LEGACY_FABRIC VERIFIED（真实构建 jar 实证）。</li>
     *   <li>minecraft 版本约束（上界/精确值）：beta 两段尾（"1.0.0-beta.7.3"，Cursed
     *       Legacy/Babric 真实形态，16+16 件实证）→ CURSED_FABRIC VERIFIED；
     *       b1./a1./c0. 前缀（fabric semver 旧版编码，T2-D 源码核实，0 语料）→
     *       CURSED_FABRIC CANDIDATE；预发布下界（">=1.19-beta.1"，现代 fabric semver，
     *       PlaceholderAPI 2.1.4+1.20.1 语料实证）与单段 beta 尾（"1.19-beta.1"）
     *       一律不细分；正式版号上界 ≤1.13.2（真实样本 legacy-fabric-api-base
     *       ">=1.3 &lt;=1.13.2"）→ LEGACY_FABRIC VERIFIED；单独下界（">=x"）不构成信号
     *       （保守）；仅比较以数字开头的正式版号（"24w06a" 快照码 / "*" 通配跳过；
     *       "1.6.4-mite" 含非数字尾段亦跳过上界比较）。</li>
     * </ol>
     */
    private static void refineFabricFamily(Builder b, JsonObject depends, JsonElement mc,
            String modId, String version) {
        // R5-10（R4-12 REQUEST #3 决策落地）：Babric loader 本体 jar——id==fabricloader
        // 且 version 含 "-babric."（fork 发布版本签名，与 R4-12 depends 值签名同源）。
        // 真实 jar 确证：maven.glass-launcher.net（Babric prism 实例官方 maven，prism
        // -instance patches/babric.json url 字段）babric/babric/fabric-loader/
        // 0.15.6-babric.2 内 fabric.mod.json {id:"fabricloader",version:"0.15.6-babric.2",
        // depends 无}——loader 本体无 depends/minecraft 键，值签名探针与 beta 尾探针
        // 均不可达（此前漏检为泛 FABRIC）；发布 tag 全系 -babric. 后缀（0.13.3-babric.2
        // … 0.15.6-babric.2）。负面对照：官方 FabricMC loader 同 id 纯数字版本
        // （fabric-loader-0.16.14.jar 真实 jar 实证）不误触发。无独立 Ecosystem 常量
        // （R4-12 决策）→ 归 CURSED_FABRIC 家族，溯源标注 fork。
        if (version != null && version.toLowerCase(Locale.ROOT).contains("-babric.")
                && modId != null && "fabricloader".equalsIgnoreCase(
                        modId.trim().toLowerCase(Locale.ROOT))) {
            b.ecosystem = Ecosystem.CURSED_FABRIC;
            b.confidence = Confidence.VERIFIED;
            b.source = "fabric.mod.json fabricloader jar version -babric fork (Babric loader)";
            return;
        }
        if (depends != null) {
            // R4-12（R3-11 REQUEST #1 检测层落地）：Babric fork 签名先行——fabricloader
            // 版本值含 "-babric."（Babric 发布的 fabric-loader 分叉版本号，GitHub
            // 源码面确证：paulevsGitch/BetterWeather gradle.properties
            // loader_version=0.15.6-babric.1（其真实 jar fabric.mod.json depends 同值
            // ">=0.15.6-babric.1"）、vladislemon/babric-example-mod 与 moechakucha/
            // BTAExampleMod-babric loader_version=0.14.6-babric.1）。无独立 Ecosystem
            // 常量（nexus/core/Ecosystem.java 归主代理决策）→ 归 CURSED_FABRIC 家族
            // （b1.7.3 Fabric 移植族，与既有口径一致），溯源标注 fork；纯依赖该签名的
            // 无 minecraft 键 Babric mod（StationAPI 上层 mod 可无 mc 键）由此新增覆盖。
            if (hasDependsValueMarker(depends, "fabricloader", "-babric.")) {
                b.ecosystem = Ecosystem.CURSED_FABRIC;
                b.confidence = Confidence.VERIFIED;
                b.source = "fabric.mod.json fabricloader -babric fork (Babric, beta 1.7.3 family)";
                return;
            }
            if (hasDependsKey(depends, "legacy-fabric", "legacy-fabric-api")) {
                b.ecosystem = Ecosystem.LEGACY_FABRIC;
                b.confidence = Confidence.VERIFIED;
                b.source = "fabric.mod.json depends legacy-fabric(-api)";
                return;
            }
            if (hasDependsKey(depends, "legacy-api-base")) {
                b.ecosystem = Ecosystem.CURSED_FABRIC;
                b.confidence = Confidence.VERIFIED;
                b.source = "fabric.mod.json depends legacy-api-base";
                return;
            }
            if (hasDependsKey(depends, "cursed-fabric-loader", "cursed-fabric", "cursedlegacy", "cursed-legacy")) {
                b.ecosystem = Ecosystem.CURSED_FABRIC;
                b.confidence = Confidence.CANDIDATE;
                b.source = "fabric.mod.json depends cursed-fabric [candidate]";
                return;
            }
            if (hasDependsKey(depends, "fishmodloader", "fish-mod-loader")) {
                b.ecosystem = Ecosystem.FISH_MOD_LOADER;
                b.confidence = Confidence.CANDIDATE;
                b.source = "fabric.mod.json depends fishmodloader (v2 legacy form) [candidate]";
                return;
            }
        }
        String normId = modId == null ? "" : modId.toLowerCase(Locale.ROOT).replace("-", "").replace("_", "");
        if (normId.equals("legacyfabricapi") || normId.equals("legacyfabric")) {
            b.ecosystem = Ecosystem.LEGACY_FABRIC;
            b.confidence = Confidence.VERIFIED;
            b.source = "fabric.mod.json id legacy-fabric-api";
            return;
        }
        for (String spec : flattenVersionSpecs(mc)) {
            // beta/b1. 判定仅对上界/精确值生效（v9 T3-H 误报修复口径）；
            // Cursed/Babric 真实形态是精确 "1.0.0-beta.7.3"（两段尾），
            // 现代预发布下界 ">=1.19-beta.1"（单段尾）不构成信号。
            String u = upperBoundOf(spec);
            if (u == null) {
                continue;
            }
            String s = u.trim().toLowerCase(Locale.ROOT);
            if (CURSED_BETA_TAIL.matcher(s).find()) {
                b.ecosystem = Ecosystem.CURSED_FABRIC;
                b.confidence = Confidence.VERIFIED;
                b.source = "fabric.mod.json minecraft " + s + " (beta tail)";
                return;
            }
            if (s.startsWith("b1.") || s.startsWith("a1.") || s.startsWith("c0.")) {
                b.ecosystem = Ecosystem.CURSED_FABRIC;
                b.confidence = Confidence.CANDIDATE;
                b.source = "fabric.mod.json minecraft " + s + " (semver old prefix) [candidate]";
                return;
            }
        }
        for (String spec : flattenVersionSpecs(mc)) {
            String upper = upperBoundOf(spec);
            // 仅对形如 "1.12.2" / "1.12.x" 的纯数字点分版号应用上界比较（快照码 /
            // "*" / "1.6.4-mite" 等含非数字尾段规格一律跳过，避免误细分；
            // 与 ModScanner.refineFabricFamily 同口径：上界 1.13.2）
            if (upper != null && upper.matches("\\d+(\\.\\d+)*(\\.x)?")
                    && compareMcLoose(upper, "1.13.2") <= 0) {
                b.ecosystem = Ecosystem.LEGACY_FABRIC;
                b.confidence = Confidence.VERIFIED;
                b.source = "fabric.mod.json minecraft upper bound " + upper;
                return;
            }
        }
    }

    /** Cursed Legacy 版本尾段形态："-beta.\d+.\d+"（两段式 beta 尾 = Beta 1.7.3）。
     *  单段尾 "-beta.1" 为现代 MC 预发布（fabric semver 1.19-beta.1），不匹配。 */
    private static final java.util.regex.Pattern CURSED_BETA_TAIL =
            java.util.regex.Pattern.compile("-beta\\.\\d+\\.\\d+");

    /** depends 值标记匹配（R4-12：键归一化 equals 后取字符串值，contains 语义——
     *  "-babric." 段是 Babric fork 发布 fabric-loader 的稳定版本签名；数组/对象
     *  形态的版本规格不含 fork 标记，保守不命中）。 */
    private static boolean hasDependsValueMarker(JsonObject depends, String key, String marker) {
        for (String k : depends.keySet()) {
            if (k.toLowerCase(Locale.ROOT).replace("-", "").replace("_", "")
                    .equals(key.replace("-", ""))) {
                JsonElement v = depends.get(k);
                return v != null && v.isJsonPrimitive()
                        && v.getAsString() != null && v.getAsString().contains(marker);
            }
        }
        return false;
    }

    /** depends 键匹配（大小写与连字符归一化后 equals，避免 legacy- 前缀 API 模块交叉误伤）。 */
    private static boolean hasDependsKey(JsonObject depends, String... markers) {
        for (String key : depends.keySet()) {
            String k = key.toLowerCase(Locale.ROOT).replace("-", "").replace("_", "");
            for (String marker : markers) {
                if (k.equals(marker.toLowerCase(Locale.ROOT).replace("-", ""))) {
                    return true;
                }
            }
        }
        return false;
    }

    /** fabric 版本规格展平：字符串 / 字符串数组 / {"compatible"|"equals"|"version": "..."} 形态。 */
    private static List<String> flattenVersionSpecs(JsonElement e) {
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
                }
            }
        } else if (e.isJsonObject()) {
            JsonObject o = e.getAsJsonObject();
            for (String key : new String[] {"compatible", "equals", "version"}) {
                JsonElement el = o.get(key);
                if (el != null && el.isJsonPrimitive()) {
                    out.add(el.getAsString());
                }
            }
        }
        return out;
    }

    /**
     * 取规格的版本上界：精确版本与 <=x、<x 均构成上界；组合区间（空格分隔，
     * Legacy Fabric 真实形态 ">=1.3 &lt;=1.13.2"——R3-11 真实 jar 实证）取其中的
     * &lt;=/&lt; 上界 token；单独下界（">=x"）返回 null 不构成信号。
     */
    private static String upperBoundOf(String spec) {
        String s = spec.trim();
        if (s.isEmpty()) {
            return null;
        }
        for (String token : s.split("\\s+")) {
            String t = token.trim();
            if (t.startsWith("<=")) {
                return t.substring(2).trim();
            }
            if (t.startsWith("<")) {
                return t.substring(1).trim();
            }
        }
        if (s.startsWith(">=") || s.startsWith(">") || s.startsWith("~")) {
            return null;
        }
        return s;
    }

    /** MC 版本宽松比较（点分数字逐段；非数字段按 -1 处理，beta/alpha 标记自然小于正式版）。 */
    private static int compareMcLoose(String a, String b) {
        String[] pa = a.split("[._+-]");
        String[] pb = b.split("[._+-]");
        int n = Math.max(pa.length, pb.length);
        for (int i = 0; i < n; i++) {
            int va = i < pa.length ? looseVal(pa[i]) : -1;
            int vb = i < pb.length ? looseVal(pb[i]) : -1;
            if (va != vb) {
                return Integer.compare(va, vb);
            }
        }
        return 0;
    }

    private static int looseVal(String s) {
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return -1;
        }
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
        // 容忍回退路径（表头损坏）下 modId 由容忍定位回退而来：轮询全部 dependencies.*
        // 表补收其余 mod 的依赖声明。v9.6 R3-11（R2-9 REQUEST #2 修复）：跳过已由上方
        // dependencies.<modId> 直接收集过的表头，消除 [ichunutil, ichunutil] 双收。
        if (toml.firstTable("mods") == null) {
            String directHeader = "dependencies." + b.modId;
            for (String header : toml.arrayTables.keySet()) {
                if (header.startsWith("dependencies.") && !header.equals(directHeader)) {
                    for (Map<String, String> dep : toml.tables(header)) {
                        collectForgeDependency(dep, b);
                    }
                }
            }
        }
        return true;
    }

    /**
     * mods.toml 单个依赖表项收集：minecraft→versionRange；其他 modId→modDependencies。
     * v9.6 R3-11：双收防御——modDependencies/versionRanges 仅在不含同值时追加（容忍路径
     * 多表头轮询与直接收集的防御性去重，正常单表头路径零影响）。
     */
    private static void collectForgeDependency(Map<String, String> dep, Builder b) {
        String depMod = dep.get("modId");
        if ("minecraft".equals(depMod)) {
            String range = dep.get("versionRange");
            if (range != null && !range.isEmpty() && !b.versionRanges.contains(range)) {
                b.versionRanges.add(range);
            }
        } else if (depMod != null && !depMod.isEmpty()
                && !"forge".equals(depMod) && !"neoforge".equals(depMod)
                && !"java".equals(depMod)
                && !b.modDependencies.contains(depMod)) {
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
