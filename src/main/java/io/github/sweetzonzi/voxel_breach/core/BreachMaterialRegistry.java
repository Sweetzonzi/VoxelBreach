package io.github.sweetzonzi.voxel_breach.core;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.github.sweetzonzi.voxel_breach.VoxelBreach;
import io.github.sweetzonzi.voxel_carve.api.VoxelSurfaceStyle;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.tags.TagKey;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 数据驱动方块材质倍率与表面风格注册表（目录：{@code data/<namespace>/voxel_breach/materials/*.json}，支持 {@code /reload}）。
 * <p>
 * 每份 JSON 包含匹配目标与四个可选字段（未写出的字段继承较低层规则或回退默认）：
 * <pre>{@code
 * {
 *   "blocks": ["#minecraft:dirt", "#minecraft:planks"],
 *   "radius_multiplier": 1.0,
 *   "depth_multiplier": 1.0,
 *   "heat_multiplier": 1.0,
 *   "surface_style": "chipped"
 * }
 * }</pre>
 * <p>
 * 冲突与覆写规则：
 * <ol>
 *     <li>同路径文件由 Minecraft 数据包加载优先级直接覆写；</li>
 *     <li>不同文件同时命中同一方块时，<b>具体方块 ID 规则优先于 {@code #tag} 规则</b>，同层级按 {@link ResourceLocation} 稳定序逐字段覆盖。</li>
 * </ol>
 */
public final class BreachMaterialRegistry extends SimpleJsonResourceReloadListener {

    private static final Gson GSON = new GsonBuilder().create();
    private static final String DIRECTORY = "voxel_breach/materials";

    /** 单例重载监听器实例（注册至 NeoForge {@code AddReloadListenerEvent}）。 */
    public static final BreachMaterialRegistry INSTANCE = new BreachMaterialRegistry();

    /** 恒等倍率（全部为 1.0，表面风格不覆盖）。 */
    public static final MaterialModifier IDENTITY = new MaterialModifier(1.0f, 1.0f, 1.0f, null);

    private static volatile Snapshot current = Snapshot.EMPTY;

    private BreachMaterialRegistry() {
        super(GSON, DIRECTORY);
    }

    /**
     * 解析指定方块的材质倍率修正（结果按 {@link Block} 缓存，O(1) 无 GC 查询）。
     *
     * @param state 目标方块状态
     * @return 生效的材质倍率（无匹配规则时返回 {@link #IDENTITY}）
     */
    @NotNull
    public static MaterialModifier resolve(@NotNull BlockState state) {
        Snapshot snap = current;
        if (snap.isEmpty()) return IDENTITY;
        return snap.resolve(state);
    }

    @Override
    protected void apply(
        @NotNull Map<ResourceLocation, JsonElement> entries,
        @NotNull ResourceManager resourceManager,
        @NotNull ProfilerFiller profiler
    ) {
        List<Map.Entry<ResourceLocation, JsonElement>> sorted = new ArrayList<>(entries.entrySet());
        sorted.sort(Comparator.comparing(e -> e.getKey().toString()));

        List<TagRule> tagRules = new ArrayList<>();
        Map<ResourceLocation, RuleValues> exactRules = new HashMap<>();
        int loadedCount = 0;

        for (Map.Entry<ResourceLocation, JsonElement> entry : sorted) {
            ResourceLocation id = entry.getKey();
            if (!entry.getValue().isJsonObject()) {
                VoxelBreach.LOGGER.warn("Ignoring non-object material rule {}", id);
                continue;
            }
            ParsedRule parsed = parseRule(id, entry.getValue().getAsJsonObject());
            if (parsed == null) continue;
            loadedCount++;
            for (String target : parsed.targets()) {
                if (target.startsWith("#")) {
                    ResourceLocation tagId = ResourceLocation.tryParse(target.substring(1));
                    if (tagId == null) {
                        VoxelBreach.LOGGER.warn("Invalid block tag '{}' in material rule {}", target, id);
                        continue;
                    }
                    tagRules.add(new TagRule(TagKey.create(Registries.BLOCK, tagId), parsed.values()));
                } else {
                    ResourceLocation blockId = ResourceLocation.tryParse(target);
                    if (blockId == null) {
                        VoxelBreach.LOGGER.warn("Invalid block id '{}' in material rule {}", target, id);
                        continue;
                    }
                    exactRules.merge(blockId, parsed.values(), RuleValues::overrideWith);
                }
            }
        }

        current = (tagRules.isEmpty() && exactRules.isEmpty())
            ? Snapshot.EMPTY
            : new Snapshot(List.copyOf(tagRules), Map.copyOf(exactRules));
        VoxelBreach.LOGGER.debug(
            "Loaded {} VoxelBreach material rules ({} tag entries, {} exact block entries).",
            loadedCount, tagRules.size(), exactRules.size()
        );
    }

    /**
     * 解析单份材质规则 JSON（包内/单测可见，不依赖运行中的世界）。
     *
     * @param id   规则资源路径（用于日志）
     * @param json JSON 对象
     * @return 解析结果；若缺少有效目标则返回 {@code null}
     */
    public static @Nullable ParsedRule parseRule(@NotNull ResourceLocation id, @NotNull JsonObject json) {
        List<String> targets = new ArrayList<>();
        JsonElement blocksEl = json.get("blocks");
        if (blocksEl == null) {
            VoxelBreach.LOGGER.warn("Material rule {} is missing 'blocks' field; skipping.", id);
            return null;
        }
        if (blocksEl.isJsonArray()) {
            JsonArray arr = blocksEl.getAsJsonArray();
            for (JsonElement item : arr) {
                if (item.isJsonPrimitive() && item.getAsJsonPrimitive().isString()) {
                    String s = item.getAsString().trim();
                    if (!s.isEmpty()) targets.add(s);
                }
            }
        } else if (blocksEl.isJsonPrimitive() && blocksEl.getAsJsonPrimitive().isString()) {
            String s = blocksEl.getAsString().trim();
            if (!s.isEmpty()) targets.add(s);
        }
        if (targets.isEmpty()) {
            return null;
        }

        float radius = readOptionalMultiplier(json, "radius_multiplier");
        float depth = readOptionalMultiplier(json, "depth_multiplier");
        float heat = readOptionalMultiplier(json, "heat_multiplier");
        VoxelSurfaceStyle style = readOptionalSurfaceStyle(json, id);
        if (Float.isNaN(radius) && Float.isNaN(depth) && Float.isNaN(heat) && style == null) {
            return null;
        }
        return new ParsedRule(List.copyOf(targets), new RuleValues(radius, depth, heat, style));
    }

    /**
     * 纯数值按“tag 层 → 具体方块 ID 层”合成最终倍率与表面风格（供纯 JVM 单测验证覆盖与字段继承）。
     *
     * @param matchingTagRules   按稳定顺序命中的所有 {@code #tag} 规则值
     * @param matchingExactRules 按稳定顺序命中的所有具体方块 ID 规则值
     * @return 合成后的 {@link MaterialModifier}
     */
    @NotNull
    public static MaterialModifier resolveValues(
        @NotNull List<RuleValues> matchingTagRules,
        @NotNull List<RuleValues> matchingExactRules
    ) {
        float r = 1.0f;
        float d = 1.0f;
        float h = 1.0f;
        VoxelSurfaceStyle s = null;
        for (RuleValues rv : matchingTagRules) {
            if (!Float.isNaN(rv.radiusMultiplier())) r = rv.radiusMultiplier();
            if (!Float.isNaN(rv.depthMultiplier())) d = rv.depthMultiplier();
            if (!Float.isNaN(rv.heatMultiplier())) h = rv.heatMultiplier();
            if (rv.surfaceStyle() != null) s = rv.surfaceStyle();
        }
        for (RuleValues rv : matchingExactRules) {
            if (!Float.isNaN(rv.radiusMultiplier())) r = rv.radiusMultiplier();
            if (!Float.isNaN(rv.depthMultiplier())) d = rv.depthMultiplier();
            if (!Float.isNaN(rv.heatMultiplier())) h = rv.heatMultiplier();
            if (rv.surfaceStyle() != null) s = rv.surfaceStyle();
        }
        return new MaterialModifier(r, d, h, s);
    }

    private static float readOptionalMultiplier(JsonObject json, String key) {
        JsonElement el = json.get(key);
        if (el == null || !el.isJsonPrimitive() || !el.getAsJsonPrimitive().isNumber()) {
            return Float.NaN;
        }
        float v = el.getAsFloat();
        if (!Float.isFinite(v)) return Float.NaN;
        return Math.max(0.0f, Math.min(4.0f, v));
    }

    private static @Nullable VoxelSurfaceStyle readOptionalSurfaceStyle(JsonObject json, ResourceLocation ruleId) {
        JsonElement el = json.get("surface_style");
        if (el == null || !el.isJsonPrimitive() || !el.getAsJsonPrimitive().isString()) {
            return null;
        }
        String raw = el.getAsString().trim().toUpperCase(Locale.ROOT);
        if (raw.isEmpty()) return null;
        try {
            return VoxelSurfaceStyle.valueOf(raw);
        } catch (IllegalArgumentException ignored) {
            VoxelBreach.LOGGER.warn("Unknown surface_style '{}' in material rule {}; expected standard/chipped/blocky.", raw, ruleId);
            return null;
        }
    }

    /**
     * 最终生效的材质三倍率与可选表面风格覆盖。
     *
     * @param radiusMultiplier 弹孔半径倍率
     * @param depthMultiplier  穿孔深度倍率
     * @param heatMultiplier   红热发光倍率
     * @param surfaceStyle     可选表面风格覆盖（{@code null} 表示沿用服务端全局配置）
     */
    public record MaterialModifier(
        float radiusMultiplier,
        float depthMultiplier,
        float heatMultiplier,
        @Nullable VoxelSurfaceStyle surfaceStyle
    ) {
    }

    /**
     * 单条规则中显式声明的字段（未声明的数值字段为 {@link Float#NaN}，未声明的表面风格为 {@code null}）。
     *
     * @param radiusMultiplier 可选半径倍率（未指定为 {@code NaN}）
     * @param depthMultiplier  可选深度倍率（未指定为 {@code NaN}）
     * @param heatMultiplier   可选红热倍率（未指定为 {@code NaN}）
     * @param surfaceStyle     可选表面风格覆盖（未指定为 {@code null}）
     */
    public record RuleValues(
        float radiusMultiplier,
        float depthMultiplier,
        float heatMultiplier,
        @Nullable VoxelSurfaceStyle surfaceStyle
    ) {

        /**
         * 用更高优先级的规则逐字段覆盖当前规则（仅覆盖非 {@code NaN}/非 {@code null} 字段）。
         *
         * @param higher 覆盖方规则
         * @return 合并后的规则值
         */
        public RuleValues overrideWith(@NotNull RuleValues higher) {
            return new RuleValues(
                Float.isNaN(higher.radiusMultiplier) ? this.radiusMultiplier : higher.radiusMultiplier,
                Float.isNaN(higher.depthMultiplier) ? this.depthMultiplier : higher.depthMultiplier,
                Float.isNaN(higher.heatMultiplier) ? this.heatMultiplier : higher.heatMultiplier,
                higher.surfaceStyle != null ? higher.surfaceStyle : this.surfaceStyle
            );
        }
    }

    /**
     * 解析后的规则记录。
     *
     * @param targets 方块 ID 或 {@code #tag} 列表
     * @param values  倍率字段
     */
    public record ParsedRule(@NotNull List<String> targets, @NotNull RuleValues values) {
    }

    private record TagRule(TagKey<Block> tag, RuleValues values) {
    }

    private static final class Snapshot {
        static final Snapshot EMPTY = new Snapshot(List.of(), Map.of());

        private final List<TagRule> tagRules;
        private final Map<ResourceLocation, RuleValues> exactRules;
        private final ConcurrentHashMap<Block, MaterialModifier> cache = new ConcurrentHashMap<>();

        Snapshot(List<TagRule> tagRules, Map<ResourceLocation, RuleValues> exactRules) {
            this.tagRules = tagRules;
            this.exactRules = exactRules;
        }

        boolean isEmpty() {
            return tagRules.isEmpty() && exactRules.isEmpty();
        }

        MaterialModifier resolve(BlockState state) {
            Block block = state.getBlock();
            MaterialModifier cached = cache.get(block);
            if (cached != null) return cached;

            float r = 1.0f;
            float d = 1.0f;
            float h = 1.0f;
            VoxelSurfaceStyle s = null;
            for (TagRule tr : tagRules) {
                if (state.is(tr.tag())) {
                    RuleValues rv = tr.values();
                    if (!Float.isNaN(rv.radiusMultiplier())) r = rv.radiusMultiplier();
                    if (!Float.isNaN(rv.depthMultiplier())) d = rv.depthMultiplier();
                    if (!Float.isNaN(rv.heatMultiplier())) h = rv.heatMultiplier();
                    if (rv.surfaceStyle() != null) s = rv.surfaceStyle();
                }
            }
            ResourceLocation blockId = BuiltInRegistries.BLOCK.getKey(block);
            RuleValues exact = exactRules.get(blockId);
            if (exact != null) {
                if (!Float.isNaN(exact.radiusMultiplier())) r = exact.radiusMultiplier();
                if (!Float.isNaN(exact.depthMultiplier())) d = exact.depthMultiplier();
                if (!Float.isNaN(exact.heatMultiplier())) h = exact.heatMultiplier();
                if (exact.surfaceStyle() != null) s = exact.surfaceStyle();
            }

            MaterialModifier mod = (r == 1.0f && d == 1.0f && h == 1.0f && s == null)
                ? IDENTITY
                : new MaterialModifier(r, d, h, s);
            cache.put(block, mod);
            return mod;
        }
    }
}
