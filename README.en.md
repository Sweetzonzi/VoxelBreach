<p align="center">
  <img src="docs/media/icon_512.png" width="160" alt="VoxelBreach Logo" />
</p>

# VoxelBreach

[中文文档](./README.md)

**VoxelBreach** is a drop-in sub-voxel terrain destruction mod powered by [VoxelCarve](https://github.com/Sweetzonzi/VoxelCarve). It brings 16×16×16 sub-voxel bullet holes, glowing scorch marks, and jagged explosion crater rims to vanilla combat as well as popular firearm and military vehicle mods. `VoxelCarve` is bundled via Jar-in-Jar, so players only need to drop `VoxelBreach` into `mods/`.

## Showcase

| Vanilla TNT Crater Rim & Inward Cooling | SuperbWarfare Firearms (See-Through Wood / Slabs / Brick) | SuperbWarfare Vehicle Autocannon & Tank Shell |
|---|---|---|
| ![TNT Sub-Voxel Crater Rim](./docs/media/tnt_crater_rim.gif) | ![SBW Firearms 3D See-Through Bullet Holes](./docs/media/sbw_firearms.gif) | ![M1A2 Tank Breaching Bunker](./docs/media/sbw_vehicle_cannon.gif) |

### Shader Compatibility (`Sodium + Iris + BSL`, Identical Deterministic Breach)

> Left: Vanilla Lighting (`Sodium 0.6.13`) | Right: Shaders Enabled (`Iris 1.8.8 + BSL v8.2.09`) — identical deterministic geometry, camera, and seed (`42`), showing real-time 16³ micro-voxel shadows, sunlight projection through carved holes, and HDR blackbody bloom.

![Vanilla vs Iris+BSL shader comparison](./docs/media/shader_compat_bsl.gif)

## Features

- **Vanilla Combat Destruction**
  - **Explosion Crater Rims**: TNT, Creepers, End Crystals, beds, and block-destroying explosions (excluding wind charges) peel the outer `toBlow` skin into continuous `16³` sub-voxel crater walls without touching blocks outside `toBlow` (core and collapsed blocks drop normally; surviving rim blocks remain mineable or recover automatically).
  - **Fireballs & Wither Skulls**: Ghast fireballs, Blaze fireballs, and Wither skulls carve hot, glowing craters that cool down into scorched stone.
  - **High-Speed Arrows & Tridents**: Fast impacts leave subtle cold kinetic chips on block surfaces.
- **TaCZ (Timeless and Classics Zero) Soft Compatibility**
  - Automatically carves bullet holes scaled by a unified logarithmic damage curve, with hot/glowing edges for heavy rounds, **sub-voxel-measured wall-penetration through-flight with damage/velocity attenuation** (already carved holes let subsequent shots pass cleanly; blind holes allow progressive breaching), and cleanly hides flat bullet-hole decals on carved blocks (uncarvable blocks keep their original decals).
  - Automatically yields when `tacz_ballistic` is present to avoid duplicate carving (overridable in config).
- **SuperbWarfare (SBW) Soft Compatibility**
  - Supports public `0.8.8`, `0.8.9.2`, and `0.8.10+` out of the box, covering kinetic wall-penetration rounds, penetrating rounds, incendiary/dragon-breath rounds, **25mm/30mm autocannon AP micro-voxel piercing**, **laser/ray beam penetration with continuous sweep trenching**, `VoxelFieldCarve` shared-corner exposed crater rims for `CustomExplosion`, and automatic decal suppression on carved holes.
- **Zero Vanilla Mixins & Zero Hard Dependencies**
  - Built on event listeners, runtime `MethodHandles` soft bindings, and optional per-mod Mixins gated by `IMixinConfigPlugin` (decal suppression, autocannon AP, and ray beams — never loaded when TaCZ/SBW are absent, zero hooks into vanilla particle paths). Works standalone in vanilla worlds.
- **Continuous Material Baseline + Data-Driven Overrides**
  - All vanilla and modded blocks automatically scale smoothly from their hardness (`destroySpeed`) and blast resistance (`explosionResistance`).
  - Customize radius, depth, or heat multipliers for any block ID or `#tag` via `data/<namespace>/voxel_breach/materials/*.json`, alongside VoxelCarve's `#voxel_carve:uncarvable` / `#voxel_carve:carvable` block filters and progressive recovery.

## Installation

1. Place the `VoxelBreach` JAR matching your Minecraft version into `mods/`.
2. No separate `VoxelCarve` download is required (`VoxelCarve` is embedded via Jar-in-Jar; newer standalone versions take precedence if installed).
3. Install on both client and server for synchronized sub-voxel rendering and collision.

## Server Configuration (`voxel_breach-server.toml`)

Located in `<world>/serverconfig/voxel_breach-server.toml`:

| Key | Default | Description |
|-----|---------|-------------|
| `general.explosionRimCarving` | `true` | Carve scorched sub-voxel rims on surviving blocks around explosions (disable for 100% vanilla destruction) |
| `general.explosionRimScale` | `1.0` | Global depth multiplier for explosion rim carving (`0.0 ~ 3.0`; `0` disables skin-peeling) |
| `general.explosionSurfaceStyle` | `BLOCKY` | Default fracture style for explosion craters (`STANDARD` / `CHIPPED` / `BLOCKY`) |
| `general.projectileCarveScale` | `1.0` | Global radius multiplier for projectile bullet holes across vanilla, TaCZ, and SuperbWarfare (`0.2 ~ 3.0`) |
| `general.projectileDamageScale` | `1.0` | Global damage normalization multiplier applied before the log curve (`0.001 ~ 10.0`, e.g. `0.1` for 10x RPG damage packs) |
| `general.projectileSurfaceStyle` | `CHIPPED` | Default fracture style for projectile bullet holes and impacts (`STANDARD` / `CHIPPED` / `BLOCKY`) |
| `general.fireballCarving` | `true` | Carve glowing craters for Ghast fireballs, Blaze fireballs, and Wither skulls |
| `general.arrowChipCarving` | `true` | Carve subtle kinetic chips for fast arrows and tridents |
| `penetration.enabled` | `true` | Enable wall-penetration through-flight for firearms, SBW autocannon AP, and SBW laser beams |
| `penetration.penetrationScale` | `1.0` | Global penetration power multiplier for projectiles and laser beams (`0.1 ~ 4.0`) |
| `penetration.maxPiercedBlocks` | `6` | Maximum consecutive solid blocks a single projectile or laser beam may pierce (`1 ~ 16`) |
| `compat.taczEnabled` | `true` | Enable TaCZ firearm integration |
| `compat.taczForceWithBallistic` | `false` | Force TaCZ integration even if `tacz_ballistic` is installed |
| `compat.superbwarfareEnabled` | `true` | Enable SuperbWarfare integration |

> Recovery timing, damage persistence, and block whitelist/blacklist mode are configured in `voxel_carve-server.toml`.

## Data-Driven Material Rules

Modpack authors can add or override `data/<namespace>/voxel_breach/materials/<name>.json` (hot-reloadable via `/reload`):

```json
{
  "blocks": ["#minecraft:dirt", "#minecraft:sand", "#minecraft:planks"],
  "radius_multiplier": 1.0,
  "depth_multiplier": 1.0,
  "heat_multiplier": 1.0,
  "surface_style": "chipped"
}
```

- All three multiplier fields and `surface_style` (`"standard"` / `"chipped"` / `"blocky"`) are optional; omitted fields inherit lower-tier rules or fall back to defaults (`1.0` for multipliers, global server config for `surface_style`).
- Built-in defaults: ice/snow/leaves/wool suppress glow and scorch (`cold_materials.json`), dirt/sand/wood use `depth_multiplier: 1.9` with `chipped` fracturing (`soft_and_wood.json`), metal blocks use `depth_multiplier: 0.85`, `heat_multiplier: 1.25`, and `standard` metallic denting (`metals.json`), while masonry follows the default `blocky` style.
- Files at the same resource path follow standard Minecraft data pack override priority; across distinct files, **exact block IDs take precedence over `#tag` rules** per field.
- For complete block exclusion or whitelist mode, use VoxelCarve's `#voxel_carve:uncarvable` and `#voxel_carve:carvable` block tags.

## License

Licensed under the **GNU Lesser General Public License v3.0 (LGPL-3.0)**. See [LICENSE](./LICENSE).
