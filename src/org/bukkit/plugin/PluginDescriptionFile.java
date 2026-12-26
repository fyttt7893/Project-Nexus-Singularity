package org.bukkit.plugin;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * plugin.yml 元数据（真实解析：NexusLoader nexus.scan.MiniYaml）。
 */
public final class PluginDescriptionFile {

    private String name;
    private String main;
    private String version;
    private String apiVersion;
    private final List<String> authors = new ArrayList<>();
    private final Map<String, Map<String, Object>> commands = new LinkedHashMap<>();
    private final List<String> depend = new ArrayList<>();
    private final List<String> softDepend = new ArrayList<>();
    private String description = "";

    public PluginDescriptionFile(String name, String main, String version) {
        this.name = name;
        this.main = main;
        this.version = version;
    }

    public String getName() {
        return name;
    }

    public String getMain() {
        return main;
    }

    public String getVersion() {
        return version;
    }

    public String getAPIVersion() {
        return apiVersion;
    }

    public String getDescription() {
        return description;
    }

    public List<String> getAuthors() {
        return authors;
    }

    /** commands 段：label -> 属性（description/usage/permission/aliases）。 */
    public Map<String, Map<String, Object>> getCommands() {
        return commands;
    }

    public List<String> getDepend() {
        return depend;
    }

    public List<String> getSoftDepend() {
        return softDepend;
    }

    // ---------- 由 BukkitKernel 解析器回填 ----------

    public void setName(String name) {
        this.name = name;
    }

    public void setMain(String main) {
        this.main = main;
    }

    public void setVersion(String version) {
        this.version = version;
    }

    public void setAPIVersion(String apiVersion) {
        this.apiVersion = apiVersion;
    }

    public void setDescription(String description) {
        this.description = description == null ? "" : description;
    }

    public void addAuthor(String author) {
        if (author != null && !author.isEmpty()) {
            authors.add(author);
        }
    }

    public void addCommand(String label, Map<String, Object> attrs) {
        commands.put(label, attrs == null ? new LinkedHashMap<>() : attrs);
    }

    public void addDependency(String dep, boolean soft) {
        (soft ? softDepend : depend).add(dep);
    }
}
