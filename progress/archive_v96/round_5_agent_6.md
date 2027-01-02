# Round 5 Agent 6 (SA-5.6) — data/external 库挂载接线（R4-5 REQUEST 落地）

Task ID: R5-6
STATUS: DONE

## 一、代码改动（1 处，编译通过）
`src/nexus/core/NexusKernel.java` **仅 findPoolDependency**：扩展为双池——
① 新增 data/external/index.json 查询段（置于 v6 components 段之前）：查 index
（modId→file→version；键名含下划线/连字符互通 + 大小写不敏感）→ 核验文件存在
（含防路径逃逸：仅接受 external 同目录纯文件名）→ 按声明方生态选变体（exact 或
fabricLike→FABRIC 桥；跨生态不挂载，v6 语义保持）→ 命中返回，未命中/索引缺失/
损坏回落 components 原路径（行为不变）。
② v6 components 文件名前缀 + scanDeep 段零改动。
- external 先查的严格占优论证：external 仅在持有**同生态**变体时命中（components
  是生态无感首中——真实案例 cloth_config：FORGE 声明方旧路径会错挂 components 的
  neoforge 15.0.166，现命中 external forge 11.1.165，R4-5 #4 意图达成）；external
  无同生态变体时结果与 v6 完全一致。
- 编译：`jdk21 javac -cp dist/nexus-loader-fat.jar` OK（产物在 /tmp/r56_out，
  未写共享 build/）。

## 二、data/external/index.json（IndexGen 探针，走 ModScanner.scanDeep 真实元数据同源链）
modId 键（5）→ 文件 → 版本：
| modId（真实元数据） | 变体 |
|---|---|
| roughlyenoughitems | forge 12.1.785 / fabric 12.1.785 / neoforge 16.0.799 |
| computercraft | forge 1.123.1 / neoforge 1.123.1 |
| crafttweaker | forge 14.0.9 / neoforge 21.0.41 |
| cloth_config | forge 11.1.165 |
| emi | forge 1.1.24+1.20.1+forge / neoforge 1.1.24+1.21.1+neoforge |
nonModLibraries（1）：zencode-JavaAnnotations-0.3.8.jar（无生态元数据，纯注解库，
不可 modId 索引——类覆盖由 CraftTweaker jar 直接内嵌 65 个 org/openzen/zencode 类接手）。
**注意**：CC-Tweaked 真实 modId=**computercraft**（≠文件名 cc-tweaked 前缀）——索引化
正是为此；R4-5 记录的 forge/neoforge 探测已由 IndexGen 双跑证实。

## 三、静态验证（不启动真实游戏；探针 /tmp/r56_probe，反射调 findPoolDependency）
- 池查询模拟 17/17 PASS：REI 依赖声明（mezz:jei 类似场景）forge/fabric/neoforge
  三变体分别命中各自生态 jar；大小写不敏感；computercraft/emi/crafttweaker 双生态
  命中；cloth_config 与 cloth-config（连字符拼写）均命中 forge 11.1.165；jei 仍由
  components 命中（主路径无回归）；QUILT→FABRIC 桥；BUKKIT 跨生态→null（不伪造）；
  未知 modId→null；zencode（非模组）→null。
- 鲁棒性 6/6 PASS：坏 index.json / index 指向缺失文件 → 回落 components 正常命中
  （jei/architectury）；cloth_config NEOFORGE → components neoforge 15.0.166
  （external 无 neo 变体的正确回落）。

## 四、遗留缺口拉取（新增 3 jar，均 unzip -t OK）
| 文件 | maven 坐标 | sha1 |
|---|---|---|
| CraftTweaker-forge-1.20.1-14.0.9.jar | com.blamejared.crafttweaker:CraftTweaker-forge-1.20.1:14.0.9 @ maven.blamejared.com（3.2MB，1906 类，含 1179 crafttweaker api + 65 org/openzen 直内嵌类） | a6377b25890c98dc2bd87d2bbd8c979b8cb730c5 |
| CraftTweaker-neoforge-1.21.1-21.0.41.jar | 同上 neoforge 线（3.4MB，2064 类） | f89db101182d23d19385fc1f184c4bc086b04fa1 |
| cloth-config-1.20.1-forge-11.1.165.jar | maven.modrinth:cloth-config:11.1.165+forge @ api.modrinth.com/maven（me.shedaniel:cloth-config-forge @ maven.shedaniel.me 实测 404 无此路径；1.2MB，含 12 个 me/shedaniel/math 类——R4-5 #4 证实） | 9649282f21d2c8c5a9b7be819b42a68f16fb4194 |

## REQUESTS
1. 【piston 注解类，仍未闭合】Maven Central 本会话全程 HTTP 429（repo1/
   repo.maven.apache.org 均 429，间隔重试 ×4 无效；maven.enginehub.org 404 已弃用；
   GCS 镜像无 org/enginehub）。坐标：**org.enginehub:piston-core @ Maven Central**
   （任意近期 release，如 1.0.x）；目标类 annotation/{Command,CommandContainer,
   CommandCondition}、annotation/param/{Arg,ArgFlag,Switch}（R3-8 4j 缺口本体，
   worldedit-bukkit shade 不含）。
2. 【components 路径生态无感】v6 components 文件名前缀路径无生态过滤（历史行为，
   本代理未动）：NEOFORGE mod 声明 jei 仍会挂 jei-forge（如 Mekanism-neoforge）。
   external 段已同生态严格；若主代理决定 components 也收紧，属共享行为变更，需全量回归。
3. 【staging】data/external + index.json 需随 data/components 同步 staged 进
   $STAGE/data/external（T3-C F6 教训：findPoolDependency 查 $STAGE 相对路径）。
4. 【fabric cloth-config】若后续 fabric 生态 mod 声明 cloth-config（连字符 modId），
   需补拉 cloth-config fabric 变体（当前 external 仅 forge 11.1.165；fabric 声明
   会诚实落 null）。

## 纪律确认
- 未跑 git / 真实游戏 / build.sh；编译与探针走 /tmp 隔离目录（/tmp/r56_out、/tmp/r56_probe）。
- NexusKernel 仅改 findPoolDependency 一个方法体（SA-5.1/SA-5.3 邻域零接触）；
  其余名下产物：data/external/**（新增 3 jar）+ data/external/index.json。
