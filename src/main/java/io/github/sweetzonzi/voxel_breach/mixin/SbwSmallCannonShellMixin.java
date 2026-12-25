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
 * SuperbWarfare 25mm/30mm 机炮 AP 弹（{@code SmallCannonShellEntity}）可选玩法 Mixin（仅安装了 {@code superbwarfare} 时加载）。
 * <p>
 * 同时兼容 {@code 0.8.9-snapshot}（{@code onHitBlock}）与 {@code 0.8.9.2+}/{@code 0.8.10+} Kotlin 重构版（{@code afterHitBlock}）：
 * 原生逻辑会直接概率删除整格方块后销毁弹体。本 Mixin 仅对机炮 AP 弹接管方块命中：
 * 击穿时改为雕刻微体素穿甲锥孔并重定位续飞（可真实伤害墙后实体）；穿深耗尽卡停时雕刻盲孔并保留原生小破片溅射。
 * 机炮 HE 弹与高抗爆/不可雕刻方块直接放行原生逻辑。
 */
@Pseudo
@Mixin(targets = "com.atsuishio.superbwarfare.entity.projectile.SmallCannonShellEntity", remap = false)
public abstract class SbwSmallCannonShellMixin {

    @Inject(method = {"onHitBlock", "afterHitBlock"}, at = @At("HEAD"), cancellable = true, require = 0)
    private void voxelBreach$handleAutocannonAp(BlockHitResult result, CallbackInfo ci) {
        if (SbwBreachCompat.tryHandleSmallCannonApBlockHit((Projectile) (Object) this, result)) {
            ci.cancel();
        }
    }
}
