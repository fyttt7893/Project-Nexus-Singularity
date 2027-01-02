# SA-4.11 Round 4 — 1.16.5 / 1.18.2 / 24w06a 真实客户端资产拉取

## STATUS
DONE — 三宿主真实客户端资产已全量落盘并双面校验（client jar sha1 + 全部 libraries sha1 + 全部 asset objects size/sha1），纯 JVM 冒烟 3/3 PASS。未启动真实游戏、无 git 操作。
- `scripts/fetch_real_client.py` 两处增强（均向后兼容，默认行为不变）：`--jobs N` 资源对象并发下载；natives 提取兼容 1.19.4+ 的 `*:natives-linux` 独立 artifact 布局（原先只认 `classifiers.natives-linux`，导致 24w06a 的 natives 目录为空）。
- 24w06a 的 `assetIndex`（id=`13`，sha1 `bebadafa7638614a2b280b5810ab5df4d4c18036`）**在 piston-meta 仍可用**，已下载并通过 sha1 校验，无需替代方案（替代预案见 REQUESTS-3）。

## DOWNLOADS
磁盘：起始可用 2.2G → 结束 1.8G（同期有其它代理在跑 master_test_runner_v8 / 服务端，非本次独占）。新增资产对象 717,932,731 B（684.7 MB），`real_client/assets/objects` 现共 958,651,415 B / 3,904+ 文件。

| 版本 | client jar 字节 | client jar sha1 | libraries | classpath 条目 | 资源索引 | 索引对象数 | 本轮新增对象字节 | 版本目录合计 |
|---|---|---|---|---|---|---|---|---|
| 1.16.5 | 17,547,153 | `37fd3c903861eeff3bc24b71eed48f828b5269c8` ✅ | 49 | 50 | `1.16` | 2,615 | 334,438,503 (318.9 MB) | 69,255,686 |
| 1.18.2 | 20,259,661 | `2e9a3e3107cca00d6bc9c97bf7d149cae163ef21` ✅ | 52 | 53 | `1.18` | 3,071 | 131,669,379 (125.6 MB) | 82,140,122 |
| 24w06a | 24,840,125 | `ad812400b80dc4785154cc82fe60ef810ccc1c51` ✅ | 55 | 56 | `13` | 3,842 | 251,824,849 (240.2 MB) | 92,416,424 |

- 1.16.5 资源与既有 `12`/`17` 索引**零重叠**（2,615 对象全新）；1.18 复用 2,609 个；`13`（24w06a）复用 2,909 个 —— 对象按内容哈希去重，共享 `real_client/assets/objects`。
- 每版本 `launch.properties` 齐全：`version / assetIndex / mainClass / natives / assetsDir / javaVersion`（1.16.5=8、1.18.2=17、24w06a=17）。

### 校验明细（`/tmp/verify_real_client.py`，退出码 0）
```
=== 1.16.5 ===  VERDICT: PASS   (lib_sha1_checked=49 mismatch=0；assets 2615/2615 missing=0 bad_size=0 bad_sha1=0)
=== 1.18.2 ===  VERDICT: PASS   (lib_sha1_checked=52 mismatch=0；assets 3071/3071 missing=0 bad_size=0 bad_sha1=0)
=== 24w06a ===  VERDICT: PASS   (lib_sha1_checked=55 mismatch=0；assets 3842/3842 missing=0 bad_size=0 bad_sha1=0)
OVERALL: PASS
```
（classpath.txt 三版本 `missing_files=0`、`unexpected_entries=0`；三个 client jar sha1 与各自 version json 完全一致。）

## SMOKE（纯 JVM，JDK21，不初始化类、不启动游戏）
### 1) TitleScreen 混淆类解析断言（`Class.forName(name, false, loader)`，附 classfile 主版本号断言）
```
[SMOKE] version=1.16.5 target=doy loaded=doy interface=false init='b' declared=4 classfileMajor=52 (expect 52)
[SMOKE] superchain=doy <- dot <- dmg <- dkw <- java.lang.Object <-
[SMOKE] 1.16.5 RESULT: PASS   exit=0

[SMOKE] version=1.18.2 target=eeb loaded=eeb interface=false init='b' declared=4 classfileMajor=61 (expect 61)
[SMOKE] superchain=eeb <- edw <- ebb <- dzr <- java.lang.Object <-
[SMOKE] 1.18.2 RESULT: PASS   exit=0

[SMOKE] version=24w06a target=fhk loaded=fhk interface=false init='aO_' declared=1 classfileMajor=61 (expect 61)
[SMOKE] superchain=fhk <- fhf <- fda <- java.lang.Object <-
[SMOKE] 24w06a RESULT: PASS   exit=0
```
说明：`init` 名取自 `resources/nexus/obf/titlescreen.properties`（1.16.5.init=b / 1.18.2.init=b / 24w06a.init=aO_）。旧版短名 `b` 命中 4 个同名重载（正常），24w06a 精确命中 1 个。

### 2) 映射表关联类可解析性（同上，仅加载不初始化）
```
1.16.5 : dlj(button) OK · nr(component) OK interface · dlj$a(onPress) OK interface
1.18.2 : eae OK · qk OK · eeb$a OK · eae$a OK
24w06a : fbg OK · vu OK · fhk$a OK · fbg$c OK
```
### 3) 宿主主类 + natives 预检（JDK21，与 real_client_gui_test.sh 完全相同的 JVM 参数）
```
net.minecraft.client.main.Main  → 1.16.5 / 1.18.2 / 24w06a 均 Class.forName(false) OK
System.load liblwjgl.so+libglfw.so → 1.16.5(flat) OK / 24w06a(linux/x64 嵌套) OK
GLFW.glfwGetVersionString()（-Dorg.lwjgl.librarypath=<natives> -Djava.library.path=<natives>）：
  1.16.5 → 3.3.0 X11 GLX EGL OSMesa …   1.18.2 → 3.3.0 …   24w06a → 3.4.0 Wayland X11 GLX Null EGL OSMesa …
```
三宿主的 natives 布局在 GUI 轮的 JVM 参数下均可正确解析（LWJGL 3.3.2 会自动下探 `linux/x64/` 子目录）。

## CHANGES
`scripts/fetch_real_client.py`
1. 新增 `--jobs N`（默认 1，串行＝原行为）：资源对象并发下载，`ThreadPoolExecutor.map`；幂等不变（已存在且 sha1 匹配即跳过），支持中断后重跑续传。
2. natives 提取重构为 `extract_natives()`：兼容两种布局 —— 1.16/1.18 的 `downloads.classifiers["natives-linux"]`，以及 1.19.4+（含 24w06a）的独立 artifact `org.lwjgl:*:natives-linux`。修复前 24w06a `natives/` 为空（`natives-linux` jar 虽在 classpath 上但未解压）。
3. 资源对象计数改为"计划数/总数"（`n = len(names)`），`--assets-limit` 语义不变（先排序再截断）。
> 注：既有 1.20.4 / 1.21.1 的 `natives/` 目录为空属**改动前既有状态**，且其 GUI 证明已通过（LWJGL classpath 自解压回退生效）。若对二者重跑本脚本会补齐 natives（幂等、无害），本轮未重跑以免影响并行代理。

## REQUESTS
1. **1.16.5 宿主 Java 版本风险（需主控确认）**：version json 声明 `javaVersion=8`（`jre-legacy`），但沙箱 `tools/` 下只有 `jdk21`，`real_client_gui_test.sh` 也硬编码 JDK21。已验证 classfile(52) 链接、LWJGL 3.2.2 natives 加载、GLFW 调用在 JDK21 上均 OK，但**完整 1.16.5 客户端运行在 Java 21 上未经验证**（存在运行期反射/`--add-opens` 类失败的可能）。若 1.16.5 宿主轮出现非 NexusLoader 侧崩溃，建议先补 JDK 8/11 或给 1.16.5 轮单独传 `JDK=` 环境变量，而不是判定注入失败。
2. `scripts/real_client_gui_test.sh` 的 `EXPECTED_OBF` 已能按 `resources/nexus/obf/titlescreen.properties` 解析出 `doy/eeb/fhk`，但脚本内 PASS 文案仍是硬编码 `mixin-applied-to-fof`（第 184 行），仅提示文案，不影响判定；非本代理名下文件，未改。
3. 24w06a assetIndex 替代预案（当前无需启用）：快照被 piston-meta 下架时，`real_client/assets/indexes/13.json` 与 3,842 个对象已本地化，对象 URL 为内容寻址（`resources.download.minecraft.net/<2>/<hash>`），可离线复用；若必须在线重建，可用 `12.json`（与 `13` 共享 2,909/3,842 对象）作降级索引，仅缺 933 个对象需单独补齐。
4. 磁盘提示：`real_client/` 现占约 1.2 GB（assets 958 MB + 三宿主 244 MB）。若后续还要加宿主，建议先清理 `real_client/assets/objects` 中未被任何已用索引引用的对象（当前无孤儿，1.16 索引与其它索引零重叠）。
