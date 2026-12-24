package io.github.sweetzonzi.voxel_breach.mixin;

import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.sweetzonzi.voxel_breach.client.ClientDecalGuard;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.TextureSheetParticle;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * SuperbWarfare 弹孔贴图粒子专属可选 Mixin（仅安装了 {@code superbwarfare} 时加载）。
 * <p>
 * 当所附着方块已被 {@code VoxelCarve} 雕出真实微体素空洞时立即隐藏并移除平面贴图，
 * 避免遮挡 3D 洞口；未雕刻方块（如基岩或黑名单方块）照常保留原弹孔贴图。
 */
@Pseudo
@Mixin(targets = "com.atsuishio.superbwarfare.client.particle.BulletDecalParticle", remap = false)
public abstract class SbwBulletDecalMixin extends TextureSheetParticle {

    protected SbwBulletDecalMixin(ClientLevel level, double x, double y, double z) {
        super(level, x, y, z);
    }

    @Inject(method = "tick", at = @At("HEAD"), cancellable = true, require = 0)
    private void voxelBreach$removeIfCarved(CallbackInfo ci) {
        if (ClientDecalGuard.shouldSuppressDecal(this.level, this.x, this.y, this.z)) {
            this.remove();
            ci.cancel();
        }
    }

    @Inject(method = "render", at = @At("HEAD"), cancellable = true, require = 0)
    private void voxelBreach$skipRenderIfCarved(VertexConsumer buffer, Camera camera, float partialTicks, CallbackInfo ci) {
        if (ClientDecalGuard.shouldSuppressDecal(this.level, this.x, this.y, this.z)) {
            this.remove();
            ci.cancel();
        }
    }
}
