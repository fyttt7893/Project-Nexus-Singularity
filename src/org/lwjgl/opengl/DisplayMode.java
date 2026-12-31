package org.lwjgl.opengl;

import nexus.runtime.BehaviorProbe;

/**
 * F12: LWJGL2 DisplayMode 影子垫片（宿主零修改）。
 * 语义与 LWJGL2 org.lwjgl.opengl.DisplayMode 一致；窗口真实尺寸由
 * Display 的 GLFW 反射桥同步，无头后端为固定 854x480。
 */
public final class DisplayMode {

    private final int width;
    private final int height;
    private final int bpp;
    private final int freq;

    public DisplayMode(int width, int height) {
        this(width, height, 24, 60);
    }

    public DisplayMode(int width, int height, int bpp, int freq) {
        this.width = width;
        this.height = height;
        this.bpp = bpp;
        this.freq = freq;
    }

    public int getWidth() {
        return width;
    }

    public int getHeight() {
        return height;
    }

    public int getBitsPerPixel() {
        return bpp;
    }

    public int getFrequency() {
        return freq;
    }

    public boolean isFullscreenCapable() {
        BehaviorProbe.record("org.lwjgl.opengl.DisplayMode.isFullscreenCapable", "isFullscreenCapable()");
        return true;
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof DisplayMode)) {
            return false;
        }
        DisplayMode m = (DisplayMode) o;
        return width == m.width && height == m.height && bpp == m.bpp && freq == m.freq;
    }

    @Override
    public int hashCode() {
        return (width << 16) ^ height ^ (bpp << 8) ^ freq;
    }

    @Override
    public String toString() {
        return width + "x" + height + "x" + bpp + "@" + freq;
    }
}
