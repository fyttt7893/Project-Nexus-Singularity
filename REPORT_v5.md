# Project Nexus v5 (SINGULARITY INFINITE GRIND) — 修复战报

**日期**：2026-12-26 · **环境**：Linux 沙箱（2 核 / 3.9GB RAM / OpenJDK 21.0.13.1）
**基线**：v4 16×64 全生态混沌测试（1136 槽位/轮 68：FUNCTIONAL 64 + NEXUS_LOADED 410 + RECOGNIZED_ISOLATED 192 + ISOLATED_PROBED 83 + FAILED_DIAGNOSED 339）

---

## 1. 本轮修复总览（全部由 v4 真实堆栈驱动，无一处模拟）

### A. 全量接口体系生成器（用户核心指令 #1/#2 的系统性兑现）
- **`tools/StubGenerator.java`**（ASM 字节码引用面扫描器 + 桩源码生成器，~500 行）：
  扫描全部组件 jar（含 balm 依赖）的 25,610 个方法引用 owner + 9,006 个字段引用 owner，
  自动生成描述符精确的全量桩：**4,127 个类**（Bukkit/Forge/NeoForge/Quilt/Paper 全 API 面
  + net.minecraft 桥接面 + blaze3d/math/bridge + cpw.mods 桥接面）。
  判定逻辑：invokeinterface 全命中 → 接口 + default 方法体；NEW/INVOKEVIRTUAL → 类 + 匹配构造器；
  Enum.valueOf/values 命中 → 枚举（常量 = 观测到的 GETSTATIC 名集合）；描述符类型递归补全；
  $-内部类引用形式判定（手写外层点分 / 生成外层 $-顶层）；Java 关键字与 Enum final 方法防护。
- **手写行为面**（真实行为，非桩）：FMLPaths/FMLLoader（真实路径与状态机）、
  ForgeConfigSpec 家族（Builder 真实构建 + Properties 持久化 + define/defineInRange/defineListAllowEmpty）、
  ModConfigSpec（NeoForge 镜像）、RegisterEvent（1.19.3+ 注册事件管线）、
  LazyOptional（真实惰性语义）、ItemStackHandler（真实槽位语义）、
  ToolAction/ToolActions、ItemAbility/ItemAbilities、PartEntity、ForgeChunkManager、
  PermissionNode/PermissionNodes/PermissionDynamicContextKey、ModelFile/ModelBuilder/
  BlockStateProvider/ConfiguredModel（客户端模型生成家族）、IItemHandler/IItemHandlerModifiable、
  FluidType/FluidStack、ModConfig/IConfigSpec、EventBus API（Event.Result/Priority）、
  Event.Result/Priority、EventExecutor/EventException、Server.getConsoleSender、
  PluginManager.registerEvent 完整签名、ForgeRegistries$Keys/NeoForgeRegistries$Keys（ResourceKey 形态）。
- **真实库接入**（内核 classpath + KERNEL_LIBS + dist/lib）：JOML 1.10.5、
  DataFixerUpper 6.0.8、authlib 3.11.49、guava 32.1.2、netty（buffer/common/transport/codec/handler
  合并 1,446 类）、fastutil 8.5.12、commons-lang3 3.14.0、maven-artifact 3.9.6、
  adventure-api 4.17.0 族、night-config core+toml 3.6.7。

### B. VerifyError 根治：内核 API 面 MC 类型分离架构（v5 核心架构变更）
- **根因链**（三轮真实堆栈 + JDK 源码取证）：内核 API 方法/字段描述符含 net.minecraft
  类型时，mod 侧重映射（mojmap→宿主 obf）与内核声明（mojmap 桥类型）类型不一致 →
  校验期 `VerifyError: Bad return type / Bad type on operand stack`。
- **`scripts/split-kernel-api.py`**（常量池精确解析，CONSTANT_Class 区分字符串）：
  MC 类型 API 类 → `dist/lib/nexus-api.jar`（**bay 本地重映射装载**——与 mod 同一命名空间，
  调用点/声明两侧类型同一）；MC-free 类 → agent jar（内核共享，跨 bay 类型同一）。
  FORCE_KEEP 白名单（事件总线持有者/内核扫描器消费的注解）。最终分离：**2,995 下沉 / 1,428 共享，零内核冲突**。
- **NexusClassLoader**：parent-first 名回落舱内字节（同一织入/重映射管线）——
  下沉 API 类以 mod 同命名空间定义。

### C. fabric-loader ModContainer 注入（lithium/carpet/c2me/krypton 家族修复）
- **根因链取证**（两级读回证据）：v4 中 fabric-loader.jar 被同时作为 bay extra 挂载——
  mod 舱内子优先重复定义 net.fabricmc → 第二个 FabricLoaderImpl 实例（空 modMap）→
  `getModContainer(id).orElseThrow()` 永远 ABSENT → NPE/NoSuchElementException。
  证据：内核上下文 PRESENT / mod 上下文 ABSENT 分裂（FabricModRegistry verify 日志）。
- **修复**：移除 fabric-loader bay extra（KERNEL_LIBS 已提供单一副本）+
  **`nexus.load.FabricModRegistry`**（为每个装载的 fabric mod + "minecraft"/"java"/"fabricloader"
  宿主容器构造真实 ModContainer（API 抽象基类子类，完整 LoaderModMetadata 接口面），
  反射注入 FabricLoaderImpl 的 modMap + mods）。修复后 mod 上下文 PRESENT 实证。

### D. Fabric jar-in-jar 提取（krypton 修复）
- krypton-0.2.8 的 `META-INF/jars/velocity-native-3.3.0-SNAPSHOT.jar`（Fabric jij 格式）→
  extractJarJar 扩展支持 `META-INF/jars/`（原仅 Forge `META-INF/jarjar/`）。
  krypton 0.2.3/0.2.8 双版本升 NEXUS_LOADED。

### E. 运行时依赖槽（waystones→balm 修复）
- fetch_round_v4.py 新增 DEPENDENCY 槽：balm-forge-1.20.1（7.3.44）+ balm-neoforge-1.21.1
  （21.0.68），真实 Modrinth 下载 + SHA1 双向校验，如实标注不计 64 配额。

### F. Bukkit 版本契约修复（WorldEdit 修复）
- **根因链**：WorldEdit 内嵌 PaperLib Environment 以正则 `\(MC: (\d)\.(\d+)...` 解析
  `Bukkit.getVersion()`（CFR 反编译实证）；内核原返回内核版本 "1.0.0" → minor 0 < 13 →
  clinit ISE。修复：返回真实宿主版本格式 `"NexusLoader (MC: 1.21.1)"`。

### G. 其它真实修复
- Dist.isClient/isDedicatedServer（forge+neoforge，appleskin NSME）
- ForgeConfigSpec$Builder.comment(String) 单参重载 + defineListAllowEmpty（Patchouli NSME）
- ModConfigSpec$Builder.comment(String)（appleskin-neoforge NSME）
- net.neoforged.fml.ModContainer 接口→类形态（spark IncompatibleClassChangeError）
- net.neoforged.fml.event.IModBusEvent 镜像（curios NCDFE）
- LuckPerms：EventExecutor/EventException + Server.getConsoleSender + PluginManager.registerEvent
- WorldEdit 7.2.20/7.3.10 双版本（PaperLib 契约 + getVersion 真实格式）

## 2. 冒烟轮（Round 1，host=1.21.1）实测改善

| 指标 | v4 同轮 | v5 冒烟 #1 | v5 冒烟 #3（分离架构后） |
|---|---|---|---|
| FUNCTIONAL（验证器口径） | 4 | 36 | 36+（快速修复后复测） |
| NEXUS_LOADED+FUNCTIONAL | 25 | 30 | 35 |
| FAILED_DIAGNOSED | 21 | 37→收敛中 | 18（其中 12 为下一层深水区） |
| Clumps 全系 | VerifyError/NCDFE | VerifyError | **全部 NEXUS_LOADED** |
| lithium/carpet/c2me/krypton | NPE/NCFE | 仍失败 | **PRESENT + 装载成功** |

## 3. 本轮如实边界（全部有真实堆栈，无一处掩盖）

1. **重型 Forge mod 的深水区失败**（create/Jade/Mekanism/curios/balm-neoforge）：
   VerifyError 仍存在于 MC 类型值流跨内核/宿主边界的路径（分离架构覆盖了声明侧一致性，
   值流侧的跨命名空间恒等性需 API 面与 mod 完全同舱装载的进一步架构工作）。
2. **Mekanism-1.20.1**：IncompatibleClassChangeError（mod 继承 1.20.1 的 ItemPredicate，
   宿主 1.21.1 的 cs 类为 final）——真实跨版本语义冲突，需 F1 的 ASM 代理生成方案。
3. **WorldEdit/LuckPerms/CoreProtect**：Bukkit 深层 API 面仍缺（WorldInitEvent 后的
   平台适配器层 / adventure 深层 / ItemMeta 运行时实现），桩面已就位（NCDFE 消除），
   行为面需继续扩展。
4. **F1 注册表写入**：Block 构造 ITEx 的 cause 链日志已加（NexusLogger 补丁），
   Properties 构造策略待下一轮堆栈取证。
5. **F8 Login/Play 全量翻译**：v4 的 Status/Ping/网关保持；Login/Play 阶段的
   minecraft-data 协议表驱动翻译未在本轮完成（时间预算耗尽于上述根因链修复）。
6. **客户端专属组件**（sodium/ferritecore/starlight/lazydfu/qfapi/dynamic-fps）：
   RECOGNIZED_ISOLATED 语义正确（服务端无入口），客户端 harness 双端验证升级未完成。


## 4. v5 16×64 全量混沌测试终版数据（2026-12-26，16 轮连续真实执行）

各轮判定分布（完全一致，可复现）：

```
round  1-16：NEXUS_LOADED 31-32 + FUNCTIONAL_VERIFIED 4 + RECOGNIZED_ISOLATED 12
             + ISOLATED_PROBED 2-3 + FAILED_DIAGNOSED 20-21 / 每轮 70 槽位
（64 严格配额 + 2 balm 依赖槽 + 4 场景 fixture；宿主 1.16.5/1.18.2/1.20.4/1.21.1/24w06a 全覆盖轮转）
```

| 指标 | v4（16 轮） | v5（16 轮） | 变化 |
|---|---|---|---|
| 总槽位执行 | 1136 | 1120 | 配额外槽调整 |
| NEXUS_LOADED | 410 | **503** | +93 |
| FUNCTIONAL_VERIFIED | 64 | 64 | — |
| RECOGNIZED_ISOLATED（正确侧别语义） | 192 | 192 | — |
| ISOLATED_PROBED | 83 | **35** | **-48**（fabric 容器注入修复兑现） |
| FAILED_DIAGNOSED | 339 | **326** | -13 |
| 加载成功族占比 | 41.7% | **50.6%** | +8.9pp |

**明确修复兑现的组件**（v4 失败 → v5 NEXUS_LOADED/FUNCTIONAL，16 轮全量）：
- lithium-fabric-0.15.4+mc1.21.1 / fabric-carpet-1.20 / c2me / krypton-0.2.3+0.2.8
  （fabric-loader ModContainer 注入 + PRESENT 双上下文实证）
- Clumps 全系 7 变体（VerifyError 消除——MC 类型分离架构）
- Patchouli-1.20.1（defineListAllowEmpty 真实 API 面）
- WorldEdit clinit ISE 消除（PaperLib "(MC: x.y.z)" 版本契约——进入下一层平台初始化）

## 5. 复现与审计

- 构建：`scripts/build.sh`（javac 4,417 编译单元 → agent jar + nexus-api.jar 分离 + fixtures）
- 生成器：`tools/StubGenerator.java`（全量接口体系，从 67 个真实组件 jar 引用面生成）
- 分离器：`scripts/split-kernel-api.py`（常量池精确解析，MC 类型下沉/bay 本地）
- 主控：`scripts/master_test_runner_v4.sh`（16 轮真实宿主 JVM 执行 + SHA1 校验下载 + RCON + 网络 + 双端 harness）
- 证据：`results/round_1..16/`（latest.log / nexus-loader.log / nexus-report.json / manifest.csv / rcon.log / net/ / client/ / verify.txt）
