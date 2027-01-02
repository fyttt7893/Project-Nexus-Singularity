# Round 1 Agent 8 — R1-8 JarJar 嵌套依赖运行时提取强化

Task ID: R1-8 | STATUS: DONE
名下文件: src/nexus/load/JarJarExtractor.java（新建；原逻辑内嵌于 NexusKernel.java L747-795，未动）

## 现状（只读理解）
- NexusKernel.buildLoader L618-622: `collectJarJar(file, home, jarJarExtras, new HashSet<>())`
  → jarJarExtras 进入 SRG 重映射循环（L709-717）并作为舱 extras 挂载（L723-726）。
- 旧 extractJarJar：META-INF/jarjar/*.jar + META-INF/jars/*.jar →
  home/nexus-remapped/jarjar/<modjar名>/；整容器级 Throwable 捕获（单条损坏条目中断同容器其余条目）；
  冲突仅按 size 比较（同 size 不同内容静默保留旧、不同 size last-wins 覆盖）；无深度上限、无穿越防护。

## 改动清单（新建 src/nexus/load/JarJarExtractor.java，行为级强化，目标目录/挂载顺序与旧实现兼容）
1. 嵌套递归深度上限 MAX_NESTING_DEPTH=8 + 路径环检测（visitKey=toRealPath 判重，
   符号链接/同物理文件归并；超限 warn "[JARJAR] max nesting depth 8 reached"）。
2. SHA-256 冲突决策：临时文件边拷边算哈希；同路径同内容 → 复用首个并打印清单行；
   同路径不同内容 → 保留首个 + warn "[JARJAR] conflict: keep first ... discard ..."；槽位哈希注册表缓存。
3. 条目级容错：getInputStream/拷贝抛 ZipException/IOException → warn "corrupt entry skipped"
   / "entry extraction failed, skipped"，不中断同容器其余条目；容器级 ZipException 单独记账。
4. 提取清单行：每个成功槽位 `[JARJAR] extracted <abs path> (<bytes> bytes)`（NexusLogger.result，
   stdout + nexus-loader.log 双写），保留旧 JARJAR-EXTRACTED 汇总行。
5. 穿越防护：条目名拒绝绝对路径/空字节/反斜杠/`..`/`.`段（isSafeEntryName）；目标 normalize 后
   必须仍在 jarjar 根内（isUnderRoot）；目标自身与目标父目录链符号链接逐级检查（containsSymlink），
   违规 warn + 跳过；容器名 safeDirName 兜底。
6. 原子性：tmp-<nano> 临时文件 + Files.move(REPLACE_EXISTING)，无 .tmp 残留。

## 编译验证
`/home/z/my-project/tools/jdk21/bin/javac -encoding UTF-8 -cp "lib/*" -sourcepath src -d /tmp/r1a8 src/nexus/load/JarJarExtractor.java` → exit 0（仅注解处理器 Note）。
共存验证：NexusKernel.java（未改）与新文件同 sourcepath 编译通过。

## 自测结果（/tmp/R1a8JarJarTest.java + /tmp/r1a8test-work，不进仓库）
双层嵌套 outer→mid→innermost（字节级一致）+ Fabric jij、条目级 deflate 头破坏 ZipException
（跳过+日志，兄弟 after.jar 存活）、垃圾嵌套容器容错、`../..` 穿越拒绝（无越界文件）、
同名容器 SHA-256 冲突（VERSION-ONE 保留、VERSION-TWO 丢弃有日志）、自引用环终止（提取一次）、
10 层链深度截断（8 层）、二次提取复用（5 行清单复打）、符号链接目录拒写：
`==== passed=31 failed=0 ====`（全 PASS）。

## REQUESTS
- 【NexusKernel.java 接线（本代理禁改，请 owner 执行）】将 L747-795 的
  `collectJarJar` / `extractJarJar` 方法体替换为对 nexus.load.JarJarExtractor 的委托
  （公有方法签名完全一致）：
  ```java
  private static void collectJarJar(Path jar, Path home, java.util.List<Path> out, java.util.Set<Path> seen) {
      nexus.load.JarJarExtractor.collectJarJar(jar, home, out, seen);
  }
  static java.util.List<Path> extractJarJar(Path modJar, Path home) {
      return nexus.load.JarJarExtractor.extractJarJar(modJar, home);
  }
  ```
  调用点（buildLoader L622、SRG 循环 L713-716）与挂载语义无需任何改动；未接线前旧实现行为不变、
  与新类共存编译通过。接线后混沌断言可 grep `[JARJAR] extracted`。
