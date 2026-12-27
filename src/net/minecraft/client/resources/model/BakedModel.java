// v6 FIX: interface form (Patchouli BookModel / NeoForge 模型面 implements 本类；
// v5 kind=3 class 形态致 IncompatibleClassChangeError "can not implement ... not an interface")
package net.minecraft.client.resources.model;

public interface BakedModel {

    net.minecraft.client.resources.model.BakedModel applyTransform(net.minecraft.world.item.ItemDisplayContext p0, com.mojang.blaze3d.vertex.PoseStack p1, boolean p2);

    net.minecraftforge.client.model.data.ModelData getModelData(net.minecraft.world.level.BlockAndTintGetter p0, net.minecraft.core.BlockPos p1, net.minecraft.world.level.block.state.BlockState p2, net.minecraftforge.client.model.data.ModelData p3);

    net.neoforged.neoforge.client.model.data.ModelData getModelData(net.minecraft.world.level.BlockAndTintGetter p0, net.minecraft.core.BlockPos p1, net.minecraft.world.level.block.state.BlockState p2, net.neoforged.neoforge.client.model.data.ModelData p3);

    net.minecraft.client.renderer.block.model.ItemOverrides getOverrides();

    net.minecraft.client.renderer.texture.TextureAtlasSprite getParticleIcon();

    net.minecraft.client.renderer.texture.TextureAtlasSprite getParticleIcon(net.minecraftforge.client.model.data.ModelData p0);

    net.minecraft.client.renderer.texture.TextureAtlasSprite getParticleIcon(net.neoforged.neoforge.client.model.data.ModelData p0);

    java.util.List getQuads(net.minecraft.world.level.block.state.BlockState p0, net.minecraft.core.Direction p1, net.minecraft.util.RandomSource p2);

    java.util.List getQuads(net.minecraft.world.level.block.state.BlockState p0, net.minecraft.core.Direction p1, net.minecraft.util.RandomSource p2, net.minecraftforge.client.model.data.ModelData p3, net.minecraft.client.renderer.RenderType p4);

    java.util.List getQuads(net.minecraft.world.level.block.state.BlockState p0, net.minecraft.core.Direction p1, net.minecraft.util.RandomSource p2, net.neoforged.neoforge.client.model.data.ModelData p3, net.minecraft.client.renderer.RenderType p4);

    java.util.List getRenderPasses(net.minecraft.world.item.ItemStack p0, boolean p1);

    java.util.List getRenderTypes(net.minecraft.world.item.ItemStack p0, boolean p1);

    net.minecraftforge.client.ChunkRenderTypeSet getRenderTypes(net.minecraft.world.level.block.state.BlockState p0, net.minecraft.util.RandomSource p1, net.minecraftforge.client.model.data.ModelData p2);

    net.neoforged.neoforge.client.ChunkRenderTypeSet getRenderTypes(net.minecraft.world.level.block.state.BlockState p0, net.minecraft.util.RandomSource p1, net.neoforged.neoforge.client.model.data.ModelData p2);

    net.minecraft.client.renderer.block.model.ItemTransforms getTransforms();

    boolean isCustomRenderer();

    boolean isGui3d();

    java.util.List m_213637_(net.minecraft.world.level.block.state.BlockState p0, net.minecraft.core.Direction p1, net.minecraft.util.RandomSource p2);

    net.minecraft.client.renderer.texture.TextureAtlasSprite m_6160_();

    net.minecraft.client.renderer.block.model.ItemOverrides m_7343_();

    net.minecraft.client.renderer.block.model.ItemTransforms m_7442_();

    boolean m_7521_();

    boolean m_7539_();

    boolean m_7541_();

    boolean m_7547_();

    boolean useAmbientOcclusion();

    net.neoforged.neoforge.common.util.TriState useAmbientOcclusion(net.minecraft.world.level.block.state.BlockState p0, net.neoforged.neoforge.client.model.data.ModelData p1, net.minecraft.client.renderer.RenderType p2);

    boolean usesBlockLight();
}
