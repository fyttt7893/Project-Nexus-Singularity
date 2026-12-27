package nexus.installer;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Locale;

/**
 * 依赖库描述（Maven 坐标 + SHA1 + 大小 + 来源）。
 */
public final class LibrarySpec {

    /** Maven 坐标 group:artifact:version。 */
    public final String name;
    public final String groupId;
    public final String artifactId;
    public final String version;
    /** 期望 SHA1（可空：本地已有文件即信任其哈希并回填）。 */
    public final String sha1;
    public final long size;
    /** 下载来源（Central / Fabric / 仓库 raw）。 */
    public final String repo;

    public LibrarySpec(String groupId, String artifactId, String version,
            String sha1, long size, String repo) {
        this.groupId = groupId;
        this.artifactId = artifactId;
        this.version = version;
        this.name = groupId + ":" + artifactId + ":" + version;
        this.sha1 = sha1;
        this.size = size;
        this.repo = repo;
    }

    public static LibrarySpec of(String coordinate, String sha1, long size, String repo) {
        String[] parts = coordinate.split(":");
        if (parts.length != 3) {
            throw new IllegalArgumentException("非法 Maven 坐标: " + coordinate);
        }
        return new LibrarySpec(parts[0], parts[1], parts[2], sha1, size, repo);
    }

    /** Maven 仓库布局相对路径（group/artifact/version/artifact-version.jar）。 */
    public String mavenPath() {
        return String.format("%s/%s/%s/%s-%s.jar",
                groupId.replace('.', '/'), artifactId, version, artifactId, version);
    }

    /** 完整下载 URL。 */
    public String url(String mirrorOverride) {
        String base = mirrorOverride != null ? mirrorOverride : repo;
        if (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        return base + "/" + mavenPath();
    }

    // ==================== SHA1 工具 ====================

    public static String sha1Of(Path file) throws IOException {
        try (InputStream in = Files.newInputStream(file)) {
            MessageDigest md;
            try {
                md = MessageDigest.getInstance("SHA-1");
            } catch (Exception e) {
                throw new IOException("SHA-1 不可用", e);
            }
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                md.update(buf, 0, n);
            }
            return hex(md.digest());
        }
    }

    public static String hex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(Character.forDigit((b >> 4) & 0xF, 16));
            sb.append(Character.forDigit(b & 0xF, 16));
        }
        return sb.toString().toLowerCase(Locale.ROOT);
    }

    /** 校验：存在 + sha1（若声明）匹配。 */
    public boolean verify(Path file) throws IOException {
        if (!Files.isRegularFile(file)) {
            return false;
        }
        if (sha1 == null || sha1.isEmpty()) {
            return true;
        }
        return sha1Of(file).equalsIgnoreCase(sha1);
    }

    @Override
    public String toString() {
        return name + (sha1 != null && !sha1.isEmpty() ? "@" + sha1.substring(0, 8) : "");
    }
}
