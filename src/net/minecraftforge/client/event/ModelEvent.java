// SA-7.2（Round 7）：Forge 1.20.1 客户端 Mod 总线事件 ModelEvent 行为级补齐（含嵌套 RegisterGeometryLoaders）。
// 背景：源树此前只有平铺件 ModelEvent$BakingCompleted / $ModifyBakingResult / $RegisterAdditional（无外层类、
//       无继承链、无 RegisterGeometryLoaders），Mekanism 1.20.1 ClientRegistration 的 @EventBusSubscriber 静态注册在
//       Class.getDeclaredMethods0 解析 registerModelLoaders(ModelEvent$RegisterGeometryLoaders) 签名时 CNFE
//       （SA-6.11 REQUESTS #1；本代理 baseline 实测同因）。平铺件与嵌套类二进制名相同、无法共存，
//       故由本文件的嵌套类取代（原 3 份平铺件备份于 /home/z/sa7_2_scan/superseded/forge/）。
// 真实形态：public abstract class ModelEvent extends Event implements IModBusEvent，四个 public static 嵌套事件。
// 语料引用面（data/component_pool + data/components + data/external + data/heavy_pool 全 jar 字节码扫描 + javap 核对）：
//   $RegisterGeometryLoaders.register(String, IGeometryLoader)                  ← Mekanism 1.20.1（3 次）/ IE 1.20.1（8 次）/ Botania / cc-tweaked；
//       真实 Forge 1.20.1 另有 register(ResourceLocation, IGeometryLoader)（String 重载以**活动 mod 命名空间**补全后委托之：
//       Botania 传 RL.getPath()、Mekanism 传 "robit" 而模型 JSON 写 "mekanism:robit"），一并落地。
//       **Forge 1.20.1 不存在 UnbakedGeometryLoader 参数形态**，该形态属 1.21.2+ 原版接口，语料零引用。
//   $RegisterAdditional.register(ResourceLocation)                               ← Mekanism / IE / AE2 / balm（1.20.1）；
//   $BakingCompleted.getModelBakery / getModelManager / getModels                 ← Mekanism / balm / Zeta；
//   $ModifyBakingResult.getModelBakery / getModels                                ← Botania / Mekanism / Zeta / balm / Create。
package net.minecraftforge.client.event;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;

import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelBakery;
import net.minecraft.client.resources.model.ModelManager;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.client.model.geometry.IGeometryLoader;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.fml.event.IModBusEvent;
import nexus.runtime.BehaviorProbe;

/**
 * 客户端模型管线事件基类（Mod 总线，{@link IModBusEvent}）。
 *
 * <p>四个嵌套事件均为行为级实现：携带内核投递的真实注册表 / 模型表（活表），mod 字节码的每次
 * {@code register} / {@code getModels().put(...)} 都落到同一张表上；每个公开方法均经
 * {@link BehaviorProbe#record} 留痕（mod 调用事实不丢失）。
 */
public abstract class ModelEvent extends Event implements IModBusEvent {

    private static final String API = "net.minecraftforge.client.event.ModelEvent";

    /**
     * 模型烘焙完成事件。真实 Forge 1.20.1 构造 {@code (ModelBakery, Map<ResourceLocation, BakedModel>, ModelManager)}；
     * {@link #getModels()} 返回烘焙结果活表。
     */
    public static class BakingCompleted extends ModelEvent {
        private final ModelBakery modelBakery;
        private final Map<ResourceLocation, BakedModel> models;
        private final ModelManager modelManager;

        /** 内核侧投递用：空模型表的完成事件。 */
        public BakingCompleted() {
            this(null, new LinkedHashMap<>(), null);
        }

        /** 真实 Forge 形态：携带烘焙上下文、烘焙结果表与模型管理器。 */
        public BakingCompleted(ModelBakery modelBakery, Map<ResourceLocation, BakedModel> models, ModelManager modelManager) {
            this.modelBakery = modelBakery;
            this.models = models == null ? new LinkedHashMap<>() : models;
            this.modelManager = modelManager;
            BehaviorProbe.record(API + "$BakingCompleted.<init>",
                    "BakingCompleted(bakery=" + (modelBakery == null ? null : modelBakery.getClass().getName())
                            + ", models=" + this.models.size() + ", modelManager=" + (modelManager == null ? null : modelManager.getClass().getName()) + ")");
        }

        public ModelBakery getModelBakery() {
            BehaviorProbe.record(API + "$BakingCompleted.getModelBakery", "getModelBakery()");
            return modelBakery;
        }

        /** 烘焙结果表（活表，与构造入参同一对象；内核投递时可直接观测）。 */
        public Map<ResourceLocation, BakedModel> getModels() {
            BehaviorProbe.record(API + "$BakingCompleted.getModels", "getModels() -> " + models.size());
            return models;
        }

        public ModelManager getModelManager() {
            BehaviorProbe.record(API + "$BakingCompleted.getModelManager", "getModelManager()");
            return modelManager;
        }
    }

    /**
     * 烘焙结果修改事件。真实 Forge 1.20.1 构造 {@code (Map<ResourceLocation, BakedModel>, ModelBakery)}；
     * {@link #getModels()} 必须返回**可写**活表——Mekanism / Create / balm / Botania 等在处理器内
     * {@code event.getModels().put(location, model)} 替换烘焙结果。
     */
    public static class ModifyBakingResult extends ModelEvent {
        private final Map<ResourceLocation, BakedModel> models;
        private final ModelBakery modelBakery;

        /** 内核侧投递用：空可写模型表。 */
        public ModifyBakingResult() {
            this(new LinkedHashMap<>(), null);
        }

        /** 真实 Forge 形态：携带可写模型表与烘焙上下文。 */
        public ModifyBakingResult(Map<ResourceLocation, BakedModel> models, ModelBakery modelBakery) {
            this.models = models == null ? new LinkedHashMap<>() : models;
            this.modelBakery = modelBakery;
            BehaviorProbe.record(API + "$ModifyBakingResult.<init>",
                    "ModifyBakingResult(models=" + this.models.size() + ", bakery=" + (modelBakery == null ? null : modelBakery.getClass().getName()) + ")");
        }

        /** 可写模型表（与构造入参同一对象）：处理器内的 put / replace 直接作用于内核烘焙结果。 */
        public Map<ResourceLocation, BakedModel> getModels() {
            BehaviorProbe.record(API + "$ModifyBakingResult.getModels", "getModels() -> " + models.size());
            return models;
        }

        public ModelBakery getModelBakery() {
            BehaviorProbe.record(API + "$ModifyBakingResult.getModelBakery", "getModelBakery()");
            return modelBakery;
        }
    }

    /**
     * 自定义几何加载器注册事件。
     *
     * <p>真实 Forge 1.20.1 注册面：{@code register(String path, IGeometryLoader)}（语料全部调用形态：Mekanism 1.20.1
     * {@code registerModelLoaders} 3 次、IE 8 次、Botania 2 次、cc-tweaked）与 {@code register(ResourceLocation, IGeometryLoader)}
     * （String 重载以<b>活动 mod 命名空间</b>补全后委托之，见 {@link #register(String, IGeometryLoader)}）。注册表为活表
     * （{@code id -> loader}，注册序）；同 id 重复注册与真实行为一致：后者覆盖（留痕记录覆盖事实）。
     */
    public static class RegisterGeometryLoaders extends ModelEvent {
        /** 合法资源命名空间（{@code [a-z0-9_.-]+}）；内核批量阶段的 "batch(N)" 等非 mod 上下文一律视为无上下文。 */
        private static final java.util.regex.Pattern NAMESPACE = java.util.regex.Pattern.compile("[a-z0-9_.-]+");

        private final Map<ResourceLocation, IGeometryLoader> loaders;

        /** 内核侧投递用：空注册表。 */
        public RegisterGeometryLoaders() {
            this(new LinkedHashMap<>());
        }

        /** 真实 Forge 形态：携带 BlockModel 几何加载器表（与内核共享同一张表）。 */
        public RegisterGeometryLoaders(Map<ResourceLocation, IGeometryLoader> loaders) {
            this.loaders = Objects.requireNonNull(loaders, "loaders");
            BehaviorProbe.record(API + "$RegisterGeometryLoaders.<init>", "RegisterGeometryLoaders(loaders=" + loaders.size() + ")");
        }

        /**
         * 以字符串路径注册，委托给 ResourceLocation 形态。真实 Forge 语义：路径不含命名空间时取**当前正在加载的 mod**
         * 的命名空间（{@code ModLoadingContext.get().getActiveNamespace()}；Botania 1.20.1 以 {@code RL.getPath()} 传路径、
         * Mekanism 1.20.1 以 {@code register("robit", …)} 注册而其模型 JSON 写的是 {@code "loader": "mekanism:robit"}——
         * 若按 {@code new ResourceLocation(path)} 会落到 {@code minecraft:robit} 导致路由失配）。本桩以内核等价物
         * {@link nexus.forge.ForgeKernel#currentModId()} 取活动 mod；无有效 mod 上下文时与真实 Forge（活动容器缺失即抛）
         * 一致地**快速失败**而非静默落到 minecraft。已含 {@code "ns:path"} 的路径按原样解析。
         */
        public void register(String path, IGeometryLoader loader) {
            Objects.requireNonNull(path, "path");
            BehaviorProbe.record(API + "$RegisterGeometryLoaders.register", "register(path=" + path + ", loader=" + (loader == null ? null : loader.getClass().getName()) + ")");
            String namespace;
            String realPath = path;
            int colon = path.indexOf(':');
            if (colon >= 0) {
                namespace = path.substring(0, colon);
                realPath = path.substring(colon + 1);
            } else {
                namespace = nexus.forge.ForgeKernel.currentModId();
                if (namespace == null || "unknown".equals(namespace) || !NAMESPACE.matcher(namespace).matches()) {
                    throw new IllegalStateException("Cannot resolve the mod namespace for geometry loader path '" + path
                            + "': no active mod context. Use register(ResourceLocation, IGeometryLoader) with an explicit id.");
                }
            }
            register(new ResourceLocation(namespace, realPath), loader);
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
     * 真实 Forge 1.20.1 注册面 {@code register(ResourceLocation)}。
     */
    public static class RegisterAdditional extends ModelEvent {
        private final Consumer<ResourceLocation> register;
        private final Set<ResourceLocation> registered = new LinkedHashSet<>();

        /** 内核侧投递用：仅记录注册事实（无内核消费者）。 */
        public RegisterAdditional() {
            this(null);
        }

        /** 真实 Forge 形态：携带模型烘焙器的注册回调（回调先于记录执行，与真实 {@code register.accept(id)} 一致）。 */
        public RegisterAdditional(Consumer<ResourceLocation> register) {
            this.register = register;
            BehaviorProbe.record(API + "$RegisterAdditional.<init>", "RegisterAdditional(register=" + (register != null) + ")");
        }

        /** 声明一个需要烘焙的额外模型。 */
        public void register(ResourceLocation id) {
            Objects.requireNonNull(id, "id");
            BehaviorProbe.record(API + "$RegisterAdditional.register", "register(id=" + id + ")");
            if (register != null) {
                register.accept(id);
            }
            registered.add(id);
        }

        /** 本事件已声明的额外模型（注册序，去重）只读视图。 */
        public Set<ResourceLocation> getRegisteredModels() {
            return Collections.unmodifiableSet(registered);
        }
    }
}
