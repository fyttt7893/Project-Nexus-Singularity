package net.neoforged.neoforge.common;

/**
 * NeoForge ItemAbility（内核 API 面；1.21+ ToolAction 的继任者）。
 * 身份语义：name（与真实 NeoForge equals 语义一致）。
 */
public final class ItemAbility {

    private final String name;

    private ItemAbility(String name) {
        this.name = name;
    }

    public static ItemAbility of(String name) {
        return new ItemAbility(name);
    }

    /** 真实 NeoForge API 面（supplementaries 平台层真实调用）。 */
    public static ItemAbility get(String name) {
        return new ItemAbility(name);
    }

    public String name() {
        return name;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof ItemAbility other && name.equals(other.name);
    }

    @Override
    public int hashCode() {
        return name.hashCode();
    }

    @Override
    public String toString() {
        return name;
    }
}
