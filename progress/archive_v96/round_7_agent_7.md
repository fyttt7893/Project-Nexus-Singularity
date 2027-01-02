# Round 7 Agent 7 (SA-7.7) — Task R7-7 chaos_monitor HARNESS-WIPEOUT 识别

STATUS: DONE（收工 2027-01-01 15:00 UTC）
Started: 2027-01-01 14:48 UTC
Scope: scripts/chaos_monitor.py 加自灭模式识别（round7_dispatch_plan R7-13）：
  快照单轮级 HARNESS-WIPEOUT 判定（probes=0 且 absent≥50% 且 NEXUS-MOD=0，
  口径对齐 SA-7.6 verify_round absent≥50% harness 级 FATAL）+ --watch 检出
  即鸣响（WIPED 轮次清单）+ 历史自灭/新健康双形态单测。全程只读
  /tmp/chaos_master.log 验证，零干预混沌主线（私有 --state，未碰盯梢共享状态）。

## 交付（全部在 scripts/chaos_monitor.py，名下文件）

1. **判定核心**（新增 §HARNESS-WIPEOUT 检测段）：
   - `RE_PROBES` 解析主控 [5/8] 回显 `probes summary: N` → round.probes
     （STATE_VERSION 1→2：v1 状态自动全量重扫，盯梢代理无感）
   - `round_nexusmod_count(rn)`：本轮 run.out 族归档 NEXUS-MOD 行数（首个存在
     来源优先，无归档=-1 不参判——防误报）
   - `wipeout_status()`：三判据缺一不可——probes=0 且 NEXUS-MOD=0 且
     ABSENT_FROM_REPORT/槽位 ≥ WIPEOUT_ABSENT_RATIO(50%，对齐 SA-7.6)
   - `wiped_rounds()` / `render_wipeout_alert()`：快照与鸣响共用
2. **快照**：置顶警示块（先于 run 细节）——每自灭轮一行统计 + 建议
   （① nexus-boot-failed.txt 落盘状态[R7-6 契约] ② 白名单闭包门禁自检
   [R7-2/R7-9] ③ 主控早停止损）；轮行 `⚠WIPED` 标记（probes=0 未齐判据时
   `⚠probes=0` 疑似标记）；--dispatch 加一行家族污染提示（自灭槽全计 OTHER）。
3. **--watch**：自灭新检出即鸣响（打印 WIPED 轮次清单，同轮不重复鸣响）。
4. **--self-test**：内置单测（fixture 全临时文件，不读真实日志/results）。

## 单测输出（18/18 PASS；py_compile OK）

```
$ python3 -m py_compile scripts/chaos_monitor.py && python3 scripts/chaos_monitor.py --self-test
PY_COMPILE_OK
── chaos_monitor --self-test（R7-7 HARNESS-WIPEOUT：历史自灭/新健康/边界）──
  [PASS] A1 自灭判定 = R01+R02 双轮
  [PASS] A2 统计面 probes=0/NEXUS-MOD=0/ABSENT 73/73
  [PASS] A3 在途轮（无 probes 行/无表）不误判
  [PASS] A4 快照置顶警示行
  [PASS] A5 轮行 ⚠WIPED ×2
  [PASS] A6 建议 nexus-boot-failed.txt 已落盘
  [PASS] A7 建议白名单闭包门禁
  [PASS] A8 dispatch 家族污染提示
  [PASS] A9 watch 鸣响 WIPED 清单
  [PASS] B1 健康形态零判定
  [PASS] B2 快照无 HARNESS-WIPEOUT/⚠WIPED
  [PASS] B3 计数面 F8/L35/X30 + F8/L29/X36
  [PASS] B4 watch 零鸣响
  [PASS] C1 absent 41%<50% 不触发
  [PASS] C2 NEXUS-MOD>0 不触发
  [PASS] C3 probes>0 不触发
  [PASS] C4 三边界全零判定
  [PASS] C5 轮行疑似标记（probes=0 未齐判据）
18/18 PASS ✅
```

- 场景 A：历史自灭 fixture（round7_dispatch_plan §1 R01/R02 描述构造：probes
  summary: 0 等满 900s + run.out 0 行 NEXUS-MOD + premain NCDFE Ecosystem 栈 +
  73/73 ABSENT_FROM_REPORT + F0/L0/X73/T73）→ R01+R02 双轮判定 ✓
- 场景 B：新健康形态（当前 /tmp/chaos_master.log R01/R02 实测：F8/L35/X30、
  F8/L29/X36，run.out NEXUS-MOD 71 行）→ 零判定、零标记 ✓
- 场景 C：三条边界（absent<50% / NEXUS-MOD>0 / probes>0）均不触发 ✓

## 只读实测（/tmp/chaos_master.log，零干预）

- 实时快照（私有 --state）：当前 run 6 轮在册——R01 F8/L35/X30、R02 F8/L29/X36、
  R03 F8/L35/X30、R05 F8/L36/X29 全健康（probes=1，无 HARNESS-WIPEOUT 误报）；
  state JSON 验证 round.probes 解析正确（{'01':1,'02':1,'03':1,'04':None,'05':1,'06':None}）。
- --watch 3 拍 smoke：循环无回归、健康形态零鸣响。
- watch 鸣响 e2e（staged fixture）：表到达拍置顶警示+⚠WIPED+🚨鸣响一次，
  后续拍不重复；表未达拍显示 ⚠probes=0 疑似标记。
- 实况备注（顺带观测，非本任务面）：R04 @1.18.2 有 FATAL "server did not
  reach Done in 600s"（no-done 超时，非自灭形态——三判据不齐，正确未判 WIPED）。

## REQUESTS

1. 主代理/盯梢代理：R6-13 盯梢态 v1→v2 全量重扫一次即自愈（无损，日志为源）；
   后续快照自动携带 HARNESS-WIPEOUT 置顶判定。
2. R7-6（premain 失败可见化）落盘 `nexus-boot-failed.txt` 后，建议行会自动
   显示 ✓已落盘+首行栈——契约已按该文件名对齐。
3. SA-7.6 verify_round 分级落地后，若其输出新增 harness 级 FATAL 行，可考虑
   在本工具加对应解析（当前三判据已闭环，非阻塞）。
