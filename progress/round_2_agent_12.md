# R2-12 V8SelfTest 自检面扩展

STATUS: DONE

## 目标
V8SelfTest 汇报 transpiler（直通/降级/拒绝）、jarjar 提取、GL 桥接 forwarded/degraded 计数，输出一行汇总。

## 改动（名下文件，最小侵入）
1. `src/nexus/load/JavaVersionTranspiler.java`：仅补 `public static int passthroughCount()`（PASSTHROUGH 计数器 R1-12 已有，仅缺公共 API）。
2. `src/nexus/load/JarJarExtractor.java`：新增 `EXTRACTED` AtomicInteger + `public static int extractedCount()`；在两条 `[JARJAR] extracted` 清单行打印点（新提取落盘 + 同内容去重复用）同步递增——计数与清单行 1:1。其余逻辑零改动。
3. `src/nexus/render/opengl/GLDispatch.java`：**未动**——`forwardedCount()/degradedCount()` R1 已存在（零改动避让 SA-2.2 邻域）。
4. `src/nexus/selftest/V8SelfTest.java`：
   - 转译读数由 `nexus.compat` 切到 `nexus.load` 规范实现（管线 NexusClassLoader L278 实际调用者；compat 读数在 F11 场景恒为 0，属误报面）；
   - 新增公共 `selftestSummary()`，runF11 内打印 `[V8-SELFTEST] transpiler=passthrough:N/transpiled:N/rejected:N jarjar=extracted:N gl=forwarded:N/degraded:N`。

## 编译验证
任务指定命令原样执行（4 文件，含未改的 GLDispatch）：COMPILE_EXIT=0（仅仓库既有 mixin 注解处理器提示性 Note）。运行期另需 `src/nexus/api/NexusProbeExitException.java`（ExitGuard 注入引用，纯 JVM 跑 f11 时须在 cp 上，非源改动）。

## 纯 JVM 运行输出
1) `V8SelfTest f11 /tmp/r2a12-work`（exit 0）：
```
[F11-SELFTEST] original class v65 (jvm max v65) -> forged v70
[F11-SELFTEST] control (plain loader) failed as expected: UnsupportedClassVersionError: ... class file version 70.0 ... only recognizes up to 65.0
[RESULT] [TRANSPILER] nexus.selftest.V8SelfTest V70 -> V65
[F11-SELFTEST] pipeline loaded future class v70 and probe() returned: nexus-v8-f11-probe-ok
[F11-SELFTEST] transpiler counters: targets=V52..V69+jvmMax(V65) transpiled=1 rejected=0 passthrough=0 highestIncoming=v70
[V8-SELFTEST] transpiler=passthrough:0/transpiled:1/rejected:0 jarjar=extracted:0 gl=forwarded:0/degraded:0
[F11-SELFTEST] controlRejected=true pipelineLoaded=true => PASS
```
2) /tmp 临时 main（R2A12Demo，驱动三个面计数走动后调 selftestSummary()）：
```
[JARJAR] extracted .../jarjar/demo-mod.jar/embedded-lib.jar (6 bytes)   (x2, 首轮新提取 + 二轮去重复用)
[TRANSPILER] R2A12Demo V65 -> V51 REJECTED: target below minimum supported V52 (original bytecode kept)
[F12-GL-DEGRADE GL11#glClearColor: host carries no LWJGL GL class; ... no-op
[V8-SELFTEST] transpiler=passthrough:1/transpiled:0/rejected:1 jarjar=extracted:2 gl=forwarded:0/degraded:2
```

## REQUESTS
1. （接线/主代理）`NexusKernel` boot 行 `F11-TRANSPILER` 仍读 `nexus.compat.JavaVersionTranspiler`（旧实现，运行计数恒 0）——建议切 `nexus.load`（本轮未动：不在名下文件）。V8SelfTest 已切。
2. jarjar `extractedCount()` 语义 = `[JARJAR] extracted` 清单行数（含同内容去重复用）；后续若清单行语义调整需同步该计数点。
