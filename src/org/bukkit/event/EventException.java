package org.bukkit.event;

/** Bukkit EventException（内核 API 面，真实 API 契约——EventExecutor 签名依赖）。 */
public class EventException extends Exception {

    private final Throwable cause;

    public EventException(Throwable cause) {
        this.cause = cause;
    }

    public EventException(String message) {
        super(message);
        this.cause = null;
    }

    public EventException(String message, Throwable cause) {
        super(message);
        this.cause = cause;
    }

    @Override
    public synchronized Throwable getCause() {
        return cause;
    }
}
