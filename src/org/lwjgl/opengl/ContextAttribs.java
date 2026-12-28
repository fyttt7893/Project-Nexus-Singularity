package org.lwjgl.opengl;

import java.util.ArrayList;
import java.util.List;

/**
 * F12: LWJGL2 ContextAttribs 影子垫片（宿主零修改）。
 * GL 版本/前向兼容协商由宿主 GLFW 窗口提示决定；本垫片保留
 * LWJGL2 builder 形态（withProfileCore/withForwardCompatible 等）。
 */
public final class ContextAttribs {

    private final int major;
    private final int minor;
    private final List<String> flags = new ArrayList<>();

    public ContextAttribs() {
        this(3, 2);
    }

    public ContextAttribs(int major, int minor) {
        this.major = major;
        this.minor = minor;
    }

    public ContextAttribs withProfileCore() {
        flags.add("core");
        return this;
    }

    public ContextAttribs withProfileCompatibility() {
        flags.add("compatibility");
        return this;
    }

    public ContextAttribs withForwardCompatible(boolean forwardCompatible) {
        if (forwardCompatible) {
            flags.add("forward-compatible");
        }
        return this;
    }

    public ContextAttribs withDebug(boolean debug) {
        if (debug) {
            flags.add("debug");
        }
        return this;
    }

    public ContextAttribs withLoseContextOnReset(boolean lose) {
        if (lose) {
            flags.add("lose-context-on-reset");
        }
        return this;
    }

    public int getMajorVersion() {
        return major;
    }

    public int getMinorVersion() {
        return minor;
    }

    @Override
    public String toString() {
        return "ContextAttribs[" + major + "." + minor + " flags=" + flags + "]";
    }
}
