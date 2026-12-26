package net.minecraftforge.items;

/** IItemHandlerModifiable（内核 API 面）：可写槽位扩展（真实 Forge 语义）。 */
public interface IItemHandlerModifiable extends IItemHandler {

    void setStackInSlot(int slot, Object stack);
}
