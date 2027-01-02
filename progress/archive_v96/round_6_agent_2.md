# Round 6 Agent 2 (SA-6.2) — Lazy.of 桩成员

Task ID: R6-2
STATUS: DONE（收工 2027-01-01 14:10 UTC）
时间: 2027-01-01 14:00–14:10 UTC

## REQUESTS（受理自 R4-2 REQUESTS #2 / dispatch R6-3）
- Lazy.java 补 `public static <T> Lazy<T> of(java.util.function.Supplier<? extends T> supplier)`
  （规格 = NsmeBridgeForgeLazy.stubSignatureSpec()：owner `net.minecraftforge.common.util.Lazy`，
  desc `(Ljava/util/function/Supplier;)Lnet/minecraftforge/common/util/Lazy;`，access static）。
  消化目标：create-1.20.1 @1.16.5/1.18.2 server 槽 ICCE `Lazy.of(Supplier)`（MODLIB_API）。✅ 已完成。

## 实现（名下文件：src/net/minecraftforge/common/util/Lazy.java，唯一改动）
- 定位：grep `class Lazy` → 桥规格 owner 为准 → `src/net/minecraftforge/common/util/Lazy.java`
  （v9.1 StubGenerator 桩，原仅 `public Object get()` 返回 null）。
- 补员（行为级真实缓存语义，桩风格 BehaviorProbe.record 保留）：
  - `public static <T> Lazy<T> of(Supplier<? extends T> supplier)`：不预求值（延迟），
    持有 supplier；null 容忍（不抛）。
  - `public Object get()` 升级：首个 get() 求值 supplier 一次并记忆化（`resolved` 标志区分
    「未求值」与「求值得 null」——null 结果同样记忆化，恰好求值一次）。
  - 类升泛型 `Lazy<T>`（擦除 `Lnet/minecraftforge/common/util/Lazy;` 不变，二进制兼容）；
    实例字段 supplier/resolved/value（原桩无实例字段，自建照 BehaviorProbe 桩风格）。
- 兼容约束（已实证保全）：
  ① 不显式声明构造器 → 隐式 public 无参 `<init>()V` 保留（NsmeBridgeForgeLazy.ofBridge
    反射构造 + NsmeBridgeConsumption 影子 sawNoArgCtor 双依赖）；
  ② NsmeBridgeConsumption.memberResolvable 现命中真实 `of` → 影子自动让位（真类优先，
    生产路径 predefineInto 不再注入——避免影子与真成员重复）；
  ③ get() 擦除 desc `()Ljava/lang/Object;` 不变（影子 get 摘除匹配面不破）。

## 编译验证（/home/z/my-project/tools/jdk21，JDK21）
- `javac -d /tmp/r62_out -cp "dist/lib/*" -sourcepath src src/net/minecraftforge/common/util/Lazy.java` → EXIT=0。
- javap -s 擦除面（与 stubSignatureSpec 逐字一致）：
  ```
  public static <T> net.minecraftforge.common.util.Lazy<T> of(java.util.function.Supplier<? extends T>);
    descriptor: (Ljava/util/function/Supplier;)Lnet/minecraftforge/common/util/Lazy;
  public net.minecraftforge.common.util.Lazy();   // 无参 <init> 保留
    descriptor: ()V
  public java.lang.Object get();
    descriptor: ()Ljava/lang/Object;
  ```

## 纯 JVM 自测（/home/z/tmp_r62_test/LazyOfTest.java，非树内文件）
```
A PASS lazy-defer: supplier not invoked at of()
B PASS memoize: supplier invoked once across 3 gets, same identity
C PASS null-supplier: of(null).get()==null, no throw
D PASS null-value-memoize: 2 gets -> null, supplier invoked once
E PASS spec: public static of(Supplier)->Lazy, desc=(Ljava/util/function/Supplier;)Lnet/minecraftforge/common/util/Lazy; (matches stubSignatureSpec), no-arg <init> present
=== R6-2 Lazy.of self-test: PASS (5/5) ===
```
桥回归（无回归）：
```
NsmeBridgeForgeLazy self-test: PASS (spec=true detector=true behavior=true; exercised (real Lazy stub))
NsmeBridgeConsumption self-test: PASS (dispatch=true registered=true generation=true; exercised (real Lazy stub shadow); learned=[])
```

## REQUESTS（本轮提出）
1. **#R6-2-1（主代理）**：dist 重建 + create-1.20.1 @1.16.5/1.18.2 server 槽复跑——
   Lazy.of ICCE 应翻绿（另 R6-1 Builder.configure 同批；1.20.4/24w06a 的 `clf.f_256750_`
   SRG 字段与 client registrate jarjar 链不归本项）。
2. **#R6-2-2（StubGenerator owner）**：Lazy.java 已含 v9.6 手工补员（类头注释标记），
   再生成时须保留 `of` 静态工厂与无参 `<init>`（否则桥链断）。
