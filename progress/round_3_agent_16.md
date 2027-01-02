# Round 3 · SA-3.16 · 多版本客户端资产：1.20.4 真实客户端资产拉取

## STATUS

DONE（资产就位 + 校验通过 + JVM 冒烟 PASS）。仅写入 `real_client/1.20.4/**`（下载产物）；
`scripts/fetch_real_client.py` **未修改**（`--version 1.20.4` 一次跑通，无需修复）。
未 git 操作、未启动真实游戏（Xvfb 客户端启动留给主代理统一调度）。

## DOWNLOADS（字节数，均为磁盘实测）

| 项 | 路径 | 字节数 | 校验 |
|---|---|---|---|
| 客户端主 jar | `real_client/1.20.4/client-1.20.4.jar` | 24,445,539 | sha1 `fd19469fed4a4b4c15b2d5133985f0e3e7816a8a` 与 version json 一致 |
| libraries（52 个 artifact，linux 规则过滤后） | `real_client/1.20.4/libraries/**` | 59,280,537 | 52/52 sha1+size 与 version json 一致，0 缺失 |
| 资源索引 | `real_client/assets/indexes/12.json` | 438,086 | sha1 `3717f648dc5eeef68f9edb7b44383c58149daf44` 与 version json `assetIndex.sha1` 一致 |
| 资源对象（index 12 全量） | `real_client/assets/objects/**` | 659,655,892（逻辑总量）/ 3813 个对象 | 3813/3813 sha1 校验通过（fetch 逐对象 sha1 去重复用） |
| ├ 其中与 1.21.1(index 17) 复用 | 同上 | 3799 个对象 | sha1 命中直接复用，零重复下载 |
| └ 其中 index 12 独有（新下载） | 同上 | **14 个对象 / 5,418,330** | 见下清单 |
| `real_client/1.20.4/` 目录合计 | — | 83,732,560 | — |

index 12 独有对象（本次实际新下载的 5,418,330 字节）：
`font/include/unifont.json`、`font/unifont.zip`、`resourcepacks/high_contrast.zip`、
`resourcepacks/programmer_art.zip`、`sounds.json`、`sounds/block/copper_bulb/turn_off.ogg`、
`sounds/tile/piston/{in,out}.ogg`、`textures/gui/title/background/panorama_0..5.png`
——**含标题界面全景图 panorama_0..5**，TitleScreen 贴图依赖就位。

运行记录（`python3 scripts/fetch_real_client.py --version 1.20.4`，耗时 real 19.6s）：

```
[FETCH-REAL] client jar downloaded (24445539 bytes)
[FETCH-REAL] libraries ready: 52 entries
[FETCH-REAL] assets objects: 3813/3813 present (index=12)
[FETCH-REAL] DONE: /home/z/my-project/nexus-main/real_client/1.20.4/classpath.txt (classpath entries=53)
```

磁盘：执行前 `/` 可用 3.7G，执行后 3.1G（同期有其它代理写入；本任务净增约 90MB：
24.4MB jar + 59.3MB libraries + 5.4MB 新对象 + 0.4MB 索引）。

## 校验（要求 2）

- `real_client/1.20.4/classpath.txt`：**53 条**（client jar + 52 libraries），全部为存在的常规文件，无缺失。
- `real_client/1.20.4/launch.properties`：生成 6 个键，与 `data/version_details/1.20.4.json` 逐项一致：

```
version=1.20.4            # = json id
assetIndex=12             # = json assetIndex.id（一致）
mainClass=net.minecraft.client.main.Main
natives=/home/z/my-project/nexus-main/real_client/1.20.4/natives
assetsDir=/home/z/my-project/nexus-main/real_client/assets
javaVersion=17            # = json javaVersion.majorVersion
```

- `assetIndex` 一致性三重核对：launch.properties `assetIndex=12` == version json `assetIndex.id=12`
  == 实际下载索引文件 `assets/indexes/12.json`；索引 sha1 与 version json 一致；
  3813/3813 对象 sha1 通过（脚本对已存在对象也重算 sha1，不匹配会重下）。
- `real_client/1.20.4/natives/` 为空目录（见 REQUESTS 观察，不影响本次冒烟，与 1.21.1 现状一致）。

## SMOKE（要求 3，纯 JVM 非游戏）

冒烟程序：`/tmp/smoke_1204/Smoke1204.java`（JDK 21 单文件源码启动，不落盘到仓库）。
逻辑：读 `classpath.txt` → `URLClassLoader`（parent=null）→ `Class.forName("fdg", false, cl)`
（**不初始化**）→ 断言可解析 / 父类 / 类文件版本 / 反射表面。

混淆名依据：`data/mappings/1.20.4_client_mappings.txt`
`net.minecraft.client.gui.screens.TitleScreen -> fdg`、`net.minecraft.client.gui.screens.Screen -> fdb`。

命令与完整输出：

```
$ /home/z/my-project/tools/jdk21/bin/java -Xmx256m /tmp/smoke_1204/Smoke1204.java \
      real_client/1.20.4/classpath.txt fdg fdb
SMOKE-1204 classpath entries=53 missing=0
  [PASS] all classpath entries exist on disk
SMOKE-1204 resolved fdg -> fdg super=fdb loader=URLClassLoader
  [PASS] Class.forName("fdg", false, cl) resolves
  [PASS] fdg is a concrete class
  [PASS] superclass is fdb (Screen) — actual=fdb
SMOKE-1204 fdg.class magic=0xcafebabe major=61
  [PASS] class file magic CAFEBABE
  [PASS] class file major version 61 (Java 17)
SMOKE-1204 surface fields=13 ctors=3 methods=29
  [PASS] declared members parse via reflection
  [PASS] constructor signature types resolvable
  [PASS] Screen.isAssignableFrom(TitleScreen)
SMOKE-1204 RESULT: PASS
java_exit=0
```

断言覆盖：类可解析（不初始化）、父类为 Screen(fdb)、类文件 major=61（Java 17，JDK 21 可加载）、
反射解析字段/构造器/方法签名类型（强制加载签名引用类，验证 52 个 library 足以支撑 TitleScreen 表面）。

## REQUESTS

1. **主代理可直接调度 1.20.4 Xvfb 真机 GUI 轨**：`real_client/1.20.4/{classpath.txt,launch.properties}`
   已就位，`dual_end_test_runner.sh` 的 `CLIENT_HOST=1.20.4` 缺省路径不再回退 1.21.1
   （回退条件 `! -f real_client/1.20.4/classpath.txt` 现已为假）。
2. **观察（非阻塞，未改脚本）**：`real_client/1.20.4/natives/` 与 `1.21.1/natives/` 均为空——
   1.20.4/1.21.1 的 version json 采用新 manifest 风格，natives 以独立 library 条目
   （`org.lwjgl:lwjgl:3.3.2:natives-linux`，`downloads.artifact`）出现，脚本的
   `classifiers["natives-linux"]` 解压分支不触发（natives jar 已在 classpath 上）。
   先例：1.21.1 在同样空 natives 目录下 GUI 轨 PASS（`results/real_gui/real_client_gui.json`
   verdict=PASS，LWJGL 从 classpath natives jar 回退解压）。若 1.20.4（LWJGL 3.3.2）启动报
   `UnsatisfiedLinkError`，建议把解压条件扩展为 `lib["name"].endswith(":natives-linux")`
   并重跑 `python3 scripts/fetch_real_client.py --version 1.20.4`（幂等）。
3. 无其它请求；未占用共享锁、未触碰 `results/`、`dist/`、`src/`。
