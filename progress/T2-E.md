# T2-E 进度：NexusClassLoader V4-07 修复 + EntrypointInvoker Quilt 垫片

## 任务
- 独占：`src/nexus/load/NexusClassLoader.java`、`src/nexus/load/EntrypointInvoker.java`
- (a) V4-07：loadClass 第二定义路径加 `!(dropInSandbox && name.startsWith("net.minecraft."))` 守卫
- (b) PARENT_FIRST_PREFIXES 追加 `"nexus.runtime."`（行为探针运行时 parent-first）
- (c) EntrypointInvoker Quilt ModContainer 垫片：留痕 + 语义默认值（引用
  nexus.runtime.BehaviorProbe），绝不抛 UOE

## 状态：已完成（收工 2026-12-31 12:06 UTC）

## 已完成（守卫插入精确行号与语义说明）

### NexusClassLoader.java（两处根因修复）
1. **V4-07 dropin 沙箱泄漏修复**（第 223-230 行）：
   `loadClass` 的"第二定义路径"（父链 CNFE 后从本舱 URL 裸读字节并经管线
   defineClass 的路径，即 v6 注释"父链（内核）缺失：本舱 URL 的字节经完整管线定义"处）
   原条件 `if (!isSelfDefined(name)) {` 改为：
   ```java
   if (!isSelfDefined(name)
           && !(dropInSandbox && name.startsWith("net.minecraft."))) {
   ```
   语义：drop-in 沙箱中 net.minecraft.* 不得经第二路径定义。历史根因：v4 F6 的
   findClass 层封死与第一路径的 SANDBOX-REDIRECT（第 179 行，未动）都只拦得住
   "子优先"那条路；父链 miss 后第二路径照样把替换类 define 进隔离域，宿主原版类
   被舱内副本遮蔽 → drop-in 场景瞬崩（RECOVERY_V9 §2 "V4-07 根因修复"逐字对应）。
   附加中文注释（223-228 行）说明根因与 V4-07 对应关系。
2. **parent-first 白名单**（第 52-55 行）：PARENT_FIRST_PREFIXES 在 "nexus.hooks."
   之后追加 `"nexus.runtime.",`（含中文注释）：BehaviorProbe 由内核提供，若被
   mod 隔离域子优先定义会产生"双探针"（各舱留痕互不可见、recordedCount/tail
   记账分裂）。

### EntrypointInvoker.java（Quilt 垫片，绝不抛 UOE）
1. **QSL 入口代理改写**（第 259-276 行）：原裸代理（id() 之外一律抛
   UnsupportedOperationException —— Quilt 模组在 onInitialize(ModContainer) 内
   首次触碰 metadata()/getRootPaths() 即瞬崩）改为回调 `quiltContainerInvoke`。
2. **quiltContainerInvoke**（第 291-329 行）：id() 返回真实 modId（真实数据非
   垫片）；Object 方法给常规语义（hashCode/equals/toString）；其余方法
   `nexus.runtime.BehaviorProbe.record("nexus.load.EntrypointInvoker.quiltModContainer",
   方法名->返回类型)` 留痕后返回语义默认值。
3. **quiltShimDefault**（第 331-382 行）：主径 typedDefault()（T2-B 契约：原生/
   包装零值、零长数组、List/Set/Map 空集合、Optional.empty、其余内部委托
   instance()），兜底 instance()，全 catch 后退 null（引用类型 null=ABSENT 语义）；
   原生类型本地零值兜底（代理层原生返回 null 会 NPE，违反 no-throw 铁律）。

## 验证结果（全部真实执行）

### 编译
- 命令（任务指定 JDK 路径已失效，见"阻塞"；用 Adoptium JDK 21.0.13.1+2 等价执行）：
  `javac -encoding UTF-8 -cp <lib 全量依赖 26 jar> -d /tmp/t2e-classes -sourcepath src
  src/nexus/load/NexusClassLoader.java src/nexus/load/EntrypointInvoker.java`
  → **exit 0**（任务原始命令缺 -cp，无第三方 jar 时任何文件都编不过：ASM/Mixin
  来自 lib/，与 build.sh 的 CP 一致）。
- 重试记录：首跑 4 error 全为 `package nexus.runtime does not exist`（T2-B 未完成）；
  按规程 sleep 60 重试，第 7 次（12:01）BehaviorProbe.java 出现，**COMPILE OK**。
  T2-B 契约签名（record/granted/typedDefault/instance/recordedCount/tail）与本任务
  引用完全兼容。

### 冒烟 1：/tmp/T2EMain.java（NexusClassLoader 行为，5/5 ALL PASS）
自建 fixture jar（fixtures/src/dropin 两类源码编译）：沙箱舱
`new NexusClassLoader("…", fixture, null, true)`：
- [1] loadClass("java.lang.String") 正常（bootstrap 副本）
- [2] 附加类 net.example.dropin.DropInAdditive 子优先定义在舱内
- [3] **V4-07**：loadClass("net.minecraft.server.MinecraftServer")（舱 jar 内真实
  存在替换字节）→ SANDBOX-REDIRECT 日志 + CNFE（未定义进舱）= 守卫生效
- [4] 对照：dropInSandbox=false 同 jar 替换类正常经管线定义在舱内
  （patchMarker=DROP-IN-PATCHED-FAKE，证明守卫只影响沙箱模式）
- [5] **parent-first**：舱 jar 携带 BehaviorProbe.class 副本（影子 jar）仍来自
  父链 AppClassLoader，舱内副本未被采用
- **反事实验证**（/tmp 拷贝移除守卫重编译运行）：无守卫时 [3] FAIL
  "replacement DEFINED IN BAY (sandbox leak)"——复现历史 V4-07 瞬崩根因；移除
  "nexus.runtime." 前缀时 [5] FAIL "probe defined in bay"（双探针）。两处修复均被
  证明是决定性差异。

### 冒烟 2：/tmp/T2EQuilt.java（Quilt 垫片端到端，4/4 ALL PASS）
自建 QSL mod（onInitialize(org.quiltmc.loader.api.ModContainer)，真实签名形态）经
EntrypointInvoker.probe()：
- [Q1] verdict=NEXUS_LOADED（mod 完整跑完，不瞬崩）
- [Q2] "QSL ModInitializer.onInitialize(ModContainer) OK"
- [Q3] 容器语义逐项精确：id=t2e-quilt（真实 modId）、metadata=null（接口 ABSENT）、
  roots=size=0（空集合）、compareTo=0（原生默认）、toString 稳定——无任何 UOE
- [Q4] BehaviorProbe.recordedCount() 0→4，tail 含
  "nexus.load.EntrypointInvoker.quiltModContainer :: metadata/getRootPaths/compareTo"

## 阻塞 / 环境缺口（请主代理与 T2-K 关注）
1. **任务指定 JDK 不可用**：`/home/z/my-project/tools/jdk21/bin/javac` 不存在——
   tools/jdk21/bin/ 为空目录（沙箱回收清空可执行文件）；/home/z/my-project/jdk/bin、
   jdk17/bin 同样为空；系统仅 openjdk-21-**jre**-headless；jdk17.tar.gz 是无编译器
   运行时镜像。本代理已下载完整 JDK21（Adoptium 21.0.13.1+2，207MB）到
   /tmp/t2e-jdk-dl/jdk21.tar.gz 并解压 /tmp/t2e-jdk/ 用于验证——**/tmp 不持久**，
   主管线（build.sh 用 JDK=/home/z/my-project/tools/jdk21）前必须由 T2-K 或主代理
   把 JDK 原位恢复到 tools/jdk21（可直接复用该 tarball 重解压，或重新下载）。
2. 无其他阻塞：T2-B 的 BehaviorProbe 已就位且契约兼容；本任务两项源码修改均编译
   通过、冒烟全绿。

## 交接
- src/nexus/selftest/V4SelfTest.java（他方独占）的 testDropInSandbox 判据与本冒烟
  [3] 完全一致（CNFE 或 loader!=舱 = 未泄漏），主代理 build.sh + --selftest 后
  V4-07 应稳定 PASS（dist/fixtures/fixture-dropin.jar 已在仓库内）。
- 本任务未动 V4SelfTest/SelfTestRunner 及任何独占清单外文件；/tmp 下
  T2EMain.java/T2EQuilt.java/反事实验证树均为不入库测试资产。
