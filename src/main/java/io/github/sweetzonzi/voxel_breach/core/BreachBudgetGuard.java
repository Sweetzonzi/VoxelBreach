package io.github.sweetzonzi.voxel_breach.core;

import io.github.sweetzonzi.voxel_breach.config.VoxelBreachServerConfig;
import net.minecraft.server.level.ServerLevel;
import org.jetbrains.annotations.NotNull;

import java.util.WeakHashMap;

/**
 * 服务端每维度单 tick 雕刻预算守卫（仅服务端主线程调用）。
 * <p>
 * 仅对极端连环爆炸与高密度齐射做全局每 tick 方块上限兜底，不对单方块高频命中做冷却丢弃，
 * 以确保霰弹枪同 tick 弹群、1200 RPM 高射速武器与 20 Hz 连续光束均可完整雕刻。
 */
public final class BreachBudgetGuard {

    private static final WeakHashMap<ServerLevel, DimensionState> STATES = new WeakHashMap<>();

    private static final class DimensionState {
        long currentTick = Long.MIN_VALUE;
        int usedBlocksThisTick = 0;

        void syncTick(long gameTime) {
            if (currentTick != gameTime) {
                currentTick = gameTime;
                usedBlocksThisTick = 0;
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
     * 维度卸载时释放对应维度的预算状态表。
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
