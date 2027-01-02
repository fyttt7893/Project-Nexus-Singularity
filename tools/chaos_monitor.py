#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
tools/chaos_monitor.py — NexusLoader 混沌测试旁路监控（轮询锁死加固版 / SA-3.11）

定位：与 scripts/chaos_monitor.py（快照归纳器，只读出报表）互补的**看门狗型**监控。
本脚本只做三件事，且必须绝对可靠（V9.6 红线 3：轮询锁死——监控自己先挂掉，
就没人能证明被测进程没挂）：

  1. while+sleep 轮询主循环，每拍增量读取日志（offset 游标，绝不整文件重扫）：
       - 完成标记：NEXUS-ROUND-SUMMARY / ALL ROUNDS COMPLETED（--complete-marker 可覆盖）
       - 崩溃标记：VerifyError / APPLICATION_ERROR / Exception in thread "main"
         （--crash-marker 可覆盖；带 [NexusLoader] 标签的 per-mod 诊断行默认不算宿主崩溃，
         与 master_test_runner_v8.sh server_crash_marker 的过滤口径一致）
       - crash-reports 目录非空（--crash-dir，可重复；对齐 v8 的 crash_reports_nonempty）
       - 进程存活（--pid / --pidfile）：进程退出且未见完成标记 → 崩溃态
       - 看门狗（--stall-timeout）：日志持续零增长 → 超时态
  2. 每拍输出一行心跳：poll 序号 / elapsed / last-marker / log-size（含增量）。
  3. 三态退出码 + 结构化 JSON 结果文件（每拍原子落盘，硬杀也能拿到最后一拍状态）：
       0 = completed（见到完成标记）
       1 = crashed（崩溃标记 / crash-reports 非空 / 进程退出）
       2 = timeout（到达 --timeout 或看门狗 stall）
     非三态（不属于监控结论）：64 = 命令行用法错误；130/143 = SIGINT/SIGTERM 打断。

加固点（针对"监控自身锁死/说谎"）：
  - 全程 time.monotonic() 计时（墙钟回拨不影响超时判定）；deadline 与 sleep 双重封顶，
    sleep 分片（≤0.25s）响应停止请求，循环不可能无限期挂住；
  - 单拍读取字节上限（--max-bytes-per-poll，默认 8MB），日志突发巨量写入也不会卡住一拍；
  - 日志截断/轮转（size 回退或 inode 变化）自动从头重扫，游标永不越界；
  - 每拍所有 IO 异常就地捕获计入 last_error，心跳照常输出，绝不因单次 IO 失败误判；
  - 结果 JSON 先写临时文件再 os.replace（原子），写失败也不掩盖监控退出码。

用法：
  python3 tools/chaos_monitor.py --log results/master_v8.log --timeout 900
  python3 tools/chaos_monitor.py --log run.out --log nexus-loader.log \
      --pidfile server.pid --crash-dir server/crash-reports --result /tmp/mon.json
  python3 tools/chaos_monitor.py --self-test     # 三态 + 过滤 + crash-dir + 截断 + pid 冒烟
"""

import argparse
import codecs
import json
import os
import shutil
import signal
import subprocess
import sys
import tempfile
import time
import traceback

TOOL_NAME = "tools/chaos_monitor.py"
SCHEMA_VERSION = 1

# ---- 退出码契约（三态 + 两个非结论态）----
EXIT_COMPLETED = 0    # 完成态
EXIT_CRASHED = 1      # 崩溃态
EXIT_TIMEOUT = 2      # 超时态
EXIT_USAGE = 64       # 用法错误（argparse 默认也是 2，这里改掉以免与超时态混淆）
EXIT_INTERNAL = 70    # 监控自身内部错误（绝不冒充三态结论；EX_SOFTWARE）
EXIT_INTERRUPTED = 130  # SIGINT/SIGTERM 打断（130/143，不属于三态结论）

DEFAULT_COMPLETE_MARKERS = ("NEXUS-ROUND-SUMMARY", "ALL ROUNDS COMPLETED")
DEFAULT_CRASH_MARKERS = (
    "VerifyError",
    "APPLICATION_ERROR",
    'Exception in thread "main"',
)
DEFAULT_IGNORE_SUBSTR = ("[NexusLoader]",)  # per-mod 诊断行不算宿主崩溃（v8 同口径）

MAX_LEFTOVER = 1 << 20       # 无换行超长行的残留缓冲上限（防内存无界）
MAX_MARKER_ECHO = 96         # 心跳里 marker 回显截断长度
HEARTBEAT_SLEEP_CHUNK = 0.25  # sleep 分片，保证停止请求的响应延迟上限


class _ArgumentParser(argparse.ArgumentParser):
    """用法错误退出码 64（argparse 默认 2 会与"超时态"退出码撞车）。"""

    def error(self, message):
        self.print_usage(sys.stderr)
        sys.stderr.write("%s: error: %s\n" % (TOOL_NAME, message))
        raise SystemExit(EXIT_USAGE)


def _utc_now_iso():
    return time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime())


def _clip(text, limit=MAX_MARKER_ECHO):
    text = " ".join(str(text).split())
    return text if len(text) <= limit else text[: limit - 3] + "..."


class LogReader(object):
    """单日志增量读取器：offset 游标 + 截断/轮转自动重扫 + 单拍读上限。

    poll() 永不抛异常：任何 IO 问题都转成 error 字符串返回，由监控循环记账。
    """

    def __init__(self, path, max_bytes_per_poll=8 << 20, skip_existing=False):
        self.path = path
        self.max_bytes = max(1, int(max_bytes_per_poll))
        self.offset = 0
        self.inode = None
        self.read = 0        # 累计读入字节数
        self.resets = 0      # 截断/轮转重扫次数
        self.size = None     # 最近一次观测到的文件大小（None=还没见过文件）
        self.leftover = ""   # 最后一行未收到换行的残留
        self._decoder = codecs.getincrementaldecoder("utf-8")(errors="replace")
        if skip_existing:  # 挂载到已在跑的日志：从当前末尾开始，不重扫历史
            try:
                st = os.stat(path)
                self.offset = self.size = st.st_size
                self.inode = st.st_ino
                self.read = 0
            except OSError:
                pass

    def poll(self):
        """→ (lines, size, reset, error)。lines=本拍新增完整行（不含残留半行）。"""
        try:
            st = os.stat(self.path)
        except FileNotFoundError:
            return [], self.size, False, "log missing: %s" % self.path
        except OSError as exc:
            return [], self.size, False, "stat failed: %s" % exc

        size, ino = st.st_size, st.st_ino
        reset = False
        if self.inode is None:
            self.inode = ino
        if ino != self.inode or size < self.offset:
            # 轮转（inode 变）或截断（size 回退）→ 游标归零全量重扫
            self.inode = ino
            self.offset = 0
            self.leftover = ""
            self._decoder.reset()
            self.resets += 1
            reset = True
        self.size = size
        if size <= self.offset:
            return [], size, reset, None

        try:
            with open(self.path, "rb") as fh:
                fh.seek(self.offset)
                chunk = fh.read(self.max_bytes)
        except OSError as exc:
            return [], size, reset, "read failed: %s" % exc
        if not chunk:
            return [], size, reset, None

        self.offset += len(chunk)
        self.read += len(chunk)
        buf = self.leftover + self._decoder.decode(chunk)
        lines = buf.split("\n")
        self.leftover = lines.pop()
        if len(self.leftover) > MAX_LEFTOVER:
            self.leftover = self.leftover[-MAX_LEFTOVER:]
        return lines, size, reset, None


def _count_dir_entries(path):
    """目录条目数（对齐 v8 crash_reports_nonempty 的 `ls -A | wc -l`）；出错返回 -1。"""
    try:
        with os.scandir(path) as it:
            return sum(1 for _ in it)
    except OSError:
        return -1


def _pid_alive(pid):
    """os.kill(pid, 0) 探活 + Linux 僵尸态识别。

    僵尸进程（已退出未被父进程回收）对 kill(pid,0) 仍返回成功，但业务上它已经
    死了——若照直判"存活"，看门狗会陪着一个死进程空等到超时（监控说谎）。
    """
    try:
        os.kill(pid, 0)
    except ProcessLookupError:
        return False
    except PermissionError:
        return True
    except OSError:
        return False
    # Linux: /proc/<pid>/stat 第 3 字段为进程状态，Z = zombie（已死待回收）
    try:
        with open("/proc/%d/stat" % pid, "r") as fh:
            fields = fh.read().rsplit(")", 1)[-1].split()
        if fields and fields[0] == "Z":
            return False
    except (OSError, IndexError):
        pass  # 无 /proc（非 Linux）或进程刚好消失 → 维持 kill 探活结论
    return True


def _read_pidfile(path):
    try:
        with open(path, "r", errors="replace") as fh:
            return int(fh.read().strip().split()[0])
    except (OSError, ValueError, IndexError):
        return None


def _atomic_write_json(path, payload):
    """先写同目录临时文件再 os.replace，读者永远不会看到半截 JSON。"""
    directory = os.path.dirname(os.path.abspath(path)) or "."
    tmp_path = os.path.join(directory, ".%s.tmp.%d" % (os.path.basename(path), os.getpid()))
    with open(tmp_path, "w", encoding="utf-8") as fh:
        json.dump(payload, fh, ensure_ascii=False, indent=2, sort_keys=True)
        fh.write("\n")
    os.replace(tmp_path, path)


class ChaosMonitor(object):
    """轮询主循环。所有状态都在这里，run() 返回三态退出码。"""

    def __init__(self, args):
        self.args = args
        self.timeout = float(args.timeout)
        self.interval = float(args.interval)
        self.stall_timeout = float(args.stall_timeout)
        self.complete_markers = list(args.complete_marker)
        self.crash_markers = list(args.crash_marker)
        self.ignore_substr = [s for s in (args.ignore_substr or []) if s]
        self.readers = [LogReader(p, args.max_bytes_per_poll, args.skip_existing)
                        for p in args.log]
        self.result_path = args.result

        # 运行期状态
        self.state = "running"
        self.reason = None
        self.polls = 0
        self.last_marker = None
        self.completed_lines = []
        self.crash_lines = []
        self.crash_dir_counts = {}
        self.crash_dir_hits = []
        self.last_error = None
        self.io_errors = 0
        self.started_at = _utc_now_iso()
        self.ended_at = None
        self.pid = args.pid
        self.pid_alive = None
        self._stop_signum = None
        self._last_growth = float("nan")  # monotonic，最后一次日志增长时刻（run 起点初始化）

    # ---- 信号：只置标志，不抛异常；sleep 分片保证响应 ----
    def _install_signal_handlers(self):
        def handler(signum, _frame):
            self._stop_signum = signum
        for sig in (signal.SIGINT, signal.SIGTERM):
            try:
                signal.signal(sig, handler)
            except (ValueError, OSError):  # 非主线程等情况：保留默认行为
                pass

    def _resolve_pid(self):
        if self.pid is not None:
            return self.pid
        if self.args.pidfile:
            return _read_pidfile(self.args.pidfile)
        return None

    def _sleep(self, seconds):
        """分片 sleep：每片 ≤0.25s 检查停止请求，杜绝信号后长时间无响应。"""
        deadline = time.monotonic() + max(0.0, seconds)
        while True:
            if self._stop_signum is not None:
                return
            remain = deadline - time.monotonic()
            if remain <= 0:
                return
            time.sleep(min(HEARTBEAT_SLEEP_CHUNK, remain))

    # ---- 每拍的观测面 ----
    def _poll_logs(self):
        new_lines = []
        total_size = 0
        for reader in self.readers:
            lines, size, reset, err = reader.poll()
            total_size += size or 0
            if reset:
                self.last_error = "log truncated/rotated, rescanning: %s" % reader.path
            if err:
                self.io_errors += 1
                self.last_error = err
            if lines:
                self._last_growth = time.monotonic()
                new_lines.extend((reader.path, ln) for ln in lines)
        return new_lines, total_size

    def _scan_markers(self, new_lines):
        for _path, line in new_lines:
            if any(m in line for m in self.complete_markers):
                self.completed_lines.append(line)
                self.last_marker = line
            # 崩溃标记：过滤掉 per-mod 诊断行（[NexusLoader] 标签），口径对齐 v8
            if not any(s in line for s in self.ignore_substr):
                if any(m in line for m in self.crash_markers):
                    self.crash_lines.append(line)
                    self.last_marker = line

    def _poll_crash_dirs(self):
        for d in self.args.crash_dir:
            count = _count_dir_entries(d)
            self.crash_dir_counts[d] = count
            if count > 0:
                self.crash_dir_hits.append(d)

    def _heartbeat(self, elapsed, total_size, size_delta):
        pid_txt = "-"
        if self.pid is not None:
            pid_txt = "alive" if self.pid_alive else "dead"
        print("[chaos-monitor] poll=%d elapsed=%.1f/%.0fs state=%s "
              "last-marker=%s log=%dB(+%d) crash-dirs=%d pid=%s"
              % (self.polls, elapsed, self.timeout, self.state.upper(),
                 _clip(self.last_marker) if self.last_marker else "-",
                 total_size, size_delta,
                 sum(max(0, c) for c in self.crash_dir_counts.values()),
                 pid_txt),
              flush=True)

    # ---- 结果 JSON ----
    def build_result(self, final, exit_code):
        return {
            "schema_version": SCHEMA_VERSION,
            "tool": TOOL_NAME,
            "final": bool(final),
            "state": self.state,                      # running/completed/crashed/timeout/interrupted
            "reason": self.reason,
            "exit_code": exit_code,
            "started_at": self.started_at,
            "ended_at": self.ended_at,
            "timeout_sec": self.timeout,
            "interval_sec": self.interval,
            "stall_timeout_sec": self.stall_timeout,
            "polls": self.polls,
            "bytes_read": sum(r.read for r in self.readers),
            "io_errors": self.io_errors,
            "last_error": self.last_error,
            "last_marker": _clip(self.last_marker) if self.last_marker else None,
            "markers": {
                "completed": [_clip(x) for x in self.completed_lines[:20]],
                "crash": [_clip(x) for x in self.crash_lines[:20]],
            },
            "first_crash_line": _clip(self.crash_lines[0]) if self.crash_lines else None,
            "logs": [{"path": r.path, "size": r.size, "read": r.read, "resets": r.resets}
                     for r in self.readers],
            "crash_dirs": self.crash_dir_counts,
            "pid": {"value": self.pid, "alive": self.pid_alive},
            "interrupt_signal": self._stop_signum,
        }

    def _write_result(self, final, exit_code):
        if not self.result_path:
            return
        try:
            _atomic_write_json(self.result_path, self.build_result(final, exit_code))
        except OSError as exc:  # 写结果失败不掩盖监控退出码，只告警
            print("[chaos-monitor] WARN 结果 JSON 写入失败: %s" % exc, file=sys.stderr)

    # ---- 主循环 ----
    def run(self):
        self._install_signal_handlers()
        self.pid = self._resolve_pid()
        start = time.monotonic()
        deadline = start + self.timeout
        self._last_growth = start  # 从起跑开始计：日志从头到尾零增长也能触发看门狗
        prev_size = 0
        exit_code = EXIT_TIMEOUT
        try:
            while True:
                self.polls += 1
                now = time.monotonic()
                elapsed = now - start

                # 观测面：日志增量 → 标记 → crash-reports → 进程存活
                new_lines, total_size = self._poll_logs()
                size_delta = max(0, total_size - prev_size)
                prev_size = total_size
                self._scan_markers(new_lines)
                self._poll_crash_dirs()
                if self.pid is not None:
                    self.pid_alive = _pid_alive(self.pid)

                # 判定序：崩溃 > 完成 > 进程退出 > 看门狗 stall > deadline
                # （崩溃优先于完成：负面门禁"没崩溃≠通过"的同向保守）
                if self.crash_lines:
                    self.state, self.reason = "crashed", "crash-marker"
                    exit_code = EXIT_CRASHED
                elif self.crash_dir_hits:
                    self.state, self.reason = "crashed", "crash-dir-nonempty"
                    exit_code = EXIT_CRASHED
                elif self.completed_lines:
                    self.state, self.reason = "completed", "completion-marker"
                    exit_code = EXIT_COMPLETED
                elif self._stop_signum is not None:
                    self.state, self.reason = "interrupted", "signal-%d" % self._stop_signum
                    exit_code = 128 + self._stop_signum
                elif self.pid is not None and self.pid_alive is False:
                    self.state, self.reason = "crashed", "process-exited"
                    exit_code = EXIT_CRASHED
                elif (self.stall_timeout > 0
                      and now - self._last_growth >= self.stall_timeout):
                    self.state, self.reason = "timeout", "log-stall"
                    exit_code = EXIT_TIMEOUT
                elif now >= deadline:
                    self.state, self.reason = "timeout", "deadline"
                    exit_code = EXIT_TIMEOUT

                self._heartbeat(elapsed, total_size, size_delta)
                self._write_result(final=(self.state != "running"), exit_code=exit_code)

                if self.state != "running":
                    break
                self._sleep(min(self.interval, max(0.0, deadline - time.monotonic())))
        except KeyboardInterrupt:  # 信号处理器不可用时的兜底（如非主线程）
            self.state, self.reason = "interrupted", "signal-2"
            exit_code = 130
        except Exception as exc:  # 监控自身 bug：绝冒充三态，走 70 并保留现场
            traceback.print_exc()
            self.state, self.reason = "error", "internal-error: %r" % exc
            exit_code = EXIT_INTERNAL
        finally:
            self.ended_at = _utc_now_iso()
            if self.state == "running":  # 兜底：任何漏网路径都不得静默返回 0/1/2
                self.state, self.reason = "error", "monitor-aborted"
                exit_code = EXIT_INTERNAL
            self._write_result(final=True, exit_code=exit_code)
            print("[chaos-monitor] DONE state=%s reason=%s polls=%d elapsed=%.1fs "
                  "exit=%d result=%s"
                  % (self.state, self.reason, self.polls,
                     time.monotonic() - start, exit_code,
                     self.result_path or "-"),
                  flush=True)
        return exit_code


# ================= 内置冒烟（--self-test）=================
def _cli(argv, timeout=30):
    proc = subprocess.run([sys.executable, os.path.abspath(__file__)] + argv,
                          stdout=subprocess.PIPE, stderr=subprocess.PIPE,
                          text=True, timeout=timeout)
    return proc.returncode, proc.stdout, proc.stderr


def _load_json(path):
    with open(path, "r", encoding="utf-8") as fh:
        return json.load(fh)


def _write(path, text):
    with open(path, "w", encoding="utf-8") as fh:
        fh.write(text)


def self_test():
    """纯逻辑冒烟：合成日志三场景 + 过滤/crash-dir/截断/pid 边界，全部临时文件。"""
    tmp = tempfile.mkdtemp(prefix="chaos_monitor_st_")
    results = []

    def check(name, ok, detail=""):
        results.append((name, bool(ok), detail))

    def run_case(log_text, extra=None, timeout="5", name="case"):
        log = os.path.join(tmp, name + ".log")
        res = os.path.join(tmp, name + ".json")
        _write(log, log_text)
        argv = ["--log", log, "--result", res, "--timeout", timeout, "--interval", "0.05"]
        argv.extend(extra or [])
        rc, out, err = _cli(argv)
        data = _load_json(res) if os.path.isfile(res) else {}
        return rc, data, out, err

    try:
        # S1 完成态：NEXUS-ROUND-SUMMARY → exit 0
        rc, data, _, _ = run_case(
            "[NEXUS] boot ok\nNEXUS-ROUND-SUMMARY components=64 passed=64\n", name="s1_completed")
        check("S1 完成标记 → exit 0 / state=completed",
              rc == EXIT_COMPLETED and data.get("state") == "completed"
              and data.get("exit_code") == EXIT_COMPLETED and data.get("final") is True
              and len(data.get("markers", {}).get("completed", [])) == 1,
              "rc=%s state=%s reason=%s" % (rc, data.get("state"), data.get("reason")))

        # S1b 另一完成标记：ALL ROUNDS COMPLETED → exit 0
        rc, data, _, _ = run_case("round 16 done\nALL ROUNDS COMPLETED\n", name="s1b_allrounds")
        check("S1b ALL ROUNDS COMPLETED → exit 0",
              rc == EXIT_COMPLETED and data.get("state") == "completed",
              "rc=%s state=%s" % (rc, data.get("state")))

        # S2 崩溃态：Exception in thread "main" + VerifyError → exit 1
        rc, data, _, _ = run_case(
            "[NEXUS] boot ok\nException in thread \"main\" java.lang.VerifyError: "
            "Bad type operand\n", name="s2_crash")
        check("S2 崩溃标记 → exit 1 / state=crashed / first_crash_line 非空",
              rc == EXIT_CRASHED and data.get("state") == "crashed"
              and data.get("reason") == "crash-marker"
              and data.get("first_crash_line"),
              "rc=%s state=%s reason=%s" % (rc, data.get("state"), data.get("reason")))

        # S3 超时态：日志无标记，短超时 → exit 2
        rc, data, out, _ = run_case("boot only, no markers here\n",
                                    timeout="0.4", name="s3_timeout")
        hb = [ln for ln in out.splitlines() if ln.startswith("[chaos-monitor] poll=")]
        check("S3 超时 → exit 2 / state=timeout / 心跳每拍一行",
              rc == EXIT_TIMEOUT and data.get("state") == "timeout"
              and data.get("reason") == "deadline" and len(hb) >= 2
              and "last-marker=-" in hb[0],
              "rc=%s state=%s reason=%s heartbeats=%d"
              % (rc, data.get("state"), data.get("reason"), len(hb)))

        # S4 crash-reports 非空 → exit 1
        cdir = os.path.join(tmp, "crash-reports")
        os.makedirs(cdir, exist_ok=True)
        _write(os.path.join(cdir, "crash-2024-01-01_00.00.00.txt"), "boom")
        rc, data, _, _ = run_case("no markers\n", extra=["--crash-dir", cdir],
                                  timeout="2", name="s4_crashdir")
        check("S4 crash-reports 非空 → exit 1 / crash_dirs 计数入 JSON",
              rc == EXIT_CRASHED and data.get("state") == "crashed"
              and data.get("reason") == "crash-dir-nonempty"
              and data.get("crash_dirs", {}).get(cdir) == 1,
              "rc=%s state=%s reason=%s dirs=%s"
              % (rc, data.get("state"), data.get("reason"), data.get("crash_dirs")))

        # S5 过滤口径：[NexusLoader] 诊断行的 VerifyError 不算宿主崩溃 → 超时 exit 2
        rc, data, _, _ = run_case(
            "[NexusLoader] NEXUS-MOD foo :: java.lang.VerifyError: per-mod diagnostic\n",
            timeout="0.4", name="s5_filtered")
        check("S5 [NexusLoader] 诊断行不计崩溃 → exit 2 / crash 标记为空",
              rc == EXIT_TIMEOUT and data.get("state") == "timeout"
              and not data.get("markers", {}).get("crash"),
              "rc=%s state=%s crash=%s"
              % (rc, data.get("state"), data.get("markers", {}).get("crash")))

        # S6 进程退出：--pid 指向短命进程，日志无完成标记 → exit 1 / process-exited
        victim = subprocess.Popen([sys.executable, "-c", "import time;time.sleep(0.3)"])
        try:
            rc, data, _, _ = run_case("booting\n", extra=["--pid", str(victim.pid)],
                                      timeout="8", name="s6_pid")
            check("S6 进程退出且无完成标记 → exit 1 / process-exited",
                  rc == EXIT_CRASHED and data.get("state") == "crashed"
                  and data.get("reason") == "process-exited",
                  "rc=%s state=%s reason=%s" % (rc, data.get("state"), data.get("reason")))
        finally:
            victim.wait()

        # S7 增量读取器：截断自动重扫、半行残留拼接，无重复/无丢行
        log7 = os.path.join(tmp, "s7_truncate.log")
        reader = LogReader(log7)
        _write(log7, "alpha\nbeta\n")            # 首拍
        lines1, _, reset1, err1 = reader.poll()
        _write(log7, "gamma\n")                   # 截断成更小文件
        lines2, _, reset2, err2 = reader.poll()
        ok7 = (lines1 == ["alpha", "beta"] and reset1 is False and err1 is None
               and reset2 is True and lines2 == ["gamma"])
        # S7b 无换行半行：先读进残留，补齐剩余字符后拼成完整行（不重复、不丢字）
        with open(log7, "a", encoding="utf-8") as fh:
            fh.write("par")
        lines3, _, _, _ = reader.poll()
        with open(log7, "a", encoding="utf-8") as fh:
            fh.write("tial-line\n")
        lines4, _, _, _ = reader.poll()
        ok7b = lines3 == [] and lines4 == ["partial-line"]
        check("S7 截断重扫 + 半行残留拼接", ok7 and ok7b,
              "lines1=%s reset2=%s lines2=%s lines4=%s" % (lines1, reset2, lines2, lines4))

        # S8 用法错误退出码 64（不与超时态 2 混淆）
        rc, _, err8 = _cli(["--log", os.path.join(tmp, "x.log"), "--timeout", "0"])
        check("S8 非法参数 → exit 64", rc == EXIT_USAGE and "error" in err8,
              "rc=%s stderr=%s" % (rc, _clip(err8, 120)))
    finally:
        shutil.rmtree(tmp, ignore_errors=True)

    npass = sum(1 for _, ok, _ in results if ok)
    print("── chaos_monitor --self-test（三态 + 边界冒烟）──")
    for name, ok, detail in results:
        print("  [%s] %s%s" % ("PASS" if ok else "FAIL", name,
                               ("  // " + detail) if (detail and not ok) else ""))
    print("%d/%d PASS %s" % (npass, len(results), "✅" if npass == len(results) else "❌"))
    return 0 if npass == len(results) else 1


# ---------------- main ----------------
def build_parser():
    ap = _ArgumentParser(
        description="混沌测试旁路看门狗监控：轮询日志标记/进程存活/crash-reports，"
                    "三态退出码 0=completed / 1=crashed / 2=timeout，并落结构化 JSON 结果。")
    ap.add_argument("--log", action="append", metavar="PATH",
                    help="被监控日志路径（可重复；默认 /tmp/chaos_master.log）")
    ap.add_argument("--result", metavar="PATH",
                    help="JSON 结果文件路径（每拍原子落盘；默认 <首个log>.monitor.json）")
    ap.add_argument("--timeout", type=float, default=900.0, metavar="SEC",
                    help="总超时秒数，到点仍无结论 → exit 2（默认 900）")
    ap.add_argument("--interval", type=float, default=2.0, metavar="SEC",
                    help="轮询间隔秒数（默认 2.0；上限封顶 60s）")
    ap.add_argument("--stall-timeout", type=float, default=0.0, metavar="SEC",
                    help="看门狗：日志连续零增长超过该秒数 → exit 2（0=关闭）")
    ap.add_argument("--pid", type=int, default=None, metavar="PID",
                    help="被监控进程 PID；进程退出且未见完成标记 → exit 1")
    ap.add_argument("--pidfile", metavar="PATH", help="从文件读取 PID（取首个整数 token）")
    ap.add_argument("--crash-dir", action="append", default=[], metavar="DIR",
                    help="必须保持为空的目录，如 server/crash-reports（可重复）")
    ap.add_argument("--complete-marker", action="append", metavar="STR",
                    default=list(DEFAULT_COMPLETE_MARKERS),
                    help="完成标记子串（可重复；默认 NEXUS-ROUND-SUMMARY / ALL ROUNDS COMPLETED）")
    ap.add_argument("--crash-marker", action="append", metavar="STR",
                    default=list(DEFAULT_CRASH_MARKERS),
                    help="崩溃标记子串（可重复；默认 VerifyError / APPLICATION_ERROR / "
                         'Exception in thread "main"）')
    ap.add_argument("--ignore-substr", action="append", metavar="STR",
                    default=list(DEFAULT_IGNORE_SUBSTR),
                    help="含该子串的行不计崩溃标记（可重复；默认 [NexusLoader]）")
    ap.add_argument("--no-ignore-substr", action="store_true",
                    help="清空 --ignore-substr 过滤（诊断行里的 VerifyError 也算崩溃）")
    ap.add_argument("--max-bytes-per-poll", type=int, default=8 << 20, metavar="BYTES",
                    help="单拍单日志最多读取字节，防突发巨量写入卡死一拍（默认 8MB）")
    ap.add_argument("--skip-existing", action="store_true",
                    help="从日志当前末尾开始读，不重扫历史内容")
    ap.add_argument("--self-test", action="store_true",
                    help="内置冒烟：合成日志跑完成/崩溃/超时三态 + 过滤/crash-dir/截断/pid 边界")
    return ap


def main(argv=None):
    ap = build_parser()
    args = ap.parse_args(argv)

    if args.self_test:
        return self_test()

    # ---- 参数校验（退出码 64，不占用三态）----
    if args.timeout <= 0:
        ap.error("--timeout 必须为正数")
    if args.interval <= 0:
        ap.error("--interval 必须为正数")
    if args.stall_timeout < 0:
        ap.error("--stall-timeout 不能为负")
    if args.max_bytes_per_poll <= 0:
        ap.error("--max-bytes-per-poll 必须为正数")
    if not args.complete_marker:
        ap.error("至少需要一个 --complete-marker")
    if not args.crash_marker and not args.crash_dir:
        ap.error("--crash-marker 与 --crash-dir 至少配置一项，否则崩溃不可观测")
    if args.no_ignore_substr:
        args.ignore_substr = []

    args.interval = min(args.interval, 60.0)  # 间隔封顶，防手滑配置把监控拖成休眠
    if not args.log:
        args.log = ["/tmp/chaos_master.log"]
    if not args.result:
        args.result = args.log[0] + ".monitor.json"

    monitor = ChaosMonitor(args)
    return monitor.run()


if __name__ == "__main__":
    sys.exit(main())
