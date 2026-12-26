package org.bukkit.entity;

/**
 * Entity（内核 Bukkit API 面；Chunky 预生成流程引用的真实实体语义面）。
 */
public interface Entity {

    Object getLocation();

    Object getWorld();

    java.util.UUID getUniqueId();

    String getName();
}
