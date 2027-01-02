# Round 3 Agent 11 (SA-3.11 / R3-11) — FishModLoader 语料闭环 + Cursed/Legacy Fabric 细分

STATUS: DONE

## 任务（R1-11/R2-9 REQUESTS 落地）
1. FishModLoader 语料检索（GitHub 开源加载器 fabric.mod.json depends/id 真实形态）→
   candidate→verified（强证据时）；检查 /tmp/nexus_modpack/ 78 槽位整合包样本。
2. Cursed/Legacy Fabric 细分探针（检索确证后实现；不确定则记录不实现）。
3. 依赖双收修复（R2-9 REQUEST #2）+ EcosystemDetector/ModScanner 双层判定语义边界
   写进 EcosystemDetector 类头 javadoc。
4. 编译验证 + 四真实样本回归（SRParasites/Morph/PortalGun/slimefun 静态识别不变）。

## 检索记录（WebSearch + codeload/raw 拉取，全部真读源文件）
### FishModLoader（candidate → verified，强证据闭环）
| 来源（真实获取方式） | 关键内容 |
|---|---|
| codeload XiaoYuOvO/FishModLoader HEAD 源码 | Constants.java:4 `MOD_ID="fishmodloader"`；**discovery 三处只认根 `fml.mod.json`**（ModDiscoverer.computeJarFile `zf.getEntry("fml.mod.json")`、computeDir、Classpath/ArgumentModCandidateFinder）；FishModLoader.java:411 加载器以 `BuiltinModMetadata.Builder(MOD_ID,...)` builtin 注册（**不自携带自描述元数据**）；ChangeLogCN v3.3.3「MITE 的 modid 修改为 minecraft，版本修改为 1.6.4-mite」 |
| codeload MinecraftIsTooEasy/mite-renewed HEAD（真实编译 jar） | `libs/jeffy-lib-1.0.0.jar`：根 **fml.mod.json**，`depends {fishmodloader ">=3.4.0", minecraft "1.6.4-mite", java ">=17"}`；`libs/OhMyCommands-3.0.jar`：根 fml.mod.json，`depends {fishmodloader ">=3.4.1"}` |
| mite-renewed / spark-mite(fml3 分支) 源模板 | 两份根 fml.mod.json，`depends.fishmodloader ">=3.4.2"`（spark 另有 rusted_iron_core） |
| mite-renewed libs/FishModLoader-v3.4.3.jar（真实加载器 jar） | **无 fml.mod.json**；根 fabric.mod.json 是内嵌 Manningham Mills（id "mm"，depends fabricloader>=0.7.0）→ **证伪 R1-11 的"id==fishmodloader 加载器自描述"探针**；295 件 net/xiaoyu233/fml/ 类条目（Mods 不内嵌该包——jeffy/OhMyCommands 均 0 件） |
| web_search | XiaoYuOvO/FishModLoader（MITE 1.6.4 R196 Mixin 加载器）、modrinth/code#6389、Modded MITE Community（202 仓库，FML v3/v4 模板） |

**结论**：真实形态 = 根 `fml.mod.json` + `depends.fishmodloader`（4 件真实样本全有该键）+ minecraft
`"1.6.4-mite"`；T2-D"v2+ 复用 fabric.mod.json 发现"被 HEAD 源码取代（fork 已改名）。
fabric.mod.json+depends.fishmodloader 保留为 v2 旧线 candidate。

### Cursed / Legacy Fabric（真实差异特征确证）
| 来源 | 关键内容 |
|---|---|
| codeload minecraft-cursed-legacy/Cursed-Legacy-API（16 份 manifest） | depends `{"fabricloader":"*","legacy-api-base":"*","minecraft":"1.0.0-beta.7.3"}`——13 个 Cursed 专属 legacy-* 模块键；minecraft **16/16 全部 "1.0.0-beta.7.3"**（beta 两段尾） |
| codeload minecraft-cursed-legacy/Example-Mod | depends `{"minecraft":"1.0.0-beta.7.3","api":"*"}`；entrypoints 键 **init**（非 main，v0 时代惯例） |
| codeload minecraft-cursed-legacy/cursed-fabric-loader | 加载器自描述 fabric.mod.json **id="fabricloader"**（非 cursed-fabric-loader）→ cursed-* 键探针对真实 mod 永不命中（T2-D 该键源码核实保留为 candidate） |
| Modrinth legacy-fabric-api-1.25.0.jar（真实构建 jar） | 外层 id=**legacy-fabric-api**，depends 仅 `{fabricloader ">=0.18.4", osl ">=0.27.0-alpha.7"}`（**无 minecraft 键**——键/版本探针均不可达，id 探针可达）；内嵌 api-base-2.2.0：depends.minecraft **">=1.3 <=1.13.2"（组合区间）**、provides 字段 |
| codeload Legacy-Fabric/fabric-example-mod-kotlin | depends `{"fabricloader":">=0.16.0","minecraft":"1.8.9"}`（普通 mod 依赖 fabricloader 而非 legacy-fabric） |
| /tmp/nexus_modpack BetaHorizonsPack（16 件 Babric/StationAPI 真实 jar） | depends.minecraft "1.0.0-beta.7.3" + **fabricloader ">=0.15.6-babric.1"**（Babric fork 版本值，无独立 Ecosystem 常量，归 CURSED_FABRIC 家族，与 ModScanner 既有口径一致） |
| **custom.junit 检索结论** | Cursed-Legacy-API / cursed-fabric-loader / Legacy-Fabric 全部 fabric.mod.json（grep junit）**未发现任何 custom.junit 键** → 按纪律不实现，记录为任务假设未确证 |

## 交付物（行为说明）
1. **EcosystemDetector.readFishModLoader（新，verified）**：根 fml.mod.json 先于 fabric.mod.json
   （链位 2）；depends.fishmodloader 键 → FISH_MOD_LOADER **VERIFIED**（source
   "fml.mod.json depends fishmodloader"）；无该键 → CANDIDATE；全量读 id/name/version/
   depends.minecraft("1.6.4-mite"→declaredMcVersions)/entrypoints/mixins。
2. **EcosystemDetector.refineFabricFamily（新，R1-11 REQUEST #3 落地）**：fabric.mod.json
   细分——legacy-fabric(-api) 键 / id=legacy-fabric-api / 正式版号上界≤1.13.2 →
   LEGACY_FABRIC VERIFIED；legacy-api-base 键（16 manifest 实证）→ CURSED_FABRIC
   VERIFIED；beta 两段尾 → CURSED VERIFIED；cursed-* 键 / b1.a1.c0 前缀 / v2 旧线
   fishmodloader 键 → 对应生态 CANDIDATE。**证伪移除**：fabric.mod.json
   id==fishmodloader 自描述探针（真实加载器 jar 反例）。
3. **upperBoundOf 组合区间支持**（EcosystemDetector+ModScanner 同口径）：真实形态
   ">=1.3 <=1.13.2" 此前因 startsWith(">=") 返回 null 而不细分——现取 <=/< 上界 token。
4. **ModScanner 微调**（保持 R2-9 回灌语义不回退）：refineFabricFamily 加 modId 参数
   + legacy-api-base 键 + legacy-fabric-api id 探针 + upperBoundOf 组合区间；回灌入口
   backfillFromEcosystemDetector 与 VERIFIED-only 门槛零改动。
5. **依赖双收修复（R2-9 REQUEST #2）**：readForgeToml 容忍路径轮询跳过已直收的
   `dependencies.<modId>` 表头 + collectForgeDependency contains 防御 → [ichunutil] 单次。
6. **双层语义 javadoc（R2-9 REQUEST #1 / 本任务 3）**：类头表格——ModScanner 主链先跑
   （命中即不进本类，两层链同序）；EcosystemDetector 后跑（UNKNOWN/异常回灌 + 直调）；
   置信度单向传递：仅 VERIFIED 回填（CANDIDATE/UNKNOWN 不回填不臆造），回灌带尾标。
   fml.mod.json 属主链未直读入口、由回灌覆盖（双层分工正例）。

## 真实样本矩阵（R3A11Probe 真跑）
- 四样本回归（detect + scanDeep 双跑）：SRParasites=forge/srparasites/1.9.21、
  Morph=forge/morph/**10.2.1**（deps=[ichunutil] 单次）、PortalGun=forge/portalgun/
  1.12.2-7.1.0、slimefun=bukkit/Slimefun/4.10-alpha+050decd —— **全部不变**。
- 新语料：jeffy-lib→FISH_MOD_LOADER VERIFIED（mc=[1.6.4-mite]，entrypoints/mixins 全收）；
  OhMyCommands→FISH VERIFIED（version=3.0.0-mc1.6.4-MITE-…）；jeffy-lib 经 ModScanner
  主链→UNKNOWN→回灌 FISH_MOD_LOADER（source 带 backfill 尾标，R2-9 双层语义实证）；
  legacy-fabric-api-1.25.0→LEGACY_FABRIC（id 探针，主链命中无回灌尾标）；内嵌 api-base
  →LEGACY_FABRIC（组合区间 ">=1.3 <=1.13.2"→versionRanges）；Babric better_weather
  →CURSED_FABRIC VERIFIED（beta 两段尾）。
- 合成结构样本 11 件（Cursed Example-Mod 官方 manifest / legacy-api-base 仅键 / cursed-*
  键 candidate / fishmodloader v2 旧线 candidate / fml.mod.json 无键 candidate /
  V9SelfTest legacy-fabric+1.14.4 语义不变 / 现代负样本 ">=1.19-beta.1"、"1.20.1" 不
  细分 / "1.12.2" 精确→LEGACY / 损坏表头回灌去重 [ichunutil]×1）。
- **探针 PASS=103 FAIL=0 EXIT=0**；全池冒烟 heavy_pool+components 83 件 **0 异常、
  0 例新增细分误报**（池内无 Cursed/Legacy/Fish 真实样本，与 T3-H 一致）。

## 编译验证（派发单原样命令，真实执行）
- `javac -encoding UTF-8 -cp "lib/*" -sourcepath src -d /tmp/r3a11_final src/nexus/load/EcosystemDetector.java` → **exit=0**
- 同命令 ModScanner.java → **exit=0**（均仅 MIXIN 注解处理器 Note + implicit-compile 既有噪音）

## 工作日志
- 读 R1-11/R2-9 REQUESTS → /tmp/nexus_modpack 勘察（4 runs，grep 全 jar 无 fishmodloader；
  BetaHorizonsPack 16 件 Babric/StationAPI 真实 jar 为 Cursed 家族语料）→ web_search
  定位 XiaoYuOvO/FishModLoader + Modded MITE Community → codeload 拉 mite-renewed
  tarball 意外获得真实 FishModLoader jar×3（v3.4.3 加载器 + 2 mod）→ FML 源码核实
  fml.mod.json 发现机制 → Cursed-Legacy-API/cursed-fabric-loader/Example-Mod +
  Legacy-Fabric fabric/fabric-example-mod-kotlin + Modrinth legacy-fabric-api 真实
  构建 jar 检索确证 → custom.junit 全量 grep 未确证（不实现）→ 实现五项交付 →
  编译 + 探针 103 断言 + 全池冒烟。
- 沙箱显示层伪影复现：Read 工具对 javadoc 行曾显示不存在的 "<br>"（python 逐字符复核
  澄清）——Edit old_str 一律以 python 逐字符输出为准（沿 R2-9 通告的纪律）。

## REQUESTS
1. **Babric 无 Ecosystem 常量**：BetaHorizonsPack 16 件真实 jar（fabricloader
   ">=0.15.6-babric.1" + minecraft "1.0.0-beta.7.3"）现归 CURSED_FABRIC 家族；若需
   BABRIC 独立生态需改 nexus/core/Ecosystem.java（本轮名下外文件，未动）。
2. **Ornithe OSL 键未实现**：Legacy Fabric 真实 API 依赖 osl/osl-core 键，但 OSL 亦被
   Ornithe（pre-classic/alpha 线）使用，误伤风险高——记录不实现，待 Ornithe 生态定位决策。
3. **FishModLoader 加载器本体 jar 识别**：现按真实内容判 FABRIC（内嵌 Manningham Mills
   的 fabric.mod.json id="mm"）；net/xiaoyu233/fml/ 包前缀探针（295 条目实证，mod 不内嵌）
   可作 loader-jar 专用 candidate 臂，但需在 readFabric 前做全条目枚举（成本/语义权衡），
   留主代理决策。
4. **Cursed Legacy "api" 键**：Cursed Legacy API 伞形 modid 就是 "api"（Example-Mod 实证），
   过泛化未做探针（beta 尾已覆盖其全部 16 份 manifest）；若后续遇到无 minecraft 键的
   "api" 依赖 mod 再评估。
5. **nexus/core/Ecosystem.java T2-D 注释更新**：其 FishModLoader 行仍写"v2+ 复用
   fabric-loader 发现机制"，现役 HEAD 已改名 fml.mod.json（本轮名下外文件未动）。
6. **沙箱 Read 工具显示层新增伪影**：除 R2-9 的 cat 管道 "[[m" 吞字外，本轮发现 Read
   工具输出可能凭空渲染 "<br>"（python 逐字符复核证实不存在）——后续轮次 Edit 前建议
   用 python repr 复核目标行。

## 阻塞点
- 无。未跑全量 build / 未跑真实游戏（按纪律：静态识别验证 + 探针真跑已覆盖）。
完成时间戳：2027-01-01T12:30:00Z（沙箱时钟）
