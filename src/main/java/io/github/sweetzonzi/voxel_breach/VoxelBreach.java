package io.github.sweetzonzi.voxel_breach;

import io.github.sweetzonzi.voxel_breach.compat.SbwBreachCompat;
import io.github.sweetzonzi.voxel_breach.compat.TaczBreachCompat;
import io.github.sweetzonzi.voxel_breach.compat.VanillaBreachHandler;
import io.github.sweetzonzi.voxel_breach.config.VoxelBreachServerConfig;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * VoxelBreach 模组入口（1.20.1 Forge）。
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
     * Forge 1.20.1 模组无参构造方法，由 FML 加载器反射调用。
     */
    @SuppressWarnings("removal")
    public VoxelBreach() {
        ModLoadingContext.get().registerConfig(ModConfig.Type.SERVER, VoxelBreachServerConfig.SPEC);
        MinecraftForge.EVENT_BUS.register(VanillaBreachHandler.class);
        FMLJavaModLoadingContext.get().getModEventBus().addListener(VoxelBreach::onCommonSetup);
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
