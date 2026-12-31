# T3-O：ForgeSrgRemapper TSRG2 键位修复

- 子代理：T3-O（独占 src/nexus/translate/）
- 开始：2026-12-31（本会话）；完成：2026-12-31
- 状态：**已完成**（三缺陷修复入库 @69cfae8 + /tmp/t3o 回测全 PASS + 编译验证通过）

## 任务
1. 通读 src/nexus/translate/（8 文件），摘要 TSRG2 解析键构造/映射方向/缓存/回退
2. 用真实 mappings（data/mappings 22 件）回测断言：类映射/字段/方法键位
3. 审计三风险：TSRG1/TSRG2 混合语料、继承链重生成解耦、desc 参与方式
4. 修复真实缺陷（最小化）+ javac 验证

## 勘验事实（全部真实文件实证，修复的依据）
- MCPConfig joined.tsrg 三件实测：1.16.5 = TSRG1（无头行，首行即类行
  `a net/minecraft/util/math/vector/Matrix3f`）；1.19.2/1.20.1 = TSRG2（头行
  `tsrg2 obf srg id`，全语料无 `namespaces:` 声明行——列序恒为 obf,srg[,id]）
- 模组字节码命名空间实证：
  - TConstruct-1.16.5（TSRG1 时代）：owner=SRG 类名、成员=func_/field_、
    desc=SRG 限定（javap：`AbstractBlock$Properties.func_200945_a:(Lnet/minecraft/block/material/Material;)...`）
  - Mekanism-1.20.1（TSRG2 时代）：owner=mojmap 类名、成员=m_/f_、desc=mojmap
    限定（javap：`BlockBehaviour$Properties.m_60918_:(Lnet/minecraft/world/level/block/SoundType;)...`）；
    全 jar 0 处 net/minecraft/src/C_ 引用
- 语料 ProGuard 文件为 mojmap 名归一化版（1.16.5 文件 obfToClass[brx]=
  net.minecraft.world.level.Level，非时代原名）——跨版本 mojmap 类名在语料内
  基本对齐，这是类链 mojmap 键能高命中率的根据

## 三缺陷修复（已入库 @69cfae8，本会话复核 diff 确认）
1. **成员键命名空间错位（核心）**：SrgMember/SrgField 改为 srcOwner/srcDesc
   （模组侧命名空间）：TSRG1 → owner=SRG 类名（tsrg 第 2 列）、desc=SRG 限定
   （Pass1 obfToSrg 全表 + translateDesc(obfDesc, obfToSrg) 译出）；TSRG2 →
   owner=mojmap 类名、desc=mojmap 限定（translateDesc 译出直用）。新增
   methodKeys/fieldKeys 平键 + methodGlobalKeys/fieldGlobalKeys 全局键
   （srg id 全局唯一——覆盖 mod 自有类覆写声明与子类 owner 继承引用）
2. **TSRG2 类链死键**：classMap 键按头行自适应——`tsrg2 ` 头 → mojmap 类名键；
   无头（v1）→ SRG 类名键（tsrg 第 2 列 C_XXXXXX_ 在生产 mod 字节码零引用，
   弃作键）
3. **字段 desc 双错**：v1 → mojmapDescToSrg（mojmap→mod obf→srg 两跳译成 SRG
   限定）；v2 → mojmap 限定直接使用（原逆译成 obf 为双错）

### 生产路径换引擎（同一提交内）
`TinyRemapperIntegration.remapForgeSrgForHost` 成员重映射从 tiny-remapper 换为
ASM ClassRemapper（ForgeSrgRemapper.remapClass 平键直查）。根因（javap 勘验
TinyRemapper$4/AsmRemapper 字节码坐实）：tiny-remapper AsmRemapper.mapMethodName
要求 owner 类在其类模型（inputs/classpath）中已知，mod 版 MC 类两者皆不在
（classpath 是宿主 obf 命名空间 server.jar）→ 成员映射全部静默丢弃。类链在原
路径上生效仅因类名映射不依赖类模型。

## 回测验证（/tmp/t3o，真实数据端到端，修复前后对照）
### 修复前（before-fix.log：tiny-remapper 旧路径 + obf 键）
- 链级：TSRG1 成员 owner=ceg$c（obf）、desc=(Lcva;)Lceg$c;（obf）；TSRG2
  classMap 无 mojmap 键、成员 owner=dca$d（obf）——12 项断言 FAIL
- 端到端：TConstruct 13 个 srg 成员引用改写 0、Mekanism 11 个改写 0（100% 空转）

### 修复后（final-v1.log / final-v2.log：@69cfae8 生产路径）——**ALL PASS**
- RESULT[v1]: pass=19 fail=0；RESULT[v2]: pass=20 fail=0。关键断言全中：
  - TConstruct：`AbstractBlock$Properties.func_200945_a` 改写为 `cou$c.a:
    (Ldjb;)Lcou$c;`（1.18.2 宿主 obf），该 class 13/13 srg 引用全改写
  - Mekanism：`BlockBehaviour$Properties.m_60918_` 改写为 `dtb$d.a:(Ldnm;)Ldtb$d;`
    （1.21.1 宿主 obf），该 class 11/11 srg 引用全改写
  - 类链：SRG 名 `net/minecraft/block/Blocks`→cdr（1.18.2）；
    mojmap 名 `net/minecraft/world/level/block/Blocks`→dga（1.21.1）、
    `.../block/state/BlockBehaviour$Properties`→dtb$d——两种命名空间键均命中
  - 字段：`SoundType.f_56744_`→`dnm.h`；`Material.field_151576_e`→`djb.J`（owner/名/desc 三键齐换）
  - 类继承：`BrownstoneSlabBlock extends net.minecraft.block.SlabBlock` → `extends cjx`
- 整 jar 定量（ASM 扫 Methodref/Fieldref）：
  - TConstruct：srg 形态成员引用 10715 → 798（**92.6% 改写**），MC owner 引用 13263→958
  - Mekanism：srg 形态成员引用 9555 → 1647（**82.8% 改写**）
  - 覆写声明改名（methodGlobalKeys 生效面）：TConstruct 934→161（82.8%）、
    Mekanism 1054→567（46.2%，其 API jar 含大量 datagen 声明，见边界 1）
- 产物 jar 无一 class remap 失败（两 log 均零 "remap failed on class"）

### 编译验证
`javac -cp "lib/asm.jar:lib/asm-commons.jar:lib/asm-tree.jar:lib/tiny-remapper.jar:
lib/mapping-io.jar" -sourcepath src -d /tmp/t3o/build src/nexus/translate/*.java`
→ exit 0（仅 deprecation note）。全树状态 = @69cfae8（主代理 BUILD OK 集成）；
worktree clean；memberNameMap/obfOwner/obfDesc 删除后全 src 无外部引用
（grep 0 命中）；NexusKernel.java:704 唯一调用方签名未变。

## 遗留边界（如实——非本次三缺陷范围，均有实证）
1. **客户端/datagen 类不在宿主 server 映射**（残留主因，~93%/99%）：宿主
   ProGuard 用 server_mappings（net/minecraft/client/**、net/minecraft/data/**
   无 server 侧类）。TConstruct 残留 798 中 745 为 client owner；Mekanism 1647
   中 1624 为 client owner（含 FinishedRecipe m_125966_ 等 datagen 声明）。
   宿主服务端本就无这些类——真到运行期触及时报真实 NoClassDefFoundError，
   与真实 Forge 服务器行为一致；纯改名器无法也无需修复
2. **跨版本 API 形变**（改签名/改名/删除，非键位问题）：实证 func_176199_a——
   1.16.5 obf `buo.a(Level,BlockPos,Entity)` 在语料中名为 stepOn（3 参），
   1.18.2 宿主 stepOn 为 4 参（多 BlockState），键必然失配；onEntityCollision
   →entityInside 更名、ITagCollectionSupplier/ConstantRange/ITickList 等类在
   1.17+ 被删。此类需宿主版 MCPConfig tsrg（SRG id 桥）或适配器生成，
   data/mappings 现无宿主版 mcp_config zip（数据缺口，非代码缺陷）
3. **TSRG2 非标准列序**：现按语料恒定头行 `tsrg2 obf srg id` 取列；若遇
   `namespaces:` 声明或 official 不在首列的变体未覆盖（语料 3 件均无此形态）
4. **mod jar 内部命名空间噪声**（TConstruct ToolPredicate 引用 desc 内嵌
   obf 名 Lyt;/Laie; 等，个位数）

## 下一步（移交主代理）
- 遗留边界 2 若要覆盖：补宿主版本 mcp_config zip（fetch 脚本现只取 mod 侧
  1.16.5/1.19.2/1.20.1），成员链可加 srg-id 桥（mod tsrg srg id → 宿主 tsrg
  id → 宿主 obf 名），对 stepOn 加参类形变仍不可解（需适配器，超出重映射范畴）
- /tmp/t3o harness（T3OTest.java v1|v2 两 JVM）可纳入审查工具链作回归门禁
