// SA-6.11（Round 6）：NeoForge 1.21.1 客户端 Mod 总线事件 RegisterGuiLayersEvent 行为级补齐。
// 背景：源树此前缺失该类，Mekanism ClientRegistration 的 @EventBusSubscriber 静态注册在
//       Class.getDeclaredMethods0 解析 registerOverlays(RegisterGuiLayersEvent) 签名时 CNFE
//       （SA-5.14 REQUESTS #1；本代理 baseline 实测同因）。
// 真实形态：public class RegisterGuiLayersEvent extends Event implements IModBusEvent，
//       注册面 registerAboveAll / registerAbove(other,id,layer) / registerBelow(other,id,layer) / registerBelowAll
//       （真实 NeoForge 无 registerGuiLayer 方法；语料 javap 全量核对见 progress/round_6_agent_11.md）。
// 语料引用面（data/component_pool + data/components + data/external 全 jar javap 扫描）：
//       registerBelowAll(ResourceLocation, LayeredDraw$Layer)（Mekanism 1.21.1）、
//       registerAbove(ResourceLocation, ResourceLocation, LayeredDraw$Layer)（Mekanism / FarmersDelight /
//       AppleSkin / Create / Supplementaries）、registerBelow(ResourceLocation, ResourceLocation, LayeredDraw$Layer)
//       （FarmersDelight / ImmersiveEngineering / AppleSkin / Supplementaries）；无字段引用、无子类化。
package net.neoforged.neoforge.client.event;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import net.minecraft.client.gui.LayeredDraw$Layer;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.Event;
import net.neoforged.fml.event.IModBusEvent;
import nexus.runtime.BehaviorProbe;

/**
 * 客户端 HUD 图层注册事件（Mod 总线，{@link IModBusEvent}）。
 *
 * <p>行为级语义（镜像 NeoForge GuiLayerManager 的消费模型）：
 * <ul>
 *   <li>图层以 {@link ResourceLocation} id 唯一标识，重复 id 抛 {@link IllegalArgumentException}；</li>
 *   <li>{@code registerAboveAll / registerBelowAll} 相对"全部"宿主图层置顶 / 置底；</li>
 *   <li>{@code registerAbove(other,id,layer)} / {@code registerBelow(other,id,layer)} 紧贴锚点图层
 *       {@code other} 之上 / 之下；{@code other} 必须是宿主（原版）图层或更早注册的图层，否则抛
 *       {@link IllegalArgumentException}（本桩在注册期即拒绝未知锚点，避免排序期才失败；语料无依赖
 *       "先注册后锚点"的用法）；</li>
 *   <li>同一锚点多次注册：后注册者更贴近锚点（above 插在 other 之后、below 插在 other 之前）；</li>
 *   <li>{@link #resolveLayerOrder()} 给出最终绘制序（由低到高）：belowAll（注册序）→ 宿主图层（构造序，
 *       含相对锚点插入）→ aboveAll（注册序）。</li>
 * </ul>
 * 每个注册调用均经 {@link BehaviorProbe#record} 留痕（mod 调用事实不丢失）。
 */
public class RegisterGuiLayersEvent extends Event implements IModBusEvent {

    private static final String API = "net.neoforged.neoforge.client.event.RegisterGuiLayersEvent";

    /** 已注册图层：id -> 图层（LinkedHashMap 保持注册序）。 */
    private final Map<ResourceLocation, LayeredDraw$Layer> layers = new LinkedHashMap<>();
    /** 相对锚点：id -> 锚点（other == null 表示相对"全部"宿主图层）；LinkedHashMap 保持注册序。 */
    private final Map<ResourceLocation, Anchor> anchors = new LinkedHashMap<>();
    /** 宿主（原版）图层 id 与绘制序（构造入参，去重保序）。 */
    private final List<ResourceLocation> vanillaLayers = new ArrayList<>();

    /** 内核侧投递用：无宿主图层信息的空事件。 */
    public RegisterGuiLayersEvent() {
        this(Collections.emptyList());
    }

    /**
     * 真实 FML 形态：携带宿主（原版）HUD 图层的 id 与绘制序，作为 registerAbove / registerBelow 的合法锚点集。
     *
     * @param vanillaLayers 宿主图层 id（绘制序，由低到高）；null 视为空
     */
    public RegisterGuiLayersEvent(List<ResourceLocation> vanillaLayers) {
        if (vanillaLayers != null) {
            for (ResourceLocation id : vanillaLayers) {
                if (id != null && !this.vanillaLayers.contains(id)) {
                    this.vanillaLayers.add(id);
                }
            }
        }
        BehaviorProbe.record(API + ".RegisterGuiLayersEvent",
                "RegisterGuiLayersEvent(vanillaLayers=" + this.vanillaLayers.size() + ")");
    }

    // ------------------------------------------------------------------ 注册面（真实 NeoForge API）

    /** 把图层置于全部宿主图层之上（最顶层）。 */
    public void registerAboveAll(ResourceLocation id, LayeredDraw$Layer layer) {
        add(id, layer, null, false, "registerAboveAll");
    }

    /** 把图层 {@code id} 紧贴锚点图层 {@code other} 之上绘制。 */
    public void registerAbove(ResourceLocation other, ResourceLocation id, LayeredDraw$Layer layer) {
        add(id, layer, Objects.requireNonNull(other, "other"), false, "registerAbove");
    }

    /** 把图层 {@code id} 紧贴锚点图层 {@code other} 之下绘制。 */
    public void registerBelow(ResourceLocation other, ResourceLocation id, LayeredDraw$Layer layer) {
        add(id, layer, Objects.requireNonNull(other, "other"), true, "registerBelow");
    }

    /** 把图层置于全部宿主图层之下（最底层）。 */
    public void registerBelowAll(ResourceLocation id, LayeredDraw$Layer layer) {
        add(id, layer, null, true, "registerBelowAll");
    }

    private void add(ResourceLocation id, LayeredDraw$Layer layer, ResourceLocation other, boolean below, String api) {
        BehaviorProbe.record(API + "." + api, api + "(other=" + other + ", id=" + id + ", below=" + below
                + ", layer=" + (layer == null ? null : layer.getClass().getName()) + ")");
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(layer, "layer");
        if (layers.containsKey(id) || vanillaLayers.contains(id)) {
            throw new IllegalArgumentException("Attempted to register a GUI layer with duplicate id: " + id);
        }
        if (other != null) {
            if (other.equals(id)) {
                throw new IllegalArgumentException("Cannot register GUI layer " + id + " relative to itself");
            }
            if (!vanillaLayers.contains(other) && !layers.containsKey(other)) {
                throw new IllegalArgumentException(
                        "Cannot register GUI layer " + id + " relative to unknown layer " + other);
            }
        }
        layers.put(id, layer);
        anchors.put(id, new Anchor(other, below));
    }

    // ------------------------------------------------------------------ 读取面（内核 GuiLayerManager 消费语义）

    /** 已注册图层只读视图（注册序）：id -> 图层。 */
    public Map<ResourceLocation, LayeredDraw$Layer> getLayers() {
        return Collections.unmodifiableMap(layers);
    }

    /** 是否已注册该 id 的图层。 */
    public boolean hasLayer(ResourceLocation id) {
        return layers.containsKey(id);
    }

    /** 宿主（原版）图层 id 只读视图（绘制序，由低到高）。 */
    public List<ResourceLocation> getVanillaLayers() {
        return Collections.unmodifiableList(vanillaLayers);
    }

    /** 是否为宿主（原版）图层 id。 */
    public boolean isVanillaLayer(ResourceLocation id) {
        return vanillaLayers.contains(id);
    }

    /** 锚点查询；未注册返回 null。 */
    public Anchor getAnchor(ResourceLocation id) {
        return anchors.get(id);
    }

    /**
     * 最终绘制序（由低到高）：belowAll（注册序）→ 宿主图层（构造序，相对锚点按注册序插入：
     * below 插在锚点之前、above 插在锚点之后）→ aboveAll（注册序）。
     * 注册面已保证锚点只能是宿主图层或更早注册的图层，因此单遍注册序即可稳定求解，无环。
     */
    public List<ResourceLocation> resolveLayerOrder() {
        List<ResourceLocation> order = new ArrayList<>(vanillaLayers);
        int belowBoundary = 0;
        for (Map.Entry<ResourceLocation, Anchor> e : anchors.entrySet()) {
            ResourceLocation id = e.getKey();
            Anchor a = e.getValue();
            if (a.other == null) {
                if (a.below) {
                    order.add(belowBoundary, id);
                    belowBoundary++;
                } else {
                    order.add(id);
                }
            } else {
                int idx = order.indexOf(a.other);
                if (idx < 0) {
                    // 不可达：注册面拒绝未知锚点；防御性兜底为追加（不吞错）。
                    throw new IllegalStateException("GUI layer anchor missing during ordering: " + a.other);
                }
                order.add(a.below ? idx : idx + 1, id);
            }
        }
        return order;
    }

    /** 图层锚点：other 为 null 表示相对"全部"宿主图层；below=true 表示绘制在锚点之下。 */
    public static final class Anchor {
        private final ResourceLocation other;
        private final boolean below;

        Anchor(ResourceLocation other, boolean below) {
            this.other = other;
            this.below = below;
        }

        /** 锚点图层 id；null = 全部宿主图层（aboveAll / belowAll）。 */
        public ResourceLocation getOther() {
            return other;
        }

        /** 是否绘制在锚点（或全部宿主图层）之下。 */
        public boolean isBelow() {
            return below;
        }

        /** 是否相对"全部"宿主图层（registerAboveAll / registerBelowAll）。 */
        public boolean isRelativeAll() {
            return other == null;
        }

        @Override
        public String toString() {
            return "Anchor[other=" + other + ", below=" + below + "]";
        }
    }
}
