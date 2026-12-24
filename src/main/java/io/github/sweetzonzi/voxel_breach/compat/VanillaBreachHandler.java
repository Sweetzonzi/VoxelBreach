package io.github.sweetzonzi.voxel_breach.compat;

import io.github.sweetzonzi.voxel_breach.config.VoxelBreachServerConfig;
import io.github.sweetzonzi.voxel_breach.core.BreachBudgetGuard;
import io.github.sweetzonzi.voxel_breach.core.BreachCarveHelper;
import io.github.sweetzonzi.voxel_breach.core.BreachMaterialRegistry;
import io.github.sweetzonzi.voxel_breach.core.ExplosionRimCarver;
import io.github.sweetzonzi.voxel_carve.api.TerrainVoxelDamage;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.LargeFireball;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.SmallFireball;
import net.minecraft.world.entity.projectile.ThrownTrident;
import net.minecraft.world.entity.projectile.WitherSkull;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.AddReloadListenerEvent;
import net.minecraftforge.event.entity.ProjectileImpactEvent;
import net.minecraftforge.event.level.ExplosionEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;

/**
 * 原版与通用 Forge 事件联动处理器：
 * <ul>
 *     <li>{@link AddReloadListenerEvent}：注册数据驱动材质规则重载监听器 {@link BreachMaterialRegistry}；</li>
 *     <li>{@link ExplosionEvent.Detonate}：在原版 TNT、苦力怕、末影水晶、床、凋灵及所有标准 Forge 爆炸
 *         （含 TaCZ 爆炸弹）的炸坑外围存活方块上雕刻参差焦黑红热弹坑边缘；对 SBW {@code CustomExplosion}
 *         自动路由至 {@link SbwBreachCompat}；</li>
 *     <li>{@link ProjectileImpactEvent}：原版大小火球/凋灵之首留下焦黑红热撞击坑，高速箭矢/三叉戟留下细小冷动能表皮弹痕；</li>
 *     <li>{@link LevelEvent.Unload}：清理对应维度的单 tick 预算与冷却状态。</li>
 * </ul>
 */
public final class VanillaBreachHandler {

    private VanillaBreachHandler() {
    }

    /**
     * 注册数据包材质规则重载监听器。
     *
     * @param event Forge 数据包重载监听注册事件
     */
    @SubscribeEvent
    public static void onAddReloadListeners(AddReloadListenerEvent event) {
        event.addListener(BreachMaterialRegistry.INSTANCE);
    }

    /**
     * 处理原版及通用 Forge 爆炸的外缘微体素雕刻。
     *
     * @param event 爆炸引爆事件
     */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onExplosionDetonate(ExplosionEvent.Detonate event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        if (!TerrainVoxelDamage.isEnabled()) return;

        Explosion explosion = event.getExplosion();
        if (SbwBreachCompat.tryHandleExplosion(level, explosion)) {
            return;
        }
        if (!VoxelBreachServerConfig.isVanillaExplosionRimEnabled()) return;
        if (!explosion.interactsWithBlocks()) return;
        if (explosion.getToBlow().isEmpty()) return;

        ExplosionRimCarver.peelAndCarveToBlow(
            level,
            explosion.getPosition(),
            explosion.getToBlow(),
            VoxelBreachServerConfig.explosionRimScale()
        );
    }

    /**
     * 处理原版火球、凋灵之首、高速箭矢与三叉戟的方块命中雕刻。
     *
     * @param event 投射物命中事件
     */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onProjectileImpact(ProjectileImpactEvent event) {
        if (event.isCanceled()) return;
        HitResult hitResult = event.getRayTraceResult();
        if (!(hitResult instanceof BlockHitResult blockHit)) return;
        Projectile projectile = event.getProjectile();
        if (!(projectile.level() instanceof ServerLevel level)) return;
        if (!TerrainVoxelDamage.isEnabled()) return;

        // 跳过已有专属事件处理的第三方弹体，避免重复雕刻
        if (TaczBreachCompat.isTaczBullet(projectile) || SbwBreachCompat.isSbwProjectile(projectile)) {
            return;
        }

        BlockPos pos = blockHit.getBlockPos();
        BlockState state = level.getBlockState(pos);
        if (!TerrainVoxelDamage.isBlockCarvable(level, pos, state)) return;
        Vec3 hitLoc = blockHit.getLocation();
        float scale = VoxelBreachServerConfig.projectileCarveScale();

        if (projectile instanceof LargeFireball || projectile instanceof WitherSkull) {
            if (!VoxelBreachServerConfig.isVanillaFireballEnabled()) return;
            if (BreachBudgetGuard.acquireBlockBudget(level, 4) <= 0) return;
            BreachCarveHelper.carveImpactSphere(
                level, pos, state, hitLoc,
                0.38f * scale, 0.55f, 0.82f, 0.85f, false
            );
            return;
        }

        if (projectile instanceof SmallFireball) {
            if (!VoxelBreachServerConfig.isVanillaFireballEnabled()) return;
            if (!BreachBudgetGuard.tryAcquireLightHit(level, pos)) return;
            BreachCarveHelper.carveImpactSphere(
                level, pos, state, hitLoc,
                0.15f * scale, 0.45f, 0.72f, 0.80f, true
            );
            return;
        }

        if (projectile instanceof AbstractArrow) {
            if (!VoxelBreachServerConfig.isVanillaArrowChipEnabled()) return;
            double speedSqr = projectile.getDeltaMovement().lengthSqr();
            if (speedSqr < 1.44) return; // 仅高速箭矢/满蓄力弓/弩/三叉戟留下表皮微痕
            if (!BreachBudgetGuard.tryAcquireLightHit(level, pos)) return;
            float speed = (float) Math.sqrt(speedSqr);
            float baseRadius = ((projectile instanceof ThrownTrident)
                ? Math.min(0.085f, 0.055f + speed * 0.008f)
                : Math.min(0.068f, 0.038f + speed * 0.007f)) * scale;
            BreachCarveHelper.carveImpactSphere(
                level, pos, state, hitLoc,
                baseRadius, 0.28f, 0f, 0f, true
            );
        }
    }

    /**
     * 维度卸载时释放对应的节流状态缓存。
     *
     * @param event 维度卸载事件
     */
    @SubscribeEvent
    public static void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) {
            BreachBudgetGuard.clear(level);
        }
    }
}
