package io.github.sweetzonzi.voxel_breach.gametest;

import io.github.sweetzonzi.voxel_breach.VoxelBreach;
import io.github.sweetzonzi.voxel_breach.core.BreachBudgetGuard;
import io.github.sweetzonzi.voxel_breach.core.BreachMaterialHelper;
import io.github.sweetzonzi.voxel_breach.core.ExplosionRimCarver;
import io.github.sweetzonzi.voxel_carve.api.TerrainVoxelDamage;
import io.github.sweetzonzi.voxel_carve.api.VoxelSurfaceStyle;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.projectile.SmallFireball;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * VoxelBreach 1.21.1 NeoForge 真服务端 GameTest：
 * 1. 原版爆炸（ExplosionEvent.Detonate）自动在外围存活砖块上雕刻微体素弹坑边缘；
 * 2. 原版烈焰弹命中自动留下微体素灼烧弹坑；
 * 3. 无 toBlow 暴露坑壁路径（模拟 SBW CustomExplosion）正确沿空气-实心坑壁雕刻；
 * 4. 单 tick 预算上限与同方块轻武器连发冷却护栏生效；
 * 5. 数据包材质规则（cold_materials.json / metals.json）在服务端自动加载并调制方块热反应。
 */
@GameTestHolder(VoxelBreach.MOD_ID)
@PrefixGameTestTemplate(false)
public final class VoxelBreachGameTest {

    private static final String TEMPLATE = "empty_platform";

    @GameTest(template = TEMPLATE, batch = "voxelBreachExplosion", timeoutTicks = 60)
    public static void vanillaExplosionCarvesSurvivingCraterRim(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        for (int dx = 0; dx <= 4; dx++) {
            for (int dy = 1; dy <= 3; dy++) {
                for (int dz = 0; dz <= 4; dz++) {
                    helper.setBlock(dx, dy, dz, Blocks.STONE_BRICKS);
                }
            }
        }
        helper.setBlock(2, 2, 2, Blocks.AIR);
        BlockPos center = helper.absolutePos(new BlockPos(2, 2, 2));

        level.explode(null, center.getX() + 0.5, center.getY() + 0.5, center.getZ() + 0.5, 3.0f, Level.ExplosionInteraction.TNT);

        int damagedSurvivors = 0;
        for (int dx = 0; dx <= 4; dx++) {
            for (int dy = 1; dy <= 3; dy++) {
                for (int dz = 0; dz <= 4; dz++) {
                    BlockPos p = helper.absolutePos(new BlockPos(dx, dy, dz));
                    if (!level.getBlockState(p).isAir() && TerrainVoxelDamage.hasDamage(level, p)) {
                        damagedSurvivors++;
                    }
                }
            }
        }
        helper.assertTrue(damagedSurvivors > 0, "原版爆炸应在炸坑外围存活方块上留下微体素边缘，实际 damagedSurvivors=" + damagedSurvivors);
        helper.succeed();
    }

    @GameTest(template = TEMPLATE, batch = "voxelBreachFireball", timeoutTicks = 80)
    public static void vanillaFireballCarvesScorchedImpact(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        for (int dx = 0; dx <= 4; dx++) {
            for (int dy = 1; dy <= 3; dy++) {
                for (int dz = 0; dz <= 4; dz++) {
                    helper.setBlock(dx, dy, dz, Blocks.AIR);
                }
            }
        }
        BlockPos wallPos = helper.absolutePos(new BlockPos(2, 2, 3));
        helper.setBlock(2, 2, 3, Blocks.BRICKS);

        SmallFireball fb = new SmallFireball(EntityType.SMALL_FIREBALL, level);
        fb.setPos(wallPos.getX() + 0.5, wallPos.getY() + 0.5, wallPos.getZ() - 1.2);
        fb.setDeltaMovement(0.0, 0.0, 0.5);
        level.addFreshEntity(fb);

        helper.succeedWhen(() -> helper.assertTrue(
            TerrainVoxelDamage.hasDamage(level, wallPos),
            "原版烈焰弹命中砖块后应产生微体素灼烧弹坑"
        ));
    }

    @GameTest(template = TEMPLATE, batch = "voxelBreachExposedShell", timeoutTicks = 40)
    public static void exposedShellCarverHandlesPreClearedCustomExplosion(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        for (int dx = 0; dx <= 4; dx++) {
            for (int dy = 1; dy <= 3; dy++) {
                for (int dz = 0; dz <= 4; dz++) {
                    helper.setBlock(dx, dy, dz, Blocks.BRICKS);
                }
            }
        }
        helper.setBlock(2, 2, 2, Blocks.AIR);
        BlockPos center = helper.absolutePos(new BlockPos(2, 2, 2));

        int carved = ExplosionRimCarver.carveExposedShellAround(
            level, new Vec3(center.getX() + 0.5, center.getY() + 0.5, center.getZ() + 0.5), 1.8f, 1.0f
        );
        helper.assertTrue(carved > 0, "暴露坑壁雕刻器应对相邻空气腔体的砖块执行微体素雕刻");
        int damagedSurvivors = 0;
        for (int dx = 0; dx <= 4; dx++) {
            for (int dy = 1; dy <= 3; dy++) {
                for (int dz = 0; dz <= 4; dz++) {
                    BlockPos p = helper.absolutePos(new BlockPos(dx, dy, dz));
                    if (!level.getBlockState(p).isAir() && TerrainVoxelDamage.hasDamage(level, p)) {
                        damagedSurvivors++;
                    }
                }
            }
        }
        helper.assertTrue(damagedSurvivors > 0, "暴露坑壁雕刻后应在存活砖块上留下微体素弹坑边缘，实际 damagedSurvivors=" + damagedSurvivors);
        helper.succeed();
    }

    @GameTest(template = TEMPLATE, batch = "voxelBreachBudget", timeoutTicks = 40)
    public static void budgetGuardEnforcesTickCapAndSameBlockCooldown(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BreachBudgetGuard.clear(level);

        long key = helper.absolutePos(new BlockPos(1, 2, 1)).asLong();
        helper.assertTrue(BreachBudgetGuard.tryAcquireLightHit(level, key, 2, 10), "首次命中应放行");
        helper.assertTrue(!BreachBudgetGuard.tryAcquireLightHit(level, key, 2, 10), "同 tick 同块二次命中应被节流");
        helper.assertTrue(BreachBudgetGuard.acquireBlockBudget(level, 20, 10) == 9, "同 tick 剩余配额应精确扣减为 9");
        helper.assertTrue(BreachBudgetGuard.acquireBlockBudget(level, 5, 10) == 0, "配额耗尽后同 tick 应返回 0");
        BreachBudgetGuard.clear(level);
        helper.succeed();
    }

    @GameTest(template = TEMPLATE, batch = "voxelBreachMaterials", timeoutTicks = 40)
    public static void dataDrivenMaterialRulesLoadAndModulateHeat(GameTestHelper helper) {
        float iceHeat = BreachMaterialHelper.adjustHeatForMaterial(Blocks.ICE.defaultBlockState(), 0.8f);
        float iceScorch = BreachMaterialHelper.adjustScorchForMaterial(Blocks.ICE.defaultBlockState(), 0.8f);
        float stoneHeat = BreachMaterialHelper.adjustHeatForMaterial(Blocks.STONE.defaultBlockState(), 0.8f);
        float ironHeat = BreachMaterialHelper.adjustHeatForMaterial(Blocks.IRON_BLOCK.defaultBlockState(), 0.6f);

        VoxelSurfaceStyle dirtStyle = BreachMaterialHelper.resolveSurfaceStyle(Blocks.DIRT.defaultBlockState(), VoxelSurfaceStyle.BLOCKY);
        VoxelSurfaceStyle planksStyle = BreachMaterialHelper.resolveSurfaceStyle(Blocks.OAK_PLANKS.defaultBlockState(), VoxelSurfaceStyle.BLOCKY);
        VoxelSurfaceStyle ironStyle = BreachMaterialHelper.resolveSurfaceStyle(Blocks.IRON_BLOCK.defaultBlockState(), VoxelSurfaceStyle.BLOCKY);
        VoxelSurfaceStyle stoneStyle = BreachMaterialHelper.resolveSurfaceStyle(Blocks.STONE_BRICKS.defaultBlockState(), VoxelSurfaceStyle.BLOCKY);

        helper.assertTrue(iceHeat == 0f && iceScorch == 0f, "内置 cold_materials.json 应将冰块的红热与焦黑系数压至 0");
        helper.assertTrue(Math.abs(stoneHeat - 0.8f) < 1e-4f, "未配置覆写的石头应保持原始红热 0.8，实际=" + stoneHeat);
        helper.assertTrue(ironHeat > 0.7f, "内置 metals.json 应抬高铁块的红热系数，实际=" + ironHeat);
        helper.assertTrue(dirtStyle == VoxelSurfaceStyle.CHIPPED, "内置 soft_and_wood.json 应将泥土表面风格设为 CHIPPED");
        helper.assertTrue(planksStyle == VoxelSurfaceStyle.CHIPPED, "内置 soft_and_wood.json 应将木板表面风格设为 CHIPPED");
        helper.assertTrue(ironStyle == VoxelSurfaceStyle.STANDARD, "内置 metals.json 应将铁块表面风格设为 STANDARD");
        helper.assertTrue(stoneStyle == VoxelSurfaceStyle.BLOCKY, "未覆写的石砖应回退默认 BLOCKY");
        helper.succeed();
    }
}
