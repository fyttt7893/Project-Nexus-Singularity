package nexus.render.opengl;

/**
 * F12: LWJGL2 Display List（显示列表 / glCallList 族）桥接实现。
 *
 * 旧渲染系 mod 的大几何批次（tessellator 高速路径、实体缓存模型）经
 * GL display list 提交。LWJGL2 的 GL11 面有该族 6 方法；本桥经
 * GLDispatch 转发到宿主 LWJGL3 的 org.lwjgl.opengl.GL11C（缺则 GL11
 * 兜底）；宿主无 LWJGL（dedicated / headless harness）时调用被降级
 * 吞掉——GLDispatch 按方法记一次 F12-GL-DEGRADE WARN，绝不抛出
 * （mod 存活）。列表族调用计数由 GLDispatch 统一记账，汇入
 * OpenGLRendererBridge.acceptanceLine()。
 *
 * 降级缺省语义：
 *  - glGenLists → 0（"生成失败"——调用方惯例 0 即无列表，后续
 *    glCallList(0) 同样走降级吞掉，闭环安全）；
 *  - glIsList → GL_FALSE（无宿主即无真实列表，查询缺省为否）。
 *
 * R2-2 扩面：glCallLists/glListBase（批量重放与基准偏移，字形批次路径
 * 的标准入口）。
 */
public final class GLListBridge {

    /** glNewList 的 mode：仅编译（GL 规范值，LWJGL2/3 一致）。 */
    public static final int GL_COMPILE = 0x1300;

    /** glNewList 的 mode：编译并立即执行（GL 规范值，LWJGL2/3 一致）。 */
    public static final int GL_COMPILE_AND_EXECUTE = 0x1301;

    private GLListBridge() {
    }

    // ==================== Display List 族（R2-14 扩面） ====================

    /** 开启列表录制（list 内的固定管线调用被收录而非立即执行）。 */
    public static void glNewList(int list, int mode) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glNewList", list, mode);
    }

    /** 结束列表录制。 */
    public static void glEndList() {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glEndList");
    }

    /** 执行一条已录制列表。 */
    public static void glCallList(int list) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glCallList", list);
    }

    /** 生成 count 个连续列表名；降级返回 0（无列表可用的安全缺省）。 */
    public static int glGenLists(int count) {
        Integer generated = GLDispatch.callFor(GLDispatch.PROFILE_GL11, "glGenLists",
                Integer.valueOf(0), count);
        return generated == null ? 0 : generated.intValue();
    }

    /** 删除 count 个自 list 起的连续列表名。 */
    public static void glDeleteLists(int list, int count) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glDeleteLists", list, count);
    }

    /** 查询列表名有效性；降级读作 GL_FALSE。 */
    public static boolean glIsList(int list) {
        Boolean isList = GLDispatch.callFor(GLDispatch.PROFILE_GL11, "glIsList",
                Boolean.FALSE, list);
        return isList != null && isList.booleanValue();
    }

    // ==================== R2-2 扩面：批次重放 ====================

    /** 批量重放已录制列表（LWJGL2 面：n 条、type 型列表名、lists 缓冲）。 */
    public static void glCallLists(int n, int type, java.nio.ByteBuffer lists) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glCallLists", n, type, lists);
    }

    // ==================== R3-3 补面：glCallLists 缓冲族变体（LWJGL2 同签名）====================

    /** 批量重放（短整型列表名缓冲）。 */
    public static void glCallLists(int n, int type, java.nio.ShortBuffer lists) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glCallLists", n, type, lists);
    }

    /** 批量重放（整型列表名缓冲——字形批次最常用形态）。 */
    public static void glCallLists(int n, int type, java.nio.IntBuffer lists) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glCallLists", n, type, lists);
    }

    /** 批量重放（浮点列表名缓冲）。 */
    public static void glCallLists(int n, int type, java.nio.FloatBuffer lists) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glCallLists", n, type, lists);
    }

    /** 批量重放（双精度列表名缓冲）。 */
    public static void glCallLists(int n, int type, java.nio.DoubleBuffer lists) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glCallLists", n, type, lists);
    }

    /** 设置 glCallLists 的列表名基准偏移。 */
    public static void glListBase(int base) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glListBase", base);
    }

    // ==================== R5-11 收口：LWJGL2 官方 javadoc 对照补面 ====================
    // legacy.lwjgl.org GL11 javadoc 的 glCallLists 真实字形是单缓冲参数
    // （Byte/Int/ShortBuffer，n 与 type 由缓冲自身推断），非 (n, type, buffer)
    // 三参形态。旧字形批次 mod 编译期绑定的正是单缓冲形；宿主 LWJGL3 GL11C
    // 同签名直转。既有三参形态保留（只加不改）。

    /** LWJGL2 官方形态：批量重放（字节列表名缓冲，宿主推断 n/type）。 */
    public static void glCallLists(java.nio.ByteBuffer lists) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glCallLists", lists);
    }

    /** LWJGL2 官方形态：批量重放（整型列表名缓冲——字形批次最常用形态）。 */
    public static void glCallLists(java.nio.IntBuffer lists) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glCallLists", lists);
    }

    /** LWJGL2 官方形态：批量重放（短整型列表名缓冲）。 */
    public static void glCallLists(java.nio.ShortBuffer lists) {
        GLDispatch.call(GLDispatch.PROFILE_GL11, "glCallLists", lists);
    }
}
