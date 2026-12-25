package io.github.sweetzonzi.voxel_breach.mixin;

import io.github.sweetzonzi.voxel_breach.compat.SbwBreachCompat;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * SuperbWarfare 25mm/30mm 机炮弹（{@code SmallCannonShellEntity}）可选玩法 Mixin（1.20.1 Forge，仅安装了 {@code superbwarfare} 时加载）。
 * <p>
 * 同时兼容 {@code 0.8.9-snapshot}（{@code onHitBlock}/{@code m_8060_}）与 {@code 0.8.9.2+}/{@code 0.8.10+} Kotlin 重构版（{@code afterHitBlock}），
 * 在开发环境与混淆生产环境均可生效；仅拦截机炮 AP 弹（{@code isAutocannonAp}），将原生随机整块破坏改为微体素穿透续飞并在卡停处保留原生小破片溅射。
 */
@Pseudo
@Mixin(targets = "com.atsuishio.superbwarfare.entity.projectile.SmallCannonShellEntity", remap = false)
public abstract class SbwSmallCannonShellMixin {

    @Inject(method = {"onHitBlock", "m_8060_", "afterHitBlock"}, at = @At("HEAD"), cancellable = true, require = 0)
    private void voxelBreach$handleAutocannonAp(BlockHitResult result, CallbackInfo ci) {
        if (SbwBreachCompat.tryHandleSmallCannonApBlockHit((Projectile) (Object) this, result)) {
            ci.cancel();
        }
    }
}
