package io.github.sweetzonzi.voxel_breach.core;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.NotNull;

/**
 * 基于方块硬度（{@code destroySpeed}）与数据驱动标签（{@link BreachTags#FRAGILE}、{@link BreachTags#REINFORCED}）
 * 计算微体素弹孔尺寸、穿透深度与热/焦黑视觉响应系数。
 */
public final class BreachMaterialHelper {

    private BreachMaterialHelper() {
    }

    /**
     * 按方块硬度与标签计算弹孔半径缩放系数（范围约 {@code [0.45, 1.45]}）。
     *
     * @param level 方块所在世界
     * @param pos   方块坐标
     * @param state 方块状态
     * @return 半径倍率
     */
    public static float radiusMultiplier(@NotNull BlockGetter level, @NotNull BlockPos pos, @NotNull BlockState state) {
        float hardness = state.getDestroySpeed(level, pos);
        return radiusMultiplierForHardness(hardness, state.is(BreachTags.FRAGILE), state.is(BreachTags.REINFORCED));
    }

    /**
     * 纯数值计算弹孔半径倍率（供纯 JVM 单元测试直接验证）。
     *
     * @param hardness   方块 {@code destroySpeed}（{@code < 0} 表示不可破坏）
     * @param fragile    是否命中 {@link BreachTags#FRAGILE}
     * @param reinforced 是否命中 {@link BreachTags#REINFORCED}
     * @return 半径倍率（不可破坏时返回 {@code 0f}）
     */
    public static float radiusMultiplierForHardness(float hardness, boolean fragile, boolean reinforced) {
        if (hardness < 0f) return 0f;
        float base;
        if (hardness <= 0.6f) {
            base = 1.25f;
        } else if (hardness <= 2.5f) {
            base = 1.00f;
        } else if (hardness <= 6.0f) {
            base = 0.84f;
        } else if (hardness <= 20.0f) {
            base = 0.68f;
        } else {
            base = 0.52f;
        }
        if (fragile) base *= 1.18f;
        if (reinforced) base *= 0.78f;
        return Math.max(0.45f, Math.min(1.45f, base));
    }

    /**
     * 计算穿孔穿透深度缩放系数（硬质方块显著压缩钻深，软质方块允许更深穿孔）。
     *
     * @param level 方块所在世界
     * @param pos   方块坐标
     * @param state 方块状态
     * @return 穿透深度倍率，范围 {@code [0.30, 1.50]}
     */
    public static float depthMultiplier(@NotNull BlockGetter level, @NotNull BlockPos pos, @NotNull BlockState state) {
        float hardness = state.getDestroySpeed(level, pos);
        return depthMultiplierForHardness(hardness, state.is(BreachTags.FRAGILE), state.is(BreachTags.REINFORCED));
    }

    /**
     * 纯数值计算穿透深度倍率。
     *
     * @param hardness   方块 {@code destroySpeed}
     * @param fragile    是否脆弱材质
     * @param reinforced 是否强化/金属材质
     * @return 深度倍率
     */
    public static float depthMultiplierForHardness(float hardness, boolean fragile, boolean reinforced) {
        if (hardness < 0f) return 0f;
        float base;
        if (hardness <= 0.6f) {
            base = 1.35f;
        } else if (hardness <= 2.5f) {
            base = 1.00f;
        } else if (hardness <= 6.0f) {
            base = 0.76f;
        } else if (hardness <= 20.0f) {
            base = 0.52f;
        } else {
            base = 0.34f;
        }
        if (fragile) base *= 1.15f;
        if (reinforced) base *= 0.72f;
        return Math.max(0.30f, Math.min(1.50f, base));
    }

    /**
     * 计算金属/强化材质在高速撞击下的附加红热系数（金属受高速穿甲弹撞击更易出现熔融火星光晕）。
     *
     * @param state      目标方块状态
     * @param baseHeat   弹种基础热强度（{@code [0, 1]}）
     * @return 调整后的热强度（{@code [0, 1]}）
     */
    public static float adjustHeatForMaterial(@NotNull BlockState state, float baseHeat) {
        if (baseHeat <= 0.01f) return 0f;
        if (state.is(BreachTags.FRAGILE)) return baseHeat * 0.35f;
        if (state.is(BreachTags.REINFORCED)) return Math.min(1.0f, baseHeat * 1.25f);
        return baseHeat;
    }
}
