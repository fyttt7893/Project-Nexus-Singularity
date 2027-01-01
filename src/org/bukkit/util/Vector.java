package org.bukkit.util;

/**
 * org.bukkit.util.Vector（行为级实现）。
 *
 * R3-7：SlimeFun 重型面——可变坐标字段（setX/setY/setZ 链式）、add/subtract/
 * multiply 族（就地修改返回 this，真实 API 语义）、lengthSquared、normalize
 *（零向量抛 IllegalStateException，真实契约）、(III) 构造器、equals/hashCode 值语义。
 */
public class Vector {

    public double x;
    public double y;
    public double z;

    public Vector(double x, double y, double z) {
        this.x = x;
        this.y = y;
        this.z = z;
    }

    public Vector(int x, int y, int z) {
        this((double) x, (double) y, (double) z);
    }

    public Vector(float x, float y, float z) {
        this((double) x, (double) y, (double) z);
    }

    public Vector() {
        this(0, 0, 0);
    }

    public double getX() {
        return x;
    }

    public double getY() {
        return y;
    }

    public double getZ() {
        return z;
    }

    public int getBlockX() {
        return floor(x);
    }

    public int getBlockY() {
        return floor(y);
    }

    public int getBlockZ() {
        return floor(z);
    }

    private static int floor(double num) {
        int floor = (int) num;
        return floor == num ? floor : (num >= 0 ? floor : floor - 1);
    }

    public Vector setX(double x) {
        this.x = x;
        return this;
    }

    public Vector setY(double y) {
        this.y = y;
        return this;
    }

    public Vector setZ(double z) {
        this.z = z;
        return this;
    }

    public Vector add(Vector vec) {
        requireNonNull(vec, "add");
        x += vec.x;
        y += vec.y;
        z += vec.z;
        return this;
    }

    public Vector subtract(Vector vec) {
        requireNonNull(vec, "subtract");
        x -= vec.x;
        y -= vec.y;
        z -= vec.z;
        return this;
    }

    public Vector multiply(double m) {
        x *= m;
        y *= m;
        z *= m;
        return this;
    }

    public Vector multiply(float m) {
        return multiply((double) m);
    }

    public Vector multiply(int m) {
        return multiply((double) m);
    }

    public Vector multiply(Vector vec) {
        requireNonNull(vec, "multiply");
        x *= vec.x;
        y *= vec.y;
        z *= vec.z;
        return this;
    }

    public Vector divide(Vector vec) {
        requireNonNull(vec, "divide");
        x /= vec.x;
        y /= vec.y;
        z /= vec.z;
        return this;
    }

    public Vector copy(Vector vec) {
        requireNonNull(vec, "copy");
        x = vec.x;
        y = vec.y;
        z = vec.z;
        return this;
    }

    public double lengthSquared() {
        return x * x + y * y + z * z;
    }

    public double length() {
        return Math.sqrt(lengthSquared());
    }

    public double distanceSquared(Vector o) {
        requireNonNull(o, "distanceSquared");
        return square(x - o.x) + square(y - o.y) + square(z - o.z);
    }

    public double distance(Vector o) {
        return Math.sqrt(distanceSquared(o));
    }

    public float angle(Vector other) {
        requireNonNull(other, "angle");
        double dot = constrain(dot(other) / (length() * other.length()), -1.0, 1.0);
        return (float) Math.acos(dot);
    }

    public double dot(Vector other) {
        requireNonNull(other, "dot");
        return x * other.x + y * other.y + z * other.z;
    }

    public Vector crossProduct(Vector o) {
        requireNonNull(o, "crossProduct");
        double newX = y * o.z - o.y * z;
        double newY = z * o.x - o.z * x;
        double newZ = x * o.y - o.x * y;
        x = newX;
        y = newY;
        z = newZ;
        return this;
    }

    public Vector normalize() {
        double length = length();
        if (length < 1.0E-4D) {
            throw new IllegalStateException("Cannot normalize zero vector");
        }
        x /= length;
        y /= length;
        z /= length;
        return this;
    }

    public Vector zero() {
        x = 0;
        y = 0;
        z = 0;
        return this;
    }

    public boolean isZero() {
        return x == 0.0D && y == 0.0D && z == 0.0D;
    }

    private static double square(double d) {
        return d * d;
    }

    private static double constrain(double v, double min, double max) {
        return v < min ? min : (v > max ? max : v);
    }

    private void requireNonNull(Vector vec, String op) {
        if (vec == null) {
            throw new IllegalArgumentException("Cannot " + op + " a null vector");
        }
    }

    public Vector clone() {
        return new Vector(x, y, z);
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (!(obj instanceof Vector)) {
            return false;
        }
        Vector other = (Vector) obj;
        return Double.doubleToLongBits(x) == Double.doubleToLongBits(other.x)
                && Double.doubleToLongBits(y) == Double.doubleToLongBits(other.y)
                && Double.doubleToLongBits(z) == Double.doubleToLongBits(other.z);
    }

    @Override
    public int hashCode() {
        int result = 1;
        long temp = Double.doubleToLongBits(x);
        result = 31 * result + (int) (temp ^ (temp >>> 32));
        temp = Double.doubleToLongBits(y);
        result = 31 * result + (int) (temp ^ (temp >>> 32));
        temp = Double.doubleToLongBits(z);
        result = 31 * result + (int) (temp ^ (temp >>> 32));
        return result;
    }

    @Override
    public String toString() {
        return "Vector(" + x + ", " + y + ", " + z + ")";
    }
}
