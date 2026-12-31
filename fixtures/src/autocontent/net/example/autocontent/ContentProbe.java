package net.example.autocontent;

import nexus.api.NexusContext;
import nexus.api.NexusMod;

/**
 * F1 自动补全场景探针（真实驱动 ContentInjector 管线）：
 *  1. 首次探测：宿主（如 1.18.2）注册表中无 minecraft:cherry_log ->
 *     抛出 "missing content: cherry_log"（真实失败，触发内核注入）
 *  2. 内核 ContentInjector：donor 内容库（如 1.20.4 宿主 jar）资源移植
 *     + 宿主注册表注入
 *  3. 二次探测：键存在 -> PASS（[AUTO-CONTENT-INJECTED] 标记的 verdict）
 *
 * 编译依赖 nexus.api（内核编译产物，build.sh 步骤 3.5 提供）。
 */
public final class ContentProbe implements NexusMod {

    @Override
    public String onNexusLoad(NexusContext context) {
        return verify();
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
