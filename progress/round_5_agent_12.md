# Round 5 · SA-5.12 · LOADED→FUNCTIONAL 转化路径分析（round_16 LOADED 58 分类）

- 代理：SA-5.12（Round 5）
- 拥有文件：`results/analysis/round5_loaded_uplift.md`（新建）+ 本进度文件
- 约束遵守：**零 git 操作、未改 src/scripts、未启动游戏**；分析脚本放仓库外 `~/sa512_work/scan.py`
- 入档时点：2027-01-02 09:xxZ

## STATUS

**DONE** — 对 round_16（73 槽，`host=1.21.1 proto=767`）的 58 个 LOADED 槽逐槽核对三类运行期证据（Brigadier 注册行 / 事件派发行 / plugins 数据文件 + RCON 回显），完成缺口分类与 (a) 类命令表。

### ANALYSIS（分类计数：58 = 9 + 20 + 29）

| 类别 | 计数 | 槽位 |
|---|---|---|
| (a) 命令已注册进宿主 Brigadier，RCON 未探针 / 负结果 | **9** | #53 #58 #61 Chunky、#57 #60 #64 LuckPerms、#55 ServerRedirect、#59 CoreProtect、#54 Slimefun |
| (b) 有事件监听 / 注册回调但无真实触发 | **20** | b-1 注册回调型 9：spark #2 #4 #18 #24、Jade #22、Mekanism #26、Carpet #30、WorldEdit #56 #63；b-2 游戏事件型 11：Clumps #1 #3 #17 #19 #28、AppleSkin #23、PortalGun #8 #9、Morph #10、SRParasites #12、fixture-autocontent #72 |
| (c) 无任何可观测行为面（只能 LOADED） | **29** | 纯 mixin/性能/客户端 21：lithium ×4、ferritecore ×2、sodium ×2、krypton ×2、memoryleakfix ×2、noisium ×2、alternate-current ×2、lazydfu、entityculling、c2me、dynamic-fps、starlight；库/fixture 7：qfapi、sharedlib v1/v2、fixture-mixina/b、fixture-sideclient、Literally-Nothing；jei 1 |

关键事实：
- verify.txt 的 "FUNCTIONAL 3" 全为 SANDBOXED（drop-in #6 #7 #67），**行为级 FUNCTIONAL = 0/73**；`BEHAVIOR-EVIDENCE rcon=0 / event=0 / data=0`。
- 本轮 Brigadier 实注册 11 条命令（全部 Bukkit 桥接）：`chunky`×2、`co`、`core`、`coreprotect`、`luckperms`、`serverredirect`、`fallbackserver`、`ifplayercanredirect`、`ifplayercannotredirect`、`slimefun`。Forge 侧 `RegisterCommandsEvent fired — mods registered 0 real command(s)`。
- RCON 实际到达插件 executor 3 次（`BukkitKernel dispatch: '<cmd>' -> <Plugin>.onCommand = true`：chunky / luckperms / serverredirect），全部被 verifier 判负：
  - DENIED 根因 = `HostCommandBridge.ConsoleSenderImpl.hasPermission()` 恒 `false`（`src/nexus/bukkit/HostCommandBridge.java:427-430`；`isOp()` 为 true）→ Bukkit `testPermission` 回权限文案。
  - EMPTY 根因 = LuckPerms 经 adventure `Component` 输出，不走 `sendMessage(String)` 桥；其输出在 latest.log（`[luckperms-command-executor] Running LuckPerms v5.5.95.`）而非 RCON 响应体。
- Forge 批次对全部模组只派发一次 `ServerAboutToStartEvent`/`RegisterCommandsEvent`，且在舱卸载之后（`unregisterAll purged 1 leaked handler(s)` 紧邻 `posted -> 0 handlers`）→ spark/Jade/Mekanism 的命令注册回调永无触发机会（b-1 根因）。
- 本轮真实写出的数据文件：`server/plugins/Chunky/config.yml` 78 B @08:23:46、`server/plugins/LuckPerms/luckperms-h2-v2.mv.db` 61440 B @08:24:13，均晚于启动锚点 08:23:14；round_16 归档无 plugins/ 故 (c) 未评估（SA-5.10 已补归档）。
- rcon.log 只落 6/9 条命令（`chunky version`/`lp info`/`serverredirect version` 未到服务端，无 traceback）。

### UPGRADE-LIST（(a) 类命令表，命令名取自 Brigadier 注册行）

| 槽 | 文件 | 命令 | 当前 | 前置条件 | 预期增益 |
|---|---|---|---|---|---|
| #54 | slimefun-united-4.10-alpha.jar | `slimefun` | NONE | 仅加入 `CMDS` 数组 + slots.cmd（plugin.yml 无 permission，输出走 sendMessage(String)） | +1（立即可做） |
| #53 #58 #61 | Chunky-1.3.146.jar ×2、Chunky-Bukkit-1.4.40.jar | `chunky`, `chunky version` | DENIED | 桥接 `hasPermission` 对控制台返回 true | +3 |
| #55 | ServerRedirect-Plugin-1.4.3.jar | `serverredirect version`, `fallbackserver`, `ifplayercanredirect`, `ifplayercannotredirect` | DENIED | 同上 | +1 |
| #59 | CoreProtect-CE-25.0.jar | `co`, `core`, `coreprotect` | NONE | 同上 **且** 把 plugin.yml 自定义文案 `You do not have permission to do that.` 加入 `RCON_NEGATIVE_BODIES`（否则现状下探针会假通过） | +1 |
| #57 #60 #64 | LuckPerms-Bukkit-5.5.95.jar ×3 | `luckperms`, `lp info` | EMPTY | adventure 输出桥接到 CommandSourceStack，或 verifier (a) 接受 `BukkitKernel dispatch … onCommand = true` 为分发证据 | +3 |

规模：仅补命令表 = **1**；加 1 行桥接修复 = **5**；全部 = **9**。另 (c) 路径（SA-5.10 归档 plugins/，下一轮起生效）可直接覆盖 Chunky ×3 + LuckPerms ×3 = 6 槽。(b-1) 内核时序修复后 spark ×4 + Jade + Mekanism 转为 (a)，再按同表探针可再 +5~6。

### REQUESTS

1. **src（HostCommandBridge.java:427-430）**：`ConsoleSenderImpl.hasPermission(String)` 对控制台应返回 true（Bukkit `ConsoleCommandSender` 语义：`isOp()=true` → `PermissibleBase` 全权限）——这是 Chunky ×3 / ServerRedirect / CoreProtect 的唯一卡点。
2. **src（HostCommandBridge 输出面）**：桥接 adventure `Component`/`sendMessage(Component)` 到 `CommandSourceStack.sendSystemMessage`，否则 LuckPerms 等 adventure 插件永远 EMPTY。
3. **scripts/verify_round.py**：`RCON_NEGATIVE_BODIES` 追加 CoreProtect 的 `You do not have permission to do that.`（通用化：任何含 "do not have permission" 的文案判 DENIED）；评估将 `BukkitKernel dispatch: '<cmd>' -> X.onCommand = true` 作为 (a) 的旁证（分发真实发生）。
4. **src（ForgeKernel 时序）**：在每个 Forge 舱存活期内派发 `RegisterCommandsEvent`（或在宿主捕获后再卸载舱），否则 spark/Jade/Mekanism 的命令面永远不可达。
5. **scripts/rcon_client.py**：逐条 flush + 异常落盘；排查 round_16 9 条命令只到 6 条、宿主只见 4 次 dispatch 的会话截断。
6. **harness**：轮前清理 `server/plugins/<id>/`（目录跨轮持久，仅靠锚点 mtime 过滤，存在跨轮残留风险）。
