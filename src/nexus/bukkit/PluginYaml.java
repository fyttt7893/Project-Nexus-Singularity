package nexus.bukkit;

import java.io.InputStream;
import java.util.List;
import java.util.Map;

import org.bukkit.plugin.PluginDescriptionFile;

import nexus.load.NexusClassLoader;
import nexus.scan.MiniYaml;

/** plugin.yml 解析（真实读取隔离舱内 jar 的资源流）。 */
final class PluginYaml {

    private PluginYaml() {
    }

    static PluginDescriptionFile parse(NexusClassLoader loader) {
        try (InputStream in = loader.getResourceAsStream("plugin.yml")) {
            if (in == null) {
                return null;
            }
            String content = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            MiniYaml yml = MiniYaml.parse(content);
            String name = yml.get("name");
            String main = yml.get("main");
            if (name == null || main == null) {
                return null;
            }
            PluginDescriptionFile desc = new PluginDescriptionFile(name, main, yml.get("version", "0"));
            desc.setAPIVersion(yml.get("api-version"));
            desc.setDescription(yml.get("description"));
            String author = yml.get("author");
            if (author != null) {
                desc.addAuthor(author);
            }
            String authorsLine = yml.get("authors");
            if (authorsLine != null) {
                for (String a : authorsLine.replaceAll("[\\[\\]]", "").split(",")) {
                    desc.addAuthor(a.trim());
                }
            }
            Map<String, Map<String, Object>> commands = yml.getSection("commands");
            if (commands != null) {
                for (Map.Entry<String, Map<String, Object>> e : commands.entrySet()) {
                    desc.addCommand(e.getKey(), e.getValue());
                }
            }
            List<String> depend = yml.getList("depend");
            if (depend != null) {
                for (String d : depend) {
                    desc.addDependency(d, false);
                }
            }
            List<String> soft = yml.getList("softdepend");
            if (soft != null) {
                for (String d : soft) {
                    desc.addDependency(d, true);
                }
            }
            return desc;
        } catch (Exception e) {
            return null;
        }
    }
}
