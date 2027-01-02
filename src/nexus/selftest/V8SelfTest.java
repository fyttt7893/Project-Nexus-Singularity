package nexus.selftest;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * v8 内核自检统一入口（混沌测试各轮前跑的门禁，Round 3 SA-3.10 加固）。
 *
 * 用法：
 * <pre>
 * java -cp "&lt;classes&gt;:build/classes:lib/*" nexus.selftest.V8SelfTest                 # 全量门禁（无参）
 * java -cp "..." nexus.selftest.V8SelfTest selftest [workDir]                                 # 同上，可指定产物目录
 * java -cp "..." nexus.selftest.V8SelfTest f11 &lt;workDir&gt;                                   # 仅 F11 真实往返（旧语义不变）
 * </pre>
 *
 * <p>门禁项（每项完成后打印一行 {@code [V8SELFTEST] <name>: PASS|FAIL|SKIP (detail)}，
 * 全部跑完后打印总计 {@code V8SELFTEST: PASS|FAIL (N/M)[ skipped=K]}，N/M = PASS/(PASS+FAIL)，
 * SKIP 不计入分母；任一 FAIL → 退出码 1，SKIP 不致红）：</p>
 * <ol>
 *   <li>{@code srg-remapper}：{@code nexus.translate.ForgeSrgRemapper.selfTest()}（反射直调、进程内，
 *       返回单行 {@code [SRG] selftest PASS|FAIL|WARN}；WARN = 环境缺口，按其自身 main 语义记 SKIP）；</li>
 *   <li>{@code bukkit-api}：{@code nexus.bukkit.BukkitApiSelfTest.main}（子 JVM）；</li>
 *   <li>{@code iremapper-target-remap}：{@link IRemapperTargetRemapSelfTest} main（子 JVM）。<b>保留其 SKIP 语义</b>：
 *       {@code -Dnexus.selftest.clientJar} 未设时自动探测 {@code real_client/1.21.1/client-1.21.1.jar}，
 *       存在则真实运行，缺失则子进程自报 SKIP（显式设置为空串 = 强制不跑 → SKIP）；</li>
 *   <li>{@code jarjar-real-corpus}：{@link JarJarRealCorpusSelfTest} main（子 JVM，参数 = 仓库根 cwd；
 *       真实语料缺失时其自身退化为合成语料）；</li>
 *   <li>{@code f11-transpile-roundtrip}：本类 {@code f11} 模式（子 JVM）：FutureMod
 *       {@code UnsupportedClassVersionError} 对照 → NexusClassLoader 转译装载探针往返。</li>
 * </ol>
 *
 * <p>main 入口项为何走子进程：这些入口在 FAIL 路径 {@code System.exit}（IRemapper 项任何结果都
 * exit），进程内直调会让首个失败项终止整个门禁，违反「失败不阻断其它项」。子进程只继承
 * {@code java.class.path}、cwd 与 {@code nexus.*} 系统属性；输出实时透传并落 {@code <workDir>/<name>.log}。
 * 单项超时（{@code -Dnexus.selftest.timeoutSeconds}，默认 600s）记 FAIL 并继续后续项。</p>
 *
 * <p>F11 模式（{@code V8SelfTest f11 <workDir>}）流程不变（全部真实执行）：</p>
 * <ol>
 *   <li>取自身类字节码（V8SelfTest.class，版本 = 当前 JVM）；</li>
 *   <li>头部 major 改写为未来版本（当前 JVM 上限 + 5，如 21 -> 70），落盘为 FutureMod.class；</li>
 *   <li>独立子进程以普通 URLClassLoader 直接装载：断言真实抛出 UnsupportedClassVersionError（对照组）；</li>
 *   <li>经内核 NexusClassLoader 隔离舱装载（F11 管线）：断言装载成功 + 反射调用命中 + 返回值正确；</li>
 *   <li>输出转译计数与 R2-12 三个自检面的一行计数汇总（{@link #selftestSummary()}）。</li>
 * </ol>
 */
public final class V8SelfTest {

    private static final String TAG = "[V8SELFTEST] ";

    /** 子自检入口（main 入口项走子 JVM； ForgeSrgRemapper 为静态方法，进程内反射直调）。 */
    private static final String SRG_CLASS = "nexus.translate.ForgeSrgRemapper";
    private static final String BUKKIT_MAIN = "nexus.bukkit.BukkitApiSelfTest";
    private static final String IREMAPPER_MAIN = "nexus.selftest.IRemapperTargetRemapSelfTest";
    private static final String JARJAR_MAIN = "nexus.selftest.JarJarRealCorpusSelfTest";

    /** IRemapperTargetRemapSelfTest 的真实资产开关（其自身 SKIP 语义的来源）。 */
    private static final String CLIENT_JAR_PROP = "nexus.selftest.clientJar";
    private static final String DEFAULT_CLIENT_JAR = "real_client/1.21.1/client-1.21.1.jar";

    /** 单项子进程超时（秒）。 */
    private static final String TIMEOUT_PROP = "nexus.selftest.timeoutSeconds";
    private static final long DEFAULT_TIMEOUT_SECONDS = 600L;
    private static final long MIN_TIMEOUT_SECONDS = 10L;

    /** 子进程输出捕获上限（判定用快照，超限丢弃最旧部分只保留尾部；完整输出已实时透传并落日志文件）。 */
    private static final int MAX_CAPTURED_CHARS = 256 * 1024;
    private static final int MAX_DETAIL_CHARS = 200;

    private static final Pattern SRG_CHECKS = Pattern.compile("checks=(\\d+)");
    /** 结论行特征：{@code XXX SELFTEST: PASS|FAIL|SKIP}（各子自检的总计行）。 */
    private static final Pattern VERDICT_LINE = Pattern.compile("SELFTEST:\\s*(PASS|FAIL|SKIP)\\b");
    private static final Pattern LEADING_TAG = Pattern.compile("^\\[[A-Z0-9-]+\\]\\s*");
    private static final Pattern SELFTEST_PREFIX = Pattern.compile("^.*?SELFTEST:\\s*(PASS|FAIL|SKIP)\\s*");
    private static final Pattern F11_SUFFIX = Pattern.compile("\\s*=>\\s*(PASS|FAIL)\\s*$");
    private static final Pattern WRAPPED_PARENS = Pattern.compile("^\\((.*)\\)$");

    private V8SelfTest() {
    }

    // ==================== 入口 ====================

    public static void main(String[] args) throws Exception {
        if (args.length >= 2 && "f11".equals(args[0])) {
            // 旧语义不变：仅 F11 往返，退出码 0/1
            Path work = Path.of(args[1]);
            Files.createDirectories(work);
            System.exit(runF11(work) ? 0 : 1);
            return;
        }
        Path work;
        if (args.length == 0 || "selftest".equals(args[0])) {
            work = args.length >= 2
                    ? Path.of(args[1]).toAbsolutePath().normalize()
                    : Files.createTempDirectory("v8selftest");
            Files.createDirectories(work);
        } else {
            System.err.println("Usage: V8SelfTest [selftest [workDir]]   # unified gate (default)");
            System.err.println("       V8SelfTest f11 <workDir>        # F11 round-trip only");
            System.exit(1);
            return;
        }
        System.exit(runAll(work));
    }

    /** 单项结论。 */
    private enum Verdict {
        PASS, FAIL, SKIP
    }

    private static final class ItemResult {
        final String name;
        final Verdict verdict;
        final String detail;

        ItemResult(String name, Verdict verdict, String detail) {
            this.name = name;
            this.verdict = verdict;
            this.detail = detail == null ? "" : detail;
        }
    }

    private static final class ChildResult {
        int exit = -1;
        boolean timedOut;
        String output = "";
    }

    // ==================== 统一门禁 ====================

    /**
     * 跑完全部门禁项，逐项打印结论，返回总退出码（0 = 无 FAIL，1 = 任一 FAIL）。
     * 不抛异常：单项异常在项内收敛为 FAIL，后续项照常执行。
     */
    public static int runAll(Path work) {
        Path repo = Path.of(System.getProperty("user.dir", ".")).toAbsolutePath().normalize();
        System.out.println(TAG + "=== unified kernel self-test gate === work=" + work + " repo=" + repo);
        System.out.println(TAG + "java=" + System.getProperty("java.version") + " timeout=" + timeoutSeconds() + "s/item");

        List<ItemResult> results = new ArrayList<>();
        results.add(runSrgRemapper());
        results.add(runChildMain("bukkit-api", BUKKIT_MAIN, List.of(), List.of(), work));
        results.add(runIremapper(repo, work));
        results.add(runChildMain("jarjar-real-corpus", JARJAR_MAIN, List.of(), List.of(repo.toString()), work));
        results.add(runChildMain("f11-transpile-roundtrip", V8SelfTest.class.getName(),
                List.of(), List.of("f11", work.resolve("f11").toString()), work));

        int pass = 0;
        int fail = 0;
        int skip = 0;
        StringBuilder recap = new StringBuilder(TAG + "items:");
        for (ItemResult r : results) {
            switch (r.verdict) {
                case PASS -> pass++;
                case FAIL -> fail++;
                default -> skip++;
            }
            recap.append(' ').append(r.name).append('=').append(r.verdict);
        }
        System.out.println(recap);

        StringBuilder total = new StringBuilder("V8SELFTEST: ").append(fail == 0 ? "PASS" : "FAIL")
                .append(" (").append(pass).append('/').append(pass + fail).append(')');
        if (skip > 0) {
            total.append(" skipped=").append(skip);
        }
        System.out.println(total);
        return fail == 0 ? 0 : 1;
    }

    /** 打印单项结论行并原样返回（每项一行：[V8SELFTEST] name: PASS|FAIL|SKIP (detail)）。 */
    private static ItemResult report(ItemResult r) {
        System.out.println(TAG + r.name + ": " + r.verdict
                + (r.detail.isEmpty() ? "" : " (" + r.detail + ")"));
        return r;
    }

    // ---------- 1) ForgeSrgRemapper.selfTest()：进程内反射直调 ----------

    static ItemResult runSrgRemapper() {
        String name = "srg-remapper";
        System.out.println(TAG + "--- " + name + ": " + SRG_CLASS + ".selfTest() [in-process, reflective] ---");
        String line;
        try {
            Method m = Class.forName(SRG_CLASS).getMethod("selfTest");
            line = String.valueOf(m.invoke(null));
            System.out.println(line);
        } catch (Throwable t) {
            Throwable c = (t instanceof InvocationTargetException && t.getCause() != null) ? t.getCause() : t;
            c.printStackTrace(System.err);
            return report(new ItemResult(name, Verdict.FAIL,
                    "selfTest() threw " + c.getClass().getSimpleName() + ": " + c.getMessage()));
        }
        // 其 main 的语义：PASS/WARN 退出码 0，FAIL 退出码 2；WARN = 环境缺口（非失败）→ 本门禁记 SKIP
        if (line.contains(" selftest FAIL")) {
            return report(new ItemResult(name, Verdict.FAIL, srgDetail(line, "FAIL")));
        }
        if (line.contains(" selftest PASS")) {
            return report(new ItemResult(name, Verdict.PASS, srgDetail(line, "PASS")));
        }
        if (line.contains(" selftest WARN")) {
            return report(new ItemResult(name, Verdict.SKIP, "environment gap: " + srgDetail(line, "WARN")));
        }
        return report(new ItemResult(name, Verdict.FAIL, "unrecognised selfTest() line: " + truncate(line, MAX_DETAIL_CHARS)));
    }

    private static String srgDetail(String line, String verdict) {
        if ("PASS".equals(verdict)) {
            Matcher m = SRG_CHECKS.matcher(line);
            return m.find() ? m.group() : "ok";
        }
        String marker = " selftest " + verdict + ":";
        int i = line.indexOf(marker);
        return i < 0 ? truncate(line, MAX_DETAIL_CHARS)
                : truncate(line.substring(i + marker.length()).trim(), MAX_DETAIL_CHARS);
    }

    // ---------- 3) IRemapperTargetRemapSelfTest：SKIP 语义保留 ----------

    static ItemResult runIremapper(Path repo, Path work) {
        String name = "iremapper-target-remap";
        String jar = System.getProperty(CLIENT_JAR_PROP);
        String source;
        if (jar == null) {
            Path candidate = repo.resolve(DEFAULT_CLIENT_JAR).toAbsolutePath().normalize();
            if (Files.isRegularFile(candidate)) {
                jar = candidate.toString();
                source = "auto-detected " + DEFAULT_CLIENT_JAR;
            } else {
                source = "-" + CLIENT_JAR_PROP + " unset and " + DEFAULT_CLIENT_JAR + " missing";
            }
        } else if (jar.isBlank()) {
            jar = null;
            source = "disabled by -D" + CLIENT_JAR_PROP + "= (blank)";
        } else {
            source = "via -D" + CLIENT_JAR_PROP;
        }
        System.out.println(TAG + name + ": client jar " + (jar == null
                ? "NOT available (" + source + ") -> child will SKIP"
                : source + ": " + jar));
        List<String> jvmArgs = jar == null ? List.of() : List.of("-D" + CLIENT_JAR_PROP + "=" + jar);
        return runChildMain(name, IREMAPPER_MAIN, jvmArgs, List.of(), work,
                "real obfuscated client jar unavailable (" + source + "); set -D" + CLIENT_JAR_PROP
                        + "=<client jar> to run this check");
    }

    // ---------- main 入口项：子 JVM 隔离执行 ----------

    static ItemResult runChildMain(String name, String mainClass, List<String> jvmArgs,
            List<String> appArgs, Path work) {
        return runChildMain(name, mainClass, jvmArgs, appArgs, work, null);
    }

    /**
     * 以独立 JVM 运行 {@code mainClass}（继承 java.class.path / cwd / nexus.* 属性），输出实时透传
     * 并落 {@code <work>/<name>.log}。判定：exit 0 且输出含 {@code SELFTEST: SKIP} → SKIP（detail 取
     * {@code skipDetail}，若给）；exit != 0 或输出含 {@code SELFTEST: FAIL} → FAIL；否则 PASS。超时 → FAIL。
     */
    static ItemResult runChildMain(String name, String mainClass, List<String> jvmArgs,
            List<String> appArgs, Path work, String skipDetail) {
        System.out.println(TAG + "--- " + name + ": " + mainClass + " [child JVM] ---");
        Path log = work.resolve(name + ".log");
        List<String> cmd = new ArrayList<>();
        cmd.add(javaBinary());
        cmd.addAll(forwardedNexusProperties());
        cmd.addAll(jvmArgs);
        cmd.add("-cp");
        cmd.add(System.getProperty("java.class.path"));
        cmd.add(mainClass);
        cmd.addAll(appArgs);

        ChildResult cr = runChild(cmd, log);
        if (cr.timedOut) {
            return report(new ItemResult(name, Verdict.FAIL,
                    "timed out after " + timeoutSeconds() + "s; log=" + log));
        }
        String summary = summaryLine(cr.output);
        String detail = detailOf(summary);
        if (cr.exit == 0 && cr.output.contains("SELFTEST: SKIP")) {
            String d = skipDetail != null ? skipDetail : detail;
            return report(new ItemResult(name, Verdict.SKIP, d.isEmpty() ? "child reported SKIP" : d));
        }
        if (cr.exit != 0 || cr.output.contains("SELFTEST: FAIL")) {
            return report(new ItemResult(name, Verdict.FAIL,
                    "exit=" + cr.exit + (detail.isEmpty() ? "" : "; " + detail) + "; log=" + log));
        }
        return report(new ItemResult(name, Verdict.PASS, detail.isEmpty() ? "exit=0" : detail));
    }

    /** 启动子进程，合并 stderr，边透传边捕获（有界）+ 落日志；带超时。 */
    private static ChildResult runChild(List<String> cmd, Path log) {
        ChildResult r = new ChildResult();
        StringBuilder captured = new StringBuilder();
        try {
            ProcessBuilder pb = new ProcessBuilder(cmd);
            pb.directory(new File(System.getProperty("user.dir", ".")));
            pb.redirectErrorStream(true);
            Process p = pb.start();
            Thread pump = new Thread(() -> pump(p, captured, log), "v8selftest-pump");
            pump.setDaemon(true);
            pump.start();
            if (!p.waitFor(timeoutSeconds(), TimeUnit.SECONDS)) {
                p.destroyForcibly();
                p.waitFor(30, TimeUnit.SECONDS);
                r.timedOut = true;
            } else {
                r.exit = p.exitValue();
            }
            pump.join(TimeUnit.SECONDS.toMillis(10));
        } catch (IOException | InterruptedException e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            r.output = "[V8SELFTEST] failed to run child process: " + e;
            System.out.println(r.output);
            return r;
        }
        synchronized (captured) {
            r.output = captured.toString();
        }
        return r;
    }

    private static void pump(Process p, StringBuilder captured, Path log) {
        try (BufferedReader in = new BufferedReader(
                new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8));
                BufferedWriter out = Files.newBufferedWriter(log, StandardCharsets.UTF_8,
                        StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING)) {
            String line;
            while ((line = in.readLine()) != null) {
                synchronized (captured) {
                    captured.append(line).append('\n');
                    if (captured.length() > MAX_CAPTURED_CHARS) {
                        // 只保留尾部（结论行在末尾），丢弃最旧的一半
                        captured.delete(0, captured.length() - MAX_CAPTURED_CHARS / 2);
                    }
                }
                System.out.println(line);
                out.write(line);
                out.newLine();
            }
        } catch (IOException e) {
            System.out.println(TAG + "child output pump: " + e);
        }
    }

    /** 当前 JVM 的 nexus.* 字符串属性 → 子 JVM 的 -D 参数（含 nexus.side / nexus.baseGameVersion 等）。 */
    static List<String> forwardedNexusProperties() {
        List<String> out = new ArrayList<>();
        for (Map.Entry<Object, Object> e : System.getProperties().entrySet()) {
            if (e.getKey() instanceof String && e.getValue() instanceof String
                    && ((String) e.getKey()).startsWith("nexus.")) {
                out.add("-D" + e.getKey() + "=" + e.getValue());
            }
        }
        out.sort(String::compareTo);
        return out;
    }

    static String javaBinary() {
        return ProcessHandle.current().info().command()
                .filter(c -> Files.isExecutable(Path.of(c)))
                .orElseGet(() -> Path.of(System.getProperty("java.home"), "bin", "java").toString());
    }

    static long timeoutSeconds() {
        String v = System.getProperty(TIMEOUT_PROP);
        if (v != null && !v.isBlank()) {
            try {
                return Math.max(MIN_TIMEOUT_SECONDS, Long.parseLong(v.trim()));
            } catch (NumberFormatException ignored) {
                System.out.println(TAG + "ignoring invalid " + TIMEOUT_PROP + "=" + v);
            }
        }
        return DEFAULT_TIMEOUT_SECONDS;
    }

    // ---------- 子进程输出摘要解析 ----------

    /**
     * 从末尾找结论行：优先含 {@code SELFTEST: PASS|FAIL|SKIP} 或 {@code => PASS|FAIL}（F11）的最后一行；
     * 否则最后非空行；无输出返回空串。
     */
    static String summaryLine(String output) {
        if (output == null || output.isEmpty()) {
            return "";
        }
        String[] lines = output.split("\n");
        String lastNonBlank = "";
        for (int i = lines.length - 1; i >= 0; i--) {
            String l = lines[i].trim();
            if (l.isEmpty()) {
                continue;
            }
            if (lastNonBlank.isEmpty()) {
                lastNonBlank = l;
            }
            if (VERDICT_LINE.matcher(l).find() || F11_SUFFIX.matcher(l).find()) {
                return l;
            }
        }
        return lastNonBlank;
    }

    /** 结论行 → 紧凑 detail：去前导标签、去 "XXX SELFTEST: PASS"、去 F11 的 "=> PASS"、去包裹括号。 */
    static String detailOf(String summary) {
        if (summary == null || summary.isBlank()) {
            return "";
        }
        String s = LEADING_TAG.matcher(summary).replaceFirst("");
        s = SELFTEST_PREFIX.matcher(s).replaceFirst("");
        s = F11_SUFFIX.matcher(s).replaceFirst("");
        s = s.trim();
        Matcher parens = WRAPPED_PARENS.matcher(s);
        if (parens.matches()) {
            s = parens.group(1);
        }
        return truncate(s.trim(), MAX_DETAIL_CHARS);
    }

    private static String truncate(String s, int max) {
        if (s == null) {
            return "";
        }
        String t = s.replaceAll("\\s+", " ").trim();
        return t.length() <= max ? t : t.substring(0, max - 3) + "...";
    }

    // ==================== F11 真实往返（旧语义不变） ====================

    static boolean runF11(Path work) throws Exception {
        // 1) 取自身字节码
        String self = V8SelfTest.class.getName().replace('.', '/') + ".class";
        byte[] original = V8SelfTest.class.getClassLoader().getResourceAsStream(self).readAllBytes();
        int originalMajor = nexus.compat.ClassFileVersion.majorOf(original);
        int jvmMax = nexus.compat.ClassFileVersion.jvmMaxMajor();
        int futureMajor = jvmMax + 5;

        // 2) 改写为未来版本（模拟 Java 25+ mod）
        byte[] future = nexus.compat.ClassFileVersion.withVersion(original, futureMajor, 0);
        Path futureJar = work.resolve("future-mod.jar");
        writeJarEntry(futureJar, "nexus/selftest/V8SelfTest.class", future);

        System.out.println("[F11-SELFTEST] original class v" + originalMajor
                + " (jvm max v" + jvmMax + ") -> forged v" + futureMajor);

        // 3) 对照组：普通 URLClassLoader 直接装载 -> 必须真实失败
        boolean controlFailedAsExpected = false;
        String controlErr = "";
        try {
            java.net.URLClassLoader plain = new java.net.URLClassLoader(
                    new java.net.URL[]{futureJar.toUri().toURL()},
                    V8SelfTest.class.getClassLoader().getParent());
            Class<?> c = Class.forName("nexus.selftest.V8SelfTest", false, plain);
            System.out.println("[F11-SELFTEST] control unexpectedly loaded: " + c);
        } catch (Throwable expected) {
            controlFailedAsExpected = true;
            controlErr = expected.getClass().getSimpleName() + ": "
                    + String.valueOf(expected.getMessage()).split("\n")[0];
            System.out.println("[F11-SELFTEST] control (plain loader) failed as expected: "
                    + controlErr);
        }

        // 4) 实验组：NexusClassLoader 舱装载（F11 管线）-> 必须成功
        boolean pipelineLoaded = false;
        String pipelineResult = "";
        try {
            nexus.load.NexusClassLoader bay = new nexus.load.NexusClassLoader(
                    "f11-acceptance", futureJar, null);
            Class<?> loaded = bay.loadClass("nexus.selftest.V8SelfTest");
            // 反射调用 probe()：命中真实方法执行
            Method probe = loaded.getMethod("probe");
            Object out = probe.invoke(null);
            pipelineResult = String.valueOf(out);
            pipelineLoaded = "nexus-v8-f11-probe-ok".equals(pipelineResult);
            System.out.println("[F11-SELFTEST] pipeline loaded future class v" + futureMajor
                    + " and probe() returned: " + pipelineResult);
        } catch (Throwable t) {
            pipelineResult = t.getClass().getSimpleName() + ": " + t.getMessage();
            System.out.println("[F11-SELFTEST] pipeline FAILED: " + pipelineResult);
            Throwable cause = t.getCause();
            while (cause != null) {
                System.out.println("  caused by: " + cause.getClass().getSimpleName()
                        + ": " + String.valueOf(cause.getMessage()).split("\n")[0]);
                cause = cause.getCause();
            }
        }

        // 5) 转译计数（R2-12：切到管线实际使用的 nexus.load 规范实现——
        //    NexusClassLoader L278 调用的就是它，旧 compat 读数在此场景恒为 0）
        System.out.println("[F11-SELFTEST] transpiler counters: "
                + nexus.load.JavaVersionTranspiler.describe());

        // R2-12：三个新自检面（transpiler / jarjar / GL 桥接）的一行计数汇总
        System.out.println(selftestSummary());

        boolean pass = controlFailedAsExpected && pipelineLoaded;
        System.out.println("[F11-SELFTEST] controlRejected=" + controlFailedAsExpected
                + " pipelineLoaded=" + pipelineLoaded
                + " => " + (pass ? "PASS" : "FAIL"));
        return pass;
    }

    /** 验收探针（实验组反射调用目标）。 */
    public static String probe() {
        return "nexus-v8-f11-probe-ok";
    }

    /**
     * R2-12：三个新自检面的一行计数汇总（纯只读快照，任意时刻可调）：
     * transpiler 直通/降级(转译)/拒绝 + jarjar 提取 + GL 桥接 forwarded/degraded。
     * 计数器全部来自各面的公共静态 API（缺的已在本轮补齐），无反射。
     */
    public static String selftestSummary() {
        return "[V8-SELFTEST] transpiler=passthrough:"
                + nexus.load.JavaVersionTranspiler.passthroughCount()
                + "/transpiled:" + nexus.load.JavaVersionTranspiler.transpiledCount()
                + "/rejected:" + nexus.load.JavaVersionTranspiler.rejectedCount()
                + " jarjar=extracted:" + nexus.load.JarJarExtractor.extractedCount()
                + " gl=forwarded:" + nexus.render.opengl.GLDispatch.forwardedCount()
                + "/degraded:" + nexus.render.opengl.GLDispatch.degradedCount();
    }

    /** 写一个只含单条目的 jar（zip 结构，store 模式即可）。 */
    static void writeJarEntry(Path jarFile, String entryName, byte[] bytes) throws Exception {
        java.util.jar.Manifest mf = new java.util.jar.Manifest();
        mf.getMainAttributes().putValue("Manifest-Version", "1.0");
        try (java.util.jar.JarOutputStream out = new java.util.jar.JarOutputStream(
                Files.newOutputStream(jarFile), mf)) {
            java.util.jar.JarEntry entry = new java.util.jar.JarEntry(entryName);
            out.putNextEntry(entry);
            out.write(bytes);
            out.closeEntry();
        }
    }
}
