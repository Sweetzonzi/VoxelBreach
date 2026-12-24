package io.github.sweetzonzi.voxel_breach.compat;

import io.github.sweetzonzi.voxel_breach.VoxelBreach;
import io.github.sweetzonzi.voxel_breach.config.VoxelBreachServerConfig;
import io.github.sweetzonzi.voxel_breach.core.BreachBudgetGuard;
import io.github.sweetzonzi.voxel_breach.core.BreachCarveHelper;
import io.github.sweetzonzi.voxel_breach.core.ExplosionRimCarver;
import io.github.sweetzonzi.voxel_carve.api.TerrainVoxelDamage;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.EventPriority;
import org.jetbrains.annotations.Nullable;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;

/**
 * SuperbWarfare（SBW，1.20.1）纯事件软兼容模块（零 Mixin、零编译期硬依赖，兼容 {@code 0.8.8} / {@code 0.8.9.2} / {@code 0.8.10+}）。
 * <ul>
 *     <li>通过 {@code com.atsuishio.superbwarfare.api.event.ProjectileHitEvent$HitBlock} 捕获所有 SBW 枪弹、
 *         机炮、穿甲弹与火箭弹的方块命中（公开事件签名跨 {@code 0.8.8..0.8.10+} 稳定一致）；</li>
 *     <li>优先通过 {@code IBulletProperties}（{@code 0.8.9.2+}）读取精准伤害、爆炸半径与燃烧属性，
 *         在旧版 {@code 0.8.8} 下自动回退至速度/实体类型启发式参数；</li>
 *     <li>通过 {@link #tryHandleExplosion} 在 {@code ExplosionEvent.Detonate} 中识别 {@code CustomExplosion}：
 *         若 {@code toBlow} 非空（{@code 0.8.8}）走边界壳雕刻；若 {@code toBlow} 已被 tier-0 清空（{@code 0.8.9.2+}）
 *         则按 {@code getRadius()} 沿已炸出的空气-实心坑壁雕刻焦黑红热弹坑边缘。</li>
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

    private static @Nullable Class<?> bulletPropsClass;
    private static @Nullable MethodHandle mhPropsDamage;
    private static @Nullable MethodHandle mhPropsExplosionRadius;
    private static @Nullable MethodHandle mhPropsPenetrating;
    private static @Nullable MethodHandle mhPropsFireLevel;
    private static @Nullable MethodHandle mhPropsDragonBreath;

    private static @Nullable Class<?> customExplosionClass;
    private static @Nullable MethodHandle mhExplosionGetRadius;
    private static @Nullable ForgeConfigSpec.BooleanValue sbwExplosionDestroyConfig;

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

            // 0.8.9.2+ 公开属性接口（旧版 0.8.8 不存在时优雅回退）
            bulletPropsClass = tryLoadClass("com.atsuishio.superbwarfare.entity.projectile.IBulletProperties");
            if (bulletPropsClass != null) {
                mhPropsDamage = tryFindVirtual(lookup, bulletPropsClass, "getDamage", float.class);
                mhPropsExplosionRadius = tryFindVirtual(lookup, bulletPropsClass, "getExplosionRadius", float.class);
                mhPropsPenetrating = tryFindVirtual(lookup, bulletPropsClass, "isPenetrating", boolean.class);
                mhPropsFireLevel = tryFindVirtual(lookup, bulletPropsClass, "getFireLevel", int.class);
                mhPropsDragonBreath = tryFindVirtual(lookup, bulletPropsClass, "isDragonBreath", boolean.class);
            }

            // CustomExplosion（0.8.9.2+ 公开 getRadius()，0.8.8 则依赖 toBlow）
            customExplosionClass = tryLoadClass("com.atsuishio.superbwarfare.tools.CustomExplosion");
            if (customExplosionClass != null) {
                mhExplosionGetRadius = tryFindVirtual(lookup, customExplosionClass, "getRadius", float.class);
            }

            // 读取 SBW 自身的 ExplosionConfig.EXPLOSION_DESTROY 尊重服主防爆配置
            Class<?> expConfigClass = tryLoadClass("com.atsuishio.superbwarfare.config.server.ExplosionConfig");
            if (expConfigClass != null) {
                try {
                    Field f = expConfigClass.getField("EXPLOSION_DESTROY");
                    Object val = f.get(null);
                    if (val instanceof ForgeConfigSpec.BooleanValue bv) {
                        sbwExplosionDestroyConfig = bv;
                    }
                } catch (Throwable ignored) {
                }
            }

            Class<? extends Event> eventClass = (Class<? extends Event>) hitBlockEventClass;
            MinecraftForge.EVENT_BUS.addListener(EventPriority.LOWEST, false, eventClass, SbwBreachCompat::onProjectileHitBlock);
            registered = true;
            VoxelBreach.LOGGER.info(
                "Registered VoxelBreach SuperbWarfare soft compatibility (IBulletProperties={}, CustomExplosion.getRadius={}).",
                bulletPropsClass != null,
                mhExplosionGetRadius != null
            );
        } catch (Throwable t) {
            VoxelBreach.LOGGER.warn("Failed to bind SuperbWarfare soft compatibility; skipping SBW module: {}", t.toString());
        }
    }

    /**
     * 判断投射物是否来自 SuperbWarfare（供原版处理器跳过重复处理）。
     */
    public static boolean isSbwProjectile(Projectile projectile) {
        if (!registered || projectile == null) return false;
        Class<?> props = bulletPropsClass;
        if (props != null && props.isInstance(projectile)) return true;
        return projectile.getClass().getName().startsWith("com.atsuishio.superbwarfare.");
    }

    /**
     * 处理 SBW {@code CustomExplosion} 爆炸边缘微体素雕刻。
     *
     * @return {@code true} 表示该爆炸是 SBW {@code CustomExplosion}（已处理或按配置跳过）；{@code false} 表示非 SBW 爆炸
     */
    public static boolean tryHandleExplosion(ServerLevel level, Explosion explosion) {
        Class<?> ceClass = customExplosionClass;
        if (ceClass == null || !ceClass.isInstance(explosion)) return false;
        if (!VoxelBreachServerConfig.isSbwEnabled()) return true;
        if (!explosion.interactsWithBlocks()) return true;
        if (sbwExplosionDestroyConfig != null && !safeReadBool(sbwExplosionDestroyConfig, true)) return true;

        float scale = VoxelBreachServerConfig.explosionRimScale() * VoxelBreachServerConfig.sbwRadiusScale();
        if (!explosion.getToBlow().isEmpty()) {
            // 0.8.8 路径：toBlow 尚未清空，直接走 O(|表面积|) 外边界壳雕刻
            ExplosionRimCarver.carveFromToBlow(level, explosion.getPosition(), explosion.getToBlow(), scale);
        } else if (mhExplosionGetRadius != null) {
            // 0.8.9.2+ 路径：tier-0 已同步破坏并清空 toBlow，按标称半径沿已炸空腔体坑壁雕刻
            try {
                float radius = (float) mhExplosionGetRadius.invoke(explosion);
                if (radius >= 0.75f) {
                    ExplosionRimCarver.carveExposedShellAround(level, explosion.getPosition(), radius, scale);
                }
            } catch (Throwable t) {
                VoxelBreach.LOGGER.debug("Error reading SBW CustomExplosion.getRadius(): {}", t.toString());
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
            } else {
                // 0.8.8 回退：按类名与速度估算能量级
                String clsName = projectile.getClass().getSimpleName();
                double speed = projectile.getDeltaMovement().length();
                if (clsName.contains("CannonShell") || clsName.contains("Rocket") || clsName.contains("Missile") || clsName.contains("Bomb")) {
                    damage = 90.0f;
                    explosionRadius = clsName.contains("SmallCannon") ? 1.5f : 4.0f;
                } else {
                    damage = (float) Math.max(6.0, speed * 3.5);
                }
            }

            // 大当量高爆弹/导弹/航弹即将触发 CustomExplosion，坑壁交由 ExplosionRimCarver 统一雕刻避免重复
            boolean sbwDestroyOn = sbwExplosionDestroyConfig == null || safeReadBool(sbwExplosionDestroyConfig, true);
            if (explosionRadius >= 1.8f && sbwDestroyOn) {
                return;
            }

            if (damage < 25.0f) {
                if (!BreachBudgetGuard.tryAcquireLightHit(level, pos)) return;
            } else {
                if (BreachBudgetGuard.acquireBlockBudget(level, 3) <= 0) return;
            }

            float scale = VoxelBreachServerConfig.sbwRadiusScale();
            float entryRadius;
            float exitRadius;
            float depth;
            float scorch;
            float heat;

            if (damage < 18.0f) {
                // 步枪 / 轻机枪
                float t = Math.min(1.0f, Math.max(0f, (damage - 5.0f) / 13.0f));
                entryRadius = (0.048f + 0.025f * t) * scale;
                exitRadius = (0.056f + 0.032f * t) * scale;
                depth = 0.35f + 0.45f * t;
                scorch = 0.05f + 0.14f * t;
                heat = 0f;
            } else if (damage < 75.0f) {
                // 重机枪 / 20~30mm 机炮 / 小口径穿甲弹
                float t = (damage - 18.0f) / 57.0f;
                entryRadius = (0.085f + 0.055f * t) * scale;
                exitRadius = (0.115f + 0.085f * t) * scale;
                depth = 0.85f + 0.65f * t;
                scorch = 0.24f + 0.28f * t;
                heat = 0.25f + 0.42f * t;
            } else {
                // 坦克主炮穿甲弹 / 高能反装甲弹
                float t = Math.min(1.0f, (damage - 75.0f) / 160.0f);
                entryRadius = (0.140f + 0.065f * t) * scale;
                exitRadius = (0.210f + 0.130f * t) * scale;
                depth = 1.45f + 0.85f * t;
                scorch = 0.46f + 0.32f * t;
                heat = 0.62f + 0.32f * t;
            }

            if (penetrating) {
                depth *= 1.25f;
            }
            if (fiery) {
                scorch = Math.max(scorch, 0.72f);
                heat = Math.max(heat, 0.85f);
            }

            BreachCarveHelper.carveProjectilePenetration(
                level, pos, state, hitVec, projectile.getDeltaMovement(), face,
                entryRadius, exitRadius, depth, 0.35f, scorch, heat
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

    private static boolean safeReadBool(ForgeConfigSpec.BooleanValue val, boolean fallback) {
        try {
            return val.get();
        } catch (Throwable ignored) {
            return fallback;
        }
    }
}
