package org.bukkit.block;

import org.bukkit.Location;
import org.bukkit.Material;

/** org.bukkit.block.Block（内核 API 面，Chunky 引用）。 */
public interface Block {

    Material getType();

    Location getLocation();
}
