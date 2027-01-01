# R7-3 主控 harness 自毁早停 (SA-7.3 | round7_plan R7-4)

## STATUS: DONE

## REQUESTS
- [x] 读 master_test_runner_v8.sh [5/8] 探测等待段（SUMMARY 等待循环 L300-306）
- [x] T1: grep 'premain failed' run.out 且 NEXUS-MOD=0 → 立即早停
- [x] T2: NEXUS-MOD 行数=0（nexus-loader.log+run.out 双源合计）且已等待 >300s → 早停
- [x] 早停动作：$RDIR/failures.txt（含 root-cause 摘要行：premain 行 + Caused by NCDFE 行）+ HARNESS-WIPEOUT 警示 + pkill server + 证据归档(run.out/nexus-loader.log/latest.log) + 全局 results/failures.txt 行 + continue 跳过 F8/RCON/双端
- [x] 连续 2 轮自毁（LAST_WIPEOUT_ROUND==ROUND-1）→ FATAL + 建议行（查 nexus-boot-failed.txt/白名单闭包门禁）+ exit 6 整体 abort
- [x] 语义保守：SUMMARY 出现即先 break；NEXUS-MOD>0 绝不早停
- [x] bash -n 通过；离线重放 7 用例全过；未执行主控（只改脚本）

## 实现记录
- 文件：scripts/master_test_runner_v8.sh（+60 行）。字面量 LIT_PREMAIN_FAILED/
  LIT_NEXUS_MOD 内联（名下文件纪律，src 锚点 NexusAgent.java:52 / NexusKernel.java:444）。
- 部署方式：写临时副本 + mv 原子改名（新 inode 311875）——运行中主控 pid 18224 的
  fd255 仍挂旧 inode，零干扰（在跑主线不受影响，新逻辑下次启动生效）。
- 采样节拍：前 3 拍逐拍（premain 栈 JVM 启动即落 run.out）+ 之后每 15 拍（~30s）。
- 重放证据：/tmp/wipeout_replay/（harness 有 pkill/sleep 安全桩；snippet 逐字提取自
  已部署脚本）。7 用例：H 健康/R1 历史归档→不触发；P NEXUS-MOD=5 部分探测→450 拍
  全程不触发（保守）；D premain 自灭→T1 立即（~2s）触发+根因行含 NCDFE nexus/core/
  Ecosystem；S 静默自灭→T2 于 ~330s 触发；C1 连续 2 轮→rc=6 FATAL abort；
  C2 自毁-健康-自毁→不 abort（严格连续语义）。
- 备份：/tmp/master_v8.sh.pre_r73.bak。
