# VoxelBreach

[中文文档](./README.md)

**VoxelBreach** is a drop-in sub-voxel terrain destruction mod powered by [VoxelCarve](https://github.com/Sweetzonzi/VoxelCarve). It brings 8×8×8 sub-voxel bullet holes, glowing scorch marks, and jagged explosion crater rims to vanilla combat as well as popular firearm and military vehicle mods. `VoxelCarve` is bundled via Jar-in-Jar, so players only need to drop `VoxelBreach` into `mods/`.

## Features

- **Vanilla Combat Destruction**
  - **Explosion Crater Rims**: TNT, Creepers, End Crystals, beds, and standard Forge explosions carve jagged, scorched sub-voxel rims into surviving blocks around the crater.
  - **Fireballs & Wither Skulls**: Ghast fireballs, Blaze fireballs, and Wither skulls carve hot, glowing craters that cool down into scorched stone.
  - **High-Speed Arrows & Tridents**: Fast impacts leave subtle cold kinetic chips on block surfaces.
- **TaCZ (Timeless and Classics Zero) Soft Compatibility**
  - Automatically carves damage-scaled bullet holes on `1.20.1`, with hot/glowing edges for high-caliber rounds.
  - Automatically yields when `tacz_ballistic` is present to avoid duplicate carving (overridable in config).
- **SuperbWarfare (SBW) Soft Compatibility**
  - Supports public `0.8.8`, `0.8.9.2`, and `0.8.10+` out of the box, covering kinetic projectiles, penetrating rounds, incendiary/dragon-breath rounds, and `CustomExplosion` crater rims.
- **Zero Mixins & Zero Hard Dependencies**
  - Built purely on Forge events and runtime `MethodHandles` soft bindings. Works standalone in vanilla worlds without TaCZ or SuperbWarfare installed.
- **Data-Driven Block Tags**
  - Tune carving sensitivity with `#voxel_breach:fragile` and `#voxel_breach:reinforced`.
  - Fully respects VoxelCarve's `#voxel_carve:uncarvable` blacklist, `#voxel_carve:carvable` whitelist mode, and progressive recovery settings.

## Installation

1. Place the `VoxelBreach` JAR matching your Minecraft version into `mods/`.
2. No separate `VoxelCarve` download is required (`VoxelCarve` is embedded via Jar-in-Jar; newer standalone versions take precedence if installed).
3. Install on both client and server for synchronized sub-voxel rendering and collision.

## Server Configuration (`voxel_breach-server.toml`)

Located in `<world>/serverconfig/voxel_breach-server.toml`:

| Key | Default | Description |
|-----|---------|-------------|
| `vanilla.explosionRimCarving` | `true` | Carve scorched sub-voxel rims on surviving blocks around explosions |
| `vanilla.explosionRimScale` | `1.0` | Radius multiplier for explosion rim carving (`0.2 ~ 3.0`) |
| `vanilla.fireballCarving` | `true` | Carve glowing craters for Ghast fireballs, Blaze fireballs, and Wither skulls |
| `vanilla.arrowChipCarving` | `true` | Carve subtle kinetic chips for fast arrows and tridents |
| `tacz.enabled` | `true` | Enable TaCZ firearm integration |
| `tacz.forceWithTaczBallistic` | `false` | Force TaCZ integration even if `tacz_ballistic` is installed |
| `tacz.radiusScale` | `1.0` | Radius multiplier for TaCZ bullet holes (`0.2 ~ 3.0`) |
| `superbwarfare.enabled` | `true` | Enable SuperbWarfare integration |
| `superbwarfare.radiusScale` | `1.0` | Radius multiplier for SuperbWarfare impacts and explosions (`0.2 ~ 3.0`) |

> Recovery timing, damage persistence, and block whitelist/blacklist mode are configured in `voxel_carve-server.toml`.

## Data Pack Tags

Modpack authors can customize material response and carvable blocks via data packs:

- `data/voxel_breach/tags/blocks/fragile.json` (`#voxel_breach:fragile`): Deeper carving on softer/brittle blocks (bricks, sandstone, planks, terracotta, glass, etc.).
- `data/voxel_breach/tags/blocks/reinforced.json` (`#voxel_breach:reinforced`): Shallower carving on reinforced blocks (obsidian, reinforced deepslate, metal blocks, etc.).
- `data/voxel_carve/tags/blocks/uncarvable.json` (`#voxel_carve:uncarvable`): Blocks that can never be carved.
- `data/voxel_carve/tags/blocks/carvable.json` (`#voxel_carve:carvable`): Whitelist used when `useBlockWhitelist = true` in `voxel_carve-server.toml`.

## License

Licensed under the **GNU Lesser General Public License v3.0 (LGPL-3.0)**. See [LICENSE](./LICENSE).
