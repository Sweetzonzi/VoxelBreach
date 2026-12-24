package io.github.sweetzonzi.voxel_breach.mixin;

import io.github.sweetzonzi.voxel_breach.compat.SbwBreachCompat;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * SuperbWarfare 射线/激光武器（{@code GunItem#shootRay}）可选玩法 Mixin（1.20.1 Forge，仅安装了 {@code superbwarfare} 时加载）。
 * <p>
 * 同时覆盖开发环境 Mojmap（{@code clip}）与生产环境 SRG（{@code m_45547_}）的 {@link Level#clip(ClipContext)} 调用。
 */
@Pseudo
@Mixin(targets = "com.atsuishio.superbwarfare.item.gun.GunItem", remap = false)
public abstract class SbwRayBeamMixin {

    @Redirect(
        method = "shootRay",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;clip(Lnet/minecraft/world/level/ClipContext;)Lnet/minecraft/world/phys/BlockHitResult;"
        ),
        require = 0
    )
    private BlockHitResult voxelBreach$clipWithLaserAblationDev(Level level, ClipContext ctx) {
        return SbwBreachCompat.clipAndAblateRayBeam(level, ctx);
    }

    @Redirect(
        method = "shootRay",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;m_45547_(Lnet/minecraft/world/level/ClipContext;)Lnet/minecraft/world/phys/BlockHitResult;"
        ),
        require = 0
    )
    private BlockHitResult voxelBreach$clipWithLaserAblationSrg(Level level, ClipContext ctx) {
        return SbwBreachCompat.clipAndAblateRayBeam(level, ctx);
    }

    @Inject(method = "shootRay", at = @At("RETURN"), require = 0)
    private void voxelBreach$clearRayStateAfterShoot(CallbackInfoReturnable<Boolean> cir) {
        SbwBreachCompat.clearActiveRayContext();
    }
}
