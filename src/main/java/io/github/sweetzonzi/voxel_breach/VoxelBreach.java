package io.github.sweetzonzi.voxel_breach;

import io.github.sweetzonzi.voxel_breach.compat.SbwBreachCompat;
import io.github.sweetzonzi.voxel_breach.compat.TaczBreachCompat;
import io.github.sweetzonzi.voxel_breach.compat.VanillaBreachHandler;
import io.github.sweetzonzi.voxel_breach.config.VoxelBreachServerConfig;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * VoxelBreach 模组入口（1.21.1 NeoForge）。
 * <p>
 * 基于 {@code VoxelCarve} 微体素破坏引擎，为原版爆炸与投射物、TaCZ 与 SuperbWarfare 提供开箱即用的
 * {@code 16×16×16} 地形破壁、弹孔穿透、焦黑烟熏与红热冷却效果。所有第三方联动均在 {@link FMLCommonSetupEvent}
 * 阶段延迟软绑定，绝不干扰上游模组构造期与配置构建；未安装对应模组时零类加载、零 Mixin 侵入。
 */
@Mod(VoxelBreach.MOD_ID)
public final class VoxelBreach {

    /** 模组唯一标识符（{@code "voxel_breach"}）。 */
    public static final String MOD_ID = "voxel_breach";

    /** 模组共享 SLF4J 日志记录器。 */
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    /**
     * NeoForge 1.21.1 模组构造方法。
     *
     * @param modEventBus  模组生命周期事件总线
     * @param modContainer 模组容器（用于注册配置）
     */
    public VoxelBreach(IEventBus modEventBus, ModContainer modContainer) {
        modContainer.registerConfig(ModConfig.Type.SERVER, VoxelBreachServerConfig.SPEC);
        NeoForge.EVENT_BUS.register(VanillaBreachHandler.class);
        modEventBus.addListener(VoxelBreach::onCommonSetup);
    }

    private static void onCommonSetup(FMLCommonSetupEvent event) {
        ModList modList = ModList.get();
        if (modList.isLoaded("tacz")) {
            TaczBreachCompat.tryRegister(modList.isLoaded("tacz_ballistic"));
        }
        if (modList.isLoaded("superbwarfare")) {
            SbwBreachCompat.tryRegister();
        }
    }
}
