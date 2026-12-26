package net.minecraft.network.protocol.common.custom;

/**
 * CustomPacketPayload（内核桥接面，最后手段兜底）：1.19.3+ 自定义包载荷。
 *
 * 旧宿主（1.16.5 / 1.18.2）不存在本类——mod（Mekanism/Jade 1.21 系）引用它，
 * 内核桥保证链接期存在（v4 轮真实 NCDFE）。新宿主上宿主类优先解析。
 * TypeTypeId/Type 接口承载（真实记录器语义）。
 */
public interface CustomPacketPayload {

    /** 真实语义：载荷类型（channel id + stream codec 标识）。 */
    interface Type<T extends CustomPacketPayload> {
    }

    interface Provider<B> extends CustomPacketPayload {
    }
}
