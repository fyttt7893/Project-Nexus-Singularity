package nexus.ui;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;

import nexus.core.NexusLogger;
import nexus.mixin.MixinConflictGuard;
import nexus.net.NexusChannels;

/**
 * F3 高级内置 UI 菜单（服务端控制台形态）。
 *
 * 形态说明（诚实边界）：图形界面需要客户端渲染栈；本菜单为服务端控制台/
 * 管道交互 UI + 可编程命令面（handleCommand），全部功能真实落盘：
 *
 *   mods                 组件清单 + 判定状态
 *   toggle <modId>       启用/禁用组件（config/nexus-mods.json，下次启动生效）
 *   override <jar> <eco> <mc>   手动标记版本/加载器（<jar>.nexus-override，下次启动生效）
 *   diag                 诊断（环境/侧别/通道/注册表指纹/冲突矩阵 + [CAPTURE] 六层捕获链
 *                        + [BOOT] nexus-boot-failed.txt 回显 + [PROBE] 探测心跳）
 *   gui                  F3 四标签页 GUI 无头渲染（PNG 落盘 dist/gui，打印路径与字节数）
 *   mixin list [modId]   混入矩阵（内核分片标注 [KERNEL-SHARD: locked]）
 *   mixin disable <modId> <config>   禁用冲突 mixin（持久化，F4 手动接管；
 *                        内核分片 nexus*.mixins.json 一律拒绝 —— SA-2.9 GUI 红线回执）
 *   mixin enable <modId> <config>    重新启用
 *   menu                 进入交互循环（-Dnexus.menu=true 时启动即进入）
 */
public final class NexusMenu {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static Path home;
    private static volatile boolean running;

    private NexusMenu() {
    }

    public static void init(Path homeDir) {
        home = homeDir;
    }

    /** 交互模式（-Dnexus.menu=true 启用；主控轮次不启用，走命令面）。 */
    public static synchronized void startInteractive() {
        if (running || home == null || System.getProperty("nexus.menu") == null) {
            return;
        }
        running = true;
        Thread t = new Thread(() -> {
            NexusLogger.result("NEXUS-MENU interactive console online (type 'help' for commands, "
                    + "'exit' to detach menu)");
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(System.in, StandardCharsets.UTF_8))) {
                String line;
                while (running && (line = reader.readLine()) != null) {
                    if ("exit".equalsIgnoreCase(line.trim()) || "quit".equalsIgnoreCase(line.trim())) {
                        break;
                    }
                    String out = handleCommand(line);
                    if (out != null && !out.isEmpty()) {
                        System.out.println(out);
                    }
                }
            } catch (Throwable t2) {
                NexusLogger.warn("NEXUS-MENU stdin detached: " + t2.getClass().getSimpleName());
            } finally {
                running = false;
            }
        }, "nexus-menu-console");
        t.setDaemon(true);
        t.start();
    }

    /** 命令面：控制台 / RCON / 管道统一入口。返回人类可读结果（null=未知命令）。 */
    public static String handleCommand(String rawLine) {
        if (rawLine == null) {
            return null;
        }
        String line = rawLine.trim();
        if (line.startsWith("nexus ")) {
            line = line.substring(6);
        } else if (line.equals("nexus")) {
            // R4-13：RCON/无斜杠形态的裸 "nexus"（旧实现落入 unknown，与菜单面不一致）
            line = "";
        }
        if (line.isEmpty()) {
            return help();
        }
        String[] parts = line.split("\\s+");
        switch (parts[0]) {
            case "help":
                return help();
            case "mods":
                return modsList();
            case "toggle":
                return parts.length < 2 ? "usage: toggle <modId>" : toggle(parts[1]);
            case "override":
                return parts.length < 4
                        ? "usage: override <jarFileName> <ecosystem> <mcVersion>"
                        : override(parts[1], parts[2], parts[3]);
            case "diag":
                return diagnostics();
            case "gui":
                return guiRender();
            case "mixin":
                return mixinCommand(parts);
            case "channels":
                // R4-13：旧实现直接 toString List<ChannelEntry>（输出对象地址非通道 id）
                StringBuilder cs = new StringBuilder("channels: ");
                for (NexusChannels.ChannelEntry e : NexusChannels.snapshot()) {
                    cs.append('[').append(e.id).append(" side=").append(e.side)
                            .append(" proto=").append(e.protocolVersion)
                            .append(" owner=").append(e.owner).append("] ");
                }
                return cs.toString().trim();
            case "conflicts":
                return "conflicts: " + nexus.conflict.ConflictResolver.pending().size()
                        + " pending, " + nexus.conflict.ConflictResolver.persistedSnapshot().size()
                        + " persisted decisions";
            default:
                return "unknown command '" + parts[0] + "'. " + help();
        }
    }

    private static String help() {
        return "NexusMenu commands: mods | toggle <modId> | override <jar> <eco> <mc> | "
                + "diag | gui | mixin list [modId] | mixin disable <modId> <config> | "
                + "mixin enable <modId> <config> | channels | conflicts | help\n"
                + "(kernel shards nexus*.mixins.json are locked: mixin disable refuses them)";
    }

    // ---------- mods / toggle ----------

    private static String modsList() {
        try {
            List<Map<String, Object>> report = readLastReportArtifacts();
            StringBuilder sb = new StringBuilder("Nexus component list (")
                    .append(report.size()).append(" artifacts from nexus-report.json):\n");
            for (Map<String, Object> a : report) {
                sb.append("  ").append(a.getOrDefault("file", "?"))
                        .append(" [").append(a.getOrDefault("ecosystem", "?")).append("] ")
                        .append(a.getOrDefault("modId", "?"))
                        .append(" -> ").append(a.getOrDefault("verdict", "?")).append('\n');
            }
            return sb.toString();
        } catch (Throwable t) {
            return "mods: report not available yet (" + t.getClass().getSimpleName() + ")";
        }
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> readLastReportArtifacts() throws Exception {
        Path report = home.resolve("nexus-report.json");
        if (!Files.isRegularFile(report)) {
            return new ArrayList<>();
        }
        Map<String, Object> root = GSON.fromJson(
                new String(Files.readAllBytes(report), StandardCharsets.UTF_8),
                new TypeToken<Map<String, Object>>() { }.getType());
        Object artifacts = root.get("artifacts");
        return artifacts instanceof List ? (List<Map<String, Object>>) artifacts
                : new ArrayList<>();
    }

    private static String toggle(String modId) {
        try {
            Path cfg = home.resolve("config").resolve("nexus-mods.json");
            Map<String, Boolean> state = readModState(cfg);
            boolean next = !state.getOrDefault(modId, true);
            state.put(modId, next);
            Files.createDirectories(cfg.getParent());
            Files.write(cfg, GSON.toJson(state).getBytes(StandardCharsets.UTF_8));
            String result = "mod '" + modId + "' " + (next ? "ENABLED" : "DISABLED")
                    + " (persisted to " + cfg.getFileName() + ", applied on next boot)";
            NexusLogger.result("NEXUS-MENU-TOGGLE: " + result);
            return result;
        } catch (Throwable t) {
            return "toggle failed: " + t;
        }
    }

    private static Map<String, Boolean> readModState(Path cfg) throws Exception {
        if (!Files.isRegularFile(cfg)) {
            return new LinkedHashMap<>();
        }
        Map<String, Boolean> state = GSON.fromJson(
                new String(Files.readAllBytes(cfg), StandardCharsets.UTF_8),
                new TypeToken<Map<String, Boolean>>() { }.getType());
        return state == null ? new LinkedHashMap<>() : state;
    }

    /** 手动标记版本/加载器（F3 需求：覆盖自动识别）。 */
    private static String override(String jar, String eco, String mc) {
        try {
            Path marker = home.resolve("mods").resolve(jar + ".nexus-override");
            Map<String, String> o = new LinkedHashMap<>();
            o.put("ecosystem", eco);
            o.put("mcVersion", mc);
            Files.write(marker, GSON.toJson(o).getBytes(StandardCharsets.UTF_8));
            String result = "override marker written: " + marker.getFileName()
                    + " (ecosystem=" + eco + ", mc=" + mc + ", applied on next boot)";
            NexusLogger.result("NEXUS-MENU-OVERRIDE: " + result);
            return result;
        } catch (Throwable t) {
            return "override failed: " + t;
        }
    }

    // ---------- diagnostics ----------

    private static String diagnostics() {
        StringBuilder sb = new StringBuilder("== Nexus Diagnostics ==\n");
        sb.append("side: ").append(nexus.load.SideDetector.describe()).append('\n');
        sb.append("channels: listener=")
                .append(NexusChannels.listenerOnline() ? "online:" + NexusChannels.boundPort()
                        : "offline")
                .append(", registered=").append(NexusChannels.snapshot().size()).append('\n');
        sb.append("registry: ").append(nexus.net.RegistrySyncEngine.describeMap()).append('\n');
        sb.append("conflicts: pending=").append(nexus.conflict.ConflictResolver.pending().size())
                .append(", persisted=")
                .append(nexus.conflict.ConflictResolver.persistedSnapshot().size()).append('\n');
        sb.append("mixin matrix: ").append(MixinConflictGuard.matrixSnapshot().size())
                .append(" targets, failures=")
                .append(MixinConflictGuard.transformFailures().size()).append('\n');
        sb.append("auto-content: ").append(nexus.translate.ContentInjector.describeMap())
                .append('\n');
        // R7-5：分段聚合回显（RCON 可读，无 ANSI 色）——
        // [CAPTURE] R5-14 HostBridge 捕获链六层自检（L1 hooks loader / L2 静态字段 /
        // L3 server-obf 分片 / L4 版本化目标 / L5 侧别 / L6 apn.class 可见性）
        sb.append("[CAPTURE] host bridge capture chain (L1-L6)\n");
        sb.append(hostBridgeCaptureDiagnostics()).append('\n');
        // [BOOT] premain 失败可见化（R7-6 内核侧 nexus-boot-failed.txt 的命令面回显）
        sb.append(bootFailedDiagnostics()).append('\n');
        // [PROBE] nexus-probes 线程心跳（R7-7 PROBE-BEAT 的最后时间戳 + 线程存活态）
        sb.append(probeBeatDiagnostics()).append('\n');
        return sb.toString();
    }

    /**
     * R7-5 [BOOT]：nexus-boot-failed.txt 回显（R7-6 内核侧写入的 premain 失败栈）。
     *
     * <p>定位：home（内核 home，与 nexus-report.json 同根）优先，-Dnexus.home 与
     * user.dir 兜底（agent 侧写入者可能早于内核 home 解析）。内容截断到 2000 字符
     * 防刷屏；文件缺席（正常 boot / 旧版内核无写入面）输出单行 not-present，
     * 绝不抛出。</p>
     */
    private static String bootFailedDiagnostics() {
        try {
            Path f = locateBootFailedFile();
            if (f == null) {
                return "[BOOT] nexus-boot-failed.txt: not present (premain path OK, "
                        + "or kernel build without writer)";
            }
            String content = new String(Files.readAllBytes(f), StandardCharsets.UTF_8)
                    .replace("\r\n", "\n").trim();
            if (content.isEmpty()) {
                content = "(empty file)";
            } else if (content.length() > 2000) {
                content = content.substring(0, 2000)
                        + "\n...[TRUNCATED, " + content.length() + " chars total, "
                        + (content.length() - 2000) + " omitted]";
            }
            return "[BOOT] nexus-boot-failed.txt PRESENT: " + f + " ("
                    + Files.size(f) + " bytes, modified "
                    + Files.getLastModifiedTime(f) + ")\n"
                    + "[BOOT] --- boot-failed content (max 2000 chars) ---\n"
                    + content;
        } catch (Throwable t) {
            return "[BOOT] read failed: " + t;
        }
    }

    /** boot-failed 文件定位：home > -Dnexus.home > user.dir，首个存在者。 */
    private static Path locateBootFailedFile() {
        List<Path> candidates = new ArrayList<>();
        if (home != null) {
            candidates.add(home.resolve("nexus-boot-failed.txt"));
        }
        String prop = System.getProperty("nexus.home");
        if (prop != null && !prop.isEmpty()) {
            Path p = java.nio.file.Paths.get(prop).toAbsolutePath().resolve("nexus-boot-failed.txt");
            if (!candidates.contains(p)) {
                candidates.add(p);
            }
        }
        Path cwd = java.nio.file.Paths.get(System.getProperty("user.dir", "."))
                .toAbsolutePath().resolve("nexus-boot-failed.txt");
        if (!candidates.contains(cwd)) {
            candidates.add(cwd);
        }
        for (Path c : candidates) {
            if (Files.isRegularFile(c)) {
                return c;
            }
        }
        return null;
    }

    /**
     * R7-5 [PROBE]：PROBE-BEAT 最后心跳时间戳 + nexus-probes 线程存活态。
     *
     * <p>心跳读取面按反射容错（任务铁律：SA-7.4 的 NexusKernel 公共读取面可能尚未
     * 合入/旧 dist 在跑）——先试 canonical 候选方法名，再扫名称含 beat 的公共静态
     * 零参读取方法；NoSuchMethod/未命中 → 单行 not-available 降级，绝不抛出。</p>
     */
    private static String probeBeatDiagnostics() {
        StringBuilder sb = new StringBuilder("[PROBE] ");
        try {
            Object beat = readProbeBeatViaReflection();
            if (beat == null) {
                // SA-7.4 读取面未合入 / 旧 dist：NoSuchMethod 已在反射内部逐候选容错
                sb.append("last-heartbeat: not available (NexusKernel read surface "
                        + "absent / old build)");
            } else {
                sb.append("last-heartbeat: ").append(renderBeatValue(beat));
            }
        } catch (Throwable t) {
            sb.append("last-heartbeat: read failed: ").append(t);
        }
        sb.append('\n').append("[PROBE] probe-thread: ").append(probeThreadState());
        return sb.toString();
    }

    /** SA-7.4 读取面的候选方法名（约定面，先精确后模糊扫描）。 */
    private static final String[] PROBE_BEAT_METHOD_CANDIDATES = {
            "lastProbeBeat", "lastProbeBeatTimestamp", "lastProbeBeatMillis",
            "lastProbeBeatAt", "probeBeatTimestamp", "probeBeatAt",
            "probeBeat", "lastBeat", "lastHeartbeat"
    };

    /** 反射读取最后心跳：canonical 名 → 含 beat 模糊扫描；均未命中返回 null。 */
    private static Object readProbeBeatViaReflection() throws Exception {
        Class<?> kernel = Class.forName("nexus.core.NexusKernel");
        for (String name : PROBE_BEAT_METHOD_CANDIDATES) {
            try {
                java.lang.reflect.Method m = kernel.getMethod(name);
                if (m.getParameterCount() == 0
                        && java.lang.reflect.Modifier.isStatic(m.getModifiers())
                        && m.getReturnType() != void.class) {
                    return m.invoke(null);
                }
            } catch (NoSuchMethodException notThere) {
                // 旧版内核无该方法：试下一候选
            }
        }
        // 模糊扫描：公共静态零参、返回非 void、名称含 beat（R7-7 语义）——容错 SA-7.4
        // 最终落地的任意命名
        for (java.lang.reflect.Method m : kernel.getMethods()) {
            String n = m.getName().toLowerCase(java.util.Locale.ROOT);
            if (m.getParameterCount() == 0
                    && java.lang.reflect.Modifier.isStatic(m.getModifiers())
                    && m.getReturnType() != void.class
                    && n.contains("beat")
                    && (n.contains("probe") || n.contains("last") || n.contains("heart"))) {
                return m.invoke(null);
            }
        }
        return null;
    }

    /** 心跳值渲染：String 原样；数值按 epoch 秒/毫秒启发式补 ISO 时间；其余 toString。 */
    private static String renderBeatValue(Object v) {
        if (v == null) {
            return "null";
        }
        if (v instanceof String) {
            return ((String) v).trim();
        }
        if (v instanceof Number) {
            long raw = ((Number) v).longValue();
            try {
                if (raw >= 1_000_000_000L && raw < 100_000_000_000L) {
                    return raw + " (epoch-sec " + java.time.Instant.ofEpochSecond(raw) + ")";
                }
                if (raw >= 1_000_000_000_000L && raw < 100_000_000_000_000L) {
                    return raw + " (epoch-ms " + java.time.Instant.ofEpochMilli(raw) + ")";
                }
            } catch (Throwable ignored) {
                // 数值不构成合法时间戳：按原值渲染
            }
            return String.valueOf(raw);
        }
        return String.valueOf(v);
    }

    /** nexus-probes 线程存活态（R01 事故：线程从未启动 = 全灭根因的可观测面）。 */
    private static String probeThreadState() {
        try {
            Thread[] threads = new Thread[Thread.activeCount() * 2 + 16];
            int n = Thread.enumerate(threads);
            for (int i = 0; i < n; i++) {
                if (threads[i] != null && "nexus-probes".equals(threads[i].getName())) {
                    return "ALIVE (" + threads[i].getState() + ")";
                }
            }
            return "NOT RUNNING (finished, or never started — see [BOOT])";
        } catch (Throwable t) {
            return "state check failed: " + t;
        }
    }

    /** R5-14：HostBridge.captureDiagnostics() 接线（引擎未启动/异常时降级一行，绝不抛出）。 */
    private static String hostBridgeCaptureDiagnostics() {
        try {
            nexus.translate.TranslationEngine engine = nexus.translate.TranslationEngine.get();
            if (engine == null) {
                return "hostbridge: TranslationEngine not booted (no HostBridge instance)";
            }
            return "hostbridge:\n" + engine.bridge().captureDiagnostics();
        } catch (Throwable t) {
            return "hostbridge: capture failed: " + t;
        }
    }

    // ---------- v9：F3 GUI 无头渲染 ----------

    /**
     * nexus gui：GuiNexusConfig.build() 四标签页无头渲染，PNG 落盘 dist/gui
     * （目录不存在则创建）；打印每张 PNG 的路径与字节数。
     */
    private static String guiRender() {
        try {
            Path outDir = home.resolve("dist").resolve("gui");
            Files.createDirectories(outDir);
            List<Path> pngs = nexus.gui.GuiNexusConfig.build().renderEachTab(outDir);
            StringBuilder sb = new StringBuilder("Nexus GUI rendered ")
                    .append(pngs.size()).append(" tab PNG(s) to ").append(outDir).append(":\n");
            for (Path p : pngs) {
                long bytes = Files.isRegularFile(p) ? Files.size(p) : -1L;
                sb.append("  ").append(p).append(" (").append(bytes).append(" bytes)\n");
                NexusLogger.result("NEXUS-MENU-GUI: " + p + " (" + bytes + " bytes)");
            }
            return sb.toString();
        } catch (Throwable t) {
            NexusLogger.warn("NEXUS-MENU-GUI: render failed: " + t);
            return "gui render failed: " + t;
        }
    }

    // ---------- mixin control ----------

    private static String mixinCommand(String[] parts) {
        if (parts.length < 2) {
            return "usage: mixin list [modId] | mixin disable <modId> <config> | "
                    + "mixin enable <modId> <config>";
        }
        if ("list".equals(parts[1])) {
            return mixinList(parts.length > 2 ? parts[2] : null);
        }
        if ("disable".equals(parts[1]) && parts.length >= 4) {
            return mixinDisable(parts[2], parts[3]);
        }
        if ("enable".equals(parts[1]) && parts.length >= 4) {
            nexus.conflict.ConflictResolver.enableMixin(parts[2], parts[3]);
            MixinConflictGuard.refreshDisabled();
            return "mixin config " + parts[3] + " of " + parts[2] + " ENABLED (persisted)";
        }
        return "usage: mixin list [modId] | mixin disable <modId> <config> | "
                + "mixin enable <modId> <config>";
    }

    // ---------- 内核分片红线：菜单禁用拒绝回执（SA-2.9，兑现 SA-1.10 REQUESTS 2） ----------

    /**
     * 内核分片拒绝回执的日志行前/后缀（单行 WARN；selfTest / 脚本 grep 面）。
     * 完整形态：{@code [MIXIN-GUARD] kernel shard <name> cannot be disabled (GUI red-line surface)}。
     */
    static final String MIXIN_GUARD_PREFIX = "[MIXIN-GUARD] kernel shard ";
    static final String MIXIN_GUARD_SUFFIX = " cannot be disabled (GUI red-line surface)";

    /**
     * 菜单侧 mixin 禁用入口（纯 JVM 可调用，无 AWT 依赖）。
     *
     * <p>SA-2.9：内核 mixin 分片（{@code nexus.mixins.json} / {@code nexus-title-*.mixins.json}
     * / {@code nexus-server-obf.mixins.json} / {@code nexus-presence.mixins.json}，判定面为
     * {@link MixinConflictGuard#isKernelShard}）是 GUI 红线面——内核 title 分片织入真实
     * 客户端菜单，禁用 = 菜单消失且唯一接管面随之消失。Round 1（SA-1.10）已让仲裁/
     * 门禁对其恒放行（落盘条目被忽略并在下次 analyze 对账清除），但本菜单此前仍回
     * "DISABLED (persisted)"——UX 撒谎。此处前置拒绝：单行 {@code [MIXIN-GUARD]} 日志、
     * 不调用 disableMixin（不落盘 = 持久化状态天然回滚）、回执明示拒绝原因。</p>
     *
     * @param modId      组件 id（仅用于回执与持久化键）
     * @param configName mixin 配置名（资源根级名称）
     * @return 人类可读回执（拒绝原因 / 已持久化结果）
     */
    public static String mixinDisable(String modId, String configName) {
        if (MixinConflictGuard.isKernelShard(configName)) {
            String name = configName == null ? "null" : configName.trim();
            NexusLogger.warn(MIXIN_GUARD_PREFIX + name + MIXIN_GUARD_SUFFIX);
            return "REFUSED: kernel shard '" + name + "' cannot be disabled (GUI red-line "
                    + "surface; nothing persisted, shard stays registered)";
        }
        nexus.conflict.ConflictResolver.disableMixin(modId, configName);
        MixinConflictGuard.refreshDisabled();
        return "mixin config " + configName + " of " + modId + " DISABLED (persisted)";
    }

    private static String mixinList(String modId) {
        Map<String, List<MixinConflictGuard.MixinConfig>> matrix = MixinConflictGuard.matrixSnapshot();
        StringBuilder sb = new StringBuilder("Mixin matrix (").append(matrix.size())
                .append(" targets):\n");
        int shown = 0;
        for (Map.Entry<String, List<MixinConflictGuard.MixinConfig>> e : matrix.entrySet()) {
            if (modId != null && !modId.isEmpty()) {
                boolean match = false;
                for (MixinConflictGuard.MixinConfig c : e.getValue()) {
                    if (c.modId.equals(modId)) {
                        match = true;
                    }
                }
                if (!match) {
                    continue;
                }
            }
            if (e.getValue().size() < 2 && shown > 30) {
                continue;
            }
            sb.append("  ").append(e.getKey()).append(" <- ");
            List<String> tenants = new ArrayList<>();
            for (MixinConflictGuard.MixinConfig c : e.getValue()) {
                // SA-2.9：内核分片恒不可禁用（白名单早退，毒化条目被忽略/对账清除）——
                // 即便持久化表残留旧 DISABLE_MIXIN 条目也不标 [DISABLED]，改标锁定态
                String state = MixinConflictGuard.isKernelShard(c.configName)
                        ? " [KERNEL-SHARD: locked]"
                        : nexus.conflict.ConflictResolver.mixinDisabled(c.modId, c.configName)
                                ? " [DISABLED]" : "";
                tenants.add(c.modId + ":" + c.configName + "(" + c.priority + ")" + state);
            }
            sb.append(String.join(", ", tenants)).append('\n');
            shown++;
        }
        sb.append("(conflicts shown = multi-tenant targets; disable via mixin disable; "
                + "kernel shards are locked and cannot be disabled)");
        return sb.toString();
    }

    /** 报告序列化。 */
    public static Map<String, Object> describeMap() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("interactiveRunning", running);
        m.put("home", home == null ? null : home.toString());
        return m;
    }
}
