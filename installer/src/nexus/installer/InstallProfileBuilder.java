package nexus.installer;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * F9 v8: HMCL 兼容 install_profile.json 生成器（ForgeOldInstallTask 契约完整实现）。
 *
 * 真实契约（reference/HMCL HMCLCore .../download/forge/ForgeInstallProfile.java）：
 *   install.profileName / install.target / install.path / install.version /
 *   install.filePath / install.minecraft / versionInfo
 *
 * v6 缺陷根因：install 对象只写 path/filePath -> HMCL 解析 install.minecraft
 * 为 null -> "需要的游戏版本为 null"。v8 补全 minecraft + target + version +
 * profileName 四字段（versionInfo 为完整版本 JSON，HMCL 以其构建实例补丁）。
 *
 * 两个落点：
 *   1. versions/&lt;id&gt;/install_profile.json（--installClient 运行期生成）
 *   2. 安装器 jar 根内嵌 install_profile.json（HMCL "从本地文件安装"识别面：
 *      ForgeOldInstallTask 从 zip entry "install_profile.json" 读取）
 */
public final class InstallProfileBuilder {

    private InstallProfileBuilder() {
    }

    /**
     * 构建 install_profile 数据结构。
     *
     * @param baseVersion    基础 MC 版本（inheritsFrom 目标，如 "1.21.1"）
     * @param loaderVersion  NexusLoader 版本（如 "2.0.0"）
     * @param libraries      仅自包含 loader 单库（VersionJsonGenerator 单库红线硬门）
     * @param loaderMavenPath nexus-loader 在 libraries/ 下的 maven 布局路径
     */
    public static Map<String, Object> build(String baseVersion, String loaderVersion,
            List<LibrarySpec> libraries, String loaderMavenPath) {
        // versionInfo = 与 versions/<id>/<id>.json 完全同构的版本 JSON
        Map<String, Object> versionInfo = VersionJsonGenerator.generate(baseVersion, libraries);

        Map<String, Object> install = new LinkedHashMap<>();
        install.put("profileName", VersionJsonGenerator.VERSION_ID);
        install.put("minecraft", baseVersion);
        install.put("target", loaderVersion);
        install.put("version", loaderVersion);
        install.put("path", "io.github.nexusloader:nexus-loader:" + loaderVersion);
        install.put("filePath", loaderMavenPath);
        install.put("welcome", "NexusLoader " + loaderVersion
                + " for Minecraft " + baseVersion + " (HMCL ForgeOldInstallTask-compatible)");
        install.put("hideServer", Boolean.FALSE);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("profile", VersionJsonGenerator.VERSION_ID);
        out.put("version", loaderVersion);
        out.put("minecraft", baseVersion);
        out.put("install", install);
        out.put("versionInfo", versionInfo);
        return out;
    }

    /** 从 LibrarySpec 列表提取 loader 的 maven 布局路径（缺失抛 IllegalStateException）。 */
    public static String loaderMavenPath(List<LibrarySpec> libraries) {
        for (LibrarySpec lib : libraries) {
            if (lib.name.startsWith(VersionJsonGenerator.LOADER_COORDINATE + ":")) {
                return lib.mavenPath();
            }
        }
        throw new IllegalStateException("依赖树缺少 nexus-loader 本体: "
                + VersionJsonGenerator.LOADER_COORDINATE);
    }

    /** pretty 写出（尾换行）。 */
    public static void write(Path file, Map<String, Object> profile) throws IOException {
        Files.createDirectories(file.getParent());
        String body = Json.pretty(Json.write(profile)) + "\n";
        Files.write(file, body.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * 验收 main：`--emit <file> <mcVersion> [loaderVersion] [--loader-jar <path>]`
     * —— 生成构建内嵌用 install_profile.json。
     *
     * V9.6 红线：内嵌 profile 与 version.json 同样只允许声明自包含单库
     * （io.github.nexusloader:nexus-loader，sha1/size 取自真实 universal jar）。
     * 旧实现把内嵌清单 30 项全量写入 versionInfo.libraries——HMCL old-install
     * 逐项联网下载，nightconfig 等自托管坐标 404 即崩溃，正是 V9.4 修复的
     * 回归入口；本路径与 InstallerMain 主路径同规则拒绝。
     */
    public static void main(String[] args) throws IOException {
        if (args.length < 3 || !"--emit".equals(args[0])) {
            usage();
            System.exit(1);
            return;
        }
        Path out = Path.of(args[1]);
        String mcVersion = args[2];
        String loaderVersion = null;
        Path loaderJar = null;
        for (int i = 3; i < args.length; i++) {
            if ("--loader-jar".equals(args[i]) && i + 1 < args.length) {
                loaderJar = Path.of(args[++i]);
            } else if (loaderVersion == null) {
                loaderVersion = args[i];
            } else {
                usage();
                System.exit(1);
                return;
            }
        }
        if (loaderJar == null) {
            // 与 Deployer.localLoaderJar 同优先级探测 dist/（仓库根为 CWD 时命中）
            for (String name : new String[]{"nexus-loader-universal.jar",
                    "nexus-loader-fat.jar", "nexus-loader.jar"}) {
                Path p = Path.of("dist").resolve(name);
                if (Files.isRegularFile(p)) {
                    loaderJar = p;
                    break;
                }
            }
        }
        if (loaderJar == null || !Files.isRegularFile(loaderJar)) {
            throw new IllegalStateException("未定位 loader jar（--loader-jar <path> "
                    + "或 dist/nexus-loader-universal.jar）");
        }
        // 单库门与 InstallerMain 写盘前门同规：自包含（内嵌 asm/gson）且非桩
        // （无 net/minecraft、com/mojang 条目）。内嵌 universal 会被 HMCL old-install 提取到
        // 启动器 classpath 首位，桩类会遮蔽真实宿主类，放行即制造"TitleScreen 变桩"事故。
        String defect = InstallerMain.loaderHardVerify(loaderJar);
        if (defect != null) {
            throw new IllegalStateException("loader " + defect + ": "
                    + loaderJar + "；单库红线拒绝生成 install_profile（请改用 nexus-loader-universal.jar）");
        }
        if (loaderVersion == null || loaderVersion.isEmpty()) {
            loaderVersion = InstallerMain.readLoaderVersion(loaderJar);
        }
        // 单库声明（唯一 entry；sha1/size 来自真实 loader jar，绝不凭空捏造坐标）
        List<LibrarySpec> libs = new java.util.ArrayList<>();
        libs.add(new LibrarySpec("io.github.nexusloader", "nexus-loader",
                loaderVersion, LibrarySpec.sha1Of(loaderJar), Files.size(loaderJar),
                DependencyGraph.NEXUS_REPO_MAVEN));
        Map<String, Object> profile = build(mcVersion, loaderVersion, libs,
                loaderMavenPath(libs));
        // 内嵌面契约：install.filePath 指向安装器 jar 内的 maven/<layout> 条目
        // （Deployer.localLoaderJar 依此提取内嵌 universal；运行期 build() 的
        // filePath 是 libraries 布局——同一字段、两种消费面，用途不同）。
        @SuppressWarnings("unchecked")
        Map<String, Object> install = (Map<String, Object>) profile.get("install");
        install.put("filePath", "maven/" + loaderMavenPath(libs));
        write(out, profile);
        System.out.println("[InstallProfileBuilder] " + out + " (minecraft=" + mcVersion
                + ", target=" + loaderVersion + ", libraries=1 自包含单库, "
                + "ForgeOldInstallTask-compatible)");
    }

    private static void usage() {
        System.err.println("Usage: InstallProfileBuilder --emit <file> <mcVersion> "
                + "[loaderVersion] [--loader-jar <path>]");
    }
}
