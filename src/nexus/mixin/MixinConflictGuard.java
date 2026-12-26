package nexus.mixin;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import nexus.conflict.ConflictResolver;
import nexus.core.ModArtifact;
import nexus.core.NexusLogger;

/**
 * F4 Mixin 冲突不崩溃 + 手动接管。
 *
 * 三层防线（全部真实生效）：
 *  1. 事前矩阵：collect() 从每个 mod jar 读取 *.mixins.json / 混入配置，
 *     构建 target -> [modId...] 矩阵；analyze() 找出多租户目标，
 *     交给 ConflictResolver（交互询问 / 持久化决策 / 自动禁用冲突方）。
 *  2. 事中防护：safeTransform() 包装 MixinSupport.transform —— 应用失败
 *     抛出的任何 Throwable 都被捕获（真实堆栈完整落日志），返回未织入的
 *     原始字节码，加载继续（绝不因单个 mixin 崩溃宿主）。
 *  3. 事后接管：被禁用的配置在下次启动自动跳过（持久化决策自动应用）；
 *     NexusMenu 提供 mixin list/disable/enable 实时控制面。
 *
 * mixin JSON 内目标类名（字符串值）在 v3 曾不参与重映射 —— 本类同时把
 * targets 里的 mojmap 类名记录进矩阵，供翻译管线核对（report 中可见）。
 */
public final class MixinConflictGuard {

    /** 单个 mixin 配置的解析结果。 */
    public static final class MixinConfig {
        public final String modId;
        public final String configName;
        public final int priority;
        public final List<String> targets = new ArrayList<>();

        MixinConfig(String modId, String configName, int priority) {
            this.modId = modId;
            this.configName = configName;
            this.priority = priority;
        }
    }

    /** target class -> configs（多租户即冲突候选）。 */
    private static final Map<String, List<MixinConfig>> MATRIX =
            new TreeMap<>();
    /** configName -> config（禁用判定用）。 */
    private static final Map<String, MixinConfig> BY_NAME = new LinkedHashMap<>();
    /** safeTransform 失败记录（真实堆栈诊断，永不吞首因）。 */
    private static final List<String> TRANSFORM_FAILURES = new ArrayList<>();
    private static final Map<String, Boolean> DISABLED_CACHE = new ConcurrentHashMap<>();
    private static volatile boolean matrixBuilt;

    private MixinConflictGuard() {
    }

    /** 收集一个组件的全部 mixin 配置（jar 内 *.mixins.json + fabric.mod.json 引用）。 */
    public static void collect(ModArtifact artifact, Path jar) {
        if (artifact == null || jar == null || !Files.isRegularFile(jar)) {
            return;
        }
        List<String> configs = new ArrayList<>(artifact.mixinConfigs);
        try (JarFile jf = new JarFile(jar.toFile())) {
            Enumeration<JarEntry> entries = jf.entries();
            while (entries.hasMoreElements()) {
                JarEntry je = entries.nextElement();
                String n = je.getName();
                if (!je.isDirectory() && n.endsWith(".mixins.json")
                        && !configs.contains(n)) {
                    configs.add(n);
                }
            }
            for (String cfg : configs) {
                JarEntry e = jf.getJarEntry(cfg);
                if (e == null) {
                    continue;
                }
                parseConfig(jf, e, artifact.modId.isEmpty()
                        ? jar.getFileName().toString() : artifact.modId, cfg);
            }
        } catch (Throwable t) {
            NexusLogger.warn("MixinConflictGuard: cannot read " + jar.getFileName() + ": "
                    + t.getClass().getSimpleName() + ": " + t.getMessage());
        }
    }

    private static void parseConfig(JarFile jf, JarEntry entry, String modId, String name) {
        try (InputStream in = jf.getInputStream(entry)) {
            JsonObject o = JsonParser.parseReader(
                    new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
            int priority = o.has("priority") && o.get("priority").isJsonPrimitive()
                    ? o.get("priority").getAsInt() : 1000;
            MixinConfig cfg = new MixinConfig(modId, name, priority);
            if (o.has("targets") && o.get("targets").isJsonArray()) {
                JsonArray arr = o.getAsJsonArray("targets");
                for (int i = 0; i < arr.size(); i++) {
                    String t = arr.get(i).getAsString();
                    cfg.targets.add(t);
                }
            }
            if (o.has("package")) {
                String pkg = o.get("package").getAsString().replace('.', '/') + "/";
                // 包前缀下的 mixin 类在 jar 内存在即视为针对宿主的织入（真实文件勘验）
                Enumeration<JarEntry> entries = jf.entries();
                while (entries.hasMoreElements()) {
                    JarEntry je = entries.nextElement();
                    String n = je.getName();
                    if (n.startsWith(pkg) && n.endsWith(".class")) {
                        String cls = n.substring(0, n.length() - 6);
                        // mixin 类名约定 <Target>_mixin / Mixin<Target>：矩阵记录原始名
                        cfg.targets.add(cls);
                    }
                }
            }
            if (!cfg.targets.isEmpty()) {
                BY_NAME.put(name, cfg);
                for (String t : cfg.targets) {
                    MATRIX.computeIfAbsent(t, k -> new ArrayList<>()).add(cfg);
                }
                NexusLogger.info("MixinGuard: " + modId + " config=" + name
                        + " priority=" + priority + " targets=" + cfg.targets.size());
            }
        } catch (Throwable t) {
            NexusLogger.warn("MixinConflictGuard: cannot parse " + name + ": "
                    + t.getClass().getSimpleName() + ": " + t.getMessage());
        }
    }

    /** 分析冲突矩阵：多租户目标 -> 冲突记录（真实 parties + 优先级证据）。 */
    public static List<ConflictResolver.Conflict> analyze() {
        List<ConflictResolver.Conflict> conflicts = new ArrayList<>();
        for (Map.Entry<String, List<MixinConfig>> e : MATRIX.entrySet()) {
            List<MixinConfig> tenants = e.getValue();
            if (tenants.size() < 2) {
                continue;
            }
            Map<String, MixinConfig> byMod = new HashMap<>();
            for (MixinConfig c : tenants) {
                byMod.putIfAbsent(c.modId, c);
            }
            if (byMod.size() < 2) {
                continue; // 同一 mod 的多配置不算跨组件冲突
            }
            List<String> parties = new ArrayList<>(byMod.keySet());
            StringBuilder detail = new StringBuilder();
            detail.append("target=").append(e.getKey());
            detail.append(" priorities=");
            for (MixinConfig c : byMod.values()) {
                detail.append(c.modId).append('(').append(c.priority).append(") ");
            }
            conflicts.add(new ConflictResolver.Conflict(
                    ConflictResolver.Type.MIXIN_TARGET,
                    "mixin:" + e.getKey(),
                    parties,
                    detail.toString()));
        }
        for (ConflictResolver.Conflict c : conflicts) {
            ConflictResolver.record(c);
        }
        matrixBuilt = true;
        if (!conflicts.isEmpty()) {
            NexusLogger.result("MIXIN-MATRIX: " + MATRIX.size() + " targets, "
                    + conflicts.size() + " cross-mod conflicts detected (see CONFLICT-*)");
        }
        return conflicts;
    }

    /** 配置当前是否被禁用（持久化决策自动应用路径）。 */
    public static boolean isDisabled(String modId, String configName) {
        String key = modId + "::" + configName;
        Boolean cached = DISABLED_CACHE.get(key);
        if (cached != null) {
            return cached;
        }
        boolean disabled = ConflictResolver.mixinDisabled(modId, configName);
        DISABLED_CACHE.put(key, disabled);
        return disabled;
    }

    /** 菜单 / 交互路径改写后刷新缓存。 */
    public static void refreshDisabled() {
        DISABLED_CACHE.clear();
    }

    public static Map<String, List<MixinConfig>> matrixSnapshot() {
        return new TreeMap<>(MATRIX);
    }

    public static List<MixinConfig> configsOf(String modId) {
        List<MixinConfig> out = new ArrayList<>();
        for (MixinConfig c : BY_NAME.values()) {
            if (c.modId.equals(modId)) {
                out.add(c);
            }
        }
        return out;
    }

    public static List<String> transformFailures() {
        return new ArrayList<>(TRANSFORM_FAILURES);
    }

    public static boolean matrixBuilt() {
        return matrixBuilt;
    }

    /**
     * 事中防护（F4 核心）：MixinSupport.transform 的永不崩溃包装。
     * 失败 -> 真实堆栈完整落日志 -> 返回原始字节码（加载继续，宿主存活）。
     */
    public static byte[] safeTransform(String className, byte[] bytes, String modId) {
        if (bytes == null) {
            return bytes;
        }
        try {
            return MixinSupport.transform(className, bytes);
        } catch (Throwable t) {
            String diag = "safeTransform(" + className + ", mod=" + modId + "): mixin apply "
                    + "FAILED -> falling back to un-woven bytecode (host kept alive): "
                    + t.getClass().getName() + ": " + t.getMessage();
            TRANSFORM_FAILURES.add(diag);
            NexusLogger.error("MIXIN-CONFLICT-GUARD: " + diag, t);
            return bytes;
        }
    }

    /** 报告序列化。 */
    public static Map<String, Object> describeMap() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("targetsTracked", MATRIX.size());
        m.put("configs", BY_NAME.size());
        m.put("conflictsFound", ConflictResolver.pending().size());
        m.put("transformFailures", TRANSFORM_FAILURES);
        List<Map<String, Object>> matrix = new ArrayList<>();
        int shown = 0;
        for (Map.Entry<String, List<MixinConfig>> e : MATRIX.entrySet()) {
            if (e.getValue().size() < 2 || shown >= 20) {
                continue;
            }
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("target", e.getKey());
            List<String> tenants = new ArrayList<>();
            for (MixinConfig c : e.getValue()) {
                tenants.add(c.modId + ":" + c.configName + "(" + c.priority + ")");
            }
            row.put("tenants", tenants);
            matrix.add(row);
            shown++;
        }
        m.put("conflictMatrix", matrix);
        return m;
    }
}
