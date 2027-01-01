# Round 6 Agent 1 (SA-6.1) — R6-1 TConfigure 桩成员（dispatch R6-2 消账）

- Task ID: R6-1（round6_dispatch_plan.md §2 R6-2 行 / R4-2 REQUEST #R4-2-1）
- Agent: SA-6.1
- Started: 2027-01-01 14:05:08Z · Ended: 2027-01-01 14:11:00Z
- STATUS: DONE

## REQUESTS（任务四步）

1. ✅ 定位桩：`src/net/minecraftforge/common/ForgeConfigSpec.java`（grep "class ForgeConfigSpec"
   3 命中：主类 + $ValueSpec + $Range；Builder 嵌套类既有 define/defineInRange/build 面，
   缺 configure —— R4-2 判定属实）。
2. ✅ 补成员：`Builder.configure`（名下文件唯一改动，+34 行，见下）。
3. ✅ 签名规格逐字 + 编译验证（javac EXIT=0）。
4. ✅ 纯 JVM 自测（单 JVM，反射 + 直调 + 桥回归）全 PASS。

## 实现（src/net/minecraftforge/common/ForgeConfigSpec.java，Builder.build() 之后）

```java
public <T> org.apache.commons.lang3.tuple.Pair<T, ForgeConfigSpec> configure(
        java.util.function.Function<Builder, T> consumer) {
    Object bridged = nexus.translate.nsme.NsmeBridgeConfigSpec.configureBridge(
            this, b -> consumer.apply((Builder) b));
    if (bridged instanceof org.apache.commons.lang3.tuple.Pair) {
        @SuppressWarnings("unchecked")
        org.apache.commons.lang3.tuple.Pair<T, ForgeConfigSpec> typed =
                (org.apache.commons.lang3.tuple.Pair<T, ForgeConfigSpec>) bridged;
        return typed;
    }
    return org.apache.commons.lang3.tuple.Pair.of(consumer.apply(this), build());
}
```

## Pair 形态勘验（决策依据）

- lib/commons-lang3.jar 有 `org.apache.commons.lang3.tuple.Pair`（of/getLeft/getRight javap 实证）；
  lib/datafixerupper.jar 有 `com.mojang.datafixers.util.Pair`——两者皆在库。
- 但 TConstruct 真实 NSME（dual_1.16.5.json 逐字，R4-2 桥 REAL_DIAGNOSTIC）期望
  **commons-lang3** Pair，且 `stubSignatureSpec()[2]` missingRealDesc =
  `(Ljava/util/function/Function;)Lorg/apache/commons/lang3/tuple/Pair;`——任务"逐字一致"硬约束
  → 选 commons-lang3（mojang datafixers 为 1.18+ Forge 形态，本 1.16.5 槽不适用）。

## 行为语义

委托 `NsmeBridgeConfigSpec.configureBridge`（apply 消费者 → 反射 build() → TCCL Pair.of）
→ Object 收窄回真实泛型 Pair；桥 null（Pair TCCL 不可达，已 warn 落盘）时按真实 Forge 语义
兜底 `Pair.of(consumer.apply(this), build())`（消费者异常自然上抛；define 面 putIfAbsent 幂等）。
split-kernel-api 合规：commons-lang3 非 MOVABLE 前缀永不下沉；movable→kernel 引用同既有
NexusLogger 先例（build 审计只查 kernel→moved 方向）。

## 编译/自测输出（逐字）

- 编译：`tools/jdk21/bin/javac -d /tmp/r61_out -cp "lib/*" -sourcepath src
  src/net/minecraftforge/common/ForgeConfigSpec.java` → **EXIT=0**（仅 note 级 mixin processor 提示）。
- 自测（`java -cp /tmp/r61_out:/tmp/r61_test:lib/* TestR61`，EXIT=0）：

```
A. owner=net.minecraftforge.common.ForgeConfigSpec$Builder name=configure
   erased=(Ljava/util/function/Function;)Lorg/apache/commons/lang3/tuple/Pair;  spec=(Ljava/util/function/Function;)Lorg/apache/commons/lang3/tuple/Pair;  -> VERBATIM-OK
B. reflective invoke -> real commons-lang3 Pair; left=ConfigValue(same-instance=true,get=true) right=ForgeConfigSpec(loaded=true,keys=1)  left=true right=true
C. typed direct call -> left=R61 right.loaded=true keys=1  -> OK
D. NsmeBridgeConfigSpec self-test: PASS (spec=true detector=true behavior=true; exercised (real Builder + commons-lang3 Pair))
== R6-1 self-test: PASS ==
```

（A=反射擦除 desc 与 stubSignatureSpec()[2] 逐字相等；B=反射调 configure 传 Function：
返回真实 commons-lang3 Pair，left=消费者返回的同一 ConfigValue 实例、right=已封口
isLoaded spec 且键入表；C=编译期泛型直调=TConstruct 调用面形态；D=R4-2 桥回归无回退。）

## REQUESTS（转主代理/下游）

1. **R6-4（SA-5.3）**：`NsmeBridgeRegistry.dispatch` 运行期消费接线仍未实证（本任务只落桩成员，
   未动桥/注册表）。
2. **R6-1 主代理收割前置**：TConstruct ×4 翻绿需 dist 重建 + 复跑（本桩+R4-2 桥二件套已在树）。
3. R6-15 防回退断言可将本文件 A 项（desc 逐字）纳入固化清单。
