package org.lwjgl.opengl;

/**
 * F12: LWJGL2 PixelFormat 影子垫片（宿主零修改）。
 * 现代宿主由 GLFW 窗口提示接管像素格式协商；本垫片保留 LWJGL2
 * 构造器形态（mod 反射/直接构造兼容）并全量吞掉参数。
 */
public final class PixelFormat {

    private final int bpp;
    private final int alpha;
    private final int depth;
    private final int stencil;
    private final int samples;
    private final int numBuffs;
    private final int accumBpp;
    private final int accumAlpha;
    private final boolean stereo;

    public PixelFormat() {
        this(0, 0, 0);
    }

    public PixelFormat(int bpp, int alpha, int depth) {
        this(bpp, alpha, depth, 0);
    }

    public PixelFormat(int bpp, int alpha, int depth, int stencil) {
        this(bpp, alpha, depth, stencil, 0);
    }

    public PixelFormat(int bpp, int alpha, int depth, int stencil, int samples) {
        this(bpp, alpha, depth, stencil, samples, 0, 0, 0, false);
    }

    public PixelFormat(int bpp, int alpha, int depth, int stencil, int samples,
            int numBuffs, int accumBpp, int accumAlpha, boolean stereo) {
        this.bpp = bpp;
        this.alpha = alpha;
        this.depth = depth;
        this.stencil = stencil;
        this.samples = samples;
        this.numBuffs = numBuffs;
        this.accumBpp = accumBpp;
        this.accumAlpha = accumAlpha;
        this.stereo = stereo;
    }

    public int getBitsPerPixel() {
        return bpp;
    }

    public int getAlphaBits() {
        return alpha;
    }

    public int getDepthBits() {
        return depth;
    }

    public int getStencilBits() {
        return stencil;
    }

    public int getSamples() {
        return samples;
    }

    public int getNumBuffers() {
        return numBuffs;
    }

    public int getAccumulationBitsPerPixel() {
        return accumBpp;
    }

    public int getAccumulationAlpha() {
        return accumAlpha;
    }

    public boolean isStereo() {
        return stereo;
    }

    @Override
    public String toString() {
        return "PixelFormat[bpp=" + bpp + " alpha=" + alpha + " depth=" + depth
                + " stencil=" + stencil + " samples=" + samples + "]";
    }
}
