package nexus.render.opengl;

import nexus.core.NexusLogger;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;

/**
 * F12: GL_ 常量重导出（LWJGL2 org.lwjgl.opengl.GL11/GL13/GL20 常量面）。
 *
 * GL_ 系常量由 Khronos 规范定死，LWJGL2/3 两代取值完全一致——本类按
 * 规范值直接常量转发（编译期内联，运行期零反射）。远古 mod 常以
 * 字面量引用这些值（编译期已内联进 mod 字节码），桥接面自身与
 * 翻译/重映射机制按名取值时以此为权威源。
 *
 * verifyAgainstHost()：宿主携带 LWJGL3 时逐个与 GL11C/GL13C/GL20C
 * 同名字段比对，值不一致计 mismatch 并 WARN（理论上恒 0——出现即宿主
 * 非标移植，属重要证据）；无宿主则跳过核对（headless 合法态）。
 */
public final class GLConstants {

    // ==================== 图元类型 ====================
    public static final int GL_POINTS = 0x0000;
    public static final int GL_LINES = 0x0001;
    public static final int GL_LINE_LOOP = 0x0002;
    public static final int GL_LINE_STRIP = 0x0003;
    public static final int GL_TRIANGLES = 0x0004;
    public static final int GL_TRIANGLE_STRIP = 0x0005;
    public static final int GL_TRIANGLE_FAN = 0x0006;
    public static final int GL_QUADS = 0x0007;
    public static final int GL_QUAD_STRIP = 0x0008;
    public static final int GL_POLYGON = 0x0009;

    // ==================== 矩阵模式 ====================
    public static final int GL_MODELVIEW = 0x1700;
    public static final int GL_PROJECTION = 0x1701;
    public static final int GL_TEXTURE = 0x1702;

    // ==================== 清缓冲位 ====================
    public static final int GL_DEPTH_BUFFER_BIT = 0x00000100;
    public static final int GL_ACCUM_BUFFER_BIT = 0x00000200;
    public static final int GL_STENCIL_BUFFER_BIT = 0x00000400;
    public static final int GL_COLOR_BUFFER_BIT = 0x00004000;

    // ==================== 属性栈位（glPushAttrib/glPopAttrib） ====================
    public static final int GL_CURRENT_BIT = 0x00000001;
    public static final int GL_POINT_BIT = 0x00000002;
    public static final int GL_LINE_BIT = 0x00000004;
    public static final int GL_POLYGON_BIT = 0x00000008;
    public static final int GL_POLYGON_STIPPLE_BIT = 0x00000010;
    public static final int GL_PIXEL_MODE_BIT = 0x00000020;
    public static final int GL_LIGHTING_BIT = 0x00000040;
    public static final int GL_FOG_BIT = 0x00000080;
    public static final int GL_VIEWPORT_BIT = 0x00000800;
    public static final int GL_TRANSFORM_BIT = 0x00001000;
    public static final int GL_ENABLE_BIT = 0x00002000;
    public static final int GL_HINT_BIT = 0x00008000;
    public static final int GL_EVAL_BIT = 0x00010000;
    public static final int GL_LIST_BIT = 0x00020000;
    public static final int GL_TEXTURE_BIT = 0x00040000;
    public static final int GL_SCISSOR_BIT = 0x00080000;
    public static final int GL_ALL_ATTRIB_BITS = 0x000FFFFF;

    // ==================== 客户端状态数组 ====================
    public static final int GL_VERTEX_ARRAY = 0x8074;
    public static final int GL_NORMAL_ARRAY = 0x8075;
    public static final int GL_COLOR_ARRAY = 0x8076;
    public static final int GL_INDEX_ARRAY = 0x8077;
    public static final int GL_TEXTURE_COORD_ARRAY = 0x8078;
    public static final int GL_EDGE_FLAG_ARRAY = 0x8079;

    // ==================== glEnable/glDisable 能力位 ====================
    public static final int GL_BLEND = 0x0BE2;
    public static final int GL_DEPTH_TEST = 0x0B71;
    public static final int GL_ALPHA_TEST = 0x0BC0;
    public static final int GL_LIGHTING = 0x0B50;
    public static final int GL_TEXTURE_2D = 0x0DE1;
    public static final int GL_CULL_FACE = 0x0B44;
    public static final int GL_FOG = 0x0B60;
    public static final int GL_NORMALIZE = 0x0BA1;
    public static final int GL_SCISSOR_TEST = 0x0C11;
    public static final int GL_STENCIL_TEST = 0x0B90;
    public static final int GL_DITHER = 0x0BD0;
    public static final int GL_MULTISAMPLE = 0x809D;
    public static final int GL_LIGHT0 = 0x4000;
    public static final int GL_LIGHT1 = 0x4001;
    public static final int GL_LIGHT2 = 0x4002;
    public static final int GL_LIGHT3 = 0x4003;
    public static final int GL_LIGHT4 = 0x4004;
    public static final int GL_LIGHT5 = 0x4005;
    public static final int GL_LIGHT6 = 0x4006;
    public static final int GL_LIGHT7 = 0x4007;

    // ==================== 纹理参数 ====================
    public static final int GL_TEXTURE_MAG_FILTER = 0x2800;
    public static final int GL_TEXTURE_MIN_FILTER = 0x2801;
    public static final int GL_TEXTURE_WRAP_S = 0x2802;
    public static final int GL_TEXTURE_WRAP_T = 0x2803;
    public static final int GL_NEAREST = 0x2600;
    public static final int GL_LINEAR = 0x2601;
    public static final int GL_NEAREST_MIPMAP_NEAREST = 0x2700;
    public static final int GL_LINEAR_MIPMAP_NEAREST = 0x2701;
    public static final int GL_NEAREST_MIPMAP_LINEAR = 0x2702;
    public static final int GL_LINEAR_MIPMAP_LINEAR = 0x2703;
    public static final int GL_REPEAT = 0x2901;
    public static final int GL_CLAMP = 0x2900;
    public static final int GL_CLAMP_TO_EDGE = 0x812F;

    // ==================== 像素格式与类型 ====================
    public static final int GL_RED = 0x1903;
    public static final int GL_ALPHA = 0x1906;
    public static final int GL_RGB = 0x1907;
    public static final int GL_RGBA = 0x1908;
    public static final int GL_LUMINANCE = 0x1909;
    public static final int GL_BGRA = 0x80E1;
    public static final int GL_BYTE = 0x1400;
    public static final int GL_UNSIGNED_BYTE = 0x1401;
    public static final int GL_SHORT = 0x1402;
    public static final int GL_UNSIGNED_SHORT = 0x1403;
    public static final int GL_INT = 0x1404;
    public static final int GL_UNSIGNED_INT = 0x1405;
    public static final int GL_FLOAT = 0x1406;
    public static final int GL_DOUBLE = 0x140A;

    // ==================== 混合方程因子 ====================
    public static final int GL_ZERO = 0;
    public static final int GL_ONE = 1;
    public static final int GL_SRC_COLOR = 0x0300;
    public static final int GL_ONE_MINUS_SRC_COLOR = 0x0301;
    public static final int GL_SRC_ALPHA = 0x0302;
    public static final int GL_ONE_MINUS_SRC_ALPHA = 0x0303;
    public static final int GL_DST_ALPHA = 0x0304;
    public static final int GL_ONE_MINUS_DST_ALPHA = 0x0305;
    public static final int GL_DST_COLOR = 0x0306;
    public static final int GL_ONE_MINUS_DST_COLOR = 0x0307;
    public static final int GL_SRC_ALPHA_SATURATE = 0x0308;

    // ==================== 比较/深度/Alpha 函数 ====================
    public static final int GL_NEVER = 0x0200;
    public static final int GL_LESS = 0x0201;
    public static final int GL_EQUAL = 0x0202;
    public static final int GL_LEQUAL = 0x0203;
    public static final int GL_GREATER = 0x0204;
    public static final int GL_NOTEQUAL = 0x0205;
    public static final int GL_GEQUAL = 0x0206;
    public static final int GL_ALWAYS = 0x0207;

    // ==================== 着色模型 ====================
    public static final int GL_FLAT = 0x1D00;
    public static final int GL_SMOOTH = 0x1D01;

    // ==================== GL13 多重纹理 ====================
    public static final int GL_ACTIVE_TEXTURE = 0x84E0;
    public static final int GL_CLIENT_ACTIVE_TEXTURE = 0x84E1;
    public static final int GL_MAX_TEXTURE_UNITS = 0x84E2;
    public static final int GL_TEXTURE0 = 0x84C0;
    public static final int GL_TEXTURE1 = 0x84C1;
    public static final int GL_TEXTURE2 = 0x84C2;
    public static final int GL_TEXTURE3 = 0x84C3;
    public static final int GL_TEXTURE4 = 0x84C4;
    public static final int GL_TEXTURE5 = 0x84C5;
    public static final int GL_TEXTURE6 = 0x84C6;
    public static final int GL_TEXTURE7 = 0x84C7;
    public static final int GL_TEXTURE8 = 0x84C8;
    public static final int GL_TEXTURE9 = 0x84C9;
    public static final int GL_TEXTURE10 = 0x84CA;
    public static final int GL_TEXTURE11 = 0x84CB;
    public static final int GL_TEXTURE12 = 0x84CC;
    public static final int GL_TEXTURE13 = 0x84CD;
    public static final int GL_TEXTURE14 = 0x84CE;
    public static final int GL_TEXTURE15 = 0x84CF;
    public static final int GL_TEXTURE16 = 0x84D0;
    public static final int GL_TEXTURE17 = 0x84D1;
    public static final int GL_TEXTURE18 = 0x84D2;
    public static final int GL_TEXTURE19 = 0x84D3;
    public static final int GL_TEXTURE20 = 0x84D4;
    public static final int GL_TEXTURE21 = 0x84D5;
    public static final int GL_TEXTURE22 = 0x84D6;
    public static final int GL_TEXTURE23 = 0x84D7;
    public static final int GL_TEXTURE24 = 0x84D8;
    public static final int GL_TEXTURE25 = 0x84D9;
    public static final int GL_TEXTURE26 = 0x84DA;
    public static final int GL_TEXTURE27 = 0x84DB;
    public static final int GL_TEXTURE28 = 0x84DC;
    public static final int GL_TEXTURE29 = 0x84DD;
    public static final int GL_TEXTURE30 = 0x84DE;
    public static final int GL_TEXTURE31 = 0x84DF;

    // ==================== GL20 着色器/程序 ====================
    public static final int GL_FALSE = 0;
    public static final int GL_TRUE = 1;
    public static final int GL_VERTEX_SHADER = 0x8B31;
    public static final int GL_FRAGMENT_SHADER = 0x8B30;
    public static final int GL_SHADER_TYPE = 0x8B4F;
    public static final int GL_COMPILE_STATUS = 0x8B81;
    public static final int GL_LINK_STATUS = 0x8B82;
    public static final int GL_VALIDATE_STATUS = 0x8B83;
    public static final int GL_INFO_LOG_LENGTH = 0x8B84;
    public static final int GL_SHADING_LANGUAGE_VERSION = 0x8B8C;

    // ==================== 错误码 / 查询目标 ====================
    public static final int GL_NO_ERROR = 0;
    public static final int GL_INVALID_ENUM = 0x0500;
    public static final int GL_INVALID_VALUE = 0x0501;
    public static final int GL_INVALID_OPERATION = 0x0502;
    public static final int GL_STACK_OVERFLOW = 0x0503;
    public static final int GL_STACK_UNDERFLOW = 0x0504;
    public static final int GL_OUT_OF_MEMORY = 0x0505;
    public static final int GL_MAX_TEXTURE_SIZE = 0x0D33;
    public static final int GL_VIEWPORT = 0x0BA2;
    public static final int GL_VENDOR = 0x1F00;
    public static final int GL_RENDERER = 0x1F01;
    public static final int GL_VERSION = 0x1F02;
    public static final int GL_EXTENSIONS = 0x1F03;
    public static final int GL_MATRIX_MODE = 0x0BA0;

    // ==================== R2-2 扩面：光照 ====================
    public static final int GL_LIGHT_MODEL_LOCAL_VIEWER = 0x0B51;
    public static final int GL_LIGHT_MODEL_TWO_SIDE = 0x0B52;
    public static final int GL_LIGHT_MODEL_AMBIENT = 0x0B53;
    public static final int GL_AMBIENT = 0x1200;
    public static final int GL_DIFFUSE = 0x1201;
    public static final int GL_SPECULAR = 0x1202;
    public static final int GL_POSITION = 0x1203;
    public static final int GL_SPOT_DIRECTION = 0x1204;
    public static final int GL_SPOT_EXPONENT = 0x1205;
    public static final int GL_SPOT_CUTOFF = 0x1206;
    public static final int GL_CONSTANT_ATTENUATION = 0x1207;
    public static final int GL_LINEAR_ATTENUATION = 0x1208;
    public static final int GL_QUADRATIC_ATTENUATION = 0x1209;

    // ==================== R2-2 扩面：材质 / 面选择 ====================
    public static final int GL_EMISSION = 0x1600;
    public static final int GL_SHININESS = 0x1601;
    public static final int GL_AMBIENT_AND_DIFFUSE = 0x1602;
    public static final int GL_COLOR_INDEXES = 0x1603;
    public static final int GL_FRONT = 0x0404;
    public static final int GL_BACK = 0x0405;
    public static final int GL_FRONT_AND_BACK = 0x0408;

    // ==================== R2-2 扩面：雾 ====================
    public static final int GL_FOG_INDEX = 0x0B61;
    public static final int GL_FOG_DENSITY = 0x0B62;
    public static final int GL_FOG_START = 0x0B63;
    public static final int GL_FOG_END = 0x0B64;
    public static final int GL_FOG_MODE = 0x0B65;
    public static final int GL_FOG_COLOR = 0x0B66;
    public static final int GL_EXP = 0x0800;
    public static final int GL_EXP2 = 0x0801;

    // ==================== R2-2 扩面：显示列表 ====================
    public static final int GL_COMPILE = 0x1300;
    public static final int GL_COMPILE_AND_EXECUTE = 0x1301;
    public static final int GL_2_BYTES = 0x1407;
    public static final int GL_3_BYTES = 0x1408;
    public static final int GL_4_BYTES = 0x1409;

    // ==================== R2-2 扩面：裁剪平面 ====================
    public static final int GL_CLIP_PLANE0 = 0x3000;
    public static final int GL_CLIP_PLANE1 = 0x3001;
    public static final int GL_CLIP_PLANE2 = 0x3002;
    public static final int GL_CLIP_PLANE3 = 0x3003;
    public static final int GL_CLIP_PLANE4 = 0x3004;
    public static final int GL_CLIP_PLANE5 = 0x3005;

    // ==================== R2-2 扩面：纹理目标 / 绑定查询 ====================
    public static final int GL_TEXTURE_1D = 0x0DE0;
    public static final int GL_TEXTURE_BINDING_2D = 0x8069;

    // ==================== R2-2 扩面：纹理环境 ====================
    public static final int GL_TEXTURE_ENV = 0x2300;
    public static final int GL_TEXTURE_ENV_MODE = 0x2200;
    public static final int GL_MODULATE = 0x2100;
    public static final int GL_DECAL = 0x2101;
    public static final int GL_REPLACE = 0x1E01;
    public static final int GL_ADD = 0x0104;

    // ==================== R2-2 扩面：提示 ====================
    public static final int GL_PERSPECTIVE_CORRECTION_HINT = 0x0C50;
    public static final int GL_POINT_SMOOTH_HINT = 0x0C51;
    public static final int GL_LINE_SMOOTH_HINT = 0x0C52;
    public static final int GL_POLYGON_SMOOTH_HINT = 0x0C53;
    public static final int GL_FOG_HINT = 0x0C54;
    public static final int GL_DONT_CARE = 0x1100;
    public static final int GL_FASTEST = 0x1101;
    public static final int GL_NICEST = 0x1102;

    // ==================== R2-2 扩面：像素存储 ====================
    public static final int GL_UNPACK_ALIGNMENT = 0x0CF5;
    public static final int GL_PACK_ALIGNMENT = 0x0D05;
    public static final int GL_UNPACK_ROW_LENGTH = 0x0CF2;
    public static final int GL_UNPACK_SKIP_ROWS = 0x0CF3;
    public static final int GL_UNPACK_SKIP_PIXELS = 0x0CF4;
    public static final int GL_PACK_ROW_LENGTH = 0x0D02;

    // ==================== R2-2 扩面：点 / 线栅格 ====================
    public static final int GL_POINT_SMOOTH = 0x0B10;
    public static final int GL_POINT_SIZE = 0x0B11;
    public static final int GL_LINE_STIPPLE = 0x0B24;
    public static final int GL_LINE_STIPPLE_PATTERN = 0x0B25;
    public static final int GL_LINE_STIPPLE_REPEAT = 0x0B26;

    // ==================== R2-2 扩面：多边形偏移 / 多边形模式 ====================
    public static final int GL_POLYGON_OFFSET_UNITS = 0x2A00;
    public static final int GL_POLYGON_OFFSET_POINT = 0x2A01;
    public static final int GL_POLYGON_OFFSET_LINE = 0x2A02;
    public static final int GL_POLYGON_OFFSET_FILL = 0x8037;
    public static final int GL_POLYGON_OFFSET_FACTOR = 0x8038;
    public static final int GL_POINT = 0x1B00;
    public static final int GL_LINE = 0x1B01;
    public static final int GL_FILL = 0x1B02;

    // ==================== R2-2 扩面：绘制 / 读取缓冲面 ====================
    public static final int GL_NONE = 0;
    public static final int GL_FRONT_LEFT = 0x0400;
    public static final int GL_FRONT_RIGHT = 0x0401;
    public static final int GL_BACK_LEFT = 0x0402;
    public static final int GL_BACK_RIGHT = 0x0403;
    public static final int GL_AUX0 = 0x0409;
    public static final int GL_AUX1 = 0x040A;
    public static final int GL_AUX2 = 0x040B;
    public static final int GL_AUX3 = 0x040C;

    // ==================== R2-2 扩面：客户端属性位 ====================
    public static final int GL_CLIENT_PIXEL_STORE_BIT = 0x00000001;
    public static final int GL_CLIENT_VERTEX_ARRAY_BIT = 0x00000002;
    public static final int GL_CLIENT_ALL_ATTRIB_BITS = 0xFFFFFFFF;

    // ==================== R2-2 扩面：GL13 压缩纹理格式 ====================
    public static final int GL_COMPRESSED_ALPHA = 0x84E6;
    public static final int GL_COMPRESSED_LUMINANCE = 0x84E7;
    public static final int GL_COMPRESSED_LUMINANCE_ALPHA = 0x84E8;
    public static final int GL_COMPRESSED_INTENSITY = 0x84E9;
    public static final int GL_COMPRESSED_RGB = 0x84F0;
    public static final int GL_COMPRESSED_RGBA = 0x84F1;

    // ==================== R2-2 扩面：GL20 程序/着色器对象状态 ====================
    public static final int GL_DELETE_STATUS = 0x8B80;
    public static final int GL_ATTACHED_SHADERS = 0x8B85;
    public static final int GL_ACTIVE_UNIFORMS = 0x8B86;
    public static final int GL_ACTIVE_UNIFORM_MAX_LENGTH = 0x8B87;
    public static final int GL_SHADER_SOURCE_LENGTH = 0x8B88;
    public static final int GL_ACTIVE_ATTRIBUTES = 0x8B89;
    public static final int GL_ACTIVE_ATTRIBUTE_MAX_LENGTH = 0x8B8A;
    public static final int GL_CURRENT_PROGRAM = 0x8B8D;

    private GLConstants() {
    }

    /**
     * 与宿主 LWJGL3（GL11C/GL13C/GL20C）同名字段逐一比对常量值。
     * 返回值不一致的常量数（恒 0 为正常；>0 = 宿主非标移植证据）。
     */
    public static int verifyAgainstHost() {
        int checked = 0;
        int mismatch = 0;
        Field[] mine = GLConstants.class.getDeclaredFields();
        for (Field constant : mine) {
            if (!Modifier.isStatic(constant.getModifiers()) || constant.getType() != int.class) {
                continue;
            }
            Integer hostValue = hostValue(constant.getName());
            if (hostValue == null) {
                continue; // 宿主无此名（或无宿主）——跳过
            }
            checked++;
            int mineValue;
            try {
                constant.setAccessible(true);
                mineValue = constant.getInt(null);
            } catch (IllegalAccessException unreadable) {
                continue;
            }
            if (mineValue != hostValue.intValue()) {
                mismatch++;
                NexusLogger.warn("F12-GL-CONST-MISMATCH " + constant.getName()
                        + ": bridge=" + mineValue + " host=" + hostValue);
            }
        }
        if (checked > 0) {
            NexusLogger.info("F12-GL-CONST verified " + checked + " GL_ constants against host "
                    + "(mismatch=" + mismatch + ")");
        }
        return mismatch;
    }

    /** 三 profile 宿主类中按名取 GL_ int 常量（找不到返回 null）。 */
    private static Integer hostValue(String name) {
        Class<?>[] profiles = {GLDispatch.hostClass(GLDispatch.PROFILE_GL11),
                GLDispatch.hostClass(GLDispatch.PROFILE_GL13),
                GLDispatch.hostClass(GLDispatch.PROFILE_GL20)};
        for (Class<?> profile : profiles) {
            if (profile == null) {
                continue;
            }
            try {
                Field field = profile.getField(name);
                if (Modifier.isStatic(field.getModifiers()) && field.getType() == int.class) {
                    return Integer.valueOf(field.getInt(null));
                }
            } catch (NoSuchFieldException notInThisProfile) {
                // 该 profile 无此常量名——继续查下一 profile
            } catch (IllegalAccessException unreadable) {
                // 不可读字段按缺失处理
            }
        }
        return null;
    }

    /** 证据摘要。 */
    public static String describe() {
        return "GL_ constants re-exported (LWJGL2/3 spec-identical values), count="
                + countExported();
    }

    private static int countExported() {
        int count = 0;
        for (Field field : GLConstants.class.getDeclaredFields()) {
            if (Modifier.isStatic(field.getModifiers()) && field.getType() == int.class) {
                count++;
            }
        }
        return count;
    }
}
