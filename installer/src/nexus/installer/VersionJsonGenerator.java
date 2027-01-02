package nexus.installer;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 版本配置生成器（Mojang 启动器标准 JSON 格式 + HMCL 完整解析兼容）。
 *
 * 结构（与 fabric-installer 生成的 version JSON 同构）：
 *  - id: "NexusLoader"（版本目录名）
 *  - inheritsFrom: 基础 MC 版本（mainClass/游戏参数/基础 libraries 继承）
 *  - arguments.game / arguments.jvm（新旧 minecraftArguments 双写）
 *  - libraries: 仅自包含 loader 单库（io.github.nexusloader:nexus-loader；name +
 *    downloads.artifact 的 path 指向本地 libraries 布局，url 为 Nexus 自托管仓库——
 *    仅在本地文件缺失时才可能被启动器取用；安装器已落盘并 SHA1 校验，故不触发下载）
 *  - releaseTime / time / type
 *  - mainClass: 由 inheritsFrom 继承（vanilla 客户端 net.minecraft.client.main.Main）
 *    —— 注入经 jvmArguments 的 -javaagent 完成（零修改原版原则）。
 *
 * V9.6 单库红线（生成点硬门）：任何调用方传入多于 1 项、非 loader 坐标、或 url 指向
 * maven central / fabricmc / mojang 的依赖列表，generate()/sidecarManifest() 直接抛出，
 * 绝不写成"看似成功实则坏"的 version.json（历史事故：29 项内部库 -> HMCL 逐项联网 404 崩溃）。
 */
public final class VersionJsonGenerator {

    public static final String VERSION_ID = "NexusLoader";
    /** agent jar 在 libraries 里的 maven 布局路径（运行期 -javaagent 引用）。 */
    public static final String LOADER_COORDINATE = "io.github.nexusloader:nexus-loader";
    /** 唯一允许出现在 version.json / sidecar 中的下载源前缀（Nexus 自托管仓库）。 */
    public static final String ALLOWED_REPO_PREFIX = DependencyGraph.NEXUS_REPO_MAVEN;
    /** 禁止出现的外部仓库主机（单库红线：任何 url / mirrors 不得指向）。 */
    static final String[] FORBIDDEN_HOSTS = {
        "maven.apache.org",                                   // Maven Central
        "maven.fabricmc.net", "meta.fabricmc.net",            // Fabric
        "libraries.minecraft.net", "launchermeta.mojang.com", "mojang.com" // Mojang
    };

    private VersionJsonGenerator() {
    }

    /** url 是否命中外部仓库黑名单（命中返回该主机，否则 null）。 */
    static String forbiddenHost(String url) {
        if (url == null) {
            return null;
        }
        for (String host : FORBIDDEN_HOSTS) {
            if (url.contains(host)) {
                return host;
            }
        }
        return null;
    }

    /**
     * V9.6 单库红线（生成点硬门）：libraries 必须且只能是自包含 nexus-loader 单库，
     * downloads.artifact.url 只允许 Nexus 自托管仓库。违反即抛 IllegalStateException，
     * 由调用方以退出码 2/3 终止，不落盘任何 version.json / sidecar / install_profile。
     */
    public static void assertSingleLoaderLibrary(List<LibrarySpec> libraries) {
        int n = libraries == null ? 0 : libraries.size();
        if (n != 1) {
            throw new IllegalStateException("version.json 单库红线：libraries 必须恰为自包含 loader 1 项，实得 "
                    + n + " 项" + (libraries == null ? "" : ": " + libraries));
        }
        LibrarySpec lib = libraries.get(0);
        if (!lib.name.startsWith(LOADER_COORDINATE + ":")) {
            throw new IllegalStateException("version.json 单库红线：唯一库必须是 " + LOADER_COORDINATE
                    + "，实得 " + lib.name);
        }
        String url = lib.url(null);
        String base = ALLOWED_REPO_PREFIX.endsWith("/")
                ? ALLOWED_REPO_PREFIX : ALLOWED_REPO_PREFIX + "/";
        if (!url.startsWith(base)) {
            throw new IllegalStateException("version.json 单库红线：artifact.url 必须指向 Nexus 自托管仓库 "
                    + base + "，实得 " + url);
        }
        String host = forbiddenHost(url);
        if (host != null) {
            throw new IllegalStateException("version.json 单库红线：artifact.url 指向外部仓库 "
                    + host + "：" + url);
        }
    }

    /** 单条 library 条目（Mojang 规范）。 */
    static Map<String, Object> libraryEntry(LibrarySpec spec) {
        Map<String, Object> artifact = Json.obj(
                "path", spec.mavenPath(),
                "sha1", spec.sha1 == null ? "" : spec.sha1,
                "size", spec.size < 0 ? 0 : spec.size,
                "url", spec.url(null));
        return Json.obj(
                "name", spec.name,
                "downloads", Json.obj("artifact", artifact));
    }

    /**
     * 生成完整 version JSON 对象。
     *
     * @param baseVersion   inheritsFrom 目标（如 "1.21.1"）
     * @param libraries     仅自包含 nexus-loader 单库（多于 1 项或含外部仓库坐标即抛出）
     */
    public static Map<String, Object> generate(String baseVersion, List<LibrarySpec> libraries) {
        assertSingleLoaderLibrary(libraries);
        String now = ZonedDateTime.now().format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);

        // ---- JVM 参数（真实注入路径） ----
        String loaderMavenPath = null;
        for (LibrarySpec lib : libraries) {
            if (lib.name.startsWith(LOADER_COORDINATE + ":")) {
                loaderMavenPath = lib.mavenPath();
                break;
            }
        }
        if (loaderMavenPath == null) {
            throw new IllegalStateException("依赖树缺少 nexus-loader 本体");
        }
        List<Object> jvmArgs = new ArrayList<>();
        jvmArgs.add("-javaagent:${library_directory}/" + loaderMavenPath);
        jvmArgs.add("--add-opens");
        jvmArgs.add("java.base/java.lang=ALL-UNNAMED");
        jvmArgs.add("java.base/java.net=ALL-UNNAMED");
        jvmArgs.add("-Dnexus.home=${game_directory}");
        // 4GB 缺省（启动器/HMCL 会用自身内存设置覆盖）
        jvmArgs.add("-Xmx4G");

        // ---- 游戏参数（vanilla 继承 + Nexus 诊断标记） ----
        List<Object> gameArgs = new ArrayList<>();
        gameArgs.add("--nexusInstance");
        gameArgs.add(VERSION_ID);

        Map<String, Object> out = Json.obj(
                "id", VERSION_ID,
                "inheritsFrom", baseVersion,
                "releaseTime", now,
                "time", now,
                "type", "release",
                "formatVersion", 1,
                "arguments", Json.obj(
                        "game", gameArgs,
                        "jvm", jvmArgs),
                // 兼容旧启动器（部分只读 minecraftArguments 的实现）
                "minecraftArguments", "--nexusInstance " + VERSION_ID,
                // mainClass 不写：由 inheritsFrom 的 vanilla mainClass 继承
                "libraries", new ArrayList<>(),
                "mainClass", "",
                "minimumLauncherVersion", 21);
        // 上面占位 mainClass 置空串是 Mojang 规范不允许的——正确语义是省略键。
        out.remove("mainClass");

        @SuppressWarnings("unchecked")
        List<Object> libs = (List<Object>) out.get("libraries");
        for (LibrarySpec lib : libraries) {
            libs.add(libraryEntry(lib));
        }
        return out;
    }

    /** 写出（缩进可读形态 + 尾换行）。 */
    public static void write(Path file, Map<String, Object> versionJson) throws IOException {
        Files.createDirectories(file.getParent());
        String body = Json.pretty(Json.write(versionJson)) + "\n";
        Files.write(file, body.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * 生成 nexus-installer.json sidecar（HMCL/第三方启动器发现面：
     * 版本、依赖、注入路径——与 fabric-installer.json 同构理念）。
     *
     * SA-1.3：libraries 同受单库红线约束；mirrors 仅列 Nexus 自托管仓库——
     * 旧实现把 Maven Central / Fabric Maven 写进发现面，是 29 库时代的残留。
     */
    public static Map<String, Object> sidecarManifest(String loaderVersion,
            String baseVersion, List<LibrarySpec> libraries) {
        assertSingleLoaderLibrary(libraries);
        List<Object> libs = new ArrayList<>();
        for (LibrarySpec lib : libraries) {
            Map<String, Object> artifact = Json.obj(
                    "path", lib.mavenPath(),
                    "sha1", lib.sha1 == null ? "" : lib.sha1,
                    "size", lib.size < 0 ? 0 : lib.size,
                    "url", lib.url(null));
            libs.add(Json.obj("name", lib.name, "downloads",
                    Json.obj("artifact", artifact)));
        }
        return Json.obj(
                "installerVersion", "1.0.0",
                "loaderVersion", loaderVersion,
                "inheritsFrom", baseVersion,
                "versionId", VERSION_ID,
                "agentJvmArgumentPrefix", "-javaagent:${library_directory}/",
                "selfContained", Boolean.TRUE,
                "mirrors", Json.arr(ALLOWED_REPO_PREFIX),
                "libraries", libs);
    }

    /** 写 sidecar（versions/&lt;id&gt;/nexus-installer.json）。 */
    public static void writeSidecar(Path versionDir, Map<String, Object> sidecar)
            throws IOException {
        Files.createDirectories(versionDir);
        Path file = versionDir.resolve("nexus-installer.json");
        String body = Json.pretty(Json.write(sidecar)) + "\n";
        Files.write(file, body.getBytes(StandardCharsets.UTF_8));
    }
}
