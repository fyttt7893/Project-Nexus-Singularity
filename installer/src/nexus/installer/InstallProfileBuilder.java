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
     * @param libraries      完整依赖树（含 nexus-loader 本体；Mojang 规范条目）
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
     * 验收 main：`--emit <file> <mcVersion> [loaderVersion]` —— 构建内嵌用
     * install_profile.json（依赖清单来自安装器 jar 内嵌 manifest 的坐标面，
     * sha1/size 由 build.sh 注入的运行期文件对账逻辑在 InstallerMain 主路径完成；
     * 此处生成结构完整、字段精确的 profile 供 jar 内嵌）。
     */
    public static void main(String[] args) throws IOException {
        if (args.length < 3 || !"--emit".equals(args[0])) {
            System.err.println("Usage: InstallProfileBuilder --emit <file> <mcVersion> "
                    + "[loaderVersion]");
            System.exit(1);
            return;
        }
        Path out = Path.of(args[1]);
        String mcVersion = args[2];
        String loaderVersion = args.length > 3 ? args[3] : "2.0.0";
        String loaderMavenPath = "io/github/nexusloader/nexus-loader/" + loaderVersion
                + "/nexus-loader-" + loaderVersion + ".jar";
        // 结构级 profile（内嵌面：HMCL 解析字段完整性是验收核心；
        // 依赖树运行期由 InstallerMain 以真实 SHA1 重建）
        Map<String, Object> install = new LinkedHashMap<>();
        install.put("profileName", VersionJsonGenerator.VERSION_ID);
        install.put("minecraft", mcVersion);
        install.put("target", loaderVersion);
        install.put("version", loaderVersion);
        install.put("path", "io.github.nexusloader:nexus-loader:" + loaderVersion);
        install.put("filePath", loaderMavenPath);
        install.put("welcome", "NexusLoader " + loaderVersion + " for Minecraft " + mcVersion);
        install.put("hideServer", Boolean.FALSE);

        Map<String, Object> versionInfo = new LinkedHashMap<>();
        versionInfo.put("id", VersionJsonGenerator.VERSION_ID);
        versionInfo.put("inheritsFrom", mcVersion);
        versionInfo.put("releaseTime", java.time.ZonedDateTime.now().toString());
        versionInfo.put("time", java.time.ZonedDateTime.now().toString());
        versionInfo.put("type", "release");
        versionInfo.put("formatVersion", 1);
        versionInfo.put("arguments", Json.obj(
                "game", Json.arr("nexusInstance", VersionJsonGenerator.VERSION_ID),
                "jvm", Json.arr(
                        "-javaagent:${library_directory}/" + loaderMavenPath,
                        "--add-opens", "java.base/java.lang=ALL-UNNAMED",
                        "--add-opens", "java.base/java.net=ALL-UNNAMED",
                        "-Dnexus.home=${game_directory}", "-Xmx4G")));
        versionInfo.put("minecraftArguments", "--nexusInstance " + VersionJsonGenerator.VERSION_ID);
        versionInfo.put("minimumLauncherVersion", 21);
        // V9.2：禁止空 libraries 静默发布（旧实现 --emit 产出空依赖树，HMCL 据此
        // 安装会得到零依赖实例——正是“缺失 asm/gson/fabric-loader”的另一种入口）。
        List<Object> emittedLibs = new java.util.ArrayList<>();
        DependencyGraph graph = DependencyGraph.fromEmbeddedManifest();
        if (graph.size() == 0) {
            throw new IllegalStateException(
                    "内嵌依赖清单缺失：--emit 拒绝生成空 libraries 的 install_profile");
        }
        for (DependencyGraph.Dep dep : graph.all()) {
            LibrarySpec spec = LibrarySpec.of(dep.coordinate, dep.sha1, dep.size, dep.repo);
            emittedLibs.add(VersionJsonGenerator.libraryEntry(spec));
        }
        versionInfo.put("libraries", emittedLibs);

        Map<String, Object> profile = new LinkedHashMap<>();
        profile.put("profile", VersionJsonGenerator.VERSION_ID);
        profile.put("version", loaderVersion);
        profile.put("minecraft", mcVersion);
        profile.put("install", install);
        profile.put("versionInfo", versionInfo);
        write(out, profile);
        System.out.println("[InstallProfileBuilder] " + out + " (minecraft=" + mcVersion
                + ", target=" + loaderVersion + ", ForgeOldInstallTask-compatible)");
    }
}
