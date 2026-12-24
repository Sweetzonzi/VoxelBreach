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
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;

/**
 * 爆炸弹坑微体素雕刻器（基于 {@code toBlow} 剥壳平滑 + 空腔法线局部削切）。
 * <p>
 * <ul>
 *     <li><b>主路径（{@link #peelAndCarveToBlow}）</b>：直接复用原版与第三方爆炸（含 SBW {@code CustomExplosion}）
 *         射线衰减后产出的 {@code toBlow} 列表。保留核心方块正常炸飞掉落，将 {@code toBlow} 中紧贴存活实心方块的
 *         <b>最外层表皮方块</b>从 {@code toBlow} 中摘出保留，并沿其朝向空腔的局部法线方向用 {@code VoxelCarve}
 *         向内平滑削切。天然 100% 继承原版射线的方向性硬度差异与掩体遮挡、零误伤黑曜石等高抗爆方块、
 *         零后排平整裸露方块、零同心圆条纹。</li>
 *     <li><b>回退路径（{@link #carveExposedShellAround}）</b>：仅针对在 {@code ExplosionEvent.Detonate} 之前就已清空
 *         {@code toBlow} 的自定义爆炸（如 SBW {@code 0.8.9.2}），沿已炸出的空气-实心坑壁执行同样的局部空腔法线削切。</li>
 * </ul>
 */
public final class ExplosionRimCarver {

    private static final Direction[] DIRECTIONS = Direction.values();

    /** 距爆心小于此距离的核心方块强制保留在 toBlow 中，确保小当量爆炸仍能炸开真实中心空腔。 */
    private static final double CORE_KEEP_RADIUS_SQR = 1.15 * 1.15;

    private ExplosionRimCarver() {
    }

    /**
     * 主路径：对尚未执行的 {@code explosion.getToBlow()} 进行外层剥壳并平滑雕刻。
     * <p>
     * 会就地从 {@code toBlow} 中移除被剥出作为微体素坑壁的表皮方块，核心方块留在 {@code toBlow} 中按原版逻辑破坏掉落。
     *
     * @param level     服务端世界
     * @param origin    爆心世界坐标
     * @param toBlow    爆炸待破坏方块列表（将被就地移除外层表皮块）
     * @param scaleMult 雕刻深度/强度缩放倍率（来自配置）
     * @return 实际提交雕刻的表皮方块数量
     */
    public static int peelAndCarveToBlow(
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

        // 识别可剥离的外层表皮：属于 toBlow、可雕刻、不在紧贴爆心的核心内、且至少一面紧贴“存活实心方块”
        List<BlockPos> skinCandidates = new ArrayList<>(Math.min(toBlow.size(), 192));
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();

        for (BlockPos pos : toBlow) {
            if (pos.distToCenterSqr(origin.x, origin.y, origin.z) < CORE_KEEP_RADIUS_SQR) {
                continue;
            }
            BlockState state = level.getBlockState(pos);
            if (!TerrainVoxelDamage.isBlockCarvable(level, pos, state)) {
                continue;
            }
            if (touchesSurvivingSolid(level, pos, blownSet, cursor)) {
                skinCandidates.add(pos);
            }
        }
        if (skinCandidates.isEmpty()) return 0;

        // 预算截断：优先保留离爆心最近的表皮方块，未被剥离的仍留在 toBlow 中正常破坏
        int maxAllowed = BreachBudgetGuard.acquireBlockBudget(level, skinCandidates.size());
        if (maxAllowed <= 0) return 0;
        if (skinCandidates.size() > maxAllowed) {
            skinCandidates.sort(Comparator.comparingDouble(p -> p.distToCenterSqr(origin.x, origin.y, origin.z)));
            skinCandidates = skinCandidates.subList(0, maxAllowed);
        }

        LongOpenHashSet skinSet = new LongOpenHashSet(skinCandidates.size() * 2);
        for (BlockPos pos : skinCandidates) {
            skinSet.add(pos.asLong());
        }

        // 将表皮方块从 toBlow 摘出，剩下的即为即将被原版/SBW 炸空的真实核心空腔 innerBlownSet
        LongOpenHashSet innerBlownSet = new LongOpenHashSet(Math.max(16, toBlow.size() - skinCandidates.size()) * 2);
        Iterator<BlockPos> it = toBlow.iterator();
        while (it.hasNext()) {
            BlockPos pos = it.next();
            long key = pos.asLong();
            if (skinSet.contains(key)) {
                it.remove();
            } else {
                innerBlownSet.add(key);
            }
        }

        // 对每个表皮方块，按其朝向空腔（innerBlownSet + 既有空气 + 爆心）的局部法线与暴露度平滑向内雕刻
        int baseSeed = hashOriginSeed(origin, level.getGameTime());
        float effectiveScale = Math.max(0.25f, Math.min(2.2f, scaleMult));
        int carvedCount = 0;

        for (BlockPos pos : skinCandidates) {
            BlockState state = level.getBlockState(pos);
            float matMult = BreachMaterialHelper.radiusMultiplier(level, pos, state);
            if (matMult <= 0f) continue;

            double nx = 0.0;
            double ny = 0.0;
            double nz = 0.0;
            int coreFaces = 0;
            int airFaces = 0;
            int bx = pos.getX();
            int by = pos.getY();
            int bz = pos.getZ();

            for (Direction dir : DIRECTIONS) {
                int qx = bx + dir.getStepX();
                int qy = by + dir.getStepY();
                int qz = bz + dir.getStepZ();
                long qKey = BlockPos.asLong(qx, qy, qz);
                if (innerBlownSet.contains(qKey)) {
                    coreFaces++;
                    nx += dir.getStepX() * 1.15;
                    ny += dir.getStepY() * 1.15;
                    nz += dir.getStepZ() * 1.15;
                } else if (!skinSet.contains(qKey)) {
                    cursor.set(qx, qy, qz);
                    if (level.getBlockState(cursor).isAir()) {
                        airFaces++;
                        nx += dir.getStepX() * 0.45;
                        ny += dir.getStepY() * 0.45;
                        nz += dir.getStepZ() * 0.45;
                    }
                }
            }

            // 叠加轻微的爆心方向牵引，确保即便侧壁切面也能平滑朝向爆心凹陷
            double toOriginX = origin.x - (bx + 0.5);
            double toOriginY = origin.y - (by + 0.5);
            double toOriginZ = origin.z - (bz + 0.5);
            double originDist = Math.sqrt(toOriginX * toOriginX + toOriginY * toOriginY + toOriginZ * toOriginZ);
            if (originDist > 1e-4) {
                nx += (toOriginX / originDist) * 0.55;
                ny += (toOriginY / originDist) * 0.55;
                nz += (toOriginZ / originDist) * 0.55;
            }
            double nLen = Math.sqrt(nx * nx + ny * ny + nz * nz);
            if (nLen < 1e-4) continue;
            nx /= nLen;
            ny /= nLen;
            nz /= nLen;

            int openFaces = coreFaces + airFaces;
            ScoopParams scoop = computeSkinScoop(openFaces, matMult, effectiveScale);
            Vec3 scoopCenter = new Vec3(
                bx + 0.5 + nx * scoop.centerOffset(),
                by + 0.5 + ny * scoop.centerOffset(),
                bz + 0.5 + nz * scoop.centerOffset()
            );

            float scorch = Math.min(0.92f, 0.52f + 0.08f * openFaces);
            float heat = BreachMaterialHelper.adjustHeatForMaterial(
                state,
                Math.min(0.78f, 0.36f + 0.09f * Math.min(openFaces, 4))
            );
            VoxelCarveProfile profile = VoxelCarveProfile.rough(0.42f, baseSeed)
                .withScorch(scorch)
                .withHeat(heat);

            TerrainVoxelDamage.carveSphereInBlock(level, pos, scoopCenter, scoop.radius(), profile);
            carvedCount++;
        }
        return carvedCount;
    }

    /**
     * 回退路径：针对在 {@code ExplosionEvent.Detonate} 之前已完成清坑并清空 {@code toBlow} 的自定义爆炸
     * （如 SuperbWarfare {@code 0.8.9.2}），沿已炸出的空气-实心坑壁做局部空腔法线削切（跳过高抗爆方块）。
     *
     * @param level       服务端世界
     * @param origin      爆心世界坐标
     * @param blastRadius 爆炸标称半径（格）
     * @param scaleMult   雕刻倍率
     * @return 实际提交雕刻的方块数量
     */
    public static int carveExposedShellAround(
        @NotNull ServerLevel level,
        @NotNull Vec3 origin,
        float blastRadius,
        float scaleMult
    ) {
        if (blastRadius < 0.75f || !TerrainVoxelDamage.isEnabled()) return 0;

        float scanRadius = Math.min(12.0f, Math.max(1.5f, blastRadius * 1.15f));
        double maxDistSqr = (scanRadius + 0.5) * (scanRadius + 0.5);
        // 仅对抗爆等级低于当前当量阈值的暴露方块进行侵蚀，防止误伤黑曜石等防爆墙体
        float maxErodableResistance = Math.max(12.0f, blastRadius * 8.0f);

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
                    if (state.getBlock().getExplosionResistance() > maxErodableResistance) continue;
                    if (!hasFacingAirTowardsOrigin(level, x, y, z, origin, neighbor)) continue;
                    candidates.add(cursor.immutable());
                }
            }
        }
        if (candidates.isEmpty()) return 0;

        int maxAllowed = BreachBudgetGuard.acquireBlockBudget(level, candidates.size());
        if (maxAllowed <= 0) return 0;
        if (candidates.size() > maxAllowed) {
            candidates.sort(Comparator.comparingDouble(p -> p.distToCenterSqr(origin.x, origin.y, origin.z)));
            candidates = candidates.subList(0, maxAllowed);
        }

        int baseSeed = hashOriginSeed(origin, level.getGameTime());
        float effectiveScale = Math.max(0.25f, Math.min(2.2f, scaleMult));
        int carvedCount = 0;

        for (BlockPos pos : candidates) {
            BlockState state = level.getBlockState(pos);
            float matMult = BreachMaterialHelper.radiusMultiplier(level, pos, state);
            if (matMult <= 0f) continue;

            double nx = 0.0, ny = 0.0, nz = 0.0;
            int airFaces = 0;
            int bx = pos.getX(), by = pos.getY(), bz = pos.getZ();
            for (Direction dir : DIRECTIONS) {
                neighbor.set(bx + dir.getStepX(), by + dir.getStepY(), bz + dir.getStepZ());
                if (level.getBlockState(neighbor).isAir()) {
                    airFaces++;
                    nx += dir.getStepX();
                    ny += dir.getStepY();
                    nz += dir.getStepZ();
                }
            }
            double toOriginX = origin.x - (bx + 0.5);
            double toOriginY = origin.y - (by + 0.5);
            double toOriginZ = origin.z - (bz + 0.5);
            double dist = Math.sqrt(toOriginX * toOriginX + toOriginY * toOriginY + toOriginZ * toOriginZ);
            if (dist > 1e-4) {
                nx += (toOriginX / dist) * 0.65;
                ny += (toOriginY / dist) * 0.65;
                nz += (toOriginZ / dist) * 0.65;
            }
            double nLen = Math.sqrt(nx * nx + ny * ny + nz * nz);
            if (nLen < 1e-4) continue;
            nx /= nLen;
            ny /= nLen;
            nz /= nLen;

            // 随距离平滑衰减侵蚀深度，坑壁内沿深、外缘浅
            float distFade = Math.max(0.45f, Math.min(1.05f, 1.15f - (float) (dist / (scanRadius + 0.8))));
            ScoopParams scoop = computeSkinScoop(Math.max(1, airFaces), matMult, effectiveScale * distFade);
            Vec3 scoopCenter = new Vec3(
                bx + 0.5 + nx * scoop.centerOffset(),
                by + 0.5 + ny * scoop.centerOffset(),
                bz + 0.5 + nz * scoop.centerOffset()
            );

            float scorch = Math.min(0.88f, 0.45f + 0.35f * distFade);
            float heat = BreachMaterialHelper.adjustHeatForMaterial(state, Math.min(0.72f, 0.30f + 0.35f * distFade));
            VoxelCarveProfile profile = VoxelCarveProfile.rough(0.40f, baseSeed)
                .withScorch(scorch)
                .withHeat(heat);
            TerrainVoxelDamage.carveSphereInBlock(level, pos, scoopCenter, scoop.radius(), profile);
            carvedCount++;
        }
        return carvedCount;
    }

    /**
     * 计算单块表皮方块的局部空腔削切球参数（球心外偏量与削切半径）。
     * <p>
     * 暴露面越多（凸向坑内的棱角块）削切越深，自然把 MC 的 90° 台阶棱角削成平滑斜坡；
     * 仅 1 个暴露面的壁面块则稳定保留后半厚实壳层，牢牢贴合背后存活实心块，避免塌穿露平墙。
     *
     * @param openFaces 面向空腔/空气的暴露面数量（{@code 1..6}）
     * @param matMult   方块材质半径倍率
     * @param scaleMult 综合缩放倍率
     * @return 局部削切球参数
     */
    @NotNull
    public static ScoopParams computeSkinScoop(int openFaces, float matMult, float scaleMult) {
        int clampedFaces = Math.max(1, Math.min(6, openFaces));
        float matFactor = 0.72f + 0.28f * Math.max(0.2f, Math.min(1.6f, matMult));
        float scale = Math.max(0.25f, Math.min(2.0f, scaleMult));

        // 1 暴露面：外偏 0.62m，半径 ~0.88m -> 切入深度 ~0.26~0.38m（留厚实外壳贴合后墙）
        // 2 暴露面（内棱角）：外偏 0.54m，半径 ~0.95m -> 平滑削成 45° 凹面斜坡
        // 3+ 暴露面（突出孤角）：外偏 0.44m，半径 ~1.02m -> 大幅啃蚀成尖锐残茬或自然崩碎
        float offset = Math.max(0.38f, 0.68f - 0.08f * clampedFaces);
        float baseRadius = 0.82f + 0.075f * clampedFaces;
        float radius = Math.max(0.58f, Math.min(1.22f, baseRadius * matFactor * (0.65f + 0.35f * scale)));
        return new ScoopParams(offset, radius);
    }

    private static boolean touchesSurvivingSolid(
        ServerLevel level,
        BlockPos pos,
        LongOpenHashSet blownSet,
        BlockPos.MutableBlockPos cursor
    ) {
        int bx = pos.getX();
        int by = pos.getY();
        int bz = pos.getZ();
        for (Direction dir : DIRECTIONS) {
            int nx = bx + dir.getStepX();
            int ny = by + dir.getStepY();
            int nz = bz + dir.getStepZ();
            if (blownSet.contains(BlockPos.asLong(nx, ny, nz))) continue;
            cursor.set(nx, ny, nz);
            if (!level.getBlockState(cursor).isAir()) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasFacingAirTowardsOrigin(
        ServerLevel level,
        int x,
        int y,
        int z,
        Vec3 origin,
        BlockPos.MutableBlockPos cursor
    ) {
        double toOriginX = origin.x - (x + 0.5);
        double toOriginY = origin.y - (y + 0.5);
        double toOriginZ = origin.z - (z + 0.5);
        for (Direction dir : DIRECTIONS) {
            // 仅接受朝向爆心半球一侧邻接空气的坑壁方块，避免背面的外墙面被误判为坑壁
            double dot = dir.getStepX() * toOriginX + dir.getStepY() * toOriginY + dir.getStepZ() * toOriginZ;
            if (dot <= -0.15) continue;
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

    /**
     * 单块表皮削切球参数。
     *
     * @param centerOffset 削切球心从方块中心沿空腔法线向外偏移的距离（米）
     * @param radius       削切球半径（米）
     */
    public record ScoopParams(float centerOffset, float radius) {
    }
}
