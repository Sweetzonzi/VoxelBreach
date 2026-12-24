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
 * SuperbWarfare 射线/激光武器（{@code GunItem#shootRay}）可选玩法 Mixin（仅安装了 {@code superbwarfare} 时加载）。
 * <p>
 * 重定向 {@code GunItem#shootRay} 中的唯一一次 {@link Level#clip(ClipContext)} 调用：
 * <ul>
 *     <li>沿光束逐块采样 {@code 16×16×16} 剩余实心微体素并按光束热穿能量持续烧蚀；</li>
 *     <li>高能单发（光棱坦克半自动/波能塔/歼灭者）或连射持续烧穿后的光束可真正穿透孔洞、延伸视觉光束长度并命中墙后实体；</li>
 *     <li>对 20 Hz 连续光束自动衔接相邻 tick 落点雕出平滑红热熔沟，消除扫射散点。</li>
 * </ul>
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
    private BlockHitResult voxelBreach$clipWithLaserAblation(Level level, ClipContext ctx) {
        return SbwBreachCompat.clipAndAblateRayBeam(level, ctx);
    }

    @Inject(method = "shootRay", at = @At("RETURN"), require = 0)
    private void voxelBreach$clearRayStateAfterShoot(CallbackInfoReturnable<Boolean> cir) {
        SbwBreachCompat.clearActiveRayContext();
    }
}
