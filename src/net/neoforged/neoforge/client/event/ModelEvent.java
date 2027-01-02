// SA-7.2（Round 7）：NeoForge 1.21.1 客户端 Mod 总线事件 ModelEvent 行为级补齐（含嵌套 RegisterGeometryLoaders）。
// 背景：源树此前只有平铺件 ModelEvent$BakingCompleted / $ModifyBakingResult / $RegisterAdditional（无外层类、
//       无继承链、无 RegisterGeometryLoaders），Mekanism ClientRegistration 的 @EventBusSubscriber 静态注册在
//       Class.getDeclaredMethods0 解析 registerModelLoaders(ModelEvent$RegisterGeometryLoaders) 签名时 CNFE
//       （SA-6.11 REQUESTS #1；本代理 baseline 实测同因）。平铺件与嵌套类二进制名相同、无法共存，
//       故由本文件的嵌套类取代（原 3 份平铺件备份于 /home/z/sa7_2_scan/superseded/neoforge/）。
// 真实形态：public abstract class ModelEvent extends Event implements IModBusEvent，四个 public static 嵌套事件。
// 语料引用面（data/component_pool + data/components + data/external + data/heavy_pool 全 jar 字节码扫描 + javap 核对）：
//   $RegisterGeometryLoaders.register(ResourceLocation, IGeometryLoader)  ← Mekanism / IE / Zeta / cc-tweaked /
//       moonlight / refinedstorage / sophisticatedbackpacks（1.21.1 全部为 ResourceLocation 形态；
//       **真实 1.21.1 不存在 UnbakedGeometryLoader 参数形态**，该形态属 1.21.2+ 原版接口，语料零引用）；
//   $RegisterAdditional.register(ModelResourceLocation)                   ← Mekanism / IE / Zeta / AE2 / balm / cc / moonlight / pipez；
//   $BakingCompleted.<init>(ModelManager, Map, ModelBakery) + getModelBakery / getModelManager / getModels ← modernfix / Mekanism / Zeta / balm；
//   $ModifyBakingResult.<init>(Map, Function, ModelBakery) + getModels / getModelBakery / getTextureGetter ← modernfix / Mekanism / Zeta / balm / Create。
package net.neoforged.neoforge.client.event;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;

import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelBakery;
import net.minecraft.client.resources.model.ModelManager;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.Event;
import net.neoforged.neoforge.client.model.geometry.IGeometryLoader;
import net.neoforged.fml.event.IModBusEvent;
import nexus.runtime.BehaviorProbe;

/**
 * 客户端模型管线事件基类（Mod 总线，{@link IModBusEvent}）。
 *
 * <p>四个嵌套事件均为行为级实现：携带内核投递的真实注册表 / 模型表（活表），mod 字节码的每次
 * {@code register} / {@code getModels().put(...)} 都落到同一张表上；每个公开方法均经
 * {@link BehaviorProbe#record} 留痕（mod 调用事实不丢失）。
 */
public abstract class ModelEvent extends Event implements IModBusEvent {

    private static final String API = "net.neoforged.neoforge.client.event.ModelEvent";

    /**
     * 模型烘焙完成事件。真实构造 {@code (ModelManager, Map<ResourceLocation, BakedModel>, ModelBakery)}
     * （modernfix 1.21.1 字节码核对）；{@link #getModels()} 返回烘焙结果活表。
     */
    public static class BakingCompleted extends ModelEvent {
        private final ModelManager modelManager;
        private final Map<ResourceLocation, BakedModel> models;
        private final ModelBakery modelBakery;

        /** 内核侧投递用：空模型表的完成事件（bakery / manager 由内核随后投递的真实形态构造替代）。 */
        public BakingCompleted() {
            this(null, new LinkedHashMap<>(), null);
        }

        /** 真实 NeoForge 形态：携带模型管理器、烘焙结果表与烘焙上下文。 */
        public BakingCompleted(ModelManager modelManager, Map<ResourceLocation, BakedModel> models, ModelBakery modelBakery) {
            this.modelManager = modelManager;
            this.models = models == null ? new LinkedHashMap<>() : models;
            this.modelBakery = modelBakery;
            BehaviorProbe.record(API + "$BakingCompleted.<init>",
                    "BakingCompleted(modelManager=" + (modelManager == null ? null : modelManager.getClass().getName())
                            + ", models=" + this.models.size() + ", bakery=" + (modelBakery == null ? null : modelBakery.getClass().getName()) + ")");
        }

        public ModelBakery getModelBakery() {
            BehaviorProbe.record(API + "$BakingCompleted.getModelBakery", "getModelBakery()");
            return modelBakery;
        }

        public ModelManager getModelManager() {
            BehaviorProbe.record(API + "$BakingCompleted.getModelManager", "getModelManager()");
            return modelManager;
        }

        /** 烘焙结果表（活表，与构造入参同一对象；内核投递时可直接观测）。 */
        public Map<ResourceLocation, BakedModel> getModels() {
            BehaviorProbe.record(API + "$BakingCompleted.getModels", "getModels() -> " + models.size());
            return models;
        }
    }

    /**
     * 烘焙结果修改事件。真实构造 {@code (Map<ResourceLocation, BakedModel>, Function<ResourceLocation, BakedModel>, ModelBakery)}
     * （modernfix 1.21.1 字节码核对）；{@link #getModels()} 必须返回**可写**活表——Mekanism / Create / balm 等在处理器内
     * {@code event.getModels().put(location, model)} 替换烘焙结果。
     */
    public static class ModifyBakingResult extends ModelEvent {
        private final Map<ResourceLocation, BakedModel> models;
        private final Function<ResourceLocation, BakedModel> textureGetter;
        private final ModelBakery modelBakery;

        /** 内核侧投递用：空可写模型表。 */
        public ModifyBakingResult() {
            this(new LinkedHashMap<>(), null, null);
        }

        /** 真实 NeoForge 形态：携带可写模型表、模型查找函数与烘焙上下文。 */
        public ModifyBakingResult(Map<ResourceLocation, BakedModel> models, Function<ResourceLocation, BakedModel> textureGetter, ModelBakery modelBakery) {
            this.models = models == null ? new LinkedHashMap<>() : models;
            this.textureGetter = textureGetter;
            this.modelBakery = modelBakery;
            BehaviorProbe.record(API + "$ModifyBakingResult.<init>",
                    "ModifyBakingResult(models=" + this.models.size() + ", textureGetter=" + (textureGetter != null)
                            + ", bakery=" + (modelBakery == null ? null : modelBakery.getClass().getName()) + ")");
        }

        /** 可写模型表（与构造入参同一对象）：处理器内的 put / replace 直接作用于内核烘焙结果。 */
        public Map<ResourceLocation, BakedModel> getModels() {
            BehaviorProbe.record(API + "$ModifyBakingResult.getModels", "getModels() -> " + models.size());
            return models;
        }

        /** 模型查找函数（modernfix 经此取模型）；内核未提供时为 null。 */
        public Function<ResourceLocation, BakedModel> getTextureGetter() {
            BehaviorProbe.record(API + "$ModifyBakingResult.getTextureGetter", "getTextureGetter()");
            return textureGetter;
        }

        public ModelBakery getModelBakery() {
            BehaviorProbe.record(API + "$ModifyBakingResult.getModelBakery", "getModelBakery()");
            return modelBakery;
        }
    }

    /**
     * 自定义几何加载器注册事件。
     *
     * <p>真实 NeoForge 1.21.1 注册面 {@code register(ResourceLocation, IGeometryLoader)}（Mekanism 1.21.1
     * {@code registerModelLoaders} 4 次调用、IE 8 次、Zeta / cc-tweaked / moonlight / refinedstorage /
     * sophisticatedbackpacks 逐条 javap 核对，全部为 ResourceLocation 形态）。注册表为活表（{@code id -> loader}，
     * 注册序）；同 id 重复注册与真实行为一致：后者覆盖（留痕记录覆盖事实）。
     */
    public static class RegisterGeometryLoaders extends ModelEvent {
        private final Map<ResourceLocation, IGeometryLoader> loaders;

        /** 内核侧投递用：空注册表。 */
        public RegisterGeometryLoaders() {
            this(new LinkedHashMap<>());
        }

        /** 真实 NeoForge 形态：携带 BlockModel 几何加载器表（与内核共享同一张表）。 */
        public RegisterGeometryLoaders(Map<ResourceLocation, IGeometryLoader> loaders) {
            this.loaders = Objects.requireNonNull(loaders, "loaders");
            BehaviorProbe.record(API + "$RegisterGeometryLoaders.<init>", "RegisterGeometryLoaders(loaders=" + loaders.size() + ")");
        }

        /** 注册几何加载器：模型 JSON 中 {@code "loader": "<id>"} 即路由到该加载器。 */
        public void register(ResourceLocation id, IGeometryLoader loader) {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(loader, "loader");
            IGeometryLoader previous = loaders.put(id, loader);
            BehaviorProbe.record(API + "$RegisterGeometryLoaders.register",
                    "register(id=" + id + ", loader=" + loader.getClass().getName() + (previous != null ? ", replaced=" + previous.getClass().getName() : "") + ")");
        }

        /** 已注册几何加载器只读视图（注册序）：id -> loader。 */
        public Map<ResourceLocation, IGeometryLoader> getGeometryLoaders() {
            return Collections.unmodifiableMap(loaders);
        }

        /** 是否已注册该 id 的几何加载器。 */
        public boolean hasLoader(ResourceLocation id) {
            return loaders.containsKey(id);
        }

        /** 按 id 查询几何加载器；未注册返回 null。 */
        public IGeometryLoader getLoader(ResourceLocation id) {
            return loaders.get(id);
        }
    }

    /**
     * 额外模型注册事件（告诉模型烘焙器除方块 / 物品状态模型外还需加载的模型，如 Mekanism 的自定义模型）。
     * 真实 NeoForge 1.21.1 注册面 {@code register(ModelResourceLocation)}。
     */
    public static class RegisterAdditional extends ModelEvent {
        private final Consumer<ModelResourceLocation> register;
        private final Set<ModelResourceLocation> registered = new LinkedHashSet<>();

        /** 内核侧投递用：仅记录注册事实（无内核消费者）。 */
        public RegisterAdditional() {
            this(null);
        }

        /** 真实 NeoForge 形态：携带模型烘焙器的注册回调（回调先于记录执行，与真实 {@code register.accept(id)} 一致）。 */
        public RegisterAdditional(Consumer<ModelResourceLocation> register) {
            this.register = register;
            BehaviorProbe.record(API + "$RegisterAdditional.<init>", "RegisterAdditional(register=" + (register != null) + ")");
        }

        /** 声明一个需要烘焙的额外模型。 */
        public void register(ModelResourceLocation id) {
            Objects.requireNonNull(id, "id");
            BehaviorProbe.record(API + "$RegisterAdditional.register", "register(id=" + id + ")");
            if (register != null) {
                register.accept(id);
            }
            registered.add(id);
        }

        /** 本事件已声明的额外模型（注册序，去重）只读视图。 */
        public Set<ModelResourceLocation> getRegisteredModels() {
            return Collections.unmodifiableSet(registered);
        }
    }
}
