// V9.2：Bukkit 真实 API 面（SlimeFun 等 PluginClassLoader 构造签名引用）。
// R1-7 行为化（原生成面：3 构造器 + disablePlugin 空探针——空壳）：真实生命周期调度器。
//  - enablePlugin/disablePlugin：真调度 PluginBase.setEnabled（onEnable/onDisable 真实执行；
//    disable 先撤销调度任务——CraftBukkit JavaPluginLoader.disablePlugin 同构）
//  - loadPlugin(File)：真实 jar 加载链（plugin.yml → PluginClassLoader → 主类反射实例化
//    → init → onLoad），硬依赖缺失抛 UnknownDependencyException（真实 Bukkit 契约）
//  - loadDescription(File)：真实读取 jar 内 plugin.yml（YamlConfiguration 解析）
//  - createRegisteredListeners：真实扫描 @EventHandler 方法（IllegalPluginAccessException 契约）
package org.bukkit.plugin.java;

import nexus.runtime.BehaviorProbe;

import java.io.File;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

import org.bukkit.Server;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.plugin.EventExecutor;
import org.bukkit.plugin.IllegalPluginAccessException;
import org.bukkit.plugin.InvalidDescriptionException;
import org.bukkit.plugin.InvalidPluginException;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginDescriptionFile;
import org.bukkit.plugin.PluginLoader;
import org.bukkit.plugin.RegisteredListener;
import org.bukkit.plugin.UnknownDependencyException;

/**
 * JavaPluginLoader：Bukkit 插件加载器。池内插件在 Class.getDeclaredConstructors0
 * 阶段解析该类型；缺失时 NoClassDefFoundError 直接导致插件加载失败。
 */
public class JavaPluginLoader implements org.bukkit.plugin.PluginLoader {

    /** 绑定 Server（无参构造形态为 null：早期探针/静态解析阶段允许）。 */
    private final Server server;

    public JavaPluginLoader() {
        this(null);
    }

    public JavaPluginLoader(org.bukkit.Server server) {
        this.server = server;
        BehaviorProbe.record("org.bukkit.plugin.java.JavaPluginLoader.<init>",
                "<init>(org.bukkit.Server)");
    }

    public JavaPluginLoader(org.bukkit.Server server, org.bukkit.plugin.Plugin parent) {
        this(server);
        BehaviorProbe.record("org.bukkit.plugin.java.JavaPluginLoader.<init>",
                "<init>(org.bukkit.Server,org.bukkit.plugin.Plugin)");
    }

    /** 绑定的 Server（本 loader 解析期可空）；null 时回退 Bukkit.getServer()。 */
    private Server serverOrFacade() {
        return server != null ? server : org.bukkit.Bukkit.getServer();
    }

    @Override
    public void enablePlugin(org.bukkit.plugin.Plugin plugin) {
        BehaviorProbe.record("org.bukkit.plugin.java.JavaPluginLoader.enablePlugin",
                "enablePlugin(org.bukkit.plugin.Plugin)");
        if (plugin == null) {
            throw new IllegalArgumentException("Plugin cannot be null");
        }
        if (!(plugin instanceof JavaPlugin)) {
            // 真实 Bukkit 契约（CraftBukkit 同文）：本 loader 只驱动 JavaPlugin 族
            throw new IllegalArgumentException("Plugin is not associated with this PluginLoader");
        }
        if (!plugin.isEnabled()) {
            // 真实调度：置位生命周期开关 → onEnable 真实执行
            ((JavaPlugin) plugin).setEnabled(true);
        }
    }

    @Override
    public void disablePlugin(org.bukkit.plugin.Plugin plugin) {
        BehaviorProbe.record("org.bukkit.plugin.java.JavaPluginLoader.disablePlugin",
                "disablePlugin(org.bukkit.plugin.Plugin)");
        if (plugin == null) {
            throw new IllegalArgumentException("Plugin cannot be null");
        }
        if (!(plugin instanceof JavaPlugin)) {
            throw new IllegalArgumentException("Plugin is not associated with this PluginLoader");
        }
        if (plugin.isEnabled()) {
            // 真实 Bukkit 语义（CraftBukkit JavaPluginLoader.disablePlugin 同构）：
            // 撤销本插件的调度任务，再复位生命周期开关 → onDisable 真实执行
            Server srv = serverOrFacade();
            if (srv != null && srv.getScheduler() != null) {
                srv.getScheduler().cancelTasks(plugin);
            }
            ((JavaPlugin) plugin).setEnabled(false);
        }
    }

    /**
     * 真实加载链：file → plugin.yml（loadDescription）→ 硬依赖检查（缺失抛
     * UnknownDependencyException）→ PluginClassLoader 实例化主类 → onLoad。
     * 注册进 PluginManager 与 enable 由调用方（PluginManager）负责——真实 Bukkit 职责边界。
     */
    @Override
    public Plugin loadPlugin(File file) throws InvalidPluginException, UnknownDependencyException {
        BehaviorProbe.record("org.bukkit.plugin.java.JavaPluginLoader.loadPlugin",
                "loadPlugin(java.io.File)");
        if (file == null) {
            throw new IllegalArgumentException("File cannot be null");
        }
        if (!file.exists()) {
            throw new InvalidPluginException(
                    new java.io.FileNotFoundException(file.getPath() + " does not exist"));
        }
        PluginDescriptionFile description;
        try {
            description = loadDescription(file);
        } catch (InvalidDescriptionException ex) {
            throw new InvalidPluginException(ex);
        }
        // 硬依赖检查（真实 Bukkit 契约）；Server 未绑定时跳过（与 BukkitKernel 早期
        // 加载同构——探针阶段无 PluginManager 可查）
        Server srv = serverOrFacade();
        if (srv != null && srv.getPluginManager() != null) {
            for (String dep : description.getDepend()) {
                if (srv.getPluginManager().getPlugin(dep) == null) {
                    throw new UnknownDependencyException("Unknown dependency " + dep
                            + ". Is it installed?");
                }
            }
        }
        File dataFolder = new File(file.getParentFile(), description.getName());
        PluginClassLoader loader;
        try {
            loader = new PluginClassLoader(this, description, dataFolder, file,
                    PluginClassLoader.class.getClassLoader());
        } catch (InvalidPluginException ex) {
            throw ex;
        }
        JavaPlugin plugin = loader.getPlugin();
        if (plugin == null) {
            // PluginClassLoader 构造期已把根因包为 InvalidPluginException；防御位
            throw new InvalidPluginException("main class `" + description.getMain()
                    + "' failed to instantiate");
        }
        // 真实生命周期：onLoad 先于 onEnable（BukkitKernel.loadPlugin 同序）
        plugin.onLoad();
        return plugin;
    }

    /** 真实读取 jar 内 plugin.yml（YamlConfiguration 解析，全字段回填 PluginDescriptionFile）。 */
    @Override
    public PluginDescriptionFile loadDescription(File file) throws InvalidDescriptionException {
        BehaviorProbe.record("org.bukkit.plugin.java.JavaPluginLoader.loadDescription",
                "loadDescription(java.io.File)");
        if (file == null || !file.exists()) {
            throw new InvalidDescriptionException(
                    new java.io.FileNotFoundException(String.valueOf(file)));
        }
        try (java.util.jar.JarFile jar = new java.util.jar.JarFile(file)) {
            java.util.jar.JarEntry entry = jar.getJarEntry("plugin.yml");
            if (entry == null) {
                throw new InvalidDescriptionException(
                        new java.io.FileNotFoundException("Jar does not contain plugin.yml"));
            }
            YamlConfiguration yml;
            try (java.io.InputStream in = jar.getInputStream(entry)) {
                yml = YamlConfiguration.loadConfiguration(new java.io.InputStreamReader(
                        in, java.nio.charset.StandardCharsets.UTF_8));
            }
            String name = yml.getString("name");
            String main = yml.getString("main");
            if (name == null || main == null) {
                throw new InvalidDescriptionException(
                        "plugin.yml lacks " + (name == null ? "name" : "main"));
            }
            PluginDescriptionFile desc = new PluginDescriptionFile(name, main,
                    yml.getString("version", "0"));
            desc.setAPIVersion(yml.getString("api-version"));
            desc.setDescription(yml.getString("description"));
            if (yml.isString("author")) {
                desc.addAuthor(yml.getString("author"));
            }
            if (yml.isList("authors")) {
                for (Object a : yml.getList("authors")) {
                    if (a != null) {
                        desc.addAuthor(String.valueOf(a));
                    }
                }
            }
            ConfigurationSection commands = yml.getConfigurationSection("commands");
            if (commands != null) {
                for (String label : commands.getKeys(false)) {
                    ConfigurationSection attrs = commands.getConfigurationSection(label);
                    desc.addCommand(label, attrs == null
                            ? new LinkedHashMap<>() : attrs.getValues(false));
                }
            }
            if (yml.isList("depend")) {
                for (Object d : yml.getList("depend")) {
                    if (d != null) {
                        desc.addDependency(String.valueOf(d), false);
                    }
                }
            }
            if (yml.isList("softdepend")) {
                for (Object d : yml.getList("softdepend")) {
                    if (d != null) {
                        desc.addDependency(String.valueOf(d), true);
                    }
                }
            }
            return desc;
        } catch (InvalidDescriptionException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new InvalidDescriptionException(ex);
        }
    }

    /**
     * 真实扫描 @EventHandler 方法（类层级向上），按事件类分组构建 RegisteredListener
     * （反射 EventExecutor + priority + ignoreCancelled；真实 Bukkit 契约：坏签名抛
     * IllegalPluginAccessException）。
     */
    @Override
    public Map<Class<? extends Event>, Set<RegisteredListener>> createRegisteredListeners(
            Listener listener, Plugin plugin) {
        BehaviorProbe.record("org.bukkit.plugin.java.JavaPluginLoader.createRegisteredListeners",
                "createRegisteredListeners(org.bukkit.event.Listener,org.bukkit.plugin.Plugin)");
        if (listener == null) {
            throw new IllegalArgumentException("Listener cannot be null");
        }
        if (plugin == null) {
            throw new IllegalArgumentException("Plugin cannot be null");
        }
        Map<Class<? extends Event>, Set<RegisteredListener>> result = new LinkedHashMap<>();
        for (Class<?> c = listener.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            for (Method m : c.getDeclaredMethods()) {
                EventHandler anno = m.getAnnotation(EventHandler.class);
                if (anno == null) {
                    continue;
                }
                Class<?>[] params = m.getParameterTypes();
                if (params.length != 1 || !Event.class.isAssignableFrom(params[0])) {
                    // 真实 Bukkit 契约：@EventHandler 方法必须单 Event 参数
                    throw new IllegalPluginAccessException(m.toString()
                            + " does not accept a single Event argument");
                }
                Class<? extends Event> eventType = params[0].asSubclass(Event.class);
                m.setAccessible(true);
                EventExecutor executor = (l, event) -> {
                    try {
                        m.invoke(l, event);
                    } catch (InvocationTargetException ite) {
                        throw new org.bukkit.event.EventException(ite.getCause());
                    } catch (Throwable t) {
                        throw new org.bukkit.event.EventException(t);
                    }
                };
                result.computeIfAbsent(eventType, k -> new LinkedHashSet<>())
                        .add(new RegisteredListener(listener, executor,
                                anno.priority(), plugin, anno.ignoreCancelled()));
            }
        }
        return result;
    }
}
