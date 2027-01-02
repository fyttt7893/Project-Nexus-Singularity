# Round 5 — Agent 15 (SA-5.15) 门禁巡检（并行在途盯梢）

- Task ID: R5-15
- STATUS: DONE

## 任务清单与结果
1. ✅ 门禁全量巡检：bash scripts/code_review.sh exit 0，7/7 + 附加 [8][9] 全绿
2. ✅ FAIL 项处置：本轮 0 FAIL、0 小违例（六类全 0，无 MARKER/EMPTY_CTOR/UOE/LITERAL_BODY 可修项）
3. ✅ verify_docs：missing=0（checked=180；在途数值已被文档归属方同步，主代理无需回填）
4. ✅ SA-5.1 在改面 catch(Throwable) 边界只读复核：发现 2 处异常吞噬可伪装不可见（详见下节，已写 REQUESTS）
5. ✅ AST/coverage 快照：见下表（Round 5 在途值）

## 门禁结果表（bash scripts/code_review.sh，exit 0）
| # | 门禁 | 结果 | 详情 |
|---|------|------|------|
| 1/7 | 空壳检测 | PASS | 六类发现全 0 |
| 2/7 | TODO 检测 | PASS | 命中 0（注释感知） |
| 3/7 | AST 空方法体 | PASS | 三类全 0；ast_report.json 契约一致（files=7770） |
| 4/7 | ASM 手写注入 | PASS | 豁免 生成面 1 + mod 改写器 4；WARN 4 条全部 R2-15 复核 OK（0 待复核） |
| 5/7 | Mixin 目标可见性 | PASS | 14 目标可解析（mojmap=3/混淆表=10/src=1）；5 mixins.json 双向完备；插件门控齐备 |
| 6/7 | 文档一致性 | PASS | missing=0（checked=180） |
| 7/7 | 覆盖率 | PASS | 100.000%、empty=0（total=29962/7770 files；state 1508 + traced 25341 + handwritten 3113） |
| 附加8 | 终清 | PASS | files=0 |
| 附加9 | 继承图 | PASS | 2196 类自洽无环（gaps=2584 仅统计；map 已于 13:10 重生成，数值与 R4 一致） |
| 终态 | **CODE REVIEW: PASS 7/7（附加 [8]/[9] PASS）** | exit 0 | |

## AST/coverage 快照（Round 5 在途值，vs R4-15）
- files=7770（R4: 7728，+42）；六类：EMPTY_BODY/LITERAL_BODY/UOE/NOT_IMPL/MARKER/EMPTY_CTOR 全 0
- coverage=100.000%、empty=0；total=29962（R4: 29567，+395）= state 1508（+66）+ traced 25341（+33）+ handwritten 3113（+296）
- 漂移来源：Round 5 并行代理在途新增；ANALYSIS_REPORT.md:193 / DOCUMENTATION.md:288 已同步至
  29962/7770 全 [ok]（verify_docs checked 170→180，missing=0）→ 主代理集成时无需回填。

## SA-5.1 在改面 catch(Throwable) 边界复核（只读，NexusMixinService/TitleScreenConfigPlugin）
- 风险确证（obf 路径）：TitleScreenConfigPlugin.obfTargetForCurrentHost():130 与 hostVersion():113
  均为裸 catch(Throwable)→null 且零日志——宿主/上下文加载器在内层 jar（jij/nested）扫描抛
  非受检异常时，lookup【失败】与目标【不存在】不可区分，被静默折叠为「不可见」→ 版本化
  TitleScreen/DedicatedServer mixin 全部静默跳过（伪装成两者都不可见的"全部跳过"分支）。
- 边界不对称：shouldApplyMixin(:64/:76/:82) 直呼 hostResourceVisible（无 catch，异常→PREPARE
  崩溃=响亮），而同一调用在 obfTargetForCurrentHost(:128) 内被吞（=静默）——同源失败两种表现。
- getSideName(:271/:277) catch(Throwable ignored) ×2 零日志：非 CNFE 失败（如 LinkageError）
  会误判侧别并默认 SERVER，客户端 mixin 静默跳过（低危，探测语义）。
- 基线说明：hostResourceVisible 本身无 catch（正确）；JDK ClassLoader.getResourceAsStream 对
  IOException 自吞为 null（JDK 契约，天然不可见）；NexusClassLoader 未覆写资源查找面（URLClassLoader
  行为）。伪装风险仅来自覆写查找面的自定义宿主/上下文加载器（旧 Forge LaunchClassLoader 场景）。

## 变更文件
- progress/round_5_agent_15.md（本文件，唯一变更）。
- 无 src 修复（0 FAIL、0 小违例）；scripts/code_review.sh、tools/ 无需改动（无门禁 bug）。

## REQUESTS
1. [主代理/信息] 门禁 7/7 + [8][9] 全绿，verify_docs missing=0（checked 170→180 已在途同步）——无阻断项。
2. [SA-5.1] obfTargetForCurrentHost/hostVersion 的裸 catch(Throwable)→null 建议补 NexusLogger.warn（或
   debug）记录被吞异常并区分「不存在」与「查找失败」；同时统一 shouldApplyMixin 直呼路径与
   obfTargetForCurrentHost 内呼路径的异常边界（避免同源失败一半崩溃一半静默）。本轮只读复核，未代改。
3. [SA-5.1/低危] getSideName 两处 catch(Throwable ignored) 建议补 debug 日志，防侧别误判静默化。
