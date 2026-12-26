package org.bukkit.event;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** 事件处理器列表（真实语义：register/unregister + 派发顺序按 priority）。 */
public class HandlerList {

    public static final class Registration {
        public final Listener listener;
        public final java.lang.reflect.Method method;
        public final EventPriority priority;
        public final org.bukkit.plugin.Plugin plugin;
        public final boolean ignoreCancelled;

        public Registration(Listener listener, java.lang.reflect.Method method,
                EventPriority priority, org.bukkit.plugin.Plugin plugin, boolean ignoreCancelled) {
            this.listener = listener;
            this.method = method;
            this.priority = priority;
            this.plugin = plugin;
            this.ignoreCancelled = ignoreCancelled;
        }
    }

    private final List<Registration> registrations = new ArrayList<>();

    public synchronized void register(Registration reg) {
        registrations.add(reg);
        registrations.sort(Comparator.comparingInt(r -> r.priority.getSlot()));
    }

    public synchronized void unregister(Listener listener) {
        registrations.removeIf(r -> r.listener == listener);
    }

    public synchronized List<Registration> getRegistrations() {
        return new ArrayList<>(registrations);
    }

    /** 真实派发（单订阅者异常不外抛；静态登记表按事件类管理）。 */
    public void call(Event event) {
        for (Registration reg : getRegistrations()) {
            try {
                reg.method.setAccessible(true);
                reg.method.invoke(reg.listener, event);
            } catch (Throwable t) {
                java.util.logging.Logger.getLogger("Minecraft").warning("Event handler failed on "
                        + event.getEventName() + " (" + t + ")");
            }
        }
    }
}
