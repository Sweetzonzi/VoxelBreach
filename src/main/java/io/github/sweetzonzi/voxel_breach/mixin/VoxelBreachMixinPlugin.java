package io.github.sweetzonzi.voxel_breach.mixin;

import net.minecraftforge.fml.loading.LoadingModList;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.List;
import java.util.Set;

/**
 * 按需加载第三方弹孔贴图抑制 Mixin 的配置插件（1.20.1 Forge）：
 * 仅在实际安装了 {@code superbwarfare} 或 {@code tacz} 时才启用对应客户端 Mixin，
 * 未安装对应模组时零类加载、零原版路径注入。
 */
public final class VoxelBreachMixinPlugin implements IMixinConfigPlugin {

    private boolean sbwLoaded;
    private boolean taczLoaded;

    @Override
    public void onLoad(String mixinPackage) {
        LoadingModList mods = LoadingModList.get();
        this.sbwLoaded = mods != null && mods.getModFileById("superbwarfare") != null;
        this.taczLoaded = mods != null && mods.getModFileById("tacz") != null;
    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        if (mixinClassName.endsWith(".SbwBulletDecalMixin")
            || mixinClassName.endsWith(".SbwSmallCannonShellMixin")
            || mixinClassName.endsWith(".SbwRayBeamMixin")) {
            return sbwLoaded;
        }
        if (mixinClassName.endsWith(".TaczBulletHoleMixin")) {
            return taczLoaded;
        }
        return true;
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
    }

    @Override
    public List<String> getMixins() {
        return null;
    }

    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }
}
