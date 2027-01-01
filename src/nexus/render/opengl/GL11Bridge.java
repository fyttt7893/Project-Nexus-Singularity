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
}
