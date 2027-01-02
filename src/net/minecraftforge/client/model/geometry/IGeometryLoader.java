package net.minecraftforge.client.model.geometry;

import nexus.runtime.BehaviorProbe;

/**
 * IGeometryLoader —— Forge 1.20.1 几何加载器接口（SA-8.11 / Round 8 手写补齐；取代 v9.1 生成态空接口，
 * 文件不再带 AUTO-GENERATED 标记，StubGenerator 重生成时按手写件保留）。
 *
 * 真实签名核对（语料实现类桥方法，javap -p -v）：
 * <ul>
 * <li>实现 {@code IGeometryLoader<T>} 的 17 个真实类（Mekanism 1.20.1 ×3：EnergyCubeModelLoader / RobitModel$Loader /
 *     TransmitterLoader；IE 1.20.1 ×8；Botania ×2；cofh_core ×3；cc-tweaked）全部带 {@code ACC_BRIDGE|ACC_SYNTHETIC} 的
 *     {@code public net.minecraftforge.client.model.geometry.IUnbakedGeometry read(JsonObject, JsonDeserializationContext)
 *     throws JsonParseException} → 接口唯一抽象方法为
 *     {@code T read(JsonObject, JsonDeserializationContext) throws JsonParseException}，擦除返回
 *     {@code net.minecraftforge.client.model.geometry.IUnbakedGeometry}；泛型形态 {@code IGeometryLoader<T extends IUnbakedGeometry<T>}。</li>
 * <li>真实 Forge 1.20.1 为<b>独立接口</b>（与 NeoForge 侧无继承关系）。本文件原生成态的
 *     {@code extends net.neoforged.neoforge.client.model.geometry.IGeometryLoader} 为推断伪继承，且有害：若保留，本接口唯一的
 *     {@code read} 擦除返回类型将是 NeoForge 侧 IUnbakedGeometry，而 Forge 实现类桥返回 Forge 侧 IUnbakedGeometry
 *     → 以本接口类型调用 read 必 AbstractMethodError。故本轮解除伪继承，在本接口内声明自己的 read。</li>
 * </ul>
 * 泛型上界：src 内 Forge 侧 {@code IUnbakedGeometry} 仍为非泛型接口（非本代理文件），上界暂写 {@code T extends IUnbakedGeometry}
 * ——擦除与真实一致（字节码链接面无差别），见进度文件 REQUESTS。
 *
 * 行为级：{@code read} 以 default 落地——留痕后返回 null（ABSENT 语义；门禁禁 UOE/不抛）。真实 mod 实现类一律覆写本方法。
 */
public interface IGeometryLoader<T extends net.minecraftforge.client.model.geometry.IUnbakedGeometry> {

    default T read(com.google.gson.JsonObject p0, com.google.gson.JsonDeserializationContext p1)
            throws com.google.gson.JsonParseException {
        BehaviorProbe.record("net.minecraftforge.client.model.geometry.IGeometryLoader.read",
                "read(JsonObject,JsonDeserializationContext) -> null (no overriding loader; ABSENT)");
        return null;
    }
}
