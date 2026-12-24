package io.github.sweetzonzi.voxel_breach.compat;

import io.github.sweetzonzi.voxel_breach.VoxelBreach;
import io.github.sweetzonzi.voxel_breach.config.VoxelBreachServerConfig;
import io.github.sweetzonzi.voxel_breach.core.BreachBudgetGuard;
import io.github.sweetzonzi.voxel_breach.core.BreachCarveHelper;
import io.github.sweetzonzi.voxel_breach.core.BreachDamageCurve;
import io.github.sweetzonzi.voxel_breach.core.ExplosionRimCarver;
import io.github.sweetzonzi.voxel_carve.api.TerrainVoxelDamage;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.ModConfigSpec;
import net.neoforged.neoforge.common.NeoForge;
import org.jetbrains.annotations.Nullable;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;

/**
 * SuperbWarfare（SBW，1.21.1 NeoForge）纯事件软兼容模块（零 Mixin、零编译期硬依赖）。
 * <ul>
 *     <li>通过 {@code com.atsuishio.superbwarfare.api.event.ProjectileHitEvent$HitBlock} 捕获所有 SBW 枪弹、
 *         机炮、穿甲弹与火箭弹的方块命中，并经由统一的 {@link BreachDamageCurve} 换算为微体素弹孔；</li>
 *     <li>按版本自动探测属性来源：优先 {@code IBulletProperties}（新版），其次 {@code ProjectileEntity}
 *         （{@code getDamage} / {@code isPenetrating}）与 {@code FastThrowableProjectile}
 *         （{@code damage} / {@code explosionRadius}，覆盖 {@code 0.8.9-snapshot}），最后优雅回退；</li>
 *     <li>通过 {@link #tryHandleExplosion} 在 {@code ExplosionEvent.Detonate} 中识别 {@code CustomExplosion}：
 *         若 {@code toBlow} 非空走边界壳雕刻；若 {@code toBlow} 已清空则直接按 MC 1.21.1 原生 {@code explosion.radius()}
 *         沿已炸出的空气-实心坑壁雕刻焦黑红热弹坑边缘。</li>
 * </ul>
 */
public final class SbwBreachCompat {

    private static volatile boolean registered = false;

    private static Class<?> hitBlockEventClass;
    private static MethodHandle mhHitGetPos;
    private static MethodHandle mhHitGetState;
    private static MethodHandle mhHitGetFace;
    private static MethodHandle mhHitGetProjectile;
    private static MethodHandle mhHitGetHitVec;

    // 路径 A：IBulletProperties（0.8.9.2+ / 0.8.10+）
    private static @Nullable Class<?> bulletPropsClass;
    private static @Nullable MethodHandle mhPropsDamage;
    private static @Nullable MethodHandle mhPropsExplosionRadius;
    private static @Nullable MethodHandle mhPropsPenetrating;
    private static @Nullable MethodHandle mhPropsFireLevel;
    private static @Nullable MethodHandle mhPropsDragonBreath;

    // 路径 B：ProjectileEntity（1.21.1 0.8.9-snapshot 枪弹基类）
    private static @Nullable Class<?> projectileEntityClass;
    private static @Nullable MethodHandle mhProjGetDamage;
    private static @Nullable MethodHandle mhProjIsPenetrating;

    // 路径 C：FastThrowableProjectile（1.21.1 0.8.9-snapshot 炮弹/火箭弹基类）
    private static @Nullable Class<?> fastThrowableClass;
    private static @Nullable MethodHandle mhFastGetDamage;
    private static @Nullable MethodHandle mhFastGetExplosionRadius;

    private static @Nullable Class<?> customExplosionClass;
    private static volatile boolean explosionConfigResolved = false;
    private static @Nullable ModConfigSpec.BooleanValue sbwExplosionDestroyConfig;

    private SbwBreachCompat() {
    }

    /**
     * 在检测到 {@code superbwarfare} 加载时动态绑定并注册事件监听。
     */
    @SuppressWarnings("unchecked")
    public static void tryRegister() {
        if (registered) return;
        try {
            MethodHandles.Lookup lookup = MethodHandles.publicLookup();
            hitBlockEventClass = Class.forName("com.atsuishio.superbwarfare.api.event.ProjectileHitEvent$HitBlock");
            if (!Event.class.isAssignableFrom(hitBlockEventClass)) return;

            mhHitGetPos = lookup.findVirtual(hitBlockEventClass, "getPos", MethodType.methodType(BlockPos.class));
            mhHitGetState = lookup.findVirtual(hitBlockEventClass, "getState", MethodType.methodType(BlockState.class));
            mhHitGetFace = lookup.findVirtual(hitBlockEventClass, "getFace", MethodType.methodType(Direction.class));
            mhHitGetProjectile = lookup.findVirtual(hitBlockEventClass, "getProjectile", MethodType.methodType(Projectile.class));
            mhHitGetHitVec = lookup.findVirtual(hitBlockEventClass, "getHitVec", MethodType.methodType(Vec3.class));

            bulletPropsClass = tryLoadClass("com.atsuishio.superbwarfare.entity.projectile.IBulletProperties");
            if (bulletPropsClass != null) {
                mhPropsDamage = tryFindVirtual(lookup, bulletPropsClass, "getDamage", float.class);
                mhPropsExplosionRadius = tryFindVirtual(lookup, bulletPropsClass, "getExplosionRadius", float.class);
                mhPropsPenetrating = tryFindVirtual(lookup, bulletPropsClass, "isPenetrating", boolean.class);
                mhPropsFireLevel = tryFindVirtual(lookup, bulletPropsClass, "getFireLevel", int.class);
                mhPropsDragonBreath = tryFindVirtual(lookup, bulletPropsClass, "isDragonBreath", boolean.class);
            }

            projectileEntityClass = tryLoadClass("com.atsuishio.superbwarfare.entity.projectile.ProjectileEntity");
            if (projectileEntityClass != null) {
                mhProjGetDamage = tryFindVirtual(lookup, projectileEntityClass, "getDamage", float.class);
                mhProjIsPenetrating = tryFindVirtual(lookup, projectileEntityClass, "isPenetrating", boolean.class);
            }

            fastThrowableClass = tryLoadClass("com.atsuishio.superbwarfare.entity.projectile.FastThrowableProjectile");
            if (fastThrowableClass != null) {
                mhFastGetDamage = tryFindGetter(lookup, fastThrowableClass, "damage", float.class);
                mhFastGetExplosionRadius = tryFindGetter(lookup, fastThrowableClass, "explosionRadius", float.class);
            }

            customExplosionClass = tryLoadClass("com.atsuishio.superbwarfare.tools.CustomExplosion");

            Class<? extends Event> eventClass = (Class<? extends Event>) hitBlockEventClass;
            NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, false, eventClass, SbwBreachCompat::onProjectileHitBlock);
            registered = true;
            VoxelBreach.LOGGER.info(
                "Registered VoxelBreach SuperbWarfare soft compatibility (IBulletProperties={}, ProjectileEntity={}, FastThrowable={}).",
                bulletPropsClass != null,
                projectileEntityClass != null,
                fastThrowableClass != null
            );
        } catch (Throwable t) {
            VoxelBreach.LOGGER.warn("Failed to bind SuperbWarfare soft compatibility; skipping SBW module: {}", t.toString());
        }
    }

    /**
     * 判断投射物是否来自 SuperbWarfare（供原版处理器跳过重复处理）。
     *
     * @param projectile 投射物实体
     * @return 是否为 SuperbWarfare 投射物
     */
    public static boolean isSbwProjectile(Projectile projectile) {
        if (!registered || projectile == null) return false;
        if (bulletPropsClass != null && bulletPropsClass.isInstance(projectile)) return true;
        if (projectileEntityClass != null && projectileEntityClass.isInstance(projectile)) return true;
        if (fastThrowableClass != null && fastThrowableClass.isInstance(projectile)) return true;
        return projectile.getClass().getName().startsWith("com.atsuishio.superbwarfare.");
    }

    /**
     * 处理 SBW {@code CustomExplosion} 爆炸边缘微体素雕刻。
     *
     * @param level     服务端世界
     * @param explosion 爆炸实例
     * @return {@code true} 表示该爆炸是 SBW {@code CustomExplosion}（已处理或按配置跳过）；{@code false} 表示非 SBW 爆炸
     */
    public static boolean tryHandleExplosion(ServerLevel level, Explosion explosion) {
        Class<?> ceClass = customExplosionClass;
        if (ceClass == null || !ceClass.isInstance(explosion)) return false;
        if (!VoxelBreachServerConfig.isSbwEnabled()) return true;
        if (!explosion.interactsWithBlocks()) return true;
        if (!isSbwExplosionDestroyEnabled()) return true;

        float scale = VoxelBreachServerConfig.explosionRimScale();
        Vec3 origin = explosion.center();
        if (!explosion.getToBlow().isEmpty()) {
            ExplosionRimCarver.peelAndCarveToBlow(level, origin, explosion.getToBlow(), scale);
        } else {
            float radius = explosion.radius();
            if (radius >= 0.75f) {
                ExplosionRimCarver.carveExposedShellAround(level, origin, radius, scale);
            }
        }
        return true;
    }

    private static void onProjectileHitBlock(Event event) {
        if (!VoxelBreachServerConfig.isSbwEnabled()) return;
        if (!TerrainVoxelDamage.isEnabled()) return;

        try {
            Projectile projectile = (Projectile) mhHitGetProjectile.invoke(event);
            if (projectile == null || !(projectile.level() instanceof ServerLevel level)) return;
            BlockPos pos = (BlockPos) mhHitGetPos.invoke(event);
            BlockState state = (BlockState) mhHitGetState.invoke(event);
            Direction face = (Direction) mhHitGetFace.invoke(event);
            Vec3 hitVec = (Vec3) mhHitGetHitVec.invoke(event);
            if (pos == null || state == null || face == null || hitVec == null) return;
            if (!TerrainVoxelDamage.isBlockCarvable(level, pos, state)) return;

            float damage = 10.0f;
            float explosionRadius = 0.0f;
            boolean penetrating = false;
            boolean fiery = false;

            if (bulletPropsClass != null && bulletPropsClass.isInstance(projectile)) {
                if (mhPropsDamage != null) damage = Math.max(1.0f, (float) mhPropsDamage.invoke(projectile));
                if (mhPropsExplosionRadius != null) explosionRadius = Math.max(0f, (float) mhPropsExplosionRadius.invoke(projectile));
                if (mhPropsPenetrating != null) penetrating = (boolean) mhPropsPenetrating.invoke(projectile);
                if (mhPropsFireLevel != null && (int) mhPropsFireLevel.invoke(projectile) > 0) fiery = true;
                if (mhPropsDragonBreath != null && (boolean) mhPropsDragonBreath.invoke(projectile)) fiery = true;
            } else if (projectileEntityClass != null && projectileEntityClass.isInstance(projectile)) {
                if (mhProjGetDamage != null) damage = Math.max(1.0f, (float) mhProjGetDamage.invoke(projectile));
                if (mhProjIsPenetrating != null) penetrating = (boolean) mhProjIsPenetrating.invoke(projectile);
            } else if (fastThrowableClass != null && fastThrowableClass.isInstance(projectile)) {
                if (mhFastGetDamage != null) damage = Math.max(1.0f, (float) mhFastGetDamage.invoke(projectile));
                if (mhFastGetExplosionRadius != null) explosionRadius = Math.max(0f, (float) mhFastGetExplosionRadius.invoke(projectile));
            } else {
                String clsName = projectile.getClass().getSimpleName();
                double speed = projectile.getDeltaMovement().length();
                if (clsName.contains("CannonShell") || clsName.contains("Rocket") || clsName.contains("Missile") || clsName.contains("Bomb")) {
                    damage = 90.0f;
                    explosionRadius = clsName.contains("SmallCannon") ? 1.5f : 4.0f;
                } else {
                    damage = (float) Math.max(6.0, speed * 3.5);
                }
            }

            boolean sbwDestroyOn = isSbwExplosionDestroyEnabled();
            if (explosionRadius >= 1.8f && sbwDestroyOn) {
                return;
            }

            float effectiveDamage = BreachDamageCurve.normalizeDamage(damage, VoxelBreachServerConfig.projectileDamageScale());
            if (effectiveDamage < 25.0f) {
                if (!BreachBudgetGuard.tryAcquireLightHit(level, pos)) return;
            } else {
                if (BreachBudgetGuard.acquireBlockBudget(level, 3) <= 0) return;
            }

            BreachDamageCurve.ProjectileParams params = BreachDamageCurve.evaluate(
                effectiveDamage, VoxelBreachServerConfig.projectileCarveScale(), penetrating, fiery
            );
            BreachCarveHelper.carveProjectilePenetration(
                level, pos, state, hitVec, projectile.getDeltaMovement(), face,
                params.entryRadius(), params.exitRadius(), params.depth(),
                params.roughness(), params.scorch(), params.heat()
            );
        } catch (Throwable t) {
            VoxelBreach.LOGGER.debug("Error handling SBW ProjectileHitEvent.HitBlock: {}", t.toString());
        }
    }

    private static @Nullable Class<?> tryLoadClass(String fqcn) {
        try {
            return Class.forName(fqcn);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static @Nullable MethodHandle tryFindVirtual(
        MethodHandles.Lookup lookup, Class<?> owner, String name, Class<?> returnType
    ) {
        try {
            return lookup.findVirtual(owner, name, MethodType.methodType(returnType));
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static @Nullable MethodHandle tryFindGetter(
        MethodHandles.Lookup lookup, Class<?> owner, String name, Class<?> fieldType
    ) {
        try {
            return lookup.findGetter(owner, name, fieldType);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static boolean isSbwExplosionDestroyEnabled() {
        if (!explosionConfigResolved) {
            explosionConfigResolved = true;
            Class<?> expConfigClass = tryLoadClass("com.atsuishio.superbwarfare.config.server.ExplosionConfig");
            if (expConfigClass != null) {
                try {
                    Field f = expConfigClass.getField("EXPLOSION_DESTROY");
                    Object val = f.get(null);
                    if (val instanceof ModConfigSpec.BooleanValue bv) {
                        sbwExplosionDestroyConfig = bv;
                    }
                } catch (Throwable ignored) {
                }
            }
        }
        return sbwExplosionDestroyConfig == null || safeReadBool(sbwExplosionDestroyConfig, true);
    }

    private static boolean safeReadBool(ModConfigSpec.BooleanValue val, boolean fallback) {
        try {
            return val.get();
        } catch (Throwable ignored) {
            return fallback;
        }
    }
}
