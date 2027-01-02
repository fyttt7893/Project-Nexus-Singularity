# Round 5 · SA-5.2 · ForgeConfigSpec$Builder.define 缺口根修（混沌 NSME Top-2 ×12）

- 代理：SA-5.2（Round 5）
- 拥有文件（仅改此一份）：`src/net/minecraftforge/common/ForgeConfigSpec.java`（+ 本进度文件 + 冒烟证据 `results/sa52_smoke/**`）
- 约束遵守：零 git 操作、零 ASM 手写 net/minecraft 类、未启动游戏；仅改领地文件
- JDK：`/home/z/my-project/tools/jdk21`（javac 21）
- 入档时点：2027-01-02 09:1xZ

## STATUS

**DONE — Top-2 根修落位 + define 族全面加宽。** 真实缺员（`results/round_16/nexus-report.json` 逐字，NSME-BRIDGE 累计 40 条）：

```
java.lang.NoSuchMethodError: 'net.minecraftforge.common.ForgeConfigSpec$ConfigValue
  net.minecraftforge.common.ForgeConfigSpec$Builder.define(java.lang.String, java.lang.Object, java.util.function.Predicate)'
  @ mekanism.common.config.value.CachedFloatingLongValue.define(CachedFloatingLongValue.java:70)
```

以 `data/component_pool` 真实 Forge mod 字节码（12 个 1.20.1 Forge jar 的 `ForgeConfigSpec$Builder` Methodref 全量 javap 扫描）为基准，补齐 **24 个 define 族重载**（Builder public define* 方法 13 → **37**），全部行为级实现（真实 values/validators 表登记 + 校验语义 + BehaviorProbe 留痕），并顺带根修 defineList 默认值 CCE 隐患。编译通过；冒烟 **36/36 PASS**（mod 字节码引用面对齐 **12/12**、真实 Forge 规范族 **31/31**）。

## CHANGES（重载清单，+24）

审计方法：`javap -p -c` 扫 component_pool 全部 jar 中引用 `ForgeConfigSpec$Builder` 的类（二进制 grep 定位 → javap 提取 Methodref），聚合去重得真实链接面 12 descriptor；叠加真实 Forge 1.20.1 API 规范族（String/List 双路径）核对缺口。

### ① define 对象族（+5）
| 重载 | 真实引用宿主 | 行为 |
|---|---|---|
| `<T> ConfigValue<T> define(String, T, Predicate<Object>)` **（Top-2 根修）** | Mekanism（CachedFloatingLongValue/CachedResolvableConfigValue 族，NSME ×40 实录） | 注册默认值 + 校验器；get() 时非法值回落默认（真实 Forge config 修正语义） |
| `<T> ConfigValue<T> define(List<String>, T, Predicate<Object>)` | （对称补位） | 同上 |
| `<T> ConfigValue<T> define(String, T, T min, T max)` | 真实 Forge 面（任务书指定族） | Comparable 区间校验器 |
| `<T> ConfigValue<T> define(List<String>, T, T, T)` | （对称补位） | 同上 |
| `BooleanValue define(List<String>, boolean)` | 真实 Forge 面 | 同 define(String,boolean) |

### ② defineInRange 族（+7）
`int/long/double` 的 **List 路径**三形态（真实 Forge 面）+ 泛型四形态：
`<T> defineInRange(String, T,T,T)`、`defineInRange(List, T,T,T)`、`defineInRange(String, T,T,T, Class<T>)`、`defineInRange(List, T,T,T, Class<T>)`（Byte/Short/Float 等经泛型走通；Class 形态为真实 Forge 1.16.5+ 签名）。
既有 int/long/double String 形态保留并升级为区间校验（get() 越界回落默认）。

### ③ defineInList 族（+2，此前完全缺失）
`<T> ConfigValue<T> defineInList(String, T, Collection<? extends T>)` + List 路径形态——取值成员校验（非成员回落默认）。

### ④ defineEnum 族（+7，此前仅 2 形态）
- `defineEnum(String, V, V...)`（@SafeVarargs）、`defineEnum(String, V, Predicate<Object>)`
- **`defineEnum(String, V, EnumGetMethod)`**（balm-forge-1.20.1-7.3.44 BalmForgeConfig 真实链接）
- List 路径四形态：`(List, V)`、`(List, V, Collection)`、`(List, V, Predicate)`、`(List, V, EnumGetMethod)`
- EnumValue 升级：携带 nightconfig `EnumGetMethod`（NAME / NAME_IGNORECASE / ORDINAL_OR_NAME / ORDINAL_OR_NAME_IGNORECASE 四种真实解析语义）+ acceptableValues 成员校验（原 Collection 重载此前忽略入参，现行为化）。

### ⑤ defineList / defineListAllowEmpty 族（+3）
- `defineList(List<String>, List, Predicate)`（真实 Forge 面）
- **`defineListAllowEmpty(String, List, Predicate)`**（balm ConfiguredList/ConfiguredSet 真实链接，1.19.x 形态签名）+ `(List, List, Predicate)` 对称形态
- 既有 Supplier 双形态保留。

### ⑥ 行为级修复（同文件，重载之外）
| 项 | 修前 | 修后 |
|---|---|---|
| defineList/defineListAllowEmpty 默认值存储 | 存 `String.join` 拼接串 → `get()` 返回 String 强转 List → **CCE**（Botania rannuncarpus 黑名单等真实调用即崩） | 存真实 List；get() 返回 List（冒烟 T7/P1 实证） |
| List 值持久化 | `String.valueOf(List)` = "[a, b]" 不可逆 | 逗号分隔 + `splitList` 读回（兼容历史括号形态）；round-trip 冒烟 P1 PASS |
| defineListAllowEmpty(String,...) 键 | 裸 path（丢 push/pop 前缀） | `key(path)`（与真实 Forge 路径栈语义一致） |
| 校验器登记 | 无 | 新增 `validators` 真实字段表 + `getRegisteredValidators()`；ConfigValue.get() 统一走「值级校验器 → spec 级校验器」双查 |
| 行为留痕 | 无 | 每个 define 路径 `BehaviorProbe.record`（冒烟实证 recordedCount 0→13） |

## COMPILE

```
cd /home/z/my-project/nexus-main && /home/z/my-project/tools/jdk21/bin/javac -encoding UTF-8 -nowarn -proc:none \
  -cp "lib/*" -sourcepath src -d /tmp/sa5_2_classes src/net/minecraftforge/common/ForgeConfigSpec.java
→ exit 0（仅既有 deprecation/unchecked 提示，零 error）
```

附加回归：全部 ForgeConfigSpec 依赖方（`ForgeConfigSpec$ValueSpec/$Range`、`ModConfigSpec`、`NsmeBridgeConfigSpec`、`NsmeBridgeConsumption`、`IConfigSpec`）联合编译 **零 error**（无重载歧义回归——泛型 defineInRange(T,T,T,T) 与 int/long/double 特化形共存，字面量调用走 phase-1 精确匹配）。

Top-2 descriptor 逐字核验（javap -s，编译产物）：
```
public <T> ConfigValue<T> define(java.lang.String, T, java.util.function.Predicate<java.lang.Object>);
  descriptor: (Ljava/lang/String;Ljava/lang/Object;Ljava/util/function/Predicate;)Lnet/minecraftforge/common/ForgeConfigSpec$ConfigValue;
```
（与 NSME 消息 erased desc 逐字一致）

## SMOKE

冒烟程序：`results/sa52_smoke/Smoke.java`（反射枚举 + 真实 Class 构造 descriptor 比对 + 行为断言）；证据日志 `results/sa52_smoke/smoke_output.log`。

```
== Builder define* public methods: 37 ==   （修前 13）
== mod-linkage alignment: 12/12 ==          （component_pool 12 个真实 Methodref 全 PRESENT）
PASS CANONICAL define family (31 forms) :: 31/31
PASS T1 define(S,O,Pred) returns ConfigValue w/ default :: get()=default      ← Top-2 根修点
PASS T1 validator accepts valid :: get()=ok-value
PASS T1 validator rejects invalid -> default :: get()=default
PASS T2 define(S,T,T,T) rejects out-of-range :: get()=50
PASS T3 defineInRange(S,III) invalid -> default :: get()=5
PASS T3 defineInRange(List,III) registers :: get()=5
PASS T3 defineInRange(S,T,T,T,Class) range :: get()=2.5
PASS T4 defineInList accepts member :: get()=B
PASS T4 defineInList rejects non-member -> default :: get()=A
PASS T5 defineEnum EnumGetMethod NAME_IGNORECASE :: get()=BLUE
PASS T6 defineEnum ORDINAL_OR_NAME ordinal :: get()=BLUE
PASS T6b defineEnum Collection restricts :: get()=RED
PASS T7 defineList default is List (no CCE) :: get()=[a, b] (List12)          ← CCE 根修实证
PASS T7 defineList element validator rejects/accepts :: [a, b] / [x, y]
PASS T8a/T8b/T8c defineListAllowEmpty 三形态 :: [] / [s] / [n]
PASS BEHAVIOR define 族留痕（BehaviorProbe.recordedCount 增长） :: 0 -> 13
PASS P1 list round-trip :: get()=[a, b]      PASS P2 int round-trip :: get()=42
== SMOKE SUMMARY: PASS=36 FAIL=0 ==
SA52-SMOKE: ALL PASS
```

（冒烟开发期教训已修：期望 descriptor 一律由真实 `Class` 程序化构造，禁止手写 JVM descriptor 字符串——手写曾致 8 条假 MISSING。）

## REQUESTS

1. **#R5-2-1（主代理/构建）**：本改动在 `src/` 内核桩域，需随下一次 `scripts/build.sh` 全量构建进 `dist/nexus-loader.jar` 后，由混沌 NSME 复跑验证 Mekanism CONSTRUCT 阶段 `LINKAGE_MEMBER_MISSING` 消账（预期 Top-2 ×12 → 0）。
2. **#R5-2-2（NsmeBridgeConsumption 属主，非阻断）**：`define(String,Object,Predicate)` 已实装；若桥侧仍按 MODLIB_API 注入该符号，注意避免双重兜底掩盖真实链接判定（本桩已可直连）。
3. **#R5-2-3（后续观察项）**：balm 另有 `defineListAllowEmpty(String, List, Predicate)`（1.19.x 签名）与 1.20.1 Supplier 形态并存——本桩两者皆收；若后续真实 Forge 1.20.1 环境证明前者不存在，可保留作兼容面（无害）。
