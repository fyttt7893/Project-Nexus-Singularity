package org.bukkit;

import org.bukkit.util.Vector;

/**
 * org.bukkit.WorldBorder（内核 API 面，热修复 #17：Chunky BukkitWorld 真实引用）。
 */
public interface WorldBorder {

    void reset();

    double getSize();

    void setSize(double newSize);

    Vector getCenter();

    void setCenter(double x, double z);

    double getMaxSize();

    int getWarningDistance();

    default boolean isInside(org.bukkit.Location location) {
        nexus.runtime.BehaviorProbe.record("org.bukkit.WorldBorder.isInside",
                "isInside(Location)");
        return location != null;
    }
}
