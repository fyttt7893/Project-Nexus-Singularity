# Round 8 Agent 9 (R8-9) — Morph$1 匿名内部类 bay 可见性

- Task ID: R8-9（G 簇 1 槽）
- 开始于: 2027-01-01 15:28:35Z
- 名下文件: src/nexus/load/NexusClassLoader.java（合成类段）
- 纪律: 禁 git / 真实游戏（伪场景允许）/ build.sh / 干扰混沌；报告 ≤120 词

## 状态

- [x] 1. 读 results/round8_dispatch_plan.md R8-9 行（G 簇 Morph-1.16.5）
- [x] 2. Morph jar 静态分析：Morph$1.class 在原 jar（245 条目）与 srg 重映射 jar（187 条目）均在
- [x] 3. 根因定位（全链实证，见下"根因链"）
- [x] 4. 实现修复：①$ 合成类直读回退（closed-ucp 查找面）+ ② InnerClasses 引导合成类预载链
- [x] 5. 伪场景验证：最小 $1 jar + 真实 Morph jar 经 NexusClassLoader 装载断言可达
- [x] 6. 编译验证 + 回写本文件

## 根因链（R01-R05 五轮逐槽日志 + R04 run.out 实栈 + JDK 行为实证）

1. Morph-1.16.5 构造器经 `IEventBus.addListener(this::onCommonSetup)` 在**共享单例 MOD 总线**注册 lambda 后，
   续行 `register(EventHandlerServer)` 因 `FMLServerStoppedEvent`（nexus-api.jar 缺该面，另簇）NCDFE 中止——
   构造半途但 lambda 已注册。
2. runProbes forge `continue` 路径 finally 中 verdict 仍为初值 ISOLATED_PROBED → `loader.unload()` 关舱。
3. 后续每个 Forge mod 的 postSetup 向共享总线投 FMLCommonSetupEvent → 泄漏的 morph lambda 触发
   `Morph.onCommonSetup`(Morph.java:134) `new Morph$1` → 已关舱惰性装载：
   - own jars: `findResource` 在 URLClassLoader.close() 后恒 null（本机 JDK21 实证 4/4）
   - kernel chain: dist/nexus-loader.jar 无 Morph$1（split 后仅在 nexus-api.jar=舱 URL，关舱即死）
   - host: 无 → CNFE "not in own jars, kernel chain, or host loader" ×9 ✓
   （对照：Morph$Sounds 等具名内部类在舱开放期已装载，从不失败 → 唯匿名 $1 家族受害）
- 佐证：伪场景全上下文复刻（引擎+SRG 链+会话+真 jar）舱开放期 Morph$1 装载成功——缺陷仅在关舱后的惰性合成类请求面。

## 修复（名下文件 src/nexus/load/NexusClassLoader.java）

- ① SYNTHETIC-DIRECT-READ：`readResourceWithRetry` 对含 `$` 合成类条目，URLClassPath 查找失败后
  按本舱 URL 直开 JarFile 读字节（每舱首例留痕）——查找面在 ucp 关闭/瞬态不可达时兜底。
- ② SYNTHETIC-PRELOAD：外类经管线 define 成功后，读其 InnerClasses 属性（SKIP_CODE 轻扫），
  将直接匿名/合成内部类（innerName==null 或 ACC_SYNTHETIC，外缀+`$`+无嵌套`$`）趁舱开放 eagerly 装载
  （in-flight 防环、best-effort 不阻断外类、上限 32）——根除"关舱后惰性合成类请求"窗口。

## 验证

- 编译：全 7781 源文件 javac 通过（唯一排除：SA-8.8 名下 net/neoforged/.../LootModifier.java
  `implements` 非接口编译错——并行代理在途件，按纪律未触碰）。
- 伪场景 VerifyR89（6/6 PASS）：
  - S1 最小 jar：SynthOuter 装载→SYNTHETIC-PRELOAD(SynthOuter$1)→unload 后 $1 仍可达（findLoadedClass 命中）
  - S2 查找面兜底：卸舱后未预载的 DeepOuter$1 经 SYNTHETIC-DIRECT-READ（JarFile 直读）可达
  - S3 回归：开放期 fire() 匿名 $1 实例化正常；具名嵌套类按需惰性不受影响
  - S4 真实语料端到端：srg 重映射 Morph jar+nexus-api.jar→SYNTHETIC-PRELOAD(Morph$1)→
    unload 后 Morph$1 可达（G 簇失败面消除）
- 仓库自测回归：V4SelfTest PASS / V9SelfTest V9-01..05 全 PASS（含 dropin-guard 沙箱语义不变）/
  V8SelfTest f11 PASS。

## 日志

- 15:28Z 创建本进度文件，开始任务。
- 15:30-15:45Z jar 条目/javap/字节级勘验 + R01-R05 日志交叉定位（root cause 见上）。
- 15:38Z 全上下文伪场景（ReproFull）复刻：舱开放期 Morph$1 装载 OK → 缺陷面=关舱后惰性装载。
- 15:40Z CloseDeep 实证：unload() 后 findResource 4/4 null；nexus-loader.jar 无 Morph$1、api.jar 有（split 语义）。
- 15:50Z 实现两段修复（NexusClassLoader.java 合成类段：SYNTHETIC-DIRECT-READ + SYNTHETIC-PRELOAD）。
- 15:55Z 伪场景 VerifyR89 6/6 PASS（S1-S4）+ V4/V9/V8 自测回归全绿；本文件定稿。

## REQUESTS（转主代理）

1. FMLServerStoppedEvent 缺失于 nexus-api.jar（Morph/EventHandlerServer 引用面，构造半途中止的第一因）
   ——属 nexus-api 面缺口，建议归 R8-8/R8-5 侧补面；本任务仅消其下游 Morph$1 可见性放大面。
2. 共享单例 MOD 总线泄漏 lambda（runProbes finally unload 后 handler 存活）是跨舱横切面
   （ForgeEventBus unregister 需按 ClassLoader 归属，同 R-02 Bukkit 语义）——ForgeKernel/ForgeEventBus
   非本任务名下文件，建议单列任务（收益：全 Forge 簇的跨舱串扰消除）。
3. dist/nexus-loader.jar（15:25 重建）与 fat/universal 的 me.ichun 桩面不一致（split 后 loader.jar
   含 Morph$Advancements/$Sounds 却无 Morph/Morph$1）——split-kernel-api.py 稳定性待勘，非本任务面。
