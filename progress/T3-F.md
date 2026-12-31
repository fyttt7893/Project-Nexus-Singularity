# T3-F GUI 回归加固与 Mixin 注入验证

- 任务：F3 GUI 回归加固（MC 桩引用清单 / 继承链重生成兼容风险 / MixinTitleScreen 注入目标核查 / 四标签页回归 / 无头渲染证据 / javac 独立编译验证）
- 独占目录：`src/nexus/gui/**` + resources 下 gui 相关 mixin json（核查结论：**不存在**，见 §3）
- 基线：git main @91df4a3（本文件外改动：仅 `src/nexus/gui/GuiNexusConfig.java` +92/-2）
- 时间：2026-12-31 14:37 UTC 定稿

---

## 1. src/nexus/gui 引用的 net/minecraft/** 桩类清单（grep 结论）

**清单为空（0 个）**。全部 10 个源文件（GuiRenderer/Screen/Widget/TabBar/ScrollList/
AwtGuiRenderer/Button/BooleanConsumer/CheckboxWidget/GuiNexusConfig）中 `net.minecraft`
仅出现 1 处——GuiRenderer.java:18 javadoc 文字"本抽象不触碰任何 net.minecraft 类"，
非代码引用。GUI 套件是**完全自包含**的自绘控件体系（自有 Screen/Widget/Button，坐标/
命中/渲染全部自管），编译闭包 = `nexus.gui` + `nexus.core.{ModArtifact,NexusLogger,VersionDetector}`
+ `nexus.net.MiniJson` + `nexus.runtime.BehaviorProbe` + JDK（awt 离屏/ImageIO）+ 反射
字符串 4 家（`nexus.conflict.ConflictResolver` / `nexus.mixin.MixinConflictGuard` /
`nexus.translate.ContentInjector` / 本次新增 `nexus.net.NexusChannels`）。

## 2. GuiNexusConfig 继承/引用 MC GUI 类检查 + T3-A 重生成兼容风险

**继承：`GuiNexusConfig extends nexus.gui.Screen`（自有类），不继承/引用任何 MC GUI 类**
（Screen/GuiGraphics/AbstractContainerEventHandler/AbstractWidget/Button 均未 import）。
已核实的 MC GUI 桩当前形态（全部平铺、无 extends/implements，与已知 StubGenerator 缺陷一致）：
- `net.minecraft.client.gui.screens.Screen`：kind=class，1 ctor，50 methods，无父类
- `net.minecraft.client.gui.screens.TitleScreen`：见 §3（退化桩）
- `net.minecraft.client.gui.components.Button`：38 methods，**未 extends AbstractWidget**
- `net.minecraft.client.gui.components.AbstractWidget` / `AbstractContainerEventHandler`：平铺

### T3-A 重生成后 GUI 需要复查的继承点（清单）
| # | 复查点 | 风险 |
|---|---|---|
| 1 | `src/nexus/gui/**` 对 MC 桩 extends/implements 变化 | **无**：零 MC 引用，生成面怎么变都不影响 GUI 编译 |
| 2 | GUI 编译闭包内的 nexus 自有类（core/net.MiniJson/runtime.BehaviorProbe） | **无**：非生成面，T3-A 不触碰；仅建议主代理保持 `nexus.runtime.BehaviorProbe.record/tail/recordedCount` API 冻结（MC 桩方法体也调用它，牵一发动全树） |
| 3 | 反射桥 4 家类名（含新增 NexusChannels） | **无**：均为 nexus 自有类、字符串引用 |
| 4 | `nexus.gui.Screen` 与 MC `Screen` **同名不同包** | 提示性：后续若有人在 nexus.gui 内 import MC Screen 会产生遮蔽混淆，当前无此代码 |
| 5 | **未来 MixinTitleScreen（尚不存在）** | **高**：其注入目标 TitleScreen.init 桩缺失（§3），T3-A 重生成除非语料引用到 TitleScreen.init，否则依旧无 init |

**结论：T3-A 全量重生成 src/net/minecraft/** 对 src/nexus/gui 的编译/运行回归影响为零**；
唯一结构性缺口在主菜单按钮注入链（§3），属生成面问题，不归 GUI 面。

## 3. MixinTitleScreen 注入目标核查（核心发现）

- **MixinTitleScreen 在整棵树中不存在**：当前工作树 grep 无命中；`git log --all
  --diff-filter=A -- '*MixinTitleScreen*'` 无命中（从未在任何提交中存在过）。
  af659d1（wave2 "F3 GUI"）实际提交的是 src/nexus/gui/ 10 个文件（见 git show --stat），
  **不含任何 mixin、不含主菜单按钮**。"MixinTitleScreen 注入主菜单按钮"是规格级未实现项，
  非回归丢失。
- **resources 下无 gui 相关 mixin json**：`nexus.mixins.json` 仅 SentinelMixin；
  `nexus-presence.mixins.json` 仅 client.MixinClientPresence/server.MixinDedicatedServerPresence。
  → 本任务 resources 面 = 空，无需维护。
- **TitleScreen 桩当前形态（src/net/minecraft/client/gui/screens/TitleScreen.java）**：
  `kind=2, ctors=0, methods=0, fields=2`——仅 `CUBE_MAP`/`f_96716_` 两个静态 CubeMap
  字段，**没有 init() 方法，没有构造器**。即：现在写 MixinTitleScreen 注入
  `TitleScreen.init` 必然找不到注入目标（defaultRequire=0 时静默不生效；required 则崩）。
- 修复路径（主代理决策，按任务约束**不改 src/net/minecraft 生成面**）：
  语料扩充（引用 TitleScreen.init 的组件）或生成面为 client 入口类特例补 init 签名；
  之后 MixinTitleScreen + mixin json（client 区）才可落地——届时 mixin json 属本任务
  resources 独占面。

## 4. 四标签页功能回归评估（纯代码审读 + 实测）

**Tab 0 Mod List** — 现状：**真实接线达标**。优先 `ModArtifact.BY_MODID`（synchronizedMap，
迭代持锁快照，modId 排序），空则回退 nexus-report.json 的 artifacts（MiniJson 解析，NexusMenu
「mods」同源），两源皆空渲染如实空态文案。字段引用（modId/version/ecosystem.modrinthId/
name/isDropIn）与 ModArtifact 真实公共面逐一核对一致。本次实测：双源空 → 渲染空态行（PNG
17KB，非空帧）。
**Tab 1 Resource Porting** — 现状：**真实接线达标**。ContentInjector 注入键/移植文件经
反射桥（类不可用如实标注）；开关组数据源 knownModIds（活索引→报告回退，去重保序）；
勾选 → persistModToggle 读改写 `config/nexus-mods.json`（与 NexusMenu「toggle」同载体，
下次启动生效，日志 F3-GUI-TOGGLE）。上限 8 开关+余量计数行，超限如实提示。
**Tab 2 Diagnostics** — 现状：**本次加固前不达标**：仅 VersionDetector（detect/
detectedFrom/8 级 diagnostics）+ BehaviorProbe（recordedCount/tail），**缺任务规格要求的
"类加载器树/网络通道"**。已修复（§5 改动）：新增"类加载器树"（context/GUI 双链 parent
上溯，运行时真实链，16 层防深截断）+"网络通道 NexusChannels"（registered/dispatchCount/
listener+boundPort/逐通道明细≤6 行，反射桥）。实测双段均出真实数据（见 §6 渲染交叉验证）。
**Tab 3 Mixin Conflicts** — 现状：**真实接线达标**。pending()/matrixSnapshot()/
persistedSnapshot() 反射读取（字段 type/key/parties/detail/action/decidedBy/modId/
configName/priority 与真实类公共字段逐一核对一致）；多租户目标每租户一个 CheckboxWidget，
勾选直连 `ConflictResolver.enableMixin/disableMixin`（synchronized 真实持久化）+
`MixinConflictGuard.refreshDisabled` 缓存刷新，日志 F3-GUI-MIXIN-ENABLED/DISABLED。
上限 4 开关+余量指向 nexus-conflicts.json。

## 5. 本次加固改动（独占面内，+92/-2，单文件）

`src/nexus/gui/GuiNexusConfig.java`：Diagnostics 标签页补"类加载器树"+"网络通道"两段
（任务规格 vs 实现的差距闭合）。**实证陷阱（已记录在类 javadoc）**：直接
`import nexus.net.NexusChannels` 会经其方法体内 `nexus.core.NexusKernel.baseVersionSafe()`
引用级联隐式编译整个内核面（translate/scan/conflict 依赖 gson/asm 源外 jar）→
javac 100 错误，破坏 `javac -cp src` 独立编译不变量；故沿用本包既有 ReflectionBridge
惯例（snapshot/dispatchCount/listenerOnline/boundPort 四只读 API 不触 NexusKernel，运行
时零副作用；类不在场时如实渲染"不可用"）。NexusChannels 通道经真实 API
registerBuiltinChannels 预热后渲染出 3 条真实内置通道。

## 6. 无头渲染验证（不启动 MC）

- 入口：`/home/z/t3f-src/T3FRender.java`（临时验证文件，不入库；现成入口 `nexus gui`
  命令/V9SelfTest V9-03 走同一 renderEachTab 路径，本入口为其最小化提取）
- 运行：`java -Djava.awt.headless=true -Dnexus.home=$REPO -cp /tmp/t3f:dist/nexus-loader.jar
  nexus.gui.T3FRender /tmp/t3f-frames seed-channels`（headless=true 证明无头安全）
- **PNG 证据（/tmp/t3f-frames/，2026-12-31 14:36 UTC）**，PIL 校验全部通过：
  | 文件 | 字节 | 尺寸 | distinct colors |
  |---|---|---|---|
  | nexus-f3-mod-list.png | 17091 | 480x300 | 1027 |
  | nexus-f3-resource-porting.png | 21367 | 480x300 | 908 |
  | nexus-f3-diagnostics.png | 40507 | 480x300 | 738 |
  | nexus-f3-mixin-conflicts.png | 30718 | 480x300 | 1096 |
  两两像素差 78,641–130,202 px（6/6 组互异 → 四页真实区分，非同帧复制）。
- Diagnostics 数据交叉验证（diagnosticsLines() stdout）：VersionDetector 26.4.1 from L5
  （真实命中 data/version_manifest.json）；类加载器树 ctx/gui 双链
  AppClassLoader→PlatformClassLoader→bootstrap（真实 identityHash）；网络通道
  registered=3（nexus:main/nexus:registry-sync/nexus:mod-sync，side=3 proto=1
  owner=nexus-kernel），dispatchCount=0（真实语义：无订阅者不计数），listener=offline。

## 7. javac 编译验证（任务指定命令，最终状态）

```
javac -cp src -d /tmp/t3f-verify $(ls src/nexus/gui/*.java)   # exit=0
```
产物 13 个 class（10 源文件 + MixinTenant/ReflectionBridge/TextPanel 3 内嵌类）。
唯一 note：src/nexus/net/MiniJson.java unchecked（既有、非 GUI 面）。

## 发现的问题（汇总）
1. **MixinTitleScreen 未实现**（全历史从未存在）——主菜单"Nexus Loader"按钮缺失是
   规格未落地，非回归；阻塞于 TitleScreen 桩形态（问题 2）。
2. **TitleScreen 桩退化**（ctors=0, methods=0，无 init()）→ 任何 TitleScreen.init
   注入目标均缺失；属生成面（src/net/minecraft），按约束不改，报告主代理。
3. **Diagnostics 曾缺类加载器树/网络通道**（本次已修复，§5）。
4. **GUI 独立编译不变量脆弱**（实证）：nexus.gui 对任何经 NexusKernel 传递可达
   gson/asm 的 nexus 类直接 import 即破坏 `javac -cp src` 验证；必须延续
   ReflectionBridge 惯例（已写入 javadoc 供后续维护者）。

## 下一步
1. 主代理：若立项主菜单按钮 → 先解决 TitleScreen 桩 init 生成（语料扩充/特例），
   再实现 MixinTitleScreen + client mixin json（届时 json 归 T3-F 独占面）。
2. 主代理：T3-A 全量重生成落盘后，重跑本文件 §6/§7 两命令作 GUI 回归门禁
   （预期均绿；依据 §2 零引用结论）。
3. T3-F 面后续：dispatchCount 在真实内核运行下的非零验证（需双端 Harness 配合）。

## 阻塞点
- 本任务面：无（GUI 套件自洽，编译+渲染+四标签页全绿）。
- 主菜单按钮特性：被生成面 TitleScreen 桩形态阻塞（见 §3 修复路径）。

## 编译状态
- javac 独立编译（gui 包）：**PASS**（exit=0，13 class）
- 无头渲染：**PASS**（4/4 PNG，PIL 全校验通过）
- 未跑：全量 build.sh（按环境约束禁止）、真实 MC 客户端（按约束禁止）
