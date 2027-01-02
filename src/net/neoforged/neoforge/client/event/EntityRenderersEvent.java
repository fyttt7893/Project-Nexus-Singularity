// SA-6.11（Round 6）：NeoForge 1.21.1 客户端 Mod 总线事件族 EntityRenderersEvent 行为级补齐。
// 背景：源树此前只有平铺伴生类 EntityRenderersEvent${AddLayers,CreateSkullModels,RegisterRenderers}
//       （无继承链、无状态），且缺 EntityRenderersEvent$RegisterLayerDefinitions 与外层基类；
//       Mekanism ClientRegistration 的静态订阅注册在 getDeclaredMethods0 解析
//       registerLayer(EntityRenderersEvent$RegisterLayerDefinitions) 签名时 CNFE（SA-5.14 REQUESTS #1）。
// 真实形态：public abstract class EntityRenderersEvent extends Event implements IModBusEvent，
//       嵌套 RegisterLayerDefinitions / RegisterRenderers / AddLayers / CreateSkullModels（均为静态嵌套类，
//       二进制名 EntityRenderersEvent$Xxx 与 mod 字节码引用一致）。
// 语料引用面（data/component_pool + data/components + data/external 全 jar javap 扫描，NeoForge 代）：
//   RegisterLayerDefinitions.registerLayerDefinition(ModelLayerLocation, Supplier)  <- Mekanism / IE / AE2 / balm / Create
//   RegisterRenderers.registerEntityRenderer(EntityType, EntityRendererProvider)     <- FarmersDelight / IE / Mekanism / AE2 / balm
//   RegisterRenderers.registerBlockEntityRenderer(BlockEntityType, BlockEntityRendererProvider) <- 同上
//   AddLayers.getContext / getEntityModels / getEntityTypes / getRenderer(EntityType) / getSkin(PlayerSkin$Model) / getSkins
//                                                                                <- Mekanism / IE / moonlight
//   CreateSkullModels.getEntityModelSet / registerSkullModel(SkullBlock$Type, SkullModelBase) <- Supplementaries
// 平铺伴生文件与本文件二进制名相同、无法共存（javac: "classes ... have the same binary name"），已由本文件取代。
package net.neoforged.neoforge.client.event;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;

import net.minecraft.client.model.SkullModelBase;
import net.minecraft.client.model.geom.EntityModelSet;
import net.minecraft.client.model.geom.ModelLayerLocation;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.resources.PlayerSkin$Model;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.SkullBlock$Type;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.neoforged.bus.api.Event;
import net.neoforged.fml.event.IModBusEvent;
import nexus.runtime.BehaviorProbe;

/**
 * 实体渲染器相关 Mod 总线事件基类（{@link IModBusEvent}）。真实 NeoForge 1.21.1 形态：抽象基类 +
 * 四个静态嵌套事件，各嵌套事件持有真实注册表（Map），注册方法落表而非空方法体。
 */
public abstract class EntityRenderersEvent extends Event implements IModBusEvent {

    private static final String API = "net.neoforged.neoforge.client.event.EntityRenderersEvent";

    /**
     * 模型图层定义注册（{@code LayerDefinition} 供给器）。{@link #getLayers()} 返回真实注册表，
     * {@link #registerLayerDefinition(ModelLayerLocation, Supplier)} 直接落表（与真实 NeoForge 同语义）。
     */
    public static class RegisterLayerDefinitions extends EntityRenderersEvent {
        private final Map<ModelLayerLocation, Supplier<LayerDefinition>> layerDefinitions;

        /** 内核侧投递用：空注册表。 */
        public RegisterLayerDefinitions() {
            this(new LinkedHashMap<>());
        }

        /** 真实 FML 形态：以内核已收集的（含原版）图层定义表构造，mod 注册直接写入同一张表。 */
        public RegisterLayerDefinitions(Map<ModelLayerLocation, Supplier<LayerDefinition>> layerDefinitions) {
            this.layerDefinitions = Objects.requireNonNull(layerDefinitions, "layerDefinitions");
            BehaviorProbe.record(API + "$RegisterLayerDefinitions.RegisterLayerDefinitions",
                    "RegisterLayerDefinitions(existing=" + layerDefinitions.size() + ")");
        }

        /** 图层定义注册表（活表）：ModelLayerLocation -> LayerDefinition 供给器。 */
        public Map<ModelLayerLocation, Supplier<LayerDefinition>> getLayers() {
            return layerDefinitions;
        }

        /** 注册一个模型图层定义；重复 location 以最后一次注册为准（Map.put 语义，与真实 NeoForge 一致）。 */
        public void registerLayerDefinition(ModelLayerLocation layerLocation, Supplier<LayerDefinition> layerDefinition) {
            BehaviorProbe.record(API + "$RegisterLayerDefinitions.registerLayerDefinition",
                    "registerLayerDefinition(" + layerLocation + ", supplier=" + layerDefinition + ")");
            Objects.requireNonNull(layerLocation, "layerLocation");
            Objects.requireNonNull(layerDefinition, "layerDefinition");
            layerDefinitions.put(layerLocation, layerDefinition);
        }
    }

    /**
     * 实体 / 方块实体渲染器注册。真实 NeoForge 形态：两张活表（方块实体、实体），注册直接落表。
     */
    public static class RegisterRenderers extends EntityRenderersEvent {
        private final Map<BlockEntityType, BlockEntityRendererProvider> blockEntityRenderers;
        private final Map<EntityType, EntityRendererProvider> entityRenderers;

        /** 内核侧投递用：空注册表。 */
        public RegisterRenderers() {
            this(new LinkedHashMap<>(), new LinkedHashMap<>());
        }

        /** 真实 FML 形态：以内核已收集的（含原版）渲染器表构造。 */
        public RegisterRenderers(Map<BlockEntityType, BlockEntityRendererProvider> blockEntityRenderers,
                Map<EntityType, EntityRendererProvider> entityRenderers) {
            this.blockEntityRenderers = Objects.requireNonNull(blockEntityRenderers, "blockEntityRenderers");
            this.entityRenderers = Objects.requireNonNull(entityRenderers, "entityRenderers");
            BehaviorProbe.record(API + "$RegisterRenderers.RegisterRenderers",
                    "RegisterRenderers(blockEntities=" + blockEntityRenderers.size()
                            + ", entities=" + entityRenderers.size() + ")");
        }

        /** 方块实体渲染器注册表（活表）：BlockEntityType -> BlockEntityRendererProvider。 */
        public Map<BlockEntityType, BlockEntityRendererProvider> getBlockEntityRenderers() {
            return blockEntityRenderers;
        }

        /** 实体渲染器注册表（活表）：EntityType -> EntityRendererProvider。 */
        public Map<EntityType, EntityRendererProvider> getEntityRenderers() {
            return entityRenderers;
        }

        /** 注册方块实体渲染器工厂（描述符与真实泛型形态擦除后一致：
         *  {@code (Lnet/minecraft/world/level/block/entity/BlockEntityType;Lnet/minecraft/client/renderer/blockentity/BlockEntityRendererProvider;)V}）。 */
        public void registerBlockEntityRenderer(BlockEntityType type, BlockEntityRendererProvider provider) {
            BehaviorProbe.record(API + "$RegisterRenderers.registerBlockEntityRenderer",
                    "registerBlockEntityRenderer(" + type + ", " + provider + ")");
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(provider, "provider");
            blockEntityRenderers.put(type, provider);
        }

        /** 注册实体渲染器工厂（描述符与真实泛型形态擦除后一致：
         *  {@code (Lnet/minecraft/world/entity/EntityType;Lnet/minecraft/client/renderer/entity/EntityRendererProvider;)V}）。 */
        public void registerEntityRenderer(EntityType type, EntityRendererProvider provider) {
            BehaviorProbe.record(API + "$RegisterRenderers.registerEntityRenderer",
                    "registerEntityRenderer(" + type + ", " + provider + ")");
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(provider, "provider");
            entityRenderers.put(type, provider);
        }
    }

    /**
     * 给已有实体渲染器追加渲染层（如盔甲 / 皮肤层）。真实 NeoForge 1.21 形态：皮肤以
     * {@code PlayerSkin.Model} 标识；{@link #registerSkin} / {@link #registerRenderer} 以工厂 + 上下文实例化渲染器。
     */
    public static class AddLayers extends EntityRenderersEvent {
        private final net.minecraft.client.renderer.entity.EntityRendererProvider$Context context;
        private final Map<EntityType, EntityRenderer> renderers;
        private final Map<PlayerSkin$Model, EntityRenderer> skins;
        /** 注册事实（工厂级）：即使宿主渲染器类不可实例化，工厂也不丢失。 */
        private final Map<EntityType, EntityRendererProvider> rendererProviders = new LinkedHashMap<>();
        private final Map<PlayerSkin$Model, EntityRendererProvider> skinProviders = new LinkedHashMap<>();

        /** 内核侧投递用：空渲染器表、无上下文。 */
        public AddLayers() {
            this(null, new LinkedHashMap<>(), new LinkedHashMap<>());
        }

        /** 真实 FML 形态：携带渲染上下文与内核已有的实体 / 皮肤渲染器表。 */
        public AddLayers(net.minecraft.client.renderer.entity.EntityRendererProvider$Context context, Map<EntityType, EntityRenderer> renderers,
                Map<PlayerSkin$Model, EntityRenderer> skins) {
            this.context = context;
            this.renderers = Objects.requireNonNull(renderers, "renderers");
            this.skins = Objects.requireNonNull(skins, "skins");
            BehaviorProbe.record(API + "$AddLayers.AddLayers",
                    "AddLayers(context=" + (context == null ? null : context.getClass().getName())
                            + ", renderers=" + renderers.size() + ", skins=" + skins.size() + ")");
        }

        /** 渲染上下文（内核投递未提供时为 null）。 */
        public net.minecraft.client.renderer.entity.EntityRendererProvider$Context getContext() {
            BehaviorProbe.record(API + "$AddLayers.getContext", "getContext()");
            return context;
        }

        /** 上下文内的实体模型集（语料引用面：IE / moonlight）；无上下文时为 null。 */
        public EntityModelSet getEntityModels() {
            BehaviorProbe.record(API + "$AddLayers.getEntityModels", "getEntityModels()");
            return context == null ? null : context.getModelSet();
        }

        /** 可追加渲染层的实体类型集合（已有渲染器的实体类型）。 */
        public Set<EntityType> getEntityTypes() {
            BehaviorProbe.record(API + "$AddLayers.getEntityTypes", "getEntityTypes() -> " + renderers.keySet());
            return Collections.unmodifiableSet(renderers.keySet());
        }

        /** 取某实体类型已有的渲染器（用于 addLayer）；不存在返回 null。 */
        public EntityRenderer getRenderer(EntityType entityType) {
            EntityRenderer r = renderers.get(entityType);
            BehaviorProbe.record(API + "$AddLayers.getRenderer", "getRenderer(" + entityType + ") -> " + r);
            return r;
        }

        /** 可用的皮肤模型集合。 */
        public Set<PlayerSkin$Model> getSkins() {
            BehaviorProbe.record(API + "$AddLayers.getSkins", "getSkins() -> " + skins.keySet());
            return Collections.unmodifiableSet(skins.keySet());
        }

        /** 取某皮肤模型已有的渲染器；不存在返回 null。 */
        public EntityRenderer getSkin(PlayerSkin$Model skin) {
            EntityRenderer r = skins.get(skin);
            BehaviorProbe.record(API + "$AddLayers.getSkin", "getSkin(" + skin + ") -> " + r);
            return r;
        }

        /** 以皮肤模型为键注册渲染器（真实语义：工厂以当前上下文实例化后放入皮肤渲染器表）。 */
        public void registerSkin(PlayerSkin$Model skin, EntityRendererProvider renderer) {
            BehaviorProbe.record(API + "$AddLayers.registerSkin", "registerSkin(" + skin + ", " + renderer + ")");
            Objects.requireNonNull(skin, "skin");
            Objects.requireNonNull(renderer, "renderer");
            skinProviders.put(skin, renderer);
            Object created = instantiate(renderer, context);
            if (created instanceof EntityRenderer er) {
                skins.put(skin, er);
            } else {
                BehaviorProbe.record(API + "$AddLayers.registerSkin",
                        "registerSkin(" + skin + "): provider factory not invocable or returned non-EntityRenderer ("
                                + (created == null ? "null" : created.getClass().getName()) + "); provider recorded, renderer not instantiated");
            }
        }

        /** 以实体类型为键注册渲染器（真实语义：工厂以当前上下文实例化后放入实体渲染器表）。 */
        public void registerRenderer(EntityType entityType, EntityRendererProvider renderer) {
            BehaviorProbe.record(API + "$AddLayers.registerRenderer", "registerRenderer(" + entityType + ", " + renderer + ")");
            Objects.requireNonNull(entityType, "entityType");
            Objects.requireNonNull(renderer, "renderer");
            rendererProviders.put(entityType, renderer);
            Object created = instantiate(renderer, context);
            if (created instanceof EntityRenderer er) {
                renderers.put(entityType, er);
            } else {
                BehaviorProbe.record(API + "$AddLayers.registerRenderer",
                        "registerRenderer(" + entityType + "): provider factory not invocable or returned non-EntityRenderer ("
                                + (created == null ? "null" : created.getClass().getName()) + "); provider recorded, renderer not instantiated");
            }
        }

        /** 注册的实体渲染器工厂（只读，注册序）。 */
        public Map<EntityType, EntityRendererProvider> getRendererProviders() {
            return Collections.unmodifiableMap(rendererProviders);
        }

        /** 注册的皮肤渲染器工厂（只读，注册序）。 */
        public Map<PlayerSkin$Model, EntityRendererProvider> getSkinProviders() {
            return Collections.unmodifiableMap(skinProviders);
        }

        /**
         * 以真实 {@code EntityRendererProvider#create(EntityRendererProvider.Context)} 形态实例化渲染器。
         * 工厂可能来自 mod 舱（lambda 实现宿主接口）或内核桥接类：按名 "create" + 单参查找公开方法，
         * 不依赖同一 Class 对象；无该方法 / 调用失败返回 null（由调用方判定类型、留痕并保留工厂）。
         * 返回工厂原始结果（Object）：真实宿主接口返回 EntityRenderer<T>，类型判定交由调用方。
         */
        private static Object instantiate(EntityRendererProvider provider, net.minecraft.client.renderer.entity.EntityRendererProvider$Context ctx) {
            if (provider == null) {
                return null;
            }
            try {
                for (java.lang.reflect.Method m : provider.getClass().getMethods()) {
                    if (!"create".equals(m.getName()) || m.getParameterCount() != 1) {
                        continue;
                    }
                    return m.invoke(provider, new Object[] {ctx});
                }
            } catch (Throwable t) {
                BehaviorProbe.record(API + "$AddLayers.instantiate", "factory create() failed: " + t);
            }
            return null;
        }
    }

    /** 头颅模型注册（方块头颅渲染用的 {@link SkullModelBase}）。 */
    public static class CreateSkullModels extends EntityRenderersEvent {
        private final EntityModelSet entityModelSet;
        private final Map<SkullBlock$Type, SkullModelBase> skullModels;

        /** 内核侧投递用：空模型表、无模型集。 */
        public CreateSkullModels() {
            this(null, new LinkedHashMap<>());
        }

        /** 真实 FML 形态：携带实体模型集与内核已有的头颅模型表。 */
        public CreateSkullModels(EntityModelSet entityModelSet, Map<SkullBlock$Type, SkullModelBase> skullModels) {
            this.entityModelSet = entityModelSet;
            this.skullModels = Objects.requireNonNull(skullModels, "skullModels");
            BehaviorProbe.record(API + "$CreateSkullModels.CreateSkullModels",
                    "CreateSkullModels(modelSet=" + (entityModelSet == null ? null : entityModelSet.getClass().getName())
                            + ", skullModels=" + skullModels.size() + ")");
        }

        /** 实体模型集（内核投递未提供时为 null）。 */
        public EntityModelSet getEntityModelSet() {
            BehaviorProbe.record(API + "$CreateSkullModels.getEntityModelSet", "getEntityModelSet()");
            return entityModelSet;
        }

        /** 头颅模型表（活表）：SkullBlock.Type -> SkullModelBase。 */
        public Map<SkullBlock$Type, SkullModelBase> getSkullModels() {
            return skullModels;
        }

        /** 注册头颅模型（真实语义：直接落表）。 */
        public void registerSkullModel(SkullBlock$Type type, SkullModelBase model) {
            BehaviorProbe.record(API + "$CreateSkullModels.registerSkullModel",
                    "registerSkullModel(" + type + ", " + model + ")");
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(model, "model");
            skullModels.put(type, model);
        }
    }
}
