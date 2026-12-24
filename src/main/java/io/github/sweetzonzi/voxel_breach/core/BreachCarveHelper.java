package io.github.sweetzonzi.voxel_breach.core;

import io.github.sweetzonzi.voxel_breach.config.VoxelBreachServerConfig;
import io.github.sweetzonzi.voxel_carve.api.TerrainVoxelDamage;
import io.github.sweetzonzi.voxel_carve.api.VoxelCarveProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.NotNull;

/**
 * 投射物命中雕刻辅助工具（封装入射方向归一化、表皮弹坑与穿透锥孔）。
 */
public final class BreachCarveHelper {

    private BreachCarveHelper() {
    }

    /**
     * 在命中点沿入射方向切出一个微体素通道或锥孔（适合枪弹、机炮与穿甲弹）。
     *
     * @param level       服务端世界
     * @param pos         命中的主方块坐标
     * @param state       主方块状态
     * @param hitLocation 命中点世界坐标
     * @param velocity    弹体速度向量（零向量时自动退化为法线反方向）
     * @param hitFace     命中方块面
     * @param entryRadius 入口截面半径（米）
     * @param exitRadius  出口截面半径（米）
     * @param depth       沿入射方向的钻入深度（米）
     * @param roughness   边缘毛刺强度
     * @param scorch      焦黑强度
     * @param heat        红热强度
     */
    public static void carveProjectilePenetration(
        @NotNull ServerLevel level,
        @NotNull BlockPos pos,
        @NotNull BlockState state,
        @NotNull Vec3 hitLocation,
        @NotNull Vec3 velocity,
        @NotNull Direction hitFace,
        float entryRadius,
        float exitRadius,
        float depth,
        float roughness,
        float scorch,
        float heat
    ) {
        if (!TerrainVoxelDamage.isEnabled()) return;
        if (!TerrainVoxelDamage.isBlockCarvable(level, pos, state)) return;

        float matRadius = BreachMaterialHelper.radiusMultiplier(level, pos, state);
        float matDepth = BreachMaterialHelper.depthMultiplier(level, pos, state);
        if (matRadius <= 0f || matDepth <= 0f) return;

        Vec3 dir = velocity.lengthSqr() > 1e-6
            ? velocity.normalize()
            : new Vec3(-hitFace.getStepX(), -hitFace.getStepY(), -hitFace.getStepZ());

        float effEntry = Math.max(0.032f, entryRadius * matRadius);
        float effExit = Math.max(effEntry, exitRadius * matRadius);
        float effDepth = Math.max(0.12f, Math.min(2.6f, depth * matDepth));
        Vec3 start = hitLocation.subtract(dir.scale(0.04));
        Vec3 end = hitLocation.add(dir.scale(effDepth));
        carveSegmentInternal(level, pos, state, hitLocation, start, end, effEntry, effExit, roughness, scorch, heat);
    }

    /**
     * 按显式起止世界坐标沿弹道切出一个微体素通道或截锥孔（供穿透控制器精确限定单方块内起止点）。
     *
     * @param level       服务端世界
     * @param pos         命中的主方块坐标
     * @param state       主方块状态
     * @param hitLocation 原始命中点世界坐标（用于随机种子）
     * @param start       雕刻起点世界坐标
     * @param end         雕刻终点世界坐标
     * @param entryRadius 入口截面半径（米，未乘材质倍率）
     * @param exitRadius  出口截面半径（米，未乘材质倍率）
     * @param roughness   边缘毛刺强度
     * @param scorch      焦黑强度
     * @param heat        红热强度
     */
    public static void carveProjectileSegment(
        @NotNull ServerLevel level,
        @NotNull BlockPos pos,
        @NotNull BlockState state,
        @NotNull Vec3 hitLocation,
        @NotNull Vec3 start,
        @NotNull Vec3 end,
        float entryRadius,
        float exitRadius,
        float roughness,
        float scorch,
        float heat
    ) {
        if (!TerrainVoxelDamage.isEnabled()) return;
        if (!TerrainVoxelDamage.isBlockCarvable(level, pos, state)) return;

        float matRadius = BreachMaterialHelper.radiusMultiplier(level, pos, state);
        if (matRadius <= 0f) return;

        float effEntry = Math.max(0.032f, entryRadius * matRadius);
        float effExit = Math.max(effEntry, exitRadius * matRadius);
        carveSegmentInternal(level, pos, state, hitLocation, start, end, effEntry, effExit, roughness, scorch, heat);
    }

    private static void carveSegmentInternal(
        ServerLevel level,
        BlockPos pos,
        BlockState state,
        Vec3 hitLocation,
        Vec3 start,
        Vec3 end,
        float effEntry,
        float effExit,
        float roughness,
        float scorch,
        float heat
    ) {
        float effScorch = BreachMaterialHelper.adjustScorchForMaterial(state, scorch);
        float effHeat = BreachMaterialHelper.adjustHeatForMaterial(state, heat);
        int seed = computeSeed(pos, hitLocation, level.getGameTime());

        VoxelCarveProfile profile = VoxelCarveProfile.rough(roughness, seed)
            .withScorch(effScorch)
            .withHeat(effHeat)
            .withSurface(BreachMaterialHelper.resolveSurfaceStyle(state, VoxelBreachServerConfig.projectileSurfaceStyle()));

        if (Math.abs(effExit - effEntry) < 0.01f) {
            TerrainVoxelDamage.carveTunnel(level, start, end, effEntry, profile);
        } else {
            TerrainVoxelDamage.carveCone(level, start, end, effEntry, effExit, profile);
        }
    }

    /**
     * 在命中点切出球形弹坑（适合低穿透表皮擦痕、火球灼烧坑与高爆破片）。
     */
    public static void carveImpactSphere(
        @NotNull ServerLevel level,
        @NotNull BlockPos pos,
        @NotNull BlockState state,
        @NotNull Vec3 hitLocation,
        float baseRadius,
        float roughness,
        float scorch,
        float heat,
        boolean singleBlockOnly
    ) {
        if (!TerrainVoxelDamage.isEnabled()) return;
        if (!TerrainVoxelDamage.isBlockCarvable(level, pos, state)) return;

        float matRadius = BreachMaterialHelper.radiusMultiplier(level, pos, state);
        if (matRadius <= 0f) return;
        float effRadius = Math.max(0.032f, baseRadius * matRadius);
        float effScorch = BreachMaterialHelper.adjustScorchForMaterial(state, scorch);
        float effHeat = BreachMaterialHelper.adjustHeatForMaterial(state, heat);
        int seed = computeSeed(pos, hitLocation, level.getGameTime());

        VoxelCarveProfile profile = VoxelCarveProfile.rough(roughness, seed)
            .withScorch(effScorch)
            .withHeat(effHeat)
            .withSurface(BreachMaterialHelper.resolveSurfaceStyle(state, VoxelBreachServerConfig.projectileSurfaceStyle()));

        if (singleBlockOnly) {
            TerrainVoxelDamage.carveSphereInBlock(level, pos, hitLocation, effRadius, profile);
        } else {
            TerrainVoxelDamage.carveSphere(level, hitLocation, effRadius, profile);
        }
    }

    /**
     * 沿激光/高能光束方向切出低毛刺平滑炽热烧蚀孔（使用 {@link VoxelSurfaceStyle#STANDARD}，与动能崩裂孔区分质感）。
     *
     * @param level       服务端世界
     * @param pos         命中主方块坐标
     * @param state       主方块状态
     * @param hitLocation 命中点世界坐标
     * @param direction   光束方向（已归一化或非零向量）
     * @param radius      基础烧蚀半径（米）
     * @param depth       基础烧蚀深度（米）
     */
    public static void carveLaserBeam(
        @NotNull ServerLevel level,
        @NotNull BlockPos pos,
        @NotNull BlockState state,
        @NotNull Vec3 hitLocation,
        @NotNull Vec3 direction,
        float radius,
        float depth
    ) {
        if (!TerrainVoxelDamage.isEnabled()) return;
        if (!TerrainVoxelDamage.isBlockCarvable(level, pos, state)) return;
        if (direction.lengthSqr() <= 1e-6) return;

        float matRadius = BreachMaterialHelper.radiusMultiplier(level, pos, state);
        float matDepth = BreachMaterialHelper.depthMultiplier(level, pos, state);
        if (matRadius <= 0f || matDepth <= 0f) return;

        Vec3 dir = direction.normalize();
        float effRadius = Math.max(0.032f, radius * matRadius);
        float effDepth = Math.max(0.09f, Math.min(2.4f, depth * matDepth));
        float effScorch = BreachMaterialHelper.adjustScorchForMaterial(state, 0.85f);
        float effHeat = BreachMaterialHelper.adjustHeatForMaterial(state, 1.0f);
        int seed = computeSeed(pos, hitLocation, level.getGameTime());

        VoxelCarveProfile profile = VoxelCarveProfile.rough(0.08f, seed)
            .withScorch(effScorch)
            .withHeat(effHeat)
            .withSurface(io.github.sweetzonzi.voxel_carve.api.VoxelSurfaceStyle.STANDARD);

        Vec3 start = hitLocation.subtract(dir.scale(0.03));
        Vec3 end = hitLocation.add(dir.scale(effDepth));
        TerrainVoxelDamage.carveTunnel(level, start, end, effRadius, profile);
    }

    /**
     * 按显式起止世界坐标雕刻平滑炽热激光段（供光束穿墙逐块烧蚀与连续扫射熔沟使用）。
     *
     * @param level       服务端世界
     * @param pos         参考方块坐标（用于材质半径/热效修正与随机种子）
     * @param state       参考方块状态
     * @param hitLocation 原始命中点世界坐标
     * @param start       雕刻起点世界坐标
     * @param end         雕刻终点世界坐标
     * @param radius      基础烧蚀半径（米，未乘材质倍率）
     */
    public static void carveLaserSegment(
        @NotNull ServerLevel level,
        @NotNull BlockPos pos,
        @NotNull BlockState state,
        @NotNull Vec3 hitLocation,
        @NotNull Vec3 start,
        @NotNull Vec3 end,
        float radius
    ) {
        if (!TerrainVoxelDamage.isEnabled()) return;
        if (!TerrainVoxelDamage.isBlockCarvable(level, pos, state)) return;

        float matRadius = BreachMaterialHelper.radiusMultiplier(level, pos, state);
        if (matRadius <= 0f) return;

        float effRadius = Math.max(0.032f, radius * matRadius);
        float effScorch = BreachMaterialHelper.adjustScorchForMaterial(state, 0.85f);
        float effHeat = BreachMaterialHelper.adjustHeatForMaterial(state, 1.0f);
        int seed = computeSeed(pos, hitLocation, level.getGameTime());

        VoxelCarveProfile profile = VoxelCarveProfile.rough(0.08f, seed)
            .withScorch(effScorch)
            .withHeat(effHeat)
            .withSurface(io.github.sweetzonzi.voxel_carve.api.VoxelSurfaceStyle.STANDARD);

        TerrainVoxelDamage.carveTunnel(level, start, end, effRadius, profile);
    }

    private static int computeSeed(BlockPos pos, Vec3 hit, long gameTime) {
        long h = pos.asLong() * 31L
            + Double.doubleToLongBits(hit.x) * 17L
            + Double.doubleToLongBits(hit.z) * 131L
            + gameTime;
        return (int) (h ^ (h >>> 32));
    }
}
