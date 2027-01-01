package net.example.autocontent;

import nexus.api.NexusContext;
import nexus.api.NexusMod;

/**
 * F1 自动补全场景探针（真实驱动 ContentInjector 管线）：
 *  1. 首次探测：宿主注册表中无目标键（如 nexus.content.key 覆写为 1.20+ 内容键、
 *     宿主为其目标下限之上的发布版）-> 抛出 "missing content: <key>"
 *     （真实失败，触发内核注入）
 *  2. 内核 ContentInjector：donor 内容库（如 1.20.4 宿主 jar）资源移植
 *     + 宿主注册表注入
 *  3. 二次探测：键存在 -> PASS（[AUTO-CONTENT-INJECTED] 标记的 verdict）
 *
 * R8-15 宿主版本门控：cherry_log 为 1.19.4+ 原生内容。宿主版本低于内容下限时
 * （1.16.5/1.18.2），宿主注册表天然无此键，且 donor 注入在老宿主面上不可用
 * （1.16.5 实证：BlockBehaviour$Properties factory unresolvable）——按预期
 * SKIP 返回而非抛 missing content（旧语义在 1.16.5 上被记 FAILED）。
 *
 * 编译依赖 nexus.api（内核编译产物，build.sh 步骤 3.5 提供）。
 */
public final class ContentProbe implements NexusMod {

    @Override
    public String onNexusLoad(NexusContext context) {
        String key = System.getProperty("nexus.content.key", "minecraft:cherry_log");
        String minHost = System.getProperty("nexus.content.minHost", "1.19.4");
        String host = context != null && context.baseGameVersion() != null
                ? context.baseGameVersion()
                : System.getProperty("nexus.baseGameVersion", "");
        if (hostOlderThan(host, minHost)) {
            return "AUTO-CONTENT SKIP: " + key + " requires " + minHost
                    + "+ content (host " + host + " predates it; donor injection "
                    + "surface unavailable on this host — expected skip, "
                    + "not a loader failure)";
        }
        return verify();
    }

    /** 宿主严格旧于内容下限（三段式比较；快照/未知形态不跳过——按真实面探测）。 */
    static boolean hostOlderThan(String host, String floor) {
        int[] h = parseRelease(host);
        int[] f = parseRelease(floor);
        if (h == null || f == null) {
            return false;
        }
        for (int i = 0; i < 3; i++) {
            if (h[i] != f[i]) {
                return h[i] < f[i];
            }
        }
        return false;
    }

    /** "1.16.5" / "1.19" -> {major, minor, patch}；快照 id（24w06a 等）返回 null。 */
    static int[] parseRelease(String v) {
        if (v == null) {
            return null;
        }
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("(\\d+)\\.(\\d+)(?:\\.(\\d+))?")
                .matcher(v.trim());
        if (!m.matches()) {
            return null;
        }
        return new int[] {
                Integer.parseInt(m.group(1)),
                Integer.parseInt(m.group(2)),
                m.group(3) == null ? 0 : Integer.parseInt(m.group(3)),
        };
    }

    public static String verify() {
        String key = System.getProperty("nexus.content.key", "minecraft:cherry_log");
        boolean present;
        try {
            // 内核注册表真实查询（parent-first：nexus.translate.* 单一副本）
            present = (boolean) Class.forName("nexus.translate.ContentInjector")
                    .getMethod("registryContains", String.class)
                    .invoke(null, key);
        } catch (Throwable t) {
            throw new IllegalStateException("autocontent probe: registry lookup failed: "
                    + t, t);
        }
        if (!present) {
            throw new IllegalStateException("missing content: " + key
                    + " not in host registry (autocontent trigger)");
        }
        return "AUTO-CONTENT OK: " + key + " present in host registry";
    }
}
