package io.github.sweetzonzi.voxel_breach;

import io.github.sweetzonzi.voxel_breach.core.BreachMaterialHelper;
import io.github.sweetzonzi.voxel_breach.core.ExplosionRimCarver;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * VoxelBreach 纯逻辑单元测试（材质倍率、不可破坏保护与爆炸外缘半径计算）。
 */
class VoxelBreachCoreTest {

    @Test
    void hardnessAndTagsScaleRadiusAndDepthMonotonically() {
        float glassR = BreachMaterialHelper.radiusMultiplierForHardness(0.3f, true, false);
        float stoneR = BreachMaterialHelper.radiusMultiplierForHardness(1.5f, false, false);
        float ironR = BreachMaterialHelper.radiusMultiplierForHardness(5.0f, false, true);
        float obsidianR = BreachMaterialHelper.radiusMultiplierForHardness(50.0f, false, true);
        float bedrockR = BreachMaterialHelper.radiusMultiplierForHardness(-1.0f, false, false);

        assertTrue(glassR > stoneR && stoneR > ironR && ironR >= obsidianR);
        assertEquals(0f, bedrockR, 1e-6f);

        float glassD = BreachMaterialHelper.depthMultiplierForHardness(0.3f, true, false);
        float stoneD = BreachMaterialHelper.depthMultiplierForHardness(1.5f, false, false);
        float obsidianD = BreachMaterialHelper.depthMultiplierForHardness(50.0f, false, true);
        assertTrue(glassD > stoneD && stoneD > obsidianD && obsidianD > 0f);
        assertEquals(0f, BreachMaterialHelper.depthMultiplierForHardness(-1.0f, false, false), 1e-6f);
    }

    @Test
    void explosionRimRadiusProducesReasonablePositiveCutDepth() {
        float rSmall = ExplosionRimCarver.computeRimBlockRadius(2.0, 2.0f, 1.0f, 1.0f);
        float rLarge = ExplosionRimCarver.computeRimBlockRadius(4.5, 4.5f, 1.0f, 1.0f);
        float rHard = ExplosionRimCarver.computeRimBlockRadius(4.5, 4.5f, 0.55f, 1.0f);

        assertTrue(rSmall > 1.5f && rSmall < 2.5f);
        assertTrue(rLarge > 4.0f && rLarge < 5.2f);
        assertTrue(rHard < rLarge, "更硬的方块外缘切入半径应小于普通方块");
    }
}
