package net.minecraft.network.protocol.common.custom;
import nexus.runtime.BehaviorProbe;

/**
 * CustomPacketPayload（内核桥接面，最后手段兜底）：1.19.3+ 自定义包载荷。
 *
 * 旧宿主（1.16.5 / 1.18.2）不存在本类——mod（Mekanism/Jade 1.21 系）引用它，
 * 内核桥保证链接期存在（v4 轮真实 NCDFE）。新宿主上宿主类优先解析。
 * TypeTypeId/Type 接口承载（真实记录器语义）。
 *
 * SA-7.1（Round 7）形态修正 #5（SA-6.15 诊断清单 #5）：真实 1.21.1 嵌套类型是 record 而非 interface
 * （javap aaj$b：`public final record CustomPacketPayload$Type<T extends CustomPacketPayload>(ResourceLocation id) extends Record`）。
 * Jade 5 个 packet 类 `<clinit>` 执行 `new CustomPacketPayload.Type<>(ResourceLocation)` → 对 interface 实例化抛 InstantiationError。
 * 修正：`record Type<T extends CustomPacketPayload>(ResourceLocation id)`；补真实抽象面 `type()` 为 default
 * （桩树 DiscardedPayload 未实现该抽象方法，抽象化见 REQUESTS）。
 */
public interface CustomPacketPayload {

    /** 真实 aaj.a()：`Type<? extends CustomPacketPayload> type()`。桩 DiscardedPayload 未实现 → 暂为 default。 */
    default Type<? extends CustomPacketPayload> type() {
        BehaviorProbe.record("net.minecraft.network.protocol.common.custom.CustomPacketPayload.type", "type()");
        return null;
    }

    /** 真实语义：载荷类型（channel id + stream codec 标识）。 */
    record Type<T extends CustomPacketPayload>(net.minecraft.resources.ResourceLocation id) {
    }

    interface Provider<B> extends CustomPacketPayload {
    }
}
