package org.lwjgl.util.vector;

/**
 * F12: LWJGL2 org.lwjgl.util.vector.Vector3f 影子垫片（宿主零修改）。
 * 旧渲染系 mod（iChun 系/模型变换）引用 LWJGL2 的向量面；LWJGL3 已迁移到
 * org.joml。数值语义保持 LWJGL2（可变向量运算，非 joml 不可变）。
 */
public class Vector3f extends Vector {

    public float x;
    public float y;
    public float z;

    public Vector3f() {
        this(0f, 0f, 0f);
    }

    public Vector3f(float x, float y, float z) {
        this.x = x;
        this.y = y;
        this.z = z;
    }

    public void set(float x, float y, float z) {
        this.x = x;
        this.y = y;
        this.z = z;
    }

    public static Vector3f add(Vector3f left, Vector3f right, Vector3f dest) {
        if (dest == null) {
            dest = new Vector3f();
        }
        dest.set(left.x + right.x, left.y + right.y, left.z + right.z);
        return dest;
    }

    public static Vector3f sub(Vector3f left, Vector3f right, Vector3f dest) {
        if (dest == null) {
            dest = new Vector3f();
        }
        dest.set(left.x - right.x, left.y - right.y, left.z - right.z);
        return dest;
    }

    public static float dot(Vector3f left, Vector3f right) {
        return left.x * right.x + left.y * right.y + left.z * right.z;
    }

    public void normalise() {
        float len = length();
        if (len != 0f && len != 1f) {
            x /= len;
            y /= len;
            z /= len;
        }
    }

    @Override
    public float lengthSquared() {
        return x * x + y * y + z * z;
    }

    @Override
    public Vector load(java.nio.FloatBuffer buf) {
        x = buf.get();
        y = buf.get();
        z = buf.get();
        return this;
    }

    @Override
    public Vector store(java.nio.FloatBuffer buf) {
        buf.put(x);
        buf.put(y);
        buf.put(z);
        return this;
    }
}
