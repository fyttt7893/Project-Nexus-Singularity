# T2-C F3 GUI 套件重建（src/nexus/gui/）

## 目标
纯手工重建 V9 遗失的 F3 真实模组菜单 GUI 套件（纯 AWT 无头渲染，零 net.minecraft 引用）。

## 已完成（文件清单，10 个）
| 文件 | 内容 |
|------|------|
| `GuiRenderer.java` | 抽象渲染器：begin/fillRect/drawText/drawBorder/end/savePng + fontHeight/textWidth |
| `AwtGuiRenderer.java` | 无头真实像素实现：BufferedImage+Graphics2D+ImageIO PNG，逻辑字体 SansSerif，不触碰 Display |
| `Widget.java` | 基类：x/y/w/h/visible/label、抽象 render、hitTest、onMouseClick/onMouseScroll 分发钩子 |
| `Button.java` | pressed 状态、onClick Runnable、底色块+边框+居中文字 |
| `BooleanConsumer.java` | 布尔回调函数式接口（**契约笔误修正**：JDK 的 java.util.function 包没有 BooleanConsumer，只有 Int/Long/DoubleConsumer；在本包定义同名同义接口保证零依赖独立编译） |
| `CheckboxWidget.java` | checked 布尔、label、勾选框绘制（外框+内芯实心方块）、BooleanConsumer 状态回调 |
| `TabBar.java` | 标签列表、selectedIndex、选中高亮（亮底白字+accent 条）、点击切换 IntConsumer 回调 |
| `ScrollList.java` | items、scrollOffset、visibleRows/maxScrollOffset 计算、scrollUp/Down/By API、超行滚动条（轨道+比例滑块）、隔行底色 |
| `Screen.java` | List<Widget>、addWidget、renderAll（跳过不可见）、onMouseClick 逆序命中分发、onScroll 转发 |
| `GuiNexusConfig.java` | extends Screen：`build()` 组装四标签页 + `renderEachTab(Path)` 每页 480x300 PNG |

## 四标签页数据源接线决策（全部真实 API，已核实）
| 标签页 | 真实数据源 | 接线 |
|--------|-----------|------|
| Mod List | `nexus.core.ModArtifact.BY_MODID`（ModScanner.scanDeep 构建 ModArtifact 时登记的 modId 活索引；NexusKernel 依赖挂载同源）；为空回退 `nexus-report.json` artifacts（NexusMenu「mods」命令同源，MiniJson 解析） | 直接静态引用；两源皆空 → 如实渲染空态行 |
| Resource Porting | `nexus.translate.ContentInjector.injectedKeys()/assetFiles()`（F1 资源移植真实留痕）+ `-Dnexus.content.donor`；开关组持久化到真实配置文件 `config/nexus-mods.json`（NexusMenu「toggle」同一载体、同一 Map<modId,Boolean> 格式，读-改-写） | **反射桥**（原因见下） |
| Diagnostics | T2-B 契约类：`nexus.core.VersionDetector.detect()/detectedFrom()/diagnostics()/UNRESOLVED` + `nexus.runtime.BehaviorProbe.recordedCount()/tail(int)`（已按 T2-B 12:01-12:02 落地的真实签名编译：diagnostics()→List<String>，recordedCount()→long） | 直接静态引用 |
| Mixin Conflicts | `nexus.conflict.ConflictResolver.pending()/persistedSnapshot()/mixinDisabled()/disableMixin()/enableMixin()` + `nexus.mixin.MixinConflictGuard.matrixSnapshot()/refreshDisabled()`；每项启用/禁用复选框 → enableMixin/disableMixin 真实持久化 | **反射桥** |

## 关键工程决策
1. **反射桥（ConflictResolver/MixinConflictGuard/ContentInjector）**：任务验证命令
   `javac -encoding UTF-8 -d /tmp/t2c-classes -sourcepath src $(find src/nexus/gui -name '*.java')`
   **不带 classpath**。这三家源文件直接 import com.google.gson（或经 TranslationEngine 链
   拉 org.objectweb.asm），gson/asm 均为二进制 jar 不在 src 源码树——直接静态引用会让
   javac 从 sourcepath 拉入它们并因缺依赖失败。反射调用运行时命中加载器内核里的真实类与
   真实数据（验证中已证实），类不在场时如实渲染「不可用」，绝不伪造。
2. **可见性即标签页归属**：四页内容控件全部挂 Screen 控件列表，TabBar 回调切换
   widget.visible —— 渲染与命中测试天然按页生效，无需覆盖 renderAll。
3. **中文文本渲染**：逻辑字体 SansSerif 覆盖 CJK（JDK 内置 fallback），验证 PNG 中
   中文行（"移植引擎:" 等）真实绘制（颜色数 742~1249 证明文本抗锯齿渲染成功）。
4. **`java.util.function.BooleanConsumer` 不存在**（任务笔误）→ 本包自建同名义
   `nexus.gui.BooleanConsumer`（void accept(boolean)），javadoc 注明缘由。

## 验证结果（真实执行输出）
1. 严格命令编译（T2-B 落地后）：`javac -encoding UTF-8 -d /tmp/t2c-classes -sourcepath src
   $(find src/nexus/gui -name '*.java')` → **EXIT=0**（仅 MiniJson 的 unchecked 提示，非本包）。
2. `/tmp/T2CMain.java`（临时验证 main，不入库，位于 nexus.gui 包以访问包内 API）真实数据管线：
   - 扫描真实 fixture 模组（dist/fixtures/fixture-mixina.jar、mixinb、autocontent）
     → `ModScanner.scanDeep` → BY_MODID 登记 → Mod List 页真实行：
     `fixture-autocontent 1.0.0 [fabric] Nexus Auto-Content Injection Probe` 等 3 行；
   - `MixinConflictGuard.collect×2 + analyze` → 真实冲突
     `MIXIN_TARGET|mixin:net.minecraft.server.MinecraftServer|fixture-mixinb,fixture-mixina`；
   - `NexusMenu.handleCommand("toggle fixture-mixina")` 真实写 config/nexus-mods.json；
   - `BehaviorProbe.record×2 + granted`（T2-B 真实类留痕）。
3. renderEachTab(/tmp/t2c-png) 4 张 480x300 PNG：
   - nexus-f3-mod-list.png size=15060B colors=939
   - nexus-f3-resource-porting.png size=19537B colors=924
   - nexus-f3-diagnostics.png size=41155B colors=742
   - nexus-f3-mixin-conflicts.png size=26126B colors=1249
   全部 >2KB 且像素非单色（>8 色）——断言通过。
4. 交互断言：Screen.onMouseClick 标签切换（第 2/4 标签命中）✓；onScroll 分发 ✓；
   Mixin 复选框点击 → `fixture-mixina :: mixina.mixins.json true->false` →
   ConflictResolver 真实持久化 nexus-conflicts.json（191B）✓；
   资源移植复选框点击 → nexus-mods.json 真实写回 `{"fixture-mixina":true}` ✓。
5. 像素抽查（ImageIO 读回）：选中标签 accent 条(0x7EC8E3)✓、Diagnostics 页滚动条
   滑块(0x6B7484)✓、Mixin 冲突区文字像素 15489 个✓、Resource Porting 勾选芯✓。
   **T2C VERIFY: ALL PASS**

## 验证环境备注（重要）
- 指定 JDK `/home/z/my-project/tools/jdk21/bin/javac` 在本任务时段**尚未被 T2-K 解压落位**
  （12:11 前 6 轮等待均 bin/ 为空；jdk21.tar.gz 207MB 已就位未解压）。为不阻塞验证，
  将同一 tarball 解压至 /tmp/t2c-jdk21（jdk-21.0.13.1+2，与官方目标同源同版本）完成
  上述全部验证。**官方路径 javac 落位后重跑严格命令即可**（同版本编译器，结果一致）：
  `cd /home/z/my-project/nexus-baseline && /home/z/my-project/tools/jdk21/bin/javac -encoding UTF-8 -d /tmp/t2c-classes -sourcepath src $(find src/nexus/gui -name '*.java')`
- 运行时验证 classpath：`/tmp/t2c-rt + lib/(gson,asm×4,sponge-mixin,fabric-loader,tiny-remapper,mapping-io,brigadier 等)`（即 build.sh 的 CP）。
- 验证产物：4 张 PNG 在 /tmp/t2c-png/（nexus-f3-{mod-list,resource-porting,diagnostics,mixin-conflicts}.png），
  临时 home 在 /tmp/t2c-home/（含真实写入的 config/nexus-mods.json 与 config/nexus-conflicts.json）。

## 阻塞
- 无代码阻塞。唯一环境待办：官方 tools/jdk21 落位（T2-K 负责），不影响本包正确性结论。

## 交接（T2-F：NexusMenu「gui」命令接线建议）
- `nexus.ui.NexusMenu` 的 gui 命令可直接用：
  `GuiNexusConfig gui = GuiNexusConfig.build(); gui.renderEachTab(home.resolve("nexus-f3"))`;
  返回 4 个 PNG 路径。切页 API：`gui.selectTab(int)` / `gui.tabBar()`；
  输入分发：`gui.onMouseClick(mx,my)` / `gui.onScroll(dy)`（RCON/管道形态可映射字符串命令）。
- CheckboxWidget 回调类型是 `nexus.gui.BooleanConsumer`（非 JDK 的 function 包）。
- GuiNexusConfig 已处理空数据环境（空列表=真实渲染，非失败）。

## 状态
- ✅ 完成（10 文件 + 编译验证 + 4×PNG 真实像素渲染验证 + 交互/持久化断言 ALL PASS）
