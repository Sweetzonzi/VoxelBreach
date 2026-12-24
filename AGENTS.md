# VoxelBreach — AGENTS.md

## 项目定位

`VoxelBreach`（`mod_id = voxel_breach`）是面向玩家与整合包的微体素战损玩法附属，基于并内嵌（Jar-in-Jar）`VoxelCarve`（`io.github.sweetzonzi:voxel_carve-1.21.1-neoforge:1.1.0`），提供原版战斗与第三方枪械/载具模组（TaCZ、SuperbWarfare）的零 Mixin 软联动。

- 分支：`1.21.1-neoforge`（NeoForge `21.1.219`，Java 21，Gradle 8.8，ModDevGradle `2.0.141`）
- 开源协议：GNU LGPL 3.0

## 常用命令（一律优先加 `--offline`）

```powershell
# 单元测试 + Javadoc + 成品 JAR + 发布到 Maven Local
.\gradlew.bat --offline test javadoc jar publishToMavenLocal

# 真服务端 GameTest（5 项隔离批次用例，跑完自动退出）
.\gradlew.bat --offline runGameTestServer

# 仅跑单元测试
.\gradlew.bat --offline test
```

- 成品位于 `build/libs/voxel_breach-1.21.1-neoforge-<version>.jar`，已通过 `jarJar` 内嵌 `voxel_carve-1.21.1-neoforge-1.1.0.jar`，且已排除 `io/github/sweetzonzi/voxel_breach/gametest/**` 与 `data/voxel_breach/structure/**`。

## 架构速览

```text
io.github.sweetzonzi.voxel_breach/
├── VoxelBreach.java                 # 模组入口：注册配置、事件监听器，并按 modId 按需绑定 TaCZ/SBW
├── config/
│   └── VoxelBreachServerConfig.java # voxel_breach-server.toml（全局投射物/爆炸倍率、模组独立开关与内部节流）
├── core/
│   ├── BreachMaterialRegistry.java  # data/<ns>/voxel_breach/materials/*.json 重载监听器（具体 ID > #tag，逐字段覆写）
│   ├── BreachMaterialHelper.java    # 连续硬度+防爆基线曲线 × 数据包材质倍率
│   ├── BreachDamageCurve.java       # 统一投射物伤害 → 半径/钻深/焦黑/红热对数曲线（带软上限与伤害归一化）
│   ├── BreachBudgetGuard.java       # 按维度 tick 预算与轻武器同块冷却（内部护栏）
│   ├── ExplosionRimCarver.java      # toBlow 剥壳 + 空腔法线平滑雕刻（含无 toBlow 回退路径）
│   └── BreachCarveHelper.java       # 统一单点/短穿透线段雕刻封装，自动调用 VoxelCarve API
├── client/
│   └── ClientDecalGuard.java        # 客户端判断弹孔粒子附着方块是否存在微体素损伤
├── mixin/
│   ├── VoxelBreachMixinPlugin.java  # 按 modId 加载检查的 IMixinConfigPlugin（仅安装 SBW/TaCZ 时启用对应 Mixin）
│   ├── SbwBulletDecalMixin.java     # SBW BulletDecalParticle 可选客户端 Mixin（雕空时隐藏遮挡贴图）
│   └── TaczBulletHoleMixin.java     # TaCZ BulletHoleParticle 可选客户端 Mixin（雕空时隐藏遮挡贴图）
├── compat/
│   ├── VanillaBreachHandler.java    # AddReloadListenerEvent / ExplosionEvent.Detonate / ProjectileImpactEvent / LevelEvent.Unload
│   ├── TaczBreachCompat.java        # TaCZ AmmoHitBlockEvent 零依赖 MethodHandles 软绑定（自动礼让 tacz_ballistic）
│   └── SbwBreachCompat.java         # SuperbWarfare 1.21.1 ProjectileHitEvent$HitBlock + IBulletProperties/ProjectileEntity/FastThrowableProjectile + CustomExplosion 软绑定
└── gametest/                        # 仅开发期运行，不打入发布 JAR
    └── VoxelBreachGameTest.java     # 5 项独立批次 GameTest（爆炸/火球/无 toBlow 外壳/节流预算/数据包材质重载）
```

## 关键约定

1. **零原版 Mixin、零硬依赖**：事件联动一律走 NeoForge EventBus 动态注册 + `MethodHandles.publicLookup()`；弹孔贴图抑制仅通过 `VoxelBreachMixinPlugin` 按 `modId` 加载 SBW/TaCZ 专属客户端粒子 Mixin（`require = 0`），不污染原版通用粒子路径。
2. **职责边界**：材质换算与伤害曲线留在 `VoxelBreach`，`VoxelCarve` 保持纯几何引擎与黑白名单硬闸门。
3. **SBW 1.21.1 跨快照适配**：`0.8.9-snapshot` 使用 `ProjectileEntity#getDamage` / `FastThrowableProjectile.damage`，新版使用 `IBulletProperties`；`SbwBreachCompat` 按顺序探测并直接通过 MC 1.21.1 原生 `explosion.center()` 与 `explosion.radius()` 处理 `CustomExplosion`。
4. **GameTest 批次隔离**：涉及状态或预算修改的用例各自独立 `@GameTest(batch = ...)`，避免同批并发污染。
