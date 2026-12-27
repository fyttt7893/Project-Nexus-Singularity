package net.neoforged.neoforge.entity;

/** NeoForge PartEntity（内核 API 面；多部件实体，父引用不透明承载）。 */
public class PartEntity<P> extends net.minecraft.world.entity.Entity {

    private final P parent;

    public PartEntity(P parent) {
        this.parent = parent;
    }

    public P getParent() {
        return parent;
    }
}
