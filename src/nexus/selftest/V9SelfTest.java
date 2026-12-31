package nexus.selftest;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.imageio.ImageIO;

import nexus.core.Ecosystem;
import nexus.core.NexusLogger;
import nexus.scan.ModScanner;

/**
 * v9 特性自测（V9-01..05，全部真实执行；由 SelfTestRunner 在 v4 段之后调用，
 * 返回契约与 V4SelfTest 一致：空列表 = 全部通过）。
 *
 * 用例：
 *   V9-01 version     VersionDetector 8 级回退（强制属性生效 / 清除后非 null 非
 *                     "unknown"（resolved 或 UNRESOLVED 均可）/ diagnostics() 非空）
 *   V9-02 probe       BehaviorProbe 行为探针（record 后 tail 可见、recordedCount
 *                     递增、typedDefault 语义：int=0 / String=null（ABSENT）/
 *                     List 非空且 size==0）
 *   V9-03 gui         GuiNexusConfig 四标签页无头渲染（4 张 PNG，每个存在且 >1KB
 *                     且读回非单色：不同颜色 >8）
 *   V9-04 historical  历史加载器识别（临时 jar：litemod.json -> LITELOADER；
 *                     fabric.mod.json depends 含 legacy-fabric -> LEGACY_FABRIC）
 *   V9-05 dropin      drop-in 沙箱守卫（镜像 V4-07 断言：dropInSandbox 舱内
 *                     net.minecraft.* 名字不得经第二定义路径泄漏；最小可构造场景）
 */
public final class V9SelfTest {

    private V9SelfTest() {
    }

    public static List<String> run(Path home) {
        List<String> failures = new ArrayList<>();
        try {
            testVersionDetection(failures);
            testBehaviorProbe(failures);
            testGuiRender(failures);
            testHistoricalLoaders(failures);
            testDropInSandboxGuard(failures);
        } catch (Throwable t) {
            NexusLogger.error("V9SelfTest crashed", t);
            failures.add("v9-crash:" + t);
        }
        return failures;
    }

    // V9-01
    private static void testVersionDetection(List<String> failures) {
        try {
            String saved = System.getProperty("nexus.baseGameVersion");
            System.setProperty("nexus.baseGameVersion", "1.20.4");
            String forced = nexus.core.VersionDetector.detect();
            if (saved == null) {
                System.clearProperty("nexus.baseGameVersion");
            } else {
                System.setProperty("nexus.baseGameVersion", saved);
            }
            String unforced = nexus.core.VersionDetector.detect();
            List<String> diags = nexus.core.VersionDetector.diagnostics();
            boolean forcedOk = "1.20.4".equals(forced);
            boolean unforcedOk = unforced != null && !"unknown".equals(unforced);
            boolean diagOk = diags != null && !diags.isEmpty();
            boolean ok = forcedOk && unforcedOk && diagOk;
            NexusLogger.result("SELFTEST V9-01 version: " + (ok ? "PASS" : "FAIL")
                    + " (forced=" + forced + ", unforced=" + unforced
                    + " (resolved or " + nexus.core.VersionDetector.UNRESOLVED
                    + "), evidence=" + (diagOk ? diags.size() : 0) + " entries)");
            if (!ok) {
                failures.add("v9-version");
            }
        } catch (Throwable t) {
            NexusLogger.error("V9-01 version threw", t);
            failures.add("v9-version-crash");
        }
    }

    // V9-02
    private static void testBehaviorProbe(List<String> failures) {
        try {
            long before = nexus.runtime.BehaviorProbe.recordedCount();
            nexus.runtime.BehaviorProbe.record("nexus.selftest.V9SelfTest.v902probe",
                    "v902-selftest-marker");
            long after = nexus.runtime.BehaviorProbe.recordedCount();
            List<String> tail = nexus.runtime.BehaviorProbe.tail(64);
            boolean seen = false;
            if (tail != null) {
                for (String line : tail) {
                    if (line != null && line.contains("v902")) {
                        seen = true;
                        break;
                    }
                }
            }
            Object intDefault = nexus.runtime.BehaviorProbe.typedDefault(int.class);
            Object stringDefault = nexus.runtime.BehaviorProbe.typedDefault(String.class);
            Object listDefault = nexus.runtime.BehaviorProbe.typedDefault(java.util.List.class);
            boolean countUp = after > before;
            boolean intOk = Integer.valueOf(0).equals(intDefault);
            boolean stringOk = stringDefault == null; // ABSENT 语义
            boolean listOk = listDefault instanceof List && ((List<?>) listDefault).size() == 0;
            boolean ok = seen && countUp && intOk && stringOk && listOk;
            NexusLogger.result("SELFTEST V9-02 probe: " + (ok ? "PASS" : "FAIL")
                    + " (record visible in tail=" + seen
                    + ", recordedCount " + before + " -> " + after
                    + ", typedDefault: int=" + intDefault + " string=" + stringDefault
                    + " list.size=" + (listDefault instanceof List
                            ? ((List<?>) listDefault).size() : "n/a") + ")");
            if (!ok) {
                failures.add("v9-probe");
            }
        } catch (Throwable t) {
            NexusLogger.error("V9-02 probe threw", t);
            failures.add("v9-probe-crash");
        }
    }

    // V9-03
    private static void testGuiRender(List<String> failures) {
        try {
            Path outDir = Files.createTempDirectory("nexus-v9-gui-");
            List<Path> pngs = nexus.gui.GuiNexusConfig.build().renderEachTab(outDir);
            boolean ok = pngs != null && pngs.size() == 4;
            int verified = 0;
            int maxColors = 0;
            if (pngs != null) {
                for (Path p : pngs) {
                    boolean exists = Files.isRegularFile(p);
                    long size = exists ? Files.size(p) : -1L;
                    int colors = exists ? distinctColors(p) : -1;
                    boolean good = exists && size > 1024 && colors > 8;
                    if (good) {
                        verified++;
                        maxColors = Math.max(maxColors, colors);
                    } else {
                        ok = false;
                    }
                    NexusLogger.result("SELFTEST V9-03 gui tab " + p.getFileName() + ": "
                            + (good ? "ok" : "BAD") + " (" + size + " bytes, "
                            + colors + " distinct colors)");
                }
            }
            NexusLogger.result("SELFTEST V9-03 gui: " + (ok ? "PASS" : "FAIL")
                    + " (headless render " + (pngs == null ? 0 : pngs.size()) + "/4 tabs to "
                    + outDir + ", " + verified + " non-monochrome verified, up to "
                    + maxColors + " distinct colors)");
            if (!ok) {
                failures.add("v9-gui");
            }
        } catch (Throwable t) {
            NexusLogger.error("V9-03 gui threw", t);
            failures.add("v9-gui-crash");
        }
    }

    // V9-04
    private static void testHistoricalLoaders(List<String> failures) {
        try {
            Path liteJar = writeTempJar("nexus-v9-litemod", Map.of(
                    "litemod.json", ("{\"name\":\"V9 SelfTest LiteLoader\",\"version\":\"1.0.0\","
                            + "\"mcversion\":\"1.7.10\",\"revision\":\"1\"}")
                            .getBytes(StandardCharsets.UTF_8)));
            Path legacyJar = writeTempJar("nexus-v9-legacyfabric", Map.of(
                    "fabric.mod.json", ("{\"id\":\"v9-legacy-selftest\",\"version\":\"1.0.0\","
                            + "\"depends\":{\"legacy-fabric\":\">=1.0\",\"minecraft\":\"1.14.4\"}}")
                            .getBytes(StandardCharsets.UTF_8)));
            nexus.core.ModArtifact lite = ModScanner.scanDeep(liteJar);
            nexus.core.ModArtifact legacy = ModScanner.scanDeep(legacyJar);
            boolean liteOk = lite.ecosystem == Ecosystem.LITELOADER;
            boolean legacyOk = legacy.ecosystem == Ecosystem.LEGACY_FABRIC;
            boolean ok = liteOk && legacyOk;
            NexusLogger.result("SELFTEST V9-04 historical: " + (ok ? "PASS" : "FAIL")
                    + " (litemod.json -> " + lite.ecosystem + " [" + lite.source + "]"
                    + "; fabric depends legacy-fabric -> " + legacy.ecosystem
                    + " [" + legacy.source + "])");
            if (!ok) {
                failures.add("v9-historical");
            }
        } catch (Throwable t) {
            NexusLogger.error("V9-04 historical threw", t);
            failures.add("v9-historical-crash");
        }
    }

    // V9-05（镜像 V4-07：dropInSandbox 下 net.minecraft.* 不得经第二定义路径泄漏）
    private static void testDropInSandboxGuard(List<String> failures) {
        nexus.load.NexusClassLoader sandbox = null;
        try {
            // 最小可构造场景：临时 jar 含一个 net.minecraft.* 替换类 + 一个附加类
            // （两者均为手工合成的最小合法 class 文件，版本头 Java 8）
            Path jar = writeTempJar("nexus-v9-dropin", Map.of(
                    "net/minecraft/v9probe/LeakProbe.class",
                            minimalClassBytes("net/minecraft/v9probe/LeakProbe"),
                    "net/nexus/v9/dropin/AdditiveProbe.class",
                            minimalClassBytes("net/nexus/v9/dropin/AdditiveProbe")));
            sandbox = new nexus.load.NexusClassLoader("bay-v9-dropin", jar, null, true);
            // 附加类：正常经完整管线定义在舱内（对照组，证明 jar 字节码本身可加载）
            boolean additiveOk = false;
            try {
                Class<?> add = Class.forName("net.nexus.v9.dropin.AdditiveProbe", true, sandbox);
                additiveOk = add.getClassLoader() == sandbox;
            } catch (Throwable t) {
                additiveOk = false;
            }
            // 替换类槽位：自测环境内核链无宿主 net.minecraft 类 -> 必须被重定向
            // （CNFE = 重定向生效证据）；若可加载，其加载器绝不能是沙箱舱
            // （V4-07 根因回归守卫：第二定义路径不得 define net.minecraft.*）
            boolean vanillaNotDefined = false;
            String leakVia = null;
            try {
                Class<?> fake = Class.forName("net.minecraft.v9probe.LeakProbe", true, sandbox);
                vanillaNotDefined = fake.getClassLoader() != sandbox;
                if (!vanillaNotDefined) {
                    leakVia = "defined-by-sandbox-bay";
                }
            } catch (ClassNotFoundException expected) {
                vanillaNotDefined = true; // 内核链无宿主类 = 替换类被重定向（未 define）
            }
            boolean ok = additiveOk && vanillaNotDefined;
            NexusLogger.result("SELFTEST V9-05 dropin-guard: " + (ok ? "PASS" : "FAIL")
                    + " (additive defined in bay=" + additiveOk
                    + ", net.minecraft.* NOT leaked via second define path="
                    + vanillaNotDefined + (leakVia == null ? "" : " [" + leakVia + "]") + ")");
            if (!ok) {
                failures.add("v9-dropin-guard");
            }
        } catch (Throwable t) {
            NexusLogger.error("V9-05 dropin-guard threw", t);
            failures.add("v9-dropin-guard-crash");
        } finally {
            if (sandbox != null) {
                sandbox.unload();
            }
        }
    }

    // ---------- helpers ----------

    /** 写多条目临时 jar（zip 结构，自测 fixture 自包含）。 */
    private static Path writeTempJar(String prefix, Map<String, byte[]> entries) throws IOException {
        Path jar = Files.createTempFile(prefix, ".jar");
        try (java.util.jar.JarOutputStream out = new java.util.jar.JarOutputStream(
                Files.newOutputStream(jar))) {
            for (Map.Entry<String, byte[]> e : entries.entrySet()) {
                out.putNextEntry(new java.util.jar.JarEntry(e.getKey()));
                out.write(e.getValue());
                out.closeEntry();
            }
        }
        return jar;
    }

    /**
     * 手工合成最小合法 class 文件字节（public 类 + 默认构造器，版本头 Java 8），
     * 供 V9-05 沙箱守卫的最小可构造场景使用。常量池：Class(this) / Class(Object) /
     * Utf8(name, Object, init, desc, Code) / NameAndType / Methodref(Object.init)。
     */
    private static byte[] minimalClassBytes(String internalName) {
        try {
            ByteArrayOutputStream bos = new ByteArrayOutputStream(128);
            DataOutputStream out = new DataOutputStream(bos);
            byte[] name = internalName.getBytes(StandardCharsets.UTF_8);
            byte[] obj = "java/lang/Object".getBytes(StandardCharsets.UTF_8);
            byte[] init = "<init>".getBytes(StandardCharsets.UTF_8);
            byte[] voidDesc = "()V".getBytes(StandardCharsets.UTF_8);
            byte[] code = "Code".getBytes(StandardCharsets.UTF_8);
            out.writeInt(0xCAFEBABE);
            out.writeShort(0);   // minor_version
            out.writeShort(52);  // major_version = Java 8
            out.writeShort(10);  // constant_pool_count（索引 1..9）
            out.writeByte(7); out.writeShort(2);                                  // #1 Class(this)
            out.writeByte(1); out.writeShort(name.length); out.write(name);        // #2 Utf8(name)
            out.writeByte(7); out.writeShort(4);                                  // #3 Class(Object)
            out.writeByte(1); out.writeShort(obj.length); out.write(obj);          // #4 Utf8(Object)
            out.writeByte(1); out.writeShort(init.length); out.write(init);         // #5 Utf8("<init>")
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
            out.writeShort(5);      //   name_index: <init>
            out.writeShort(6);      //   descriptor_index: ()V
            out.writeShort(1);      //   attributes_count: Code
            out.writeShort(7);      //     attribute_name_index: Code
            out.writeInt(17);      //     attribute_length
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
            throw new IllegalStateException("in-memory class synthesis failed", impossible);
        }
    }

    /** PNG 读回统计不同 RGB 颜色数（读失败返回 -1；早退阈值远超 >8 的判定线）。 */
    private static int distinctColors(Path png) {
        try {
            BufferedImage img = ImageIO.read(png.toFile());
            if (img == null) {
                return -1;
            }
            Set<Integer> colors = new HashSet<>();
            for (int y = 0; y < img.getHeight(); y++) {
                for (int x = 0; x < img.getWidth(); x++) {
                    colors.add(img.getRGB(x, y));
                    if (colors.size() > 64) {
                        return colors.size(); // 早退：已远超非单色阈值
                    }
                }
            }
            return colors.size();
        } catch (Throwable t) {
            return -1;
        }
    }
}
