package net.neoforged.neoforge.items;

/** NeoForge IItemHandler（内核 API 面；槽位值不透明承载）。 */
public interface IItemHandler {

    int getSlots();

    Object getStackInSlot(int slot);

    Object insertItem(int slot, Object stack, boolean simulate);

    Object extractItem(int slot, int amount, boolean simulate);

    int getSlotLimit(int slot);

    boolean isItemValid(int slot, Object stack);
}
