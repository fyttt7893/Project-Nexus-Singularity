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
    private final List<String> provides = new ArrayList<>();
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

    /** R7-11（P0 #10）：LuckPermsPermissible 真实引用面
     * （// Method org/bukkit/plugin/PluginDescriptionFile.getFullName:()Ljava/lang/String;
     * —— addAttachment 前置校验 IAE 消息链）。真实 Bukkit 语义：
     * name + " version " + version（null 安全）。 */
    public String getFullName() {
        return (name == null ? "Unknown" : name) + " version "
                + (version == null ? "null" : version);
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

    /** R7-12：真实 Bukkit 面——plugin.yml provides 段（bukkit_gap_report.md
     *  §4-26，BukkitPlatformListener 引用面；默认空列表）。 */
    public List<String> getProvides() {
        return provides;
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

    /** R7-12：provides 段解析器回填（逐项）。 */
    public void addProvide(String provide) {
        if (provide != null && !provide.isEmpty()) {
            provides.add(provide);
        }
    }
}
