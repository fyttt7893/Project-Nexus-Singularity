package nexus.net;

import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * F10: Status Response 伪装核心（ViaVersion 式状态阶段重写）。
 *
 * 语义：把宿主真实 Status Response JSON 中的
 *   version.name     —— 改写为客户端期望的版本名（如 "1.16.5"）
 *   version.protocol —— 改写为客户端期望的协议号（如 753）
 * 其余字段（players/description/favicon/modinfo/enforcesSecureInfo...）
 * 全部原样保留——透明伪装：客户端看到与自身期望一致的版本声明，
 * MOTD/玩家数/图标是服务端真实数据，绝无伪造面。
 *
 * 该类是纯函数式内核：解析 -> 改写 -> 序列化。网络/帧级工作在
 * {@link ProtocolSpoofingHandler}。
 */
public final class StatusResponseRewriter {

    private StatusResponseRewriter() {
    }

    /**
     * 伪装改写。
     *
     * @param statusJson       宿主真实 status JSON
     * @param clientVersionName 客户端期望的版本名（如 "1.16.5"）
     * @param clientProtocol   客户端期望的协议号（如 753）
     * @return 改写后的 JSON 文本；解析失败时原样返回（降级为透传，绝不空响应）
     */
    public static String spoof(String statusJson, String clientVersionName, int clientProtocol) {
        try {
            Object parsed = MiniJson.parse(statusJson);
            if (!(parsed instanceof Map)) {
                return statusJson;
            }
            @SuppressWarnings("unchecked")
            Map<String, Object> root = (Map<String, Object>) parsed;
            Map<String, Object> version = MiniJson.obj(root, "version");
            if (version == null) {
                // 无 version 节的异常响应：不动（真实诊断优于伪造结构）
                return statusJson;
            }
            version.put("name", clientVersionName);
            version.put("protocol", (long) clientProtocol);
            return MiniJson.write(root);
        } catch (Throwable t) {
            return statusJson;
        }
    }

    /** 从 status JSON 提取真实协议号（诊断/验收对账用；失败返回 -1）。 */
    public static long realProtocol(String statusJson) {
        try {
            Object parsed = MiniJson.parse(statusJson);
            if (parsed instanceof Map) {
                @SuppressWarnings("unchecked")
                Map<String, Object> root = (Map<String, Object>) parsed;
                Map<String, Object> version = MiniJson.obj(root, "version");
                if (version != null) {
                    return MiniJson.num(version, "protocol", -1);
                }
            }
        } catch (Throwable ignored) {
            // 解析失败按 -1
        }
        return -1;
    }

    /** 从 status JSON 提取真实版本名（对账用）。 */
    public static String realVersionName(String statusJson) {
        try {
            Object parsed = MiniJson.parse(statusJson);
            if (parsed instanceof Map) {
                @SuppressWarnings("unchecked")
                Map<String, Object> root = (Map<String, Object>) parsed;
                Map<String, Object> version = MiniJson.obj(root, "version");
                if (version != null) {
                    return MiniJson.str(version, "name");
                }
            }
        } catch (Throwable ignored) {
            // 解析失败按 null
        }
        return null;
    }

    /** 单元/验收自检：round-trip（spoof 后再解析校验字段）。 */
    public static boolean selfCheck() {
        String sample = "{\"version\":{\"name\":\"1.21.1\",\"protocol\":767},"
                + "\"players\":{\"max\":5,\"online\":0},"
                + "\"description\":{\"text\":\"real motd\"},"
                + "\"favicon\":\"data:image/png;base64,AAAA\"}";
        String out = spoof(sample, "1.16.5", 753);
        Object parsed = MiniJson.parse(out);
        @SuppressWarnings("unchecked")
        Map<String, Object> root = (Map<String, Object>) parsed;
        Map<String, Object> version = MiniJson.obj(root, "version");
        boolean nameOk = "1.16.5".equals(MiniJson.str(version, "name"));
        boolean protoOk = MiniJson.num(version, "protocol", -1) == 753;
        boolean motdOk = MiniJson.obj(root, "description") != null
                && "real motd".equals(MiniJson.str(MiniJson.obj(root, "description"), "text"));
        boolean playersOk = MiniJson.obj(root, "players") != null;
        return nameOk && protoOk && motdOk && playersOk;
    }

    /** 验收 main：`java -cp ... nexus.net.StatusResponseRewriter`。 */
    public static void main(String[] args) {
        System.out.println("StatusResponseRewriter selfCheck: " + (selfCheck() ? "PASS" : "FAIL"));
        System.exit(selfCheck() ? 0 : 1);
    }

    /** UTF-8 便捷（帧编解码用）。 */
    static byte[] utf8(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }
}
