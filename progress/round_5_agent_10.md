# Round 5 Agent 10 (SA-5.10 / Task R5-10) — R4-12 生态决策项确证落地

STATUS: DONE

名下文件（改动仅两名下源码 + 本进度文件）：`src/nexus/load/EcosystemDetector.java`、
`src/nexus/translate/nsme/NsmeBridgeFabricMember.java`（仅解析方法——新增 resolveFieldName/
resolveMethodName 及私有辅助，既有方法签名/语义零改动）。禁 git / 禁真实游戏（伪场景验证）/
禁 build.sh 全程未违反（全部验证为纯 JVM：真 jar 探针 + /tmp 驱动）。

## 消账表（派发 4 项）

| # | 派发项 | 处置 | 结果 |
|---|---|---|---|
| 1 | BABRIC 常量形态确证 + 探针 | 检索确证（真实 loader jar 落地新探针） | **PASS** 35/35（见 §1/§3） |
| 2 | inherited-member 层级遍历 | 实现（宿主反射 BFS 兜底）+ 伪 tiny 3 层继承自测 | **PASS** 21/21（见 §2/§3） |
| 3 | 编译验证（SA-5.3 冲突评估） | 两名下文件依赖树 javac exit 0；改动均为增量方法，无结构性冲突 | **PASS**（见 §4） |
| 4 | 检索记录 + 断言矩阵进进度文件 | 本文件 §1/§3 | 完成 |

## §1 BABRIC 检索记录（R4-12 REQUEST #3 决策落地）

**检索路径**（WebSearch + GitHub raw/API + 官方 maven 实拉真实 jar）：
1. WebSearch「Babric fabric.mod.json」→ babric.github.io（babric 组织：barn/intermediary/
   fabric-loom/fabric-loader/fabric-installer 等全 fork 链）；babric/babric 仓不存在——
   loader 本体在 **babric/fabric-loader**（FabricMC/fabric-loader fork，默认分支 master）。
2. GitHub 源码面：babric/fabric-loader@master src/main/resources/fabric.mod.json——
   `{id:"fabricloader", version:"${version}", …, 无 depends 键}`；发布 tag 全系
   `-babric.` 后缀（0.13.3-babric.2/3/4、0.14.6/0.14.13/0.14.19/0.14.24-babric.1、
   0.15.6-babric.1/2）。mod 侧：vladislemon 与 babric 两 example mod fabric.mod.json
   depends `{fabricloader:">=0.13.3", minecraft:"1.0.0-beta.7.3"}`（**模板不带 -babric 段**，
   gradle.properties loader_version=0.14.6/0.15.6-babric.1/2 为构建侧）；
   paulevsGitch/BetterWeather（真实 manifest `{fabricloader:">=0.15.6-babric.1",
   minecraft:"1.0.0-beta.7.3", stationapi:…}`）、BHAPI（**仅 minecraft beta 尾，无
   fabricloader 键**）、ModificationStation/StationAPI（`{fabricloader:"*",
   minecraft:"1.0.0-beta.7.3", station-*×17}`）。
3. **真实 jar 实拉（确证源）**：prism-instance(babric) patches/babric.json → 官方 maven
   `maven.glass-launcher.net/babric/` → **fabric-loader-0.15.6-babric.2.jar**（1.2MB，
   Reposilite API 列全 10 版本）——fabric.mod.json `{id:"fabricloader",
   version:"0.15.6-babric.2", depends:无}`。**负面对照**：官方 maven.fabricmc.net
   **fabric-loader-0.16.14.jar**——同 id，version 纯数字。
4. BetaHorizonsPack 24 件真实 Babric mod 常量面普查（会话前半程实读，语料后被并发清理）：
   minecraft 全部 `"1.0.0-beta.7.3"`；fabricloader 仅 4 件带 `-babric.`（better_weather/
   bnb/vbe=0.15.6-babric.1 + StationAPI `"*"`），其余无 fabricloader 键；**无任何
   babric 专属 depends 键**（其他键均为 stationapi/gcapi3/station-* 上层模块）。

**结论（常量形态三形态定论）**：
- ① mod 侧 `depends.fabricloader` 值含 `-babric.`——R4-12 值签名探针已覆盖（VERIFIED）；
- ② mod 侧 `depends.minecraft` 双段 beta 尾 `1.0.0-beta.7.3`——beta 尾探针已覆盖
  （VERIFIED，语料 100% 可达）；
- ③ **loader 本体 jar：id==fabricloader 且 version 含 `-babric.`（无 depends/minecraft 键，
  ①②均不可达，此前漏检为泛 FABRIC）——本轮新增探针**：refineFabricFamily 入口先行臂，
  → CURSED_FABRIC VERIFIED，source="fabric.mod.json fabricloader jar version -babric fork
  (Babric loader)"（无独立 Ecosystem 常量，R4-12 决策维持；ModScanner.refineFabricFamily
  同口径补齐属主代理小跟进）。babric 专属 depends 键：**检索无证据，不实现**（派发纪律：
  无确凿证据只记录）。

## §2 inherited-member 层级遍历（R4-12 REQUEST #2 落地）

**数据源决策**：staged tiny v2 无类层级——① 规范面（wiki.fabricmc.net documentation:tiny2
语法全文）：仅 header/c/\tf/\tm/\tp/\tv/cmt 段，**无 superclass/extends 行**；② 数据面
（data/mappings/fabric_intermediary_*.tiny ×6 全量行形普查）：仅 tiny 头 / c(5445)/\tf/\tm
四形态。→ 按派发预案走**宿主 Class 反射兜底**：getSuperclass()+getInterfaces() BFS 上溯
（与 NsmeBridgeSrgMember.findHostMethod/findHostField 同款遍历模式）。

**实现**（NsmeBridgeFabricMember 新增「解析链 A+」区块，既有方法零改动）：
- `resolveFieldName(owner,name,desc)` / `resolveMethodName(...)` 无 loader 重载 = 单类
  语义（R2-6/R4-12 桥内路径行为不变）；
- `resolveFieldName(hostLoader,…)` / `resolveMethodName(hostLoader,…)` 层级上溯版：
  ① owner 自身表直查（不变）→ ② miss 时 owner 形态归一（intermediary 完整/裸 class_
  防御前缀/official obf，lookupOwnerTable）→ 宿主加载（不初始化，失败 null）→ BFS 上溯，
  父类 obf internal 名回查 TINY_CLASS_BY_OFFICIAL 取表 resolveWithin（seen 集防菱形
  重复入队；非 tiny owner（mod 类 extends 宿主类）原样加载后父链回查）。
- 动机面（R4-12 §1）：carpet 6601 条真实引用中 1325 条成员 id 声明在父类/接口
  （调用点 owner ≠ 声明类）——本组方法覆盖该 miss 面；宿主侧反射重试点持加载器调
  hostLoader 重载（桥内 BridgeContext 无加载器，resolve()/resolveDiagnostic 既有路径
  行为不变，断言 §3-7 实证）。

## §3 断言矩阵（/tmp 驱动，全部纯 JVM）

**Driver R5A10EcoProbe（EcosystemDetector）35/35 PASS**：
- 回归：四 heavy 样本（SRParasites/Morph/PortalGun=FORGE、slimefun=BUKKIT VERIFIED）；
  jeffy-lib FISH VERIFIED、lfa LEGACY VERIFIED、better_weather/StationAPI/carpet/
  FishModLoader-loader-jar 判定与 source 全不变。
- 新臂正例：babric loader 真实 jar → CURSED_FABRIC VERIFIED（source 溯源 fork 本体、
  modId=fabricloader、version=0.15.6-babric.2 照读）；合成 tag 形态 0.13.3-babric.2 同。
- 负例：官方 fabric-loader-0.16.14 真实 jar → FABRIC；合成 id=fabricloader 纯数字
  0.16.9 → FABRIC；mod id≠fabricloader version 含 -babric. → FABRIC；未替换
  ${version} 模板 → FABRIC。
- 真实 Babric mod 语料（Modrinth 等值重拉 StationAPI-2.0.0-alpha.6.5/vbe-0.2.19 +
  better_weather-0.3.1）：StationAPI 经 beta 尾（fl="*" 不触发）、vbe/better_weather 经
  值签名臂，三件均**不**命中 loader 版本臂（id≠fabricloader）。
- 全池冒烟：component+heavy+components **147 jar 探测 0 异常、新臂 0 误报**。

**Driver R5A10Hierarchy（NsmeBridgeFabricMember）21/21 PASS**（伪 tiny 层级
obfC→obfB→obfA 三层 + obfIface 接口 + 菱形 + mod 命名空间 owner，伪宿主类经
URLClassLoader 加载）：
| # | 断言 | 结果 |
|---|---|---|
| 1 | 3 层继承 field 上溯（C→B→A，声明在祖父类）field_11111→fa | PASS |
| 2 | 3 层继承 method 上溯 method_22222→ma | PASS |
| 3 | 接口常量 field（getInterfaces 分支）field_44444→fi | PASS |
| 4 | 接口方法上溯 method_33333→mi | PASS |
| 5 | 菱形接口（obfD 双路径达 obfIface）seen 防重复入队仍命中 | PASS |
| 6 | owner=net/minecraft/class_1003 完整 intermediary 形态命中 | PASS |
| 7 | owner=class_1003 裸 id 防御前缀命中 | PASS |
| 8 | owner 自身表直查命中（field_55555→fc，无需上溯） | PASS |
| 9-11 | 无 loader 重载 field/method + resolveIntermediaryMember 均单类语义（inherited miss 保留 null） | PASS |
| 12 | 错误 desc → 父表裸名退化命中 | PASS |
| 13 | mod 命名空间 owner（非 tiny 类 extends 宿主类）沿父链命中 | PASS |
| 14-17 | 幽灵成员 field_99999 / 幽灵 owner dzz / 非 field_/method_ 前缀 / null owner → null（不臆造） | PASS |
| 18 | 重复解析幂等 | PASS |
| 19 | 既有 selfTest PASS 不回退 | PASS |
（另 2 项：pseudo tiny 挂载 members>0 + stagedTinyPath 回读一致。）

## §4 编译验证 + SA-5.3 冲突评估

- 两名下文件依赖树 javac（-encoding UTF-8 -cp "lib/*" -sourcepath src）→ **exit 0**
  （仅 ForgeSrgRemapper deprecation note + implicit-compile 既有噪音，与 R4-12 一致）。
- SA-5.3（R5-3：NsmeBridgeConfigSpec/NsmeBridgeForgeLazy 消费接线）冲突评估：本轮改动
  为 NsmeBridgeFabricMember **纯新增方法**（新 public 门面 + 3 私有辅助），既有方法
  签名/语义/字段零改动，NsmeBridgeRegistry 未触碰——结构性冲突风险低；接线消费点若
  需层级遍历，调 resolveFieldName/resolveMethodName 的 hostLoader 重载即可（见 REQUESTS #1）。

## 环境事件留档
- /tmp/nexus_modpack BetaHorizonsPack 24 件真实 Babric mod 语料会话中途被并发清理
  （R4-12 同款事件）——关键 3 件（StationAPI/vbe/better_weather）经 Modrinth 等值重拉
  复核，普查结论（§1-4）为清理前实读记录。

## REQUESTS
1. **主代理（Round 5 集成）**：inherited-member 层级遍历已就位但**未接线消费**——宿主侧
   反射重试点（R4-12 Driver B 的 nsmeFabricMemberRetry 同位、SA-5.3 的 dispatch 消费链）
   持宿主加载器处可改调 `resolveFieldName(hostLoader,…)/resolveMethodName(hostLoader,…)`;
   桥内 resolve()/resolveDiagnostic 无加载器，维持单类语义（设计如此，非缺陷）。
2. **主代理小跟进（沿 R4-12 REQUEST #3）**：ModScanner.refineFabricFamily 同口径补
   「id==fabricloader 且 version 含 -babric.」臂（本轮新探针在 EcosystemDetector 侧已
   VERIFIED；双层同序语义维持）。
3. **主代理决策沿 R3-11/R4-12 维持**：Babric 仍无独立 Ecosystem 常量（本轮三形态全归
   CURSED_FABRIC 家族溯源 fork）；OSL 键/Cursed "api" 键维持不实现（本轮检索未获新证据）。
4. **移交事实**：babric 专属 depends 键（如 "babric"）无证据不实现（§1-4 检索记录在案）；
   测试产物 /tmp/r5a10/（驱动 + 伪宿主 + 语料 jar，不进仓库）。

完成时间戳：2027-01-01T13:30:00Z（沙箱时钟）。
