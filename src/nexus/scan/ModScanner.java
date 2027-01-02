package nexus.scan;

import java.io.ByteArrayInputStream;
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
import nexus.core.ModArtifact;
import nexus.load.EcosystemDetector;

/**
 * 四大生态 jar 的元数据识别器：
 *   fabric.mod.json          -> FABRIC
 *   quilt.mod.json           -> QUILT
 *   META-INF/mods.toml       -> FORGE
 *   META-INF/neoforge.mods.toml -> NEOFORGE
 *   plugin.yml / paper-plugin.yml -> BUKKIT/PAPER/SPIGOT（统称 Bukkit 系，按 modrinth 生态回填）
 *   mcmod.info               -> FORGE (legacy 1.12-)
 * 全部缺失 -> UNKNOWN（ASM 启发式）
 *
 * v9.6 R2-9 UNKNOWN 统一兜底入口（backfillFromEcosystemDetector）：本链判 UNKNOWN
 * 时回灌 nexus.load.EcosystemDetector.detect（R1-11 产物，只读复用）——其 mods.toml
 * 容忍回退可救 Morph-1.16.5 真实损坏表头 "[ods]]"；仅 VERIFIED 非 UNKNOWN 结果回填，
 * CANDIDATE 一律保持 UNKNOWN（不臆造）。
 *
 * v9 T2-D 历史加载器（见 readHistoricalLoaders）：
 *   litemod.json             -> LITELOADER（verified）
 *   riftmod.json             -> RIFT（verified）；mcmod.info rift 标记 / rift/ 包（candidate）
 *   MANIFEST.MF TweakClass   -> MEDDLE（candidate，源码核实+黑名单）；meddle.json/.meddle/包（candidate）
 *   extension.toml          -> KAOLIN（candidate）
 *   fabric.mod.json 细分     -> CURSED_FABRIC / LEGACY_FABRIC / FISH_MOD_LOADER（readFabric 内细分）
 *
 * 识别不到元数据的 jar 也绝不抛异常（UNREADABLE 语义交由 kernel 判定）。
 */
public final class ModScanner {

    /** Modrinth 抓取清单提供的生态回填名（来自 data/round_XX.json 的 slots[].ecosystem）。 */
    private static String knownEcosystemOverride;

    private ModScanner() {
    }

    /** 抓取脚本已知生态时回填（用于 plugin.yml 无法区分 bukkit/spigot/paper 的场景）。 */
    public static void setEcosystemOverride(String eco) {
        knownEcosystemOverride = eco;
    }

    /** 元数据识别 + ASM 内省（完整 artifact 构建入口）。 */
    public static ModArtifact scanDeep(Path jar) {
        ModArtifact.Builder b = ModArtifact.builder(jar);
        try (JarFile jf = new JarFile(jar.toFile())) {
            // 多生态打包（fabric.mod.json + plugin.yml 并存）优先 Bukkit：
            // vanilla 宿主上 BukkitKernel 才能提供真实功能（Round 1 真实案例：Literally-Nothing）
            boolean hasBukkit = jf.getJarEntry("plugin.yml") != null
                    || jf.getJarEntry("paper-plugin.yml") != null;
            if (hasBukkit && readBukkit(jf, b)) {
                // Bukkit 元数据优先；继续读 fabric entrypoints 供内核路由
                JarEntry fmj = jf.getJarEntry("fabric.mod.json");
                if (fmj != null) {
                    JsonObject o = parseJsonObject(jf.getInputStream(fmj));
                    if (o != null) {
                        // R8-1（A 簇 11 槽/轮，无 entrypoint 族）：双生态分支此前
                        // 只读 "main" 键——entrypoints 解析面完善：main/client/server
                        // 三键 + mixins 声明全量并入（与 readFabric 主链同构，helper
                        // 复用），内核路由 / Guard.collect 冲突矩阵对双生态 jar 可见
                        // 完整元数据面。
                        applyFabricEntrypoints(obj(o, "entrypoints"), b);
                        applyFabricMixins(o.get("mixins"), b);
                    }
                }
            } else if (!readFabric(jf, b) && !readQuilt(jf, b) && !readForgeToml(jf, "META-INF/neoforge.mods.toml", b)
                    && !readForgeToml(jf, "META-INF/mods.toml", b) && !readBukkit(jf, b)
                    && !readHistoricalLoaders(jf, b) && !readLegacyForge(jf, b)) {
                // v9 T2-D：readHistoricalLoaders 置于 readLegacyForge 之前——
                // Rift 的 mcmod.info/rift 包候选路径必须先于 legacy Forge 的 mcmod.info 兜底
                b.source = "ASM heuristic (no ecosystem metadata)";
                b.ecosystem = resolveUnknown();
                // v9.6 R2-9：本链判 UNKNOWN 时回灌 EcosystemDetector 兜底（R1-11 容忍
                // 识别器——真实案例 Morph-1.16.5 mods.toml 损坏表头 "[ods]]" 使
                // MiniToml.firstTable("mods")=null 而本链弃读；EcosystemDetector 的
                // firstModsTableTolerant 回退 + ${file.jarVersion}→Implementation-Version
                // 回填可识别该形态）。仅 VERIFIED 非 UNKNOWN 结果回填；CANDIDATE 保持
                // UNKNOWN（不臆造）。
                if (b.ecosystem == Ecosystem.UNKNOWN) {
                    backfillFromEcosystemDetector(jar, b);
                }
            }
        } catch (Exception e) {
            b.ecosystem = Ecosystem.UNKNOWN;
            b.source = "unreadable: " + e;
            // v9.6 R2-9：主链异常未必真不可读（个别解析器抛出而 JarFile 本身完好），
            // 同走 UNKNOWN 统一兜底；兜底也失败时保留 unreadable 语义（内核按
            // classCount==0 + UNKNOWN 判 UNREADABLE，本分支不伪造生态）。
            backfillFromEcosystemDetector(jar, b);
        }
        JarIntrospector.Stats stats = JarIntrospector.introspect(jar);
        JarIntrospector.mergeInto(b, stats);
        // R9-4（C 簇 aeronautics 二阶）：bundled 内嵌 mod 依赖声明合并。外层壳
        // toml（lowcodefml）仅声明 neoforge/minecraft，真实跨 mod 依赖
        // （aeronautics→create 等）仅存内层 jar toml——不合并则 DependencyMount
        // 永不挂载 create 槽 jar，AeronauticsNeoForge 构造链 NCDFE
        // com/simibubi/create/*（chaos2 R01 实栈）。仅 Forge 系生态消费（Fabric
        // 无此链路）；单条解析失败不阻断（内嵌 jar 容错同 scanDeep 主链）。且仅当
        // 内嵌 toml 存在时介入——常规 mod（无下钻）零扰动。
        if (!stats.bundledModTomls.isEmpty()
                && (b.ecosystem == Ecosystem.FORGE || b.ecosystem == Ecosystem.NEOFORGE)) {
            collectBundledDependencies(stats.bundledModTomls, b);
        }
        return b.build();
    }

    private static Ecosystem resolveUnknown() {
        if (knownEcosystemOverride != null) {
            return Ecosystem.of(knownEcosystemOverride);
        }
        return Ecosystem.UNKNOWN;
    }

    /**
     * R9-4：bundled 内嵌 jar 的 mods.toml 依赖声明解析合并（字节由
     * JarIntrospector 下钻时捕获）。逐条容错：单个内嵌 toml 畸形仅跳过自身。
     * 表头双查：dependencies.<modId> 与 dependencies."<modId>"（真实语料两形态
     * 并存——内层 aeronautics toml 引号/非引号混用实证）；过滤器与 readForgeToml
     * 同一（minecraft→versionRange 不入依赖；forge/neoforge/java 剔除）。去重追加
     * （modDependencies 是 List，DependencyMount 逐项消费——重复项会重复挂载）。
     */
    private static void collectBundledDependencies(java.util.List<byte[]> bundledTomls,
            ModArtifact.Builder b) {
        for (byte[] tomlBytes : bundledTomls) {
            try {
                MiniToml toml = MiniToml.parse(new InputStreamReader(
                        new ByteArrayInputStream(tomlBytes), StandardCharsets.UTF_8));
                Map<String, String> mods = toml.firstTable("mods");
                if (mods == null) {
                    continue;
                }
                String modId = mods.getOrDefault("modId", "");
                if (modId.isEmpty()) {
                    continue;
                }
                collectDepTableInto(toml.tables("dependencies." + modId), b);
                collectDepTableInto(toml.tables("dependencies.\"" + modId + "\""), b);
            } catch (IOException | RuntimeException perToml) {
                // 单个内嵌 toml 损坏：跳过（不阻断其余内嵌 toml 与主链元数据）
            }
        }
    }

    /** R9-4：单个 dependencies 表实例的 modId 级依赖收集（过滤/去重与主链同口径）。 */
    private static void collectDepTableInto(List<Map<String, String>> depTables,
            ModArtifact.Builder b) {
        for (Map<String, String> dep : depTables) {
            String depMod = dep.get("modId");
            if (depMod != null && !depMod.isEmpty()
                    && !"minecraft".equals(depMod) && !"forge".equals(depMod)
                    && !"neoforge".equals(depMod) && !"java".equals(depMod)
                    && !b.modDependencies.contains(depMod)) {
                b.modDependencies.add(depMod);
            }
        }
    }

    /**
     * v9.6 R2-9 UNKNOWN 统一兜底入口：委托 nexus.load.EcosystemDetector.detect(Path)
     * 二次识别（R1-11 产物，本类只读复用，不改其行为）。回填规则：
     *   1. 仅 VERIFIED 且非 UNKNOWN 的 Detection 回填（ecosystem/source/modId/name/
     *      version/declaredMcVersions/versionRanges/entrypoints/client·server 入口/
     *      mixinConfigs/modDependencies，按 ModArtifact.Builder 既有字段通路）；
     *   2. CANDIDATE（net.rift 包前缀 / meddle / FML 包前缀 / fishmodloader 等待
     *      语料闭环分支）与 UNKNOWN 一律不回填，保持原 UNKNOWN 判定（不臆造）；
     *   3. 回灌成功后 source 带 " [EcosystemDetector backfill]" 尾标——DropInDetector
     *      以 !source.startsWith("ASM heuristic") 视为有真实元数据，与直读命中
     *      mods.toml 同语义（Morph 有真实 Forge 元数据，不应再进 drop-in 沙箱路径）；
     *      兜底失败则 source 保持 "ASM heuristic ..." / "unreadable: ..." 原值，
     *      drop-in 与 UNREADABLE 判定路径完全不变。
     */
    private static void backfillFromEcosystemDetector(Path jar, ModArtifact.Builder b) {
        EcosystemDetector.Detection d;
        try {
            d = EcosystemDetector.detect(jar);
        } catch (RuntimeException detectorFailure) {
            return; // detect 契约永不抛；双保险：兜底自身故障时保持 UNKNOWN
        }
        if (d == null || d.ecosystem == Ecosystem.UNKNOWN
                || d.confidence != EcosystemDetector.Confidence.VERIFIED) {
            return; // 置信度低/未识别：保持 UNKNOWN（不臆造）
        }
        b.ecosystem = d.ecosystem;
        b.source = d.source + " [EcosystemDetector backfill]";
        if (d.modId != null && !d.modId.isEmpty()) {
            b.modId = d.modId;
        }
        if (d.name != null && !d.name.isEmpty()) {
            b.name = d.name;
        }
        if (d.version != null && !d.version.isEmpty()) {
            b.version = d.version;
        }
        b.declaredMcVersions.addAll(d.declaredMcVersions);
        b.versionRanges.addAll(d.versionRanges);
        b.entrypoints.addAll(d.entrypoints);
        b.clientEntrypoints.addAll(d.clientEntrypoints);
        b.serverEntrypoints.addAll(d.serverEntrypoints);
        b.mixinConfigs.addAll(d.mixinConfigs);
        b.modDependencies.addAll(d.modDependencies);
    }

    // ---------- FABRIC ----------

    private static boolean readFabric(JarFile jf, ModArtifact.Builder b) throws IOException {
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
        // V9.4：无 depends 的 fabric.mod.json 仍需按版本约束细分 cursed/legacy/fish
        refineFabricFamily(b, depends, mc, b.modId);
        // R8-1：entrypoints 三键（main/client/server）与 mixins 声明解析收敛为
        // applyFabricEntrypoints / applyFabricMixins 单一实现（与上方双生态分支
        // 共用；语义与 v4 F7 / 热修复 #5 完全一致，行为不变）。
        applyFabricEntrypoints(obj(o, "entrypoints"), b);
        applyFabricMixins(o.get("mixins"), b);
        return true;
    }

    /**
     * R8-1：fabric.mod.json entrypoints 三键全解析（main/client/server），
     * readFabric 主链与 Bukkit 优先双生态分支的唯一实现。
     * <ul>
     *   <li>main → entrypoints 主列表（两端环境均探测）；</li>
     *   <li>server → entrypoints 主列表（服务端探测路径，热修复 #5 carpet 案例
     *       语义）+ serverEntrypoints 侧别账（v4 F7）；</li>
     *   <li>client → clientEntrypoints 侧别账（v4 F7，客户端环境才生效）；</li>
     *   <li>值形态：字符串 / 字符串数组 / 对象数组（取 value 字段，见
     *       {@link #stringList}——含 "adapter" 包装形态）。</li>
     * </ul>
     */
    private static void applyFabricEntrypoints(JsonObject entrypoints, ModArtifact.Builder b) {
        if (entrypoints == null) {
            return;
        }
        for (String ep : stringList(entrypoints.get("main"))) {
            b.entrypoints.add(ep);
        }
        for (String ep : stringList(entrypoints.get("server"))) {
            b.entrypoints.add(ep);
            b.serverEntrypoints.add(ep); // v4 F7：服务端侧入口单独记账
        }
        // v4 F7：client 入口独立记账（双端加载：客户端环境才生效）
        for (String ep : stringList(entrypoints.get("client"))) {
            b.clientEntrypoints.add(ep);
        }
    }

    /**
     * R8-1：fabric.mod.json mixins 声明解析——字符串与 {"config": ...} 对象双
     * 形态（真实语料：starlight 字符串形 / sodium 对象形），readFabric 主链与
     * 双生态分支共用。注：对象形可携带 "environment": "client"/"server" 键
     * （真实 Fabric Loader 侧别门），ModArtifact 暂无侧别账字段，此记录面留待
     * REQUESTS（当前全量入 mixinConfigs，与既有行为一致）。
     */
    private static void applyFabricMixins(JsonElement mixins, ModArtifact.Builder b) {
        if (mixins == null || !mixins.isJsonArray()) {
            return;
        }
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

    // ---------- QUILT ----------

    private static boolean readQuilt(JarFile jf, ModArtifact.Builder b) throws IOException {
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
        JsonElement mc = loader.get("minecraft");
        addVersionSpec(b, mc);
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
                b.clientEntrypoints.add(ep); // v4 F7
            }
            for (String ep : stringList(entrypoints.get("server"))) {
                b.serverEntrypoints.add(ep); // v4 F7
            }
        }
        return true;
    }

    // ---------- FORGE / NEOFORGE ----------

    private static boolean readForgeToml(JarFile jf, String entryName, ModArtifact.Builder b) throws IOException {
        JarEntry e = jf.getJarEntry(entryName);
        if (e == null) {
            return false;
        }
        MiniToml toml = MiniToml.parse(new InputStreamReader(jf.getInputStream(e), StandardCharsets.UTF_8));
        Map<String, String> mods = toml.firstTable("mods");
        if (mods == null) {
            return false;
        }
        b.ecosystem = entryName.contains("neoforge") ? Ecosystem.NEOFORGE : Ecosystem.FORGE;
        b.source = entryName;
        b.modId = mods.getOrDefault("modId", "");
        b.name = mods.getOrDefault("displayName", b.modId);
        // v9.6 R2-9："${file.jarVersion}" 按 FML 真实行为回填 MANIFEST
        // Implementation-Version（upload/Morph-1.16.5-10.2.1.jar 实测：字面量回填为
        // 10.2.1；与 EcosystemDetector.resolveJarVersion 同口径）
        b.version = resolveJarVersion(jf, mods.getOrDefault("version", ""));
        for (Map<String, String> dep : toml.tables("dependencies." + b.modId)) {
            String depMod = dep.get("modId");
            if ("minecraft".equals(depMod)) {
                String range = dep.get("versionRange");
                if (range != null && !range.isEmpty()) {
                    b.versionRanges.add(range);
                }
            } else if (depMod != null && !depMod.isEmpty()
                    && !"forge".equals(depMod) && !"neoforge".equals(depMod)
                    && !"java".equals(depMod)) {
                // v6 F5：同生态 mod 依赖（waystones->balm 家族 v5 16 轮真实 NCDFE 根因）
                b.modDependencies.add(depMod);
            }
        }
        return true;
    }

    /**
     * v9.6 R2-9："${file.jarVersion}" 字面量回填。FML 真实行为：mods.toml 的
     * version="${file.jarVersion}" 由 FML 以 MANIFEST 主属性 Implementation-Version
     * 代入（upload/Morph-1.16.5-10.2.1.jar 实测清单 Implementation-Version: 10.2.1）。
     * 清单缺失/不可读时保留字面量（不臆造）。与 EcosystemDetector.resolveJarVersion
     * 同口径（R1-11 产物，彼处 private 故此处行为级复刻）。
     */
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

    /** legacy Forge 1.7.10-1.12.2 的 mcmod.info（JSON 数组）。 */
    private static boolean readLegacyForge(JarFile jf, ModArtifact.Builder b) throws IOException {
        if (!readMcmodInfoInto(jf, b)) {
            return false;
        }
        b.ecosystem = resolveOverride(Ecosystem.FORGE);
        b.source = "mcmod.info";
        return true;
    }

    /**
     * mcmod.info 通用字段读取（不设定 ecosystem，由调用方决定归属：legacy Forge 或 Rift）。
     * mcmod.info 为 JSON 数组形态，字段 modid/name/version/mcversion。
     */
    private static boolean readMcmodInfoInto(JarFile jf, ModArtifact.Builder b) throws IOException {
        JarEntry e = jf.getJarEntry("mcmod.info");
        if (e == null) {
            return false;
        }
        try {
            JsonElement el = JsonParser.parseReader(new InputStreamReader(jf.getInputStream(e), StandardCharsets.UTF_8));
            JsonArray arr = el.isJsonArray() && el.getAsJsonArray().size() > 0 ? el.getAsJsonArray() : null;
            JsonObject o = arr != null && arr.get(0).isJsonObject() ? arr.get(0).getAsJsonObject() : null;
            if (o == null) {
                return false;
            }
            b.modId = str(o, "modid");
            b.name = str(o, "name", b.modId);
            b.version = str(o, "version");
            String mcVersion = str(o, "mcversion");
            if (mcVersion != null && !mcVersion.isEmpty()) {
                b.declaredMcVersions.add(mcVersion);
            }
            return true;
        } catch (RuntimeException malformed) {
            return false;
        }
    }

    // ---------- BUKKIT 系 ----------

    private static boolean readBukkit(JarFile jf, ModArtifact.Builder b) throws IOException {
        JarEntry e = jf.getJarEntry("plugin.yml");
        if (e == null) {
            e = jf.getJarEntry("paper-plugin.yml");
        }
        if (e == null) {
            return false;
        }
        MiniYaml yml = MiniYaml.parse(new InputStreamReader(jf.getInputStream(e), StandardCharsets.UTF_8));
        // v9 T3-H：标量过 sanitizeBukkitScalar（JSON 形态 paper-plugin.yml 的引号/
        // 行尾逗号残留，见方法注释；普通 YAML 标量为无操作）
        String main = sanitizeBukkitScalar(yml.get("main"));
        if (main == null || main.isEmpty()) {
            return false;
        }
        b.ecosystem = resolveOverride(Ecosystem.BUKKIT);
        b.source = e.getName().equals("paper-plugin.yml") ? "paper-plugin.yml" : "plugin.yml";
        String name = sanitizeBukkitScalar(yml.get("name", jarNameFallback(b)));
        b.modId = name == null || name.isEmpty() ? jarNameFallback(b) : name;
        b.name = b.modId;
        String version = sanitizeBukkitScalar(yml.get("version", ""));
        b.version = version == null ? "" : version;
        b.entrypoints.add(main);
        String api = sanitizeBukkitScalar(yml.get("api-version"));
        if (api != null && !api.isEmpty()) {
            b.declaredMcVersions.add(api);
        }
        return true;
    }

    /**
     * v9 T3-H：Bukkit 系元数据标量净化（真实语料：armor-stand-arms-v2.7.3-paper /
     * mob-heads-v5.5.1-paper / no-enderman-grief-v3.1.2-paper 三件 dpshim 桥的
     * paper-plugin.yml 为 JSON 形态——YAML 是 JSON 超集，MiniYaml 能解析出键值，
     * 但引号外残留的 JSON 行尾逗号会卡住 unquote，使标量带引号+逗号残留：
     * "main": "dev.jodek.dpshim.PackPlugin", 的值为 \"dev.jodek.dpshim.PackPlugin\",
     * ——污染 modId/entrypoints（运行时 CNFE 风险）。仅对这一确切残留形态
     * （\"x\",）手术式剥离；普通 YAML 标量（含尾部带逗号的引号内文本）不受影响。
     */
    private static String sanitizeBukkitScalar(String v) {
        if (v == null) {
            return null;
        }
        String s = v.trim();
        // JSON 残留形态：整体以 " 开头、以 ", 结尾（如 "dev.jodek.dpshim.PackPlugin",）
        if (s.length() >= 3 && s.startsWith("\"") && s.endsWith("\",")) {
            return s.substring(1, s.length() - 2);
        }
        return s;
    }

    private static Ecosystem resolveOverride(Ecosystem fallback) {
        if (knownEcosystemOverride != null) {
            Ecosystem e = Ecosystem.of(knownEcosystemOverride);
            if (e != Ecosystem.UNKNOWN) {
                return e;
            }
        }
        return fallback;
    }

    private static String jarNameFallback(ModArtifact.Builder b) {
        String fn = b.file == null ? "" : b.file.getFileName().toString();
        int dot = fn.lastIndexOf('.');
        return dot > 0 ? fn.substring(0, dot).toLowerCase(Locale.ROOT) : fn.toLowerCase(Locale.ROOT);
    }

    // ---------- v9 T2-D：历史/小众加载器 ----------

    /**
     * 历史加载器识别入口（LITELOADER / RIFT / MEDDLE / FISH_MOD_LOADER / KAOLIN
     * + CURSED_FABRIC / LEGACY_FABRIC 的 fabric 家族细分）。
     * 输入/返回风格与 readFabric/readForgeToml 一致：JarFile + Builder，返回是否命中。
     *
     * 置信度总表（verified=格式确定 / candidate=待真实语料闭环）：
     *   LITELOADER     litemod.json                                verified
     *   RIFT           riftmod.json                               verified
     *                  mcmod.info rift 标记 / rift/ 顶层包        candidate
     *   MEDDLE         MANIFEST.MF TweakClass/TransformerClass    candidate（源码核实+黑名单）
     *                  meddle.json / .meddle / meddle/ 包         candidate
     *   KAOLIN         extension.toml                             candidate
     *   CURSED_FABRIC  depends 键 cursed-* / legacy-api-base / minecraft 含 beta     candidate（键与版本形态已源码/语料核实）
     *   LEGACY_FABRIC  depends 键 legacy-fabric* / id legacy-fabric(-api) / mc 约束 ≤1.12.2 candidate（键已源码核实；id/上界已 R3-11 真实语料实证）
     *   FISH_MOD_LOADER depends 键 fishmodloader                  candidate（键已源码核实；现役 fml.mod.json 形态归 EcosystemDetector）
     *
     * fabric 家族（cursed/legacy/fish）复用 readFabric 完整解析后细分——仅当细分命中
     * （ecosystem 被 refine 为历史子类型）才返回 true；现代 FABRIC 原样返回 false，
     * scanDeep 主链语义不变（此时 Builder 可能已被 readFabric 写入 FABRIC 元数据，
     * 供独立调用方回退使用）。
     */
    public static boolean readHistoricalLoaders(JarFile jf, ModArtifact.Builder b) throws IOException {
        if (readFabric(jf, b)) {
            return b.ecosystem != Ecosystem.FABRIC;
        }
        return readLiteLoader(jf, b)
                || readRift(jf, b)
                || readMeddle(jf, b)
                || readKaolin(jf, b);
    }

    /**
     * v9 T2-D：fabric 家族历史细分（CURSED_FABRIC / LEGACY_FABRIC / FISH_MOD_LOADER）。
     * 仅当细分命中时改写 b.ecosystem；置信度分级如下：
     *   1. depends 键精确匹配（连字符归一化后 equals，不用 contains——
     *      两个 fork 的 API 模块均以 legacy- 前缀命名，如 Cursed Legacy 的
     *      legacy-attached-data/legacy-commands，contains 会交叉误伤）：
     *      legacy-fabric / legacy-fabric-api    Legacy Fabric 官方 API modid（源码核实）
     *      legacy-api-base                      Cursed Legacy API 基座模块（v9.6 R3-11
     *                                           新增：16 份真实 manifest 实证；与
     *                                           Legacy Fabric 的 legacy-fabric-api-base
     *                                           归一化后不碰撞）
     *      cursed-fabric-loader / cursed-*      Cursed Legacy loader modid（源码核实）
     *      fishmodloader                       FishModLoader Constants.MOD_ID（源码核实）
     *   2. id 精确匹配（v9.6 R3-11 新增，真实语料实证）：id 归一化 equals
     *      legacy-fabric-api / legacy-fabric —— 官方 API 聚合 jar 自描述（真实构建
     *      legacy-fabric-api-1.25.0.jar 外层 id=legacy-fabric-api，其 depends 仅
     *      fabricloader+osl、无 minecraft 键，键/版本探针均不可达）。
     *   3. minecraft 版本约束（candidate）：上界/精确值为 Cursed 尾段形态
     *      （"1.0.0-beta.7.3"，beta 尾段两段式 = Beta 1.7.3；Cursed Legacy 语料
     *      形态）或 b1./a1./c0. 前缀（fabric semver 旧版编码）-> CURSED_FABRIC；
     *      预发布下界（">=1.19-beta.1"，现代 fabric semver，PlaceholderAPI
     *      2.1.4+1.20.1 语料实证）与单段 beta 尾（"1.19-beta.1"）一律不细分；
     *      精确/上界正式版号 ≤1.12.2（任务保守线；Legacy Fabric 真实上界 1.13.2，
     *      1.13.x 精确约束暂不细分，待语料闭环）-> LEGACY_FABRIC。仅比较以数字
     *      开头的正式版号（"24w06a" 快照码 / "*" 通配一律跳过）；组合区间
     *      ">=1.3 <=1.13.2"（Legacy Fabric 真实形态，R3-11 真实 jar 实证）取其中
     *      <=/< 上界 token 参与比较；单独下界（">=x"）不构成信号（保守）。
     */
    private static void refineFabricFamily(ModArtifact.Builder b, JsonObject depends, JsonElement mc, String modId) {
        if (depends != null) {
            if (hasDependsKey(depends, "legacy-fabric", "legacy-fabric-api")) {
                b.ecosystem = Ecosystem.LEGACY_FABRIC;
                return;
            }
            if (hasDependsKey(depends, "legacy-api-base")) {
                b.ecosystem = Ecosystem.CURSED_FABRIC;
                return;
            }
            if (hasDependsKey(depends, "cursed-fabric-loader", "cursed-fabric", "cursedlegacy", "cursed-legacy")) {
                b.ecosystem = Ecosystem.CURSED_FABRIC;
                return;
            }
            if (hasDependsKey(depends, "fishmodloader", "fish-mod-loader")) {
                b.ecosystem = Ecosystem.FISH_MOD_LOADER;
                return;
            }
        }
        String normId = modId == null ? "" : modId.toLowerCase(Locale.ROOT).replace("-", "").replace("_", "");
        if (normId.equals("legacyfabricapi") || normId.equals("legacyfabric")) {
            b.ecosystem = Ecosystem.LEGACY_FABRIC;
            return;
        }
        for (String spec : flattenVersionSpecs(mc)) {
            // v9 T3-H（真实语料误报修复）：beta/b1. 判定仅对上界/精确值生效。
            // 现代预发布下界 ">=1.19-beta.1"（PlaceholderAPI 2.1.4+1.20.1 语料实证，
            // 现代 Fabric mod 被 contains("beta") 误细分 CURSED）不再构成信号——
            // Cursed Legacy 的真实形态是精确/上界 "1.0.0-beta.7.3"（beta 尾段两段式
            // = Beta 1.7.3）；现代 fabric semver 预发布为 "1.19-beta.1"（beta 尾段
            // 单段），以尾段段数区分，与下方上界比较同一保守口径。
            String u = upperBoundOf(spec);
            if (u == null) {
                continue;
            }
            String s = u.trim().toLowerCase(Locale.ROOT);
            if (CURSED_BETA_TAIL.matcher(s).find()
                    || s.startsWith("b1.") || s.startsWith("a1.") || s.startsWith("c0.")) {
                b.ecosystem = Ecosystem.CURSED_FABRIC;
                return;
            }
        }
        for (String spec : flattenVersionSpecs(mc)) {
            String upper = upperBoundOf(spec);
            // 仅对形如 "1.12.2" / "1.12.x" 的正式版号应用上界比较（"24w06a" 快照码 /
            // "*" 通配等无法数值比较的规格一律跳过，避免误细分）
            if (upper != null && upper.matches("\\d+(\\.\\d+)*(\\.x)?") && compareMcLoose(upper, "1.13.2") <= 0) {
                b.ecosystem = Ecosystem.LEGACY_FABRIC;
                return;
            }
        }
    }

    /** Cursed Legacy 版本尾段形态："-beta.7.3"（两段式 beta 尾 = Beta 1.7.3）。
     *  单段尾 "-beta.1" 为现代 MC 预发布（fabric semver 1.19-beta.1），不匹配。 */
    private static final java.util.regex.Pattern CURSED_BETA_TAIL =
            java.util.regex.Pattern.compile("-beta\\.\\d+\\.\\d+");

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

    /**
     * LITELOADER。置信度：verified（格式确定）——jar 根 litemod.json 为 LiteLoader
     * 官方 metadata 格式，字段 name/mcversion/version/revision/author/description
     * （官方 Metadata 文档线 + 真实教程语料核实；LiteLoader 分发惯例 .litemod 扩展名，
     * 结构为 zip，jar 扫描同根文件）。litemod.json 无 id 字段，以 name 充当 modId。
     */
    private static boolean readLiteLoader(JarFile jf, ModArtifact.Builder b) throws IOException {
        JarEntry e = jf.getJarEntry("litemod.json");
        if (e == null) {
            return false;
        }
        JsonObject o = parseJsonObject(jf.getInputStream(e));
        if (o == null) {
            return false;
        }
        b.ecosystem = Ecosystem.LITELOADER;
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

    /**
     * RIFT。置信度分级：
     *   1. jar 根 riftmod.json —— verified（格式确定）：DimensionalDevelopment/Rift
     *      RiftLoader.java 源码原句 "jars containing a 'riftmod.json' at their root"，
     *      字段 id/name/authors/listeners（ModInfo.java 核实；listeners 为
     *      字符串或 {"class": "..."} 形态）。
     *   2. mcmod.info 含 rift 标记 —— candidate（待语料闭环；任务假设路径，
     *      保守判定：仅 rift 专属键（键名含 rift）或 modid 恰为 rift，避免
     *      "Dimensional Rift" 类名称误报）。
     *   3. rift/ 顶层包 —— candidate（待语料闭环；任务假设路径）。
     */
    private static boolean readRift(JarFile jf, ModArtifact.Builder b) throws IOException {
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
        if (mcmodInfoHasRiftMarker(jf) && readMcmodInfoInto(jf, b)) {
            b.ecosystem = Ecosystem.RIFT;
            b.source = "mcmod.info (rift marker) [candidate]";
            return true;
        }
        if (hasTopLevelDir(jf, "rift/")) {
            b.ecosystem = Ecosystem.RIFT;
            b.source = "rift/ package [candidate]";
            b.modId = jarNameFallback(b);
            b.name = b.modId;
            return true;
        }
        return false;
    }

    /** mcmod.info 的 rift 标记判定（candidate）：键名含 rift 或 modid 恰为 rift。 */
    private static boolean mcmodInfoHasRiftMarker(JarFile jf) throws IOException {
        JarEntry e = jf.getJarEntry("mcmod.info");
        if (e == null) {
            return false;
        }
        try {
            JsonElement el = JsonParser.parseReader(new InputStreamReader(jf.getInputStream(e), StandardCharsets.UTF_8));
            List<JsonObject> objs = new ArrayList<>();
            if (el.isJsonArray()) {
                for (JsonElement x : el.getAsJsonArray()) {
                    if (x.isJsonObject()) {
                        objs.add(x.getAsJsonObject());
                    }
                }
            } else if (el.isJsonObject()) {
                objs.add(el.getAsJsonObject());
            }
            for (JsonObject o : objs) {
                for (String key : o.keySet()) {
                    if (key.toLowerCase(Locale.ROOT).contains("rift")) {
                        return true;
                    }
                }
                if ("rift".equalsIgnoreCase(str(o, "modid"))) {
                    return true;
                }
            }
        } catch (RuntimeException malformed) {
            return false;
        }
        return false;
    }

    /**
     * MEDDLE。置信度分级：
     *   1. MANIFEST.MF 主属性 TweakClass / TransformerClass —— 源码核实
     *      （FyberOptic/Meddle Meddle.java:151/181 attr.getValue("TweakClass")/
     *      ("TransformerClass")；Meddle 为 launchwrapper TweakClass 直通加载器，
     *      mod jar 以清单属性声明 tweak/transformer 类，MeddleMod 注解携带
     *      id/name/author/version）。仍标 candidate：OptiFine 等第三方 tweak jar
     *      同用该清单属性，已按已知非 Meddle tweaker 前缀黑名单排除，残余误报
     *      待语料闭环。
     *   2. meddle.json / .meddle 标记 / meddle/ 顶层包 —— candidate
     *      （任务假设路径，未见真实语料佐证）。
     */
    private static boolean readMeddle(JarFile jf, ModArtifact.Builder b) throws IOException {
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
                b.source = "MANIFEST.MF " + attrName + " [candidate]";
                b.modId = jarNameFallback(b);
                b.name = b.modId;
                // V9.4：tweak/transformer 类是 Meddle 唯一入口信号，必须进入入口表
                b.entrypoints.add(cls);
                return true;
            }
        }
        JarEntry meddleJson = jf.getJarEntry("meddle.json");
        if (meddleJson != null) {
            b.ecosystem = Ecosystem.MEDDLE;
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
            b.source = ".meddle / meddle package marker [candidate]";
            b.modId = jarNameFallback(b);
            b.name = b.modId;
            return true;
        }
        return false;
    }

    /** 已知非 Meddle 的 launchwrapper tweaker 前缀黑名单（candidate 路径误报排除）。 */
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

    /**
     * KAOLIN。置信度：candidate（待语料闭环）——extension.toml 文件本身 verified
     * 真实存在（kaolinmc.com/docs "Create your extension.toml ... in the root
     * directory of your project"），但 jar 内打包位置（此处假定根目录）与字段
     * schema 未见语料：仅按存在性识别 + MiniToml 宽容尽力读取 id/name/version
     * （根表与 [extension] 表都尝试）。
     */
    private static boolean readKaolin(JarFile jf, ModArtifact.Builder b) throws IOException {
        JarEntry e = jf.getJarEntry("extension.toml");
        if (e == null) {
            return false;
        }
        b.ecosystem = Ecosystem.KAOLIN;
        b.source = "extension.toml [candidate]";
        Map<String, String> meta = null;
        try {
            MiniToml toml = MiniToml.parse(new InputStreamReader(jf.getInputStream(e), StandardCharsets.UTF_8));
            meta = toml.firstTable("extension");
            if (meta == null || meta.isEmpty()) {
                meta = toml.root;
            }
        } catch (RuntimeException malformed) {
            meta = null;
        }
        if (meta != null) {
            String id = meta.getOrDefault("id", meta.get("name"));
            b.modId = id != null && !id.isEmpty() ? id : jarNameFallback(b);
            b.name = meta.getOrDefault("name", b.modId);
            b.version = meta.getOrDefault("version", "");
        } else {
            b.modId = jarNameFallback(b);
            b.name = b.modId;
        }
        return true;
    }

    /** 枚举 jar 条目判定顶层包目录（如 "rift/"、"meddle/"）是否存在（candidate 识别路径用）。 */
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

    // ---------- JSON helpers ----------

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

    /** fabric.mod.json 的版本规格：字符串、字符串数组、或 {"compatible": ">=x"} 形态。 */
    private static void addVersionSpec(ModArtifact.Builder b, JsonElement e) {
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

    /**
     * fabric/quilt depends.minecraft 单条规格的粗分类（SA-3.7 加固）：
     *   区间形态（"&gt;=1.20"/"&lt;1.21"/"[1.20,)"/"(,1.21]"/"~1.20"/"^1.20"/"=1.20"）
     *   一律入 versionRanges——旧实现仅识别 &gt;/&lt; 前缀，"[1.20,)" 被误入
     *   declaredMcVersions 后 {@link ModArtifact#supports} 的精确/.x 匹配永不命中
     *   （fabric 宿主委托路径"过严"误判的一处根因：兼容区间内的 mod 被判不支持）；
     *   通配 "1.20.*"/"1.20.X" 归一化为 "1.20.x" 入 declaredMcVersions（语义等价，
     *   旧 matchesVersion 仅识别 .x 尾——"1.20.*" 此前永不匹配）；
     *   其余（精确 "1.20.4"/"1.20.x"）仍入 declaredMcVersions（原行为不变）；
     *   "*"/空 = fabric "任意版本"语义，不入任何列表（此前 "*" 入 declaredMcVersions
     *   却永不匹配，等价于噪音）。
     * 语义判定（含 &gt;=/&lt; 合取、~/^、Bukkit api-version 下界）以
     * {@link #checkVersionGate} 为权威入口；本分类只保证既有 supports()/展示链
     * 对 bracket 形态不再误判。
     */
    private static void addOneVersionSpec(ModArtifact.Builder b, String spec) {
        if (spec == null || spec.isEmpty()) {
            return;
        }
        String s = spec.trim();
        if (s.isEmpty() || "*".equals(s)) {
            return;
        }
        char first = s.charAt(0);
        if (first == '[' || first == '(') {
            b.versionRanges.add(s);
            return;
        }
        if (s.startsWith(">=") || s.startsWith("<=") || s.startsWith(">")
                || s.startsWith("<") || s.startsWith("=") || s.startsWith("~") || s.startsWith("^")) {
            b.versionRanges.add(s);
            return;
        }
        if (WILDCARD_VERSION.matcher(s).matches()) {
            b.declaredMcVersions.add(s.substring(0, s.length() - 1) + "x");
            return;
        }
        b.declaredMcVersions.add(s);
    }

    /** 通配版本形态：1.20.x / 1.20.X / 1.20.* / 1.x（尾段为通配符，其余段纯数字）。 */
    private static final java.util.regex.Pattern WILDCARD_VERSION =
            java.util.regex.Pattern.compile("\\d+(?:\\.\\d+)*\\.[xX*]");

    // ---------- SA-3.7：MC 版本门禁（版本区间语义解析 + 宿主兼容判定） ----------

    /**
     * SA-3.7 版本门禁判定（探测前置守卫，{@link #checkVersionGate} 的返回值）。
     * 语义：宿主版本落在声明区间内 → COMPATIBLE；全部声明规格可解析且宿主均在
     * 区间外 → INCOMPATIBLE_VERSION（此类失败是测试配额/装错版本，不是加载器缺陷——
     * 调用方应跳过探测避免无谓崩溃，并以 [VERSION-GATE] 证据行留痕）；未声明任何
     * MC 版本约束 → UNDECLARED（不门禁，交由原探测路径）；声明规格或宿主版本无法
     * 解析（未知区间语法/快照码/family 标签）→ UNPARSEABLE（保守放行 + WARN，
     * 绝不因解析器能力不足误杀 mod）。
     */
    public enum VersionGate {
        /** 宿主版本落在声明区间/精确值内（Bukkit 系 api-version 为下界：宿主 ≥ 声明即兼容）。 */
        COMPATIBLE,
        /** 全部声明规格可解析且宿主版本均在区间外——不进探测（跨大版本硬装崩溃的事前拦截）。 */
        INCOMPATIBLE_VERSION,
        /** 元数据未声明任何 MC 版本约束：不门禁（原探测路径不变）。 */
        UNDECLARED,
        /** 声明规格或宿主版本无法解析：保守放行（WARN 留痕，不臆断）。 */
        UNPARSEABLE
    }

    /** 已留痕的 (artifact, host) 组合：同一工件多轮/多路径重复调用只落一行证据。 */
    private static final java.util.Set<String> GATE_LOGGED =
            java.util.concurrent.ConcurrentHashMap.newKeySet();

    /**
     * SA-3.7：单个工件对指定宿主 MC 版本的门禁判定（纯 JVM、无副作用除日志）。
     * <ul>
     *   <li>声明来源：fabric/quilt depends.minecraft（{@link #addOneVersionSpec} 分类后的
     *       declaredMcVersions + versionRanges）、Forge/NeoForge mods.toml minecraft
     *       versionRange（versionRanges）、mcmod.info/litemod/meddle mcversion
     *       （declaredMcVersions，精确语义）、plugin.yml api-version（declaredMcVersions，
     *       <b>下界语义</b>：Bukkit 真实行为是"插件要求至少该 API 版本"，新宿主向后兼容）。</li>
     *   <li>区间语法（fabric semver + Forge maven 双方言）：精确 "1.20.4"、通配
     *       "1.20.x"/"1.20.*"、bracket "[1.20,1.21)"/"[1.20,)"/"(,1.21]"/"[1.16.5]"、
     *       操作符 "&gt;=1.20"/"&lt;1.21"/"&gt;x"/"&lt;=x"/"=x"、空格合取 "&gt;=1.20 &lt;1.21"（AND）、
     *       tilde "~1.20"（=&gt;=1.20 &lt;1.21）、caret "^1.20"（=&gt;=1.20 &lt;2.0）、"*"（任意）。</li>
     *   <li>比较语义：点分段数值比较，缺失尾段按 0 补齐（1.20 == 1.20.0，且 pre/rc
     *       预发布段按 -1 自然小于正式版——"1.21-pre1" &lt; "1.21" 与 semver 一致）；
     *       "+build" 元数据剥离；快照码（24w06a）/family 标签（1.16-family）不可精确
     *       比较一律视为解析失败。</li>
     *   <li>多规格 OR：声明列表任一命中即 COMPATIBLE；存在不可解析规格时不判
     *       INCOMPATIBLE（不可解析分支可能恰好覆盖宿主，保守放行）。</li>
     *   <li>证据行：INCOMPATIBLE → NexusLogger.result（[VERSION-GATE] ... 可 grep）；
     *       UNPARSEABLE → warn；COMPATIBLE/UNDECLARED → info。</li>
     * </ul>
     * 建议调用点：NexusKernel.runProbes 的 quarantined 循环在 buildLoader 之前判定，
     * INCOMPATIBLE_VERSION 直接落报告并 continue（不进探测）。
     */
    public static VersionGate checkVersionGate(ModArtifact a, String hostVersion) {
        if (a == null) {
            return VersionGate.UNDECLARED;
        }
        String host = normalizeHostVersion(hostVersion);
        if (host == null) {
            gateLog(a, String.valueOf(hostVersion), VersionGate.UNPARSEABLE,
                    "host version not comparable, conservative pass");
            return VersionGate.UNPARSEABLE;
        }
        if (a.declaredMcVersions.isEmpty() && a.versionRanges.isEmpty()) {
            gateLog(a, host, VersionGate.UNDECLARED, "no MC version constraint declared");
            return VersionGate.UNDECLARED;
        }
        boolean lowerBound = a.ecosystem != null && a.ecosystem.isBukkitLike();
        boolean anyParsed = false;
        boolean anyMatched = false;
        java.util.List<String> unparsed = new ArrayList<>();
        for (String spec : a.declaredMcVersions) {
            Boolean r = lowerBound ? evalLowerBound(spec, host) : evalSpec(spec, host);
            if (r == null) {
                unparsed.add(spec);
            } else {
                anyParsed = true;
                anyMatched |= r;
            }
        }
        for (String spec : a.versionRanges) {
            Boolean r = evalSpec(spec, host);
            if (r == null) {
                unparsed.add(spec);
            } else {
                anyParsed = true;
                anyMatched |= r;
            }
        }
        if (anyMatched) {
            gateLog(a, host, VersionGate.COMPATIBLE, "host within declared MC constraint");
            return VersionGate.COMPATIBLE;
        }
        if (anyParsed && unparsed.isEmpty()) {
            gateLog(a, host, VersionGate.INCOMPATIBLE_VERSION,
                    "host outside every declared constraint; probe skipped (version quota issue, not a loader defect)");
            return VersionGate.INCOMPATIBLE_VERSION;
        }
        gateLog(a, host, VersionGate.UNPARSEABLE,
                "unparsed spec(s) " + unparsed + ", conservative pass");
        return VersionGate.UNPARSEABLE;
    }

    /** Bukkit api-version 下界语义：宿主 ≥ 声明即兼容（新宿主向后兼容旧 API 插件）。 */
    private static Boolean evalLowerBound(String spec, String host) {
        Integer c = cmpVer(host, spec);
        return c == null ? null : c >= 0;
    }

    /** 规格串内的版本形态 token（供 {@link #crossesMinorVersion} 取各声明分支的次版本段）。 */
    private static final java.util.regex.Pattern VERSION_TOKEN =
            java.util.regex.Pattern.compile("\\d+(?:\\.\\d+)*");

    /**
     * SA-3.7 策略辅助：INCOMPATIBLE_VERSION 判定是否跨"次版本"（MC 主版本恒为 1，
     * 真正的大版本边界是第二段：1.16.x → 1.20.x）。声明规格中任一版本 token 的次版本段
     * 与宿主相同 → false（如 "[1.20,1.20.1]" 装到 1.20.4：作者上界保守，翻译引擎大概率
     * 可桥接，调用方可选择仍探测）；全部 token 均不同次版本 → true（如 1.16.5 装到
     * 1.20.4：跨大版本硬装崩溃，建议跳过探测）。宿主/声明不可比较时返回 false（保守）。
     * 仅在 {@link #checkVersionGate} 判 INCOMPATIBLE_VERSION 后调用才有意义。
     */
    public static boolean crossesMinorVersion(ModArtifact a, String hostVersion) {
        if (a == null) {
            return false;
        }
        String host = normalizeHostVersion(hostVersion);
        String[] hs = splitComparable(host);
        if (hs == null || hs.length < 2) {
            return false;
        }
        int hostMinor = looseVal(hs[1]);
        boolean anyToken = false;
        for (String spec : concatSpecs(a)) {
            java.util.regex.Matcher m = VERSION_TOKEN.matcher(spec);
            while (m.find()) {
                String[] segs = splitComparable(m.group());
                if (segs == null || segs.length < 2) {
                    return false; // 无法定位次版本段：保守视为不跨（交给调用方原策略）
                }
                if (looseVal(segs[1]) == hostMinor) {
                    return false;
                }
                anyToken = true;
            }
        }
        return anyToken;
    }

    private static List<String> concatSpecs(ModArtifact a) {
        List<String> out = new ArrayList<>(a.declaredMcVersions);
        out.addAll(a.versionRanges);
        return out;
    }

    /**
     * 单条版本规格对宿主的判定；返回 null = 该规格不可解析（调用方保守放行）。
     * 调用方保证 host 已通过 {@link #normalizeHostVersion}（可比较形态）。
     */
    private static Boolean evalSpec(String spec, String host) {
        if (spec == null) {
            return null;
        }
        String s = spec.trim();
        if (s.isEmpty() || "*".equals(s) || "x".equalsIgnoreCase(s)) {
            return Boolean.TRUE; // fabric "*"/空 = 任意版本
        }
        char first = s.charAt(0);
        if (first == '[' || first == '(') {
            return evalBracket(s, host);
        }
        return evalTokens(s, host);
    }

    /** bracket 区间：[a,b] / [a,b) / (a,b] / [a,) / (,b] / [a]（单版本 = 精确）。 */
    private static Boolean evalBracket(String s, String host) {
        char open = s.charAt(0);
        char close = s.charAt(s.length() - 1);
        if ((open != '[' && open != '(') || (close != ']' && close != ')')) {
            return null;
        }
        boolean incLow = open == '[';
        boolean incHigh = close == ']';
        String body = s.substring(1, s.length() - 1).trim();
        int comma = body.indexOf(',');
        String low;
        String high;
        if (comma < 0) {
            low = body; // "[1.16.5]"：单版本 bracket = 精确
            high = body;
        } else {
            low = body.substring(0, comma).trim();
            high = body.substring(comma + 1).trim();
        }
        if (low.isEmpty() && high.isEmpty()) {
            return null;
        }
        Boolean lowOk = low.isEmpty() ? Boolean.TRUE : boundSatisfied(cmpVer(host, low), incLow, true);
        Boolean highOk = high.isEmpty() ? Boolean.TRUE : boundSatisfied(cmpVer(host, high), incHigh, false);
        if (lowOk == null || highOk == null) {
            return null;
        }
        return lowOk && highOk;
    }

    private static Boolean boundSatisfied(Integer cmp, boolean inclusive, boolean lower) {
        if (cmp == null) {
            return null;
        }
        if (lower) {
            return inclusive ? cmp >= 0 : cmp > 0;
        }
        return inclusive ? cmp <= 0 : cmp < 0;
    }

    /** 空格分隔的合取链（fabric semver AND 语义）：">=1.20 <1.21"；任一 token 不可解析 → 整条不可解析。 */
    private static Boolean evalTokens(String s, String host) {
        boolean any = false;
        for (String token : s.split("\\s+")) {
            if (token.isEmpty()) {
                continue;
            }
            Boolean r = evalToken(token, host);
            if (r == null) {
                return null;
            }
            if (!r) {
                return Boolean.FALSE; // AND 短路
            }
            any = true;
        }
        return any ? Boolean.TRUE : null;
    }

    /** 单 token：操作符（&gt;= &lt;= &gt; &lt; = ~ ^）+ 版本，或裸精确/通配版本。 */
    private static Boolean evalToken(String token, String host) {
        String op = "";
        String v = token;
        if (token.startsWith(">=")) {
            op = ">=";
            v = token.substring(2);
        } else if (token.startsWith("<=")) {
            op = "<=";
            v = token.substring(2);
        } else if (token.startsWith(">")) {
            op = ">";
            v = token.substring(1);
        } else if (token.startsWith("<")) {
            op = "<";
            v = token.substring(1);
        } else if (token.startsWith("=")) {
            op = "=";
            v = token.substring(1);
        } else if (token.startsWith("~")) {
            op = "~";
            v = token.substring(1);
        } else if (token.startsWith("^")) {
            op = "^";
            v = token.substring(1);
        }
        String t = v.trim();
        if (t.isEmpty()) {
            return null;
        }
        if ("*".equals(t) || "x".equalsIgnoreCase(t) || WILDCARD_VERSION.matcher(t).matches()) {
            return evalWildcard(t, host);
        }
        if ("~".equals(op)) {
            return evalTilde(t, host);
        }
        if ("^".equals(op)) {
            return evalCaret(t, host);
        }
        Integer c = cmpVer(host, t);
        if (c == null) {
            return null;
        }
        switch (op) {
            case ">=":
                return c >= 0;
            case "<=":
                return c <= 0;
            case ">":
                return c > 0;
            case "<":
                return c < 0;
            case "=":
                return c == 0;
            default:
                return c == 0; // 裸精确版本
        }
    }

    /** 通配 "1.20.x"：宿主前缀段与声明前缀段逐段数值相等（缺失段按 0，故宿主 "1.20" 也命中）。 */
    private static Boolean evalWildcard(String v, String host) {
        String prefix = v.substring(0, v.length() - 1);
        if (prefix.endsWith(".")) {
            prefix = prefix.substring(0, prefix.length() - 1);
        }
        if (prefix.isEmpty()) {
            return Boolean.TRUE; // "*" 单独 = 任意版本
        }
        String[] ps = splitComparable(prefix);
        String[] hs = splitComparable(host);
        if (ps == null || hs == null) {
            return null;
        }
        for (int i = 0; i < ps.length; i++) {
            int h = i < hs.length ? looseVal(hs[i]) : 0;
            if (h != looseVal(ps[i])) {
                return Boolean.FALSE;
            }
        }
        return Boolean.TRUE;
    }

    /** tilde（semver）："~1.20" = &gt;=1.20 &lt;1.21；"~1.20.1" = &gt;=1.20.1 &lt;1.21.0。 */
    private static Boolean evalTilde(String v, String host) {
        String[] segs = splitComparable(v);
        if (segs == null) {
            return null;
        }
        Boolean r = halfOpenRange(host, v, bumpSegment(segs, segs.length >= 2 ? 1 : 0));
        return r;
    }

    /** caret（semver）："^1.20" = &gt;=1.20 &lt;2.0（MC 版本主版本恒为 1，等价于锁定主版本）。 */
    private static Boolean evalCaret(String v, String host) {
        String[] segs = splitComparable(v);
        if (segs == null) {
            return null;
        }
        return halfOpenRange(host, v, bumpSegment(segs, 0));
    }

    /** [low, high) 半开区间判定（tilde/caret 共用）；任一界不可比较返回 null。 */
    private static Boolean halfOpenRange(String host, String low, String high) {
        Integer cl = cmpVer(host, low);
        Integer ch = cmpVer(host, high);
        if (cl == null || ch == null) {
            return null;
        }
        return cl >= 0 && ch < 0;
    }

    /** 段递增：bump idx 段 +1，其后各段归零（"1.20"+idx1 → "1.21"；"1.20"+idx0 → "2.0"）。 */
    private static String bumpSegment(String[] segs, int idx) {
        String[] out = segs.clone();
        out[idx] = String.valueOf(looseVal(out[idx]) + 1);
        for (int i = idx + 1; i < out.length; i++) {
            out[i] = "0";
        }
        return String.join(".", out);
    }

    /**
     * 可比较版本段拆分：剥 "=" / "v" 前缀与 "+build" 元数据后按 [._-] 切段；
     * 返回 null 表示不可精确比较——快照码（24w06a）、family 标签（1.16-family）、
     * 单词段等一律拒绝（调用方保守放行，不臆断排序）。
     */
    private static String[] splitComparable(String v) {
        if (v == null) {
            return null;
        }
        String s = v.trim();
        if (s.startsWith("=")) {
            s = s.substring(1).trim();
        }
        if (s.startsWith("v") || s.startsWith("V")) {
            s = s.substring(1);
        }
        int plus = s.indexOf('+');
        if (plus >= 0) {
            s = s.substring(0, plus); // semver 构建元数据不参与比较
        }
        if (s.isEmpty() || SNAPSHOT_CODE.matcher(s).matches()) {
            return null;
        }
        String[] segs = s.split("[._-]");
        for (String seg : segs) {
            if (!seg.matches("\\d+|pre\\d*|rc\\d*|alpha\\d*|beta\\d*|snapshot\\d*")) {
                return null;
            }
        }
        return segs;
    }

    /** MC 快照码形态（24w06a / 17w14a）：无可靠数值序，门禁比较一律拒绝。 */
    private static final java.util.regex.Pattern SNAPSHOT_CODE =
            java.util.regex.Pattern.compile("\\d{2}w\\d{2}[a-z]");

    /** 宿主版本形态：具体正式/预发布版本号（1.20.4 / 1.20 / 1.21-pre1 / 1.20.4-rc1）。 */
    private static final java.util.regex.Pattern HOST_VERSION_FORM =
            java.util.regex.Pattern.compile("\\d+(?:\\.\\d+)*(?:-pre\\d+|-rc\\d+)?");

    /**
     * 宿主版本归一化：null/空/"unresolved"（VersionDetector.UNRESOLVED）/非具体版本
     * 形态（"1.16-family" 类标签、快照码）→ null（门禁不可判，保守放行 + WARN）。
     */
    private static String normalizeHostVersion(String hostVersion) {
        if (hostVersion == null) {
            return null;
        }
        String s = hostVersion.trim();
        if (s.isEmpty() || "unresolved".equalsIgnoreCase(s)) {
            return null;
        }
        if (s.startsWith("v") || s.startsWith("V")) {
            s = s.substring(1);
        }
        int plus = s.indexOf('+');
        if (plus >= 0) {
            s = s.substring(0, plus);
        }
        if (!HOST_VERSION_FORM.matcher(s).matches()) {
            return null;
        }
        return s;
    }

    /**
     * 版本比较（点分段数值；缺失尾段按 0 补齐——与 {@link #compareMcLoose} 的
     * -1 补齐语义不同：此处需要 "1.20"=="1.20.0" 且 "1.21-pre1"&lt;"1.21" 的 semver
     * 序，pre/rc/alpha/beta 段经 {@link #looseVal} 取 -1 自然小于同位正式段）。
     * 任一侧不可比较返回 null。
     */
    private static Integer cmpVer(String a, String b) {
        String[] pa = splitComparable(a);
        String[] pb = splitComparable(b);
        if (pa == null || pb == null) {
            return null;
        }
        int n = Math.max(pa.length, pb.length);
        for (int i = 0; i < n; i++) {
            int va = i < pa.length ? looseVal(pa[i]) : 0;
            int vb = i < pb.length ? looseVal(pb[i]) : 0;
            if (va != vb) {
                return Integer.compare(va, vb);
            }
        }
        return 0;
    }

    /** [VERSION-GATE] 证据行（同 artifact+host 去重）：INCOMPATIBLE 走 result 级供脚本 grep。 */
    private static void gateLog(ModArtifact a, String host, VersionGate verdict, String detail) {
        String file = a.file == null ? String.valueOf(a.modId) : a.file.getFileName().toString();
        if (!GATE_LOGGED.add(file + "|" + host)) {
            return;
        }
        String line = "[VERSION-GATE] " + file
                + " eco=" + (a.ecosystem == null ? "?" : a.ecosystem.modrinthId)
                + " declared=" + a.declaredMcVersions
                + " ranges=" + a.versionRanges
                + " host=" + host
                + " -> " + verdict
                + (detail == null || detail.isEmpty() ? "" : " (" + detail + ")");
        if (verdict == VersionGate.INCOMPATIBLE_VERSION) {
            nexus.core.NexusLogger.result(line);
        } else if (verdict == VersionGate.UNPARSEABLE) {
            nexus.core.NexusLogger.warn(line);
        } else {
            nexus.core.NexusLogger.info(line);
        }
    }

    /** entrypoints 的三种真实形态：字符串、字符串数组、对象数组（取 value 字段）。 */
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
                    if (v != null && !v.isEmpty()) {
                        out.add(v);
                    }
                }
            }
        } else if (e.isJsonObject()) {
            String v = str(e.getAsJsonObject(), "value");
            if (v != null && !v.isEmpty()) {
                out.add(v);
            }
        }
        return out;
    }
}
