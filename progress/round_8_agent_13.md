# Round 8 Agent 13 (SA-8.13 / R8-13): Clumps@24w06a obf 缺类

- 开工: 2027-01-01T15:28:31Z / 完工: 2027-01-01T15:47Z
- 目标: 24w06a obf 命名漂移 `NCDFE: bow`（host 相关 4 槽）——snapshot 段映射 / hostMappings 数据挂载核验
- 纪律: 禁 git / 真实游戏 / build.sh / 干扰混沌（全程遵守；编译走 javac 直调至 /tmp）

## ① bow 真实类名（grep 官方映射）

- `data/mappings/24w06a_server_mappings.txt:40279` → **`net.minecraft.world.entity.Entity -> bow:`**
- 家族其余 NCDFE 名（R02 Clumps 全 5 槽首引用）均在段内：`cis`=Player(L54483)、`bpe`=ExperienceOrb(L41338)、`cwz`=Level(L63158)、`bpc`=EntityType(L41044)。
- 漂移实锤（同 obf 名跨版不同物）：1.21.1 `bow`=metrics.package-info、1.20.4 `bow`=GoToWantedItem、24w06a `bow`=Entity。**任务 spec 中"1.21.1 bow=BlockState 系"猜测不成立**。

## ② hostMappings 段核验（链是否断）→ 未断；真根因在运行期加载器捕获

- 数据面在位：24w06a_server_mappings.txt 7.0MB 含 bow 段；宿主 server.jar（bundler 内层 `META-INF/versions/24w06a/server-24w06a.jar`）实测含 bow/cis/bpe/cwz/bpc.class 全部。
- 产物实证：`nexus-remapped/Clumps-6.0.0.28__srg__24w06a__4992a8d2.jar` javap 实勘引用 `bow`（`EntityJoinWorldEvent.getEntity()Lbow;`）——**mojmap→obf 二段（hostMappings）解析正确**；R7-16 接线（TinyRemapperIntegration.remapForgeSrgForHost 早退点挂 crossVersionBridge(engine.hostMappings())）在位。
- 时序对照：R02（探针 14:45:06 早于 14:45:13 DedicatedServer 构造）NCDFE bow/cis 全灭 vs R07 同宿主同产物 15:03:14（晚于 15:03:11 构造）全 LOADED → 竞态，非映射漂移。
- **实 bug（本次修复）**：`HostBridge.dedicatedServer()` 局部变量 `ClassLoader hostLoader = null;` **遮蔽同名字段**——首次捕获 `hostLoader = real` 只写局部，字段从未切换为 bundler 加载器（与 NexusClassLoader.hostFallback()/HostBridge 注释承诺矛盾）；字段唯一正确更新点 commands() 需 awaitAndFire ≥1s 轮询。needsHostCapture 门（runProbes 热修复 #6）以 `dedicatedServer()!=null` 放行后字段可能仍为 system CL → obf 类解析必 CNFE（即 R02 bow/cis 家族窗口）。

## 修复

`src/nexus/translate/HostBridge.java` dedicatedServer()：删除遮蔽局部变量（R8-13 注释块说明根因），首次捕获即写字段 `hostLoader = real`——门放行 = 加载器就绪，竞态窗口消除；hooks 解析仍走 system CL（bundler 子加载器双亲委派下同一 NexusHooks 类，语义不变）。

## 静态验证（伪场景 host=24w06a）—— R813Verify: 28 pass / 0 fail, exit 0

验证器：`/tmp/r8_13_v/nexus/translate/R813Verify.java`（JDK21，纯静态官方映射数据）：
- V1（8P）：bow=Entity/cis=Player/bpe=ExperienceOrb/cwz=Level/bpc=EntityType + 逆向 + 1.21.1/1.20.4 漂移对照
- V2（7P）：crossVersionBridge armed（锚 1.20.1→24w06a）；`m_137492_`→a（owner obf `ac`/mojmap Util 双形态）；`f_256750_`→g（owner obf `cou`/mojmap 双形态）；非 SRG 名不劫持、desc 缺失守卫
- V3（6P）：产线链 1.16.5→24w06a classMap：`net/minecraft/entity/Entity`→bow、`.../player/PlayerEntity`→cis、`.../item/ExperienceOrbEntity`→bpe、`.../world/World`→cwz、`.../EntityType`→bpc（Clumps 6.0.0.28 SRG 期真实引用名）
- V4（3P）：桥产物 jar 6 类全 obf 引用（bow/bpc/bpe/bpb/bpr/ajh/apf/aty/aus/aww…）vs 24w06a 宿主内层 jar **unresolved=0**；bow 引用在位且宿主含 bow.class
- V5（4P）：HostBridge 修复单测（伪 DedicatedServer 实例经子加载器定义 + NexusHooks.onDedicatedServerCtor 模拟 mixin 调用点）：初始 system CL → 首次捕获即切到实例加载器（修复前仍 system CL）→ 跨加载器 NexusHooks 同一 Class

## 编译验证

全 src 树 7780 文件 `javac 21 -proc:none`（build.sh 同 CP，产物落 /tmp/r8_13_classes，未动 build/dist）→ **exit 0**（仅 deprecation/unchecked note，与 R7-16 基线口径一致）。

## 结论 / 移交

- 映射数据与桥链无缺口（"补 snapshot 段映射"假设证伪——段在位且产物正确）；R02 家族根因为 hostLoader 首捕遮蔽 bug + 探针早于服务端构造的竞态窗口，本次修复消掉后者的字段滞后窗口。残余风险：探针若仍早于 DedicatedServer 构造（R02 6.0.0.28 于 14:45:06 vs 构造 14:45:13）任何加载器均不可见 obf 类——needsHostCapture 门已覆盖该等待语义，字段修复使门自洽。
- 成员级残余（func_70106_y 等 SRG method miss）属 NSME 家族（R8-12 面），不在本槽范围。
