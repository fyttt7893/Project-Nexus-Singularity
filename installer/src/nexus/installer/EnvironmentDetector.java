package nexus.installer;

import java.io.IOException;
import java.io.InputStream;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 环境检测（真实探测，非猜测）：
 *  - 操作系统 / 架构
 *  - 当前 Java 大版本 + 探测系统 java
 *  - .minecraft 目录（平台标准位置 + 位置参数）
 *  - 已安装 Minecraft 版本（versions 目录下 [id]/[id].json 的 id/inheritsFrom 真实解析）
 */
public final class EnvironmentDetector {

    public static final class Env {
        public final String os;
        public final String arch;
        public final int javaMajor;
        public final List<String> minecraftDirs = new ArrayList<>();
        public final List<String> installedVersions = new ArrayList<>();

        Env(String os, String arch, int javaMajor) {
            this.os = os;
            this.arch = arch;
            this.javaMajor = javaMajor;
        }
    }

    private EnvironmentDetector() {
    }

    public static Env detect(String explicitTarget) {
        String os = System.getProperty("os.name", "unknown");
        String arch = System.getProperty("os.arch", "unknown");
        Env env = new Env(os, arch, currentJavaMajor());

        // 1) 显式目标优先
        if (explicitTarget != null) {
            env.minecraftDirs.add(explicitTarget);
        }
        // 2) 平台标准位置
        String home = System.getProperty("user.home", ".");
        String platformDir;
        if (os.toLowerCase(Locale.ROOT).contains("win")) {
            String appData = System.getenv("APPDATA");
            platformDir = appData != null ? appData + "\\.minecraft" : home + "\\.minecraft";
        } else if (os.toLowerCase(Locale.ROOT).contains("mac")) {
            platformDir = home + "/Library/Application Support/minecraft";
        } else {
            platformDir = home + "/.minecraft";
        }
        if (!env.minecraftDirs.contains(platformDir)) {
            env.minecraftDirs.add(platformDir);
        }

        // 已安装版本（真实解析 versions/*/<id>.json 的 id 字段）
        for (String dir : env.minecraftDirs) {
            scanVersions(Paths.get(dir), env.installedVersions);
        }
        return env;
    }

    /** 扫描 versions 目录：每个含 &lt;dirName&gt;.json 的子目录视为一个已安装版本。 */
    public static void scanVersions(Path mcRoot, List<String> into) {
        Path versions = mcRoot.resolve("versions");
        if (!Files.isDirectory(versions)) {
            return;
        }
        List<String> found = new ArrayList<>();
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(versions)) {
            for (Path p : ds) {
                if (!Files.isDirectory(p)) {
                    continue;
                }
                String id = p.getFileName().toString();
                Path json = p.resolve(id + ".json");
                if (!Files.isRegularFile(json)) {
                    continue;
                }
                // 真实解析：读 id（缺省目录名）+ inheritsFrom（联动版本不计为独立目标版本）
                try {
                    Map<String, Object> parsed = Json.parseObject(
                            new String(Files.readAllBytes(json), StandardCharsets.UTF_8));
                    String inheritsFrom = Json.str(parsed, "inheritsFrom");
                    if (inheritsFrom != null && !inheritsFrom.isEmpty()) {
                        continue; // 联动版本（如本安装器产物）：不是可继承的基版本
                    }
                    String realId = Json.str(parsed, "id");
                    found.add(realId != null && !realId.isEmpty() ? realId : id);
                } catch (IOException badJson) {
                    found.add(id); // 坏 JSON：仍以目录名记（可安装，只是探测降级）
                }
            }
        } catch (IOException ignored) {
            return;
        }
        found.sort(Comparator.reverseOrder()); // 新版本号通常更大（字符串近似）
        for (String f : found) {
            if (!into.contains(f)) {
                into.add(f);
            }
        }
    }

    /** 当前 JVM 大版本（8/11/17/21...）。 */
    public static int currentJavaMajor() {
        String v = System.getProperty("java.version", "");
        try {
            return parseJavaMajor(v);
        } catch (Exception e) {
            return -1;
        }
    }

    /** "1.8.0_392" -> 8；"21.0.1" -> 21。 */
    public static int parseJavaMajor(String version) {
        if (version.startsWith("1.")) {
            int dot = version.indexOf('.', 2);
            return Integer.parseInt(version.substring(2, dot > 0 ? dot : version.length()));
        }
        int dot = version.indexOf('.');
        int plus = version.indexOf('+');
        int end = dot > 0 ? dot : (plus > 0 ? plus : version.length());
        return Integer.parseInt(version.substring(0, end));
    }

    /** 按版本号推荐 JVM（真实需求：1.17+ 需 Java 17+，1.20.5+ 需 Java 21+）。 */
    public static int requiredJavaFor(String mcVersion) {
        if (compareMc(mcVersion, "1.20.5") >= 0) {
            return 21;
        }
        if (compareMc(mcVersion, "1.18") >= 0) {
            return 17;
        }
        if (compareMc(mcVersion, "1.17") >= 0) {
            return 16;
        }
        return 8;
    }

    /** MC 版本比较（"1.21.1" vs "24w06a" 快照按 99 处理）。 */
    public static int compareMc(String a, String b) {
        String[] pa = a.split("[.\\-]");
        String[] pb = b.split("[.\\-]");
        for (int i = 0; i < Math.max(pa.length, pb.length); i++) {
            int va = i < pa.length ? partValue(pa[i]) : 0;
            int vb = i < pb.length ? partValue(pb[i]) : 0;
            if (va != vb) {
                return Integer.compare(va, vb);
            }
        }
        return 0;
    }

    private static int partValue(String s) {
        if (s.matches("\\d{1,4}")) {
            return Integer.parseInt(s);
        }
        if (s.matches("\\d{2}w\\d{2}[a-z]")) { // 24w06a：年周快照
            return 9900 + Integer.parseInt(s.substring(0, 2)) * 100 + Integer.parseInt(s.substring(3, 5));
        }
        return 99;
    }

    /** 系统是否有可用的 java 可执行（HMCL 由自身 JRE 调起，此为独立运行时探测）。 */
    public static boolean systemJavaAvailable() {
        String javaHome = System.getProperty("java.home");
        if (javaHome != null) {
            Path bin = Paths.get(javaHome, "bin",
                    System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win")
                            ? "java.exe" : "java");
            if (Files.isRegularFile(bin)) {
                return true;
            }
        }
        try {
            Process p = new ProcessBuilder("java", "-version")
                    .redirectErrorStream(true).start();
            try (InputStream in = p.getInputStream()) {
                byte[] buf = new byte[512];
                int total = 0;
                int n;
                while ((n = in.read(buf)) > 0 && total < 4096) {
                    total += n;
                }
            }
            return p.waitFor() == 0;
        } catch (Exception e) {
            return false;
        }
    }

    /** JVM 运行时（诊断输出）。 */
    public static String jvmInfo() {
        return ManagementFactory.getRuntimeMXBean().getVmName() + " / "
                + System.getProperty("java.vm.version", "?");
    }
}
