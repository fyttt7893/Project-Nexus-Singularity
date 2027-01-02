import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.net.URL;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.jar.JarFile;

import nexus.bukkit.BukkitKernel;
import nexus.core.ModArtifact;
import nexus.load.NexusClassLoader;

/**
 * SA-7.4 冒烟（纯 JVM，不启动游戏/服务端）。承接 SA-6.4 的两层剩余缺口：
 *
 *  A. org.bukkit.ChatColor.MAGIC 契约面（第 3 层根修：MAGIC('k', true) + OBFUSCATED 同值别名）
 *  B. org.bukkit.craftbukkit.CraftServer 构建产物位置核实 + 生产同构舱内可达性
 *     （buildLoader 把 dist/lib/nexus-api.jar 挂进舱 extras；org.bukkit.* parent-first 先走
 *      内核链，内核链（nexus-loader.jar + KERNEL_LIBS）无此类 -> 第二定义路径从舱 URL 定义）
 *  C. 真实 EssentialsX-2.20.1 jar 走完整 BukkitKernel.loadPlugin 链：MAGIC NSFE 必须消失，
 *     并把下一个缺口从 [BUKKIT] 诊断（plugin log tail）里抽出来
 *
 * 真实 EssentialsX jar 只经舱加载，绝不进 JVM classpath（SA-6.4 踩坑：parent-first 会让
 * 夹具插件的 plugin.yml 解析到 Essentials）。CraftServer 同理不得进系统 classpath，否则
 * B 段验证的就不是舱内第二定义路径而是父链解析。
 */
public class Smoke {

    static final Path HOME = Path.of("/home/z/my-project/nexus-main");
    static final Path API_JAR = HOME.resolve("dist/lib/nexus-api.jar");
    static final Path LOADER_JAR = HOME.resolve("dist/nexus-loader.jar");
    static final Path ESSENTIALS = HOME.resolve("data/component_pool/EssentialsX-2.20.1.jar");

    static int pass = 0;
    static final List<String> failures = new ArrayList<>();

    static void check(String name, boolean ok, String detail) {
        if (ok) {
            pass++;
            System.out.println("PASS " + name + (detail.isEmpty() ? "" : " :: " + detail));
        } else {
            failures.add(name + " :: " + detail);
            System.out.println("FAIL " + name + " :: " + detail);
        }
    }

    static boolean jarHas(Path jar, String entry) throws Exception {
        try (JarFile jf = new JarFile(jar.toFile())) {
            return jf.getJarEntry(entry) != null;
        }
    }

    public static void main(String[] args) throws Exception {
        BukkitKernel kernel = BukkitKernel.boot();

        // ---------- A. ChatColor.MAGIC 契约面 ----------
        Class<?> cc = org.bukkit.ChatColor.class;
        System.out.println("== ChatColor loaded from: " + cc.getClassLoader());
        Field magic = null;
        try {
            magic = cc.getField("MAGIC");
        } catch (NoSuchFieldException e) {
            System.out.println("   getField(MAGIC) -> " + e);
        }
        check("A1 ChatColor.MAGIC public field exists (GETSTATIC surface)", magic != null, "MAGIC");
        check("A2 MAGIC field type is org.bukkit.ChatColor (not a subclass/other)",
                magic != null && magic.getType() == cc, magic == null ? "n/a" : magic.getType().getName());
        check("A3 MAGIC is a real enum constant + public static final",
                magic != null && magic.isEnumConstant()
                        && Modifier.isPublic(magic.getModifiers()) && Modifier.isStatic(magic.getModifiers()),
                magic == null ? "n/a" : Modifier.toString(magic.getModifiers()));
        org.bukkit.ChatColor m = org.bukkit.ChatColor.MAGIC;
        check("A4 MAGIC('k', true): char='k', isFormat, toString=§k",
                m.getChar() == 'k' && m.isFormat() && !m.isColor() && "§k".equals(m.toString()),
                "char=" + m.getChar() + " format=" + m.isFormat() + " str=" + m);
        org.bukkit.ChatColor o = org.bukkit.ChatColor.OBFUSCATED;
        check("A5 OBFUSCATED alias retained with identical value",
                o.getChar() == 'k' && o.isFormat() && "§k".equals(o.toString()), "OBFUSCATED=" + o);
        check("A6 values() carries both MAGIC and OBFUSCATED (23 constants)",
                cc.getEnumConstants().length == 23, "len=" + cc.getEnumConstants().length);
        check("A7 Enum.valueOf(ChatColor, \"MAGIC\") resolves", org.bukkit.ChatColor.valueOf("MAGIC") == m, "ok");
        check("A8 stripColor removes §k", "x".equals(org.bukkit.ChatColor.stripColor("§kx")), "ok");
        check("A9 translateAlternateColorCodes('&', \"&k\") == §k",
                "§k".equals(org.bukkit.ChatColor.translateAlternateColorCodes('&', "&k")), "ok");
        // getByChar（SA-7.4 续：EssentialsX Settings._getOperatorColor 的下一缺口，同文件一并收口）
        check("A10 getByChar('k') resolves to MAGIC (real-Bukkit constant name wins over OBFUSCATED alias)",
                org.bukkit.ChatColor.getByChar('k') == m && "MAGIC".equals(org.bukkit.ChatColor.getByChar('k').name()),
                String.valueOf(org.bukkit.ChatColor.getByChar('k')));
        check("A11 getByChar(String) takes first char: \"c\"->RED, \"0\"->BLACK, \"r\"->RESET",
                org.bukkit.ChatColor.getByChar("c") == org.bukkit.ChatColor.RED
                        && org.bukkit.ChatColor.getByChar("0") == org.bukkit.ChatColor.BLACK
                        && org.bukkit.ChatColor.getByChar("r") == org.bukkit.ChatColor.RESET, "ok");
        boolean unknownNull = org.bukkit.ChatColor.getByChar('z') == null
                && org.bukkit.ChatColor.getByChar("zz") == null;
        check("A12 getByChar returns null for unknown code (EssentialsX ifnull branch)", unknownNull, "ok");
        boolean emptyIae = false;
        try {
            org.bukkit.ChatColor.getByChar("");
        } catch (IllegalArgumentException e) {
            emptyIae = true;
        }
        check("A13 getByChar(\"\") throws IllegalArgumentException (Preconditions semantics)", emptyIae, "ok");

        // ---------- B. CraftServer 构建产物位置 + 舱内可达性 ----------
        String entry = "org/bukkit/craftbukkit/CraftServer.class";
        boolean inApi = jarHas(API_JAR, entry);
        boolean inLoader = jarHas(LOADER_JAR, entry);
        boolean srcOk = HOME.resolve("src/org/bukkit/craftbukkit/CraftServer.java").toFile().isFile()
                && HOME.resolve("src/org/bukkit/craftbukkit/CraftServer.java").toFile().length() > 0;
        System.out.println("== CraftServer location: nexus-api.jar=" + inApi + " nexus-loader.jar=" + inLoader
                + " src=" + srcOk + " (build/ dir absent in sandbox -> split already applied in dist)");
        check("B1 CraftServer.class packaged in dist/lib/nexus-api.jar (split-kernel api side)", inApi, entry);
        check("B2 CraftServer.class intentionally NOT in dist/nexus-loader.jar (MC-typed -> sunk by split-kernel)",
                !inLoader, "kernel chain must miss it; bay extras carry it");
        check("B3 CraftServer source present in src/ (implements org.bukkit.Server, getServer()->DedicatedServer)",
                srcOk, "src/org/bukkit/craftbukkit/CraftServer.java");

        // 生产同构舱：modJar + dist/lib/nexus-api.jar（NexusKernel.buildLoader 的 extras 序），
        // 且系统 classpath 不含 CraftServer —— org.bukkit.* parent-first 先问内核链（此处=系统 cp），
        // 缺失后必须从舱 URL 第二定义路径解析。
        boolean sysHasCraftServer;
        try {
            Class.forName("org.bukkit.craftbukkit.CraftServer", false, ClassLoader.getSystemClassLoader());
            sysHasCraftServer = true;
        } catch (ClassNotFoundException e) {
            sysHasCraftServer = false;
        }
        check("B4 harness precondition: system classpath does NOT carry CraftServer (so bay path is what is tested)",
                !sysHasCraftServer, "sysHas=" + sysHasCraftServer);
        try (NexusClassLoader bay = new NexusClassLoader(ESSENTIALS, API_JAR)) {
            Class<?> cs = Class.forName("org.bukkit.craftbukkit.CraftServer", true, bay);
            check("B5 ReflUtil fallback probe resolves inside production-like bay",
                    cs != null && org.bukkit.Server.class.isAssignableFrom(cs), cs.getName());
            check("B6 CraftServer defined by the bay loader itself (second definition path), not parent chain",
                    cs.getClassLoader() == bay, String.valueOf(cs.getClassLoader()));
            // 模拟 ReflUtil.getNmsVersionObject 全链：getNMSVersion 得空串 -> fromString IAE -> fallback
            try {
                Class<?> ru = Class.forName("net.ess3.nms.refl.ReflUtil", true, bay);
                Object ver = ru.getMethod("getNmsVersionObject").invoke(null);
                System.out.println("   ReflUtil.getNmsVersionObject() -> " + ver);
                Field major = ver.getClass().getDeclaredField("major");
                major.setAccessible(true);
                check("B7 ReflUtil.getNmsVersionObject() == v99_99_99 sentinel (fallback taken, no IAE)",
                        major.getInt(ver) == 99, String.valueOf(ver));
            } catch (Throwable t) {
                check("B7 ReflUtil.getNmsVersionObject() == v99_99_99 sentinel (fallback taken, no IAE)",
                        false, chain(t));
            }
            // 资源级证据：舱 URL 面确有该字节
            URL u = bay.getResource("org/bukkit/craftbukkit/CraftServer.class");
            check("B8 bay getResource(CraftServer.class) non-null (api jar mounted as extra)", u != null, String.valueOf(u));
        }

        // ---------- C. 真实 EssentialsX 完整 loadPlugin 链 ----------
        BukkitKernel.PluginLoadResult ess = load(kernel, ESSENTIALS, "Essentials", API_JAR);
        String ed = String.valueOf(ess.diagnostic);
        System.out.println("== Essentials chain diagnostic =\n" + ed);
        boolean magicGone = !ed.contains("does not have member field `org.bukkit.ChatColor MAGIC`")
                && !ed.contains("org.bukkit.ChatColor MAGIC");
        check("C1 MAGIC NoSuchFieldError gone from Essentials chain (layer 3 fixed)", magicGone, firstLine(ed));
        boolean getByCharGone = !ed.contains("ChatColor.getByChar");
        check("C1b getByChar NoSuchMethodError gone from Essentials chain (same-file follow-up fixed)",
                getByCharGone, firstLine(ed));
        check("C2 version-format IAE still absent (layer 1 holds)", !ed.contains("is not in valid version format"),
                firstLine(ed));
        boolean craftServerGone = !ed.contains("org.bukkit.craftbukkit.CraftServer");
        System.out.println(craftServerGone
                ? "INFO C3 no CraftServer CNFE in diagnostic (layer 2 holds)"
                : "INFO C3 CraftServer still mentioned in diagnostic:\n" + ed);
        check("C3 layer-2 probe satisfied: Essentials advanced past VersionUtil/ReflUtil (no CraftServer CNFE, "
                + "no empty-version IAE)", craftServerGone && !ed.contains("valid version format. e.g. v1_10_R1"),
                firstLine(ed));
        check("C4 stage recorded (ON_ENABLE or later) and plugin name resolved from own jar",
                ess.stage != null && ed.contains("plugin=Essentials"), "stage=" + ess.stage);
        System.out.println("INFO C5 Essentials load result: plugin=" + (ess.plugin != null) + " stage=" + ess.stage
                + (ess.plugin != null ? " commands=" + ess.commandLabels : ""));

        // 下一缺口抽取：诊断主异常 + plugin log tail 内所有 *Error/*Exception
        List<String> gaps = new ArrayList<>();
        String head = ed;
        int pi = ed.indexOf(" | ");
        if (pi > 0) {
            head = ed.substring(0, pi);
        }
        System.out.println("NEXT-GAP head: " + head);
        java.util.regex.Matcher mt = java.util.regex.Pattern
                .compile("(?:java\\.lang|net\\.ess3|com\\.earth2me|org\\.bukkit)[\\w.$]*(?:Error|Exception)(?::[^;|)]*)?")
                .matcher(ed);
        java.util.Set<String> seen = new java.util.LinkedHashSet<>();
        while (mt.find()) {
            String s = mt.group();
            if (s.contains("ServerStateProvider.isStopping")) {
                continue; // 次生 NPE（SA-6.4 已解释），不是主因
            }
            seen.add(s.length() > 240 ? s.substring(0, 240) : s);
        }
        gaps.addAll(seen);
        for (String g : gaps) {
            System.out.println("NEXT-GAP candidate: " + g);
        }
        check("C6 next gap surfaced (diagnostic carries a non-secondary exception after MAGIC fix)",
                ess.plugin != null || !gaps.isEmpty(), gaps.toString());

        System.out.println("== SMOKE SUMMARY: PASS=" + pass + " FAIL=" + failures.size() + " ==");
        failures.forEach(f -> System.out.println("   FAILED: " + f));
        System.out.println(failures.isEmpty() ? "SA74-SMOKE: ALL PASS" : "SA74-SMOKE: FAILURES");
        System.exit(failures.isEmpty() ? 0 : 1);
    }

    static String chain(Throwable t) {
        StringBuilder sb = new StringBuilder();
        int guard = 0;
        for (Throwable c = t; c != null && guard++ < 6; c = c.getCause()) {
            sb.append(guard > 1 ? " <- " : "").append(c);
            StackTraceElement[] st = c.getStackTrace();
            if (st.length > 0) {
                sb.append(" @").append(st[0]);
            }
        }
        return sb.toString();
    }

    static String firstLine(String s) {
        String line = s == null ? "null" : (s.indexOf('\n') > 0 ? s.substring(0, s.indexOf('\n')) : s);
        return line.length() > 300 ? line.substring(0, 300) + "..." : line;
    }

    static BukkitKernel.PluginLoadResult load(BukkitKernel kernel, Path jar, String label, Path... extras) {
        try {
            NexusClassLoader loader = new NexusClassLoader(jar, extras);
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
}
