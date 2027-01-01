package nexus.selftest;

import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

/**
 * NexusLoader 独立自测入口（瘦 main，与 NexusAgent 相同的内核隔离类加载策略）：
 *
 *   java -jar nexus-loader.jar --selftest [home]
 *
 * 实际检查逻辑在 nexus.selftest.SelfTestRunner（内核加载器空间中执行）。
 * 退出码 0 = 全部通过。
 */
public final class SelfTest {

    private static final String[] KERNEL_LIBS = {
            "asm.jar", "asm-tree.jar", "asm-commons.jar", "asm-util.jar", "asm-analysis.jar", "gson.jar", "snakeyaml.jar", "json-simple.jar",
            "sponge-mixin.jar", "fabric-loader.jar", "tiny-remapper.jar", "mapping-io.jar",
            "slf4j-api.jar", "log4j-api.jar"
    };

    private SelfTest() {
    }

    public static void main(String[] args) {
        String homeArg = null;
        for (int i = 0; i < args.length; i++) {
            if ("--selftest".equals(args[i])) {
                homeArg = i + 1 < args.length && !args[i + 1].startsWith("--") ? args[i + 1] : null;
            }
        }
        int code;
        try {
            code = runInKernelLoader(homeArg);
        } catch (Throwable t) {
            System.err.println("[NexusLoader] selftest bootstrap failed: " + t);
            t.printStackTrace();
            code = 2;
        }
        System.exit(code);
    }

    private static int runInKernelLoader(String homeArg) throws Exception {
        URL self = SelfTest.class.getProtectionDomain().getCodeSource().getLocation();
        Path libDir = Paths.get(self.toURI()).getParent().resolve("lib");

        List<URL> urls = new ArrayList<>();
        urls.add(self);
        for (String lib : KERNEL_LIBS) {
            Path p = libDir.resolve(lib);
            if (Files.isRegularFile(p)) {
                urls.add(p.toUri().toURL());
            }
        }
        ClassLoader kernelLoader = new URLClassLoader("nexus-kernel-selftest",
                urls.toArray(new URL[0]),
                SelfTest.class.getClassLoader().getParent());
        Class<?> runner = Class.forName("nexus.selftest.SelfTestRunner", true, kernelLoader);
        Method run = runner.getMethod("run", String.class);
        Object result = run.invoke(null, homeArg != null ? homeArg : Paths.get("").toAbsolutePath().toString());
        return (Integer) result;
    }
}
