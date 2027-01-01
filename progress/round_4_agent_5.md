# Round 4 Agent 5 (SA-4.5) — 生态桩扩展面（R3-8 剩余 REQUESTS）

Task ID: R4-5
STATUS: DONE

## 一、边界确认（处置结论）
- **src/org/spigotmc/**：org.spigotmc 为 bukkit 生态（SpigotConfig/WatchdogThread 引用者
  worldedit 系，属 spigot 服务端族）→ **归 SA-4.4**，本代理零改动（探查时 src/org/spigotmc
  尚不存在；R3-8 REQUESTS #2 的 spigotmc 部分移交 SA-4.4 名下）。
- **org/lwjgl/glfw**：宿主已有 LWJGL3，按任务书排除，未下载/未建桩（src/org/lwjgl 既有
  12 个 LWJGL2 影子垫片未动）。
- **org/bukkit 46 类**（SA-4.4 独占）：零接触。

## 二、代码改动（3 文件，编译+探针通过）
1. `src/nexus/scan/JarIntrospector.java`：新增 `NEOFORGE_EBUS_DESC_TOP =
   "Lnet/neoforged/fml/common/EventBusSubscriber;"`（NeoForge 1.20.5+/1.21 顶级 FQN），
   visitAnnotation 三描述符并判 → eventBusSubscriberClasses。旧 Mod$ 形态保留兼容。
2. `src/nexus/forge/ForgeKernel.java` usesModBus（即 R3-8 所称 readBusValue）：顶级形态
   分支——`bus()` 单值读取（MOD→生命周期总线；FORGE/GAME→游戏总线），与旧
   Mod$EventBusSubscriber 的 value() 数组形态并行。
3. `src/nexus/load/SideDetector.java` annotationSide：补 `net/neoforged/api/distmarker/OnlyIn`
   识别（R3-8 REQUEST #3 "可考虑"项）。

**编译**：`jdk21 javac -cp dist/nexus-loader-fat.jar` OK（注：build/ 会话中被并行代理
清空，验证产物在 /tmp/r45_out，未写回共享 build/）。
**探针（全部 PASS）**：
- 夹具 jar：顶级注解两类均识别（probe.NeoTopModBus/NeoTopDefault 入列，Plain 无误报）；
- bus() 反射语义：MOD vs 缺省 FORGE（游戏总线）正确；
- 真实语料回归：Mekanism-1.21.1 → 9 订阅者、FarmersDelight-1.21.1 → 18、
  ImmersiveEngineering-1.21.1 → 42（改造前顶级形态全部漏识别）。

## 三、数据源拉取（8 jar → data/external/，坐标+sha1）
| 文件 | maven 坐标（仓库） | sha1 | 大小 |
|---|---|---|---|
| RoughlyEnoughItems-forge-1.20.1-12.1.785.jar | me.shedaniel:RoughlyEnoughItems-forge:12.1.785 @ maven.shedaniel.me | 103d22e11f09551de5d91eb6da68f45c586f8792 | 2.4MB |
| RoughlyEnoughItems-fabric-1.20.1-12.1.785.jar | me.shedaniel:RoughlyEnoughItems-fabric:12.1.785 @ 同上 | 86594c2985de0efddd1e4edf8abd0baaafb5e210 | 2.5MB |
| RoughlyEnoughItems-neoforge-1.21.1-16.0.799.jar | me.shedaniel:RoughlyEnoughItems-neoforge:16.0.799 @ 同上 | dbb0da2aea27ade998ca12208737525663e85683 | 2.4MB |
| cc-tweaked-1.20.1-forge-1.123.1.jar | cc.tweaked:cc-tweaked-1.20.1-forge:1.123.1 @ maven.squiddev.cc | 53b94b0fac0c793b34d088d95e0daf7e4ba56d7d | 3.2MB |
| cc-tweaked-1.21.1-forge-1.123.1.jar | cc.tweaked:cc-tweaked-1.21.1-forge:1.123.1 @ 同上（=neoforge 构建，Modrinth 同名挂 neoforge 标签） | 2358ce85271e3eed4d31a7e16e76559a7de9e7f7 | 3.2MB |
| emi-1.20.1-forge-1.1.24.jar | maven.modrinth:emi:1.1.24+1.20.1+forge @ api.modrinth.com/maven（原 dev.emi @ terraformers/sleeping.town 已迁移不可达） | ea320200878e4a49196760234a22da763671520a | 1.1MB |
| emi-1.21.1-neoforge-1.1.24.jar | maven.modrinth:emi:1.1.24+1.21.1+neoforge @ 同上 | 3fd494b37027dfbc7f78414d7cbf251c9eb6738a | 1.1MB |
| zencode-JavaAnnotations-0.3.8.jar | org.openzen.zencode:JavaAnnotations:0.3.8 @ maven.blamejared.com（CraftTweaker 14.0.9 依赖同版本，pom 确证） | 200411fdbc5d68b91aafd40d46e94e0c73d0ebfa | 16KB |

**验证**：8 jar `unzip -t` 全 OK；类数 29–1267。**缺口覆盖实测**（对照 R3-8 扫描的
真实引用类清单）：REI 72/72 类被 forge/neoforge jar 覆盖（fabric 69/72，缺 forge/*
入口属预期）；CC 6/6（dan200.api 全含，1.21.1 版 1267 类）；EMI 5/5 观测类全含；
ZenCode 14/14（全部为 org.openzen.zencode.java.ZenCodeType$*，JavaAnnotations 精确命中）。
版本映射经 Modrinth API 确证（REI 12.1.785=1.20.1 / 16.0.799=1.21.1；CC 1.123.1
双版本；EMI 1.1.24 双生态）。

## REQUESTS
1. 【挂载链 owner】data/external/ 8 jar 尚未入 component_pool/KERNEL_LIBS 挂载链——
   需按同生态匹配策略（v6 F5）入库；REI/EMI 按 mod 生态选 forge/neoforge 变体。
2. 【CraftTweaker（com/blamejared，R3-8 §三 5j，不在我任务枚举内）】引用者 FD×2/
   Mekanism×2/IE×1 + Clumps×4；建议拉 com.blamejared.crafttweaker:CraftTweaker-forge:
   14.0.9（1.20.1）与 neoforge 1.21.1 对应版（@ maven.blamejared.com，JarJar 内嵌
   zencode 0.3.8 全模块，可一并覆盖 org/openzen 深层运行时引用）。
3. 【org/enginehub/piston 注解类】pool 内 worldedit-bukkit 7.2.20/7.3.1/7.3.10 只 shade
   了部分 piston（CommandManager 等 165 项），缺 annotation/{Command,CommandContainer,
   CommandCondition}、annotation/param/{Arg,ArgFlag,Switch}——即 R3-8 4j 缺口本体；
   org.enginehub:piston-core @ Maven Central 可闭（本次会话 Central 429 限流未拉成）。
4. 【me/shedaniel/math（1.20.1-forge 侧）】pool cloth-config-15.0.166-neoforge.jar 已含
   12 个 me/shedaniel/math 类，覆盖 1.21.1 neo 引用者；AE2-forge-15.4.12（1.20.1 forge）
   需 cloth-config forge 变体（me.shedaniel:cloth-config-forge:11.x @ maven.shedaniel.me）。
5. 【spigotmc 移交确认】src/org/spigotmc/** 归 SA-4.4（见上），R3-8 REQUESTS #2 相应
   部分由 SA-4.4 处置。

## 纪律确认
- 未跑 git / 真实游戏 / build.sh；全部为静态字节码解析 + maven 下载 + 单元探针。
- 既有 src/net/minecraftforge|neoforged 桩零改动；仅改 nexus 域 3 文件（JarIntrospector
  /ForgeKernel/SideDetector，R3-8 REQUEST #3 原文名下项，R4 并行代理无冲突认领）。
- build/ 会话中被并行代理清空属竞争现象，本代理未写入共享 build/，验证走 /tmp 隔离目录。
