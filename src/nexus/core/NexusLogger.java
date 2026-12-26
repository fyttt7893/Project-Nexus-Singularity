package nexus.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * NexusLoader 日志器：双写 stdout（供宿主控制台/latest.log 捕获）+ nexus-loader.log（独立证据文件）。
 * 线程安全；保留内存快照供 Sentinel 注入验证与轮次报告读取。
 */
public final class NexusLogger {

    private static final Object LOCK = new Object();
    private static volatile Path logFile;
    private static final List<String> MEMORY = Collections.synchronizedList(new ArrayList<>());
    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSSXXX");

    private NexusLogger() {
    }

    /** 初始化日志文件位置（home/nexus-loader.log）。 */
    public static void init(Path home) {
        logFile = home.resolve("nexus-loader.log");
    }

    public static void info(String msg) {
        write("INFO", msg, null);
    }

    public static void warn(String msg) {
        write("WARN", msg, null);
    }

    public static void error(String msg, Throwable t) {
        write("ERROR", msg, t);
    }

    /** 关键结果行（供脚本化 grep：Loaded successfully / FAILED / ISOLATED）。 */
    public static void result(String msg) {
        write("RESULT", msg, null);
    }

    private static void write(String level, String msg, Throwable t) {
        StringBuilder sb = new StringBuilder(128);
        sb.append('[').append(OffsetDateTime.now().format(TS)).append("] [").append(level)
          .append("] [NexusLoader] ").append(msg);
        if (t != null) {
            sb.append(" :: ").append(t.getClass().getName()).append(": ").append(t.getMessage());
        }
        String line = sb.toString();
        MEMORY.add(line);
        synchronized (LOCK) {
            System.out.println(line);
            if (t != null) {
                for (StackTraceElement ste : t.getStackTrace()) {
                    String at = "    at " + ste;
                    MEMORY.add(at);
                    System.out.println(at);
                }
            }
            if (logFile != null) {
                try {
                    Files.write(logFile, (line + System.lineSeparator()).getBytes(StandardCharsets.UTF_8),
                            StandardOpenOption.CREATE, StandardOpenOption.APPEND);
                    if (t != null) {
                        StringBuilder tb = new StringBuilder();
                        for (StackTraceElement ste : t.getStackTrace()) {
                            tb.append("    at ").append(ste).append(System.lineSeparator());
                        }
                        Files.write(logFile, tb.toString().getBytes(StandardCharsets.UTF_8),
                                StandardOpenOption.CREATE, StandardOpenOption.APPEND);
                    }
                } catch (IOException ignored) {
                    // 日志落盘失败不影响加载流程
                }
            }
        }
    }

    /** 内存日志快照（Sentinel 验证 / 报告用）。 */
    public static List<String> tail() {
        synchronized (MEMORY) {
            return new ArrayList<>(MEMORY);
        }
    }

    /** 判断注入验证标记是否已出现（由 SentinelMixin 注入代码写入）。 */
    public static boolean containsMarker(String marker) {
        for (String line : tail()) {
            if (line.contains(marker)) {
                return true;
            }
        }
        return false;
    }
}
