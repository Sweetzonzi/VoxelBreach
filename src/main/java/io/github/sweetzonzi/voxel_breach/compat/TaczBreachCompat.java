package io.github.sweetzonzi.voxel_breach.compat;

import io.github.sweetzonzi.voxel_breach.VoxelBreach;
import io.github.sweetzonzi.voxel_breach.config.VoxelBreachServerConfig;
import io.github.sweetzonzi.voxel_breach.core.BreachBudgetGuard;
import io.github.sweetzonzi.voxel_breach.core.BreachCarveHelper;
import io.github.sweetzonzi.voxel_carve.api.TerrainVoxelDamage;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.EventPriority;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/**
 * TaCZ（Timeless and Classics Zero，1.20.1）纯事件软兼容模块（零 Mixin、零编译期硬依赖）。
 * <p>
 * 监听 {@code com.tacz.guns.api.event.server.AmmoHitBlockEvent}，按距离衰减后的子弹伤害与飞行速度
 * 为不同口径枪械生成差异化的微体素弹孔；若同时安装了 {@code tacz_ballistic} 且未开启强制覆写则自动礼让。
 * TaCZ 爆炸弹药走标准 Forge {@code ExplosionEvent.Detonate}，自动由 {@link VanillaBreachHandler} 承接。
 */
public final class TaczBreachCompat {

    private static volatile boolean registered = false;
    private static volatile boolean yieldedToBallistic = false;

    private static Class<?> bulletClass;
    private static MethodHandle mhGetLevel;
    private static MethodHandle mhGetHitResult;
    private static MethodHandle mhGetState;
    private static MethodHandle mhGetAmmo;
    private static MethodHandle mhGetDamage;

    private TaczBreachCompat() {
    }

    /**
     * 在检测到 {@code tacz} 加载时动态绑定并注册事件监听。
     *
     * @param taczBallisticLoaded 是否同时检测到 {@code tacz_ballistic}
     */
    @SuppressWarnings("unchecked")
    public static void tryRegister(boolean taczBallisticLoaded) {
        if (registered) return;
        yieldedToBallistic = taczBallisticLoaded;
        try {
            Class<?> rawEventClass = Class.forName("com.tacz.guns.api.event.server.AmmoHitBlockEvent");
            if (!Event.class.isAssignableFrom(rawEventClass)) return;
            bulletClass = Class.forName("com.tacz.guns.entity.EntityKineticBullet");

            MethodHandles.Lookup lookup = MethodHandles.publicLookup();
            mhGetLevel = lookup.findVirtual(rawEventClass, "getLevel", MethodType.methodType(Level.class));
            mhGetHitResult = lookup.findVirtual(rawEventClass, "getHitResult", MethodType.methodType(BlockHitResult.class));
            mhGetState = lookup.findVirtual(rawEventClass, "getState", MethodType.methodType(BlockState.class));
            mhGetAmmo = lookup.findVirtual(rawEventClass, "getAmmo", MethodType.methodType(bulletClass));
            mhGetDamage = lookup.findVirtual(bulletClass, "getDamage", MethodType.methodType(float.class, Vec3.class));

            Class<? extends Event> eventClass = (Class<? extends Event>) rawEventClass;
            MinecraftForge.EVENT_BUS.addListener(EventPriority.LOWEST, false, eventClass, TaczBreachCompat::onAmmoHitBlock);
            registered = true;

            if (taczBallisticLoaded) {
                VoxelBreach.LOGGER.info("Detected tacz_ballistic: VoxelBreach TaCZ module will auto-yield unless forceWithTaczBallistic=true.");
            } else {
                VoxelBreach.LOGGER.info("Registered VoxelBreach TaCZ soft compatibility (AmmoHitBlockEvent).");
            }
        } catch (Throwable t) {
            VoxelBreach.LOGGER.warn("Failed to bind TaCZ soft compatibility; skipping TaCZ module: {}", t.toString());
        }
    }

    /**
     * 判断投射物是否为 TaCZ 的 {@code EntityKineticBullet}（供原版处理器跳过重复处理）。
     */
    public static boolean isTaczBullet(Projectile projectile) {
        Class<?> cls = bulletClass;
        return cls != null && cls.isInstance(projectile);
    }

    private static void onAmmoHitBlock(Event event) {
        if (!VoxelBreachServerConfig.isTaczEnabled()) return;
        if (yieldedToBallistic && !VoxelBreachServerConfig.isTaczForceWithBallistic()) return;
        if (!TerrainVoxelDamage.isEnabled()) return;

        try {
            Level rawLevel = (Level) mhGetLevel.invoke(event);
            if (!(rawLevel instanceof ServerLevel level)) return;
            BlockHitResult hit = (BlockHitResult) mhGetHitResult.invoke(event);
            BlockState state = (BlockState) mhGetState.invoke(event);
            Object ammo = mhGetAmmo.invoke(event);
            if (hit == null || state == null || ammo == null) return;

            BlockPos pos = hit.getBlockPos();
            if (!TerrainVoxelDamage.isBlockCarvable(level, pos, state)) return;

            Vec3 hitLoc = hit.getLocation();
            float damage = Math.max(1.0f, (float) mhGetDamage.invoke(ammo, hitLoc));
            Vec3 velocity = (ammo instanceof Projectile proj) ? proj.getDeltaMovement() : Vec3.ZERO;
            float scale = VoxelBreachServerConfig.taczRadiusScale();

            if (damage < 20.0f) {
                if (!BreachBudgetGuard.tryAcquireLightHit(level, pos)) return;
            } else {
                if (BreachBudgetGuard.acquireBlockBudget(level, 2) <= 0) return;
            }

            float entryRadius;
            float exitRadius;
            float depth;
            float scorch;
            float heat;

            if (damage < 8.0f) {
                // 手枪 / 冲锋枪 / 霰弹单粒：细小冷动能弹孔
                entryRadius = 0.045f * scale;
                exitRadius = 0.050f * scale;
                depth = 0.28f;
                scorch = 0f;
                heat = 0f;
            } else if (damage < 22.0f) {
                // 步枪 / 机枪：清晰穿透孔，轻微烟熏
                float t = (damage - 8.0f) / 14.0f;
                entryRadius = (0.052f + 0.026f * t) * scale;
                exitRadius = (0.064f + 0.036f * t) * scale;
                depth = 0.48f + 0.42f * t;
                scorch = 0.06f + 0.16f * t;
                heat = 0f;
            } else {
                // 重狙 / 反器材步枪（.50 BMG 等）：锥形穿透孔 + 焦黑 + 轻微余温
                float t = Math.min(1.0f, (damage - 22.0f) / 40.0f);
                entryRadius = (0.082f + 0.045f * t) * scale;
                exitRadius = (0.110f + 0.070f * t) * scale;
                depth = 0.92f + 0.68f * t;
                scorch = 0.24f + 0.28f * t;
                heat = 0.22f + 0.38f * t;
            }

            BreachCarveHelper.carveProjectilePenetration(
                level, pos, state, hitLoc, velocity, hit.getDirection(),
                entryRadius, exitRadius, depth, 0.30f, scorch, heat
            );
        } catch (Throwable t) {
            VoxelBreach.LOGGER.debug("Error handling TaCZ AmmoHitBlockEvent: {}", t.toString());
        }
    }
}
