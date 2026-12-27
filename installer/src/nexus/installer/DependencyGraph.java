package nexus.installer;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * NexusLoader 完整依赖树。
 *
 * 数据源（优先级）：
 *  1. 构建期内嵌清单 nexus-installer-manifest.json（build.sh 以 dist/lib 真实
 *     SHA1/大小生成——安装器与所部署产物严格一致）；
 *  2. 内置静态回退表（Central/Fabric 公网坐标）——离线清单缺失时不至于瘫痪，
 *     但优先走本地部署（Deployer 先查安装器同目录 dist/lib）。
 */
public final class DependencyGraph {

    public static final String MAVEN_CENTRAL = "https://repo.maven.apache.org/maven2";
    public static final String FABRIC_MAVEN = "https://maven.fabricmc.net";
    public static final String NEXUS_REPO_MAVEN =
            "https://raw.githubusercontent.com/fyttt7893/Project-Nexus-Singularity/main/dist/maven";

    public static final class Dep {
        public final String coordinate;
        public final String sha1;
        public final long size;
        public final String repo;
        /** 对应 dist/lib 文件名（本地部署用）。 */
        public final String localFile;

        Dep(String coordinate, String sha1, long size, String repo, String localFile) {
            this.coordinate = coordinate;
            this.sha1 = sha1;
            this.size = size;
            this.repo = repo;
            this.localFile = localFile;
        }
    }

    private final List<Dep> deps = new ArrayList<>();

    private DependencyGraph() {
    }

    /** 载入内嵌清单（真实构建产物 SHA1）。 */
    public static DependencyGraph fromEmbeddedManifest() {
        DependencyGraph g = new DependencyGraph();
        try (InputStream in = DependencyGraph.class
                .getResourceAsStream("/nexus-installer-manifest.json")) {
            if (in == null) {
                return g;
            }
            Map<String, Object> parsed = Json.parseObject(
                    new String(readAll(in), StandardCharsets.UTF_8));
            Object libraries = parsed.get("libraries");
            if (libraries instanceof List) {
                for (Object o : (List<?>) libraries) {
                    if (!(o instanceof Map)) {
                        continue;
                    }
                    @SuppressWarnings("unchecked")
                    Map<String, Object> m = (Map<String, Object>) o;
                    String coord = Json.str(m, "name");
                    if (coord == null || coord.isEmpty()) {
                        continue;
                    }
                    String sha1 = Json.str(m, "sha1");
                    Object sizeObj = m.get("size");
                    long size = sizeObj instanceof Number ? ((Number) sizeObj).longValue() : -1L;
                    String repo = Json.str(m, "repo");
                    if (repo == null || repo.isEmpty()) {
                        repo = MAVEN_CENTRAL;
                    }
                    String local = Json.str(m, "localFile");
                    g.deps.add(new Dep(coord, sha1, size, repo, local));
                }
            }
        } catch (IOException ignored) {
            // 无清单：调用方回退静态表
        }
        return g;
    }

    /** 全部依赖（顺序即部署顺序）。 */
    public List<Dep> all() {
        return new ArrayList<>(deps);
    }

    public int size() {
        return deps.size();
    }

    private static byte[] readAll(InputStream in) throws IOException {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) {
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }
}
