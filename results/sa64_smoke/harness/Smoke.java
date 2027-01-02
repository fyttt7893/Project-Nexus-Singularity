import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import nexus.bukkit.BukkitKernel;
import nexus.core.ModArtifact;
import nexus.load.NexusClassLoader;

/**
 * SA-6.4 冒烟（纯 JVM，不启动游戏/服务端）。真实 EssentialsX-2.20.1 jar 只经舱/独立
 * loader 加载，不进 JVM classpath（否则 parent-first 会让 "plugin.yml" 解析到 Essentials，
 * 掩盖夹具插件自身的加载路径——首轮冒烟实测踩坑）。
 *
 *  A. Bukkit 版本串契约面（EssentialsX VERSION_PATTERN 同源正则）
 *  B. 真实 EssentialsX VersionUtil 严解析（根修点，行为级；org.bukkit.craftbukkit.CraftServer
 *     桩已在 src/ 但尚未进当前 dist，本冒烟以补充 classpath 模拟下次构建后的 dist）
 *  C. 完整 loadPlugin 链：真实 EssentialsX jar
 *  D. 诊断加固：onDisable 次生异常掩盖主因的识别 + 被吞主因日志回捞（夹具复刻 handleCrash 形态）
 */
public class Smoke {

    static int pass = 0;
    static final List<String> failures = new ArrayList<>();

    /** EssentialsX 2.20.1 VersionUtil$BukkitVersion.VERSION_PATTERN 常量池原文。 */
    static final String ESS_VERSION_PATTERN =
            "^(\\d+)\\.(\\d+)\\.?([0-9]*)?(?:-pre(\\d))?(?:-rc(\\d+))?(?:-?R?([\\d.]+))?(?:-SNAPSHOT)?";

    static void check(String name, boolean ok, String detail) {
        if (ok) {
            pass++;
            System.out.println("PASS " + name + (detail.isEmpty() ? "" : " :: " + detail));
        } else {
            failures.add(name + " :: " + detail);
            System.out.println("FAIL " + name + " :: " + detail);
        }
    }

    public static void main(String[] args) throws Exception {
        Path essentials = Path.of(args.length > 0 ? args[0]
                : "/home/z/my-project/nexus-main/data/component_pool/EssentialsX-2.20.1.jar");
        BukkitKernel kernel = BukkitKernel.boot();

        // ---------- A. 版本串契约面 ----------
        String bukkitVersion = org.bukkit.Bukkit.getBukkitVersion();
        System.out.println("== Bukkit.getBukkitVersion() = " + bukkitVersion);
        check("A1 matches EssentialsX VERSION_PATTERN", bukkitVersion.matches(ESS_VERSION_PATTERN),
                bukkitVersion);
        check("A2 real Bukkit shape <mc>-R0.1-SNAPSHOT",
                bukkitVersion.endsWith("-R0.1-SNAPSHOT")
                        && bukkitVersion.split("-")[0].matches("\\d+\\.\\d+(\\.\\d+)?"),
                bukkitVersion);
        check("A3 no legacy -nexus suffix", !bukkitVersion.contains("-nexus"), bukkitVersion);
        check("A4 getVersion keeps MC token (WorldEdit/PaperLib)",
                org.bukkit.Bukkit.getVersion().contains("(MC: "), org.bukkit.Bukkit.getVersion());

        // ---------- B. 真实 EssentialsX VersionUtil 严解析（根修点） ----------
        URLClassLoader essLoader = new URLClassLoader(new URL[]{essentials.toUri().toURL()},
                ClassLoader.getSystemClassLoader());
        Throwable versionInitError = null;
        Object parsedVersion = null;
        try {
            Class<?> vu = Class.forName("com.earth2me.essentials.utils.VersionUtil", true, essLoader);
            parsedVersion = vu.getMethod("getServerBukkitVersion").invoke(null);
        } catch (Throwable t) {
            versionInitError = t;
        }
        check("B1 real VersionUtil init + parse OK", versionInitError == null,
                versionInitError == null ? String.valueOf(parsedVersion)
                        : chain(versionInitError));
        if (parsedVersion != null) {
            Field majorF = parsedVersion.getClass().getDeclaredField("major");
            Field minorF = parsedVersion.getClass().getDeclaredField("minor");
            majorF.setAccessible(true);
            minorF.setAccessible(true);
            String[] parts = bukkitVersion.split("-")[0].split("\\.");
            check("B2 parsed major/minor == reported release",
                    majorF.getInt(parsedVersion) == Integer.parseInt(parts[0])
                            && minorF.getInt(parsedVersion) == Integer.parseInt(parts[1]),
                    "parsed=" + parsedVersion + " release=" + bukkitVersion);
        }
        // 反证：旧实现字面串必然被同一解析器拒绝（根因归属证明）
        boolean legacyRejected = false;
        try {
            Class<?> bv = Class.forName("com.earth2me.essentials.utils.VersionUtil$BukkitVersion",
                    true, essLoader);
            Method fromString = bv.getMethod("fromString", String.class);
            try {
                fromString.invoke(null, "1.20.4-nexus");
            } catch (java.lang.reflect.InvocationTargetException e) {
                legacyRejected = e.getCause() instanceof IllegalArgumentException;
                System.out.println("   legacy literal rejected as expected: " + e.getCause());
            }
        } catch (Throwable t) {
            System.out.println("   legacy rejection probe skipped: " + t);
        }
        check("B3 legacy 1.20.4-nexus is rejected by the same parser", legacyRejected,
                "IllegalArgumentException expected");

        // ---------- C. 完整 loadPlugin 链（真实 EssentialsX jar） ----------
        // 说明： EssentiailsX onEnable 在我们的桥上还有后续桩缺口（ChatColor.MAGIC 等，见
        // progress/round_6_agent_4.md ROOT-CAUSE 第 3 层），因此本段断言的是「诊断能力 + 首层根因
        // 消失」，而不是「onEnable 成功」——后者依赖他人文件，如实留证。
        BukkitKernel.PluginLoadResult ess = load(kernel, essentials, "Essentials");
        String ed = String.valueOf(ess.diagnostic);
        System.out.println("== Essentials chain diagnostic =\n" + ed);
        check("C1 masked-primary note emitted (secondary NPE explicitly flagged)",
                ed.contains("note: reported exception was thrown inside onDisable"), firstLine(ed));
        check("C2 swallowed primary cause surfaced in diagnostic (plugin log tail)",
                ed.contains("plugin log tail:") && !ed.endsWith("plugin log tail: )"), firstLine(ed));
        check("C3 surfaced primary cause is no longer the version-format IAE (layer 1 fixed)",
                !ed.contains("is not in valid version format"), firstLine(ed));
        boolean providerNpeGone = !ed.contains("ServerStateProvider.isStopping()");
        System.out.println(providerNpeGone
                ? "INFO C4 Essentials onDisable no longer NPEs on ServerStateProvider"
                : "INFO C4 Essentials onDisable still NPEs on ServerStateProvider -> primary cause now "
                        + "named in the diagnostic; remaining stub gaps are outside SA-6.4 ownership "
                        + "(see REQUESTS)");

        // ---------- D. 诊断加固（Essentials handleCrash 同构夹具） ----------
        Path fixture = Path.of("/home/z/my-project/sa64_smoke/jars/MaskingPlugin.jar");
        java.nio.file.Files.createDirectories(fixture.getParent());
        buildFixture(fixture, Path.of("/home/z/my-project/sa64_smoke/pluginClasses"),
                "MaskingPlugin", "smoke.MaskingPlugin");
        BukkitKernel.PluginLoadResult masked = load(kernel, fixture, "MaskingPlugin");
        String d = String.valueOf(masked.diagnostic);
        System.out.println("== MaskingPlugin diagnostic =\n" + d);
        check("D1 masking note emitted", d.contains(
                "note: reported exception was thrown inside onDisable"), firstLine(d));
        check("D2 swallowed primary cause recovered from plugin log",
                d.contains("plugin log tail:") && d.contains("swallowed-primary:")
                        && d.contains("primary-cause-marker"), firstLine(d));
        check("D3 stage stays ON_ENABLE", "ON_ENABLE".equals(masked.stage), String.valueOf(masked.stage));
        check("D4 plugin name resolved from its own jar (not parent-first plugin.yml)",
                d.contains("plugin=MaskingPlugin"), firstLine(d));
        check("D5 no single quotes in diagnostic (NsmeBridgeRegistry shape-A guard)",
                d.indexOf('\'') < 0, firstLine(d));
        check("D6 no capital Class token in diagnostic (NsmeBridgeRegistry shape-B guard)",
                !d.contains("Class "), firstLine(d));
        check("D7 recovered NSME-shaped log line is neutralised, not parseable as a bridge symbol",
                d.contains("class net.minecraft.Foo does not have member field `java.lang.String MAGIC`")
                        && nexus.translate.nsme.NsmeBridgeRegistry.parse(d) == null,
                firstLine(d));

        System.out.println("== SMOKE SUMMARY: PASS=" + pass + " FAIL=" + failures.size() + " ==");
        failures.forEach(f -> System.out.println("   FAILED: " + f));
        System.out.println(failures.isEmpty() ? "SA64-SMOKE: ALL PASS" : "SA64-SMOKE: FAILURES");
        System.exit(failures.isEmpty() ? 0 : 1);
    }

    static String chain(Throwable t) {
        StringBuilder sb = new StringBuilder();
        int guard = 0;
        for (Throwable c = t; c != null && guard++ < 6; c = c.getCause()) {
            sb.append(guard > 1 ? " <- " : "").append(c);
        }
        return sb.toString();
    }

    static String firstLine(String s) {
        String line = s == null ? "null" : (s.indexOf('\n') > 0 ? s.substring(0, s.indexOf('\n')) : s);
        return line.length() > 300 ? line.substring(0, 300) + "..." : line;
    }

    static BukkitKernel.PluginLoadResult load(BukkitKernel kernel, Path jar, String label) {
        try {
            NexusClassLoader loader = new NexusClassLoader(jar);
            ModArtifact.Builder b = ModArtifact.builder(jar);
            b.ecosystem = nexus.core.Ecosystem.BUKKIT;
            b.name = jar.getFileName().toString();
            BukkitKernel.PluginLoadResult r = kernel.loadPlugin(b.build(), loader);
            System.out.println("SMOKE-LOAD " + label + " -> plugin=" + (r.plugin != null)
                    + " stage=" + r.stage);
            return r;
        } catch (Throwable t) {
            t.printStackTrace();
            return null;
        }
    }

    /** 夹具 jar 现场生成（plugin.yml + 已编译类），避免依赖仓库内构件。 */
    static void buildFixture(Path jarFile, Path classesDir, String name, String main) throws Exception {
        try (JarOutputStream out = new JarOutputStream(new java.io.FileOutputStream(jarFile.toFile()))) {
            out.putNextEntry(new JarEntry("plugin.yml"));
            out.write(("name: " + name + "\nmain: " + main + "\nversion: 1.0\napi-version: 1.20\n")
                    .getBytes(java.nio.charset.StandardCharsets.UTF_8));
            out.closeEntry();
            try (var walk = java.nio.file.Files.walk(classesDir)) {
                for (Path p : (Iterable<Path>) walk::iterator) {
                    if (p.toString().endsWith(".class")) {
                        out.putNextEntry(new JarEntry(classesDir.relativize(p).toString().replace('\\', '/')));
                        out.write(java.nio.file.Files.readAllBytes(p));
                        out.closeEntry();
                    }
                }
            }
        }
    }
}
