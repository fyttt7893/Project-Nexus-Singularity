package net.minecraftforge.entity;

/**
 * PartEntity（内核 API 面）：多部件实体（真实 Forge 语义——组合实体部件，
 * 服务端链接期引用：instanceof/字段签名/继承面）。
 * 泛型 P = 父实体类型（不透明承载）。
 */
public class PartEntity<P> extends net.minecraft.world.entity.Entity {

    private final P parent;

    public PartEntity(P parent) {
        this.parent = parent;
    }

    public P getParent() {
        return parent;
    }
}
