package net.minecraftforge.fml.network;

import nexus.runtime.BehaviorProbe;

/**
 * Forge NetworkEvent$Context（V9.1 行为级）。
 *
 * 历史空壳：enqueueWork 返回 null（模组随后 thenAccept 直接 NPE 瞬崩）、
 * getSender 返回 null 且无留痕。行为化（全链 no-throw）：
 *  - enqueueWork：真实执行（行为层无网络事件循环，同步内联立即执行是最诚实
 *    的语义），用户 Runnable 抛出仅留痕不反噬；返回已完成的
 *    CompletableFuture（工作已做完——真实语义，非乱编）；
 *  - getSender：留痕后返回 null（ABSENT：无网络上下文即无发送者，与真实
 *    API 的"无值"语义一致——不反射编造假玩家）。
 */
public class NetworkEvent$Context {

    public java.util.concurrent.CompletableFuture enqueueWork(java.lang.Runnable p0) {
        BehaviorProbe.record("net.minecraftforge.fml.network.NetworkEvent$Context.enqueueWork",
                "(Ljava/lang/Runnable;)Ljava/util/concurrent/CompletableFuture;");
        try {
            if (p0 != null) {
                p0.run(); // 行为级：真实执行（同步内联）
            }
        } catch (Throwable t) {
            BehaviorProbe.record("net.minecraftforge.fml.network.NetworkEvent$Context.enqueueWork",
                    "runnable failed: " + t.getClass().getSimpleName());
        }
        return java.util.concurrent.CompletableFuture.completedFuture(null);
    }

    public net.minecraft.entity.player.ServerPlayerEntity getSender() {
        BehaviorProbe.record("net.minecraftforge.fml.network.NetworkEvent$Context.getSender",
                "()Lnet/minecraft/entity/player/ServerPlayerEntity; :: absent (no network context)");
        return null;
    }
}
