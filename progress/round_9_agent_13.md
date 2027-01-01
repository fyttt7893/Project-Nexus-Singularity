# Round 9 — Agent 13 (SA-9.13, R9-13) modpack 第三批真跑

- STATUS: DONE（含一项数据面重大事故）
- 2027-01-01 16:04–16:20 UTC · 纯运行型（未改脚本/源码；禁 git/pkill 遵守；仅 JVM 探测 harness）

## 执行形态与数据面事故（首要发现）
- **modpack 7z 分卷已丢失**：upload/ 仅剩 4.2MB，mods.7z.001~.007（337MB：Beta 1.7.4 PRE3.1.zip 46 jar +
  BetaHorizonsPack-alpha-0.0.11.zip 24 jar + 内嵌插件/zip 服 Mod）与 /tmp/nexus_modpack 历史 extracted/ 均被清理，
  全盘无副本。→ 98 槽清单中 **b174+BH 94 槽不可重跑**，指定「R5-7 未覆盖 BH/b174 槽」无法执行。
- 可用真语料 = data/heavy_pool 8 件 standalone（= 98 槽台账 0091–0098 同源）：跑
  `bash scripts/modpack_test_runner.sh --mods-dir /home/z/my-project/nexus-main/data/heavy_pool --depscan --limit 16 -j 1`
  （16 上限实得 8 槽；-j 1 串行让 CPU 给混沌二轮）。注意 --mods-dir 相对路径会致 per-slot .wd 拷贝失败 rc=2
  （20270101_161201 作废 run 实证），必须绝对路径（20270101_161227 有效 run）。
- 内核基线 dist/nexus-loader.jar 15:59（round_8 后）。证据浓缩 /tmp/r9a13_evidence/（20 文件）。

## 8 槽结果（FUNCTIONAL 1 / FAILED 7；台账槽号=98 编号）

| 台账槽 | 名称 | 批次 | 结果 | verdict / 诊断 top 行 |
|----|------|------|------|----------------------|
| 0091 | BTWMod4-B0000003.zip | **新槽** | FAILED rc=1 [NO-ENTRYPOINT] | RECOGNIZED_ISOLATED: no entrypoint in metadata（…no mixins declared — library/container jar）；DROPIN-DETECTED 1 net/minecraft 替换类 [client/Minecraft] |
| 0092 | MITE-1.6.4-R196.zip | **新槽** | FAILED rc=1 [NO-ENTRYPOINT] | 同上；patch-intent [client/main/Main, server/MinecraftServer] |
| 0093 | Morph-1.12.2-7.2.1.jar | 复验 | FAILED rc=1 [预期FAILED:缺依赖] | ISOLATED_PROBED: NCDFE fml/common/event/**FMLServerStoppingEvent**（Class.getMethods 反射扫主类 @EntrypointInvoker:261） |
| 0094 | Morph-1.16.5-10.2.1.jar | 复验 | FAILED rc=1 | ISOLATED_PROBED: ITE ← NCDFE fml/event/server/**FMLServerStoppedEvent**（SYNTHETIC-PRELOAD Morph$1 + ichunutil ConfigBase 桩均已真实执行后才撞） |
| 0095 | PortalGun-1.10.2-6.0.1-fix-1.jar | 复验 | FAILED rc=1 [预期FAILED:缺依赖] | 同 0093：NCDFE FMLServerStoppingEvent |
| 0096 | PortalGun-1.12.2-7.1.0.jar | 复验 | FAILED rc=1 [预期FAILED:缺依赖] | 同 0093：NCDFE FMLServerStoppingEvent |
| 0097 | SRParasites-1.12.2v1.9.21.jar | 复验 | **FUNCTIONAL rc=0** | NEXUS_LOADED: SRPMain -> instantiated——R5-7 FAILED（NCDFE FMLPostInitializationEvent）→ **R6-11 桩实证翻绿** |
| 0098 | slimefun-united-4.10-alpha.jar | 复验 | FAILED rc=1 | ISOLATED_PROBED: ITE ← NPE `org.bukkit.Server.getLogger()` because "server" is null（DoughLogger clinit）——R5-7 根因3 在客户端探测路径仍开 |

summary：selected=8/8 executed=8 functional=1 failed=7（预期FAILED:缺依赖=3 / NO-ENTRYPOINT=2 / needs_fix=2）；depscan missing_deps=3（morph/portalgun ← ichunutil, mcmod.info 声明）。

## 修复效果核验（round_6-8 新预期对照）
- ✅ R6-11 FMLPostInitializationEvent 桩：SRParasites 翻绿；Morph/PortalGun 家族失败层整体前移一层（PostInit NCDFE → ServerStopping/Stopped NCDFE）。
- ✅ R8-9 合成类可见性：Morph-1.16.5 出现 SYNTHETIC-PRELOAD Morph$1/MorphEvent$1 定义成功；ichunutil ConfigBase 桩行为执行。
- ❌ 新断点 A（**split-kernel-api.py 丢类**，R8-9 已有前科）：src/net/minecraftforge/fml/event/server/FMLServerStoppedEvent.java 与 fml/common/event/FMLServerStoppedEvent.java 均在 src，但 dist 两 jar 均无（loader jar fml/common/event 仅 4 类，api jar fml/event/server 仅 2 类）→ 0094 卡壳即此。
- ❌ 新断点 B（桩面缺口）：fml/common/event/**FMLServerStoppingEvent** src 也不存在（1.12.x 字节码方法表扫描必经）→ 0093/0095/0096 卡壳。
- ❌ Bukkit 客户端探测路径仍未绑 Server 桩（Bukkit.setServer 仅 BukkitKernel L64 服务端调用）→ 0098 原样复现 R5-7 根因 3。

## Round 10 攻坚清单建议（按杠杆）
1. **（数据面，最高优，主代理）恢复 modpack 语料**：重传 mods.7z.001~.007 或两嵌套包 zip（b174 46 jar + BH 24 jar + 6 插件 + 14 zip 服 Mod）——否则 94 槽永久失联，modpack 验收面只剩 standalone 8 槽。
2. **FML 生命周期事件桩补全 + split 修复**：①新建 fml/common/event/FMLServerStoppingEvent；②修 split-kernel-api.py 丢类（fml/event/server/FMLServerStoppedEvent、fml/common/event/FMLServerStoppedEvent 等入 jar 断言）→ 0093–0096 四槽候选直接推进（预期下一层=真 ichunutil/宿主面）。
3. **Bukkit 客户端探测 Server 桩绑定**（ClientHarness 探测前 Bukkit.setServer(最小桩)，或 DoughLogger 类 ILogger 前置）→ 0098 翻绿候选 + R5-7 插件簇（DontEatYet/NaturalGiants/NaturalHumans）同理受益。
4. BTW/MITE（0091/0092）：legacy-classdump 整包覆盖型，需 beta 客户端 Main 注入语义（类 b174 方案），维持 R4-14 修复杠杆建议。

## REQUESTS
1. （主代理）数据恢复派单见上 1；建议仓库外备份 modpack 7z（本轮事故证明 upload/ 会被清）。
2. （runner owner，低优）--mods-dir 相对路径在 per-slot .wd 下静默错位（rc=2 mod jar not found）——建议启动时 resolve 绝对路径或 die。
3. 台账对齐：本批 8 槽中 6 槽为 R5-7 已跑槽的修复后复验（非新增覆盖）；「第三批新槽」实得 2 槽（0091/0092），受数据事故所限。

## 进展日志
- 16:04 建文件；16:09–16:13 侦察：R5-7/R4-14 清单 + round_8 修复面 + 全盘数据排查（7z 分卷丢失定论）。
- 16:12 干跑确认 0 分卷 → 裁定 heavy_pool 形态；16:12:01 首跑（相对路径 rc=2×8 作废）→ 16:12:27 绝对路径有效跑 8 槽。
- 16:15–16:20 诊断归纳（jar 内容勘验：loader/api 两 jar FML 面缺口定位）+ 证据浓缩 /tmp/r9a13_evidence/。
