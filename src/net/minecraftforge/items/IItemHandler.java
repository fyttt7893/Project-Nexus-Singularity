package net.minecraftforge.items;

/**
 * IItemHandler（内核 API 面）：物品容器抽象（真实 Forge 语义，槽位值不透明）。
 * 内核语义：getSlots 返回容量；getStackInSlot / insertItem / extractItem
 * 以 Object 槽位值承载（宿主 ItemStack 的不透明传递），空槽 = null。
 */
public interface IItemHandler {

    int getSlots();

    Object getStackInSlot(int slot);

    Object insertItem(int slot, Object stack, boolean simulate);

    Object extractItem(int slot, int amount, boolean simulate);

    int getSlotLimit(int slot);

    boolean isItemValid(int slot, Object stack);
}
