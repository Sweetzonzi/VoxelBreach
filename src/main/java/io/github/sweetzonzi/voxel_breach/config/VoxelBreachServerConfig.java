package io.github.sweetzonzi.voxel_breach.config;

import io.github.sweetzonzi.voxel_carve.api.VoxelSurfaceStyle;
import net.minecraftforge.common.ForgeConfigSpec;

/**
 * VoxelBreach 服务端玩法配置（{@code voxel_breach-server.toml}，随存档保存）。
 */
public final class VoxelBreachServerConfig {

    /** 服务端配置规范。 */
    public static final ForgeConfigSpec SPEC;

    // ==================== 通用与原版 ====================
    /** 是否启用原版及通用 Forge 爆炸的外围微体素弹坑边缘雕刻（默认 {@code true}）。 */
    public static final ForgeConfigSpec.BooleanValue VANILLA_EXPLOSION_RIM;
    /** 爆炸边缘微体素雕刻半径全局倍率（默认 {@code 1.0}）。 */
    public static final ForgeConfigSpec.DoubleValue EXPLOSION_RIM_SCALE;
    /** 投射物微体素弹孔半径全局倍率，统一作用于原版、TaCZ 与 SuperbWarfare（默认 {@code 1.0}）。 */
    public static final ForgeConfigSpec.DoubleValue PROJECTILE_CARVE_SCALE;
    /** 投射物伤害全局归一化缩放系数，用于适配高数值/RPG 整合包（默认 {@code 1.0}，如 10 倍伤害包填 {@code 0.1}）。 */
    public static final ForgeConfigSpec.DoubleValue PROJECTILE_DAMAGE_SCALE;
    /** 是否启用原版火球（恶魂火球、烈焰弹、凋灵之首）微体素灼烧弹坑（默认 {@code true}）。 */
    public static final ForgeConfigSpec.BooleanValue VANILLA_FIREBALL_CARVING;
    /** 是否启用原版高速箭矢/三叉戟命中时的微小冷动能表皮弹痕（默认 {@code true}）。 */
    public static final ForgeConfigSpec.BooleanValue VANILLA_ARROW_CHIP;
    /** 爆炸弹坑默认几何切面风格（默认 {@link VoxelSurfaceStyle#BLOCKY}）。 */
    public static final ForgeConfigSpec.EnumValue<VoxelSurfaceStyle> EXPLOSION_SURFACE_STYLE;
    /** 投射物弹孔与撞击坑默认几何切面风格（默认 {@link VoxelSurfaceStyle#CHIPPED}）。 */
    public static final ForgeConfigSpec.EnumValue<VoxelSurfaceStyle> PROJECTILE_SURFACE_STYLE;

    // ==================== 穿透（轻武器 / 机炮 AP / 光束） ====================
    /** 是否启用投射物与高能光束穿墙续飞及 SBW 机炮 AP 微体素穿透（默认 {@code true}）。 */
    public static final ForgeConfigSpec.BooleanValue PENETRATION_ENABLED;
    /** 投射物与光束穿透能力全局倍率（默认 {@code 1.0}）。 */
    public static final ForgeConfigSpec.DoubleValue PENETRATION_SCALE;
    /** 单发投射物或光束最多允许连续击穿的实心方块数上限（默认 {@code 6}）。 */
    public static final ForgeConfigSpec.IntValue MAX_PIERCED_BLOCKS;

    // ==================== 第三方联动开关 ====================
    /** 是否启用 TaCZ 枪械子弹微体素弹孔联动（默认 {@code true}）。 */
    public static final ForgeConfigSpec.BooleanValue TACZ_ENABLED;
    /** 检测到 {@code tacz_ballistic} 时是否仍强制启用本模组的 TaCZ 联动（默认 {@code false}，自动礼让）。 */
    public static final ForgeConfigSpec.BooleanValue TACZ_FORCE_WITH_BALLISTIC;
    /** 是否启用 SuperbWarfare（SBW）投射物与自定义爆炸微体素联动（默认 {@code true}）。 */
    public static final ForgeConfigSpec.BooleanValue SBW_ENABLED;

    // ==================== 内部节流参数 ====================
    /** 单服务端 tick 最多允许本附属提交雕刻的方块预算。 */
    public static final ForgeConfigSpec.IntValue MAX_CARVED_BLOCKS_PER_TICK;

    static {
        ForgeConfigSpec.Builder builder = new ForgeConfigSpec.Builder();

        builder.comment("Global & vanilla breaching settings").push("general");
        VANILLA_EXPLOSION_RIM = builder
            .comment("Carve jagged scorched sub-voxel rims on surviving blocks around explosions (default: true)")
            .define("explosionRimCarving", true);
        EXPLOSION_RIM_SCALE = builder
            .comment("Global radius multiplier for explosion rim sub-voxel carving (default: 1.0; set 0.0 to disable)")
            .defineInRange("explosionRimScale", 1.0, 0.0, 3.0);
        PROJECTILE_CARVE_SCALE = builder
            .comment("Global radius multiplier for projectile bullet holes and impacts across vanilla, TaCZ, and SuperbWarfare (default: 1.0)")
            .defineInRange("projectileCarveScale", 1.0, 0.2, 3.0);
        PROJECTILE_DAMAGE_SCALE = builder
            .comment("Global damage normalization scale applied before the damage curve (default: 1.0; set e.g. 0.1 for 10x RPG damage modpacks)")
            .defineInRange("projectileDamageScale", 1.0, 0.001, 10.0);
        VANILLA_FIREBALL_CARVING = builder
            .comment("Carve scorched glowing impact craters for Ghast fireballs, Blaze fireballs, and Wither skulls (default: true)")
            .define("fireballCarving", true);
        VANILLA_ARROW_CHIP = builder
            .comment("Carve subtle kinetic chips when fast vanilla arrows or tridents strike blocks (default: true)")
            .define("arrowChipCarving", true);
        EXPLOSION_SURFACE_STYLE = builder
            .comment("Surface fracture style for explosion craters: STANDARD, CHIPPED, or BLOCKY (default: BLOCKY)")
            .defineEnum("explosionSurfaceStyle", VoxelSurfaceStyle.BLOCKY);
        PROJECTILE_SURFACE_STYLE = builder
            .comment("Surface fracture style for projectile bullet holes and impacts: STANDARD, CHIPPED, or BLOCKY (default: CHIPPED)")
            .defineEnum("projectileSurfaceStyle", VoxelSurfaceStyle.CHIPPED);
        builder.pop();

        builder.comment("Projectile and laser beam penetration").push("penetration");
        PENETRATION_ENABLED = builder
            .comment("Enable wall-penetration through-flight for firearms, SBW autocannon AP, and SBW laser beams (default: true)")
            .define("enabled", true);
        PENETRATION_SCALE = builder
            .comment("Global penetration power multiplier for projectiles and laser beams (default: 1.0)")
            .defineInRange("penetrationScale", 1.0, 0.1, 4.0);
        MAX_PIERCED_BLOCKS = builder
            .comment("Maximum consecutive solid blocks a single projectile or laser beam may pierce (default: 6)")
            .defineInRange("maxPiercedBlocks", 6, 1, 16);
        builder.pop();

        builder.comment("Optional mod compatibility toggles").push("compat");
        TACZ_ENABLED = builder
            .comment("Enable sub-voxel bullet holes for TaCZ firearms when TaCZ is installed (default: true)")
            .define("taczEnabled", true);
        TACZ_FORCE_WITH_BALLISTIC = builder
            .comment("Force TaCZ integration even if tacz_ballistic is also installed (default: false = auto-yield)")
            .define("taczForceWithBallistic", false);
        SBW_ENABLED = builder
            .comment("Enable sub-voxel bullet holes and blast crater rims for SuperbWarfare when installed (default: true)")
            .define("superbwarfareEnabled", true);
        builder.pop();

        builder.comment("Internal tick budget").push("limits");
        MAX_CARVED_BLOCKS_PER_TICK = builder
            .comment("Maximum blocks VoxelBreach may submit for carving per server tick (default: 192)")
            .defineInRange("maxCarvedBlocksPerTick", 192, 16, 2048);
        builder.pop();

        SPEC = builder.build();
    }

    private VoxelBreachServerConfig() {
    }

    /** @return 是否启用爆炸外缘微体素雕刻 */
    public static boolean isVanillaExplosionRimEnabled() {
        return !SPEC.isLoaded() || VANILLA_EXPLOSION_RIM.get();
    }

    /** @return 爆炸外缘微体素雕刻半径全局倍率 */
    public static float explosionRimScale() {
        return SPEC.isLoaded() ? EXPLOSION_RIM_SCALE.get().floatValue() : 1.0f;
    }

    /** @return 投射物微体素弹孔半径全局倍率 */
    public static float projectileCarveScale() {
        return SPEC.isLoaded() ? PROJECTILE_CARVE_SCALE.get().floatValue() : 1.0f;
    }

    /** @return 投射物伤害全局归一化缩放系数 */
    public static float projectileDamageScale() {
        return SPEC.isLoaded() ? PROJECTILE_DAMAGE_SCALE.get().floatValue() : 1.0f;
    }

    /** @return 是否启用原版火球与凋灵之首雕刻 */
    public static boolean isVanillaFireballEnabled() {
        return !SPEC.isLoaded() || VANILLA_FIREBALL_CARVING.get();
    }

    /** @return 是否启用原版高速箭矢/三叉戟表皮崩痕 */
    public static boolean isVanillaArrowChipEnabled() {
        return !SPEC.isLoaded() || VANILLA_ARROW_CHIP.get();
    }

    /** @return 爆炸弹坑默认几何切面风格 */
    public static VoxelSurfaceStyle explosionSurfaceStyle() {
        return SPEC.isLoaded() ? EXPLOSION_SURFACE_STYLE.get() : VoxelSurfaceStyle.BLOCKY;
    }

    /** @return 投射物弹孔默认几何切面风格 */
    public static VoxelSurfaceStyle projectileSurfaceStyle() {
        return SPEC.isLoaded() ? PROJECTILE_SURFACE_STYLE.get() : VoxelSurfaceStyle.CHIPPED;
    }

    /** @return 是否启用投射物与光束穿墙穿透 */
    public static boolean isPenetrationEnabled() {
        return !SPEC.isLoaded() || PENETRATION_ENABLED.get();
    }

    /** @return 投射物与光束穿透能力全局倍率 */
    public static float penetrationScale() {
        return SPEC.isLoaded() ? PENETRATION_SCALE.get().floatValue() : 1.0f;
    }

    /** @return 单发弹体或光束最多连续击穿方块数上限 */
    public static int maxPiercedBlocks() {
        return SPEC.isLoaded() ? MAX_PIERCED_BLOCKS.get() : 6;
    }

    /** @return 是否启用 TaCZ 联动 */
    public static boolean isTaczEnabled() {
        return !SPEC.isLoaded() || TACZ_ENABLED.get();
    }

    /** @return 检测到 {@code tacz_ballistic} 时是否仍强制启用 TaCZ 联动 */
    public static boolean isTaczForceWithBallistic() {
        return SPEC.isLoaded() && TACZ_FORCE_WITH_BALLISTIC.get();
    }

    /** @return 是否启用 SuperbWarfare 联动 */
    public static boolean isSbwEnabled() {
        return !SPEC.isLoaded() || SBW_ENABLED.get();
    }

    /** @return 单 tick 雕刻方块上限 */
    public static int maxCarvedBlocksPerTick() {
        return SPEC.isLoaded() ? MAX_CARVED_BLOCKS_PER_TICK.get() : 192;
    }
}
