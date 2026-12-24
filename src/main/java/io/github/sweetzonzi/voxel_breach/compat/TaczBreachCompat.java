package io.github.sweetzonzi.voxel_breach.compat;

import io.github.sweetzonzi.voxel_breach.VoxelBreach;
import io.github.sweetzonzi.voxel_breach.config.VoxelBreachServerConfig;
import io.github.sweetzonzi.voxel_breach.core.BreachBudgetGuard;
import io.github.sweetzonzi.voxel_breach.core.BreachDamageCurve;
import io.github.sweetzonzi.voxel_breach.core.ProjectilePenetrationHandler;
import io.github.sweetzonzi.voxel_carve.api.TerrainVoxelDamage;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.ICancellableEvent;
import net.neoforged.fml.LogicalSide;
import net.neoforged.neoforge.common.NeoForge;
import org.jetbrains.annotations.Nullable;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/**
 * TaCZ（Timeless and Classics Zero，1.21.1 NeoForge）纯事件软兼容模块（零 Mixin、零编译期硬依赖）。
 * <ul>
 *     <li>监听 {@code com.tacz.guns.api.event.server.AmmoHitBlockEvent}，经由 {@link ProjectilePenetrationHandler}
 *         评估真实微体素厚度与剩余穿透能力：击穿时取消命中事件、重定位至出口处并衰减速度继续飞行；
 *         未击穿时雕刻盲孔并允许子弹按原逻辑停止或引爆；</li>
 *     <li>监听 {@code com.tacz.guns.api.event.common.EntityHurtByGunEvent$Pre}，在不覆写 TaCZ 内部
 *         {@code shotDamageMultiplier} / {@code damageModifier} 的前提下，按累计穿透保留率缩放穿墙后的实体伤害；</li>
 *     <li>若同时安装了 {@code tacz_ballistic} 且未开启强制覆写则自动礼让；爆炸弹药仍走 {@code ExplosionEvent.Detonate}。</li>
 * </ul>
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

    // EntityHurtByGunEvent$Pre（用于按累计穿透保留率缩放实体伤害）
    private static @Nullable MethodHandle mhHurtGetSide;
    private static @Nullable MethodHandle mhHurtGetBullet;
    private static @Nullable MethodHandle mhHurtGetBaseAmount;
    private static @Nullable MethodHandle mhHurtSetBaseAmount;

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
            NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, false, eventClass, TaczBreachCompat::onAmmoHitBlock);

            boolean hurtBound = tryBindHurtEvent(lookup);
            registered = true;

            if (taczBallisticLoaded) {
                VoxelBreach.LOGGER.info("Detected tacz_ballistic: VoxelBreach TaCZ module will auto-yield unless taczForceWithBallistic=true.");
            } else {
                VoxelBreach.LOGGER.info("Registered VoxelBreach TaCZ soft compatibility (AmmoHitBlockEvent, EntityHurtPre={}).", hurtBound);
            }
        } catch (Throwable t) {
            VoxelBreach.LOGGER.warn("Failed to bind TaCZ soft compatibility; skipping TaCZ module: {}", t.toString());
        }
    }

    @SuppressWarnings("unchecked")
    private static boolean tryBindHurtEvent(MethodHandles.Lookup lookup) {
        try {
            Class<?> hurtPreClass = Class.forName("com.tacz.guns.api.event.common.EntityHurtByGunEvent$Pre");
            if (!Event.class.isAssignableFrom(hurtPreClass)) return false;
            mhHurtGetSide = lookup.findVirtual(hurtPreClass, "getLogicalSide", MethodType.methodType(LogicalSide.class));
            mhHurtGetBullet = lookup.findVirtual(hurtPreClass, "getBullet", MethodType.methodType(Entity.class));
            mhHurtGetBaseAmount = lookup.findVirtual(hurtPreClass, "getBaseAmount", MethodType.methodType(float.class));
            mhHurtSetBaseAmount = lookup.findVirtual(hurtPreClass, "setBaseAmount", MethodType.methodType(void.class, float.class));

            Class<? extends Event> hurtEventClass = (Class<? extends Event>) hurtPreClass;
            NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, hurtEventClass, TaczBreachCompat::onEntityHurtByGunPre);
            return true;
        } catch (Throwable t) {
            VoxelBreach.LOGGER.warn("Failed to bind TaCZ EntityHurtByGunEvent.Pre; wall-bang damage attenuation disabled: {}", t.toString());
            return false;
        }
    }

    /**
     * 判断投射物是否为 TaCZ 的 {@code EntityKineticBullet}（供原版处理器跳过重复处理）。
     *
     * @param projectile 投射物实体
     * @return 是否为 TaCZ 弹丸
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
            if (hit == null || state == null || !(ammo instanceof Projectile bullet)) return;

            BlockPos pos = hit.getBlockPos();
            if (!TerrainVoxelDamage.isBlockCarvable(level, pos, state)) return;

            Vec3 hitLoc = hit.getLocation();
            float rawDamage = Math.max(1.0f, (float) mhGetDamage.invoke(ammo, hitLoc));
            float effectiveDamage = BreachDamageCurve.normalizeDamage(rawDamage, VoxelBreachServerConfig.projectileDamageScale());
            Vec3 velocity = bullet.getDeltaMovement();

            boolean canCarve = BreachBudgetGuard.acquireBlockBudget(level, effectiveDamage < 20.0f ? 1 : 2) > 0;
            boolean allowThrough = VoxelBreachServerConfig.isPenetrationEnabled()
                && event instanceof ICancellableEvent
                && mhHurtSetBaseAmount != null;

            ProjectilePenetrationHandler.Outcome outcome = ProjectilePenetrationHandler.evaluateAndCarve(
                level, bullet, pos, state, hitLoc, velocity, hit.getDirection(),
                effectiveDamage, false, false, allowThrough, canCarve
            );
            if (outcome.penetrated() && outcome.exitPoint() != null && outcome.newVelocity() != null) {
                // EntityKineticBullet.tick() 在 onBulletTick() 返回后执行 setPos(pos + getDeltaMovement())
                // 先设置新速度，再将位置回退一个新速度步长，本 tick 结束时恰好落在 exitPoint
                Vec3 newVel = outcome.newVelocity();
                bullet.setDeltaMovement(newVel);
                bullet.setPos(outcome.exitPoint().subtract(newVel));
                ((ICancellableEvent) event).setCanceled(true);
            }
        } catch (Throwable t) {
            VoxelBreach.LOGGER.debug("Error handling TaCZ AmmoHitBlockEvent: {}", t.toString());
        }
    }

    private static void onEntityHurtByGunPre(Event event) {
        if (!VoxelBreachServerConfig.isTaczEnabled()) return;
        if (yieldedToBallistic && !VoxelBreachServerConfig.isTaczForceWithBallistic()) return;
        if (mhHurtGetSide == null || mhHurtGetBullet == null || mhHurtGetBaseAmount == null || mhHurtSetBaseAmount == null) {
            return;
        }
        try {
            LogicalSide side = (LogicalSide) mhHurtGetSide.invoke(event);
            if (side == null || !side.isServer()) return;
            Entity bullet = (Entity) mhHurtGetBullet.invoke(event);
            float retention = ProjectilePenetrationHandler.getDamageRetention(bullet);
            if (retention >= 0.999f) return;
            float baseAmount = (float) mhHurtGetBaseAmount.invoke(event);
            if (baseAmount > 0f) {
                mhHurtSetBaseAmount.invoke(event, baseAmount * retention);
            }
        } catch (Throwable t) {
            VoxelBreach.LOGGER.debug("Error scaling TaCZ wall-bang damage in EntityHurtByGunEvent.Pre: {}", t.toString());
        }
    }
}
