# Round 8 Agent 4 (SA-8.4 / R8-4) 进度

任务: create-1.20.1 registrate 跨 loader 访问桥（C 簇 1.20.1）
现象: IllegalAccessError — unnamed module 间 private 字段 `ctb.i` 访问（mod 侧类经桥访问宿主 obf 类 private 字段）

## 状态
- [x] 建立进度文件
- [x] 读 results/round8_dispatch_plan.md R8-4 行（§2 表 + §1 C 簇：`IllegalAccessError AbstractRegistrate→private ctb.i`）
- [x] 定位栈
- [x] 根因分析（二选一裁决：a 采纳 / b 按证据排除）
- [x] 实施（HostFieldBridge.java 新建 + NexusClassLoader 名下段 4 处）
- [x] 伪场景验证（20/20 PASS + 基线逐字复现）
- [x] 编译验证（全量 7782 文件 javac exit=0）
- [x] 报告（≤120 词）

## 栈定位（证据）
- results/round_1/nexus-loader.log:4026（R01，host=1.21.1）:
  `IllegalAccessError: class com.tterrag.registrate.AbstractRegistrate tried to access private field ctb.i
   (AbstractRegistrate is in unnamed module of loader 'nexus-probe-create' @347f059c; ctb is in unnamed
   module of loader java.net.URLClassLoader @d8fc855)`
  栈: AbstractRegistrate.&lt;init&gt;(181) ← CreateRegistrate.&lt;init&gt;(72) ← CreateRegistrate.create ← Create.&lt;clinit&gt;(91)
- 同族: results/round_12（host=24w06a）`cou.g` 同源行（宿主版无关，同机制）。
- 字节级证据（javap Registrate-MC1.20-1.3.3.jar jarjar）: AbstractRegistrate&lt;init&gt; bci57 GETSTATIC
  `net/minecraft/world/item/CreativeModeTabs.f_256750_`（SRG 名，= SEARCH）。
- 宿主侧证据（javap 1.21.1 server jar）: `public class ctb { private static final akq<cta> i; }`
  —— vanilla 宿主无 Forge access-transformer，SEARCH 在官方映射即 private static final。
- 映射链证据（data/mappings/1.21.1_server_mappings.txt:61342）: CreativeModeTabs -> ctb, SEARCH -> i
  —— 重映射链已正确解析名（ctb.i），仅访问权限失败。

## 根因
mod（create jarjar 内 registrate）在 bay 'nexus-probe-create'（unnamed module of NexusClassLoader）
经翻译管线把 GETSTATIC 重映射为 `ctb.i`（宿主 obf 类，unnamed module of 宿主 URLClassLoader）。
宿主 vanilla jar 无 Forge AT 拓宽，`ctb.i` 为 private static final —— 跨 unnamed module 边界
（不同 runtime package + 不同 classloader），JVM 访问控制直接拒绝 → IllegalAccessError。

## 修法裁决（按证据二选一）
- b) 同 loader 归并：**不可行** —— 字段是 private（非 package-private）。JVM 语义下 private 成员
  仅同类/nestmate 可访问，与 loader/包归并无关；同 loader 归并只能救 package-private。
- a) 桥面 setAccessible(true)：**采纳** —— unnamed module 的字段经反射 setAccessible(true) 无模块
  开放限制（unnamed module 默认 open），跨 loader 可访问；以字节码改写把 GETSTATIC/PUTSTATIC/
  GETFIELD/PUTFIELD（目标 = 宿主解析 + 非公有）改为 INVOKESTATIC nexus/load/HostFieldBridge
  反射访问。与既有 NSME 桥族哲学一致（NexusClassLoader/CastShim 名下段）。

## 实施
1. 新文件 src/nexus/load/HostFieldBridge.java：
   - 运行时反射桥（getStatic/putStatic/getField/putField × Object+8 原子型，Field 缓存 + setAccessible）
   - ASM 改写器 rewrite(className, bytes, bay)：字段指令判定（bay 自有类跳过 / parent-first 跳过 /
     宿主解析 + 层级找字段 + 非公有 → 桥接），COMPUTE_MAXS（不触碰 frames，避 hot-fix #28 递归）
2. NexusClassLoader.java（名下段）：
   - defineThroughPipeline 在 engine.rewrite 后挂 HostFieldBridge.rewrite
   - isParentFirst 放宽为包私有（单一策略源）；新增包私有 definesInBay + 每舱判定缓存
3. 伪场景: 宿主类（private static/instance 字段，URLClassLoader A）+ mod 类（GETSTATIC 等指令，
   编译期对 public 变体产生指令、运行期换成 private 变体）→ 先复现 IllegalAccessError，后走真
   NexusClassLoader 管线断言桥接成功。

## 验证记录
1. 编译验证：全量内核 7782 源文件 javac（build.sh 同 CP，未跑 build.sh）exit=0，
   HostFieldBridge.class / NexusClassLoader.class 产出 ✔
2. 伪场景（/tmp/r84_scenario，未触碰仓库运行面）：
   - 基线复现：mod 类经普通子加载器（parent=宿主 UCL）GETSTATIC 宿主私有字段 →
     `IllegalAccessError: ... tried to access private field host.Ctb.SEARCH
     (unnamed module of loader A ... unnamed module of loader B)`——与 R01 ctb.i 案例逐字同构 ✔
   - 管线验证：同 mod jar 经真 NexusClassLoader（LEGACY_MOJMAP 会话 + 引擎 boot 宿主加载器）
     defineThroughPipeline → 20/20 PASS：GETSTATIC/GETFIELD/PUTSTATIC/PUTFIELD ×
     Object/int/long/double/boolean/char 全读写 round-trip；公有字段（PUB）直连不桥；
     自类私有字段不桥；桥接日志计数 16（恰=私有字段指令数，公有/自类排除实证）
3. code_review.sh（只读静态门禁）：本任务名下面全过——[1/2/3/5/7/8/9/10] PASS，
   HostFieldBridge.java 正确归入"第三方/mod 字节改写器"豁免（无 MC/混淆字面）。
   [4/7] FAIL 系 TranslationEngine.java:184-193 rlCtorBridgeNeeded（ResourceLocation
   点名字面）——非本任务文件（并发代理段，该文件本轮 636→942 行）；[6/7] FAIL 为
   全体 R8 增量导致的 docs metric 漂移（files 7778→7782 等）。均非本任务引入，
   未越权代改（REQUESTS 转主代理）。

## 边界与移交
- 修法 b（同 loader 归并）按证据排除：字段为 private（JLS/JVM 下与 loader 无关）。
- 同槽剩余失败面：AbstractRegistrate:183 Lazy.of ICCE（R4-2/R8-7 NSME 桥族，
  GAP-LEARNED 已在案）；t3c `f_256750_` NSFE（SRG 成员名解析面，R8-7）。
  本桥只消 181 行访问权限失败，槽位收益以宿主上 Lazy.of 面落地为准。
