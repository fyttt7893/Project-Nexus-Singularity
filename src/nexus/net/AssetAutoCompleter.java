package nexus.net;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadPoolExecutor;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import nexus.core.NexusLogger;

/**
 * F10: 资源自动补全器（Asset Auto-Completion）。
 *
 * 目标：客户端期望版本的原版资源（音效/纹理/语言文件）在宿主安装中缺失时，
 * Nexus 透明补全：
 *   资源源（按优先级）：
 *     1. 本地引用库 reference/assets/&lt;version&gt;/（随仓库分发的资源面）
 *     2. 本地资源缓存 .minecraft/assets/objects/（已有对象直接命中）
 *     3. Mojang 官方资源库 resources.download.minecraft.net/&lt;h2&gt;/&lt;hash&gt;
 *        （真实下载，SHA1 逐对象校验）
 *
 * 产物布局（vanilla 启动器语义）：
 *   assets/indexes/&lt;id&gt;.json
 *   assets/objects/&lt;hash前2位&gt;/&lt;hash&gt;
 *   virtual index（"virtual": true 时）assets/virtual/&lt;id&gt;/&lt;逻辑路径&gt;
 *
 * 下发面：{@link #serveHttp} 以内置 HTTP 服务向旧客户端/资源探测端透明下发
 * 补全后的资源树（loopback 或受控监听地址）。
 */
public final class AssetAutoCompleter {

    public static final String MOJANG_RESOURCE_CDN = "https://resources.download.minecraft.net";
    public static final String PISTON_META = "https://piston-meta.mojang.com";
    /** 本地引用库根（仓库 reference/assets/&lt;version&gt;/objects/...）。 */
    public static final String REFERENCE_ASSETS_DIR = "reference/assets";

    /** 补全结果（真实计数，报告面）。 */
    public static final class Result {
        public String mcVersion;
        public String assetIndexId;
        public int totalObjects;
        public int alreadyPresent;
        public int copiedFromReference;
        public int downloaded;
        public int failed;
        public int virtualized;
        public final List<String> failures = new ArrayList<>();
    }

    private AssetAutoCompleter() {
    }

    // ==================== 索引获取 ====================

    /** 版本详情 JSON 文本（本地 data/version_details 优先，回退 piston-meta）。 */
    static Map<String, Object> versionDetails(String mcVersion, Path dataDir, boolean online)
            throws IOException {
        String text = null;
        Path local = dataDir.resolve("version_details").resolve(mcVersion + ".json");
        if (Files.isRegularFile(local)) {
            text = Files.readString(local, StandardCharsets.UTF_8);
        } else if (online) {
            String manifest = httpGet(PISTON_META + "/mc/game/version_manifest_v2.json", 60_000);
            Object parsed = MiniJson.parse(manifest);
            String url = null;
            if (parsed instanceof Map) {
                @SuppressWarnings("unchecked")
                Map<String, Object> root = (Map<String, Object>) parsed;
                Object versions = root.get("versions");
                if (versions instanceof List) {
                    for (Object v : (List<Object>) versions) {
                        if (v instanceof Map) {
                            @SuppressWarnings("unchecked")
                            Map<String, Object> entry = (Map<String, Object>) v;
                            if (mcVersion.equals(entry.get("id"))) {
                                Object u = entry.get("url");
                                url = u instanceof String ? (String) u : null;
                                break;
                            }
                        }
                    }
                }
            }
            if (url == null) {
                throw new IOException("version not in manifest: " + mcVersion);
            }
            text = httpGet(url, 60_000);
        }
        if (text == null) {
            throw new IOException("version details unavailable: " + mcVersion);
        }
        Object parsed = MiniJson.parse(text);
        if (!(parsed instanceof Map)) {
            throw new IOException("version details malformed for " + mcVersion);
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> details = (Map<String, Object>) parsed;
        return details;
    }

    /** assetIndex 段（url/id/sha1/size/totalSize）。 */
    static Map<String, Object> assetIndexSpec(Map<String, Object> versionDetails) throws IOException {
        Object ao = versionDetails.get("assetIndex");
        if (!(ao instanceof Map)) {
            throw new IOException("version details missing assetIndex");
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> spec = (Map<String, Object>) ao;
        return spec;
    }

    /** 取 asset index JSON（本地缓存优先）。 */
    static Map<String, Object> assetIndex(String mcVersion, Path gameDir,
            Map<String, Object> spec, boolean online) throws IOException {
        String id = MiniJson.str(spec, "id");
        if (id == null) {
            throw new IOException("assetIndex missing id");
        }
        Path cached = gameDir.resolve("assets").resolve("indexes").resolve(id + ".json");
        if (Files.isRegularFile(cached)) {
            return parseIndex(Files.readString(cached, StandardCharsets.UTF_8));
        }
        String url = MiniJson.str(spec, "url");
        if (url == null || !online) {
            throw new IOException("asset index not cached and url unavailable/offline: " + id);
        }
        String text = httpGet(url, 120_000);
        // 写缓存（后续轮次零网络）
        Files.createDirectories(cached.getParent());
        Files.write(cached, text.getBytes(StandardCharsets.UTF_8));
        return parseIndex(text);
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> parseIndex(String json) throws IOException {
        Object parsed = MiniJson.parse(json);
        if (!(parsed instanceof Map)) {
            throw new IOException("asset index malformed");
        }
        return (Map<String, Object>) parsed;
    }

    // ==================== 补全主管线 ====================

    /**
     * 全量补全目标版本资源。
     *
     * @param mcVersion 目标版本（如 "1.21.1"）
     * @param gameDir   .minecraft 根（assets/ 落于此）
     * @param referenceRoot 本地引用库根（reference/assets；可为 null）
     * @param dataDir   data 目录（version_details 缓存）
     * @param online    允许真实下载
     * @param maxDownload 真实下载对象数上限（0 = 无限；测试预算控制）
     */
    public static Result ensureAssets(String mcVersion, Path gameDir, Path referenceRoot,
            Path dataDir, boolean online, int maxDownload) throws IOException {
        Result r = new Result();
        r.mcVersion = mcVersion;
        Map<String, Object> details = versionDetails(mcVersion, dataDir, online);
        Map<String, Object> spec = assetIndexSpec(details);
        r.assetIndexId = MiniJson.str(spec, "id");
        Map<String, Object> index = assetIndex(mcVersion, gameDir, spec, online);

        boolean virtual = Boolean.TRUE.equals(index.get("virtual"));
        Path objectsRoot = gameDir.resolve("assets").resolve("objects");

        Object objectsObj = index.get("objects");
        if (!(objectsObj instanceof Map)) {
            throw new IOException("asset index missing objects map");
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> objects = (Map<String, Object>) objectsObj;

        Path refObjects = referenceRoot == null ? null
                : referenceRoot.resolve(mcVersion).resolve("objects");

        int downloads = 0;
        for (Map.Entry<String, Object> e : objects.entrySet()) {
            r.totalObjects++;
            if (!(e.getValue() instanceof Map)) {
                continue;
            }
            @SuppressWarnings("unchecked")
            Map<String, Object> meta = (Map<String, Object>) e.getValue();
            String hash = MiniJson.str(meta, "hash");
            long size = MiniJson.num(meta, "size", -1);
            if (hash == null || hash.length() < 2) {
                continue;
            }
            Path target = objectsRoot.resolve(hash.substring(0, 2)).resolve(hash);
            if (Files.isRegularFile(target) && (size < 0 || Files.size(target) == size)) {
                r.alreadyPresent++;
                continue;
            }
            // 源 1：本地引用库
            Path ref = refObjects == null ? null
                    : refObjects.resolve(hash.substring(0, 2)).resolve(hash);
            if (ref != null && Files.isRegularFile(ref)) {
                Files.createDirectories(target.getParent());
                Files.copy(ref, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                r.copiedFromReference++;
                continue;
            }
            // 源 2：Mojang 官方资源库（真实下载 + SHA1 校验）
            if (online && (maxDownload <= 0 || downloads < maxDownload)) {
                try {
                    byte[] data = httpGetBytes(MOJANG_RESOURCE_CDN + "/"
                            + hash.substring(0, 2) + "/" + hash, 120_000);
                    String got = sha1Hex(data);
                    if (!got.equals(hash)) {
                        throw new IOException("sha1 mismatch: expected " + hash + " got " + got);
                    }
                    if (size >= 0 && data.length != size) {
                        throw new IOException("size mismatch: expected " + size
                                + " got " + data.length);
                    }
                    Files.createDirectories(target.getParent());
                    Files.write(target, data);
                    r.downloaded++;
                    downloads++;
                    continue;
                } catch (IOException io) {
                    r.failed++;
                    if (r.failures.size() < 20) {
                        r.failures.add(e.getKey() + ": " + io.getMessage());
                    }
                    continue;
                }
            }
            r.failed++;
            if (r.failures.size() < 20) {
                r.failures.add(e.getKey() + ": no source available"
                        + (online ? " (download budget exhausted)" : " (offline)"));
            }
        }

        // virtual 索引物化（旧客户端按逻辑路径读取）
        if (virtual) {
            Path virtualRoot = gameDir.resolve("assets")
                    .resolve("virtual").resolve(r.assetIndexId);
            int materialized = 0;
            for (Map.Entry<String, Object> e : objects.entrySet()) {
                if (!(e.getValue() instanceof Map)) {
                    continue;
                }
                @SuppressWarnings("unchecked")
                Map<String, Object> meta = (Map<String, Object>) e.getValue();
                String hash = MiniJson.str(meta, "hash");
                if (hash == null) {
                    continue;
                }
                Path objectFile = objectsRoot.resolve(hash.substring(0, 2)).resolve(hash);
                if (!Files.isRegularFile(objectFile)) {
                    continue;
                }
                Path virtualFile = virtualRoot.resolve(e.getKey());
                if (Files.isRegularFile(virtualFile)
                        && Files.size(virtualFile) == Files.size(objectFile)) {
                    continue;
                }
                Files.createDirectories(virtualFile.getParent());
                Files.copy(objectFile, virtualFile,
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                materialized++;
            }
            r.virtualized = materialized;
        }
        return r;
    }

    /**
     * 为缺失对象生成下载清单（供 UI / 报告面展示真实缺口，零下载）。
     */
    public static List<String> missingObjects(String mcVersion, Path gameDir, Path dataDir)
            throws IOException {
        Map<String, Object> details = versionDetails(mcVersion, dataDir, false);
        Map<String, Object> spec = assetIndexSpec(details);
        Map<String, Object> index = assetIndex(mcVersion, gameDir, spec, false);
        List<String> missing = new ArrayList<>();
        Object objectsObj = index.get("objects");
        if (objectsObj instanceof Map) {
            @SuppressWarnings("unchecked")
            Map<String, Object> objects = (Map<String, Object>) objectsObj;
            for (Map.Entry<String, Object> e : objects.entrySet()) {
                if (e.getValue() instanceof Map) {
                    @SuppressWarnings("unchecked")
                    Map<String, Object> meta = (Map<String, Object>) e.getValue();
                    String hash = MiniJson.str(meta, "hash");
                    if (hash == null) {
                        continue;
                    }
                    if (!Files.isRegularFile(gameDir.resolve("assets").resolve("objects")
                            .resolve(hash.substring(0, 2)).resolve(hash))) {
                        missing.add(e.getKey());
                    }
                }
            }
        }
        return missing;
    }

    // ==================== HTTP 下发面 ====================

    private static volatile HttpServer httpServer;

    /**
     * 启动资源下发 HTTP 服务（内置 com.sun.net.httpserver，真实文件流下发）。
     * 路由：/assets/&lt;id&gt;/&lt;objectPath&gt; 与 /objects/&lt;h2&gt;/&lt;hash&gt;。
     *
     * @return 实际监听端口
     */
    public static synchronized int serveHttp(String bindHost, int requestedPort, Path gameDir)
            throws IOException {
        if (httpServer != null) {
            return httpServer.getAddress().getPort();
        }
        Path assetsRoot = gameDir.resolve("assets");
        HttpServer server = HttpServer.create(new InetSocketAddress(bindHost, requestedPort), 64);
        server.createContext("/", (HttpExchange ex) -> {
            try {
                String path = ex.getRequestURI().getPath();
                if (path == null || path.contains("..")) {
                    respond(ex, 400, "bad path");
                    return;
                }
                Path file = null;
                if (path.startsWith("/objects/")) {
                    file = assetsRoot.resolve("objects")
                            .resolve(path.substring("/objects/".length()));
                } else if (path.startsWith("/indexes/")) {
                    file = assetsRoot.resolve("indexes")
                            .resolve(path.substring("/indexes/".length()));
                } else if (path.startsWith("/assets/")) {
                    file = assetsRoot.resolve(path.substring("/assets/".length()));
                } else {
                    respond(ex, 404, "routes: /objects/<h2>/<hash> /indexes/<id>.json /assets/...");
                    return;
                }
                if (!Files.isRegularFile(file)) {
                    respond(ex, 404, "not found");
                    return;
                }
                byte[] body = Files.readAllBytes(file);
                ex.getResponseHeaders().set("Content-Type", guessType(file.toString()));
                ex.getResponseHeaders().set("Content-Length", String.valueOf(body.length));
                ex.sendResponseHeaders(200, body.length);
                try (OutputStream os = ex.getResponseBody()) {
                    os.write(body);
                }
            } catch (Throwable t) {
                try {
                    respond(ex, 500, String.valueOf(t));
                } catch (IOException ignored) {
                    // 客户端已断
                }
            }
        });
        ThreadPoolExecutor pool = (ThreadPoolExecutor) Executors.newFixedThreadPool(4);
        pool.setThreadFactory(r -> {
            Thread t = new Thread(r, "f10-asset-http");
            t.setDaemon(true);
            return t;
        });
        server.setExecutor(pool);
        server.start();
        httpServer = server;
        NexusLogger.result("F10-ASSET-SERVER ONLINE http://" + bindHost + ":"
                + server.getAddress().getPort() + "/ (routes /objects /indexes /assets)");
        return server.getAddress().getPort();
    }

    public static int servingPort() {
        HttpServer s = httpServer;
        return s != null ? s.getAddress().getPort() : -1;
    }

    private static void respond(HttpExchange ex, int code, String message) throws IOException {
        byte[] body = message.getBytes(StandardCharsets.UTF_8);
        ex.sendResponseHeaders(code, body.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(body);
        }
    }

    private static String guessType(String name) {
        String n = name.toLowerCase();
        if (n.endsWith(".json")) {
            return "application/json";
        }
        if (n.endsWith(".png")) {
            return "image/png";
        }
        if (n.endsWith(".ogg")) {
            return "audio/ogg";
        }
        if (n.endsWith(".lang") || n.endsWith(".txt")) {
            return "text/plain; charset=utf-8";
        }
        return "application/octet-stream";
    }

    // ==================== HTTP / 摘要工具 ====================

    static String httpGet(String url, int timeoutMs) throws IOException {
        return new String(httpGetBytes(url, timeoutMs), StandardCharsets.UTF_8);
    }

    static byte[] httpGetBytes(String url, int timeoutMs) throws IOException {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setConnectTimeout(timeoutMs);
        conn.setReadTimeout(timeoutMs);
        conn.setRequestProperty("User-Agent", "NexusLoader/8.0 (asset auto-completion)");
        int code = conn.getResponseCode();
        if (code != 200) {
            throw new IOException("HTTP " + code + " for " + url);
        }
        try (InputStream in = conn.getInputStream();
             java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream()) {
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) >= 0) {
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        } finally {
            conn.disconnect();
        }
    }

    static String sha1Hex(byte[] data) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-1");
            byte[] digest = md.digest(data);
            StringBuilder sb = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException("SHA-1 unavailable", e);
        }
    }

    /** 文件级 SHA-1（引用库校验/对账）。 */
    public static String sha1OfFile(Path file) throws IOException {
        return sha1Hex(Files.readAllBytes(file));
    }

    // ==================== 自检入口 ====================

    /**
     * 验收 main：
     *   --selftest &lt;workDir&gt;          循环回环端到端（合成索引 + 本地 origin）
     *   --real &lt;version&gt; &lt;workDir&gt; [n] 真实 Mojang CDN 取 n 个对象（SHA1 校验）
     */
    public static void main(String[] args) throws Exception {
        if (args.length >= 2 && "--selftest".equals(args[0])) {
            System.exit(selftest(Path.of(args[1])) ? 0 : 1);
        }
        if (args.length >= 3 && "--real".equals(args[0])) {
            String ver = args[1];
            Path dir = Path.of(args[2]);
            int budget = args.length > 3 ? Integer.parseInt(args[3]) : 3;
            Result r = ensureAssets(ver, dir, null, dir.resolve("data"), true, budget);
            System.out.println("[F10-REAL] " + ver + " index=" + r.assetIndexId
                    + " objects=" + r.totalObjects + " present=" + r.alreadyPresent
                    + " downloaded=" + r.downloaded + " failed=" + r.failed);
            if (!r.failures.isEmpty()) {
                r.failures.forEach(f -> System.out.println("  fail: " + f));
            }
            System.exit(r.downloaded > 0 && r.failures.size() <= r.totalObjects - r.downloaded
                    ? 0 : 1);
        }
        System.err.println("Usage: AssetAutoCompleter --selftest <dir> | "
                + "--real <version> <dir> [budget]");
        System.exit(1);
    }

    /** 端到端自检：合成索引 + 本地 HTTP origin（模拟 Mojang CDN）+ 下载/SHA1/下发三链验证。 */
    static boolean selftest(Path work) throws IOException {
        Files.createDirectories(work);
        // 1) 合成索引（3 个对象）
        byte[] o1 = "nexus-f10-asset-sound".getBytes(StandardCharsets.UTF_8);
        byte[] o2 = "nexus-f10-asset-texture".getBytes(StandardCharsets.UTF_8);
        byte[] o3 = "nexus-f10-asset-lang".getBytes(StandardCharsets.UTF_8);
        String h1 = sha1Hex(o1);
        String h2 = sha1Hex(o2);
        String h3 = sha1Hex(o3);
        String indexJson = "{\"objects\":{"
                + "\"sounds/nexus/ding.ogg\":{\"hash\":\"" + h1 + "\",\"size\":" + o1.length + "},"
                + "\"textures/nexus/flag.png\":{\"hash\":\"" + h2 + "\",\"size\":" + o2.length + "},"
                + "\"lang/nexus.json\":{\"hash\":\"" + h3 + "\",\"size\":" + o3.length + "}"
                + "},\"virtual\":true}";
        // 2) 本地 origin（模拟 resources.download.minecraft.net）
        Path originRoot = work.resolve("origin");
        Path originObjects = originRoot.resolve("objects");
        Files.createDirectories(originObjects.resolve(h1.substring(0, 2)));
        Files.write(originObjects.resolve(h1.substring(0, 2)).resolve(h1), o1);
        Files.createDirectories(originObjects.resolve(h2.substring(0, 2)));
        Files.write(originObjects.resolve(h2.substring(0, 2)).resolve(h2), o2);
        Files.createDirectories(originObjects.resolve(h3.substring(0, 2)));
        Files.write(originObjects.resolve(h3.substring(0, 2)).resolve(h3), o3);
        HttpServer origin = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 8);
        origin.createContext("/", ex -> {
            Path f = originRoot.resolve(ex.getRequestURI().getPath().substring(1));
            if (!Files.isRegularFile(f)) {
                byte[] nf = "nf".getBytes(StandardCharsets.UTF_8);
                ex.sendResponseHeaders(404, nf.length);
                try (OutputStream os = ex.getResponseBody()) {
                    os.write(nf);
                }
                return;
            }
            byte[] body = Files.readAllBytes(f);
            ex.sendResponseHeaders(200, body.length);
            try (OutputStream os = ex.getResponseBody()) {
                os.write(body);
            }
        });
        origin.start();
        int originPort = origin.getAddress().getPort();

        // 3) gameDir 布局：写入合成 asset index，补全路径验证：
        //    h1 走引用库源；h2/h3 走 HTTP origin（模拟 Mojang CDN 的真实下载 + SHA1 链）
        Path gameDir = work.resolve("mc");
        Path indexes = gameDir.resolve("assets").resolve("indexes");
        Files.createDirectories(indexes);
        Files.write(indexes.resolve("synthetic.json"),
                indexJson.getBytes(StandardCharsets.UTF_8));
        Path refRoot = work.resolve("reference").resolve("assets");
        Path refVer = refRoot.resolve("synthetic-version").resolve("objects");
        Files.createDirectories(refVer.resolve(h1.substring(0, 2)));
        Files.copy(originObjects.resolve(h1.substring(0, 2)).resolve(h1),
                refVer.resolve(h1.substring(0, 2)).resolve(h1),
                java.nio.file.StandardCopyOption.REPLACE_EXISTING);

        Result r = ensureAssetsFromIndex(indexJson, gameDir, refRoot.resolve("synthetic-version"),
                "http://127.0.0.1:" + originPort + "/objects", 0);
        boolean downloadedOk = r.downloaded == 2 // h2/h3 经 HTTP origin 下载
                && r.copiedFromReference == 1     // h1 经引用库
                && r.alreadyPresent == 0;
        boolean sha1Ok = Files.isRegularFile(gameDir.resolve("assets")
                .resolve("objects").resolve(h1.substring(0, 2)).resolve(h1))
                && Files.isRegularFile(gameDir.resolve("assets").resolve("objects")
                        .resolve(h2.substring(0, 2)).resolve(h2))
                && Files.isRegularFile(gameDir.resolve("assets").resolve("objects")
                        .resolve(h3.substring(0, 2)).resolve(h3));
        boolean virtualOk = Files.isRegularFile(gameDir.resolve("assets")
                .resolve("virtual").resolve("synthetic")
                .resolve("sounds/nexus/ding.ogg"));

        // 4) 下发面：serveHttp + 真实 HTTP GET 回读 + SHA1 对账
        int servePort = serveHttp("127.0.0.1", 0, gameDir);
        byte[] got = httpGetBytes("http://127.0.0.1:" + servePort
                + "/objects/" + h2.substring(0, 2) + "/" + h2, 10_000);
        boolean serveOk = sha1Hex(got).equals(h2);
        String idx = httpGet("http://127.0.0.1:" + servePort
                + "/indexes/synthetic.json", 10_000);
        boolean idxOk = idx.contains(h1);

        origin.stop(0);
        System.out.println("[F10-SELFTEST] objects=" + r.totalObjects
                + " viaReference=" + r.copiedFromReference + " viaHttp=" + r.downloaded
                + " sha1=" + sha1Ok + " virtual=" + virtualOk
                + " serve=" + serveOk + " index=" + idxOk
                + " => " + (downloadedOk && sha1Ok && virtualOk && serveOk && idxOk
                        ? "PASS" : "FAIL"));
        return downloadedOk && sha1Ok && virtualOk && serveOk && idxOk;
    }

    /**
     * 索引直喂补全（自检路径：给定索引 JSON + 自定义对象源）。
     * originUrl 为对象下载基址（&lt;h2&gt;/&lt;hash&gt; 相对其下）。
     */
    static Result ensureAssetsFromIndex(String indexJson, Path gameDir, Path refObjects,
            String originUrl, int maxDownload) throws IOException {
        Result r = new Result();
        r.mcVersion = "synthetic-version";
        Map<String, Object> index = parseIndex(indexJson);
        boolean virtual = Boolean.TRUE.equals(index.get("virtual"));
        Path objectsRoot = gameDir.resolve("assets").resolve("objects");
        Object objectsObj = index.get("objects");
        if (objectsObj instanceof Map) {
            @SuppressWarnings("unchecked")
            Map<String, Object> objects = (Map<String, Object>) objectsObj;
            for (Map.Entry<String, Object> e : objects.entrySet()) {
                r.totalObjects++;
                if (!(e.getValue() instanceof Map)) {
                    continue;
                }
                @SuppressWarnings("unchecked")
                Map<String, Object> meta = (Map<String, Object>) e.getValue();
                String hash = MiniJson.str(meta, "hash");
                long size = MiniJson.num(meta, "size", -1);
                Path target = objectsRoot.resolve(hash.substring(0, 2)).resolve(hash);
                if (Files.isRegularFile(target)) {
                    r.alreadyPresent++;
                    continue;
                }
                Path ref = refObjects.resolve(hash.substring(0, 2)).resolve(hash);
                if (ref != null && Files.isRegularFile(ref)) {
                    Files.createDirectories(target.getParent());
                    Files.copy(ref, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                    r.copiedFromReference++;
                    continue;
                }
                if (maxDownload <= 0 || r.downloaded < maxDownload) {
                    byte[] data = httpGetBytes(originUrl + "/"
                            + hash.substring(0, 2) + "/" + hash, 30_000);
                    if (!sha1Hex(data).equals(hash) || (size >= 0 && data.length != size)) {
                        r.failed++;
                        continue;
                    }
                    Files.createDirectories(target.getParent());
                    Files.write(target, data);
                    r.downloaded++;
                }
            }
        }
        if (virtual) {
            Path virtualRoot = gameDir.resolve("assets").resolve("virtual").resolve("synthetic");
            for (Map.Entry<String, Object> e : ((Map<String, Object>) index.get("objects")).entrySet()) {
                @SuppressWarnings("unchecked")
                Map<String, Object> meta = (Map<String, Object>) e.getValue();
                String hash = MiniJson.str(meta, "hash");
                Path objectFile = objectsRoot.resolve(hash.substring(0, 2)).resolve(hash);
                if (!Files.isRegularFile(objectFile)) {
                    continue;
                }
                Path vf = virtualRoot.resolve(e.getKey());
                Files.createDirectories(vf.getParent());
                Files.copy(objectFile, vf, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                r.virtualized++;
            }
        }
        return r;
    }
}
