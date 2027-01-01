package nexus.render.opengl;

import java.nio.ByteBuffer;
import java.nio.FloatBuffer;

/**
 * F12: LWJGL2 org.lwjgl.opengl.GL20 着色器/程序方法面（桥接实现）。
 *
 * 旧光影 core（GLSL 1.x 时代 shader mod）经 GL20 管理着色器对象。转发
 * 语义与 GL11Bridge 一致：MethodHandle 转发宿主 org.lwjgl.opengl.GL20C
 * （回落 GL20）；无宿主时降级吞掉 + 一次性 F12-GL-DEGRADE。
 *
 * 降级路径的存活缺省：编译/链接/校验状态查询按 GL_TRUE 返回（模组判断
 * "着色器可用"继续走自己的渲染降级，而不是抛异常退出）；对象创建返回 0、
 * uniform/attrib 位置返回 -1（与 GL 真实的"未找到"语义一致）；InfoLog
 * 返回空串。
 */
public final class GL20Bridge {

    /** 状态查询单次降级重试的日志缓冲上限（与常见 mod 读取行为一致）。 */
    private static final int INFO_LOG_CAPACITY = 4096;

    private GL20Bridge() {
    }

    // ==================== 着色器对象 ====================

    public static int glCreateShader(int type) {
        Integer shader = GLDispatch.callFor(GLDispatch.PROFILE_GL20, "glCreateShader",
                Integer.valueOf(0), type);
        return shader.intValue();
    }

    /**
     * 着色器源码上传：优先宿主 (int, CharSequence) 签名；宿主仅有
     * (int, CharSequence...) 变长形态时以单元素数组重试（同一降级键，
     * 日志不重复）。
     */
    public static void glShaderSource(int shader, CharSequence source) {
        String text = source == null ? "" : source.toString();
        if (!GLDispatch.call(GLDispatch.PROFILE_GL20, "glShaderSource", shader, text)) {
            GLDispatch.call(GLDispatch.PROFILE_GL20, "glShaderSource",
                    shader, new CharSequence[]{text});
        }
    }

    public static void glShaderSource(int shader, ByteBuffer source) {
        GLDispatch.call(GLDispatch.PROFILE_GL20, "glShaderSource", shader, source);
    }

    public static void glCompileShader(int shader) {
        GLDispatch.call(GLDispatch.PROFILE_GL20, "glCompileShader", shader);
    }

    /**
     * 着色器状态查询：转发值透传；降级路径对 COMPILE/VALIDATE/SHADER_TYPE
     * 类查询给"成功/有效"缺省（GL_TRUE 或 type 原值），其余给 0。
     */
    public static int glGetShaderi(int shader, int pname) {
        Integer status = GLDispatch.callFor(GLDispatch.PROFILE_GL20, "glGetShaderi",
                Integer.valueOf(-1), shader, pname);
        if (status.intValue() != -1) {
            return status.intValue();
        }
        return degradedShaderStatus(pname);
    }

    public static void glDeleteShader(int shader) {
        GLDispatch.call(GLDispatch.PROFILE_GL20, "glDeleteShader", shader);
    }

    public static String glGetShaderInfoLog(int shader, int maxLength) {
        String log = GLDispatch.callFor(GLDispatch.PROFILE_GL20, "glGetShaderInfoLog",
                "", shader, maxLength);
        return log == null ? "" : log;
    }

    /** 无长度形态：先试宿主单参签名，无则回退定长形态。 */
    public static String glGetShaderInfoLog(int shader) {
        String log = GLDispatch.callFor(GLDispatch.PROFILE_GL20, "glGetShaderInfoLog",
                (String) null, shader);
        if (log != null) {
            return log;
        }
        return glGetShaderInfoLog(shader, INFO_LOG_CAPACITY);
    }

    // ==================== 程序对象 ====================

    public static int glCreateProgram() {
        Integer program = GLDispatch.callFor(GLDispatch.PROFILE_GL20, "glCreateProgram",
                Integer.valueOf(0));
        return program.intValue();
    }

    public static void glAttachShader(int program, int shader) {
        GLDispatch.call(GLDispatch.PROFILE_GL20, "glAttachShader", program, shader);
    }

    public static void glDetachShader(int program, int shader) {
        GLDispatch.call(GLDispatch.PROFILE_GL20, "glDetachShader", program, shader);
    }

    public static void glLinkProgram(int program) {
        GLDispatch.call(GLDispatch.PROFILE_GL20, "glLinkProgram", program);
    }

    public static void glValidateProgram(int program) {
        GLDispatch.call(GLDispatch.PROFILE_GL20, "glValidateProgram", program);
    }

    /** 程序状态查询：转发值透传；降级路径对 LINK/VALIDATE 给 GL_TRUE。 */
    public static int glGetProgrami(int program, int pname) {
        Integer status = GLDispatch.callFor(GLDispatch.PROFILE_GL20, "glGetProgrami",
                Integer.valueOf(-1), program, pname);
        if (status.intValue() != -1) {
            return status.intValue();
        }
        return pname == GLConstants.GL_LINK_STATUS
                || pname == GLConstants.GL_VALIDATE_STATUS ? GLConstants.GL_TRUE : 0;
    }

    public static void glDeleteProgram(int program) {
        GLDispatch.call(GLDispatch.PROFILE_GL20, "glDeleteProgram", program);
    }

    public static void glUseProgram(int program) {
        GLDispatch.call(GLDispatch.PROFILE_GL20, "glUseProgram", program);
    }

    public static String glGetProgramInfoLog(int program, int maxLength) {
        String log = GLDispatch.callFor(GLDispatch.PROFILE_GL20, "glGetProgramInfoLog",
                "", program, maxLength);
        return log == null ? "" : log;
    }

    public static String glGetProgramInfoLog(int program) {
        String log = GLDispatch.callFor(GLDispatch.PROFILE_GL20, "glGetProgramInfoLog",
                (String) null, program);
        if (log != null) {
            return log;
        }
        return glGetProgramInfoLog(program, INFO_LOG_CAPACITY);
    }

    // ==================== uniform / attrib ====================

    /** uniform 位置：降级路径 -1（GL "未找到"原生语义）。 */
    public static int glGetUniformLocation(int program, CharSequence name) {
        Integer location = GLDispatch.callFor(GLDispatch.PROFILE_GL20, "glGetUniformLocation",
                Integer.valueOf(-1), program, name == null ? "" : name.toString());
        return location.intValue();
    }

    /** attrib 位置：降级路径 -1（GL "未找到"原生语义）。 */
    public static int glGetAttribLocation(int program, CharSequence name) {
        Integer location = GLDispatch.callFor(GLDispatch.PROFILE_GL20, "glGetAttribLocation",
                Integer.valueOf(-1), program, name == null ? "" : name.toString());
        return location.intValue();
    }

    public static void glBindAttribLocation(int program, int index, CharSequence name) {
        GLDispatch.call(GLDispatch.PROFILE_GL20, "glBindAttribLocation", program, index,
                name == null ? "" : name.toString());
    }

    public static void glUniform1i(int location, int value) {
        GLDispatch.call(GLDispatch.PROFILE_GL20, "glUniform1i", location, value);
    }

    public static void glUniform1f(int location, float value) {
        GLDispatch.call(GLDispatch.PROFILE_GL20, "glUniform1f", location, value);
    }

    public static void glUniform2f(int location, float x, float y) {
        GLDispatch.call(GLDispatch.PROFILE_GL20, "glUniform2f", location, x, y);
    }

    public static void glUniform3f(int location, float x, float y, float z) {
        GLDispatch.call(GLDispatch.PROFILE_GL20, "glUniform3f", location, x, y, z);
    }

    public static void glUniform4f(int location, float x, float y, float z, float w) {
        GLDispatch.call(GLDispatch.PROFILE_GL20, "glUniform4f", location, x, y, z, w);
    }

    public static void glUniformMatrix4fv(int location, boolean transpose, FloatBuffer matrices) {
        GLDispatch.call(GLDispatch.PROFILE_GL20, "glUniformMatrix4fv", location, transpose,
                matrices);
    }

    public static void glEnableVertexAttribArray(int index) {
        GLDispatch.call(GLDispatch.PROFILE_GL20, "glEnableVertexAttribArray", index);
    }

    public static void glDisableVertexAttribArray(int index) {
        GLDispatch.call(GLDispatch.PROFILE_GL20, "glDisableVertexAttribArray", index);
    }

    public static void glVertexAttribPointer(int index, int size, int type, boolean normalized,
                                             int stride, FloatBuffer pointer) {
        GLDispatch.call(GLDispatch.PROFILE_GL20, "glVertexAttribPointer", index, size, type,
                normalized, stride, pointer);
    }

    public static void glVertexAttribPointer(int index, int size, int type, boolean normalized,
                                             int stride, ByteBuffer pointer) {
        GLDispatch.call(GLDispatch.PROFILE_GL20, "glVertexAttribPointer", index, size, type,
                normalized, stride, pointer);
    }

    /** R2-2 扩面：VBO 偏移形态（pointer 为缓冲对象内字节偏移）。 */
    public static void glVertexAttribPointer(int index, int size, int type, boolean normalized,
                                             int stride, long pointer) {
        GLDispatch.call(GLDispatch.PROFILE_GL20, "glVertexAttribPointer", index, size, type,
                normalized, stride, pointer);
    }

    // ==================== R2-2 扩面：uniform 矩阵 / 数组上传 ====================

    /** 2x2 矩阵批量：宿主名 glUniformMatrix2fv（LWJGL3）→ glUniformMatrix2（LWJGL2 兜底）。 */
    public static void glUniformMatrix2(int location, boolean transpose, FloatBuffer matrices) {
        if (GLDispatch.available(GLDispatch.PROFILE_GL20)
                && GLDispatch.call(GLDispatch.PROFILE_GL20, "glUniformMatrix2fv", location,
                transpose, matrices)) {
            return;
        }
        GLDispatch.call(GLDispatch.PROFILE_GL20, "glUniformMatrix2", location, transpose,
                matrices);
    }

    /** 3x3 矩阵批量：宿主名 glUniformMatrix3fv（LWJGL3）→ glUniformMatrix3（LWJGL2 兜底）。 */
    public static void glUniformMatrix3(int location, boolean transpose, FloatBuffer matrices) {
        if (GLDispatch.available(GLDispatch.PROFILE_GL20)
                && GLDispatch.call(GLDispatch.PROFILE_GL20, "glUniformMatrix3fv", location,
                transpose, matrices)) {
            return;
        }
        GLDispatch.call(GLDispatch.PROFILE_GL20, "glUniformMatrix3", location, transpose,
                matrices);
    }

    /** 4x4 矩阵批量：宿主名 glUniformMatrix4fv（LWJGL3）→ glUniformMatrix4（LWJGL2 兜底）。 */
    public static void glUniformMatrix4(int location, boolean transpose, FloatBuffer matrices) {
        if (GLDispatch.available(GLDispatch.PROFILE_GL20)
                && GLDispatch.call(GLDispatch.PROFILE_GL20, "glUniformMatrix4fv", location,
                transpose, matrices)) {
            return;
        }
        GLDispatch.call(GLDispatch.PROFILE_GL20, "glUniformMatrix4", location, transpose,
                matrices);
    }

    /** int 数组 uniform：宿主名 glUniform1iv（LWJGL3）→ glUniform1（LWJGL2 兜底）。 */
    public static void glUniform1(int location, java.nio.IntBuffer values) {
        if (GLDispatch.available(GLDispatch.PROFILE_GL20)
                && GLDispatch.call(GLDispatch.PROFILE_GL20, "glUniform1iv", location, values)) {
            return;
        }
        GLDispatch.call(GLDispatch.PROFILE_GL20, "glUniform1", location, values);
    }

    public static void glUniform2(int location, java.nio.IntBuffer values) {
        if (GLDispatch.available(GLDispatch.PROFILE_GL20)
                && GLDispatch.call(GLDispatch.PROFILE_GL20, "glUniform2iv", location, values)) {
            return;
        }
        GLDispatch.call(GLDispatch.PROFILE_GL20, "glUniform2", location, values);
    }

    public static void glUniform3(int location, java.nio.IntBuffer values) {
        if (GLDispatch.available(GLDispatch.PROFILE_GL20)
                && GLDispatch.call(GLDispatch.PROFILE_GL20, "glUniform3iv", location, values)) {
            return;
        }
        GLDispatch.call(GLDispatch.PROFILE_GL20, "glUniform3", location, values);
    }

    public static void glUniform4(int location, java.nio.IntBuffer values) {
        if (GLDispatch.available(GLDispatch.PROFILE_GL20)
                && GLDispatch.call(GLDispatch.PROFILE_GL20, "glUniform4iv", location, values)) {
            return;
        }
        GLDispatch.call(GLDispatch.PROFILE_GL20, "glUniform4", location, values);
    }

    /** float 数组 uniform：宿主名 glUniform1fv（LWJGL3）→ glUniform1（LWJGL2 兜底）。 */
    public static void glUniform1(int location, FloatBuffer values) {
        if (GLDispatch.available(GLDispatch.PROFILE_GL20)
                && GLDispatch.call(GLDispatch.PROFILE_GL20, "glUniform1fv", location, values)) {
            return;
        }
        GLDispatch.call(GLDispatch.PROFILE_GL20, "glUniform1", location, values);
    }

    public static void glUniform2(int location, FloatBuffer values) {
        if (GLDispatch.available(GLDispatch.PROFILE_GL20)
                && GLDispatch.call(GLDispatch.PROFILE_GL20, "glUniform2fv", location, values)) {
            return;
        }
        GLDispatch.call(GLDispatch.PROFILE_GL20, "glUniform2", location, values);
    }

    public static void glUniform3(int location, FloatBuffer values) {
        if (GLDispatch.available(GLDispatch.PROFILE_GL20)
                && GLDispatch.call(GLDispatch.PROFILE_GL20, "glUniform3fv", location, values)) {
            return;
        }
        GLDispatch.call(GLDispatch.PROFILE_GL20, "glUniform3", location, values);
    }

    public static void glUniform4(int location, FloatBuffer values) {
        if (GLDispatch.available(GLDispatch.PROFILE_GL20)
                && GLDispatch.call(GLDispatch.PROFILE_GL20, "glUniform4fv", location, values)) {
            return;
        }
        GLDispatch.call(GLDispatch.PROFILE_GL20, "glUniform4", location, values);
    }

    // ==================== R2-2 扩面：名称 ByteBuffer 形态 / 顶点属性 ====================

    /** 名称缓冲形态（LWJGL2/3 宿主均有 (int, ByteBuffer) 签名，直转）。 */
    public static int glGetUniformLocation(int program, ByteBuffer name) {
        Integer location = GLDispatch.callFor(GLDispatch.PROFILE_GL20, "glGetUniformLocation",
                Integer.valueOf(-1), program, name);
        return location.intValue();
    }

    public static int glGetAttribLocation(int program, ByteBuffer name) {
        Integer location = GLDispatch.callFor(GLDispatch.PROFILE_GL20, "glGetAttribLocation",
                Integer.valueOf(-1), program, name);
        return location.intValue();
    }

    public static void glBindAttribLocation(int program, int index, ByteBuffer name) {
        GLDispatch.call(GLDispatch.PROFILE_GL20, "glBindAttribLocation", program, index, name);
    }

    public static void glVertexAttrib1f(int index, float v0) {
        GLDispatch.call(GLDispatch.PROFILE_GL20, "glVertexAttrib1f", index, v0);
    }

    public static void glVertexAttrib2f(int index, float v0, float v1) {
        GLDispatch.call(GLDispatch.PROFILE_GL20, "glVertexAttrib2f", index, v0, v1);
    }

    public static void glVertexAttrib3f(int index, float v0, float v1, float v2) {
        GLDispatch.call(GLDispatch.PROFILE_GL20, "glVertexAttrib3f", index, v0, v1, v2);
    }

    public static void glVertexAttrib4f(int index, float v0, float v1, float v2, float v3) {
        GLDispatch.call(GLDispatch.PROFILE_GL20, "glVertexAttrib4f", index, v0, v1, v2, v3);
    }

    // ==================== 降级缺省 ====================

    /** 着色器状态查询的降级缺省：状态类查询读作成功，type 查询还给 type 原值。 */
    private static int degradedShaderStatus(int pname) {
        if (pname == GLConstants.GL_COMPILE_STATUS
                || pname == GLConstants.GL_VALIDATE_STATUS) {
            return GLConstants.GL_TRUE;
        }
        if (pname == GLConstants.GL_SHADER_TYPE) {
            return GLConstants.GL_VERTEX_SHADER; // 有 type 查询即返回某个合法枚举
        }
        if (pname == GLConstants.GL_INFO_LOG_LENGTH) {
            return 0; // 空 InfoLog
        }
        return 0;
    }

    // ==================== R5-11 收口：LWJGL2 官方 javadoc 对照补面 ====================
    // legacy.lwjgl.org GL20 javadoc 的 Float/DoubleBuffer 形不带显式 type 参数
    // （由缓冲元素类型推断 GL_FLOAT/GL_DOUBLE）；宿主 LWJGL3 GL20C 仅有显式
    // type 形，桥侧推断后转发。既有形态保留（只加不改）。

    /** LWJGL2 官方形态（FloatBuffer → GL_FLOAT 推断转发）。 */
    public static void glVertexAttribPointer(int index, int size, boolean normalized,
                                             int stride, FloatBuffer pointer) {
        GLDispatch.call(GLDispatch.PROFILE_GL20, "glVertexAttribPointer", index, size,
                GLConstants.GL_FLOAT, normalized, stride, pointer);
    }

    /** LWJGL2 官方形态（DoubleBuffer → GL_DOUBLE 推断转发）。 */
    public static void glVertexAttribPointer(int index, int size, boolean normalized,
                                             int stride, java.nio.DoubleBuffer pointer) {
        GLDispatch.call(GLDispatch.PROFILE_GL20, "glVertexAttribPointer", index, size,
                GLConstants.GL_DOUBLE, normalized, stride, pointer);
    }
}
