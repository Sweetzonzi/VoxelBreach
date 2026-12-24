# VoxelBreach — AGENTS.md

## 项目定位

`VoxelBreach`（`mod_id = voxel_breach`）是面向玩家与整合包的微体素战损玩法附属，基于并内嵌（Jar-in-Jar）`VoxelCarve`（`io.github.sweetzonzi:voxel_carve-1.20.1-forge:1.1.0`），提供原版战斗与第三方枪械/载具模组（TaCZ、SuperbWarfare）的零 Mixin 软联动。

- 分支：`1.20.1-forge`（Forge `47.3.20`，Java 17，Gradle 8.8，ModDevGradle LegacyForge `2.0.91`）
- 开源协议：GNU LGPL 3.0

## 常用命令（一律优先加 `--offline`）

```powershell
# 单元测试 + Javadoc + 混淆成品 JAR + 发布到 Maven Local
.\gradlew.bat --offline test javadoc reobfJar publishToMavenLocal

# 真服务端 GameTest（4 项隔离批次用例，跑完自动退出）
.\gradlew.bat --offline runGameTestServer

# 仅跑单元测试
.\gradlew.bat --offline test
```

- 成品位于 `build/libs/voxel_breach-1.20.1-forge-<version>.jar`，已通过 `jarJar` 内嵌 `voxel_carve-1.20.1-forge-1.1.0.jar`，且已排除 `io/github/sweetzonzi/voxel_breach/gametest/**` 与 `data/voxel_breach/gameteststructures/**`。

## 架构速览

```text
io.github.sweetzonzi.voxel_breach/
├── VoxelBreach.java                 # 模组入口：注册配置、事件监听器，并按 modId 按需绑定 TaCZ/SBW
├── config/
│   └── VoxelBreachServerConfig.java # voxel_breach-server.toml（原版/TaCZ/SBW 开关、倍率与内部节流）
├── core/
│   ├── BreachTags.java              # #voxel_breach:fragile / #voxel_breach:reinforced
│   ├── BreachMaterialHelper.java    # 材质倍率与硬度衰减计算
│   ├── BreachBudgetGuard.java       # 按维度 tick 预算与轻武器同块冷却（内部护栏）
│   ├── ExplosionRimCarver.java      # 标准爆炸边缘（含 toBlow）与无 toBlow 预清场爆炸外壳雕刻
│   └── BreachCarveHelper.java       # 统一单点/短穿透线段雕刻封装，自动调用 VoxelCarve API
├── compat/
│   ├── VanillaBreachHandler.java    # ExplosionEvent.Detonate / ProjectileImpactEvent / LevelEvent.Unload
│   ├── TaczBreachCompat.java        # TaCZ AmmoHitBlockEvent 零依赖 MethodHandles 软绑定（自动礼让 tacz_ballistic）
│   └── SbwBreachCompat.java         # SuperbWarfare 0.8.8/0.8.9.2/0.8.10+ ProjectileHitEvent$HitBlock + IBulletProperties + CustomExplosion 软绑定
└── gametest/                        # 仅开发期运行，不打入发布 JAR
    └── VoxelBreachGameTest.java     # 4 项独立批次 GameTest（原版爆炸/火球/无 toBlow 预清场外壳/节流预算）
```

## 关键约定

1. **零 Mixin、零硬依赖**：第三方联动一律走 Forge EventBus 动态注册 + `MethodHandles.publicLookup()`，不得引入 TaCZ / SBW 的编译期依赖或 Mixin。
2. **SBW `0.8.9.2` `CustomExplosion` 特性**：`CustomExplosion.explodeBlocks()` 会在触发 `ExplosionEvent.Detonate` 之前就清空 `toBlow`，因此 `SbwBreachCompat#tryHandleExplosion` 在 `toBlow.isEmpty()` 时反射读取 `CustomExplosion#getRadius()`，转交 `ExplosionRimCarver#carveExposedBlastShell` 扫描外露内壁。
3. **1.20.1 资源路径**：Forge 1.20.1 方块标签在 `data/voxel_breach/tags/blocks/`（复数），GameTest 结构文件为 `data/voxel_breach/gameteststructures/empty_platform.snbt`（UTF-8 无 BOM）。
4. **GameTest 批次隔离**：涉及状态或预算修改的用例各自独立 `@GameTest(batch = ...)`，避免同批并发污染。
