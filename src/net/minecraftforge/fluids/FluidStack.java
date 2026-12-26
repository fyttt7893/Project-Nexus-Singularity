package net.minecraftforge.fluids;

/**
 * FluidStack（内核 API 面）：流体栈（类型 + 数量，真实 Forge 语义；不透明承载）。
 */
public final class FluidStack {

    private final FluidType type;
    private int amount;

    public FluidStack(FluidType type, int amount) {
        this.type = type;
        this.amount = amount;
    }

    public FluidType getFluid() {
        return type;
    }

    public int getAmount() {
        return amount;
    }

    public void setAmount(int amount) {
        this.amount = amount;
    }

    public boolean isEmpty() {
        return type == null || amount <= 0;
    }

    public FluidStack copy() {
        return new FluidStack(type, amount);
    }

    public FluidStack copyWithAmount(int amount) {
        return new FluidStack(type, amount);
    }

    public boolean containsFluid(FluidStack other) {
        return other != null && type == other.type && amount >= other.amount;
    }

    public void grow(int amount) {
        this.amount += amount;
    }

    public void shrink(int amount) {
        this.amount -= amount;
    }
}
