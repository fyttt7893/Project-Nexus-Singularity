package nexus.installer;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;

/**
 * 依赖下载器（真实 HTTP + SHA1 校验 + 重试）。
 */
public final class Downloader {

    /** 重试次数（含首次）。 */
    private static final int ATTEMPTS = 3;
    private static final Duration TIMEOUT = Duration.ofSeconds(120);

    private final HttpClient client;
    private final boolean verbose;

    public Downloader(boolean verbose) {
        this.client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(20))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
        this.verbose = verbose;
    }

    /**
     * 下载 url -> dest，校验期望 sha1（声明时）。
     *
     * @throws IOException 下载失败 / 校验失败（含重试后）
     */
    public void download(String url, Path dest, String expectSha1, long expectSize)
            throws IOException {
        IOException last = null;
        for (int attempt = 1; attempt <= ATTEMPTS; attempt++) {
            try {
                Files.createDirectories(dest.getParent());
                Path tmp = dest.resolveSibling(dest.getFileName() + ".part");
                HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                        .timeout(TIMEOUT)
                        .header("User-Agent", "NexusLoader-Installer/1.0")
                        .GET()
                        .build();
                HttpResponse<Path> resp = client.send(req,
                        HttpResponse.BodyHandlers.ofFile(tmp));
                if (resp.statusCode() != 200) {
                    throw new IOException("HTTP " + resp.statusCode() + " @ " + url);
                }
                if (expectSize > 0 && Files.size(tmp) != expectSize) {
                    throw new IOException("大小不符: " + Files.size(tmp) + " != " + expectSize);
                }
                if (expectSha1 != null && !expectSha1.isEmpty()) {
                    String got = LibrarySpec.sha1Of(tmp);
                    if (!got.equalsIgnoreCase(expectSha1)) {
                        throw new IOException("SHA1 不符: " + got + " != " + expectSha1);
                    }
                }
                Files.move(tmp, dest, StandardCopyOption.REPLACE_EXISTING,
                        StandardCopyOption.ATOMIC_MOVE);
                return;
            } catch (IOException | InterruptedException e) {
                last = e instanceof IOException ? (IOException) e : new IOException(e);
                if (verbose) {
                    System.out.println("  [下载] 第 " + attempt + " 次失败 " + url + ": " + e);
                }
                cleanupPart(dest);
            }
        }
        throw new IOException("下载失败（已重试 " + ATTEMPTS + " 次）: " + url, last);
    }

    /** 读取远端文本（版本清单等）。 */
    public String fetchText(String url) throws IOException {
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(60))
                    .header("User-Agent", "NexusLoader-Installer/1.0")
                    .GET()
                    .build();
            HttpResponse<String> resp = client.send(req, HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() != 200) {
                throw new IOException("HTTP " + resp.statusCode() + " @ " + url);
            }
            return resp.body();
        } catch (InterruptedException e) {
            throw new IOException("下载中断", e);
        }
    }

    private static void cleanupPart(Path dest) {
        try {
            Files.deleteIfExists(dest.resolveSibling(dest.getFileName() + ".part"));
        } catch (IOException ignored) {
            // .part 清理失败不阻断重试
        }
    }

    /** 流式复制（供部署器使用的小文件直拷）。 */
    public static void copy(InputStream in, Path dest) throws IOException {
        Files.createDirectories(dest.getParent());
        Files.copy(in, dest, StandardCopyOption.REPLACE_EXISTING);
    }
}
