package io.github.sweetzonzi.voxel_breach.core;

import org.jetbrains.annotations.NotNull;

/**
 * 统一的投射物伤害 → 微体素雕刻参数对数连续曲线（{@code log1p(effectiveDamage)}）。
 * <p>
 * 在原版 20 HP 常规量纲下清晰拉开手枪、步枪、反器材步枪/机炮与坦克主炮的尺度；
 * 面对 RPG 或魔改整合包的数值膨胀，对数尾部提供天然缓冲，同时配合 {@link #normalizeDamage}
 * （对应配置 {@code general.projectileDamageScale}）即可一行对齐整包伤害倍率。
 */
public final class BreachDamageCurve {

    private BreachDamageCurve() {
    }

    /**
     * 将原始投射物伤害按全局伤害归一化系数缩放为等效原版 HP 伤害。
     *
     * @param rawDamage   投射物原始伤害
     * @param damageScale 全局伤害缩放系数（{@code general.projectileDamageScale}，默认 {@code 1.0}）
     * @return 归一化后的等效伤害（下限 {@code 0.5}）
     */
    public static float normalizeDamage(float rawDamage, float damageScale) {
        float scale = Math.max(0.001f, damageScale);
        return Math.max(0.5f, rawDamage * scale);
    }

    /**
     * 依据归一化后的投射物单发伤害与特性计算微体素穿透雕刻参数。
     *
     * @param effectiveDamage 经 {@link #normalizeDamage} 归一化后的等效伤害（原版 HP 尺度）
     * @param radiusScale     全局投射物雕刻半径倍率（{@code general.projectileCarveScale}）
     * @param penetrating     是否具备穿甲/穿透特性（加长钻入深度）
     * @param fiery           是否具备燃烧/龙息/曳光灼烧特性（抬高焦黑与红热）
     * @return 计算出的穿透雕刻参数
     */
    @NotNull
    public static ProjectileParams evaluate(float effectiveDamage, float radiusScale, boolean penetrating, boolean fiery) {
        double d = Math.max(0.5, effectiveDamage);
        double u = Math.log1p(d);
        float scale = Math.max(0.1f, radiusScale);

        // 对数平滑孔径：手枪(~5)≈0.047m，步枪(~10)≈0.067m，重狙/20mm(~45)≈0.113m，主炮(~200)≈0.160m，极端(~2000)≈0.215m
        float entryRadius = (float) Math.max(0.038, Math.min(0.215, 0.038 + 0.032 * Math.max(0.0, u - 1.5))) * scale;
        float coneFactor = 1.08f + 0.42f * clamp01((u - 1.8) / 3.8);
        float exitRadius = Math.max(entryRadius, Math.min(0.340f * scale, entryRadius * coneFactor));

        // 对数平滑钻深：手枪≈0.35m，步枪≈0.58m，重狙≈1.13m，主炮≈1.68m，极端上限 2.40m
        float depth = (float) Math.max(0.24, Math.min(2.40, 0.24 + 0.38 * Math.max(0.0, u - 1.5)));
        if (penetrating) {
            depth = Math.min(2.60f, depth * 1.25f);
        }

        float roughness = 0.28f + 0.14f * clamp01((u - 1.8) / 3.5);
        // u=1.95 约对应 damage=6（手枪以下冷弹孔）；u=2.95 约对应 damage=18（重狙/机炮以上起红热）
        float scorch = clamp01((u - 1.95) / 2.85) * 0.80f;
        float heat = clamp01((u - 2.95) / 2.45) * 0.92f;
        if (fiery) {
            scorch = Math.max(scorch, 0.72f);
            heat = Math.max(heat, 0.85f);
        }

        return new ProjectileParams(entryRadius, exitRadius, depth, roughness, scorch, heat);
    }

    private static float clamp01(double v) {
        return (float) Math.max(0.0, Math.min(1.0, v));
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
