# SA-5.7（Round 5 · Agent 7）AsyncScheduler runNow/runDelayed 返回 null 根修（SA-4.1 REQUEST #2）

- 代理：SA-5.7　日期：2027-01-02　仓库：/home/z/my-project/nexus-main　JDK：/home/z/my-project/tools/jdk21
- 授权文件：任务指定 `src/org/bukkit/scheduler/AsyncScheduler.java`——**该路径不存在**。按任务兜底条款
  （"若存在；否则找 BukkitScheduler 相关文件并注明"）定位到真实承载类：
  **`src/io/papermc/paper/threadedregions/scheduler/AsyncScheduler.java`**（v9.1 StubGenerator 桩；
  `org.bukkit.Server.getAsyncScheduler()` default 方法即 `new` 本类，CoreProtect Folia 派发路径消费）。
  仅改动该文件，未触碰任何 net/minecraft 类、未做 git 操作。
- 结论一句话：**runNow/runDelayed/runAtFixedRate 由"记录探针后返回 null"改为行为级实现**——任务真实投递
  到 NexusScheduler 泵（线程名 `nexus-scheduler`，经 `Bukkit.getServer().getScheduler()` 复用既有调度线程池；
  无宿主绑定时落 daemon 兜底池 `nexus-async-scheduler`），返回**有状态任务句柄**（IDLE→RUNNING→FINISHED /
  CANCELLED* 全状态机 + Paper CancelledState 取消契约），并附 `completion()` CompletableFuture 任务态判定面。
  编译 EXIT=0，纯 JVM 冒烟 **31/31 PASS**。

---

## STATUS

`DONE`

| 项 | 结果 |
|---|---|
| 返回 null 根修 | ✅ 三方法全部行为级实现（非空方法体） |
| NexusScheduler 对接 | ✅ 宿主在线复用其泵（冒烟断言执行线程 `nexus-scheduler`）；无宿主时 daemon 兜底池 |
| 二进制兼容 | ✅ Paper API 描述符不变（反射断言 + CoreProtect 字节码 javap 实证，见 DECISION） |
| 任务句柄状态机 | ✅ cancel/getExecutionState/getOwningPlugin/isCancelled/isRepeatingTask 全真实 |
| CompletableFuture 任务态 | ✅ 句柄 `completion()`：执行完正常完成、取消→CancellationException |
| 编译 | ✅ 任务指定命令 EXIT=0（级联 502 class，0 错） |
| 冒烟（纯 JVM） | ✅ `SA-5.7 SMOKE RESULT: 31 passed, 0 failed`（exit=0） |

---

## DECISION：为何不按任务字面把返回类型改成 CompletableFuture

任务要求 "runNow(Plugin, Consumer)→CompletableFuture.completedFuture(null)"。**若照字面改返回类型会直接
砸掉真实消费者**，证据（对授权范围外的真实 jar 做只读字节码审查，未改动）：

```
$ javap -c CoreProtect-CE-25.0.jar!net/coreprotect/thread/Scheduler.class
  14: invokeinterface org/bukkit/Server.getAsyncScheduler:()Lio/papermc/paper/threadedregions/scheduler/AsyncScheduler;
  26: invokeinterface io/papermc/paper/threadedregions/scheduler/AsyncScheduler.runNow:
      (Lorg/bukkit/plugin/Plugin;Ljava/util/function/Consumer;)Lio/papermc/paper/threadedregions/scheduler/ScheduledTask;
  31: pop
```

- Paper API 真实签名返回 `ScheduledTask`（非 CompletableFuture）；返回类型进描述符，改成
  `CompletableFuture` = 消费者侧 `NoSuchMethodError`（比返回 null 更糟的回归）。
- 因此取**行为等价**路线：返回类型保持 `ScheduledTask`，但返回值不再是 null，而是真实句柄；"任务在异步池
  真实执行 + 以 CompletableFuture 判定任务态"由句柄的 `completion()` 方法承载（一次性任务执行完毕
  `complete(null)`，与 `CompletableFuture.completedFuture(null)` 语义一致；取消→`CancellationException`）。
- 冒烟第 1-3 项用反射锁死该描述符（防止后续代理误改）。

## CHANGES（唯一改动文件）

`src/io/papermc/paper/threadedregions/scheduler/AsyncScheduler.java`（整文件重写，27 行桩 → ~400 行实现）：

1. **公开 API（描述符与原桩逐字节一致，仅泛型细化不影响描述符）**
   - `runNow(Plugin, Consumer<ScheduledTask>)`：立即投递异步执行，返回真实句柄（不再 `return null`）。
   - `runDelayed(Plugin, Consumer<ScheduledTask>, long, TimeUnit)`：延迟投递；ms→tick **向上取整**
     （`(ms+49)/50`，绝不早于请求时刻执行；CoreProtect 以 `delayTicks*50, MILLISECONDS` 调用，往返无损）。
   - `runAtFixedRate(Plugin, Consumer<ScheduledTask>, long, long, TimeUnit)`：返回周期任务句柄
     （`isRepeatingTask()==true`）；fixed-rate 语义按起始时刻对齐（落后立即补跑），每轮经同一调度面续排。
   - `cancelTasks(Plugin)`：按插件取消（静态注册表，跨 `getAsyncScheduler()` 新实例生效——该 default
     方法每次调用 `new AsyncScheduler()`，Paper 语义为按插件取消）。
2. **底层对接（复用既有调度线程池，无空方法体）**
   - 宿主在线（BukkitKernel 已 boot）：`Bukkit.getServer().getScheduler()` →
     `PendingAwareScheduler` → `NexusScheduler` 泵（`runTaskAsynchronously` /
     `runTaskLaterAsynchronously`，即原泵的 `pool.schedule`，线程名 `nexus-scheduler`）。
   - 无宿主绑定（纯 JVM/自检）：lazy daemon 兜底池 `nexus-async-scheduler`（2 线程；任务完成/取消即注销，
     不持插件引用，不钉隔离加载器）；宿主派发异常也自动落到该池并打 BehaviorProbe 留痕。
3. **真实任务句柄 `AsyncScheduler.NexusAsyncScheduledTask extends ScheduledTask`**（public static，
   可向下转型取 `completion()`）：
   - 状态机：`IDLE`（已入队未起跑）→ `RUNNING` → `FINISHED`；取消路径 `CANCELLED` / `CANCELLED_RUNNING`。
   - `cancel()` 按 Paper 契约返回：一次性=未起跑 `CANCELLED_BY_CALLER` / 运行中 `RUNNING`（不可打断）/
     已执行完 `ALREADY_EXECUTED` / 重复取消 `CANCELLED_ALREADY`；周期任务=`NEXT_RUNS_CANCELLED` /
     `NEXT_RUNS_CANCELLED_ALREADY`。取消会连带取消底层 BukkitTask/ScheduledFuture（未起跑的周期下一轮不再执行）。
   - `completion()` → `CompletableFuture<Void>`：一次性执行完正常完成（null）；取消→`CancellationException`；
     周期任务保持未完成直至取消。
   - 消费者抛异常：捕获告警（`Async task #N of <plugin> failed: ...`），任务仍达 `FINISHED`、completion 正常完成。
4. **BehaviorProbe 留痕保留**：四个原探针（cancelTasks/runAtFixedRate/runDelayed/runNow）的 api/method 串
   逐字保留；新增仅异常路径探针（bukkit 派发失败落兜底池），正常路径零新增留痕（不加剧 REQUEST #5 刷屏）。
5. 入参契约：`plugin/task/unit` null → NPE；`period <= 0` → IllegalArgumentException（对齐 Paper）。

## COMPILE

```
$ /home/z/my-project/tools/jdk21/bin/javac -encoding UTF-8 -nowarn -proc:none \
    -cp "lib/*" -sourcepath src -d /tmp/sa5_7_classes \
    src/io/papermc/paper/threadedregions/scheduler/AsyncScheduler.java
EXIT=0（0 错；级联编译 502 class → /tmp/sa5_7_classes）
```

- 首次执行曾因兄弟代理 SA-5.6 在途编辑 `nexus/translate/TranslationEngine.java`（`InterfaceKindFilter`
  内部类尚未落盘）出现 1 条无关级联错误；等待其落盘后重跑即 0 错（非本代理文件，未触碰）。
- 产物核对：`AsyncScheduler.class`、`AsyncScheduler$NexusAsyncScheduledTask.class`、
  `AsyncScheduler$RepeatingBody.class` 均生成；冒烟类路径以 `/tmp/sa5_7_classes` 优先。

## SMOKE（纯 JVM，无游戏启动）

- 源码：`/home/z/my-project/sa57_smoke/Smoke.java`；完整输出：`/home/z/my-project/sa57_smoke/smoke_output.txt`
- 运行：`java -cp "classes:/tmp/sa5_7_classes:dist/nexus-loader-fat.jar:lib/*" Smoke` → **exit=0**

```
[PASS] descriptor: runNow returns ScheduledTask (Paper binary signature)
[PASS] descriptor: runDelayed returns ScheduledTask
[PASS] descriptor: runAtFixedRate returns ScheduledTask
== phase 1: no host bound (fallback pool) ==
[PASS] runNow returns non-null handle / task executed / thread=nexus-async-scheduler
[PASS] fallback: execution state FINISHED / CompletableFuture completed normally
== phase 2: host bound (NexusScheduler pool) ==
[PASS] runNow: task executed / executed on nexus-scheduler pool (NexusScheduler reuse)
[PASS] runNow: execution state FINISHED / CompletableFuture completed
[PASS] runNow: owner plugin preserved / not repeating / cancel after finish = ALREADY_EXECUTED
[PASS] runNow: consumer exception -> still FINISHED + completion done
[PASS] runDelayed: pending state IDLE before run / task executed
[PASS] runDelayed: respected delay (elapsed=301ms >= 250ms)
[PASS] runAtFixedRate: repeating handle / ran >= 3 times (runs=3)
[PASS] runAtFixedRate: cancel = NEXT_RUNS_CANCELLED / isCancelled / no runs after cancel (delta=0)
[PASS] runAtFixedRate: state CANCELLED / completion cancelled -> CancellationException
[PASS] runAtFixedRate: second cancel = NEXT_RUNS_CANCELLED_ALREADY
[PASS] cancelTasks: pending task cancelled / state CANCELLED
SA-5.7 SMOKE RESULT: 31 passed, 0 failed
```

要点：宿主绑定阶段以 `Bukkit.setServer(动态代理 Server{getScheduler→new NexusScheduler()})` 走
与生产完全相同的 `Bukkit.getServer().getScheduler()` 路径，**执行线程名断言 `nexus-scheduler`**
= "复用既有调度器线程池" 的行为级证据（非新建池）。

## REQUESTS

1. **[P1] 生产类重建**：本轮仅写 `/tmp/sa5_7_classes`；主代理集成时需重建 `build/classes` +
   `dist/nexus-loader-fat.jar`，否则运行时仍是旧桩（返回 null）。
2. **[P2] `ScheduledTask` 桩基类仍为 null 桩**：本代理用子类覆写绕开（不改 `ScheduledTask.java` 授权外文件）；
   `EntityScheduler`/`GlobalRegionScheduler`/`RegionScheduler` 同族任务面仍返回 null（CoreProtect 另有
   8 处调用），建议后续 SA 按同模式补齐。
3. **[P2] `Server.getAsyncScheduler()` 每次 new 实例**：功能无碍（注册表已按插件聚合），若后续追求
   Paper 的单例语义，可在 `BukkitKernel.NexusServerImpl` 覆写为单实例（授权外，未动）。
4. **[P3] 周期任务为自续排近似 fixed-rate**：因 `BukkitScheduler` 接口无 `runTaskTimerAsynchronously`，
   `runTaskTimer` 会走 sync-pending 诊断门面（语义不符），故采用异步自续排；周期保真、落后即补跑，
   极端长任务下与真 fixed-rate 有 ms 级漂移，插件面无感。
