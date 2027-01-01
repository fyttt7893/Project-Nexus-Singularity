package org.bukkit.event;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import org.bukkit.plugin.Plugin;

/** 事件处理器列表（真实语义：register/unregister + 派发顺序按 priority）。
 *  R1-7 链路补全：真实 Bukkit 静态登记表（所有实例自登记）+ unregisterAll(Plugin/Listener)
 *  + bakeAll + getHandlerLists——插件管理器类插件（PlugManX 族）按插件/监听器
 *  整体反注册的真实 API 面。 */
public class HandlerList {

    /** 全局登记表（真实 Bukkit 同构：构造即登记；BukkitKernel 管理器侧实例同样覆盖）。 */
    private static final List<HandlerList> ALL = new java.util.concurrent.CopyOnWriteArrayList<>();

    public HandlerList() {
        ALL.add(this);
    }

    /** 全量重派发序（真实语义：重算所有列表的派发顺序；无缓存数组层，等价重排序）。 */
    public static void bakeAll() {
        for (HandlerList list : ALL) {
            list.sortRegistrations();
        }
    }

    /** 真实 Bukkit 面：按插件整体反注册（disablePlugin 清理链）。 */
    public static void unregisterAll(Plugin plugin) {
        for (HandlerList list : ALL) {
            list.unregister(plugin);
        }
    }

    /** 真实 Bukkit 面：按监听器整体反注册。 */
    public static void unregisterAll(Listener listener) {
        for (HandlerList list : ALL) {
            list.unregister(listener);
        }
    }

    /** 真实 Bukkit 面：当前全部实例快照。 */
    public static List<HandlerList> getHandlerLists() {
        return new ArrayList<>(ALL);
    }

    public static final class Registration {
        public final Listener listener;
        public final java.lang.reflect.Method method;
        public final EventPriority priority;
        public final org.bukkit.plugin.Plugin plugin;
        public final boolean ignoreCancelled;
        /** v6 补全：显式 EventExecutor（PluginManager.registerEvent 无注解方法路径）。 */
        public final org.bukkit.plugin.EventExecutor executor;

        public Registration(Listener listener, java.lang.reflect.Method method,
                EventPriority priority, org.bukkit.plugin.Plugin plugin, boolean ignoreCancelled) {
            this(listener, method, null, priority, plugin, ignoreCancelled);
        }

        public Registration(Listener listener, org.bukkit.plugin.EventExecutor executor,
                EventPriority priority, org.bukkit.plugin.Plugin plugin, boolean ignoreCancelled) {
            this(listener, null, executor, priority, plugin, ignoreCancelled);
        }

        private Registration(Listener listener, java.lang.reflect.Method method,
                org.bukkit.plugin.EventExecutor executor, EventPriority priority,
                org.bukkit.plugin.Plugin plugin, boolean ignoreCancelled) {
            this.listener = listener;
            this.method = method;
            this.executor = executor;
            this.priority = priority;
            this.plugin = plugin;
            this.ignoreCancelled = ignoreCancelled;
        }
    }

    private final List<Registration> registrations = new ArrayList<>();

    public synchronized void register(Registration reg) {
        registrations.add(reg);
        sortRegistrations();
    }

    public synchronized void unregister(Listener listener) {
        registrations.removeIf(r -> r.listener == listener);
    }

    /** 真实 Bukkit 面：按插件反注册（对应 unregisterAll(Plugin) 实例侧）。 */
    public synchronized void unregister(Plugin plugin) {
        registrations.removeIf(r -> r.plugin == plugin);
    }

    private synchronized void sortRegistrations() {
        registrations.sort(Comparator.comparingInt(r -> r.priority.getSlot()));
    }

    public synchronized List<Registration> getRegistrations() {
        return new ArrayList<>(registrations);
    }

    /** 真实派发（单订阅者异常不外抛；静态登记表按事件类管理；v6 支持显式 executor）。 */
    public void call(Event event) {
        for (Registration reg : getRegistrations()) {
            try {
                if (reg.executor != null) {
                    reg.executor.execute(reg.listener, event);
                } else {
                    reg.method.setAccessible(true);
                    reg.method.invoke(reg.listener, event);
                }
            } catch (Throwable t) {
                java.util.logging.Logger.getLogger("Minecraft").warning("Event handler failed on "
                        + event.getEventName() + " (" + t + ")");
            }
        }
    }
}
