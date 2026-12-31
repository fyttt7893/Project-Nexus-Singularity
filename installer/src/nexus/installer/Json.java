package nexus.installer;

import java.io.IOException;
import java.io.Reader;
import java.io.StringReader;
import java.io.Writer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 最小 JSON 读写器（零依赖：安装器独立可用，无 gson）。
 *
 * - write: Map/List/String/Number/Boolean/null -> 紧凑/缩进两形态
 * - parse: 标准 JSON（对象/数组/字符串/数字/布尔/null），错误带定位
 */
public final class Json {

    private Json() {
    }

    // ==================== 写 ====================

    public static String write(Object value) {
        StringBuilder sb = new StringBuilder();
        writeValue(value, sb, 0);
        return sb.toString();
    }

    public static String writePretty(Object value) {
        StringBuilder sb = new StringBuilder();
        writeValue(value, sb, 0);
        return pretty(sb.toString());
    }

    private static void writeValue(Object v, StringBuilder sb, int depth) {
        if (v == null) {
            sb.append("null");
        } else if (v instanceof String) {
            writeString((String) v, sb);
        } else if (v instanceof Boolean) {
            sb.append(v.toString());
        } else if (v instanceof Number) {
            sb.append(v.toString());
        } else if (v instanceof Map) {
            sb.append('{');
            boolean first = true;
            for (Object e : ((Map<?, ?>) v).entrySet()) {
                if (!first) {
                    sb.append(',');
                }
                first = false;
                Map.Entry<?, ?> en = (Map.Entry<?, ?>) e;
                writeString(String.valueOf(en.getKey()), sb);
                sb.append(':');
                writeValue(en.getValue(), sb, depth + 1);
            }
            sb.append('}');
        } else if (v instanceof List) {
            sb.append('[');
            boolean first = true;
            for (Object item : (List<?>) v) {
                if (!first) {
                    sb.append(',');
                }
                first = false;
                writeValue(item, sb, depth + 1);
            }
            sb.append(']');
        } else {
            writeString(String.valueOf(v), sb);
        }
    }

    private static void writeString(String s, StringBuilder sb) {
        sb.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                case '\b': sb.append("\\b"); break;
                case '\f': sb.append("\\f"); break;
                default:
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
                    break;
            }
        }
        sb.append('"');
    }

    /** 紧凑串 -> 带缩进（括号/逗号换行）。 */
    public static String pretty(String compact) {
        StringBuilder out = new StringBuilder(compact.length() * 2);
        String indentUnit = "  ";
        int depth = 0;
        boolean inString = false;
        for (int i = 0; i < compact.length(); i++) {
            char c = compact.charAt(i);
            if (inString) {
                out.append(c);
                if (c == '\\' && i + 1 < compact.length()) {
                    out.append(compact.charAt(++i));
                } else if (c == '"') {
                    inString = false;
                }
                continue;
            }
            switch (c) {
                case '"':
                    inString = true;
                    out.append(c);
                    break;
                case '{':
                case '[':
                    out.append(c);
                    // 空对象/数组不换行
                    int next = i + 1;
                    while (next < compact.length()
                            && Character.isWhitespace(compact.charAt(next))) {
                        next++;
                    }
                    if (next < compact.length()
                            && (compact.charAt(next) == '}' || compact.charAt(next) == ']')) {
                        // 留给闭合分支处理
                    } else {
                        depth++;
                        out.append('\n').append(indentUnit.repeat(depth));
                    }
                    break;
                case '}':
                case ']':
                    if (depth > 0) {
                        depth--;
                        out.append('\n').append(indentUnit.repeat(depth));
                    }
                    out.append(c);
                    break;
                case ',':
                    out.append(c);
                    out.append('\n').append(indentUnit.repeat(depth));
                    break;
                case ':':
                    out.append(c).append(' ');
                    break;
                default:
                    if (!Character.isWhitespace(c)) {
                        out.append(c);
                    }
                    break;
            }
        }
        return out.toString();
    }

    // ==================== 读 ====================

    /** 解析结果：Map<String,Object> / List<Object> / String / Double / Boolean / null。 */
    public static Object parse(String text) throws IOException {
        P p = new P(text);
        p.skipWs();
        Object v = p.value();
        p.skipWs();
        if (p.pos < p.s.length()) {
            throw p.err("尾部多余字符");
        }
        return v;
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> parseObject(String text) throws IOException {
        Object v = parse(text);
        if (v instanceof Map) {
            return (Map<String, Object>) v;
        }
        throw new IOException("JSON 顶层不是对象: " + v.getClass());
    }

    private static final class P {
        final String s;
        int pos = 0;

        P(String s) {
            this.s = s;
        }

        IOException err(String why) {
            return new IOException("JSON 解析错误@" + pos + " " + why + ": "
                    + s.substring(Math.max(0, pos - 24), Math.min(s.length(), pos + 24)));
        }

        void skipWs() {
            while (pos < s.length() && Character.isWhitespace(s.charAt(pos))) {
                pos++;
            }
        }

        Object value() throws IOException {
            if (pos >= s.length()) {
                throw err("意外结束");
            }
            char c = s.charAt(pos);
            switch (c) {
                case '{': return object();
                case '[': return array();
                case '"': return string();
                case 't':
                    expect("true");
                    return Boolean.TRUE;
                case 'f':
                    expect("false");
                    return Boolean.FALSE;
                case 'n':
                    expect("null");
                    return null;
                default:
                    return number();
            }
        }

        void expect(String word) throws IOException {
            if (!s.startsWith(word, pos)) {
                throw err("期望 " + word);
            }
            pos += word.length();
        }

        Map<String, Object> object() throws IOException {
            Map<String, Object> out = new LinkedHashMap<>();
            pos++; // {
            skipWs();
            if (pos < s.length() && s.charAt(pos) == '}') {
                pos++;
                return out;
            }
            while (true) {
                skipWs();
                if (pos >= s.length() || s.charAt(pos) != '"') {
                    throw err("期望对象键");
                }
                String key = string();
                skipWs();
                if (pos >= s.length() || s.charAt(pos) != ':') {
                    throw err("期望 ':'");
                }
                pos++;
                skipWs();
                out.put(key, value());
                skipWs();
                if (pos >= s.length()) {
                    throw err("对象未闭合");
                }
                char d = s.charAt(pos++);
                if (d == '}') {
                    return out;
                }
                if (d != ',') {
                    throw err("期望 ',' 或 '}'");
                }
            }
        }

        List<Object> array() throws IOException {
            List<Object> out = new ArrayList<>();
            pos++; // [
            skipWs();
            if (pos < s.length() && s.charAt(pos) == ']') {
                pos++;
                return out;
            }
            while (true) {
                skipWs();
                out.add(value());
                skipWs();
                if (pos >= s.length()) {
                    throw err("数组未闭合");
                }
                char d = s.charAt(pos++);
                if (d == ']') {
                    return out;
                }
                if (d != ',') {
                    throw err("期望 ',' 或 ']'");
                }
            }
        }

        String string() throws IOException {
            pos++; // "
            StringBuilder sb = new StringBuilder();
            while (pos < s.length()) {
                char c = s.charAt(pos++);
                if (c == '"') {
                    return sb.toString();
                }
                if (c == '\\') {
                    if (pos >= s.length()) {
                        throw err("转义未闭合");
                    }
                    char e = s.charAt(pos++);
                    switch (e) {
                        case '"': sb.append('"'); break;
                        case '\\': sb.append('\\'); break;
                        case '/': sb.append('/'); break;
                        case 'n': sb.append('\n'); break;
                        case 'r': sb.append('\r'); break;
                        case 't': sb.append('\t'); break;
                        case 'b': sb.append('\b'); break;
                        case 'f': sb.append('\f'); break;
                        case 'u':
                            if (pos + 4 > s.length()) {
                                throw err("\\uXXXX 不完整");
                            }
                            sb.append((char) Integer.parseInt(s.substring(pos, pos + 4), 16));
                            pos += 4;
                            break;
                        default:
                            throw err("非法转义 \\" + e);
                    }
                } else {
                    sb.append(c);
                }
            }
            throw err("字符串未闭合");
        }

        Object number() throws IOException {
            int start = pos;
            if (pos < s.length() && (s.charAt(pos) == '-' || s.charAt(pos) == '+')) {
                pos++;
            }
            boolean fp = false;
            while (pos < s.length()) {
                char c = s.charAt(pos);
                if (c >= '0' && c <= '9') {
                    pos++;
                } else if (c == '.' || c == 'e' || c == 'E' || c == '+' || c == '-') {
                    if (c == '.' || c == 'e' || c == 'E') {
                        fp = true;
                    }
                    pos++;
                } else {
                    break;
                }
            }
            if (pos == start) {
                throw err("期望值");
            }
            String raw = s.substring(start, pos);
            if (fp) {
                return Double.parseDouble(raw);
            }
            long l = Long.parseLong(raw);
            if (l >= Integer.MIN_VALUE && l <= Integer.MAX_VALUE) {
                return (int) l;
            }
            return l;
        }
    }

    /** 便捷：Map 构造。 */
    public static Map<String, Object> obj(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            m.put(String.valueOf(kv[i]), kv[i + 1]);
        }
        return m;
    }

    /** 便捷：List 构造。 */
    public static List<Object> arr(Object... items) {
        List<Object> l = new ArrayList<>();
        for (Object o : items) {
            l.add(o);
        }
        return l;
    }

    /** 便捷：读字符串属性（容错）。 */
    public static String str(Map<String, Object> m, String key) {
        Object v = m.get(key);
        return v == null ? null : String.valueOf(v);
    }
}
