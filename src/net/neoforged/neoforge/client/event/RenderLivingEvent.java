// SA-8.3（Round 8）手写桩：NeoForge 1.21.1 客户端事件 `net.neoforged.neoforge.client.event.RenderLivingEvent`（外层 + Pre/Post 嵌套）。
// 背景：src 原完全缺失该类族；Mekanism 1.21.1 `ClientTickHandler.renderEntityPre(RenderLivingEvent$Pre<?,?>)` /
// `renderEntityPost(RenderLivingEvent$Post<?,?>)` 在 `NeoForge.EVENT_BUS.register(new ClientTickHandler())` 反射解析方法
// 签名时依次触发 `NoClassDefFoundError: ...RenderLivingEvent$Pre` → `$Post`（SA-7.3 SMOKE ③ 轮 2）。
// 真实形态（NeoForge 21.1 源码；本机无 NeoForge universal jar 可 javap，以 Mekanism 字节码调用面核对——
//   javap -v Mekanism-1.21.1 `ClientTickHandler`：
//   `Pre.getRenderer:()Lnet/minecraft/client/renderer/entity/LivingEntityRenderer;`
//   `Pre.getEntity:()Lnet/minecraft/world/entity/LivingEntity;`（Post 同））：
//   public abstract class RenderLivingEvent<T extends LivingEntity, M extends EntityModel<T>> extends Event
//     { T entity; LivingEntityRenderer<T,M> renderer; float partialRenderTick; PoseStack; MultiBufferSource; int packedLight;
//       double x,y,z;  ctor(T, LivingEntityRenderer<T,M>, float, PoseStack, MultiBufferSource, int);
//       getEntity/getRenderer/getPartialRenderTick/getPoseStack/getMultiBufferSource/getPackedLight/getX/getY/getZ }
//   Pre 可取消（implements ICancellableEvent），Post 不可取消。
// 注：真实泛型上界为 `M extends EntityModel<T>`；src 的 EntityModel 桩非泛型（非本代理文件），此处退化为裸类型上界，
//     擦除描述符与真实一致（mod 侧 `RenderLivingEvent$Pre<?,?>` 的 Signature 属性仅用于反射泛型解析，不影响链接）。
// 平铺的 `net/minecraftforge.client.event.RenderLivingEvent$Pre/$Post/$Specials$Pre`（Forge 代）已存在，本文件不涉及。
package net.neoforged.neoforge.client.event;

import nexus.runtime.BehaviorProbe;

public abstract class RenderLivingEvent<T extends net.minecraft.world.entity.LivingEntity, M extends net.minecraft.client.model.EntityModel> extends net.neoforged.bus.api.Event {

    private final T entity;
    private final net.minecraft.client.renderer.entity.LivingEntityRenderer renderer;
    private final float partialRenderTick;
    private final com.mojang.blaze3d.vertex.PoseStack poseStack;
    private final net.minecraft.client.renderer.MultiBufferSource multiBufferSource;
    private final int packedLight;
    private final double x;
    private final double y;
    private final double z;

    public RenderLivingEvent(T entity, net.minecraft.client.renderer.entity.LivingEntityRenderer renderer, float partialRenderTick,
            com.mojang.blaze3d.vertex.PoseStack poseStack, net.minecraft.client.renderer.MultiBufferSource multiBufferSource, int packedLight) {
        BehaviorProbe.record("net.neoforged.neoforge.client.event.RenderLivingEvent.<init>",
                "<init>(net.minecraft.world.entity.LivingEntity,net.minecraft.client.renderer.entity.LivingEntityRenderer,float,com.mojang.blaze3d.vertex.PoseStack,net.minecraft.client.renderer.MultiBufferSource,int)");
        this.entity = entity;
        this.renderer = renderer;
        this.partialRenderTick = partialRenderTick;
        this.poseStack = poseStack;
        this.multiBufferSource = multiBufferSource;
        this.packedLight = packedLight;
        this.x = entity == null ? 0.0d : entity.getX();
        this.y = entity == null ? 0.0d : entity.getY();
        this.z = entity == null ? 0.0d : entity.getZ();
    }

    public T getEntity() {
        BehaviorProbe.record("net.neoforged.neoforge.client.event.RenderLivingEvent.getEntity", "getEntity()");
        return this.entity;
    }

    public net.minecraft.client.renderer.entity.LivingEntityRenderer getRenderer() {
        BehaviorProbe.record("net.neoforged.neoforge.client.event.RenderLivingEvent.getRenderer", "getRenderer()");
        return this.renderer;
    }

    public float getPartialRenderTick() {
        BehaviorProbe.record("net.neoforged.neoforge.client.event.RenderLivingEvent.getPartialRenderTick", "getPartialRenderTick()");
        return this.partialRenderTick;
    }

    public com.mojang.blaze3d.vertex.PoseStack getPoseStack() {
        BehaviorProbe.record("net.neoforged.neoforge.client.event.RenderLivingEvent.getPoseStack", "getPoseStack()");
        return this.poseStack;
    }

    public net.minecraft.client.renderer.MultiBufferSource getMultiBufferSource() {
        BehaviorProbe.record("net.neoforged.neoforge.client.event.RenderLivingEvent.getMultiBufferSource", "getMultiBufferSource()");
        return this.multiBufferSource;
    }

    public int getPackedLight() {
        BehaviorProbe.record("net.neoforged.neoforge.client.event.RenderLivingEvent.getPackedLight", "getPackedLight()");
        return this.packedLight;
    }

    public double getX() {
        BehaviorProbe.record("net.neoforged.neoforge.client.event.RenderLivingEvent.getX", "getX()");
        return this.x;
    }

    public double getY() {
        BehaviorProbe.record("net.neoforged.neoforge.client.event.RenderLivingEvent.getY", "getY()");
        return this.y;
    }

    public double getZ() {
        BehaviorProbe.record("net.neoforged.neoforge.client.event.RenderLivingEvent.getZ", "getZ()");
        return this.z;
    }

    /** 实体渲染前触发；可取消（取消 = 跳过本实体渲染）。 */
    public static class Pre<T extends net.minecraft.world.entity.LivingEntity, M extends net.minecraft.client.model.EntityModel> extends RenderLivingEvent<T, M> implements net.neoforged.bus.api.ICancellableEvent {

        public Pre(T entity, net.minecraft.client.renderer.entity.LivingEntityRenderer renderer, float partialRenderTick,
                com.mojang.blaze3d.vertex.PoseStack poseStack, net.minecraft.client.renderer.MultiBufferSource multiBufferSource, int packedLight) {
            super(entity, renderer, partialRenderTick, poseStack, multiBufferSource, packedLight);
            BehaviorProbe.record("net.neoforged.neoforge.client.event.RenderLivingEvent$Pre.<init>",
                    "<init>(net.minecraft.world.entity.LivingEntity,net.minecraft.client.renderer.entity.LivingEntityRenderer,float,com.mojang.blaze3d.vertex.PoseStack,net.minecraft.client.renderer.MultiBufferSource,int)");
        }
    }

    /** 实体渲染后触发；不可取消。 */
    public static class Post<T extends net.minecraft.world.entity.LivingEntity, M extends net.minecraft.client.model.EntityModel> extends RenderLivingEvent<T, M> {

        public Post(T entity, net.minecraft.client.renderer.entity.LivingEntityRenderer renderer, float partialRenderTick,
                com.mojang.blaze3d.vertex.PoseStack poseStack, net.minecraft.client.renderer.MultiBufferSource multiBufferSource, int packedLight) {
            super(entity, renderer, partialRenderTick, poseStack, multiBufferSource, packedLight);
            BehaviorProbe.record("net.neoforged.neoforge.client.event.RenderLivingEvent$Post.<init>",
                    "<init>(net.minecraft.world.entity.LivingEntity,net.minecraft.client.renderer.entity.LivingEntityRenderer,float,com.mojang.blaze3d.vertex.PoseStack,net.minecraft.client.renderer.MultiBufferSource,int)");
        }
    }
}
