# R8-7 waystones+balm 构造链深挖（D 簇 3 槽）— SA-8.7

- **Task**: m_135827_/m_214686_ 1.20.1 tsrg 解析 + 链挂载核验（balm sidecar）；balm-neoforge VE（BlockCapability/BaseCapability）javap 定形修复
- **范围**: 涉及桩（net/neoforged/neoforge/capabilities/*）+ inheritance map；未动 git/build.sh/真实游戏/dist/混沌面

## ① SRG id 解析 + 链挂载核验（7/7 PASS）

**tsrg 定形**（mcp_config_1.20.1.zip → config/joined.tsrg，tsrg2 `obf desc srg id` 形态）：
- `m_135827_`：L2626（类块 `acq net/minecraft/src/C_5265_`）`b ()Ljava/lang/String; m_135827_` = **ResourceLocation.getNamespace()**（1.20.1 官方 L17016）
- `m_214686_`：L1616（类块 `ac net/minecraft/src/C_5322_`）`e (Ljava/util/List;)Ljava/util/function/ToIntFunction; m_214686_` = **Util.createIndexLookup(List)**（L968 `-> e`）
- R04 实栈 desc 完全吻合：`yt.m_135827_()Ljava/lang/String;`（yt=1.18.2 ResourceLocation）、`ad.m_214686_(Ljava/util/List;)Ljava/util/function/ToIntFunction;`（ad=1.18.2 Util，调用于 balm LenientEnumCodecs:23 经 waystones bay）

**链挂载核验**（/home/z/r87_verify/R87ChainVerify，ForgeSrgRemapper.build(1.20.1 tsrg) × 宿主 server 映射 → NsmeBridgeSrgMember.resolveMethodName L1 全局键）：
- `m_135827_` → 宿主 obf `b`：1.16.5/1.18.2/1.20.4 全 PASS（各版宿主均有 getNamespace）
- `m_214686_` → 1.20.4=`e`、1.21.1/24w06a=`g` PASS；**1.18.2=null（宿主真缺 createIndexLookup，1.20.4+ API）**
- 结论：**链在位即解**——balm sidecar 是唯一装载缺口；1.18.2/1.16.5 宿主上 m_214686_ 为语义性缺失（需桥，见 REQUESTS）

**balm sidecar 缺失实锤**：fetch_round_v8.py DEPENDENCIES 段（L374-395）copy balm-forge/balm-neoforge 入 mods/ 但**不写 `.nexus-meta`**（对照普通槽 L352/重槽 L315/场景槽 L411 均写）。R04 日志：16 个 forge jar 有 `remapped srg->obf(host)`，balm-forge 无（仅 LEGACY_MOJMAP 会话，NexusKernel:1014-1038 分支未进）；R05 同签名（`ahg.m_135827_`）。R6-10 stage 修复只解决 balm **进批**，链挂载仍未通。

## ② balm-neoforge VE 定形修复（已落地）

**javap 定形**（balm-neoforge-1.21.1-21.0.68 真实字节码）：
- NeoForgeBalm.<init> @158-161：getstatic `Capabilities$ItemHandler.BLOCK:BlockCapability` → invokevirtual `addExistingType:(ResourceLocation;BaseCapability)` → **真实继承 = BlockCapability extends BaseCapability**（R04 VE `BlockCapability not assignable to BaseCapability` 的直接原因）
- <clinit> @9/@26：`BlockCapability.createSided(ResourceLocation,Class)` / `create(ResourceLocation,Class,Class)` 静态工厂（旧桩 methods=0）
- NeoForgeBalmCapabilities：`BaseCapability.typeClass()/contextClass()` 声明在基类

**修复**（4 桩 + map 双副本）：
- BaseCapability：移除反向 extends，成为家族基类（保留 typeClass/contextClass）
- BlockCapability：`extends BaseCapability` + 补 create/createSided 静态工厂（BehaviorProbe 面）
- EntityCapability/ItemCapability：对齐 `extends BaseCapability`（真实 NeoForge 家族形态；gaps L2015 同族反向证据一并闭环）
- docs/inheritance/inheritance-map.properties + build 副本：L1758-1759 反转修正 + 两新条目（evidence=javap-balm-1.21.1-*）；四桩摘除 AUTO-GENERATED 标记（手写定形，重生成不覆写且声明边在 SCC 解算中不可动——持久化）
- inheritance_checker 门禁：OK（cycles=0，consistent=true，1386 extends 自洽）

## 验证
1. 全 src 树 7779 文件 javac 21 `-proc:none` exit 0（仅 deprecation note，同基线）
2. R87ChainVerify：7/7 PASS（见上）
3. R87VeVerify：balm @161 传参面复现 PASS（BlockCapability→BaseCapability 可赋值 + create/createSided/typeClass/contextClass 面可用；BehaviorProbe 记录在位）

## REQUESTS（转主代理）
1. **[关键/2行]** fetch_round_v8.py DEPENDENCIES 段补写 sidecar：`open(dest+".nexus-meta","w")` 写 `{"modVersion": dep["mc"], "eco":..., "loader":..., "sha1":...}`（需接住 copy_to 返回值）→ balm-forge 链挂载通，1.20.4/1.21.1/24w06a 宿主 D 簇 forge 侧 2 槽直接收益（m_135827_ 全宿主可解）
2. m_214686_（Util.createIndexLookup）1.18.2/1.16.5 宿主语义缺失：需静态语义桥（list→ToIntFunction 索引表仿真，NxAdapters/桥方法生成面，建议并 R8-6）
3. waystones-neoforge VE 残余：`NetworkRegistry.hasChannel(ICommonPacketListener, ResourceLocation)` 静态调用收宿主 obf `rf`（ClientGamePacketListener）——宿主类不实现桩接口的 assignability 面，需 invokestatic 桥改写（并 R8-6/R8-3 家族）
4. 台账：R01(1.21.1) balm/waystones-forge 死于 `akr.<init>(String,String)` **private ctor IllegalAccessError**（1.21.1 ResourceLocation 私有化）——SRG 修复前的前置层，独立记账勿归 D 簇根因；R05 waystones-forge 后续面为 ModList.get() MODLIB_API NSME
5. dist 重打包待主代理统一 build（本轮未触碰 dist/；改动面=4 桩 src + map 双副本）
