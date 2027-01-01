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
            "nightconfig-core.jar", "nightconfig-toml.jar",
            // R8-3（E 簇 LuckPerms×3）：adventure 族内核挂载。根因——内核 org.bukkit API 面
            // 82 处 net.kyori 签名引用（CommandSender.sendMessage(Component) 等），插件舱
            // registerEvents getDeclaredMethods 反射解析签名时经 nexus-kernel URLClassLoader
            // 找不到 net/kyori/adventure/text/Component（R1/R5 NEXUS-MOD 栈：
            // getDeclaredMethods0 → getMethodsRecursive → CNFE）。真实 Paper 语义：
            // adventure 由服务端提供（build.sh 已装配 dist/lib 六件，本表此前漏挂）。
            // LuckPerms jarinjar 实测零内嵌（外层 310 条目 + 内层 709 类均无 net/kyori、
            // 无嵌套 jar）→ 唯一供给面即本挂载。examination 为 Component extends Examinable
            // 的链接硬依赖（adventure-api 4.17.0 编译面）。
            "adventure-api.jar", "adventure-key.jar", "adventure-text.jar",
            "adventure-legacy.jar", "adventure-logger-slf4j.jar", "examination.jar"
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
            // R7-4 失败可见化：R6-13 案例中 premain 栈埋在 run.out:110 的 stderr 混排流里，
            // R02 才被定位。落地独立文本文件，harness 无需解析混排日志即可发现 boot 失败。
            writeBootFailedFile(agentArgs, t);
        }
    }

    /**
     * R7-4：premain 兜底 catch 追加写 {@code <nexus.home 或 cwd>/nexus-boot-failed.txt}。
     *
     * <p>内容：时间戳 + 完整栈 + 「宿主 JVM 将在无保护下继续运行」说明；追加写
     * （保留历史）。目录解析与 NexusKernel.resolveHome 同约定（系统属性
     * nexus.home 优先，其次 agentArgs，最后 cwd）。本方法任何故障静默——
     * 可见化手段自身绝不击穿宿主进程（铁律）。</p>
     */
    private static void writeBootFailedFile(String agentArgs, Throwable t) {
        try {
            Path dir = Paths.get(System.getProperty("user.dir"));
            String prop = System.getProperty("nexus.home");
            if (prop != null && !prop.isEmpty()) {
                dir = Paths.get(prop).toAbsolutePath();
            } else if (agentArgs != null && !agentArgs.isEmpty()) {
                for (String kv : agentArgs.split(",")) {
                    int eq = kv.indexOf('=');
                    if (eq > 0 && "nexus.home".equals(kv.substring(0, eq).trim())) {
                        String v = kv.substring(eq + 1).trim();
                        if (!v.isEmpty()) {
                            dir = Paths.get(v).toAbsolutePath();
                        }
                        break;
                    }
                }
            }
            StringBuilder sb = new StringBuilder(512);
            sb.append("==== ").append(java.time.OffsetDateTime.now())
              .append(" NexusLoader premain failed ====\n");
            sb.append("host JVM continues unprotected: Nexus compatibility layer did NOT boot")
              .append(" (agent failure must never kill the host process)\n");
            java.io.StringWriter sw = new java.io.StringWriter();
            t.printStackTrace(new java.io.PrintWriter(sw));
            sb.append(sw);
            sb.append('\n');
            Files.write(dir.resolve("nexus-boot-failed.txt"),
                    sb.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8),
                    java.nio.file.StandardOpenOption.CREATE,
                    java.nio.file.StandardOpenOption.APPEND);
        } catch (Throwable ignored) {
            // 写失败静默：可见化路径不允许产生任何次生风险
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

        // V9.6 R5-1 配套：最小 JDK-only hooks 集上 bootstrap 搜索路径。
        // bundler 宿主（真实 server.jar/client.jar 的 META-INF/versions 内层 jar）的
        // DedicatedServer/TitleScreen 由 bundler URLClassLoader（parent=平台加载器）装载，
        // Mixin 注入的 nexus.hooks.NexusHooks / nexus.load.SideDetector 调用代码在该
        // 加载器下不可见 → NoClassDefFoundError。bootstrap 副本对全部加载器可见；
        // 【铁律】绝不能整包 agent jar 上 bootstrap（nexus.mixin/translate 引用第三方
        // asm/mixin，bootstrap 副本解析会 NCDFE）——只提取 JDK-only 白名单条目。
        appendBootstrapHooks(Paths.get(self.toURI()), inst);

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

    /**
     * 最小 hooks jar 上 bootstrap（幂等语义由 JVM 保证：重复追加同一资源无副作用）。
     * 白名单：NexusHooks + SideDetector（含嵌套）+ NexusLogger（含嵌套）+
     * nexus/obf/dedicatedserver.properties——全部 JDK-only 且注入代码执行路径可达
     * （R6-13 复盘：v1 白名单含 ModArtifact，其 Builder 初始化引用 nexus/core/Ecosystem
     * ——bootstrap 副本解析不到 → 混沌 73 mod 场景 ModScanner 触发 ModArtifact 装载
     * 时 NCDFE 中断 boot（R01/R02 全灭实证）。ModArtifact 现由内核加载器自副本解析，
     * Ecosystem 随内核链可见；SideDetector 对 ModArtifact 的引用仅 filterForEnv
     * 非注入路径，懒解析永不触发）。
     */
    private static void appendBootstrapHooks(Path selfJar, Instrumentation inst) {
        try {
            java.io.File boot = java.io.File.createTempFile("nexus-hooks-boot", ".jar");
            boot.deleteOnExit();
            java.util.regex.Pattern keep = java.util.regex.Pattern.compile(
                    "nexus/hooks/.+\\.class"
                    + "|nexus/load/SideDetector(\\$.+)?\\.class"
                    + "|nexus/core/NexusLogger(\\$.+)?\\.class"
                    + "|nexus/obf/dedicatedserver\\.properties");
            int entries = 0;
            try (java.util.jar.JarFile src = new java.util.jar.JarFile(selfJar.toFile());
                 java.util.jar.JarOutputStream out = new java.util.jar.JarOutputStream(
                         new java.io.FileOutputStream(boot))) {
                java.util.Enumeration<java.util.jar.JarEntry> e = src.entries();
                while (e.hasMoreElements()) {
                    java.util.jar.JarEntry je = e.nextElement();
                    if (je.isDirectory() || !keep.matcher(je.getName()).matches()) {
                        continue;
                    }
                    java.util.jar.JarEntry copy = new java.util.jar.JarEntry(je.getName());
                    copy.setTime(je.getTime());
                    out.putNextEntry(copy);
                    try (java.io.InputStream in = src.getInputStream(je)) {
                        in.transferTo(out);
                    }
                    out.closeEntry();
                    entries++;
                }
            }
            if (entries == 0) {
                System.err.println("[NexusLoader] WARN: bootstrap hooks extraction found 0 entries (agent jar layout changed?)");
                return;
            }
            inst.appendToBootstrapClassLoaderSearch(new java.util.jar.JarFile(boot));
            System.out.println("[NexusLoader] bootstrap hooks search appended: " + entries
                    + " entries (" + boot.getName() + ") — bundler-host capture channel armed");
        } catch (Throwable t) {
            System.err.println("[NexusLoader] WARN: bootstrap hooks append failed "
                    + "(bundler DedicatedServer/TitleScreen capture may be unavailable): " + t);
        }
    }
}
