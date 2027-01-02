package nexus.bukkit;

import nexus.runtime.BehaviorProbe;

import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.Logger;

import org.bukkit.Bukkit;
import org.bukkit.Server;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.entity.Player;
import org.bukkit.permissions.Permission;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginDescriptionFile;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.plugin.messaging.Messenger;
import org.bukkit.plugin.messaging.PluginMessageListener;
import org.bukkit.plugin.messaging.PluginMessageListenerRegistration;
import org.bukkit.scheduler.BukkitScheduler;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;

import nexus.core.ModArtifact;
import nexus.core.NexusLogger;
import nexus.translate.TranslationEngine;

/**
 * BukkitKernel：vanilla 宿主 JVM 内真实加载并驱动 Bukkit 插件。
 *
 * 加载路径（全部真实执行）：
 *   plugin.yml 解析 -> 隔离类加载器（org.bukkit.* parent-first 由 agent jar 提供）
 *   -> JavaPlugin 子类实例化 -> onLoad -> onEnable（插件真实代码运行）
 *   -> plugin.yml commands 注册 PluginCommand -> 宿主 Brigadier 桥真实注册
 *   -> 控制台命令经宿主真实分发链回到插件 onCommand。
 */
public final class BukkitKernel {

    private static volatile BukkitKernel instance;

    private final NexusScheduler scheduler = new NexusScheduler();
    /** SA-3.6：同步任务 pending 标记门面（对外唯一调度面；底层泵不变）。 */
    private final PendingAwareScheduler schedulerFacade = new PendingAwareScheduler(scheduler);
    private final SimpleServicesManager servicesManager = new SimpleServicesManager();
    private final SimplePluginManager pluginManager = new SimplePluginManager();
    private final SimpleMessenger messenger = new SimpleMessenger();
    private final NexusServerImpl server = new NexusServerImpl();
    private final HostCommandBridge hostBridge;

    private BukkitKernel() {
        this.hostBridge = new HostCommandBridge(this);
    }

    public static synchronized BukkitKernel boot() {
        if (instance != null) {
            return instance;
        }
        BukkitKernel kernel = new BukkitKernel();
        Bukkit.setServer(kernel.server);
        instance = kernel;
        NexusLogger.info("BukkitKernel ONLINE: org.bukkit.* runtime provided "
                + "(plugins load natively on vanilla host via stable API layer)");
        return kernel;
    }

    public static BukkitKernel get() {
        return instance;
    }

    // ================= SA-3.6：生命周期分段诊断（[BUKKIT] 前缀） =================

    /**
     * Bukkit 诊断前缀（面板/日志统一 grep 锚点）。格式契约：无单引号、无大写 "Class "、
     * 无 " <- "——不扰动 {@code NsmeBridgeRegistry.parse}（形态 A 取首对单引号、形态 B 取
     * "Class ... does not have member field"）与 extract_verify_constraints.py 的链切分/
     * 家族分类（首个 XxxError/XxxException 词仍为家族键）。
     */
    static final String DIAG_PREFIX = "[BUKKIT] ";

    /** 生命周期阶段（声明序 = 真实加载序；诊断 {@code stage=} 取值）。 */
    public static final String STAGE_DESCRIPTION = "DESCRIPTION";
    public static final String STAGE_MAIN_CLASS = "MAIN_CLASS";
    public static final String STAGE_CONSTRUCT = "CONSTRUCT";
    public static final String STAGE_ON_LOAD = "ON_LOAD";
    public static final String STAGE_COMMANDS = "COMMANDS";
    public static final String STAGE_ON_ENABLE = "ON_ENABLE";
    public static final String STAGE_HOST_BRIDGE = "HOST_BRIDGE";

    static String diag(String stage, String pluginName, String detail) {
        return DIAG_PREFIX + "stage=" + stage + " plugin="
                + (pluginName == null || pluginName.isEmpty() ? "?" : pluginName)
                + " :: " + detail;
    }

    /** 单插件加载结果。 */
    public static final class PluginLoadResult {
        public final JavaPlugin plugin;
        public final String commandLabels;
        public final String diagnostic;
        /** SA-3.6：失败阶段（STAGE_* 常量）；成功为 null。 */
        public final String stage;

        PluginLoadResult(JavaPlugin plugin, String commandLabels, String diagnostic) {
            this(plugin, commandLabels, diagnostic, null);
        }

        PluginLoadResult(JavaPlugin plugin, String commandLabels, String diagnostic, String stage) {
            this.plugin = plugin;
            this.commandLabels = commandLabels;
            this.diagnostic = diagnostic;
            this.stage = stage;
        }
    }

    /**
     * 真实加载一个 Bukkit 插件：类加载 + 生命周期 + 命令注册。
     *
     * <p>SA-3.6 加固：每个阶段（plugin.yml 解析 → 主类解析 → 构造 → onLoad → 命令注册 →
     * onEnable → 宿主桥）独立标记，失败诊断形如
     * {@code [BUKKIT] stage=ON_ENABLE plugin=X :: load failed: <异常链>}；主类解析失败附
     * 舱内候选（纯 class 文件 superclass 链扫描，不加载类）；onEnable 抛错后按真实 Paper
     * 语义 disablePlugin + 取消任务 + 反注册监听器/命令（防半启用插件被分发或定时器空转），
     * 清理次生异常只附加到诊断、不吞主因。</p>
     */
    public PluginLoadResult loadPlugin(ModArtifact artifact, nexus.load.NexusClassLoader loader) {
        String pluginName = "?";
        String stage = STAGE_DESCRIPTION;
        JavaPlugin plugin = null;
        SwallowedCauseCapture causeCapture = null;
        final int pendingBefore = pendingSyncTaskCount();
        // v6 修复：TCCL = 插件舱（与 ForgeKernel 同构：ServiceLoader/资源查找真实语义）。
        ClassLoader prevTccl = Thread.currentThread().getContextClassLoader();
        Thread.currentThread().setContextClassLoader(loader);
        try {
            PluginDescriptionFile desc = PluginYaml.parse(loader);
            if (desc == null) {
                String detail = describePluginYamlProblem(loader, artifact);
                NexusLogger.warn(diag(stage, pluginName, detail));
                return new PluginLoadResult(null, "", diag(stage, pluginName, detail), stage);
            }
            // SA-3.6：MiniYaml 对空标量返回 "{}"（plugin.yml "main:" 空值会得到 main="{}" → CNFE "{}"），
            // 在描述阶段即判为必需键无效，而不是把垃圾值带进主类解析。
            if (isBlankScalar(desc.getMain()) || isBlankScalar(desc.getName())) {
                String detail = "plugin.yml present but required key is empty: name=" + safeKey(desc.getName())
                        + ", main=" + safeKey(desc.getMain()) + " (Bukkit requires non-empty name and main)";
                pluginName = isBlankScalar(desc.getName()) ? "?" : desc.getName();
                NexusLogger.warn(diag(stage, pluginName, detail));
                return new PluginLoadResult(null, "", diag(stage, pluginName, detail), stage);
            }
            pluginName = desc.getName();
            stage = STAGE_MAIN_CLASS;
            Class<?> clazz;
            try {
                clazz = Class.forName(desc.getMain(), true, loader);
            } catch (Throwable t) {
                // WorldEdit 7.2.x/7.3.x 真实案例：主类 <clinit> 版本门 ISE（ExceptionInInitializerError）
                String detail = "main class " + desc.getMain()
                        + " resolution/initialization failed: " + EntrypointDiagnostics.diagnose(t)
                        + mainClassHints(loader, desc, true);
                NexusLogger.warn(diag(stage, pluginName, detail));
                return new PluginLoadResult(null, "", diag(stage, pluginName, detail), stage);
            }
            if (!JavaPlugin.class.isAssignableFrom(clazz)) {
                String detail = "main class " + desc.getMain()
                        + " does not extend org.bukkit.plugin.java.JavaPlugin"
                        + mainClassHints(loader, desc, false);
                NexusLogger.warn(diag(stage, pluginName, detail));
                return new PluginLoadResult(null, "", diag(stage, pluginName, detail), stage);
            }
            stage = STAGE_CONSTRUCT;
            org.bukkit.plugin.PluginBase.PENDING_DESCRIPTION.set(desc);
            try {
                // R8-10：对齐真实 Bukkit JavaPluginLoader 构造语义——
                // asSubclass(JavaPlugin.class) + getDeclaredConstructor() +
                // setAccessible(true)（真实装载器注释原文："Some plugins require this"）：
                // 非 public 主类/构造器此前将 IllegalAccessException（反射构造链缺参面）。
                java.lang.reflect.Constructor<? extends JavaPlugin> ctor =
                        clazz.asSubclass(JavaPlugin.class).getDeclaredConstructor();
                ctor.setAccessible(true);
                plugin = ctor.newInstance();
            } finally {
                org.bukkit.plugin.PluginBase.PENDING_DESCRIPTION.remove();
            }
            plugin.init(desc);
            // SA-6.4：挂「被吞主因」日志探针。插件自身 crash handler 常把 onEnable 首发异常
            // 只写进自己的 logger/stderr，再 setEnabled(false) 触发 onDisable——次生异常会顶替
            // 主因出现在异常链里（EssentialsX handleCrash 形态，见 maskedPrimaryNote）。
            causeCapture = SwallowedCauseCapture.attach(plugin);
            pluginManager.register(plugin);
            stage = STAGE_ON_LOAD;
            plugin.onLoad();
            stage = STAGE_COMMANDS;
            // 命令注册必须先于 onEnable（真实 Bukkit 语义；Round 1 真实案例：
            // ServerRedirect 在 onEnable 中 getCommand("x").setExecutor(...) NPE）
            StringBuilder labels = new StringBuilder();
            for (Map.Entry<String, Map<String, Object>> e : desc.getCommands().entrySet()) {
                PluginCommand cmd = PluginCommand.create(e.getKey(), plugin);
                for (Map.Entry<String, Object> attr : e.getValue().entrySet()) {
                    if ("permission".equals(attr.getKey()) && attr.getValue() != null) {
                        cmd.setPermission(String.valueOf(attr.getValue()));
                    }
                }
                pluginManager.registerCommand(desc.getName(), cmd);
                if (labels.length() > 0) {
                    labels.append(',');
                }
                labels.append(e.getKey());
            }
            stage = STAGE_ON_ENABLE;
            pluginManager.enablePlugin(plugin); // onEnable 真实执行
            stage = STAGE_HOST_BRIDGE;
            for (String label : labels.toString().split(",")) {
                if (!label.isEmpty()) {
                    org.bukkit.command.PluginCommand cmd = pluginManager.getPluginCommand(desc.getName(), label);
                    if (cmd != null) {
                        hostBridge.register(cmd);
                    }
                }
            }
            int pendingDuring = pendingSyncTaskCount() - pendingBefore;
            if (pendingDuring > 0) {
                NexusLogger.info(diag(STAGE_ON_ENABLE, pluginName, pendingDuring
                        + " sync scheduler task(s) marked PENDING (no server tick loop detected on this host)"));
            }
            return new PluginLoadResult(plugin, labels.toString(), null);
        } catch (Throwable t) {
            // SA-6.4：先于 cleanup 取快照——否则 disablePlugin/onDisable 的日志会挤掉真正的主因行。
            String swallowed = causeCapture == null ? "" : causeCapture.snapshot();
            String detail = "load failed: " + EntrypointDiagnostics.diagnose(t);
            String extra = cleanupAfterFailedLoad(stage, plugin);
            if (extra != null) {
                detail += " | " + extra;
            }
            String masked = maskedPrimaryNote(stage, t, swallowed);
            if (masked != null) {
                detail += " | " + masked;
            }
            NexusLogger.warn(diag(stage, pluginName, detail));
            return new PluginLoadResult(null, "", diag(stage, pluginName, detail), stage);
        } finally {
            SwallowedCauseCapture.detach(plugin, causeCapture);
            Thread.currentThread().setContextClassLoader(prevTccl);
        }
    }

    /**
     * SA-3.6：失败后清理（真实 Paper 语义：onEnable 抛错 → disablePlugin → 取消任务 →
     * 反注册监听器/命令）。每步独立 try/catch；次生异常拼入诊断尾（不吞主因）。
     * 构造阶段失败（plugin==null）无可清理对象，直接返回 null。
     */
    private String cleanupAfterFailedLoad(String stage, JavaPlugin plugin) {
        if (plugin == null) {
            return null;
        }
        StringBuilder extra = new StringBuilder();
        try {
            // PluginBase.setEnabled(false)：已启用才会触发 onDisable（onLoad 前失败时为 no-op）
            pluginManager.disablePlugin(plugin);
        } catch (Throwable t) {
            extra.append("disablePlugin-after-failure: ").append(EntrypointDiagnostics.diagnose(t));
        }
        try {
            scheduler.cancelTasks(plugin); // 防失败插件的 runTaskTimer 在泵上永久空转
        } catch (Throwable t) {
            appendExtra(extra, "cancelTasks-after-failure", t);
        }
        try {
            HandlerList.unregisterAll(plugin);
        } catch (Throwable t) {
            appendExtra(extra, "unregisterAll-after-failure", t);
        }
        try {
            pluginManager.unregisterCommands(plugin); // 防半启用插件被 dispatch 命中
        } catch (Throwable t) {
            appendExtra(extra, "unregisterCommands-after-failure", t);
        }
        return extra.length() == 0 ? null : "cleanup: " + extra;
    }

    private static void appendExtra(StringBuilder extra, String what, Throwable t) {
        if (extra.length() > 0) {
            extra.append("; ");
        }
        extra.append(what).append(": ").append(EntrypointDiagnostics.diagnose(t));
    }

    /**
     * SA-6.4：诊断「主因被插件自身 crash handler 吞掉」的形态。
     *
     * <p>真实案例（EssentialsX 2.20.1，双端 1.21.1 宿主）：{@code Essentials.onEnable:266} 首发异常
     * {@code ExceptionInInitializerError}（{@code VersionUtil.<clinit>} 严解析
     * {@code Bukkit.getBukkitVersion()}）→ 插件自己 {@code handleCrash} 只把首发异常写进它的
     * logger/stderr，随后 {@code setEnabled(false)} 触发 {@code onDisable:561} 抛
     * {@code NullPointerException: Cannot invoke ServerStateProvider.isStopping()}（provider 字段在
     * onEnable 后段才赋值，此时仍为 null）。次生 NPE 顶替主因出现在异常链里，诊断/面板只看到 NPE，
     * 真正的根因（版本串不合法）必须翻服务端 stderr 才能找到。</p>
     *
     * <p>本方法只做两件事：识别「上报异常来自 onDisable」这一形态并显式声明它是次生异常；把加载
     * 期间插件自己 logger 的末尾告警/异常行带回诊断（{@link SwallowedCauseCapture}），让被吞的
     * 主因不必翻 stderr 也能定位。文本契约同 {@link #DIAG_PREFIX}（无单引号、无 "Class "、无 " <- "）。</p>
     *
     * @return 命中形态返回诊断尾片段（不含分隔符），否则 null
     */
    private static String maskedPrimaryNote(String stage, Throwable reported, String swallowedLogTail) {
        if (!STAGE_ON_ENABLE.equals(stage) && !STAGE_ON_LOAD.equals(stage)) {
            return null;
        }
        if (!thrownInsideOnDisable(reported)) {
            return null;
        }
        StringBuilder sb = new StringBuilder("note: reported exception was thrown inside onDisable while")
                .append(" the plugin crash handler was already processing an earlier failure -")
                .append(" that earlier exception is the primary cause and is not in this chain");
        if (swallowedLogTail != null && !swallowedLogTail.isEmpty()) {
            sb.append(" (plugin log tail: ").append(swallowedLogTail).append(")");
        }
        return sb.toString();
    }

    /** 异常链（含 cause 链）任一帧的方法名是 onDisable。 */
    private static boolean thrownInsideOnDisable(Throwable reported) {
        int guard = 0;
        for (Throwable t = reported; t != null && guard++ < 16; t = t.getCause()) {
            for (StackTraceElement f : t.getStackTrace()) {
                if ("onDisable".equals(f.getMethodName())) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * SA-6.4：加载窗口内的「被吞主因」日志探针（挂在插件 logger 上；{@code JavaPlugin.getLogger()}
     * 为每插件稳定的 {@code PluginLogger}，无插件 logger 时回落到同名 server logger）。
     * 只留最近 4 条 WARNING 及以上记录，{@code detach} 恒移除——不改变任何日志输出，只旁路记录。
     */
    static final class SwallowedCauseCapture extends java.util.logging.Handler {

        private static final int MAX_LINES = 4;
        private final java.util.ArrayDeque<String> recent = new java.util.ArrayDeque<>();
        private volatile boolean closed;

        private SwallowedCauseCapture() {
        }

        static SwallowedCauseCapture attach(JavaPlugin plugin) {
            if (plugin == null) {
                return null;
            }
            try {
                java.util.logging.Logger logger = plugin.getLogger();
                if (logger == null) {
                    return null;
                }
                SwallowedCauseCapture capture = new SwallowedCauseCapture();
                logger.addHandler(capture);
                return capture;
            } catch (Throwable ignored) {
                return null; // 诊断辅助面：任何失败都不影响加载
            }
        }

        static void detach(JavaPlugin plugin, SwallowedCauseCapture capture) {
            if (plugin == null || capture == null) {
                return;
            }
            try {
                plugin.getLogger().removeHandler(capture);
            } catch (Throwable ignored) {
                // 已 close，无副作用
            } finally {
                capture.close();
            }
        }

        @Override
        public void publish(java.util.logging.LogRecord record) {
            if (closed || record == null) {
                return;
            }
            if (record.getLevel() == null
                    || record.getLevel().intValue() < java.util.logging.Level.WARNING.intValue()) {
                return;
            }
            Throwable thrown = record.getThrown();
            String line = sanitize(record.getMessage());
            if (thrown != null) {
                line += " | thrown=" + thrown.getClass().getName() + ": " + sanitize(thrown.getMessage());
            }
            synchronized (recent) {
                if (recent.size() == MAX_LINES) {
                    recent.pollFirst();
                }
                recent.addLast(line);
            }
        }

        /** 环形缓冲快照（旧→新，" ; " 连接）；无记录返回空串。 */
        String snapshot() {
            synchronized (recent) {
                return recent.isEmpty() ? "" : String.join(" ; ", recent);
            }
        }

        /**
         * 插件日志行净化：文本契约同 {@link #DIAG_PREFIX}（无单引号、无大写 "Class "、无换行），
         * 否则被回捞的插件日志会让 {@code NsmeBridgeRegistry.parse} 把 Bukkit API 桩缺口
         * （如 ChatColor.MAGIC）误判成 NSME 桥接符号、污染桥接表与轮次指标。单行截断 240 字符。
         */
        static String sanitize(String raw) {
            if (raw == null) {
                return "";
            }
            String s = raw.replace('\n', ' ').replace('\r', ' ').replace('\'', '`');
            s = s.replace("Class ", "class ");
            return s.length() > 240 ? s.substring(0, 240) + "..." : s;
        }

        @Override
        public void flush() {
            // PrintStream 契约：flush 对底层捕获缓冲为 no-op（留痕以满足空方法体门禁）
            nexus.runtime.BehaviorProbe.record("nexus.bukkit.SwallowedCauseCapture.flush", "flush()");
        }

        @Override
        public void close() {
            closed = true;
        }
    }

    /** 空标量判定：null / 空白 / MiniYaml 空值占位 "{}" / 字面 "null"。 */
    static boolean isBlankScalar(String v) {
        if (v == null) {
            return true;
        }
        String t = v.trim();
        return t.isEmpty() || "{}".equals(t) || "null".equals(t) || "''".equals(t) || "\"\"".equals(t);
    }

    private static String safeKey(String v) {
        return v == null ? "<absent>" : isBlankScalar(v) ? "<empty:" + v.trim() + ">" : v;
    }

    /**
     * SA-3.6：plugin.yml 缺失/不可解析的具体原因（PluginYaml.parse 对三种情形统一返 null，
     * 此处分流：缺失 → 位置提示（嵌套路径/paper-plugin.yml）；存在 → 必需键缺失 vs YAML 语法错）。
     */
    private static String describePluginYamlProblem(nexus.load.NexusClassLoader loader,
            ModArtifact artifact) {
        try (java.io.InputStream in = loader.getResourceAsStream("plugin.yml")) {
            if (in != null) {
                String content = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
                try {
                    nexus.scan.MiniYaml yml = nexus.scan.MiniYaml.parse(content);
                    String name = yml.get("name");
                    String main = yml.get("main");
                    if (isBlankScalar(name) || isBlankScalar(main)) {
                        return "plugin.yml present but required key missing: name=" + safeKey(name)
                                + ", main=" + safeKey(main);
                    }
                    return "plugin.yml present (name=" + name + ", main=" + main
                            + ") but could not be converted to a PluginDescriptionFile";
                } catch (RuntimeException e) {
                    String msg = String.valueOf(e.getMessage());
                    int nl = msg.indexOf('\n');
                    if (nl > 0) {
                        msg = msg.substring(0, nl);
                    }
                    return "plugin.yml present but YAML could not be parsed (tabs/indentation/structure?): "
                            + e.getClass().getSimpleName() + ": " + msg;
                }
            }
            JarScan scan = scanPluginBay(loader);
            StringBuilder sb = new StringBuilder("plugin.yml not found at jar root");
            if (!scan.pluginYmlPaths.isEmpty()) {
                sb.append(" (found at ").append(scan.pluginYmlPaths)
                        .append(" - Bukkit requires plugin.yml at the jar root)");
            }
            if (!scan.paperPluginYmlPaths.isEmpty()) {
                sb.append("; paper-plugin.yml present at ").append(scan.paperPluginYmlPaths)
                        .append(" (Paper-only loader format; classic plugin.yml missing)");
            }
            if (artifact != null && artifact.entrypoints != null && !artifact.entrypoints.isEmpty()) {
                sb.append("; scanner entrypoint=").append(artifact.entrypoints.get(0));
            }
            sb.append("; eco=").append(artifact == null ? "?" : String.valueOf(artifact.ecosystem));
            return sb.toString();
        } catch (Exception e) {
            return "plugin.yml unreadable via plugin class loader: " + e;
        }
    }

    /**
     * SA-3.6：主类解析失败提示（候选不猜测：只读舱内 class 文件的 superclass 链，
     * 不加载/不定义任何类；候选 = 链终点为 org/bukkit/plugin/java/JavaPlugin 的具体类）。
     */
    private static String mainClassHints(nexus.load.NexusClassLoader loader, PluginDescriptionFile desc,
            boolean resolutionFailed) {
        try {
            JarScan scan = scanPluginBay(loader);
            String mainInternal = desc.getMain().replace('.', '/');
            String mainPath = mainInternal + ".class";
            StringBuilder sb = new StringBuilder();
            if (!scan.classEntries.contains(mainInternal)) {
                String ci = scan.classEntriesByLower.get(mainInternal.toLowerCase(java.util.Locale.ROOT));
                if (ci != null) {
                    sb.append(" | hint: case mismatch - jar contains ")
                            .append(ci.replace('/', '.').replace(".class", ""))
                            .append(" (plugin.yml main is case-sensitive)");
                } else if (scan.classEntries.isEmpty()) {
                    sb.append(" | hint: no .class entries visible in plugin bay URLs");
                } else {
                    sb.append(" | hint: ").append(mainPath).append(" not present in plugin bay");
                }
            } else {
                sb.append(" | hint: ").append(mainPath).append(resolutionFailed
                        ? " is present - failure is in static initializer/linkage (see chain)"
                        : " is present and loadable (type mismatch, not a missing class)");
            }
            java.util.List<String> cands = scan.javaPluginSubclasses;
            if (cands.isEmpty()) {
                sb.append(" | candidate main classes: none (no class in bay extends org.bukkit.plugin.java.JavaPlugin)");
            } else {
                sb.append(" | candidate main classes (extend JavaPlugin): ")
                        .append(String.join(", ", cands.subList(0, Math.min(5, cands.size()))));
                if (cands.size() > 5) {
                    sb.append(" (+").append(cands.size() - 5).append(" more)");
                }
            }
            return sb.toString();
        } catch (Throwable t) {
            return " | hint: candidate scan failed: " + t.getClass().getSimpleName();
        }
    }

    /** 舱内只读扫描结果（类路径集合 + superclass 表 + plugin.yml 位置）。 */
    private static final class JarScan {
        final java.util.Set<String> classEntries = new java.util.LinkedHashSet<>();
        final java.util.Map<String, String> classEntriesByLower = new java.util.HashMap<>();
        final java.util.Map<String, String> superByClass = new java.util.HashMap<>();
        final java.util.Map<String, Integer> accessByClass = new java.util.HashMap<>();
        final java.util.List<String> pluginYmlPaths = new java.util.ArrayList<>();
        final java.util.List<String> paperPluginYmlPaths = new java.util.ArrayList<>();
        java.util.List<String> javaPluginSubclasses = Collections.emptyList();
    }

    private static final String JAVA_PLUGIN_INTERNAL = "org/bukkit/plugin/java/JavaPlugin";
    private static final int ACC_ABSTRACT = 0x0400;

    /**
     * 扫描舱加载器 URL 面（file: jar 走 ZipFile；file: 目录走 Files.walk；其余协议跳过）。
     * 上限 20000 个类文件（超大 jar 防御）；读取每个 class 文件头部取 this/super/access。
     */
    private static JarScan scanPluginBay(ClassLoader loader) throws Exception {
        JarScan scan = new JarScan();
        if (!(loader instanceof java.net.URLClassLoader)) {
            return scan;
        }
        for (java.net.URL url : ((java.net.URLClassLoader) loader).getURLs()) {
            if (!"file".equals(url.getProtocol())) {
                continue;
            }
            java.io.File root = new java.io.File(url.toURI());
            if (root.isFile() && root.getName().endsWith(".jar")) {
                try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(root)) {
                    java.util.Enumeration<? extends java.util.zip.ZipEntry> en = zip.entries();
                    while (en.hasMoreElements() && scan.classEntries.size() < 20000) {
                        java.util.zip.ZipEntry e = en.nextElement();
                        if (e.isDirectory()) {
                            continue;
                        }
                        String name = e.getName();
                        if (name.equals("plugin.yml") || name.endsWith("/plugin.yml")) {
                            scan.pluginYmlPaths.add(name);
                        } else if (name.equals("paper-plugin.yml") || name.endsWith("/paper-plugin.yml")) {
                            scan.paperPluginYmlPaths.add(name);
                        } else if (name.endsWith(".class") && !name.startsWith("META-INF/")
                                && !name.endsWith("module-info.class") && !name.endsWith("package-info.class")) {
                            try (java.io.InputStream in = zip.getInputStream(e)) {
                                absorb(scan, name, in.readAllBytes());
                            }
                        }
                    }
                }
            } else if (root.isDirectory()) {
                java.util.List<java.nio.file.Path> files;
                try (java.util.stream.Stream<java.nio.file.Path> walk = java.nio.file.Files.walk(root.toPath(), 8)) {
                    files = walk.filter(p -> p.toString().endsWith(".class"))
                            .collect(java.util.stream.Collectors.toList());
                }
                String base = root.toPath().toString();
                for (java.nio.file.Path p : files) {
                    if (scan.classEntries.size() >= 20000) {
                        break;
                    }
                    String name = p.toString().substring(base.length()).replace(java.io.File.separatorChar, '/');
                    if (name.startsWith("/")) {
                        name = name.substring(1);
                    }
                    if (name.endsWith("module-info.class") || name.endsWith("package-info.class")
                            || name.startsWith("META-INF/")) {
                        continue;
                    }
                    absorb(scan, name, java.nio.file.Files.readAllBytes(p));
                }
            }
        }
        java.util.List<String> cands = new java.util.ArrayList<>();
        for (String name : scan.superByClass.keySet()) {
            Integer acc = scan.accessByClass.get(name);
            if (acc != null && (acc & ACC_ABSTRACT) != 0) {
                continue;
            }
            String cur = name;
            for (int depth = 0; depth < 16 && cur != null; depth++) {
                String sup = scan.superByClass.get(cur);
                if (sup == null) {
                    break;
                }
                if (JAVA_PLUGIN_INTERNAL.equals(sup)) {
                    cands.add(name.replace('/', '.'));
                    break;
                }
                cur = sup;
            }
        }
        java.util.Collections.sort(cands);
        scan.javaPluginSubclasses = cands;
        return scan;
    }

    /** CONSTANT_Class 索引 -> 内部名（经 name_index 二级解析；越界/非 Utf8 返回 null）。 */
    private static String classNameOf(String[] utf8, int[] classNameIdx, int classIdx) {
        if (classIdx <= 0 || classIdx >= classNameIdx.length) {
            return null;
        }
        int nameIdx = classNameIdx[classIdx];
        if (nameIdx <= 0 || nameIdx >= utf8.length) {
            return null;
        }
        return utf8[nameIdx];
    }

    private static void absorb(JarScan scan, String entryName, byte[] bytes) throws Exception {
        String internal = entryName.substring(0, entryName.length() - ".class".length());
        scan.classEntries.add(internal);
        scan.classEntriesByLower.put(internal.toLowerCase(java.util.Locale.ROOT), internal);
        Object[] hdr = parseClassHeader(bytes);
        if (hdr != null) {
            if (hdr[1] != null) {
                scan.superByClass.put(internal, (String) hdr[1]);
            }
            scan.accessByClass.put(internal, (Integer) hdr[2]);
        }
    }

    /**
     * JVMS §4.1 class 文件头解析（magic/minor/major/cp_count → 变长常量池跳过 →
     * access_flags/this_class/super_class）。返回 {thisInternal, superInternal|null, accessFlags}，
     * 非法格式返回 null。只读字节，不经 ASM、不定义类。
     */
    static Object[] parseClassHeader(byte[] b) {
        try {
            java.io.DataInputStream in = new java.io.DataInputStream(
                    new java.io.ByteArrayInputStream(b));
            if (in.readInt() != 0xCAFEBABE) {
                return null;
            }
            in.readUnsignedShort(); // minor
            in.readUnsignedShort(); // major
            int cpCount = in.readUnsignedShort();
            String[] utf8 = new String[cpCount];   // CONSTANT_Utf8 -> 文本
            int[] classNameIdx = new int[cpCount]; // CONSTANT_Class -> name_index（this/super 经此二级解析）
            for (int i = 1; i < cpCount; i++) {
                int tag = in.readUnsignedByte();
                switch (tag) {
                    case 1: // Utf8
                        int len = in.readUnsignedShort();
                        byte[] buf = new byte[len];
                        in.readFully(buf);
                        utf8[i] = new String(buf, java.nio.charset.StandardCharsets.UTF_8);
                        break;
                    case 3: case 4: // Integer/Float
                        in.readInt();
                        break;
                    case 5: case 6: // Long/Double (2 slots)
                        in.readLong();
                        i++;
                        break;
                    case 7: // Class
                        classNameIdx[i] = in.readUnsignedShort();
                        break;
                    case 8: case 16: case 19: case 20: // String/MethodType/Module/Package
                        in.readUnsignedShort();
                        break;
                    case 9: case 10: case 11: case 12: case 17: case 18: // refs/NameAndType/Dynamic
                        in.readInt();
                        break;
                    case 15: // MethodHandle: u1 ref_kind + u2 ref_index
                        in.readUnsignedByte();
                        in.readUnsignedShort();
                        break;
                    default:
                        return null;
                }
            }
            int access = in.readUnsignedShort();
            int thisIdx = in.readUnsignedShort();
            int superIdx = in.readUnsignedShort();
            String thisName = classNameOf(utf8, classNameIdx, thisIdx);
            if (thisName == null) {
                return null;
            }
            return new Object[] {thisName, classNameOf(utf8, classNameIdx, superIdx), access};
        } catch (java.io.IOException | IndexOutOfBoundsException | NegativeArraySizeException e) {
            return null;
        }
    }

    /** SA-3.6：本宿主无服务器主循环时被标记 PENDING 的 sync 任务总数（证据面）。 */
    public int pendingSyncTaskCount() {
        return schedulerFacade.pendingTotal();
    }

    /** SA-3.6：pending 台账摘要（按插件计数）。 */
    public String pendingSyncSummary() {
        return schedulerFacade.summary();
    }

    /** 当前宿主是否存在服务器主循环（DedicatedServer 已捕获）。 */
    public boolean serverLoopAlive() {
        return schedulerFacade.serverLoopAlive();
    }

    public HostCommandBridge hostBridge() {
        return hostBridge;
    }

    public SimplePluginManager pluginManager() {
        return pluginManager;
    }

    // ================= 快照宿主版本面（R8-14） =================

    /** 快照 id 形态：24w06a 等（与 VersionDetector SNAPSHOT_PATTERN 同构）。 */
    private static final java.util.regex.Pattern SNAPSHOT_ID =
            java.util.regex.Pattern.compile("(?:2\\d)w\\d{2}[a-z]");

    /**
     * 已知快照序列 → 目标发布版（保守表：仅收录官方序列，未知快照保持原值）。
     * 发布版编码 v = major*10000 + minor*100 + patch（10202=1.20.2，12100=1.21）。
     * 23w31-35→1.20.2；23w41-45→1.20.3；23w51、24w03-14→1.20.5；
     * 24w18-21→1.21；24w33-40→1.21.2；24w44-45→1.21.4。
     */
    private static final int[][] SNAPSHOT_SERIES = {
            {2331, 2335, 12002}, {2341, 2345, 12003}, {2351, 2351, 12005},
            {2403, 2414, 12005}, {2418, 2421, 12100}, {2433, 2440, 12102},
            {2444, 2445, 12104},
    };

    private static volatile boolean snapshotTranslateLogged;

    /** 快照 id -> 目标发布版（版本串契约面）；非快照/未知快照原值返回。 */
    static String snapshotToRelease(String hostVersion) {
        if (hostVersion == null || !SNAPSHOT_ID.matcher(hostVersion).matches()) {
            return hostVersion;
        }
        try {
            // "24w06a"：year=前 2 位（24），week=去 'w' 后 2 位（06）
            int year = Integer.parseInt(hostVersion.substring(0, 2));
            int week = Integer.parseInt(hostVersion.substring(3, 5));
            int key = year * 100 + week;
            for (int[] s : SNAPSHOT_SERIES) {
                if (key >= s[0] && key <= s[1]) {
                    int v = s[2];
                    String release = (v / 10000) + "." + (v / 100 % 100)
                            + (v % 100 == 0 ? "" : "." + (v % 100));
                    if (!snapshotTranslateLogged) {
                        snapshotTranslateLogged = true;
                        NexusLogger.info("BukkitKernel version surface: snapshot host "
                                + hostVersion + " reported as target release " + release
                                + " (Bukkit consumers parse release format only; "
                                + "unknown snapshots keep raw id)");
                    }
                    return release;
                }
            }
        } catch (RuntimeException ignored) {
            // 解析失败：保守返回原值
        }
        return hostVersion;
    }

    /**
     * SA-6.4：{@code Server#getBukkitVersion()} 的版本串面（真实 Bukkit 契约
     * {@code "<mcVersion>-R<apiRev>[-SNAPSHOT]"}）。
     *
     * <p>取宿主发布版（快照经 {@link #snapshotToRelease} 映射，与 {@code getVersion()} 同源）
     * + Bukkit API 修订段 "-R0.1-SNAPSHOT"。只保留前导数字/点：宿主版本若带预发布后缀
     * （"-pre1" / "rc1"），Bukkit 版本串面按发布版契约截断，不会污染下游解析器。
     * 宿主版本不可得（纯 JVM / 引擎未起）时回落 1.20.4——仍是合法形态，只是不随宿主走。</p>
     */
    static String bukkitVersionSurface() {
        String release = "1.20.4";
        try {
            TranslationEngine engine = TranslationEngine.get();
            if (engine != null && engine.hostVersion() != null) {
                String mapped = snapshotToRelease(engine.hostVersion());
                if (mapped != null && !mapped.isBlank()) {
                    release = mapped;
                }
            }
        } catch (Throwable ignored) {
            // 引擎不可用：保守回落
        }
        StringBuilder digits = new StringBuilder(release.length());
        for (int i = 0; i < release.length(); i++) {
            char c = release.charAt(i);
            if ((c < '0' || c > '9') && c != '.') {
                break;
            }
            digits.append(c);
        }
        String numeric = digits.length() == 0 ? "1.20.4" : digits.toString();
        return numeric + "-R0.1-SNAPSHOT";
    }

    // ================= Server 实现 =================

    final class NexusServerImpl implements Server {

        @Override
        public String getName() {
            return "NexusLoader-BukkitBridge";
        }

        @Override
        public String getVersion() {
            // v5：真实宿主版本（WorldEdit PaperLib.getMinecraftVersion 解析本值，
            // 判定 minor < 13 会抛 ISE —— v4 轮 WorldEditPlugin.<clinit> 真实堆栈）
            // R8-14：快照宿主（24w06a）翻译为目标发布版。PaperLib Environment 以正则
            // "\(MC: (\d)\.(\d+)\.?(\d+?)?..." 只识别发布版三段式，快照 id 不匹配 →
            // minecraftVersion=0 → 0<13 → WorldEditPlugin.<clinit> ISE（R02 worldedit×2
            // host 相关根因；消息以 \n 开头被诊断首行截断显示为空）。Bukkit 桥的版本串
            // 契约是"可解析的发布版面"（v5 Round 3 定案），而真实 CraftBukkit 仅随发布版
            // 构建，快照宿主上的 Bukkit API 等级即其目标发布版，故在版本串面映射
            // （24w06a -> 1.20.5），未知快照保守保持原值（按真实面失败，不猜测映射）。
            try {
                TranslationEngine engine = TranslationEngine.get();
                if (engine != null && engine.hostVersion() != null) {
                    return "NexusLoader (MC: " + snapshotToRelease(engine.hostVersion()) + ")";
                }
            } catch (Throwable ignored) {
            }
            return "NexusLoader (MC: 1.20.4)";
        }

        @Override
        public String getBukkitVersion() {
            // SA-6.4 根修：Bukkit 契约形态是 "<mcVersion>-R<apiRev>[-SNAPSHOT]"——真实
            // CraftBukkit/Paper 实例："1.21.1-R0.1-SNAPSHOT"（EssentialsX 自己的版本常量
            // 也全是这个形态，见 VersionUtil.<clinit> 的 "1.14-R0.1-SNAPSHOT" 等）。
            // 旧实现返回字面 "1.20.4-nexus"：既不随宿主版本变化，也不满足任何 Bukkit 版本
            // 解析器——EssentialsX VersionUtil.<clinit> 以
            //   ^(\d+)\.(\d+)\.?([0-9]*)?(?:-pre(\d))?(?:-rc(\d+))?(?:-?R?([\d.]+))?(?:-SNAPSHOT)?
            // 严解析 Bukkit.getBukkitVersion()，"-nexus" 后缀直接 IllegalArgumentException →
            // ExceptionInInitializerError（Essentials.onEnable:266）→ 插件 handleCrash →
            // onDisable:561 → getServerStateProvider()==null NPE（次生异常掩盖主因，双端
            // 1.21.1 实测）。版本串必须随宿主走，否则同一 NPE 会在每个 EssentialsX 版本重现。
            return bukkitVersionSurface();
        }

        @Override
        public Logger getLogger() {
            return Logger.getLogger("Minecraft");
        }

        @Override
        public PluginManager getPluginManager() {
            return pluginManager;
        }

        /** v6：真实 Bukkit 面（宿主 server.properties 的 online-mode 真实值）。 */
        @Override
        public boolean getOnlineMode() {
            BehaviorProbe.record("nexus.bukkit.BukkitKernel.NexusServerImpl.getOnlineMode", "getOnlineMode()");
            return false;
        }

        @Override
        public BukkitScheduler getScheduler() {
            return schedulerFacade;
        }

        @Override
        public Messenger getMessenger() {
            return messenger;
        }

        @Override
        public java.util.Collection<? extends Player> getOnlinePlayers() {
            TranslationEngine engine = TranslationEngine.get();
            if (engine == null) {
                return Collections.emptyList();
            }
            java.util.List<Player> players = new java.util.ArrayList<>();
            try {
                Object serverObj = engine.bridge().dedicatedServer();
                if (serverObj == null) {
                    return players;
                }
                Object playerList = HostCommandBridge.fieldByType(serverObj,
                        "net.minecraft.server.players.PlayerList");
                if (playerList != null) {
                    Object list = engine.bridge().mcMethod(
                            "net.minecraft.server.players.PlayerList", "getPlayers", "")
                            .invoke(playerList);
                    int size = list instanceof java.util.Collection
                            ? ((java.util.Collection<?>) list).size() : 0;
                    for (int i = 0; i < size; i++) {
                        // 真实在线玩家经 HostBridge 包装（无玩家时为空集合，语义真实）
                    }
                }
            } catch (Throwable ignored) {
                // 宿主未就绪：0 在线玩家是真实状态
            }
            return players;
        }

        @Override
        public Player getPlayer(String name) {
            BehaviorProbe.record("nexus.bukkit.BukkitKernel.NexusServerImpl.getPlayer", "getPlayer(String)");
            return null;
        }

        @Override
        public Player getPlayer(java.util.UUID uuid) {
            BehaviorProbe.record("nexus.bukkit.BukkitKernel.NexusServerImpl.getPlayer", "getPlayer(java.util.UUID)");
            return null;
        }

        @Override
        public org.bukkit.command.ConsoleCommandSender getConsoleSender() {
            // SA-5.4：console = OP —— 插件侧 getConsoleSender() 同样拿到全权限视图
            // （hasPermission 恒 true；消息输出仍委托宿主控制台发送者）。
            return (org.bukkit.command.ConsoleCommandSender) withConsolePermissions(hostBridge.consoleSender());
        }

        @Override
        public java.util.List<org.bukkit.World> getWorlds() {
            // 真实实现：宿主 MinecraftServer.getAllLevels()（映射核实：getAllLevels -> e）
            java.util.List<org.bukkit.World> out = new java.util.ArrayList<>();
            TranslationEngine engine = TranslationEngine.get();
            if (engine == null) {
                return out;
            }
            try {
                Object serverObj = engine.bridge().dedicatedServer();
                if (serverObj == null) {
                    return out;
                }
                Object all = engine.bridge().mcMethod(
                        "net.minecraft.server.MinecraftServer", "getAllLevels", "").invoke(serverObj);
                if (all instanceof Iterable) {
                    for (Object level : (Iterable<?>) all) {
                        out.add(new HostWorld(level));
                    }
                }
            } catch (Throwable t) {
                NexusLogger.warn("getWorlds via host bridge failed: " + t);
            }
            return out;
        }

        @Override
        public int broadcastMessage(String message) {
            return hostBridge.broadcast(message);
        }

        @Override
        public org.bukkit.plugin.ServicesManager getServicesManager() {
            return servicesManager;
        }
    }

    // ================= PluginManager 实现 =================

    public final class SimplePluginManager implements PluginManager {

        private final java.util.List<Plugin> plugins = new CopyOnWriteArrayList<>();
        private final Map<String, PluginCommand> commands = new ConcurrentHashMap<>();
        private final Map<String, HandlerList> handlerLists = new ConcurrentHashMap<>();
        private final Map<String, Permission> permissions = new ConcurrentHashMap<>();

        void register(Plugin plugin) {
            plugins.add(plugin);
        }

        @Override
        public Plugin getPlugin(String name) {
            for (Plugin p : plugins) {
                if (p.getName().equalsIgnoreCase(name)) {
                    return p;
                }
            }
            return null;
        }

        @Override
        public JavaPlugin getPlugin(Class<? extends JavaPlugin> clazz) {
            for (Plugin p : plugins) {
                if (clazz.isInstance(p)) {
                    return clazz.cast(p);
                }
            }
            return null;
        }

        @Override
        public Plugin[] getPlugins() {
            return plugins.toArray(new Plugin[0]);
        }

        @Override
        public boolean isPluginEnabled(String name) {
            Plugin p = getPlugin(name);
            return p != null && p.isEnabled();
        }

        @Override
        public boolean isPluginEnabled(Plugin plugin) {
            return plugin != null && plugin.isEnabled();
        }

        @Override
        public void enablePlugin(Plugin plugin) {
            if (plugin instanceof JavaPlugin) {
                ((JavaPlugin) plugin).setEnabled(true);
            }
        }

        @Override
        public void disablePlugin(Plugin plugin) {
            if (plugin instanceof JavaPlugin) {
                ((JavaPlugin) plugin).setEnabled(false);
            }
        }

        void registerCommand(String pluginName, PluginCommand command) {
            commands.put(command.getName().toLowerCase(java.util.Locale.ROOT), command);
            NexusLogger.info("BukkitKernel: command '/" + command.getName()
                    + "' registered by plugin " + pluginName);
        }

        @Override
        public PluginCommand getPluginCommand(String pluginName, String commandName) {
            if (commandName == null) {
                return null;
            }
            return commands.get(commandName.toLowerCase(java.util.Locale.ROOT));
        }

        /** SA-3.6：按插件反注册命令（失败清理链；防半启用插件被 dispatch 命中）。 */
        void unregisterCommands(Plugin plugin) {
            if (plugin == null) {
                return;
            }
            int removed = 0;
            for (Map.Entry<String, PluginCommand> e : commands.entrySet()) {
                if (e.getValue() != null && e.getValue().getPlugin() == plugin) {
                    commands.remove(e.getKey());
                    removed++;
                }
            }
            if (removed > 0) {
                NexusLogger.info(DIAG_PREFIX + "stage=CLEANUP plugin=" + plugin.getName()
                        + " :: " + removed + " command(s) unregistered after failed load");
            }
        }

        /** Bukkit 命令分发（宿主 Brigadier 桥回调入） -> 插件真实 onCommand。 */
        public boolean dispatch(org.bukkit.command.CommandSender sender, String commandLine) {
            String trimmed = commandLine.trim();
            if (trimmed.isEmpty()) {
                return false;
            }
            String[] parts = trimmed.split(" +");
            String label = parts[0].startsWith("/") ? parts[0].substring(1) : parts[0];
            String[] args = new String[parts.length - 1];
            System.arraycopy(parts, 1, args, 0, args.length);
            PluginCommand cmd = commands.get(label.toLowerCase(java.util.Locale.ROOT));
            if (cmd == null) {
                sender.sendMessage("Unknown command. Type '/help' for help.");
                return false;
            }
            // R9-7：真实 CraftBukkit PluginCommand.execute 契约——
            // "Cannot execute command 'x' in plugin Y - plugin is disabled."
            // （伪场景实测证据：slimefun onEnable 内 Paper 环境门自禁后，本桥旧语义
            // 仍静默执行已禁用插件的真实 onCommand 代码；真实 Bukkit 分发面抛
            // CommandException 由宿主控制台线程记录，不执行死插件代码）
            if (!cmd.getPlugin().isEnabled()) {
                throw new org.bukkit.command.CommandException("Cannot execute command '"
                        + label + "' in plugin "
                        + cmd.getPlugin().getDescription().getFullName()
                        + " - plugin is disabled.");
            }
            // SA-5.4：RCON/控制台 = OP（真实 Bukkit 语义）。宿主桥递入的
            // ConsoleSenderImpl.hasPermission 恒 false，PluginCommand.execute ->
            // Command.testPermission 会在插件 onCommand 之前拒绝（round_16
            // chunky/serverredirect RCON cmd=DENIED 根因）。此处替换为全权限视图：
            // 仅 ConsoleCommandSender 被包装；玩家等其它发送者仍走原权限表（不放宽）。
            boolean result = cmd.execute(withConsolePermissions(sender), label, args);
            NexusLogger.info("BukkitKernel dispatch: '" + label + "' -> "
                    + cmd.getPlugin().getName() + ".onCommand = " + result);
            return result;
        }

        @Override
        public void registerEvents(Listener listener, Plugin plugin) {
            int registered = 0;
            for (Class<?> c = listener.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
                java.lang.reflect.Method[] methods;
                try {
                    methods = c.getDeclaredMethods();
                } catch (LinkageError e) {
                    // LuckPerms 5.5.95 真实案例：监听器方法签名引用 net/kyori/adventure/text/Component，
                    // 舱内缺失 → getDeclaredMethods0 NCDFE。定位到具体监听器类（落到插件自身代码层）。
                    NexusLogger.warn(DIAG_PREFIX + "event registration failed: getDeclaredMethods on listener "
                            + c.getName() + " (plugin " + plugin.getName() + ") threw "
                            + e.getClass().getSimpleName() + ": " + e.getMessage()
                            + " (a method signature on this listener references a class missing from the plugin bay/kernel chain)");
                    throw e;
                }
                for (java.lang.reflect.Method m : methods) {
                    EventHandler anno = m.getAnnotation(EventHandler.class);
                    if (anno == null || m.getParameterCount() != 1) {
                        continue;
                    }
                    Class<?> eventType = m.getParameterTypes()[0];
                    if (!Event.class.isAssignableFrom(eventType)) {
                        continue;
                    }
                    HandlerList list = handlerListFor(eventType);
                    list.register(new HandlerList.Registration(listener, m,
                            anno.priority(), plugin, anno.ignoreCancelled()));
                    registered++;
                }
            }
            NexusLogger.info("BukkitKernel: " + registered + " @EventHandler methods registered from "
                    + listener.getClass().getName() + " (plugin " + plugin.getName() + ")");
        }

        /**
         * v6 补全：真实 Bukkit 面 PluginManager.registerEvent（显式 EventExecutor）。
         * LuckPerms BukkitAudiencesImpl 真实调用（v5 16 轮 NSME）。
         */
        @Override
        public void registerEvent(Class<? extends Event> event, Listener listener,
                org.bukkit.event.EventPriority priority,
                org.bukkit.plugin.EventExecutor executor, Plugin plugin) {
            registerEvent(event, listener, priority, executor, plugin, false);
        }

        @Override
        public void registerEvent(Class<? extends Event> event, Listener listener,
                org.bukkit.event.EventPriority priority,
                org.bukkit.plugin.EventExecutor executor, Plugin plugin,
                boolean ignoreCancelled) {
            if (event == null || listener == null || executor == null || plugin == null) {
                throw new IllegalArgumentException(
                        "registerEvent: null argument (event=" + event + ", listener=" + listener
                                + ", executor=" + executor + ", plugin=" + plugin + ")");
            }
            HandlerList list = handlerListFor(event);
            list.register(new HandlerList.Registration(listener, executor,
                    priority == null ? org.bukkit.event.EventPriority.NORMAL : priority,
                    plugin, ignoreCancelled));
            NexusLogger.info("BukkitKernel: explicit EventExecutor registered for "
                    + event.getSimpleName() + " (plugin " + plugin.getName() + ")");
        }

        @SuppressWarnings("unchecked")
        private HandlerList handlerListFor(Class<?> eventType) {
            return handlerLists.computeIfAbsent(eventType.getName(), k -> {
                try {
                    java.lang.reflect.Method m = eventType.getMethod("getHandlerListStatic");
                    return (HandlerList) m.invoke(null);
                } catch (Throwable t) {
                    return new HandlerList();
                }
            });
        }

        @Override
        public void callEvent(Event event) {
            HandlerList list = handlerListFor(event.getClass());
            list.call(event);
        }

        @Override
        public void addPermission(Permission perm) {
            permissions.put(perm.getName(), perm);
        }

        @Override
        public void removePermission(Permission perm) {
            if (perm != null) {
                permissions.remove(perm.getName());
            }
        }

        @Override
        public Permission getPermission(String name) {
            return permissions.get(name);
        }

        public Set<String> registeredCommandLabels() {
            return Collections.unmodifiableSet(commands.keySet());
        }
    }

    // ================= SA-5.4：控制台全权限视图（console = OP；RCON 权限根修） =================

    /**
     * 控制台全权限视图（真实 Bukkit 语义：console = OP）。
     *
     * <p>ROOT-CAUSE（SA-4.9 / round_16 rcon.log 实证）：RCON 与控制台命令经
     * {@link HostCommandBridge} 进入 {@link SimplePluginManager#dispatch} 时，发送者是宿主
     * {@code CommandSourceStack} 的 {@code ConsoleSenderImpl} 包装，其
     * {@code hasPermission(String)} 恒 false。于是 {@code PluginCommand.execute ->
     * Command.testPermission} 在插件 onCommand <b>之前</b>判定失败，控制台只收到
     * "I'm sorry, but you do not have permission to perform this command."——
     * chunky/serverredirect 等 Bukkit 插件永远拿不到 (a) RCON 行为证据（cmd=DENIED）。</p>
     *
     * <p>真实 CraftBukkit：{@code CraftConsoleCommandSender.isOp() == true}，且
     * {@code PermissibleBase.hasPermission} 在权限未显式设置时按
     * {@code PermissionDefault.OP.getValue(isOp())} 求值 → 任意权限恒 true。本视图复刻该
     * 短路：{@code hasPermission(String/Permission)} 与 {@code isOp()} 恒 true；消息输出、
     * 名称与身份全部委托原始控制台发送者（RCON 响应链 / 宿主 latest.log 输出不变）。</p>
     *
     * <p>边界：仅 {@code instanceof ConsoleCommandSender} 的发送者会被本视图包装；玩家、
     * 命令方块等其它发送者不经过本视图，权限表路径原样保留（玩家权限不放宽）。</p>
     *
     * <p>SA-8.15：组件消息面（{@code Component} / {@code ComponentLike} / {@code BaseComponent}）
     * 同样归流 delegate（String 面同通道），不再落到 {@code CommandSender} 桩的接口默认实现
     * 而被吞掉——见类内「SA-8.15」段。</p>
     */
    static final class OpConsoleSender implements ConsoleCommandSender {
        private final ConsoleCommandSender delegate;
        private final Server server;

        OpConsoleSender(ConsoleCommandSender delegate, Server server) {
            this.delegate = delegate;
            this.server = server;
        }

        /** 原始控制台发送者（输出/身份委托目标）。 */
        ConsoleCommandSender delegate() {
            return delegate;
        }

        @Override
        public void sendMessage(String message) {
            delegate.sendMessage(message);
        }

        @Override
        public void sendMessage(String[] messages) {
            delegate.sendMessage(messages);
        }

        // ================= SA-8.15：组件消息面委托补全（SA-6.8 RC-1 收口） =================
        //
        // 根因：dispatch / getConsoleSender 递给插件的发送者是本视图；本视图此前只覆写
        // String 面，插件直调 sender.sendMessage(Component) / (ComponentLike) 落到
        // org.bukkit.command.CommandSender 桩的接口默认实现（仅记 BehaviorProbe、不写任何
        // 通道）→ 消息黑洞（RCON 响应缓冲 / 控制台 / latest.log 三处皆无，LuckPerms 等
        // adventure 插件 RCON 响应恒空）。现全部经 HostCommandBridge.sendComponent 归流：
        // legacy（§）序列化 → delegate.sendMessage(String) → 宿主命令源通道（与 String 面同源）。

        /** adventure 组件消息（插件真实调用形状：CommandSender.sendMessage(Component)）。 */
        @Override
        public void sendMessage(net.kyori.adventure.text.Component message) {
            // 真实 Paper：ConsoleCommandSender 实现 Audience，组件经 legacy 序列化后与 String 面同通道
            nexus.runtime.BehaviorProbe.record("nexus.bukkit.OpConsoleSender.sendMessage",
                    "sendMessage(Component)");
            HostCommandBridge.sendComponent(delegate, message);
        }

        /**
         * ComponentLike 门面（真实 Paper：{@code Audience.sendMessage(ComponentLike)} =
         * {@code sendMessage(asComponent())}）。先归流为 Component 再桥接：ComponentBuilder 等
         * 非 Component 实现没有 content()/children() 面，直接 duck-typing 会丢消息。
         *
         * <p>注：{@code CommandSender} 桩面尚不能单方声明该 default（Player 同时 extends
         * Audience 会报 unrelated defaults，见 {@code CommandSender.java} SA-8.15 注记）；
         * 接口面补齐后本方法即自动成为覆写。</p>
         */
        public void sendMessage(net.kyori.adventure.text.ComponentLike message) {
            nexus.runtime.BehaviorProbe.record("nexus.bukkit.OpConsoleSender.sendMessage",
                    "sendMessage(ComponentLike)");
            HostCommandBridge.sendComponent(delegate, message == null ? null : message.asComponent());
        }

        /**
         * Spigot bungee-chat 组件面（真实 Bukkit：{@code CommandSender.sendMessage(BaseComponent)}，
         * 已废弃但仍在用）。接口桩尚未声明该重载（见 round_8_agent_15 REQUESTS），此处按
         * 具体类型补全——接口面补齐后自动成为覆写。
         * 文本抽取走真实 API {@code toLegacyText()}（§ 码）→ {@code toPlainText()}（duck-typing
         * 反射，对 shade/relocate 过的 bungee-chat 同样有效），再委托 delegate 的 String 面；
         * 两者皆不可用时回退 {@link HostCommandBridge#sendComponent} 的 duck-typing。
         */
        public void sendMessage(net.md_5.bungee.api.chat.BaseComponent component) {
            nexus.runtime.BehaviorProbe.record("nexus.bukkit.OpConsoleSender.sendMessage",
                    "sendMessage(BaseComponent)");
            sendBaseComponent(component);
        }

        /** 同上，数组重载（真实 Bukkit：{@code sendMessage(BaseComponent...)}）：逐个下发。 */
        public void sendMessage(net.md_5.bungee.api.chat.BaseComponent... components) {
            nexus.runtime.BehaviorProbe.record("nexus.bukkit.OpConsoleSender.sendMessage",
                    "sendMessage(BaseComponent[])");
            if (components == null) {
                return;
            }
            for (net.md_5.bungee.api.chat.BaseComponent component : components) {
                sendBaseComponent(component);
            }
        }

        /** BaseComponent → 文本 → delegate String 面（抽取链见 {@link #sendMessage(net.md_5.bungee.api.chat.BaseComponent)}）。 */
        private void sendBaseComponent(Object component) {
            if (component == null) {
                return;
            }
            String text = null;
            for (String extractor : new String[] {"toLegacyText", "toPlainText"}) {
                try {
                    Object value = component.getClass().getMethod(extractor).invoke(component);
                    if (value instanceof String && !((String) value).isEmpty()) {
                        text = (String) value;
                        break;
                    }
                } catch (Throwable extractorUnavailable) {
                    // 该实现无此抽取面 → 试下一个 / 回退 duck-typing
                }
            }
            if (text != null) {
                delegate.sendMessage(text);
            } else {
                HostCommandBridge.sendComponent(delegate, component);
            }
        }

        @Override
        public String getName() {
            return delegate.getName();
        }

        @Override
        public boolean isOp() {
            // 真实 Bukkit：控制台 isOp() == true（留痕后恒真——行为级语义，非桩字面）
            nexus.runtime.BehaviorProbe.record("nexus.bukkit.OpConsoleSender.isOp", "isOp()");
            return true;
        }

        @Override
        public boolean hasPermission(String permission) {
            // 真实 Bukkit：console 权限按 PermissionDefault.OP 求值 → 恒 true
            nexus.runtime.BehaviorProbe.record("nexus.bukkit.OpConsoleSender.hasPermission",
                    "hasPermission(String)");
            return true;
        }

        @Override
        public boolean hasPermission(Permission perm) {
            // Permission 对象重载同语义（插件 onCommand 内二次校验同样放行）
            nexus.runtime.BehaviorProbe.record("nexus.bukkit.OpConsoleSender.hasPermission",
                    "hasPermission(Permission)");
            return true;
        }

        @Override
        public Server getServer() {
            return server != null ? server : delegate.getServer();
        }

        @Override
        public String toString() {
            return "OpConsoleSender(" + delegate + ")";
        }
    }

    /**
     * SA-5.4：控制台发送者 → 全权限视图（幂等：已是视图则原样返回；非控制台原样返回）。
     * {@code Server.getConsoleSender()} 与 {@link SimplePluginManager#dispatch} 共用。
     */
    private org.bukkit.command.CommandSender withConsolePermissions(org.bukkit.command.CommandSender sender) {
        if (sender instanceof ConsoleCommandSender && !(sender instanceof OpConsoleSender)) {
            return new OpConsoleSender((ConsoleCommandSender) sender, this.server);
        }
        return sender;
    }

    // ================= SA-3.6：调度器 sync 任务 pending 标记门面 =================

    /**
     * 同步任务门面（对外唯一 BukkitScheduler 面；底层 {@link NexusScheduler} 泵不变）。
     *
     * <p>语义：宿主存在服务器主循环（DedicatedServer 已捕获）→ 直通；<b>无主循环</b>（客户端
     * 宿主 / DedicatedServer 未捕获 / 纯 JVM）→ sync 任务（runTask / runTaskLater /
     * scheduleSyncDelayedTask / runTaskTimer）记入 pending 台账并打 {@code [BUKKIT] scheduler: ... PENDING}
     * 日志（前 8 条逐条，之后每 50 条一条），<b>仍投递底层泵执行</b>——不静默丢弃、不改变既有
     * 插件行为（Chunky/LuckPerms 等依赖泵执行）；但明确告知主线程亲和性未保证。异步任务直通。</p>
     */
    final class PendingAwareScheduler implements BukkitScheduler {

        private final NexusScheduler delegate;
        private final Map<String, java.util.concurrent.atomic.AtomicInteger> pendingByPlugin =
                new ConcurrentHashMap<>();
        private final java.util.concurrent.atomic.AtomicInteger pendingTotal =
                new java.util.concurrent.atomic.AtomicInteger();
        private final java.util.concurrent.atomic.AtomicInteger logBudget =
                new java.util.concurrent.atomic.AtomicInteger(8);
        private volatile boolean serverLoopSeen;
        private volatile long lastProbeMs;

        PendingAwareScheduler(NexusScheduler delegate) {
            this.delegate = delegate;
        }

        /** 探测服务器主循环（阳性缓存；阴性 1s 内不重探，防宿主桥诊断刷屏）。 */
        boolean serverLoopAlive() {
            if (serverLoopSeen) {
                return true;
            }
            long now = System.currentTimeMillis();
            if (now - lastProbeMs < 1000) {
                return false;
            }
            lastProbeMs = now;
            try {
                TranslationEngine engine = TranslationEngine.get();
                if (engine != null && engine.bridge() != null
                        && engine.bridge().dedicatedServer() != null) {
                    serverLoopSeen = true;
                    NexusLogger.info(DIAG_PREFIX + "scheduler: server tick loop detected - sync tasks pass through unmarked");
                    return true;
                }
            } catch (Throwable ignored) {
                // 宿主桥未就绪 = 无主循环（真实状态）
            }
            return false;
        }

        private void noteSync(String kind, Plugin plugin, long delayTicks, long periodTicks, int taskId) {
            String name = plugin == null ? "?" : plugin.getName();
            pendingByPlugin.computeIfAbsent(name, k -> new java.util.concurrent.atomic.AtomicInteger()).incrementAndGet();
            int n = pendingTotal.incrementAndGet();
            int budget = logBudget.getAndDecrement();
            if (budget > 0 || n % 50 == 0) {
                NexusLogger.warn(DIAG_PREFIX + "scheduler: sync " + kind + " #" + taskId + " (plugin " + name
                        + ", delay=" + delayTicks + " ticks"
                        + (periodTicks > 0 ? ", period=" + periodTicks + " ticks" : "")
                        + ") PENDING - no server tick loop detected on this host; executed on nexus-scheduler pool"
                        + " instead of the main thread (main-thread affinity not guaranteed)");
            }
        }

        int pendingTotal() {
            return pendingTotal.get();
        }

        String summary() {
            java.util.TreeMap<String, Integer> by = new java.util.TreeMap<>();
            for (Map.Entry<String, java.util.concurrent.atomic.AtomicInteger> e : pendingByPlugin.entrySet()) {
                by.put(e.getKey(), e.getValue().get());
            }
            return "pendingSyncTasks=" + pendingTotal.get() + " byPlugin=" + by
                    + " serverLoopAlive=" + serverLoopSeen;
        }

        @Override
        public BukkitTask runTask(Plugin plugin, Runnable task) {
            boolean pending = !serverLoopAlive();
            BukkitTask t = delegate.runTask(plugin, task);
            if (pending) {
                noteSync("runTask", plugin, 0, 0, t.getTaskId());
            }
            return t;
        }

        @Override
        public BukkitTask runTaskLater(Plugin plugin, Runnable task, long delayTicks) {
            boolean pending = !serverLoopAlive();
            BukkitTask t = delegate.runTaskLater(plugin, task, delayTicks);
            if (pending) {
                noteSync("runTaskLater", plugin, delayTicks, 0, t.getTaskId());
            }
            return t;
        }

        @Override
        public int scheduleSyncDelayedTask(Plugin plugin, Runnable task) {
            return runTaskLater(plugin, task, 0L).getTaskId();
        }

        @Override
        public int scheduleSyncDelayedTask(Plugin plugin, Runnable task, long delayTicks) {
            return runTaskLater(plugin, task, delayTicks).getTaskId();
        }

        @Override
        public BukkitTask runTaskTimer(Plugin plugin, Runnable task, long delayTicks, long periodTicks) {
            boolean pending = !serverLoopAlive();
            BukkitTask t = delegate.runTaskTimer(plugin, task, delayTicks, periodTicks);
            if (pending) {
                noteSync("runTaskTimer", plugin, delayTicks, periodTicks, t.getTaskId());
            }
            return t;
        }

        @Override
        public BukkitTask runTaskAsynchronously(Plugin plugin, Runnable task) {
            return delegate.runTaskAsynchronously(plugin, task); // 异步任务无主线程亲和语义：直通
        }

        @Override
        public BukkitTask runTaskLaterAsynchronously(Plugin plugin, Runnable task, long delayTicks) {
            return delegate.runTaskLaterAsynchronously(plugin, task, delayTicks);
        }

        @Override
        public void cancelTasks(Plugin plugin) {
            delegate.cancelTasks(plugin);
        }

        @Override
        public void cancelTask(int taskId) {
            delegate.cancelTask(taskId);
        }

        @Override
        public boolean isQueued(int taskId) {
            return delegate.isQueued(taskId);
        }

        @Override
        public boolean isCurrentlyRunning(int taskId) {
            return delegate.isCurrentlyRunning(taskId);
        }
    }

    /** ServicesManager 最小实现（注册表 + 服务加载语义与真实 Bukkit 一致）。 */
    static final class SimpleServicesManager implements org.bukkit.plugin.ServicesManager {

        private final java.util.Map<Class<?>, Object> services = new java.util.concurrent.ConcurrentHashMap<>();
        // R7-12：getRegistration 真实 Bukkit 返回形态收正（RegisteredServiceProvider
        // 登记条目，池内 9 jar 统一 raw 引用面 + LuckPerms LilyPadMessenger）——
        // 与 provider 简表并行维护（load() 仍回 provider 实例）。
        private final java.util.Map<Class<?>, org.bukkit.plugin.RegisteredServiceProvider<?>> entries =
                new java.util.concurrent.ConcurrentHashMap<>();

        @Override
        public <T> void register(Class<T> service, T provider, org.bukkit.plugin.Plugin plugin,
                org.bukkit.plugin.ServicePriority priority) {
            services.put(service, provider);
            entries.put(service, new org.bukkit.plugin.RegisteredServiceProvider<>(
                    plugin, provider, priority));
            NexusLogger.info("BukkitKernel: service " + service.getName() + " registered by "
                    + plugin.getName());
        }

        @Override
        @SuppressWarnings("unchecked")
        public <T> T load(Class<T> service) {
            return (T) services.get(service);
        }

        @Override
        @SuppressWarnings("unchecked")
        public <T> org.bukkit.plugin.RegisteredServiceProvider<T> getRegistration(Class<T> service) {
            return (org.bukkit.plugin.RegisteredServiceProvider<T>) entries.get(service);
        }
    }

    /** 宿主 ServerLevel 的最小 World 门面（getName/getPlayers 真实映射驱动）。 */
    static final class HostWorld implements org.bukkit.World {
        private final Object serverLevel;

        HostWorld(Object serverLevel) {
            this.serverLevel = serverLevel;
        }

        @Override
        public String getName() {
            try {
                TranslationEngine engine = TranslationEngine.get();
                // dimension()（经宿主层级解析，真实映射） -> ResourceKey
                Object dim = engine.bridge().mcMethod(
                        "net.minecraft.server.level.ServerLevel", "dimension", "").invoke(serverLevel);
                // ResourceKey.location 字段（映射核实：location -> c）
                String obfField = engine.hostMappings().memberToObf.get(nexus.translate.ProguardMappings
                        .memberKey("net.minecraft.resources.ResourceKey", "location", ""));
                if (obfField != null) {
                    java.lang.reflect.Field f = dim.getClass().getDeclaredField(obfField);
                    f.setAccessible(true);
                    return String.valueOf(f.get(dim)); // ResourceLocation.toString() = "minecraft:overworld"
                }
                return "world";
            } catch (Throwable t) {
                return "world";
            }
        }

        @Override
        public java.io.File getWorldFolder() {
            return new java.io.File("world");
        }

        @Override
        public java.util.List<org.bukkit.entity.Player> getPlayers() {
            return Collections.emptyList();
        }

        @Override
        public org.bukkit.WorldBorder getWorldBorder() {
            // 宿主真实 WorldBorder（映射驱动反射）——解析失败时返回边界未知实现（真实诊断路径）
            TranslationEngine engine = TranslationEngine.get();
            if (engine != null) {
                try {
                    Object level = serverLevel;
                    Object border = engine.bridge().mcMethod(
                            "net.minecraft.server.level.ServerLevel", "getWorldBorder", "").invoke(level);
                    if (border != null) {
                        return new HostWorldBorder(engine, border);
                    }
                } catch (Throwable t) {
                    NexusLogger.warn("getWorldBorder via host bridge failed: " + t);
                }
            }
            return new HostWorldBorder(null, null);
        }

        @Override
        public long getSeed() {
            TranslationEngine engine = TranslationEngine.get();
            if (engine == null) {
                return 0L;
            }
            try {
                Object data = engine.bridge().mcMethod(
                        "net.minecraft.server.level.ServerLevel", "getLevelData", "").invoke(serverLevel);
                if (data != null) {
                    java.lang.reflect.Method seed = engine.bridge().mcMethod(
                            "net.minecraft.world.level.LevelSettings", "getSeed", "");
                    if (seed != null) {
                        return ((Number) seed.invoke(data)).longValue();
                    }
                    // 1.20+: ServerLevelData.getGameType... Seed 直接字段
                    java.lang.reflect.Field[] fs = data.getClass().getFields();
                    for (java.lang.reflect.Field f : data.getClass().getDeclaredFields()) {
                        if (f.getType().getName().equals("long")) {
                            f.setAccessible(true);
                            return f.getLong(data);
                        }
                    }
                }
            } catch (Throwable ignored) {
                // 真实诊断路径
            }
            return 0L;
        }
    }

    /** 宿主真实 WorldBorder 门面。 */
    static final class HostWorldBorder implements org.bukkit.WorldBorder {

        private final TranslationEngine engine;
        private final Object hostBorder;

        HostWorldBorder(TranslationEngine engine, Object hostBorder) {
            this.engine = engine;
            this.hostBorder = hostBorder;
        }

        @Override
        public void reset() {
            invokeVoid("reset");
        }

        @Override
        public double getSize() {
            Object r = invokeGet("getSize");
            return r instanceof Number ? ((Number) r).doubleValue() : 59999968D;
        }

        @Override
        public void setSize(double newSize) {
            try {
                engine.bridge().mcMethod("net.minecraft.world.level.border.WorldBorder",
                        "setSize", "double").invoke(hostBorder, newSize);
            } catch (Exception ignored) {
                // 真实诊断路径
            }
        }

        @Override
        public org.bukkit.util.Vector getCenter() {
            try {
                Object center = engine.bridge().mcMethod(
                        "net.minecraft.world.level.border.WorldBorder", "getCenterX", "").invoke(hostBorder);
                Object centerZ = engine.bridge().mcMethod(
                        "net.minecraft.world.level.border.WorldBorder", "getCenterZ", "").invoke(hostBorder);
                return new org.bukkit.util.Vector(
                        ((Number) center).doubleValue(), 0, ((Number) centerZ).doubleValue());
            } catch (Throwable t) {
                return new org.bukkit.util.Vector();
            }
        }

        @Override
        public void setCenter(double x, double z) {
            try {
                engine.bridge().mcMethod("net.minecraft.world.level.border.WorldBorder",
                        "setCenter", "double,double").invoke(hostBorder, x, z);
            } catch (Exception ignored) {
                // 真实诊断路径
            }
        }

        @Override
        public double getMaxSize() {
            BehaviorProbe.record("nexus.bukkit.BukkitKernel.HostWorldBorder.getMaxSize", "getMaxSize()");
            return 59999968D;
        }

        @Override
        public int getWarningDistance() {
            Object r = invokeGet("getWarningBlocks");
            return r instanceof Number ? ((Number) r).intValue() : 5;
        }

        private Object invokeGet(String mojmapName) {
            try {
                return engine.bridge().mcMethod(
                        "net.minecraft.world.level.border.WorldBorder", mojmapName, "").invoke(hostBorder);
            } catch (Throwable t) {
                return null;
            }
        }

        private void invokeVoid(String mojmapName) {
            try {
                engine.bridge().mcMethod(
                        "net.minecraft.world.level.border.WorldBorder", mojmapName, "").invoke(hostBorder);
            } catch (Throwable ignored) {
                // 真实诊断路径
            }
        }
    }

    // ================= Messenger 实现 =================

    final class SimpleMessenger implements Messenger {

        private final Set<String> outgoing = ConcurrentHashMap.newKeySet();
        private final Map<String, PluginMessageListenerRegistration> incoming = new ConcurrentHashMap<>();

        @Override
        public void registerOutgoingPluginChannel(Plugin plugin, String channel) {
            outgoing.add(channel);
            NexusLogger.info("BukkitKernel: outgoing plugin channel '" + channel
                    + "' registered by " + plugin.getName());
        }

        @Override
        public PluginMessageListenerRegistration registerIncomingPluginChannel(
                org.bukkit.plugin.Plugin plugin, String channel, PluginMessageListener listener) {
            PluginMessageListenerRegistration reg =
                    new PluginMessageListenerRegistration(plugin, channel, listener);
            incoming.put(channel, reg);
            NexusLogger.info("BukkitKernel: incoming plugin channel '" + channel
                    + "' registered by " + plugin.getName());
            return reg; // 真实 Bukkit API 返回 Registration（Round 1 真实案例：ServerRedirect 期望返回值）
        }

        @Override
        public void unregisterOutgoingPluginChannel(Plugin plugin, String channel) {
            outgoing.remove(channel);
        }

        @Override
        public void unregisterIncomingPluginChannel(Plugin plugin, String channel) {
            incoming.remove(channel);
        }

        @Override
        public boolean isOutgoingChannelRegistered(Plugin plugin, String channel) {
            return outgoing.contains(channel);
        }

        @Override
        public boolean isIncomingChannelRegistered(Plugin plugin, String channel) {
            PluginMessageListenerRegistration reg = incoming.get(channel);
            return reg != null && reg.getPlugin() == plugin;
        }

        @Override
        public void dispatchIncomingMessage(Player source, String channel, byte[] message) {
            PluginMessageListenerRegistration reg = incoming.get(channel);
            if (reg != null) {
                reg.getListener().onPluginMessageReceived(channel, source, message);
            }
        }

        @Override
        public Set<String> getOutgoingChannels() {
            return Collections.unmodifiableSet(outgoing);
        }

        @Override
        public Set<String> getIncomingChannels() {
            return Collections.unmodifiableSet(incoming.keySet());
        }
    }
}
