package nexus.render.opengl;

import java.nio.ByteBuffer;

/**
 * F12: LWJGL2 org.lwjgl.opengl.GL13 多重纹理方法面（桥接实现）。
 *
 * GL13 在固定管线基础上新增多重纹理单元（旧光影 core / 多层贴图 mod
 * 的标准入口）。转发语义与 GL11Bridge 一致：宿主有 LWJGL3 时经
 * MethodHandle 转发到 org.lwjgl.opengl.GL13C（回落 GL13）；无宿主时
 * GLDispatch 记一次 F12-GL-DEGRADE 后吞掉调用，绝不崩溃。
 */
public final class GL13Bridge {

    private GL13Bridge() {
    }

    /** 激活服务端纹理单元（固定管线多重纹理的核心入口）。 */
    public static void glActiveTexture(int texture) {
        GLDispatch.call(GLDispatch.PROFILE_GL13, "glActiveTexture", texture);
    }

    /** 激活客户端纹理坐标数组单元。 */
    public static void glClientActiveTexture(int texture) {
        GLDispatch.call(GLDispatch.PROFILE_GL13, "glClientActiveTexture", texture);
    }

    public static void glMultiTexCoord2f(int target, float s, float t) {
        GLDispatch.call(GLDispatch.PROFILE_GL13, "glMultiTexCoord2f", target, s, t);
    }

    public static void glMultiTexCoord3f(int target, float s, float t, float r) {
        GLDispatch.call(GLDispatch.PROFILE_GL13, "glMultiTexCoord3f", target, s, t, r);
    }

    public static void glMultiTexCoord4f(int target, float s, float t, float r, float q) {
        GLDispatch.call(GLDispatch.PROFILE_GL13, "glMultiTexCoord4f", target, s, t, r, q);
    }

    /** 压缩纹理上传（LWJGL2 GL13 面：data 为压缩图像字节流）。 */
    public static void glCompressedTexImage2D(int target, int level, int internalformat,
                                              int width, int height, int border, int imageSize,
                                              ByteBuffer data) {
        GLDispatch.call(GLDispatch.PROFILE_GL13, "glCompressedTexImage2D", target, level,
                internalformat, width, height, border, imageSize, data);
    }

    /** R2-2 扩面：压缩纹理子区更新（HD 材质包动态图块路径）。 */
    public static void glCompressedTexSubImage2D(int target, int level, int xoffset, int yoffset,
                                                 int width, int height, int format,
                                                 int imageSize, ByteBuffer data) {
        GLDispatch.call(GLDispatch.PROFILE_GL13, "glCompressedTexSubImage2D", target, level,
                xoffset, yoffset, width, height, format, imageSize, data);
    }

    // ==================== R5-11 收口：LWJGL2 官方 javadoc 对照补面 ====================
    // legacy.lwjgl.org GL13 javadoc 的缓冲形态不带 imageSize（由 data.remaining()
    // 推断）；宿主 LWJGL3 GL13C 同签名直转。既有带 imageSize 形态保留（只加不改）。

    /** LWJGL2 官方形态：压缩纹理上传（imageSize 由 data 缓冲推断）。 */
    public static void glCompressedTexImage2D(int target, int level, int internalformat,
                                              int width, int height, int border,
                                              ByteBuffer data) {
        GLDispatch.call(GLDispatch.PROFILE_GL13, "glCompressedTexImage2D", target, level,
                internalformat, width, height, border, data);
    }

    /** LWJGL2 官方形态：压缩纹理子区更新（imageSize 由 data 缓冲推断）。 */
    public static void glCompressedTexSubImage2D(int target, int level, int xoffset,
                                                 int yoffset, int width, int height, int format,
                                                 ByteBuffer data) {
        GLDispatch.call(GLDispatch.PROFILE_GL13, "glCompressedTexSubImage2D", target, level,
                xoffset, yoffset, width, height, format, data);
    }
}
