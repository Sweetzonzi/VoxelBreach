package io.github.sweetzonzi.voxel_breach.core;

import io.github.sweetzonzi.voxel_carve.api.VoxelSurfaceStyle;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.NotNull;

/**
 * 基于原版方块物理属性（挖掘硬度 {@code destroySpeed} 与防爆等级 {@code explosionResistance}）的
 * 连续基线曲线，叠加 {@link BreachMaterialRegistry} 数据包规则倍率，计算微体素弹孔尺寸、钻深与红热响应。
 */
public final class BreachMaterialHelper {

    /** 石头基准韧性（{@code hardness=1.5, blastResistance=6.0}），该处基线倍率为 {@code 1.0}。 */
    private static final double STONE_TOUGHNESS_REF = 0.70 * Math.log1p(1.5) + 0.30 * Math.log1p(6.0);

    private BreachMaterialHelper() {
    }

    /**
     * 计算指定方块的综合弹孔半径倍率（连续硬度/防爆基线 × 数据包 {@code radius_multiplier}）。
     *
     * @param level 方块所在世界
     * @param pos   方块坐标
     * @param state 方块状态
     * @return 半径倍率（不可破坏或规则显式归零时返回 {@code 0f}）
     */
    public static float radiusMultiplier(@NotNull BlockGetter level, @NotNull BlockPos pos, @NotNull BlockState state) {
        float hardness = state.getDestroySpeed(level, pos);
        if (hardness < 0f) return 0f;
        float blast = state.getBlock().getExplosionResistance();
        BreachMaterialRegistry.MaterialModifier mod = BreachMaterialRegistry.resolve(state);
        return clampFinal(baseRadiusMultiplier(hardness, blast) * mod.radiusMultiplier(), 3.0f);
    }

    /**
     * 计算指定方块的综合穿孔深度倍率（连续硬度/防爆基线 × 数据包 {@code depth_multiplier}）。
     *
     * @param level 方块所在世界
     * @param pos   方块坐标
     * @param state 方块状态
     * @return 深度倍率（不可破坏或规则显式归零时返回 {@code 0f}）
     */
    public static float depthMultiplier(@NotNull BlockGetter level, @NotNull BlockPos pos, @NotNull BlockState state) {
        float hardness = state.getDestroySpeed(level, pos);
        if (hardness < 0f) return 0f;
        float blast = state.getBlock().getExplosionResistance();
        BreachMaterialRegistry.MaterialModifier mod = BreachMaterialRegistry.resolve(state);
        return clampFinal(baseDepthMultiplier(hardness, blast) * mod.depthMultiplier(), 3.0f);
    }

    /**
     * 按数据包 {@code heat_multiplier} 调制目标方块的红热发光强度。
     *
     * @param state    目标方块状态
     * @param baseHeat 弹种基础热强度（{@code [0, 1]}）
     * @return 调整后的热强度（{@code [0, 1]}）
     */
    public static float adjustHeatForMaterial(@NotNull BlockState state, float baseHeat) {
        if (baseHeat <= 0.01f) return 0f;
        float mult = BreachMaterialRegistry.resolve(state).heatMultiplier();
        return Math.max(0f, Math.min(1.0f, baseHeat * mult));
    }

    /**
     * 按数据包 {@code heat_multiplier} 调制目标方块的静态焦黑强度（冷材质如冰雪/树叶不焦黑）。
     *
     * @param state      目标方块状态
     * @param baseScorch 基础焦黑强度（{@code [0, 1]}）
     * @return 调整后的焦黑强度（{@code [0, 1]}）
     */
    public static float adjustScorchForMaterial(@NotNull BlockState state, float baseScorch) {
        if (baseScorch <= 0.01f) return 0f;
        float mult = Math.min(1.0f, BreachMaterialRegistry.resolve(state).heatMultiplier());
        if (mult <= 0.01f) return 0f;
        return Math.max(0f, Math.min(1.0f, baseScorch * mult));
    }

    /**
     * 解析目标方块的表面雕刻风格：数据包规则显式指定 {@code surface_style} 时优先采用，否则回退 {@code fallback}。
     *
     * @param state    目标方块状态
     * @param fallback 服务端全局默认风格
     * @return 生效的 {@link VoxelSurfaceStyle}
     */
    @NotNull
    public static VoxelSurfaceStyle resolveSurfaceStyle(
        @NotNull BlockState state,
        @NotNull VoxelSurfaceStyle fallback
    ) {
        VoxelSurfaceStyle override = BreachMaterialRegistry.resolve(state).surfaceStyle();
        return override != null ? override : fallback;
    }

    /**
     * 纯数值计算弹孔半径连续基线（供纯 JVM 单测直接校验）。
     * <p>
     * 以石头（{@code hardness=1.5, blastResistance=6.0}）为 {@code 1.0} 基准，
     * 随对数综合韧性平滑衰减至 {@code [0.42, 1.35]}。
     *
     * @param hardness        方块 {@code destroySpeed}（{@code < 0} 返回 {@code 0f}）
     * @param blastResistance 方块防爆等级
     * @return 基础半径倍率
     */
    public static float baseRadiusMultiplier(float hardness, float blastResistance) {
        if (hardness < 0f) return 0f;
        double toughness = computeToughness(hardness, blastResistance);
        double raw = Math.exp(-0.24 * (toughness - STONE_TOUGHNESS_REF));
        return (float) Math.max(0.42, Math.min(1.35, raw));
    }

    /**
     * 纯数值计算穿孔深度连续基线（供纯 JVM 单测直接校验）。
     * <p>
     * 以石头为 {@code 1.0} 基准，随对数综合韧性平滑衰减至 {@code [0.28, 1.45]}。
     *
     * @param hardness        方块 {@code destroySpeed}（{@code < 0} 返回 {@code 0f}）
     * @param blastResistance 方块防爆等级
     * @return 基础穿透深度倍率
     */
    public static float baseDepthMultiplier(float hardness, float blastResistance) {
        if (hardness < 0f) return 0f;
        double toughness = computeToughness(hardness, blastResistance);
        double raw = Math.exp(-0.34 * (toughness - STONE_TOUGHNESS_REF));
        return (float) Math.max(0.28, Math.min(1.45, raw));
    }

    private static double computeToughness(float hardness, float blastResistance) {
        double h = Math.max(0.0, hardness);
        double r = Math.max(0.0, blastResistance);
        return 0.70 * Math.log1p(h) + 0.30 * Math.log1p(r);
    }

    private static float clampFinal(float value, float max) {
        if (!Float.isFinite(value) || value <= 0f) return 0f;
        return Math.min(max, value);
    }
}
