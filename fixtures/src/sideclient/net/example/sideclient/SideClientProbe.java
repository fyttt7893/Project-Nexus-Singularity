package net.example.sideclient;

import nexus.api.NexusContext;
import nexus.api.NexusMod;

/**
 * F7 双端加载探针：同一 jar 在服务端 harness（SERVER env：client 入口被跳过）
 * 与客户端 harness（CLIENT env：client 入口被选中执行）各跑一次。
 *
 * client 入口的真实验证：客户端 jar（真实 Mojang client.jar，经 extras 上类路径）
 * 的入口类 net.minecraft.client.main.Main 可解析（launcher mainClass 不可混淆，
 * 真实存在性证据）。
 */
public final class SideClientProbe implements NexusMod {

    @Override
    public String onNexusLoad(NexusContext context) {
        return verify();
    }

    public static String verify() {
        StringBuilder sb = new StringBuilder();
        sb.append("side=").append(System.getProperty("nexus.side", "(unset)"));
        try {
            // 不做静态初始化的解析探测（client.jar 缺 launcher 侧依赖库，
            // 强行初始化会 NCDFE——链接级存在性证据足够，如实记录）
            Class<?> main = Class.forName("net.minecraft.client.main.Main",
                    false, SideClientProbe.class.getClassLoader());
            sb.append(" clientMainClass=").append(main.getName())
                    .append('@').append(main.getProtectionDomain().getCodeSource()
                            .getLocation().toExternalForm());
        } catch (Throwable t) {
            sb.append(" clientMainClass=UNRESOLVABLE(")
                    .append(t.getClass().getSimpleName()).append(')');
        }
        return sb.toString();
    }
}
