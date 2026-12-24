# VoxelBreach

[English](./README.en.md)

**VoxelBreach** 是一款基于 [VoxelCarve](https://github.com/Sweetzonzi/VoxelCarve) 的开箱即用微体素战损模组。它为原版战斗以及主流现代枪械/载具模组接入 8×8×8 网格级弹孔、灼烧破口与爆炸边缘崩碎效果，并随包内置 `VoxelCarve`（Jar-in-Jar），玩家直接放入 `mods/` 即可生效。

## 核心特性

- **原版战斗微体素战损**
  - **爆炸破口边缘**：TNT、苦力怕、末影水晶、床等所有原版与标准 Forge 爆炸在炸出主弹坑后，会对边缘残留方块雕刻参差不齐的灼烧缺口。
  - **火球与凋灵弹**：恶魂火球、烈焰弹与凋灵之首命中方块时留下高温灼烧弹坑，随时间由红热冷却为焦黑。
  - **高速箭矢与三叉戟**：高速命中方块时留下细微的冷动能表皮崩痕。
- **TaCZ（Timeless and Classics Zero）开箱联动**
  - 无需额外配置或附属，自动为枪械弹丸按伤害比例雕刻不同尺寸的弹孔，高威力/穿甲弹种附带红热残温效果。
  - 若整合包同时安装了 `tacz_ballistic`，默认自动礼让，避免重复雕刻（可在配置中强制接管）。
- **SuperbWarfare（卓越前线）开箱联动**
  - 自动适配公开版 `0.8.8`、`0.8.9.2` 与 `0.8.10+`：支持动能弹丸、穿透弹、燃烧/龙息弹以及 `CustomExplosion` 爆炸破口边缘。
- **零 Mixin、零硬前置**
  - 全程采用事件订阅与运行时软绑定，不强依赖 TaCZ 或 SuperbWarfare，仅装单模组即可在原版世界运行。
- **数据驱动材质与白/黑名单**
  - 通过方块标签 `#voxel_breach:fragile` 与 `#voxel_breach:reinforced` 调整材质抗雕刻倍率。
  - 同时支持 `VoxelCarve` 提供的 `#voxel_carve:uncarvable`（黑名单）与 `#voxel_carve:carvable`（白名单）及渐进自愈恢复。

## 安装方式

1. 下载对应游戏版本的 `VoxelBreach` JAR 文件并放入 `mods/` 目录。
2. 无需单独下载 `VoxelCarve`（已通过 Jar-in-Jar 内嵌，若已安装更新版本的 `VoxelCarve` 则优先使用外部版本）。
3. 服务端与客户端均需安装，以同步微体素模型与物理碰撞。

## 服务端配置（`voxel_breach-server.toml`）

配置文件位于存档目录 `serverconfig/voxel_breach-server.toml`：

| 配置项 | 默认值 | 说明 |
|--------|--------|------|
| `vanilla.explosionRimCarving` | `true` | 原版与通用 Forge 爆炸的边缘微体素雕刻 |
| `vanilla.explosionRimScale` | `1.0` | 爆炸边缘雕刻半径倍率（`0.2 ~ 3.0`） |
| `vanilla.fireballCarving` | `true` | 恶魂火球、烈焰弹、凋灵之首的灼烧弹坑 |
| `vanilla.arrowChipCarving` | `true` | 高速箭矢/三叉戟的表皮动能崩痕 |
| `tacz.enabled` | `true` | 启用 TaCZ 枪械联动 |
| `tacz.forceWithTaczBallistic` | `false` | 与 `tacz_ballistic` 共存时是否强制接管（默认自动礼让） |
| `tacz.radiusScale` | `1.0` | TaCZ 弹孔尺寸倍率（`0.2 ~ 3.0`） |
| `superbwarfare.enabled` | `true` | 启用 SuperbWarfare 联动 |
| `superbwarfare.radiusScale` | `1.0` | SuperbWarfare 弹孔与爆炸边缘尺寸倍率（`0.2 ~ 3.0`） |

> 战损持久保存、延迟恢复与全局方块白名单/黑名单可在 `voxel_carve-server.toml` 中调整。

## 数据包标签

整合包作者可通过数据包扩展或覆写以下方块标签：

- `data/voxel_breach/tags/blocks/fragile.json`（`#voxel_breach:fragile`）：脆性方块，雕刻半径更大（默认包含砖块、砂岩、木板、陶瓦、玻璃等）。
- `data/voxel_breach/tags/blocks/reinforced.json`（`#voxel_breach:reinforced`）：加固方块，雕刻半径更浅（默认包含黑曜石、加固深板岩、金属块等）。
- `data/voxel_carve/tags/blocks/uncarvable.json`（`#voxel_carve:uncarvable`）：完全禁止雕刻的黑名单方块。
- `data/voxel_carve/tags/blocks/carvable.json`（`#voxel_carve:carvable`）：在 `VoxelCarve` 开启 `useBlockWhitelist = true` 后生效的白名单方块。

## 开源协议

本项目基于 **GNU Lesser General Public License v3.0 (LGPL-3.0)** 开源，详见 [LICENSE](./LICENSE)。
