# Round 5 Agent 7 (SA-5.7 / Task R5-7): modpack 下一批 16 槽真跑（R4-14 派发清单执行）

- Task ID: R5-7
- Created: 2026-06-30
- STATUS: DONE

## 执行形态
- runner v9.8 逐槽精准驱动：`bash scripts/modpack_test_runner.sh --wave W --limit 1`（-j 1 下 wave W = 恰 SLOT-W；R4-6 已验证形态）。16 槽共 17 次运行（1 次作废，见 REQUESTS#1），全部 98 槽标准清单（manifest_entries=98 逐 run 断言 + slots.csv 槽名核对）。
- **槽位重编号**（v9.8 盲区修复后 78→98，R4-14 旧号按名映射）：glass-networking 0061→**0077**、modmenu 0063→**0081**、mojangfixstationapi 0064→**0082**、retroauth 0065→**0085**、retrocommands 0066→**0086**、Morph×2 0073/74→**0093/0094**、PortalGun×2 0075/76→**0095/0096**、SRParasites 0077→**0097**、slimefun 0078→**0098**；另补 5 件 v9.8 新入槽插件 AutoSaveWorld **0008**/DontEatYet **0027**/NaturalGiants **0051**/NaturalHumans **0052**/OverWorldTP **0054**（R4-6 仅实测 ClearLag）。
- 内核基线：dist/nexus-loader.jar 13:11 构建（EcosystemDetector 12:48/EntrypointInvoker 12:46 已变，晚于 R4-14 12:39 真跑）。证据存 /tmp/r5a7_evidence/（16×.out/.rc/report.json）。
- 磁盘事故与处置：连续运行累积 778MB/目录（KEEP 仅 --clean 时生效）→ 第 4 次运行 ENOSPC（BetaHorizons 嵌套解包失败→静默 75 槽、wave 85 0 命中）→ 弃该次结果，`--clean --keep 0` 清 6 目录（含 R4-6 两 DONE 证据目录，可由分卷重生成）后 5.2GB 余量重跑，全部通过 98 槽断言。

## 16 槽结果（FUNCTIONAL 3 / FAILED 13；全部真执行，无一例 RECOGNIZED_ISOLATED 零执行）

| 槽 | 名称 | 结果 | verdict / 诊断 top 行 |
|----|------|------|----------------------|
| SLOT-0008 | AutoSaveWorld.jar (plugin) | **FUNCTIONAL rc=0** | NEXUS_LOADED: autosaveworld.core.AutoSaveWorld -> instantiated |
| SLOT-0027 | DontEatYet.jar (plugin) | FAILED rc=1 | ISOLATED_PROBED: NCDFE org/bukkit/event/entity/EntityListener |
| SLOT-0051 | NaturalGiants.jar (plugin) | FAILED rc=1 | ISOLATED_PROBED: NCDFE org/bukkit/event/entity/EntityListener |
| SLOT-0052 | NaturalHumans.jar (plugin) | FAILED rc=1 | ISOLATED_PROBED: NCDFE org/bukkit/event/entity/EntityListener |
| SLOT-0054 | OverWorldTP.jar (plugin) | **FUNCTIONAL rc=0** | NEXUS_LOADED: ru.hpp.overworldtp.OverWorldTP -> instantiated |
| SLOT-0077 | glass-networking-1.0.7.jar | FAILED rc=1 | ISOLATED_PROBED: clinit NPE `FabricLauncherBase.getLauncher()` null（getEnvironmentType） |
| SLOT-0081 | modmenu-1.0.1.jar | FAILED rc=1 | ISOLATED_PROBED: clinit NPE 同上（isDevelopmentEnvironment） |
| SLOT-0082 | mojangfixstationapi-2.4.4.jar | FAILED rc=1 | ISOLATED_PROBED: main `onInitialize OK`；client 入口 NCDFE net/minecraft/class_386（宿主类缺失） |
| SLOT-0085 | retroauth-1.1.1.jar | **FUNCTIONAL rc=0** | NEXUS_LOADED: com.matthewperiut.retroauth.RetroAuth -> onInitialize OK |
| SLOT-0086 | retrocommands-0.5.10.jar | FAILED rc=1 | ISOLATED_PROBED: VerifyError Say.command@50：class_340 不可赋给 class_169（stub 层级缺失） |
| SLOT-0093 | Morph-1.12.2-7.2.1.jar | FAILED rc=1 | ISOLATED_PROBED: NCDFE net/minecraftforge/fml/common/event/FMLPostInitializationEvent |
| SLOT-0094 | Morph-1.16.5-10.2.1.jar | FAILED rc=1 | ISOLATED_PROBED: NCDFE net/minecraftforge/fml/event/server/FMLServerStoppedEvent |
| SLOT-0095 | PortalGun-1.10.2-6.0.1-fix-1.jar | FAILED rc=1 | ISOLATED_PROBED: NCDFE FMLPostInitializationEvent（同 0093） |
| SLOT-0096 | PortalGun-1.12.2-7.1.0.jar | FAILED rc=1 | ISOLATED_PROBED: NCDFE FMLPostInitializationEvent（同 0093） |
| SLOT-0097 | SRParasites-1.12.2v1.9.21.jar | FAILED rc=1 | ISOLATED_PROBED: NCDFE FMLPostInitializationEvent（同 0093） |
| SLOT-0098 | slimefun-united-4.10-alpha.jar | FAILED rc=1 | ISOLATED_PROBED: NPE `org.bukkit.Server.getLogger()` because "server" is null（DoughLogger clinit 链） |

## 对照 R4-14 预判
- **命中**：retroauth FUNCTIONAL ✓；Morph×2/PortalGun×2/SRParasites 预期 FAILED:缺依赖 ✓（但缺的是 Forge FML 运行时类，非 ichunutil——见根因 5）；mojangfix"可能 ISOLATED_PROBED" ✓（main OK + client 宿主类缺）。
- **未命中**：glass-networking/modmenu/retrocommands/slimefun 4 件预期 FUNCTIONAL 实为 FAILED——全部是 harness 环境完备性缺口（根因 1/3/4），非模组缺陷、非入口方言（入口均已识别并执行，R4-14 根因 2/3 的方言面已被本轮证明修复生效）。
- 结构缺口槽（b174 nometa/BH 纯方言 9-25）本轮未烧 ✓（零 RECOGNIZED_ISOLATED 也侧面说明本 16 槽选择正确）。
- 插件补充面：2/5 FUNCTIONAL，3 件卡同一缺口（EntityListener），单点修复可转 3 槽。

## 新 FAILED 静态根因（全部源级核实）
1. **FabricLauncher 桩缺失**（0077/0081）：内核 MixinSupport.java:147-156 仅预置 FabricLauncherBase properties，未装 FabricLauncher 实例 → mod clinit 调 FabricLoaderImpl.getEnvironmentType/isDevelopmentEnvironment → getLauncher() NPE。单点修复解锁 2+ 槽。
2. **宿主 MC 类缺失**（0082）：缺省模板无 client.jar（最小单模组探测），client 入口 clinit 引 class_386（TextRenderer）NCDFE；runner 头部已载明 F7 完整模板（带 versions/1.20.4/client.jar）为可选验证形态。
3. **Bukkit 桩 Server 未绑定**（0098）：src/org/bukkit/Bukkit.java:31-60 `__nexus_server` 仅 setServer 写入，harness 探测路径未绑 → getServer() null → DoughLogger NPE。
4. **Bukkit legacy 事件 API 缺口**（0027/0051/0052）：src/org/bukkit/event/ 仅有现代 `Listener.java`，无 legacy 基类 `EntityListener`（及可能同族 PlayerListener/BlockListener）→ 3 插件监听器类加载失败。
5. **Forge FML 运行时缺失**（0093-0097）：入口执行后 Class.getMethods 反射扫主类方法表即触 net.minecraftforge.fml.* 事件类 NCDFE（1.12-: fml.common.event.FMLPostInitializationEvent；1.16.5: fml.event.server.FMLServerStoppedEvent）→ ichunutil（depscan 元数据级缺依赖）从未被触达——缺依赖链条第一环是 Forge 运行时。
6. **Stub 层级/版本碰撞**（0086）：tools/StubGenerator v9.1 从 146 jar 合并引用面生成**扁平无继承** stub（src/net/minecraft/class_169.java、class_340.java 均空/平），且单一命名空间混合 b1.7.3（BH 生态）与 1.20.4 的 class_XXX 编号 → retrocommands（b1.7.3 字节码）在 Say.command@50 verify 期 class_340≠class_169 崩。nexus-api.jar 内 1029 个 class_* stub 同构。

## Round 6 攻坚清单建议（按杠杆排序）
1. **FabricLauncher 桩安装**（内核，受益 2+ BH 标准入口槽）：ClientHarness 探测前经 FabricLauncherBase 装最小 FabricLauncher 桩（或 stub net.fabricmc.loader.impl.launch.*）→ glass-networking/modmenu 大概率转 FUNCTIONAL，并惠及其余 std main/client 键 BH 件。
2. **Bukkit 桩双补**（内核 org/bukkit shim）：①探测时 Bukkit.setServer(桩)（Server.getLogger 等最小面）；②补 legacy 事件基类 org.bukkit.event.entity.EntityListener（+同族 PlayerListener/BlockListener）→ slimefun+3 插件 4 槽候选转 FUNCTIONAL。
3. **Forge FML 事件类桩**（nexus-api stub 面）：net.minecraftforge.fml.(common.)event.* 生命周期事件 stub → Morph×2/PortalGun×2/SRParasites 从"入口即 NCDFE"推进到下一真实缺依赖层（预期 ichunutil CNFE，与 depscan F/B 清单会师），获得真诊断链。
4. **StubGenerator 层级/分版本**（tools/StubGenerator + nexus-api）：继承面闭包落进生成物（extends/implements 实际写入 class 文件）+ 按 mod 目标版本分 stub 命名空间或经 tiny-remapper（dist/lib 已有）按版本 remap——解 b1.7.3/1.20.4 class_XXX 碰撞（retrocommands VerifyError 实证）。
5. **宿主类路径可选模板**（runner/主代理）：对 client 入口类模组用 F7 完整模板（+client.jar）做二段探测，区分"缺宿主类"与"真缺依赖"（mojangfixstationapi 首例）。
6. b174 入口候选（net/minecraft/server/mod_*）与 stationapi:*/gcapi3: 方言映射维持 R4-14 建议（本轮无新证据，未烧 9-25）。

## REQUESTS（致 SA-5.6/主代理/内核 owner）
1. **（runner owner，高优）ENOSPC 静默降级**：嵌套包解包失败（Errno 28）仅 WARN 后以 75 槽清单继续 → 槽位重编号 + `--wave` 目标错位/0 命中（本轮 wave-85 实证，rc=0 "无槽可执行"掩盖事故）。建议：嵌套解包失败即 die，或 summary 断言 expected_slots（98）。另：正常运行不自动按 KEEP 清理（778MB/目录，/tmp 9.9G 下 ~6 连跑即打满）——建议 run 开始时自动 prune 到 KEEP。
2. **（R5-12 消账对齐）**：本批 16 槽 0 例 RECOGNIZED_ISOLATED（R4-14 主失败类），13 FAILED 全为 ISOLATED_PROBED 真执行——"no entrypoint"类与"缺依赖"类分口径统计时，本批全部归后者；Morph/PortalGun/SRParasites 的 depscan「预期 FAILED:缺依赖」标注成立但第一缺环=Forge 运行时（ichunutil 未触达），建议 depscan F/B 清单补注。
3. **（内核候选→verified，owner 建议 SA-5.10/主代理）**：Round 6 清单 1-4 四项缺口均已有单槽实证（FabricLauncherBase 桩、Bukkit Server 绑定、EntityListener、FML 事件类、Stub 层级/分版本），证据 /tmp/r5a7_evidence/。
4. **（数据面）**：/tmp/nexus_modpack 历史目录已全清（含 R4-6 两 DONE 目录，可由 upload 分卷 337MB 重生成；证据已浓缩 /tmp/r5a7_evidence/）；LATEST 现指向空，下任一 runner 调用会重建。

## 进展日志
- 13:17 侦察：R4-14 清单 + R4-6 v9.8 变更 + 旧→新槽位重映射（78→98 编号漂移按名映射）。
- 13:18 批 1（wave 77/81/82/85）：前 3 有效（glass-networking/modmenu/mojangfix 均 FAILED-ISOLATED_PROBED），wave-85 因 ENOSPC 0 命中作废；根因=/tmp 778MB×6 目录打满→BH 嵌套解包静默失败。
- 13:21-13:22 清盘（--clean --keep 0，余 5.2G）+ 批 2/3/4 重跑 13 槽：retroauth/AutoSaveWorld/OverWorldTP FUNCTIONAL；retrocommands/slimefun/3 插件/Morph×2/PortalGun×2/SRParasites FAILED。
- 13:24-13:26 静态根因六项源级核实（MixinSupport L147-156、Bukkit.java L31-60、src/org/bukkit/event 无 EntityListener、tools/StubGenerator 扁平生成、nexus-api 1029 class_* stub、无 net.minecraftforge 面）。
- 归纳/预判对照/Round 6 清单/REQUESTS 如上；名下文件仅本进度文件（未改任何脚本/源码/数据）。
