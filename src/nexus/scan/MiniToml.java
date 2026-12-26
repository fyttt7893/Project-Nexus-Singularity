package nexus.scan;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * META-INF/mods.toml（Forge/NeoForge 1.13+）子集解析器。
 * 完整支持的形态（覆盖真实 mods.toml 中出现于本测试的字段）：
 *   根表标量: modLoader="javafml"、loaderVersion="[40,)"、license="..."
 *   数组表:   [[mods]] modId/version/displayName/...
 *             [[dependencies.<modId>]] modId="minecraft" versionRange="[1.20,1.21)"
 *   值类型:   "带引号字符串"（含 \" 转义）、true/false、整数
 *   注释:     # 到行尾（引号外）
 * 不支持：内联表/多行字符串——真实 mods.toml 的 mod 元数据段不使用它们。
 */
public final class MiniToml {

    /** 根表标量键值（modLoader、loaderVersion、license 等）。 */
    public final Map<String, String> root = new LinkedHashMap<>();
    /** 数组表：header 名 -> 该表每一次出现的键值列表（保持出现顺序）。 */
    public final Map<String, List<Map<String, String>>> arrayTables = new LinkedHashMap<>();

    private MiniToml() {
    }

    public static MiniToml parse(Reader reader) throws IOException {
        MiniToml t = new MiniToml();
        try (BufferedReader br = new BufferedReader(reader)) {
            String line;
            Map<String, String> current = null; // 当前数组表实例（null = 根表）
            while ((line = br.readLine()) != null) {
                String src = stripComment(line).trim();
                if (src.isEmpty()) {
                    continue;
                }
                if (src.startsWith("[[")) {
                    if (!src.endsWith("]]") || src.length() <= 4) {
                        throw new IOException("malformed array table header: " + line);
                    }
                    String header = src.substring(2, src.length() - 2).trim();
                    current = new LinkedHashMap<>();
                    t.arrayTables.computeIfAbsent(header, k -> new ArrayList<>()).add(current);
                } else if (src.startsWith("[")) {
                    if (!src.endsWith("]") || src.length() <= 2) {
                        throw new IOException("malformed table header: " + line);
                    }
                    current = new LinkedHashMap<>();
                    String header = src.substring(1, src.length() - 1).trim();
                    // 纯表也登记到 arrayTables（单实例），读取端兼容
                    t.arrayTables.computeIfAbsent(header, k -> new ArrayList<>()).add(current);
                } else {
                    int eq = src.indexOf('=');
                    if (eq <= 0) {
                        continue; // 无法解析的行（如续行垃圾）按宽容策略跳过
                    }
                    String key = src.substring(0, eq).trim();
                    String value = parseValue(src.substring(eq + 1).trim());
                    if (current != null) {
                        current.put(key, value);
                    } else {
                        t.root.put(key, value);
                    }
                }
            }
        }
        return t;
    }

    /** 去掉引号外的 # 注释。 */
    private static String stripComment(String line) {
        boolean inString = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '"' && (i == 0 || line.charAt(i - 1) != '\\')) {
                inString = !inString;
            } else if (c == '#' && !inString) {
                return line.substring(0, i);
            }
        }
        return line;
    }

    /** 值解析：字符串（含转义）/布尔/数字，其余原样返回（宽容）。 */
    private static String parseValue(String raw) {
        if (raw.startsWith("\"") && raw.endsWith("\"") && raw.length() >= 2) {
            return raw.substring(1, raw.length() - 1)
                    .replace("\\\"", "\"")
                    .replace("\\\\", "\\");
        }
        return raw;
    }

    /** 取指定数组表的第一个实例（不存在返回 null）。 */
    public Map<String, String> firstTable(String header) {
        List<Map<String, String>> tables = arrayTables.get(header);
        return tables == null || tables.isEmpty() ? null : tables.get(0);
    }

    /** 取指定数组表的全部实例。 */
    public List<Map<String, String>> tables(String header) {
        List<Map<String, String>> tables = arrayTables.get(header);
        return tables == null ? new ArrayList<>() : tables;
    }
}
