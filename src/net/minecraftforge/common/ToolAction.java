package net.minecraftforge.common;

/**
 * ToolAction（内核 API 面）：工具动作类型（真实 Forge 1.18+ 语义）。
 * 身份由 name 决定（与真实 Forge 的 equals 语义一致）。
 */
public final class ToolAction {

    private final String name;

    private ToolAction(String name) {
        this.name = name;
    }

    public static ToolAction get(String name) {
        return new ToolAction(name);
    }

    public String name() {
        return name;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof ToolAction other && name.equals(other.name);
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
