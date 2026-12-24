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
 * TaCZ 弹孔贴图粒子专属可选 Mixin（1.20.1 Forge，仅安装了 {@code tacz} 时加载）。
 * <p>
 * 同时列出 Mojmap 与 SRG 方法名（{@code tick}/{@code m_5989_}、{@code render}/{@code m_5744_}），
 * 仅在方块被雕出真实微体素空洞时隐藏平面弹孔贴图，不污染原版通用粒子路径。
 */
@Pseudo
@Mixin(targets = "com.tacz.guns.client.particle.BulletHoleParticle", remap = false)
public abstract class TaczBulletHoleMixin extends TextureSheetParticle {

    protected TaczBulletHoleMixin(ClientLevel level, double x, double y, double z) {
        super(level, x, y, z);
    }

    @Inject(method = {"tick", "m_5989_"}, at = @At("HEAD"), cancellable = true, require = 0)
    private void voxelBreach$removeIfCarved(CallbackInfo ci) {
        if (ClientDecalGuard.shouldSuppressDecal(this.level, this.x, this.y, this.z)) {
            this.remove();
            ci.cancel();
        }
    }

    @Inject(method = {"render", "m_5744_"}, at = @At("HEAD"), cancellable = true, require = 0)
    private void voxelBreach$skipRenderIfCarved(VertexConsumer buffer, Camera camera, float partialTicks, CallbackInfo ci) {
        if (ClientDecalGuard.shouldSuppressDecal(this.level, this.x, this.y, this.z)) {
            this.remove();
            ci.cancel();
        }
    }
}
