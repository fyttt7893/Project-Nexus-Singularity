#!/usr/bin/env python3
"""verify_round.py — 单轮真实证据校验：报告 + 日志 + RCON 三源交叉判定。

R4-9（SA-4.9）FUNCTIONAL_VERIFIED 行为级收紧——报告标签不再直接兑换 FUNCTIONAL：
旧实现 `verdict == "FUNCTIONAL_VERIFIED"` 即计 FUNCTIONAL（仅凭标签）；而 probe 侧
Bukkit 路径的 FUNCTIONAL_VERIFIED 触发条件只是「onEnable 执行 + plugin.yml 命令注册进
宿主 Brigadier」（NexusKernel.java:430-433，诊断原文自带 "round harness dispatches them
by console"——分发是留给 harness 的，探测相并未执行任何命令）。即报告标签本身是
「加载成功 + 命令注册」证据，不是行为证据。实测反例（results/round_16/rcon.log）：
  ">>> chunky"       -> "I'm sorry, but you do not have permission to perform this command."
  ">>> luckperms"    -> "(empty response)"（rcon_client.py 空响应占位，非服务端输出）
旧 cmd_ok 仅排除 "Unknown command"/"Unknown or incomplete" 两种文案 → 两者均判
chunky:OK / luckperms:OK → FUNCTIONAL（假通过：插件 executor 根本未运行）。

新判定（FUNCTIONAL 必须至少一项行为级证据，否则降级）：
  (a) RCON 分发证据：'>>> <cmd>\\n' 回显在场 且 响应体非空 且 不含否定文案
      （Unknown command / Unknown or incomplete / "(empty response)" /
       vanilla 权限拒绝 / Brigadier 语法错误 / executor 异常包装）；
  (b) 事件总线真实触发：Forge 批次诊断 "lifecycle handlers real-executed Nx"（N>0，
      NexusKernel.java:566 handlersExecutedBy(modId)）且日志有 "posted -> N handlers
      invoked (real dispatch)"（N>0，EventBus.post 产出）交叉印证；或 verifier 行为探针
      诊断 "translation verified" + "[ OK]"（NexusKernel.java:459，跨版本 getMaterial()
      真实调用逐项断言）；
  (c) 可验证数据文件：<server_root>/plugins/<pluginId>/ 下存在运行期写出（mtime ≥
      启动锚点）、非空、非 .jar 的文件（pluginId 取 loader SCAN 行 id=）。启动锚点 =
      eula.txt/.pid/server.properties/host.txt 最早 mtime（harness 启动前落盘，时区无关）；
      预置文件（锚点前 mtime）与 0 字节文件均不计。
  三者皆无 → 报告 FUNCTIONAL_VERIFIED 降级 LOADED（有 "Loaded successfully"/非空诊断
  的加载证据）或 FAILED（连加载证据都没有——纯标签），verdict 列附单 token 标注
  [NO-BEHAVIOR]；通过行附 [EVIDENCE:rcon|event|data]（RE_SLOT 7 token 契约：无空格）。
  Bukkit 系 probe 路径不产出任何 (b) 标记（@EventHandler registered 是注册非触发），
  故 Bukkit 插件 FUNCTIONAL 只能经 (a) 或 (c) 成立——dual_end 1.21.1 实测：runner
  从未调用 rcon_client.py（无 ">>> " 回显），CoreProtect plugins 目录为空 → 降级 LOADED；
  Chunky（config.yml 写出 + BehaviorProbe #save 行）/ LuckPerms（H2 库 + contexts.json）
  经 (c) 保持 FUNCTIONAL。

R6-14（SA-6.14）(a) 类旁证通道 kernel-dispatch：RCON 响应为空/缺失（EMPTY/NONE）时，
  日志有内核分发行 "BukkitKernel dispatch: '<cmd>' -> <Plugin>.onCommand = true"
  （BukkitKernel.java:921，label 引号内精确匹配候选命令名）→ 记 [EVIDENCE:dispatch]
  计 FUNCTIONAL。动机（SA-5.12，round_16 实证）：LuckPerms 经 adventure Component 输出，
  不走 sendMessage(String) 桥，RCON 响应面为 "(empty response)" 但内核日志证明命令
  真实到达插件 executor——响应面没捕获 ≠ 命令未执行。严格条件：仅 "= true" 计数，
  false/异常（无 dispatch 行）不计；命令名精确匹配（'co' 不命中 'core'）；且仅当
  该命令的 RCON 响应为空/缺失时启用——显式否定文案（DENIED/UNKNOWN/SYNTAX/ERROR）
  有否决权：Bukkit Command.execute 在 testPermission 失败路径同样返回 true（executor
  未运行；round_16 chunky/serverredirect 响应 DENIED 而 dispatch=true 即此形态），
  否定文案在场说明到达的不是插件 executor。dual_end 1.21.1（runner 未调用 RCON、无
  dispatch 行）不受影响；round_16 只读复跑 LuckPerms ×3 LOADED → FUNCTIONAL[dispatch]。

模式（新增，原有 `python3 verify_round.py <round_no>` 轮目录模式行为/输出契约不变）：
  --dir <stage_dir>   只读模式：对任意证据目录（如 results/dual_end/work/1.21.1，
                      nexus-report.json + server/run.out + server/plugins/）跑同一套
                      判定；槽位取报告 artifacts（缺槽按 NEXUS-MOD 行回填），命令候选取
                      诊断 "commands [/a,b]"；不写 summary.txt / results/summary.csv。
  --selftest          反例自检（临时目录合成证据，7 组 21 例）：假 FUNCTIONAL 必须被拒；
                      R6-14 dispatch 旁证 true/false/缺失/命令名不匹配/否定文案否决。
  LOCAL 字面量（rcon_client 空响应占位 / vanilla 否定文案 / probe 行为标记）暂定义于
  本模块（SA-4.9 文件权限仅 verify_round.py），REQUEST 升格 gate_literals.sh。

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

# ---- R4-9（SA-4.9）行为级证据字面量（LOCAL；REQUEST 升格 gate_literals.sh）----
# (a) RCON 否定响应文案：(契约两条) + rcon_client.py 空响应占位（rcon_client.py:63
#     print("(empty response)")，非服务端输出）+ vanilla 权限拒绝（Brigadier 权限谓词
#     false：executor 未执行；round_16 rcon.log 实证）+ Brigadier 语法错误（未达可执行
#     节点）+ executor 异常包装（Bukkit 标准文案 / vanilla 包装）。code 为 RE_SLOT 单 token。
RCON_NEGATIVE_BODIES = (
    (RCON_UNKNOWN_INCOMPLETE, "UNKNOWN"),
    (RCON_UNKNOWN_COMMAND, "UNKNOWN"),
    ("(empty response)", "EMPTY"),
    ("you do not have permission to perform this command", "DENIED"),
    ("Incorrect argument for command", "SYNTAX"),
    ("An internal error occurred whilst executing this command", "ERROR"),
    ("An unexpected error occurred", "ERROR"),
)
# (b) probe 侧行为标记：Forge 批次收尾（NexusKernel.java:566）"lifecycle handlers
#     real-executed <N>x on host events"；EventBus.post（net/neoforged/bus/api/EventBus.java
#     :41 与 forge 同文）" posted -> <N> handlers invoked (real dispatch)"；verifier
#     （NexusKernel.java:459）"cross-version getMaterial() translation verified" + 逐项 "[ OK]"。
EVENT_EXEC_RE = re.compile(re.escape("lifecycle handlers real-executed") + r" (\d+)x")
EVENT_POST_RE = re.compile(r" posted -> (\d+) handlers invoked \(real dispatch\)")
VERIFY_DIAG_MARK = "translation verified"
# (c) 数据文件：Bukkit 配置写出探针行（BehaviorProbe: org.bukkit.configuration.file.
#     YamlConfiguration#save :: save(<path>)）；.jar 为依赖下载非数据文件，不计。
DATA_WRITE_PROBE_RE = r"BehaviorProbe: [^\n]*#save :: save\([^\n]*"
DATA_EXTS_EXCLUDED = (".jar",)
# R6-14（SA-6.14）(a) 类旁证：内核分发行（src/nexus/bukkit/BukkitKernel.java:921
#     NexusLogger.info("BukkitKernel dispatch: '" + label + "' -> " + plugin + ".onCommand = " + result)）。
#     result = PluginCommand.execute(...) 返回值——Bukkit 语义下 testPermission 失败路径
#     亦返回 true（executor 未运行），故仅在 RCON 响应为空/缺失（无任何服务端文案）时
#     作为旁证；显式否定文案在场即否决（见 _dispatch_evidence）。行格式：前缀 + '<label>'
#     + "' -> " + <Plugin>.onCommand = true；label 引号内 re.escape 精确匹配。
RCON_DISPATCH_PREFIX = "BukkitKernel dispatch: '"
RCON_DISPATCH_TRUE_RE = r"' -> [^\n]+?\.onCommand = true(?=\s|$)"
# 旁证启用条件：该命令 RCON 响应分类为空（EMPTY：空体/"(empty response)" 占位）或
# 回显缺失（NONE：runner 未发/未落盘）——即响应面没有提供任何可用信息。
DISPATCH_TRIGGER_CODES = ("EMPTY", "NONE")
# 启动锚点文件（harness 启动前落盘；取最早者，时区无关）
ANCHOR_FILES = ("eula.txt", ".pid", "server.properties", "host.txt")
# 探测段告警（非门控，仅可见化）：java.util.logging "SEVERE" / log4j "[ERROR]"
WARN_LINE_MARKS = ("SEVERE", "[ERROR]")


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


# ---------------------------------------------------------------- R4-9 行为证据
def _rcon_code(text):
    """RCON 响应体分类：OK / UNKNOWN / EMPTY / DENIED / SYNTAX / ERROR（单 token）。"""
    if not text:
        return "EMPTY"
    for lit, code in RCON_NEGATIVE_BODIES:
        if lit in text:
            return code
    return "OK"


def _rcon_cmd_code(log_all, cmd):
    """单命令 RCON 响应体分类（_rcon_code 词汇）；回显行缺失返回 None。

    回显行精确匹配 '>>> <cmd>\\n'（旧实现 find('>>> chunky') 会前缀命中
    '>>> chunky radius' 等更长命令）；响应体 = 回显行之后至 60 个 '-' 分隔线；
    否定文案只查响应体（旧实现查 1600 字符窗口——会把下一条命令的 Unknown 文案
    误算到本条，只会造成假阴性；现改为精确体）。
    """
    marker = RCON_ECHO_PREFIX + cmd + "\n"
    pos = log_all.find(marker)
    if pos < 0:
        return None
    seg = log_all[pos + len(marker):pos + len(marker) + 4000]
    body = seg.split("-" * 60, 1)[0]
    return _rcon_code(body.strip())


def _rcon_evidence(log_all, cmds):
    """(a) RCON 分发证据。返回 (ok, cmd, code)。多条候选命令任一 OK 即通过。"""
    first_code = ""
    for i, cmd in enumerate(cmds):
        code = _rcon_cmd_code(log_all, cmd)
        if code is None:
            continue
        if code == "OK":
            return True, cmd, "OK"
        if i == 0 or not first_code:
            first_code = code
    return False, (cmds[0] if cmds else ""), (first_code if first_code else "NONE")


def _dispatch_evidence(log_all, cmds):
    """R6-14：(a) 类旁证——内核 dispatch 行。返回 'dispatch' 或 ''。

    仅对 RCON 响应为空/缺失（DISPATCH_TRIGGER_CODES）的候选命令启用：显式文案
    （含否定文案 DENIED/UNKNOWN/SYNTAX/ERROR）在场即否决——Bukkit Command.execute
    在 testPermission 失败路径同样返回 true（executor 未运行），否定文案证明到达
    的不是插件 executor。严格匹配："BukkitKernel dispatch: '<cmd>' -> <Plugin>.onCommand
    = true"——命令名引号内 re.escape 精确相等（'co' 不命中 'core'，'chunky' 不命中
    'chunky version'）；仅 "= true" 计数，"= false"/异常（无分发行）不计。
    """
    for cmd in cmds:
        if _rcon_cmd_code(log_all, cmd) not in DISPATCH_TRIGGER_CODES:
            continue
        if re.search(re.escape(RCON_DISPATCH_PREFIX + cmd) + RCON_DISPATCH_TRUE_RE,
                     log_all):
            return "dispatch"
    return ""


def _event_evidence(diag, log_all):
    """(b) 事件总线真实触发（probe 诊断 × 日志双源）。返回标记串或 ''。"""
    m = EVENT_EXEC_RE.search(diag)
    if m and int(m.group(1)) > 0:
        for n in EVENT_POST_RE.findall(log_all):
            if int(n) > 0:
                return "event"
    if VERIFY_DIAG_MARK in diag and "[ OK]" in diag:
        return "event"
    return ""


def _plugin_id(fname, log_all):
    """loader SCAN 行 'SCAN <file>: eco=bukkit id=<id> ...' 的 id=（probe 侧真实识别）。"""
    m = re.search(re.escape("SCAN " + fname + ":") + r"[^\n]*?[ \t]id=(\S+)", log_all)
    return m.group(1) if m else None


def _launch_anchor(roots):
    """启动锚点（epoch 秒）：roots 下 ANCHOR_FILES 最早 mtime；无文件返回 None。"""
    cands = []
    for r in roots:
        if not r:
            continue
        for name in ANCHOR_FILES:
            p = os.path.join(r, name)
            try:
                if os.path.isfile(p):
                    cands.append(os.path.getmtime(p))
            except OSError:
                pass
    return min(cands) if cands else None


def _data_evidence(server_root, plugin_id, anchor, log_all):
    """(c) 可验证数据文件。返回 (path 或 None, write_probe: bool)。

    候选 = <server_root>/plugins/<pluginId>/ 递归下 非空、非 .jar、mtime ≥ 锚点(-1s)
    的文件（运行期写出——harness 预置文件 mtime 早于 JVM 启动，不计；0 字节不计）。
    write_probe = 日志有该目录路径的 YamlConfiguration#save 探针行（加强旁证，
    非必需：H2/NIO 写出不经该 API）。
    """
    if not server_root or not plugin_id:
        return None, False
    pdir = os.path.join(server_root, "plugins", plugin_id)
    if not os.path.isdir(pdir):
        return None, False
    probe_re = re.compile(DATA_WRITE_PROBE_RE + re.escape("plugins/" + plugin_id + "/"))
    write_probe = bool(probe_re.search(log_all))
    best, best_mtime = None, -1.0
    for root, _dirs, files in os.walk(pdir):
        for f in files:
            if f.endswith(DATA_EXTS_EXCLUDED):
                continue
            p = os.path.join(root, f)
            try:
                st = os.stat(p)
            except OSError:
                continue
            if st.st_size <= 0:
                continue
            if anchor is not None and st.st_mtime < anchor - 1.0:
                continue
            if st.st_mtime > best_mtime:
                best, best_mtime = p, st.st_mtime
    return best, write_probe


def _warn_count(log_all, fname):
    """探测段内 SEVERE/[ERROR] 行数（非门控，可见化）。

    段起点 = "TranslationSession ... attached to <file>"（probe 舱加载起点；缺则回退
    SCAN 行）；段终点 = 下一个 "attached to "（下一舱起点）与 "NEXUS-MOD <file> " 判定行
    中先到者——Forge 批次判定行集中在日志尾部（NexusKernel 批次收尾），仅用判定行
    做终点会把后续 Bukkit 舱的 SEVERE 误并入。
    """
    start = log_all.find("attached to " + fname)
    if start < 0:
        start = log_all.find("SCAN " + fname + ":")
    if start < 0:
        start = 0
    ends = []
    nxt = log_all.find("attached to ", start + len("attached to " + fname))
    if nxt >= 0:
        ends.append(nxt)
    verdict_pos = log_all.find("NEXUS-MOD " + fname + " ", start)
    if verdict_pos >= 0:
        ends.append(verdict_pos)
    end = min(ends) if ends else len(log_all)
    return sum(1 for line in log_all[start:end].splitlines()
               if any(mark in line for mark in WARN_LINE_MARKS))


def _behavior_evidence(fname, diag, cmds, log_all, server_root, anchor):
    """FUNCTIONAL 行为级证据 (a)/(a' dispatch)/(b)/(c) 任一。返回 (evid_kind, rcon_ok, rcon_code, data_file, write_probe)。"""
    rcon_ok, _cmd, rcon_code = _rcon_evidence(log_all, cmds)
    if rcon_ok:
        return "rcon", True, "OK", None, False
    # R6-14：(a) 旁证——RCON 响应空/缺失时内核 dispatch 行（命令精确匹配 + true）
    if _dispatch_evidence(log_all, cmds):
        return "dispatch", False, rcon_code, None, False
    ev = _event_evidence(diag, log_all)
    if ev:
        return ev, False, rcon_code, None, False
    dfile, wprobe = _data_evidence(server_root, _plugin_id(fname, log_all), anchor, log_all)
    if dfile:
        return "data", False, rcon_code, dfile, wprobe
    return "", False, rcon_code, None, False


def _cmds_from_diag(diag):
    """诊断 'commands [/a,b,c] registered' -> ['a','b','c']（--dir 模式命令候选）。"""
    m = re.search(r"commands \[/([^\]]*)\]", diag or "")
    if not m:
        return []
    return [c.strip().lstrip("/") for c in m.group(1).split(",") if c.strip()]


def _backfill_from_log(report_by_file, log_all):
    """探相 NEXUS-MOD 行回填：报告缺槽时，探测相已产出的判定行仍入账（split 式解析——
    括号段 targets=[1.20,1.21)] 等区间记法会破方括号正则；R9-14）。"""
    for line in log_all.splitlines():
        if "NEXUS-MOD " not in line:
            continue
        seg = line.split("NEXUS-MOD ", 1)[1]
        fname = seg.split(" ", 1)[0]
        if fname in report_by_file or " -> " not in seg:
            continue
        rest = seg.split(" -> ", 1)[1]
        verdict = rest.split(" :: ", 1)[0].strip()
        diag = rest.split(" :: ", 1)[1] if " :: " in seg else ""
        if verdict:
            report_by_file[fname] = {"file": fname, "verdict": verdict,
                                     "diagnostic": diag.strip()}


def judge(slots, report, log_all, server_root, host_ver, host_hang):
    """核心判定（轮目录模式与 --dir 只读模式共用）。返回 (rows, counters, info)。

    rows 行布局（RE_SLOT 7 token 契约：idx file loader mc verdict cmd code status expect）
    与计数语义同 R9-14 版；R4-9 仅收紧 FUNCTIONAL 分支（见模块 docstring）。
    """
    report_by_file = {a.get("file"): a for a in report.get("artifacts", [])}
    anchor = _launch_anchor([server_root])
    rows = []
    functional = loaded = failed = 0
    library = 0
    downgraded = 0
    evid_count = {"rcon": 0, "dispatch": 0, "event": 0, "data": 0}
    data_files = []   # (idx, path, size, write_probe)
    warns = []        # (idx, n)
    # R7-8：absent 候选 = 缺报告且未被日志回退救回的槽（分类后再分级）
    for s in slots:
        fname = s["file"]
        art = report_by_file.get(fname, {})
        verdict = art.get("verdict", "ABSENT_FROM_REPORT")
        diag = str(art.get("diagnostic") or "")
        cmds = ([s["cmd"]] if s.get("cmd") else []) or _cmds_from_diag(diag)
        # R4-9：(a) RCON 分发证据（见 _rcon_evidence；Round 2 修正的 vanilla 未知命令
        # 文案门控保留，并扩展否定文案集 + 精确回显行匹配）
        rcon_ok, rcon_cmd, rcon_code = _rcon_evidence(log_all, cmds)
        loaded_ok = (LOADED_SUCCESSFULLY_PREFIX + fname) in log_all
        # R8-15：fixture-autocontent 宿主版本门控——宿主旧于内容下限且探针真实走了
        # autocontent 面（missing content / INJECT-FAILED 诊断在场）时按预期跳过记
        # LOADED（状态面与 probe 侧门控后 NEXUS_LOADED 一致），verdict 列附标注；
        # 宿主 ≥ 下限（1.19.4+，含快照）不门控，真实缺内容仍计 FAILED。
        expected_skip = False
        if fname == AUTOCONTENT_FILE:
            hv = _release_tuple(host_ver)
            expected_skip = (hv is not None and hv < AUTOCONTENT_FLOOR
                             and ("AUTO-CONTENT-INJECT-FAILED" in diag
                                  or "missing content" in diag))
            if expected_skip:
                # 单 token 标注（verify 表行 7 token 布局是 chaos_monitor.RE_SLOT
                # 契约——含空格会拆列掉槽，故仅用连字符/冒号）
                verdict = verdict + "[EXPECTED-SKIP:content-floor-1.19.4>host-" \
                    + host_ver + "]"
        # V9.5：(1) NEXUS_LOADED 必须有 RCON 证据才是 FUNCTIONAL；(2) "Loaded successfully"
        # 日志不再掩盖 FAILED_DIAGNOSED 等崩溃判定（仅当报告缺失该槽位时才允许日志
        # 回退）；(3) drop-in 沙箱通过态保持。
        # R4-9：(1) 升级为 FUNCTIONAL_VERIFIED 标签亦须行为级证据 (a)/(b)/(c)——
        # 报告标签 = 加载 + 命令注册（probe 侧 Bukkit 路径），非行为证据。
        # R6-14：(a) 族扩为 RCON 响应 ∨ 内核 dispatch 旁证（V9.5 (1) 的 NEXUS_LOADED
        # 门同口径：命令真实到达 executor 即分发证据，不拘响应面是否捕获）。
        if verdict == "FUNCTIONAL_VERIFIED" or \
                (verdict == "NEXUS_LOADED" and (rcon_ok or _dispatch_evidence(log_all, cmds))):
            evid, rcon_ok, rcon_code, dfile, wprobe = _behavior_evidence(
                fname, diag, cmds, log_all, server_root, anchor)
            if evid:
                status = "FUNCTIONAL"
                functional += 1
                evid_count[evid] += 1
                verdict = verdict + "[EVIDENCE:" + evid + "]"
                if dfile:
                    try:
                        size = os.path.getsize(dfile)
                    except OSError:
                        size = -1
                    data_files.append((s["idx"], dfile, size, wprobe))
            elif loaded_ok or diag.strip():
                # 仅 onLoad/onEnable 成功（或纯标签 + 加载证据）= NEXUS_LOADED 语义
                status = "LOADED"
                loaded += 1
                downgraded += 1
                verdict = verdict + "[NO-BEHAVIOR]"
            else:
                # 连加载证据都没有的 FUNCTIONAL_VERIFIED 标签（伪造/截断报告）
                status = "FAILED"
                failed += 1
                downgraded += 1
                verdict = verdict + "[NO-BEHAVIOR:no-load-evidence]"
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
                "library/container jar" in diag:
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
        # 探测段异常日志仅对通过态行（FUNCTIONAL/LOADED/SANDBOXED）可见化——FAILED 行有
        # 异常是预期，不重复记账
        n_warn = _warn_count(log_all, fname) if status != "FAILED" else 0
        if n_warn:
            warns.append((s["idx"], n_warn))
        # R7-8：list 而非 tuple——分级后需改写 status（ABSENT 独立计数）；
        # cmd 列 code 单 token（OK/DENIED/EMPTY/UNKNOWN/SYNTAX/ERROR/NONE）
        rows.append([s["idx"], fname, s["loader"], s["mc"], verdict,
                     (cmds[0] if cmds else ""),
                     (rcon_code if cmds else ""), status, (s.get("expect") or "")[:60]])

    # ---- R9-14 HOST_HANG_ABORT 分级（先于 R7-8 判定：宿主死亡 ≠ harness 自灭，
    # 同轮不重复分级；无标记轮不受影响）----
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

    counters = dict(functional=functional, loaded=loaded, failed=failed,
                    library=library, absent_n=absent_n, absent_rows=absent_rows,
                    wipeout=wipeout, host_hang_n=host_hang_n,
                    host_hang_rows=host_hang_rows, downgraded=downgraded,
                    evid=evid_count, data_files=data_files, warns=warns)
    return rows, counters, report_by_file


def _evidence_lines(counters, rows):
    """R4-9 行为级证据信息行（非 RE_TALLY 契约面；行首缩进两格，不命中 RE_SLOT/RE_FAILURES_LINE）。"""
    out = []
    ev = counters["evid"]
    out.append("BEHAVIOR-EVIDENCE rcon=%d / dispatch=%d / event=%d / data=%d (FUNCTIONAL 行为级证据分布；R4-9/R6-14)" %
               (ev["rcon"], ev["dispatch"], ev["event"], ev["data"]))
    dg = counters["downgraded"]
    if dg:
        out.append("DOWNGRADED %d — 报告 FUNCTIONAL_VERIFIED 无行为级证据 (a)RCON/(b)事件/"
                   "数据文件 → LOADED/FAILED（仅 onLoad/onEnable = NEXUS_LOADED 语义；R4-9）" % dg)
    for idx, path, size, wprobe in counters["data_files"]:
        out.append("  DATA-FILE #%d %s (%d bytes, write-probe=%s)"
                   % (idx, path, size, "yes" if wprobe else "no"))
    for idx, n in counters["warns"]:
        out.append("  WARN #%d SEVERE/ERROR x%d in probe section — 探测段有异常日志（功能保留意见）" % (idx, n))
    return out


def _table(rows):
    lines = []
    lines.append("%-3s %-44s %-9s %-8s %-22s %-10s %s" %
                 ("#", "file", "loader", "mc", "report-verdict", "cmd", "status"))
    for r in rows:
        lines.append("%-3d %-44s %-9s %-8s %-22s %-10s %s" % (
            r[0], r[1], r[2], r[3], r[4],
            (r[5] + (":" + r[6] if r[5] else "")) or "-", r[7]))
    lines.append("")
    return lines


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
        # （master no-done 段归档 run.out/nexus-loader.log）；诊断串一并捕获
        # （R8-15 autocontent 版本门控依赖诊断文案）。报告条目仍最权威，仅补缺。
        _backfill_from_log(report_by_file, log_all)
    report = dict(report, artifacts=list(report_by_file.values()))

    # R4-9：(c) 数据文件根——轮归档若保留 plugins/（rdir/plugins 或 rdir/server/plugins）
    server_root = None
    for cand in (rdir, os.path.join(rdir, "server")):
        if os.path.isdir(os.path.join(cand, "plugins")):
            server_root = cand
            break

    rows, c, _ = judge(slots, report, log_all, server_root, host_ver, host_hang)
    functional, loaded, failed = c["functional"], c["loaded"], c["failed"]
    library, absent_n, absent_rows, wipeout = c["library"], c["absent_n"], c["absent_rows"], c["wipeout"]
    host_hang_n, host_hang_rows = c["host_hang_n"], c["host_hang_rows"]

    lines = _table(rows)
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
    # R4-9：行为级证据分布 + 降级计数 + 数据文件/告警明细
    lines.extend(_evidence_lines(c, rows))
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


# ---------------------------------------------------------------- --dir 只读模式
def run_dir(stage):
    """只读：对任意证据目录跑同一套判定（不写 summary.txt / summary.csv）。"""
    stage = os.path.abspath(stage)
    rp = os.path.join(stage, "nexus-report.json")
    if not os.path.isfile(rp):
        print("FATAL: nexus-report.json missing in %s" % stage)
        return 2
    try:
        with open(rp, encoding="utf-8") as f:
            report = json.load(f)
    except Exception as e:
        print("FATAL: nexus-report.json unreadable: %s" % e)
        return 2
    server_root = stage
    for cand in (os.path.join(stage, "server"), stage):
        if os.path.isdir(os.path.join(cand, "plugins")) or \
                os.path.isfile(os.path.join(cand, "run.out")):
            server_root = cand
            break
    log_all = ""
    for name in (os.path.join(server_root, "run.out"), os.path.join(stage, "run.out"),
                 os.path.join(stage, "nexus-loader.log"), os.path.join(stage, "latest.log"),
                 os.path.join(stage, "rcon.log"), os.path.join(server_root, "rcon.log")):
        log_all += read(name)
    report_by_file = {a.get("file"): a for a in report.get("artifacts", [])}
    _backfill_from_log(report_by_file, log_all)
    report = dict(report, artifacts=list(report_by_file.values()))
    host_ver = str(report.get("baseGameVersion") or _host_version(stage) or "")
    # 槽位：报告 artifacts（含回填）+ unprobedArtifacts（→ ABSENT 语义）
    files = [a.get("file") for a in report["artifacts"]]
    files += [u if isinstance(u, str) else u.get("file")
              for u in (report.get("unprobedArtifacts") or [])]
    slots = []
    for i, fname in enumerate(files, 1):
        # targets=[1.20,1.21)] 区间记法：惰性捕获到 "] -> " 再去括号
        nm = re.search(r"NEXUS-MOD " + re.escape(fname or "") + r" \[([a-z]+) (\S+) \S+ targets=(.*?)\] -> ", log_all)
        sc = re.search(r"SCAN " + re.escape(fname or "") + r": eco=(\S+) id=(\S+) v=\S+ mc=\[([^\]]*)\]", log_all)
        # mc 列去空格（RE_SLOT 7 token 契约；loader 的 ">=1.20 <1.21" 区间记法含空格）
        targets = re.sub(r"\s+", ",", re.sub(r"[\[\]()]", "", nm.group(3))) if nm else ""
        slots.append({"idx": i, "file": fname, "loader": (nm.group(1) if nm else (sc.group(1) if sc else "-")),
                      "mc": (targets if nm else (sc.group(3) if sc else "-")),
                      "cmd": "", "expect": ""})
    host_hang = bool(read(os.path.join(stage, HOST_HANG_MARKER)).strip())
    rows, c, _ = judge(slots, report, log_all, server_root, host_ver, host_hang)
    lines = ["DIR %s (read-only; server_root=%s; base=%s)" % (stage, server_root, host_ver)]
    lines += _table(rows)
    lines.append("FUNCTIONAL %d / LOADED %d / FAILED %d / TOTAL %d" % (
        c["functional"], c["loaded"], c["failed"], len(rows)))
    pct = (100.0 * c["absent_n"] / len(rows)) if rows else 0.0
    lines.append("ABSENT %d / %d total (%.1f%%)" % (c["absent_n"], len(rows), pct))
    lines.append("HOST_HANG %d / %d total (%.1f%%)" % (c["host_hang_n"], len(rows),
                 (100.0 * c["host_hang_n"] / len(rows)) if rows else 0.0))
    if c["library"]:
        lines.append("LIBRARY %d / %d total (%.1f%%) — isolated library/container jar "
                     "counted as LOADED (R9-1)" % (c["library"], len(rows), 100.0 * c["library"] / len(rows)))
    lines.extend(_evidence_lines(c, rows))
    if c["wipeout"]:
        lines.append("HARNESS-WIPEOUT: absent %d/%d = %.1f%% ≥ 50%% — harness 级自灭（R7-8）"
                     % (c["absent_n"], len(rows), pct))
    print("\n".join(lines))
    return 0 if (c["failed"] == 0 and not c["wipeout"] and not host_hang) else 1


# ---------------------------------------------------------------- --selftest
def _mk_stage(tmp, name, report, files, logs):
    """合成证据目录：stage/nexus-report.json + stage/server/{run.out,eula.txt,plugins/...} + stage/rcon.log。"""
    stage = os.path.join(tmp, name)
    srv = os.path.join(stage, "server")
    os.makedirs(os.path.join(srv, "plugins"), exist_ok=True)
    with open(os.path.join(stage, "nexus-report.json"), "w") as f:
        json.dump(report, f)
    for rel, content in files.items():
        p = os.path.join(srv, rel)
        os.makedirs(os.path.dirname(p), exist_ok=True)
        with open(p, "wb") as f:
            f.write(content if isinstance(content, bytes) else content.encode())
    with open(os.path.join(srv, "run.out"), "w") as f:
        f.write(logs)
    with open(os.path.join(srv, "eula.txt"), "w") as f:
        f.write("eula=true\n")
    return stage


def _judge_stage(stage):
    """selftest 用：复用 run_dir 的装配逻辑但不打印（返回 rows 状态索引）。"""
    import io
    import contextlib
    buf = io.StringIO()
    with contextlib.redirect_stdout(buf):
        rc = run_dir(stage)
    return buf.getvalue(), rc


def _status_of(out, fname):
    for line in out.splitlines():
        parts = line.split()
        if len(parts) >= 2 and parts[1] == fname:
            return parts[-1], line
    return None, ""


def selftest():
    """R4-9 反例自检：假 FUNCTIONAL 必须被拒（≥3 例），正例保持 FUNCTIONAL；R6-14 dispatch 旁证正反例。"""
    import tempfile
    import time
    fv = "FUNCTIONAL_VERIFIED"

    def diag(cmd):
        return ("onEnable executed; commands [/%s] registered into host Brigadier "
                "(round harness dispatches them by console)" % cmd)

    def scan(fname, pid):
        return "SCAN %s: eco=bukkit id=%s v=1 mc=[1.13]\n" % (fname, pid)

    results = []

    def rec(name, ok, detail):
        results.append((name, ok, detail))

    with tempfile.TemporaryDirectory() as tmp:
        now = time.time()
        # 1) 假 FV：onEnable + 命令注册标签，无 RCON/事件/数据文件 → 必须 LOADED（非 FUNCTIONAL）
        rep = {"artifacts": [{"file": "fake-a.jar", "verdict": fv, "diagnostic": diag("a")}]}
        logs = (scan("fake-a.jar", "FakeA")
                + "Loaded successfully: fake-a.jar (FUNCTIONAL_VERIFIED, bukkit)\n")
        st = _mk_stage(tmp, "t1", rep, {}, logs)
        out, _ = _judge_stage(st)
        s, line = _status_of(out, "fake-a.jar")
        rec("t1 label-only FV (onEnable+command registered) -> LOADED[NO-BEHAVIOR]",
            s == "LOADED" and "[NO-BEHAVIOR]" in line, line.strip())

        # 2) 假 FV + RCON 否定响应（空响应占位 / 权限拒绝 / 未知命令 / NEXUS_LOADED+空响应）
        #    → 不得经 (a) 通过（round_16 实证：chunky=权限拒绝、luckperms=空响应 曾判 OK）
        rep = {"artifacts": [
            {"file": "fake-b.jar", "verdict": fv, "diagnostic": diag("b")},
            {"file": "fake-c.jar", "verdict": fv, "diagnostic": diag("c")},
            {"file": "fake-d.jar", "verdict": fv, "diagnostic": diag("d")},
            {"file": "fake-e.jar", "verdict": "NEXUS_LOADED", "diagnostic": diag("e")}]}
        logs = (scan("fake-b.jar", "FakeB") + scan("fake-c.jar", "FakeC")
                + scan("fake-d.jar", "FakeD") + scan("fake-e.jar", "FakeE"))
        rcon = (">>> b\n(empty response)\n" + "-" * 60 + "\n"
                ">>> c\nI'm sorry, but you do not have permission to perform this command.\n" + "-" * 60 + "\n"
                ">>> d\nUnknown or incomplete command, see below for error\n" + "-" * 60 + "\n"
                ">>> e\n(empty response)\n" + "-" * 60 + "\n")
        st = _mk_stage(tmp, "t2", rep, {}, logs)
        with open(os.path.join(st, "rcon.log"), "w") as f:
            f.write(rcon)
        out, _ = _judge_stage(st)
        for fname, code in (("fake-b.jar", "EMPTY"), ("fake-c.jar", "DENIED"),
                            ("fake-d.jar", "UNKNOWN"), ("fake-e.jar", "EMPTY")):
            s, line = _status_of(out, fname)
            rec("t2 %s rcon=%s -> LOADED (not FUNCTIONAL)" % (fname, code),
                s == "LOADED" and (":" + code) in line, line.strip())

        # 3) 假 FV + 数据文件反例：0 字节 / 预置（锚点前 mtime）/ 仅依赖 .jar → 不计 (c)；
        #    正例：运行期写出非空数据文件 → FUNCTIONAL[data]
        rep = {"artifacts": [{"file": f, "verdict": fv, "diagnostic": diag("x")} for f in
                             ("fake-f.jar", "fake-g.jar", "fake-h.jar", "fake-i.jar")]}
        files = {"plugins/FakeF/config.yml": "",                      # 0 字节
                 "plugins/FakeG/config.yml": "seeded: true\n",        # 预置（锚点前 mtime）
                 "plugins/FakeH/config.yml": "chunky: true\n",        # 运行期写出
                 "plugins/FakeI/libs/dep.jar": "jar-bytes"}           # 仅依赖下载（非数据文件）
        logs = (scan("fake-f.jar", "FakeF") + scan("fake-g.jar", "FakeG")
                + scan("fake-h.jar", "FakeH") + scan("fake-i.jar", "FakeI")
                + "BehaviorProbe: org.bukkit.configuration.file.YamlConfiguration#save :: save(plugins/FakeH/config.yml)\n")
        st = _mk_stage(tmp, "t3", rep, files, logs)
        os.utime(os.path.join(st, "server", "plugins", "FakeG", "config.yml"), (now - 600, now - 600))
        out, _ = _judge_stage(st)
        for fname, want, tok in (("fake-f.jar", "LOADED", "[NO-BEHAVIOR]"),
                                 ("fake-g.jar", "LOADED", "[NO-BEHAVIOR]"),
                                 ("fake-h.jar", "FUNCTIONAL", "[EVIDENCE:data]"),
                                 ("fake-i.jar", "LOADED", "[NO-BEHAVIOR]")):
            s, line = _status_of(out, fname)
            rec("t3 %s -> %s" % (fname, want), s == want and tok in line, line.strip())
        rec("t3 DATA-FILE detail line (fake-h, write-probe=yes)",
            "DATA-FILE #3" in out and "write-probe=yes" in out,
            next((l.strip() for l in out.splitlines() if "DATA-FILE #3" in l), "<missing>"))

        # 4) 假 FV + 事件证据反例：real-executed 0x → 不计 (b)；real-executed 2x 但日志无
        #    "posted -> N>0 handlers invoked" → 双源缺一不计；正例 2x + post 2 → FUNCTIONAL[event]
        rep = {"artifacts": [
            {"file": "fake-j.jar", "verdict": fv, "diagnostic": "lifecycle handlers real-executed 0x on host events; constructed"},
            {"file": "fake-k.jar", "verdict": fv, "diagnostic": "lifecycle handlers real-executed 2x on host events; constructed"}]}
        logs = ("NEXUS-MOD fake-j.jar [forge fakej 1.0 targets=1.21.1] -> FUNCTIONAL_VERIFIED :: lifecycle handlers real-executed 0x on host events\n"
                "NEXUS-MOD fake-k.jar [forge fakek 1.0 targets=1.21.1] -> FUNCTIONAL_VERIFIED :: lifecycle handlers real-executed 2x on host events\n"
                "NeoForgeEventBus[neoforge.EVENT_BUS]: FMLCommonSetupEvent posted -> 0 handlers invoked (real dispatch)\n")
        st = _mk_stage(tmp, "t4", rep, {}, logs)
        out, _ = _judge_stage(st)
        s, line = _status_of(out, "fake-j.jar")
        rec("t4 real-executed 0x -> LOADED", s == "LOADED" and "[NO-BEHAVIOR]" in line, line.strip())
        s, line = _status_of(out, "fake-k.jar")
        rec("t4 real-executed 2x but no post>0 line -> LOADED (cross-source required)",
            s == "LOADED" and "[NO-BEHAVIOR]" in line, line.strip())
        logs += "NeoForgeEventBus[neoforge.EVENT_BUS]: ServerStartedEvent posted -> 2 handlers invoked (real dispatch)\n"
        st = _mk_stage(tmp, "t4b", rep, {}, logs)
        out, _ = _judge_stage(st)
        s, line = _status_of(out, "fake-k.jar")
        rec("t4b real-executed 2x + post 2 -> FUNCTIONAL[event]", s == "FUNCTIONAL" and "[EVIDENCE:event]" in line, line.strip())

        # 5) 假 FV：纯标签（无诊断、无 Loaded 行）→ FAILED（连加载证据都没有）
        rep = {"artifacts": [{"file": "fake-l.jar", "verdict": fv, "diagnostic": ""}]}
        st = _mk_stage(tmp, "t5", rep, {}, "")
        out, _ = _judge_stage(st)
        s, line = _status_of(out, "fake-l.jar")
        rec("t5 label-only, no load evidence -> FAILED", s == "FAILED" and "no-load-evidence" in line, line.strip())

        # 6) 正例：(a) RCON 真实非空响应 / verifier 行为诊断 → FUNCTIONAL
        rep = {"artifacts": [
            {"file": "fake-m.jar", "verdict": fv, "diagnostic": diag("m")},
            {"file": "nexus-verifier.jar", "verdict": fv,
             "diagnostic": "cross-version getMaterial() translation verified: stone: getMaterial() -> STONE expected STONE [ OK]"}]}
        logs = scan("fake-m.jar", "FakeM") + "Loaded successfully: fake-m.jar\n"
        st = _mk_stage(tmp, "t6", rep, {}, logs)
        with open(os.path.join(st, "rcon.log"), "w") as f:
            f.write(">>> m\nChunky version 1.3.146\n" + "-" * 60 + "\n")
        out, _ = _judge_stage(st)
        s, line = _status_of(out, "fake-m.jar")
        rec("t6 rcon real response -> FUNCTIONAL[rcon]", s == "FUNCTIONAL" and "[EVIDENCE:rcon]" in line, line.strip())
        s, line = _status_of(out, "nexus-verifier.jar")
        rec("t6 verifier translation diag -> FUNCTIONAL[event]", s == "FUNCTIONAL" and "[EVIDENCE:event]" in line, line.strip())

        # 7) R6-14：(a) 类内核 dispatch 旁证——RCON 响应空/缺失时
        #    "BukkitKernel dispatch: '<cmd>' -> <Plugin>.onCommand = true"（BukkitKernel.java:921
        #    行格式，落 nexus-loader.log）计 FUNCTIONAL[dispatch]；= false / 行缺失 / 命令名
        #    不匹配 → 不计（LOADED）；显式否定文案（DENIED）否决旁证（Bukkit Command.execute
        #    在 testPermission 失败路径亦返回 true——executor 未运行；round_16 chunky 实证）
        rep = {"artifacts": [{"file": f, "verdict": fv, "diagnostic": diag(c)} for f, c in
                             (("fake-n.jar", "n"), ("fake-o.jar", "o"), ("fake-p.jar", "p"),
                              ("fake-q.jar", "co"), ("fake-r.jar", "r"))]}
        logs = "".join(scan(f, pid) for f, pid in
                       (("fake-n.jar", "FakeN"), ("fake-o.jar", "FakeO"), ("fake-p.jar", "FakeP"),
                        ("fake-q.jar", "FakeQ"), ("fake-r.jar", "FakeR")))
        st = _mk_stage(tmp, "t7", rep, {}, logs)
        with open(os.path.join(st, "rcon.log"), "w") as f:
            f.write(">>> n\n(empty response)\n" + "-" * 60 + "\n"
                    ">>> r\nI'm sorry, but you do not have permission to perform this command.\n"
                    + "-" * 60 + "\n")
        with open(os.path.join(st, "nexus-loader.log"), "w") as f:
            f.write("[2027-01-02 08:24:12.860Z] [INFO] [NexusLoader] BukkitKernel dispatch: 'n' -> FakeN.onCommand = true\n"
                    "[2027-01-02 08:24:12.861Z] [INFO] [NexusLoader] BukkitKernel dispatch: 'o' -> FakeO.onCommand = false\n"
                    "[2027-01-02 08:24:12.862Z] [INFO] [NexusLoader] BukkitKernel dispatch: 'core' -> FakeQ.onCommand = true\n"
                    "[2027-01-02 08:24:12.863Z] [INFO] [NexusLoader] BukkitKernel dispatch: 'r' -> FakeR.onCommand = true\n")
        out, _ = _judge_stage(st)
        s, line = _status_of(out, "fake-n.jar")
        rec("t7 dispatch true (rcon EMPTY) -> FUNCTIONAL[dispatch]",
            s == "FUNCTIONAL" and "[EVIDENCE:dispatch]" in line and ":EMPTY" in line, line.strip())
        s, line = _status_of(out, "fake-o.jar")
        rec("t7 dispatch = false (rcon missing) -> LOADED (not FUNCTIONAL)",
            s == "LOADED" and "[NO-BEHAVIOR]" in line, line.strip())
        s, line = _status_of(out, "fake-p.jar")
        rec("t7 no dispatch line (rcon missing) -> LOADED (not FUNCTIONAL)",
            s == "LOADED" and "[NO-BEHAVIOR]" in line, line.strip())
        s, line = _status_of(out, "fake-q.jar")
        rec("t7 dispatch cmd-name mismatch ('co' vs 'core') -> LOADED (exact match required)",
            s == "LOADED" and "[NO-BEHAVIOR]" in line, line.strip())
        s, line = _status_of(out, "fake-r.jar")
        rec("t7 dispatch true but rcon DENIED -> LOADED (explicit negative body vetoes side-channel)",
            s == "LOADED" and "[NO-BEHAVIOR]" in line and ":DENIED" in line, line.strip())
        rec("t7 BEHAVIOR-EVIDENCE dispatch=1 counter line",
            "dispatch=1" in out, next((l.strip() for l in out.splitlines() if "BEHAVIOR-EVIDENCE" in l), "<missing>"))

    bad = [r for r in results if not r[1]]
    for name, ok, detail in results:
        print("%s  %s  | %s" % ("PASS" if ok else "FAIL", name, detail))
    print("SELFTEST %s: %d checks, %d failed (R4-9 fake-FUNCTIONAL rejection + R6-14 dispatch side-channel)" % (
        "PASS" if not bad else "FAIL", len(results), len(bad)))
    return 0 if not bad else 1


if __name__ == "__main__":
    _argv = sys.argv[1:]
    if not _argv or _argv[0] in ("-h", "--help"):
        print("usage: verify_round.py <round_no> | --dir <stage_dir> | --selftest")
        sys.exit(2 if not _argv else 0)
    if _argv[0] == "--selftest":
        sys.exit(selftest())
    if _argv[0] == "--dir":
        if len(_argv) < 2:
            print("usage: verify_round.py --dir <stage_dir>")
            sys.exit(2)
        sys.exit(run_dir(_argv[1]))
    sys.exit(main(int(_argv[0])))
