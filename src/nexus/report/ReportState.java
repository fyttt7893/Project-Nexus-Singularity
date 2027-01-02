package nexus.report;

import java.io.IOException;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import nexus.core.CompatVerdict;
import nexus.core.ModArtifact;
import nexus.core.NexusLogger;

/**
 * SA-3.3：轮次报告判定账本——per-mod 判定逐舱即时持久化（ABSENT_FROM_REPORT 根治面）。
 *
 * <p>根因背景：旧实现把全部判定攒在 {@code runProbes} 的局部 List 里，直到整轮探测
 * 收尾才一次性写 {@code nexus-report.json}。任何一环出错——探测线程抛出、forge 批次
 * 等待 240s 宿主生命周期未果、harness 900s 窗口到期停止服务端、JVM 被 kill——磁盘上
 * 就没有报告（或只有 {@code Files.write} 留下的半截文件），harness 把全部槽位记为
 * ABSENT_FROM_REPORT，与服务端崩溃/自灭不可区分。</p>
 *
 * <p>账本语义：</p>
 * <ul>
 *   <li>{@link #expect}：分流完成后即登记全部待探工件（file/ecosystem/modId + 原因）；</li>
 *   <li>{@link #record}：判定一出即入账（成功 / 失败 / 超时 / 不可读 / 宿主委托全部
 *       三态必落盘），调用方随即 {@link #persist} 原子写盘；</li>
 *   <li>快照：{@code artifacts} 只含真实判定（harness 以 file 为键取 verdict，语义与
 *       旧报告完全一致）；尚未判定的工件进 {@code unprobedArtifacts}（带原因），报告
 *       顶层 {@code complete=false} + {@code probePhase} 自描述进度——对 harness 而言
 *       未探槽位仍是「报告无判定」（ABSENT_FROM_REPORT → HOST_HANG / HARNESS-WIPEOUT
 *       分级不受扰动），但报告本身如实说明「为什么没有判定」；</li>
 *   <li>{@link #finish}：终态（complete=true，补齐子系统维度）；{@link #abort}：探测环
 *       异常退出（已完成判定照常落盘，未探工件标注原因）；{@link #shutdownFlush}：JVM
 *       退出钩子（harness stop / 宿主退出）兜底落盘。</li>
 * </ul>
 *
 * <p>线程模型：探测线程（nexus-probes）与 JVM 退出钩子并发访问，全部状态在
 * {@code synchronized} 方法内变更与快照；快照为深一层的拷贝（条目 Map 复制），写盘
 * 期间持锁（毫秒级），不会与探测循环产生可观察的互锁。</p>
 */
public final class ReportState {

    /** 分流完成、探测尚未开始。 */
    public static final String PHASE_TRIAGE = "triage";
    /** 探测进行中（逐舱落盘）。 */
    public static final String PHASE_PROBING = "probing";
    /** 整轮探测正常收尾（complete=true）。 */
    public static final String PHASE_DONE = "done";
    /** 探测环异常退出（complete=false，probeError 置位）。 */
    public static final String PHASE_ABORTED = "aborted";
    /** JVM 退出钩子兜底落盘（complete=false）。 */
    public static final String PHASE_SHUTDOWN = "jvm-shutdown";

    /** 终态快照的子系统维度供给器（内核逐项容错后组装；抛出由本类兜底记账）。 */
    @FunctionalInterface
    public interface RichSections {
        Map<String, Object> load();
    }

    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSSXXX");

    private final Path out;
    private final Map<String, Object> staticHeader;
    /** file 名 → 真实判定条目（入账顺序）。 */
    private final Map<String, Map<String, Object>> verdicts = new LinkedHashMap<>();
    /** file 名 → 未探记录（file/ecosystem/modId/reason）。 */
    private final Map<String, Map<String, Object>> unprobed = new LinkedHashMap<>();
    private Map<String, Integer> nsmeFamilyCounts = new LinkedHashMap<>();
    private Map<String, Object> richSections = Collections.emptyMap();
    private String phase = PHASE_TRIAGE;
    private boolean complete;
    private String probeError;
    private long persistCount;
    private long persistFailures;

    /**
     * @param out          终态报告路径（nexus-report.json）
     * @param staticHeader 分流时已知的静态头（loader 版本 / 基准版本 / 宿主模式 / mixin
     *                     管线 / java 版本 / drop-in 清单）；每次快照原样并入
     */
    public ReportState(Path out, Map<String, Object> staticHeader) {
        this.out = out;
        this.staticHeader = staticHeader == null ? Collections.emptyMap() : staticHeader;
    }

    /** 分流后登记待探工件（已入账的同名工件不回退）。 */
    public synchronized void expect(ModArtifact a, String reason) {
        if (a == null || a.file == null) {
            return;
        }
        String key = a.file.getFileName().toString();
        if (verdicts.containsKey(key)) {
            return;
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("file", key);
        m.put("ecosystem", a.ecosystem == null ? null : a.ecosystem.modrinthId);
        m.put("modId", a.modId);
        m.put("reason", reason);
        unprobed.put(key, m);
    }

    /** 更新待探原因（如进入 forge 批次等待宿主生命周期）。 */
    public synchronized void expectReason(ModArtifact a, String reason) {
        if (a == null || a.file == null) {
            return;
        }
        Map<String, Object> m = unprobed.get(a.file.getFileName().toString());
        if (m != null) {
            m.put("reason", reason);
        }
    }

    /** 判定入账（三态必落盘的记账点；落盘由调用方随后 persist）。 */
    public synchronized void record(ModArtifact a, CompatVerdict verdict, String diagnostic) {
        if (a == null || verdict == null) {
            return;
        }
        Map<String, Object> m = new LinkedHashMap<>(a.toMap());
        m.put("verdict", verdict.label);
        m.put("diagnostic", diagnostic == null ? "" : diagnostic);
        m.put("quarantined", a.quarantineFile() != null);
        String key = String.valueOf(m.get("file"));
        verdicts.put(key, m);
        unprobed.remove(key);
    }

    /** R2-4 NSME/NSFE 亚族计数（summary 维度；探线程更新，快照时拷贝）。 */
    public synchronized void setNsmeFamilyCounts(Map<String, Integer> counts) {
        this.nsmeFamilyCounts = counts == null ? new LinkedHashMap<>() : counts;
    }

    /** 未探工件统一标注原因（探测环中止 / JVM 退出）。 */
    public synchronized void markUnprobed(String reason) {
        for (Map<String, Object> m : unprobed.values()) {
            m.put("reason", reason);
        }
    }

    /** 已入账判定数。 */
    public synchronized int judged() {
        return verdicts.size();
    }

    /** 账本登记的全部工件数（已判定 + 未探）。 */
    public synchronized int expected() {
        return verdicts.size() + unprobed.size();
    }

    public synchronized boolean isComplete() {
        return complete;
    }

    /** 当前阶段（PHASE_*）。 */
    public synchronized String phase() {
        return phase;
    }

    /** 累计落盘次数 / 失败次数（诊断用，一行文本）。 */
    public synchronized String persistStats() {
        return persistCount + " writes, " + persistFailures + " failed";
    }

    /**
     * summary 维度：与旧报告键集一致（total/hostDelegated/nexusLoaded/isolatedProbed/
     * recognizedIsolated/timeout/unreadable）+ 新增 unprobed（未探数）与 nsmeFamilyCounts。
     * 计数从账本条目的 verdict 标签推导——FUNCTIONAL_VERIFIED 计入 nexusLoaded，
     * FAILED_DIAGNOSED / ISOLATED_PROBED 计入 isolatedProbed（与旧 runProbes 计数口径一致）。
     */
    public synchronized Map<String, Object> summary() {
        int host = 0;
        int loaded = 0;
        int probed = 0;
        int recognized = 0;
        int timeout = 0;
        int unreadable = 0;
        for (Map<String, Object> e : verdicts.values()) {
            String v = String.valueOf(e.get("verdict"));
            if (CompatVerdict.HOST_DELEGATED.label.equals(v)) {
                host++;
            } else if (CompatVerdict.NEXUS_LOADED.label.equals(v)
                    || CompatVerdict.FUNCTIONAL_VERIFIED.label.equals(v)) {
                loaded++;
            } else if (CompatVerdict.FAILED_DIAGNOSED.label.equals(v)
                    || CompatVerdict.ISOLATED_PROBED.label.equals(v)) {
                probed++;
            } else if (CompatVerdict.RECOGNIZED_ISOLATED.label.equals(v)) {
                recognized++;
            } else if (CompatVerdict.TIMEOUT.label.equals(v)) {
                timeout++;
            } else if (CompatVerdict.UNREADABLE.label.equals(v)) {
                unreadable++;
            }
        }
        Map<String, Object> s = new LinkedHashMap<>();
        s.put("total", verdicts.size() + unprobed.size());
        s.put("hostDelegated", host);
        s.put("nexusLoaded", loaded);
        s.put("isolatedProbed", probed);
        s.put("recognizedIsolated", recognized);
        s.put("timeout", timeout);
        s.put("unreadable", unreadable);
        s.put("unprobed", unprobed.size());
        s.put("nsmeFamilyCounts", new LinkedHashMap<>(nsmeFamilyCounts));
        return s;
    }

    /** NEXUS-ROUND-SUMMARY 行的键值段（与旧格式逐字一致）。 */
    public synchronized String summaryLine() {
        Map<String, Object> s = summary();
        return "total=" + s.get("total")
                + " host=" + s.get("hostDelegated")
                + " loaded=" + s.get("nexusLoaded")
                + " probed=" + s.get("isolatedProbed")
                + " recognized=" + s.get("recognizedIsolated")
                + " timeout=" + s.get("timeout")
                + " unreadable=" + s.get("unreadable")
                + (nsmeFamilyCounts.isEmpty() ? "" : " nsmeFamilyCounts=" + nsmeFamilyCounts);
    }

    /** 快照（静态头 + 进度 + 子系统维度 + summary + artifacts + unprobedArtifacts）。 */
    public synchronized Map<String, Object> snapshot() {
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("generatedAt", OffsetDateTime.now().format(TS));
        root.putAll(staticHeader);
        root.put("complete", complete);
        root.put("probePhase", phase);
        if (probeError != null) {
            root.put("probeError", probeError);
        }
        root.putAll(richSections);
        root.put("summary", summary());
        root.put("artifacts", new ArrayList<>(verdicts.values()));
        root.put("unprobedArtifacts", new ArrayList<>(unprobed.values()));
        return root;
    }

    /** 原子落盘当前快照。 */
    public synchronized void persist(String newPhase, boolean completeNow, String error) throws IOException {
        this.phase = newPhase == null ? phase : newPhase;
        this.complete = completeNow;
        this.probeError = error;
        Map<String, Object> snap = snapshot();
        try {
            JsonReport.write(out, snap);
            persistCount++;
        } catch (IOException writeFailure) {
            persistFailures++;
            throw writeFailure;
        }
    }

    /** 探测循环内的逐舱落盘：失败只记日志，绝不击穿探测环（下一舱再试）。 */
    public void persistQuietly(String newPhase) {
        try {
            persist(newPhase, false, null);
        } catch (IOException e) {
            NexusLogger.warn("nexus-report.json incremental write failed (" + persistStats()
                    + "): " + e + " — verdicts stay in memory, next artifact retries");
        }
    }

    /** 终态：补齐子系统维度（供给器自身抛出亦不丢报告）并落盘 complete=true。 */
    public synchronized void finish(RichSections rich) throws IOException {
        Map<String, Object> loaded = new LinkedHashMap<>();
        if (rich != null) {
            try {
                Map<String, Object> supplied = rich.load();
                if (supplied != null) {
                    loaded.putAll(supplied);
                }
            } catch (Throwable sectionFailure) {
                loaded.put("sectionsError", sectionFailure.getClass().getName() + ": " + sectionFailure.getMessage());
            }
        }
        this.richSections = loaded;
        persist(PHASE_DONE, true, null);
    }

    /** 探测环异常退出：未探工件标注原因，已完成判定照常落盘（complete=false）。 */
    public synchronized void abort(Throwable cause) {
        String reason = "probe loop aborted before this artifact: "
                + (cause == null ? "unknown" : cause.getClass().getName() + ": " + cause.getMessage());
        markUnprobed(reason);
        try {
            persist(PHASE_ABORTED, false, reason);
        } catch (IOException e) {
            NexusLogger.error("nexus-report.json write failed on probe abort (" + judged()
                    + "/" + expected() + " judged, lost from disk)", e);
        }
    }

    /** JVM 退出钩子：探测未完成时兜底落盘（已完成则零操作）。 */
    public synchronized void shutdownFlush(String reason) {
        if (complete) {
            return;
        }
        markUnprobed(reason);
        try {
            persist(PHASE_SHUTDOWN, false, probeError);
        } catch (IOException e) {
            NexusLogger.warn("nexus-report.json shutdown flush failed: " + e);
        }
    }
}
