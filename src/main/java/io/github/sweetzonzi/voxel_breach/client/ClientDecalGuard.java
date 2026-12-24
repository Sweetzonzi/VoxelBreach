package io.github.sweetzonzi.voxel_breach.client;

import io.github.sweetzonzi.voxel_carve.api.TerrainVoxelDamage;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import org.jetbrains.annotations.Nullable;

/**
 * 客户端弹孔贴图抑制守卫（供 SBW / TaCZ 可选专属 Mixin 调用）。
 * <p>
 * 仅当弹孔粒子所附着的方块存在 {@code VoxelCarve} 微体素空洞时才抑制平面弹孔贴图，
 * 避免黑方块贴图遮挡真实的 16×16×16 立体弹孔；基岩、黑名单或未雕掉体素的方块照常显示原贴图。
 */
public final class ClientDecalGuard {

    private ClientDecalGuard() {
    }

    /**
     * 判断位于 {@code (x, y, z)} 表面的弹孔粒子附着方块是否已被雕刻出微体素空洞。
     *
     * @param level 客户端世界
     * @param x     粒子世界 X 坐标
     * @param y     粒子世界 Y 坐标
     * @param z     粒子世界 Z 坐标
     * @return 附着方块存在微体素损伤时返回 {@code true}（应隐藏/移除弹孔贴图）
     */
    public static boolean shouldSuppressDecal(@Nullable ClientLevel level, double x, double y, double z) {
        if (level == null || !TerrainVoxelDamage.isEnabled()) return false;
        int bx = (int) Math.floor(x);
        int by = (int) Math.floor(y);
        int bz = (int) Math.floor(z);
        if (TerrainVoxelDamage.hasDamage(level, new BlockPos(bx, by, bz))) {
            return true;
        }
        // 弹孔粒子贴在方块表面外侧 ~0.001~0.02 格处，沿贴近的整格面再向内探测一格
        double fx = x - bx;
        double fy = y - by;
        double fz = z - bz;
        if (fx < 0.05 && TerrainVoxelDamage.hasDamage(level, new BlockPos(bx - 1, by, bz))) return true;
        if (fx > 0.95 && TerrainVoxelDamage.hasDamage(level, new BlockPos(bx + 1, by, bz))) return true;
        if (fy < 0.05 && TerrainVoxelDamage.hasDamage(level, new BlockPos(bx, by - 1, bz))) return true;
        if (fy > 0.95 && TerrainVoxelDamage.hasDamage(level, new BlockPos(bx, by + 1, bz))) return true;
        if (fz < 0.05 && TerrainVoxelDamage.hasDamage(level, new BlockPos(bx, by, bz - 1))) return true;
        return fz > 0.95 && TerrainVoxelDamage.hasDamage(level, new BlockPos(bx, by, bz + 1));
    }
}
