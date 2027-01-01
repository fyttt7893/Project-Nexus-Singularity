package nexus.installer;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * NexusLoader Installer（HMCL 兼容）入口。
 *
 * 调用形态（HMCL 实例管理 -> 自动安装 -> 从本地文件安装）：
 *   java -jar nexus-installer.jar --installClient <minecraft_dir> --version 1.21.1
 *
 * 行为：
 *  [1] 环境检测（OS / Java / .minecraft 定位 / 已装版本真实解析）
 *  [2] 定位 nexus-loader.jar + 本地 dist/lib（安装器同目录），缺失回退下载
 *  [3] 部署全部依赖到 .minecraft/libraries/<maven-layout>（SHA1 校验）
 *  [4] 生成 versions/NexusLoader/NexusLoader.json（完整依赖树 + jvmArguments 注入）
 *      + nexus-installer.json sidecar（启动器发现面）
 *  [5] 服务端模式：--installServer 部署 + 生成 nexus-server 启动脚本
 *
 * 退出码：0 成功 | 1 参数错误 | 2 环境错误 | 3 下载/校验失败
 */
public final class InstallerMain {

    public static final String INSTALLER_VERSION = "1.0.0";

    public static void main(String[] args) {
        CliArgs cli = CliArgs.parse(args);
        if (cli.mode == CliArgs.Mode.HELP || cli.mode == CliArgs.Mode.NONE) {
            System.out.println(CliArgs.usage());
            System.exit(cli.mode == CliArgs.Mode.HELP ? 0 : 1);
            return;
        }
        for (String problem : cli.problems()) {
            System.err.println("[参数错误] " + problem);
        }
        if (!cli.problems().isEmpty()) {
            System.err.println(CliArgs.usage());
            System.exit(1);
            return;
        }
        try {
            int code = run(cli);
            System.exit(code);
        } catch (Throwable t) {
            System.err.println("[安装器错误] " + t);
            t.printStackTrace();
            System.exit(2);
        }
    }

    private static int run(CliArgs cli) throws IOException {
        System.out.println("NexusLoader Installer " + INSTALLER_VERSION
                + " (mode=" + cli.mode + ", offline=" + cli.offline + ")");

        // ================= [1] 环境检测 =================
        EnvironmentDetector.Env env = EnvironmentDetector.detect(cli.targetDir);
        System.out.println("[环境] OS=" + env.os + " arch=" + env.arch
                + " Java=" + env.javaMajor + " (" + EnvironmentDetector.jvmInfo() + ")");
        System.out.println("[环境] 候选 .minecraft: " + env.minecraftDirs);

        // 目标目录（真实存在性校验；缺省候选逐个尝试）
        Path mcRoot = resolveTarget(env, cli.targetDir);
        if (mcRoot == null) {
            System.err.println("[环境错误] 未找到有效目标目录；请用 --target <dir> 指定");
            return 2;
        }
        System.out.println("[环境] 目标目录: " + mcRoot.toAbsolutePath());

        // ================= [2] 基础版本解析 =================
        String baseVersion = cli.version;
        if (baseVersion == null || baseVersion.isEmpty()) {
            baseVersion = detectBaseVersion(mcRoot, env, !cli.offline);
            if (baseVersion == null) {
                System.err.println("[环境错误] 无法确定基础 Minecraft 版本；请用 --version <ver> 指定");
                return 2;
            }
        }
        System.out.println("[版本] inheritsFrom = " + baseVersion);
        int requiredJava = EnvironmentDetector.requiredJavaFor(baseVersion);
        if (env.javaMajor > 0 && env.javaMajor < requiredJava) {
            System.out.println("[警告] 当前 Java " + env.javaMajor
                    + " 低于 Minecraft " + baseVersion + " 建议的 Java " + requiredJava
                    + "+（HMCL 会以实例 JRE 运行，此警告仅作诊断）");
        }

        // ================= [3] 定位 loader + 依赖 =================
        Path installerJar;
        try {
            installerJar = Paths.get(InstallerMain.class.getProtectionDomain()
                    .getCodeSource().getLocation().toURI());
        } catch (java.net.URISyntaxException badUri) {
            throw new IOException("安装器自身路径不可解析", badUri);
        }
        Deployer deployer = new Deployer(installerJar,
                new Downloader(cli.verbose), cli.offline, cli.verbose);
        Path loaderJar = deployer.localLoaderJar(cli.loaderJar);
        if (loaderJar == null) {
            System.err.println("[环境错误] 未找到 nexus-loader.jar（--jar 指定或与安装器同目录）");
            return 2;
        }
        String loaderVersion = readLoaderVersion(loaderJar);
        System.out.println("[装载] nexus-loader " + loaderVersion + " <- " + loaderJar);

        DependencyGraph graph = DependencyGraph.fromEmbeddedManifest();
        System.out.println("[依赖] 内嵌清单: " + graph.size() + " 项");
        boolean selfContained = isSelfContained(loaderJar);
        System.out.println("[依赖] loader 自包含: " + selfContained
                + (selfContained ? "（跳过 " + graph.size() + " 项内部库部署，不触发任何联网下载）" : ""));
        // V9.6 红线（前置门）：version.json 只允许声明自包含单库，而内核没有任何
        // 运行期依赖发现机制——thin loader 作为唯一声明库在 HMCL classpath 上找
        // 不到 asm/gson，实例启动即崩。非自包含 loader 必须在写盘前拒绝，绝不
        // 生成“看似成功实则坏”的 version.json（V9.3 前 29 项内部库 404 崩溃的镜像面）。
        if (!selfContained && cli.mode == CliArgs.Mode.INSTALL_CLIENT) {
            System.err.println("[失败] " + loaderJar + " 非自包含（未内嵌 asm/gson）："
                    + "单库 version.json 红线下无法生成可用实例；"
                    + "请改用 nexus-loader-universal.jar（或含内嵌 universal 的安装器）");
            return 3;
        }

        // ================= [4] 部署 =================
        Deployer.Result result = new Deployer.Result();
        Path librariesRoot = mcRoot.resolve("libraries");

        // nexus-loader 本体
        if (!deployer.deployLoader(loaderJar, loaderVersion, librariesRoot, result)) {
            System.err.println("[失败] nexus-loader.jar 部署未完成");
            return 3;
        }
        // 依赖树（本地优先，缺省下载）
        List<LibrarySpec> specs = new ArrayList<>();
        specs.add(new LibrarySpec("io.github.nexusloader", "nexus-loader",
                loaderVersion, LibrarySpec.sha1Of(loaderJar), Files.size(loaderJar),
                DependencyGraph.NEXUS_REPO_MAVEN));
        if (!selfContained) {
            for (DependencyGraph.Dep dep : graph.all()) {
                LibrarySpec spec = LibrarySpec.of(dep.coordinate, dep.sha1, dep.size, dep.repo);
                deployer.deployLibrary(spec, dep.localFile, librariesRoot, result);
                specs.add(spec);
            }
        }
        System.out.println("[部署] 拷贝=" + result.copied + " 已存在=" + result.skipped
                + " 下载=" + result.downloaded + " 缺失=" + result.missing);
        if (result.missing > 0) {
            System.err.println("[失败] 缺失依赖: " + result.missingNames);
            return 3;
        }

        // V9.2：安装后硬校验——每一项声明依赖必须真实落盘且 SHA1 一致
        // （用户实测“安装器缺失大量核心依赖库”的根因是声明与落盘脱节；
        //   此处不再以 deploy 返回值代替文件存在性）。
        int verified = 0;
        List<String> absent = new ArrayList<>();
        for (LibrarySpec spec : specs) {
            Path deployed = librariesRoot.resolve(spec.mavenPath());
            try {
                if (spec.verify(deployed)) {
                    verified++;
                } else {
                    absent.add(spec.name);
                }
            } catch (IOException e) {
                absent.add(spec.name);
            }
        }
        System.out.println("[校验] 依赖在位 " + verified + "/" + specs.size()
                + "（存在性 + SHA1）");
        if (!absent.isEmpty()) {
            System.err.println("[失败] 依赖校验未通过: " + absent);
            return 3;
        }

        // V9.6：落盘 loader 硬校验——存在 + 可读 + 自包含（内嵌 asm/gson）+ 非桩
        // （无 net/minecraft、com/mojang 桩类）。loader 位于启动器 classpath 首位，
        // 桩类会遮蔽真实宿主类（V9.3 实测 ClassNotFound TitleScreen 的根因之一）。
        Path deployedLoader = librariesRoot.resolve(specs.get(0).mavenPath());
        String loaderDefect = loaderHardVerify(deployedLoader);
        if (loaderDefect != null) {
            System.err.println("[失败] 落盘 loader 硬校验未通过（" + loaderDefect + "）: "
                    + deployedLoader);
            return 3;
        }
        System.out.println("[校验] loader 硬校验通过（存在/可读/自包含/非桩）");

        // ================= [5] 版本配置生成 =================
        if (cli.mode == CliArgs.Mode.INSTALL_CLIENT) {
            Path versionDir = mcRoot.resolve("versions").resolve(
                    VersionJsonGenerator.VERSION_ID);
            // V9.3：version.json 只声明自包含 fat loader（1 项）。旧实现声明 29 项
            // 内部依赖，HMCL 逐项联网下载；nightconfig 等坐标 404 即安装崩溃。
            // fat jar 已内含 asm/gson/fabric-loader 等全部依赖，无需外部库。
            List<LibrarySpec> versionSpecs = new ArrayList<>();
            versionSpecs.add(specs.get(0));
            Map<String, Object> versionJson =
                    VersionJsonGenerator.generate(baseVersion, versionSpecs);
            Path jsonFile = versionDir.resolve(
                    VersionJsonGenerator.VERSION_ID + ".json");
            VersionJsonGenerator.write(jsonFile, versionJson);
            VersionJsonGenerator.writeSidecar(versionDir,
                    VersionJsonGenerator.sidecarManifest(loaderVersion, baseVersion, versionSpecs));
            // v8 F9 修复：HMCL ForgeOldInstallTask 兼容 install_profile.json
            // （install.minecraft / install.target / install.version / install.profileName
            //  + install.path / install.filePath + versionInfo 完整版本 JSON；
            //  v6 缺 minecraft/target 字段 -> HMCL "需要的游戏版本为 null" 的根因）
            String loaderMavenPath = InstallProfileBuilder.loaderMavenPath(versionSpecs);
            Map<String, Object> installProfile = InstallProfileBuilder.build(
                    baseVersion, loaderVersion, versionSpecs, loaderMavenPath);
            Path profileFile = versionDir.resolve("install_profile.json");
            InstallProfileBuilder.write(profileFile, installProfile);
            System.out.println("[完成] " + jsonFile.toAbsolutePath());
            System.out.println("[完成] sidecar " + versionDir.resolve("nexus-installer.json"));
            System.out.println("[完成] install_profile " + profileFile.toAbsolutePath()
                    + " (install.minecraft=" + baseVersion + ", install.target=" + loaderVersion + ")");
            System.out.println("[完成] 依赖 " + specs.size() + " 项已就位（SHA1 校验通过）；version.json 仅声明自包含 loader "
                    + versionSpecs.size() + " 项");
            System.out.println("[完成] 启动: HMCL 中选择版本 \""
                    + VersionJsonGenerator.VERSION_ID + "\"（继承 " + baseVersion + "）");
            return 0;
        }

        // ================= [6] 服务端模式 =================
        // --installServer：loader 部署到服务端目录 + nexus-server 启动脚本
        Path serverLoader = mcRoot.resolve("nexus-loader.jar");
        Files.createDirectories(mcRoot);
        java.nio.file.StandardCopyOption copyOpt = java.nio.file.StandardCopyOption.REPLACE_EXISTING;
        Files.copy(loaderJar, serverLoader, copyOpt);
        writeServerScripts(mcRoot, baseVersion);
        System.out.println("[完成] 服务端部署: " + serverLoader);
        System.out.println("[完成] 启动脚本: nexus-server.sh / nexus-server.bat");
        return 0;
    }

    /** V9.6：落盘 loader 硬校验（返回 null=通过；否则返回缺陷描述）。 */
    static String loaderHardVerify(Path loaderJar) {
        if (!Files.isRegularFile(loaderJar)) {
            return "文件不存在";
        }
        if (!Files.isReadable(loaderJar)) {
            return "文件不可读";
        }
        try (java.util.zip.ZipFile zf = new java.util.zip.ZipFile(loaderJar.toFile())) {
            if (zf.getEntry("org/objectweb/asm/ClassReader.class") == null) {
                return "非自包含（缺 org/objectweb/asm/ClassReader）";
            }
            if (zf.getEntry("com/google/gson/Gson.class") == null) {
                return "非自包含（缺 com/google/gson/Gson）";
            }
            java.util.Enumeration<? extends java.util.zip.ZipEntry> it = zf.entries();
            while (it.hasMoreElements()) {
                String entry = it.nextElement().getName();
                if (entry.startsWith("net/minecraft/") || entry.startsWith("com/mojang/")) {
                    return "含宿主桩类（" + entry + "）";
                }
            }
            return null;
        } catch (IOException | RuntimeException e) {
            return "jar 不可解析: " + e.getMessage();
        }
    }

    /** V9.4：loader 是否自包含（内含 asm + gson 即视为 fat/universal，无需外部库）。 */
    static boolean isSelfContained(Path loaderJar) {
        try (java.util.zip.ZipFile zf = new java.util.zip.ZipFile(loaderJar.toFile())) {
            return zf.getEntry("org/objectweb/asm/ClassReader.class") != null
                    && zf.getEntry("com/google/gson/Gson.class") != null;
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    /** 目标目录解析：显式 > 候选中真实存在者。 */
    private static Path resolveTarget(EnvironmentDetector.Env env, String explicit) {
        if (explicit != null) {
            Path p = Path.of(explicit);
            if (Files.isDirectory(p)) {
                return p;
            }
            // 允许尚不存在的目录（安装器可创建）：仅当父目录存在
            try {
                Files.createDirectories(p);
                return p;
            } catch (IOException e) {
                return null;
            }
        }
        for (String dir : env.minecraftDirs) {
            Path p = Path.of(dir);
            if (Files.isDirectory(p)) {
                return p;
            }
        }
        return null;
    }

    /** 基础版本探测：已安装版本优先（最新），否则线上最新 release。 */
    private static String detectBaseVersion(Path mcRoot,
            EnvironmentDetector.Env env, boolean online) {
        if (!env.installedVersions.isEmpty()) {
            System.out.println("[版本] 已安装版本: " + env.installedVersions);
            return env.installedVersions.get(0);
        }
        if (online) {
            try {
                String manifest = new Downloader(false).fetchText(
                        "https://launchermeta.mojang.com/mc/game/version_manifest.json");
                Map<String, Object> parsed = Json.parseObject(manifest);
                Object latest = parsed.get("latest");
                if (latest instanceof Map) {
                    String rel = Json.str((Map<String, Object>) latest, "release");
                    if (rel != null && !rel.isEmpty()) {
                        System.out.println("[版本] 线上最新 release: " + rel);
                        return rel;
                    }
                }
            } catch (Exception e) {
                System.out.println("[警告] 线上版本清单获取失败: " + e.getMessage());
            }
        }
        return null;
    }

    /** 从 loader jar 的 manifest 读版本（真实 MANIFEST.MF 解析）。 */
    static String readLoaderVersion(Path loaderJar) {
        try (java.util.jar.JarFile jf = new java.util.jar.JarFile(loaderJar.toFile())) {
            String v = jf.getManifest().getMainAttributes()
                    .getValue("Implementation-Version");
            return v != null ? v : "2.0.0";
        } catch (IOException e) {
            return "2.0.0";
        }
    }

    /** 服务端启动脚本（真实可执行：eula 提示 + javaagent 注入）。 */
    private static void writeServerScripts(Path mcRoot, String baseVersion)
            throws IOException {
        String jvmFlags = "-Xmx4G --add-opens java.base/java.lang=ALL-UNNAMED "
                + "--add-opens java.base/java.net=ALL-UNNAMED";
        String sh = "#!/usr/bin/env bash\n"
                + "# NexusLoader 服务端启动（基础版本 " + baseVersion + "）\n"
                + "cd \"$(dirname \"$0\")\"\n"
                + "[ -f eula.txt ] || { echo '请先创建 eula.txt（eula=true）'; exit 1; }\n"
                + "exec java " + jvmFlags + " -javaagent:nexus-loader.jar -jar server.jar nogui\n";
        Path shFile = mcRoot.resolve("nexus-server.sh");
        Files.write(shFile, sh.getBytes(StandardCharsets.UTF_8));
        shFile.toFile().setExecutable(true);

        String bat = "@echo off\r\n"
                + "REM NexusLoader 服务端启动（基础版本 " + baseVersion + "）\r\n"
                + "cd /d \"%~dp0\"\r\n"
                + "if not exist eula.txt (\r\n"
                + "  echo 请先创建 eula.txt（eula=true^）\r\n"
                + "  exit /b 1\r\n"
                + ")\r\n"
                + "java " + jvmFlags + " -javaagent:nexus-loader.jar -jar server.jar nogui\r\n";
        Files.write(mcRoot.resolve("nexus-server.bat"),
                bat.getBytes(StandardCharsets.UTF_8));
    }
}
