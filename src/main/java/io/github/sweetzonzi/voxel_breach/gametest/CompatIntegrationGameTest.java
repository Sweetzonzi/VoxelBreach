package io.github.sweetzonzi.voxel_breach.gametest;

import io.github.sweetzonzi.voxel_breach.VoxelBreach;
import io.github.sweetzonzi.voxel_breach.compat.SbwBreachCompat;
import io.github.sweetzonzi.voxel_breach.core.ProjectilePenetrationHandler;
import io.github.sweetzonzi.voxel_carve.api.TerrainVoxelDamage;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.RegisterGameTestsEvent;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.LogicalSide;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.registries.ForgeRegistries;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.LinkedList;
import java.util.UUID;

/**
 * 1.20.1 Forge 可选第三方模组（TaCZ & SuperbWarfare）端到端 GameTest 集成测试。
 * <p>
 * 仅在对应模组已加载时通过 {@link RegisterGameTestsEvent} 条件注册，
 * 零编译期硬依赖（全反射调用），且随 {@code gametest/} 包被排除于发布 JAR 之外。
 */
@PrefixGameTestTemplate(false)
@Mod.EventBusSubscriber(modid = VoxelBreach.MOD_ID, bus = Mod.EventBusSubscriber.Bus.MOD)
public final class CompatIntegrationGameTest {

    private CompatIntegrationGameTest() {
    }

    @SubscribeEvent
    public static void onRegisterGameTests(RegisterGameTestsEvent event) {
        if (ModList.get().isLoaded("tacz")) {
            register(event, "taczBulletPenetratesThinWallAndAttenuatesWallBangDamage");
        }
        if (ModList.get().isLoaded("superbwarfare")) {
            register(event, "sbwProjectileEntityPenetratesAndRespectsExplosiveGuard");
            register(event, "sbwSmallCannonShellApPenetratesAndStopsWithoutDoubleCarve");
            register(event, "sbwRayBeamAblatesAndPiercesWallViaMixin");
            register(event, "sbwCustomExplosionCarvesExposedCraterRim");
        }
    }

    private static void register(RegisterGameTestsEvent event, String methodName) {
        try {
            event.register(CompatIntegrationGameTest.class.getMethod(methodName, GameTestHelper.class));
        } catch (NoSuchMethodException e) {
            throw new IllegalStateException("Missing compat GameTest method: " + methodName, e);
        }
    }

    // -------------------------------------------------------------------------
    // TaCZ 端到端集成测试
    // -------------------------------------------------------------------------

    @GameTest(templateNamespace = VoxelBreach.MOD_ID, template = "empty_platform", batch = "voxelBreachTacz", timeoutTicks = 60)
    public static void taczBulletPenetratesThinWallAndAttenuatesWallBangDamage(GameTestHelper helper) throws Exception {
        ServerLevel level = helper.getLevel();
        EntityType<?> bulletType = ForgeRegistries.ENTITY_TYPES.getValue(new ResourceLocation("tacz", "bullet"));
        helper.assertTrue(bulletType != null, "应存在 tacz:bullet 实体类型");

        Projectile bullet = (Projectile) bulletType.create(level);
        helper.assertTrue(bullet != null, "应能创建真实 EntityKineticBullet");

        Class<?> bulletClass = bullet.getClass();
        Class<?> pairClass = Class.forName("com.tacz.guns.resource.pojo.data.gun.ExtraDamage$DistanceDamagePair");
        Constructor<?> pairCtor = pairClass.getConstructor(float.class, float.class);
        LinkedList<Object> damagePairs = new LinkedList<>();
        damagePairs.add(pairCtor.newInstance(100.0f, 18.0f));

        BlockPos plankPos = helper.absolutePos(new BlockPos(2, 2, 2));
        helper.setBlock(2, 2, 2, Blocks.OAK_PLANKS);
        Vec3 startPos = new Vec3(plankPos.getX() + 0.5, plankPos.getY() + 0.5, plankPos.getZ() - 0.5);
        Vec3 hitLoc = new Vec3(plankPos.getX() + 0.5, plankPos.getY() + 0.5, plankPos.getZ());
        Vec3 initVel = new Vec3(0.0, 0.0, 5.0);

        setField(bulletClass, bullet, "startPos", startPos);
        setField(bulletClass, bullet, "damageAmount", damagePairs);
        setField(bulletClass, bullet, "distanceAmount", 100.0f);
        setField(bulletClass, bullet, "damageModifier", 1.0f);
        setField(bulletClass, bullet, "shotDamageMultiplier", 1.0f);
        bullet.setPos(startPos);
        bullet.setDeltaMovement(initVel);

        Method getDamage = bulletClass.getMethod("getDamage", Vec3.class);
        float sampleDmg = (float) getDamage.invoke(bullet, hitLoc);
        helper.assertTrue(Math.abs(sampleDmg - 18.0f) < 0.25f, "TaCZ 子弹 getDamage 应接近 18.0，实际=" + sampleDmg);

        BlockHitResult plankHit = new BlockHitResult(hitLoc, Direction.NORTH, plankPos, false);
        Method onHitBlock = findDeclaredMethod(bulletClass, "onHitBlock", BlockHitResult.class, Vec3.class, Vec3.class);
        onHitBlock.invoke(bullet, plankHit, startPos, hitLoc);

        helper.assertTrue(bullet.isAlive(), "TaCZ 18 伤步枪弹击穿 1m 橡木板后应保持存活续飞");
        helper.assertTrue(TerrainVoxelDamage.hasDamage(level, plankPos), "TaCZ 穿墙后橡木板应留有微体素弹孔");
        helper.assertTrue(TerrainVoxelDamage.getRemainingSolidRatio(level, plankPos) < 1.0f, "橡木板剩余实心率应小于 1.0");
        helper.assertTrue(bullet.getDeltaMovement().length() < initVel.length(), "TaCZ 子弹穿墙后速度应衰减");

        float retention = ProjectilePenetrationHandler.getDamageRetention(bullet);
        helper.assertTrue(retention > 0.05f && retention < 0.999f,
            "TaCZ 子弹穿墙后累计伤害保留率应在 (0.05, 0.999) 内，实际=" + retention);

        // 验证 EntityHurtByGunEvent$Pre 按累计穿透保留率缩放实体伤害
        Class<?> hurtPreClass = Class.forName("com.tacz.guns.api.event.common.EntityHurtByGunEvent$Pre");
        ArmorStand target = new ArmorStand(level, plankPos.getX() + 0.5, plankPos.getY(), plankPos.getZ() + 2.5);
        Class<?> pairApache = Class.forName("org.apache.commons.lang3.tuple.Pair");
        Constructor<?> hurtCtor = hurtPreClass.getConstructor(
            Entity.class, Entity.class, LivingEntity.class,
            ResourceLocation.class, ResourceLocation.class,
            float.class, pairApache, boolean.class, float.class, LogicalSide.class
        );
        Event hurtEvent = (Event) hurtCtor.newInstance(
            bullet, target, null,
            new ResourceLocation("tacz", "ak47"), new ResourceLocation("tacz", "ak47_display"),
            20.0f, null, false, 1.5f, LogicalSide.SERVER
        );
        MinecraftForge.EVENT_BUS.post(hurtEvent);
        float scaledBase = (float) hurtPreClass.getMethod("getBaseAmount").invoke(hurtEvent);
        float expectedBase = 20.0f * retention;
        helper.assertTrue(Math.abs(scaledBase - expectedBase) < 0.05f,
            "EntityHurtByGunEvent.Pre baseAmount 应缩放为 " + expectedBase + "，实际=" + scaledBase);

        // 黑曜石阻挡验证：派发真实 AmmoHitBlockEvent，应不被取消
        BlockPos obsPos = helper.absolutePos(new BlockPos(4, 2, 2));
        helper.setBlock(4, 2, 2, Blocks.OBSIDIAN);
        Projectile obsBullet = (Projectile) bulletType.create(level);
        helper.assertTrue(obsBullet != null, "应能创建第二发 TaCZ 子弹");
        Vec3 obsStart = new Vec3(obsPos.getX() + 0.5, obsPos.getY() + 0.5, obsPos.getZ() - 0.5);
        Vec3 obsHitLoc = new Vec3(obsPos.getX() + 0.5, obsPos.getY() + 0.5, obsPos.getZ());
        setField(bulletClass, obsBullet, "startPos", obsStart);
        setField(bulletClass, obsBullet, "damageAmount", damagePairs);
        setField(bulletClass, obsBullet, "distanceAmount", 100.0f);
        setField(bulletClass, obsBullet, "damageModifier", 1.0f);
        setField(bulletClass, obsBullet, "shotDamageMultiplier", 1.0f);
        obsBullet.setPos(obsStart);
        obsBullet.setDeltaMovement(initVel);

        Class<?> hitEventClass = Class.forName("com.tacz.guns.api.event.server.AmmoHitBlockEvent");
        BlockHitResult obsHit = new BlockHitResult(obsHitLoc, Direction.NORTH, obsPos, false);
        Event obsEvent = (Event) hitEventClass
            .getConstructor(Level.class, BlockHitResult.class, net.minecraft.world.level.block.state.BlockState.class, bulletClass)
            .newInstance(level, obsHit, level.getBlockState(obsPos), obsBullet);
        MinecraftForge.EVENT_BUS.post(obsEvent);
        helper.assertTrue(!obsEvent.isCanceled(), "TaCZ 18 伤步枪弹命中 1m 黑曜石不应取消命中（应可靠阻挡）");

        helper.succeed();
    }

    // -------------------------------------------------------------------------
    // SuperbWarfare 端到端集成测试
    // -------------------------------------------------------------------------

    @GameTest(templateNamespace = VoxelBreach.MOD_ID, template = "empty_platform", batch = "voxelBreachSbwBullet", timeoutTicks = 60)
    public static void sbwProjectileEntityPenetratesAndRespectsExplosiveGuard(GameTestHelper helper) throws Exception {
        ServerLevel level = helper.getLevel();
        Class<?> projClass = Class.forName("com.atsuishio.superbwarfare.entity.projectile.ProjectileEntity");
        Projectile bullet = createSbwProjectile(level, "superbwarfare:projectile", projClass);

        boolean throughFlightReady = readSbwField(SbwBreachCompat.class, "mhProjSetDamage") != null
            && (readSbwField(SbwBreachCompat.class, "mhPropsExplosionDamage") != null
                || readSbwField(SbwBreachCompat.class, "mhProjExplosionDamage") != null);

        BlockPos plankPos = helper.absolutePos(new BlockPos(2, 2, 2));
        helper.setBlock(2, 2, 2, Blocks.OAK_PLANKS);
        Vec3 startPos = new Vec3(plankPos.getX() + 0.5, plankPos.getY() + 0.5, plankPos.getZ() - 0.5);
        Vec3 hitLoc = new Vec3(plankPos.getX() + 0.5, plankPos.getY() + 0.5, plankPos.getZ());
        Vec3 oldVel = new Vec3(0.0, 0.0, 6.0);

        invokeOptional(bullet, "setDamage", float.class, 18.0f);
        invokeOptional(bullet, "setExplosionDamage", float.class, 0.0f);
        invokeOptional(bullet, "setExplosionRadius", float.class, 0.0f);
        bullet.setPos(startPos);
        bullet.setDeltaMovement(oldVel);

        BlockHitResult plankHit = new BlockHitResult(hitLoc, Direction.NORTH, plankPos, false);
        Method onHit1 = findDeclaredMethodOrNull(projClass, "onHitBlock", BlockHitResult.class);
        if (onHit1 != null) {
            onHit1.invoke(bullet, plankHit);
        } else {
            Method onHit2 = findDeclaredMethod(projClass, "onHitBlock", Vec3.class, BlockHitResult.class);
            onHit2.invoke(bullet, startPos, plankHit);
        }

        if (throughFlightReady) {
            helper.assertTrue(TerrainVoxelDamage.hasDamage(level, plankPos), "SBW 纯动能步枪弹命中橡木板应雕刻微体素弹孔");
            helper.assertTrue(bullet.isAlive(), "SBW 纯动能步枪弹击穿橡木板后应保持存活");
            float newDamage = (float) projClass.getMethod("getDamage").invoke(bullet);
            helper.assertTrue(newDamage < 18.0f && newDamage >= 0.5f,
                "SBW 子弹穿墙后伤害应衰减至 [0.5, 18)，实际=" + newDamage);
            double nextZ = bullet.position().add(oldVel).z;
            helper.assertTrue(nextZ > plankPos.getZ() + 1.0,
                "SBW 子弹按 oldVel 步进后应落到橡木板背面以外，实际 nextZ=" + nextZ + " plankZ=" + plankPos.getZ());
        } else {
            VoxelBreach.LOGGER.info("SBW legacy version detected (throughFlightReady=false): verified non-crashing onHitBlock.");
        }

        // 爆炸弹保护验证：带爆炸伤害/半径的 ProjectileEntity 派发 ProjectileHitEvent$HitBlock 不得被取消
        Class<?> hitBlockEventClass = findClassOrNull("com.atsuishio.superbwarfare.api.event.ProjectileHitEvent$HitBlock");
        if (hitBlockEventClass != null && throughFlightReady) {
            BlockPos expPos = helper.absolutePos(new BlockPos(4, 2, 2));
            helper.setBlock(4, 2, 2, Blocks.OAK_PLANKS);
            Projectile expBullet = createSbwProjectile(level, "superbwarfare:projectile", projClass);
            invokeOptional(expBullet, "setDamage", float.class, 18.0f);
            invokeOptional(expBullet, "setExplosionDamage", float.class, 10.0f);
            invokeOptional(expBullet, "setExplosionRadius", float.class, 2.0f);
            Vec3 expHitLoc = new Vec3(expPos.getX() + 0.5, expPos.getY() + 0.5, expPos.getZ());
            expBullet.setPos(expHitLoc.add(0, 0, -0.5));
            expBullet.setDeltaMovement(oldVel);

            Event expEvent = (Event) hitBlockEventClass
                .getConstructor(BlockPos.class, net.minecraft.world.level.block.state.BlockState.class, Direction.class,
                    Entity.class, Projectile.class, Vec3.class)
                .newInstance(expPos, level.getBlockState(expPos), Direction.NORTH, null, expBullet, expHitLoc);
            MinecraftForge.EVENT_BUS.post(expEvent);
            helper.assertTrue(!expEvent.isCanceled(), "SBW 爆炸弹命中方块不应被误判为纯动能穿墙取消");
        }

        helper.succeed();
    }

    @GameTest(templateNamespace = VoxelBreach.MOD_ID, template = "empty_platform", batch = "voxelBreachSbwAutocannon", timeoutTicks = 60)
    public static void sbwSmallCannonShellApPenetratesAndStopsWithoutDoubleCarve(GameTestHelper helper) throws Exception {
        ServerLevel level = helper.getLevel();
        Class<?> shellClass = Class.forName("com.atsuishio.superbwarfare.entity.projectile.SmallCannonShellEntity");
        boolean apReady = Boolean.TRUE.equals(readSbwField(SbwBreachCompat.class, "smallCannonApReady"));

        // 用例 A：30mm AP（damage=65, explosionDamage=8, explosionRadius=2）击中石砖墙
        Projectile apShell = createSbwProjectile(level, "superbwarfare:small_cannon_shell", shellClass);
        BlockPos stonePos = helper.absolutePos(new BlockPos(2, 2, 2));
        helper.setBlock(2, 2, 2, Blocks.STONE_BRICKS);
        Vec3 hitLoc = new Vec3(stonePos.getX() + 0.5, stonePos.getY() + 0.5, stonePos.getZ());
        apShell.setPos(hitLoc.add(0, 0, -0.5));
        apShell.setDeltaMovement(new Vec3(0.0, 0.0, 6.0));
        setSbwFastProjectileProps(shellClass, apShell, 65.0f, 8.0f, 2.0f);

        Method onHitBlock = findDeclaredMethod(shellClass, "onHitBlock", BlockHitResult.class);
        onHitBlock.invoke(apShell, new BlockHitResult(hitLoc, Direction.NORTH, stonePos, false));

        if (!apReady) {
            VoxelBreach.LOGGER.info("SBW legacy version detected (smallCannonApReady=false): verified non-crashing SmallCannonShellEntity.");
            helper.succeed();
            return;
        }

        helper.assertTrue(level.getBlockState(stonePos).is(Blocks.STONE_BRICKS),
            "30mm 机炮 AP 应由 Mixin 接管雕刻微体素孔，不应随机整块删除石砖");
        helper.assertTrue(TerrainVoxelDamage.hasDamage(level, stonePos), "石砖墙应留下机炮 AP 微体素损伤");
        float remaining = TerrainVoxelDamage.getRemainingSolidRatio(level, stonePos);
        helper.assertTrue(remaining > 0.30f,
            "机炮 AP 应只雕刻一次（防 HitBlock + afterHitBlock 双雕坍塌），剩余实心率=" + remaining);
        helper.assertTrue(apShell.isAlive(), "30mm 机炮 AP 击穿 1m 石砖后应继续飞行");
        float newDmg = readSbwFastDamage(shellClass, apShell);
        helper.assertTrue(newDmg < 65.0f && newDmg >= 1.0f,
            "30mm 机炮 AP 击穿后伤害应衰减至 [1, 65)，实际=" + newDmg);
        double nextZ = apShell.position().add(apShell.getDeltaMovement()).z;
        helper.assertTrue(nextZ > stonePos.getZ() + 1.0,
            "30mm 机炮 AP 穿出后按新速度步进应位于石砖背面以外，实际 nextZ=" + nextZ + " stoneZ=" + stonePos.getZ());

        // 用例 B：低能 AP（damage=25, explosionDamage=4, explosionRadius=1.5）击中铁块应卡停留盲孔并销毁
        Projectile stopShell = createSbwProjectile(level, "superbwarfare:small_cannon_shell", shellClass);
        BlockPos ironPos = helper.absolutePos(new BlockPos(4, 2, 2));
        helper.setBlock(4, 2, 2, Blocks.IRON_BLOCK);
        Vec3 ironHit = new Vec3(ironPos.getX() + 0.5, ironPos.getY() + 0.5, ironPos.getZ());
        stopShell.setPos(ironHit.add(0, 0, -0.5));
        stopShell.setDeltaMovement(new Vec3(0.0, 0.0, 6.0));
        setSbwFastProjectileProps(shellClass, stopShell, 25.0f, 4.0f, 1.5f);

        onHitBlock.invoke(stopShell, new BlockHitResult(ironHit, Direction.NORTH, ironPos, false));
        helper.assertTrue(level.getBlockState(ironPos).is(Blocks.IRON_BLOCK), "低能机炮 AP 不应整块删除铁块");
        helper.assertTrue(TerrainVoxelDamage.hasDamage(level, ironPos), "低能机炮 AP 卡停铁块时仍应雕出微体素盲孔");
        helper.assertTrue(!stopShell.isAlive(), "低能机炮 AP 卡停铁块后应被销毁");

        helper.succeed();
    }

    @GameTest(templateNamespace = VoxelBreach.MOD_ID, template = "empty_platform", batch = "voxelBreachSbwRay", timeoutTicks = 60)
    public static void sbwRayBeamAblatesAndPiercesWallViaMixin(GameTestHelper helper) throws Exception {
        Class<?> paramsClass = findClassOrNull("com.atsuishio.superbwarfare.data.gun.ShootParameters");
        Item repairItem = ForgeRegistries.ITEMS.getValue(new ResourceLocation("superbwarfare", "repair_tool"));
        if (paramsClass == null || repairItem == null) {
            VoxelBreach.LOGGER.info("SBW legacy version detected (ShootParameters or repair_tool absent): skipping ray beam test.");
            helper.succeed();
            return;
        }

        ServerLevel level = helper.getLevel();
        boolean rayReady = readSbwField(SbwBreachCompat.class, "mhShootPreGetParams") != null;
        helper.assertTrue(rayReady, "SbwBreachCompat 射线光束绑定应已就绪");

        BlockPos frontPos = helper.absolutePos(new BlockPos(2, 2, 2));
        BlockPos backPos = helper.absolutePos(new BlockPos(2, 2, 3));
        helper.setBlock(2, 2, 2, Blocks.OAK_PLANKS);
        helper.setBlock(2, 2, 3, Blocks.OAK_PLANKS);

        Vec3 shootPos = new Vec3(frontPos.getX() + 0.5, frontPos.getY() + 0.5, frontPos.getZ() - 0.5);
        Vec3 shootDir = new Vec3(0.0, 0.0, 1.0);
        ArmorStand shooter = new ArmorStand(level, shootPos.x, shootPos.y - 0.5, shootPos.z);
        level.addFreshEntity(shooter);

        ItemStack stack = new ItemStack(repairItem);
        Class<?> gunDataClass = Class.forName("com.atsuishio.superbwarfare.data.gun.GunData");
        Object gunData = gunDataClass.getMethod("from", ItemStack.class).invoke(null, stack);

        Constructor<?> paramsCtor = paramsClass.getConstructor(
            Entity.class, Entity.class, ServerLevel.class, Vec3.class, Vec3.class,
            gunDataClass, double.class, boolean.class, UUID.class, Vec3.class
        );
        Class<?> shootPreClass = Class.forName("com.atsuishio.superbwarfare.api.event.ShootEvent$Pre");
        Class<?> shootPostClass = Class.forName("com.atsuishio.superbwarfare.api.event.ShootEvent$Post");
        Constructor<?> preCtor = shootPreClass.getConstructor(paramsClass);
        Constructor<?> postCtor = shootPostClass.getConstructor(paramsClass);
        Method shootRay = repairItem.getClass().getMethod("shootRay", paramsClass);

        for (int i = 0; i < 12; i++) {
            Object params = paramsCtor.newInstance(shooter, shooter, level, shootPos, shootDir, gunData, 0.0, false, null, null);
            MinecraftForge.EVENT_BUS.post((Event) preCtor.newInstance(params));
            shootRay.invoke(repairItem, params);
            MinecraftForge.EVENT_BUS.post((Event) postCtor.newInstance(params));
        }

        helper.assertTrue(TerrainVoxelDamage.hasDamage(level, frontPos), "连续光束应在前排橡木板上烧蚀微体素孔洞");
        helper.assertTrue(TerrainVoxelDamage.hasDamage(level, backPos),
            "连续光束烧穿前排橡木板后应经 SbwRayBeamMixin 穿透并在后排橡木板留下烧蚀损伤"
                + " (frontRatio=" + TerrainVoxelDamage.getRemainingSolidRatio(level, frontPos) + ")");

        helper.succeed();
    }

    @GameTest(templateNamespace = VoxelBreach.MOD_ID, template = "empty_platform", batch = "voxelBreachSbwExplosion", timeoutTicks = 60)
    public static void sbwCustomExplosionCarvesExposedCraterRim(GameTestHelper helper) throws Exception {
        ServerLevel level = helper.getLevel();
        for (int dx = 0; dx <= 4; dx++) {
            for (int dy = 1; dy <= 3; dy++) {
                for (int dz = 0; dz <= 4; dz++) {
                    helper.setBlock(dx, dy, dz, Blocks.STONE_BRICKS);
                }
            }
        }
        helper.setBlock(2, 2, 2, Blocks.AIR);
        BlockPos center = helper.absolutePos(new BlockPos(2, 2, 2));

        Class<?> expClass = Class.forName("com.atsuishio.superbwarfare.tools.CustomExplosion");
        Constructor<?> ctor = expClass.getConstructor(
            Level.class, Entity.class, float.class, double.class, double.class, double.class,
            float.class, Explosion.BlockInteraction.class
        );
        Object explosion = ctor.newInstance(
            level, null, 80.0f,
            center.getX() + 0.5, center.getY() + 0.5, center.getZ() + 0.5,
            4.0f, Explosion.BlockInteraction.DESTROY
        );
        expClass.getMethod("explode").invoke(explosion);
        expClass.getMethod("finalizeExplosion", boolean.class).invoke(explosion, false);

        int damaged = 0;
        for (int dx = -1; dx <= 5; dx++) {
            for (int dy = 0; dy <= 4; dy++) {
                for (int dz = -1; dz <= 5; dz++) {
                    BlockPos p = helper.absolutePos(new BlockPos(dx, dy, dz));
                    if (TerrainVoxelDamage.hasDamage(level, p)) {
                        damaged++;
                    }
                }
            }
        }
        helper.assertTrue(damaged > 0, "SBW CustomExplosion 应在存活坑壁砖块上雕刻微体素弹坑边缘，实际 damaged=" + damaged);
        helper.succeed();
    }

    // -------------------------------------------------------------------------
    // 反射辅助
    // -------------------------------------------------------------------------

    private static Projectile createSbwProjectile(ServerLevel level, String entityId, Class<?> expectedClass) throws Exception {
        EntityType<?> type = ForgeRegistries.ENTITY_TYPES.getValue(new ResourceLocation(entityId));
        if (type != null) {
            Entity e = type.create(level);
            if (e instanceof Projectile p && expectedClass.isInstance(p)) {
                return p;
            }
        }
        Constructor<?> ctor = expectedClass.getConstructor(Level.class);
        return (Projectile) ctor.newInstance(level);
    }

    private static void setSbwFastProjectileProps(
        Class<?> shellClass, Projectile shell, float damage, float expDamage, float expRadius
    ) throws Exception {
        if (!tryInvokeSetter(shell, "setDamage", float.class, damage)) {
            setField(shellClass, shell, "damage", damage);
        }
        if (!tryInvokeSetter(shell, "setExplosionDamage", float.class, expDamage)) {
            setField(shellClass, shell, "explosionDamage", expDamage);
        }
        if (!tryInvokeSetter(shell, "setExplosionRadius", float.class, expRadius)) {
            setField(shellClass, shell, "explosionRadius", expRadius);
        }
    }

    private static float readSbwFastDamage(Class<?> shellClass, Projectile shell) throws Exception {
        Method m = findMethodOrNull(shellClass, "getDamage");
        if (m != null) {
            return (float) m.invoke(shell);
        }
        return (float) readField(shellClass, shell, "damage");
    }

    private static @Nullable Class<?> findClassOrNull(String fqcn) {
        try {
            return Class.forName(fqcn);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static @Nullable Object readSbwField(Class<?> owner, String name) {
        try {
            Field f = owner.getDeclaredField(name);
            f.setAccessible(true);
            return f.get(null);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Object readField(Class<?> owner, Object instance, String name) throws Exception {
        Class<?> cur = owner;
        while (cur != null && cur != Object.class) {
            try {
                Field f = cur.getDeclaredField(name);
                f.setAccessible(true);
                return f.get(instance);
            } catch (NoSuchFieldException ignored) {
                cur = cur.getSuperclass();
            }
        }
        throw new NoSuchFieldException(owner.getName() + "#" + name);
    }

    private static void setField(Class<?> owner, Object instance, String name, Object value) throws Exception {
        Class<?> cur = owner;
        while (cur != null && cur != Object.class) {
            try {
                Field f = cur.getDeclaredField(name);
                f.setAccessible(true);
                f.set(instance, value);
                return;
            } catch (NoSuchFieldException ignored) {
                cur = cur.getSuperclass();
            }
        }
        throw new NoSuchFieldException(owner.getName() + "#" + name);
    }

    private static Method findDeclaredMethod(Class<?> owner, String name, Class<?>... params) throws NoSuchMethodException {
        Method m = findDeclaredMethodOrNull(owner, name, params);
        if (m == null) {
            throw new NoSuchMethodException(owner.getName() + "#" + name);
        }
        return m;
    }

    private static @Nullable Method findDeclaredMethodOrNull(Class<?> owner, String name, Class<?>... params) {
        Class<?> cur = owner;
        while (cur != null && cur != Object.class) {
            try {
                Method m = cur.getDeclaredMethod(name, params);
                m.setAccessible(true);
                return m;
            } catch (NoSuchMethodException ignored) {
                cur = cur.getSuperclass();
            }
        }
        return null;
    }

    private static @Nullable Method findMethodOrNull(Class<?> owner, String name, Class<?>... params) {
        try {
            return owner.getMethod(name, params);
        } catch (NoSuchMethodException ignored) {
            return null;
        }
    }

    private static boolean tryInvokeSetter(Object target, String name, Class<?> paramType, Object value) {
        Method m = findMethodOrNull(target.getClass(), name, paramType);
        if (m == null) return false;
        try {
            m.invoke(target, value);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static void invokeOptional(Object target, String name, Class<?> paramType, Object value) {
        tryInvokeSetter(target, name, paramType, value);
    }
}
