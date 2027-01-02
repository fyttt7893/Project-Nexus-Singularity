# SA-3.12 Round 3 — 缺失整合包语料重建（fabulously-optimized / create-aeronautics / the-pixelmon-modpack）

## STATUS
DONE — 3 个缺失整合包已从 Modrinth 重取并落位到既有布局 `modpacks/<slug>/{<file>, index.json, mods/}`；三包均 **pinned** 到 manifest 原记录的发布物（file/version_number/sha1 与重建前完全一致，无 version_drift）；包文件 SHA1 对 Modrinth `hashes.sha1` 全部一致，两个 mrpack 均为合法 zip（CRC 全量校验通过）且含 `modrinth.index.json`；内层 mods 共 57 个 jar 逐个 SHA1 对 `modrinth.index.json` 复核 0 失配。
`bash scripts/modpack_test_runner.sh --preflight`：整合包资产 **MISSING 3 → 0**；缺省 host=1.20.1 仍 `PREFLIGHT-FAIL items=6 missing=1`（剩余 1 项为 `versions/1.20.1/server-1.20.1.jar`，非本代理资产，见 REQUESTS#1）；`--preflight 1.21.1` → **`PREFLIGHT-PASS items=6 missing=0` exit 0**。
脚本改动仅 `scripts/fetch_modpack.py`（新增 `--only` 定向重建 + 校验/守卫，见 CHANGES）；产物仅 `modpacks/**`。无 git 操作、未启动任何游戏/JVM/服务端、未改其它脚本。

## CHANGES（仅 scripts/fetch_modpack.py）
1. 新增 `--only slug1,slug2 [--budget N]` 定向重建模式（`rebuild_only`）：只重取点名 slug，既有 `manifest.json` 中其它条目（13 个 unavailable-on-modrinth）与顺序原样保留；目标条目以既有 `file`/`version_number` 为锚复现同一发布物（`latest_version(slug, prefer)` → `pinned=True`），Modrinth 下架/改版时回落最新版本并标注 `version_drift=true`；pinned 命中但 SHA1 与旧记录不符 → `sha1-drift-vs-manifest`（删产物，不落位）。避免在 3.7GB 余量沙箱里跑全量 `--count 16` 触发补位下载。
2. 新增 `validate_archive()`：下载后先验 `zipfile.is_zipfile` + `testzip()` CRC；`.mrpack` 必须含 `modrinth.index.json`（或 `manifest.json`），否则记 `invalid-archive` 并删除包文件；结果写入条目 `archive_check`。
3. 新增物理余量守卫 `free_mb()` / `DISK_HEADROOM_MB=512`：包下载前检查可用空间，不足记 `over-disk`；mrpack 逐 mod 装配时余量 <512MB 即中止（不再盲目写满磁盘）。
4. 缓存判定收紧 `cached_entry()`：旧逻辑只要 `index.json` 存在就 SKIP（包文件被环境清除后仍会误判缓存，留下空壳目录）；现要求 `index.json` + 包文件或 `mods/*.jar` 任一存在，否则视为缓存失效重下。全量模式 SKIP 时 `used_mb` 也计入缓存包（旧版重跑后 used_mb 恒为 0）。
5. `assemble_mrpack()` 幂等化：既有 mod 仅在 SHA1 一致时复用，半截/损坏文件重下；新增条目字段 `size_bytes`（精确字节数）、`archive_check`。
6. 全量模式（`fetch_deps_and_assets.sh` 调用口径 `--budget N --count 16`）行为不变：在临时 ROOT 下以 3 个缓存包 + 13 个 unavailable 复跑验证，输出 `3 downloaded / 16 total candidates (141.6MB used)`，无新增目录、无下载。

## DOWNLOADS（重取命令：`python3 scripts/fetch_modpack.py --only fabulously-optimized,create-aeronautics,the-pixelmon-modpack --budget 1200` → exit 0，`3 ok / 0 failed`）

| slug | 文件 | 字节数 | SHA1（= Modrinth = 旧 manifest） | zip 校验 | mods/ |
|---|---|---|---|---|---|
| fabulously-optimized | `Fabulously.Optimized-v16.1.0-alpha.3.mrpack` | 216,621 (0.2MB) | `186f4c543b5451de251b8485ef86340b9b773346` ✓ | mrpack zip ok（modrinth.index.json，63 entries） | 43 jars / 41.6MB，43 个 SHA1 复核 0 失配 |
| create-aeronautics | `create-aeronautics-bundled-1.21.1-1.3.3.jar` | 33,133,981 (31.6MB) | `fc2757dad6ac888fc7624865d8ad2d2e02fad8f3` ✓ | zip ok（10 entries） | 0 内层 mod（bundled jar，preflight 以包文件判 OK） |
| the-pixelmon-modpack | `The Pixelmon Modpack 9.4.6.mrpack` | 115,108,157 (109.8MB) | `9e38bd05089c5b268c84107c0d481889c23b51c1` ✓ | mrpack zip ok（modrinth.index.json，3175 entries） | 14 jars / 298.6MB，14 个 SHA1 复核 0 失配 |

- manifest：`budget_mb=1200 used_mb=141.6 packs=16 downloaded=3 unavailable-on-modrinth=13`，条目顺序与重建前一致；各 `index.json` 与 manifest 条目逐字段相等。
- 幂等：再次执行同一 `--only` 命令 → 三包 `SKIP (cached)`，manifest 除 `generatedAt` 外逐字节相等，exit 0；无 `.part` 残留。
- 磁盘：重建前可用 3665MB → 重建后 3173MB（modpacks/ 总占用 ≈483MB：32M + 42M + 409M）；单包最大 109.8MB（远低于 500MB 上限）。

## PREFLIGHT 输出
`bash scripts/modpack_test_runner.sh --preflight`（缺省 host=1.20.1）→ **EXIT=2**：
```
=== PREFLIGHT modpack_test_runner v10.1 (host=1.20.1) — 只读资产检查，不启动任何进程 ===
[PREFLIGHT] OK      modpacks/manifest.json
[PREFLIGHT] OK      modpacks/fabulously-optimized — mods/ 43 jars
[PREFLIGHT] OK      modpacks/create-aeronautics — file create-aeronautics-bundled-1.21.1-1.3.3.jar
[PREFLIGHT] OK      modpacks/the-pixelmon-modpack — mods/ 14 jars
[PREFLIGHT] INFO    modpacks/ 语料 — unavailable-on-modrinth 13 个（不参与判据）
[PREFLIGHT] MISSING versions/1.20.1/server-1.20.1.jar — host=1.20.1；现有宿主目录: 24w06a 1.18.2 1.20.4 1.21.1 1.16.5
[PREFLIGHT] OK      dist/nexus-loader.jar — 3591586 字节 + dist/lib/*.jar ×31
PREFLIGHT-FAIL items=6 missing=1 host=1.20.1
```
`bash scripts/modpack_test_runner.sh --preflight 1.21.1` → **EXIT=0**：整合包 3 项 OK、`versions/1.21.1/server-1.21.1.jar` OK（51627615 字节）、`dist/nexus-loader.jar` OK → **`PREFLIGHT-PASS items=6 missing=0 host=1.21.1`**。

## REQUESTS
1. 缺省 host=1.20.1 的 `versions/1.20.1/server-1.20.1.jar` 仍缺（本代理无 `versions/` 写权限，且 `fetch_deps_and_assets.sh` 的 HOSTS 清单不含 1.20.1，SA-2.13 已提）。请主代理二选一：以 `1.21.1` 为宿主调度真跑（预检已 PASS），或明确 1.20.1 server jar 的获取途径后再补 [3]。
2. 全量模式既有语义：`--count 16` 的计数把 `unavailable-on-modrinth` 条目也算进 16 个目标（12 个点名包在 Modrinth 无发布物直接占满名额），所以「补位到 16 个」实际不会发生——全量跑只得到 3 个 downloaded。本次未改（改动会让 `fetch_deps_and_assets.sh --only modpacks` 在低余量磁盘上多下十余个包，需主代理确认预算/口径后再做）。
3. 观察：一次临时目录的全量模式试跑在 13 次 `project()` 查询阶段停滞超过 300s 被杀（随后同命令数秒完成、curl 单次 ~0.3s），判断为 Modrinth 侧瞬时抖动；脚本单请求 timeout 60s，若后续批次重取出现长停顿可考虑对 `project()` 加重试/退避。
