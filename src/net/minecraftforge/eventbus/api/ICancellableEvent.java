package net.minecraftforge.eventbus.api;

/** Forge ICancellableEvent（内核 API 面）。 */
public interface ICancellableEvent {

    boolean isCanceled();

    void setCanceled(boolean canceled);
}
