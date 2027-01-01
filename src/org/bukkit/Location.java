package org.bukkit;

import org.bukkit.util.Vector;

/**
 * org.bukkit.Location（行为级实现）。
 *
 * R3-7：SlimeFun 重型面全量落位——yaw/pitch 真实字段、(World,DDDFF) 构造器、
 * add/subtract/distance 族（跨世界/入参 null 抛 IllegalArgumentException，真实
 * 契约）、方块坐标 floor、getDirection（yaw/pitch → 单位方向向量，真实公式）、
 * normalizeYaw（[-180,180) 规范化）、toVector。
 */
public class Location {

    private final World world;
    private double x;
    private double y;
    private double z;
    private float yaw;
    private float pitch;

    public Location(World world, double x, double y, double z) {
        this(world, x, y, z, 0.0f, 0.0f);
    }

    public Location(World world, double x, double y, double z, float yaw, float pitch) {
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
        this.yaw = yaw;
        this.pitch = pitch;
    }

    public World getWorld() {
        return world;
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

    public float getYaw() {
        return yaw;
    }

    public float getPitch() {
        return pitch;
    }

    public void setX(double x) {
        this.x = x;
    }

    public void setY(double y) {
        this.y = y;
    }

    public void setZ(double z) {
        this.z = z;
    }

    public void setYaw(float yaw) {
        this.yaw = yaw;
    }

    public void setPitch(float pitch) {
        this.pitch = pitch;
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

    public Location add(double x, double y, double z) {
        this.x += x;
        this.y += y;
        this.z += z;
        return this;
    }

    public Location add(Location vec) {
        requireSameWorld(vec, "add");
        this.x += vec.x;
        this.y += vec.y;
        this.z += vec.z;
        return this;
    }

    public Location add(Vector vec) {
        if (vec == null) {
            throw new IllegalArgumentException("Cannot add null vector");
        }
        this.x += vec.getX();
        this.y += vec.getY();
        this.z += vec.getZ();
        return this;
    }

    public Location subtract(double x, double y, double z) {
        this.x -= x;
        this.y -= y;
        this.z -= z;
        return this;
    }

    public Location subtract(Location vec) {
        requireSameWorld(vec, "subtract");
        this.x -= vec.x;
        this.y -= vec.y;
        this.z -= vec.z;
        return this;
    }

    public Location subtract(Vector vec) {
        if (vec == null) {
            throw new IllegalArgumentException("Cannot subtract null vector");
        }
        this.x -= vec.getX();
        this.y -= vec.getY();
        this.z -= vec.getZ();
        return this;
    }

    public Location multiply(double m) {
        x *= m;
        y *= m;
        z *= m;
        return this;
    }

    public double distanceSquared(Location o) {
        requireMeasurable(o);
        return square(x - o.x) + square(y - o.y) + square(z - o.z);
    }

    public double distance(Location o) {
        return Math.sqrt(distanceSquared(o));
    }

    private void requireMeasurable(Location o) {
        if (o == null) {
            throw new IllegalArgumentException("Cannot measure distance to a null location");
        }
        if (o.getWorld() == null || getWorld() == null) {
            throw new IllegalArgumentException("Cannot measure distance to a location without a world");
        }
        if (!o.getWorld().equals(getWorld())) {
            throw new IllegalArgumentException("Cannot measure distance between "
                    + getWorld().getName() + " and " + o.getWorld().getName());
        }
    }

    private void requireSameWorld(Location vec, String op) {
        if (vec == null) {
            throw new IllegalArgumentException("Cannot " + op + " a null location");
        }
    }

    private static double square(double d) {
        return d * d;
    }

    public float normalizeYaw(float yaw) {
        yaw %= 360.0f;
        if (yaw >= 180.0f) {
            yaw -= 360.0f;
        } else if (yaw < -180.0f) {
            yaw += 360.0f;
        }
        return yaw;
    }

    public Vector getDirection() {
        Vector vector = new Vector(0, 0, 0);
        double rotX = normalizeYaw(getYaw());
        double rotY = getPitch();
        vector.setY(-Math.sin(Math.toRadians(rotY)));
        double xz = Math.cos(Math.toRadians(rotY));
        vector.setX(-xz * Math.sin(Math.toRadians(rotX)));
        vector.setZ(xz * Math.cos(Math.toRadians(rotX)));
        return vector;
    }

    public Location setDirection(Vector vector) {
        if (vector == null) {
            throw new IllegalArgumentException("Vector cannot be null");
        }
        final double _2PI = 2 * Math.PI;
        final double x = vector.getX();
        final double z = vector.getZ();
        if (x == 0 && z == 0) {
            pitch = vector.getY() > 0 ? -90.0f : 90.0f;
            return this;
        }
        double theta = Math.atan2(-x, z);
        yaw = (float) Math.toDegrees((theta + _2PI) % _2PI);
        double x2 = square(x) + square(z);
        pitch = (float) Math.toDegrees(Math.atan(-vector.getY() / Math.sqrt(x2)));
        return this;
    }

    public Vector toVector() {
        return new Vector(x, y, z);
    }

    public org.bukkit.block.Block getBlock() {
        return world == null ? null : world.getBlockAt(getBlockX(), getBlockY(), getBlockZ());
    }

    public org.bukkit.Chunk getChunk() {
        return world == null ? null : world.getChunkAt(getBlockX() >> 4, getBlockZ() >> 4);
    }

    public Location clone() {
        return new Location(world, x, y, z, yaw, pitch);
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (!(obj instanceof Location)) {
            return false;
        }
        Location other = (Location) obj;
        if (Double.doubleToLongBits(x) != Double.doubleToLongBits(other.x)
                || Double.doubleToLongBits(y) != Double.doubleToLongBits(other.y)
                || Double.doubleToLongBits(z) != Double.doubleToLongBits(other.z)) {
            return false;
        }
        if (Float.floatToIntBits(pitch) != Float.floatToIntBits(other.pitch)
                || Float.floatToIntBits(yaw) != Float.floatToIntBits(other.yaw)) {
            return false;
        }
        return world == null ? other.world == null : world.equals(other.world);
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
        result = 31 * result + Float.floatToIntBits(pitch);
        result = 31 * result + Float.floatToIntBits(yaw);
        result = 31 * result + (world == null ? 0 : world.hashCode());
        return result;
    }

    @Override
    public String toString() {
        return "Location{world=" + (world == null ? "null" : world.getName())
                + ",x=" + x + ",y=" + y + ",z=" + z
                + ",pitch=" + pitch + ",yaw=" + yaw + "}";
    }
}
