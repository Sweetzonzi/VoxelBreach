package io.github.sweetzonzi.voxel_breach.gametest;

import io.github.sweetzonzi.voxel_breach.VoxelBreach;
import io.github.sweetzonzi.voxel_breach.core.BreachBudgetGuard;
import io.github.sweetzonzi.voxel_breach.core.BreachMaterialHelper;
import io.github.sweetzonzi.voxel_breach.core.ExplosionRimCarver;
import io.github.sweetzonzi.voxel_breach.core.ProjectilePenetrationHandler;
import io.github.sweetzonzi.voxel_carve.api.TerrainVoxelDamage;
import io.github.sweetzonzi.voxel_carve.api.VoxelSurfaceStyle;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.projectile.Arrow;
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
 * 4. 单 tick 预算上限护栏生效；
 * 5. 数据包材质规则（cold_materials.json / soft_and_wood.json / metals.json）在服务端自动加载并调制方块热反应、表面风格与穿透深度；
 * 6. 投射物单发/多发穿透、紧贴双层墙与黑曜石阻挡判定正确。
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
    public static void budgetGuardEnforcesTickCap(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BreachBudgetGuard.clear(level);

        helper.assertTrue(BreachBudgetGuard.acquireBlockBudget(level, 1, 10) == 1, "首次配额申请应放行");
        helper.assertTrue(BreachBudgetGuard.acquireBlockBudget(level, 1, 10) == 1, "同 tick 连续命中不受单块冷却拦截");
        helper.assertTrue(BreachBudgetGuard.acquireBlockBudget(level, 20, 10) == 8, "同 tick 剩余配额应精确扣减为 8");
        helper.assertTrue(BreachBudgetGuard.acquireBlockBudget(level, 5, 10) == 0, "配额耗尽后同 tick 应返回 0");
        BreachBudgetGuard.clear(level);
        helper.succeed();
    }

    @GameTest(template = TEMPLATE, batch = "voxelBreachMaterials", timeoutTicks = 40)
    public static void dataDrivenMaterialRulesLoadAndModulateHeat(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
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

        float planksDepth = BreachMaterialHelper.depthMultiplier(level, BlockPos.ZERO, Blocks.OAK_PLANKS.defaultBlockState());
        float dirtDepth = BreachMaterialHelper.depthMultiplier(level, BlockPos.ZERO, Blocks.DIRT.defaultBlockState());
        float ironDepth = BreachMaterialHelper.depthMultiplier(level, BlockPos.ZERO, Blocks.IRON_BLOCK.defaultBlockState());
        helper.assertTrue(planksDepth > 1.7f, "内置 soft_and_wood.json 应抬高橡木板穿深倍率，实际=" + planksDepth);
        helper.assertTrue(dirtDepth > 2.0f, "内置 soft_and_wood.json 应抬高泥土穿深倍率，实际=" + dirtDepth);
        helper.assertTrue(ironDepth < 0.75f, "内置 metals.json 应压低铁块穿深倍率，实际=" + ironDepth);
        helper.succeed();
    }

    @GameTest(template = TEMPLATE, batch = "voxelBreachPenetration", timeoutTicks = 40)
    public static void projectilePenetrationHandlesWoodBrickMultiShotTwoWallAndObsidian(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        for (int dx = 0; dx <= 4; dx++) {
            for (int dy = 1; dy <= 3; dy++) {
                for (int dz = 0; dz <= 4; dz++) {
                    helper.setBlock(dx, dy, dz, Blocks.AIR);
                }
            }
        }

        // 1. 步枪（9伤）单发穿透 1m 橡木板，伤害保留率衰减且重定位至板后空气
        BlockPos woodPos = helper.absolutePos(new BlockPos(0, 2, 2));
        helper.setBlock(0, 2, 2, Blocks.OAK_PLANKS);
        Arrow rifleWood = new Arrow(EntityType.ARROW, level);
        Vec3 woodHit = new Vec3(woodPos.getX() + 0.5, woodPos.getY() + 0.5, woodPos.getZ());
        var woodOut = ProjectilePenetrationHandler.evaluateAndCarve(
            level, rifleWood, woodPos, level.getBlockState(woodPos), woodHit,
            new Vec3(0, 0, 8.0), Direction.NORTH, 9.0f, false, false, true, true
        );
        helper.assertTrue(woodOut.penetrated(), "步枪(9伤)应能单发穿透 1m 橡木板");
        helper.assertTrue(woodOut.exitPoint() != null && woodOut.exitPoint().z > woodPos.getZ() + 1.0,
            "木板后为空气时出口点应落在方块背面以外");
        helper.assertTrue(woodOut.totalDamageRetention() > 0.20f && woodOut.totalDamageRetention() < 0.85f,
            "穿透木板后应保留部分伤害，实际=" + woodOut.totalDamageRetention());
        helper.assertTrue(Math.abs(ProjectilePenetrationHandler.getDamageRetention(rifleWood) - woodOut.totalDamageRetention()) < 1e-5f,
            "getDamageRetention 应与返回的总伤害保留率一致");
        helper.assertTrue(TerrainVoxelDamage.hasDamage(level, woodPos), "穿墙木板应留下微体素贯穿弹孔");

        // 2. 步枪（9伤）打 1m 砖墙：第一发停在墙内雕盲孔，第二发沿同弹道利用已有空洞直接击穿，第三发无损穿过通孔
        BlockPos brickPos = helper.absolutePos(new BlockPos(1, 2, 2));
        helper.setBlock(1, 2, 2, Blocks.BRICKS);
        Vec3 brickHit = new Vec3(brickPos.getX() + 0.5, brickPos.getY() + 0.5, brickPos.getZ());
        Arrow rifleBrick1 = new Arrow(EntityType.ARROW, level);
        var brickOut1 = ProjectilePenetrationHandler.evaluateAndCarve(
            level, rifleBrick1, brickPos, level.getBlockState(brickPos), brickHit,
            new Vec3(0, 0, 8.0), Direction.NORTH, 9.0f, false, false, true, true
        );
        helper.assertTrue(!brickOut1.penetrated(), "步枪(9伤)首发射击 1m 实心砖墙应卡停");
        helper.assertTrue(TerrainVoxelDamage.hasDamage(level, brickPos), "未击穿砖墙仍应雕刻前端盲孔");

        Arrow rifleBrick2 = new Arrow(EntityType.ARROW, level);
        double[] measuredAfter1 = new double[1];
        TerrainVoxelDamage.walkSolidSlices(
            level, brickHit.add(0, 0, 1e-4), brickHit.add(0, 0, 1.0 - 1e-4), 0f,
            s -> { measuredAfter1[0] += s.thickness(); return true; }
        );
        var brickOut2 = ProjectilePenetrationHandler.evaluateAndCarve(
            level, rifleBrick2, brickPos, level.getBlockState(brickPos), brickHit,
            new Vec3(0, 0, 8.0), Direction.NORTH, 9.0f, false, false, true, true
        );
        helper.assertTrue(brickOut2.penetrated(),
            "步枪(9伤)第二发命中同点应跳过首发盲孔并成功击穿砖墙"
                + " (remainingRatio=" + TerrainVoxelDamage.getRemainingSolidRatio(level, brickPos)
                + ", solidAfter1=" + measuredAfter1[0]
                + ", resPerM=" + ProjectilePenetrationHandler.computeResistancePerMeter(level, brickPos, level.getBlockState(brickPos))
                + ")");

        Arrow rifleBrick3 = new Arrow(EntityType.ARROW, level);
        var brickOut3 = ProjectilePenetrationHandler.evaluateAndCarve(
            level, rifleBrick3, brickPos, level.getBlockState(brickPos), brickHit,
            new Vec3(0, 0, 8.0), Direction.NORTH, 9.0f, false, false, true, true
        );
        helper.assertTrue(brickOut3.penetrated() && brickOut3.totalDamageRetention() > 0.999f,
            "第三发穿过既有贯穿通孔应无损耗直接通过，实际 retention=" + brickOut3.totalDamageRetention());

        // 3. 反器材重狙（75伤）连穿两层紧贴橡木板：首层重定位点须严格停在第二层正面之前，次层再穿出至空气
        BlockPos wallA = helper.absolutePos(new BlockPos(2, 2, 2));
        BlockPos wallB = helper.absolutePos(new BlockPos(2, 2, 3));
        helper.setBlock(2, 2, 2, Blocks.OAK_PLANKS);
        helper.setBlock(2, 2, 3, Blocks.OAK_PLANKS);
        Arrow heavyBullet = new Arrow(EntityType.ARROW, level);
        var twoWall1 = ProjectilePenetrationHandler.evaluateAndCarve(
            level, heavyBullet, wallA, level.getBlockState(wallA),
            new Vec3(wallA.getX() + 0.5, wallA.getY() + 0.5, wallA.getZ()),
            new Vec3(0, 0, 12.0), Direction.NORTH, 75.0f, false, false, true, true
        );
        helper.assertTrue(twoWall1.penetrated() && twoWall1.exitPoint() != null, "重狙应击穿首层木板");
        helper.assertTrue(twoWall1.exitPoint().z > wallA.getZ() + 0.95 && twoWall1.exitPoint().z < wallB.getZ(),
            "紧贴二层墙时首层出口点应停在 Wall B 正面之前，实际 z=" + twoWall1.exitPoint().z + " wallB.z=" + wallB.getZ());

        var twoWall2 = ProjectilePenetrationHandler.evaluateAndCarve(
            level, heavyBullet, wallB, level.getBlockState(wallB),
            new Vec3(wallB.getX() + 0.5, wallB.getY() + 0.5, wallB.getZ()),
            twoWall1.newVelocity(), Direction.NORTH, 75.0f, false, false, true, true
        );
        helper.assertTrue(twoWall2.penetrated() && twoWall2.exitPoint() != null && twoWall2.exitPoint().z > wallB.getZ() + 1.0,
            "重狙应继续击穿紧贴的第二层木板并穿出至空气");
        helper.assertTrue(twoWall2.totalDamageRetention() < twoWall1.totalDamageRetention(),
            "连穿两层墙后累计伤害保留率应进一步衰减");

        // 4. 反器材重狙（75伤）命中 1m 黑曜石应被可靠阻挡
        BlockPos obsPos = helper.absolutePos(new BlockPos(3, 2, 2));
        helper.setBlock(3, 2, 2, Blocks.OBSIDIAN);
        Arrow heavyObs = new Arrow(EntityType.ARROW, level);
        var obsOut = ProjectilePenetrationHandler.evaluateAndCarve(
            level, heavyObs, obsPos, level.getBlockState(obsPos),
            new Vec3(obsPos.getX() + 0.5, obsPos.getY() + 0.5, obsPos.getZ()),
            new Vec3(0, 0, 12.0), Direction.NORTH, 75.0f, false, false, true, true
        );
        helper.assertTrue(!obsOut.penetrated(), "反器材重狙(75伤)单发不应穿透 1m 黑曜石");

        helper.succeed();
    }
}
