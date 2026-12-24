package io.github.sweetzonzi.voxel_breach.core;

import io.github.sweetzonzi.voxel_breach.config.VoxelBreachServerConfig;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import org.jetbrains.annotations.NotNull;

import java.util.WeakHashMap;

/**
 * 服务端每维度单 tick 雕刻预算与同方块高频命中节流守卫（仅服务端主线程调用）。
 * <p>
 * 用于平滑超高射速机炮扫射与大型连环爆炸时的服务端与客户端重烘焙压力。
 */
public final class BreachBudgetGuard {

    private static final int MAX_COOLDOWN_ENTRIES = 2048;
    private static final WeakHashMap<ServerLevel, DimensionState> STATES = new WeakHashMap<>();

    private static final class DimensionState {
        long currentTick = Long.MIN_VALUE;
        int usedBlocksThisTick = 0;
        final Long2LongOpenHashMap lastLightHitTick = new Long2LongOpenHashMap(256);

        DimensionState() {
            lastLightHitTick.defaultReturnValue(Long.MIN_VALUE);
        }

        void syncTick(long gameTime) {
            if (currentTick != gameTime) {
                currentTick = gameTime;
                usedBlocksThisTick = 0;
                if (lastLightHitTick.size() > MAX_COOLDOWN_ENTRIES) {
                    lastLightHitTick.clear();
                }
            }
        }
    }

    private BreachBudgetGuard() {
    }

    /**
     * 申请本 tick 最多 {@code requestedBlocks} 个方块的雕刻配额。
     *
     * @param level           目标服务端世界
     * @param requestedBlocks 期望雕刻的方块数（{@code >= 1}）
     * @return 实际获批的方块配额（{@code 0..requestedBlocks}）
     */
    public static int acquireBlockBudget(@NotNull ServerLevel level, int requestedBlocks) {
        return acquireBlockBudget(level, requestedBlocks, VoxelBreachServerConfig.maxCarvedBlocksPerTick());
    }

    /**
     * 按显式预算上限申请本 tick 雕刻配额（便于测试）。
     */
    public static int acquireBlockBudget(@NotNull ServerLevel level, int requestedBlocks, int maxPerTick) {
        if (requestedBlocks <= 0 || maxPerTick <= 0) return 0;
        DimensionState st = getState(level);
        st.syncTick(level.getGameTime());
        int remaining = maxPerTick - st.usedBlocksThisTick;
        if (remaining <= 0) return 0;
        int granted = Math.min(remaining, requestedBlocks);
        st.usedBlocksThisTick += granted;
        return granted;
    }

    /**
     * 针对轻武器高频连发进行单方块冷却判定：若同一方块在冷却窗口内已雕刻过则跳过。
     *
     * @param level 目标服务端世界
     * @param pos   命中方块坐标
     * @return {@code true} 表示允许本次轻武器雕刻；{@code false} 表示处于冷却期应跳过
     */
    public static boolean tryAcquireLightHit(@NotNull ServerLevel level, @NotNull BlockPos pos) {
        int cooldown = VoxelBreachServerConfig.sameBlockHitCooldownTicks();
        int maxPerTick = VoxelBreachServerConfig.maxCarvedBlocksPerTick();
        return tryAcquireLightHit(level, pos.asLong(), cooldown, maxPerTick);
    }

    /**
     * 轻武器冷却 + 预算判定内部实现（零装箱）。
     */
    public static boolean tryAcquireLightHit(
        @NotNull ServerLevel level, long posKey, int cooldownTicks, int maxPerTick
    ) {
        DimensionState st = getState(level);
        long now = level.getGameTime();
        st.syncTick(now);
        if (cooldownTicks > 0) {
            long prev = st.lastLightHitTick.get(posKey);
            if (prev != Long.MIN_VALUE && (now - prev) < cooldownTicks) {
                return false;
            }
        }
        if (st.usedBlocksThisTick >= maxPerTick) {
            return false;
        }
        st.usedBlocksThisTick++;
        if (cooldownTicks > 0) {
            st.lastLightHitTick.put(posKey, now);
        }
        return true;
    }

    /**
     * 维度卸载时释放对应维度的节流状态表。
     *
     * @param level 卸载的服务端世界
     */
    public static void clear(@NotNull ServerLevel level) {
        STATES.remove(level);
    }

    private static DimensionState getState(ServerLevel level) {
        DimensionState st = STATES.get(level);
        if (st == null) {
            st = new DimensionState();
            STATES.put(level, st);
        }
        return st;
    }
}
