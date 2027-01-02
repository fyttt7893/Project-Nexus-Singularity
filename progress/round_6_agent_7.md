# Round 6 · SA-6.7 · RegisterCommandsEvent 派发时机根修（spark/Jade/Mekanism 命令注册解锁）

- 代理：SA-6.7（Round 6）
- 拥有文件：`src/nexus/forge/ForgeKernel.java`、`src/nexus/core/NexusKernel.java`（仅 Forge 批次段）+ 本进度文件
- 约束遵守：**零 git 操作、未启动游戏、未手写 ASM 修改 net/minecraft 类**（冒烟宿主面桩全部在仓库外 `/home/z/sa6_7_smoke/`，纯 Java 源码编译，不入库）
- JDK：/home/z/my-project/tools/jdk21

## STATUS

**DONE** — RegisterCommandsEvent 派发时机根修落地（批次级幂等阶段，所有舱 buildLoader 完成后、任何 unload 前派发）+ 命令注册证据链 + 规定编译 EXIT=0 + 纯 JVM 冒烟 **22/22 PASS**（真实 `Jade-1.20.1-Forge-11.13.4.jar` + 合成 cmdmod 双舱批次）。

### 根因（SA-5.12 发现 + 本轮代码级定位）

- 旧实现唯一派发点在宿主生命周期等待器（`fireLifecycle`），而 `NexusKernel.runProbes` 逐舱 `finally` 对 forge 舱在 `loadMod` 后**立即** `loader.unload()`（verdict 仍 ISOLATED_PROBED 命中失败舱分支）——`NexusClassLoader.unload()` 第 1b 步把本舱在共享四总线（FORGE/NEOFORGE × game/MOD）的订阅全部 `unregisterAll` 清空并关闭 jar 句柄，**之后**批次收尾才派发 → mod 的 RegisterCommandsEvent 监听器已不存在 → `mods registered 0 real command(s)`。
- round_16 日志实证（results/round_16/nexus-loader.log）：08:23:33–08:23:46 逐舱 `unregisterAll purged N leaked handler(s) of unloaded bay` → 08:23:46.784 `stage=LOAD_REGISTRIES/LOAD_COMPLETE handlersExecuted=0` → 08:23:47.001 `RegisterCommandsEvent fired — mods registered 0 real command(s)`。
- 连带收益：批次级 LOAD_REGISTRIES / LOAD_COMPLETE 阶段此前同样在总线清空后投递（round_16 恒 NO_HANDLERS）；舱存活后真实到达 mod 监听器（冒烟中 Jade `FMLLoadCompleteEvent posted -> 1 handlers invoked`）。

## CHANGES

### 1. `src/nexus/forge/ForgeKernel.java`

- 新增 `STAGE_REGISTER_COMMANDS` 常量 + `registerCommandsStageFired`（AtomicBoolean）幂等标记。
- 新增 **`public int fireRegisterCommandsStage(Object dispatcher)`**：批次级 RegisterCommandsEvent 派发——
  - 时机契约：所有舱 buildLoader 完成后、任何 unload 前；三处触发点同一份代码（NexusKernel 批次收尾段经 awaitLifecycle 主动驱动 / fireLifecycle 宿主序内 / 纯 JVM 冒烟显式 dispatcher），`compareAndSet` 幂等——事件只投一份，命令不重复注册。
  - 事件携带宿主真实 Brigadier `CommandDispatcher`（brigadier 单副本加载，宿主/内核/mod 三面同一 Class 身份；mod 在处理器内 `getDispatcher().register(...)` 进入宿主真实分发链）。两代事件面（`net.minecraftforge.event.RegisterCommandsEvent` + `net.neoforged.neoforge.event.RegisterCommandsEvent`）各投一份。
  - 派发前后对 dispatcher 根节点快照，新增 literal 即 mod 真实注册的命令；更新 `commandsRegistered`。
  - 证据行（NexusLogger）：
    - `[FORGE] stage=REGISTER_COMMANDS mod=batch(N) commands=N [names] handlersExecuted=H verdict=OK|NO_HANDLERS`
    - 逐 mod 归属行（game-bus 执行增量 > 0）：`[FORGE] stage=REGISTER_COMMANDS mod=<id> handlers=N verdict=OK`
    - 保留既有 RESULT 行 `RegisterCommandsEvent fired — mods registered N real command(s) ...`。
  - TCCL = 最近加载舱、CURRENT_MOD = batch(N)（与其他批次级阶段同构）。
- `fireLifecycle`：原内联 RegisterCommands 块改为调用 `fireRegisterCommandsStage(dispatcher)`（批次收尾路径可能已先行派发——幂等跳过；宿主事件序 ServerAboutToStart → ServerStarting → REGISTER_COMMANDS → ServerStarted 不变）。
- `awaitLifecycle(long)`：**主动驱动**宿主生命周期——runBatchStages → 轮询宿主（server + dispatcher 就绪即同步 `fireLifecycle`，synchronized 幂等，与 waiter 线程竞争只投一份）→ latch 兜底（总时长仍受 timeoutMs 约束）。宿主永不到位（纯 JVM / mappings 缺失）保持旧语义：窗口耗尽返回 false。

### 2. `src/nexus/core/NexusKernel.java`（仅 Forge 批次段）

- 探测环 forge 分支：`forgeBayPinned = true`（加入 forgePending* 之后）。
- 逐舱 `finally`：pinned 舱**不 unload、不 close**（关 jar 句柄会断 handler 惰性类装载）——保持完全存活至批次收尾；未 pinned 舱行为分毫不变（R-02 失败舱卸载 / 成功舱 close）。
- 批次收尾段：`awaitLifecycle(240_000L)` 调用点不变，语义增强（注释更新）——宿主就绪即在本线程同步投递完整生命周期（REGISTER_COMMANDS 派发确定性先于下方逐舱 unload），随后按 verdict 统一卸载/保留。

### 行为变化备注

- forge 成功舱现在整舱存活（jar 句柄不关）直至 JVM 退出——命令执行期惰性装载需要（此前成功舱 close 后命令类装载会 NCDFE）；失败舱仍在批次收尾卸载，语义不变。
- 批次级注册表/加载完成阶段（SA-3.5）自此真实到达 mod 监听器（此前被同一卸舱时序清空）。

## COMPILE

```
$ /home/z/my-project/tools/jdk21/bin/javac -encoding UTF-8 -nowarn -proc:none \
    -cp "lib/*" -sourcepath src -d /tmp/sa6_7_classes \
    src/nexus/forge/ForgeKernel.java src/nexus/core/NexusKernel.java
EXIT=0   （仅 2 条既有 sun.misc.Unsafe 警告 + deprecated/unchecked Note，零 error）
```

下游单根复核：`ClientHarness.java`、`EntrypointInvoker.java` 各自单独编译 EXIT=0。
（观察项，与本次改动无关：ClientHarness+EntrypointInvoker **双根同编译**触发 `TranslationEngine.java:1646` 既有 javac 多根归因怪癖——该文件本轮未触碰，单根各自 0 错。）

## SMOKE（纯 JVM，不启动游戏；资产仓库外 `/home/z/sa6_7_smoke/`，日志 `smoke_final.log`）

驱动 `driver/src/Sa67Smoke.java`（真实链：`ModScanner.scanDeep` → `ForgeKernel.beginBatch(2)` → 双舱 `NexusClassLoader` + `loadMod` → `fireRegisterCommandsStage(真实 Brigadier CommandDispatcher)` → 断言 → 负对照）：

- 舱 1：合成 `cmdmod-1.0.0.jar`（@Mod 构造器内 `MinecraftForge.EVENT_BUS.addListener` 注册 RegisterCommandsEvent 监听，纯 brigadier 注册 `/sa67probe`）。
- 舱 2：**真实组件池 `Jade-1.20.1-Forge-11.13.4.jar`**（`@Mod snownee.jade.util.CommonProxy`，game-bus 监听 → `JadeServerCommand.register` 经 MC SRG API 构造 `/jade show|hide`）。
- 冒烟宿主面桩（仓库外，纯 Java）：`Commands.m_82127_/m_82129_ → 真实 brigadier`、`EntityArgument.m_91470_`、`CommandSourceStack.m_6761_`、`HitResult ← BlockHitResult/EntityHitResult` 真实继承链、`NetworkRegistry$ChannelBuilder.named` 链式修正（详见 REQUESTS #2）。

```
$ java -Xmx512m -cp "mcstubs/classes:driver/classes:/tmp/sa6_7_classes:dist/nexus-loader-fat.jar" \
    Sa67Smoke <Jade-1.20.1-Forge-11.13.4.jar> <cmdmod-1.0.0.jar>
JAVA_EXIT=0
SMOKE RESULT: PASS pass=22 fail=0
```

关键证据行（smoke_final.log）：

```
[INFO] ForgeEventBus[minecraftforge.EVENT_BUS]: RegisterCommandsEvent posted -> 2 handlers invoked (real dispatch)   # 双舱存活期真实分发
[RESULT] ForgeKernel: RegisterCommandsEvent fired — mods registered 2 real command(s) into host dispatcher: [jade, sa67probe]
[INFO] [FORGE] stage=REGISTER_COMMANDS mod=batch(2) commands=2 [jade, sa67probe] handlersExecuted=2 verdict=OK
[INFO] [FORGE] stage=REGISTER_COMMANDS mod=cmdmod handlers=1 verdict=OK
[INFO] [FORGE] stage=REGISTER_COMMANDS mod=jade handlers=1 verdict=OK
...（卸舱负对照）
[INFO] ForgeEventBus[minecraftforge.EVENT_BUS]: unregisterAll purged 2 leaked handler(s) of unloaded bay (R9-8)
[INFO] ForgeEventBus[minecraftforge.EVENT_BUS]: RegisterCommandsEvent posted -> 0 handlers invoked (real dispatch)     # 旧 SA-5.12 签名复现
```

断言覆盖（22 项）：双舱扫描/构造真实、双舱存活（isClosed=false）、jade game-bus handlers=2 注册于存活期、批次派发 commands=2 覆盖**两个**舱（早期舱不再被遗漏——多舱时序核心）、`/jade show|hide` 由真实 Jade 字节码构造、cmdmod 处理器恰好执行 1 次、三条 `[FORGE] stage=REGISTER_COMMANDS` 证据行、幂等（二次派发返回 0）、卸舱后 handlers 清零 + 同事件派发 0 handlers + 零命令注册（旧断裂时序负对照）。

## REQUESTS

1. **progress/INDEX.md（非名下）**：R6/SA-6.7 行现内容为「Mekanism client 继承链 VE（dispatch R6-8）」，与本轮实际任务（RegisterCommandsEvent 时机根修）不符——请主代理更正为本次交付（`round_6_agent_7.md` 已按本任务落盘）。
2. **StubGenerator（非名下，冒烟实证缺口）**：① `HitResult/BlockHitResult/EntityHitResult` 继承链方向生成反了（`HitResult extends BlockHitResult`，真实 MC 为 `BlockHitResult extends HitResult`）→ 缺宿主面时 mod 类验证期 `LINKAGE_VERIFY`；② `NetworkRegistry$ChannelBuilder` 缺 `named(ResourceLocation)` 且链式方法返回 null → `CommonProxy.<clinit>` NSME。游戏态由宿主真类兜底不触发，但纯 JVM / 宿主捕获前窗口会断链——建议入 StubGenerator 修复清单（冒烟修正版桩可作形状参照，`/home/z/sa6_7_smoke/mcstubs/src/`）。
3. **dist 重建**：本轮仅 src + /tmp 编译验证；`dist/nexus-loader*.jar` 收割重建由主代理统一执行（重建后 round_17 起游戏态复测）。
4. **游戏态复测建议**：round_17 起观察 spark/Jade/Mekanism 槽位 `[FORGE] stage=REGISTER_COMMANDS mod=<id> handlers=N`、`NEXUS-FORGE-COMMANDS: [...]` 与 `mods registered N real command(s)`（N 预期 >0）；SA-5.12 的 b-1 类 9 槽（spark×4/Jade/Mekanism/Carpet/WorldEdit×2）预期转为命令可达 (a) 类。
5. ** forge 成功舱整舱存活**（见 CHANGES 行为变化备注）直至 JVM 退出——命令惰性装载需要；若后续内存压力成为问题，需与 RCON 验收链协同设计「验收后统一卸载」，暂不动。
