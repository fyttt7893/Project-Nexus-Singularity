# T3-O：ForgeSrgRemapper TSRG2 键位修复复查

- 子代理：T3-O（独占 src/nexus/translate/）
- 开始：2026-12-31（本会话）
- 状态：**进行中**（勘验完成，回测 harness 搭建中）

## 任务
1. 通读 src/nexus/translate/（8 文件），摘要 TSRG2 解析键构造/映射方向/缓存/回退
2. 用真实 mappings（data/mappings 22 件）回测断言：类映射/字段/方法键位
3. 审计三风险：TSRG1/TSRG2 混合语料、继承链重生成解耦、desc 参与方式
4. 修复真实缺陷（最小化）+ javac 验证

## 已完成（勘验，全部真实文件实证）
- 通读：ForgeSrgRemapper.java / ProguardMappings.java / TinyRemapperIntegration.java /
  TranslationEngine.java（+ HostBridge/LegacyApiBridge/LegacySurface/ContentInjector 粗读）
- 勘验 3 件 MCPConfig zip 内 joined.tsrg：
  - 1.16.5 = TSRG1：类行 `obf srg`；字段行 `obf srg`；方法行 `obf obfDesc srg`
  - 1.19.2/1.20.1 = TSRG2：头行 `tsrg2 obf srg id`；类行 `obf srg id`；字段行 `obf srg id`；
    方法行 `obf obfDesc srg id`（**列序与 TSRG1 方法行相同**，desc 在第 2 列，
    id 尾列）；另有 `\t\tstatic` 与 `\t\t<lvIndex> <obf> p_XXX_ <id>` 参数元行
  - 现解析器对 id 尾列/头行/参数元行的处理均无害跳过（实证通过）
- 模组字节码命名空间实证（决定键位正确性的关键事实）：
  - TConstruct-1.16.5（TSRG1 时代）：owner=SRG 类名（net/minecraft/block/...），
    成员=func_/field_，desc=SRG 限定（javap 实证 `AbstractBlock$Properties.func_200945_a:(Lnet/minecraft/block/material/Material;)...`）
  - Mekanism-1.20.1（TSRG2 时代）：owner=mojmap 类名（net/minecraft/world/...），
    成员=m_/f_，desc=mojmap 限定（javap 实证 `BlockBehaviour$Properties.m_60918_:(Lnet/minecraft/world/level/block/SoundType;)...`）；
    全 jar 0 处 net/minecraft/src/C_ 引用

## 发现的问题（待回测坐实后修复）
1. **成员键命名空间错位（核心缺陷）**：SrgMember/SrgField 的 owner 用 tsrg obf 短名
   （如 `ceg$c`/`dca$d`）、desc 用 obf 限定——而模组字节码 owner/desc 在
   TSRG1 时代是 SRG 命名空间、TSRG2 时代是 mojmap 命名空间 →
   tiny-remapper Member(owner,name,desc) 三键全不命中 → 成员重映射 100% 空转
2. **TSRG2 类链死键**：classMap 键 = `net/minecraft/src/C_XXXXX_`（TSRG2 srg 列），
   真实 1.20.1 模组 0 处 C_ 引用 → 类链对 TSRG2 语料全空（类靠下游
   TranslationEngine.NamespaceRemapper 的 mojmap→obf 兜底）
3. 字段 desc：v1 需 SRG 限定、v2 应直接用 mojmap 限定（现逆译成 obf，双错）

## 下一步
- /tmp/t3o 回测 harness：真实 tsrg+ProGuard+真模组 class 文件，修复前后对照断言
