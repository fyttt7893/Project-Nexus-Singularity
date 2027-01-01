package org.bukkit.plugin;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import nexus.runtime.BehaviorProbe;

/**
 * org.bukkit.plugin.SimpleServicesManager（真实 Bukkit 类，R2-7 新增——
 * R1-7 REQUESTS #4 的标准承载侧：真注册表 + 优先级排序 + 按插件反注册清理链）。
 *
 * 真实 Bukkit 同构：
 *   - Map&lt;Class&lt;?&gt;, List&lt;RegisteredServiceProvider&lt;?&gt;&gt;&gt; 登记表（同键多提供者）；
 *   - register 排序插入（HIGHEST 在前）；getRegistration/load 取首位非空提供者；
 *   - unregisterAll(Plugin)：removePlugin 清理链（disablePlugin 配套）；
 *   - unregisterAll()/unregister(provider, plugin)/getRegistrations×2。
 *
 * 既有接口签名（register(Class,T,Plugin,ServicePriority)、load→T，Chunky 引用面）
 * 原样实现；getRegistration R7-12 按真实 Bukkit 形态收正为
 * RegisteredServiceProvider 登记条目返回（池内 9 jar 统一 raw 引用面）；
 * 新增面按真实 Bukkit 形态。
 */
public class SimpleServicesManager implements ServicesManager {

    /** 登记表：服务类型 → 按优先级降序的提供者列表。 */
    private final Map<Class<?>, List<RegisteredServiceProvider<?>>> providers =
            new ConcurrentHashMap<>();

    @Override
    public <T> void register(Class<T> service, T provider, Plugin plugin, ServicePriority priority) {
        BehaviorProbe.record("org.bukkit.plugin.SimpleServicesManager.register",
                "register(" + (service == null ? "null" : service.getName()) + ", "
                        + (plugin == null ? "null" : plugin.getName()) + ", " + priority + ")");
        if (service == null) {
            throw new IllegalArgumentException("register: service cannot be null");
        }
        if (provider == null) {
            throw new IllegalArgumentException("register: provider cannot be null");
        }
        if (plugin == null) {
            throw new IllegalArgumentException("register: plugin cannot be null");
        }
        RegisteredServiceProvider<T> rsp =
                new RegisteredServiceProvider<>(plugin, provider, priority);
        synchronized (providers) {
            List<RegisteredServiceProvider<?>> list =
                    providers.computeIfAbsent(service, k -> new ArrayList<>());
            list.add(rsp);
            Collections.sort(list); // 降序（HIGHEST 在前）
        }
    }

    /** 首位（最高优先级）非空提供者；无登记 null（查找失败语义）。 */
    @Override
    @SuppressWarnings("unchecked")
    public <T> T load(Class<T> service) {
        BehaviorProbe.record("org.bukkit.plugin.SimpleServicesManager.load",
                "load(" + (service == null ? "null" : service.getName()) + ")");
        if (service == null) {
            throw new IllegalArgumentException("load: service cannot be null");
        }
        List<RegisteredServiceProvider<?>> list = providers.get(service);
        if (list == null) {
            return null;
        }
        synchronized (providers) {
            for (Iterator<RegisteredServiceProvider<?>> it = list.iterator(); it.hasNext();) {
                RegisteredServiceProvider<?> rsp = it.next();
                if (rsp.getProvider() == null) {
                    it.remove(); // 提供者失联：清理登记
                    continue;
                }
                return (T) rsp.getProvider();
            }
        }
        return null;
    }

    /** R7-12：真实 Bukkit 返回形态——登记条目（首位/最高优先级；提供者失联
     *  同步清理登记，与 load() 同构）。 */
    @Override
    @SuppressWarnings("unchecked")
    public <T> RegisteredServiceProvider<T> getRegistration(Class<T> service) {
        BehaviorProbe.record("org.bukkit.plugin.SimpleServicesManager.getRegistration",
                "getRegistration(" + (service == null ? "null" : service.getName()) + ")");
        if (service == null) {
            throw new IllegalArgumentException("getRegistration: service cannot be null");
        }
        List<RegisteredServiceProvider<?>> list = providers.get(service);
        if (list == null) {
            return null;
        }
        synchronized (providers) {
            for (Iterator<RegisteredServiceProvider<?>> it = list.iterator(); it.hasNext();) {
                RegisteredServiceProvider<?> rsp = it.next();
                if (rsp.getProvider() == null) {
                    it.remove(); // 提供者失联：清理登记
                    continue;
                }
                return (RegisteredServiceProvider<T>) rsp;
            }
        }
        return null;
    }

    /** 按插件整体反注册（disablePlugin 清理链——真实 Bukkit 面）。 */
    @Override
    public void unregisterAll(Plugin plugin) {
        BehaviorProbe.record("org.bukkit.plugin.SimpleServicesManager.unregisterAll",
                "unregisterAll(" + (plugin == null ? "null" : plugin.getName()) + ")");
        if (plugin == null) {
            throw new IllegalArgumentException("unregisterAll: plugin cannot be null");
        }
        synchronized (providers) {
            Iterator<Map.Entry<Class<?>, List<RegisteredServiceProvider<?>>>> it =
                    providers.entrySet().iterator();
            while (it.hasNext()) {
                Map.Entry<Class<?>, List<RegisteredServiceProvider<?>>> entry = it.next();
                entry.getValue().removeIf(rsp -> rsp.getPlugin().equals(plugin));
                if (entry.getValue().isEmpty()) {
                    it.remove();
                }
            }
        }
    }

    /** 全量反注册（真实 Bukkit 面）。 */
    public void unregisterAll() {
        BehaviorProbe.record("org.bukkit.plugin.SimpleServicesManager.unregisterAll", "unregisterAll()");
        providers.clear();
    }

    /** R7-12：真实 Bukkit 面——按服务类型 + 提供者反注册（接口 default 的真
     *  承载侧；bukkit_gap_report.md §4-25，VaultHookManager 卸载链）。 */
    @Override
    public <T> void unregister(Class<T> service, T provider) {
        BehaviorProbe.record("org.bukkit.plugin.SimpleServicesManager.unregister",
                "unregister(" + (service == null ? "null" : service.getName()) + ", "
                        + (provider == null ? "null" : provider.getClass().getName()) + ")");
        if (service == null) {
            throw new IllegalArgumentException("unregister: service cannot be null");
        }
        if (provider == null) {
            throw new IllegalArgumentException("unregister: provider cannot be null");
        }
        synchronized (providers) {
            List<RegisteredServiceProvider<?>> list = providers.get(service);
            if (list == null) {
                return;
            }
            list.removeIf(rsp -> provider.equals(rsp.getProvider()));
            if (list.isEmpty()) {
                providers.remove(service, list);
            }
        }
    }

    /** 按提供者实例 + 归属插件反注册（真实 Bukkit 面）。 */
    public void unregister(Object provider, Plugin plugin) {
        BehaviorProbe.record("org.bukkit.plugin.SimpleServicesManager.unregister",
                "unregister(" + (provider == null ? "null" : provider.getClass().getName()) + ", "
                        + (plugin == null ? "null" : plugin.getName()) + ")");
        if (provider == null) {
            throw new IllegalArgumentException("unregister: provider cannot be null");
        }
        if (plugin == null) {
            throw new IllegalArgumentException("unregister: plugin cannot be null");
        }
        synchronized (providers) {
            Iterator<Map.Entry<Class<?>, List<RegisteredServiceProvider<?>>>> it =
                    providers.entrySet().iterator();
            while (it.hasNext()) {
                Map.Entry<Class<?>, List<RegisteredServiceProvider<?>>> entry = it.next();
                entry.getValue().removeIf(
                        rsp -> rsp.getPlugin().equals(plugin) && rsp.getProvider().equals(provider));
                if (entry.getValue().isEmpty()) {
                    it.remove();
                }
            }
        }
    }

    /** 服务类型的全部登记（降序快照；真实 Bukkit 面）。 */
    @SuppressWarnings("unchecked")
    public <T> List<RegisteredServiceProvider<T>> getRegistrations(Class<T> service) {
        BehaviorProbe.record("org.bukkit.plugin.SimpleServicesManager.getRegistrations",
                "getRegistrations(" + (service == null ? "null" : service.getName()) + ")");
        if (service == null) {
            throw new IllegalArgumentException("getRegistrations: service cannot be null");
        }
        List<RegisteredServiceProvider<?>> list = providers.get(service);
        if (list == null) {
            return Collections.emptyList();
        }
        synchronized (providers) {
            List<RegisteredServiceProvider<T>> out = new ArrayList<>();
            for (RegisteredServiceProvider<?> rsp : list) {
                out.add((RegisteredServiceProvider<T>) rsp);
            }
            return out;
        }
    }

    /** 插件的全部登记（跨服务；真实 Bukkit 面）。 */
    public List<RegisteredServiceProvider<?>> getRegistrations(Plugin plugin) {
        BehaviorProbe.record("org.bukkit.plugin.SimpleServicesManager.getRegistrations",
                "getRegistrations(" + (plugin == null ? "null" : plugin.getName()) + ")");
        if (plugin == null) {
            throw new IllegalArgumentException("getRegistrations: plugin cannot be null");
        }
        List<RegisteredServiceProvider<?>> out = new ArrayList<>();
        synchronized (providers) {
            for (List<RegisteredServiceProvider<?>> list : providers.values()) {
                for (RegisteredServiceProvider<?> rsp : list) {
                    if (rsp.getPlugin().equals(plugin)) {
                        out.add(rsp);
                    }
                }
            }
        }
        return out;
    }

    @Override
    public String toString() {
        return "SimpleServicesManager" + providers;
    }
}
