package org.lwjgl.util.vector;

import nexus.runtime.BehaviorProbe;

/**
 * F12: LWJGL2 向量基类垫片（与 Vector3f/Quaternion 同族；LWJGL2 语义：
 * 可变向量 + NIO 缓冲存取）。
 */
public abstract class Vector {

    protected Vector() {
        BehaviorProbe.record("org.lwjgl.util.vector.Vector.<init>", "<init>()");
    }

    public abstract float lengthSquared();

    public final float length() {
        return (float) Math.sqrt(lengthSquared());
    }

    public abstract Vector load(java.nio.FloatBuffer buf);

    public abstract Vector store(java.nio.FloatBuffer buf);
}
