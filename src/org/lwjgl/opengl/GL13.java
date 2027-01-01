package org.lwjgl.opengl;

import nexus.render.opengl.GL13Bridge;
import nexus.render.opengl.GLConstants;
import nexus.render.opengl.LWJGL2Shim;
import nexus.render.opengl.OpenGLRendererBridge;

import java.nio.ByteBuffer;

/**
 * F12/R2-2: LWJGL2 org.lwjgl.opengl.GL13 影子垫片（mod 舱可见面）。
 *
 * GL13 在固定管线上新增多重纹理单元（旧光影 core / 多层贴图 mod 的标准
 * 入口）。方法面与 LWJGL2 原生 API 同签名，方法体一行委托
 * nexus.render.opengl.GL13Bridge——宿主有 LWJGL3 时转发到 GL13C
 *（GL13 兜底），无宿主时每方法一次 F12-GL-DEGRADE 后安全吞掉。
 * GL_ 常量从 GLConstants 转发（Khronos 规范值，LWJGL2/3 一致）。
 * LWJGL2 同构继承：GL13 extends GL11（GL12 未设垫片，静态面经 GL11 可达）。
 */
public class GL13 extends GL11 {

    static {
        OpenGLRendererBridge.noteLegacyResolution("org.lwjgl.opengl.GL13");
    }

    protected GL13() {
        throw new IllegalStateException("GL13 is a static LWJGL2 facade; instantiation is not supported");
    }

    // ==================== 多重纹理 ====================
    public static final int GL_ACTIVE_TEXTURE = GLConstants.GL_ACTIVE_TEXTURE;
    public static final int GL_CLIENT_ACTIVE_TEXTURE = GLConstants.GL_CLIENT_ACTIVE_TEXTURE;
    public static final int GL_MAX_TEXTURE_UNITS = GLConstants.GL_MAX_TEXTURE_UNITS;

    public static final int GL_TEXTURE0 = GLConstants.GL_TEXTURE0;
    public static final int GL_TEXTURE1 = GLConstants.GL_TEXTURE1;
    public static final int GL_TEXTURE2 = GLConstants.GL_TEXTURE2;
    public static final int GL_TEXTURE3 = GLConstants.GL_TEXTURE3;
    public static final int GL_TEXTURE4 = GLConstants.GL_TEXTURE4;
    public static final int GL_TEXTURE5 = GLConstants.GL_TEXTURE5;
    public static final int GL_TEXTURE6 = GLConstants.GL_TEXTURE6;
    public static final int GL_TEXTURE7 = GLConstants.GL_TEXTURE7;
    public static final int GL_TEXTURE8 = GLConstants.GL_TEXTURE8;
    public static final int GL_TEXTURE9 = GLConstants.GL_TEXTURE9;
    public static final int GL_TEXTURE10 = GLConstants.GL_TEXTURE10;
    public static final int GL_TEXTURE11 = GLConstants.GL_TEXTURE11;
    public static final int GL_TEXTURE12 = GLConstants.GL_TEXTURE12;
    public static final int GL_TEXTURE13 = GLConstants.GL_TEXTURE13;
    public static final int GL_TEXTURE14 = GLConstants.GL_TEXTURE14;
    public static final int GL_TEXTURE15 = GLConstants.GL_TEXTURE15;
    public static final int GL_TEXTURE16 = GLConstants.GL_TEXTURE16;
    public static final int GL_TEXTURE17 = GLConstants.GL_TEXTURE17;
    public static final int GL_TEXTURE18 = GLConstants.GL_TEXTURE18;
    public static final int GL_TEXTURE19 = GLConstants.GL_TEXTURE19;
    public static final int GL_TEXTURE20 = GLConstants.GL_TEXTURE20;
    public static final int GL_TEXTURE21 = GLConstants.GL_TEXTURE21;
    public static final int GL_TEXTURE22 = GLConstants.GL_TEXTURE22;
    public static final int GL_TEXTURE23 = GLConstants.GL_TEXTURE23;
    public static final int GL_TEXTURE24 = GLConstants.GL_TEXTURE24;
    public static final int GL_TEXTURE25 = GLConstants.GL_TEXTURE25;
    public static final int GL_TEXTURE26 = GLConstants.GL_TEXTURE26;
    public static final int GL_TEXTURE27 = GLConstants.GL_TEXTURE27;
    public static final int GL_TEXTURE28 = GLConstants.GL_TEXTURE28;
    public static final int GL_TEXTURE29 = GLConstants.GL_TEXTURE29;
    public static final int GL_TEXTURE30 = GLConstants.GL_TEXTURE30;
    public static final int GL_TEXTURE31 = GLConstants.GL_TEXTURE31;

    // ==================== 压缩纹理格式 ====================
    public static final int GL_COMPRESSED_ALPHA = GLConstants.GL_COMPRESSED_ALPHA;
    public static final int GL_COMPRESSED_LUMINANCE = GLConstants.GL_COMPRESSED_LUMINANCE;
    public static final int GL_COMPRESSED_LUMINANCE_ALPHA =
            GLConstants.GL_COMPRESSED_LUMINANCE_ALPHA;
    public static final int GL_COMPRESSED_INTENSITY = GLConstants.GL_COMPRESSED_INTENSITY;
    public static final int GL_COMPRESSED_RGB = GLConstants.GL_COMPRESSED_RGB;
    public static final int GL_COMPRESSED_RGBA = GLConstants.GL_COMPRESSED_RGBA;

    // ==================== 多重纹理 ====================

    /** 激活服务端纹理单元（固定管线多重纹理的核心入口）。 */
    public static void glActiveTexture(int texture) {
        GL13Bridge.glActiveTexture(texture);
    }

    /** 激活客户端纹理坐标数组单元。 */
    public static void glClientActiveTexture(int texture) {
        GL13Bridge.glClientActiveTexture(texture);
    }

    public static void glMultiTexCoord2f(int target, float s, float t) {
        GL13Bridge.glMultiTexCoord2f(target, s, t);
    }

    public static void glMultiTexCoord3f(int target, float s, float t, float r) {
        GL13Bridge.glMultiTexCoord3f(target, s, t, r);
    }

    public static void glMultiTexCoord4f(int target, float s, float t, float r, float q) {
        GL13Bridge.glMultiTexCoord4f(target, s, t, r, q);
    }

    /** 压缩纹理上传（data 为压缩图像字节流）。 */
    public static void glCompressedTexImage2D(int target, int level, int internalformat,
                                              int width, int height, int border, int imageSize,
                                              ByteBuffer data) {
        GL13Bridge.glCompressedTexImage2D(target, level, internalformat, width, height, border,
                imageSize, data);
    }

    /** 压缩纹理子区更新（HD 材质包动态图块路径）。 */
    public static void glCompressedTexSubImage2D(int target, int level, int xoffset,
                                                 int yoffset, int width, int height, int format,
                                                 int imageSize, ByteBuffer data) {
        GL13Bridge.glCompressedTexSubImage2D(target, level, xoffset, yoffset, width, height,
                format, imageSize, data);
    }

    // ==================== R5-11 收口：LWJGL2 官方 javadoc 对照补面 ====================
    // legacy.lwjgl.org GL13 javadoc 的缓冲形态不带 imageSize（由 data.remaining()
    // 推断）；旧 mod 编译期绑定该形。既有带 imageSize 形态保留（只加不改）。

    /** R5-11 补面：LWJGL2 官方形态（imageSize 由 data 缓冲推断）。 */
    public static void glCompressedTexImage2D(int target, int level, int internalformat,
                                              int width, int height, int border,
                                              ByteBuffer data) {
        GL13Bridge.glCompressedTexImage2D(target, level, internalformat, width, height, border,
                data);
    }

    /** R5-11 补面：LWJGL2 官方形态（imageSize 由 data 缓冲推断）。 */
    public static void glCompressedTexSubImage2D(int target, int level, int xoffset,
                                                 int yoffset, int width, int height, int format,
                                                 ByteBuffer data) {
        GL13Bridge.glCompressedTexSubImage2D(target, level, xoffset, yoffset, width, height,
                format, data);
    }
}
