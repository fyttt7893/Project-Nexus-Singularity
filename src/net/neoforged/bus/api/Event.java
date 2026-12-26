package net.neoforged.bus.api;

/** NeoForge Event 基类（内核 API 面）。 */
public abstract class Event {

    private boolean canceled;

    public boolean isCanceled() {
        return canceled;
    }

    public void setCanceled(boolean canceled) {
        this.canceled = canceled;
    }
    /** 真实 Forge/NeoForge 语义：事件三态结果（RightClickBlock 等消费）。 */
    public enum Result {
        DEFAULT, ALLOW, DENY
    }

    /** 真实 Forge 语义：事件优先级。 */
    public enum Priority {
        HIGHEST, HIGH, NORMAL, LOW, LOWEST
    }
}
