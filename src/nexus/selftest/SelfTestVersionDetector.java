package nexus.selftest;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.stream.Stream;

import nexus.core.NexusLogger;
import nexus.core.VersionDetector;

/**
 * T3-G：VersionDetector 8 级回退版本检测自测固化（回归守卫）。
 *
 * <p>背景：五宿主（1.16.5/1.18.2/1.20.4/1.21.1/24w06a）BASE-VERSION 已全部精确命中、
 * 日志零 unknown。本自测把该成果固化为可回归断言，防止后续迭代（继承链重生成等）
 * 引入回归。被测对象 {@link VersionDetector}（src/nexus/core/，只读，本任务不改）。</p>
 *
 * <p><b>测试策略</b>（不启动 MC，纯单元级）：
 * <ul>
 *   <li>在进程内（同 JVM）：L1 系统属性 / diagnostics 结构契约 / 常量与探针清单冻结
 *       （这些要么可通过 System.setProperty 驱动，要么与环境无关）。</li>
 *   <li>子进程隔离（每个用例一个全新 JVM，--child 模式）：L2 环境变量 / L3 启动命令行 /
 *       L4 classpath / L5 version 清单 / L6 类特征 / L7 versions 目录 / L8 jar 文件名
 *       / UNRESOLVED 语义 / 跨级优先级。子进程由 {@link ProcessBuilder} 以受控的
 *       cwd（临时目录）、受控的环境变量（默认剥除 NEXUS_BASE_GAME_VERSION）、
 *       受控的 classpath（从当前类路径抽取的最小运行时目录：VersionDetector +
 *       MiniJson + NexusLogger + 本类）启动，输出机器可读协议
 *       （VALUE=/FROM=/DIAG=/END=1），父进程逐断言。</li>
 * </ul></p>
 *
 * <p><b>覆盖矩阵</b>（与 VersionDetector 的 8 级一一对应）：
 * <pre>
 *   T3G-01 L1 系统属性     命中 / trim / unknown+空白拒绝 / 优先于 L3+L4 / 链式下沉
 *   T3G-02 契约冻结        UNRESOLVED="unresolved"、PROP/ENV 键名、diagnostics() 9 行
 *                          （L1..L8 各 1 行 + RESULT）、RESULT 行与 value/from 一致、防御性拷贝
 *   T3G-03 L2 环境变量     命中 / trim / unknown 拒绝（→unresolved）
 *   T3G-04 L3 启动命令行   --gameVersion X / =X / -Dnexus.baseGameVersion=X / 快照 /
 *                          首 token 优先 / "--gameVersion -x" 不采信
 *   T3G-05 L4 classpath    minecraft 标记 / 快照形态 / 纯版本文件名 / forge 标记 /
 *                          -pre2 后缀 / gson-2.11.0 库版本号消歧（不采信）
 *   T3G-06 L5 version 清单 仅实例级 version.json 的 id 采信；snapshot/latest/
 *                          version_manifest 一律拒绝（防“最新版”误报运行版本）
 *   T3G-07 L6 类特征       FAMILY_PROBES 8 对探针清单冻结（反射） / 自身垫片剔除
 *                          （同代码源 Items 不算宿主证据） / 外来类 → 家族级标签
 *                          （1.17-family，绝不给精确号）
 *   T3G-08 L7 versions 目录 无佐证字典序取首 / 同名 jar 佐证优先 / 非版本目录名忽略
 *   T3G-09 L8 jar 文件名    dist/fixtures 命中 / data 命中 / dist/fixtures 优先于 data /
 *                          库版本号（nxlib-2.11.0.jar）不采信
 *   T3G-10 UNRESOLVED 语义 全空环境 → "unresolved" from none（8 级未命中行 + 精确
 *                          RESULT 后缀），绝非 "unknown"；diagnostics() 未检测先调
 *                          也会现场补跑（--diag-first）
 *   T3G-11 跨级优先级      L1>L2>L3>L4>L5>L6>L7>L8 逐对实证（7 组合）
 * </pre></p>
 *
 * <p><b>运行方式</b>：
 * <pre>
 *   javac -encoding UTF-8 -cp src -d /tmp/t3g \
 *       src/nexus/selftest/SelfTestVersionDetector.java src/nexus/core/VersionDetector.java \
 *       src/nexus/net/MiniJson.java src/nexus/core/NexusLogger.java
 *   java -cp /tmp/t3g nexus.selftest.SelfTestVersionDetector --selftest   # 退出码 0=全过
 * </pre></p>
 *
 * <p><b>注册</b>：{@link #run(Path)} 与 V4SelfTest/V9SelfTest 同契约（空列表=全过，
 * 日志走 NexusLogger.result "SELFTEST T3G-xx"）。挂载点为 SelfTestRunner（本任务
 * 独占面外，注册 diff 见 progress/T3-G.md）：
 * <pre>
 *   List&lt;String&gt; t3gFailures = SelfTestVersionDetector.run(home);   // v9 段之后
 * </pre>
 * 注意：子进程用例共约 41 个短命 JVM（-Xmx256m，串行），整套约 10-20 秒。</p>
 */
public final class SelfTestVersionDetector {

    /** 与 VersionDetector 私有常量保持一致（T3G-02 反射冻结校验防漂移）。 */
    private static final String PROP = "nexus.baseGameVersion";
    private static final String ENV = "NEXUS_BASE_GAME_VERSION";

    /**
     * FAMILY_PROBES 冻结副本（T3G-07a 反射逐项比对）。探针清单/家族标签若有意变更，
     * 必须同步更新此处——这正是"固化"的目的：无声漂移即 FAIL。
     */
    private static final String[][] EXPECTED_FAMILY_PROBES = {
            {"net.minecraft.world.item.Items", "1.17-family"},
            {"net.minecraft.client.gui.screens.Screen", "1.17-family"},
            {"com.mojang.blaze3d.systems.RenderSystem", "1.16-family"},
            {"com.mojang.blaze3d.platform.GlStateManager", "1.14-family"},
            {"net.minecraft.world.level.block.Blocks", "1.13-family"},
            {"com.mojang.brigadier.CommandDispatcher", "1.13-family"},
            {"net.minecraft.block.Block", "pre-1.13-family"},
            {"net.minecraft.client.renderer.GlStateManager", "pre-1.14-family"},
    };

    /**
     * 子进程最小运行时的固定类集（父进程类路径 → 临时目录）。
     * 直接 class 字面量引用——重命名即编译失败，天然冻结；内部类（如
     * VersionDetector$Detection，方法签名/字节码引用，漏抽则子进程链接期
     * NoClassDefFoundError）递归枚举，全量抽取。
     */
    private static final Class<?>[] RT_CLASSES = {
            nexus.core.VersionDetector.class,
            nexus.net.MiniJson.class,
            nexus.core.NexusLogger.class,
            SelfTestVersionDetector.class,
    };

    private SelfTestVersionDetector() {
    }

    // ==================== 注册入口（SelfTestRunner 挂载契约） ====================

    /**
     * 自测主入口（V4SelfTest/V9SelfTest 同契约：返回失败列表，空=全过）。
     * home 参数仅为挂载兼容保留（测试自管临时目录，不依赖 home）。
     */
    public static List<String> run(Path home) {
        List<String> failures = new ArrayList<>();
        Ctx ctx = new Ctx(failures);
        try (Suite s = new Suite()) {
            group(ctx, "T3G-01", () -> groupL1(ctx));
            group(ctx, "T3G-02", () -> groupContract(ctx));
            group(ctx, "T3G-03", () -> groupL2(ctx, s));
            group(ctx, "T3G-04", () -> groupL3(ctx, s));
            group(ctx, "T3G-05", () -> groupL4(ctx, s));
            group(ctx, "T3G-06", () -> groupL5(ctx, s));
            group(ctx, "T3G-07", () -> groupL6(ctx, s));
            group(ctx, "T3G-08", () -> groupL7(ctx, s));
            group(ctx, "T3G-09", () -> groupL8(ctx, s));
            group(ctx, "T3G-10", () -> groupUnresolved(ctx, s));
            group(ctx, "T3G-11", () -> groupPriority(ctx, s));
        } catch (Throwable t) {
            failures.add("t3g-suite-crash: " + t);
            NexusLogger.error("T3G 自测套件装配崩溃", t);
        }
        NexusLogger.result("SELFTEST T3G version-detector: "
                + (failures.isEmpty() ? "PASS" : "FAILURES=" + failures)
                + " (" + ctx.passed + "/" + ctx.total + " assertions)");
        return failures;
    }

    // ==================== 独立 main ====================

    /** 独立自测入口：--selftest 跑全套（退出码 0=全过）；--child 为子进程协议（内部用）。 */
    public static void main(String[] args) {
        if (args.length > 0 && "--child".equals(args[0])) {
            childRun(args);
            return;
        }
        List<String> failures = run(null);
        System.exit(failures.isEmpty() ? 0 : 1);
    }

    // ==================== 子进程协议（机器可读，绝不走 NexusLogger） ====================

    /**
     * 子进程主体：按 flags 预置状态后调用 VersionDetector，打印
     * VALUE=/FROM=/DIAG=/END=1（--diag-first 时省略 VALUE：验证 diagnostics()
     * 未检测先调用的"现场补跑"路径）。
     */
    private static void childRun(String[] args) {
        boolean diagFirst = false;
        for (int i = 1; i < args.length; i++) {
            String a = args[i];
            if ("--set".equals(a) && i + 1 < args.length) {
                String kv = args[++i];
                int eq = kv.indexOf('=');
                if (eq > 0) {
                    System.setProperty(kv.substring(0, eq), kv.substring(eq + 1));
                }
            } else if ("--set-cmd".equals(a) && i + 1 < args.length) {
                System.setProperty("sun.java.command", args[++i]);
            } else if ("--set-cp".equals(a) && i + 1 < args.length) {
                System.setProperty("java.class.path", args[++i]);
            } else if ("--diag-first".equals(a)) {
                diagFirst = true;
            }
        }
        if (diagFirst) {
            for (String line : VersionDetector.diagnostics()) {
                System.out.println("DIAG=" + oneLine(line));
            }
            System.out.println("FROM=" + VersionDetector.detectedFrom());
            System.out.println("END=1");
            System.out.flush();
            return;
        }
        System.out.println("VALUE=" + VersionDetector.detect());
        System.out.println("FROM=" + VersionDetector.detectedFrom());
        for (String line : VersionDetector.diagnostics()) {
            System.out.println("DIAG=" + oneLine(line));
        }
        System.out.println("END=1");
        System.out.flush();
    }

    // ==================== T3G-01 L1 系统属性（进程内） ====================

    private static void groupL1(Ctx ctx) {
        String savedProp = System.getProperty(PROP);
        String savedCmd = System.getProperty("sun.java.command");
        String savedCp = System.getProperty("java.class.path");
        boolean hitOk = false;
        boolean trimOk = false;
        boolean rejectOk = true;
        boolean prioOk = false;
        boolean chained = false;
        boolean chainOk = false;
        String hitSeen = "?";
        String trimSeen = "?";
        String chainSeen = "?";
        try {
            System.setProperty(PROP, "1.20.4");
            String v = detectChecked();
            hitSeen = v + "/" + VersionDetector.detectedFrom();
            hitOk = "1.20.4".equals(v) && "L1".equals(VersionDetector.detectedFrom());

            System.setProperty(PROP, " 1.21.1 ");
            String v2 = detectChecked();
            trimSeen = v2 + "/" + VersionDetector.detectedFrom();
            trimOk = "1.21.1".equals(v2) && "L1".equals(VersionDetector.detectedFrom());

            for (String bad : new String[]{"", "   ", "unknown", "Unknown"}) {
                System.setProperty(PROP, bad);
                String bv = detectChecked();
                boolean thisOk = !"L1".equals(VersionDetector.detectedFrom());
                rejectOk &= thisOk;
                if (!thisOk) {
                    ctx.ok("T3G-01c", false, "L1 采信了无效值 '" + bad + "' -> " + bv);
                }
            }

            // L1 优先于伪造的 L3/L4 证据（同进程）
            System.setProperty("sun.java.command",
                    "nexus.selftest.SelfTestVersionDetector --gameVersion 1.18.2");
            System.setProperty("java.class.path", "/fake/minecraft-1.19.2-server.jar");
            System.setProperty(PROP, "1.20.4");
            String v5 = detectChecked();
            prioOk = "1.20.4".equals(v5) && "L1".equals(VersionDetector.detectedFrom());

            // 链式下沉：清 L1 → L3（命令行）→ L4（classpath）。仅父进程环境干净时做
            // （NEXUS_BASE_GAME_VERSION 若被外部设置，L2 会插队——子进程组已覆盖）。
            String envV = System.getenv(ENV);
            if (envV == null || envV.trim().isEmpty()) {
                chained = true;
                System.clearProperty(PROP);
                String v6 = detectChecked();
                boolean l3 = "1.18.2".equals(v6) && "L3".equals(VersionDetector.detectedFrom());
                System.clearProperty("sun.java.command");
                String v7 = detectChecked();
                boolean l4 = "1.19.2".equals(v7) && "L4".equals(VersionDetector.detectedFrom());
                chainOk = l3 && l4;
                chainSeen = v6 + "/L3? -> " + v7 + "/L4?";
            }
        } finally {
            restore(PROP, savedProp);
            restore("sun.java.command", savedCmd);
            restore("java.class.path", savedCp);
        }
        ctx.ok("T3G-01a", hitOk, "L1 命中期望 1.20.4/L1，实得 " + hitSeen);
        ctx.ok("T3G-01b", trimOk, "L1 trim 期望 1.21.1/L1，实得 " + trimSeen);
        ctx.ok("T3G-01d", prioOk, "L1 应优先于 L3/L4 证据");
        ctx.ok("T3G-01e", chainOk || !chained, "L1→L3→L4 链式下沉失败: " + chainSeen);
        NexusLogger.result("SELFTEST T3G-01 l1-property: " + (hitOk && trimOk && rejectOk
                && prioOk && (chainOk || !chained) ? "PASS" : "FAIL")
                + " (forced=" + hitSeen + "; trim=" + trimOk
                + "; rejected=[blank,unknown,Unknown]=" + rejectOk
                + "; priorityOverL3L4=" + prioOk
                + (chained ? "; chain L1->L3->L4=" + chainOk : "; chain=SKIP(父进程 " + ENV + " 已设置)"));
    }

    // ==================== T3G-02 契约冻结 + diagnostics 结构（进程内） ====================

    private static void groupContract(Ctx ctx) {
        boolean frozen = freezeConstants(ctx);
        String v = detectChecked();
        String f = VersionDetector.detectedFrom();
        List<String> d = VersionDetector.diagnostics();
        ctx.ok("T3G-02a", d.size() == 9, "diagnostics() 应 9 行（L1..L8+RESULT），实得 " + d.size() + ": " + d);
        boolean levelOk = true;
        for (int i = 1; i <= 8; i++) {
            String prefix = "L" + i + " ";
            int n = 0;
            for (String line : d) {
                if (line.startsWith(prefix)) {
                    n++;
                }
            }
            if (n != 1) {
                levelOk = false;
                ctx.ok("T3G-02b", false, prefix + "级证据行应恰好 1 条，实得 " + n);
            }
        }
        String last = d.isEmpty() ? "" : d.get(d.size() - 1);
        boolean resultOk = last.startsWith("RESULT: " + v + " from " + f);
        ctx.ok("T3G-02c", resultOk, "RESULT 行 [" + last + "] 与 detect()=" + v + "/from=" + f + " 不一致");
        List<String> mut = VersionDetector.diagnostics();
        mut.clear();
        boolean copyOk = VersionDetector.diagnostics().size() == 9;
        ctx.ok("T3G-02d", copyOk, "diagnostics() 应为防御性拷贝（外部 clear 不得影响后续读取）");
        NexusLogger.result("SELFTEST T3G-02 contract: " + (frozen && levelOk && resultOk && copyOk
                && d.size() == 9 ? "PASS" : "FAIL")
                + " (9-lines=" + (d.size() == 9) + "; per-level=1=" + levelOk
                + "; RESULT-consistent=" + resultOk + "; defensive-copy=" + copyOk
                + "; constants-frozen=" + frozen + ")");
    }

    /** 反射冻结：UNRESOLVED 常量、L1/L2 键名（防止重命名导致检测静默失效）。 */
    private static boolean freezeConstants(Ctx ctx) {
        boolean ok = ctx.ok("T3G-02e", VersionDetector.UNRESOLVED.equals("unresolved"),
                "UNRESOLVED 常量漂移: '" + VersionDetector.UNRESOLVED + "'");
        try {
            Field prop = VersionDetector.class.getDeclaredField("PROP");
            prop.setAccessible(true);
            Field env = VersionDetector.class.getDeclaredField("ENV");
            env.setAccessible(true);
            ok &= ctx.ok("T3G-02f", "nexus.baseGameVersion".equals(prop.get(null)),
                    "PROP 键名漂移: " + prop.get(null));
            ok &= ctx.ok("T3G-02g", "NEXUS_BASE_GAME_VERSION".equals(env.get(null)),
                    "ENV 键名漂移: " + env.get(null));
        } catch (Throwable t) {
            ok &= ctx.ok("T3G-02f", false, "反射读取 PROP/ENV 私有常量失败: " + t);
        }
        return ok;
    }

    // ==================== T3G-03 L2 环境变量（子进程） ====================

    private static void groupL2(Ctx ctx, Suite s) throws Exception {
        ChildResult r1 = s.child(s.nextWork(), Map.of(ENV, "1.19.2"), null);
        verifyChild(ctx, "T3G-03a", r1);
        boolean a = expectChild(ctx, "T3G-03a", r1, "1.19.2", "L2")
                && diagHas(r1, "L2", "环境变量 " + ENV + ": 命中");
        ChildResult r2 = s.child(s.nextWork(), Map.of(ENV, " 1.19.2 "), null);
        verifyChild(ctx, "T3G-03b", r2);
        boolean b = expectChild(ctx, "T3G-03b", r2, "1.19.2", "L2");
        ChildResult r3 = s.child(s.nextWork(), Map.of(ENV, "unknown"), null);
        verifyChild(ctx, "T3G-03c", r3);
        boolean c = expectChild(ctx, "T3G-03c", r3, VersionDetector.UNRESOLVED, "none")
                && diagHas(r3, "L2", "不采信");
        NexusLogger.result("SELFTEST T3G-03 l2-env: " + (a && b && c ? "PASS" : "FAIL")
                + " (hit=1.19.2/L2=" + a + "; trim=" + b
                + "; unknown-rejected->unresolved=" + c + ")");
    }

    // ==================== T3G-04 L3 启动命令行（子进程） ====================

    private static void groupL3(Ctx ctx, Suite s) throws Exception {
        String[][] cases = {
                {"--gameVersion 1.18.2", "1.18.2"},
                {"--gameVersion=1.21.1", "1.21.1"},
                {"-Dnexus.baseGameVersion=1.16.5", "1.16.5"},
                {"nexus.selftest.SelfTestVersionDetector --gameVersion 24w06a extra", "24w06a"},
                {"-Dnexus.baseGameVersion=1.16.5 --gameVersion 1.20.4", "1.16.5"},
                {"--gameVersion -invalid", null},
                // V9.2 回归：vanilla 启动器真实形态 --version <id>（用户实测 4.5.13 误报根因）
                {"net.minecraft.client.main.Main --username Nexus --version 1.21.1 --gameDir /x", "1.21.1"},
                {"net.minecraft.client.main.Main --version=1.20.4", "1.20.4"},
        };
        boolean all = true;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < cases.length; i++) {
            String expect = cases[i][1] == null ? VersionDetector.UNRESOLVED : cases[i][1];
            String expectFrom = cases[i][1] == null ? "none" : "L3";
            ChildResult r = s.child(s.nextWork(), null, null, "--set-cmd", cases[i][0]);
            verifyChild(ctx, "T3G-04" + (char) ('a' + i), r);
            boolean ok = expectChild(ctx, "T3G-04" + (char) ('a' + i), r, expect, expectFrom);
            if (cases[i][1] != null) {
                ok &= diagHas(r, "L3", "启动命令行 sun.java.command: 命中");
            }
            all &= ok;
            sb.append(cases[i][0]).append("->").append(r.value).append("/")
                    .append(r.from).append(ok ? " ✓" : " ✗").append("; ");
        }
        NexusLogger.result("SELFTEST T3G-04 l3-commandline: " + (all ? "PASS" : "FAIL")
                + " (" + sb + ")");
    }

    // ==================== T3G-05 L4 classpath 文件名（子进程） ====================

    private static void groupL4(Ctx ctx, Suite s) throws Exception {
        String[][] cases = {
                {"/libs/minecraft-1.20.4-server.jar", "1.20.4"},
                {"/libs/24w06a-client.jar", "24w06a"},
                {"/libs/1.20.4.jar", "1.20.4"},
                {"/libs/forge-1.16.5-universal.jar", "1.16.5"},
                {"/libs/minecraft-1.21-pre2.jar", "1.21-pre2"},
                {"/libs/gson-2.11.0.jar", null},
                // V9.2 回归：httpclient 含子串 client，旧实现误报 4.5.13
                {"/libs/httpclient-4.5.13.jar", null},
                {"/libs/httpclient-4.5.13.jar:/libs/gson-2.11.0.jar:/libs/minecraft-1.20.4-server.jar", "1.20.4"},
        };
        boolean all = true;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < cases.length; i++) {
            String expect = cases[i][1] == null ? VersionDetector.UNRESOLVED : cases[i][1];
            String expectFrom = cases[i][1] == null ? "none" : "L4";
            ChildResult r = s.child(s.nextWork(), null, null, "--set-cp", cases[i][0]);
            verifyChild(ctx, "T3G-05" + (char) ('a' + i), r);
            boolean ok = expectChild(ctx, "T3G-05" + (char) ('a' + i), r, expect, expectFrom);
            if (cases[i][1] != null) {
                ok &= diagHas(r, "L4", "classpath 文件名: 命中");
            }
            all &= ok;
            sb.append(cases[i][0]).append("->").append(r.value).append("/")
                    .append(r.from).append(ok ? " ✓" : " ✗").append("; ");
        }
        NexusLogger.result("SELFTEST T3G-05 l4-classpath: " + (all ? "PASS" : "FAIL")
                + " (" + sb + ")");
    }

    // ==================== T3G-06 L5 version 清单（子进程） ====================

    private static void groupL5(Ctx ctx, Suite s) throws Exception {
        boolean all = true;
        StringBuilder sb = new StringBuilder();
        // a: id 字段
        Path wa = s.nextWork();
        json(wa, "version.json", "{\"id\":\"1.20.4\"}");
        ChildResult ra = s.child(wa, null, null);
        verifyChild(ctx, "T3G-06a", ra);
        all &= expectChild(ctx, "T3G-06a", ra, "1.20.4", "L5")
                && diagHas(ra, "L5", "version 清单: 命中");
        sb.append("id->").append(ra.value).append("; ");
        // b: snapshot 字段
        Path wb = s.nextWork();
        json(wb, "version.json", "{\"snapshot\":\"24w06a\"}");
        ChildResult rb = s.child(wb, null, null);
        verifyChild(ctx, "T3G-06b", rb);
        all &= expectChild(ctx, "T3G-06b", rb, VersionDetector.UNRESOLVED, "none");
        sb.append("snapshot-rejected->").append(rb.value).append("; ");
        // c: latest.release 优先于 latest.snapshot
        Path wc = s.nextWork();
        json(wc, "version.json", "{\"latest\":{\"release\":\"1.21.1\",\"snapshot\":\"24w06a\"}}");
        ChildResult rc = s.child(wc, null, null);
        verifyChild(ctx, "T3G-06c", rc);
        all &= expectChild(ctx, "T3G-06c", rc, VersionDetector.UNRESOLVED, "none");
        sb.append("latest.rejected->").append(rc.value).append("; ");
        // d: version_manifest.json
        Path wd = s.nextWork();
        json(wd, "version_manifest.json", "{\"latest\":{\"release\":\"1.16.5\"}}");
        ChildResult rd = s.child(wd, null, null);
        verifyChild(ctx, "T3G-06d", rd);
        all &= expectChild(ctx, "T3G-06d", rd, VersionDetector.UNRESOLVED, "none");
        sb.append("manifest.rejected->").append(rd.value).append("; ");
        // e: version.json 优先于 version_manifest.json（同目录）
        Path we = s.nextWork();
        json(we, "version.json", "{\"id\":\"1.20.4\"}");
        json(we, "version_manifest.json", "{\"latest\":{\"release\":\"1.21.1\"}}");
        ChildResult re = s.child(we, null, null);
        verifyChild(ctx, "T3G-06e", re);
        all &= expectChild(ctx, "T3G-06e", re, "1.20.4", "L5");
        sb.append("version.json-id->").append(re.value).append("; ");
        // f: data 子目录扫描
        Path wf = s.nextWork();
        json(wf, "data/version.json", "{\"id\":\"1.18.2\"}");
        ChildResult rf = s.child(wf, null, null);
        verifyChild(ctx, "T3G-06f", rf);
        all &= expectChild(ctx, "T3G-06f", rf, "1.18.2", "L5");
        sb.append("data-subdir->").append(rf.value).append("; ");
        // g: 无效字段（垃圾串）
        Path wg = s.nextWork();
        json(wg, "version.json", "{\"id\":\"garbage\"}");
        ChildResult rg = s.child(wg, null, null);
        verifyChild(ctx, "T3G-06g", rg);
        all &= expectChild(ctx, "T3G-06g", rg, VersionDetector.UNRESOLVED, "none")
                && diagHas(rg, "L5", "字段无效");
        sb.append("garbage->").append(rg.value).append("; ");
        // h: 非字符串字段（数字）
        Path wh = s.nextWork();
        json(wh, "version.json", "{\"id\":123}");
        ChildResult rh = s.child(wh, null, null);
        verifyChild(ctx, "T3G-06h", rh);
        all &= expectChild(ctx, "T3G-06h", rh, VersionDetector.UNRESOLVED, "none");
        sb.append("numeric-id->").append(rh.value);
        NexusLogger.result("SELFTEST T3G-06 l5-manifest: " + (all ? "PASS" : "FAIL")
                + " (" + sb + ")");
    }

    // ==================== T3G-07 L6 类特征探测（子进程 + 反射冻结） ====================

    private static void groupL6(Ctx ctx, Suite s) throws Exception {
        // a) FAMILY_PROBES 清单冻结（反射逐项 deep-equals）
        boolean frozen = false;
        try {
            Field f = VersionDetector.class.getDeclaredField("FAMILY_PROBES");
            f.setAccessible(true);
            String[][] probes = (String[][]) f.get(null);
            frozen = probes != null && probes.length == EXPECTED_FAMILY_PROBES.length
                    && Arrays.deepEquals(probes, EXPECTED_FAMILY_PROBES);
            if (!frozen) {
                ctx.ok("T3G-07a", false, "FAMILY_PROBES 漂移: 实得 "
                        + (probes == null ? "null" : Arrays.deepToString(probes)));
            }
        } catch (Throwable t) {
            ctx.ok("T3G-07a", false, "反射读取 FAMILY_PROBES 失败: " + t);
        }
        // b) 自身垫片剔除：与 VersionDetector 同代码源的 Items 类不算宿主证据
        boolean ownOk = false;
        boolean ownNote = false;
        Path items = s.rtDir.resolve("net/minecraft/world/item/Items.class");
        try {
            Files.createDirectories(items.getParent());
            Files.write(items, minimalClassBytes("net.minecraft.world.item.Items"));
            ChildResult r = s.child(s.nextWork(), null, null);
            verifyChild(ctx, "T3G-07b", r);
            ownOk = expectChild(ctx, "T3G-07b", r, VersionDetector.UNRESOLVED, "none");
            ownNote = diagHas(r, "L6", "垫片已剔除") && diagHas(r, "L6", "Items");
            ctx.ok("T3G-07b-note", ownNote,
                    "L6 未命中行应含垫片剔除证据: " + levelLine(r, "L6"));
        } finally {
            try {
                Files.deleteIfExists(items);
                Files.deleteIfExists(items.getParent());
                Files.deleteIfExists(items.getParent().getParent());
                Files.deleteIfExists(items.getParent().getParent().getParent());
            } catch (IOException ignored) {
                // 残留同源 Items 不影响后续断言（own 恒为未命中语义）
            }
        }
        // c) 外来类（独立 jar 的 Screen）→ 家族级标签，绝不给精确号
        ChildResult rf = s.child(s.nextWork(), null, s.probeJar);
        verifyChild(ctx, "T3G-07c", rf);
        boolean foreign = expectChild(ctx, "T3G-07c", rf, "1.17-family", "L6")
                && diagHas(rf, "L6", "家族级类特征估计") && diagHas(rf, "L6", "Screen");
        ctx.ok("T3G-07c-family", rf.value != null && rf.value.endsWith("-family"),
                "L6 必须只给家族级标签，实得 " + rf.value);
        NexusLogger.result("SELFTEST T3G-07 l6-class-probe: "
                + (frozen && ownOk && ownNote && foreign ? "PASS" : "FAIL")
                + " (probes-frozen=" + frozen + "; own-stub-excluded=" + ownOk
                + "/" + ownNote + "; foreign->" + rf.value + "/" + rf.from + "=" + foreign + ")");
    }

    // ==================== T3G-08 L7 versions 目录（子进程） ====================

    private static void groupL7(Ctx ctx, Suite s) throws Exception {
        boolean all = true;
        StringBuilder sb = new StringBuilder();
        // a: 无佐证，字典序取首
        Path wa = s.nextWork();
        dir(wa, "versions/1.18.2");
        dir(wa, "versions/1.16.5");
        dir(wa, "versions/1.20.4");
        ChildResult ra = s.child(wa, null, null);
        verifyChild(ctx, "T3G-08a", ra);
        all &= expectChild(ctx, "T3G-08a", ra, "1.16.5", "L7")
                && diagHas(ra, "L7", "仅目录名");
        sb.append("no-evidence->").append(ra.value).append("; ");
        // b: 同名 jar 佐证优先于字典序
        Path wb = s.nextWork();
        dir(wb, "versions/1.16.5");
        file(wb, "versions/1.20.4/1.20.4.jar");
        ChildResult rb = s.child(wb, null, null);
        verifyChild(ctx, "T3G-08b", rb);
        all &= expectChild(ctx, "T3G-08b", rb, "1.20.4", "L7")
                && diagHas(rb, "L7", "在场");
        sb.append("evidence->").append(rb.value).append("; ");
        // c: 非版本目录名忽略
        Path wc = s.nextWork();
        dir(wc, "versions/garbage");
        dir(wc, "versions/1.18.2");
        ChildResult rc = s.child(wc, null, null);
        verifyChild(ctx, "T3G-08c", rc);
        all &= expectChild(ctx, "T3G-08c", rc, "1.18.2", "L7");
        sb.append("non-version-ignored->").append(rc.value);
        NexusLogger.result("SELFTEST T3G-08 l7-versions-dir: " + (all ? "PASS" : "FAIL")
                + " (" + sb + ")");
    }

    // ==================== T3G-09 L8 fixture jar 文件名（子进程） ====================

    private static void groupL8(Ctx ctx, Suite s) throws Exception {
        boolean all = true;
        StringBuilder sb = new StringBuilder();
        // a: dist/fixtures
        Path wa = s.nextWork();
        file(wa, "dist/fixtures/minecraft-1.16.5-server.jar");
        ChildResult ra = s.child(wa, null, null);
        verifyChild(ctx, "T3G-09a", ra);
        all &= expectChild(ctx, "T3G-09a", ra, "1.16.5", "L8")
                && diagHas(ra, "L8", "jar 文件名: 命中");
        sb.append("fixtures->").append(ra.value).append("; ");
        // b: data
        Path wb = s.nextWork();
        file(wb, "data/24w06a-client.jar");
        ChildResult rb = s.child(wb, null, null);
        verifyChild(ctx, "T3G-09b", rb);
        all &= expectChild(ctx, "T3G-09b", rb, "24w06a", "L8");
        sb.append("data->").append(rb.value).append("; ");
        // c: dist/fixtures 优先于 data
        Path wc = s.nextWork();
        file(wc, "dist/fixtures/minecraft-1.16.5-server.jar");
        file(wc, "data/24w06a-client.jar");
        ChildResult rc = s.child(wc, null, null);
        verifyChild(ctx, "T3G-09c", rc);
        all &= expectChild(ctx, "T3G-09c", rc, "1.16.5", "L8");
        sb.append("precedence->").append(rc.value).append("; ");
        // d: 库版本号消歧（无标记不采信）
        Path wd = s.nextWork();
        file(wd, "dist/fixtures/nxlib-2.11.0.jar");
        ChildResult rd = s.child(wd, null, null);
        verifyChild(ctx, "T3G-09d", rd);
        all &= expectChild(ctx, "T3G-09d", rd, VersionDetector.UNRESOLVED, "none");
        sb.append("lib-version-rejected->").append(rd.value);
        NexusLogger.result("SELFTEST T3G-09 l8-jar-names: " + (all ? "PASS" : "FAIL")
                + " (" + sb + ")");
    }

    // ==================== T3G-10 UNRESOLVED 语义（子进程） ====================

    private static void groupUnresolved(Ctx ctx, Suite s) throws Exception {
        // a: 全空环境 → unresolved from none，8 级全部未命中，RESULT 行精确文本
        ChildResult r = s.child(s.nextWork(), null, null);
        verifyChild(ctx, "T3G-10a", r);
        boolean val = expectChild(ctx, "T3G-10a", r, VersionDetector.UNRESOLVED, "none");
        boolean notUnknown = !"unknown".equalsIgnoreCase(r.value);
        ctx.ok("T3G-10a-notunknown", notUnknown, "无证据时绝不允许 'unknown'，实得 " + r.value);
        boolean allMiss = true;
        for (int i = 1; i <= 8; i++) {
            allMiss &= levelLine(r, "L" + i).contains("未命中");
        }
        ctx.ok("T3G-10a-miss", allMiss, "8 级应全部为未命中行: " + r.diag);
        String exact = "RESULT: unresolved from none（8 级回退全部未命中——绝不返回 unknown）";
        boolean exactOk = r.diag.size() == 9 && exact.equals(r.diag.get(8));
        ctx.ok("T3G-10a-result", exactOk, "RESULT 行应为 [" + exact + "]，实得 "
                + (r.diag.isEmpty() ? "<空>" : r.diag.get(r.diag.size() - 1)));
        // b: diagnostics() 未检测先调用 → 现场补跑（--diag-first 子进程）
        ChildResult r2 = s.child(s.nextWork(), null, null, "--diag-first");
        boolean diagFirst = r2.end && r2.exit == 0 && "none".equals(r2.from)
                && r2.value == null && r2.diag.size() == 9
                && r2.diag.get(8).startsWith("RESULT: unresolved from none");
        ctx.ok("T3G-10b", diagFirst, "diagnostics() 先于 detect() 调用应现场补跑: end=" + r2.end
                + " exit=" + r2.exit + " from=" + r2.from + " lines=" + r2.diag.size());
        NexusLogger.result("SELFTEST T3G-10 unresolved-semantics: "
                + (val && notUnknown && allMiss && exactOk && diagFirst ? "PASS" : "FAIL")
                + " (value=" + r.value + "/from=" + r.from + "; 8-level-miss=" + allMiss
                + "; exact-RESULT=" + exactOk + "; diag-first-autorun=" + diagFirst + ")");
    }

    // ==================== T3G-11 跨级优先级（子进程） ====================

    private static void groupPriority(Ctx ctx, Suite s) throws Exception {
        boolean all = true;
        StringBuilder sb = new StringBuilder();
        // p1: L2 > L5
        Path w1 = s.nextWork();
        json(w1, "version.json", "{\"id\":\"1.20.4\"}");
        ChildResult r1 = s.child(w1, Map.of(ENV, "1.19.2"), null);
        verifyChild(ctx, "T3G-11a", r1);
        all &= expectChild(ctx, "T3G-11a", r1, "1.19.2", "L2");
        sb.append("L2>L5->").append(r1.value).append("; ");
        // p2: L3 > L5
        Path w2 = s.nextWork();
        json(w2, "version.json", "{\"id\":\"1.20.4\"}");
        ChildResult r2 = s.child(w2, null, null, "--set-cmd", "--gameVersion 1.18.2");
        verifyChild(ctx, "T3G-11b", r2);
        all &= expectChild(ctx, "T3G-11b", r2, "1.18.2", "L3");
        sb.append("L3>L5->").append(r2.value).append("; ");
        // p3: L4 > L5
        Path w3 = s.nextWork();
        json(w3, "version.json", "{\"id\":\"1.20.4\"}");
        ChildResult r3 = s.child(w3, null, null, "--set-cp", "/libs/minecraft-1.19.2-server.jar");
        verifyChild(ctx, "T3G-11c", r3);
        all &= expectChild(ctx, "T3G-11c", r3, "1.19.2", "L4");
        sb.append("L4>L5->").append(r3.value).append("; ");
        // p4: L5 > L6 > L7 > L8（version.json 在场）
        Path w4 = s.nextWork();
        json(w4, "version.json", "{\"id\":\"1.20.4\"}");
        dir(w4, "versions/1.16.5");
        file(w4, "dist/fixtures/minecraft-1.16.5-server.jar");
        ChildResult r4 = s.child(w4, null, s.probeJar);
        verifyChild(ctx, "T3G-11d", r4);
        all &= expectChild(ctx, "T3G-11d", r4, "1.20.4", "L5");
        sb.append("L5>rest->").append(r4.value).append("; ");
        // p5: L6 > L7 > L8（无清单，外来类特征在场）
        Path w5 = s.nextWork();
        dir(w5, "versions/1.16.5");
        file(w5, "dist/fixtures/minecraft-1.16.5-server.jar");
        ChildResult r5 = s.child(w5, null, s.probeJar);
        verifyChild(ctx, "T3G-11e", r5);
        all &= expectChild(ctx, "T3G-11e", r5, "1.17-family", "L6");
        sb.append("L6>rest->").append(r5.value).append("; ");
        // p6: L7 > L8
        Path w6 = s.nextWork();
        dir(w6, "versions/1.16.5");
        file(w6, "dist/fixtures/minecraft-1.16.5-server.jar");
        ChildResult r6 = s.child(w6, null, null);
        verifyChild(ctx, "T3G-11f", r6);
        all &= expectChild(ctx, "T3G-11f", r6, "1.16.5", "L7");
        sb.append("L7>L8->").append(r6.value).append("; ");
        // p7: L1 > 一切（属性 + 环境变量 + 命令行 + 清单 + versions 全在场）
        Path w7 = s.nextWork();
        json(w7, "version.json", "{\"id\":\"1.20.4\"}");
        dir(w7, "versions/1.20.4");
        ChildResult r7 = s.child(w7, Map.of(ENV, "1.19.2"), null,
                "--set", PROP + "=1.21.1", "--set-cmd", "--gameVersion 1.18.2");
        verifyChild(ctx, "T3G-11g", r7);
        all &= expectChild(ctx, "T3G-11g", r7, "1.21.1", "L1");
        sb.append("L1>all->").append(r7.value);
        NexusLogger.result("SELFTEST T3G-11 cross-level-priority: " + (all ? "PASS" : "FAIL")
                + " (" + sb + ")");
    }

    // ==================== 套件基础设施 ====================

    /** 断言上下文：计数 + 失败收集。 */
    private static final class Ctx {
        final List<String> failures;
        int passed;
        int total;

        Ctx(List<String> failures) {
            this.failures = failures;
        }

        boolean ok(String id, boolean cond, String detail) {
            total++;
            if (cond) {
                passed++;
                return true;
            }
            failures.add(id + (detail == null || detail.isEmpty() ? "" : " " + detail));
            return false;
        }
    }

    /** 一套临时环境：根目录 + 抽取的最小子进程运行时 + 外来探针 jar。 */
    private static final class Suite implements AutoCloseable {
        final Path root;
        final Path rtDir;
        final Path probeJar;
        int seq;
        int childCount;

        Suite() throws IOException {
            root = Files.createTempDirectory("nxtg");
            rtDir = Files.createTempDirectory(root, "rt");
            probeJar = root.resolve("nxprobe.jar");
            extractRuntime();
            buildProbeJar();
        }

        /** 下一个用例的干净 cwd（root/cN/work；parent=root 亦受控）。 */
        Path nextWork() throws IOException {
            Path work = root.resolve("c" + (++seq)).resolve("work");
            Files.createDirectories(work);
            return work;
        }

        /**
         * 从当前类路径抽取最小运行时（VersionDetector 同字节拷贝 → 子进程确定性）。
         * 每个固定类连同其全部内部类递归抽取（getDeclaredClasses）——方法签名与
         * 字节码引用它们，漏抽会在子进程链接期直接 NoClassDefFoundError。
         */
        private void extractRuntime() throws IOException {
            ClassLoader cl = SelfTestVersionDetector.class.getClassLoader();
            List<String> resources = new ArrayList<>();
            for (Class<?> c : RT_CLASSES) {
                collectClassResources(c, resources);
            }
            for (String res : resources) {
                Path target = rtDir.resolve(res);
                Files.createDirectories(target.getParent());
                try (InputStream in = cl.getResourceAsStream(res)) {
                    if (in == null) {
                        throw new IOException("类路径资源缺失（编译面不完整？）: " + res);
                    }
                    Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
                }
            }
        }

        /** 外来探针 jar：仅含 net.minecraft.client.gui.screens.Screen（FAMILY_PROBES[1]）。 */
        private void buildProbeJar() throws IOException {
            try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(probeJar))) {
                out.putNextEntry(new JarEntry("net/minecraft/client/gui/screens/Screen.class"));
                out.write(minimalClassBytes("net.minecraft.client.gui.screens.Screen"));
                out.closeEntry();
            }
        }

        /** 启动子进程：受控 cwd/env/cp，解析机器可读协议。 */
        ChildResult child(Path work, Map<String, String> envOverrides, Path extraCp,
                String... args) throws Exception {
            childCount++;
            String label = "c" + seq;
            Path errFile = root.resolve("stderr-" + label + ".txt");
            String javaBin = Paths.get(System.getProperty("java.home"), "bin", "java").toString();
            List<String> cmd = new ArrayList<>();
            cmd.add(javaBin);
            cmd.add("-Xmx256m");
            cmd.add("-Dstdout.encoding=UTF-8");
            cmd.add("-Dstderr.encoding=UTF-8");
            cmd.add("-cp");
            cmd.add(extraCp == null ? rtDir.toString()
                    : rtDir + File.pathSeparator + extraCp);
            cmd.add(SelfTestVersionDetector.class.getName());
            cmd.add("--child");
            cmd.addAll(Arrays.asList(args));
            ProcessBuilder pb = new ProcessBuilder(cmd);
            pb.directory(work.toFile());
            pb.redirectError(errFile.toFile());
            Map<String, String> env = pb.environment();
            env.remove(ENV); // 基线：默认剥除 L2 证据，保证低级用例确定性
            if (envOverrides != null) {
                env.putAll(envOverrides);
            }
            Process p = pb.start();
            ChildResult r = new ChildResult();
            if (!p.waitFor(60, TimeUnit.SECONDS)) {
                p.destroyForcibly();
                throw new IllegalStateException("子进程超时（" + label + "）："
                        + String.join(" ", cmd));
            }
            r.exit = p.exitValue();
            r.rawOut = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            for (String line : r.rawOut.split("\\R", -1)) {
                if (line.startsWith("VALUE=")) {
                    r.value = line.substring(6);
                } else if (line.startsWith("FROM=")) {
                    r.from = line.substring(5);
                } else if (line.startsWith("DIAG=")) {
                    r.diag.add(line.substring(5));
                } else if (line.startsWith("END=")) {
                    r.end = true;
                }
            }
            if (r.exit != 0) {
                r.rawErr = new String(Files.readAllBytes(errFile), StandardCharsets.UTF_8);
            }
            return r;
        }

        @Override
        public void close() {
            deleteTree(root);
        }
    }

    /** 子进程结果（--child 协议解析）。 */
    private static final class ChildResult {
        int exit = -1;
        boolean end;
        String value;
        String from;
        String rawOut;
        String rawErr;
        final List<String> diag = new ArrayList<>();
    }

    /** 组执行守卫：单组崩溃不拖垮整套。 */
    private interface GroupBody {
        void run() throws Exception;
    }

    private static void group(Ctx ctx, String id, GroupBody body) {
        try {
            body.run();
        } catch (Throwable t) {
            ctx.ok(id + "-crash", false, String.valueOf(t));
            NexusLogger.error(id + " 自测组崩溃", t);
        }
    }

    // ==================== 断言与工具 ====================

    /** 类及其全部内部类的 .class 资源路径递归收集。 */
    private static void collectClassResources(Class<?> c, List<String> out) {
        out.add(c.getName().replace('.', '/') + ".class");
        for (Class<?> inner : c.getDeclaredClasses()) {
            collectClassResources(inner, out);
        }
    }

    /** detect() 契约：no-throw 之外，绝不返回 null/空/"unknown"（违者直接判组失败）。 */
    private static String detectChecked() {
        String v = VersionDetector.detect();
        if (v == null || v.isEmpty() || "unknown".equalsIgnoreCase(v)) {
            throw new AssertionError("detect() 违反 no-unknown 契约: '" + v + "'");
        }
        return v;
    }

    /** 子进程全局不变量：协议完整 / 值合法 / 9 行 / RESULT 一致。 */
    private static void verifyChild(Ctx ctx, String id, ChildResult r) {
        boolean boot = r.end && r.exit == 0 && r.value != null && r.from != null;
        ctx.ok(id + "-boot", boot, "子进程输出不完整: exit=" + r.exit + " end=" + r.end
                + " value=" + r.value + " from=" + r.from
                + (r.rawErr == null || r.rawErr.isBlank() ? "" : "\nstderr: "
                        + abbreviate(r.rawErr, 800)));
        if (!boot) {
            return;
        }
        ctx.ok(id + "-nounknown", !r.value.isEmpty() && !"unknown".equalsIgnoreCase(r.value),
                "detect() 返回非法值 '" + r.value + "'");
        ctx.ok(id + "-levels", r.diag.size() == 9,
                "diagnostics() 应 9 行，实得 " + r.diag.size() + ": " + r.diag);
        if (!r.diag.isEmpty()) {
            ctx.ok(id + "-result",
                    r.diag.get(r.diag.size() - 1)
                            .startsWith("RESULT: " + r.value + " from " + r.from),
                    "RESULT 行与 value/from 不一致: " + r.diag.get(r.diag.size() - 1));
        }
    }

    private static boolean expectChild(Ctx ctx, String id, ChildResult r,
            String expectValue, String expectFrom) {
        boolean ok = expectValue.equals(r.value) && expectFrom.equals(r.from);
        ctx.ok(id, ok, "期望 " + expectValue + "/" + expectFrom + "，实得 " + r.value
                + "/" + r.from + "\n" + abbreviate(String.join("\n", r.diag), 1200));
        return ok;
    }

    private static boolean diagHas(ChildResult r, String level, String fragment) {
        for (String line : r.diag) {
            if (line.startsWith(level + " ") && line.contains(fragment)) {
                return true;
            }
        }
        return false;
    }

    private static String levelLine(ChildResult r, String level) {
        for (String line : r.diag) {
            if (line.startsWith(level + " ")) {
                return line;
            }
        }
        return "";
    }

    private static void restore(String key, String saved) {
        if (saved == null) {
            System.clearProperty(key);
        } else {
            System.setProperty(key, saved);
        }
    }

    private static String oneLine(String s) {
        return s == null ? "" : s.replace('\r', ' ').replace('\n', ' ');
    }

    private static String abbreviate(String s, int max) {
        if (s == null) {
            return "";
        }
        return s.length() <= max ? s : s.substring(0, max - 3) + "...";
    }

    // ---- fixture helpers（work 相对路径） ----

    private static Path file(Path work, String rel) throws IOException {
        Path p = work.resolve(rel);
        Files.createDirectories(p.getParent());
        Files.write(p, new byte[0]);
        return p;
    }

    private static Path dir(Path work, String rel) throws IOException {
        Path p = work.resolve(rel);
        Files.createDirectories(p);
        return p;
    }

    private static Path json(Path work, String rel, String content) throws IOException {
        Path p = work.resolve(rel);
        Files.createDirectories(p.getParent());
        Files.write(p, content.getBytes(StandardCharsets.UTF_8));
        return p;
    }

    private static void deleteTree(Path dir) {
        if (dir == null || !Files.exists(dir)) {
            return;
        }
        try (Stream<Path> s = Files.walk(dir)) {
            s.sorted(Comparator.reverseOrder()).forEach(p -> {
                try {
                    Files.deleteIfExists(p);
                } catch (IOException ignored) {
                    // 尽力清理，失败不阻断
                }
            });
        } catch (IOException ignored) {
            // 同上
        }
    }

    /**
     * 手工合成最小合法 class 文件字节（public 类 + 默认构造器，版本头 Java 8），
     * 供 L6 类特征探针 fixture 使用。与 V9SelfTest.minimalClassBytes 同技法，
     * 参数化为任意内部名（常量池：Class(this)/Class(Object)/Utf8×5/NameAndType/Methodref）。
     */
    private static byte[] minimalClassBytes(String fqnDotted) {
        try {
            byte[] name = fqnDotted.replace('.', '/').getBytes(StandardCharsets.UTF_8);
            byte[] obj = "java/lang/Object".getBytes(StandardCharsets.UTF_8);
            byte[] init = "<init>".getBytes(StandardCharsets.UTF_8);
            byte[] voidDesc = "()V".getBytes(StandardCharsets.UTF_8);
            byte[] code = "Code".getBytes(StandardCharsets.UTF_8);
            ByteArrayOutputStream bos = new ByteArrayOutputStream(160);
            DataOutputStream out = new DataOutputStream(bos);
            out.writeInt(0xCAFEBABE);
            out.writeShort(0);   // minor_version
            out.writeShort(52);  // major_version = Java 8
            out.writeShort(10);  // constant_pool_count（索引 1..9）
            out.writeByte(7); out.writeShort(2);                                  // #1 Class(this)
            out.writeByte(1); out.writeShort(name.length); out.write(name);        // #2 Utf8(name)
            out.writeByte(7); out.writeShort(4);                                  // #3 Class(Object)
            out.writeByte(1); out.writeShort(obj.length); out.write(obj);          // #4 Utf8(Object)
            out.writeByte(1); out.writeShort(init.length); out.write(init);        // #5 Utf8("<init>")
            out.writeByte(1); out.writeShort(voidDesc.length); out.write(voidDesc);// #6 Utf8("()V")
            out.writeByte(1); out.writeShort(code.length); out.write(code);        // #7 Utf8("Code")
            out.writeByte(12); out.writeShort(5); out.writeShort(6);              // #8 NameAndType
            out.writeByte(10); out.writeShort(3); out.writeShort(8);              // #9 Methodref
            out.writeShort(0x0021); // access_flags: public super
            out.writeShort(1);      // this_class
            out.writeShort(3);      // super_class
            out.writeShort(0);      // interfaces_count
            out.writeShort(0);      // fields_count
            out.writeShort(1);      // methods_count：默认构造器
            out.writeShort(0x0001); //   access_flags: public
            out.writeShort(5);      //   name_index
            out.writeShort(6);      //   descriptor_index
            out.writeShort(1);      //   attributes_count
            out.writeShort(7);      //     attribute_name_index: Code
            out.writeInt(17);       //     attribute_length
            out.writeShort(1);      //     max_stack
            out.writeShort(1);      //     max_locals
            out.writeInt(5);        //     code_length
            out.writeByte(0x2A);    //       aload_0
            out.writeByte(0xB7); out.writeShort(9); //       invokespecial #9
            out.writeByte(0xB1);    //       return
            out.writeShort(0);      //     exception_table_length
            out.writeShort(0);      //     attributes_count
            out.writeShort(0);      // class attributes_count
            out.flush();
            return bos.toByteArray();
        } catch (IOException impossible) {
            throw new IllegalStateException("内存 class 合成失败", impossible);
        }
    }
}
