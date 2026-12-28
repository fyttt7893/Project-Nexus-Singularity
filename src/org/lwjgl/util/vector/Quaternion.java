package org.lwjgl.util.vector;

/**
 * F12: LWJGL2 org.lwjgl.util.vector.Quaternion 影子垫片（宿主零修改）。
 * LWJGL2 四元数（x,y,z,w）+ fromAxisAngle/setFromAxisAngle 语义。
 */
public class Quaternion extends Vector {

    public float x;
    public float y;
    public float z;
    public float w;

    public Quaternion() {
        this(0f, 0f, 0f, 1f);
    }

    public Quaternion(float x, float y, float z, float w) {
        this.x = x;
        this.y = y;
        this.z = z;
        this.w = w;
    }

    public void setFromAxisAngle(Vector3f axis, float angle) {
        float halfAngle = angle / 2f;
        float sin = (float) Math.sin(halfAngle);
        x = axis.x * sin;
        y = axis.y * sin;
        z = axis.z * sin;
        w = (float) Math.cos(halfAngle);
    }

    @Override
    public float lengthSquared() {
        return x * x + y * y + z * z + w * w;
    }

    @Override
    public Vector load(java.nio.FloatBuffer buf) {
        x = buf.get();
        y = buf.get();
        z = buf.get();
        w = buf.get();
        return this;
    }

    @Override
    public Vector store(java.nio.FloatBuffer buf) {
        buf.put(x);
        buf.put(y);
        buf.put(z);
        buf.put(w);
        return this;
    }
}
