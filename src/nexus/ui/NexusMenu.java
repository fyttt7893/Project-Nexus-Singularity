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
 *   diag                 诊断（环境/侧别/通道/注册表指纹/冲突矩阵）
 *   gui                  F3 四标签页 GUI 无头渲染（PNG 落盘 dist/gui，打印路径与字节数）
 *   mixin list [modId]   混入矩阵
 *   mixin disable <modId> <config>   禁用冲突 mixin（持久化，F4 手动接管）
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
                + "mixin enable <modId> <config> | channels | conflicts | help";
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
        // R5-14：HostBridge 捕获链六层自检（L1 hooks loader / L2 静态字段 / L3 server-obf
        // 分片 / L4 版本化目标 / L5 侧别 / L6 apn.class 可见性）——捕获失败时逐层定位断点
        sb.append(hostBridgeCaptureDiagnostics()).append('\n');
        return sb.toString();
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
            nexus.conflict.ConflictResolver.disableMixin(parts[2], parts[3]);
            MixinConflictGuard.refreshDisabled();
            return "mixin config " + parts[3] + " of " + parts[2] + " DISABLED (persisted)";
        }
        if ("enable".equals(parts[1]) && parts.length >= 4) {
            nexus.conflict.ConflictResolver.enableMixin(parts[2], parts[3]);
            MixinConflictGuard.refreshDisabled();
            return "mixin config " + parts[3] + " of " + parts[2] + " ENABLED (persisted)";
        }
        return "usage: mixin list [modId] | mixin disable <modId> <config> | "
                + "mixin enable <modId> <config>";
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
                String state = nexus.conflict.ConflictResolver.mixinDisabled(c.modId, c.configName)
                        ? " [DISABLED]" : "";
                tenants.add(c.modId + ":" + c.configName + "(" + c.priority + ")" + state);
            }
            sb.append(String.join(", ", tenants)).append('\n');
            shown++;
        }
        sb.append("(conflicts shown = multi-tenant targets; disable via mixin disable)");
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
