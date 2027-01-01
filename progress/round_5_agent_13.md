# Round 5 Agent 13 (SA-5.13) — Task R5-13 双端BOTH_FAIL报表

STATUS: DONE（收工 2027-01-01 13:30 UTC）

## 交付物
1. **scripts/chaos_monitor.py**（原 SA-4-8 无主，本轮直接增强）：
   - 新增 `--dual`：双端 BOTH_FAIL × NSME 亚族 × 修复状态 三维矩阵派发
     （只读 results/dual_end，混沌主线停摆期间可用；DUAL_FIX_STATUS 快照表）
   - `nsme_subfamily()`：NSME/NSFE/ICCE 亚族细分（规则对齐
     NsmeBridgeRegistry.classify；SRG_MEMBER/INTERMEDIARY_MEMBER/
     SIGNATURE_POLLUTION/MODLIB_API/BUKKIT_API/MOJMAP_ON_OBF，9/9 单测 PASS）
   - `--dispatch` NSME/NSFE 族附亚族分布行
   - 回归：py_compile OK；v95r2/v95_full 历史日志家族分布与 R4-8 基线一致
     （NSME×36/NSFE×6/NCDFE×15/OTHER×153；NSME 亚族 SRG×8/SIG_POLLUTION×4/
     MODLIB×9/BUKKIT×12/UNCLASSIFIED×3）；快照/watch 模式不回归。
2. **results/round6_dispatch_plan.md**：三维矩阵 + R6-1..R6-16 十六任务派发表
   （目标槽位族/攻坚点/预期收益槽数）+ 逐槽数字推演。

## 报表摘要（关键数字）
- 勘误 R4-2：已在树修复实为 **20 槽**（12 ichunutil + 4 SOUND_EVENTS +
  4 newEventChannel；R4-2 REQUEST #R4-2-4 "共 16" 系 12+4+4 笔误），树内逐项实证。
- 亚族 × 状态汇总（36 槽 server 根因口径）：MODLIB_API 22（16 已修/4 桥待消费/
  2 桥待消费+结构）；SIGNATURE_POLLUTION 4（已修）；SRG_MEMBER 4（2 数据源/
  2 已落位待复跑）；INTERMEDIARY_MEMBER / BUKKIT_API **双端面为 0**（混沌面
  BUKKIT_API×12，v95 实证）；非NSME族 6（Balm NCDFE 4 + Mekanism VE 2）。
- 推演：DUAL_OK 24 → **65/68（95.6%）** 现实可达（+20 复跑 / +6 桥桩 /
  +4 stage / +4 SRParasites 桩 / +4 1.21.1 harness / +3 create/Mekanism 中难项）；
  理论天花板 68/68。**硬缺口 3 槽**：create@24w06a（无快照 SRG 数据源→跨版
  mojmap 两段链 R6-7）+ Mekanism@1.20.4/24w06a（FullCanteenItemPredicate
  跨命名空间赋值 R6-10）。
- R4-2-1/-2（Builder.configure / Lazy.of 桩成员）**仍未消账**（本轮树内复核：
  Lazy.java 仅 get()，ForgeConfigSpec$Builder 无 configure）——R6-2/R6-3 承接。

## REQUESTS
1. 主代理 Round 6 采用 results/round6_dispatch_plan.md §2 十六任务表（R6-1
   dist 重建+复跑收割 +20 为首动作；R6-2/3 桩成员消账与 SA-5.3 接线配对）。
2. 复跑后刷新 chaos_monitor.py DUAL_FIX_STATUS 快照表（R6-15/16 承接——
   状态列为手工数据，防陈旧）。
3. 混沌面 BUKKIT_API×12 亚族在双端报表外——主线重启（SA-5.1 后）单独派发。
