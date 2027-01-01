package nexus.agent;

import java.lang.instrument.Instrumentation;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

/**
 * NexusLoader JVM 入口（瘦引导）。
 *
 * 架构（Paperclip 模式，nexus-design-reference.md §4）：
 *   -javaagent 只把本 jar（仅 nexus.* 自有类）追加到宿主系统类路径；
 *   全部第三方依赖（ASM/Mixin/Gson）在 premain 中经由独立 URLClassLoader
 *   ("nexus-kernel") 装载，与宿主类路径完全隔离——
 *   否则 fabric 宿主的 LoaderUtil.verifyClasspath 会因 duplicate fabric-loader/ASM
 *   类直接拒绝启动（两个真实崩溃案例驱动出本设计，见 logs/round_01_*.log）。
 */
public final class NexusAgent {

    /** 内核依赖（位于 dist/lib/，文件名由 scripts/build.sh 固定）。
     *  fabric-loader 必须在列：sponge-mixin fork 的 GlobalProperties 硬连其 FabricLauncherBase；
     *  内核加载器与宿主 app classpath 隔离，不会触发宿主 verifyClasspath 的重复类检查。 */
    private static final String[] KERNEL_LIBS = {
            "asm.jar", "asm-tree.jar", "asm-commons.jar", "asm-util.jar", "asm-analysis.jar", "gson.jar", "snakeyaml.jar", "json-simple.jar",
            "sponge-mixin.jar", "fabric-loader.jar",
            "tiny-remapper.jar", "mapping-io.jar", // v3：TinyRemapper 链式重映射
            "slf4j-api.jar", "log4j-api.jar", // v3 生态补全：mod 日志依赖
            // v5 全量 API 面依赖（宿主优先解析：父委派先到宿主；独立 harness 时内核自备）
            "joml.jar", "datafixerupper.jar", "authlib.jar",
            "guava.jar", "netty.jar", "fastutil.jar",
            "nightconfig-core.jar", "nightconfig-toml.jar"
    };

    private NexusAgent() {
    }

    /**
     * JVM agent premain 入点。
     *
     * @param agentArgs 形如 "key=value,other=value"；支持 nexus.home（轮次根目录，默认 user.dir）
     * @param inst      Instrumentation（vanilla 环境用于挂 Mixin 桥接 ClassFileTransformer）
     */
    public static void premain(String agentArgs, Instrumentation inst) {
        try {
            boot(agentArgs, inst);
        } catch (Throwable t) {
            // 铁律：agent 故障绝不击穿宿主进程
            System.err.println("[NexusLoader] premain failed, host JVM continues without Nexus protection: " + t);
            t.printStackTrace();
        }
    }

    /**
     * 运行期动态 attach 入点（HotSpot attach API 场景）。
     */
    public static void agentmain(String agentArgs, Instrumentation inst) {
        premain(agentArgs, inst);
    }

    private static void boot(String agentArgs, Instrumentation inst) throws Exception {
        URL self = NexusAgent.class.getProtectionDomain().getCodeSource().getLocation();
        Path libDir = Paths.get(self.toURI()).getParent().resolve("lib");

        List<URL> urls = new ArrayList<>();
        urls.add(self);
        for (String lib : KERNEL_LIBS) {
            Path p = libDir.resolve(lib);
            if (Files.isRegularFile(p)) {
                urls.add(p.toUri().toURL());
            } else {
                System.err.println("[NexusLoader] WARN: kernel lib missing: " + p);
            }
        }

        // parent = 平台类加载器：与宿主 app classpath（含宿主 loader 的重复类）完全隔离
        ClassLoader kernelLoader = new URLClassLoader("nexus-kernel",
                urls.toArray(new URL[0]),
                NexusAgent.class.getClassLoader().getParent());

        Class<?> kernel = Class.forName("nexus.core.NexusKernel", true, kernelLoader);
        kernel.getMethod("boot", String.class, Instrumentation.class)
                .invoke(null, agentArgs, inst);
    }
}
