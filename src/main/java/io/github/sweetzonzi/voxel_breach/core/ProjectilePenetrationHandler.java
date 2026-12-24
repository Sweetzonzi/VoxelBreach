package io.github.sweetzonzi.voxel_breach.core;

import io.github.sweetzonzi.voxel_breach.config.VoxelBreachServerConfig;
import io.github.sweetzonzi.voxel_carve.api.TerrainVoxelDamage;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.WeakHashMap;

/**
 * 投射物单发穿墙续飞与伤害/速度衰减统一评估器（仅限服务端主线程调用）。
 * <p>
 * 核心机制：
 * <ol>
 *     <li>通过解析射线-单位立方体边界求交得到本方块内的出口点，并调用
 *         {@link TerrainVoxelDamage#walkSolidSlices} 沿该线段精确采样<b>当前剩余实心微体素厚度</b>
 *         （自动兼容栅栏/半砖/活板门等非完整方块，以及前几发子弹已钻出的部分盲孔或通孔）；</li>
 *     <li>结合 {@link BreachMaterialHelper#depthMultiplier}（连续硬度/防爆基线 + 数据包规则）与材质弹道修正，
 *         计算穿过该方块所需的等效石头阻力开销，并从该弹体在 {@link #PEN_STATES} 中的剩余穿透容量扣除；</li>
 *     <li>若余量仍满足穿出阈值且未超最大连续穿透方块数，则精确雕刻本方块内的贯穿孔洞（不越界预雕后排方块），
 *         并返回穿出坐标、衰减后速度与伤害保留率，供调用方（TaCZ / SuperbWarfare）取消方块命中事件并重定位弹体继续飞行；</li>
 *     <li>若无法穿透，则按剩余物理钻深在本方块内雕刻盲孔并允许弹体按原版逻辑停止或引爆。</li>
 * </ol>
 */
public final class ProjectilePenetrationHandler {

    // ==================== 内部标定常量 ====================

    /** 将 {@link BreachDamageCurve} 基准钻深换算为初始等效穿透容量（石头等效米数）的基线系数。 */
    public static final float PENETRATION_DEPTH_SCALE = 1.20f;
    /** 穿出方块后至少需保留的等效穿透余量（低于此值视为卡停在方块内）。 */
    public static final float MIN_RESIDUAL_CAPACITY = 0.04f;
    /** 穿墙后伤害累计保留率下限。 */
    public static final float MIN_DAMAGE_RETENTION = 0.15f;
    /** 穿墙后速度累计保留率下限。 */
    public static final float MIN_SPEED_RETENTION = 0.45f;

    /** 服务端主线程独占：按投射物实体弱引用追踪剩余穿透容量与累计衰减状态（弹体销毁后自动 GC）。 */
    private static final WeakHashMap<Entity, PenState> PEN_STATES = new WeakHashMap<>();

    private ProjectilePenetrationHandler() {
    }

    /**
     * 查询指定弹体当前的累计伤害保留率（供 TaCZ {@code EntityHurtByGunEvent.Pre} 缩放实体伤害）。
     * <p>
     * <b>线程安全：</b>仅限服务端主线程调用。
     *
     * @param bullet 弹体实体（可为 {@code null}）
     * @return 累计伤害保留率，范围 {@code [MIN_DAMAGE_RETENTION, 1.0]}；未穿墙弹体返回 {@code 1.0f}
     */
    public static float getDamageRetention(@Nullable Entity bullet) {
        if (bullet == null) return 1.0f;
        PenState st = PEN_STATES.get(bullet);
        return st != null ? st.damageRetention : 1.0f;
    }

    /**
     * 评估一次投射物命中方块后的穿透判定，并按判定结果执行精确微体素雕刻。
     * <p>
     * <b>线程安全：</b>仅限服务端主线程调用。
     *
     * @param level              服务端世界
     * @param bullet             投射物实体（用于追踪跨方块穿透余量）
     * @param pos                命中方块坐标
     * @param state              命中方块状态
     * @param hitLoc             命中点世界坐标
     * @param velocity           命中瞬间的弹体速度向量
     * @param hitFace            命中方块面
     * @param effectiveDamage    经 {@link BreachDamageCurve#normalizeDamage} 归一化后的等效伤害
     * @param penetrating        弹体是否自带穿甲/穿透特性
     * @param fiery              弹体是否自带燃烧/灼烧特性
     * @param allowThroughFlight 调用方是否允许取消命中事件并继续飞行（如 SBW 爆炸弹/炮弹须传 {@code false}）
     * @param canCarve           本 tick 是否通过 {@link BreachBudgetGuard} 预算与冷却校验（{@code false} 时跳过重复雕刻但仍允许穿透判定）
     * @return 穿透判定结果
     */
    @NotNull
    public static Outcome evaluateAndCarve(
        @NotNull ServerLevel level,
        @NotNull Entity bullet,
        @NotNull BlockPos pos,
        @NotNull BlockState state,
        @NotNull Vec3 hitLoc,
        @NotNull Vec3 velocity,
        @NotNull Direction hitFace,
        float effectiveDamage,
        boolean penetrating,
        boolean fiery,
        boolean allowThroughFlight,
        boolean canCarve
    ) {
        if (!TerrainVoxelDamage.isEnabled() || !TerrainVoxelDamage.isBlockCarvable(level, pos, state)) {
            return Outcome.STOPPED;
        }

        float carveScale = VoxelBreachServerConfig.projectileCarveScale();
        double velLenSq = velocity.lengthSqr();
        boolean hasDirection = velLenSq > 1e-6;

        // 不可续飞路径（穿透关闭、调用方禁止续飞或静止弹体）：保持原有单次雕刻语义
        if (!allowThroughFlight || !VoxelBreachServerConfig.isPenetrationEnabled() || !hasDirection) {
            if (canCarve) {
                BreachDamageCurve.ProjectileParams params = BreachDamageCurve.evaluate(
                    effectiveDamage, carveScale, penetrating, fiery
                );
                BreachCarveHelper.carveProjectilePenetration(
                    level, pos, state, hitLoc, velocity, hitFace,
                    params.entryRadius(), params.exitRadius(), params.depth(),
                    params.roughness(), params.scorch(), params.heat()
                );
            }
            return Outcome.STOPPED;
        }

        Vec3 dir = velocity.normalize();
        double slabDistance = computeUnitCubeExitDistance(pos, hitLoc, dir);
        if (slabDistance <= 1e-4) {
            if (canCarve) {
                BreachDamageCurve.ProjectileParams params = BreachDamageCurve.evaluate(
                    effectiveDamage, carveScale, penetrating, fiery
                );
                BreachCarveHelper.carveProjectilePenetration(
                    level, pos, state, hitLoc, velocity, hitFace,
                    params.entryRadius(), params.exitRadius(), params.depth(),
                    params.roughness(), params.scorch(), params.heat()
                );
            }
            return Outcome.STOPPED;
        }

        int maxPierced = VoxelBreachServerConfig.maxPiercedBlocks();
        int maxPassThroughs = Math.max(2, maxPierced * 2);
        Vec3 blockExitPoint = hitLoc.add(dir.scale(slabDistance));
        PenState penState = PEN_STATES.get(bullet);
        if (penState == null) {
            BreachDamageCurve.ProjectileParams initialParams = BreachDamageCurve.evaluate(
                effectiveDamage, carveScale, penetrating, fiery
            );
            float initialCap = computeInitialCapacity(initialParams.depth(), VoxelBreachServerConfig.penetrationScale());
            penState = new PenState(effectiveDamage, initialCap, maxPassThroughs);
        }

        long posKey = pos.asLong();

        // 防同方块重复命中护栏：若本弹已记录穿过该方块坐标，直接推离至块外且不再扣减穿透余量
        if (penState.hasPierced(posKey)) {
            if (penState.totalPassThroughs >= maxPassThroughs) {
                return Outcome.STOPPED;
            }
            penState.totalPassThroughs++;
            Vec3 exitPoint = computeRelocationExitPoint(level, blockExitPoint, dir, slabDistance);
            return new Outcome(true, exitPoint, velocity, 1.0f, penState.damageRetention);
        }

        float resistancePerMeter = computeResistancePerMeter(level, pos, state);
        if (!Float.isFinite(resistancePerMeter) || resistancePerMeter <= 0f) {
            return Outcome.STOPPED;
        }

        // 用 VoxelCarve 的 16^3 精确微体素切片测量该方块沿弹道的剩余实心厚度
        double solidMeters = measureRemainingSolidMeters(level, pos, hitLoc, blockExitPoint, dir, slabDistance);
        boolean passingExistingHole = solidMeters <= 1e-4 && TerrainVoxelDamage.hasDamage(level, pos);
        if (solidMeters <= 1e-4 && !passingExistingHole) {
            // 擦边掠过未受损非满块边缘时按最小单层微体素计费
            solidMeters = Math.min(0.0625, slabDistance);
        }

        // 雕刻半径/热效按弹体初始等效伤害 × 累计伤害保留率自然收缩（TaCZ 与 SBW 表现一致）
        float carveDamage = Math.max(0.5f, penState.initialEffectiveDamage * penState.damageRetention);
        BreachDamageCurve.ProjectileParams carveParams = BreachDamageCurve.evaluate(
            carveDamage, carveScale, penetrating, fiery
        );

        // 场景 A：穿过已有微体素通孔，无阻力消耗，免重雕直接续飞
        if (passingExistingHole) {
            if (penState.totalPassThroughs >= maxPassThroughs) {
                return Outcome.STOPPED;
            }
            penState.totalPassThroughs++;
            penState.recordPierced(posKey);
            PEN_STATES.put(bullet, penState);
            Vec3 exitPoint = computeRelocationExitPoint(level, blockExitPoint, dir, slabDistance);
            return new Outcome(true, exitPoint, velocity, 1.0f, penState.damageRetention);
        }

        float cost = (float) (solidMeters * resistancePerMeter);
        float residual = penState.remainingCapacity - cost;
        boolean canPenetrate = residual >= MIN_RESIDUAL_CAPACITY
            && penState.piercedSolidBlocks < maxPierced
            && penState.totalPassThroughs < maxPassThroughs;

        if (!canPenetrate) {
            // 无法穿透：按当前剩余物理钻深雕刻盲孔，且不捅穿背面表皮（便于下一发沿同弹道补穿）
            if (canCarve) {
                double maxPhysicalDepth = penState.remainingCapacity / resistancePerMeter;
                double blindCap = solidMeters > 0.125
                    ? Math.max(0.08, slabDistance - 0.08)
                    : Math.max(0.05, slabDistance - 0.03);
                double blindDepth = Math.max(0.06, Math.min(maxPhysicalDepth, blindCap));
                Vec3 segStart = hitLoc.subtract(dir.scale(0.03));
                Vec3 segEnd = hitLoc.add(dir.scale(blindDepth));
                BreachCarveHelper.carveProjectileSegment(
                    level, pos, state, hitLoc, segStart, segEnd,
                    carveParams.entryRadius(), carveParams.exitRadius(),
                    carveParams.roughness(), carveParams.scorch(), carveParams.heat()
                );
            }
            return Outcome.STOPPED;
        }

        // 场景 B：成功击穿！精确雕刻本方块内贯穿孔（终点早于出口面 0.004m，既清完第 15 层微体素又不提前伤到后排方块）
        if (canCarve) {
            Vec3 segStart = hitLoc.subtract(dir.scale(0.03));
            double carvedLen = Math.max(0.02, slabDistance - 0.004);
            Vec3 segEnd = hitLoc.add(dir.scale(carvedLen));
            BreachCarveHelper.carveProjectileSegment(
                level, pos, state, hitLoc, segStart, segEnd,
                carveParams.entryRadius(), carveParams.exitRadius(),
                carveParams.roughness(), carveParams.scorch(), carveParams.heat()
            );
        }

        float capacityRatio = clamp01(residual / penState.initialCapacity);
        float newDamageRetention = computeDamageRetention(capacityRatio);
        float newSpeedRetention = computeSpeedRetention(capacityRatio);
        float stepDamageRetention = penState.damageRetention > 1e-5f
            ? Math.min(1.0f, newDamageRetention / penState.damageRetention)
            : 1.0f;
        float stepSpeedRetention = penState.speedRetention > 1e-5f
            ? Math.min(1.0f, newSpeedRetention / penState.speedRetention)
            : 1.0f;

        penState.remainingCapacity = residual;
        penState.damageRetention = newDamageRetention;
        penState.speedRetention = newSpeedRetention;
        penState.piercedSolidBlocks++;
        penState.totalPassThroughs++;
        penState.recordPierced(posKey);
        PEN_STATES.put(bullet, penState);

        Vec3 newVelocity = velocity.scale(stepSpeedRetention);
        Vec3 exitPoint = computeRelocationExitPoint(level, blockExitPoint, dir, slabDistance);
        return new Outcome(true, exitPoint, newVelocity, stepDamageRetention, newDamageRetention);
    }

    /**
     * 解析计算射线从 {@code origin} 沿单位方向 {@code dir} 离开方块 {@code pos} 单位立方体边界的距离（米）。
     *
     * @param pos    方块坐标
     * @param origin 射线起点（通常为命中点）
     * @param dir    已归一化射线方向
     * @return 离开 {@code [pos, pos+1]^3} 的正向距离（米）；异常时返回 {@code 0.0}
     */
    public static double computeUnitCubeExitDistance(@NotNull BlockPos pos, @NotNull Vec3 origin, @NotNull Vec3 dir) {
        double tExit = Double.POSITIVE_INFINITY;
        double minX = pos.getX();
        double maxX = minX + 1.0;
        double minY = pos.getY();
        double maxY = minY + 1.0;
        double minZ = pos.getZ();
        double maxZ = minZ + 1.0;

        if (dir.x > 1e-9) {
            tExit = Math.min(tExit, (maxX - origin.x) / dir.x);
        } else if (dir.x < -1e-9) {
            tExit = Math.min(tExit, (minX - origin.x) / dir.x);
        }
        if (dir.y > 1e-9) {
            tExit = Math.min(tExit, (maxY - origin.y) / dir.y);
        } else if (dir.y < -1e-9) {
            tExit = Math.min(tExit, (minY - origin.y) / dir.y);
        }
        if (dir.z > 1e-9) {
            tExit = Math.min(tExit, (maxZ - origin.z) / dir.z);
        } else if (dir.z < -1e-9) {
            tExit = Math.min(tExit, (minZ - origin.z) / dir.z);
        }
        if (!Double.isFinite(tExit) || tExit < 0.0) {
            return 0.0;
        }
        return Math.min(tExit, 1.75);
    }

    /**
     * 将 {@link BreachDamageCurve.ProjectileParams#depth()} 换算为初始等效穿透容量（石头等效米数）。
     *
     * @param curveDepth 伤害曲线给出的基准钻深（米）
     * @return 默认倍率（{@code 1.0}）下的初始等效穿透容量
     */
    public static float computeInitialCapacity(float curveDepth) {
        return computeInitialCapacity(curveDepth, 1.0f);
    }

    /**
     * 将 {@link BreachDamageCurve.ProjectileParams#depth()} 按穿透能力全局倍率换算为初始等效穿透容量。
     *
     * @param curveDepth       伤害曲线给出的基准钻深（米）
     * @param penetrationScale 全局穿透倍率（{@code penetration.penetrationScale}）
     * @return 初始等效穿透容量
     */
    public static float computeInitialCapacity(float curveDepth, float penetrationScale) {
        float scale = Math.max(0.1f, penetrationScale);
        return Math.max(0.05f, curveDepth * PENETRATION_DEPTH_SCALE * scale);
    }

    /**
     * 根据剩余穿透容量占比计算累计伤害保留率（纯数值，供单测校验单调性）。
     *
     * @param remainingCapacityRatio 剩余容量 / 初始容量，范围 {@code [0, 1]}
     * @return 累计伤害保留率，范围 {@code [MIN_DAMAGE_RETENTION, 1.0]}
     */
    public static float computeDamageRetention(float remainingCapacityRatio) {
        float f = clamp01(remainingCapacityRatio);
        float raw = MIN_DAMAGE_RETENTION + (1.0f - MIN_DAMAGE_RETENTION) * (float) Math.pow(f, 0.70);
        return Math.max(MIN_DAMAGE_RETENTION, Math.min(1.0f, raw));
    }

    /**
     * 根据剩余穿透容量占比计算累计速度保留率（纯数值，供单测校验单调性）。
     *
     * @param remainingCapacityRatio 剩余容量 / 初始容量，范围 {@code [0, 1]}
     * @return 累计速度保留率，范围 {@code [MIN_SPEED_RETENTION, 1.0]}
     */
    public static float computeSpeedRetention(float remainingCapacityRatio) {
        float f = clamp01(remainingCapacityRatio);
        float raw = MIN_SPEED_RETENTION + (1.0f - MIN_SPEED_RETENTION) * (float) Math.pow(f, 0.50);
        return Math.max(MIN_SPEED_RETENTION, Math.min(1.0f, raw));
    }

    /**
     * 计算指定方块每米厚度的等效弹道阻力（以原版石头 {@code 1.0/m} 为基准，完全由连续物理曲线与数据包 {@code depth_multiplier} 驱动）。
     *
     * @param level 服务端世界
     * @param pos   方块坐标
     * @param state 方块状态
     * @return 每米等效石头阻力；不可破坏时返回 {@code Float.POSITIVE_INFINITY}
     */
    public static float computeResistancePerMeter(
        @NotNull ServerLevel level,
        @NotNull BlockPos pos,
        @NotNull BlockState state
    ) {
        float depthMult = BreachMaterialHelper.depthMultiplier(level, pos, state);
        if (depthMult <= 1e-4f) {
            return Float.POSITIVE_INFINITY;
        }
        return 1.0f / depthMult;
    }

    private static double measureRemainingSolidMeters(
        ServerLevel level,
        BlockPos pos,
        Vec3 hitLoc,
        Vec3 blockExitPoint,
        Vec3 dir,
        double slabDistance
    ) {
        double margin = Math.min(1e-4, slabDistance * 0.1);
        Vec3 start = hitLoc.add(dir.scale(margin));
        Vec3 end = blockExitPoint.subtract(dir.scale(margin));
        if (end.subtract(start).dot(dir) <= 1e-6) {
            return 0.0;
        }
        double[] total = new double[1];
        TerrainVoxelDamage.walkSolidSlices(level, start, end, 0.0f, slice -> {
            if (slice.entryCount() > 0 && slice.blockPos(0).equals(pos)) {
                total[0] += slice.thickness();
            }
            return true;
        });
        return Math.min(slabDistance, total[0]);
    }

    /**
     * 计算穿出后的弹体重定位点：
     * <ul>
     *     <li>若前方紧邻空气或无碰撞方块，推至出口面外 {@code +0.02m}（完全脱离本方块）；</li>
     *     <li>若前方紧贴第二层实心墙（Wall B），停在出口面内侧 {@code -0.015m}（仍位于本块新雕空腔内且严格在 Wall B 正面之前，
     *         确保下一 tick 射线从外部正常命中 Wall B）。</li>
     * </ul>
     */
    private static Vec3 computeRelocationExitPoint(
        ServerLevel level,
        Vec3 blockExitPoint,
        Vec3 dir,
        double slabDistance
    ) {
        Vec3 airCandidate = blockExitPoint.add(dir.scale(0.02));
        BlockPos nextPos = BlockPos.containing(airCandidate);
        BlockState nextState = level.getBlockState(nextPos);
        if (nextState.isAir() || nextState.getCollisionShape(level, nextPos).isEmpty()) {
            return airCandidate;
        }
        double pullBack = Math.min(0.015, Math.max(0.002, slabDistance * 0.25));
        return blockExitPoint.subtract(dir.scale(pullBack));
    }

    private static float clamp01(float v) {
        return Math.max(0.0f, Math.min(1.0f, v));
    }

    /**
     * 单次命中穿透评估结果。
     *
     * @param penetrated           是否成功击穿并应取消方块命中事件继续飞行
     * @param exitPoint            穿出后的弹体重定位世界坐标（仅 {@code penetrated=true} 有效）
     * @param newVelocity          衰减后的弹体速度向量（仅 {@code penetrated=true} 有效）
     * @param stepDamageRetention  本步相对上一步的增量伤害倍率（供直接修改实体伤害的模组连乘）
     * @param totalDamageRetention 相对初始发射伤害的累计伤害保留率（供事件层缩放原始基础伤害）
     */
    public record Outcome(
        boolean penetrated,
        @Nullable Vec3 exitPoint,
        @Nullable Vec3 newVelocity,
        float stepDamageRetention,
        float totalDamageRetention
    ) {
        /** 未穿透/停止结果单例。 */
        public static final Outcome STOPPED = new Outcome(false, null, null, 1.0f, 1.0f);
    }

    private static final class PenState {
        final float initialEffectiveDamage;
        final float initialCapacity;
        float remainingCapacity;
        float damageRetention = 1.0f;
        float speedRetention = 1.0f;
        int piercedSolidBlocks = 0;
        int totalPassThroughs = 0;
        final long[] piercedPosKeys;
        int piercedKeyCount = 0;

        PenState(float initialEffectiveDamage, float initialCapacity, int maxPassThroughs) {
            this.initialEffectiveDamage = initialEffectiveDamage;
            this.initialCapacity = initialCapacity;
            this.remainingCapacity = initialCapacity;
            this.piercedPosKeys = new long[Math.max(2, maxPassThroughs)];
        }

        boolean hasPierced(long posKey) {
            for (int i = 0; i < piercedKeyCount; i++) {
                if (piercedPosKeys[i] == posKey) return true;
            }
            return false;
        }

        void recordPierced(long posKey) {
            if (piercedKeyCount < piercedPosKeys.length) {
                piercedPosKeys[piercedKeyCount++] = posKey;
            }
        }
    }
}
