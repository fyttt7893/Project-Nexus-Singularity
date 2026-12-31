package org.bukkit.configuration.file;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.Reader;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import nexus.runtime.BehaviorProbe;

import org.bukkit.configuration.Configuration;
import org.bukkit.configuration.ConfigurationSection;

/**
 * YamlConfiguration：最小真实 YAML 读写（行为级，无外部 YAML 库；snakeyaml 不可用）。
 *
 * 支持子集（与真实 plugin.yml/config.yml 常用形态对齐）：
 *   读：嵌套映射（缩进敏感，含深层）、"- item" 块列表（缩进归属前一 key，含更深缩进形态）、
 *       "k: [a, b]" 行内列表、布尔/整数/长整数/浮点/带引号字符串（含 \n \t \" \\ 转义还原）、
 *       '#' 引号感知注释、空节（"key:" 无体 → 空 ConfigurationSection）。
 *   写：标量 "k: v"；节 "k:" + 两空格缩进递归；列表内联 "k: [a, b]"；
 *       类标量/特殊字符串双引号转义（保证往返类型稳定）；header 以 "# " 注释行输出。
 *
 * 读写往返（saveToString → loadFromString）幂等。
 * 边界（真实 Bukkit 有而本实现无）：锚点/引用、多文档、流式映射、列表项映射
 * ("- k: v")、Date/自定义类型（按 String.valueOf 序列化，往返有损）；行内注释保态不落盘。
 *
 * 语料证据链：bstats Metrics 四拷贝（loadConfiguration(File)→isSet→addDefault×20→
 * options().header(..).copyDefaults(true)→save→getString/getBoolean 回读）、
 * multiverse（load(String)、createSection、saveToString）、CoreProtect VersionUtils
 * （loadConfiguration(Reader)+getString）、Slimefun LocalizationService（new +
 * loadFromString）、FAWE（setInlineComments/width）、SkinsRestorer StoredData
 * （MemorySection.set lambda 物化）。
 */
public class YamlConfiguration extends FileConfiguration {

    /** 行内注释存储（FAWE setInlineComments 调用面；保态 + 留痕，序列化不输出，见类注释边界）。 */
    private final Map<String, List<String>> inlineComments = new LinkedHashMap<>();

    // ================= 解析（YAML 子集） =================

    /** 字符串 → 嵌套原始 Map 树。 */
    private static Map<String, Object> parseTree(String content) {
        List<String[]> lines = new ArrayList<>();
        BufferedReader br = new BufferedReader(new StringReader(content == null ? "" : content));
        try {
            String raw;
            while ((raw = br.readLine()) != null) {
                String line = stripComment(raw);
                String text = line.trim();
                if (text.isEmpty()) {
                    continue;
                }
                lines.add(new String[] {String.valueOf(leadingSpaces(line)), text});
            }
        } catch (IOException e) {
            throw new IllegalStateException("string reader cannot fail", e); // 不可达（StringReader）
        }
        // 缩进栈：每层 {indent, map, parentFrame, creatorKey}；根层 indent=-1
        List<Object[]> frames = new ArrayList<>();
        Map<String, Object> rootMap = new LinkedHashMap<>();
        frames.add(new Object[] {Integer.valueOf(-1), rootMap, null, null});
        for (String[] row : lines) {
            int indent = Integer.parseInt(row[0]);
            String text = row[1];
            while (frames.size() > 1 && ((Integer) frames.get(frames.size() - 1)[0]) >= indent) {
                frames.remove(frames.size() - 1);
            }
            @SuppressWarnings("unchecked")
            Map<String, Object> top = (Map<String, Object>) frames.get(frames.size() - 1)[1];
            if (text.startsWith("-") && (text.length() == 1 || text.charAt(1) == ' ')) {
                attachListItem(top, text.length() > 2 ? text.substring(2).trim() : "",
                        frames.get(frames.size() - 1));
                continue;
            }
            int colon = text.indexOf(':');
            if (colon <= 0) {
                continue; // 非键值行：跳过（子集边界）
            }
            String key = unquote(text.substring(0, colon).trim());
            String value = text.substring(colon + 1).trim();
            if (value.isEmpty()) {
                // "key:" → 嵌套段（或后续块列表的宿主键）
                Map<String, Object> child = new LinkedHashMap<>();
                top.put(key, child);
                frames.add(new Object[] {Integer.valueOf(indent), child,
                        frames.get(frames.size() - 1), key});
            } else {
                top.put(key, scalar(value)); // scalar 自处理引号：带引号 → String（类型保真）
            }
        }
        return rootMap;
    }

    /** 块列表项归属：优先本层最后键；本层无键（"- " 深缩于宿主键下）→ 归属父层宿主键。 */
    @SuppressWarnings("unchecked")
    private static void attachListItem(Map<String, Object> map, String item, Object[] frame) {
        Map<String, Object> host = map;
        String key = lastKey(map);
        if (key == null && frame != null && frame[2] != null) {
            Object[] parentFrame = (Object[]) frame[2];
            host = (Map<String, Object>) parentFrame[1];
            key = (String) frame[3];
        }
        if (key == null) {
            BehaviorProbe.record("org.bukkit.configuration.file.YamlConfiguration.parse",
                    "orphan list item dropped: " + item);
            return;
        }
        Object existing = host.get(key);
        List<Object> list;
        if (existing instanceof List) {
            list = (List<Object>) existing;
        } else if (existing instanceof Map && ((Map<?, ?>) existing).isEmpty()) {
            list = new ArrayList<>();
            host.put(key, list);
        } else if (existing == null) {
            list = new ArrayList<>();
            host.put(key, list);
        } else {
            BehaviorProbe.record("org.bukkit.configuration.file.YamlConfiguration.parse",
                    "non-list last key '" + key + "', item dropped: " + item);
            return;
        }
        list.add(scalar(item)); // 块列表项：带引号 → String（类型保真）
    }

    private static String lastKey(Map<String, Object> map) {
        String k = null;
        for (String s : map.keySet()) {
            k = s;
        }
        return k;
    }

    /** 标量类型推断：行内列表/布尔/整数/长整数/浮点/字符串。带引号 → 恒为 String（类型保真）。 */
    private static Object scalar(String v) {
        if (v.length() >= 2 && ((v.startsWith("'") && v.endsWith("'"))
                || (v.startsWith("\"") && v.endsWith("\"")))) {
            return unquote(v); // 显式引用 = 字符串，不进入类型推断（真实 YAML 语义）
        }
        if (v.startsWith("[") && v.endsWith("]")) {
            List<Object> list = new ArrayList<>();
            String inner = v.substring(1, v.length() - 1).trim();
            if (!inner.isEmpty()) {
                for (String item : inner.split(",")) {
                    list.add(scalar(item.trim())); // 行内列表项：带引号 → String
                }
            }
            return list;
        }
        if ("true".equalsIgnoreCase(v) || "false".equalsIgnoreCase(v)) {
            return Boolean.parseBoolean(v);
        }
        if (v.matches("-?\\d+")) {
            try {
                long l = Long.parseLong(v);
                if (l >= Integer.MIN_VALUE && l <= Integer.MAX_VALUE) {
                    return (int) l;
                }
                return l;
            } catch (NumberFormatException ignored) {
                return v;
            }
        }
        if (v.matches("-?\\d+\\.\\d+([eE][-+]?\\d+)?")) {
            try {
                return Double.parseDouble(v);
            } catch (NumberFormatException ignored) {
                return v;
            }
        }
        return v;
    }

    /** 引号剥离（含双引号常见转义还原）。 */
    private static String unquote(String s) {
        if (s.length() >= 2 && ((s.startsWith("'") && s.endsWith("'"))
                || (s.startsWith("\"") && s.endsWith("\"")))) {
            String inner = s.substring(1, s.length() - 1);
            if (s.startsWith("\"")) {
                return inner.replace("\\n", "\n").replace("\\t", "\t")
                        .replace("\\\"", "\"").replace("\\\\", "\\");
            }
            return inner;
        }
        return s;
    }

    /** 引号感知的 '#' 注释剥离。 */
    private static String stripComment(String line) {
        boolean inQuote = false;
        char quote = 0;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (inQuote) {
                if (c == quote) {
                    inQuote = false;
                }
            } else if (c == '\'' || c == '"') {
                inQuote = true;
                quote = c;
            } else if (c == '#') {
                return line.substring(0, i);
            }
        }
        return line;
    }

    private static int leadingSpaces(String s) {
        int n = 0;
        while (n < s.length() && (s.charAt(n) == ' ' || s.charAt(n) == '\t')) {
            n++;
        }
        return n;
    }

    /** 原始树 → 活节树（真实 Bukkit convertMapsToSections：load 后即可 getConfigurationSection）。 */
    private void convertInto(Map<String, Object> raw) {
        for (Map.Entry<String, Object> e : raw.entrySet()) {
            set(e.getKey(), e.getValue()); // Map 值由 MemorySection.set 递归转节
        }
    }

    // ================= 加载 =================

    @Override
    public void loadFromString(String contents) {
        BehaviorProbe.record("org.bukkit.configuration.file.YamlConfiguration#loadFromString",
                "loadFromString(len=" + (contents == null ? 0 : contents.length()) + ")");
        map.clear();
        if (contents == null) {
            return;
        }
        try {
            convertInto(parseTree(contents));
        } catch (RuntimeException e) {
            map.clear(); // 真实 Bukkit 抛 InvalidConfigurationException；行为级：留痕容忍，保持空配置
            BehaviorProbe.record("org.bukkit.configuration.file.YamlConfiguration#loadFromString",
                    "parse failed, empty config kept: " + e);
        }
    }

    @Override
    public void load(File file) {
        BehaviorProbe.record("org.bukkit.configuration.file.YamlConfiguration#load",
                "load(" + file + ")");
        map.clear();
        if (file == null || !file.isFile()) {
            return; // 真实 Bukkit 抛 FileNotFoundException；行为级：空配置
        }
        try {
            loadFromString(new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8));
        } catch (IOException e) {
            map.clear();
            BehaviorProbe.record("org.bukkit.configuration.file.YamlConfiguration#load",
                    "io fail, empty config kept: " + e);
        }
    }

    // ================= 序列化 =================

    @Override
    public String saveToString() {
        BehaviorProbe.record("org.bukkit.configuration.file.YamlConfiguration#saveToString",
                "saveToString()");
        StringBuilder sb = new StringBuilder();
        String header = buildHeader();
        if (!header.isEmpty()) {
            sb.append(header);
        }
        if (options().copyDefaults()) {
            mergeDefaults();
        }
        serializeSection(this, 0, sb);
        return sb.toString();
    }

    /**
     * copyDefaults 落盘合并：defaults 层中本配置缺失的键并入主 map。
     * （真实 save 链语义；标志不翻转——contains 幂等，可观察行为一致）
     */
    private void mergeDefaults() {
        Configuration defaults = getDefaults();
        if (defaults == null) {
            return;
        }
        int merged = 0;
        for (String key : defaults.getKeys(true)) {
            if (!isSet(key)) { // 仅本层缺失才并入（isSet 不查 defaults，正确判定）
                Object v = defaults.get(key);
                if (v != null) {
                    set(key, v);
                    merged++;
                }
            }
        }
        BehaviorProbe.record("org.bukkit.configuration.file.YamlConfiguration.mergeDefaults",
                "copyDefaults merged " + merged + " keys");
    }

    /** 节序列化：标量 "k: v"；子节 "k:" + 两空格缩进递归；列表内联。 */
    private void serializeSection(ConfigurationSection section, int indent, StringBuilder sb) {
        String pad = "  ".repeat(indent);
        for (Map.Entry<String, Object> e : section.getValues(false).entrySet()) {
            String key = escapeKey(e.getKey());
            Object v = e.getValue();
            if (v instanceof ConfigurationSection) {
                ConfigurationSection child = (ConfigurationSection) v;
                sb.append(pad).append(key).append(":\n");
                if (!child.getKeys(false).isEmpty()) {
                    serializeSection(child, indent + 1, sb);
                }
            } else if (v instanceof Map) {
                sb.append(pad).append(key).append(":\n");
                serializeRawMap(asRawMap(v), indent + 1, sb);
            } else if (v instanceof List) {
                sb.append(pad).append(key).append(": ").append(inlineList((List<?>) v)).append('\n');
            } else if (v == null) {
                sb.append(pad).append(key).append(":\n");
            } else if (v instanceof String) {
                sb.append(pad).append(key).append(": ").append(escapeValue((String) v)).append('\n');
            } else {
                // Number/Boolean/其他（toString；非基础类型往返有损，见类注释边界）
                sb.append(pad).append(key).append(": ").append(v).append('\n');
            }
        }
    }

    /** 原始 Map 子树序列化（防御路径：正常 load/set 后不应出现）。 */
    private void serializeRawMap(Map<String, Object> level, int indent, StringBuilder sb) {
        String pad = "  ".repeat(indent);
        for (Map.Entry<String, Object> e : level.entrySet()) {
            String key = escapeKey(e.getKey());
            Object v = e.getValue();
            if (v instanceof Map) {
                sb.append(pad).append(key).append(":\n");
                serializeRawMap(asRawMap(v), indent + 1, sb);
            } else if (v instanceof List) {
                sb.append(pad).append(key).append(": ").append(inlineList((List<?>) v)).append('\n');
            } else if (v == null) {
                sb.append(pad).append(key).append(":\n");
            } else {
                sb.append(pad).append(key).append(": ")
                        .append(v instanceof String ? escapeValue((String) v) : String.valueOf(v))
                        .append('\n');
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asRawMap(Object v) {
        return (Map<String, Object>) v;
    }

    private static String inlineList(List<?> list) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < list.size(); i++) {
            if (i > 0) {
                sb.append(", ");
            }
            Object o = list.get(i);
            sb.append(o instanceof String ? escapeValue((String) o) : String.valueOf(o));
        }
        return sb.append(']').toString();
    }

    /** 键转义：含分隔符/特殊字符 → 双引号。 */
    private static String escapeKey(String k) {
        boolean special = k.indexOf(':') >= 0 || k.indexOf('#') >= 0 || k.indexOf('[') >= 0
                || k.indexOf(']') >= 0 || k.trim().length() != k.length();
        return special ? "\"" + k.replace("\\", "\\\\").replace("\"", "\\\"") + "\"" : k;
    }

    /** 值转义：类标量字符串（"true"/数字形态）与特殊字符 → 双引号（保证往返类型稳定）。 */
    private static String escapeValue(String s) {
        boolean looksScalar = "true".equalsIgnoreCase(s) || "false".equalsIgnoreCase(s)
                || s.matches("-?\\d+") || s.matches("-?\\d+\\.\\d+([eE][-+]?\\d+)?");
        boolean special = s.isEmpty() || s.indexOf(':') >= 0 || s.indexOf('#') >= 0
                || s.indexOf('\n') >= 0 || s.indexOf('\t') >= 0
                || s.startsWith(" ") || s.endsWith(" ") || s.startsWith("[") || s.startsWith("]");
        if (looksScalar || special) {
            return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"")
                    .replace("\n", "\\n").replace("\t", "\\t") + "\"";
        }
        return s;
    }

    /** header 输出（header(String) 多行按 \n 拆 / setHeader(List) → "# " 注释行）。 */
    private String buildHeader() {
        List<String> lines = options().getHeader();
        StringBuilder sb = new StringBuilder();
        for (String line : lines) {
            sb.append("# ").append(line).append('\n');
        }
        return sb.toString();
    }

    // ================= 保存 =================

    @Override
    public void save(File file) {
        BehaviorProbe.record("org.bukkit.configuration.file.YamlConfiguration#save",
                "save(" + file + ")");
        if (file == null) {
            return;
        }
        try {
            if (file.getParentFile() != null) {
                file.getParentFile().mkdirs();
            }
            Files.write(file.toPath(), saveToString().getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            // 真实 Bukkit save 声明 throws IOException；行为级：留痕吞掉（读取仍可经 defaults 回退）
            BehaviorProbe.record("org.bukkit.configuration.file.YamlConfiguration#save",
                    "io fail (lenient, kept silent): " + e);
        }
    }

    // ================= 工厂（真实 Bukkit 静态面） =================

    public static YamlConfiguration loadConfiguration(File file) {
        YamlConfiguration cfg = new YamlConfiguration();
        cfg.load(file);
        return cfg;
    }

    /** CoreProtect VersionUtils 调用形态（Reader 版；解析失败 → 空配置）。 */
    public static YamlConfiguration loadConfiguration(Reader reader) {
        YamlConfiguration cfg = new YamlConfiguration();
        try {
            StringBuilder sb = new StringBuilder();
            char[] buf = new char[8192];
            int n;
            while ((n = reader.read(buf)) > 0) {
                sb.append(buf, 0, n);
            }
            cfg.loadFromString(sb.toString());
        } catch (Exception e) {
            BehaviorProbe.record("org.bukkit.configuration.file.YamlConfiguration.loadConfiguration",
                    "reader parse fail (empty config): " + e);
        }
        return cfg;
    }

    public static YamlConfiguration loadConfiguration(java.io.InputStream stream) {
        YamlConfiguration cfg = new YamlConfiguration();
        try {
            cfg.loadFromString(new String(stream.readAllBytes(), StandardCharsets.UTF_8));
        } catch (Exception e) {
            BehaviorProbe.record("org.bukkit.configuration.file.YamlConfiguration.loadConfiguration",
                    "stream parse fail (empty config): " + e);
        }
        return cfg;
    }

    // ================= 注释面（FAWE 调用形态） =================

    /** 行内注释存储（保态 + 留痕；序列化不输出，见类注释边界）。 */
    public void setInlineComments(String path, List<String> comments) {
        BehaviorProbe.record("org.bukkit.configuration.file.YamlConfiguration#setInlineComments",
                "setInlineComments(" + path + ", lines=" + (comments == null ? 0 : comments.size()) + ")");
        if (path == null) {
            return;
        }
        if (comments == null) {
            inlineComments.remove(path);
        } else {
            inlineComments.put(path, new ArrayList<>(comments));
        }
    }

    public List<String> getInlineComments(String path) {
        BehaviorProbe.record("org.bukkit.configuration.file.YamlConfiguration#getInlineComments",
                "getInlineComments(" + path + ")");
        List<String> v = inlineComments.get(path);
        return v == null ? new ArrayList<>() : new ArrayList<>(v);
    }

    public void setComments(String path, List<String> comments) {
        BehaviorProbe.record("org.bukkit.configuration.file.YamlConfiguration#setComments",
                "setComments(" + path + ", lines=" + (comments == null ? 0 : comments.size()) + ")");
        setInlineComments(path, comments);
    }

    public List<String> getComments(String path) {
        BehaviorProbe.record("org.bukkit.configuration.file.YamlConfiguration#getComments",
                "getComments(" + path + ")");
        return getInlineComments(path);
    }

    // ================= options 协变（bstats/YamlConfigurationOptions 描述符） =================

    @Override
    protected FileConfigurationOptions createOptions() {
        return new YamlConfigurationOptions(this);
    }

    @Override
    public YamlConfigurationOptions options() {
        return (YamlConfigurationOptions) super.options();
    }
}
