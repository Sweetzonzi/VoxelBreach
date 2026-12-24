package io.github.sweetzonzi.voxel_breach.core;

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
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 爆炸弹坑外缘微体素雕刻器（兼容原版 {@code toBlow} 爆炸与已提前清坑的自定义爆炸）。
 * <p>
 * 整场爆炸采用<b>统一的连续球面半径 {@code unifiedCraterRadius}</b>（以爆心为球心，仅按方块材质做温和调制，
 * 绝不按各块自身距离重置半径），使炸坑外围所有存活方块共同拼出一个自然、连续的三维球形弹坑碗，
 * 避免产生一圈圈同心圆条纹。
 */
public final class ExplosionRimCarver {

    private static final Direction[] DIRECTIONS = Direction.values();

    /** 单个方块中心到其最远顶点的半对角线长度（√3 / 2 ≈ 0.866）。 */
    private static final double BLOCK_HALF_DIAG = 0.8660254;

    private ExplosionRimCarver() {
    }

    /**
     * 路径 1：基于尚未清空的 {@code explosion.getToBlow()} 列表，收集紧贴炸坑边界的存活外邻接方块，
     * 并用从 {@code toBlow} 分布推算出的单一连续球面半径雕刻统一弹坑碗。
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
        for (BlockPos pos : toBlow) {
            blownSet.add(pos.asLong());
        }

        // 2-hop 收集：第 1 层紧贴 toBlow（真实存活坑壁，天然继承原版掩体遮挡）
        LongOpenHashSet visitedNeighbors = new LongOpenHashSet(toBlow.size() * 4);
        List<BlockPos> hop1 = new ArrayList<>(Math.min(toBlow.size() * 2, 256));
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
                hop1.add(cursor.immutable());
            }
        }
        if (hop1.isEmpty()) return 0;

        // 直接按真实存活坑壁（hop1）的距离中位数推算统一球面半径，使球面严丝合缝压在坑壁上
        double[] rimDists = new double[hop1.size()];
        for (int i = 0; i < hop1.size(); i++) {
            rimDists[i] = Math.sqrt(hop1.get(i).distToCenterSqr(origin.x, origin.y, origin.z));
        }
        Arrays.sort(rimDists);
        double medianRim = rimDists[rimDists.length / 2];
        float unifiedRadius = Math.max(1.35f, (float) medianRim + 0.28f);

        // 第 2 层保证第 1 层若被切崩塌，紧贴其后的方块仍无缝承接同一连续球面
        List<BlockPos> candidates = new ArrayList<>(hop1.size() * 2);
        candidates.addAll(hop1);
        double maxHop2DistSqr = (unifiedRadius * 1.15 * Math.max(1.0, scaleMult) + BLOCK_HALF_DIAG + 0.25);
        maxHop2DistSqr *= maxHop2DistSqr;

        for (BlockPos p1 : hop1) {
            int bx = p1.getX();
            int by = p1.getY();
            int bz = p1.getZ();
            for (Direction dir : DIRECTIONS) {
                int nx = bx + dir.getStepX();
                int ny = by + dir.getStepY();
                int nz = bz + dir.getStepZ();
                long key = BlockPos.asLong(nx, ny, nz);
                if (blownSet.contains(key) || !visitedNeighbors.add(key)) continue;
                double dx = nx + 0.5 - origin.x;
                double dy = ny + 0.5 - origin.y;
                double dz = nz + 0.5 - origin.z;
                if (dx * dx + dy * dy + dz * dz > maxHop2DistSqr) continue;
                cursor.set(nx, ny, nz);
                BlockState state = level.getBlockState(cursor);
                if (!TerrainVoxelDamage.isBlockCarvable(level, cursor, state)) continue;
                candidates.add(cursor.immutable());
            }
        }
        return carveUnifiedCraterShell(level, origin, candidates, unifiedRadius, scaleMult);
    }

    /**
     * 路径 2：针对在 {@code ExplosionEvent.Detonate} 之前已完成清坑并清空 {@code toBlow} 的自定义爆炸
     * （如 SuperbWarfare 的 {@code CustomExplosion}），沿已炸出的空气-实心坑壁以单一连续球面半径雕刻。
     *
     * @param level       服务端世界
     * @param origin      爆心世界坐标
     * @param blastRadius 爆炸标称半径（格）
     * @param scaleMult   半径缩放倍率
     * @return 实际提交雕刻的方块数量
     */
    public static int carveExposedShellAround(
        @NotNull ServerLevel level,
        @NotNull Vec3 origin,
        float blastRadius,
        float scaleMult
    ) {
        if (blastRadius < 0.75f || !TerrainVoxelDamage.isEnabled()) return 0;

        float scanRadius = Math.min(14.0f, Math.max(1.6f, blastRadius * 1.15f));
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
                    if (d2 > maxDistSqr) continue;
                    cursor.set(x, y, z);
                    BlockState state = level.getBlockState(cursor);
                    if (!TerrainVoxelDamage.isBlockCarvable(level, cursor, state)) continue;
                    if (!hasAdjacentAir(level, x, y, z, neighbor)) continue;
                    candidates.add(cursor.immutable());
                }
            }
        }
        if (candidates.isEmpty()) return 0;

        // 按暴露坑壁的中位距离推算统一球面半径，紧密贴合实际已炸出的空腔边界
        double[] rimDists = new double[candidates.size()];
        for (int i = 0; i < candidates.size(); i++) {
            rimDists[i] = Math.sqrt(candidates.get(i).distToCenterSqr(origin.x, origin.y, origin.z));
        }
        Arrays.sort(rimDists);
        double median = rimDists[rimDists.length / 2];
        float unifiedRadius = Math.max(1.25f, Math.min(blastRadius * 1.12f, (float) median + 0.32f));

        return carveUnifiedCraterShell(level, origin, candidates, unifiedRadius, scaleMult);
    }

    /**
     * 计算统一弹坑球面在指定材质方块上的有效球半径。
     * <p>
     * 半径完全独立于方块自身到爆心的距离，确保同材质邻接方块严格落在同一个连续球面上；
     * 仅对材质做温和调制（普通砖/石砖几乎无缝衔接，黑曜石/金属等硬质方块略微凸出抗爆）。
     *
     * @param unifiedCraterRadius 整场爆炸的统一球面半径（米）
     * @param matMult             方块材质半径倍率
     * @param scaleMult           配置缩放倍率
     * @return 该方块的统一球面雕刻半径（米）
     */
    public static float computeUnifiedBlockRadius(float unifiedCraterRadius, float matMult, float scaleMult) {
        if (matMult <= 0f || unifiedCraterRadius <= 0f) return 0f;
        float materialFactor = 0.78f + 0.22f * matMult;
        return Math.max(0.50f, unifiedCraterRadius * materialFactor * Math.max(0.1f, scaleMult));
    }

    private static int carveUnifiedCraterShell(
        ServerLevel level,
        Vec3 origin,
        List<BlockPos> candidates,
        float unifiedCraterRadius,
        float scaleMult
    ) {
        if (candidates.isEmpty()) return 0;

        float roughness = 0.34f;
        float noiseMargin = roughness * 0.50f;

        // 仅保留确实与统一球面相交的坑壁方块，剔除球面之外的远端方块
        List<BlockPos> intersecting = new ArrayList<>(candidates.size());
        Map<BlockPos, Float> radiusByPos = new HashMap<>(candidates.size() * 2);
        for (BlockPos pos : candidates) {
            BlockState state = level.getBlockState(pos);
            float matMult = BreachMaterialHelper.radiusMultiplier(level, pos, state);
            if (matMult <= 0f) continue;
            float r = computeUnifiedBlockRadius(unifiedCraterRadius, matMult, scaleMult);
            double dist = Math.sqrt(pos.distToCenterSqr(origin.x, origin.y, origin.z));
            if (dist - BLOCK_HALF_DIAG < r + noiseMargin) {
                intersecting.add(pos);
                radiusByPos.put(pos, r);
            }
        }
        if (intersecting.isEmpty()) return 0;

        int maxAllowed = BreachBudgetGuard.acquireBlockBudget(level, intersecting.size());
        if (maxAllowed <= 0) return 0;
        if (intersecting.size() > maxAllowed) {
            intersecting.sort(Comparator.comparingDouble(p -> p.distToCenterSqr(origin.x, origin.y, origin.z)));
            intersecting = intersecting.subList(0, maxAllowed);
        }

        Map<BlockPos, Float> perBlockRadii = new HashMap<>(intersecting.size() * 2);
        for (BlockPos pos : intersecting) {
            perBlockRadii.put(pos, radiusByPos.get(pos));
        }

        int seed = hashOriginSeed(origin, level.getGameTime());
        float scorch = Math.min(0.88f, 0.48f + 0.06f * Math.min(unifiedCraterRadius, 5.0f));
        float heat = Math.min(0.72f, 0.34f + 0.055f * Math.min(unifiedCraterRadius, 5.0f));
        VoxelCarveProfile profile = VoxelCarveProfile.rough(roughness, seed)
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
