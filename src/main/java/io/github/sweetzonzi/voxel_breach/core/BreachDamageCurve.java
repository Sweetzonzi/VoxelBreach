package io.github.sweetzonzi.voxel_breach.core;

import org.jetbrains.annotations.NotNull;

/**
 * 统一的投射物伤害 → 微体素雕刻参数连续曲线。
 * <p>
 * 面向所有基于原版 20 HP 伤害量纲的枪械/载具模组（TaCZ、SuperbWarfare 等），
 * 用一条带软上限的平滑曲线覆盖从手枪/霰弹单粒、突击步枪、反器材步枪/机炮到坦克主炮的完整尺度，
 * 避免按模组各自硬编码分段阶梯。
 */
public final class BreachDamageCurve {

    private BreachDamageCurve() {
    }

    /**
     * 依据投射物单发伤害与特性计算微体素穿透雕刻参数。
     *
     * @param damage      命中点伤害值（Minecraft HP 尺度，{@code <= 0} 时按 {@code 1.0} 兜底）
     * @param radiusScale 全局投射物雕刻半径倍率
     * @param penetrating 是否具备穿甲/穿透特性（加长钻入深度）
     * @param fiery       是否具备燃烧/龙息/曳光灼烧特性（抬高焦黑与红热）
     * @return 计算出的穿透雕刻参数
     */
    @NotNull
    public static ProjectileParams evaluate(float damage, float radiusScale, boolean penetrating, boolean fiery) {
        float d = Math.max(1.0f, damage);
        float scale = Math.max(0.1f, radiusScale);

        // 平滑幂函数孔径：手枪(~5)≈0.05m，步枪(~10)≈0.062m，重狙/20mm(~45)≈0.103m，坦克主炮(~200)≈0.183m
        float entryRadius = (float) Math.max(0.038, Math.min(0.210, 0.018 + 0.016 * Math.pow(d, 0.44))) * scale;
        float coneFactor = 1.08f + 0.42f * Math.min(1.0f, d / 120.0f);
        float exitRadius = Math.max(entryRadius, Math.min(0.340f * scale, entryRadius * coneFactor));

        // 钻入深度：手枪≈0.34m，步枪≈0.49m，重狙≈0.95m，坦克穿甲弹≈1.92m
        float depth = (float) Math.max(0.25, Math.min(2.40, 0.08 + 0.13 * Math.sqrt(d)));
        if (penetrating) {
            depth = Math.min(2.60f, depth * 1.25f);
        }

        float roughness = 0.28f + 0.14f * Math.min(1.0f, d / 100.0f);
        float scorch = clamp01((d - 6.0f) / 85.0f) * 0.80f;
        float heat = clamp01((d - 18.0f) / 110.0f) * 0.92f;
        if (fiery) {
            scorch = Math.max(scorch, 0.72f);
            heat = Math.max(heat, 0.85f);
        }

        return new ProjectileParams(entryRadius, exitRadius, depth, roughness, scorch, heat);
    }

    private static float clamp01(float v) {
        return Math.max(0f, Math.min(1.0f, v));
    }

    /**
     * 投射物微体素雕刻参数快照。
     *
     * @param entryRadius 入口半径（米）
     * @param exitRadius  出口半径（米）
     * @param depth       沿入射方向钻入深度（米）
     * @param roughness   边缘毛刺强度
     * @param scorch      焦黑强度
     * @param heat        红热强度
     */
    public record ProjectileParams(
        float entryRadius,
        float exitRadius,
        float depth,
        float roughness,
        float scorch,
        float heat
    ) {
    }
}
