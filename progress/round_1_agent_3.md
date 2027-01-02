# Round 1 · SA-1.3 安装器 version.json 依赖净化与自包含核验

STATUS: DONE（21/21 安装器沙箱断言通过；编译通过；仅改动自有文件）

## CHANGES

范围：`installer/src/nexus/installer/{InstallerMain,VersionJsonGenerator,InstallProfileBuilder,Deployer,CliArgs}.java`、`scripts/test_installer.sh`。未触碰 `dist/`、`build.sh`、任何 `net/minecraft` 类；无新增依赖；无 git 写操作；未跑游戏测试。

### 审查结论（要求 1：version.json 依赖净化）
- 生成链 `InstallerMain -> VersionJsonGenerator.generate()/sidecarManifest() -> InstallProfileBuilder.build()`：`libraries` 仅 `io.github.nexusloader:nexus-loader:<ver>` 1 项；`downloads.artifact.path` 指向本地 `libraries/` maven 布局，`url` 为 Nexus 自托管仓库（GitHub raw，非 central/fabricmc/mojang）；安装器已落盘并 SHA1 校验，HMCL 不会触发下载。运行期 `install_profile.json`、sidecar、安装器内嵌 `install_profile.json`（dist 产物）均为单库。
- 残留净化：
  - `VersionJsonGenerator.sidecarManifest()` 原 `mirrors` 写入 `https://repo.maven.apache.org/maven2` + `https://maven.fabricmc.net`（29 库时代残留）→ 改为仅 Nexus 自托管仓库，并加 `selfContained: true`。
  - `CliArgs` 帮助文本原宣传 `--mirror 缺省 Maven Central + Fabric Maven`（`--mirror` 实际从未被消费）→ 改为"预留选项，单库自包含安装不下载外部依赖"。
- 生成点硬门（防回归）：新增 `VersionJsonGenerator.assertSingleLoaderLibrary()`，`generate()` / `sidecarManifest()` 入口强制：条目数 == 1、坐标必须是 loader、`artifact.url` 必须以 Nexus 仓库为前缀且不命中 `FORBIDDEN_HOSTS`（maven.apache.org / maven.fabricmc.net / meta.fabricmc.net / libraries.minecraft.net / launchermeta.mojang.com / mojang.com），违反直接抛 `IllegalStateException`，不再依赖调用方"只传 specs.get(0)"的约定。
- 移除 `InstallerMain` 中 `if (!selfContained) { 部署内嵌清单 29 项 }` 分支：写盘前门保证 loader 必自包含，该分支（Central/Fabric 坐标部署 + 下载入口）成为死代码，删除后安装器在结构上无法再部署内嵌清单中的任何内部库。`DependencyGraph` 仅保留诊断日志。

### 审查结论（要求 2：universal 优先级 / 内嵌提取 / 桩）
- `Deployer.localLoaderJar` 优先级 `--jar > nexus-loader-universal.jar > nexus-loader-fat.jar > nexus-loader.jar > 安装器内嵌 universal 提取` 正确；内嵌提取走 `/install_profile.json -> install.filePath -> /maven/<layout>`，路径归一化已处理前导 `/`。dist 内嵌 universal SHA1 `249191928917…` 与 `dist/nexus-loader-universal.jar` 一致，`net/minecraft`、`com/mojang` 条目数均为 0。
- **发现真实隐患（已修复）**：`dist/nexus-loader-fat.jar` 自包含（含 asm/gson/fabric-loader/mixin）但含 **4783 个 `net/minecraft/` + 712 个 `com/mojang/` 条目**。旧逻辑写盘前只做 `isSelfContained` 门 → fat jar 通过 → `deployLoader` 整包拷入 `libraries/io/github/nexusloader/nexus-loader/2.0.0/` → 落盘后 `loaderHardVerify` 才拒绝（退出 3），**桩 jar 已残留在启动器 classpath 首位**。触发条件：安装器同目录缺 universal 而有 fat（或 `--jar` 指向 fat）。
- **发现隐患 2（已修复）**：`--installServer` 原无任何门：thin `dist/nexus-loader.jar`（377 桩、非自包含）会直接被拷为 `nexus-loader.jar` 作为 `-javaagent` 进入系统 classpath（桩遮蔽 + 缺 asm/gson 启动即崩），且离线模式仍尝试部署 29 项内部库。
- 修复：`loaderHardVerify`（存在/可读/自包含/非桩）前移为**写盘前门，client / server 同规**，不满足即退出 3 且零写盘；落盘后复核保留为纵深防御，并在复核失败时删除缺陷落盘副本。`InstallProfileBuilder --emit` 的内嵌面同样改用 `loaderHardVerify`（原仅 `isSelfContained`，含桩 fat 会被内嵌为 universal）。

### 测试脚本 `scripts/test_installer.sh`
- 被测对象默认改为**从当前 `installer/src` 现场编译打包**（资源复用 dist 真实 universal；`install_profile.json` 经 `InstallProfileBuilder --emit` 真实路径生成），不再只跑陈旧 `dist/nexus-installer.jar`；`INSTALLER_JAR=<path>` 可切换为验收预构建产物。`dist/` 不被修改。
- 新增断言：`--help` 零外部镜像宣传；自包含安装 `downloaded=0`；`-javaagent` 指向唯一声明库路径；`artifact.url` 仅自托管仓库；version.json / 运行期 install_profile / sidecar 文本级零外部仓库引用；`libraries/` 仅 1 个 jar 且零 `net/minecraft`、`com/mojang` 条目；sidecar 单库 + mirrors 仅自托管。
- 新增红线负例（零写盘：无 `versions/NexusLoader`、无 `libraries/`、无 `nexus-loader.jar`/启动脚本，且原因文本匹配）：含桩自包含 loader（在真实 universal 上追加两条桩名探针条目，非真实类）在 client / `--jar` / server 三路径均拒绝；thin loader 在 client / server 均拒绝。
- 阴性对照：`INSTALLER_JAR=dist/nexus-installer.jar`（旧类）跑新脚本 → 15 通过 / 6 失败（help 外部镜像、sidecar mirrors 残留、含桩 loader 三路径部分写盘、server 接受 thin 并尝试部署 29 项），证明新断言确实捕获历史缺陷而非空转。

## COMPILE
`cd /home/z/my-project/nexus-main && /home/z/my-project/tools/jdk21/bin/javac -encoding UTF-8 -nowarn -proc:none -cp "lib/*" -sourcepath src -d /tmp/sa1_3_classes $(find installer/src -name '*.java')` → **OK，15 classes**（仅原有 unchecked 提示）。

## TEST
`JDK=/home/z/my-project/tools/jdk21 bash scripts/test_installer.sh` → **RESULT: 21 passed / 0 failed**
- [1] --help 用法 ✓ / --help 零外部镜像宣传 ✓
- [2] --installClient 退出 0 ✓ / 零下载 ✓
- [3] NexusLoader.json 生成 ✓ / 结构（id/inheritsFrom/javaagent/add-opens/libraries==1/SHA1/url 自托管）✓ / 零外部仓库引用 ✓
- [4] loader maven 布局落位 ✓ / 1/1 依赖在位 ✓ / libraries 仅 1 jar 零桩 ✓
- [4b] install_profile 运行期+内嵌单库、SHA1 一致、universal 自包含零桩 ✓
- [5] sidecar 生成 ✓ / 单库 + mirrors 仅自托管 ✓
- [6] 幂等重装 ✓　[7] 未知选项退出 1 ✓　[8] 单文件离线自包含 ✓
- [8b] thin client 拒绝零写盘 ✓　[8c] 含桩 loader client 拒绝零写盘 ✓　[8d] `--jar` 含桩拒绝零写盘 ✓
- [8e] server 含桩拒绝零写盘 ✓ / server thin 拒绝零写盘 ✓

## REQUESTS
1. **`dist/nexus-loader-fat.jar` 含 5.5k 宿主桩条目，且 `scripts/build.sh` 的内嵌回退链 `universal -> fat -> thin`（两处 `cp ... || cp ... || cp ...`，约 L484-496）与内嵌 `install_profile.json` 的 Python 生成段均无桩/自包含校验**——若某次构建缺 universal，会把含桩 fat 内嵌为 HMCL 提取目标。建议（非我所有文件）：build.sh 内嵌面改调 `java -cp <installer classes> nexus.installer.InstallProfileBuilder --emit ...`（已带单库/自包含/非桩门），或至少在回退链上拒绝含 `net/minecraft`、`com/mojang` 条目的 jar；并评估是否退役 fat jar 或在 `build_fatjar.py --universal` 之外不再产出含桩产物。
2. 行为变更确认：`--installServer` 现与 client 同规拒绝非自包含/含桩 loader（原先会"成功"生成启动即坏的服务端部署）。若需保留 thin + 外部 libraries 的服务端形态，需先给服务端启动脚本补 classpath 与运行期依赖机制，再放开该门。
3. `nexus-installer-manifest.json`（build.sh 生成，29 项含 Central/Fabric/Mojang 坐标）仍内嵌于安装器，但安装器已不消费（仅诊断日志）。建议后续构建直接不再内嵌，消除"29 项"字样的误导面。
4. `dist/nexus-installer.jar` 为旧类产物，需由负责人运行 `scripts/build.sh` 重建后方包含本轮修复（本轮未改 `dist/`）。
