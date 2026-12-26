package net.neoforged.neoforge.items;

/** NeoForge IItemHandlerModifiable（内核 API 面）。 */
public interface IItemHandlerModifiable extends IItemHandler {

    void setStackInSlot(int slot, Object stack);
}
