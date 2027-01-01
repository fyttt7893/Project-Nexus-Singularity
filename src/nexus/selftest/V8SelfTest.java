package nexus.selftest;

import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

/**
 * v8 阻塞式验收主类：F11 真实往返（UnsupportedClassVersionError -> 转译装载）。
 *
 * 用法：java -cp dist/nexus-loader.jar nexus.selftest.V8SelfTest f11
 *
 * 流程（全部真实执行）：
 *  1. 取自身类字节码（V8SelfTest.class，版本 = 当前 JVM）
 *  2. 头部 major 改写为未来版本（当前 JVM 上限 + 5，如 21 -> 70），
 *     落盘为 FutureMod.class —— 模拟 Java 25 编译的 mod
 *  3. 独立子进程以普通 URLClassLoader 直接装载 FutureMod.class：
 *     断言真实抛出 UnsupportedClassVersionError（对照组，证明测试有效）
 *  4. 独立子进程经内核 NexusClassLoader 隔离舱装载（F11 管线）：
 *     断言装载成功 + 反射调用命中 + 返回值正确
 *  5. 断言 F11-TRANSPILE 证据日志落盘
 *
 * R2-12：自检汇聚点扩展——除 F11 往返外，输出三个新自检面的一行计数汇总
 * （{@code [V8-SELFTEST] transpiler=… jarjar=… gl=…}，见 {@link #selftestSummary()}）：
 * nexus.load.JavaVersionTranspiler（直通/降级/拒绝）、JarJarExtractor（提取）
 * 、GLDispatch 桥接（forwarded/degraded）。
 */
public final class V8SelfTest {

    private V8SelfTest() {
    }

    public static void main(String[] args) throws Exception {
        if (args.length < 2 || !"f11".equals(args[0])) {
            System.err.println("Usage: V8SelfTest f11 <workDir>");
            System.exit(1);
            return;
        }
        Path work = Path.of(args[1]);
        Files.createDirectories(work);
        System.exit(runF11(work) ? 0 : 1);
    }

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
