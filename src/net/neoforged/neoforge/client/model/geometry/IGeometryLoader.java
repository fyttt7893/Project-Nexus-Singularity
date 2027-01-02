package net.neoforged.neoforge.client.model.geometry;

import nexus.runtime.BehaviorProbe;

/**
 * IGeometryLoader —— NeoForge 1.21.1 几何加载器接口（SA-8.11 / Round 8 手写补齐；取代 v9.1 生成态空接口，
 * 文件不再带 AUTO-GENERATED 标记，StubGenerator 重生成时按手写件保留）。
 *
 * 真实签名核对（语料实现类桥方法，javap -p -v）：
 * <ul>
 * <li>实现 {@code IGeometryLoader<T>} 的 20 个真实类（Mekanism 1.21.1 ×4：DataBasedModelLoader / EnergyCubeModelLoader /
 *     RobitModel$Loader / TransmitterLoader；IE 1.21.1 ×8；refinedstorage ×5；cc-tweaked；sophisticatedbackpacks；moonlight）
 *     全部带 {@code ACC_BRIDGE|ACC_SYNTHETIC} 的
 *     {@code public IUnbakedGeometry read(JsonObject, JsonDeserializationContext) throws JsonParseException}。</li>
 * <li>编译器桥的签名 = 接口方法擦除签名 → 接口唯一抽象方法为
 *     {@code T read(JsonObject, JsonDeserializationContext) throws JsonParseException}，擦除返回
 *     {@code net.neoforged.neoforge.client.model.geometry.IUnbakedGeometry}；泛型形态为
 *     {@code interface IGeometryLoader<T extends IUnbakedGeometry<T>>}（实现类 Signature 如
 *     {@code Lnet/neoforged/.../IGeometryLoader<Lmekanism/client/model/data/DataBasedGeometry;>;}，
 *     DataBasedGeometry implements IUnbakedGeometry&lt;DataBasedGeometry&gt;）。</li>
 * <li>SA-7.2 REQUESTS #5 所述"第二个 {@code default IUnbakedGeometry read(...)}"实为实现类内的编译器桥，非接口成员
 *     （同参不同返回的两个方法不能共存于同一接口，JLS 8.4.2）。</li>
 * <li>语料 205 jar 常量池扫描：没有任何类经 {@code IGeometryLoader} 接口类型 invokeinterface {@code read}
 *     （mod 只实现并把实例交给 {@code ModelEvent$RegisterGeometryLoaders.register}）；内核若以接口类型调用 {@code read}，此前为空接口无法直调。</li>
 * </ul>
 * 泛型上界：src 内 {@code IUnbakedGeometry} 仍为非泛型接口（非本代理文件），故上界暂写 {@code T extends IUnbakedGeometry}
 * ——擦除与真实 {@code T extends IUnbakedGeometry<T>} 完全一致（字节码链接面无差别），见进度文件 REQUESTS。
 *
 * 行为级：{@code read} 以 default 落地——留痕后返回 null（ABSENT 语义；门禁禁 UOE/不抛）。真实 mod 实现类一律覆写本方法，
 * 内核以接口类型调用时经其编译器桥分派到真实几何；仅无覆写的桩实现会走 default 体，得到 null + 留痕而非 AbstractMethodError。
 */
public interface IGeometryLoader<T extends net.neoforged.neoforge.client.model.geometry.IUnbakedGeometry> {

    default T read(com.google.gson.JsonObject p0, com.google.gson.JsonDeserializationContext p1)
            throws com.google.gson.JsonParseException {
        BehaviorProbe.record("net.neoforged.neoforge.client.model.geometry.IGeometryLoader.read",
                "read(JsonObject,JsonDeserializationContext) -> null (no overriding loader; ABSENT)");
        return null;
    }
}
