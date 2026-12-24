package io.github.sweetzonzi.voxel_breach.config;

import net.minecraftforge.common.ForgeConfigSpec;

/**
 * VoxelBreach 服务端玩法配置（{@code voxel_breach-server.toml}，随存档保存）。
 */
public final class VoxelBreachServerConfig {

    /** 服务端配置规范。 */
    public static final ForgeConfigSpec SPEC;

    // ==================== 原版联动 ====================
    /** 是否启用原版及通用 Forge 爆炸的外围微体素弹坑边缘雕刻（默认 {@code true}）。 */
    public static final ForgeConfigSpec.BooleanValue VANILLA_EXPLOSION_RIM;
    /** 爆炸边缘微体素雕刻半径倍率（默认 {@code 1.0}）。 */
    public static final ForgeConfigSpec.DoubleValue EXPLOSION_RIM_SCALE;
    /** 是否启用原版火球（恶魂火球、烈焰弹、凋灵之首）微体素灼烧弹坑（默认 {@code true}）。 */
    public static final ForgeConfigSpec.BooleanValue VANILLA_FIREBALL_CARVING;
    /** 是否启用原版高速箭矢/三叉戟命中时的微小冷动能表皮弹痕（默认 {@code true}）。 */
    public static final ForgeConfigSpec.BooleanValue VANILLA_ARROW_CHIP;

    // ==================== 第三方联动 ====================
    /** 是否启用 TaCZ 枪械子弹微体素弹孔联动（默认 {@code true}）。 */
    public static final ForgeConfigSpec.BooleanValue TACZ_ENABLED;
    /** 检测到 {@code tacz_ballistic} 时是否仍强制启用本模组的 TaCZ 联动（默认 {@code false}，自动礼让）。 */
    public static final ForgeConfigSpec.BooleanValue TACZ_FORCE_WITH_BALLISTIC;
    /** TaCZ 弹孔尺寸全局倍率（默认 {@code 1.0}）。 */
    public static final ForgeConfigSpec.DoubleValue TACZ_RADIUS_SCALE;

    /** 是否启用 SuperbWarfare（SBW）投射物与自定义爆炸微体素联动（默认 {@code true}）。 */
    public static final ForgeConfigSpec.BooleanValue SBW_ENABLED;
    /** SBW 弹孔与爆炸边缘尺寸全局倍率（默认 {@code 1.0}）。 */
    public static final ForgeConfigSpec.DoubleValue SBW_RADIUS_SCALE;

    // ==================== 内部节流参数 ====================
    /** 单服务端 tick 最多允许本附属提交雕刻的方块预算（防止巨型连环爆或超高射速齐射拖垮 TPS）。 */
    public static final ForgeConfigSpec.IntValue MAX_CARVED_BLOCKS_PER_TICK;
    /** 同一方块受到轻武器连续命中的最小间隔 tick（默认 {@code 2}）。 */
    public static final ForgeConfigSpec.IntValue SAME_BLOCK_HIT_COOLDOWN_TICKS;

    static {
        ForgeConfigSpec.Builder builder = new ForgeConfigSpec.Builder();

        builder.comment("Vanilla & generic Forge event breaching settings").push("vanilla");
        VANILLA_EXPLOSION_RIM = builder
            .comment("Carve jagged scorched sub-voxel rims on surviving blocks around explosions (default: true)")
            .define("explosionRimCarving", true);
        EXPLOSION_RIM_SCALE = builder
            .comment("Radius multiplier for explosion rim sub-voxel carving (default: 1.0)")
            .defineInRange("explosionRimScale", 1.0, 0.2, 3.0);
        VANILLA_FIREBALL_CARVING = builder
            .comment("Carve scorched glowing impact craters for Ghast fireballs, Blaze fireballs, and Wither skulls (default: true)")
            .define("fireballCarving", true);
        VANILLA_ARROW_CHIP = builder
            .comment("Carve subtle kinetic chips when fast vanilla arrows or tridents strike blocks (default: true)")
            .define("arrowChipCarving", true);
        builder.pop();

        builder.comment("TaCZ (Timeless and Classics Zero) soft compatibility").push("tacz");
        TACZ_ENABLED = builder
            .comment("Enable sub-voxel bullet holes for TaCZ firearms when TaCZ is installed (default: true)")
            .define("enabled", true);
        TACZ_FORCE_WITH_BALLISTIC = builder
            .comment("Force TaCZ integration even if tacz_ballistic is also installed (default: false = auto-yield)")
            .define("forceWithTaczBallistic", false);
        TACZ_RADIUS_SCALE = builder
            .comment("Radius multiplier for TaCZ bullet holes (default: 1.0)")
            .defineInRange("radiusScale", 1.0, 0.2, 3.0);
        builder.pop();

        builder.comment("SuperbWarfare (SBW) soft compatibility (supports 0.8.8 / 0.8.9.2 / 0.8.10+)").push("superbwarfare");
        SBW_ENABLED = builder
            .comment("Enable sub-voxel bullet holes and blast crater rims for SuperbWarfare when installed (default: true)")
            .define("enabled", true);
        SBW_RADIUS_SCALE = builder
            .comment("Radius multiplier for SuperbWarfare impacts and explosions (default: 1.0)")
            .defineInRange("radiusScale", 1.0, 0.2, 3.0);
        builder.pop();

        builder.comment("Internal tick budget & rapid-fire coalescing").push("limits");
        MAX_CARVED_BLOCKS_PER_TICK = builder
            .comment("Maximum blocks VoxelBreach may submit for carving per server tick (default: 192)")
            .defineInRange("maxCarvedBlocksPerTick", 192, 16, 2048);
        SAME_BLOCK_HIT_COOLDOWN_TICKS = builder
            .comment("Minimum ticks between repeated light-arms kinetic carves on the exact same block (default: 2)")
            .defineInRange("sameBlockHitCooldownTicks", 2, 0, 20);
        builder.pop();

        SPEC = builder.build();
    }

    private VoxelBreachServerConfig() {
    }

    public static boolean isVanillaExplosionRimEnabled() {
        return !SPEC.isLoaded() || VANILLA_EXPLOSION_RIM.get();
    }

    public static float explosionRimScale() {
        return SPEC.isLoaded() ? EXPLOSION_RIM_SCALE.get().floatValue() : 1.0f;
    }

    public static boolean isVanillaFireballEnabled() {
        return !SPEC.isLoaded() || VANILLA_FIREBALL_CARVING.get();
    }

    public static boolean isVanillaArrowChipEnabled() {
        return !SPEC.isLoaded() || VANILLA_ARROW_CHIP.get();
    }

    public static boolean isTaczEnabled() {
        return !SPEC.isLoaded() || TACZ_ENABLED.get();
    }

    public static boolean isTaczForceWithBallistic() {
        return SPEC.isLoaded() && TACZ_FORCE_WITH_BALLISTIC.get();
    }

    public static float taczRadiusScale() {
        return SPEC.isLoaded() ? TACZ_RADIUS_SCALE.get().floatValue() : 1.0f;
    }

    public static boolean isSbwEnabled() {
        return !SPEC.isLoaded() || SBW_ENABLED.get();
    }

    public static float sbwRadiusScale() {
        return SPEC.isLoaded() ? SBW_RADIUS_SCALE.get().floatValue() : 1.0f;
    }

    public static int maxCarvedBlocksPerTick() {
        return SPEC.isLoaded() ? MAX_CARVED_BLOCKS_PER_TICK.get() : 192;
    }

    public static int sameBlockHitCooldownTicks() {
        return SPEC.isLoaded() ? SAME_BLOCK_HIT_COOLDOWN_TICKS.get() : 2;
    }
}
