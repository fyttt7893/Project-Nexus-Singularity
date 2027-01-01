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
}
