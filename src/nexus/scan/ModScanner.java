package nexus.scan;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import nexus.core.Ecosystem;
import nexus.core.ModArtifact;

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
                        JsonObject entrypoints = obj(o, "entrypoints");
                        if (entrypoints != null) {
                            for (String ep : stringList(entrypoints.get("main"))) {
                                b.entrypoints.add(ep);
                            }
                        }
                    }
                }
            } else if (!readFabric(jf, b) && !readQuilt(jf, b) && !readForgeToml(jf, "META-INF/neoforge.mods.toml", b)
                    && !readForgeToml(jf, "META-INF/mods.toml", b) && !readBukkit(jf, b)
                    && !readLegacyForge(jf, b)) {
                b.source = "ASM heuristic (no ecosystem metadata)";
                b.ecosystem = resolveUnknown();
            }
        } catch (Exception e) {
            b.ecosystem = Ecosystem.UNKNOWN;
            b.source = "unreadable: " + e;
        }
        JarIntrospector.Stats stats = JarIntrospector.introspect(jar);
        JarIntrospector.mergeInto(b, stats);
        return b.build();
    }

    private static Ecosystem resolveUnknown() {
        if (knownEcosystemOverride != null) {
            return Ecosystem.of(knownEcosystemOverride);
        }
        return Ecosystem.UNKNOWN;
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
        if (depends != null) {
            JsonElement mc = depends.get("minecraft");
            addVersionSpec(b, mc);
        }
        JsonObject entrypoints = obj(o, "entrypoints");
        if (entrypoints != null) {
            // 热修复 #5（Round 1 真实案例：carpet 的入口在 "server" 键 +
            // "carpet.CarpetServer::SERVER_INITIALIZER" 方法引用形态）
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
        b.version = mods.getOrDefault("version", "");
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

    /** legacy Forge 1.7.10-1.12.2 的 mcmod.info（JSON 数组）。 */
    private static boolean readLegacyForge(JarFile jf, ModArtifact.Builder b) throws IOException {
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
            b.ecosystem = resolveOverride(Ecosystem.FORGE);
            b.source = "mcmod.info";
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
        String main = yml.get("main");
        if (main == null || main.isEmpty()) {
            return false;
        }
        b.ecosystem = resolveOverride(Ecosystem.BUKKIT);
        b.source = e.getName().equals("paper-plugin.yml") ? "paper-plugin.yml" : "plugin.yml";
        b.modId = yml.get("name", jarNameFallback(b));
        b.name = b.modId;
        b.version = yml.get("version", "");
        b.entrypoints.add(main);
        String api = yml.get("api-version");
        if (api != null && !api.isEmpty()) {
            b.declaredMcVersions.add(api);
        }
        return true;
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

    /** "1.20.x" 等精确/通配进 declaredMcVersions；">=1.20 <1.21" 等区间进 versionRanges（以空格分隔的多段取首段粗粒度处理）。 */
    private static void addOneVersionSpec(ModArtifact.Builder b, String spec) {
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
