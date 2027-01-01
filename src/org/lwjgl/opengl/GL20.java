package org.lwjgl.opengl;

import nexus.render.opengl.GL20Bridge;
import nexus.render.opengl.GLConstants;
import nexus.render.opengl.LWJGL2Shim;
import nexus.render.opengl.OpenGLRendererBridge;

import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;

/**
 * F12/R2-2: LWJGL2 org.lwjgl.opengl.GL20 影子垫片（mod 舱可见面）。
 *
 * 旧光影 core（GLSL 1.x 时代 shader mod）静态引用 org.lwjgl.opengl.GL20
 * 管理着色器/程序对象。方法面与 LWJGL2 原生 API 同签名（矩阵/数组
 * uniform 用 LWJGL2 命名 glUniformMatrix4 / glUniform1 等），方法体一行
 * 委托 nexus.render.opengl.GL20Bridge——宿主有 LWJGL3 时按宿主名
 *（glUniformMatrix4fv / glUniform1iv …）转发到 GL20C（GL20 兜底），
 * 无宿主时每方法一次 F12-GL-DEGRADE 后安全吞掉；状态查询降级缺省按
 * "成功/未找到"语义（GL_TRUE / -1 / 0）。
 * GL_ 常量从 GLConstants 转发（Khronos 规范值，LWJGL2/3 一致）。
 * LWJGL2 同构继承：GL20 extends GL13 extends GL11（静态面全量可达）。
 */
public final class GL20 extends GL13 {

    static {
        OpenGLRendererBridge.noteLegacyResolution("org.lwjgl.opengl.GL20");
    }

    private GL20() {
    }

    // ==================== 布尔 ====================
    public static final int GL_FALSE = GLConstants.GL_FALSE;
    public static final int GL_TRUE = GLConstants.GL_TRUE;

    // ==================== 着色器 / 程序 ====================
    public static final int GL_VERTEX_SHADER = GLConstants.GL_VERTEX_SHADER;
    public static final int GL_FRAGMENT_SHADER = GLConstants.GL_FRAGMENT_SHADER;
    public static final int GL_SHADER_TYPE = GLConstants.GL_SHADER_TYPE;
    public static final int GL_COMPILE_STATUS = GLConstants.GL_COMPILE_STATUS;
    public static final int GL_LINK_STATUS = GLConstants.GL_LINK_STATUS;
    public static final int GL_VALIDATE_STATUS = GLConstants.GL_VALIDATE_STATUS;
    public static final int GL_INFO_LOG_LENGTH = GLConstants.GL_INFO_LOG_LENGTH;
    public static final int GL_SHADING_LANGUAGE_VERSION = GLConstants.GL_SHADING_LANGUAGE_VERSION;
    public static final int GL_DELETE_STATUS = GLConstants.GL_DELETE_STATUS;
    public static final int GL_ATTACHED_SHADERS = GLConstants.GL_ATTACHED_SHADERS;
    public static final int GL_ACTIVE_UNIFORMS = GLConstants.GL_ACTIVE_UNIFORMS;
    public static final int GL_ACTIVE_UNIFORM_MAX_LENGTH = GLConstants.GL_ACTIVE_UNIFORM_MAX_LENGTH;
    public static final int GL_SHADER_SOURCE_LENGTH = GLConstants.GL_SHADER_SOURCE_LENGTH;
    public static final int GL_ACTIVE_ATTRIBUTES = GLConstants.GL_ACTIVE_ATTRIBUTES;
    public static final int GL_ACTIVE_ATTRIBUTE_MAX_LENGTH =
            GLConstants.GL_ACTIVE_ATTRIBUTE_MAX_LENGTH;
    public static final int GL_CURRENT_PROGRAM = GLConstants.GL_CURRENT_PROGRAM;

    // ==================== 着色器对象 ====================

    public static int glCreateShader(int type) {
        return GL20Bridge.glCreateShader(type);
    }

    public static void glShaderSource(int shader, CharSequence source) {
        GL20Bridge.glShaderSource(shader, source);
    }

    public static void glShaderSource(int shader, ByteBuffer source) {
        GL20Bridge.glShaderSource(shader, source);
    }

    public static void glCompileShader(int shader) {
        GL20Bridge.glCompileShader(shader);
    }

    public static int glGetShaderi(int shader, int pname) {
        return GL20Bridge.glGetShaderi(shader, pname);
    }

    public static void glDeleteShader(int shader) {
        GL20Bridge.glDeleteShader(shader);
    }

    public static String glGetShaderInfoLog(int shader, int maxLength) {
        return GL20Bridge.glGetShaderInfoLog(shader, maxLength);
    }

    public static String glGetShaderInfoLog(int shader) {
        return GL20Bridge.glGetShaderInfoLog(shader);
    }

    // ==================== 程序对象 ====================

    public static int glCreateProgram() {
        return GL20Bridge.glCreateProgram();
    }

    public static void glAttachShader(int program, int shader) {
        GL20Bridge.glAttachShader(program, shader);
    }

    public static void glDetachShader(int program, int shader) {
        GL20Bridge.glDetachShader(program, shader);
    }

    public static void glLinkProgram(int program) {
        GL20Bridge.glLinkProgram(program);
    }

    public static void glValidateProgram(int program) {
        GL20Bridge.glValidateProgram(program);
    }

    public static int glGetProgrami(int program, int pname) {
        return GL20Bridge.glGetProgrami(program, pname);
    }

    public static void glDeleteProgram(int program) {
        GL20Bridge.glDeleteProgram(program);
    }

    public static void glUseProgram(int program) {
        GL20Bridge.glUseProgram(program);
    }

    public static String glGetProgramInfoLog(int program, int maxLength) {
        return GL20Bridge.glGetProgramInfoLog(program, maxLength);
    }

    public static String glGetProgramInfoLog(int program) {
        return GL20Bridge.glGetProgramInfoLog(program);
    }

    // ==================== uniform / attrib ====================

    public static int glGetUniformLocation(int program, CharSequence name) {
        return GL20Bridge.glGetUniformLocation(program, name);
    }

    public static int glGetUniformLocation(int program, ByteBuffer name) {
        return GL20Bridge.glGetUniformLocation(program, name);
    }

    public static int glGetAttribLocation(int program, CharSequence name) {
        return GL20Bridge.glGetAttribLocation(program, name);
    }

    public static int glGetAttribLocation(int program, ByteBuffer name) {
        return GL20Bridge.glGetAttribLocation(program, name);
    }

    public static void glBindAttribLocation(int program, int index, CharSequence name) {
        GL20Bridge.glBindAttribLocation(program, index, name);
    }

    public static void glBindAttribLocation(int program, int index, ByteBuffer name) {
        GL20Bridge.glBindAttribLocation(program, index, name);
    }

    public static void glUniform1i(int location, int value) {
        GL20Bridge.glUniform1i(location, value);
    }

    public static void glUniform1f(int location, float value) {
        GL20Bridge.glUniform1f(location, value);
    }

    public static void glUniform2f(int location, float x, float y) {
        GL20Bridge.glUniform2f(location, x, y);
    }

    public static void glUniform3f(int location, float x, float y, float z) {
        GL20Bridge.glUniform3f(location, x, y, z);
    }

    public static void glUniform4f(int location, float x, float y, float z, float w) {
        GL20Bridge.glUniform4f(location, x, y, z, w);
    }

    public static void glUniform1(int location, IntBuffer values) {
        GL20Bridge.glUniform1(location, values);
    }

    public static void glUniform2(int location, IntBuffer values) {
        GL20Bridge.glUniform2(location, values);
    }

    public static void glUniform3(int location, IntBuffer values) {
        GL20Bridge.glUniform3(location, values);
    }

    public static void glUniform4(int location, IntBuffer values) {
        GL20Bridge.glUniform4(location, values);
    }

    public static void glUniform1(int location, FloatBuffer values) {
        GL20Bridge.glUniform1(location, values);
    }

    public static void glUniform2(int location, FloatBuffer values) {
        GL20Bridge.glUniform2(location, values);
    }

    public static void glUniform3(int location, FloatBuffer values) {
        GL20Bridge.glUniform3(location, values);
    }

    public static void glUniform4(int location, FloatBuffer values) {
        GL20Bridge.glUniform4(location, values);
    }

    public static void glUniformMatrix2(int location, boolean transpose, FloatBuffer matrices) {
        GL20Bridge.glUniformMatrix2(location, transpose, matrices);
    }

    public static void glUniformMatrix3(int location, boolean transpose, FloatBuffer matrices) {
        GL20Bridge.glUniformMatrix3(location, transpose, matrices);
    }

    public static void glUniformMatrix4(int location, boolean transpose, FloatBuffer matrices) {
        GL20Bridge.glUniformMatrix4(location, transpose, matrices);
    }

    /**
     * R3-3 补面：宿主名形态（LWJGL3 GL20C 命名；LWJGL2 mod 惯用
     * glUniformMatrix4，本垫片两名齐备），一行委托 GL20Bridge 同名方法。
     */
    public static void glUniformMatrix4fv(int location, boolean transpose, FloatBuffer matrices) {
        GL20Bridge.glUniformMatrix4fv(location, transpose, matrices);
    }

    // ==================== 顶点属性 ====================

    public static void glEnableVertexAttribArray(int index) {
        GL20Bridge.glEnableVertexAttribArray(index);
    }

    public static void glDisableVertexAttribArray(int index) {
        GL20Bridge.glDisableVertexAttribArray(index);
    }

    public static void glVertexAttribPointer(int index, int size, int type, boolean normalized,
                                              int stride, FloatBuffer pointer) {
        GL20Bridge.glVertexAttribPointer(index, size, type, normalized, stride, pointer);
    }

    public static void glVertexAttribPointer(int index, int size, int type, boolean normalized,
                                              int stride, ByteBuffer pointer) {
        GL20Bridge.glVertexAttribPointer(index, size, type, normalized, stride, pointer);
    }

    public static void glVertexAttribPointer(int index, int size, int type, boolean normalized,
                                              int stride, long pointer) {
        GL20Bridge.glVertexAttribPointer(index, size, type, normalized, stride, pointer);
    }

    public static void glVertexAttrib1f(int index, float v0) {
        GL20Bridge.glVertexAttrib1f(index, v0);
    }

    public static void glVertexAttrib2f(int index, float v0, float v1) {
        GL20Bridge.glVertexAttrib2f(index, v0, v1);
    }

    public static void glVertexAttrib3f(int index, float v0, float v1, float v2) {
        GL20Bridge.glVertexAttrib3f(index, v0, v1, v2);
    }

    public static void glVertexAttrib4f(int index, float v0, float v1, float v2, float v3) {
        GL20Bridge.glVertexAttrib4f(index, v0, v1, v2, v3);
    }

    // ==================== R5-11 收口：LWJGL2 官方 javadoc 对照补面 ====================
    // legacy.lwjgl.org GL20 javadoc 的 Float/DoubleBuffer 形不带显式 type 参数
    // （由缓冲元素类型推断）；旧光影 core 编译期绑定该形（只加不改既有）。

    /** R5-11 补面：LWJGL2 官方形态（FloatBuffer → GL_FLOAT 推断）。 */
    public static void glVertexAttribPointer(int index, int size, boolean normalized,
                                             int stride, FloatBuffer pointer) {
        GL20Bridge.glVertexAttribPointer(index, size, normalized, stride, pointer);
    }

    /** R5-11 补面：LWJGL2 官方形态（DoubleBuffer → GL_DOUBLE 推断）。 */
    public static void glVertexAttribPointer(int index, int size, boolean normalized,
                                             int stride, java.nio.DoubleBuffer pointer) {
        GL20Bridge.glVertexAttribPointer(index, size, normalized, stride, pointer);
    }
}
