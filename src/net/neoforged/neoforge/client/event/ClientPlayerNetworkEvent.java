// SA-8.3（Round 8）手写桩：NeoForge 1.21.1 客户端事件 `net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent`。
// 背景：src 原仅有生成器平铺的 `ClientPlayerNetworkEvent$LoggingIn` / `$Clone`（且未 extends Event），外层类与
// `LoggingOut` 缺失；Mekanism 1.21.1 `ClientTickHandler.onLeaveServer(ClientPlayerNetworkEvent$LoggingOut)` 在
// `NeoForge.EVENT_BUS.register(new ClientTickHandler())` 反射解析方法签名时触发
// `NoClassDefFoundError: ...ClientPlayerNetworkEvent$LoggingOut`（SA-7.3 SMOKE ③ 轮 1）。
// 真实形态（NeoForge 21.1 源码，本机无 NeoForge universal jar 可 javap；以 Mekanism 字节码调用面核对：
//   javap -v Mekanism-1.21.1 `ClientTickHandler`：`onJoinServer(LoggingIn)` → `LoggingIn.getConnection()`，
//   `onLeaveServer(LoggingOut)` 无成员调用）：
//   public abstract class ClientPlayerNetworkEvent extends Event { Player player; Connection connection;
//     ClientPlayerNetworkEvent(Player, Connection); Connection getConnection(); Player getPlayer();
//     static class LoggingIn / LoggingOut extends ClientPlayerNetworkEvent; static class Clone extends PlayerEvent }
// 本文件只声明外层 + `LoggingOut` 嵌套：`LoggingIn` / `Clone` 已有平铺源文件（非本代理文件，若在此再声明嵌套会与之
// 重名导致全树编译 duplicate class），合并请求见 progress/round_8_agent_3.md REQUESTS。
package net.neoforged.neoforge.client.event;

import nexus.runtime.BehaviorProbe;

public abstract class ClientPlayerNetworkEvent extends net.neoforged.bus.api.Event {

    private final net.minecraft.world.entity.player.Player player;
    private final net.minecraft.network.Connection connection;

    public ClientPlayerNetworkEvent(net.minecraft.world.entity.player.Player player, net.minecraft.network.Connection connection) {
        BehaviorProbe.record("net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent.<init>", "<init>(net.minecraft.world.entity.player.Player,net.minecraft.network.Connection)");
        this.player = player;
        this.connection = connection;
    }

    public net.minecraft.network.Connection getConnection() {
        BehaviorProbe.record("net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent.getConnection", "getConnection()");
        return this.connection;
    }

    public net.minecraft.world.entity.player.Player getPlayer() {
        BehaviorProbe.record("net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent.getPlayer", "getPlayer()");
        return this.player;
    }

    /** 客户端玩家离开服务器（断开连接）时触发；不可取消。 */
    public static class LoggingOut extends ClientPlayerNetworkEvent {

        public LoggingOut(net.minecraft.world.entity.player.Player player, net.minecraft.network.Connection connection) {
            super(player, connection);
            BehaviorProbe.record("net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent$LoggingOut.<init>", "<init>(net.minecraft.world.entity.player.Player,net.minecraft.network.Connection)");
        }
    }
}
