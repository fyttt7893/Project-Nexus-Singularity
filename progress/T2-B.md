# T2-B 进度：BehaviorProbe + VersionDetector

## 状态：已完成（2026-12-31 收工）

## 交付文件（均在独占清单内，未动任何其他文件）
- src/nexus/runtime/BehaviorProbe.java（新包 nexus.runtime，目录已创建）— 行为探针运行时
- src/nexus/core/VersionDetector.java — 8 级回退版本检测
- 冒烟（临时，不入库）：/tmp/T2BMain.java + /tmp/T2BMain2.java，产物 /tmp/t2b-classes

## 编译与冒烟（真实执行）
- 任务书指定命令 `javac -encoding UTF-8 -d /tmp/t2b-classes -sourcepath src
  src/nexus/runtime/BehaviorProbe.java src/nexus/core/VersionDetector.java`：**通过**
  （0 error 0 warning；-Xlint:all 下仅遗留 MiniJson 的既有 unchecked 警告，非本任务文件）。
- 冒烟 /tmp/T2BMain：**48 PASS / 0 FAIL**（record/tail 往返、recordedCount 单调、
  typedDefault 全语义族（int=0/boolean=false/char=(char)0/double=0.0/String=null/
  String[]长0/int[][]长0/List不可变/Set/Map/Collection/Optional/void、instance 具体
  类/带参构造/接口 null/抽象 null/absent 留痕、环形缓冲精确 8192 上限+最旧淘汰+
  总数含被淘汰、UNRESOLVED/never-unknown/L1=1.20.4/L3 三形态/L4 正式版+快照+
  纯版本名+库版本号不误报）。
- 场景冒烟（/tmp/T2BMain2，真实 cwd 切换）：L2 环境变量→1.21.1；L5 data/
  version.json→1.19.3、version_manifest→latest.release 1.20.4；L6 外来
  net.minecraft.world.item.Items→"1.17-family"（标注类特征估计）；L6 同代码源
  垫片被剔除→unresolved（diag 明示"自身垫片已剔除: Items"）；L7 versions/1.20.1/
  （佐证 jar 在场）→1.20.1；L8 dist/fixtures/server-1.18.2.jar→1.18.2。
- 集成编译（-sourcepath src + dist/lib）：EntrypointInvoker / NexusKernel /
  V9SelfTest / GuiNexusConfig（其他子代理已写好的引用方）与本方两文件
  **0 错误**；仅 4 个既有 stub 域错误（RegisterCommandsEvent 引 brigadier，
  本机 ad-hoc classpath 未含，主构建管线负责，与本任务无关）。

## 关键决策
1. **8 级顺序**（任务书原文）：L1 属性 nexus.baseGameVersion → L2 环境变量
   NEXUS_BASE_GAME_VERSION → L3 sun.java.command（--gameVersion X /
   --gameVersion=X / -Dnexus.baseGameVersion=X）→ L4 classpath 文件名 →
   L5 cwd/上级/{,data,dist,dist/fixtures,fixtures} 的 version.json/
   version_manifest*（id→snapshot→latest.release→latest.snapshot，须过版本
   token 校验）→ L6 类特征（仅家族级）→ L7 兄弟 versions/*/ → L8 dist/fixtures
   与 data 的 jar 文件名。
2. **detect 语义 vs diagnostics**：管线 8 级全跑（保证 diagnostics 每级一条、
   永不为空），Detection.hit 只记"首个命中"——与"依序回退、命中即止"等价，
   且低级命中不会覆盖高级结论。diagnostics()/detectedFrom() 反映最近一次
   detect()（未跑过则惰性补跑），与 T2-F 的 NexusKernel.readBaseVersion
   用法（先 detect 再遍历 diagnostics）对齐。
3. **L6 类特征对清单**（8 对，从新到旧，首个"外来"命中定档）：
   net.minecraft.world.item.Items→1.17-family、
   net.minecraft.client.gui.screens.Screen→1.17-family、
   com.mojang.blaze3d.systems.RenderSystem→1.16-family、
   com.mojang.blaze3d.platform.GlStateManager→1.14-family、
   net.minecraft.world.level.block.Blocks→1.13-family、
   com.mojang.brigadier.CommandDispatcher→1.13-family、
   net.minecraft.block.Block→pre-1.13-family、
   net.minecraft.client.renderer.GlStateManager→pre-1.14-family。
   命中行强制带【家族级类特征估计，非精确版本号】标注。探针链 =
   自身 loader→contextClassLoader→system loader；
   **同代码源（fat-jar 内 7133 个桥接垫片）一律剔除**，从根上防止自家
   stub 污染宿主证据（冒烟场景 E 已实证）。
4. **L4/L8 防误报**：正式版数字须文件名含 minecraft/server/client/forge
   标记或文件名本身即纯版本 token（1.20.4.jar）；否则 gson-2.11.0.jar、
   commons-lang3-3.14.0.jar 会把库版本号误报成 MC 版本（冒烟已实证不误报）。
   快照 (?:2\d)w\d{2}[a-z] 形态自身特异，免标记。
5. **绝 unknown 双保险**：L1/L2/L3 显式声明值 trim 后空/"unknown" 不采信
   （miss 原因写明）；finish() 对 null/空/"unknown" 终态归一为 UNRESOLVED。
6. **BehaviorProbe 日志路由**：NexusLogger.info（stdout+证据文件+内存快照，
   行格式 "BehaviorProbe: api :: detail"），NexusLogger 异常时回退
   System.out + "[Nexus][Behavior]" 前缀；全链路 catch Throwable。
7. **环形缓冲**：ConcurrentLinkedQueue + AtomicLong 双计数（TOTAL 单调供
   recordedCount；IN_RING 近似计数做淘汰，空队时自愈纠偏）；tail(n) 弱一致
   快照切片。
8. **typedDefault 可赋值性优先**：集合族仅精确接口匹配（List/Set/Map/
   Collection/Iterable→不可变空实现；SortedSet/NavigableSet/SortedMap/
   NavigableMap→unmodifiable 包装；Queue/Deque→空 ArrayDeque，JDK 无不可变
   实现）；避免 List.of() 误赋给子接口引发 CCE。String→null 为 ABSENT 语义
   （javadoc 明示，刻意不返回空串）。instance() 递归守卫
   ThreadLocal<Set>（typedDefault↔instance 互相委托防环）。

## 发现
1. **/home/z/my-project/tools/jdk21/bin 目前为空**（bin/ 0 文件，jmods 空，
   12-31 11:27 有过部分解压痕迹）——T2-K 资产恢复域问题。本任务验证改用
   从 /home/z/my-project/jdk21.tar.gz 解压到 /tmp/t2b-jdk 的同版本
   JDK（21.0.13.1+2）完成，不影响交付正确性；**tools/jdk21 恢复后主代理
   用原命令复验即可**。
2. 其他子代理已先行落盘了对本 API 的引用（V9SelfTest/EntrypointInvoker/
   NexusKernel/GuiNexusConfig），签名/语义与契约完全咬合，集成编译 0 错。
3. NexusKernel 旧逻辑 server/BASE_VERSION 文件不在 8 级内——T2-F 的
   readBaseVersion 已改为纯委托 detect()；若主代理仍需 BASE_VERSION 文件
   语义，应在 NexusKernel 层加回（不属本文件职责）。
4. dist/fixtures 现有 7 个 fixture jar 均无版本特征（设计如此），L8 不会
   在基线仓库误报。

## 阻塞
- 无（唯一环境项 tools/jdk21/bin 缺失归属 T2-K，已绕过并如实留痕）。

## 给主代理的交接
1. 两个文件可直接进入全量构建；契约方法：
   `nexus.runtime.BehaviorProbe`：record(String,String)/granted(String)/
   <T> typedDefault(Class<?>)/<T> instance(Class<?>)/recordedCount()/tail(int)；
   `nexus.core.VersionDetector`：UNRESOLVED/detect()/diagnostics()/detectedFrom()。
2. tools/jdk21 修复后建议复跑任务书验证命令 + T2BMain（48 项断言全过基准）。
3. T2-A 的 behavior_upgrader.py 生成的调用形态（record + typedDefault/
   instance 混合）与本实现语义兼容：接口返回走 instance()→null+absent
   留痕，具体类型走 typedDefault 全语义族。
4. L6 家族标签只用于"检测不到精确证据时的粗档"，翻译引擎仍应以 L4/L5
   精确值或显式声明为准（TranslationEngine 的 mappings 文件名匹配逻辑
   不变）。
