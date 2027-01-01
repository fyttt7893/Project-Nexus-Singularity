# Round 5 Agent 9 (SA-5.9 / R5-9) — acceptance_v8.sh F7/全段断言健壮性复核

STATUS: DONE

## 断言复核矩阵（对 13:09 历史运行工件 logs/acceptance_run.out + nexus-loader.log 回放）
| 段 | 断言 | grep 形态 | 回放结果 | 备注 |
|---|---|---|---|---|
| [1] | server.jar SHA1 | python hashlib | 干跑 PASS | cached sha1-OK，无网络下载 |
| [3] | Done | -qF 'Done (' | 命中 "Done (1.028s)!" | 超时 240×2s=480s→改 90×2s=180s（boot 实测≈1s） |
| [4] | F7 side | -qF 'SIDE-DETECTION-CONFIRMED: env=server-dedicated' | PASS | 日志 "[RESULT] …SIDE-DETECTION-CONFIRMED: env=server-dedicated evidence=…" |
| [4] | F7 launch-arg | -qF 'launch-arg evidence in sun.java.command' | PASS | R3-1 字面量与 SideDetector.java:189 一致 |
| [4] | F7 dual-channel | -qF 'baseGameVersion=1.21.1' | PASS | NexusKernel.java:103 |
| [4] | F7 BASE-VERSION 精确 | 前缀字面剥离 | PASS "1.21.1 (from L4)"→BV=1.21.1 | 已加 nexus-loader.log 备用源 |
| [4] | F7 反向 standalone | -qF absent | PASS（未出现） | |
| [4] | F11 | -qF 'F11-TRANSPILER' | PASS | |
| [4] | F12 bridge | -qF 'F12-OPENGL-BRIDGE' | PASS | |
| [4] | F12 GL-MATRIX | -qF '[F12-GL-MATRIX]' + 自检 JVM 产物 | PASS | 自检重跑产出 survived/forwarded 两行 |
| [4] | **F7 presence mixins** | -qF 'presence mixins INSTALLED' | **MISS（唯一红）** | presenceApplicable(SERVER) 需 mojmapDedicatedVisible（MixinSupport.java:364-368）；1.21.1 obf 宿主 boot 期不可见→"presence config NOT registered"。耦合 SA-5.1 |
| [4b] | VerifyError/APPLICATION_ERROR | -qF 逐字面量 | PASS clean | |
| [4b] | crash-reports 空 | ls | PASS（0 文件） | 已补 [2] rm -rf server/crash-reports 防上轮残留假失败 |
| [5] | F10 E2E | python 探针 | PASS "SPOOF-NAME True" | 已加连接重试（网关绑定竞态假失败消除） |

契约面：汇总行/负面门禁摘要行格式未动；FATAL 串 "did not reach Done" 保留（chaos_monitor.py:723 匹配）；f10_e2e.out 打印格式未动（aggregate_v8 消费 'SPOOF-NAME True'）。

## 名下小修（仅 scripts/acceptance_v8.sh，全部 R5-9 标注）
1. check() FAIL 诊断增强：期望字面量 vs NOT FOUND + 目标文件 + 可复制 diag 命令（含 tail -50 提示）
2. BASE-VERSION FAIL 打印 expect/actual + diag；提取加 nexus-loader.log 备用源
3. 反向 standalone / [4b] 负面门禁 / crash-reports FAIL 各打印命中位置或 ls/tail 提示
4. Done 等待 90×2s（ACCEPT_DONE_WAIT_ITERS 可调回放大）；FATAL 打印期望字面量+等待时长+pid
5. [2] 清理补齐 server/crash-reports + F10 产物
6. [5] 探针 status_ping_retry（25565 3×2s / 25564 8×2s）+ FAIL 时 gateway.out tail 提示

## 验证
- bash -n OK；F10 python 段 py_compile OK
- [1] 资产段干跑：`server 1.21.1 cached sha1-OK` exit=0（未启动 server、无下载）
- [4]/[4b] 全段对现存日志干跑：A=10 B=1（唯一 FAIL=presence，符合预期，诊断输出实测）
- check() 三用例（PASS / FAIL+诊断 / 附加文件）实测正确

## SA-5.1 修复落地后一次通过 checklist
已绿（回放证实，与 SA-5.1 无耦合，落地后保持绿）：F7-side / F7-launch-arg / F7-baseGameVersion / F7-BASE-VERSION-exact / F7-no-standalone / F11 / F12-bridge / F12-GL-MATRIX / 负面门禁×2 / F10-E2E / Done 检测（11 项）。
变绿关键（需人工盯，13 项中唯一红）：
- F7 presence mixins INSTALLED —— 盯 ① boot 期 mojmap DedicatedServer 可见性，或捕获成功后补发该行（check 在 Done 后 grep，两时点均可）；② HostBridge.dedicatedServer() 由 "still null" 转非空；③ 修复不引入 VerifyError/crash-reports（负面门禁联动）。
环境盯点：JDK 回退链（tools/jdk21 在位✓）；首次跑宿主 jar 需网络（当前已缓存✓）；慢 CI 可 ACCEPT_DONE_WAIT_ITERS 放大 Done 窗口。

## REQUESTS
1. → SA-5.8（呼应）：master_test_runner_v8.sh:367 与 master_test_runner_v4.sh:224 `CMDS="list nexus-verify nexus diag …"` 未引号，"nexus diag" 拆成两条 → rcon.log 回显 ">>> nexus"/">>> diag"，verify_round.py 的 '>>> nexus diag' 证据必 MISS（RCON 功能证据假失败）。改数组+引号。acceptance_v8.sh 自身无 RCON 段，无此问题。
2. → SA-5.1：'presence mixins INSTALLED' 必须真实打印（boot 期可见 or 后期补发），否则 acceptance_v8 恒 FAIL（当前唯一红项即此）。
3. → aggregate_v8.py：正向证据（side_detection/base_game_version）只扫 results/acceptance_v8/acceptance_run.out，勿扫 master_v8.log——acceptance FAIL 行标签含 'baseGameVersion=1.21.1' 字面量子串，失败时聚合层有假阳风险。
4. → 主控：[3]/[6] `pkill -f "server.jar"` 会命中沙箱内并行 server.jar 进程（跨代理串扰）；建议 pid 定向+进程组杀。若 chaos 门禁需要 600s Done 窗口，跑验收时设 ACCEPT_DONE_WAIT_ITERS=300。
