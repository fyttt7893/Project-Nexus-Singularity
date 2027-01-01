# Round 8 Agent 5 (R8-5) — create-1.21.1 / aeronautics neoforge 面（C 簇 2 槽）

> 任务：① aeronautics jarinjar 内 @Mod entry 类定位（EcosystemDetector/ModScanner bundled 扫描深度）；
> ② create-1.21.1 VerifyError（com/simibubi 段 ModelBuilder→ModelFile）——javap 定形修复。
> 纪律遵守：静态验证（不跑真实游戏）；javac JDK21 编译验证；未动 git/build.sh/dist 制品。

## 状态

- [x] 00 进度文件建立
- [x] 01 槽位现状勘验（R01:4390-4391 诊断行 + jar 定位）
- [x] 02 aeronautics jar 结构分析
- [x] 03 JarIntrospector bundled @Mod 扫描深度段实施
- [x] 04 create-1.21.1 com/simibubi 段 javap 定形
- [x] 05 桩面修复（继承形态归位 + 引用面补齐）
- [x] 06 编译验证 + CheckClassAdapter 静态验证（A/B 对比）
- [x] 07 结论与移交

## 一、定位（根因链）

### ① aeronautics `no @Mod annotated class`（R01:4391）
- 外层 `create-aeronautics-bundled-1.21.1-1.3.3.jar` = **lowcodefml 壳**：仅
  neoforge.mods.toml（modId=aeronautics_bundled）+ `META-INF/jarjar/` 3 内嵌 jar + png，
  **0 个 class**（R01 SCAN 行 classes=0）。
- @Mod 实体在内层 `dev.eriksonn.aeronautics.aeronautics-neoforge-1.21.1-1.3.3.jar`：
  `dev/eriksonn/aeronautics/neoforge/AeronauticsNeoForge.class`
  @Mod("aeronautics")（javap 实锚，RuntimeVisibleAnnotations `Lnet/neoforged/fml/common/Mod;`），
  ctor=(IEventBus, ModContainer)——ForgeKernel.constructMod 注入式构造器已支持；
  `AeronauticsNeoForgeClient`（dist=CLIENT）zip 条目序在后。内层三 jar（aeronautics/
  offroad/simulated）各含 2 个 @Mod 类，共 6。
- @Mod 扫描唯一现场 = `nexus.scan.JarIntrospector.introspect`（ModScanner.scanDeep 调用；
  EcosystemDetector 无 @Mod 面——主链 readForgeToml 已 NEOFORGE 命中，不涉改）。
  旧扫描只走外层条目 → modAnnotatedClasses 空 → ForgeKernel.loadMod:120 直判
  "no @Mod annotated class found"。

### ② create-1.21.1 VerifyError（R01:4390）
- javap create-1.21.1-6.0.10.jar `CreateRegistrate.lambda$paletteStoneBlock$7`：
  bci31 `BlockModelProvider.cubeAll:(String,ResourceLocation)ModelBuilder` → bci34
  `RegistrateBlockstateProvider.simpleBlock:(Block,ModelFile)V`——**实参位
  ModelBuilder 必须可赋值 ModelFile**（真实 NeoForge `ModelBuilder<T> extends ModelFile`）。
- v9.1 桩反边：`ModelBuilder extends BlockModelBuilder`（inheritance-map evidence=90 误读，
  真实方向相反）→ 类链接期 "Bad type on operand stack"。
- RefScan（自建 ASM 工具）全语料引用面：51 成员/字段引用 vs 桩面，另有 12 处缺口
  （cubeAll/cubeColumn/slab 族、texture(String,RL)、getExistingFile、withExistingParent(String,RL)、
  predicate(RL,float)、existingFileHelper 字段、BlockStateProvider$ConfiguredModelList 类——
  Registrate-MC1.21 内 checkcast 目标）。aeronautics 内层 simulated 段引用面同族。

## 二、代码变更（名下文件）

| 文件 | 变更 |
|---|---|
| `src/nexus/scan/JarIntrospector.java` | **R8-5 扫描深度段**：外层 0 个 @Mod 时 `scanBundledJarJar` 下钻 `META-INF/jarjar/*.jar`（深度 1，JarInputStream 流式）；提炼 `scanClassBytes` 外层/内层共用；外层已有 @Mod 的常规 mod 行为不变（其余 71 槽零扰动） |
| `src/net/neoforged/neoforge/client/model/generators/ModelBuilder.java` | 继承归位 extends ModelFile。**注：SA-8.6（R8-6）并行同根修复在案（其 ModelBuilder extends ModelFile 版本落盘于我先）**——已合并保留其头注/成员（parent/texture/renderType 返 this），R8-5 增补 `texture(String,ResourceLocation)` 重载（语料上溯解析位） |
| `.../BlockModelBuilder.java` | extends ModelBuilder（反边归位；BlockModelBuilder<:ModelBuilder<:ModelFile） |
| `.../ItemModelBuilder.java` | extends ModelBuilder（中段补位，原直挂 ModelFile） |
| `.../BlockModelProvider.java` | +8 方法（cubeAll/cubeBottomTop/cubeColumn/cubeColumnHorizontal/slab/slabTop/withExistingParent(String,RL)/getExistingFile）+existingFileHelper 字段 |
| `.../ItemModelBuilder$OverrideBuilder.java` | +predicate(ResourceLocation,float) |
| `.../BlockStateProvider$ConfiguredModelList.java` | **新建**（Registrate checkcast 目标；Iterable 形态） |
| `build/inheritance-map.properties` + `docs/inheritance/inheritance-map.properties` | 3 继承边同口径回写（declared 标注，非 evidence）+ 新类行 |

## 三、验证（全静态）

1. **javac 编译（JDK21）**：model-generators 全包 + JarIntrospector → exit 0；
   nexus/scan 全包（含 SA-8.1 在编 ModScanner）consumer 复验 → exit 0。
2. **[A] 扫描深度 A/B**（fix-classes 覆盖 build/classes 对照）：
   STALE=classes 0/@Mod 空（R01 症状复现）；FIX=classes=1136、modAnnotated=6
   （首位 `dev.eriksonn.aeronautics.neoforge.AeronauticsNeoForge`，client 类列后）、ebus=9。PASS。
3. **[B] 引用面核对**：51 引用逐一反射比对 → missing=0；
   ModelBuilder<:ModelFile=true（bci34 约束）、BlockModelBuilder<:ModelBuilder=true。PASS。
4. **[C] CheckClassAdapter 数据流验证**（create-1.21.1 + bundled registrate/flywheel/ponder，
   com/simibubi+com/tterrag 共 2780 类，全 lib 类面）：
   STALE analyze-fail=247（model-generators 族 **20**）→ FIX analyze-fail=229（model-generators 族 **0**）。
   VE 族全消；余 229 为他簇（MC 桥 Level/LevelReader、DataComponents 等——非 R8-5 名下，R8-6/后续）。
5. `tools/inheritance_checker.py` → OK（无环/extends 可解析/enum 无 implements）。

## 四、移交 / REQUESTS

1. **集成面**：src 已就绪（含与 SA-8.6 的 ModelBuilder 合并态）；dist/nexus-loader.jar +
   dist/lib/nexus-api.jar 需集成阶段重建（split-kernel-api 闭包会把 ModelBuilder/
   BlockModelBuilder 随 ModelFile 下沉 api-classes——预期行为）。本轮未动 dist。
2. 与 SA-8.6（R8-6）在 ModelBuilder 上同根撞车：两修复方向一致（extends ModelFile），已无损合并；
   建议 INDEX 合并归账 "ModelBuilder 继承边=双代理共识面"。
3. aeronautics 预期下一形态：entry 可构造后（注入式 ctor）如遇构造链 NCDFE（sable/offroad 内层
   依赖）属后续深挖面；jarjar 三内嵌 jar 已入 bay（buildLoader collectJarJar 在案）。
4. 残余 229 失败为 create com/simibubi 段 MC 桥缺口清单（可作 R8-6/B 簇输入，
   c_stale.txt/c_fix.txt 于 /home/z/r85work/）。
