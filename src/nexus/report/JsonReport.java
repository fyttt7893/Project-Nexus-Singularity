package nexus.report;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import com.google.gson.GsonBuilder;

/** 轮次报告输出器（gson 结构化 JSON，真实落盘）。 */
public final class JsonReport {

    private JsonReport() {
    }

    public static void write(Path out, Map<String, Object> root) throws IOException {
        String json = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create().toJson(root);
        Files.write(out, json.getBytes(StandardCharsets.UTF_8));
    }
}
