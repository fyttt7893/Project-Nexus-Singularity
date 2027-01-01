#!/usr/bin/env python3
"""verify_round.py — 单轮真实证据校验：报告 + 日志 + RCON 三源交叉判定。

R7-8（SA-7.6）ABSENT×N 分级记账：absent 槽 = 报告缺该槽位（ABSENT_FROM_REPORT）
且无 "Loaded successfully" 日志回退证据（未回退为 LOADED）。单轮 absent 占比
≥50% → HARNESS-WIPEOUT：harness 级自灭，独立计数段（absent 槽 status=ABSENT，
不逐槽计 FAILED——避免自灭污染 per-slot FAILED 家族统计，R01 家族分布
OTHER×73 即此污染；summary.csv/逐槽行保留，标注 absent=true）；占比 <50% →
保持逐槽 FAILED 语义（真缺报告是个体问题）。占比判定用整数式 absent*2>=total
（等价 ≥50%，无浮点边界误差）。
"""
import csv
import json
import os
import re
import sys

# R2-11：特征日志字面量统一契约（scripts/gate_literals.sh 单一来源）
from gate_literals import (LOADED_SUCCESSFULLY_PREFIX, RCON_ECHO_PREFIX,
                           RCON_UNKNOWN_COMMAND, RCON_UNKNOWN_INCOMPLETE)

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))

# R7-8：自灭分级阈值（占比 ≥50% 升级 HARNESS-WIPEOUT；与 aggregate_v8.py 同步）
ABSENT_WIPEOUT_RATIO_NUM = 1   # absent*2 >= total ⇔ 占比 >= 1/2
ABSENT_WIPEOUT_RATIO_DEN = 2

# R8-15：fixture-autocontent 宿主版本门控（脚本侧，兼容 fixture jar 重建前的
# 存量轮次；probe 侧同门控见 fixtures/src/autocontent/.../ContentProbe.java）。
# cherry_log 为 1.19.4+ 原生内容，宿主旧于下限时（1.16.5/1.18.2）donor 注入面
# 不可用（BlockBehaviour$Properties factory unresolvable）——预期 SKIP 而非 FAILED。
AUTOCONTENT_FILE = "fixture-autocontent.jar"
AUTOCONTENT_FLOOR = (1, 19, 4)


def _release_tuple(v):
    """"1.16.5" -> (1,16,5)；快照/未知形态返回 None（不门控，按真实面计数）。"""
    m = re.match(r"^(\d+)\.(\d+)(?:\.(\d+))?$", (v or "").strip())
    if not m:
        return None
    return (int(m.group(1)), int(m.group(2)),
            int(m.group(3)) if m.group(3) else 0)


def _host_version(rdir):
    """读 results/round_N/host.txt 的 host= 字段（如 1.16.5 / 24w06a）。"""
    m = re.search(r"host=(\S+)", read(os.path.join(rdir, "host.txt")))
    return m.group(1) if m else ""


def read(path):
    try:
        with open(path, encoding="utf-8", errors="replace") as f:
            return f.read()
    except Exception:
        return ""


def main(round_no):
    rnd = "%02d" % round_no
    rdir = os.path.join(ROOT, "results", "round_%d" % round_no)
    slots_path = os.path.join(ROOT, "data", "round_v4_%s.json" % rnd)
    if not os.path.isfile(slots_path):
        slots_path = os.path.join(ROOT, "data", "round_v3_%s.json" % rnd)
    if not os.path.isfile(slots_path):
        print("FATAL: manifest missing for round %s" % rnd)
        return 2
    slots = json.load(open(slots_path))["slots"]
    report = {}
    rp = os.path.join(rdir, "nexus-report.json")
    if os.path.isfile(rp):
        try:
            report = json.load(open(rp))
        except Exception:
            report = {}
    report_by_file = {a.get("file"): a for a in report.get("artifacts", [])}
    host_ver = _host_version(rdir)

    log_all = ""
    for name in ("latest.log", "nexus-loader.log", "run.out"):
        log_all += read(os.path.join(rdir, name))
    log_all += read(os.path.join(rdir, "rcon.log"))

    rows = []
    functional = loaded = failed = 0
    # R7-8：absent 候选 = 缺报告且未被日志回退救回的槽（分类后再分级）
    for s in slots:
        fname = s["file"]
        art = report_by_file.get(fname, {})
        verdict = art.get("verdict", "ABSENT_FROM_REPORT")
        cmd_ok = False
        if s.get("cmd"):
            # RCON 分发证据（Round 2 修正：vanilla 未知命令在 RCON 响应中的
            # 真实文案是 "Unknown or incomplete command"，且响应为多行）：
            # ">>> cmd" 出现 + 响应无未知命令文案 + 响应非空。
            marker = RCON_ECHO_PREFIX + s["cmd"]
            pos = log_all.find(marker)
            if pos >= 0:
                seg = log_all[pos:pos + 1600]
                body = seg.split("\n", 1)[1].split("-" * 60)[0] if "\n" in seg else ""
                cmd_ok = (RCON_UNKNOWN_INCOMPLETE not in seg
                          and RCON_UNKNOWN_COMMAND not in seg
                          and len(body.strip()) > 0)
        loaded_ok = (LOADED_SUCCESSFULLY_PREFIX + fname) in log_all
        # R8-15：fixture-autocontent 宿主版本门控——宿主旧于内容下限且探针真实走了
        # autocontent 面（missing content / INJECT-FAILED 诊断在场）时按预期跳过记
        # LOADED（状态面与 probe 侧门控后 NEXUS_LOADED 一致），verdict 列附标注；
        # 宿主 ≥ 下限（1.19.4+，含快照）不门控，真实缺内容仍计 FAILED。
        expected_skip = False
        if fname == AUTOCONTENT_FILE:
            diag = str(art.get("diagnostic") or "")
            hv = _release_tuple(host_ver)
            expected_skip = (hv is not None and hv < AUTOCONTENT_FLOOR
                             and ("AUTO-CONTENT-INJECT-FAILED" in diag
                                  or "missing content" in diag))
            if expected_skip:
                # 单 token 标注（verify 表行 7 token 布局是 chaos_monitor.RE_SLOT
                # 契约——含空格会拆列掉槽，故仅用连字符/冒号）
                verdict = verdict + "[EXPECTED-SKIP:content-floor-1.19.4>host-" \
                    + host_ver + "]"
        # V9.5：收紧三处假通过——(1) NEXUS_LOADED 必须有 RCON 证据才是 FUNCTIONAL；
        # (2) “Loaded successfully” 日志不再掩盖 FAILED_DIAGNOSED 等崩溃判定（仅当
        # 报告缺失该槽位时才允许日志回退）；(3) drop-in 沙箱通过态保持。
        if verdict == "FUNCTIONAL_VERIFIED" or (verdict == "NEXUS_LOADED" and cmd_ok):
            status = "FUNCTIONAL"
            functional += 1
        elif verdict in ("NEXUS_LOADED", "HOST_DELEGATED"):
            status = "LOADED"
            loaded += 1
        elif expected_skip:
            # R8-15：预期跳过（宿主旧于内容下限）计入 LOADED（同 probe 侧 SKIP 语义）
            status = "LOADED"
            loaded += 1
        elif verdict == "ABSENT_FROM_REPORT" and loaded_ok:
            status = "LOADED"
            loaded += 1
        elif verdict == "RECOGNIZED_ISOLATED" and fname in (report.get("dropInSandboxed") or []):
            # V9.4：drop-in 舱成功重定向 vanilla 类是真实通过态（旧实现恒判 FAILED）
            status = "SANDBOXED"
            functional += 1
        else:
            status = "FAILED"
            failed += 1
        # R7-8：list 而非 tuple——分级后需改写 status（ABSENT 独立计数）
        rows.append([s["idx"], fname, s["loader"], s["mc"], verdict, s.get("cmd") or "",
                     "OK" if cmd_ok else "", status, (s["expect"] or "")[:60]])

    # ---- R7-8 ABSENT×N 分级 ----
    # absent 槽（缺报告且无日志回退证据）单轮占比 ≥50% → HARNESS-WIPEOUT：
    # 升级为独立计数段（不逐槽计 FAILED）；<50% 保持逐槽 FAILED 语义。
    absent_rows = [r for r in rows
                   if r[4] == "ABSENT_FROM_REPORT" and r[7] == "FAILED"]
    absent_n = len(absent_rows)
    wipeout = bool(rows) and absent_n * ABSENT_WIPEOUT_RATIO_DEN >= \
        len(rows) * ABSENT_WIPEOUT_RATIO_NUM
    if wipeout:
        for r in absent_rows:
            r[7] = "ABSENT"   # absent=true：独立计数，移出 per-slot FAILED 面
        failed -= absent_n

    lines = []
    lines.append("%-3s %-44s %-9s %-8s %-22s %-10s %s" %
                 ("#", "file", "loader", "mc", "report-verdict", "cmd", "status"))
    for r in rows:
        lines.append("%-3d %-44s %-9s %-8s %-22s %-10s %s" % (r[0], r[1], r[2], r[3], r[4], (r[5] + (":" + r[6] if r[5] else "")) or "-", r[7]))
    lines.append("")
    # 计数行格式保持不变（chaos_monitor.py RE_TALLY 兼容）；FAILED 已不含 wipeout absent 槽
    lines.append("FUNCTIONAL %d / LOADED %d / FAILED %d / TOTAL %d" % (functional, loaded, failed, len(rows)))
    # R7-8：absent 计数单列（X absent / N total）
    pct = (100.0 * absent_n / len(rows)) if rows else 0.0
    lines.append("ABSENT %d / %d total (%.1f%%)" % (absent_n, len(rows), pct))
    if wipeout:
        # 独立计数段 + 建议行（R7-8；R7-6 premain 可见化产物 nexus-boot-failed.txt）
        if absent_n == len(rows):
            mark = "全部 %d 槽 (1-%d)" % (absent_n, len(rows))
        else:
            mark = ",".join(str(r[0]) for r in absent_rows)
        lines.append("HARNESS-WIPEOUT: absent %d/%d = %.1f%% ≥ 50%% — harness 级自灭，"
                     "独立计数（R7-8 分级记账）" % (absent_n, len(rows), pct))
        lines.append("  absent=true 槽: %s" % mark)
        lines.append("  （不计入 per-slot FAILED 家族分布；逐槽行保留，status=ABSENT。"
                     "占比 <50% 时恢复逐槽 FAILED 语义）")
        boot_path = os.path.join(rdir, "nexus-boot-failed.txt")
        runout = read(os.path.join(rdir, "run.out"))
        hints = []
        if os.path.isfile(boot_path):
            first = next((l.strip() for l in read(boot_path).splitlines()
                          if l.strip()), "")
            hints.append("nexus-boot-failed.txt 在场: %s" % first[:90])
        else:
            hints.append("nexus-boot-failed.txt 缺失（R7-6 premain 可见化产物未生成/未归档）")
        pos = runout.find("premain failed")
        if pos >= 0:
            hints.append("run.out:%d 有 'premain failed' 行"
                         % (runout[:pos].count("\n") + 1))
        else:
            hints.append("run.out 无 'premain failed' 行（自灭根因不在 premain 兜底段）")
        lines.append("  SUGGEST: 查 nexus-boot-failed.txt 与 run.out 的 'premain failed' 行")
        lines.append("  EVIDENCE: %s" % "；".join(hints))
    summary = "\n".join(lines)
    print(summary)
    with open(os.path.join(rdir, "summary.txt"), "w") as f:
        f.write(summary + "\n")
    with open(os.path.join(ROOT, "results", "summary.csv"), "a", newline="") as f:
        w = csv.writer(f)
        for r in rows:
            # R7-8：wipeout 轮 absent 槽 status=ABSENT（下游按 FAILED 过滤的家族/
            # 组件统计自然去污染；<50% 轮保持 FAILED=个体问题语义）
            w.writerow([round_no, r[0], r[1], r[2], r[3], r[4], r[5], r[6], r[7]])
    # R7-8：wipeout 轮 failed=0 也必须非零退出（harness 级 FATAL；exit 1 而非 ≥2
    # 使 master_test_runner_v8.sh 仍把 verify.txt tee 进主控日志供盯梢/聚合消费）
    return 0 if (failed == 0 and not wipeout) else 1


if __name__ == "__main__":
    sys.exit(main(int(sys.argv[1])))
