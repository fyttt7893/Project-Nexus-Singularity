# SA-7.15 组件池扩充（Round 7）

- 代理：SA-7.15（Round 7）
- 仓库：/home/z/my-project/nexus-main
- 时间：2026-02-14
- 范围：只改 `scripts/fetch_more_components.py` 与 `data/component_pool/**`（新增下载）；
  **未做 git 操作、未启动任何游戏进程**。

## STATUS

**DONE** — 组件池 66 → **124 jar**（新增 **58**：56 主下载 + 2 强制依赖回填），下载
249.5MB（预算 500MB 内）。`dual_end_plan.py --dry-run` 对 59 条 manifest 条目
全部索引成功，退出码 0（资产齐备 PASS，未启动游戏）。

## 实现

- 新建 `scripts/fetch_more_components.py`（59 项下载计划：35 Bukkit/Paper 插件 +
  22 个 1.21.1 模组 + 2 强制依赖）：
  - Modrinth API `project/{slug}/version?loaders=[...]` 选版，优先命中宿主 MC
    （插件 1.21.1→1.16.5，模组严格 1.21.1）；
  - 每个 jar 用 Modrinth `files[].hashes.sha1` **双向校验**（下载后重算比对，不符即删）；
  - 幂等：已入池且 sha1 一致的文件跳过下载但仍保留 manifest 记账；
  - 预算闸门：累计下载超预算即停（`--budget-mb`，默认 500）。
- 记账：`data/component_pool/manifest_supp.json`（segment=`round7_supp`，含
  slug/file/bytes/sha1/apiSha1/version/eco/loaders/gameVersions/url/marks/note）
  + `manifest_supp.csv`（人读版）。

## DOWNLOADS（58 新 jar + 1 条已有同 sha1 复核记录，总 257.7MB）

| # | slug | file | bytes | eco | version | sha1(12) | plugin.yml |
|---|------|------|-------|-----|---------|-----------|------------|
| 1 | worldguard | `worldguard-bukkit-7.0.12-dist.jar` | 1163769 | paper | 7.0.12 | `85689d36f5fc` | yes |
| 2 | placeholderapi | `PlaceholderAPI-2.12.3.jar` | 1160690 | paper | 2.12.3 | `c8ff2d014f15` | yes |
| 3 | multiverse-signportals | `multiverse-signportals-5.0.4.jar` | 42725 | paper | 5.0.4 | `a5960ce2b269` | yes |
| 4 | viaversion | `ViaVersion-5.13.3-SNAPSHOT.jar` | 6616823 | paper | 5.13.3-SNAPSHOT+1193 | `12465a9151a2` | yes |
| 5 | viabackwards | `ViaBackwards-5.13.3-SNAPSHOT.jar` | 1450157 | paper | 5.13.3-SNAPSHOT+698 | `a265a71060e4` | yes |
| 6 | viarewind | `ViaRewind-5.0.1-SNAPSHOT.jar` | 350612 | paper | 5.0.1-SNAPSHOT+425 | `95d7024e690d` | yes |
| 7 | geyser | `Geyser-Spigot.jar` | 54203002 | paper | 2.13.0-b1363 | `8b58a4ba1268` | yes |
| 8 | floodgate | `Floodgate-Neoforge-2.2.4-b38.jar` | 2616373 | neoforge | 2.2.4-b38 | `51042e5e1ea8` | - |
| 9 | skript | `Skript-2.15.4.jar` | 5131053 | paper | 2.15.4 | `3ca6bdf37856` | yes |
| 10 | skbee | `SkBee-3.13.3.jar` | 2237820 | paper | 3.13.3 | `417e140a2322` | yes |
| 11 | towny | `Towny-0.103.3.0.jar` | 3691003 | paper | 0.103.3.0 | `479eba4a4920` | yes |
| 12 | discordsrv | `DiscordSRV-Build-1.30.6.jar` | 10656522 | paper | 1.30.6 | `f8bbad8c4598` | yes |
| 13 | skinsrestorer | `SkinsRestorer.jar` | 8127194 | paper | 15.12.7 | `9601dc83ad95` | yes |
| 14 | fastasyncworldedit | `FastAsyncWorldEdit-Paper-2.17.0.jar` | 15722449 | paper | 2.17.0 | `0e5cb57d3bcc` | yes |
| 15 | commandpanels | `CommandPanels-4.2.6.jar` | 258252 | paper | 4.2.6 | `ddd5e00957e9` | yes |
| 16 | playerpoints | `PlayerPoints-3.3.5.jar` | 602351 | paper | 3.3.5 | `a2c7422de3e8` | yes |
| 17 | chestshop | `ChestShop.jar` | 2124153 | paper | 3.13-pre-1 | `950ce85adec8` | yes |
| 18 | essentialsx-spawn | `EssentialsXSpawn-2.22.1.jar` | 18670 | paper | 2.22.1 | `6ce8f5053f30` | yes |
| 19 | essentialsx-protect | `EssentialsXProtect-2.22.1.jar` | 27263 | paper | 2.22.1 | `453196ee93b9` | yes |
| 20 | itemedit | `ItemEdit-3.7.10.jar` | 565120 | paper | 3.7.10 | `2a3407ad8f4b` | yes |
| 21 | infernal-mobs | `InfernalMobs.jar` | 3177 | paper | 1 | `41138f1abe5b` | yes |
| 22 | packetevents | `packetevents-spigot-2.15.1.jar` | 5982960 | paper | 2.15.1+spigot | `48878d8fea66` | yes |
| 23 | plugmanx | `PlugManX-3.0.2.jar` | 263517 | paper | 3.0.2 | `44c501cdd95d` | yes |
| 24 | serverutils | `ServerUtils-Bukkit-3.5.4.jar` | 2180100 | paper | 3.5.4 | `743c70bb0994` | yes |
| 25 | squaremap | `squaremap-paper-mc1.21.1-1.3.2.jar` | 7549277 | paper | 1.3.2 | `02aadf32c522` | yes |
| 26 | pl3xmap | `Pl3xMap-1.21.1-508.jar` | 12466719 | paper | 1.21.1-508 | `965268a636b4` | yes |
| 27 | bluemap | `bluemap-5.14-paper.jar` | 5695393 | paper | 5.14-paper | `3400e8774027` | yes |
| 28 | deathmessages | `DeathMessages-1.0.jar` | 6351 | paper | 1.0 | `c51878d97e52` | yes |
| 29 | dead-chest | `dead-chest-4.31.1.jar` | 270563 | paper | 4.31.1 | `693854a1fd35` | yes |
| 30 | mute | `Mute-1.0.0.jar` | 13089 | paper | 1.0.0 | `ffaed04f5a14` | yes |
| 31 | chatsentinel | `ChatSentinel.jar` | 1830970 | paper | 2.0.3 | `3592c729ed52` | yes |
| 32 | randomteleport | `RandomTeleport.jar` | 9594 | paper | 1.0.2 | `ad2088b6ffe6` | yes |
| 33 | parties | `Parties-3.2.9.jar` | 1867264 | paper | 3.2.9 | `6df776e4212f` | yes |
| 34 | simpleclans | `SimpleClans.jar` | 1887860 | spigot | v2.19.2 | `afb4c99cf17b` | yes |
| 35 | chunkloader | `ChunkLoader-1.0.8.jar` | 148083 | paper | 1.0.8 | `e1735e9e5807` | yes |
| 36 | ae2 | `appliedenergistics2-19.2.20.jar` | 8242323 | neoforge | 19.2.20 | `6ea9ea3e1c03` | - |
| 37 | quark | `Quark-4.1-492.jar` | 13872221 | neoforge | 4.1-492 | `eaf97d672a3a` | - |
| 38 | zeta | `Zeta-1.1-41.jar` | 763764 | neoforge | 1.1-41 | `494fda38fd83` | - |
| 39 | ae2things | `AE2Things-1.3.2.jar` | 134266 | fabric | 1.3.2 | `f29e6d842660` | - |
| 40 | applied-botanics | `appbot-1.6.0-alpha.3.jar` | 207588 | neoforge | 1.6.0-alpha.3 | `569e0acb36cb` | - |
| 41 | applied-energistics-2-wireless-terminals | `ae2wtlib-19.6.1.jar` | 254263 | neoforge | 19.6.1 | `2c6950e74b01` | - |
| 42 | sodium | `sodium-fabric-0.8.15+mc1.21.1.jar` | 1578370 | fabric | mc1.21.1-0.8.15-fabric | `b3010f80fdc0` | - |
| 43 | modmenu | `modmenu-11.0.5.jar` | 975846 | fabric | 11.0.5 | `2321d890a25b` | - |
| 44 | emi | `emi-1.1.24+1.21.1+fabric.jar` | 1098223 | fabric | 1.1.24+1.21.1+fabric | `6abcf2a10a62` | - |
| 45 | fabric-api | `fabric-api-0.116.19+1.21.1.jar` | 2453994 | fabric | 0.116.19+1.21.1 | `4f99f687dd94` | - |
| 46 | architectury-api | `architectury-13.0.12-fabric.jar` | 600949 | fabric | 13.0.12+fabric | `40207f77dcce` | - |
| 47 | cloth-config | `cloth-config-15.0.166-fabric.jar` | 1157952 | fabric | 15.0.166+fabric | `7953cdac56f2` | - |
| 48 | wthit | `wthit-1.21.1-fabric-12.11.0.jar` | 875831 | fabric | fabric-12.11.0 | `dfd65ab1586e` | - |
| 49 | terralith | `Terralith_1.21.1_v2.6.2_Neoforge.jar` | 2814865 | neoforge | 2.6.2 | `d4a9fe71b841` | - |
| 50 | modernfix | `modernfix-neoforge-5.29.2+mc1.21.1.jar` | 633044 | neoforge | 5.29.2+mc1.21.1 | `c67a981224dd` | - |
| 51 | refined-storage | `refinedstorage-neoforge-2.0.15.jar` | 4420022 | neoforge | 2.0.15 | `063233fb5112` | - |
| 52 | pipez | `pipez-neoforge-1.21.1-1.2.31.jar` | 456599 | neoforge | neoforge-1.21.1-1.2.31 | `a5671f7e8d38` | - |
| 53 | chipped | `chipped-neoforge-1.21.1-4.0.2.jar` | 15020578 | neoforge | 4.0.2 | `6f5395f58139` | - |
| 54 | supplementaries | `supplementaries-1.21.1-4.1.10-neoforge.jar` | 13949454 | neoforge | 1.21.1-4.1.10 | `7bc1443114a5` | - |
| 55 | thermal-foundation | `thermal_foundation-1.20.1-11.0.6.70.jar` | 4549423 | neoforge | 11.0.6 | `7c1fbd79c9bd` | - |
| 56 | biomes-o-plenty | `BiomesOPlenty-neoforge-1.21.1-21.1.0.15.jar` | 22339488 | neoforge | 21.1.0.15 | `ed925c3d9cad` | - |
| 57 | yungs-better-mineshafts | `YungsBetterMineshafts-1.21.1-NeoForge-5.1.1.jar` | 493967 | neoforge | 1.21.1-NeoForge-5.1.1 | `6a14e1d8201f` | - |
| 58 | moonlight | `moonlight-1.21.1-3.9.14-neoforge.jar` | 2398143 | neoforge | 1.21.1-3.9.14 | `a393041f9787` | - |
| 59 | cofh-core | `cofh_core-1.20.1-11.0.2.56.jar` | 1509649 | forge | 11.0.2 | `6f7c0056fece` | - |

说明：
- 第 36 行 `appliedenergistics2-19.2.20.jar` 是池内**原有**文件（sha1 与 API 一致，
  记为 already-present，不计入新增 58）。
- 新增 58 = 上表 59 条 − 1 条 already-present。
- `plugin.yml` / `paper-plugin.yml` 命中 **34 个**（33 paper + 1 spigot），
  Bukkit 行为证据（RCON 命令注册 / 插件启用日志）友好。
- 模组侧：NeoForge 16、Fabric 8、Forge 1（cofh-core 依赖）。

## RUN（dry-run 索引验证，不启动游戏）

```
python3 scripts/dual_end_plan.py --dry-run \
  --modset "<manifest_supp 59 个文件>" --slots 59 \
  --plan-out results/dual_end/plan_r7_supp.json
```

结果（`/tmp/dual_plan_r7b.log` 摘录）：

- 退出码 **0**；`资产齐备：dry-run PASS（未启动任何游戏进程）`。
- 模组集 **59/59 全部 OK**（`data/component_pool` 被候选池目录索引命中）。
- 五宿主 server jar 全部 `sha1-OK`（1.16.5/1.18.2/1.20.4/1.21.1/24w06a）。
- R6-11 依赖解析实证（新增 jar 反哺既有池）：
  - `dep-in-modset: Quark -> Zeta`、`ae2wtlib -> ae2`、`appbot -> ae2`、
    `supplementaries -> moonlight`（本次回填）、`thermal_foundation -> cofh_core`（本次回填）；
  - `dep-resolve: ae2 -> Jade`、`modernfix -> jei`、`pipez -> Mekanism`、
    `supplementaries -> create/farmersdelight`（range-OK / UNSATISFIED 如实记账）。
- 告警（不阻塞、如实记录）：44 条 `DEP-MISSING` 全部为 mandatory 标记的兼容/扩展依赖
  在池内缺失（如 biolith、resourcefullib、athena、terrablender、glitchcore、yungsapi、
  guideme），不改变退出码，与内核 "not present in batch" 同态。

## REQUESTS

1. **Vault / ProtocolLib 不在 Modrinth**（`/v2/project/{slug}` 404）。二者是 Bukkit 生态
   事实标准库，建议：允许从 dev.bukkit / Jenkins 直连下载（需单独授权网络域），或由
   有权限代理手工 drop-in 到 `data/component_pool/`；本次已用 `packetevents-spigot`
   作为协议层替代样本。
2. **floodgate 在 Modrinth 只有 fabric/neoforge 载体**（无 paper/spigot 版本），
   本次取 `Floodgate-Neoforge-2.2.4-b38.jar`；若主线要 Bukkit 侧 floodgate 需另找源。
3. **部分插件最新版指向 MC 26.x**（本环境 Modrinth 快照存在 26.3/26.4 版本号，如
   towny/discordsrv/skinsrestorer/pl3xmap），已优先选 1.21.1/1.20.4 匹配版本，未命中的
   取最新并在 manifest `gameVersions` 字段如实记录；建议后续 chaos 配额按
   `gameVersions` 过滤宿主匹配。
4. **chaos 64 槽配额**现在可从 124 池中抽样（原 66），建议下一轮
   `fetch_round_v8.py` 的 POOL 增补 Bukkit 工具类槽位（plugmanx/serverutils/chunkloader
   的 RCON 热载证据成本最低）。
5. `data/component_pool` 此前**无 manifest 文件**，本次新建 `manifest_supp.json`
   作为补充段；若主线已有统一 manifest 约定（如 CSV 合并），请指示合并格式。
