package io.github.sweetzonzi.voxel_breach.core;

import io.github.sweetzonzi.voxel_breach.config.VoxelBreachServerConfig;
import io.github.sweetzonzi.voxel_carve.api.TerrainVoxelDamage;
import io.github.sweetzonzi.voxel_carve.api.VoxelCarveProfile;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 爆炸弹坑外缘微体素雕刻器（兼容原版 {@code toBlow} 爆炸与已提前清坑的自定义爆炸）。
 * <p>
 * 仅对炸坑外围一圈<b>原本存活的实心方块</b>执行 {@link TerrainVoxelDamage#carveSpherePerBlock}，
 * 不改变原版或第三方爆炸的整块摧毁集合与掉落物，同时生成参差不齐的微体素坑壁、两级焦黑烟熏与红热冷却。
 */
public final class ExplosionRimCarver {

    private static final Direction[] DIRECTIONS = Direction.values();

    private ExplosionRimCarver() {
    }

    /**
     * 路径 1：基于尚未清空的 {@code explosion.getToBlow()} 列表，仅收集紧贴炸坑边界的存活外邻接方块并雕刻。
     * <p>
     * 复杂度 O(|坑壁表面积|)，天然继承原版/第三方爆炸的射线掩体阴影与方块抗爆分布。
     *
     * @param level     服务端世界
     * @param origin    爆心世界坐标
     * @param toBlow    即将被爆炸整块破坏的方块坐标列表
     * @param scaleMult 半径缩放倍率（来自配置）
     * @return 实际提交雕刻的方块数量
     */
    public static int carveFromToBlow(
        @NotNull ServerLevel level,
        @NotNull Vec3 origin,
        @NotNull List<BlockPos> toBlow,
        float scaleMult
    ) {
        if (toBlow.isEmpty() || !TerrainVoxelDamage.isEnabled()) return 0;

        LongOpenHashSet blownSet = new LongOpenHashSet(toBlow.size() * 2);
        double maxBlownDistSqr = 0.0;
        for (BlockPos pos : toBlow) {
            blownSet.add(pos.asLong());
            double dx = pos.getX() + 0.5 - origin.x;
            double dy = pos.getY() + 0.5 - origin.y;
            double dz = pos.getZ() + 0.5 - origin.z;
            double d2 = dx * dx + dy * dy + dz * dz;
            if (d2 > maxBlownDistSqr) maxBlownDistSqr = d2;
        }
        float effectiveRadius = Math.max(1.25f, (float) Math.sqrt(maxBlownDistSqr) + 0.45f);

        LongOpenHashSet visitedNeighbors = new LongOpenHashSet(toBlow.size() * 2);
        List<BlockPos> candidates = new ArrayList<>(Math.min(toBlow.size() * 2, 256));
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();

        for (BlockPos blown : toBlow) {
            int bx = blown.getX();
            int by = blown.getY();
            int bz = blown.getZ();
            for (Direction dir : DIRECTIONS) {
                int nx = bx + dir.getStepX();
                int ny = by + dir.getStepY();
                int nz = bz + dir.getStepZ();
                long key = BlockPos.asLong(nx, ny, nz);
                if (blownSet.contains(key) || !visitedNeighbors.add(key)) continue;
                cursor.set(nx, ny, nz);
                BlockState state = level.getBlockState(cursor);
                if (!TerrainVoxelDamage.isBlockCarvable(level, cursor, state)) continue;
                candidates.add(cursor.immutable());
            }
        }
        return carveCandidateShell(level, origin, candidates, effectiveRadius, scaleMult);
    }

    /**
     * 路径 2：针对在 {@code ExplosionEvent.Detonate} 之前已完成清坑并清空 {@code toBlow} 的自定义爆炸
     * （如 SuperbWarfare {@code 0.8.9.2+} 的 {@code CustomExplosion}），沿已炸出的空气-实心坑壁壳层雕刻。
     *
     * @param level         服务端世界
     * @param origin        爆心世界坐标
     * @param blastRadius   爆炸标称半径（格）
     * @param scaleMult     半径缩放倍率
     * @return 实际提交雕刻的方块数量
     */
    public static int carveExposedShellAround(
        @NotNull ServerLevel level,
        @NotNull Vec3 origin,
        float blastRadius,
        float scaleMult
    ) {
        if (blastRadius < 0.75f || !TerrainVoxelDamage.isEnabled()) return 0;

        float scanRadius = Math.min(14.0f, Math.max(1.5f, blastRadius * 1.15f));
        float minDist = Math.max(0.0f, blastRadius * 0.25f);
        double minDistSqr = minDist * minDist;
        double maxDistSqr = (scanRadius + 0.75) * (scanRadius + 0.75);

        int minX = (int) Math.floor(origin.x - scanRadius);
        int maxX = (int) Math.ceil(origin.x + scanRadius);
        int minY = Math.max(level.getMinBuildHeight(), (int) Math.floor(origin.y - scanRadius));
        int maxY = Math.min(level.getMaxBuildHeight() - 1, (int) Math.ceil(origin.y + scanRadius));
        int minZ = (int) Math.floor(origin.z - scanRadius);
        int maxZ = (int) Math.ceil(origin.z + scanRadius);

        List<BlockPos> candidates = new ArrayList<>(128);
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        BlockPos.MutableBlockPos neighbor = new BlockPos.MutableBlockPos();

        for (int x = minX; x <= maxX; x++) {
            double dx = x + 0.5 - origin.x;
            double dx2 = dx * dx;
            if (dx2 > maxDistSqr) continue;
            for (int z = minZ; z <= maxZ; z++) {
                double dz = z + 0.5 - origin.z;
                double d2xz = dx2 + dz * dz;
                if (d2xz > maxDistSqr) continue;
                for (int y = minY; y <= maxY; y++) {
                    double dy = y + 0.5 - origin.y;
                    double d2 = d2xz + dy * dy;
                    if (d2 < minDistSqr || d2 > maxDistSqr) continue;
                    cursor.set(x, y, z);
                    BlockState state = level.getBlockState(cursor);
                    if (!TerrainVoxelDamage.isBlockCarvable(level, cursor, state)) continue;
                    // 仅选择至少有一面朝向已炸空空气腔体的坑壁方块
                    if (!hasAdjacentAir(level, x, y, z, neighbor)) continue;
                    candidates.add(cursor.immutable());
                }
            }
        }
        return carveCandidateShell(level, origin, candidates, scanRadius, scaleMult);
    }

    /**
     * 计算单块爆炸外缘雕刻半径：紧贴坑壁内沿切入 0.14~0.42 格，按方块硬度与缩放倍率调制，
     * 避免把外围整块切穿成薄片。
     *
     * @param centerDist   方块中心到爆心的距离（格）
     * @param craterRadius 爆炸有效半径（格）
     * @param matMult      方块材质半径倍率
     * @param scaleMult    配置缩放倍率
     * @return 该方块的球形雕刻半径（米）
     */
    public static float computeRimBlockRadius(double centerDist, float craterRadius, float matMult, float scaleMult) {
        float excess = Math.max(0.14f, Math.min(0.42f, (0.18f + 0.042f * Math.min(craterRadius, 5.0f)) * matMult * scaleMult));
        return (float) centerDist + excess - 0.50f;
    }

    private static int carveCandidateShell(
        ServerLevel level,
        Vec3 origin,
        List<BlockPos> candidates,
        float craterRadius,
        float scaleMult
    ) {
        if (candidates.isEmpty()) return 0;

        // 优先保留离爆心最近的坑壁方块，超出单 tick 预算时优雅截断
        int maxAllowed = BreachBudgetGuard.acquireBlockBudget(level, candidates.size());
        if (maxAllowed <= 0) return 0;
        if (candidates.size() > maxAllowed) {
            candidates.sort(Comparator.comparingDouble(p -> p.distToCenterSqr(origin.x, origin.y, origin.z)));
            candidates = candidates.subList(0, maxAllowed);
        }

        Map<BlockPos, Float> perBlockRadii = new HashMap<>(candidates.size() * 2);
        for (BlockPos pos : candidates) {
            BlockState state = level.getBlockState(pos);
            float matMult = BreachMaterialHelper.radiusMultiplier(level, pos, state);
            if (matMult <= 0f) continue;
            double dist = Math.sqrt(pos.distToCenterSqr(origin.x, origin.y, origin.z));
            float r = computeRimBlockRadius(dist, craterRadius, matMult, scaleMult);
            if (r > 0.10f) {
                perBlockRadii.put(pos, r);
            }
        }
        if (perBlockRadii.isEmpty()) return 0;

        int seed = hashOriginSeed(origin, level.getGameTime());
        float scorch = Math.min(0.92f, 0.52f + 0.06f * Math.min(craterRadius, 6.0f));
        float heat = Math.min(0.76f, 0.36f + 0.055f * Math.min(craterRadius, 6.0f));
        VoxelCarveProfile profile = VoxelCarveProfile.rough(0.48f, seed)
            .withScorch(scorch)
            .withHeat(heat);
        TerrainVoxelDamage.carveSpherePerBlock(level, origin, perBlockRadii, profile);
        return perBlockRadii.size();
    }

    private static boolean hasAdjacentAir(ServerLevel level, int x, int y, int z, BlockPos.MutableBlockPos cursor) {
        for (Direction dir : DIRECTIONS) {
            cursor.set(x + dir.getStepX(), y + dir.getStepY(), z + dir.getStepZ());
            if (level.getBlockState(cursor).isAir()) {
                return true;
            }
        }
        return false;
    }

    private static int hashOriginSeed(Vec3 origin, long gameTime) {
        long h = Double.doubleToLongBits(origin.x) * 31L
            + Double.doubleToLongBits(origin.y) * 131L
            + Double.doubleToLongBits(origin.z) * 19937L
            + gameTime;
        return (int) (h ^ (h >>> 32));
    }
}
