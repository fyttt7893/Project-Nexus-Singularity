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
}
