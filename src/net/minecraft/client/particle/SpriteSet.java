// v6 FIX: interface form (architectury ExtendedSpriteSet implements 本类；
// v5 class 形态致 IncompatibleClassChangeError)
package net.minecraft.client.particle;

public interface SpriteSet {

    net.minecraft.client.renderer.texture.TextureAtlasSprite get(int p0, int p1);

    net.minecraft.client.renderer.texture.TextureAtlasSprite m_213979_(net.minecraft.util.RandomSource p0);

    net.minecraft.client.renderer.texture.TextureAtlasSprite m_5819_(int p0, int p1);
}
