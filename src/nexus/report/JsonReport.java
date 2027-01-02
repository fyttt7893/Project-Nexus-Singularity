package nexus.report;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.Map;

import com.google.gson.GsonBuilder;

/**
 * 轮次报告输出器（gson 结构化 JSON，真实落盘；SA-3.3 原子写协议）。
 *
 * <p>写入协议：同目录临时文件 {@code <name>.tmp}（CREATE/TRUNCATE）→ FileChannel
 * {@code force(true)}（字节真正落盘）→ {@code ATOMIC_MOVE + REPLACE_EXISTING} 替换终态
 * 文件；文件系统不支持原子移动时退化为同目录普通 move（仍是 rename，不是截断写）。</p>
 *
 * <p>根因背景（SA-3.3）：旧实现 {@code Files.write} 直接覆盖终态路径——读者在写入
 * 中途读到半截 JSON，或 JVM 在写入中途被 harness 终止（900s 探测窗口到期 SIGTERM /
 * 60s 后 SIGKILL）留下截断文件，harness 的 {@code load_json} 解析失败即整轮
 * ABSENT_FROM_REPORT。原子替换后读者只会看到「上一份完整快照」或「本份完整快照」。</p>
 *
 * <p>同目录临时文件是 ATOMIC_MOVE 的前提（跨文件系统 rename 非原子）；临时文件名
 * 固定（{@code .tmp} 后缀，harness 的 *.json 收集不会命中），每次写入覆盖，JVM 在
 * rename 前死亡也至多残留一份临时文件而不污染终态路径。</p>
 */
public final class JsonReport {

    /** 临时文件后缀（与终态文件同目录；固定名，反复写入覆盖）。 */
    static final String TEMP_SUFFIX = ".tmp";

    private JsonReport() {
    }

    /**
     * 序列化 + 原子落盘。
     *
     * @param out  终态路径（父目录不存在时创建）
     * @param root 报告根（gson 可序列化的 Map 结构）
     * @throws IOException 临时文件写入或替换失败（终态文件保持上一份完整快照）
     */
    public static void write(Path out, Map<String, Object> root) throws IOException {
        String json = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create().toJson(root);
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        Path target = out.toAbsolutePath();
        Path parent = target.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Path tmp = target.resolveSibling(target.getFileName().toString() + TEMP_SUFFIX);
        try {
            try (FileChannel ch = FileChannel.open(tmp, StandardOpenOption.CREATE,
                    StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING)) {
                ByteBuffer buf = ByteBuffer.wrap(bytes);
                while (buf.hasRemaining()) {
                    ch.write(buf);
                }
                ch.force(true);
            }
            try {
                Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE,
                        StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException nonAtomic) {
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException writeFailure) {
            // 写入/替换失败：清理半截临时文件，终态文件保持旧快照，异常交给调用方记账
            try {
                Files.deleteIfExists(tmp);
            } catch (IOException cleanupFailure) {
                // 清理失败不掩盖原始写入异常
            }
            throw writeFailure;
        }
    }
}
