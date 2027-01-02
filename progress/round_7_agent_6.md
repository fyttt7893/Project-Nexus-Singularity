# Round 7 · SA-7.6 — FD 客户端 harness 种子预注入缺口（SA-6.16 R6-16-3(b) 兑现）

- 代理：SA-7.6（Round 7）　仓库：/home/z/my-project/nexus-main　JDK：/home/z/my-project/tools/jdk21
- 拥有文件（仅改这些）：`src/nexus/translate/nsme/NsmeBridgeConsumption.java`（预注入入口面）、
  `src/nexus/load/EntrypointInvoker.java`（客户端 forge-like 生命周期入口）+ 本进度文件
- 约束遵守：**未手写 ASM 修改任何 net/minecraft 类、零 git 操作、未启动游戏进程**；`dist/` 未改动
  （冒烟以"两文件 class 覆盖层 + 原 dist jar"方式运行，见 SMOKE）。

## STATUS

**DONE（接线 + 冒烟断言成立）**——客户端 forge-like 生命周期入口已接通 `predefineInto`；
FarmersDelight-1.21.1 ClientHarness 冒烟：`defineList` NSME 8→0、`registerComponentType` NSME 0
（两种子影子均定义且被 mod 真实调用）。verdict 仍 ISOLATED_PROBED——阻塞点已前移到下游原版桩缺口
`net.minecraft.core.Registry.key()`（非本轮范围，见 REQUESTS 1）。

| 任务要求 | 结果 |
|---|---|
| ① 客户端 forge-like 生命周期入口补 predefineInto（与服务端 loadMod 同语义：舱 mod 字节需求门控种子注入） | ✅ `invokeForgeClientLifecycle` 在 `ForgeKernel.loadModClient` 之前调用新增入口 `NsmeBridgeConsumption.predefineIntoClientLifecycle(bay, file)`：学习面恢复（`-Dnexus.home` 幂等）+ `predefineInto`（已学习 ∪ 需求命中种子；需求门控 / 真类优先 / 巢集群语义与服务端 `NexusKernel.buildLoader` 消费点 2 完全同一份代码） |
| ② 编译（指定 javac 命令） | ✅ exit=0（2 条预存 `sun.misc.Unsafe` 警告来自 ForgeKernel sourcepath 联编，非本轮） |
| ③ 冒烟：ClientHarness FD-1.21.1（-Dnexus.side=client），断言 registerComponentType NSME 消失 | ✅ 见 SMOKE A/B：基线 8× `defineList` NSME（从未到达 registerComponentType）→ 补丁后 0× `defineList` / 0× `registerComponentType` NSME；影子被真实调用（BehaviorProbe defineList ×2、registerComponentType ×6） |
| ④ 禁止项 | ✅ 未手写 ASM 改 net/minecraft 类；未 git；未启动游戏 |

## CHANGES

1. **`src/nexus/translate/nsme/NsmeBridgeConsumption.java`**（仅预注入入口面，新增"消费点 2b"段，约 +55 行）
   - 新增 `public static int predefineIntoClientLifecycle(TranslationEngine.IsolatedLoaderApi bay, String fileName)`：
     - ① 学习面恢复：`decisionsFile == null` 且 `-Dnexus.home` 在位 → `init(Path.of(home))`（幂等；服务端 boot 同调；
       属性 / 文件缺席 = 零决策静默，仅种子面）；
     - ② `predefineInto(bay)`（原方法零改动：已学习缺员 ∪ `demandedSeeds` 需求命中 `SEED_GAPS`，真类优先
       `memberResolvable` 守卫，R6-3 巢集群 + R4-5 签名闭包同舱定义）；
     - 全量容错：两步各自 try/catch 只 warn；RESULT 级证据行
       `NSME-BRIDGE-CLIENT-PREDEFINE: file=<jar> installed=<n> learned=[...] bay=<舱名>`（冒烟 / judge 直接 grep）。
   - 既有 `predefineInto` / `demandedSeeds` / `init` / selfTest 均未改动。
2. **`src/nexus/load/EntrypointInvoker.java`**（`invokeForgeClientLifecycle`，约 +20 行）
   - 在 `ForgeKernel.get().loadModClient(artifact, bay, entries)` **之前**调用上述入口（先于任何舱内类解析——
     父链副本一旦入舱字典，`defineGenerated` 的 findLoadedClass 守卫会使影子静默失效）；
   - 外层 try/catch 兜底（与 `NexusKernel.buildLoader` 同口径，失败只 warn）；`installed > 0` 时在诊断串前缀
     `nsme-bridge client predefine=N shadow(s)`（不含 judge 负面标记 `VERIFY_ERROR` / `APPLICATION_ERROR` 字面）；
   - 触发条件不变：仅 forge-like + `SideDetector.env()==CLIENT` + `NexusClassLoader` 舱（服务端 / fabric / 非 client 路径零改动）。
   - 方法 Javadoc 阶段序补"NSME 种子预注入（SA-7.6，先于任何舱内类解析）->"。

## COMPILE

```
/home/z/my-project/tools/jdk21/bin/javac -encoding UTF-8 -nowarn -proc:none -cp "lib/*" -sourcepath src \
  -d /tmp/sa7_6_classes src/nexus/translate/nsme/NsmeBridgeConsumption.java src/nexus/load/EntrypointInvoker.java
→ exit=0（1590 class 经 sourcepath 联编；stderr 仅 ForgeKernel.java:427 sun.misc.Unsafe 预存警告 ×2）
```

## SMOKE

**运行方式**：`dist/` 不在拥有范围，冒烟用"最小覆盖层"——只把本轮两文件的 class（`EntrypointInvoker*.class`、
`NsmeBridgeConsumption*.class`，共 20 个）放入 `/tmp/sa7_6_overlay`，置于类路径首位，其余全部来自原
`dist/nexus-loader.jar`（10:12 构建）+ `dist/lib/*`（与 `dual_end_test_runner.sh` 的 `HARNESS_CP` 同构）：

```
cd <cwd> && /home/z/my-project/tools/jdk21/bin/java -Dnexus.side=client -Dnexus.home=<home> \
  -cp "/tmp/sa7_6_overlay:<repo>/dist/nexus-loader.jar:<repo>/dist/lib/*" \
  nexus.load.ClientHarness <repo>/data/component_pool/FarmersDelight-1.21.1-1.3.4.jar <repo>/real_client/1.21.1/client-1.21.1.jar
```

**A/B（同机同 jar 同参数，冷 home 无 nsme_decisions.json）**：

| | 基线（原 dist） | 补丁（覆盖层） |
|---|---|---|
| `NSME-BRIDGE-SEED-DEMANDED` | 无（客户端路径从未进入 predefineInto） | `modconfigspec-definelist,deferredregister-componenttype` |
| `NSME-BRIDGE-PREDEFINED` | 无 | `2 gap shadow(s) defined into bay [ModConfigSpec$Builder+defineList, DeferredRegister$DataComponents+registerComponentType]`；巢集群副本 ModConfigSpec 7 类 + DeferredRegister$DataComponents 2 类 |
| `NSME-BRIDGE-CLIENT-PREDEFINE` | — | `file=FarmersDelight-1.21.1-1.3.4.jar installed=2 learned=[] bay=client-harness-farmersdelight` |
| `defineList` NSME（`rg -o` 去重计数） | **8** | **0** |
| `registerComponentType` NSME | 0（被 defineList 挡在前面，从未到达） | **0** |
| 影子真实调用 | — | `NSME-BRIDGE-DEFINE-LIST: path=canvasSignDarkBackgroundList size=7` / `path=soupItemList size=3`；BehaviorProbe `Builder.defineList` ×2、`DataComponents.registerComponentType(String,UnaryOperator)` ×6 |
| `shadow not effective` / `already covered` 告警 | — | 无 |
| CONSTRUCT 阻塞点 | `ModConfigSpec$Builder.defineList` NSME @ `Configuration.<clinit>:66` | **前移**到 `net.minecraft.core.Registry.key()` NSME ×8 @ `ModPlacementModifiers.<clinit>:15`（原版桩缺口，非 NeoForge 桩族） |
| verdict / exit | ISOLATED_PROBED / 1 | ISOLATED_PROBED / 1（诊断串首 `nsme-bridge client predefine=2 shadow(s);`） |
| 预存无关 NSME | `SkilletBlock.simpleCodec` ×2 | `SkilletBlock.simpleCodec` ×2（不变） |

**附加冒烟**：
- 学习面恢复：`home2/data/nsme_decisions.json=["modconfigspec-definelist","bogus-legacy-gap"]` → `NSME-BRIDGE-GAP-RESTORED: 1`
  （bogus 被白名单剔除 warn）、`installed=2 learned=[modconfigspec-definelist]`，NSME 面与上表补丁列一致。
- 零扰动负例：Clumps-neoforge-1.21.1（不引用两种子）→ `installed=0`、无 SEED-DEMANDED / PREDEFINED 行、
  verdict NEXUS_LOADED exit 0，与原 dist 同 jar 同结果。
- `NsmeBridgeConsumption.selfTest()`（覆盖层）→ `self-test: PASS`（seedGate=true 等全部子项不变）。

## REQUESTS

1. **R7-6-1（src 属主，FD 1.21.1 客户端下一缺口）**：预注入接通后 FD 客户端 CONSTRUCT 阻塞在
   `NoSuchMethodError: 'net.minecraft.resources.ResourceKey net.minecraft.core.Registry.key()'` @
   `vectorwing.farmersdelight.common.registry.ModPlacementModifiers.<clinit>(ModPlacementModifiers.java:15)`
   （客户端舱的原版类来自内核桩链 / client.jar，`Registry.key()` 缺失）。属原版 API 面缺口，非 SA-5.3 两族 NeoForge
   桩，建议另派（桩补成员或 SA-5.5 的 desc 改写链路）。
2. **R7-6-2（dist 属主 / 集成）**：`dist/nexus-loader.jar` 仍为 10:12 构建、不含本轮两文件；下一次 dist 重建后，
   dual_end 客户端槽位（`client_results`）对 FD-1.21.1 应出现 `NSME-BRIDGE-CLIENT-PREDEFINE ... installed=2`，
   且 `defineList` / `registerComponentType` NSME 归零——可用作集成验收锚点。
3. **R7-6-3（边界注记，非缺陷）**：真类优先守卫 `memberResolvable` 检查的是桩域链（内核 jar），不是宿主加载器；
   real_client（宿主含真实 NeoForge）拓扑下，若内核桩缺员而宿主真类已有该成员，客户端舱仍会按需求门控定义
   桩基影子——与服务端批次既有语义一致，本轮未改。如需宿主感知守卫，建议在 `predefineInto` 统一处理（两路同源）。
4. **R7-6-4（cosmetic，预存）**：`NexusLogger` 对 `[m` 开头片段的 ANSI 剥离副作用会把 `learned=[modconfigspec-…]`
   打成 `learned=odconfigspec-…]`（代码内已有注释记录；本轮证据行沿用同一 `LEARNED_GAPS` toString 形态，未新增规避）。
