<p align="center">
  <img src="docs/media/icon_512.png" width="160" alt="VoxelBreach Logo" />
</p>

# VoxelBreach

[English](./README.en.md)

**VoxelBreach** 是一款基于 [VoxelCarve](https://github.com/Sweetzonzi/VoxelCarve) 的开箱即用微体素战损模组。它为原版战斗以及主流现代枪械/载具模组接入 16×16×16 网格级弹孔、灼烧破口与爆炸边缘崩碎效果，并随包内置 `VoxelCarve`（Jar-in-Jar），玩家直接放入 `mods/` 即可生效。

## 实机效果演示

| 原版 TNT 爆炸破口与向心冷却 | SuperbWarfare 轻武器（透光穿孔 / 半砖 / 砖墙） | SuperbWarfare 载具机炮与坦克主炮 |
|---|---|---|
| ![TNT 爆炸边缘微体素破口](./docs/media/tnt_crater_rim.gif) | ![SBW 轻武器 3D 透光穿孔与边缘缺口](./docs/media/sbw_firearms.gif) | ![M1A2 坦克轰击堡垒墙](./docs/media/sbw_vehicle_cannon.gif) |

### 光影兼容性实测（`Sodium + Iris + BSL` 同场景确定性对照）

> 左：原版光照（`Sodium 0.6.13`）｜右：光影开启（`Iris 1.8.8 + BSL v8.2.09`）——完全一致的确定性破口与机位，16³ 微体素实时阴影、穿孔透光光斑与黑体红热泛光均可正常工作。

![原版光照与 Iris+BSL 光影同场景对比](./docs/media/shader_compat_bsl.gif)

## 核心特性

- **原版战斗微体素战损**
  - **爆炸破口边缘**：TNT、苦力怕、末影水晶、床等所有破坏方块的爆炸（不含风弹触发类）会将爆心外层 `toBlow` 剥壳转为平滑连续的 `16³` 微体素残壁（绝不越界破坏原版未波及的方块，核心与崩塌块照常掉落，未崩塌表皮块留在原地可再挖掘或自动恢复）。
  - **火球与凋灵弹**：恶魂火球、烈焰弹与凋灵之首命中方块时留下高温灼烧弹坑，随时间由红热冷却为焦黑。
  - **高速箭矢与三叉戟**：高速命中方块时留下细微的冷动能表皮崩痕。
- **TaCZ（Timeless and Classics Zero）开箱联动**
  - 无需额外配置或附属，基于统一对数伤害曲线按弹丸伤害平滑缩放弹孔尺寸、钻深与残温；支持真实微体素厚度评估的**穿墙续飞与伤害/速度衰减**（打穿过孔洞后零阻力直穿，未穿则留盲孔供连发凿穿）；成功雕出微体素洞口时自动隐藏遮挡视线的平面弹孔贴图（基岩/黑名单等未雕刻方块照常保留贴图）。
  - 若整合包同时安装了 `tacz_ballistic`，默认自动礼让，避免重复雕刻（可在配置中强制接管）。
- **SuperbWarfare（卓越前线）开箱联动**
  - 自动适配公开版 `0.8.8`、`0.8.9.2` 与 `0.8.10+`：支持动能弹丸穿墙续飞、穿透弹、燃烧/龙息弹、**25mm/30mm 机炮 AP 微体素穿孔**、**激光/射线武器穿墙烧蚀与连续扫射熔沟**，以及基于 `VoxelFieldCarve` 共享角点场的 `CustomExplosion` 弹坑边缘；成功雕出微体素弹孔时自动隐藏遮挡洞口的平面贴图。
- **零原版 Mixin、零硬前置**
  - 仅在检测到安装了 TaCZ / SuperbWarfare 时按需加载对应可选 Mixin（弹孔贴图抑制、机炮 AP 与激光射线），不污染任何原版路径；不强依赖任何第三方模组，仅装单模组即可在原版世界运行。
- **平滑物理基线 + 数据驱动材质覆写**
  - 所有原版与第三方模组方块默认按挖掘硬度（`destroySpeed`）与防爆等级（`explosionResistance`）通过连续曲线自然拉开软硬差距。
  - 支持通过数据包 `data/<namespace>/voxel_breach/materials/*.json` 按方块 ID 或 `#tag` 自由调整半径、深度与红热倍率，同时遵循 `VoxelCarve` 的 `#voxel_carve:uncarvable` / `#voxel_carve:carvable` 黑白名单与渐进恢复。

## 安装方式

1. 下载对应游戏版本的 `VoxelBreach` JAR 文件并放入 `mods/` 目录。
2. 无需单独下载 `VoxelCarve`（已通过 Jar-in-Jar 内嵌，若已安装更新版本的 `VoxelCarve` 则优先使用外部版本）。
3. 服务端与客户端均需安装，以同步微体素模型与物理碰撞。

## 服务端配置（`voxel_breach-server.toml`）

配置文件位于存档目录 `serverconfig/voxel_breach-server.toml`：

| 配置项 | 默认值 | 说明 |
|--------|--------|------|
| `general.explosionRimCarving` | `true` | 原版与通用爆炸的边缘微体素雕刻（关闭后完全恢复原版方块破坏） |
| `general.explosionRimScale` | `1.0` | 爆炸边缘雕刻深度全局倍率（`0.0 ~ 3.0`，设为 `0` 等效关闭剥壳） |
| `general.explosionSurfaceStyle` | `BLOCKY` | 爆炸弹坑默认几何切面风格（`STANDARD` / `CHIPPED` / `BLOCKY`） |
| `general.projectileCarveScale` | `1.0` | 投射物弹孔尺寸全局倍率，统一作用于原版、TaCZ 与 SuperbWarfare（`0.2 ~ 3.0`） |
| `general.projectileDamageScale` | `1.0` | 投射物伤害全局归一化缩放系数，适配高数值/RPG 整合包（`0.001 ~ 10.0`，例如 10 倍伤害包填 `0.1`） |
| `general.projectileSurfaceStyle` | `CHIPPED` | 投射物弹孔与撞击坑默认几何切面风格（`STANDARD` / `CHIPPED` / `BLOCKY`） |
| `general.fireballCarving` | `true` | 恶魂火球、烈焰弹、凋灵之首的灼烧弹坑 |
| `general.arrowChipCarving` | `true` | 高速箭矢/三叉戟的表皮动能崩痕 |
| `penetration.enabled` | `true` | 投射物与高能光束穿墙续飞及 SBW 机炮 AP 微体素穿透总开关 |
| `penetration.penetrationScale` | `1.0` | 全局穿透能力倍率（`0.1 ~ 4.0`），统一缩放轻武器、机炮 AP 与光束穿透深度 |
| `penetration.maxPiercedBlocks` | `6` | 单发弹丸或光束最多连续击穿的实心方块数上限（`1 ~ 16`） |
| `compat.taczEnabled` | `true` | 启用 TaCZ 枪械联动 |
| `compat.taczForceWithBallistic` | `false` | 与 `tacz_ballistic` 共存时是否强制接管（默认自动礼让） |
| `compat.superbwarfareEnabled` | `true` | 启用 SuperbWarfare 联动 |

> 战损持久保存、延迟恢复与全局方块白名单/黑名单可在 `voxel_carve-server.toml` 中调整。

## 数据驱动材质规则

整合包作者可在数据包中放置 `data/<namespace>/voxel_breach/materials/<name>.json`（支持 `/reload`），格式如下：

```json
{
  "blocks": ["#minecraft:dirt", "#minecraft:sand", "#minecraft:planks"],
  "radius_multiplier": 1.0,
  "depth_multiplier": 1.0,
  "heat_multiplier": 1.0,
  "surface_style": "chipped"
}
```

- 三个倍率字段与 `surface_style`（`"standard"` / `"chipped"` / `"blocky"`）均可选；未写出的字段继承较低层规则或回退默认（倍率默认 `1.0`，`surface_style` 回退服务端全局配置）。
- 内置默认规则：冰雪/树叶/羊毛不发光不熏黑（`cold_materials.json`）、泥土/沙砾/木材使用 `depth_multiplier: 1.9` 与 `chipped` 碎裂风格（`soft_and_wood.json`）、金属块使用 `depth_multiplier: 0.85`、`heat_multiplier: 1.25` 与 `standard` 金属凹坑风格（`metals.json`），砖石类沿用默认 `blocky` 块状剥落。
- 同路径文件由 Minecraft 数据包加载顺序直接覆盖；不同文件同时命中同一方块时，**具体方块 ID 优先于 `#tag`**，逐字段生效。
- 如需完全禁止雕刻或启用白名单，请使用 `VoxelCarve` 的 `#voxel_carve:uncarvable` 与 `#voxel_carve:carvable` 标签。

## 开源协议

本项目基于 **GNU Lesser General Public License v3.0 (LGPL-3.0)** 开源，详见 [LICENSE](./LICENSE)。
