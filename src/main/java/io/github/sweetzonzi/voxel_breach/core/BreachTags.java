package io.github.sweetzonzi.voxel_breach.core;

import io.github.sweetzonzi.voxel_breach.VoxelBreach;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;

/**
 * VoxelBreach 数据驱动材质分组标签（{@code data/voxel_breach/tags/blocks/}，支持 {@code /reload}）。
 */
public final class BreachTags {

    /** 脆弱易碎材质标签（玻璃、冰、树叶、羊毛、陶瓦等）：弹孔半径适当放大、几乎不留红热。 */
    @SuppressWarnings("removal")
    public static final TagKey<Block> FRAGILE = TagKey.create(
        Registries.BLOCK,
        new ResourceLocation(VoxelBreach.MOD_ID, "fragile")
    );

    /** 强化/金属装甲材质标签（金属块、黑曜石、远古残骸等）：弹孔收敛、高速撞击更容易呈现焦黑与红热。 */
    @SuppressWarnings("removal")
    public static final TagKey<Block> REINFORCED = TagKey.create(
        Registries.BLOCK,
        new ResourceLocation(VoxelBreach.MOD_ID, "reinforced")
    );

    private BreachTags() {
    }
}
