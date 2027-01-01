#!/usr/bin/env python3
"""verify_round.py — 单轮真实证据校验：报告 + 日志 + RCON 三源交叉判定。

R9-1（SA-9.1）纯库槽位通过态：RECOGNIZED_ISOLATED 且诊断含 R8-1 语义分类标记
"library/container jar"（无 entrypoints 亦无 mixins 的库/容器 jar，如 qfapi 聚合
jar / fixture-sharedlib 场景位）→ 计 LOADED（verdict 列附 [LIBRARY:isolated-by-design]
单 token 标注），不再逐槽计 FAILED——真实 Fabric Loader 语义：纯库 jar 无初始化面，
识别并隔离即装载器正确终态。旧归档（无 R8-1 标记）保持 FAILED 判定不变（向后兼容）。

R7-8（SA-7.6）ABSENT×N 分级记账：absent 槽 = 报告缺该槽位（ABSENT_FROM_REPORT）
且无 "Loaded successfully" 日志回退证据（未回退为 LOADED）。单轮 absent 占比
≥50% → HARNESS-WIPEOUT：harness 级自灭，独立计数段（absent 槽 status=ABSENT，
不逐槽计 FAILED——避免自灭污染 per-slot FAILED 家族统计，R01 家族分布
OTHER×73 即此污染；summary.csv/逐槽行保留，标注 absent=true）；占比 <50% →
保持逐槽 FAILED 语义（真缺报告是个体问题）。占比判定用整数式 absent*2>=total
（等价 ≥50%，无浮点边界误差）。

R9-14（SA-9.11）HOST_HANG_ABORT 分级记账：master 的 no-done 段（server 未达
Done 整轮中止）落 host-hang.txt 分类标记（class=HOST_OOM_KILL_ABORT /
HOST_HANG_ABORT——R8-11 定案 R04 形态即 oom-killer SIGKILL，看门狗
NEXUS-RESOURCE-* 行 + 宿主 JVM 提前死亡为 OOM 证据；满 600s 进程仍活 = 真卡死）。
分级：整轮 no-done → 独立类别——未探到的槽 status=HOST_HANG（不逐槽 FAILED）；
探相已产出的证据仍入账（nexus-report.json 条目最权威；报告缺槽时回填解析
run.out/nexus-loader.log 的 "NEXUS-MOD <file> [...] -> <verdict> ::" 判定行；
"Loaded successfully" 日志回退照旧）。与 SA-7.6 的 HARNESS-WIPEOUT 分级同构
（宿主级整轮事件 ≠ 逐槽组件失败），且优先于 wipeout 判定（宿主死亡 ≠ harness
自灭——同轮不重复分级）。
"""
import csv
import json
import os
import re
import sys

# R2-11：特征日志字面量统一契约（scripts/gate_literals.sh 单一来源）
from gate_literals import (LOADED_SUCCESSFULLY_PREFIX, RCON_ECHO_PREFIX,
                           RESOURCE_DIAG, RESOURCE_WARN,
                           RCON_UNKNOWN_COMMAND, RCON_UNKNOWN_INCOMPLETE)

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))

# R7-8：自灭分级阈值（占比 ≥50% 升级 HARNESS-WIPEOUT；与 aggregate_v8.py 同步）
ABSENT_WIPEOUT_RATIO_NUM = 1   # absent*2 >= total ⇔ 占比 >= 1/2
ABSENT_WIPEOUT_RATIO_DEN = 2

# R9-14：no-done 轮分级标记（master_test_runner_v8.sh no-done 段落盘；
# 首行 class=HOST_OOM_KILL_ABORT / HOST_HANG_ABORT，次行 evidence=…）
HOST_HANG_MARKER = "host-hang.txt"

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

    # ---- R9-14：no-done 轮判定（host-hang.txt 标记）----
    hh_text = read(os.path.join(rdir, HOST_HANG_MARKER))
    host_hang = bool(hh_text.strip())
    hh_class = "HOST_HANG_ABORT"
    m = re.search(r"class=(\S+)", hh_text)
    if m:
        hh_class = m.group(1)
    if host_hang:
        # 探相 NEXUS-MOD 行回填：报告缺槽时，探测相已产出的判定行仍入账
        # （master no-done 段归档 run.out/nexus-loader.log）。split 式解析——
        # 括号段 targets=[1.20,1.21)] 等区间记法会破 \[[^\]]*\] 正则
        # （R04 实测 71 行中 9 行含此形态）；诊断串一并捕获（R8-15 autocontent
        # 版本门控依赖诊断文案）。报告条目仍最权威，仅补缺。
        for line in log_all.splitlines():
            if "NEXUS-MOD " not in line:
                continue
            seg = line.split("NEXUS-MOD ", 1)[1]
            fname = seg.split(" ", 1)[0]
            if fname in report_by_file or " -> " not in seg:
                continue
            rest = seg.split(" -> ", 1)[1]
            verdict = rest.split(" :: ", 1)[0].strip()
            diag = rest.split(" :: ", 1)[1] if " :: " in rest else ""
            if verdict:
                report_by_file[fname] = {"file": fname, "verdict": verdict,
                                         "diagnostic": diag.strip()}

    rows = []
    functional = loaded = failed = 0
    library = 0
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
        elif verdict == "RECOGNIZED_ISOLATED" and \
                "library/container jar" in str(art.get("diagnostic") or ""):
            # R9-1（R8-1 REQUESTS 1）：纯库/容器 jar——R8-1 语义分类标记在诊断中
            # （无 entrypoints 亦无 mixins）。隔离识别即正确终态（同 Fabric Loader
            # 语义：纯库 jar 供其他模组 classpath 消费，无自身初始化面）→ 计
            # LOADED 通过态（类比 R8-15 expected_skip），不再逐槽计 FAILED；
            # verdict 列附单 token 标注（RE_SLOT 契约：无空格，仅连字符/冒号）。
            verdict = verdict + "[LIBRARY:isolated-by-design]"
            status = "LOADED"
            library += 1
            loaded += 1
        else:
            status = "FAILED"
            failed += 1
        # R7-8：list 而非 tuple——分级后需改写 status（ABSENT 独立计数）
        rows.append([s["idx"], fname, s["loader"], s["mc"], verdict, s.get("cmd") or "",
                     "OK" if cmd_ok else "", status, (s["expect"] or "")[:60]])

    # ---- R9-14 HOST_HANG_ABORT 分级（先于 R7-8 判定：宿主死亡 ≠ harness 自灭，
    # 同轮不重复分级；无标记轮不受影响）----
    # 整轮 no-done（master 落 host-hang.txt）→ 未探到的槽 status=HOST_HANG
    # （独立类别，不逐槽 FAILED——宿主级整轮事件 ≠ 逐槽组件失败）；探相已入账的
    # F/L/X 槽保留原语义（报告条目 / NEXUS-MOD 回填 / Loaded 回退）。
    host_hang_rows = []
    host_hang_n = 0
    if host_hang:
        host_hang_rows = [r for r in rows
                          if r[4] == "ABSENT_FROM_REPORT" and r[7] == "FAILED"]
        host_hang_n = len(host_hang_rows)
        for r in host_hang_rows:
            r[7] = "HOST_HANG"
        failed -= host_hang_n

    # ---- R7-8 ABSENT×N 分级（host-hang 轮不触发：absent 候选已被 HOST_HANG 消纳）----
    # absent 槽（缺报告且无日志回退证据）单轮占比 ≥50% → HARNESS-WIPEOUT：
    # 升级为独立计数段（不逐槽计 FAILED）；<50% 保持逐槽 FAILED 语义。
    absent_rows = [] if host_hang else [
        r for r in rows if r[4] == "ABSENT_FROM_REPORT" and r[7] == "FAILED"]
    absent_n = len(absent_rows)
    wipeout = (not host_hang) and bool(rows) and \
        absent_n * ABSENT_WIPEOUT_RATIO_DEN >= \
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
    # R9-1：纯库槽位单列信息行（已计入上方 LOADED；非 RE_TALLY 契约面，仅 R02+
    # 新归档出现——旧归档诊断无 R8-1 标记，library=0 不输出，输出保持逐字节稳定）
    if library:
        lines.append("LIBRARY %d / %d total (%.1f%%) — isolated library/container "
                     "jar counted as LOADED (R9-1)" % (library, len(rows),
                                                       100.0 * library / len(rows)))
    # R9-14：host-hang 计数单列（X host_hang / N total；健康轮恒 0）
    hh_pct = (100.0 * host_hang_n / len(rows)) if rows else 0.0
    lines.append("HOST_HANG %d / %d total (%.1f%%)"
                 % (host_hang_n, len(rows), hh_pct))
    if host_hang:
        # 独立计数段 + 建议行（R9-14；证据=host-hang.txt 标记 + R8-11 看门狗行）
        if host_hang_n == len(rows):
            hh_mark = "全部 %d 槽 (1-%d)" % (host_hang_n, len(rows))
        elif host_hang_n == 0:
            hh_mark = "无（探相证据已全量入账：报告/NEXUS-MOD 回填/Loaded 回退）"
        else:
            hh_mark = ",".join(str(r[0]) for r in host_hang_rows)
        lines.append("HOST_HANG_ABORT: 宿主未达 Done 整轮中止（%s，host_hang "
                     "%d/%d = %.1f%%）— 独立计数（R9-14 分级记账，与 "
                     "HARNESS-WIPEOUT 同构）"
                     % (hh_class, host_hang_n, len(rows), hh_pct))
        lines.append("  host_hang=true 槽: %s" % hh_mark)
        lines.append("  （探相已入账 F/L/X 槽保留原语义；HOST_HANG 槽不计入 "
                     "per-slot FAILED 家族分布；整轮失败记账见 host-hang.txt）")
        hh_hints = []
        first = next((l.strip() for l in hh_text.splitlines()
                      if l.strip()), "")
        hh_hints.append("host-hang.txt 在场: %s" % first[:90])
        runout = read(os.path.join(rdir, "run.out"))
        res_hits = runout.count(RESOURCE_WARN) + runout.count(RESOURCE_DIAG)
        if res_hits:
            hh_hints.append("run.out 有看门狗 NEXUS-RESOURCE-* 行 ×%d（R8-11："
                            "内存压力在案 → OOM-kill 方向）" % res_hits)
        else:
            hh_hints.append("run.out 无 NEXUS-RESOURCE-* 行（看门狗未触发 → "
                            "真卡死/外部 kill 方向，对照 evidence=proc_alive）")
        lines.append("  SUGGEST: OOM vs 真卡死——看门狗 NEXUS-RESOURCE-* 行 + "
                     "evidence=proc_alive（1=满 600s 仍活=真卡死；0=提前死亡）")
        lines.append("  EVIDENCE: %s" % "；".join(hh_hints))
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
            # 组件统计自然去污染；<50% 轮保持 FAILED=个体问题语义）。
            # R9-14：no-done 轮未探槽 status=HOST_HANG（同构去污染；探相已入账
            # 槽照旧写 F/L/X——“探相 NEXUS-MOD 行仍入账”）
            w.writerow([round_no, r[0], r[1], r[2], r[3], r[4], r[5], r[6], r[7]])
    # R7-8：wipeout 轮 failed=0 也必须非零退出（harness 级 FATAL；exit 1 而非 ≥2
    # 使 master_test_runner_v8.sh 仍把 verify.txt tee 进主控日志供盯梢/聚合消费）。
    # R9-14：host-hang 轮同理非零退出（宿主级整轮中止，仍 exit 1 保证 tee）
    return 0 if (failed == 0 and not wipeout and not host_hang) else 1


if __name__ == "__main__":
    sys.exit(main(int(sys.argv[1])))
