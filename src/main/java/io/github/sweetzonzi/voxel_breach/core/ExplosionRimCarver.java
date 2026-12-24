package io.github.sweetzonzi.voxel_breach.core;

import io.github.sweetzonzi.voxel_breach.config.VoxelBreachServerConfig;
import io.github.sweetzonzi.voxel_carve.api.TerrainVoxelDamage;
import io.github.sweetzonzi.voxel_carve.api.VoxelCarveProfile;
import io.github.sweetzonzi.voxel_carve.api.VoxelFieldCarve;
import io.github.sweetzonzi.voxel_carve.api.VoxelFieldResult;
import io.github.sweetzonzi.voxel_carve.api.VoxelSurfaceStyle;
import io.github.sweetzonzi.voxel_carve.config.VoxelCarveServerConfig;
import it.unimi.dsi.fastutil.longs.Long2FloatOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 爆炸弹坑微体素雕刻器（基于 {@link VoxelFieldCarve#fromVolume} 共享角点体积场与 {@code toBlow} 外层剥壳）。
 * <p>
 * <ul>
 *     <li><b>主路径（{@link #peelAndCarveToBlow}）</b>：直接复用原版与第三方爆炸（含 SBW {@code CustomExplosion}）
 *         射线衰减后产出的 {@code toBlow} 列表作为体积足迹（{@code footprint}）。保留核心方块正常炸飞掉落，
 *         将紧贴存活实心方块的外层表皮提交给 {@link VoxelFieldCarve#fromVolume} 一次构造共享角点有符号距离场，
 *         再按 {@link VoxelFieldResult#handled(BlockPos)} 精准从 {@code toBlow} 中摘除已接管的方块。
 *         天然 100% 继承原版射线的方向性硬度差异与掩体遮挡、跨方块零接缝、零误伤黑曜石等防爆方块、零同心圆。</li>
 *     <li><b>回退路径（{@link #carveExposedShellAround}）</b>：仅针对在 {@code ExplosionEvent.Detonate} 之前就已清空
 *         {@code toBlow} 的自定义爆炸（如 SBW {@code 0.8.9.2}），沿已炸出的空气-实心坑壁做局部空腔法线削切。</li>
 * </ul>
 */
public final class ExplosionRimCarver {

    private static final Direction[] DIRECTIONS = Direction.values();

    /** 距爆心小于此距离的核心方块强制保留在 toBlow 中，确保小当量爆炸仍能炸开真实中心空腔。 */
    private static final double CORE_KEEP_RADIUS_SQR = 1.15 * 1.15;

    private ExplosionRimCarver() {
    }

    /**
     * 主路径：对尚未执行的 {@code explosion.getToBlow()} 进行外层剥壳，并通过共享角点体积场一次雕刻。
     * <p>
     * 仅从 {@code toBlow} 中移除被 {@link TerrainVoxelDamage#carveField} 实际接管（{@link VoxelFieldResult#handled}）的表皮方块；
     * 若表皮方块在雕刻/剪枝中已触发整块崩塌变空气，且 {@code VoxelCarve} 未开启 {@code dropItemsOnCollapse}，
     * 则按原版 {@link Explosion} 战利品规则补发掉落物，避免吞物同时绝不刷物。
     *
     * @param level     服务端世界
     * @param explosion 触发本次破坏的爆炸实例
     * @param scaleMult 雕刻深度/平滑缩放倍率（来自配置，{@code <= 0} 时跳过剥壳）
     * @return 实际接管的表皮方块数量
     */
    public static int peelAndCarveToBlow(
        @NotNull ServerLevel level,
        @NotNull Explosion explosion,
        float scaleMult
    ) {
        if (!destroysBlocks(explosion)) return 0;
        return peelAndCarveToBlowInternal(level, explosion.getPosition(), explosion.getToBlow(), explosion, scaleMult);
    }

    /**
     * 无 {@link Explosion} 上下文的兼容重载（供单元测试或自定义调用点使用）。
     *
     * @param level     服务端世界
     * @param origin    爆心世界坐标
     * @param toBlow    爆炸待破坏方块列表（将被就地移除已接管的外层表皮块）
     * @param scaleMult 雕刻深度/平滑缩放倍率（来自配置，{@code <= 0} 时跳过剥壳）
     * @return 实际接管的表皮方块数量
     */
    public static int peelAndCarveToBlow(
        @NotNull ServerLevel level,
        @NotNull Vec3 origin,
        @NotNull List<BlockPos> toBlow,
        float scaleMult
    ) {
        return peelAndCarveToBlowInternal(level, origin, toBlow, null, scaleMult);
    }

    /**
     * 判断爆炸交互模式是否真正破坏方块（1.20.1 仅含 {@code DESTROY} / {@code DESTROY_WITH_DECAY} 与 {@code KEEP}）。
     *
     * @param explosion 爆炸实例
     * @return {@code true} 表示会破坏方块
     */
    public static boolean destroysBlocks(@NotNull Explosion explosion) {
        return explosion.interactsWithBlocks();
    }

    private static int peelAndCarveToBlowInternal(
        @NotNull ServerLevel level,
        @NotNull Vec3 origin,
        @NotNull List<BlockPos> toBlow,
        @Nullable Explosion explosion,
        float scaleMult
    ) {
        if (scaleMult <= 0.01f || toBlow.isEmpty() || !TerrainVoxelDamage.isEnabled()) return 0;

        LongOpenHashSet blownSet = new LongOpenHashSet(toBlow.size() * 2);
        for (BlockPos pos : toBlow) {
            blownSet.add(pos.asLong());
        }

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

        List<BlockPos> confirmedCore = new ArrayList<>(Math.max(8, toBlow.size() - skinCandidates.size()));
        for (BlockPos pos : toBlow) {
            if (!skinSet.contains(pos.asLong()) && !level.getBlockState(pos).isAir()) {
                confirmedCore.add(pos);
            }
        }

        float clampedScale = Math.max(0.25f, Math.min(2.5f, scaleMult));
        // 高斯平滑半径 ~0.85 格 + 较小内缩 ~0.08 格（边界已由存活实心块 Dirichlet 边界条件锁紧，坑芯可充分展开纵深）
        float smoothRadius = Math.max(0.60f, Math.min(1.40f, 0.85f));
        float inset = Math.max(-0.12f, Math.min(0.32f, 0.08f - 0.14f * (clampedScale - 1.0f)));

        // 构建空腔体积掩码（toBlow ∪ 局部空气）及角点边界约束：
        // 凡是触及未受损实心块 S 的共享角点压至负余量，使表皮在 S 边界处自然贴平收口、向坑芯平滑斜切，
        // 彻底消除 90° 硬切棱角，同时严守边界、绝不触碰 toBlow 以外的任何方块。
        VoxelFieldCarve.Sampler boundarySafeSampler = buildBoundarySmoothSampler(
            level, toBlow, blownSet, skinCandidates, smoothRadius, inset
        );

        int seed = hashOriginSeed(origin, level.getGameTime());
        VoxelSurfaceStyle defaultStyle = VoxelBreachServerConfig.explosionSurfaceStyle();

        // 按材质解析的表面风格（最多 3 桶：STANDARD/CHIPPED/BLOCKY）与冷材质标记分桶，全部共用同一份边界光滑采样器
        EnumMap<VoxelSurfaceStyle, List<BlockPos>> warmBuckets = new EnumMap<>(VoxelSurfaceStyle.class);
        EnumMap<VoxelSurfaceStyle, List<BlockPos>> coldBuckets = new EnumMap<>(VoxelSurfaceStyle.class);
        Map<BlockPos, BlockState> preStates = explosion != null ? new HashMap<>(skinCandidates.size() * 2) : null;
        for (BlockPos pos : skinCandidates) {
            BlockState st = level.getBlockState(pos);
            if (preStates != null) {
                preStates.put(pos, st);
            }
            VoxelSurfaceStyle resolvedStyle = BreachMaterialHelper.resolveSurfaceStyle(st, defaultStyle);
            boolean cold = BreachMaterialHelper.adjustScorchForMaterial(st, 1.0f) <= 0.01f;
            EnumMap<VoxelSurfaceStyle, List<BlockPos>> targetMap = cold ? coldBuckets : warmBuckets;
            targetMap.computeIfAbsent(resolvedStyle, k -> new ArrayList<>()).add(pos);
        }

        VoxelFieldCarve.Builder sharedFieldBuilder = VoxelFieldCarve.fromCorners(boundarySafeSampler)
            .assumeEmpty(confirmedCore)
            .origin(origin);

        Set<BlockPos> handledAll = new HashSet<>(skinCandidates.size() * 2);
        for (Map.Entry<VoxelSurfaceStyle, List<BlockPos>> entry : warmBuckets.entrySet()) {
            VoxelFieldCarve field = sharedFieldBuilder.targets(entry.getValue()).build();
            VoxelCarveProfile profile = VoxelCarveProfile.blast(0.52f, seed)
                .withScorch(0.68f)
                .withHeat(0.82f)
                .withSurface(entry.getKey());
            VoxelFieldResult result = TerrainVoxelDamage.carveField(level, field, profile);
            handledAll.addAll(result.handledPositions());
        }
        for (Map.Entry<VoxelSurfaceStyle, List<BlockPos>> entry : coldBuckets.entrySet()) {
            VoxelFieldCarve field = sharedFieldBuilder.targets(entry.getValue()).build();
            VoxelCarveProfile profile = VoxelCarveProfile.rough(0.52f, seed)
                .withScorch(0.0f)
                .withHeat(0.0f)
                .withSurface(entry.getKey());
            VoxelFieldResult result = TerrainVoxelDamage.carveField(level, field, profile);
            handledAll.addAll(result.handledPositions());
        }
        if (handledAll.isEmpty()) return 0;

        // 若表皮方块在雕刻/剪枝中已直接崩塌成空气，且 VoxelCarve 未开启崩塌掉落，按原版战利品表补出掉落物
        boolean carveDropsOnCollapse = VoxelCarveServerConfig.SPEC.isLoaded()
            && VoxelCarveServerConfig.DROP_ON_COLLAPSE.get();
        if (explosion != null && preStates != null && !carveDropsOnCollapse) {
            for (BlockPos pos : handledAll) {
                if (level.getBlockState(pos).isAir()) {
                    BlockState prev = preStates.get(pos);
                    if (prev != null && !prev.isAir()) {
                        LootParams.Builder lootBuilder = new LootParams.Builder(level)
                            .withParameter(LootContextParams.ORIGIN, Vec3.atCenterOf(pos))
                            .withParameter(LootContextParams.TOOL, ItemStack.EMPTY)
                            .withOptionalParameter(LootContextParams.THIS_ENTITY, explosion.getDirectSourceEntity());
                        for (ItemStack drop : prev.getDrops(lootBuilder)) {
                            Block.popResource(level, pos, drop);
                        }
                    }
                }
            }
        }

        // 仅把服务端确认接管的表皮方块从 toBlow 摘除；未接管的保持原版破坏流程
        Iterator<BlockPos> it = toBlow.iterator();
        while (it.hasNext()) {
            if (handledAll.contains(it.next())) {
                it.remove();
            }
        }
        return handledAll.size();
    }

    /** 未受损外围实心块在共享角点采样器中的负投票值，迫使弹坑唇边在完好地形处平滑贴平收口。 */
    private static final float UNTOUCHED_SOLID_CORNER_VOTE = -0.55f;

    /**
     * 回退路径兼容重载（无显式冲击力时由有效爆心破块半径估算基准冲击力）。
     *
     * @param level       服务端世界
     * @param origin      爆心世界坐标
     * @param blastRadius 有效方块破坏半径（格）
     * @param scaleMult   雕刻倍率
     * @return 实际提交雕刻的方块数量
     */
    public static int carveExposedShellAround(
        @NotNull ServerLevel level,
        @NotNull Vec3 origin,
        float blastRadius,
        float scaleMult
    ) {
        if (blastRadius < 0.5f) return 0;
        float estimatedForce = Math.max(2.0f, blastRadius * 1.8f);
        return carveExposedShellAround(level, origin, blastRadius, estimatedForce, scaleMult);
    }

    /**
     * 回退路径（已升级为共享角点 {@link VoxelFieldCarve#fromCorners} 体积场）：
     * 针对在 {@code ExplosionEvent.Detonate} 之前已完成清坑并清空 {@code toBlow} 的自定义爆炸（如 SuperbWarfare），
     * 按真实方块破坏半径 {@code coreReach} 与冲击力 {@code baseForce} 逐材质评估有效侵蚀半径，
     * 并通过共享角点连续有符号距离场一次雕刻出平滑无台阶的 3D 弹坑唇边（彻底消除平地大面积削皮与逐块球切接缝）。
     *
     * @param level     服务端世界
     * @param origin    爆心世界坐标
     * @param coreReach 爆炸真实的方块破坏核心半径（格；SBW 对应 {@code ~0.42 * rawRadius}）
     * @param baseForce 爆炸中心冲击力（SBW 对应 {@code 0.0064 * rawRadius * explosionDamage}，与方块硬度同量纲）
     * @param scaleMult 雕刻倍率
     * @return 实际提交雕刻的方块数量
     */
    public static int carveExposedShellAround(
        @NotNull ServerLevel level,
        @NotNull Vec3 origin,
        float coreReach,
        float baseForce,
        float scaleMult
    ) {
        if (scaleMult <= 0.01f || coreReach < 0.35f || baseForce < 0.28f || !TerrainVoxelDamage.isEnabled()) return 0;

        float clampedScale = Math.max(0.25f, Math.min(2.5f, scaleMult));
        float rimExtension = 0.72f * (0.65f + 0.35f * clampedScale);
        float scanRadius = Math.min(10.0f, coreReach + rimExtension + 0.90f);
        double maxDistSqr = scanRadius * scanRadius;

        int minX = (int) Math.floor(origin.x - scanRadius);
        int maxX = (int) Math.ceil(origin.x + scanRadius);
        int minY = Math.max(level.getMinBuildHeight(), (int) Math.floor(origin.y - scanRadius));
        int maxY = Math.min(level.getMaxBuildHeight() - 1, (int) Math.ceil(origin.y + scanRadius));
        int minZ = (int) Math.floor(origin.z - scanRadius);
        int maxZ = (int) Math.ceil(origin.z + scanRadius);

        List<BlockPos> candidates = new ArrayList<>(96);
        Long2FloatOpenHashMap evaluatedRadii = new Long2FloatOpenHashMap(128);
        evaluatedRadii.defaultReturnValue(Float.NaN);
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        BlockPos.MutableBlockPos neighbor = new BlockPos.MutableBlockPos();
        float maxCarveRadius = 0f;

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

                    float resistance = computeBlastResistance(level, cursor, state);
                    float blockRadius = computeExposedFieldRadius(coreReach, baseForce, resistance, clampedScale);
                    if (blockRadius <= 0.05f) continue;

                    double reachLimit = blockRadius + 0.87;
                    if (d2 > reachLimit * reachLimit) continue;
                    // 须临近空腔或直击爆心（避免隔着厚墙误切背面实心块）
                    if (d2 > 1.25 * 1.25 && !hasFacingAirTowardsOrigin(level, x, y, z, origin, neighbor)) continue;

                    BlockPos imm = cursor.immutable();
                    candidates.add(imm);
                    evaluatedRadii.put(imm.asLong(), blockRadius);
                    if (blockRadius > maxCarveRadius) maxCarveRadius = blockRadius;
                }
            }
        }
        if (candidates.isEmpty()) return 0;

        int maxAllowed = BreachBudgetGuard.acquireBlockBudget(level, candidates.size());
        if (maxAllowed <= 0) return 0;
        if (candidates.size() > maxAllowed) {
            candidates.sort(Comparator.comparingDouble(p -> p.distToCenterSqr(origin.x, origin.y, origin.z)));
            List<BlockPos> kept = candidates.subList(0, maxAllowed);
            LongOpenHashSet keptKeys = new LongOpenHashSet(maxAllowed * 2);
            for (BlockPos p : kept) keptKeys.add(p.asLong());
            evaluatedRadii.keySet().removeIf(k -> !keptKeys.contains(k));
            candidates = kept;
        }

        int seed = hashOriginSeed(origin, level.getGameTime());
        VoxelSurfaceStyle defaultStyle = VoxelBreachServerConfig.explosionSurfaceStyle();
        float forceFactor = Math.max(0.0f, Math.min(1.0f, (baseForce - 0.25f) / 3.5f));
        float warmScorch = 0.48f + 0.22f * forceFactor;
        float warmHeat = 0.42f + 0.40f * forceFactor;

        // 孤立单块微凹坑或半径小于角点跨距（< 0.85m）时走单块球切，避免 8 角点全落球外被三线性插值吞掉
        if (candidates.size() == 1 || maxCarveRadius < 0.85f) {
            int carved = 0;
            for (BlockPos pos : candidates) {
                BlockState st = level.getBlockState(pos);
                if (st.isAir()) continue;
                float r = evaluatedRadii.get(pos.asLong());
                if (!Float.isFinite(r) || r <= 0.05f) continue;
                VoxelSurfaceStyle blockStyle = BreachMaterialHelper.resolveSurfaceStyle(st, defaultStyle);
                float scorch = BreachMaterialHelper.adjustScorchForMaterial(st, warmScorch);
                float heat = BreachMaterialHelper.adjustHeatForMaterial(st, warmHeat);
                VoxelCarveProfile profile = VoxelCarveProfile.rough(0.48f, seed)
                    .withScorch(scorch)
                    .withHeat(heat)
                    .withSurface(blockStyle);
                TerrainVoxelDamage.carveSphereInBlock(level, pos, origin, r, profile);
                carved++;
            }
            return carved;
        }

        EnumMap<VoxelSurfaceStyle, List<BlockPos>> warmBuckets = new EnumMap<>(VoxelSurfaceStyle.class);
        EnumMap<VoxelSurfaceStyle, List<BlockPos>> coldBuckets = new EnumMap<>(VoxelSurfaceStyle.class);
        for (BlockPos pos : candidates) {
            BlockState st = level.getBlockState(pos);
            if (st.isAir()) continue;
            VoxelSurfaceStyle resolvedStyle = BreachMaterialHelper.resolveSurfaceStyle(st, defaultStyle);
            boolean cold = BreachMaterialHelper.adjustScorchForMaterial(st, 1.0f) <= 0.01f;
            EnumMap<VoxelSurfaceStyle, List<BlockPos>> targetMap = cold ? coldBuckets : warmBuckets;
            targetMap.computeIfAbsent(resolvedStyle, k -> new ArrayList<>()).add(pos);
        }
        if (warmBuckets.isEmpty() && coldBuckets.isEmpty()) return 0;

        VoxelFieldCarve.Sampler radialSampler = buildExposedFieldSampler(level, origin, evaluatedRadii);
        VoxelFieldCarve.Builder sharedFieldBuilder = VoxelFieldCarve.fromCorners(radialSampler)
            .origin(origin);

        int handledCount = 0;
        for (Map.Entry<VoxelSurfaceStyle, List<BlockPos>> entry : warmBuckets.entrySet()) {
            VoxelFieldCarve field = sharedFieldBuilder.targets(entry.getValue()).build();
            VoxelCarveProfile profile = VoxelCarveProfile.blast(0.50f, seed)
                .withScorch(warmScorch)
                .withHeat(warmHeat)
                .withSurface(entry.getKey());
            handledCount += TerrainVoxelDamage.carveField(level, field, profile).handledPositions().size();
        }
        for (Map.Entry<VoxelSurfaceStyle, List<BlockPos>> entry : coldBuckets.entrySet()) {
            VoxelFieldCarve field = sharedFieldBuilder.targets(entry.getValue()).build();
            VoxelCarveProfile profile = VoxelCarveProfile.rough(0.50f, seed)
                .withScorch(0.0f)
                .withHeat(0.0f)
                .withSurface(entry.getKey());
            handledCount += TerrainVoxelDamage.carveField(level, field, profile).handledPositions().size();
        }
        return handledCount;
    }

    /**
     * 按爆炸真实破块半径 {@code coreReach}、中心冲击力 {@code baseForce} 与方块抗爆硬度，
     * 计算该材质在回退体积场中的有效侵蚀球半径（纯数值，供单测校验不同炮种与材质尺度）。
     *
     * @param coreReach  爆炸真实的方块破坏核心半径（格）
     * @param baseForce  爆炸中心冲击力（与方块硬度同量纲；{@code < 0.28f} 直接返回 {@code 0f}）
     * @param resistance 方块等效抗爆硬度（金属块含 3× 修正；不可破坏为负值）
     * @param scaleMult  全局爆炸边缘雕刻倍率
     * @return 该材质对应的体积场侵蚀半径（米）；冲击力不足以留下弹坑时返回 {@code 0f}
     */
    public static float computeExposedFieldRadius(
        float coreReach,
        float baseForce,
        float resistance,
        float scaleMult
    ) {
        if (coreReach < 0.35f || baseForce < 0.28f || resistance < 0f || scaleMult <= 0.01f) {
            return 0f;
        }
        float clampedScale = Math.max(0.25f, Math.min(2.5f, scaleMult));
        float effRes = Math.max(0.25f, resistance);
        float ratio = baseForce / effRes;
        if (ratio <= 0.35f) {
            return 0f;
        }
        float rimExtension = 0.72f * (0.65f + 0.35f * clampedScale);
        if (ratio >= 1.0f) {
            float destroyRadius = coreReach * (float) Math.sqrt(Math.max(0.0, 1.0 - 1.0 / ratio));
            float rimFactor = Math.max(0.35f, Math.min(1.0f, (ratio - 0.35f) / 1.5f));
            return Math.min(10.0f, destroyRadius + rimExtension * rimFactor);
        }
        float chipFrac = (ratio - 0.35f) / 0.65f;
        return Math.min(coreReach * 0.55f, (0.50f + 0.55f * chipFrac) * (0.65f + 0.35f * clampedScale));
    }

    private static float computeBlastResistance(ServerLevel level, BlockPos pos, BlockState state) {
        float hardness = state.getDestroySpeed(level, pos);
        if (hardness < 0f) return -1f;
        SoundType sound = state.getSoundType(level, pos, null);
        if (sound == SoundType.METAL || sound == SoundType.COPPER || sound == SoundType.NETHERITE_BLOCK) {
            hardness *= 3.0f;
        }
        return hardness;
    }

    /**
     * 共享角点径向投票采样器（与 Machine-Max 爆炸场同源设计）：
     * 相邻受损格投出 {@code blockRadius - dCorner}，未受损外围实心格投出 {@link #UNTOUCHED_SOLID_CORNER_VOTE}，
     * 空气格不投票，使弹坑唇边跨方块无缝过渡并在完好地形边界自然收口。
     */
    private static VoxelFieldCarve.Sampler buildExposedFieldSampler(
        ServerLevel level,
        Vec3 origin,
        Long2FloatOpenHashMap evaluatedRadii
    ) {
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        return (gx, gy, gz) -> {
            double dx = gx - origin.x;
            double dy = gy - origin.y;
            double dz = gz - origin.z;
            float dCorner = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);

            float sum = 0f;
            float weight = 0f;
            for (int iz = 0; iz <= 1; iz++) {
                int bz = gz - iz;
                for (int iy = 0; iy <= 1; iy++) {
                    int by = gy - iy;
                    for (int ix = 0; ix <= 1; ix++) {
                        int bx = gx - ix;
                        long key = BlockPos.asLong(bx, by, bz);
                        float r = evaluatedRadii.get(key);
                        if (!Float.isNaN(r)) {
                            float margin = r - dCorner;
                            sum += Math.max(-0.85f, Math.min(1.25f, margin));
                            weight += 1.0f;
                        } else {
                            cursor.set(bx, by, bz);
                            if (!level.getBlockState(cursor).isAir()) {
                                sum += UNTOUCHED_SOLID_CORNER_VOTE;
                                weight += 1.0f;
                            }
                        }
                    }
                }
            }
            return weight > 0f ? (sum / weight) : -0.5f;
        };
    }

    /**
     * 计算单块暴露坑壁的局部空腔削切球参数（供回退路径与单元测试使用）。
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

        float offset = Math.max(0.38f, 0.68f - 0.08f * clampedFaces);
        float baseRadius = 0.82f + 0.075f * clampedFaces;
        float radius = Math.max(0.58f, Math.min(1.22f, baseRadius * matFactor * (0.65f + 0.35f * scale)));
        return new ScoopParams(offset, radius);
    }

    /**
     * 构造严格尊重存活实心边界 {@code S} 的光滑角点采样器：
     * <ul>
     *     <li>空腔体积为 {@code toBlow ∪ 局部空气}，由三维可分离高斯核计算连续有符号余量；</li>
     *     <li>对每个网格角点检查相邻 8 格中属于未受损实心块 {@code S}（非空气且不在 {@code toBlow} 中）的数量
     *         {@code solidCount}：若 {@code solidCount > 0}，则将角点余量钳位至
     *         {@code <= -0.06 - 0.06 * solidCount}，迫使 {@code skin} 表皮在紧贴 {@code S} 的边缘处自然贴平收口、
     *         向坑芯平滑斜切，彻底消除 90° 硬截断棱角，同时绝不触碰任何 {@code toBlow} 以外的方块。</li>
     * </ul>
     */
    private static VoxelFieldCarve.Sampler buildBoundarySmoothSampler(
        ServerLevel level,
        List<BlockPos> toBlow,
        LongOpenHashSet blownSet,
        List<BlockPos> skinCandidates,
        float smoothRadius,
        float inset
    ) {
        int r = Math.max(1, (int) Math.ceil(3.0 * smoothRadius));
        double[] weight = new double[2 * r];
        double sum = 0.0;
        for (int i = 0; i < weight.length; i++) {
            double d = i - r + 0.5;
            weight[i] = smoothRadius < 0.02f ? 1.0 : StrictMath.exp(-0.5 * d * d / (smoothRadius * smoothRadius));
            sum += weight[i];
        }
        for (int i = 0; i < weight.length; i++) {
            weight[i] /= sum;
        }
        double scaleFactor = Math.max(1.0, 2.506628 * smoothRadius);

        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        for (BlockPos p : skinCandidates) {
            int x = p.getX(), y = p.getY(), z = p.getZ();
            if (x < minX) minX = x;
            if (x > maxX) maxX = x;
            if (y < minY) minY = y;
            if (y > maxY) maxY = y;
            if (z < minZ) minZ = z;
            if (z > maxZ) maxZ = z;
        }
        minX -= r;
        maxX += r;
        minY = Math.max(level.getMinBuildHeight(), minY - r);
        maxY = Math.min(level.getMaxBuildHeight() - 1, maxY + r);
        minZ -= r;
        maxZ += r;

        LongOpenHashSet cavityVolume = new LongOpenHashSet(toBlow.size() * 2 + 256);
        for (BlockPos p : toBlow) {
            cavityVolume.add(p.asLong());
        }
        LongOpenHashSet survivingSolid = new LongOpenHashSet(512);
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                for (int y = minY; y <= maxY; y++) {
                    long key = BlockPos.asLong(x, y, z);
                    if (blownSet.contains(key)) continue;
                    cursor.set(x, y, z);
                    if (level.getBlockState(cursor).isAir()) {
                        cavityVolume.add(key);
                    } else {
                        survivingSolid.add(key);
                    }
                }
            }
        }

        return (gx, gy, gz) -> {
            double density = 0.0;
            for (int k = 0; k < weight.length; k++) {
                double wz = weight[k];
                int bz = gz + k - r;
                for (int j = 0; j < weight.length; j++) {
                    double wyz = weight[j] * wz;
                    int by = gy + j - r;
                    double row = 0.0;
                    for (int i = 0; i < weight.length; i++) {
                        if (cavityVolume.contains(BlockPos.asLong(gx + i - r, by, bz))) {
                            row += weight[i];
                        }
                    }
                    density += row * wyz;
                }
            }
            float raw = (float) ((density - 0.5) * scaleFactor - inset);

            int solidCount = 0;
            for (int dz = 0; dz <= 1; dz++) {
                int bz = gz - dz;
                for (int dy = 0; dy <= 1; dy++) {
                    int by = gy - dy;
                    for (int dx = 0; dx <= 1; dx++) {
                        if (survivingSolid.contains(BlockPos.asLong(gx - dx, by, bz))) {
                            solidCount++;
                        }
                    }
                }
            }
            if (solidCount > 0) {
                float boundaryCap = -0.06f - 0.06f * solidCount;
                return Math.min(raw, boundaryCap);
            }
            return raw;
        };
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
     * 单块暴露坑壁削切球参数。
     *
     * @param centerOffset 削切球心从方块中心沿空腔法线向外偏移的距离（米）
     * @param radius       削切球半径（米）
     */
    public record ScoopParams(float centerOffset, float radius) {
    }
}
