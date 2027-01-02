package nexus.installer;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 部署器：本地优先（安装器同目录 loader jar），内嵌回退，缺失回退下载。
 * 每个库部署到 .minecraft/libraries/<maven-layout>，部署后真实 SHA1 校验。
 *
 * SA-1.3：自包含单库红线下的实际调用面只有 deployLoader（loader 本体）；
 * localLoaderJar 的候选（--jar > universal > fat > thin > 内嵌提取）在 InstallerMain
 * 写盘前门经 loaderHardVerify（自包含 + 非桩）过滤后才会到达这里，因此 libraries/ 下
 * 不会落盘任何含 net/minecraft / com/mojang 桩的 jar。deployLibrary 的通用依赖路径
 * （本地 dist/lib -> 内嵌 maven/ -> 下载）仅为 deployLoader 的直部署失败回退保留。
 */
public final class Deployer {

    public static final class Result {
        public int copied = 0;
        public int skipped = 0;   // 已存在且 SHA1 匹配
        public int downloaded = 0;
        public int missing = 0;
        public final List<String> missingNames = new ArrayList<>();
    }

    private final Path installerDir;
    private final Downloader downloader;
    private final boolean offline;
    private final boolean verbose;

    public Deployer(Path installerJarPath, Downloader downloader, boolean offline,
            boolean verbose) {
        Path dir = installerJarPath != null ? installerJarPath.toAbsolutePath().getParent()
                : Path.of(".");
        this.installerDir = dir;
        this.downloader = downloader;
        this.offline = offline;
        this.verbose = verbose;
    }

    /**
     * nexus-loader.jar 本地路径（安装器同目录，或 --jar 显式；V9.2 优先自包含 jar）。
     * 优先级：--jar 显式 > nexus-loader-universal.jar > nexus-loader-fat.jar > nexus-loader.jar
     * > 安装器内嵌 universal 提取（V9.4：HMCL "从本地文件安装" 会把安装器单独拷到临时目录）。
     * 注意：此处只做"存在性"选择，不做质量判定——返回值必经 InstallerMain.loaderHardVerify
     * （自包含 asm/gson + 无宿主桩）写盘前门，fat/thin 即使被选中也不会在缺陷下落盘。
     */
    public Path localLoaderJar(String explicit) {
        if (explicit != null) {
            Path p = Path.of(explicit);
            if (Files.isRegularFile(p)) {
                return p;
            }
        }
        // V9.3：universal jar（自包含依赖且剔除 MC 桩类，避免 classpath 遮蔽宿主）
        Path universal = installerDir.resolve("nexus-loader-universal.jar");
        if (Files.isRegularFile(universal)) {
            return universal;
        }
        Path fat = installerDir.resolve("nexus-loader-fat.jar");
        if (Files.isRegularFile(fat)) {
            return fat;
        }
        Path candidate = installerDir.resolve("nexus-loader.jar");
        if (Files.isRegularFile(candidate)) {
            return candidate;
        }
        // V9.4：HMCL“从本地文件安装”会把安装器单独拷到临时目录，无同级 dist/lib；
        // 从安装器自身内嵌的 universal 条目提取，保证单文件可安装。
        try (java.io.InputStream in = Deployer.class
                .getResourceAsStream("/install_profile.json")) {
            if (in != null) {
                Map<String, Object> profile = Json.parseObject(
                        new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8));
                Object install = profile.get("install");
                if (install instanceof Map) {
                    Object fp = ((Map<?, ?>) install).get("filePath");
                    if (fp != null) {
                        // V9.6：filePath 归一化（容错手写 profile 的前导 '/'，
                        // 避免 "//maven/..." 资源路径静默查空）
                        String fpPath = String.valueOf(fp);
                        if (fpPath.startsWith("/")) {
                            fpPath = fpPath.substring(1);
                        }
                        Path tmp = Files.createTempFile("nexus-loader-universal-", ".jar");
                        tmp.toFile().deleteOnExit();
                        try (java.io.InputStream jar = Deployer.class
                                .getResourceAsStream("/" + fpPath)) {
                            if (jar == null) {
                                return null;
                            }
                            Files.copy(jar, tmp, StandardCopyOption.REPLACE_EXISTING);
                        }
                        return tmp;
                    }
                }
            }
        } catch (IOException | RuntimeException e) {
            System.out.println("  [警告] 内嵌 loader 提取失败: " + e.getMessage());
        }
        return null;
    }

    /** 本地 dist/lib 中的同名文件。 */
    public Path localLibJar(String localFile) {
        if (localFile == null || localFile.isEmpty()) {
            return null;
        }
        for (String sub : new String[]{"lib", "dist/lib"}) {
            Path p = installerDir.resolve(sub).resolve(localFile);
            if (Files.isRegularFile(p)) {
                return p;
            }
            // 兼容直接平铺（安装器与 lib 同目录）
            Path flat = installerDir.resolve(localFile);
            if (Files.isRegularFile(flat)) {
                return flat;
            }
        }
        return null;
    }

    /**
     * 部署单个库到 libraries 根下。
     * 顺序：已有且校验通过 -> 本地拷贝（拷贝后校验）-> 下载（校验）。
     *
     * @param localFile 构建清单里的 dist/lib 文件名（本地部署源；可空）
     */
    public boolean deployLibrary(LibrarySpec spec, String localFile, Path librariesRoot,
            Result result) {
        Path dest = librariesRoot.resolve(spec.mavenPath());
        try {
            if (spec.verify(dest)) {
                result.skipped++;
                if (verbose) {
                    System.out.println("  [已存在] " + spec.name);
                }
                return true;
            }
        } catch (IOException e) {
            // 校验读失败：按不存在处理，走部署
        }
        Path local = localLibJar(localFile);
        if (local != null) {
            try {
                Files.createDirectories(dest.getParent());
                Files.copy(local, dest, StandardCopyOption.REPLACE_EXISTING);
                String got = LibrarySpec.sha1Of(dest);
                if (spec.sha1 != null && !spec.sha1.isEmpty()
                        && !got.equalsIgnoreCase(spec.sha1)) {
                    throw new IOException("本地副本 SHA1 不符: " + got + " != " + spec.sha1);
                }
                result.copied++;
                if (verbose) {
                    System.out.println("  [本地部署] " + spec.name + " <- " + local.getFileName());
                }
                return true;
            } catch (IOException e) {
                System.out.println("  [警告] 本地部署 " + spec.name + " 失败: " + e.getMessage());
            }
        }
        // V9.2：安装器 jar 内嵌 maven/ 布局回退（自包含安装器无需联网）
        if (extractEmbedded(spec.mavenPath(), dest)) {
            result.copied++;
            if (verbose) {
                System.out.println("  [内嵌部署] " + spec.name);
            }
            return true;
        }
        if (offline) {
            result.missing++;
            result.missingNames.add(spec.name);
            System.out.println("  [缺失] " + spec.name + "（离线模式，本地无副本）");
            return false;
        }
        try {
            downloader.download(spec.url(null), dest, spec.sha1, spec.size);
            result.downloaded++;
            if (verbose) {
                System.out.println("  [下载] " + spec.name + " @" + spec.repo);
            }
            return true;
        } catch (IOException e) {
            result.missing++;
            result.missingNames.add(spec.name);
            System.out.println("  [失败] " + spec.name + ": " + e.getMessage());
            return false;
        }
    }

    /** 从安装器自身 jar 的 /maven/<path> 资源提取依赖（存在则写盘并校验大小）。 */
    private boolean extractEmbedded(String mavenPath, Path dest) {
        try (java.io.InputStream in = Deployer.class.getResourceAsStream("/maven/" + mavenPath)) {
            if (in == null) {
                return false;
            }
            Files.createDirectories(dest.getParent());
            Files.copy(in, dest, StandardCopyOption.REPLACE_EXISTING);
            return Files.isRegularFile(dest) && Files.size(dest) > 0;
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    /** 部署 nexus-loader.jar 本体（io.github.nexusloader:nexus-loader）。 */
    public boolean deployLoader(Path sourceJar, String loaderVersion,
            Path librariesRoot, Result result) {
        try {
            LibrarySpec spec = new LibrarySpec("io.github.nexusloader", "nexus-loader",
                    loaderVersion, LibrarySpec.sha1Of(sourceJar),
                    Files.size(sourceJar), DependencyGraph.NEXUS_REPO_MAVEN);
            // V9.2：loader 本体直接从 sourceJar 落盘（fat jar 自包含；绝不回退到
            // 同目录 thin jar——两者 SHA1 必然不符，旧实现因此校验失败）。
            try {
                Path dest = librariesRoot.resolve(spec.mavenPath());
                Files.createDirectories(dest.getParent());
                Files.copy(sourceJar, dest, StandardCopyOption.REPLACE_EXISTING);
                String got = LibrarySpec.sha1Of(dest);
                if (!got.equalsIgnoreCase(spec.sha1)) {
                    throw new IOException("loader 落盘 SHA1 不符: " + got);
                }
                result.copied++;
                return true;
            } catch (IOException e) {
                System.out.println("  [警告] loader 直部署失败，转入通用部署: " + e.getMessage());
            }
            return deployLibrary(spec, null, librariesRoot, result);
        } catch (IOException e) {
            System.out.println("  [失败] nexus-loader 部署: " + e.getMessage());
            result.missing++;
            result.missingNames.add("nexus-loader");
            return false;
        }
    }
}
