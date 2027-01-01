package nexus.render.opengl;

import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;

/**
 * F12: LWJGL2 org.lwjgl.opengl.GL11 固定管线方法面（桥接实现）。
 *
 * 每个方法经 GLDispatch 以 MethodHandle 转发到宿主 LWJGL3 的
 * org.lwjgl.opengl.GL11C（缺失时回落 org.lwjgl.opengl.GL11）；宿主无
 * LWJGL（dedicated / headless harness）时调用被降级吞掉——GLDispatch
 * 按方法记一次 F12-GL-DEGRADE WARN，绝不抛出（远古渲染 mod 存活）。
 *
 * 查询类方法在降级路径给"驱动存活"安全缺省：glGetError→GL_NO_ERROR、
 * glGetString→空串（调用方拼接不炸）。
 */
public final class GL11Bridge {

    private GL11Bridge() {
    }

    // ==================== 图元定界 ====================

    public static void glBegin(int mode) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glBegin", mode);
    }

    public static void glEnd() {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glEnd");
    }

    // ==================== 顶点流 ====================

    public static void glVertex2f(float x, float y) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glVertex2f", x, y);
    }

    public static void glVertex2d(double x, double y) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glVertex2d", x, y);
    }

    public static void glVertex2i(int x, int y) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glVertex2i", x, y);
    }

    public static void glVertex3f(float x, float y, float z) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glVertex3f", x, y, z);
    }

    public static void glVertex3d(double x, double y, double z) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glVertex3d", x, y, z);
    }

    public static void glVertex3i(int x, int y, int z) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glVertex3i", x, y, z);
    }

    public static void glVertex4f(float x, float y, float z, float w) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glVertex4f", x, y, z, w);
    }

    public static void glVertex4d(double x, double y, double z, double w) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glVertex4d", x, y, z, w);
    }

    public static void glVertex4i(int x, int y, int z, int w) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glVertex4i", x, y, z, w);
    }

    // ==================== 颜色流 ====================

    public static void glColor3f(float red, float green, float blue) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glColor3f", red, green, blue);
    }

    public static void glColor3d(double red, double green, double blue) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glColor3d", red, green, blue);
    }

    public static void glColor3i(int red, int green, int blue) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glColor3i", red, green, blue);
    }

    public static void glColor3ub(byte red, byte green, byte blue) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glColor3ub", red, green, blue);
    }

    public static void glColor4f(float red, float green, float blue, float alpha) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glColor4f", red, green, blue, alpha);
    }

    public static void glColor4d(double red, double green, double blue, double alpha) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glColor4d", red, green, blue, alpha);
    }

    public static void glColor4i(int red, int green, int blue, int alpha) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glColor4i", red, green, blue, alpha);
    }

    public static void glColor4ub(byte red, byte green, byte blue, byte alpha) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glColor4ub", red, green, blue, alpha);
    }

    // ==================== 纹理坐标 / 法线 ====================

    public static void glTexCoord2f(float s, float t) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glTexCoord2f", s, t);
    }

    public static void glTexCoord2d(double s, double t) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glTexCoord2d", s, t);
    }

    public static void glTexCoord3f(float s, float t, float r) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glTexCoord3f", s, t, r);
    }

    public static void glTexCoord4f(float s, float t, float r, float q) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glTexCoord4f", s, t, r, q);
    }

    public static void glNormal3f(float nx, float ny, float nz) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glNormal3f", nx, ny, nz);
    }

    public static void glNormal3d(double nx, double ny, double nz) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glNormal3d", nx, ny, nz);
    }

    // ==================== 纹理对象 ====================

    public static void glBindTexture(int target, int texture) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glBindTexture", target, texture);
    }

    public static void glTexImage2D(int target, int level, int internalFormat, int width,
                                    int height, int border, int format, int type, ByteBuffer pixels) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glTexImage2D", target, level, internalFormat,
                width, height, border, format, type, pixels);
    }

    public static void glTexImage2D(int target, int level, int internalFormat, int width,
                                    int height, int border, int format, int type, IntBuffer pixels) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glTexImage2D", target, level, internalFormat,
                width, height, border, format, type, pixels);
    }

    public static void glTexParameteri(int target, int pname, int param) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glTexParameteri", target, pname, param);
    }

    // ==================== 矩阵栈 ====================

    public static void glMatrixMode(int mode) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glMatrixMode", mode);
    }

    public static void glLoadIdentity() {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glLoadIdentity");
    }

    public static void glPushMatrix() {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glPushMatrix");
    }

    public static void glPopMatrix() {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glPopMatrix");
    }

    public static void glTranslatef(float x, float y, float z) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glTranslatef", x, y, z);
    }

    public static void glRotatef(float angle, float x, float y, float z) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glRotatef", angle, x, y, z);
    }

    public static void glScalef(float x, float y, float z) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glScalef", x, y, z);
    }

    public static void glOrtho(double left, double right, double bottom, double top,
                               double zNear, double zFar) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glOrtho", left, right, bottom, top,
                zNear, zFar);
    }

    // ==================== 视口 / 清屏 / 状态开关 ====================

    public static void glViewport(int x, int y, int width, int height) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glViewport", x, y, width, height);
    }

    public static void glClear(int mask) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glClear", mask);
    }

    public static void glEnable(int cap) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glEnable", cap);
    }

    public static void glDisable(int cap) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glDisable", cap);
    }

    // ==================== 常用伴随状态 ====================

    public static void glBlendFunc(int sfactor, int dfactor) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glBlendFunc", sfactor, dfactor);
    }

    public static void glShadeModel(int mode) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glShadeModel", mode);
    }

    public static void glLineWidth(float width) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glLineWidth", width);
    }

    public static void glDepthMask(boolean flag) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glDepthMask", flag);
    }

    public static void glDepthFunc(int func) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glDepthFunc", func);
    }

    public static void glAlphaFunc(int func, float ref) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glAlphaFunc", func, ref);
    }

    public static void glScissor(int x, int y, int width, int height) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glScissor", x, y, width, height);
    }

    public static void glColorMask(boolean red, boolean green, boolean blue, boolean alpha) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glColorMask", red, green, blue, alpha);
    }

    public static void glPushAttrib(int mask) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glPushAttrib", mask);
    }

    public static void glPopAttrib() {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glPopAttrib");
    }

    public static void glDrawArrays(int mode, int first, int count) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glDrawArrays", mode, first, count);
    }

    // ==================== 客户端状态数组 ====================

    public static void glEnableClientState(int cap) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glEnableClientState", cap);
    }

    public static void glDisableClientState(int cap) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glDisableClientState", cap);
    }

    public static void glVertexPointer(int size, int type, int stride, FloatBuffer pointer) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glVertexPointer", size, type, stride, pointer);
    }

    public static void glVertexPointer(int size, int type, int stride, ByteBuffer pointer) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glVertexPointer", size, type, stride, pointer);
    }

    public static void glColorPointer(int size, int type, int stride, FloatBuffer pointer) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glColorPointer", size, type, stride, pointer);
    }

    public static void glColorPointer(int size, int type, int stride, ByteBuffer pointer) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glColorPointer", size, type, stride, pointer);
    }

    public static void glNormalPointer(int type, int stride, FloatBuffer pointer) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glNormalPointer", type, stride, pointer);
    }

    public static void glTexCoordPointer(int size, int type, int stride, FloatBuffer pointer) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glTexCoordPointer", size, type, stride, pointer);
    }

    // ==================== 查询（降级路径给安全缺省） ====================

    /** 降级路径返回 GL_NO_ERROR（模组据此走"无错误"分支，循环不中断）。 */
    public static int glGetError() {
        Integer error = GLDispatch.callFor(GLDispatch.PROFILE_GL11, "glGetError",
                Integer.valueOf(GLConstants.GL_NO_ERROR));
        return error.intValue();
    }

    /** 降级路径返回空串（调用方做 trim/contains 拼接不抛 NPE）。 */
    public static String glGetString(int name) {
        String value = GLDispatch.callFor(GLDispatch.PROFILE_GL11, "glGetString", "", name);
        return value == null ? "" : value;
    }

    // ==================== R2-2 扩面：清屏 / 深度 / 面 ====================

    public static void glClearColor(float red, float green, float blue, float alpha) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glClearColor", red, green, blue, alpha);
    }

    public static void glClearDepth(double depth) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glClearDepth", depth);
    }

    public static void glClearStencil(int stencil) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glClearStencil", stencil);
    }

    public static void glDepthRange(double zNear, double zFar) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glDepthRange", zNear, zFar);
    }

    public static void glCullFace(int mode) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glCullFace", mode);
    }

    public static void glPolygonMode(int face, int mode) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glPolygonMode", face, mode);
    }

    // ==================== R2-2 扩面：状态查询 ====================

    /** 能力位查询；降级路径读作 false（旧 mod 的能力分支走保守路径）。 */
    public static boolean glIsEnabled(int cap) {
        Boolean enabled = GLDispatch.callFor(GLDispatch.PROFILE_GL11, "glIsEnabled",
                Boolean.FALSE, cap);
        return enabled != null && enabled.booleanValue();
    }

    /** 整型状态查询：宿主名 glGetIntegerv（LWJGL3）→ glGetInteger（LWJGL2 原生兜底）。 */
    public static void glGetInteger(int pname, java.nio.IntBuffer params) {
        if (GLDispatch.available(GLDispatch.PROFILE_GL11)
                && GLDispatch.call(GLDispatch.PROFILE_GL11, "glGetIntegerv", pname, params)) {
            return;
        }
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glGetInteger", pname, params);
    }

    /** 浮点状态查询：宿主名 glGetFloatv（LWJGL3）→ glGetFloat（LWJGL2 原生兜底）。 */
    public static void glGetFloat(int pname, java.nio.FloatBuffer params) {
        if (GLDispatch.available(GLDispatch.PROFILE_GL11)
                && GLDispatch.call(GLDispatch.PROFILE_GL11, "glGetFloatv", pname, params)) {
            return;
        }
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glGetFloat", pname, params);
    }

    // ==================== R2-2 扩面：纹理对象 ====================

    public static void glGenTextures(java.nio.IntBuffer textures) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glGenTextures", textures);
    }

    public static void glDeleteTextures(java.nio.IntBuffer textures) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glDeleteTextures", textures);
    }

    /** 纹理名有效性；降级路径读作 false。 */
    public static boolean glIsTexture(int texture) {
        Boolean isTexture = GLDispatch.callFor(GLDispatch.PROFILE_GL11, "glIsTexture",
                Boolean.FALSE, texture);
        return isTexture != null && isTexture.booleanValue();
    }

    // ==================== R2-2 扩面：纹理上传 / 纹理环境 ====================

    public static void glTexSubImage2D(int target, int level, int xoffset, int yoffset,
                                       int width, int height, int format, int type,
                                       java.nio.ByteBuffer pixels) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glTexSubImage2D", target, level, xoffset,
                yoffset, width, height, format, type, pixels);
    }

    public static void glCopyTexImage2D(int target, int level, int internalformat, int x, int y,
                                        int width, int height, int border) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glCopyTexImage2D", target, level,
                internalformat, x, y, width, height, border);
    }

    public static void glCopyTexSubImage2D(int target, int level, int xoffset, int yoffset,
                                           int x, int y, int width, int height) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glCopyTexSubImage2D", target, level, xoffset,
                yoffset, x, y, width, height);
    }

    public static void glTexImage1D(int target, int level, int internalformat, int width,
                                    int border, int format, int type, java.nio.ByteBuffer pixels) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glTexImage1D", target, level, internalformat,
                width, border, format, type, pixels);
    }

    public static void glTexEnvi(int target, int pname, int param) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glTexEnvi", target, pname, param);
    }

    public static void glTexEnvf(int target, int pname, float param) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glTexEnvf", target, pname, param);
    }

    // ==================== R2-2 扩面：索引绘制 ====================

    public static void glDrawElements(int mode, int count, int type, java.nio.ByteBuffer indices) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glDrawElements", mode, count, type, indices);
    }

    /** VBO 偏移形态（indices 为缓冲对象内字节偏移）。 */
    public static void glDrawElements(int mode, int count, int type, long indices) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glDrawElements", mode, count, type, indices);
    }

    // ==================== R2-2 扩面：矩阵 ====================

    public static void glFrustum(double left, double right, double bottom, double top,
                                 double zNear, double zFar) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glFrustum", left, right, bottom, top,
                zNear, zFar);
    }

    /** 列主序矩阵装载：宿主名 glLoadMatrixf（LWJGL3）→ glLoadMatrix（LWJGL2 原生兜底）。 */
    public static void glLoadMatrix(java.nio.FloatBuffer m) {
        if (GLDispatch.available(GLDispatch.PROFILE_GL11)
                && GLDispatch.call(GLDispatch.PROFILE_GL11, "glLoadMatrixf", m)) {
            return;
        }
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glLoadMatrix", m);
    }

    /** 列主序矩阵右乘：宿主名 glMultMatrixf（LWJGL3）→ glMultMatrix（LWJGL2 原生兜底）。 */
    public static void glMultMatrix(java.nio.FloatBuffer m) {
        if (GLDispatch.available(GLDispatch.PROFILE_GL11)
                && GLDispatch.call(GLDispatch.PROFILE_GL11, "glMultMatrixf", m)) {
            return;
        }
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glMultMatrix", m);
    }

    // ==================== R2-2 扩面：裁剪平面 ====================

    public static void glClipPlane(int plane, java.nio.DoubleBuffer equation) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glClipPlane", plane, equation);
    }

    // ==================== R2-2 扩面：光照 ====================

    public static void glLighti(int light, int pname, int param) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glLighti", light, pname, param);
    }

    public static void glLightf(int light, int pname, float param) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glLightf", light, pname, param);
    }

    public static void glLight(int light, int pname, java.nio.FloatBuffer params) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glLight", light, pname, params);
    }

    public static void glLightModeli(int pname, int param) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glLightModeli", pname, param);
    }

    public static void glLightModelf(int pname, float param) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glLightModelf", pname, param);
    }

    // ==================== R2-2 扩面：材质 ====================

    public static void glMateriali(int face, int pname, int param) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glMateriali", face, pname, param);
    }

    public static void glMaterialf(int face, int pname, float param) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glMaterialf", face, pname, param);
    }

    public static void glMaterial(int face, int pname, java.nio.FloatBuffer params) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glMaterial", face, pname, params);
    }

    // ==================== R2-2 扩面：雾 ====================

    public static void glFogi(int pname, int param) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glFogi", pname, param);
    }

    public static void glFogf(int pname, float param) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glFogf", pname, param);
    }

    public static void glFog(int pname, java.nio.FloatBuffer params) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glFog", pname, params);
    }

    // ==================== R2-2 扩面：杂项状态 ====================

    public static void glPointSize(float size) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glPointSize", size);
    }

    public static void glLineStipple(int factor, short pattern) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glLineStipple", factor, pattern);
    }

    public static void glPolygonOffset(float factor, float units) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glPolygonOffset", factor, units);
    }

    public static void glHint(int target, int mode) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glHint", target, mode);
    }

    public static void glPixelStorei(int pname, int param) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glPixelStorei", pname, param);
    }

    public static void glReadBuffer(int mode) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glReadBuffer", mode);
    }

    public static void glDrawBuffer(int mode) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glDrawBuffer", mode);
    }

    public static void glPushClientAttrib(int mask) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glPushClientAttrib", mask);
    }

    public static void glPopClientAttrib() {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glPopClientAttrib");
    }

    public static void glFlush() {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glFlush");
    }

    public static void glFinish() {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glFinish");
    }

    // ==================== R2-2 扩面：像素读写 / 字形定位 ====================

    public static void glReadPixels(int x, int y, int width, int height, int format, int type,
                                    java.nio.ByteBuffer pixels) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glReadPixels", x, y, width, height, format,
                type, pixels);
    }

    public static void glGetTexImage(int target, int level, int format, int type,
                                     java.nio.ByteBuffer pixels) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glGetTexImage", target, level, format, type,
                pixels);
    }

    public static void glRasterPos2f(float x, float y) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glRasterPos2f", x, y);
    }

    public static void glRasterPos2i(int x, int y) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glRasterPos2i", x, y);
    }

    public static void glDrawPixels(int width, int height, int format, int type,
                                    java.nio.ByteBuffer pixels) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glDrawPixels", width, height, format, type,
                pixels);
    }

    // ==================== R2-2 扩面：客户端数组补面 ====================

    /** LWJGL2 byte 数据布尔形态：unsigned 折叠为 GL_UNSIGNED_BYTE/GL_BYTE 后转发。 */
    public static void glVertexPointer(int size, boolean unsigned, int stride,
                                       java.nio.ByteBuffer pointer) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glVertexPointer", size,
                unsigned ? GLConstants.GL_UNSIGNED_BYTE : GLConstants.GL_BYTE, stride, pointer);
    }

    /** VBO 偏移形态（pointer 为缓冲对象内字节偏移）。 */
    public static void glVertexPointer(int size, int type, int stride, long pointer) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glVertexPointer", size, type, stride, pointer);
    }

    /** LWJGL2 byte 数据布尔形态：unsigned 折叠为 GL_UNSIGNED_BYTE/GL_BYTE 后转发。 */
    public static void glColorPointer(int size, boolean unsigned, int stride,
                                      java.nio.ByteBuffer pointer) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glColorPointer", size,
                unsigned ? GLConstants.GL_UNSIGNED_BYTE : GLConstants.GL_BYTE, stride, pointer);
    }

    /** VBO 偏移形态（pointer 为缓冲对象内字节偏移）。 */
    public static void glColorPointer(int size, int type, int stride, long pointer) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glColorPointer", size, type, stride, pointer);
    }

    public static void glNormalPointer(int type, int stride, java.nio.ByteBuffer pointer) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glNormalPointer", type, stride, pointer);
    }

    /** LWJGL2 byte 数据布尔形态：unsigned 折叠为 GL_UNSIGNED_BYTE/GL_BYTE 后转发。 */
    public static void glNormalPointer(boolean unsigned, int stride,
                                       java.nio.ByteBuffer pointer) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glNormalPointer",
                unsigned ? GLConstants.GL_UNSIGNED_BYTE : GLConstants.GL_BYTE, stride, pointer);
    }

    /** VBO 偏移形态（pointer 为缓冲对象内字节偏移）。 */
    public static void glNormalPointer(int type, int stride, long pointer) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glNormalPointer", type, stride, pointer);
    }

    public static void glTexCoordPointer(int size, int type, int stride,
                                         java.nio.ByteBuffer pointer) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glTexCoordPointer", size, type, stride,
                pointer);
    }

    /** LWJGL2 byte 数据布尔形态：unsigned 折叠为 GL_UNSIGNED_BYTE/GL_BYTE 后转发。 */
    public static void glTexCoordPointer(int size, boolean unsigned, int stride,
                                          java.nio.ByteBuffer pointer) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glTexCoordPointer", size,
                unsigned ? GLConstants.GL_UNSIGNED_BYTE : GLConstants.GL_BYTE, stride, pointer);
    }

    /** VBO 偏移形态（pointer 为缓冲对象内字节偏移）。 */
    public static void glTexCoordPointer(int size, int type, int stride, long pointer) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glTexCoordPointer", size, type, stride,
                pointer);
    }

    // ==================== R4-11 扩面：模板面（GAP #1）====================

    public static void glStencilOp(int sfail, int dpfail, int dppass) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glStencilOp", sfail, dpfail, dppass);
    }

    public static void glStencilFunc(int func, int ref, int mask) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glStencilFunc", func, ref, mask);
    }

    public static void glStencilMask(int mask) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glStencilMask", mask);
    }

    // ==================== R4-11 扩面：glRect 族（GAP #2）====================

    public static void glRectd(double x1, double y1, double x2, double y2) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glRectd", x1, y1, x2, y2);
    }

    public static void glRectf(float x1, float y1, float x2, float y2) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glRectf", x1, y1, x2, y2);
    }

    public static void glRecti(int x1, int y1, int x2, int y2) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glRecti", x1, y1, x2, y2);
    }

    public static void glRects(short x1, short y1, short x2, short y2) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glRects", x1, y1, x2, y2);
    }

    /** 缓冲形态（LWJGL2 名 glRectd）：宿主名 glRectdv（LWJGL3）→ glRectd（LWJGL2 原生兜底）。 */
    public static void glRectd(java.nio.DoubleBuffer buffer) {
        if (GLDispatch.available(GLDispatch.PROFILE_GL11)
                && GLDispatch.call(GLDispatch.PROFILE_GL11, "glRectdv", buffer)) {
            return;
        }
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glRectd", buffer);
    }

    /** 缓冲形态：宿主名 glRectfv（LWJGL3）→ glRectf（LWJGL2 原生兜底）。 */
    public static void glRectf(java.nio.FloatBuffer buffer) {
        if (GLDispatch.available(GLDispatch.PROFILE_GL11)
                && GLDispatch.call(GLDispatch.PROFILE_GL11, "glRectfv", buffer)) {
            return;
        }
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glRectf", buffer);
    }

    /** 缓冲形态：宿主名 glRectiv（LWJGL3）→ glRecti（LWJGL2 原生兜底）。 */
    public static void glRecti(java.nio.IntBuffer buffer) {
        if (GLDispatch.available(GLDispatch.PROFILE_GL11)
                && GLDispatch.call(GLDispatch.PROFILE_GL11, "glRectiv", buffer)) {
            return;
        }
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glRecti", buffer);
    }

    /** 缓冲形态：宿主名 glRectsv（LWJGL3）→ glRects（LWJGL2 原生兜底）。 */
    public static void glRects(java.nio.ShortBuffer buffer) {
        if (GLDispatch.available(GLDispatch.PROFILE_GL11)
                && GLDispatch.call(GLDispatch.PROFILE_GL11, "glRectsv", buffer)) {
            return;
        }
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glRects", buffer);
    }

    // ==================== R4-11 扩面：法线详面（GAP #3）====================

    public static void glNormal3b(byte nx, byte ny, byte nz) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glNormal3b", nx, ny, nz);
    }

    public static void glNormal3s(short nx, short ny, short nz) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glNormal3s", nx, ny, nz);
    }

    public static void glNormal3i(int nx, int ny, int nz) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glNormal3i", nx, ny, nz);
    }

    // ==================== R4-11 扩面：光栅定位详面（GAP #4）====================

    public static void glRasterPos2d(double x, double y) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glRasterPos2d", x, y);
    }

    public static void glRasterPos2s(short x, short y) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glRasterPos2s", x, y);
    }

    public static void glRasterPos3d(double x, double y, double z) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glRasterPos3d", x, y, z);
    }

    public static void glRasterPos3f(float x, float y, float z) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glRasterPos3f", x, y, z);
    }

    public static void glRasterPos3i(int x, int y, int z) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glRasterPos3i", x, y, z);
    }

    public static void glRasterPos3s(short x, short y, short z) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glRasterPos3s", x, y, z);
    }

    public static void glRasterPos4d(double x, double y, double z, double w) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glRasterPos4d", x, y, z, w);
    }

    public static void glRasterPos4f(float x, float y, float z, float w) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glRasterPos4f", x, y, z, w);
    }

    public static void glRasterPos4i(int x, int y, int z, int w) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glRasterPos4i", x, y, z, w);
    }

    public static void glRasterPos4s(short x, short y, short z, short w) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glRasterPos4s", x, y, z, w);
    }

    // ==================== R4-11 扩面：纹理坐标详面（GAP #5）====================

    public static void glTexCoord1d(double s) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glTexCoord1d", s);
    }

    public static void glTexCoord1f(float s) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glTexCoord1f", s);
    }

    public static void glTexCoord1i(int s) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glTexCoord1i", s);
    }

    public static void glTexCoord1s(short s) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glTexCoord1s", s);
    }

    public static void glTexCoord2i(int s, int t) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glTexCoord2i", s, t);
    }

    public static void glTexCoord2s(short s, short t) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glTexCoord2s", s, t);
    }

    public static void glTexCoord3d(double s, double t, double r) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glTexCoord3d", s, t, r);
    }

    public static void glTexCoord3i(int s, int t, int r) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glTexCoord3i", s, t, r);
    }

    public static void glTexCoord3s(short s, short t, short r) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glTexCoord3s", s, t, r);
    }

    public static void glTexCoord4d(double s, double t, double r, double q) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glTexCoord4d", s, t, r, q);
    }

    public static void glTexCoord4i(int s, int t, int r, int q) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glTexCoord4i", s, t, r, q);
    }

    public static void glTexCoord4s(short s, short t, short r, short q) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glTexCoord4s", s, t, r, q);
    }

    // ==================== R4-11 扩面：双精度矩阵族（GAP #6）====================

    public static void glRotated(double angle, double x, double y, double z) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glRotated", angle, x, y, z);
    }

    public static void glScaled(double x, double y, double z) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glScaled", x, y, z);
    }

    public static void glTranslated(double x, double y, double z) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glTranslated", x, y, z);
    }

    public static void glLoadMatrixd(java.nio.DoubleBuffer m) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glLoadMatrixd", m);
    }

    public static void glMultMatrixd(java.nio.DoubleBuffer m) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glMultMatrixd", m);
    }

    // ==================== R4-11 扩面：纹理参数补面（GAP #7）====================

    public static void glTexParameterf(int target, int pname, float param) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glTexParameterf", target, pname, param);
    }

    /** 向量形态：宿主名 glTexParameterfv（LWJGL3）→ glTexParameter（LWJGL2 原生兜底）。 */
    public static void glTexParameter(int target, int pname, java.nio.FloatBuffer params) {
        if (GLDispatch.available(GLDispatch.PROFILE_GL11)
                && GLDispatch.call(GLDispatch.PROFILE_GL11, "glTexParameterfv", target, pname,
                        params)) {
            return;
        }
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glTexParameter", target, pname, params);
    }

    // ==================== R4-11 扩面：纹理坐标生成族（GAP #8）====================

    public static void glTexGeni(int coord, int pname, int param) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glTexGeni", coord, pname, param);
    }

    public static void glTexGenf(int coord, int pname, float param) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glTexGenf", coord, pname, param);
    }

    /** 向量形态：宿主名 glTexGenfv（LWJGL3）→ glTexGen（LWJGL2 原生兜底）。 */
    public static void glTexGen(int coord, int pname, java.nio.FloatBuffer params) {
        if (GLDispatch.available(GLDispatch.PROFILE_GL11)
                && GLDispatch.call(GLDispatch.PROFILE_GL11, "glTexGenfv", coord, pname, params)) {
            return;
        }
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glTexGen", coord, pname, params);
    }

    /** 向量形态：宿主名 glTexGeniv（LWJGL3）→ glTexGen（LWJGL2 原生兜底）。 */
    public static void glTexGen(int coord, int pname, java.nio.IntBuffer params) {
        if (GLDispatch.available(GLDispatch.PROFILE_GL11)
                && GLDispatch.call(GLDispatch.PROFILE_GL11, "glTexGeniv", coord, pname, params)) {
            return;
        }
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glTexGen", coord, pname, params);
    }

    // ==================== R4-11 扩面：逐元/像素复制/交叉数组（GAP #9）====================

    public static void glLogicOp(int opcode) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glLogicOp", opcode);
    }

    public static void glCopyPixels(int x, int y, int width, int height, int type) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glCopyPixels", x, y, width, height, type);
    }

    public static void glArrayElement(int i) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glArrayElement", i);
    }

    public static void glInterleavedArrays(int format, int stride,
                                          java.nio.FloatBuffer pointer) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glInterleavedArrays", format, stride, pointer);
    }

    public static void glInterleavedArrays(int format, int stride,
                                          java.nio.ByteBuffer pointer) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glInterleavedArrays", format, stride, pointer);
    }

    // ==================== R4-11 扩面：求值器族（GAP #10，GLU NURBS 旧路径）====================

    public static void glMap1d(int target, double u1, double u2, int stride, int order,
                               java.nio.DoubleBuffer points) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glMap1d", target, u1, u2, stride, order,
                points);
    }

    public static void glMap1f(int target, float u1, float u2, int stride, int order,
                               java.nio.FloatBuffer points) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glMap1f", target, u1, u2, stride, order,
                points);
    }

    public static void glMap2d(int target, double u1, double u2, int ustride, int uorder,
                               double v1, double v2, int vstride, int vorder,
                               java.nio.DoubleBuffer points) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glMap2d", target, u1, u2, ustride, uorder,
                v1, v2, vstride, vorder, points);
    }

    public static void glMap2f(int target, float u1, float u2, int ustride, int uorder,
                               float v1, float v2, int vstride, int vorder,
                               java.nio.FloatBuffer points) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glMap2f", target, u1, u2, ustride, uorder,
                v1, v2, vstride, vorder, points);
    }

    public static void glEvalCoord1d(double u) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glEvalCoord1d", u);
    }

    public static void glEvalCoord1f(float u) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glEvalCoord1f", u);
    }

    public static void glEvalCoord2d(double u, double v) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glEvalCoord2d", u, v);
    }

    public static void glEvalCoord2f(float u, float v) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glEvalCoord2f", u, v);
    }

    public static void glMapGrid1d(int un, double u1, double u2) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glMapGrid1d", un, u1, u2);
    }

    public static void glMapGrid1f(int un, float u1, float u2) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glMapGrid1f", un, u1, u2);
    }

    public static void glMapGrid2d(int un, double u1, double u2, int vn, double v1, double v2) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glMapGrid2d", un, u1, u2, vn, v1, v2);
    }

    public static void glMapGrid2f(int un, float u1, float u2, int vn, float v1, float v2) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glMapGrid2f", un, u1, u2, vn, v1, v2);
    }

    // ==================== R4-11 扩面：拾取名族（GAP #11，GL_SELECT 旧拾取路径）====================

    /** 降级路径返回 0（无命中记录——旧 mod 拾取分支走"无命中"保守路径）。 */
    public static int glRenderMode(int mode) {
        Integer hits = GLDispatch.callFor(GLDispatch.PROFILE_GL11, "glRenderMode",
                Integer.valueOf(0), mode);
        return hits.intValue();
    }

    public static void glSelectBuffer(java.nio.IntBuffer buffer) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glSelectBuffer", buffer);
    }

    public static void glInitNames() {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glInitNames");
    }

    public static void glLoadName(int name) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glLoadName", name);
    }

    public static void glPushName(int name) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glPushName", name);
    }

    public static void glPopName() {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glPopName");
    }

    public static void glFeedbackBuffer(int type, java.nio.FloatBuffer buffer) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glFeedbackBuffer", type, buffer);
    }

    public static void glPassThrough(float token) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glPassThrough", token);
    }

    // ==================== R4-11 扩面：状态查询补面（GAP #12）====================

    /** 布尔状态查询：宿主名 glGetBooleanv（LWJGL3）→ glGetBoolean（LWJGL2 原生兜底）。 */
    public static void glGetBoolean(int pname, java.nio.ByteBuffer params) {
        if (GLDispatch.available(GLDispatch.PROFILE_GL11)
                && GLDispatch.call(GLDispatch.PROFILE_GL11, "glGetBooleanv", pname, params)) {
            return;
        }
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glGetBoolean", pname, params);
    }

    /** 双精度状态查询：宿主名 glGetDoublev（LWJGL3）→ glGetDouble（LWJGL2 原生兜底）。 */
    public static void glGetDouble(int pname, java.nio.DoubleBuffer params) {
        if (GLDispatch.available(GLDispatch.PROFILE_GL11)
                && GLDispatch.call(GLDispatch.PROFILE_GL11, "glGetDoublev", pname, params)) {
            return;
        }
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glGetDouble", pname, params);
    }

    public static void glGetClipPlane(int plane, java.nio.DoubleBuffer equation) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glGetClipPlane", plane, equation);
    }

    // ==================== R4-11 扩面：像素传输族（GAP #13）====================

    public static void glPixelTransferf(int pname, float param) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glPixelTransferf", pname, param);
    }

    public static void glPixelTransferi(int pname, int param) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glPixelTransferi", pname, param);
    }

    public static void glPixelZoom(float xfactor, float yfactor) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glPixelZoom", xfactor, yfactor);
    }

    /** 浮点像素映射：宿主名 glPixelMapfv（LWJGL3）→ glPixelMap（LWJGL2 原生兜底）。 */
    public static void glPixelMap(int map, java.nio.FloatBuffer values) {
        if (GLDispatch.available(GLDispatch.PROFILE_GL11)
                && GLDispatch.call(GLDispatch.PROFILE_GL11, "glPixelMapfv", map, values)) {
            return;
        }
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glPixelMap", map, values);
    }

    /** 整型像素映射：宿主名 glPixelMapuiv（LWJGL3）→ glPixelMap（LWJGL2 原生兜底）。 */
    public static void glPixelMap(int map, java.nio.IntBuffer values) {
        if (GLDispatch.available(GLDispatch.PROFILE_GL11)
                && GLDispatch.call(GLDispatch.PROFILE_GL11, "glPixelMapuiv", map, values)) {
            return;
        }
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glPixelMap", map, values);
    }

    /** 短整型像素映射：宿主名 glPixelMapusv（LWJGL3）→ glPixelMap（LWJGL2 原生兜底）。 */
    public static void glPixelMap(int map, java.nio.ShortBuffer values) {
        if (GLDispatch.available(GLDispatch.PROFILE_GL11)
                && GLDispatch.call(GLDispatch.PROFILE_GL11, "glPixelMapusv", map, values)) {
            return;
        }
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glPixelMap", map, values);
    }

    // ==================== R4-11 扩面：边缘/索引时代族（GAP #14）====================

    public static void glEdgeFlag(boolean flag) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glEdgeFlag", flag);
    }

    public static void glIndexMask(int mask) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glIndexMask", mask);
    }

    public static void glIndexd(double c) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glIndexd", c);
    }

    public static void glIndexf(float c) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glIndexf", c);
    }

    public static void glIndexi(int c) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glIndexi", c);
    }

    public static void glIndexs(short c) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glIndexs", c);
    }

    public static void glClearIndex(float c) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glClearIndex", c);
    }

    public static void glAccum(int op, float value) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glAccum", op, value);
    }

    // ==================== R4-11 扩面：缓冲变体族（GAP #15）====================

    public static void glDrawElements(int mode, int count, int type,
                                      java.nio.ShortBuffer indices) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glDrawElements", mode, count, type, indices);
    }

    public static void glDrawElements(int mode, int count, int type,
                                      java.nio.IntBuffer indices) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glDrawElements", mode, count, type, indices);
    }

    public static void glDrawElements(int mode, int count, int type,
                                      java.nio.FloatBuffer indices) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glDrawElements", mode, count, type, indices);
    }

    public static void glReadPixels(int x, int y, int width, int height, int format, int type,
                                    java.nio.IntBuffer pixels) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glReadPixels", x, y, width, height, format,
                type, pixels);
    }

    public static void glReadPixels(int x, int y, int width, int height, int format, int type,
                                    java.nio.ShortBuffer pixels) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glReadPixels", x, y, width, height, format,
                type, pixels);
    }

    public static void glReadPixels(int x, int y, int width, int height, int format, int type,
                                    java.nio.FloatBuffer pixels) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glReadPixels", x, y, width, height, format,
                type, pixels);
    }

    public static void glReadPixels(int x, int y, int width, int height, int format, int type,
                                    java.nio.DoubleBuffer pixels) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glReadPixels", x, y, width, height, format,
                type, pixels);
    }

    public static void glGetTexImage(int target, int level, int format, int type,
                                    java.nio.IntBuffer pixels) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glGetTexImage", target, level, format, type,
                pixels);
    }

    public static void glGetTexImage(int target, int level, int format, int type,
                                    java.nio.ShortBuffer pixels) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glGetTexImage", target, level, format, type,
                pixels);
    }

    public static void glGetTexImage(int target, int level, int format, int type,
                                    java.nio.FloatBuffer pixels) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glGetTexImage", target, level, format, type,
                pixels);
    }

    public static void glGetTexImage(int target, int level, int format, int type,
                                    java.nio.DoubleBuffer pixels) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glGetTexImage", target, level, format, type,
                pixels);
    }

    public static void glVertex2s(short x, short y) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glVertex2s", x, y);
    }

    public static void glVertex3s(short x, short y, short z) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glVertex3s", x, y, z);
    }

    public static void glVertex4s(short x, short y, short z, short w) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glVertex4s", x, y, z, w);
    }

    public static void glColor3b(byte red, byte green, byte blue) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glColor3b", red, green, blue);
    }

    public static void glColor3s(short red, short green, short blue) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glColor3s", red, green, blue);
    }

    public static void glColor3ui(int red, int green, int blue) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glColor3ui", red, green, blue);
    }

    public static void glColor3us(short red, short green, short blue) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glColor3us", red, green, blue);
    }

    public static void glColor4b(byte red, byte green, byte blue, byte alpha) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glColor4b", red, green, blue, alpha);
    }

    public static void glColor4s(short red, short green, short blue, short alpha) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glColor4s", red, green, blue, alpha);
    }

    public static void glColor4ui(int red, int green, int blue, int alpha) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glColor4ui", red, green, blue, alpha);
    }

    public static void glColor4us(short red, short green, short blue, short alpha) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glColor4us", red, green, blue, alpha);
    }

    // ==================== R5-11 收口：LWJGL2 官方 javadoc 对照补面 ====================
    // 对照 legacy.lwjgl.org GL11 javadoc（317 签名全量提取 + 15 方法抽样）发现的
    // 真缺口：单整参索引绘制 / 类型推断客户端数组 / glPixelMapu 名族——均为
    // MC 1.7-1.12 旧渲染 mod 编译期绑定的 LWJGL2 真实字形（无它们则
    // NoSuchMethodError）。既有形态全部保留（只加不改），本节仅补 LWJGL2 面。

    /** LWJGL2 索引绘制缓冲形态（宿主按缓冲元素推断 GL_UNSIGNED_BYTE）。 */
    public static void glDrawElements(int mode, java.nio.ByteBuffer indices) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glDrawElements", mode, indices);
    }

    /** LWJGL2 索引绘制缓冲形态（推断 GL_UNSIGNED_INT——MC 1.7-1.8 Tessellator 热路径）。 */
    public static void glDrawElements(int mode, java.nio.IntBuffer indices) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glDrawElements", mode, indices);
    }

    /** LWJGL2 索引绘制缓冲形态（推断 GL_UNSIGNED_SHORT）。 */
    public static void glDrawElements(int mode, java.nio.ShortBuffer indices) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glDrawElements", mode, indices);
    }

    /** LWJGL2 类型推断形态（FloatBuffer → GL_FLOAT）。 */
    public static void glVertexPointer(int size, int stride, java.nio.FloatBuffer pointer) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glVertexPointer", size,
                GLConstants.GL_FLOAT, stride, pointer);
    }

    /** LWJGL2 类型推断形态（DoubleBuffer → GL_DOUBLE）。 */
    public static void glVertexPointer(int size, int stride, java.nio.DoubleBuffer pointer) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glVertexPointer", size,
                GLConstants.GL_DOUBLE, stride, pointer);
    }

    /** LWJGL2 类型推断形态（IntBuffer → GL_INT）。 */
    public static void glVertexPointer(int size, int stride, java.nio.IntBuffer pointer) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glVertexPointer", size,
                GLConstants.GL_INT, stride, pointer);
    }

    /** LWJGL2 类型推断形态（ShortBuffer → GL_SHORT）。 */
    public static void glVertexPointer(int size, int stride, java.nio.ShortBuffer pointer) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glVertexPointer", size,
                GLConstants.GL_SHORT, stride, pointer);
    }

    /** LWJGL2 类型推断形态（FloatBuffer → GL_FLOAT）。 */
    public static void glColorPointer(int size, int stride, java.nio.FloatBuffer pointer) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glColorPointer", size,
                GLConstants.GL_FLOAT, stride, pointer);
    }

    /** LWJGL2 类型推断形态（DoubleBuffer → GL_DOUBLE）。 */
    public static void glColorPointer(int size, int stride, java.nio.DoubleBuffer pointer) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glColorPointer", size,
                GLConstants.GL_DOUBLE, stride, pointer);
    }

    /** LWJGL2 类型推断形态（ByteBuffer → GL_UNSIGNED_BYTE）。 */
    public static void glNormalPointer(int stride, java.nio.ByteBuffer pointer) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glNormalPointer",
                GLConstants.GL_UNSIGNED_BYTE, stride, pointer);
    }

    /** LWJGL2 类型推断形态（FloatBuffer → GL_FLOAT）。 */
    public static void glNormalPointer(int stride, java.nio.FloatBuffer pointer) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glNormalPointer",
                GLConstants.GL_FLOAT, stride, pointer);
    }

    /** LWJGL2 类型推断形态（DoubleBuffer → GL_DOUBLE；宿主缺该形则降级吞掉）。 */
    public static void glNormalPointer(int stride, java.nio.DoubleBuffer pointer) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glNormalPointer",
                GLConstants.GL_DOUBLE, stride, pointer);
    }

    /** LWJGL2 类型推断形态（IntBuffer → GL_INT）。 */
    public static void glNormalPointer(int stride, java.nio.IntBuffer pointer) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glNormalPointer",
                GLConstants.GL_INT, stride, pointer);
    }

    /** LWJGL2 类型推断形态（FloatBuffer → GL_FLOAT）。 */
    public static void glTexCoordPointer(int size, int stride, java.nio.FloatBuffer pointer) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glTexCoordPointer", size,
                GLConstants.GL_FLOAT, stride, pointer);
    }

    /** LWJGL2 类型推断形态（DoubleBuffer → GL_DOUBLE）。 */
    public static void glTexCoordPointer(int size, int stride, java.nio.DoubleBuffer pointer) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glTexCoordPointer", size,
                GLConstants.GL_DOUBLE, stride, pointer);
    }

    /** LWJGL2 类型推断形态（IntBuffer → GL_INT）。 */
    public static void glTexCoordPointer(int size, int stride, java.nio.IntBuffer pointer) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glTexCoordPointer", size,
                GLConstants.GL_INT, stride, pointer);
    }

    /** LWJGL2 类型推断形态（ShortBuffer → GL_SHORT）。 */
    public static void glTexCoordPointer(int size, int stride, java.nio.ShortBuffer pointer) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glTexCoordPointer", size,
                GLConstants.GL_SHORT, stride, pointer);
    }

    /** LWJGL2 官方名（整型像素映射）：宿主名 glPixelMapuiv（LWJGL3）→ glPixelMapu（LWJGL2 原生兜底）。 */
    public static void glPixelMapu(int map, java.nio.IntBuffer values) {
        if (GLDispatch.available(GLDispatch.PROFILE_GL11)
                && GLDispatch.call(GLDispatch.PROFILE_GL11, "glPixelMapuiv", map, values)) {
            return;
        }
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glPixelMapu", map, values);
    }

    /** LWJGL2 官方名（短整型像素映射）：宿主名 glPixelMapusv（LWJGL3）→ glPixelMapu（LWJGL2 原生兜底）。 */
    public static void glPixelMapu(int map, java.nio.ShortBuffer values) {
        if (GLDispatch.available(GLDispatch.PROFILE_GL11)
                && GLDispatch.call(GLDispatch.PROFILE_GL11, "glPixelMapusv", map, values)) {
            return;
        }
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glPixelMapu", map, values);
    }
}
