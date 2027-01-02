# Round 2 · SA-2.7 JarJarExtractor 真实语料验证

## STATUS

DONE — 新建 `src/nexus/selftest/JarJarRealCorpusSelfTest.java`（唯一改动文件，JarJarExtractor 本体零修改）。真实语料 72 jar 全量跑通：`JARJAR-CORPUS SELFTEST: PASS (72 jars, 35 entries)`，退出码 0；合成兜底路径同样 PASS（3 jars / 5 entries）。附带两条真实语料发现写入 REQUESTS（均非阻塞）。

## 语料规模

- `data/component_pool/*.jar`：66 个；`data/heavy_pool/*.jar`：6 个（heavy_pool 另有 2 个 `.zip` 按约定不计）；合计 **72 jar**。
- 含内嵌依赖的容器 14 个，一层条目 32 个；递归后实际落盘 **35 个槽位**（3 处二层嵌套：FarmersDelight→mixinextras→MixinExtras、appleskin→cloth-config→basic-math、create-1.20.1→mixinextras→MixinExtras），最大递归 visited=9（yacl）。
- 累计解压 8,103,496 字节（≈7.7MB），远低于 64MB/条目、512MB/JVM 保险丝，未触发任何熔断。

## CHANGES（仅新建 src/nexus/selftest/JarJarRealCorpusSelfTest.java）

1. **语料发现**：扫描 `<repo>/data/component_pool/*.jar` 与 `<repo>/data/heavy_pool/*.jar`（目录存在才扫，仅 `*.jar` 常规文件，按名排序保证输出稳定）；两目录都缺失 / 为空 → 退化合成语料（程序内 `ZipOutputStream` 构造到 `/tmp/jarjar_selftest_<ts>/corpus/`）。
2. **提取调用**：直接调用 `JarJarExtractor.collectJarJar(Path jar, Path home, List<Path> out, Set<Path> seen)`（签名以源码为准），`home=/tmp/jarjar_selftest_<ts>/`，产物按既有契约落在 `<home>/nexus-remapped/jarjar/<容器名>/`；每个 jar 一行 `[JARJAR-CORPUS] <jar> -> N nested extracted (visited=K)`。
3. **断言（任一失败 → FAIL + 退出码 1）**：
   - 每个 jar 调用不抛任何 `Throwable`；
   - 全部返回产物：`toAbsolutePath().normalize()` 以 home 为前缀（无穿越）、位于 `nexus-remapped/jarjar/` 根内、`NOFOLLOW` 下为常规文件、非符号链接、带 zip 魔数 `PK\003\004`；
   - 整棵 home 树无符号链接；home 下除 `corpus/`（合成）与 `nexus-loader.log` 外不存在 jarjar 根以外的落盘文件（穿越写入兜底）；
   - **第二轮同语料重放**：`decompressedBytes()` 零增长、`cacheHitCount()` 增长、条目数与第一轮一致（SA-1.8 CRC32 缓存在真实语料上的验证）；
   - 合成模式额外精确断言：`forge-metadata.jar`=3（声明集 sha256 校验通过 + 二层递归 + Fabric jij）、`forge-nometa.jar`=2（目录扫描兜底）、`plain.jar`=0；`escape.jar`（`META-INF/jarjar/../escape.jar` 穿越条目）与 `undeclared.jar`（未声明）在 home 树内零落盘。
4. **信息行**：`pass-1/pass-2` 统计行 + `[JARJAR]` WARN 去重摘要（NexusLogger 内存快照，不断言）。
5. `NexusLogger.init(home)` 把提取器日志双写到 `<home>/nexus-loader.log` 作证据；不启动游戏、不写仓库文件。

## COMPILE

```
cd /home/z/my-project/nexus-main && rm -rf /tmp/sa2_7_classes && mkdir -p /tmp/sa2_7_classes && \
/home/z/my-project/tools/jdk21/bin/javac -encoding UTF-8 -nowarn -proc:none -cp "lib/*" -sourcepath src \
  -d /tmp/sa2_7_classes src/nexus/selftest/JarJarRealCorpusSelfTest.java
# 退出码 0；产物：nexus/selftest/JarJarRealCorpusSelfTest.class + 从源码一并编译的
#        nexus/load/JarJarExtractor*.class、nexus/core/NexusLogger.class（保证验证对象是当前源码）
```

## RUN

```
cd /home/z/my-project/nexus-main && /home/z/my-project/tools/jdk21/bin/java \
  -cp "/tmp/sa2_7_classes:build/classes:lib/*" nexus.selftest.JarJarRealCorpusSelfTest /home/z/my-project/nexus-main
# 退出码 0；完整输出 /tmp/sa2_7_run.log（201 行，含 NexusLogger 双写日志）
```

真实语料（节选：有产物的 14 个容器 + 汇总行）：

```
[JARJAR-CORPUS] repo=/home/z/my-project/nexus-main home=/tmp/jarjar_selftest_1798869426093
[JARJAR-CORPUS] corpus: 72 jar(s) (REAL)
[JARJAR-CORPUS] FarmersDelight-1.20.1-1.3.4.jar -> 2 nested extracted (visited=3)
[JARJAR-CORPUS] ImmersiveEngineering-1.21.1-12.4.2-194.jar -> 2 nested extracted (visited=3)
[JARJAR-CORPUS] appleskin-fabric-mc1.20-2.5.0.jar -> 2 nested extracted (visited=3)
[JARJAR-CORPUS] balm-forge-1.20.1-7.3.44.jar -> 1 nested extracted (visited=2)
[JARJAR-CORPUS] balm-neoforge-1.21.1-21.0.68.jar -> 1 nested extracted (visited=2)
[JARJAR-CORPUS] create-1.18.2-0.5.1.i.jar -> 2 nested extracted (visited=3)
[JARJAR-CORPUS] create-1.20.1-6.0.8.jar -> 5 nested extracted (visited=6)
[JARJAR-CORPUS] create-1.21.1-6.0.10.jar -> 3 nested extracted (visited=4)
[JARJAR-CORPUS] hydrogen-fabric-mc1.16.5-0.2.jar -> 1 nested extracted (visited=2)
[JARJAR-CORPUS] krypton-0.2.3.jar -> 1 nested extracted (visited=2)
[JARJAR-CORPUS] noisium-fabric-2.3.0+mc1.20-1.20.1.jar -> 1 nested extracted (visited=2)
[JARJAR-CORPUS] servercore-fabric-1.5.2+1.20.1.jar -> 5 nested extracted (visited=6)
[JARJAR-CORPUS] spark-1.10.58-fabric.jar -> 1 nested extracted (visited=2)
[JARJAR-CORPUS] yet-another-config-lib-fabric-3.2.2+1.20.jar -> 8 nested extracted (visited=9)
[JARJAR-CORPUS] pass-1: entries=35 decompressed=8103496 bytes cacheHits=0 | pass-2: entries=35 decompressed-delta=0 bytes cacheHits-delta=35 extracted-total=70
[JARJAR-CORPUS] extractor WARN digest: 2 x [JARJAR] metadata.json has no usable path declarations; falling back to directory scan
JARJAR-CORPUS SELFTEST: PASS (72 jars, 35 entries)
```

（其余 58 个容器均为 `-> 0 nested extracted (visited=1)`，含 heavy_pool 6 个 1.12/1.16 时代 jar 与全部 Bukkit 插件。）

合成兜底路径（空 repo 根 `/tmp/sa2_7_emptyrepo`）：

```
[JARJAR-CORPUS] corpus dir missing: /tmp/sa2_7_emptyrepo/data/component_pool
[JARJAR-CORPUS] corpus dir missing: /tmp/sa2_7_emptyrepo/data/heavy_pool
[JARJAR-CORPUS] no *.jar under data/component_pool / data/heavy_pool (dir missing or empty); falling back to SYNTHETIC corpus
[JARJAR-CORPUS] corpus: 3 jar(s) (SYNTHETIC)
[INFO] [JARJAR] undeclared nested jar ignored: META-INF/jarjar/undeclared.jar in synthetic-forge-metadata.jar
[WARN] [JARJAR] path traversal rejected: entry META-INF/jarjar/../escape.jar in synthetic-forge-metadata.jar ('..' segment in entry name)
[WARN] [JARJAR] declared but absent in container: META-INF/jarjar/missing.jar in synthetic-forge-metadata.jar
[WARN] [JARJAR] metadata.json missing or unusable in inner-a.jar; directory-scan fallback for 1 nested jar(s)
[JARJAR-CORPUS] synthetic-forge-metadata.jar -> 3 nested extracted (visited=4)
[JARJAR-CORPUS] synthetic-forge-nometa.jar -> 2 nested extracted (visited=3)
[JARJAR-CORPUS] synthetic-plain.jar -> 0 nested extracted (visited=1)
[JARJAR-CORPUS] pass-1: entries=5 decompressed=940 bytes cacheHits=0 | pass-2: entries=5 decompressed-delta=0 bytes cacheHits-delta=5 extracted-total=10
JARJAR-CORPUS SELFTEST: PASS (3 jars, 5 entries)
```

独立交叉验证（Python zipfile，对最终 home 目录）：35 个落盘槽位与 zip 条目内容 **sha256 逐一相等**（mismatches=0, missing=0）；home 树内符号链接 0；目录 8.0MB。

### 对 Round 1 SA-1.8 四项加固的真实验证结论

| 加固项 | 真实语料覆盖 | 结果 |
| --- | --- | --- |
| metadata.json 声明集 + 兜底 | 9 处声明集读取全部按声明装载：7 个顶层 Forge 容器（FarmersDelight / IE-1.21 / balm×2 / create×3）+ 2 个二层 mixinextras 容器；Quark 为空清单（见 REQUESTS #1）；inner-a / cloth-config 等无清单容器走目录扫描兜底 | PASS |
| 递归深度 / 环检测 | 3 处二层嵌套真实触发（visited=3），无环、无深度告警 | PASS |
| zip-bomb 保险丝 | 7.7MB 总量，无熔断 | PASS（未触发） |
| 路径穿越拒绝 | 真实语料无穿越条目；合成 `../escape.jar` 被拒且零落盘 | PASS |
| CRC32 缓存 | 第二轮 35/35 命中、解压 0 字节 | PASS |

## REQUESTS

1. **空声明清单被当作"不可用"告警（噪声，非阻塞）**：`Quark-4.0-462.jar` 的 `META-INF/jarjar/metadata.json` 是合法的 `{"jars": []}`（Forge 语义：零内嵌），SA-1.8 的 `readDeclared()` 把"无可用声明"统一判为 `null` → 每次提取打一条 `WARN metadata.json has no usable path declarations; falling back to directory scan`（本次 2 次重放 = 2 条）。建议区分「JSON 合法且 `jars` 为空数组」→ 返回空 Map（声明集有效、无候选，不走兜底、不告警）与「不可解析」→ null（保留兜底告警）。自检已把该 WARN 作为摘要行输出，便于修复后回归对比。
2. **sha256 完整性校验在真实 Forge 语料上未被触发（信息）**：语料中 8 份顶层 `metadata.json`（含 Quark 空清单）与 2 份二层 mixinextras 清单均只有 `identifier/version/path/isObfuscated`，没有 `sha256` 字段（Forge JarJar 规范不要求），因此 Round 1 REQUESTS #3 担心的"清单哈希与文件字节不一致"在真实语料上不存在；该校验分支目前只由合成语料覆盖（合成清单带正确 sha256 → 通过）。保持现状即可，无需降级。
3. **heavy_pool 的 2 个 `.zip` 语料（BTWMod4 / MITE）未纳入**：按任务约定只扫 `*.jar`；若后续希望覆盖 zip 容器，需先确认 `JarFile` 对无 MANIFEST 的 zip 容器行为（预期可直接打开），再扩展 `CORPUS_DIRS` 过滤规则。
4. 自检依赖 `NexusLogger` 的 stdout 双写，完整日志 201 行；若接入 SelfTestRunner 汇总，建议只 grep `JARJAR-CORPUS SELFTEST:` 行。
