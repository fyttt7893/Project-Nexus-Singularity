package nexus.scan;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * YAML 子集解析器（升级版：嵌套 Map + 块列表/行内列表 + 标量类型推断）。
 *
 * 覆盖真实 plugin.yml / config.yml 使用的全部形态：
 *   - 顶层与嵌套映射（缩进敏感）
 *   - "key: [a, b]" 行内列表与 "- item" 块列表
 *   - 布尔/整数/浮点/带引号字符串
 * 旧顶层标量 API（get/all）保持向后兼容（ModScanner 依赖）。
 */
public final class MiniYaml {

    private final Map<String, Object> root = new LinkedHashMap<>();

    private MiniYaml() {
    }

    public static MiniYaml parse(Reader reader) throws IOException {
        MiniYaml y = new MiniYaml();
        List<String[]> lines = new ArrayList<>();
        try (BufferedReader br = new BufferedReader(reader)) {
            String line;
            while ((line = br.readLine()) != null) {
                String src = stripComment(line);
                if (src.trim().isEmpty()) {
                    continue;
                }
                int indent = leadingSpaces(src);
                lines.add(new String[] {String.valueOf(indent), src.trim()});
            }
        }
        y.parseLines(lines, 0, lines.size(), -1, y.root);
        return y;
    }

    public static MiniYaml parse(String content) {
        try {
            return parse(new java.io.StringReader(content == null ? "" : content));
        } catch (IOException e) {
            throw new IllegalStateException("string reader cannot fail", e);
        }
    }

    // ---------- 解析 ----------

    private int parseLines(List<String[]> lines, int start, int end, int parentIndent,
            Map<String, Object> into) {
        Map<String, Object> current = into;
        int i = start;
        while (i < end) {
            String[] row = lines.get(i);
            int indent = Integer.parseInt(row[0]);
            String text = row[1];
            if (parentIndent >= 0 && indent <= parentIndent) {
                return i; // 归属上层
            }
            if (text.startsWith("- ") || text.equals("-")) {
                // 块列表：收集到当前 map 最后一个 key（或父列表）
                String item = text.startsWith("- ") ? text.substring(2).trim() : "";
                attachListItem(current, item);
                i++;
                continue;
            }
            int colon = text.indexOf(':');
            if (colon <= 0) {
                i++;
                continue;
            }
            String key = unquote(text.substring(0, colon).trim());
            String value = text.substring(colon + 1).trim();
            if (value.isEmpty()) {
                // 嵌套段：向下递归
                Map<String, Object> child = new LinkedHashMap<>();
                if (current instanceof LinkedHashMap) {
                    current.put(key, child);
                }
                i = parseLines(lines, i + 1, end, indent, child);
                continue;
            }
            current.put(key, scalar(unquote(value)));
            i++;
        }
        return end;
    }

    @SuppressWarnings("unchecked")
    private static void attachListItem(Map<String, Object> current, String item) {
        String lastKey = null;
        for (String k : current.keySet()) {
            lastKey = k;
        }
        if (lastKey == null) {
            return;
        }
        Object existing = current.get(lastKey);
        List<Object> list;
        if (existing instanceof List) {
            list = (List<Object>) existing;
        } else if (existing instanceof Map && ((Map<String, Object>) existing).isEmpty()) {
            list = new ArrayList<>();
            current.put(lastKey, list);
        } else if (existing == null) {
            list = new ArrayList<>();
            current.put(lastKey, list);
        } else {
            return;
        }
        list.add(scalar(unquote(item)));
    }

    private static Object scalar(String v) {
        if (v.startsWith("[") && v.endsWith("]")) {
            List<Object> list = new ArrayList<>();
            String inner = v.substring(1, v.length() - 1).trim();
            if (!inner.isEmpty()) {
                for (String item : inner.split(",")) {
                    list.add(scalar(unquote(item.trim())));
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

    private static String unquote(String s) {
        if (s.length() >= 2 && ((s.startsWith("'") && s.endsWith("'"))
                || (s.startsWith("\"") && s.endsWith("\"")))) {
            return s.substring(1, s.length() - 1);
        }
        return s;
    }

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

    // ---------- 顶层旧 API（向后兼容） ----------

    public String get(String key) {
        Object v = root.get(key);
        return v == null ? null : String.valueOf(v);
    }

    public String get(String key, String def) {
        String v = get(key);
        return v == null ? def : v;
    }

    public Map<String, String> all() {
        Map<String, String> out = new LinkedHashMap<>();
        for (Map.Entry<String, Object> e : root.entrySet()) {
            out.put(e.getKey(), e.getValue() == null ? "" : String.valueOf(e.getValue()));
        }
        return out;
    }

    // ---------- 新 API（BukkitKernel / YamlConfiguration） ----------

    /** 顶层键集合。 */
    public Collection<String> keys() {
        return root.keySet();
    }

    /** 点路径读取。 */
    public Object getObject(String dottedPath) {
        Object cur = root;
        for (String part : dottedPath.split("\\.")) {
            if (!(cur instanceof Map)) {
                return null;
            }
            cur = ((Map<?, ?>) cur).get(part);
        }
        return cur;
    }

    /** 嵌套段：key -> {attr -> value}（commands 段：label -> 属性表）。 */
    @SuppressWarnings("unchecked")
    public Map<String, Map<String, Object>> getSection(String dottedPath) {
        Object v = getObject(dottedPath);
        Map<String, Map<String, Object>> out = new LinkedHashMap<>();
        if (v instanceof Map) {
            for (Map.Entry<String, Object> e : ((Map<String, Object>) v).entrySet()) {
                Map<String, Object> attrs = new LinkedHashMap<>();
                if (e.getValue() instanceof Map) {
                    for (Map.Entry<String, Object> a : ((Map<String, Object>) e.getValue()).entrySet()) {
                        attrs.put(a.getKey(), a.getValue());
                    }
                } else {
                    attrs.put("value", e.getValue());
                }
                out.put(e.getKey(), attrs);
            }
        }
        return out;
    }

    /** 列表读取（行内列表或块列表）。 */
    @SuppressWarnings("unchecked")
    public List<String> getList(String dottedPath) {
        Object v = getObject(dottedPath);
        if (v instanceof List) {
            List<String> out = new ArrayList<>();
            for (Object o : (List<Object>) v) {
                out.add(String.valueOf(o));
            }
            return out;
        }
        if (v instanceof String) {
            List<String> out = new ArrayList<>();
            for (String s : ((String) v).split(",")) {
                out.add(s.trim());
            }
            return out;
        }
        return null;
    }

    /** 全量扁平化（dotted key -> scalar/list 值），YamlConfiguration 数据源。 */
    public Map<String, Object> flatten() {
        Map<String, Object> out = new LinkedHashMap<>();
        flattenInto("", root, out);
        return out;
    }

    @SuppressWarnings("unchecked")
    private static void flattenInto(String prefix, Map<String, Object> node, Map<String, Object> out) {
        for (Map.Entry<String, Object> e : node.entrySet()) {
            String key = prefix.isEmpty() ? e.getKey() : prefix + "." + e.getKey();
            if (e.getValue() instanceof Map) {
                flattenInto(key, (Map<String, Object>) e.getValue(), out);
            } else {
                out.put(key, e.getValue());
            }
        }
    }
}
