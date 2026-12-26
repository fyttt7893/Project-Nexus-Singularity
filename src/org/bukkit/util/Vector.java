package org.bukkit.util;

/** org.bukkit.util.Vector（内核 API 面，WorldBorder.getCenter 返回类型）。 */
public class Vector {

    public final double x;
    public final double y;
    public final double z;

    public Vector(double x, double y, double z) {
        this.x = x;
        this.y = y;
        this.z = z;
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

    public Vector clone() {
        return new Vector(x, y, z);
    }

    @Override
    public String toString() {
        return "Vector(" + x + ", " + y + ", " + z + ")";
    }
}
