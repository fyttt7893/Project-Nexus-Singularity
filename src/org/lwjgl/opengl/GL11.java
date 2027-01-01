package org.lwjgl.opengl;

import nexus.render.opengl.GL11Bridge;
import nexus.render.opengl.GLConstants;
import nexus.render.opengl.GLListBridge;
import nexus.render.opengl.LWJGL2Shim;
import nexus.render.opengl.OpenGLRendererBridge;

import java.nio.ByteBuffer;
import java.nio.DoubleBuffer;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.nio.ShortBuffer;

/**
 * F12/R2-2: LWJGL2 org.lwjgl.opengl.GL11 影子垫片（mod 舱可见面）。
 *
 * 远古渲染系 mod（OptiFine 1.12 前形态、旧光影 core）静态引用
 * org.lwjgl.opengl.GL11；dedicated/headless 宿主零 LWJGL 时该引用在
 * 类解析期即 NoClassDefFoundError（F12 混沌槽 FAILED 的根因面之一）。
 *
 * 本垫片方法面与 LWJGL2 原生 API 同签名（方法名/参数/返回），每个方法
 * 体一行委托 nexus.render.opengl.GL11Bridge（固定管线矩阵）/ GLListBridge
 *（显示列表族，R2-14 桥）——宿主有 LWJGL3 时经 GLDispatch 转发到
 * GL11C（GLxx 兜底），无宿主时每方法一次 F12-GL-DEGRADE 后安全吞掉。
 * GL_ 常量从 GLConstants 转发（Khronos 规范值，LWJGL2/3 一致）。
 *
 * 本类实现 LWJGL2Shim 标记：GLDispatch 宿主解析跳过自家垫片（防自转发
 * 递归）；GL13/GL20 垫片镜像 LWJGL2 的继承链（GL20 extends GL13
 * extends GL11），故静态面全量可用。GL_TRUE/GL_FALSE 等常量与真实
 * 宿主面同值同义。
 */
public class GL11 implements LWJGL2Shim {

    static {
        OpenGLRendererBridge.noteLegacyResolution("org.lwjgl.opengl.GL11");
    }

    /** LWJGL2 同构：GL11 是继承链基座（GL13/GL20 静态面经继承可达）；
     *  静态门面禁止实例化。 */
    protected GL11() {
        throw new IllegalStateException("GL11 is a static LWJGL2 facade; instantiation is not supported");
    }

    // ==================== 图元类型 ====================
    public static final int GL_POINTS = GLConstants.GL_POINTS;
    public static final int GL_LINES = GLConstants.GL_LINES;
    public static final int GL_LINE_LOOP = GLConstants.GL_LINE_LOOP;
    public static final int GL_LINE_STRIP = GLConstants.GL_LINE_STRIP;
    public static final int GL_TRIANGLES = GLConstants.GL_TRIANGLES;
    public static final int GL_TRIANGLE_STRIP = GLConstants.GL_TRIANGLE_STRIP;
    public static final int GL_TRIANGLE_FAN = GLConstants.GL_TRIANGLE_FAN;
    public static final int GL_QUADS = GLConstants.GL_QUADS;
    public static final int GL_QUAD_STRIP = GLConstants.GL_QUAD_STRIP;
    public static final int GL_POLYGON = GLConstants.GL_POLYGON;

    // ==================== 矩阵模式 ====================
    public static final int GL_MODELVIEW = GLConstants.GL_MODELVIEW;
    public static final int GL_PROJECTION = GLConstants.GL_PROJECTION;
    public static final int GL_TEXTURE = GLConstants.GL_TEXTURE;
    public static final int GL_MATRIX_MODE = GLConstants.GL_MATRIX_MODE;

    // ==================== 布尔 ====================
    public static final int GL_FALSE = GLConstants.GL_FALSE;
    public static final int GL_TRUE = GLConstants.GL_TRUE;

    // ==================== 清缓冲位 ====================
    public static final int GL_DEPTH_BUFFER_BIT = GLConstants.GL_DEPTH_BUFFER_BIT;
    public static final int GL_ACCUM_BUFFER_BIT = GLConstants.GL_ACCUM_BUFFER_BIT;
    public static final int GL_STENCIL_BUFFER_BIT = GLConstants.GL_STENCIL_BUFFER_BIT;
    public static final int GL_COLOR_BUFFER_BIT = GLConstants.GL_COLOR_BUFFER_BIT;

    // ==================== 属性栈位（glPushAttrib/glPopAttrib）====================
    public static final int GL_CURRENT_BIT = GLConstants.GL_CURRENT_BIT;
    public static final int GL_POINT_BIT = GLConstants.GL_POINT_BIT;
    public static final int GL_LINE_BIT = GLConstants.GL_LINE_BIT;
    public static final int GL_POLYGON_BIT = GLConstants.GL_POLYGON_BIT;
    public static final int GL_POLYGON_STIPPLE_BIT = GLConstants.GL_POLYGON_STIPPLE_BIT;
    public static final int GL_PIXEL_MODE_BIT = GLConstants.GL_PIXEL_MODE_BIT;
    public static final int GL_LIGHTING_BIT = GLConstants.GL_LIGHTING_BIT;
    public static final int GL_FOG_BIT = GLConstants.GL_FOG_BIT;
    public static final int GL_VIEWPORT_BIT = GLConstants.GL_VIEWPORT_BIT;
    public static final int GL_TRANSFORM_BIT = GLConstants.GL_TRANSFORM_BIT;
    public static final int GL_ENABLE_BIT = GLConstants.GL_ENABLE_BIT;
    public static final int GL_HINT_BIT = GLConstants.GL_HINT_BIT;
    public static final int GL_EVAL_BIT = GLConstants.GL_EVAL_BIT;
    public static final int GL_LIST_BIT = GLConstants.GL_LIST_BIT;
    public static final int GL_TEXTURE_BIT = GLConstants.GL_TEXTURE_BIT;
    public static final int GL_SCISSOR_BIT = GLConstants.GL_SCISSOR_BIT;
    public static final int GL_ALL_ATTRIB_BITS = GLConstants.GL_ALL_ATTRIB_BITS;

    // ==================== 客户端属性位 ====================
    public static final int GL_CLIENT_PIXEL_STORE_BIT = GLConstants.GL_CLIENT_PIXEL_STORE_BIT;
    public static final int GL_CLIENT_VERTEX_ARRAY_BIT = GLConstants.GL_CLIENT_VERTEX_ARRAY_BIT;
    public static final int GL_CLIENT_ALL_ATTRIB_BITS = GLConstants.GL_CLIENT_ALL_ATTRIB_BITS;

    // ==================== 客户端状态数组 ====================
    public static final int GL_VERTEX_ARRAY = GLConstants.GL_VERTEX_ARRAY;
    public static final int GL_NORMAL_ARRAY = GLConstants.GL_NORMAL_ARRAY;
    public static final int GL_COLOR_ARRAY = GLConstants.GL_COLOR_ARRAY;
    public static final int GL_INDEX_ARRAY = GLConstants.GL_INDEX_ARRAY;
    public static final int GL_TEXTURE_COORD_ARRAY = GLConstants.GL_TEXTURE_COORD_ARRAY;
    public static final int GL_EDGE_FLAG_ARRAY = GLConstants.GL_EDGE_FLAG_ARRAY;

    // ==================== 能力位 ====================
    public static final int GL_BLEND = GLConstants.GL_BLEND;
    public static final int GL_DEPTH_TEST = GLConstants.GL_DEPTH_TEST;
    public static final int GL_ALPHA_TEST = GLConstants.GL_ALPHA_TEST;
    public static final int GL_LIGHTING = GLConstants.GL_LIGHTING;
    public static final int GL_TEXTURE_2D = GLConstants.GL_TEXTURE_2D;
    public static final int GL_CULL_FACE = GLConstants.GL_CULL_FACE;
    public static final int GL_FOG = GLConstants.GL_FOG;
    public static final int GL_NORMALIZE = GLConstants.GL_NORMALIZE;
    public static final int GL_SCISSOR_TEST = GLConstants.GL_SCISSOR_TEST;
    public static final int GL_STENCIL_TEST = GLConstants.GL_STENCIL_TEST;
    public static final int GL_DITHER = GLConstants.GL_DITHER;
    public static final int GL_MULTISAMPLE = GLConstants.GL_MULTISAMPLE;
    public static final int GL_LIGHT0 = GLConstants.GL_LIGHT0;
    public static final int GL_LIGHT1 = GLConstants.GL_LIGHT1;
    public static final int GL_LIGHT2 = GLConstants.GL_LIGHT2;
    public static final int GL_LIGHT3 = GLConstants.GL_LIGHT3;
    public static final int GL_LIGHT4 = GLConstants.GL_LIGHT4;
    public static final int GL_LIGHT5 = GLConstants.GL_LIGHT5;
    public static final int GL_LIGHT6 = GLConstants.GL_LIGHT6;
    public static final int GL_LIGHT7 = GLConstants.GL_LIGHT7;
    public static final int GL_POINT_SMOOTH = GLConstants.GL_POINT_SMOOTH;
    public static final int GL_LINE_STIPPLE = GLConstants.GL_LINE_STIPPLE;

    // ==================== 面选择 ====================
    public static final int GL_FRONT = GLConstants.GL_FRONT;
    public static final int GL_BACK = GLConstants.GL_BACK;
    public static final int GL_FRONT_AND_BACK = GLConstants.GL_FRONT_AND_BACK;

    // ==================== 纹理参数 ====================
    public static final int GL_TEXTURE_MAG_FILTER = GLConstants.GL_TEXTURE_MAG_FILTER;
    public static final int GL_TEXTURE_MIN_FILTER = GLConstants.GL_TEXTURE_MIN_FILTER;
    public static final int GL_TEXTURE_WRAP_S = GLConstants.GL_TEXTURE_WRAP_S;
    public static final int GL_TEXTURE_WRAP_T = GLConstants.GL_TEXTURE_WRAP_T;
    public static final int GL_NEAREST = GLConstants.GL_NEAREST;
    public static final int GL_LINEAR = GLConstants.GL_LINEAR;
    public static final int GL_NEAREST_MIPMAP_NEAREST = GLConstants.GL_NEAREST_MIPMAP_NEAREST;
    public static final int GL_LINEAR_MIPMAP_NEAREST = GLConstants.GL_LINEAR_MIPMAP_NEAREST;
    public static final int GL_NEAREST_MIPMAP_LINEAR = GLConstants.GL_NEAREST_MIPMAP_LINEAR;
    public static final int GL_LINEAR_MIPMAP_LINEAR = GLConstants.GL_LINEAR_MIPMAP_LINEAR;
    public static final int GL_REPEAT = GLConstants.GL_REPEAT;
    public static final int GL_CLAMP = GLConstants.GL_CLAMP;
    public static final int GL_CLAMP_TO_EDGE = GLConstants.GL_CLAMP_TO_EDGE;

    // ==================== 纹理目标 / 绑定 ====================
    public static final int GL_TEXTURE_1D = GLConstants.GL_TEXTURE_1D;
    public static final int GL_TEXTURE_BINDING_2D = GLConstants.GL_TEXTURE_BINDING_2D;

    // ==================== 纹理环境 ====================
    public static final int GL_TEXTURE_ENV = GLConstants.GL_TEXTURE_ENV;
    public static final int GL_TEXTURE_ENV_MODE = GLConstants.GL_TEXTURE_ENV_MODE;
    public static final int GL_MODULATE = GLConstants.GL_MODULATE;
    public static final int GL_DECAL = GLConstants.GL_DECAL;
    public static final int GL_REPLACE = GLConstants.GL_REPLACE;
    public static final int GL_ADD = GLConstants.GL_ADD;

    // ==================== 像素格式与类型 ====================
    public static final int GL_RED = GLConstants.GL_RED;
    public static final int GL_ALPHA = GLConstants.GL_ALPHA;
    public static final int GL_RGB = GLConstants.GL_RGB;
    public static final int GL_RGBA = GLConstants.GL_RGBA;
    public static final int GL_LUMINANCE = GLConstants.GL_LUMINANCE;
    public static final int GL_BGRA = GLConstants.GL_BGRA;
    public static final int GL_BYTE = GLConstants.GL_BYTE;
    public static final int GL_UNSIGNED_BYTE = GLConstants.GL_UNSIGNED_BYTE;
    public static final int GL_SHORT = GLConstants.GL_SHORT;
    public static final int GL_UNSIGNED_SHORT = GLConstants.GL_UNSIGNED_SHORT;
    public static final int GL_INT = GLConstants.GL_INT;
    public static final int GL_UNSIGNED_INT = GLConstants.GL_UNSIGNED_INT;
    public static final int GL_FLOAT = GLConstants.GL_FLOAT;
    public static final int GL_DOUBLE = GLConstants.GL_DOUBLE;
    public static final int GL_2_BYTES = GLConstants.GL_2_BYTES;
    public static final int GL_3_BYTES = GLConstants.GL_3_BYTES;
    public static final int GL_4_BYTES = GLConstants.GL_4_BYTES;

    // ==================== 混合方程因子 ====================
    public static final int GL_ZERO = GLConstants.GL_ZERO;
    public static final int GL_ONE = GLConstants.GL_ONE;
    public static final int GL_SRC_COLOR = GLConstants.GL_SRC_COLOR;
    public static final int GL_ONE_MINUS_SRC_COLOR = GLConstants.GL_ONE_MINUS_SRC_COLOR;
    public static final int GL_SRC_ALPHA = GLConstants.GL_SRC_ALPHA;
    public static final int GL_ONE_MINUS_SRC_ALPHA = GLConstants.GL_ONE_MINUS_SRC_ALPHA;
    public static final int GL_DST_ALPHA = GLConstants.GL_DST_ALPHA;
    public static final int GL_ONE_MINUS_DST_ALPHA = GLConstants.GL_ONE_MINUS_DST_ALPHA;
    public static final int GL_DST_COLOR = GLConstants.GL_DST_COLOR;
    public static final int GL_ONE_MINUS_DST_COLOR = GLConstants.GL_ONE_MINUS_DST_COLOR;
    public static final int GL_SRC_ALPHA_SATURATE = GLConstants.GL_SRC_ALPHA_SATURATE;

    // ==================== 比较 / 深度 / Alpha 函数 ====================
    public static final int GL_NEVER = GLConstants.GL_NEVER;
    public static final int GL_LESS = GLConstants.GL_LESS;
    public static final int GL_EQUAL = GLConstants.GL_EQUAL;
    public static final int GL_LEQUAL = GLConstants.GL_LEQUAL;
    public static final int GL_GREATER = GLConstants.GL_GREATER;
    public static final int GL_NOTEQUAL = GLConstants.GL_NOTEQUAL;
    public static final int GL_GEQUAL = GLConstants.GL_GEQUAL;
    public static final int GL_ALWAYS = GLConstants.GL_ALWAYS;

    // ==================== 着色 / 多边形模式 ====================
    public static final int GL_FLAT = GLConstants.GL_FLAT;
    public static final int GL_SMOOTH = GLConstants.GL_SMOOTH;
    public static final int GL_POINT = GLConstants.GL_POINT;
    public static final int GL_LINE = GLConstants.GL_LINE;
    public static final int GL_FILL = GLConstants.GL_FILL;

    // ==================== 光照 ====================
    public static final int GL_LIGHT_MODEL_LOCAL_VIEWER = GLConstants.GL_LIGHT_MODEL_LOCAL_VIEWER;
    public static final int GL_LIGHT_MODEL_TWO_SIDE = GLConstants.GL_LIGHT_MODEL_TWO_SIDE;
    public static final int GL_LIGHT_MODEL_AMBIENT = GLConstants.GL_LIGHT_MODEL_AMBIENT;
    public static final int GL_AMBIENT = GLConstants.GL_AMBIENT;
    public static final int GL_DIFFUSE = GLConstants.GL_DIFFUSE;
    public static final int GL_SPECULAR = GLConstants.GL_SPECULAR;
    public static final int GL_POSITION = GLConstants.GL_POSITION;
    public static final int GL_SPOT_DIRECTION = GLConstants.GL_SPOT_DIRECTION;
    public static final int GL_SPOT_EXPONENT = GLConstants.GL_SPOT_EXPONENT;
    public static final int GL_SPOT_CUTOFF = GLConstants.GL_SPOT_CUTOFF;
    public static final int GL_CONSTANT_ATTENUATION = GLConstants.GL_CONSTANT_ATTENUATION;
    public static final int GL_LINEAR_ATTENUATION = GLConstants.GL_LINEAR_ATTENUATION;
    public static final int GL_QUADRATIC_ATTENUATION = GLConstants.GL_QUADRATIC_ATTENUATION;

    // ==================== 材质 ====================
    public static final int GL_EMISSION = GLConstants.GL_EMISSION;
    public static final int GL_SHININESS = GLConstants.GL_SHININESS;
    public static final int GL_AMBIENT_AND_DIFFUSE = GLConstants.GL_AMBIENT_AND_DIFFUSE;
    public static final int GL_COLOR_INDEXES = GLConstants.GL_COLOR_INDEXES;

    // ==================== 雾 ====================
    public static final int GL_FOG_INDEX = GLConstants.GL_FOG_INDEX;
    public static final int GL_FOG_DENSITY = GLConstants.GL_FOG_DENSITY;
    public static final int GL_FOG_START = GLConstants.GL_FOG_START;
    public static final int GL_FOG_END = GLConstants.GL_FOG_END;
    public static final int GL_FOG_MODE = GLConstants.GL_FOG_MODE;
    public static final int GL_FOG_COLOR = GLConstants.GL_FOG_COLOR;
    public static final int GL_EXP = GLConstants.GL_EXP;
    public static final int GL_EXP2 = GLConstants.GL_EXP2;

    // ==================== 显示列表 ====================
    public static final int GL_COMPILE = GLListBridge.GL_COMPILE;
    public static final int GL_COMPILE_AND_EXECUTE = GLListBridge.GL_COMPILE_AND_EXECUTE;

    // ==================== 裁剪平面 ====================
    public static final int GL_CLIP_PLANE0 = GLConstants.GL_CLIP_PLANE0;
    public static final int GL_CLIP_PLANE1 = GLConstants.GL_CLIP_PLANE1;
    public static final int GL_CLIP_PLANE2 = GLConstants.GL_CLIP_PLANE2;
    public static final int GL_CLIP_PLANE3 = GLConstants.GL_CLIP_PLANE3;
    public static final int GL_CLIP_PLANE4 = GLConstants.GL_CLIP_PLANE4;
    public static final int GL_CLIP_PLANE5 = GLConstants.GL_CLIP_PLANE5;

    // ==================== 提示 ====================
    public static final int GL_PERSPECTIVE_CORRECTION_HINT = GLConstants.GL_PERSPECTIVE_CORRECTION_HINT;
    public static final int GL_POINT_SMOOTH_HINT = GLConstants.GL_POINT_SMOOTH_HINT;
    public static final int GL_LINE_SMOOTH_HINT = GLConstants.GL_LINE_SMOOTH_HINT;
    public static final int GL_POLYGON_SMOOTH_HINT = GLConstants.GL_POLYGON_SMOOTH_HINT;
    public static final int GL_FOG_HINT = GLConstants.GL_FOG_HINT;
    public static final int GL_DONT_CARE = GLConstants.GL_DONT_CARE;
    public static final int GL_FASTEST = GLConstants.GL_FASTEST;
    public static final int GL_NICEST = GLConstants.GL_NICEST;

    // ==================== 像素存储 ====================
    public static final int GL_UNPACK_ALIGNMENT = GLConstants.GL_UNPACK_ALIGNMENT;
    public static final int GL_PACK_ALIGNMENT = GLConstants.GL_PACK_ALIGNMENT;
    public static final int GL_UNPACK_ROW_LENGTH = GLConstants.GL_UNPACK_ROW_LENGTH;
    public static final int GL_UNPACK_SKIP_ROWS = GLConstants.GL_UNPACK_SKIP_ROWS;
    public static final int GL_UNPACK_SKIP_PIXELS = GLConstants.GL_UNPACK_SKIP_PIXELS;
    public static final int GL_PACK_ROW_LENGTH = GLConstants.GL_PACK_ROW_LENGTH;

    // ==================== 点 / 线栅格 ====================
    public static final int GL_POINT_SIZE = GLConstants.GL_POINT_SIZE;
    public static final int GL_LINE_STIPPLE_PATTERN = GLConstants.GL_LINE_STIPPLE_PATTERN;
    public static final int GL_LINE_STIPPLE_REPEAT = GLConstants.GL_LINE_STIPPLE_REPEAT;

    // ==================== 多边形偏移 ====================
    public static final int GL_POLYGON_OFFSET_UNITS = GLConstants.GL_POLYGON_OFFSET_UNITS;
    public static final int GL_POLYGON_OFFSET_POINT = GLConstants.GL_POLYGON_OFFSET_POINT;
    public static final int GL_POLYGON_OFFSET_LINE = GLConstants.GL_POLYGON_OFFSET_LINE;
    public static final int GL_POLYGON_OFFSET_FILL = GLConstants.GL_POLYGON_OFFSET_FILL;
    public static final int GL_POLYGON_OFFSET_FACTOR = GLConstants.GL_POLYGON_OFFSET_FACTOR;

    // ==================== 绘制 / 读取缓冲面 ====================
    public static final int GL_NONE = GLConstants.GL_NONE;
    public static final int GL_FRONT_LEFT = GLConstants.GL_FRONT_LEFT;
    public static final int GL_FRONT_RIGHT = GLConstants.GL_FRONT_RIGHT;
    public static final int GL_BACK_LEFT = GLConstants.GL_BACK_LEFT;
    public static final int GL_BACK_RIGHT = GLConstants.GL_BACK_RIGHT;
    public static final int GL_AUX0 = GLConstants.GL_AUX0;
    public static final int GL_AUX1 = GLConstants.GL_AUX1;
    public static final int GL_AUX2 = GLConstants.GL_AUX2;
    public static final int GL_AUX3 = GLConstants.GL_AUX3;

    // ==================== 错误码 / 查询目标 ====================
    public static final int GL_NO_ERROR = GLConstants.GL_NO_ERROR;
    public static final int GL_INVALID_ENUM = GLConstants.GL_INVALID_ENUM;
    public static final int GL_INVALID_VALUE = GLConstants.GL_INVALID_VALUE;
    public static final int GL_INVALID_OPERATION = GLConstants.GL_INVALID_OPERATION;
    public static final int GL_STACK_OVERFLOW = GLConstants.GL_STACK_OVERFLOW;
    public static final int GL_STACK_UNDERFLOW = GLConstants.GL_STACK_UNDERFLOW;
    public static final int GL_OUT_OF_MEMORY = GLConstants.GL_OUT_OF_MEMORY;
    public static final int GL_MAX_TEXTURE_SIZE = GLConstants.GL_MAX_TEXTURE_SIZE;
    public static final int GL_VIEWPORT = GLConstants.GL_VIEWPORT;
    public static final int GL_VENDOR = GLConstants.GL_VENDOR;
    public static final int GL_RENDERER = GLConstants.GL_RENDERER;
    public static final int GL_VERSION = GLConstants.GL_VERSION;
    public static final int GL_EXTENSIONS = GLConstants.GL_EXTENSIONS;

    // ==================== 图元定界 ====================

    public static void glBegin(int mode) {
        GL11Bridge.glBegin(mode);
    }

    public static void glEnd() {
        GL11Bridge.glEnd();
    }

    // ==================== 顶点流 ====================

    public static void glVertex2f(float x, float y) {
        GL11Bridge.glVertex2f(x, y);
    }

    public static void glVertex2d(double x, double y) {
        GL11Bridge.glVertex2d(x, y);
    }

    public static void glVertex2i(int x, int y) {
        GL11Bridge.glVertex2i(x, y);
    }

    public static void glVertex3f(float x, float y, float z) {
        GL11Bridge.glVertex3f(x, y, z);
    }

    public static void glVertex3d(double x, double y, double z) {
        GL11Bridge.glVertex3d(x, y, z);
    }

    public static void glVertex3i(int x, int y, int z) {
        GL11Bridge.glVertex3i(x, y, z);
    }

    public static void glVertex4f(float x, float y, float z, float w) {
        GL11Bridge.glVertex4f(x, y, z, w);
    }

    public static void glVertex4d(double x, double y, double z, double w) {
        GL11Bridge.glVertex4d(x, y, z, w);
    }

    public static void glVertex4i(int x, int y, int z, int w) {
        GL11Bridge.glVertex4i(x, y, z, w);
    }

    // ==================== 颜色流 ====================

    public static void glColor3f(float red, float green, float blue) {
        GL11Bridge.glColor3f(red, green, blue);
    }

    public static void glColor3d(double red, double green, double blue) {
        GL11Bridge.glColor3d(red, green, blue);
    }

    public static void glColor3i(int red, int green, int blue) {
        GL11Bridge.glColor3i(red, green, blue);
    }

    public static void glColor3ub(byte red, byte green, byte blue) {
        GL11Bridge.glColor3ub(red, green, blue);
    }

    public static void glColor4f(float red, float green, float blue, float alpha) {
        GL11Bridge.glColor4f(red, green, blue, alpha);
    }

    public static void glColor4d(double red, double green, double blue, double alpha) {
        GL11Bridge.glColor4d(red, green, blue, alpha);
    }

    public static void glColor4i(int red, int green, int blue, int alpha) {
        GL11Bridge.glColor4i(red, green, blue, alpha);
    }

    public static void glColor4ub(byte red, byte green, byte blue, byte alpha) {
        GL11Bridge.glColor4ub(red, green, blue, alpha);
    }

    // ==================== 纹理坐标 / 法线 ====================

    public static void glTexCoord2f(float s, float t) {
        GL11Bridge.glTexCoord2f(s, t);
    }

    public static void glTexCoord2d(double s, double t) {
        GL11Bridge.glTexCoord2d(s, t);
    }

    public static void glTexCoord3f(float s, float t, float r) {
        GL11Bridge.glTexCoord3f(s, t, r);
    }

    public static void glTexCoord4f(float s, float t, float r, float q) {
        GL11Bridge.glTexCoord4f(s, t, r, q);
    }

    public static void glNormal3f(float nx, float ny, float nz) {
        GL11Bridge.glNormal3f(nx, ny, nz);
    }

    public static void glNormal3d(double nx, double ny, double nz) {
        GL11Bridge.glNormal3d(nx, ny, nz);
    }

    // ==================== 纹理对象 ====================

    public static void glBindTexture(int target, int texture) {
        GL11Bridge.glBindTexture(target, texture);
    }

    public static void glTexImage2D(int target, int level, int internalFormat, int width,
                                   int height, int border, int format, int type,
                                   ByteBuffer pixels) {
        GL11Bridge.glTexImage2D(target, level, internalFormat, width, height, border, format,
                type, pixels);
    }

    public static void glTexImage2D(int target, int level, int internalFormat, int width,
                                   int height, int border, int format, int type,
                                   IntBuffer pixels) {
        GL11Bridge.glTexImage2D(target, level, internalFormat, width, height, border, format,
                type, pixels);
    }

    public static void glTexParameteri(int target, int pname, int param) {
        GL11Bridge.glTexParameteri(target, pname, param);
    }

    public static void glGenTextures(IntBuffer textures) {
        GL11Bridge.glGenTextures(textures);
    }

    public static void glDeleteTextures(IntBuffer textures) {
        GL11Bridge.glDeleteTextures(textures);
    }

    public static boolean glIsTexture(int texture) {
        return GL11Bridge.glIsTexture(texture);
    }

    // ==================== 矩阵栈 ====================

    public static void glMatrixMode(int mode) {
        GL11Bridge.glMatrixMode(mode);
    }

    public static void glLoadIdentity() {
        GL11Bridge.glLoadIdentity();
    }

    public static void glPushMatrix() {
        GL11Bridge.glPushMatrix();
    }

    public static void glPopMatrix() {
        GL11Bridge.glPopMatrix();
    }

    public static void glTranslatef(float x, float y, float z) {
        GL11Bridge.glTranslatef(x, y, z);
    }

    public static void glRotatef(float angle, float x, float y, float z) {
        GL11Bridge.glRotatef(angle, x, y, z);
    }

    public static void glScalef(float x, float y, float z) {
        GL11Bridge.glScalef(x, y, z);
    }

    public static void glOrtho(double left, double right, double bottom, double top,
                              double zNear, double zFar) {
        GL11Bridge.glOrtho(left, right, bottom, top, zNear, zFar);
    }

    public static void glFrustum(double left, double right, double bottom, double top,
                                 double zNear, double zFar) {
        GL11Bridge.glFrustum(left, right, bottom, top, zNear, zFar);
    }

    public static void glLoadMatrix(FloatBuffer m) {
        GL11Bridge.glLoadMatrix(m);
    }

    public static void glMultMatrix(FloatBuffer m) {
        GL11Bridge.glMultMatrix(m);
    }

    // ==================== 视口 / 清屏 / 状态开关 ====================

    public static void glViewport(int x, int y, int width, int height) {
        GL11Bridge.glViewport(x, y, width, height);
    }

    public static void glClear(int mask) {
        GL11Bridge.glClear(mask);
    }

    public static void glClearColor(float red, float green, float blue, float alpha) {
        GL11Bridge.glClearColor(red, green, blue, alpha);
    }

    public static void glClearDepth(double depth) {
        GL11Bridge.glClearDepth(depth);
    }

    public static void glClearStencil(int stencil) {
        GL11Bridge.glClearStencil(stencil);
    }

    public static void glEnable(int cap) {
        GL11Bridge.glEnable(cap);
    }

    public static void glDisable(int cap) {
        GL11Bridge.glDisable(cap);
    }

    public static boolean glIsEnabled(int cap) {
        return GL11Bridge.glIsEnabled(cap);
    }

    // ==================== 常用伴随状态 ====================

    public static void glBlendFunc(int sfactor, int dfactor) {
        GL11Bridge.glBlendFunc(sfactor, dfactor);
    }

    public static void glShadeModel(int mode) {
        GL11Bridge.glShadeModel(mode);
    }

    public static void glLineWidth(float width) {
        GL11Bridge.glLineWidth(width);
    }

    public static void glPointSize(float size) {
        GL11Bridge.glPointSize(size);
    }

    public static void glLineStipple(int factor, short pattern) {
        GL11Bridge.glLineStipple(factor, pattern);
    }

    public static void glDepthMask(boolean flag) {
        GL11Bridge.glDepthMask(flag);
    }

    public static void glDepthFunc(int func) {
        GL11Bridge.glDepthFunc(func);
    }

    public static void glDepthRange(double zNear, double zFar) {
        GL11Bridge.glDepthRange(zNear, zFar);
    }

    public static void glAlphaFunc(int func, float ref) {
        GL11Bridge.glAlphaFunc(func, ref);
    }

    public static void glScissor(int x, int y, int width, int height) {
        GL11Bridge.glScissor(x, y, width, height);
    }

    public static void glColorMask(boolean red, boolean green, boolean blue, boolean alpha) {
        GL11Bridge.glColorMask(red, green, blue, alpha);
    }

    public static void glCullFace(int mode) {
        GL11Bridge.glCullFace(mode);
    }

    public static void glPolygonMode(int face, int mode) {
        GL11Bridge.glPolygonMode(face, mode);
    }

    public static void glPolygonOffset(float factor, float units) {
        GL11Bridge.glPolygonOffset(factor, units);
    }

    public static void glHint(int target, int mode) {
        GL11Bridge.glHint(target, mode);
    }

    public static void glPixelStorei(int pname, int param) {
        GL11Bridge.glPixelStorei(pname, param);
    }

    public static void glPushAttrib(int mask) {
        GL11Bridge.glPushAttrib(mask);
    }

    public static void glPopAttrib() {
        GL11Bridge.glPopAttrib();
    }

    public static void glPushClientAttrib(int mask) {
        GL11Bridge.glPushClientAttrib(mask);
    }

    public static void glPopClientAttrib() {
        GL11Bridge.glPopClientAttrib();
    }

    public static void glFlush() {
        GL11Bridge.glFlush();
    }

    public static void glFinish() {
        GL11Bridge.glFinish();
    }

    // ==================== 光照 / 材质 / 雾 / 裁剪 ====================

    public static void glLighti(int light, int pname, int param) {
        GL11Bridge.glLighti(light, pname, param);
    }

    public static void glLightf(int light, int pname, float param) {
        GL11Bridge.glLightf(light, pname, param);
    }

    public static void glLight(int light, int pname, FloatBuffer params) {
        GL11Bridge.glLight(light, pname, params);
    }

    public static void glLightModeli(int pname, int param) {
        GL11Bridge.glLightModeli(pname, param);
    }

    public static void glLightModelf(int pname, float param) {
        GL11Bridge.glLightModelf(pname, param);
    }

    public static void glMateriali(int face, int pname, int param) {
        GL11Bridge.glMateriali(face, pname, param);
    }

    public static void glMaterialf(int face, int pname, float param) {
        GL11Bridge.glMaterialf(face, pname, param);
    }

    public static void glMaterial(int face, int pname, FloatBuffer params) {
        GL11Bridge.glMaterial(face, pname, params);
    }

    public static void glFogi(int pname, int param) {
        GL11Bridge.glFogi(pname, param);
    }

    public static void glFogf(int pname, float param) {
        GL11Bridge.glFogf(pname, param);
    }

    public static void glFog(int pname, FloatBuffer params) {
        GL11Bridge.glFog(pname, params);
    }

    public static void glClipPlane(int plane, DoubleBuffer equation) {
        GL11Bridge.glClipPlane(plane, equation);
    }

    // ==================== 绘制 ====================

    public static void glDrawArrays(int mode, int first, int count) {
        GL11Bridge.glDrawArrays(mode, first, count);
    }

    public static void glDrawElements(int mode, int count, int type, ByteBuffer indices) {
        GL11Bridge.glDrawElements(mode, count, type, indices);
    }

    public static void glDrawElements(int mode, int count, int type, long indices) {
        GL11Bridge.glDrawElements(mode, count, type, indices);
    }

    public static void glDrawPixels(int width, int height, int format, int type,
                                    ByteBuffer pixels) {
        GL11Bridge.glDrawPixels(width, height, format, type, pixels);
    }

    // ==================== 显示列表族（→ GLListBridge，R2-14 桥）====================

    public static void glNewList(int list, int mode) {
        GLListBridge.glNewList(list, mode);
    }

    public static void glEndList() {
        GLListBridge.glEndList();
    }

    public static void glCallList(int list) {
        GLListBridge.glCallList(list);
    }

    public static void glCallLists(int n, int type, ByteBuffer lists) {
        GLListBridge.glCallLists(n, type, lists);
    }

    /** R3-3 补面：glCallLists 缓冲族变体（LWJGL2 同签名，字形批次整型名最常用）。 */
    public static void glCallLists(int n, int type, ShortBuffer lists) {
        GLListBridge.glCallLists(n, type, lists);
    }

    public static void glCallLists(int n, int type, IntBuffer lists) {
        GLListBridge.glCallLists(n, type, lists);
    }

    public static void glCallLists(int n, int type, FloatBuffer lists) {
        GLListBridge.glCallLists(n, type, lists);
    }

    public static void glCallLists(int n, int type, DoubleBuffer lists) {
        GLListBridge.glCallLists(n, type, lists);
    }

    public static int glGenLists(int count) {
        return GLListBridge.glGenLists(count);
    }

    public static void glDeleteLists(int list, int count) {
        GLListBridge.glDeleteLists(list, count);
    }

    public static boolean glIsList(int list) {
        return GLListBridge.glIsList(list);
    }

    public static void glListBase(int base) {
        GLListBridge.glListBase(base);
    }

    // ==================== 客户端状态数组 ====================

    public static void glEnableClientState(int cap) {
        GL11Bridge.glEnableClientState(cap);
    }

    public static void glDisableClientState(int cap) {
        GL11Bridge.glDisableClientState(cap);
    }

    public static void glVertexPointer(int size, int type, int stride, FloatBuffer pointer) {
        GL11Bridge.glVertexPointer(size, type, stride, pointer);
    }

    public static void glVertexPointer(int size, int type, int stride, ByteBuffer pointer) {
        GL11Bridge.glVertexPointer(size, type, stride, pointer);
    }

    public static void glVertexPointer(int size, boolean unsigned, int stride,
                                       ByteBuffer pointer) {
        GL11Bridge.glVertexPointer(size, unsigned, stride, pointer);
    }

    public static void glVertexPointer(int size, int type, int stride, long pointer) {
        GL11Bridge.glVertexPointer(size, type, stride, pointer);
    }

    public static void glColorPointer(int size, int type, int stride, FloatBuffer pointer) {
        GL11Bridge.glColorPointer(size, type, stride, pointer);
    }

    public static void glColorPointer(int size, int type, int stride, ByteBuffer pointer) {
        GL11Bridge.glColorPointer(size, type, stride, pointer);
    }

    public static void glColorPointer(int size, boolean unsigned, int stride,
                                      ByteBuffer pointer) {
        GL11Bridge.glColorPointer(size, unsigned, stride, pointer);
    }

    public static void glColorPointer(int size, int type, int stride, long pointer) {
        GL11Bridge.glColorPointer(size, type, stride, pointer);
    }

    public static void glNormalPointer(int type, int stride, FloatBuffer pointer) {
        GL11Bridge.glNormalPointer(type, stride, pointer);
    }

    public static void glNormalPointer(int type, int stride, ByteBuffer pointer) {
        GL11Bridge.glNormalPointer(type, stride, pointer);
    }

    public static void glNormalPointer(boolean unsigned, int stride, ByteBuffer pointer) {
        GL11Bridge.glNormalPointer(unsigned, stride, pointer);
    }

    public static void glNormalPointer(int type, int stride, long pointer) {
        GL11Bridge.glNormalPointer(type, stride, pointer);
    }

    public static void glTexCoordPointer(int size, int type, int stride, FloatBuffer pointer) {
        GL11Bridge.glTexCoordPointer(size, type, stride, pointer);
    }

    public static void glTexCoordPointer(int size, int type, int stride, ByteBuffer pointer) {
        GL11Bridge.glTexCoordPointer(size, type, stride, pointer);
    }

    public static void glTexCoordPointer(int size, boolean unsigned, int stride,
                                         ByteBuffer pointer) {
        GL11Bridge.glTexCoordPointer(size, unsigned, stride, pointer);
    }

    public static void glTexCoordPointer(int size, int type, int stride, long pointer) {
        GL11Bridge.glTexCoordPointer(size, type, stride, pointer);
    }

    // ==================== 纹理上传补面 / 纹理环境 ====================

    public static void glTexSubImage2D(int target, int level, int xoffset, int yoffset,
                                      int width, int height, int format, int type,
                                      ByteBuffer pixels) {
        GL11Bridge.glTexSubImage2D(target, level, xoffset, yoffset, width, height, format,
                type, pixels);
    }

    public static void glCopyTexImage2D(int target, int level, int internalformat, int x, int y,
                                        int width, int height, int border) {
        GL11Bridge.glCopyTexImage2D(target, level, internalformat, x, y, width, height, border);
    }

    public static void glCopyTexSubImage2D(int target, int level, int xoffset, int yoffset,
                                           int x, int y, int width, int height) {
        GL11Bridge.glCopyTexSubImage2D(target, level, xoffset, yoffset, x, y, width, height);
    }

    public static void glTexImage1D(int target, int level, int internalformat, int width,
                                    int border, int format, int type, ByteBuffer pixels) {
        GL11Bridge.glTexImage1D(target, level, internalformat, width, border, format, type,
                pixels);
    }

    public static void glTexEnvi(int target, int pname, int param) {
        GL11Bridge.glTexEnvi(target, pname, param);
    }

    public static void glTexEnvf(int target, int pname, float param) {
        GL11Bridge.glTexEnvf(target, pname, param);
    }

    // ==================== 像素读写 / 字形定位 / 缓冲面 ====================

    public static void glReadPixels(int x, int y, int width, int height, int format, int type,
                                    ByteBuffer pixels) {
        GL11Bridge.glReadPixels(x, y, width, height, format, type, pixels);
    }

    public static void glGetTexImage(int target, int level, int format, int type,
                                     ByteBuffer pixels) {
        GL11Bridge.glGetTexImage(target, level, format, type, pixels);
    }

    public static void glRasterPos2f(float x, float y) {
        GL11Bridge.glRasterPos2f(x, y);
    }

    public static void glRasterPos2i(int x, int y) {
        GL11Bridge.glRasterPos2i(x, y);
    }

    public static void glReadBuffer(int mode) {
        GL11Bridge.glReadBuffer(mode);
    }

    public static void glDrawBuffer(int mode) {
        GL11Bridge.glDrawBuffer(mode);
    }

    // ==================== 查询（降级路径安全缺省）====================

    public static int glGetError() {
        return GL11Bridge.glGetError();
    }

    public static String glGetString(int name) {
        return GL11Bridge.glGetString(name);
    }

    public static void glGetInteger(int pname, IntBuffer params) {
        GL11Bridge.glGetInteger(pname, params);
    }

    public static void glGetFloat(int pname, FloatBuffer params) {
        GL11Bridge.glGetFloat(pname, params);
    }

    // ==================== R4-11 扩面：模板面（GAP #1）====================

    public static void glStencilOp(int sfail, int dpfail, int dppass) {
        GL11Bridge.glStencilOp(sfail, dpfail, dppass);
    }

    public static void glStencilFunc(int func, int ref, int mask) {
        GL11Bridge.glStencilFunc(func, ref, mask);
    }

    public static void glStencilMask(int mask) {
        GL11Bridge.glStencilMask(mask);
    }

    // ==================== R4-11 扩面：glRect 族（GAP #2）====================

    public static void glRectd(double x1, double y1, double x2, double y2) {
        GL11Bridge.glRectd(x1, y1, x2, y2);
    }

    public static void glRectf(float x1, float y1, float x2, float y2) {
        GL11Bridge.glRectf(x1, y1, x2, y2);
    }

    public static void glRecti(int x1, int y1, int x2, int y2) {
        GL11Bridge.glRecti(x1, y1, x2, y2);
    }

    public static void glRects(short x1, short y1, short x2, short y2) {
        GL11Bridge.glRects(x1, y1, x2, y2);
    }

    public static void glRectd(DoubleBuffer buffer) {
        GL11Bridge.glRectd(buffer);
    }

    public static void glRectf(FloatBuffer buffer) {
        GL11Bridge.glRectf(buffer);
    }

    public static void glRecti(IntBuffer buffer) {
        GL11Bridge.glRecti(buffer);
    }

    public static void glRects(ShortBuffer buffer) {
        GL11Bridge.glRects(buffer);
    }

    // ==================== R4-11 扩面：法线详面（GAP #3）====================

    public static void glNormal3b(byte nx, byte ny, byte nz) {
        GL11Bridge.glNormal3b(nx, ny, nz);
    }

    public static void glNormal3s(short nx, short ny, short nz) {
        GL11Bridge.glNormal3s(nx, ny, nz);
    }

    public static void glNormal3i(int nx, int ny, int nz) {
        GL11Bridge.glNormal3i(nx, ny, nz);
    }

    // ==================== R4-11 扩面：光栅定位详面（GAP #4）====================

    public static void glRasterPos2d(double x, double y) {
        GL11Bridge.glRasterPos2d(x, y);
    }

    public static void glRasterPos2s(short x, short y) {
        GL11Bridge.glRasterPos2s(x, y);
    }

    public static void glRasterPos3d(double x, double y, double z) {
        GL11Bridge.glRasterPos3d(x, y, z);
    }

    public static void glRasterPos3f(float x, float y, float z) {
        GL11Bridge.glRasterPos3f(x, y, z);
    }

    public static void glRasterPos3i(int x, int y, int z) {
        GL11Bridge.glRasterPos3i(x, y, z);
    }

    public static void glRasterPos3s(short x, short y, short z) {
        GL11Bridge.glRasterPos3s(x, y, z);
    }

    public static void glRasterPos4d(double x, double y, double z, double w) {
        GL11Bridge.glRasterPos4d(x, y, z, w);
    }

    public static void glRasterPos4f(float x, float y, float z, float w) {
        GL11Bridge.glRasterPos4f(x, y, z, w);
    }

    public static void glRasterPos4i(int x, int y, int z, int w) {
        GL11Bridge.glRasterPos4i(x, y, z, w);
    }

    public static void glRasterPos4s(short x, short y, short z, short w) {
        GL11Bridge.glRasterPos4s(x, y, z, w);
    }

    // ==================== R4-11 扩面：纹理坐标详面（GAP #5）====================

    public static void glTexCoord1d(double s) {
        GL11Bridge.glTexCoord1d(s);
    }

    public static void glTexCoord1f(float s) {
        GL11Bridge.glTexCoord1f(s);
    }

    public static void glTexCoord1i(int s) {
        GL11Bridge.glTexCoord1i(s);
    }

    public static void glTexCoord1s(short s) {
        GL11Bridge.glTexCoord1s(s);
    }

    public static void glTexCoord2i(int s, int t) {
        GL11Bridge.glTexCoord2i(s, t);
    }

    public static void glTexCoord2s(short s, short t) {
        GL11Bridge.glTexCoord2s(s, t);
    }

    public static void glTexCoord3d(double s, double t, double r) {
        GL11Bridge.glTexCoord3d(s, t, r);
    }

    public static void glTexCoord3i(int s, int t, int r) {
        GL11Bridge.glTexCoord3i(s, t, r);
    }

    public static void glTexCoord3s(short s, short t, short r) {
        GL11Bridge.glTexCoord3s(s, t, r);
    }

    public static void glTexCoord4d(double s, double t, double r, double q) {
        GL11Bridge.glTexCoord4d(s, t, r, q);
    }

    public static void glTexCoord4i(int s, int t, int r, int q) {
        GL11Bridge.glTexCoord4i(s, t, r, q);
    }

    public static void glTexCoord4s(short s, short t, short r, short q) {
        GL11Bridge.glTexCoord4s(s, t, r, q);
    }

    // ==================== R4-11 扩面：双精度矩阵族（GAP #6）====================

    public static void glRotated(double angle, double x, double y, double z) {
        GL11Bridge.glRotated(angle, x, y, z);
    }

    public static void glScaled(double x, double y, double z) {
        GL11Bridge.glScaled(x, y, z);
    }

    public static void glTranslated(double x, double y, double z) {
        GL11Bridge.glTranslated(x, y, z);
    }

    public static void glLoadMatrixd(DoubleBuffer m) {
        GL11Bridge.glLoadMatrixd(m);
    }

    public static void glMultMatrixd(DoubleBuffer m) {
        GL11Bridge.glMultMatrixd(m);
    }

    // ==================== R4-11 扩面：纹理参数补面（GAP #7）====================

    public static void glTexParameterf(int target, int pname, float param) {
        GL11Bridge.glTexParameterf(target, pname, param);
    }

    public static void glTexParameter(int target, int pname, FloatBuffer params) {
        GL11Bridge.glTexParameter(target, pname, params);
    }

    // ==================== R4-11 扩面：纹理坐标生成族（GAP #8）====================

    public static void glTexGeni(int coord, int pname, int param) {
        GL11Bridge.glTexGeni(coord, pname, param);
    }

    public static void glTexGenf(int coord, int pname, float param) {
        GL11Bridge.glTexGenf(coord, pname, param);
    }

    public static void glTexGen(int coord, int pname, FloatBuffer params) {
        GL11Bridge.glTexGen(coord, pname, params);
    }

    public static void glTexGen(int coord, int pname, IntBuffer params) {
        GL11Bridge.glTexGen(coord, pname, params);
    }

    // ==================== R4-11 扩面：逐元/像素复制/交叉数组（GAP #9）====================

    public static void glLogicOp(int opcode) {
        GL11Bridge.glLogicOp(opcode);
    }

    public static void glCopyPixels(int x, int y, int width, int height, int type) {
        GL11Bridge.glCopyPixels(x, y, width, height, type);
    }

    public static void glArrayElement(int i) {
        GL11Bridge.glArrayElement(i);
    }

    public static void glInterleavedArrays(int format, int stride, FloatBuffer pointer) {
        GL11Bridge.glInterleavedArrays(format, stride, pointer);
    }

    public static void glInterleavedArrays(int format, int stride, ByteBuffer pointer) {
        GL11Bridge.glInterleavedArrays(format, stride, pointer);
    }

    // ==================== R4-11 扩面：求值器族（GAP #10，GLU NURBS 旧路径）====================

    public static void glMap1d(int target, double u1, double u2, int stride, int order,
                               DoubleBuffer points) {
        GL11Bridge.glMap1d(target, u1, u2, stride, order, points);
    }

    public static void glMap1f(int target, float u1, float u2, int stride, int order,
                               FloatBuffer points) {
        GL11Bridge.glMap1f(target, u1, u2, stride, order, points);
    }

    public static void glMap2d(int target, double u1, double u2, int ustride, int uorder,
                               double v1, double v2, int vstride, int vorder,
                               DoubleBuffer points) {
        GL11Bridge.glMap2d(target, u1, u2, ustride, uorder, v1, v2, vstride, vorder, points);
    }

    public static void glMap2f(int target, float u1, float u2, int ustride, int uorder,
                               float v1, float v2, int vstride, int vorder,
                               FloatBuffer points) {
        GL11Bridge.glMap2f(target, u1, u2, ustride, uorder, v1, v2, vstride, vorder, points);
    }

    public static void glEvalCoord1d(double u) {
        GL11Bridge.glEvalCoord1d(u);
    }

    public static void glEvalCoord1f(float u) {
        GL11Bridge.glEvalCoord1f(u);
    }

    public static void glEvalCoord2d(double u, double v) {
        GL11Bridge.glEvalCoord2d(u, v);
    }

    public static void glEvalCoord2f(float u, float v) {
        GL11Bridge.glEvalCoord2f(u, v);
    }

    public static void glMapGrid1d(int un, double u1, double u2) {
        GL11Bridge.glMapGrid1d(un, u1, u2);
    }

    public static void glMapGrid1f(int un, float u1, float u2) {
        GL11Bridge.glMapGrid1f(un, u1, u2);
    }

    public static void glMapGrid2d(int un, double u1, double u2, int vn, double v1, double v2) {
        GL11Bridge.glMapGrid2d(un, u1, u2, vn, v1, v2);
    }

    public static void glMapGrid2f(int un, float u1, float u2, int vn, float v1, float v2) {
        GL11Bridge.glMapGrid2f(un, u1, u2, vn, v1, v2);
    }

    // ==================== R4-11 扩面：拾取名族（GAP #11，GL_SELECT 旧拾取路径）====================

    public static int glRenderMode(int mode) {
        return GL11Bridge.glRenderMode(mode);
    }

    public static void glSelectBuffer(IntBuffer buffer) {
        GL11Bridge.glSelectBuffer(buffer);
    }

    public static void glInitNames() {
        GL11Bridge.glInitNames();
    }

    public static void glLoadName(int name) {
        GL11Bridge.glLoadName(name);
    }

    public static void glPushName(int name) {
        GL11Bridge.glPushName(name);
    }

    public static void glPopName() {
        GL11Bridge.glPopName();
    }

    public static void glFeedbackBuffer(int type, FloatBuffer buffer) {
        GL11Bridge.glFeedbackBuffer(type, buffer);
    }

    public static void glPassThrough(float token) {
        GL11Bridge.glPassThrough(token);
    }

    // ==================== R4-11 扩面：状态查询补面（GAP #12）====================

    public static void glGetBoolean(int pname, ByteBuffer params) {
        GL11Bridge.glGetBoolean(pname, params);
    }

    public static void glGetDouble(int pname, DoubleBuffer params) {
        GL11Bridge.glGetDouble(pname, params);
    }

    public static void glGetClipPlane(int plane, DoubleBuffer equation) {
        GL11Bridge.glGetClipPlane(plane, equation);
    }

    // ==================== R4-11 扩面：像素传输族（GAP #13）====================

    public static void glPixelTransferf(int pname, float param) {
        GL11Bridge.glPixelTransferf(pname, param);
    }

    public static void glPixelTransferi(int pname, int param) {
        GL11Bridge.glPixelTransferi(pname, param);
    }

    public static void glPixelZoom(float xfactor, float yfactor) {
        GL11Bridge.glPixelZoom(xfactor, yfactor);
    }

    public static void glPixelMap(int map, FloatBuffer values) {
        GL11Bridge.glPixelMap(map, values);
    }

    public static void glPixelMap(int map, IntBuffer values) {
        GL11Bridge.glPixelMap(map, values);
    }

    public static void glPixelMap(int map, ShortBuffer values) {
        GL11Bridge.glPixelMap(map, values);
    }

    // ==================== R4-11 扩面：边缘/索引时代族（GAP #14）====================

    public static void glEdgeFlag(boolean flag) {
        GL11Bridge.glEdgeFlag(flag);
    }

    public static void glIndexMask(int mask) {
        GL11Bridge.glIndexMask(mask);
    }

    public static void glIndexd(double c) {
        GL11Bridge.glIndexd(c);
    }

    public static void glIndexf(float c) {
        GL11Bridge.glIndexf(c);
    }

    public static void glIndexi(int c) {
        GL11Bridge.glIndexi(c);
    }

    public static void glIndexs(short c) {
        GL11Bridge.glIndexs(c);
    }

    public static void glClearIndex(float c) {
        GL11Bridge.glClearIndex(c);
    }

    public static void glAccum(int op, float value) {
        GL11Bridge.glAccum(op, value);
    }

    // ==================== R4-11 扩面：缓冲变体族（GAP #15）====================

    public static void glDrawElements(int mode, int count, int type, ShortBuffer indices) {
        GL11Bridge.glDrawElements(mode, count, type, indices);
    }

    public static void glDrawElements(int mode, int count, int type, IntBuffer indices) {
        GL11Bridge.glDrawElements(mode, count, type, indices);
    }

    public static void glDrawElements(int mode, int count, int type, FloatBuffer indices) {
        GL11Bridge.glDrawElements(mode, count, type, indices);
    }

    public static void glReadPixels(int x, int y, int width, int height, int format, int type,
                                    IntBuffer pixels) {
        GL11Bridge.glReadPixels(x, y, width, height, format, type, pixels);
    }

    public static void glReadPixels(int x, int y, int width, int height, int format, int type,
                                    ShortBuffer pixels) {
        GL11Bridge.glReadPixels(x, y, width, height, format, type, pixels);
    }

    public static void glReadPixels(int x, int y, int width, int height, int format, int type,
                                    FloatBuffer pixels) {
        GL11Bridge.glReadPixels(x, y, width, height, format, type, pixels);
    }

    public static void glReadPixels(int x, int y, int width, int height, int format, int type,
                                    DoubleBuffer pixels) {
        GL11Bridge.glReadPixels(x, y, width, height, format, type, pixels);
    }

    public static void glGetTexImage(int target, int level, int format, int type,
                                     IntBuffer pixels) {
        GL11Bridge.glGetTexImage(target, level, format, type, pixels);
    }

    public static void glGetTexImage(int target, int level, int format, int type,
                                     ShortBuffer pixels) {
        GL11Bridge.glGetTexImage(target, level, format, type, pixels);
    }

    public static void glGetTexImage(int target, int level, int format, int type,
                                     FloatBuffer pixels) {
        GL11Bridge.glGetTexImage(target, level, format, type, pixels);
    }

    public static void glGetTexImage(int target, int level, int format, int type,
                                     DoubleBuffer pixels) {
        GL11Bridge.glGetTexImage(target, level, format, type, pixels);
    }

    public static void glVertex2s(short x, short y) {
        GL11Bridge.glVertex2s(x, y);
    }

    public static void glVertex3s(short x, short y, short z) {
        GL11Bridge.glVertex3s(x, y, z);
    }

    public static void glVertex4s(short x, short y, short z, short w) {
        GL11Bridge.glVertex4s(x, y, z, w);
    }

    public static void glColor3b(byte red, byte green, byte blue) {
        GL11Bridge.glColor3b(red, green, blue);
    }

    public static void glColor3s(short red, short green, short blue) {
        GL11Bridge.glColor3s(red, green, blue);
    }

    public static void glColor3ui(int red, int green, int blue) {
        GL11Bridge.glColor3ui(red, green, blue);
    }

    public static void glColor3us(short red, short green, short blue) {
        GL11Bridge.glColor3us(red, green, blue);
    }

    public static void glColor4b(byte red, byte green, byte blue, byte alpha) {
        GL11Bridge.glColor4b(red, green, blue, alpha);
    }

    public static void glColor4s(short red, short green, short blue, short alpha) {
        GL11Bridge.glColor4s(red, green, blue, alpha);
    }

    public static void glColor4ui(int red, int green, int blue, int alpha) {
        GL11Bridge.glColor4ui(red, green, blue, alpha);
    }

    public static void glColor4us(short red, short green, short blue, short alpha) {
        GL11Bridge.glColor4us(red, green, blue, alpha);
    }

    // ==================== R5-11 收口：LWJGL2 官方 javadoc 对照补面 ====================
    // 对照 legacy.lwjgl.org GL11 javadoc 的真缺口：单整参索引绘制 / 类型推断
    // 客户端数组 / glCallLists 单缓冲形 / glPixelMapu 名族（只加不改既有）。

    /** R5-11 补面：LWJGL2 索引绘制缓冲形态（推断 GL_UNSIGNED_BYTE）。 */
    public static void glDrawElements(int mode, ByteBuffer indices) {
        GL11Bridge.glDrawElements(mode, indices);
    }

    /** R5-11 补面：LWJGL2 索引绘制缓冲形态（推断 GL_UNSIGNED_INT——MC 1.7-1.8 Tessellator 热路径）。 */
    public static void glDrawElements(int mode, IntBuffer indices) {
        GL11Bridge.glDrawElements(mode, indices);
    }

    /** R5-11 补面：LWJGL2 索引绘制缓冲形态（推断 GL_UNSIGNED_SHORT）。 */
    public static void glDrawElements(int mode, ShortBuffer indices) {
        GL11Bridge.glDrawElements(mode, indices);
    }

    /** R5-11 补面：LWJGL2 类型推断形态（FloatBuffer → GL_FLOAT）。 */
    public static void glVertexPointer(int size, int stride, FloatBuffer pointer) {
        GL11Bridge.glVertexPointer(size, stride, pointer);
    }

    /** R5-11 补面：LWJGL2 类型推断形态（DoubleBuffer → GL_DOUBLE）。 */
    public static void glVertexPointer(int size, int stride, DoubleBuffer pointer) {
        GL11Bridge.glVertexPointer(size, stride, pointer);
    }

    /** R5-11 补面：LWJGL2 类型推断形态（IntBuffer → GL_INT）。 */
    public static void glVertexPointer(int size, int stride, IntBuffer pointer) {
        GL11Bridge.glVertexPointer(size, stride, pointer);
    }

    /** R5-11 补面：LWJGL2 类型推断形态（ShortBuffer → GL_SHORT）。 */
    public static void glVertexPointer(int size, int stride, ShortBuffer pointer) {
        GL11Bridge.glVertexPointer(size, stride, pointer);
    }

    /** R5-11 补面：LWJGL2 类型推断形态（FloatBuffer → GL_FLOAT）。 */
    public static void glColorPointer(int size, int stride, FloatBuffer pointer) {
        GL11Bridge.glColorPointer(size, stride, pointer);
    }

    /** R5-11 补面：LWJGL2 类型推断形态（DoubleBuffer → GL_DOUBLE）。 */
    public static void glColorPointer(int size, int stride, DoubleBuffer pointer) {
        GL11Bridge.glColorPointer(size, stride, pointer);
    }

    /** R5-11 补面：LWJGL2 类型推断形态（ByteBuffer → GL_UNSIGNED_BYTE）。 */
    public static void glNormalPointer(int stride, ByteBuffer pointer) {
        GL11Bridge.glNormalPointer(stride, pointer);
    }

    /** R5-11 补面：LWJGL2 类型推断形态（FloatBuffer → GL_FLOAT）。 */
    public static void glNormalPointer(int stride, FloatBuffer pointer) {
        GL11Bridge.glNormalPointer(stride, pointer);
    }

    /** R5-11 补面：LWJGL2 类型推断形态（DoubleBuffer → GL_DOUBLE）。 */
    public static void glNormalPointer(int stride, DoubleBuffer pointer) {
        GL11Bridge.glNormalPointer(stride, pointer);
    }

    /** R5-11 补面：LWJGL2 类型推断形态（IntBuffer → GL_INT）。 */
    public static void glNormalPointer(int stride, IntBuffer pointer) {
        GL11Bridge.glNormalPointer(stride, pointer);
    }

    /** R5-11 补面：LWJGL2 类型推断形态（FloatBuffer → GL_FLOAT）。 */
    public static void glTexCoordPointer(int size, int stride, FloatBuffer pointer) {
        GL11Bridge.glTexCoordPointer(size, stride, pointer);
    }

    /** R5-11 补面：LWJGL2 类型推断形态（DoubleBuffer → GL_DOUBLE）。 */
    public static void glTexCoordPointer(int size, int stride, DoubleBuffer pointer) {
        GL11Bridge.glTexCoordPointer(size, stride, pointer);
    }

    /** R5-11 补面：LWJGL2 类型推断形态（IntBuffer → GL_INT）。 */
    public static void glTexCoordPointer(int size, int stride, IntBuffer pointer) {
        GL11Bridge.glTexCoordPointer(size, stride, pointer);
    }

    /** R5-11 补面：LWJGL2 类型推断形态（ShortBuffer → GL_SHORT）。 */
    public static void glTexCoordPointer(int size, int stride, ShortBuffer pointer) {
        GL11Bridge.glTexCoordPointer(size, stride, pointer);
    }

    /** R5-11 补面：LWJGL2 官方名（整型像素映射）。 */
    public static void glPixelMapu(int map, IntBuffer values) {
        GL11Bridge.glPixelMapu(map, values);
    }

    /** R5-11 补面：LWJGL2 官方名（短整型像素映射）。 */
    public static void glPixelMapu(int map, ShortBuffer values) {
        GL11Bridge.glPixelMapu(map, values);
    }

    // ---------- R5-11：glCallLists 官方单缓冲形（经 GLListBridge） ----------

    /** R5-11 补面：LWJGL2 官方形态（字节列表名缓冲）。 */
    public static void glCallLists(ByteBuffer lists) {
        GLListBridge.glCallLists(lists);
    }

    /** R5-11 补面：LWJGL2 官方形态（整型列表名缓冲——字形批次最常用）。 */
    public static void glCallLists(IntBuffer lists) {
        GLListBridge.glCallLists(lists);
    }

    /** R5-11 补面：LWJGL2 官方形态（短整型列表名缓冲）。 */
    public static void glCallLists(ShortBuffer lists) {
        GLListBridge.glCallLists(lists);
    }
}
