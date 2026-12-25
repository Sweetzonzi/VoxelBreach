package io.github.sweetzonzi.voxel_breach;

import com.google.gson.JsonParser;
import io.github.sweetzonzi.voxel_breach.compat.SbwBreachCompat;
import io.github.sweetzonzi.voxel_breach.core.BreachDamageCurve;
import io.github.sweetzonzi.voxel_breach.core.BreachMaterialHelper;
import io.github.sweetzonzi.voxel_breach.core.BreachMaterialRegistry;
import io.github.sweetzonzi.voxel_breach.core.ExplosionRimCarver;
import io.github.sweetzonzi.voxel_breach.core.ProjectilePenetrationHandler;
import io.github.sweetzonzi.voxel_carve.api.VoxelSurfaceStyle;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * VoxelBreach 纯逻辑单元测试（连续材质基线、数据驱动 JSON 解析与字段继承、统一伤害曲线、爆炸外缘半径）。
 */
class VoxelBreachCoreTest {

    @Test
    void continuousMaterialCurveScalesSmoothlyAndAnchorsAtStone() {
        float glassR = BreachMaterialHelper.baseRadiusMultiplier(0.3f, 0.3f);
        float planksR = BreachMaterialHelper.baseRadiusMultiplier(2.0f, 3.0f);
        float stoneR = BreachMaterialHelper.baseRadiusMultiplier(1.5f, 6.0f);
        float ironR = BreachMaterialHelper.baseRadiusMultiplier(5.0f, 6.0f);
        float obsidianR = BreachMaterialHelper.baseRadiusMultiplier(50.0f, 1200.0f);

        assertEquals(1.0f, stoneR, 1e-4f, "石头基线半径倍率应锚定在 1.0");
        assertTrue(glassR > planksR && planksR > stoneR && stoneR > ironR && ironR > obsidianR);
        assertEquals(0f, BreachMaterialHelper.baseRadiusMultiplier(-1.0f, 3600000f), 1e-6f);

        float glassD = BreachMaterialHelper.baseDepthMultiplier(0.3f, 0.3f);
        float stoneD = BreachMaterialHelper.baseDepthMultiplier(1.5f, 6.0f);
        float ironD = BreachMaterialHelper.baseDepthMultiplier(5.0f, 6.0f);
        float obsidianD = BreachMaterialHelper.baseDepthMultiplier(50.0f, 1200.0f);
        assertEquals(1.0f, stoneD, 1e-4f, "石头基线深度倍率应锚定在 1.0");
        assertTrue(glassD > stoneD && stoneD > ironD && ironD > obsidianD && obsidianD > 0f);
        assertEquals(0f, BreachMaterialHelper.baseDepthMultiplier(-1.0f, 3600000f), 1e-6f);
    }

    @Test
    void materialRuleParsingAndExactOverridesTagPerField() {
        var tagJson = JsonParser.parseString("""
            {
              "blocks": ["#minecraft:ice", "#minecraft:snow"],
              "radius_multiplier": 1.15,
              "heat_multiplier": 0.0,
              "surface_style": "chipped"
            }
            """).getAsJsonObject();
        var exactJson = JsonParser.parseString("""
            {
              "blocks": ["minecraft:blue_ice"],
              "radius_multiplier": 0.75
            }
            """).getAsJsonObject();
        var styleOnlyJson = JsonParser.parseString("""
            {
              "blocks": ["minecraft:packed_ice"],
              "surface_style": "standard"
            }
            """).getAsJsonObject();

        var tagRule = BreachMaterialRegistry.parseRule(ResourceLocation.fromNamespaceAndPath("test", "cold"), tagJson);
        var exactRule = BreachMaterialRegistry.parseRule(ResourceLocation.fromNamespaceAndPath("test", "blue_ice"), exactJson);
        var styleOnlyRule = BreachMaterialRegistry.parseRule(ResourceLocation.fromNamespaceAndPath("test", "packed_ice"), styleOnlyJson);
        assertNotNull(tagRule);
        assertNotNull(exactRule);
        assertNotNull(styleOnlyRule);
        assertEquals(2, tagRule.targets().size());
        assertTrue(Float.isNaN(tagRule.values().depthMultiplier()));

        var resolved = BreachMaterialRegistry.resolveValues(List.of(tagRule.values()), List.of(exactRule.values()));
        assertEquals(0.75f, resolved.radiusMultiplier(), 1e-5f);
        assertEquals(1.0f, resolved.depthMultiplier(), 1e-5f);
        assertEquals(0.0f, resolved.heatMultiplier(), 1e-5f);
        assertEquals(VoxelSurfaceStyle.CHIPPED, resolved.surfaceStyle());

        var overriddenStyle = BreachMaterialRegistry.resolveValues(List.of(tagRule.values()), List.of(styleOnlyRule.values()));
        assertEquals(1.15f, overriddenStyle.radiusMultiplier(), 1e-5f);
        assertEquals(VoxelSurfaceStyle.STANDARD, overriddenStyle.surfaceStyle());
    }

    @Test
    void unifiedDamageCurveCoversPistolToTankWithSoftCap() {
        var pistol = BreachDamageCurve.evaluate(5.0f, 1.0f, false, false);
        var rifle = BreachDamageCurve.evaluate(12.0f, 1.0f, false, false);
        var sniper = BreachDamageCurve.evaluate(45.0f, 1.0f, true, false);
        var tank = BreachDamageCurve.evaluate(200.0f, 1.0f, true, false);
        var highRpg = BreachDamageCurve.evaluate(600.0f, 1.0f, true, false);
        var mega = BreachDamageCurve.evaluate(50000.0f, 1.0f, true, false);
        var incendiary = BreachDamageCurve.evaluate(8.0f, 1.0f, false, true);

        assertTrue(pistol.entryRadius() < rifle.entryRadius());
        assertTrue(rifle.entryRadius() < sniper.entryRadius());
        assertTrue(sniper.entryRadius() < tank.entryRadius());
        assertTrue(tank.entryRadius() < highRpg.entryRadius(), "对数曲线在数百伤区间仍应保持平滑区分度");
        assertTrue(pistol.depth() < rifle.depth() && rifle.depth() < sniper.depth() && sniper.depth() < tank.depth());
        assertEquals(0f, pistol.heat(), 1e-6f, "手枪不应触发红热发光");
        assertTrue(sniper.heat() > 0f && tank.heat() > sniper.heat());
        assertTrue(mega.entryRadius() <= 0.2151f && mega.depth() <= 2.601f, "极端高伤枪包应受软上限保护");
        assertTrue(incendiary.heat() >= 0.85f && incendiary.scorch() >= 0.72f, "燃烧弹应显著抬高焦黑与红热");

        // 10 倍数值膨胀 RPG 整合包：50 伤手枪经 0.1 归一化后与原版 5 伤手枪完全一致
        float rpgPistolEff = BreachDamageCurve.normalizeDamage(50.0f, 0.1f);
        var rpgPistol = BreachDamageCurve.evaluate(rpgPistolEff, 1.0f, false, false);
        assertEquals(pistol.entryRadius(), rpgPistol.entryRadius(), 1e-6f);
        assertEquals(pistol.depth(), rpgPistol.depth(), 1e-6f);
        assertEquals(0f, rpgPistol.heat(), 1e-6f);
    }

    @Test
    void skinPeelingScoopDeepensWithExposedFacesAndRespectsMaterial() {
        var wall1 = ExplosionRimCarver.computeSkinScoop(1, 1.0f, 1.0f);
        var corner2 = ExplosionRimCarver.computeSkinScoop(2, 1.0f, 1.0f);
        var tooth3 = ExplosionRimCarver.computeSkinScoop(3, 1.0f, 1.0f);
        var hardWall = ExplosionRimCarver.computeSkinScoop(1, 0.45f, 1.0f);

        assertTrue(wall1.centerOffset() > corner2.centerOffset() && corner2.centerOffset() > tooth3.centerOffset());
        assertTrue(wall1.radius() < corner2.radius() && corner2.radius() < tooth3.radius(), "暴露面越多的凸起棱角应削切越深");
        assertTrue(hardWall.radius() < wall1.radius(), "更硬材质的表皮削切应更浅");
        // 单暴露面壁块削切球不应穿透到方块背面（保留厚实外壳贴合后排实心块）
        assertTrue(wall1.radius() - wall1.centerOffset() < 0.45f, "单暴露面壁块切深应小于半格以保留后壁壳层");
    }

    @Test
    void unitCubeExitDistanceMatchesAxialDiagonalAndPartialBlocks() {
        BlockPos pos = new BlockPos(10, 64, 5);
        assertEquals(1.0, ProjectilePenetrationHandler.computeUnitCubeExitDistance(
            pos, new Vec3(10.0, 64.5, 5.5), new Vec3(1, 0, 0)), 1e-6);
        assertEquals(0.625, ProjectilePenetrationHandler.computeUnitCubeExitDistance(
            pos, new Vec3(10.375, 64.5, 5.5), new Vec3(1, 0, 0)), 1e-6);
        assertEquals(Math.sqrt(2.0), ProjectilePenetrationHandler.computeUnitCubeExitDistance(
            pos, new Vec3(10.0, 64.5, 5.0), new Vec3(1, 0, 1).normalize()), 1e-6);
        assertEquals(1.0, ProjectilePenetrationHandler.computeUnitCubeExitDistance(
            pos, new Vec3(10.5, 64.5, 6.0), new Vec3(0, 0, -1)), 1e-6);
    }

    @Test
    void penetrationRetentionCurvesAreMonotonicAndBounded() {
        assertEquals(ProjectilePenetrationHandler.MIN_DAMAGE_RETENTION,
            ProjectilePenetrationHandler.computeDamageRetention(0f), 1e-6f);
        assertEquals(1.0f, ProjectilePenetrationHandler.computeDamageRetention(1f), 1e-6f);
        assertTrue(ProjectilePenetrationHandler.computeDamageRetention(0.25f)
            < ProjectilePenetrationHandler.computeDamageRetention(0.60f));
        assertTrue(ProjectilePenetrationHandler.computeDamageRetention(0.60f)
            < ProjectilePenetrationHandler.computeDamageRetention(0.90f));

        assertEquals(ProjectilePenetrationHandler.MIN_SPEED_RETENTION,
            ProjectilePenetrationHandler.computeSpeedRetention(0f), 1e-6f);
        assertEquals(1.0f, ProjectilePenetrationHandler.computeSpeedRetention(1f), 1e-6f);
        assertTrue(ProjectilePenetrationHandler.computeSpeedRetention(0.25f)
            < ProjectilePenetrationHandler.computeSpeedRetention(0.75f));

        float capPistol = ProjectilePenetrationHandler.computeInitialCapacity(
            BreachDamageCurve.evaluate(6f, 1f, false, false).depth());
        float capRifle = ProjectilePenetrationHandler.computeInitialCapacity(
            BreachDamageCurve.evaluate(9f, 1f, false, false).depth());
        float capSniper = ProjectilePenetrationHandler.computeInitialCapacity(
            BreachDamageCurve.evaluate(40f, 1f, false, false).depth());
        float capHeavy = ProjectilePenetrationHandler.computeInitialCapacity(
            BreachDamageCurve.evaluate(75f, 1f, false, false).depth());
        assertTrue(capPistol < capRifle && capRifle < capSniper && capSniper < capHeavy);
        assertEquals(capRifle * 2.0f,
            ProjectilePenetrationHandler.computeInitialCapacity(
                BreachDamageCurve.evaluate(9f, 1f, false, false).depth(), 2.0f),
            1e-5f, "初始穿透容量应按 penetrationScale 线性缩放");
    }

    @Test
    void sbwExposedFieldRadiusSeparatesAutocannonApHeTankApAndTankHe() {
        // 25mm/30mm 机炮 AP（R=2, D=8 -> coreReach=0.84, baseForce=0.102）：不产生爆炸弹坑
        assertEquals(0f, ExplosionRimCarver.computeExposedFieldRadius(0.84f, 0.102f, 0.5f, 1.0f), 1e-6f);

        // 25mm/30mm 机炮 HE（R=5, D=18 -> coreReach=2.10, baseForce=0.576）：泥土紧凑小坑(~1.1m)，石头浅擦痕(<0.8m)，铁块 0
        float acHeDirt = ExplosionRimCarver.computeExposedFieldRadius(2.10f, 0.576f, 0.5f, 1.0f);
        float acHeStone = ExplosionRimCarver.computeExposedFieldRadius(2.10f, 0.576f, 1.5f, 1.0f);
        float acHeIron = ExplosionRimCarver.computeExposedFieldRadius(2.10f, 0.576f, 15.0f, 1.0f);
        assertTrue(acHeDirt > 0.9f && acHeDirt < 1.5f, "30mm HE 泥土坑半径应紧凑，实际=" + acHeDirt);
        assertTrue(acHeStone > 0.3f && acHeStone < 0.8f, "30mm HE 石头仅浅表微坑，实际=" + acHeStone);
        assertEquals(0f, acHeIron, 1e-6f, "30mm HE 不应炸伤铁块");

        // 坦克 AP 停弹（R=4, D=80, AP 0.6x -> coreReach=1.01, baseForce=1.23）vs 坦克 HE（R=10, D=120 -> coreReach=4.20, baseForce=7.68）
        float tankApDirt = ExplosionRimCarver.computeExposedFieldRadius(1.01f, 1.23f, 0.5f, 1.0f);
        float tankHeDirt = ExplosionRimCarver.computeExposedFieldRadius(4.20f, 7.68f, 0.5f, 1.0f);
        float tankHeObsidian = ExplosionRimCarver.computeExposedFieldRadius(4.20f, 7.68f, 50.0f, 1.0f);
        assertTrue(tankApDirt > 1.0f && tankApDirt < 1.8f, "坦克 AP 停弹坑应紧凑，实际=" + tankApDirt);
        assertTrue(tankHeDirt > 4.0f && tankHeDirt > tankApDirt * 2.5f, "坦克 HE 应显著大于坦克 AP");
        assertEquals(0f, tankHeObsidian, 1e-6f, "坦克 HE 不应误伤黑曜石");

        // 机炮 AP vs HE 判别
        assertTrue(SbwBreachCompat.isAutocannonAp(65f, 8f, 2f), "BMP-2/LAV-25 30mm AP 应识别为机炮 AP");
        assertTrue(SbwBreachCompat.isAutocannonAp(35f, 10f, 4f), "A-10A 30mm 应识别为机炮 AP");
        assertFalse(SbwBreachCompat.isAutocannonAp(15f, 18f, 5f), "30mm HE 不应误判为机炮 AP");
    }

    public record JavaRecordParams(String label) {
    }

    public static final class KotlinJvmRecordStyleParams {
        public final String label;

        public KotlinJvmRecordStyleParams(String label) {
            this.label = label;
        }
    }

    public static final class ProjInfoGetterItemId {
        public String getItemId() {
            return "ray";
        }

        public String getId() {
            return "fallback";
        }
    }

    public static final class ProjInfoFieldItemId {
        public final String itemId = "ray";

        public String getId() {
            return "fallback";
        }
    }

    public static final class ProjInfoGetterIdOnly {
        public String getId() {
            return "ray";
        }
    }

    public static final class ProjInfoFieldTypeOnly {
        public final String type = "ray";
    }

    @Test
    void sbwReflectionHelpersSupportJavaRecordAndKotlinStyleBindings() throws Throwable {
        MethodHandles.Lookup lookup = MethodHandles.publicLookup();

        MethodHandle javaHandle = SbwBreachCompat.tryFindMemberGetter(lookup, JavaRecordParams.class, "label", String.class);
        MethodHandle kotlinHandle = SbwBreachCompat.tryFindMemberGetter(lookup, KotlinJvmRecordStyleParams.class, "label", String.class);
        assertNotNull(javaHandle);
        assertNotNull(kotlinHandle);
        assertEquals("java", (String) javaHandle.invoke(new JavaRecordParams("java")));
        assertEquals("kotlin", (String) kotlinHandle.invoke(new KotlinJvmRecordStyleParams("kotlin")));
        assertNull(SbwBreachCompat.tryFindMemberGetter(lookup, KotlinJvmRecordStyleParams.class, "missing", String.class));

        assertEquals("ray", (String) SbwBreachCompat.resolveProjectileInfoIdHandle(lookup, ProjInfoGetterItemId.class)
            .invoke(new ProjInfoGetterItemId()));
        assertEquals("ray", (String) SbwBreachCompat.resolveProjectileInfoIdHandle(lookup, ProjInfoFieldItemId.class)
            .invoke(new ProjInfoFieldItemId()));
        assertEquals("ray", (String) SbwBreachCompat.resolveProjectileInfoIdHandle(lookup, ProjInfoGetterIdOnly.class)
            .invoke(new ProjInfoGetterIdOnly()));
        assertEquals("ray", (String) SbwBreachCompat.resolveProjectileInfoIdHandle(lookup, ProjInfoFieldTypeOnly.class)
            .invoke(new ProjInfoFieldTypeOnly()));

        assertNull(SbwBreachCompat.firstNonNull(null, null));
        assertSame(kotlinHandle, SbwBreachCompat.firstNonNull(null, kotlinHandle, javaHandle));
    }
}
