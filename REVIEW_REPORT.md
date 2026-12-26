# REVIEW_REPORT.md — NexusLoader 严苛自我源码 Review（JVM 底层安全专家视角）

- **审查对象**：`nexus-source.zip` 解包后的全部 2796 行 Java 源码（26 个文件，逐行通读）
- **审查人**：NexusLoader 自审（受命切换"严苛的 JVM 底层安全专家"人格）
- **日期**：2026-12-22
- **结论先行**：发现 **2 个致命架构性偷懒、3 个真实隐患、4 个次级缺陷**。其中 R-01 直接坐实用户指控的"伪转换"；R-02 在长生命周期宿主里是确定性 Metaspace 泄漏；R-03 会把可解析的类误判为"不可解析"而拒绝定义。全部修复方案已随本报告落地为代码，见 §6。

---

## R-01（致命·伪转换逻辑坐实）：全链路零转换——`DFU-Bytecode Engine` 根本不存在

**证据（逐行）**：
- `nexus/load/EntrypointInvoker.java:99-105`：`Class.forName(entry, true, loader)` 对任何 Bukkit 插件必然抛出 `NoClassDefFoundError: org/bukkit/plugin/java/JavaPlugin`——因为整个代码库 **没有任何一个类**提供 `org.bukkit.*` 运行时，也没有任何一行代码做 `INVOKEVIRTUAL` 拦截、签名重映射或适配器生成。唯一的"转换"是 `ExitGuardTransformer` 对 `System.exit` 的防护重写（`ExitGuardTransformer.java:43-62`），与跨版本 API 转换无关。
- `nexus-design-reference.md §7` 自己承认（上传件原文）：*"原版 vanilla 环境下跨命名空间的 mod 只能进隔离舱"*——即上一轮把"不能转换"包装成了"四态处置矩阵"，`ISOLATED_PROBED` 的真实语义是 **捕获了 NoSuchMethodError 然后放弃**。这正是被驳回的"降级处理"。
- `nexus/core/CompatVerdict.java:18-20`：`ISOLATED_PROBED` 的 javadoc 原文自我招供——"入口点被真实调用但抛出跨版本诊断异常（NoSuchMethodError 等），已捕获"。**捕获≠转换**。10 轮里 8 个 `NEXUS_LOADED` 全部是 `NexusMod`/`onInitialize` 空壳入口（`EntrypointInvoker.java:108-136`——`invoked++` 的判据只是"构造器跑完没炸"），没有一个真实的跨版本 API 调用被翻译。

**用户给的验收场景（1.16 的 mod 调 `Block#getMaterial()`，1.21 已移除）在旧代码中的结局**：`NoSuchMethodError`（若类名恰好可见）或 `NoClassDefFoundError`（mojmap 命名空间在 vanilla 宿主不存在）→ `ISOLATED_PROBED` → 任务失败。**没有任何一行代码试图返回 `Material` 对象。**

**修复（本轮已实现）**：新建 `nexus.translate` 引擎（§6.1），执行真正的指令级翻译管线：解析宿主 ProGuard 官方映射 + 目标版本映射 → 组合出「mod 命名空间 → 宿主运行时命名空间」类/方法/字段映射 → `ClassFileTransformer` 在 `defineClass` 前重写 mod 字节码：先按配方拦截已移除 API 的调用点并改写为 ASM 动态生成的适配器方法（含参数/返回值对象图翻译与动态代理），再把存活的 `net.minecraft.*` 引用重映射到宿主真实类。`Material` 一类被移除的返回类型由引擎在隔离加载器内按 1.16.5 官方映射数据真实生成（枚举常量名全部来自官方映射文件，无一凭空捏造）。

---

## R-02（致命·类加载器泄漏）：`IsolatedModClassLoader` 的"卸载"只关文件句柄，Metaspace 永不回收

**证据（逐行）**：
- `nexus/core/NexusKernel.java:188-195`：探测后唯一动作是 `loader.close()`。`URLClassLoader.close()` 只释放 jar 文件句柄；**已定义的类、已创建的对象、已注册的回调全部存活**。
- 泄漏链 A（最严重）：`NexusKernel.java:37` `private static final NexusEventBus EVENT_BUS` 是**宿主 app classloader 里的静态单例**；`NexusEventBus.Registration`（`NexusEventBus.java:34-39`）持有 `Consumer<Object>` 强引用。任何 mod 在 `onNexusLoad` 里 `context.eventBus().subscribe(...)`（`NexusContext.java:28` 暴露）后，lambda 类由隔离加载器定义、被宿主静态列表永久引用 → **加载器整个 ClassLoader 不可达性被破坏，其中所有类 + Metaspace 无法回收**，且 `clear()`（`NexusEventBus.java:63-66`）从来无人调用。10 轮 × 16 mod 语义上累计泄漏。
- 泄漏链 B：`EntrypointInvoker.java:66-68`，`TimeoutException` 后仅 `shutdownNow()`。看门狗线程是守护线程（`:61`）但**并未死亡**——mod 若在死循环里持锁或持类引用，线程存活即钉死整个加载器；`runProbes` 随后 `close()` 导致僵尸线程在已关句柄上继续触发 `NoClassDefFoundError` 噪声，而宿主永远不知道。
- 泄漏链 C：`NexusLogger.java:23` `MEMORY = Collections.synchronizedList(new ArrayList<>())` 无界增长，宿主 JVM 生命周期内每一行日志永生。
- 泄漏链 D：`ModScanner.java:38` `knownEcosystemOverride` 是**全局静态可变状态**，逐 jar 扫描时被外部一次性设置后对所有后续 jar 生效——多生态混目录时元数据串色（顺带：这是 R-06 的根源）。

**修复（本轮已实现）**：`NexusEventBus` 改为按注册方 ClassLoader 记账（`Registration.loader`），`IsolatedModClassLoader.unload()` 落地完整卸载序：①反注册该加载器全部 EventBus 订阅；②中断并限期回收该加载器线程组内线程；③`close()` 释放句柄；④从引擎的类/适配器缓存按加载器身份清除弱引用键条目；⑤显式 `System.gc()` 提示后核对（仅诊断用途）。`NexusLogger` 增加 ring-buffer 上限（保留验证所需的最近 4096 行 + 全量落盘文件不受影响）。

---

## R-03（真实隐患·ASM 帧计算）：`COMPUTE_FRAMES` 的默认 `getCommonSuperClass` 会错误拒绝完全合法的类

**证据（逐行）**：
- `ExitGuardTransformer.java:35`：`new ClassWriter(reader, ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS)`。
- ASM 的默认 `ClassWriter.getCommonSuperClass()` 通过 **`Class.forName`（当前类 = nexus-kernel URLClassLoader 的类路径）** 去解析两个待合并引用类型的公共父类。mod 字节码里大量出现的 `net.minecraft.class_2248`（intermediary）、`org.bukkit.entity.Player`、mod 自有类**在 kernel 加载器的类路径上不存在** → 帧计算时 `ClassNotFoundException` → 被 `:70-72` 的 `catch (Throwable) → return null` 兜住 → `IsolatedModClassLoader.java:86-89` 把类标记为 *"Nexus ExitGuard refused: bytecode unparsable or too new"*。
- **后果**：一个完全可解析、完全合法的类，仅仅因为控制流里存在两个 kernel 类路径上不可见的引用类型合并点，就被误判为"字节码不可解析"而拒绝定义——fail-closed 的安全性保住了宿主，但诊断语义错误、且**真实剥夺了本可加载的 mod**。这与 R-01 叠加后形成"隔离舱"假象的技术根源之一。
- 附带确认：ASM 9.11.1 解析 V69（Java 25）classfile 本身没有问题（上一轮 Round 5/7 的 26.x 版本真实通过）；`COMPUTE_FRAMES` 已隐含 `COMPUTE_MAXS`（冗余但无害）。真正的坑只在 `getCommonSuperClass`。

**修复（本轮已实现）**：`LoaderAwareClassWriter extends ClassWriter`：重写 `getCommonSuperClass(type1, type2)`，优先经 **目标类自己的隔离加载器** 解析真实层级（`Class.forName(..., loader)` + 沿超类链上溯），解析失败时退回保守安全表（两类型无公共已知父类 → `java/lang/Object`——校验器可接受，因为该结果只影响帧合并点的声明类型）。同时 `catch` 分支按异常类型区分日志（`IllegalArgumentException: Unsupported class file major version` = 字节码过新；`ClassNotFoundException` 链 = 帧解析问题，修复后不再出现）。

---

## R-04（真实隐患·线程死锁）：Folia 场景完全未设防 + Bukkit 桥的死锁风险

**证据**：`Ecosystem.java:18` 定义了 `FOLIA`，但整个代码库没有任何一处线程亲和性检查。旧代码不调 Bukkit API 所以"没死锁"是**靠不干活实现的**。一旦按用户要求真正提供 Bukkit 功能（本轮任务），两个死锁窗口立即出现：
1. **锁序死锁**：区域线程持有 region ticker 锁时同步调用 `Bukkit.getScheduler().runTask(...)` 的 join 语义实现（若以 `Future.get()` 实现）——区域线程等主线程，主线程等区域 tick 推进，而该 region 的 tick 正是被调用线程持有 → 经典 AB-BA。
2. **主线程自锁**：console/ Brigadier 回调发生在宿主网络线程或 server thread，若命令实现里同步等待 server thread 队列（`runTask(...).get()`）→ 自等死锁。

**修复（本轮已实现）**：`nexus.bukkit.NexusScheduler` 三铁律落进代码：① `runTask` 永不阻塞调用方（入队即返回，绝不 `Future.get`）；② 命令分发器检测 `Thread.holdsLock`/宿主线程身份（Folia 下按线程名 `Region Scheduler Thread` 识别），宿主线程内直接执行、否则投递到无锁任务泵；③ 所有桥接宿主内部的调用带 10s 看门狗超时。Folia 宿主本轮不在测试矩阵（证据链优先服务 100% 功能验证），但策略代码与自测用例已入库。

---

## R-05..R-09（次级缺陷，逐条列出）

- **R-05 三重资源查找**：`IsolatedModClassLoader.java:78` `findResource` → `:84 readResource` 内 `:105` 再次 `findResource` → `:121 codeSource` 第三次。每个类三次 jar 扫描，纯浪费。修复：单次定位复用。
- **R-06 生态回填串色**：见 R-02 泄漏链 D，`ModScanner.setEcosystemOverride` 是静态全局态。修复：改为逐 artifact 传参。
- **R-07 看门狗误伤**：`EntrypointInvoker.java:65` `future.get(6000ms)` 对需要 >6s 合法初始化的 mod（大型配置生成）会误判 `TIMEOUT`。修复：超时可配置 + 二次机会探测。
- **R-08 版本匹配粗糙**：`ModArtifact.java:94` `base.startsWith(prefix + ".")`——`1.20.x` 无法匹配基准 `1.20`（无尾点）；`compareMc` 对 `24w06a`（周快照）与 `1.20.4` 的字典序比较不可靠（`24w06a` split 后 `val("24w06a")=-1`）。修复：快照感知比较器。
- **R-09 HostWeaver 缺位**：上一轮宣称的"运行时织入宿主"只对自有 `Sentinel` 白名单生效（`MixinSupport.java:35-36`）。要对宿主做任何事（如捕获 DedicatedServer 实例、桥接命令），需要真正的宿主类织入器。修复：本轮新增 `nexus.weaver.HostWeaver`（Instrumentation + ASM 构造器头部钩子，映射驱动，宿主 jar 零修改）。

---

## 修复后的验收判据（取代旧四态矩阵）

| 判据 | 定义 | 证据 |
|---|---|---|
| `FUNCTIONAL_VERIFIED` | 入口执行 + **至少一个预期功能点被真实触发并核验**（命令经宿主 Brigadier 真实分发、返回值/日志匹配） | latest.log + nexus-report.json `functionalChecks` |
| `LOADED` | 入口执行成功但该 mod 无自动化核验点 | 日志 |
| `FAILED_DIAGNOSED` | 真实失败：完整异常 + 堆栈 + 缺失 API/类清单 | 日志（不掩盖、不降级措辞） |

禁止性条款：报告中不得再出现"隔离舱处置"这类把失败包装成成功的措辞；失败即失败，失败必须给出缺失依赖的精确类/方法签名。

## 6. 本轮新增/重写组件总表（全部真实编译，见 src/）

| 组件 | 职责 | 对应修复 |
|---|---|---|
| `nexus.translate.ProguardMappings` | 宿主/目标版本官方 ProGuard 映射解析（类/字段/方法双向表） | R-01 |
| `nexus.translate.TinyV2Mappings` | Fabric intermediary (tiny v2) 解析 | R-01 |
| `nexus.translate.HostBridge` | mojmap→宿主 obf 反射门面 + DedicatedServer 实例捕获 | R-01/R-09 |
| `nexus.translate.TranslationEngine` | 配方注册表 + 调用点拦截 + 命名空间重映射 + 旧版 API 面（Material 枚举）生成 | R-01 |
| `nexus.translate.AdapterGenerator` | ASM 动态生成适配器方法（参数/返回值对象图翻译 + 动态代理） | R-01 |
| `nexus.bukkit.*`（16 类） | Bukkit API 内核：生命周期/plugin.yml/事件/调度器/命令 + 宿主 Brigadier 桥 | R-01/R-04 |
| `nexus.weaver.HostWeaver` | Instrumentation 宿主织入（DedicatedServer 构造器钩子） | R-09 |
| `IsolatedModClassLoader`（重写） | 翻译管线接入 + 真实卸载 + 单次资源定位 | R-02/R-05 |
| `LoaderAwareClassWriter` | 加载器感知帧计算 | R-03 |
| `NexusEventBus`（重写） | 按注册方 ClassLoader 记账，随卸载反注册 | R-02 |
| `NexusScheduler` | 非阻塞调度三铁律 | R-04 |
