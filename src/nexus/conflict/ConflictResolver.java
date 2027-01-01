package nexus.conflict;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Scanner;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;

import nexus.core.NexusLogger;

/**
 * F2 冲突询问与配置持久化引擎。
 *
 * 冲突源（全部由真实管线产生，无臆造）：
 *   REGISTRY_ID        两个组件注册同一注册表键（Forge DeferredRegister / Bukkit / 内核注册管线）
 *   MIXIN_TARGET       两个组件的 mixin 配置命中同一目标类（MixinConflictGuard 分析）
 *   DEPENDENCY_VERSION 同一依赖库的不同版本声明（fabric.mod.json depends / mods.toml）
 *   CONTENT_ID         ContentInjector 检出的内容覆盖冲突（自动补全内容 vs 宿主既有内容）
 *
 * 决策模型：
 *   - 已持久化决策（config/nexus-conflicts.json）下次启动自动应用（F2 核心验收）
 *   - 交互模式（控制台可读）：60s 询问，超时按默认策略（KEEP_FIRST）
 *   - 自动模式（-Dnexus.conflict.auto=true，轮次主控使用）：默认策略即时决策 + 持久化
 *
 * 所有决策（含自动默认）均落盘，杜绝"问了就忘"。
 */
public final class ConflictResolver {

    public enum Type {
        REGISTRY_ID, MIXIN_TARGET, DEPENDENCY_VERSION, CONTENT_ID
    }

    /** 冲突事实（不可变）。 */
    public static final class Conflict {
        public final Type type;
        public final String key;
        public final List<String> parties;
        public final String detail;

        public Conflict(Type type, String key, List<String> parties, String detail) {
            this.type = type;
            this.key = key;
            this.parties = new ArrayList<>(parties);
            this.detail = detail == null ? "" : detail;
        }

        public String fingerprint() {
            return type + "|" + key + "|" + String.join(",", parties);
        }
    }

    /** 决策结果。 */
    public static final class Decision {
        public String action;   // KEEP_FIRST / KEEP_LAST / ISOLATE_PARTY / DISABLE_MIXIN / MERGE / OVERRIDE
        public String winner;
        public String decidedBy; // user / auto-default / persisted
        public long decidedAt;
    }

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Map<String, Decision> PERSISTED = new LinkedHashMap<>();
    private static final List<Conflict> PENDING = new ArrayList<>();
    private static final List<Conflict> RESOLVED = new ArrayList<>();
    private static Path configPath;
    private static boolean autoMode;
    private static boolean interactiveInput;

    private ConflictResolver() {
    }

    public static synchronized void init(Path home) {
        configPath = home.resolve("config").resolve("nexus-conflicts.json");
        autoMode = Boolean.getBoolean("nexus.conflict.auto");
        interactiveInput = System.getProperty("nexus.menu") != null;
        try {
            if (Files.isRegularFile(configPath)) {
                String json = new String(Files.readAllBytes(configPath), StandardCharsets.UTF_8);
                Map<String, Decision> loaded = GSON.fromJson(json,
                        new TypeToken<Map<String, Decision>>() { }.getType());
                if (loaded != null) {
                    PERSISTED.putAll(loaded);
                    NexusLogger.result("CONFLICT-PERSISTENCE: " + PERSISTED.size()
                            + " persisted decisions loaded from " + configPath
                            + " (will auto-apply)");
                }
            }
        } catch (Exception e) {
            NexusLogger.warn("ConflictResolver: cannot load persisted decisions: " + e);
        }
    }

    /** 上次决策是否存在于持久化配置（启动即自动应用路径）。 */
    public static synchronized boolean hasPersistedDecision(Conflict c) {
        return c != null && PERSISTED.containsKey(c.fingerprint());
    }

    /**
     * 解决冲突：持久化决策 > 交互询问 > 自动默认。决策必持久化。
     *
     * <p>v9.6 R3-2 根修（R2-10 REQ3c）：纯 JVM/自检上下文（init(Path) 未调用，
     * configPath==null）下末行 RESULT 日志曾对 configPath.getFileName() 抛 NPE
     * ——条目此刻已落入内存 PERSISTED，仅日志崩溃。回退语义（真实）：未 init
     * 时决策仅入内存 PERSISTED（persist() 空跳过），日志如实标注 unpersisted
     * 而非谎称落盘；init 后照旧写盘并标注文件名。
     */
    public static synchronized Decision resolve(Conflict c) {
        if (c == null) {
            Decision d = new Decision();
            d.action = "KEEP_FIRST";
            d.decidedBy = "auto-default(null)";
            d.decidedAt = System.currentTimeMillis();
            return d;
        }
        Decision persisted = PERSISTED.get(c.fingerprint());
        if (persisted != null) {
            persisted.decidedBy = "persisted";
            RESOLVED.add(c);
            PENDING.remove(c); // v9.1-t3M 修复：持久化命中不清 PENDING → 重启后同一冲突重复报告（幂等缺陷）
            NexusLogger.result("CONFLICT-RESOLVED(auto-applied persisted): " + c.fingerprint()
                    + " -> " + persisted.action + (persisted.winner == null ? ""
                            : " winner=" + persisted.winner));
            return persisted;
        }
        Decision d;
        if (interactiveInput && !autoMode) {
            d = askUser(c);
        } else {
            d = defaultPolicy(c);
            d.decidedBy = autoMode ? "auto-mode-default" : "non-interactive-default";
        }
        PERSISTED.put(c.fingerprint(), d);
        persist();
        RESOLVED.add(c);
        PENDING.remove(c);
        NexusLogger.result("CONFLICT-RESOLVED(" + d.decidedBy + "): " + c.fingerprint()
                + " -> " + d.action + (d.winner == null ? "" : " winner=" + d.winner)
                + (configPath == null
                        ? " [unpersisted: init(Path) not called, in-memory only]"
                        : " [persisted to " + configPath.getFileName() + "]"));
        return d;
    }

    /** 控制台真实询问（60s 超时 -> 默认策略）。 */
    private static Decision askUser(Conflict c) {
        Decision d = new Decision();
        d.decidedAt = System.currentTimeMillis();
        System.out.println();
        System.out.println("======== NEXUS CONFLICT ========");
        System.out.println("type    : " + c.type);
        System.out.println("key     : " + c.key);
        System.out.println("parties : " + c.parties);
        System.out.println("detail  : " + c.detail);
        System.out.println("actions : [1] keep-first  [2] keep-last  [3] isolate-last"
                + "  [4] merge  [5] override-first-wins  (default 1, 60s timeout)");
        System.out.print("nexus-conflict> ");
        System.out.flush();
        String line = readLineWithTimeout(60_000);
        switch (line == null ? "1" : line.trim()) {
            case "2":
                d.action = "KEEP_LAST";
                break;
            case "3":
                d.action = "ISOLATE_LAST";
                break;
            case "4":
                d.action = "MERGE";
                break;
            case "5":
                d.action = "OVERRIDE";
                break;
            default:
                d.action = "KEEP_FIRST";
                break;
        }
        d.winner = d.action.equals("KEEP_LAST") || d.action.equals("ISOLATE_LAST")
                ? (c.parties.isEmpty() ? null : c.parties.get(c.parties.size() - 1))
                : (c.parties.isEmpty() ? null : c.parties.get(0));
        d.decidedBy = "user";
        return d;
    }

    private static String readLineWithTimeout(long timeoutMs) {
        final String[] holder = new String[1];
        Thread reader = new Thread(() -> {
            try (Scanner sc = new Scanner(System.in)) {
                if (sc.hasNextLine()) {
                    holder[0] = sc.nextLine();
                }
            }
        }, "conflict-console-reader");
        reader.setDaemon(true);
        reader.start();
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs);
        while (reader.isAlive() && System.nanoTime() < deadline) {
            LockSupport.parkNanos(10_000_000);
        }
        return holder[0];
    }

    private static Decision defaultPolicy(Conflict c) {
        Decision d = new Decision();
        d.decidedAt = System.currentTimeMillis();
        switch (c.type) {
            case MIXIN_TARGET:
                d.action = "DISABLE_MIXIN";
                d.winner = c.parties.isEmpty() ? null : c.parties.get(0);
                break;
            case CONTENT_ID:
                d.action = "KEEP_FIRST";
                d.winner = c.parties.isEmpty() ? null : c.parties.get(0);
                break;
            default:
                d.action = "KEEP_FIRST";
                d.winner = c.parties.isEmpty() ? null : c.parties.get(0);
                break;
        }
        return d;
    }

    /** 混入禁用判定（MixinConflictGuard 查询）。 */
    public static synchronized boolean mixinDisabled(String modId, String configName) {
        Decision d = PERSISTED.get(Type.MIXIN_TARGET + "|mixin:" + configName + "|"
                + modId);
        return d != null && "DISABLE_MIXIN".equals(d.action);
    }

    /**
     * v9.1-t3M 修复：按目标类的禁用判定。自动仲裁产生的持久化键是
     * MIXIN_TARGET|mixin:&lt;target&gt;|&lt;parties&gt;（Conflict.fingerprint），
     * 与 mixinDisabled 的 configName 键永不相交——同一 mod 的同 config 在
     * 仲裁败诉的目标类上必须真正被禁（否则自动决策不可见）。判定：该 target
     * 的 MIXIN_TARGET 决策 parties 含 modId 且 action=DISABLE_MIXIN 且
     * winner != modId（胜诉方不禁自己）。
     */
    public static synchronized boolean mixinDisabledByTarget(String modId, String target) {
        String prefix = Type.MIXIN_TARGET + "|mixin:" + target + "|";
        for (Map.Entry<String, Decision> e : PERSISTED.entrySet()) {
            if (!e.getKey().startsWith(prefix)) {
                continue;
            }
            Decision d = e.getValue();
            if (!"DISABLE_MIXIN".equals(d.action)) {
                continue;
            }
            String parties = e.getKey().substring(prefix.length());
            for (String p : parties.split(",")) {
                if (modId.equals(p) && !modId.equals(d.winner)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** 显式禁用一个 mixin 配置（菜单 / 交互路径），立即持久化。 */
    public static synchronized void disableMixin(String modId, String configName) {
        disableMixin(modId, configName, "user-menu");
    }

    /**
     * v9.6 R3-2（R2-10 REQ2 落地）：带来源标签的禁用。reconcile 调和层用
     * "reconcile-auto" 与菜单手禁（"user-menu"）区分来源；
     * MixinConflictGuard.pruneStaleDisables 的配置级键识别已预兼容两标签
     * （xName 以 .json 结尾 或 decidedBy ∈ {user-menu, reconcile-auto}）。
     * 标签 null/空时回退 "user-menu"。既有 2 参调用面（NexusMenu /
     * MixinConflictHandler）行为不变。
     */
    public static synchronized void disableMixin(String modId, String configName,
            String decidedBy) {
        Decision d = new Decision();
        d.action = "DISABLE_MIXIN";
        d.winner = modId;
        d.decidedBy = (decidedBy == null || decidedBy.isEmpty()) ? "user-menu" : decidedBy;
        d.decidedAt = System.currentTimeMillis();
        PERSISTED.put(Type.MIXIN_TARGET + "|mixin:" + configName + "|" + modId, d);
        persist();
        NexusLogger.result("MIXIN-DISABLED(persisted): " + modId + " :: " + configName);
    }

    /** 显式启用（撤销禁用）。 */
    public static synchronized void enableMixin(String modId, String configName) {
        PERSISTED.remove(Type.MIXIN_TARGET + "|mixin:" + configName + "|" + modId);
        persist();
        NexusLogger.result("MIXIN-ENABLED(persisted): " + modId + " :: " + configName);
    }

    /**
     * v9.6 R3-2（R2-10 REQ3a 落地）：按指纹物理删除一条持久化决策。用途：目标级
     * MIXIN_TARGET 陈旧决策（全部当事方离场）此前只能计数 + warn，无法从
     * nexus-conflicts.json 物理清除（文件随卸载/重装周期只增不减）。返回被删
     * 决策（未命中 null）；未 init 时仅清内存态（真实回退语义，同 resolve）。
     */
    public static synchronized Decision removeDecision(String fingerprint) {
        if (fingerprint == null) {
            return null;
        }
        Decision removed = PERSISTED.remove(fingerprint);
        if (removed != null) {
            persist();
            NexusLogger.result("CONFLICT-DECISION-REMOVED: " + fingerprint + " ("
                    + (configPath == null ? "in-memory only" : "persisted") + ")");
        }
        return removed;
    }

    /**
     * v9.6 R3-2（R2-10 REQ3a/b 落地）：批量清理——filter 命中的指纹全部删除，
     * 单次持久化，返回删除数。MixinConflictGuard.pruneStaleDisables 的
     * staleTargetDecisions 分支可由"计数 + warn"升级为真删除的接线面
     * （先 removeDecision/pruneDecisions 后再计数）。
     */
    public static synchronized int pruneDecisions(
            java.util.function.Predicate<String> filter) {
        if (filter == null) {
            return 0;
        }
        List<String> doomed = new ArrayList<>();
        for (String fp : PERSISTED.keySet()) {
            if (filter.test(fp)) {
                doomed.add(fp);
            }
        }
        for (String fp : doomed) {
            PERSISTED.remove(fp);
        }
        if (!doomed.isEmpty()) {
            persist();
            NexusLogger.result("CONFLICT-DECISIONS-PRUNED: " + doomed.size() + " removed ("
                    + (configPath == null ? "in-memory only" : "persisted") + ")");
        }
        return doomed.size();
    }

    public static synchronized void record(Conflict c) {
        if (c != null) {
            PENDING.add(c);
            NexusLogger.info("CONFLICT-DETECTED: " + c.fingerprint() + " :: " + c.detail);
        }
    }

    public static synchronized List<Conflict> pending() {
        return new ArrayList<>(PENDING);
    }

    public static synchronized List<Conflict> resolved() {
        return new ArrayList<>(RESOLVED);
    }

    public static synchronized Map<String, Decision> persistedSnapshot() {
        return new LinkedHashMap<>(PERSISTED);
    }

    /** 冲突解决前是否必须暂停加载（交互模式且无既有决策时 = true）。 */
    public static synchronized boolean shouldPauseFor(Conflict c) {
        return interactiveInput && !autoMode && !hasPersistedDecision(c);
    }

    private static void persist() {
        if (configPath == null) {
            return;
        }
        try {
            Files.createDirectories(configPath.getParent());
            Files.write(configPath,
                    GSON.toJson(PERSISTED).getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            NexusLogger.error("ConflictResolver: persist failed", e);
        }
    }

    /** 报告序列化。 */
    public static synchronized Map<String, Object> describeMap() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("autoMode", autoMode);
        m.put("interactive", interactiveInput);
        m.put("persistedDecisions", PERSISTED.size());
        m.put("pending", PENDING.size());
        m.put("resolved", RESOLVED.size());
        List<Map<String, Object>> pendingList = new ArrayList<>();
        for (Conflict c : PENDING) {
            Map<String, Object> cm = new LinkedHashMap<>();
            cm.put("type", c.type.name());
            cm.put("key", c.key);
            cm.put("parties", c.parties);
            cm.put("detail", c.detail);
            pendingList.add(cm);
        }
        m.put("pendingConflicts", pendingList);
        return m;
    }
}
