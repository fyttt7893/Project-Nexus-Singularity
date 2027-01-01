# Round 8 Agent 2 — R8-2 carpet ClassFormatError 根修（F 簇 2 槽）

> 任务：1.16.5 `net/minecraft/server/MinecraftServer` 经 NexusClassLoader.defineThroughPipeline
> 产出 `ClassFormatError: Duplicate method name "T"`——v95 双段 SRG 链对同一方法生成两次桥。
> 修复：桥接类生成去重（同签名唯一桥）。伪场景复现验证。

## 定位结论（15:40 UTC）

- 实证（round_15/latest.log:1196 + round_3 verify）：`net.minecraft.server.MinecraftServer`
  [bytes=32981B] 经 defineThroughPipeline→TranslationEngine.rewrite→remapNamespace
  （ClassRemapper）后 defineClass 报 `ClassFormatError: Duplicate method name "H" with
  signature "()Ljava.lang.String;"`（R03=1.16.5 宿主）/"a(GameProfile)Z"（round_15）。
- 桥接类实体 = `dist/lib/nexus-api.jar` 内 5160 个桥接 stub（v9.1 StubGenerator 按
  146 jar 引用面生成，含 obf 直名+mojmap+SRG+intermediary 多形态）。carpet 舱经
  P1 读 nexus-api.jar（bay extra）定义 MinecraftServer stub（32724B）。
- 双段链塌缩机制（1.16.5 实锚）：同一方法 isSingleplayerOwner→`a`（ProGuard 直键）、
  method_19466→`a`（NsmeBridgeFabricMember tiny 桥）、m_7779_→`a`（SRG 链）+ stub 自带
  obf 直名 `H` 与 mojmap getServerVersion→`H`、intermediary method_3827→`H` ——
  remap 后同签名多桥 → ClassFormatError。
- 修复点（名下）：TranslationEngine.remapNamespace 桥段——ClassRemapper 输出侧
  加生成去重（同签名唯一桥，首见保留）。

## 修复（15:45 UTC）

**名下变更：`src/nexus/translate/TranslationEngine.java`（仅桥段生成去重点）**
1. `remapNamespace`：ClassRemapper 与 LoaderAwareClassWriter 之间插入
   `BridgeMemberDedup` 输出侧去重访客；
2. 新增嵌套类 `BridgeMemberDedup`（R8-2）：同名同描述符成员（方法与字段）
   首见保留、后见丢弃（return null）+ `BridgeDedup:` 留痕一行。调用点按
   name+desc 绑定，幸存桥服务全部别名调用面；合法类文件本无同名同描述符
   双成员（JVMS 4.7），去重只救不改。NexusClassLoader 零改动（症状面非根因）。

## 伪场景 A/B（/home/z/r82，生产链路同构：host=1.16.5 server mappings +
fabric tiny 桥 + mcp_config_1.16.5 双段 SRG 链（含跨版桥 armed）+
FABRIC_CHAIN_TINYREMAPPER 会话 + nexus-api.jar 真实 MinecraftServer 桩 32724B）

**A 面（修复前复现）**：rewrite 输出 32944B 含 20 组重复方法签名
（`H()Ljava/lang/String; x3`、`a(Lcom/mojang/authlib/GameProfile;)Z x3`、`O()Z x3`…），
defineClass → `ClassFormatError: Duplicate method name "O" with signature "()Z"`
——与 round_3（"H"）/round_15（"a(GameProfile)Z"）生产实证同族同因。

**B 面（修复后）**：`BridgeDedup: ... collapsed 27 duplicate bridge member(s),
first kept, e.g. O()Z`；重复签名=0；**defineClass OK**；H=1、a(GameProfile)=1
（单桥）；输出 31514B，EXIT=0 PASS。

## 回归对照

carpet.CarpetServer（普通 mod 类，同双段链会话）remap 输出 sha256 前后引擎
**逐字节相同**（e28864ee…8193B，零重复）——去重只作用于塌缩重复面，非冲突类零扰动。

## 编译验证

- 修复文件闭包编译 EXIT=0（javac -sourcepath src，TranslationEngine +
  NexusKernel + NexusClassLoader 全闭包）；
- 并行代理 R8-12（jei RL 桥）同文件后续合入后再验证：组合态编译 EXIT=0、
  A/B 场景与回归全部复跑 PASS（区块互不冲突）。

## 预期收益与边界

- F 簇 2 槽（carpet-1.16.5 / carpet-1.20）：MinecraftServer 桥桩由必崩
  ClassFormatError 变为单桥可定义、舱探测继续（后续 verdict 取决于下游面）；
- 同族面普惠：全部 5160 桥接 stub 的多命名形态塌缩（H/O/V/a/j/f 等重复
  签名）均获生成去重保护；字段重复（"Duplicate field" 面）同规覆盖。

## 进度

- [x] 建进度文件
- [x] 定位桥接类生成代码（TranslationEngine.remapNamespace / 桥接 stub=nexus-api.jar）
- [x] 分析双段链重复生成根因（多命名形态别名塌缩）
- [x] 伪场景复现（修复前 A 面：20 组重复签名 + ClassFormatError）
- [x] 修复生成去重（BridgeMemberDedup，同签名唯一桥）
- [x] 伪场景复现验证（修复后 B 面：单桥 + defineClass OK + sha256 回归零扰动）
- [x] 编译验证（单文件闭包 + 并行合入组合态均 EXIT=0）
