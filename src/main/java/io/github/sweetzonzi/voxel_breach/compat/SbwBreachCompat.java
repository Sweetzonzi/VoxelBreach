package io.github.sweetzonzi.voxel_breach.compat;

import io.github.sweetzonzi.voxel_breach.VoxelBreach;
import io.github.sweetzonzi.voxel_breach.config.VoxelBreachServerConfig;
import io.github.sweetzonzi.voxel_breach.core.BreachBudgetGuard;
import io.github.sweetzonzi.voxel_breach.core.BreachCarveHelper;
import io.github.sweetzonzi.voxel_breach.core.BreachDamageCurve;
import io.github.sweetzonzi.voxel_breach.core.ExplosionRimCarver;
import io.github.sweetzonzi.voxel_breach.core.ProjectilePenetrationHandler;
import io.github.sweetzonzi.voxel_carve.api.TerrainVoxelDamage;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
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
import java.lang.reflect.Method;
import java.util.WeakHashMap;

/**
 * SuperbWarfare（SBW，1.20.1 Forge）软兼容模块（零编译期硬依赖，配套按需加载的 SBW 可选 Mixin）。
 * <ul>
 *     <li>通过 {@code com.atsuishio.superbwarfare.api.event.ProjectileHitEvent$HitBlock} 捕获所有 SBW 枪弹、
 *         机炮、穿甲弹与火箭弹的方块命中，并经由统一的 {@link BreachDamageCurve} 与 {@link ProjectilePenetrationHandler}
 *         换算为微体素弹孔与穿墙续飞；</li>
 *     <li>配合 {@link io.github.sweetzonzi.voxel_breach.mixin.SbwSmallCannonShellMixin} 接管 25mm/30mm 机炮 AP 弹穿透；</li>
 *     <li>配合 {@link io.github.sweetzonzi.voxel_breach.mixin.SbwRayBeamMixin} 与 {@code ShootEvent$Pre/Post}
 *         实现射线/激光武器的穿墙烧蚀与连续扫射熔沟；</li>
 *     <li>通过 {@link #tryHandleExplosion} 在 {@code ExplosionEvent.Detonate} 中识别 {@code CustomExplosion}：
 *         若 {@code toBlow} 非空走边界壳雕刻；若 {@code toBlow} 已清空则按真实破块半径与冲击力
 *         通过 {@code VoxelFieldCarve.fromCorners} 沿已炸出的空气-实心坑壁雕刻焦黑红热弹坑边缘。</li>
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
    private static @Nullable MethodHandle mhPropsExplosionDamage;
    private static @Nullable MethodHandle mhPropsExplosionRadius;
    private static @Nullable MethodHandle mhPropsPenetrating;
    private static @Nullable MethodHandle mhPropsFireLevel;
    private static @Nullable MethodHandle mhPropsDragonBreath;

    // 路径 B：ProjectileEntity（0.8.9-snapshot 枪弹基类）
    private static @Nullable Class<?> projectileEntityClass;
    private static @Nullable MethodHandle mhProjGetDamage;
    private static @Nullable MethodHandle mhProjSetDamage;
    private static @Nullable MethodHandle mhProjIsPenetrating;
    private static @Nullable MethodHandle mhProjExplosionDamage;
    private static @Nullable MethodHandle mhProjExplosionRadius;
    private static @Nullable MethodHandle mhProjFireLevel;
    private static @Nullable MethodHandle mhProjDragonBreath;

    // 路径 C：FastThrowableProjectile（0.8.9-snapshot 炮弹/火箭弹基类）
    private static @Nullable Class<?> fastThrowableClass;
    private static @Nullable MethodHandle mhFastGetDamage;
    private static @Nullable MethodHandle mhFastSetDamage;
    private static @Nullable MethodHandle mhFastGetExplosionDamage;
    private static @Nullable MethodHandle mhFastGetExplosionRadius;

    private static @Nullable Class<?> smallCannonShellClass;
    private static @Nullable MethodHandle mhSmallCannonCauseExplode;
    private static boolean smallCannonApReady = false;

    private static @Nullable Class<?> cannonShellClass;
    private static @Nullable MethodHandle mhCannonGetType;

    // 路径 D：ShootEvent$Pre/Post + SbwRayBeamMixin（"ray" 射线光束：光棱坦克 / 激光塔 / 波能塔 / 歼灭者 / 维修工具）
    private static @Nullable MethodHandle mhShootPreGetParams;
    private static @Nullable MethodHandle mhShootPostGetParams;
    private static @Nullable MethodHandle mhParamsLevel;
    private static @Nullable MethodHandle mhParamsShooter;
    private static @Nullable MethodHandle mhParamsAmmoSupplier;
    private static @Nullable MethodHandle mhParamsShootPos;
    private static @Nullable MethodHandle mhParamsShootDir;
    private static @Nullable MethodHandle mhParamsData;
    private static @Nullable MethodHandle mhGunDataGet;
    private static @Nullable MethodHandle mhProjInfoType;
    private static @Nullable Object gunPropProjectile;
    private static @Nullable Object gunPropDamage;
    private static @Nullable Object gunPropRange;

    /** 服务端主线程：ShootEvent.Pre 捕获的当前射线开火参数，供 SbwRayBeamMixin 消费。 */
    private static final ThreadLocal<@Nullable RayShootContext> ACTIVE_RAY_CONTEXT = new ThreadLocal<>();
    /** 服务端主线程：按发射者追踪连续光束上一 tick 的命中点，实现 20 Hz 扫射平滑熔沟。 */
    private static final WeakHashMap<Entity, BeamStrokeState> BEAM_STROKES = new WeakHashMap<>();

    private static @Nullable Class<?> customExplosionClass;
    private static @Nullable MethodHandle mhExplosionGetRadius;
    private static @Nullable MethodHandle mhCustomExplosionDamage;
    private static volatile boolean explosionConfigResolved = false;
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

            bulletPropsClass = tryLoadClass("com.atsuishio.superbwarfare.entity.projectile.IBulletProperties");
            if (bulletPropsClass != null) {
                mhPropsDamage = tryFindVirtual(lookup, bulletPropsClass, "getDamage", float.class);
                mhPropsExplosionDamage = tryFindVirtual(lookup, bulletPropsClass, "getExplosionDamage", float.class);
                mhPropsExplosionRadius = tryFindVirtual(lookup, bulletPropsClass, "getExplosionRadius", float.class);
                mhPropsPenetrating = tryFindVirtual(lookup, bulletPropsClass, "isPenetrating", boolean.class);
                mhPropsFireLevel = tryFindVirtual(lookup, bulletPropsClass, "getFireLevel", int.class);
                mhPropsDragonBreath = tryFindVirtual(lookup, bulletPropsClass, "isDragonBreath", boolean.class);
            }

            projectileEntityClass = tryLoadClass("com.atsuishio.superbwarfare.entity.projectile.ProjectileEntity");
            if (projectileEntityClass != null) {
                mhProjGetDamage = tryFindVirtual(lookup, projectileEntityClass, "getDamage", float.class);
                mhProjSetDamage = tryFindSetter(lookup, projectileEntityClass, "setDamage", float.class);
                mhProjIsPenetrating = tryFindVirtual(lookup, projectileEntityClass, "isPenetrating", boolean.class);
                mhProjExplosionDamage = tryFindDeclaredFieldGetter(projectileEntityClass, "explosionDamage");
                mhProjExplosionRadius = tryFindDeclaredFieldGetter(projectileEntityClass, "explosionRadius");
                mhProjFireLevel = tryFindDeclaredFieldGetter(projectileEntityClass, "fireLevel");
                mhProjDragonBreath = tryFindDeclaredFieldGetter(projectileEntityClass, "dragonBreath");
            }

            fastThrowableClass = tryLoadClass("com.atsuishio.superbwarfare.entity.projectile.FastThrowableProjectile");
            if (fastThrowableClass != null) {
                mhFastGetDamage = firstNonNull(
                    tryFindVirtual(lookup, fastThrowableClass, "getDamage", float.class),
                    tryFindGetter(lookup, fastThrowableClass, "damage", float.class)
                );
                mhFastSetDamage = firstNonNull(
                    tryFindSetter(lookup, fastThrowableClass, "setDamage", float.class),
                    tryFindFieldSetter(lookup, fastThrowableClass, "damage", float.class)
                );
                mhFastGetExplosionDamage = firstNonNull(
                    tryFindVirtual(lookup, fastThrowableClass, "getExplosionDamage", float.class),
                    tryFindGetter(lookup, fastThrowableClass, "explosionDamage", float.class)
                );
                mhFastGetExplosionRadius = firstNonNull(
                    tryFindVirtual(lookup, fastThrowableClass, "getExplosionRadius", float.class),
                    tryFindGetter(lookup, fastThrowableClass, "explosionRadius", float.class)
                );
            }

            smallCannonShellClass = tryLoadClass("com.atsuishio.superbwarfare.entity.projectile.SmallCannonShellEntity");
            if (smallCannonShellClass != null) {
                mhSmallCannonCauseExplode = tryFindDeclaredMethod(smallCannonShellClass, "causeExplode", Vec3.class, boolean.class);
            }
            smallCannonApReady = smallCannonShellClass != null
                && mhFastGetDamage != null
                && mhFastSetDamage != null
                && mhFastGetExplosionDamage != null
                && mhFastGetExplosionRadius != null
                && mhSmallCannonCauseExplode != null;

            cannonShellClass = tryLoadClass("com.atsuishio.superbwarfare.entity.projectile.CannonShellEntity");
            if (cannonShellClass != null) {
                mhCannonGetType = tryFindDeclaredFieldGetter(cannonShellClass, "type");
            }

            customExplosionClass = tryLoadClass("com.atsuishio.superbwarfare.tools.CustomExplosion");
            if (customExplosionClass != null) {
                mhExplosionGetRadius = tryFindVirtual(lookup, customExplosionClass, "getRadius", float.class);
                if (mhExplosionGetRadius == null) {
                    mhExplosionGetRadius = tryFindDeclaredFieldGetter(customExplosionClass, "radius");
                }
                if (mhExplosionGetRadius == null) {
                    mhExplosionGetRadius = tryFindDeclaredFieldGetter(customExplosionClass, "f_46017_");
                }
                mhCustomExplosionDamage = tryFindVirtual(lookup, customExplosionClass, "getDamage", float.class);
                if (mhCustomExplosionDamage == null) {
                    mhCustomExplosionDamage = tryFindDeclaredFieldGetter(customExplosionClass, "damage");
                }
            }

            boolean rayBound = tryBindRayShootEvent(lookup);

            Class<? extends Event> eventClass = (Class<? extends Event>) hitBlockEventClass;
            MinecraftForge.EVENT_BUS.addListener(EventPriority.LOWEST, false, eventClass, SbwBreachCompat::onProjectileHitBlock);
            registered = true;
            VoxelBreach.LOGGER.info(
                "Registered VoxelBreach SuperbWarfare soft compatibility (IBulletProperties={}, ProjectileEntity={}, FastThrowable={}, throughFlightReady={}, smallCannonApReady={}, rayBeamReady={}).",
                bulletPropsClass != null,
                projectileEntityClass != null,
                fastThrowableClass != null,
                mhProjSetDamage != null && (mhPropsExplosionDamage != null || mhProjExplosionDamage != null),
                smallCannonApReady,
                rayBound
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
     * 供 {@link io.github.sweetzonzi.voxel_breach.mixin.SbwSmallCannonShellMixin} 调用：
     * 接管 SBW 25mm/30mm 机炮 AP 弹（{@code SmallCannonShellEntity}）的方块命中。
     * <ul>
     *     <li>非机炮 AP（如机炮 HE）或不可雕刻方块直接返回 {@code false} 放行原生逻辑；</li>
     *     <li>机炮 AP 击穿方块时雕刻微体素贯穿锥孔、重定位至出口点并衰减速度与伤害继续飞行；</li>
     *     <li>机炮 AP 穿深耗尽卡停时雕刻盲孔、保留 SBW 原生 {@code causeExplode(hitLoc, false)} 小破片溅射并销毁弹体，
     *         不再触发随机整块删除。</li>
     * </ul>
     *
     * @param shell  命中的机炮弹丸实体
     * @param result 方块命中结果
     * @return {@code true} 表示已由本方法完整接管并应取消原 {@code onHitBlock}；{@code false} 表示放行原逻辑
     */
    public static boolean tryHandleSmallCannonApBlockHit(Projectile shell, BlockHitResult result) {
        if (!registered || shell == null || result == null) return false;
        if (!VoxelBreachServerConfig.isSbwEnabled()) return false;
        if (!VoxelBreachServerConfig.isPenetrationEnabled()) return false;
        if (!TerrainVoxelDamage.isEnabled()) return false;
        if (!isSbwExplosionDestroyEnabled()) return false;
        if (mhFastGetDamage == null || mhFastSetDamage == null
            || mhFastGetExplosionDamage == null || mhFastGetExplosionRadius == null) {
            return false;
        }

        try {
            float damage = Math.max(1.0f, (float) mhFastGetDamage.invoke(shell));
            float explosionDamage = Math.max(0f, (float) mhFastGetExplosionDamage.invoke(shell));
            float explosionRadius = Math.max(0f, (float) mhFastGetExplosionRadius.invoke(shell));
            if (!isAutocannonAp(damage, explosionDamage, explosionRadius)) {
                return false;
            }

            BlockPos pos = result.getBlockPos();
            BlockState state = shell.level().getBlockState(pos);
            // 客户端：对机炮 AP 抑制客户端抢先 discard()，由服务端决定续飞或移除同步
            if (!(shell.level() instanceof ServerLevel level)) {
                return !state.isAir() && !state.hasBlockEntity()
                    && state.getDestroySpeed(shell.level(), pos) >= 0f;
            }
            if (!TerrainVoxelDamage.isBlockCarvable(level, pos, state)) {
                return false;
            }

            float effectiveDamage = BreachDamageCurve.normalizeDamage(damage, VoxelBreachServerConfig.projectileDamageScale());
            boolean canCarve = BreachBudgetGuard.acquireBlockBudget(level, 2) > 0;
            Vec3 hitLoc = result.getLocation();
            Vec3 velocity = shell.getDeltaMovement();

            ProjectilePenetrationHandler.Outcome outcome = ProjectilePenetrationHandler.evaluateAndCarve(
                level, shell, pos, state, hitLoc, velocity, result.getDirection(),
                effectiveDamage, false, false, true, canCarve
            );
            if (outcome.penetrated() && outcome.exitPoint() != null && outcome.newVelocity() != null) {
                // ThrowableProjectile.tick() 在 onHitBlock 返回后按新速度推进 pos += getDeltaMovement()
                Vec3 newVel = outcome.newVelocity();
                shell.setDeltaMovement(newVel);
                shell.setPos(outcome.exitPoint().subtract(newVel));
                if (outcome.stepDamageRetention() < 0.999f) {
                    mhFastSetDamage.invoke(shell, Math.max(1.0f, damage * outcome.stepDamageRetention()));
                }
                return true;
            }

            // 穿深耗尽卡停：盲孔已由 evaluateAndCarve 雕刻完毕，保留原生小破片溅射并移除弹体（跳过随机删整块）
            if (mhSmallCannonCauseExplode != null) {
                mhSmallCannonCauseExplode.invoke(shell, hitLoc, false);
            }
            shell.discard();
            return true;
        } catch (Throwable t) {
            VoxelBreach.LOGGER.debug("Error handling SBW SmallCannonShell AP penetration: {}", t.toString());
            return false;
        }
    }

    /**
     * 判断机炮弹参数是否属于纯动能/微溅射 AP 弹（与 30mm HE 区分）。
     */
    public static boolean isAutocannonAp(float damage, float explosionDamage, float explosionRadius) {
        float sbwBaseForce = 0.0064f * explosionRadius * explosionDamage;
        return sbwBaseForce < 0.45f && damage > explosionDamage * 1.5f;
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
        if (!ExplosionRimCarver.destroysBlocks(explosion)) return true;
        if (!isSbwExplosionDestroyEnabled()) return true;

        float scale = VoxelBreachServerConfig.explosionRimScale();
        Vec3 origin = explosion.getPosition();
        if (!explosion.getToBlow().isEmpty()) {
            ExplosionRimCarver.peelAndCarveToBlow(level, explosion, scale);
        } else {
            float rawRadius = readCustomExplosionRadius(explosion);
            if (rawRadius >= 0.75f) {
                float explosionDamage = readCustomExplosionDamage(explosion, rawRadius);
                // 与 SBW CustomExplosion.explode 实际破块公式对齐：有效破块半径 ~0.42*R，冲击力 0.0064*R*damage
                float coreReach = rawRadius * 0.42f;
                float baseForce = 0.0064f * rawRadius * explosionDamage;
                // 载具穿甲弹（CannonShellEntity Type.AP）停弹引爆时收紧坑口尺度，与大口径 HE 清晰区分
                if (isCannonApShell(explosion.getDirectSourceEntity())) {
                    coreReach *= 0.60f;
                    baseForce *= 0.60f;
                }
                ExplosionRimCarver.carveExposedShellAround(level, origin, coreReach, baseForce, scale);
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
            float explosionDamage = 0.0f;
            float explosionRadius = 0.0f;
            int fireLevel = 0;
            boolean dragonBreath = false;
            boolean penetrating = false;
            boolean fiery = false;
            boolean isSmallArmsProjectile = projectileEntityClass != null && projectileEntityClass.isInstance(projectile);
            boolean explosiveStateKnown = false;

            if (bulletPropsClass != null && bulletPropsClass.isInstance(projectile)) {
                if (mhPropsDamage != null) damage = Math.max(1.0f, (float) mhPropsDamage.invoke(projectile));
                if (mhPropsExplosionDamage != null) {
                    explosionDamage = Math.max(0f, (float) mhPropsExplosionDamage.invoke(projectile));
                }
                if (mhPropsExplosionRadius != null) {
                    explosionRadius = Math.max(0f, (float) mhPropsExplosionRadius.invoke(projectile));
                }
                if (mhPropsPenetrating != null) penetrating = (boolean) mhPropsPenetrating.invoke(projectile);
                if (mhPropsFireLevel != null) fireLevel = Math.max(0, (int) mhPropsFireLevel.invoke(projectile));
                if (mhPropsDragonBreath != null) dragonBreath = (boolean) mhPropsDragonBreath.invoke(projectile);
                fiery = fireLevel > 0 || dragonBreath;
                explosiveStateKnown = mhPropsExplosionDamage != null && mhPropsExplosionRadius != null;
            } else if (isSmallArmsProjectile) {
                if (mhProjGetDamage != null) damage = Math.max(1.0f, (float) mhProjGetDamage.invoke(projectile));
                if (mhProjIsPenetrating != null) penetrating = (boolean) mhProjIsPenetrating.invoke(projectile);
                if (mhProjExplosionDamage != null) {
                    explosionDamage = Math.max(0f, (float) mhProjExplosionDamage.invoke(projectile));
                }
                if (mhProjExplosionRadius != null) {
                    explosionRadius = Math.max(0f, (float) mhProjExplosionRadius.invoke(projectile));
                }
                if (mhProjFireLevel != null) {
                    fireLevel = Math.max(0, (int) mhProjFireLevel.invoke(projectile));
                }
                if (mhProjDragonBreath != null) {
                    dragonBreath = (boolean) mhProjDragonBreath.invoke(projectile);
                }
                fiery = fireLevel > 0 || dragonBreath;
                explosiveStateKnown = mhProjExplosionDamage != null && mhProjExplosionRadius != null
                    && mhProjFireLevel != null && mhProjDragonBreath != null;
            } else if (fastThrowableClass != null && fastThrowableClass.isInstance(projectile)) {
                if (mhFastGetDamage != null) damage = Math.max(1.0f, (float) mhFastGetDamage.invoke(projectile));
                if (mhFastGetExplosionDamage != null) {
                    explosionDamage = Math.max(0f, (float) mhFastGetExplosionDamage.invoke(projectile));
                }
                if (mhFastGetExplosionRadius != null) {
                    explosionRadius = Math.max(0f, (float) mhFastGetExplosionRadius.invoke(projectile));
                }
                penetrating = isCannonApShell(projectile);
            } else {
                String clsName = projectile.getClass().getSimpleName();
                double speed = projectile.getDeltaMovement().length();
                if (clsName.contains("CannonShell") || clsName.contains("Rocket") || clsName.contains("Missile") || clsName.contains("Bomb")) {
                    damage = 90.0f;
                    explosionRadius = clsName.contains("SmallCannon") ? 1.5f : 4.0f;
                    explosionDamage = clsName.contains("SmallCannon") ? 8.0f : 80.0f;
                } else {
                    damage = (float) Math.max(6.0, speed * 3.5);
                }
            }

            if (!penetrating && isCannonApShell(projectile)) {
                penetrating = true;
            }

            boolean sbwDestroyOn = isSbwExplosionDestroyEnabled();
            float sbwBaseForce = 0.0064f * explosionRadius * explosionDamage;
            // 仅当 SBW 爆炸具备真实破块冲击力（如 30mm HE / 坦克 HE / 迫击炮 / 火箭弹）时让位于爆炸体积场，
            // 25mm/30mm 机炮 AP（explosionDamage=8, baseForce≈0.10）等动能弹照常雕刻紧凑弹孔
            if (sbwDestroyOn && !isCannonApShell(projectile) && sbwBaseForce >= 0.45f) {
                return;
            }

            // 0.8.9.2+ / 0.8.10+ 中 FastThrowableProjectile#onHitBlock 会先派发 ProjectileHitEvent$HitBlock 再调用
            // SmallCannonShellEntity#afterHitBlock；机炮 AP 就绪时由 SbwSmallCannonShellMixin 统一接管，避免双雕
            if (smallCannonApReady
                && smallCannonShellClass != null
                && smallCannonShellClass.isInstance(projectile)
                && sbwDestroyOn
                && VoxelBreachServerConfig.isPenetrationEnabled()
                && isAutocannonAp(damage, explosionDamage, explosionRadius)) {
                return;
            }

            float effectiveDamage = BreachDamageCurve.normalizeDamage(damage, VoxelBreachServerConfig.projectileDamageScale());
            boolean canCarve = BreachBudgetGuard.acquireBlockBudget(level, effectiveDamage < 25.0f ? 1 : 3) > 0;

            // ProjectileEntity.onHit() 在 onHitBlock() 返回后仍会执行 explosionBullet / fireLevel，
            // 因此仅对明确非爆炸、非燃烧的纯动能 ProjectileEntity 且穿透总开关开启时允许取消命中并穿墙续飞
            boolean allowThrough = isSmallArmsProjectile
                && VoxelBreachServerConfig.isPenetrationEnabled()
                && event.isCancelable()
                && mhProjSetDamage != null
                && explosiveStateKnown
                && explosionDamage <= 0f
                && explosionRadius <= 0f
                && fireLevel <= 0
                && !dragonBreath;

            Vec3 oldVel = projectile.getDeltaMovement();
            ProjectilePenetrationHandler.Outcome outcome = ProjectilePenetrationHandler.evaluateAndCarve(
                level, projectile, pos, state, hitVec, oldVel, face,
                effectiveDamage, penetrating, fiery, allowThrough, canCarve
            );
            if (outcome.penetrated() && outcome.exitPoint() != null && outcome.newVelocity() != null) {
                // ProjectileEntity.tick() 在 onHit() 之前已将 oldVel 缓存进局部变量，
                // 并在 tick 末尾执行 setPos(pos + oldVel)，因此必须按 oldVel 回退位置再写入新速度
                projectile.setPos(outcome.exitPoint().subtract(oldVel));
                projectile.setDeltaMovement(outcome.newVelocity());
                if (outcome.stepDamageRetention() < 0.999f) {
                    mhProjSetDamage.invoke(projectile, Math.max(0.5f, damage * outcome.stepDamageRetention()));
                }
                event.setCanceled(true);
            }
        } catch (Throwable t) {
            VoxelBreach.LOGGER.debug("Error handling SBW ProjectileHitEvent.HitBlock: {}", t.toString());
        }
    }

    @SuppressWarnings("unchecked")
    private static boolean tryBindRayShootEvent(MethodHandles.Lookup lookup) {
        try {
            Class<?> shootPreClass = tryLoadClass("com.atsuishio.superbwarfare.api.event.ShootEvent$Pre");
            Class<?> shootPostClass = tryLoadClass("com.atsuishio.superbwarfare.api.event.ShootEvent$Post");
            Class<?> paramsClass = tryLoadClass("com.atsuishio.superbwarfare.data.gun.ShootParameters");
            Class<?> gunDataClass = tryLoadClass("com.atsuishio.superbwarfare.data.gun.GunData");
            Class<?> gunPropClass = tryLoadClass("com.atsuishio.superbwarfare.data.gun.GunProp");
            Class<?> projInfoClass = tryLoadClass("com.atsuishio.superbwarfare.data.gun.ProjectileInfo");
            if (shootPreClass == null || !Event.class.isAssignableFrom(shootPreClass)
                || shootPostClass == null || !Event.class.isAssignableFrom(shootPostClass)
                || paramsClass == null || gunDataClass == null || gunPropClass == null || projInfoClass == null) {
                return false;
            }

            mhShootPreGetParams = lookup.findVirtual(shootPreClass, "getParameters", MethodType.methodType(paramsClass));
            mhShootPostGetParams = lookup.findVirtual(shootPostClass, "getParameters", MethodType.methodType(paramsClass));
            mhParamsLevel = tryFindMemberGetter(lookup, paramsClass, "level", ServerLevel.class);
            mhParamsShooter = tryFindMemberGetter(lookup, paramsClass, "shooter", Entity.class);
            mhParamsAmmoSupplier = tryFindMemberGetter(lookup, paramsClass, "ammoSupplier", Entity.class);
            mhParamsShootPos = tryFindMemberGetter(lookup, paramsClass, "shootPosition", Vec3.class);
            mhParamsShootDir = tryFindMemberGetter(lookup, paramsClass, "shootDirection", Vec3.class);
            mhParamsData = tryFindMemberGetter(lookup, paramsClass, "data", gunDataClass);
            mhGunDataGet = lookup.findVirtual(gunDataClass, "get", MethodType.methodType(Object.class, gunPropClass));
            mhProjInfoType = resolveProjectileInfoIdHandle(lookup, projInfoClass);

            if (mhParamsLevel == null || mhParamsShooter == null || mhParamsAmmoSupplier == null
                || mhParamsShootPos == null || mhParamsShootDir == null || mhParamsData == null
                || mhProjInfoType == null) {
                return false;
            }

            gunPropProjectile = tryReadStaticField(gunPropClass, "PROJECTILE");
            gunPropDamage = tryReadStaticField(gunPropClass, "DAMAGE");
            gunPropRange = tryReadStaticField(gunPropClass, "RANGE");
            if (gunPropProjectile == null || gunPropDamage == null || gunPropRange == null) {
                return false;
            }

            MinecraftForge.EVENT_BUS.addListener(EventPriority.LOWEST, false, (Class<? extends Event>) shootPreClass, SbwBreachCompat::onShootPre);
            MinecraftForge.EVENT_BUS.addListener(EventPriority.LOWEST, false, (Class<? extends Event>) shootPostClass, SbwBreachCompat::onShootPost);
            return true;
        } catch (Throwable t) {
            VoxelBreach.LOGGER.debug("Failed to bind SBW ShootEvent Pre/Post for ray beams: {}", t.toString());
            return false;
        }
    }

    private static void onShootPre(Event event) {
        ACTIVE_RAY_CONTEXT.remove();
        if (!VoxelBreachServerConfig.isSbwEnabled() || !TerrainVoxelDamage.isEnabled()) return;
        if (mhShootPreGetParams == null || mhGunDataGet == null || mhProjInfoType == null) return;
        try {
            Object params = mhShootPreGetParams.invoke(event);
            RayShootContext ctx = extractRayContext(params);
            if (ctx != null) {
                ACTIVE_RAY_CONTEXT.set(ctx);
            }
        } catch (Throwable t) {
            VoxelBreach.LOGGER.debug("Error capturing SBW ShootEvent.Pre ray context: {}", t.toString());
        }
    }

    private static void onShootPost(Event event) {
        RayShootContext active = ACTIVE_RAY_CONTEXT.get();
        ACTIVE_RAY_CONTEXT.remove();
        // 若 SbwRayBeamMixin 已在 shootRay 内完成实时穿墙烧蚀则直接返回；否则作为兼容兜底执行一次烧蚀
        if (active != null && active.handledByMixin) return;
        if (!VoxelBreachServerConfig.isSbwEnabled() || !TerrainVoxelDamage.isEnabled()) return;
        if (mhShootPostGetParams == null) return;
        try {
            Object params = mhShootPostGetParams.invoke(event);
            RayShootContext ctx = active != null ? active : extractRayContext(params);
            if (ctx == null || ctx.rayOwner == null) return;
            Vec3 maxEnd = ctx.origin.add(ctx.unitDir.scale(ctx.range));
            ClipContext clipCtx = new ClipContext(ctx.origin, maxEnd, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, ctx.rayOwner);
            ablateAndTraceRay(ctx.level, clipCtx, ctx);
        } catch (Throwable t) {
            VoxelBreach.LOGGER.debug("Error handling SBW ShootEvent.Post ray fallback: {}", t.toString());
        }
    }

    /**
     * 供 {@link io.github.sweetzonzi.voxel_breach.mixin.SbwRayBeamMixin} 调用：
     * 清除本次 {@code shootRay} 结束后的线程本地光束上下文。
     */
    public static void clearActiveRayContext() {
        RayShootContext ctx = ACTIVE_RAY_CONTEXT.get();
        if (ctx != null && ctx.handledByMixin) {
            // 保留已处理标记至 ShootEvent.Post 以便跳过兜底，再由 onShootPost 清除
            return;
        }
        ACTIVE_RAY_CONTEXT.remove();
    }

    /**
     * 供 {@link io.github.sweetzonzi.voxel_breach.mixin.SbwRayBeamMixin} 调用：
     * 重定向 {@code GunItem#shootRay} 中的 {@code Level#clip(ClipContext)}，执行微体素光束穿透烧蚀与连续扫射熔沟，
     * 并返回真实受阻的终点 {@link BlockHitResult}（烧穿掩体时返回后方实心块或空气未命中，使视觉光束与实体伤害均穿过孔洞）。
     */
    public static BlockHitResult clipAndAblateRayBeam(net.minecraft.world.level.Level rawLevel, ClipContext clipCtx) {
        if (!(rawLevel instanceof ServerLevel level)) {
            return rawLevel.clip(clipCtx);
        }
        RayShootContext rayCtx = ACTIVE_RAY_CONTEXT.get();
        if (rayCtx == null || !VoxelBreachServerConfig.isSbwEnabled() || !TerrainVoxelDamage.isEnabled()) {
            return rawLevel.clip(clipCtx);
        }
        rayCtx.handledByMixin = true;
        try {
            return ablateAndTraceRay(level, clipCtx, rayCtx);
        } catch (Throwable t) {
            VoxelBreach.LOGGER.debug("Error ablating SBW ray beam: {}", t.toString());
            return rawLevel.clip(clipCtx);
        }
    }

    private static @Nullable RayShootContext extractRayContext(@Nullable Object params) throws Throwable {
        if (params == null) return null;
        Object data = mhParamsData.invoke(params);
        if (data == null) return null;

        Object projInfo = mhGunDataGet.invoke(data, gunPropProjectile);
        if (projInfo == null) return null;
        String projType = (String) mhProjInfoType.invoke(projInfo);
        if (projType == null || !"ray".equalsIgnoreCase(projType.trim())) return null;

        Object rawDmgObj = mhGunDataGet.invoke(data, gunPropDamage);
        float rawDamage = rawDmgObj instanceof Number n ? n.floatValue() : 0f;
        if (!Float.isFinite(rawDamage) || rawDamage <= 0.05f) return null;

        ServerLevel level = (ServerLevel) mhParamsLevel.invoke(params);
        Vec3 origin = (Vec3) mhParamsShootPos.invoke(params);
        Vec3 direction = (Vec3) mhParamsShootDir.invoke(params);
        if (level == null || origin == null || direction == null || direction.lengthSqr() <= 1e-6) return null;

        Entity shooter = (Entity) mhParamsShooter.invoke(params);
        Entity ammoSupplier = (Entity) mhParamsAmmoSupplier.invoke(params);
        Entity rayOwner = shooter != null ? shooter : ammoSupplier;
        if (rayOwner == null) return null;

        Object rawRangeObj = mhGunDataGet.invoke(data, gunPropRange);
        int rawRange = rawRangeObj instanceof Number n ? n.intValue() : 128;
        double range = Math.max(2.0, Math.min(256.0, rawRange > 0 ? rawRange : 128.0));
        return new RayShootContext(level, shooter, ammoSupplier, rayOwner, origin, direction.normalize(), range, rawDamage);
    }

    private static BlockHitResult ablateAndTraceRay(ServerLevel level, ClipContext initialClipCtx, RayShootContext rayCtx) {
        Vec3 origin = initialClipCtx.getFrom();
        Vec3 clipTo = initialClipCtx.getTo();
        Vec3 fullVec = clipTo.subtract(origin);
        double fullLen = fullVec.length();
        if (fullLen <= 1e-4) {
            return level.clip(initialClipCtx);
        }
        Vec3 unitDir = fullVec.scale(1.0 / fullLen);
        double maxDist = Math.min(256.0, fullLen);
        Vec3 maxEnd = origin.add(unitDir.scale(maxDist));

        // 先查射线路径上最近的非自身/非本车实体，避免隔着目标或正在维修的载具烧蚀后方方块
        Entity rootVehicle = rayCtx.shooter != null ? rayCtx.shooter.getRootVehicle() : rayCtx.ammoSupplier;
        AABB entitySearchBox = new AABB(origin, maxEnd).inflate(0.5);
        EntityHitResult entityHit = ProjectileUtil.getEntityHitResult(
            level, rayCtx.rayOwner, origin, maxEnd, entitySearchBox,
            e -> !e.isSpectator() && e.isPickable()
                && e != rayCtx.shooter && e != rayCtx.ammoSupplier && e != rootVehicle
                && (rootVehicle == null || e.getRootVehicle() != rootVehicle)
        );
        double entityLimitDist = entityHit != null ? origin.distanceTo(entityHit.getLocation()) : maxDist;
        Vec3 traceLimitEnd = origin.add(unitDir.scale(Math.min(maxDist, entityLimitDist)));

        float effectiveDamage = BreachDamageCurve.normalizeDamage(
            rayCtx.rawDamage, VoxelBreachServerConfig.projectileDamageScale()
        );
        BreachDamageCurve.ProjectileParams curve = BreachDamageCurve.evaluate(
            effectiveDamage, VoxelBreachServerConfig.projectileCarveScale(), true, true
        );
        float beamRadius = curve.entryRadius();
        boolean penEnabled = VoxelBreachServerConfig.isPenetrationEnabled();
        float penScale = VoxelBreachServerConfig.penetrationScale();
        int maxSteps = penEnabled ? VoxelBreachServerConfig.maxPiercedBlocks() : 1;
        // 20 Hz 连续/低功率光束（维修工具 3 伤、光棱连射/激光塔 15 伤）按单 tick 线性烧深，持续照射 2~3 tick 可烧穿石墙；
        // 高能脉冲光束（光棱单发 350 伤 / 波能塔 / 歼灭者）按穿透曲线容量单发直穿 1~2 格掩体
        float remainingCap = (effectiveDamage < 20.0f)
            ? ((0.12f + 0.02f * effectiveDamage) * penScale)
            : ProjectilePenetrationHandler.computeInitialCapacity(curve.depth(), penScale);

        long now = level.getGameTime();
        Vec3 cursorPos = origin;
        long lastPosKey = Long.MIN_VALUE;
        Vec3 firstSurfaceHit = null;
        BlockHitResult stopHit = null;

        for (int step = 0; step < maxSteps; step++) {
            if (traceLimitEnd.subtract(cursorPos).dot(unitDir) <= 1e-3) {
                break;
            }
            BlockHitResult hit = level.clip(
                new ClipContext(cursorPos, traceLimitEnd, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, rayCtx.rayOwner)
            );
            if (hit.getType() != HitResult.Type.BLOCK) {
                break;
            }

            BlockPos pos = hit.getBlockPos();
            long posKey = pos.asLong();
            BlockState state = level.getBlockState(pos);
            Vec3 hitLoc = hit.getLocation();

            double slabDistance = ProjectilePenetrationHandler.computeUnitCubeExitDistance(pos, hitLoc, unitDir);
            Vec3 blockExit = hitLoc.add(unitDir.scale(Math.max(0.02, slabDistance)));

            // 防同块重入推进
            if (posKey == lastPosKey) {
                cursorPos = blockExit.add(unitDir.scale(0.01));
                continue;
            }
            lastPosKey = posKey;

            // 与 SBW GunItem.shootRay 对齐：非遮光方块不拦光束，直接穿过
            if (!state.canOcclude()) {
                cursorPos = advancePastBlock(pos, blockExit, unitDir);
                continue;
            }

            if (!TerrainVoxelDamage.isBlockCarvable(level, pos, state)) {
                if (firstSurfaceHit == null) firstSurfaceHit = hitLoc;
                stopHit = hit;
                break;
            }

            // 连续扫射熔沟：在首个命中的表面处衔接上一 tick 落点（20 Hz 横向扫射平滑拉槽，消除散点；
            // 定点钻穿时 lateralDist≈0 不重复切表层，扫过前后景台阶断崖时跳过误切斜槽）
            if (firstSurfaceHit == null) {
                firstSurfaceHit = hitLoc;
                BeamStrokeState prev = BEAM_STROKES.get(rayCtx.rayOwner);
                if (prev != null && (now - prev.lastGameTime) <= 2) {
                    Vec3 delta = hitLoc.subtract(prev.lastHitLoc);
                    double sweepDist = delta.length();
                    double depthJump = Math.abs(delta.dot(unitDir));
                    double lateralDist = Math.sqrt(Math.max(0.0, sweepDist * sweepDist - depthJump * depthJump));
                    if (lateralDist > 0.03 && sweepDist <= 3.0
                        && depthJump <= 0.65 + 0.45 * lateralDist
                        && BreachBudgetGuard.acquireBlockBudget(level, 2) > 0) {
                        double surfaceInset = Math.min(0.032, beamRadius * 0.45);
                        Vec3 trenchStart = prev.lastHitLoc.add(unitDir.scale(surfaceInset));
                        Vec3 trenchEnd = hitLoc.add(unitDir.scale(surfaceInset));
                        BreachCarveHelper.carveLaserSegment(level, pos, state, hitLoc, trenchStart, trenchEnd, beamRadius);
                    }
                }
            }

            float resistancePerMeter = ProjectilePenetrationHandler.computeResistancePerMeter(level, pos, state);
            if (!Float.isFinite(resistancePerMeter) || resistancePerMeter <= 0f) {
                stopHit = hit;
                break;
            }

            double solidMeters = measureBlockSolidAlongRay(level, pos, hitLoc, blockExit, unitDir, slabDistance);
            boolean passingOpenHole = solidMeters <= 1e-4 && TerrainVoxelDamage.hasDamage(level, pos);
            if (passingOpenHole) {
                // 已烧出的微体素通孔：光束零阻力穿过直击后方目标
                cursorPos = advancePastBlock(pos, blockExit, unitDir);
                continue;
            }
            if (solidMeters <= 1e-4) {
                solidMeters = Math.min(0.0625, slabDistance);
            }

            float cost = (float) (solidMeters * resistancePerMeter);
            boolean canCarve = BreachBudgetGuard.acquireBlockBudget(level, 2) > 0;
            if (penEnabled && cost <= remainingCap - 0.02f) {
                // 烧穿该方块：雕出贯穿平滑红热孔并继续向前推进
                if (canCarve) {
                    Vec3 segStart = hitLoc.subtract(unitDir.scale(0.03));
                    Vec3 segEnd = hitLoc.add(unitDir.scale(Math.max(0.02, slabDistance - 0.004)));
                    BreachCarveHelper.carveLaserSegment(level, pos, state, hitLoc, segStart, segEnd, beamRadius);
                }
                remainingCap -= cost;
                cursorPos = advancePastBlock(pos, blockExit, unitDir);
                continue;
            }

            // 热穿预算耗尽：在当前方块内烧出盲孔并停弹于此（供下一 tick 持续加深烧穿）
            if (canCarve && remainingCap > 0.01f) {
                double maxPhysicalDepth = remainingCap / resistancePerMeter;
                double blindCap = solidMeters > 0.125
                    ? Math.max(0.08, slabDistance - 0.08)
                    : Math.max(0.05, slabDistance - 0.03);
                // 若前端已有前几 tick 烧出的盲孔，需越过空段继续向深处推进
                double alreadyHollow = Math.max(0.0, slabDistance - solidMeters);
                double targetDepth = Math.min(blindCap, alreadyHollow + Math.max(0.06, maxPhysicalDepth));
                Vec3 segStart = hitLoc.subtract(unitDir.scale(0.03));
                Vec3 segEnd = hitLoc.add(unitDir.scale(Math.max(0.06, targetDepth)));
                BreachCarveHelper.carveLaserSegment(level, pos, state, hitLoc, segStart, segEnd, beamRadius);
            }
            stopHit = hit;
            break;
        }

        if (firstSurfaceHit != null) {
            BEAM_STROKES.put(rayCtx.rayOwner, new BeamStrokeState(now, firstSurfaceHit));
        } else {
            BEAM_STROKES.remove(rayCtx.rayOwner);
        }

        if (stopHit != null) {
            return stopHit;
        }
        // 光束已烧穿前方所有掩体（到达实体距离或最大射程）：若后方仍有更远实心块则返回后方块，否则返回保证无遮光空气的 miss
        if (entityHit != null && maxEnd.subtract(traceLimitEnd).dot(unitDir) > 0.05) {
            return level.clip(
                new ClipContext(traceLimitEnd, clipTo, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, rayCtx.rayOwner)
            );
        }
        if (fullLen > maxDist + 0.05) {
            return level.clip(
                new ClipContext(maxEnd, clipTo, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, rayCtx.rayOwner)
            );
        }
        // GunItem.shootRay 直接对 hit.getBlockPos() 调 state.canOcclude()，因此 miss 坐标必须落在虚空空气中避免误判遮光
        BlockPos safeAirPos = new BlockPos(
            (int) Math.floor(clipTo.x),
            level.getMaxBuildHeight() + 64,
            (int) Math.floor(clipTo.z)
        );
        return BlockHitResult.miss(
            clipTo,
            Direction.getNearest(unitDir.x, unitDir.y, unitDir.z),
            safeAirPos
        );
    }

    private static double measureBlockSolidAlongRay(
        ServerLevel level, BlockPos pos, Vec3 hitLoc, Vec3 blockExit, Vec3 dir, double slabDistance
    ) {
        double margin = Math.min(1e-4, slabDistance * 0.1);
        Vec3 start = hitLoc.add(dir.scale(margin));
        Vec3 end = blockExit.subtract(dir.scale(margin));
        if (end.subtract(start).dot(dir) <= 1e-6) return 0.0;
        double[] total = new double[1];
        TerrainVoxelDamage.walkSolidSlices(level, start, end, 0.0f, slice -> {
            if (slice.entryCount() > 0 && slice.blockPos(0).equals(pos)) {
                total[0] += slice.thickness();
            }
            return true;
        });
        return Math.min(slabDistance, total[0]);
    }

    private static Vec3 advancePastBlock(BlockPos currentPos, Vec3 blockExit, Vec3 dir) {
        Vec3 stepped = blockExit.add(dir.scale(0.002));
        if (BlockPos.containing(stepped).equals(currentPos)) {
            stepped = blockExit.add(dir.scale(0.02));
        }
        return stepped;
    }

    private static final class RayShootContext {
        final ServerLevel level;
        final @Nullable Entity shooter;
        final @Nullable Entity ammoSupplier;
        final Entity rayOwner;
        final Vec3 origin;
        final Vec3 unitDir;
        final double range;
        final float rawDamage;
        boolean handledByMixin = false;

        RayShootContext(
            ServerLevel level,
            @Nullable Entity shooter,
            @Nullable Entity ammoSupplier,
            Entity rayOwner,
            Vec3 origin,
            Vec3 unitDir,
            double range,
            float rawDamage
        ) {
            this.level = level;
            this.shooter = shooter;
            this.ammoSupplier = ammoSupplier;
            this.rayOwner = rayOwner;
            this.origin = origin;
            this.unitDir = unitDir;
            this.range = range;
            this.rawDamage = rawDamage;
        }
    }

    private record BeamStrokeState(long lastGameTime, Vec3 lastHitLoc) {
    }

    private static @Nullable Class<?> tryLoadClass(String fqcn) {
        try {
            return Class.forName(fqcn);
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static @Nullable MethodHandle firstNonNull(@Nullable MethodHandle... handles) {
        if (handles == null) return null;
        for (MethodHandle h : handles) {
            if (h != null) return h;
        }
        return null;
    }

    public static @Nullable MethodHandle tryFindMemberGetter(
        MethodHandles.Lookup lookup, Class<?> owner, String name, Class<?> type
    ) {
        return firstNonNull(
            tryFindVirtual(lookup, owner, name, type),
            tryFindGetter(lookup, owner, name, type)
        );
    }

    public static @Nullable MethodHandle resolveProjectileInfoIdHandle(
        MethodHandles.Lookup lookup, Class<?> projInfoClass
    ) {
        return firstNonNull(
            tryFindVirtual(lookup, projInfoClass, "getItemId", String.class),
            tryFindGetter(lookup, projInfoClass, "itemId", String.class),
            tryFindVirtual(lookup, projInfoClass, "getId", String.class),
            tryFindGetter(lookup, projInfoClass, "type", String.class)
        );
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

    private static @Nullable MethodHandle tryFindSetter(
        MethodHandles.Lookup lookup, Class<?> owner, String name, Class<?> paramType
    ) {
        try {
            return lookup.findVirtual(owner, name, MethodType.methodType(void.class, paramType));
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

    private static @Nullable MethodHandle tryFindFieldSetter(
        MethodHandles.Lookup lookup, Class<?> owner, String name, Class<?> fieldType
    ) {
        try {
            return lookup.findSetter(owner, name, fieldType);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static @Nullable MethodHandle tryFindDeclaredMethod(
        Class<?> owner, String methodName, Class<?>... paramTypes
    ) {
        Class<?> cur = owner;
        while (cur != null && cur != Object.class) {
            try {
                Method m = cur.getDeclaredMethod(methodName, paramTypes);
                m.setAccessible(true);
                return MethodHandles.lookup().unreflect(m);
            } catch (NoSuchMethodException ignored) {
                cur = cur.getSuperclass();
            } catch (Throwable ignored) {
                return null;
            }
        }
        return null;
    }

    private static @Nullable Object tryReadStaticField(Class<?> owner, String fieldName) {
        try {
            Field f = owner.getField(fieldName);
            return f.get(null);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static float readCustomExplosionRadius(Explosion explosion) {
        if (mhExplosionGetRadius != null) {
            try {
                float r = (float) mhExplosionGetRadius.invoke(explosion);
                if (Float.isFinite(r) && r >= 0f) return r;
            } catch (Throwable ignored) {
            }
        }
        return 0f;
    }

    private static float readCustomExplosionDamage(Explosion explosion, float rawRadius) {
        if (mhCustomExplosionDamage != null) {
            try {
                float d = (float) mhCustomExplosionDamage.invoke(explosion);
                if (Float.isFinite(d) && d >= 0f) return d;
            } catch (Throwable ignored) {
            }
        }
        return rawRadius * 12.0f;
    }

    private static boolean isCannonApShell(@Nullable Object entity) {
        if (entity == null || cannonShellClass == null || mhCannonGetType == null) return false;
        if (!cannonShellClass.isInstance(entity)) return false;
        try {
            Object type = mhCannonGetType.invoke(entity);
            return type != null && "AP".equals(type.toString());
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static @Nullable MethodHandle tryFindDeclaredFieldGetter(Class<?> owner, String fieldName) {
        Class<?> cur = owner;
        while (cur != null && cur != Object.class) {
            try {
                Field f = cur.getDeclaredField(fieldName);
                f.setAccessible(true);
                return MethodHandles.lookup().unreflectGetter(f);
            } catch (NoSuchFieldException ignored) {
                cur = cur.getSuperclass();
            } catch (Throwable ignored) {
                return null;
            }
        }
        return null;
    }

    private static boolean isSbwExplosionDestroyEnabled() {
        if (!explosionConfigResolved) {
            explosionConfigResolved = true;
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
        }
        return sbwExplosionDestroyConfig == null || safeReadBool(sbwExplosionDestroyConfig, true);
    }

    private static boolean safeReadBool(ForgeConfigSpec.BooleanValue val, boolean fallback) {
        try {
            return val.get();
        } catch (Throwable ignored) {
            return fallback;
        }
    }
}
