package net.minecraftforge.network;

import nexus.runtime.BehaviorProbe;

/**
 * R3-8 SA-3.8：NCDFE 缺口 #1 补桩（component_pool 全量常量池扫描：12 mod jar、233 处引用）。
 *
 * <p>Forge 网络事件宿主类。嵌套桩 {@code NetworkEvent$Context / $ClientCustomPayloadEvent /
 * $ServerCustomPayloadEvent}（v9.1 StubGenerator 生成）早已存在，但宿主缺失：
 * mod 侧对嵌套类 {@code NetworkEvent$X} 的常量池解析与 InnerClasses 外层项
 * 均要求宿主可装载——真实语料（Botania/Mekanism/create/balm/IE/Jade/jei 等
 * 12 个 Forge mod）直接 NCDFE。</p>
 *
 * <p>行为级语义：真实 Forge 1.16-1.20.1 中 {@code NetworkEvent extends Event}；
 * 宿主本身无被调成员（成员扫描：全部落在 $Context 的 enqueueWork/getSender 与
 * $CustomPayloadEvent 的 getPayload/getSource——已有桩覆盖），故本类仅提供
 * 真实继承关系 + 构造行为探针。</p>
 */
public class NetworkEvent extends net.minecraftforge.eventbus.api.Event {

    public NetworkEvent() {
        BehaviorProbe.record("net.minecraftforge.network.NetworkEvent.<init>", "ctor()");
    }
}
