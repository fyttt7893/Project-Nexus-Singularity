// SA-6.11（Round 6）：Forge 1.20.1 客户端 Mod 总线事件族 EntityRenderersEvent 行为级补齐（NeoForge 侧同构）。
// 背景：源树此前只有平铺伴生类 EntityRenderersEvent${AddLayers,CreateSkullModels,RegisterRenderers}
//       （无继承链、无状态），缺外层基类与 EntityRenderersEvent$RegisterLayerDefinitions；
//       Forge 代 Mekanism 1.20.1 / IE / AE2 / balm / Create / FarmersDelight 的 ClientRegistration 类
//       静态订阅在解析 registerLayerDefinitions(EntityRenderersEvent$RegisterLayerDefinitions) 签名时同样 CNFE。
// 真实形态：public abstract class EntityRenderersEvent extends Event implements IModBusEvent，
//       嵌套 RegisterLayerDefinitions / RegisterRenderers / AddLayers / CreateSkullModels（静态嵌套类，
//       二进制名 EntityRenderersEvent$Xxx 与 mod 字节码引用一致）。
// 语料引用面（data/component_pool + data/components + data/external 全 jar javap 扫描，Forge 1.20.1 代）：
//   RegisterLayerDefinitions.registerLayerDefinition(ModelLayerLocation, Supplier)  <- Mekanism / IE / AE2 / balm / Create
//   RegisterRenderers.registerEntityRenderer / registerBlockEntityRenderer            <- FarmersDelight / IE / Mekanism / balm
//   AddLayers.getContext / getEntityModels / getRenderer(EntityType):LivingEntityRenderer /
//             getSkin(String):LivingEntityRenderer / getSkins():Set<String>              <- Mekanism / IE / Botania
//   CreateSkullModels.getEntityModelSet / registerSkullModel(SkullBlock$Type, SkullModelBase)
// Forge 1.20.x 的 HUD 图层注册事件是 RegisterGuiOverlaysEvent（源树已有），不存在 RegisterGuiLayersEvent。
// 平铺伴生文件与本文件二进制名相同、无法共存（javac: "classes ... have the same binary name"），已由本文件取代。
package net.minecraftforge.client.event;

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
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.SkullBlock$Type;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.fml.event.IModBusEvent;
import nexus.runtime.BehaviorProbe;

/**
 * 实体渲染器相关 Mod 总线事件基类（Forge 1.20.1 形态，{@link IModBusEvent}）。抽象基类 + 四个静态嵌套事件，
 * 各嵌套事件持有真实注册表（Map），注册方法落表而非空方法体。
 */
public abstract class EntityRenderersEvent extends Event implements IModBusEvent {

    private static final String API = "net.minecraftforge.client.event.EntityRenderersEvent";

    /** 模型图层定义注册（{@code LayerDefinition} 供给器）。 */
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

        /** 注册一个模型图层定义；重复 location 以最后一次注册为准（Map.put 语义，与真实 Forge 一致）。 */
        public void registerLayerDefinition(ModelLayerLocation layerLocation, Supplier<LayerDefinition> layerDefinition) {
            BehaviorProbe.record(API + "$RegisterLayerDefinitions.registerLayerDefinition",
                    "registerLayerDefinition(" + layerLocation + ", supplier=" + layerDefinition + ")");
            Objects.requireNonNull(layerLocation, "layerLocation");
            Objects.requireNonNull(layerDefinition, "layerDefinition");
            layerDefinitions.put(layerLocation, layerDefinition);
        }
    }

    /** 实体 / 方块实体渲染器注册：两张活表，注册直接落表。 */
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

        /** 注册方块实体渲染器工厂（描述符与真实泛型形态擦除后一致）。 */
        public void registerBlockEntityRenderer(BlockEntityType type, BlockEntityRendererProvider provider) {
            BehaviorProbe.record(API + "$RegisterRenderers.registerBlockEntityRenderer",
                    "registerBlockEntityRenderer(" + type + ", " + provider + ")");
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(provider, "provider");
            blockEntityRenderers.put(type, provider);
        }

        /** 注册实体渲染器工厂（描述符与真实泛型形态擦除后一致）。 */
        public void registerEntityRenderer(EntityType type, EntityRendererProvider provider) {
            BehaviorProbe.record(API + "$RegisterRenderers.registerEntityRenderer",
                    "registerEntityRenderer(" + type + ", " + provider + ")");
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(provider, "provider");
            entityRenderers.put(type, provider);
        }
    }

    /**
     * 给已有实体渲染器追加渲染层。Forge 1.20.1 形态：皮肤以字符串名（"default" / "slim"）标识，
     * {@code getRenderer / getSkin} 返回 {@link LivingEntityRenderer}（语料 javap 核对）。
     */
    public static class AddLayers extends EntityRenderersEvent {
        private final net.minecraft.client.renderer.entity.EntityRendererProvider$Context context;
        private final Map<EntityType, LivingEntityRenderer> renderers;
        private final Map<String, LivingEntityRenderer> skins;
        /** 注册事实（工厂级）：即使宿主渲染器类不可实例化，工厂也不丢失。 */
        private final Map<EntityType, EntityRendererProvider> rendererProviders = new LinkedHashMap<>();
        private final Map<String, EntityRendererProvider> skinProviders = new LinkedHashMap<>();

        /** 内核侧投递用：空渲染器表、无上下文。 */
        public AddLayers() {
            this(null, new LinkedHashMap<>(), new LinkedHashMap<>());
        }

        /** 真实 FML 形态：携带渲染上下文与内核已有的实体 / 皮肤渲染器表。 */
        public AddLayers(net.minecraft.client.renderer.entity.EntityRendererProvider$Context context, Map<EntityType, LivingEntityRenderer> renderers,
                Map<String, LivingEntityRenderer> skins) {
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

        /** 上下文内的实体模型集（语料引用面：IE 1.20.1）；无上下文时为 null。 */
        public EntityModelSet getEntityModels() {
            BehaviorProbe.record(API + "$AddLayers.getEntityModels", "getEntityModels()");
            return context == null ? null : context.getModelSet();
        }

        /** 可追加渲染层的实体类型集合（已有渲染器的实体类型）。 */
        public Set<EntityType> getEntityTypes() {
            BehaviorProbe.record(API + "$AddLayers.getEntityTypes", "getEntityTypes() -> " + renderers.keySet());
            return Collections.unmodifiableSet(renderers.keySet());
        }

        /** 取某实体类型已有的生物渲染器（用于 addLayer）；不存在返回 null。 */
        public LivingEntityRenderer getRenderer(EntityType entityType) {
            LivingEntityRenderer r = renderers.get(entityType);
            BehaviorProbe.record(API + "$AddLayers.getRenderer", "getRenderer(" + entityType + ") -> " + r);
            return r;
        }

        /** 可用的皮肤名集合。 */
        public Set<String> getSkins() {
            BehaviorProbe.record(API + "$AddLayers.getSkins", "getSkins() -> " + skins.keySet());
            return Collections.unmodifiableSet(skins.keySet());
        }

        /** 取某皮肤名已有的生物渲染器；不存在返回 null。 */
        public LivingEntityRenderer getSkin(String skinName) {
            LivingEntityRenderer r = skins.get(skinName);
            BehaviorProbe.record(API + "$AddLayers.getSkin", "getSkin(" + skinName + ") -> " + r);
            return r;
        }

        /** 以皮肤名注册渲染器（真实语义：工厂以当前上下文实例化后放入皮肤渲染器表）。 */
        public void registerSkin(String skinName, EntityRendererProvider renderer) {
            BehaviorProbe.record(API + "$AddLayers.registerSkin", "registerSkin(" + skinName + ", " + renderer + ")");
            Objects.requireNonNull(skinName, "skinName");
            Objects.requireNonNull(renderer, "renderer");
            skinProviders.put(skinName, renderer);
            skins.put(skinName, requireLiving(instantiate(renderer, context), skinName));
        }

        /** 以实体类型注册渲染器（真实语义：工厂以当前上下文实例化后放入实体渲染器表）。 */
        public void registerRenderer(EntityType entityType, EntityRendererProvider renderer) {
            BehaviorProbe.record(API + "$AddLayers.registerRenderer", "registerRenderer(" + entityType + ", " + renderer + ")");
            Objects.requireNonNull(entityType, "entityType");
            Objects.requireNonNull(renderer, "renderer");
            rendererProviders.put(entityType, renderer);
            renderers.put(entityType, requireLiving(instantiate(renderer, context), entityType));
        }

        /** 注册的实体渲染器工厂（只读，注册序）。 */
        public Map<EntityType, EntityRendererProvider> getRendererProviders() {
            return Collections.unmodifiableMap(rendererProviders);
        }

        /** 注册的皮肤渲染器工厂（只读，注册序）。 */
        public Map<String, EntityRendererProvider> getSkinProviders() {
            return Collections.unmodifiableMap(skinProviders);
        }

        /** 真实 Forge 语义：追加层的宿主必须是生物渲染器；工厂不可调用或返回非 LivingEntityRenderer 时明确拒绝。 */
        private static LivingEntityRenderer requireLiving(Object created, Object key) {
            if (created instanceof LivingEntityRenderer living) {
                return living;
            }
            throw new IllegalArgumentException("Renderer registered for " + key
                    + " must be a LivingEntityRenderer, got " + (created == null ? "null" : created.getClass().getName()));
        }

        /**
         * 以真实 {@code EntityRendererProvider#create(EntityRendererProvider.Context)} 形态实例化渲染器。
         * 工厂可能来自 mod 舱（lambda 实现宿主接口）或内核桥接类：按名 "create" + 单参查找公开方法，
         * 不依赖同一 Class 对象；无该方法 / 调用失败返回 null（由调用方给出明确失败语义）。
         * 返回工厂原始结果（Object）：真实宿主接口返回 EntityRenderer<T>，LivingEntityRenderer 判定交由调用方。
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
