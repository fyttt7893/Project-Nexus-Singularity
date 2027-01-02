#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""test_dual_judge.py — dual_end_judge.py 真实客户端 GUI 判定回归（SA-3.2，Round 3）。

锁定 SA-1.4 落地的 V9.7 红线 1 行为：
  1. real_client_gui_assert 双通道（runner 退出码 == 0 且 JSON verdict == PASS）+
     四断言独立复验（proof==1 / screenshot==1 且 shotBytes>50000 /
     fatalMarkers==0 / crashReports==0）；JSON 缺失 = 无证据 = 未验证；
     旧/残缺 JSON（仅 verdict+reason）只判失败、不抛异常。
  2. 宿主判定链位置：HOST_REAL_CLIENT_GUI_FAILED 位于 BASE-VERSION 断言之后、
     副轨 GUI 注入判定与客户端模组失败之前；负面门禁仍最高优先级。
  3. negative_gate_scan 把 gui_real/real_client_gui.out 与
     gui_real/game/crash-reports 纳入槽位级负面门禁扫描面。
  4. summary.json 全量重建：旧 dual_*.json 无 realClientGui 字段 -> 视为未验证
     （realClientGuiFailedHosts 列出），不得放行。
  5. SA-5.9（SA-3.4 REQUEST #2）探测完成度：roundSummary=false 或 ABSENT_FROM_REPORT
     占比 >50%（严格；恰 50% 不触发）-> HOST_PROBE_INCOMPLETE（exit 1），位于
     BASE-VERSION 之后、CLIENT_FAILURES 之前；负面门禁 / 服务端崩 / BASE-VERSION
     失败仍优先；证据面（realClientGui / guiProof / jointCounts）照常记账。

纯标准库 unittest；全部用合成 stage，不启动任何游戏进程：
    python3 -m unittest scripts/test_dual_judge.py -v
"""
import json
import os
import shutil
import subprocess
import sys
import tempfile
import unittest

SCRIPTS = os.path.dirname(os.path.abspath(__file__))
if SCRIPTS not in sys.path:
    sys.path.insert(0, SCRIPTS)

import dual_end_judge as judge  # noqa: E402
import gate_literals as gates  # noqa: E402

JUDGE_PY = os.path.join(SCRIPTS, "dual_end_judge.py")
HOST = "1.21.1"
MOD = "mod-a.jar"
# 副轨 gui/gui.out 四特征标记齐全的合法输出
GUI_OUT_OK = "\n".join(gates.GUI_PROOF_MARKERS) + "\n"


# ---------------------------------------------------------------- 合成数据
def write(path, text):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8") as f:
        f.write(text)


def write_json(path, obj):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8") as f:
        json.dump(obj, f, ensure_ascii=False, indent=1)


def pass_json(**overrides):
    """real_client_gui_test.sh PASS 形态的判定 JSON（可按场景覆盖字段）。"""
    d = dict(verdict="PASS", proof=1, screenshot=1, shotBytes=123456, crashReports=0,
             fatalMarkers=0, mixinAppliedFoF=1, targetMissing=0, elapsedSec=60)
    d.update(overrides)
    return d


def build_stage(root, *, name="stage", host=HOST, base_detected=HOST, gui_out=GUI_OUT_OK,
                client_verdict="HOST_LOADED", server_verdict="NEXUS_LOADED",
                client_crash=False):
    """最小合法 stage（1 mod）：服务端 Done + BASE-VERSION 正确 + 客户端槽位正常 +
    副轨 GUI 四标记齐全 + gui_real/ 目录（判定 JSON 由各用例自行落盘）。
    name 用于在同一 root 下构建变体 stage（避免与 setUp 的默认 stage 混写）。
    client_crash=True 构造客户端槽位崩溃（env=standalone + 无 verdict，不触负面门禁）
    -> joint CLIENT_FAIL。"""
    stage = os.path.join(root, name)
    os.makedirs(os.path.join(stage, "gui_real"), exist_ok=True)
    write_json(os.path.join(root, "plan.json"), dict(
        modsetSource="synthetic", slotsPerHost=1,
        assets=dict(loaderJar=dict(path="dist/nexus-loader.jar"),
                    clientJar=dict(path="client.jar")),
        modset=[dict(idx=1, file=MOD, eco="forge", mc=host)]))
    write_json(os.path.join(stage, "nexus-report.json"), dict(artifacts=[
        dict(file=MOD, verdict=server_verdict, diagnostic="")]))
    write(os.path.join(stage, "nexus-loader.log"),
          "[NEXUS] %s%s (from launch-arg evidence in sun.java.command)\n"
          "%s: minecraft.jar manifest Implementation-Version\n"
          % (gates.BASE_VERSION_PREFIX, base_detected, gates.BASE_VERSION_EVIDENCE))
    write(os.path.join(stage, "server", "run.out"),
          '[Server] %s1.234s)! For help, type "help"\n' % gates.SERVER_DONE)
    # 客户端槽位 stage/client/01
    write(os.path.join(stage, "client", "01", "mod.txt"), MOD + "\n")
    if client_crash:
        write(os.path.join(stage, "client", "01", "harness.out"), "CLIENT-HARNESS env=standalone\n")
        write_json(os.path.join(stage, "client", "01", "client-harness-report.json"),
                   dict(mod=MOD, env="standalone", diagnostic="env detection failed"))
        write(os.path.join(stage, "client", "01", "exit.code"), "1\n")
    else:
        write(os.path.join(stage, "client", "01", "harness.out"),
              "%s\n%s%s\n" % (gates.CLIENT_ENV_LINE, gates.CLIENT_VERDICT_PREFIX, client_verdict))
        write_json(os.path.join(stage, "client", "01", "client-harness-report.json"),
                   dict(mod=MOD, verdict=client_verdict, env="client", diagnostic=""))
        write(os.path.join(stage, "client", "01", "exit.code"), "0\n")
    # 副轨 GUI 输出（空串 = GUI 注入无证据）
    write(os.path.join(stage, "gui", "gui.out"), gui_out)
    return stage


def build_multi_stage(root, name, files, reported, *, host=HOST, gui_out=GUI_OUT_OK,
                      client_crash=(), base_detected=None):
    """n 模组合成 stage（SA-5.9 占比边界 / 链序用）。

    files = 计划模组集；reported = 服务端 nexus-report.json 含判定的文件集，其余计划
    模组 -> ABSENT_FROM_REPORT；client_crash = 客户端槽位崩溃的文件集（-> CLIENT_FAIL）；
    base_detected 缺省 = host（传不同值构造 BASE-VERSION 断言失败）。
    plan 写 <root>/<name>-plan.json（多 stage 共存不互写）。"""
    stage = os.path.join(root, name)
    os.makedirs(os.path.join(stage, "gui_real"), exist_ok=True)
    plan = os.path.join(root, name + "-plan.json")
    write_json(plan, dict(
        modsetSource="synthetic", slotsPerHost=len(files),
        assets=dict(loaderJar=dict(path="dist/nexus-loader.jar"),
                    clientJar=dict(path="client.jar")),
        modset=[dict(idx=i + 1, file=f, eco="forge", mc=host)
                for i, f in enumerate(files)]))
    write_json(os.path.join(stage, "nexus-report.json"), dict(artifacts=[
        dict(file=f, verdict="NEXUS_LOADED", diagnostic="") for f in reported]))
    write(os.path.join(stage, "nexus-loader.log"),
          "[NEXUS] %s%s (from launch-arg evidence in sun.java.command)\n"
          "%s: minecraft.jar manifest Implementation-Version\n"
          % (gates.BASE_VERSION_PREFIX, base_detected or host, gates.BASE_VERSION_EVIDENCE))
    write(os.path.join(stage, "server", "run.out"),
          '[Server] %s1.234s)! For help, type "help"\n' % gates.SERVER_DONE)
    for i, f in enumerate(files):
        d = os.path.join(stage, "client", "%02d" % (i + 1))
        write(os.path.join(d, "mod.txt"), f + "\n")
        if f in client_crash:
            write(os.path.join(d, "harness.out"), "CLIENT-HARNESS env=standalone\n")
            write_json(os.path.join(d, "client-harness-report.json"),
                       dict(mod=f, env="standalone", diagnostic="env detection failed"))
            write(os.path.join(d, "exit.code"), "1\n")
        else:
            write(os.path.join(d, "harness.out"),
                  "%s\n%sHOST_LOADED\n" % (gates.CLIENT_ENV_LINE, gates.CLIENT_VERDICT_PREFIX))
            write_json(os.path.join(d, "client-harness-report.json"),
                       dict(mod=f, verdict="HOST_LOADED", env="client", diagnostic=""))
            write(os.path.join(d, "exit.code"), "0\n")
    write(os.path.join(stage, "gui", "gui.out"), gui_out)
    return stage, plan


def real_json_path(stage):
    return os.path.join(stage, judge.REAL_GUI_DIR, judge.REAL_GUI_JSON)


def run_judge(stage, out, plan, *, host=HOST, extra=()):
    """以真实 CLI 跑 judge（子进程，锁定参数兼容 + 退出码契约）。

    SA-5.9 后 --round-summary 参与宿主判定：缺省补 --round-summary 1（探测已完成），
    场景可用 extra=["--round-summary", "0"] 覆盖（argparse 后值优先）。"""
    cmd = [sys.executable, JUDGE_PY, "--host", host, "--stage", stage,
           "--plan", plan, "--out", out, "--round-summary", "1"] + list(extra)
    return subprocess.run(cmd, capture_output=True, text=True, cwd=os.path.dirname(SCRIPTS))


class _StageCase(unittest.TestCase):
    def setUp(self):
        self.root = tempfile.mkdtemp(prefix="sa32_judge_")
        self.addCleanup(shutil.rmtree, self.root, True)
        self.stage = build_stage(self.root)
        self.plan = os.path.join(self.root, "plan.json")
        self.out = os.path.join(self.root, "out")

    def assert_single_failure(self, rec, label):
        """四断言独立性：仅一个失败且指向指定红线编号。"""
        self.assertFalse(rec["assertOk"])
        self.assertEqual(len(rec["failures"]), 1, rec["failures"])
        self.assertIn(label, rec["failures"][0])


# ================================================================ 1. real_client_gui_assert
class RealClientGuiAssertTests(_StageCase):
    """V9.7 红线 1 双通道 + 四断言独立复验（8 场景 + 边界）。"""

    def test_pass_all_channels_and_assertions(self):
        write_json(real_json_path(self.stage), pass_json())
        rec = judge.real_client_gui_assert(self.stage, None, "0")
        self.assertTrue(rec["assertOk"], rec["failures"])
        self.assertEqual(rec["failures"], [])
        self.assertTrue(rec["present"])
        self.assertEqual(rec["runnerExitCode"], 0)
        self.assertEqual(rec["verdict"], "PASS")
        self.assertEqual((rec["proof"], rec["screenshot"], rec["shotBytes"]), (1, 1, 123456))
        self.assertEqual((rec["fatalMarkers"], rec["crashReports"]), (0, 0))
        self.assertEqual(rec["minShotBytes"], 50000)
        self.assertEqual(rec["json"], real_json_path(self.stage))  # 缺省路径 = <stage>/gui_real/real_client_gui.json

    def test_verdict_failed(self):
        write_json(real_json_path(self.stage), pass_json(verdict="FAILED", reason="no [NEXUS-GUI-PROOF] in real client log"))
        rec = judge.real_client_gui_assert(self.stage, None, "1")
        self.assertFalse(rec["assertOk"])
        self.assertTrue(any("verdict=" in f and "!= PASS" in f for f in rec["failures"]))
        self.assertTrue(any("no [NEXUS-GUI-PROOF]" in f for f in rec["failures"]))  # reason 透传
        self.assertTrue(any("退出码" in f for f in rec["failures"]))  # runner 通道同时记账

    def test_json_missing_is_unverified(self):
        rec = judge.real_client_gui_assert(self.stage, None, "2")
        self.assertFalse(rec["present"])
        self.assertFalse(rec["assertOk"])
        self.assertEqual(len(rec["failures"]), 1)
        self.assertIn("gui_real/real_client_gui.json", rec["failures"][0])
        self.assertIn("未验证", rec["failures"][0])
        self.assertIsNone(rec["verdict"])

    def test_json_not_a_dict_treated_as_missing(self):
        write(real_json_path(self.stage), "[1, 2, 3]\n")
        rec = judge.real_client_gui_assert(self.stage, None, "0")
        self.assertFalse(rec["present"])
        self.assertFalse(rec["assertOk"])

    def test_json_malformed_treated_as_missing(self):
        write(real_json_path(self.stage), '{"verdict": "PASS",,}')
        rec = judge.real_client_gui_assert(self.stage, None, "0")
        self.assertFalse(rec["present"])
        self.assertFalse(rec["assertOk"])

    def test_runner_rc_nonzero_even_if_json_pass(self):
        write_json(real_json_path(self.stage), pass_json())
        rec = judge.real_client_gui_assert(self.stage, None, "1")
        self.assert_single_failure(rec, "退出码")
        self.assertEqual(rec["runnerExitCode"], 1)
        self.assertTrue(rec["present"])
        self.assertEqual(rec["verdict"], "PASS")

    def test_runner_rc_invalid_string_is_not_zero(self):
        write_json(real_json_path(self.stage), pass_json())
        rec = judge.real_client_gui_assert(self.stage, None, "abc")
        self.assertIsNone(rec["runnerExitCode"])
        self.assert_single_failure(rec, "退出码")

    def test_proof_missing(self):
        write_json(real_json_path(self.stage), pass_json(proof=0))
        rec = judge.real_client_gui_assert(self.stage, None, "0")
        self.assert_single_failure(rec, "红线1(1)")

    def test_screenshot_too_small(self):
        write_json(real_json_path(self.stage), pass_json(shotBytes=2048))
        rec = judge.real_client_gui_assert(self.stage, None, "0")
        self.assert_single_failure(rec, "红线1(2)")

    def test_screenshot_boundary_is_strictly_greater_than_50000(self):
        write_json(real_json_path(self.stage), pass_json(shotBytes=judge.REAL_GUI_MIN_SHOT_BYTES))
        rec = judge.real_client_gui_assert(self.stage, None, "0")
        self.assert_single_failure(rec, "红线1(2)")
        write_json(real_json_path(self.stage), pass_json(shotBytes=judge.REAL_GUI_MIN_SHOT_BYTES + 1))
        self.assertTrue(judge.real_client_gui_assert(self.stage, None, "0")["assertOk"])

    def test_screenshot_flag_zero_even_if_bytes_large(self):
        write_json(real_json_path(self.stage), pass_json(screenshot=0))
        rec = judge.real_client_gui_assert(self.stage, None, "0")
        self.assert_single_failure(rec, "红线1(2)")

    def test_screenshot_bytes_non_int_rejected(self):
        for bad in ("123456", 123456.0, None, True):
            write_json(real_json_path(self.stage), pass_json(shotBytes=bad))
            rec = judge.real_client_gui_assert(self.stage, None, "0")
            self.assert_single_failure(rec, "红线1(2)")

    def test_crash_reports_nonempty(self):
        write_json(real_json_path(self.stage), pass_json(crashReports=1))
        rec = judge.real_client_gui_assert(self.stage, None, "0")
        self.assert_single_failure(rec, "红线1(4)")

    def test_crash_reports_missing_field_is_not_zero(self):
        write_json(real_json_path(self.stage), pass_json(crashReports=None))
        rec = judge.real_client_gui_assert(self.stage, None, "0")
        self.assert_single_failure(rec, "红线1(4)")

    def test_fatal_markers_present(self):
        write_json(real_json_path(self.stage), pass_json(fatalMarkers=2))
        rec = judge.real_client_gui_assert(self.stage, None, "0")
        self.assert_single_failure(rec, "红线1(3)")

    def test_old_json_with_verdict_only_is_tolerated_but_fails(self):
        """旧/残缺 JSON（无 proof/screenshot/... 字段）：不抛异常，四断言各自判失败。"""
        write_json(real_json_path(self.stage), dict(verdict="PASS"))
        rec = judge.real_client_gui_assert(self.stage, None, "0")
        self.assertFalse(rec["assertOk"])
        self.assertTrue(rec["present"])
        labels = [f for f in rec["failures"] if "红线1(" in f]
        self.assertEqual(sorted(f[:6] for f in labels),
                         ["红线1(1)", "红线1(2)", "红线1(3)", "红线1(4)"], rec["failures"])
        for k in ("proof", "screenshot", "shotBytes", "crashReports", "fatalMarkers"):
            self.assertIsNone(rec[k])

    def test_old_failed_json_shape_from_real_script_fail(self):
        """real_client_gui_test.sh fail() 实际写出的形态：{"verdict":"FAILED","reason":...}。"""
        write_json(real_json_path(self.stage), dict(verdict="FAILED", reason="real screenshot missing or <=50000 bytes"))
        rec = judge.real_client_gui_assert(self.stage, None, "1")
        self.assertFalse(rec["assertOk"])
        self.assertTrue(any("verdict=" in f and "real screenshot missing" in f for f in rec["failures"]))

    def test_all_failures_accumulate_independently(self):
        write_json(real_json_path(self.stage), pass_json(verdict="FAILED", proof=0, screenshot=0,
                                                          shotBytes=10, crashReports=3, fatalMarkers=1))
        rec = judge.real_client_gui_assert(self.stage, None, "2")
        self.assertFalse(rec["assertOk"])
        self.assertEqual(len(rec["failures"]), 6, rec["failures"])  # rc + verdict + 四断言

    def test_explicit_json_path_override(self):
        alt = os.path.join(self.root, "elsewhere", "verdict.json")
        write_json(alt, pass_json())
        write(real_json_path(self.stage), "garbage")  # 缺省路径即使损坏也不得影响显式路径
        rec = judge.real_client_gui_assert(self.stage, alt, "0")
        self.assertTrue(rec["assertOk"], rec["failures"])
        self.assertEqual(rec["json"], alt)
        rec2 = judge.real_client_gui_assert(self.stage, os.path.join(self.root, "nope.json"), "0")
        self.assertFalse(rec2["assertOk"])
        self.assertIn("nope.json", rec2["failures"][0])

    def test_result_record_is_json_serializable(self):
        write_json(real_json_path(self.stage), pass_json())
        rec = judge.real_client_gui_assert(self.stage, None, "0")
        json.dumps(rec)  # 写入 dual_<host>.json 的字段必须可序列化


# ================================================================ 2. 宿主判定链位置
class HostVerdictChainTests(_StageCase):
    """HOST_REAL_CLIENT_GUI_FAILED 在判定链中的位置（BASE-VERSION 之后）+ 退出码。"""

    def _result(self, host=HOST):
        with open(os.path.join(self.out, "dual_%s.json" % host), encoding="utf-8") as f:
            return json.load(f)

    def test_host_ok_when_real_gui_pass(self):
        write_json(real_json_path(self.stage), pass_json())
        p = run_judge(self.stage, self.out, self.plan)
        self.assertEqual(p.returncode, 0, p.stderr + p.stdout)
        self.assertEqual(self._result()["verdict"], "HOST_OK")
        self.assertIn("REAL-CLIENT-GUI: PASS", p.stdout)
        self.assertTrue(self._result()["realClientGui"]["assertOk"])

    def test_real_gui_failed_when_json_missing(self):
        p = run_judge(self.stage, self.out, self.plan, extra=["--real-client-gui-rc", "2"])
        self.assertEqual(p.returncode, 1, p.stdout)
        self.assertEqual(self._result()["verdict"], "HOST_REAL_CLIENT_GUI_FAILED")
        self.assertIn("REAL-CLIENT-GUI: FAIL", p.stdout)

    def test_real_gui_failed_when_runner_rc_nonzero_despite_pass_json(self):
        write_json(real_json_path(self.stage), pass_json())
        p = run_judge(self.stage, self.out, self.plan, extra=["--real-client-gui-rc", "1"])
        self.assertEqual(p.returncode, 1)
        self.assertEqual(self._result()["verdict"], "HOST_REAL_CLIENT_GUI_FAILED")

    def test_real_gui_failed_when_json_says_failed(self):
        write_json(real_json_path(self.stage), pass_json(verdict="FAILED", reason="crash-reports/ non-empty", crashReports=1))
        p = run_judge(self.stage, self.out, self.plan, extra=["--real-client-gui-rc", "1"])
        self.assertEqual(p.returncode, 1)
        self.assertEqual(self._result()["verdict"], "HOST_REAL_CLIENT_GUI_FAILED")
        self.assertTrue(any("红线1(4)" in f for f in self._result()["realClientGui"]["failures"]))

    def test_real_gui_flag_path_override(self):
        alt = os.path.join(self.root, "alt.json")
        write_json(alt, pass_json())
        p = run_judge(self.stage, self.out, self.plan, extra=["--real-client-gui-json", alt])
        self.assertEqual(p.returncode, 0, p.stdout)
        self.assertEqual(self._result()["realClientGui"]["json"], alt)

    # ---- 链序：BASE-VERSION 断言在前（失败时压过真实客户端 GUI 判定）
    def test_base_version_mismatch_takes_precedence_over_real_gui(self):
        stage = build_stage(self.root, name="stage_bvm", base_detected="1.20.4")
        p = run_judge(stage, self.out, self.plan)  # 无 JSON -> real gui 未验证
        self.assertEqual(p.returncode, 1)
        r = self._result()
        self.assertEqual(r["verdict"], "HOST_BASE_VERSION_MISMATCH")
        self.assertFalse(r["realClientGui"]["assertOk"])  # 仍记录证据面，只是不决定 verdict
        self.assertFalse(r["baseVersionAssertOk"])

    def test_base_version_ok_then_real_gui_decides(self):
        write_json(real_json_path(self.stage), pass_json())
        p = run_judge(self.stage, self.out, self.plan)  # BASE-VERSION OK + real gui PASS
        self.assertEqual(p.returncode, 0)
        self.assertEqual(self._result()["verdict"], "HOST_OK")

    # ---- 链序：真实客户端 GUI 判定在副轨 GUI 注入判定之前
    def test_real_gui_failed_precedes_gui_injection_missing(self):
        stage = build_stage(self.root, name="stage_gui0", gui_out="")  # 副轨无证据
        p = run_judge(stage, self.out, self.plan)                         # 主轨亦无 JSON
        self.assertEqual(p.returncode, 1)
        self.assertEqual(self._result()["verdict"], "HOST_REAL_CLIENT_GUI_FAILED")
        self.assertFalse(self._result()["guiProof"]["assertOk"])  # 副轨缺失仍记账

    def test_real_gui_failed_precedes_gui_ok_flag_zero(self):
        write_json(real_json_path(self.stage), pass_json(verdict="FAILED"))
        p = run_judge(self.stage, self.out, self.plan, extra=["--gui-ok", "0"])
        self.assertEqual(p.returncode, 1)
        self.assertEqual(self._result()["verdict"], "HOST_REAL_CLIENT_GUI_FAILED")

    def test_gui_injection_missing_when_real_gui_passes(self):
        stage = build_stage(self.root, name="stage_gui0", gui_out="")
        write_json(real_json_path(stage), pass_json())
        p = run_judge(stage, self.out, self.plan)
        self.assertEqual(p.returncode, 1)
        self.assertEqual(self._result()["verdict"], "HOST_GUI_INJECTION_MISSING")

    # ---- 链序：真实客户端 GUI 判定在客户端模组失败之前
    def test_real_gui_failed_precedes_client_failures(self):
        stage = build_stage(self.root, name="stage_clic", client_crash=True)
        p = run_judge(stage, self.out, self.plan)
        self.assertEqual(p.returncode, 1)
        r = self._result()
        self.assertEqual(r["verdict"], "HOST_REAL_CLIENT_GUI_FAILED")
        self.assertEqual(r["jointCounts"], {"CLIENT_FAIL": 1})

    def test_client_failures_when_real_gui_passes(self):
        stage = build_stage(self.root, name="stage_clic", client_crash=True)
        write_json(real_json_path(stage), pass_json())
        p = run_judge(stage, self.out, self.plan)
        self.assertEqual(p.returncode, 1)
        self.assertEqual(self._result()["verdict"], "HOST_CLIENT_FAILURES")

    # ---- 链序：负面门禁 / 服务端崩溃仍最高优先级
    def test_negative_gate_precedes_real_gui(self):
        write_json(real_json_path(self.stage), pass_json())  # JSON 伪装 PASS
        write(os.path.join(self.stage, judge.REAL_GUI_DIR, judge.REAL_GUI_OUT),
              "[NEXUS] Env=CLIENT\njava.lang.VerifyError: Bad type on operand stack\n")
        p = run_judge(self.stage, self.out, self.plan)
        self.assertEqual(p.returncode, 10)
        r = self._result()
        self.assertEqual(r["verdict"], "HOST_NEGATIVE_GATE")
        self.assertTrue(r["negativeGate"]["tripped"])
        self.assertIn(judge.REAL_GUI_DIR, r["negativeGate"]["slotHits"])
        self.assertIn(gates.NEGATIVE_GATE_TRIPPED_PREFIX, p.stdout)

    def test_server_crash_precedes_real_gui(self):
        write_json(real_json_path(self.stage), pass_json())
        p = run_judge(self.stage, self.out, self.plan, extra=["--server-done", "0"])
        self.assertEqual(p.returncode, 1)
        self.assertEqual(self._result()["verdict"], "HOST_SERVER_CRASH")


# ================================================================ 3. summary.json 旧结果容错
class SummaryRebuildTests(_StageCase):
    def test_old_dual_json_without_real_client_gui_field_is_not_whitelisted(self):
        old = os.path.join(self.out, "dual_1.20.4.json")
        write_json(old, dict(
            host="1.20.4", slots=1, verdict="HOST_OK",
            server=dict(reachedDone=True, roundSummary=False,
                        baseVersion=dict(expected="1.20.4", detected="1.20.4", assertOk=True),
                        verdictCounts={"NEXUS_LOADED": 1}),
            client=dict(verdictCounts={"HOST_LOADED": 1}),
            jointCounts={"DUAL_OK": 1}))
        write_json(real_json_path(self.stage), pass_json())
        p = run_judge(self.stage, self.out, self.plan)
        self.assertEqual(p.returncode, 0, p.stdout)
        with open(os.path.join(self.out, "summary.json"), encoding="utf-8") as f:
            s = json.load(f)
        self.assertEqual(s["hosts"], 2)
        self.assertEqual(s["realClientGuiFailedHosts"], ["1.20.4"])
        self.assertTrue(s["perHost"][HOST]["realClientGuiOk"])
        self.assertFalse(s["perHost"]["1.20.4"]["realClientGuiOk"])

    def test_summary_lists_failed_real_gui_host(self):
        p = run_judge(self.stage, self.out, self.plan)  # JSON 缺失
        self.assertEqual(p.returncode, 1)
        with open(os.path.join(self.out, "summary.json"), encoding="utf-8") as f:
            s = json.load(f)
        self.assertEqual(s["realClientGuiFailedHosts"], [HOST])
        self.assertEqual(s["perHost"][HOST]["hostVerdict"], "HOST_REAL_CLIENT_GUI_FAILED")


# ================================================================ 4. negative_gate_scan 对 gui_real 的扫描
class NegativeGateScanGuiRealTests(_StageCase):
    def _scan(self):
        return judge.negative_gate_scan(self.stage)

    def test_clean_gui_real_dir_no_reasons(self):
        write(os.path.join(self.stage, judge.REAL_GUI_DIR, judge.REAL_GUI_OUT),
              "[NEXUS] Env=CLIENT\n[NEXUS-GUI-PROOF] TitleScreen init() injected successfully\n")
        os.makedirs(os.path.join(self.stage, judge.REAL_GUI_DIR, "game", "crash-reports"))
        reasons, hits = self._scan()
        self.assertEqual(reasons, [])
        self.assertEqual(hits, {})

    def test_gui_real_out_absent_is_not_a_hit(self):
        reasons, hits = self._scan()
        self.assertEqual(reasons, [])
        self.assertEqual(hits, {})

    def test_gui_real_out_verify_error_hits(self):
        write(os.path.join(self.stage, judge.REAL_GUI_DIR, judge.REAL_GUI_OUT),
              "...\njava.lang.%s: Bad type on operand stack\n" % gates.VERIFY_ERROR)
        reasons, hits = self._scan()
        self.assertEqual(reasons, ["%s: %s in %s" % (judge.REAL_GUI_DIR, gates.VERIFY_ERROR, judge.REAL_GUI_OUT)])
        self.assertEqual(list(hits), [judge.REAL_GUI_DIR])

    def test_gui_real_out_application_error_hits(self):
        write(os.path.join(self.stage, judge.REAL_GUI_DIR, judge.REAL_GUI_OUT),
              "[CLIENT] %s\n" % gates.APPLICATION_ERROR)
        reasons, hits = self._scan()
        self.assertEqual(reasons, ["%s: %s in %s" % (judge.REAL_GUI_DIR, gates.APPLICATION_ERROR, judge.REAL_GUI_OUT)])

    def test_gui_real_out_both_markers_two_hits(self):
        write(os.path.join(self.stage, judge.REAL_GUI_DIR, judge.REAL_GUI_OUT),
              "%s\n%s\n" % (gates.VERIFY_ERROR, gates.APPLICATION_ERROR))
        reasons, hits = self._scan()
        self.assertEqual(len(reasons), 2)
        self.assertEqual(len(hits[judge.REAL_GUI_DIR]), 2)

    def test_gui_real_game_crash_reports_nonempty_hits(self):
        cr = os.path.join(self.stage, judge.REAL_GUI_DIR, "game", "crash-reports")
        write(os.path.join(cr, "crash-2024-01-01_00.00.00-client.txt"), "Description:boom\n")
        reasons, hits = self._scan()
        self.assertEqual(reasons, ["%s/game/crash-reports: crash-reports non-empty (1 files)" % judge.REAL_GUI_DIR])
        self.assertIn("%s/game/crash-reports" % judge.REAL_GUI_DIR, hits)

    def test_gui_real_game_crash_reports_empty_dir_ok(self):
        os.makedirs(os.path.join(self.stage, judge.REAL_GUI_DIR, "game", "crash-reports"))
        self.assertEqual(self._scan(), ([], {}))

    def test_gui_real_crash_reports_dir_absent_ok(self):
        self.assertEqual(self._scan(), ([], {}))

    def test_side_track_gui_out_still_scanned(self):
        """回归：扩展扫描面不得丢失既有 gui/gui.out 槽位。"""
        write(os.path.join(self.stage, "gui", "gui.out"), GUI_OUT_OK + gates.VERIFY_ERROR + "\n")
        reasons, hits = self._scan()
        self.assertEqual(reasons, ["gui: %s in gui.out" % gates.VERIFY_ERROR])
        self.assertIn("gui", hits)

    def test_scan_slots_are_stage_relative(self):
        write(os.path.join(self.stage, judge.REAL_GUI_DIR, judge.REAL_GUI_OUT), gates.APPLICATION_ERROR + "\n")
        _, hits = self._scan()
        for slot in hits:
            self.assertFalse(os.path.isabs(slot))


# ================================================================ 5. SA-5.9 探测完成度（HOST_PROBE_INCOMPLETE）
class ProbeIncompleteTests(unittest.TestCase):
    """SA-5.9（SA-3.4 REQUEST #2）：roundSummary=false 或 ABSENT_FROM_REPORT 占比 > 50%
    -> HOST_PROBE_INCOMPLETE（exit 1），位于 BASE-VERSION 之后、CLIENT_FAILURES 之前；
    负面门禁 / 服务端崩 / BASE-VERSION 失败仍优先；下游证据面照常记账。"""

    def setUp(self):
        self.root = tempfile.mkdtemp(prefix="sa59_judge_")
        self.addCleanup(shutil.rmtree, self.root, True)
        self.out = os.path.join(self.root, "out")

    def _result(self, host=HOST):
        with open(os.path.join(self.out, "dual_%s.json" % host), encoding="utf-8") as f:
            return json.load(f)

    def _pass_gui(self, stage):
        write_json(real_json_path(stage), pass_json())

    # ---- 通道 (1)：roundSummary=false
    def test_round_summary_false_is_probe_incomplete(self):
        """SA-3.4 实证形态：报告齐全 + 真实 GUI PASS，但无 NEXUS-ROUND-SUMMARY。"""
        stage, plan = build_multi_stage(self.root, "s1", [MOD], [MOD])
        self._pass_gui(stage)
        p = run_judge(stage, self.out, plan, extra=["--round-summary", "0"])
        self.assertEqual(p.returncode, 1, p.stdout)
        r = self._result()
        self.assertEqual(r["verdict"], "HOST_PROBE_INCOMPLETE")
        pc = r["probeCompleteness"]
        self.assertTrue(pc["incomplete"])
        self.assertFalse(pc["roundSummary"])
        self.assertEqual((pc["absentCount"], pc["totalMods"], pc["absentRatio"]), (0, 1, 0.0))
        self.assertTrue(any(gates.ROUND_SUMMARY in x for x in pc["reasons"]), pc["reasons"])
        self.assertIn("PROBE-COMPLETENESS: INCOMPLETE", p.stdout)
        # 下游证据面仍照常记账（真实客户端 GUI PASS / joint DUAL_OK），只是不决定 verdict
        self.assertTrue(r["realClientGui"]["assertOk"])
        self.assertEqual(r["jointCounts"], {"DUAL_OK": 1})

    def test_round_summary_true_with_full_report_is_ok(self):
        stage, plan = build_multi_stage(self.root, "s2", [MOD], [MOD])
        self._pass_gui(stage)
        p = run_judge(stage, self.out, plan)  # run_judge 缺省 --round-summary 1
        self.assertEqual(p.returncode, 0, p.stdout)
        r = self._result()
        self.assertEqual(r["verdict"], "HOST_OK")
        self.assertFalse(r["probeCompleteness"]["incomplete"])
        self.assertEqual(r["probeCompleteness"]["reasons"], [])
        self.assertIn("PROBE-COMPLETENESS: OK", p.stdout)

    def test_cli_default_round_summary_is_incomplete(self):
        """--round-summary 缺省 0 = 无收尾证据 = fail-closed（runner 必须显式传 1）。"""
        stage, plan = build_multi_stage(self.root, "s3", [MOD], [MOD])
        self._pass_gui(stage)
        cmd = [sys.executable, JUDGE_PY, "--host", HOST, "--stage", stage,
               "--plan", plan, "--out", self.out]
        p = subprocess.run(cmd, capture_output=True, text=True, cwd=os.path.dirname(SCRIPTS))
        self.assertEqual(p.returncode, 1, p.stdout)
        self.assertEqual(self._result()["verdict"], "HOST_PROBE_INCOMPLETE")

    # ---- 通道 (2)：ABSENT_FROM_REPORT 占比（roundSummary=true 时独立触发）
    def test_absent_ratio_exactly_50_percent_is_not_incomplete(self):
        files = ["mod-a.jar", "mod-b.jar"]
        stage, plan = build_multi_stage(self.root, "s50", files, files[:1])  # 1/2 ABSENT
        self._pass_gui(stage)
        p = run_judge(stage, self.out, plan)
        self.assertEqual(p.returncode, 0, p.stdout)
        r = self._result()
        self.assertEqual(r["verdict"], "HOST_OK")  # 恰 50% 不触发，交给 per-mod 判定面
        pc = r["probeCompleteness"]
        self.assertFalse(pc["incomplete"])
        self.assertEqual((pc["absentCount"], pc["totalMods"], pc["absentRatio"]), (1, 2, 0.5))
        self.assertEqual(r["jointCounts"], {"CLIENT_ONLY": 1, "DUAL_OK": 1})

    def test_absent_ratio_51_percent_is_incomplete(self):
        files = ["m%02d.jar" % i for i in range(100)]
        stage, plan = build_multi_stage(self.root, "s51", files, files[:49])  # 51/100 ABSENT
        self._pass_gui(stage)
        p = run_judge(stage, self.out, plan)
        self.assertEqual(p.returncode, 1, p.stdout)
        r = self._result()
        self.assertEqual(r["verdict"], "HOST_PROBE_INCOMPLETE")
        pc = r["probeCompleteness"]
        self.assertTrue(pc["incomplete"])
        self.assertEqual((pc["absentCount"], pc["totalMods"]), (51, 100))
        self.assertTrue(pc["roundSummary"])  # roundSummary=true 时占比通道独立触发
        self.assertTrue(any("51.0%" in x and "51/100" in x for x in pc["reasons"]), pc["reasons"])
        self.assertEqual(len(pc["absentFiles"]), 51)

    def test_sa34_shape_all_absent_plus_no_round_summary(self):
        """SA-3.4 实证：4 槽全 ABSENT + roundSummary=false -> 两条原因同时记账。"""
        files = ["forge-%d.jar" % i for i in range(1, 5)]
        stage, plan = build_multi_stage(self.root, "s4", files, [])  # 空报告
        self._pass_gui(stage)
        p = run_judge(stage, self.out, plan, extra=["--round-summary", "0"])
        self.assertEqual(p.returncode, 1, p.stdout)
        r = self._result()
        self.assertEqual(r["verdict"], "HOST_PROBE_INCOMPLETE")
        pc = r["probeCompleteness"]
        self.assertEqual(len(pc["reasons"]), 2, pc["reasons"])
        self.assertEqual((pc["absentCount"], pc["totalMods"]), (4, 4))
        self.assertEqual(r["jointCounts"], {"CLIENT_ONLY": 4})  # 不再被折叠成 HOST_OK

    def test_report_artifact_with_empty_verdict_counts_as_absent(self):
        """artifact 在场但 verdict 为空 = 无判定，同样计入 ABSENT 占比（1/1 = 100%）。"""
        stage, plan = build_multi_stage(self.root, "s5", [MOD], [])
        write_json(os.path.join(stage, "nexus-report.json"),
                   dict(artifacts=[dict(file=MOD, verdict="", diagnostic="")]))
        self._pass_gui(stage)
        p = run_judge(stage, self.out, plan)
        self.assertEqual(p.returncode, 1, p.stdout)
        self.assertEqual(self._result()["verdict"], "HOST_PROBE_INCOMPLETE")
        self.assertEqual(self._result()["probeCompleteness"]["absentFiles"], [MOD])

    # ---- 链序：BASE-VERSION 之后、CLIENT_FAILURES 之前
    def test_probe_incomplete_precedes_client_failures(self):
        files = ["mod-a.jar", "mod-b.jar"]
        stage, plan = build_multi_stage(self.root, "s6", files, files,
                                        client_crash=files[:1])
        self._pass_gui(stage)
        p = run_judge(stage, self.out, plan, extra=["--round-summary", "0"])
        self.assertEqual(p.returncode, 1, p.stdout)
        r = self._result()
        self.assertEqual(r["verdict"], "HOST_PROBE_INCOMPLETE")  # 不是 HOST_CLIENT_FAILURES
        self.assertEqual(r["jointCounts"], {"CLIENT_FAIL": 1, "DUAL_OK": 1})  # 失败仍记账

    def test_probe_incomplete_precedes_real_gui_and_gui_injection(self):
        stage, plan = build_multi_stage(self.root, "s7", [MOD], [MOD], gui_out="")
        p = run_judge(stage, self.out, plan, extra=["--round-summary", "0"])  # 亦无 real gui JSON
        self.assertEqual(p.returncode, 1, p.stdout)
        r = self._result()
        self.assertEqual(r["verdict"], "HOST_PROBE_INCOMPLETE")
        self.assertFalse(r["realClientGui"]["assertOk"])  # 证据面照常记账
        self.assertFalse(r["guiProof"]["assertOk"])

    def test_base_version_mismatch_precedes_probe_incomplete(self):
        stage, plan = build_multi_stage(self.root, "s8", [MOD], [], base_detected="1.20.4")
        p = run_judge(stage, self.out, plan, extra=["--round-summary", "0"])
        self.assertEqual(p.returncode, 1, p.stdout)
        r = self._result()
        self.assertEqual(r["verdict"], "HOST_BASE_VERSION_MISMATCH")
        self.assertFalse(r["baseVersionAssertOk"])
        self.assertTrue(r["probeCompleteness"]["incomplete"])  # 仍记账

    def test_server_crash_precedes_probe_incomplete(self):
        stage, plan = build_multi_stage(self.root, "s9", [MOD], [])
        p = run_judge(stage, self.out, plan,
                      extra=["--server-done", "0", "--round-summary", "0"])
        self.assertEqual(p.returncode, 1, p.stdout)
        r = self._result()
        self.assertEqual(r["verdict"], "HOST_SERVER_CRASH")
        self.assertTrue(r["probeCompleteness"]["incomplete"])

    def test_negative_gate_precedes_probe_incomplete(self):
        stage, plan = build_multi_stage(self.root, "s10", [MOD], [])
        self._pass_gui(stage)
        write(os.path.join(stage, judge.REAL_GUI_DIR, judge.REAL_GUI_OUT),
              "java.lang.%s: Bad type on operand stack\n" % gates.VERIFY_ERROR)
        p = run_judge(stage, self.out, plan, extra=["--round-summary", "0"])
        self.assertEqual(p.returncode, 10, p.stdout)
        r = self._result()
        self.assertEqual(r["verdict"], "HOST_NEGATIVE_GATE")
        self.assertTrue(r["probeCompleteness"]["incomplete"])

    # ---- summary.json 与纯函数边界
    def test_summary_lists_probe_incomplete_host(self):
        stage, plan = build_multi_stage(self.root, "s11", [MOD], [MOD])
        self._pass_gui(stage)
        p = run_judge(stage, self.out, plan, extra=["--round-summary", "0"])
        self.assertEqual(p.returncode, 1, p.stdout)
        with open(os.path.join(self.out, "summary.json"), encoding="utf-8") as f:
            s = json.load(f)
        self.assertEqual(s["probeIncompleteHosts"], [HOST])
        self.assertTrue(s["perHost"][HOST]["probeIncomplete"])
        self.assertEqual(s["perHost"][HOST]["hostVerdict"], "HOST_PROBE_INCOMPLETE")

    def test_probe_completeness_unit_boundaries(self):
        mods = [dict(file="a.jar"), dict(file="b.jar")]
        self.assertTrue(judge.probe_completeness(mods, {"a.jar": dict(verdict="NEXUS_LOADED")},
                                                 "0")["incomplete"])  # roundSummary 单独触发
        rec = judge.probe_completeness(mods, {"a.jar": dict(verdict="NEXUS_LOADED")}, "1")
        self.assertFalse(rec["incomplete"])                            # 1/2 = 50% 不触发
        self.assertEqual(rec["absentRatio"], 0.5)
        rec = judge.probe_completeness(mods, {"a.jar": dict(verdict=None)}, "1")
        self.assertTrue(rec["incomplete"])                             # verdict=None = 无判定
        self.assertEqual(rec["absentFiles"], ["a.jar", "b.jar"])
        self.assertEqual(judge.probe_completeness([], {}, "1")["absentRatio"], 0.0)
        self.assertEqual(judge.ABSENT_INCOMPLETE_RATIO, 0.5)


if __name__ == "__main__":
    unittest.main()
