package com.example.transcenmod.event;

import com.example.transcenmod.TranscenMod;
import com.example.transcenmod.entity.TranscenLightningBolt;
import com.example.transcenmod.entity.TranscenZombie;
import com.example.transcenmod.network.ClientRemovePacket;
import com.example.transcenmod.network.RenderSyncPacket;
import com.example.transcenmod.network.MarkAnnihilatedPacket;
import com.example.transcenmod.util.CustomAddEntity;
import com.example.transcenmod.util.CustomEntityRemover;
import com.example.transcenmod.util.UnsafeContainerAccess;
import net.minecraft.core.SectionPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.entity.EntityInLevelCallback;
import net.minecraft.world.level.entity.EntitySection;
import net.minecraft.world.level.entity.EntitySectionStorage;
import net.minecraft.world.level.entity.PersistentEntitySectionManager;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.CommandEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.entity.living.MobSpawnEvent;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.network.PacketDistributor;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public class TranscenEvents
{

    private static final int STRIKE_TICKS = 10;
    private static final int BOLTS_PER_TICK = 2;
    private static final int CLIENT_REMOVE_DELAY_TICKS = 40;

    private static boolean sweeping;
    private static long lastSweptTick = Long.MIN_VALUE;

    private static Boolean lastRenderActive;
    private static float lastRenderProgress = -1.0F;

    @SubscribeEvent(priority = EventPriority.HIGHEST, receiveCanceled = true)
    public static void onEntityTickHighest(LivingEvent.LivingTickEvent event)
    {
        event.setCanceled(true);

        Entity entity = event.getEntity();

        if (entity.level().isClientSide
                && com.example.transcenmod.client.AnnihilatedShell.isAnnihilated(entity.getUUID()))
                {
            return;
        }

        executeCoreLogic(entity);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public static void onEntityTickLowest(LivingEvent.LivingTickEvent event)
    {
        event.setCanceled(false);
    }

    private static final long LOCKED_TIME = 18000L;

    public static void forceNightAndStorm(ServerLevel level)
    {
        boolean present = false;
        for (Entity entity : snapshot(level))
        {
            if (entity instanceof TranscenZombie)
            {
                present = true;
                break;
            }
        }
        if (!present && !TranscenMod.ZOMBIE_POSITIONS.isEmpty())
        {
            present = true;
        }
        if (!present)
        {
            return;
        }
        if (level.getDayTime() != LOCKED_TIME)
        {
            level.setDayTime(LOCKED_TIME);
        }
        if (!level.isRaining() || !level.isThundering())
        {
            level.setWeatherParameters(0, 6000, true, true);
        }
    }

    public static void onPlayerTick(Player player)
    {
        keepEggHolderAlive(player);
    }

    public static boolean isHoldingEgg(Player player)
    {
        return player.getMainHandItem().is(TranscenMod.TRANSCEN_SPAWN_EGG.get())
                || player.getOffhandItem().is(TranscenMod.TRANSCEN_SPAWN_EGG.get());
    }

    private static final float EGG_HOLDER_HEALTH = 20.0F;

    public static float eggHolderHealth()
    {
        return EGG_HOLDER_HEALTH;
    }

    public static boolean isCarryingEgg(Player player)
    {
        long tick = player.level().getGameTime();
        if (player.getUUID().equals(eggCachePlayer) && tick == eggCacheTick)
        {
            return eggCacheValue;
        }
        boolean carried = false;
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++)
        {
            if (player.getInventory().getItem(slot).is(TranscenMod.TRANSCEN_SPAWN_EGG.get()))
            {
                carried = true;
                break;
            }
        }
        eggCachePlayer = player.getUUID();
        eggCacheTick = tick;
        eggCacheValue = carried;
        return carried;
    }

    private static java.util.UUID eggCachePlayer;
    private static long eggCacheTick = Long.MIN_VALUE;
    private static boolean eggCacheValue;

    private static void keepEggHolderAlive(Player player)
    {
        if (player.level().isClientSide || player.isCreative() || player.isSpectator())
        {
            return;
        }
        if (!isCarryingEgg(player))
        {
            return;
        }
        if (player.getHealth() < EGG_HOLDER_HEALTH)
        {
            player.setHealth(EGG_HOLDER_HEALTH);
        }
    }

    public static boolean cancelHurt(LivingEntity entity)
    {
        if (!(entity instanceof Player))
        {
            return false;
        }
        Player player = (Player) entity;
        if (player.level().isClientSide || !isCarryingEgg(player))
        {
            return false;
        }
        player.setHealth(EGG_HOLDER_HEALTH);
        return true;
    }

    public static void onLivingDamage(LivingEntity entity)
    {
        if (!(entity instanceof Player))
        {
            return;
        }
        Player player = (Player) entity;
        if (player.level().isClientSide || !isCarryingEgg(player))
        {
            return;
        }
        player.setHealth(EGG_HOLDER_HEALTH);
    }

    public static boolean cancelDeath(LivingEntity entity)
    {
        if (!(entity instanceof Player))
        {
            return false;
        }
        Player player = (Player) entity;
        if (player.level().isClientSide || !isCarryingEgg(player))
        {
            return false;
        }
        player.setHealth(EGG_HOLDER_HEALTH);
        return true;
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST, receiveCanceled = true)
    public static void onLevelTickHighest(TickEvent.LevelTickEvent event)
    {
        if (event.phase != TickEvent.Phase.START)
        {
            return;
        }
        if (event.level instanceof ServerLevel)
        {
            guardedRespawn((ServerLevel) event.level);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public static void onLevelTickLowest(TickEvent.LevelTickEvent event)
    {
        if (event.phase != TickEvent.Phase.END)
        {
            return;
        }
        if (event.level instanceof ServerLevel)
        {
            ServerLevel level = (ServerLevel) event.level;
            guardedRespawn(level);
            forceNightAndStorm(level);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST, receiveCanceled = true)
    public static void onPlayerTickHighest(TickEvent.PlayerTickEvent event)
    {
        onPlayerTick(event.player);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST, receiveCanceled = true)
    public static void onRightClickBlockHighest(net.minecraftforge.event.entity.player.PlayerInteractEvent.RightClickBlock event)
    {
        TranscenMod.LOGGER.info("[transcen-test] RightClickBlock item={} client={} canceled={}",
                event.getItemStack().getItem(), event.getLevel().isClientSide(), event.isCanceled());
        if (event.getLevel().isClientSide)
        {
            return;
        }
        if (!(event.getItemStack().getItem() instanceof com.example.transcenmod.item.SpawnTranscenZombieItem))
        {
            return;
        }
        net.minecraft.world.item.context.UseOnContext context =
                new net.minecraft.world.item.context.UseOnContext(
                        event.getEntity(), event.getHand(), event.getHitVec());
        net.minecraft.world.InteractionResult result = event.getItemStack().getItem().useOn(context);
        TranscenMod.LOGGER.info("[transcen-test] spawn egg direct useOn result={}", result);
        if (result != net.minecraft.world.InteractionResult.PASS)
        {
            event.setCanceled(true);
            event.setCancellationResult(result);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public static void onLivingHurtLowest(LivingHurtEvent event)
    {
        if (cancelHurt(event.getEntity()))
        {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public static void onLivingDamageLowest(LivingDamageEvent event)
    {
        onLivingDamage(event.getEntity());
    }

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public static void onLivingDeathLowest(LivingDeathEvent event)
    {
        if (cancelDeath(event.getEntity()))
        {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST, receiveCanceled = true)
    public static void onEntityJoinHighest(EntityJoinLevelEvent event)
    {
        if (event.getEntity() instanceof TranscenZombie zombie)
        {
            event.setCanceled(false);
            zombie.activateDefenses(true);
            onEntityJoining(zombie, event.getLevel().isClientSide());
            return;
        }
        if (onEntityJoining(event.getEntity(), event.getLevel().isClientSide()))
        {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public static void onEntityJoinLowest(EntityJoinLevelEvent event)
    {
        if (event.getEntity() instanceof TranscenZombie zombie)
        {
            event.setCanceled(false);
            zombie.activateDefenses(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public static void onFinalizeSpawnLowest(MobSpawnEvent.FinalizeSpawn event)
    {
        if (event.getEntity() instanceof TranscenZombie zombie)
        {
            event.setCanceled(false);
            event.setSpawnCancelled(false);
            zombie.activateDefenses(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public static void onSpawnPositionCheckLowest(MobSpawnEvent.PositionCheck event)
    {
        if (event.getEntity() instanceof TranscenZombie)
        {
            event.setResult(Event.Result.ALLOW);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST, receiveCanceled = true)
    public static void onSummonCommand(CommandEvent event)
    {
        try
        {
            String raw = event.getParseResults().getReader().getString();
            if (raw == null) return;
            String trimmed = raw.trim();
            if (trimmed.startsWith("/")) trimmed = trimmed.substring(1).trim();
            if (!trimmed.toLowerCase(java.util.Locale.ROOT).startsWith("summon ")) return;
            String[] parts = trimmed.split("\\s+");
            if (parts.length < 2) return;
            String entityArg = parts[1].toLowerCase(java.util.Locale.ROOT);
            if (!entityArg.equals("transcenmod:transcen_zombie") && !entityArg.equals("transcen_zombie")) return;

            net.minecraft.commands.CommandSourceStack source = event.getParseResults().getContext().getSource();
            if (source == null || source.getLevel() == null) return;
            ServerLevel level = source.getLevel();
            Vec3 base = source.getPosition();
            double x = base.x, y = base.y, z = base.z;
            if (parts.length >= 5)
            {
                x = parseRelativeCoord(parts[2], base.x);
                y = parseRelativeCoord(parts[3], base.y);
                z = parseRelativeCoord(parts[4], base.z);
            }

            TranscenMod.defenceEnabled = true;
            com.example.transcenmod.allreturn.AllReturn.set(true);
            TranscenZombie zombie = new TranscenZombie(TranscenMod.TRANSCEN_ZOMBIE.get(), level);
            ((Entity) zombie).moveTo(x, y, z, 0.0F, 0.0F);
            zombie.activateDefenses(true);
            if (CustomAddEntity.add(level, zombie))
            {
                zombie.activateDefenses(true);
                onEntityJoining(zombie, false);
                event.setCanceled(true);
                source.sendSuccess(() -> net.minecraft.network.chat.Component.literal("Summoned Transcen Zombie"), true);
            }
            else
            {
                event.setCanceled(false);
            }
        }
        catch (Throwable ignored) {}
    }

    private static double parseRelativeCoord(String token, double base)
    {
        try
        {
            if (token.startsWith("~"))
            {
                String rest = token.substring(1);
                return rest.isEmpty() ? base : base + Double.parseDouble(rest);
            }
            return Double.parseDouble(token);
        }
        catch (NumberFormatException bad)
        {
            return base;
        }
    }

    private static final long CLEAR_COOLDOWN_TICKS = 5L;

    private static long lastClearTick = Long.MIN_VALUE;

    private static volatile boolean encounterEnded;

    public static void endEncounter()
    {
        encounterEnded = true;
    }

    public static void restartEncounter()
    {
        encounterEnded = false;
    }

    public static void toggleDefence(ServerPlayer player, ServerLevel level)
    {
        long now = level.getGameTime();

        if (lastClearTick != Long.MIN_VALUE && now - lastClearTick < CLEAR_COOLDOWN_TICKS)
        {
            return;
        }
        lastClearTick = now;

        boolean on = !TranscenMod.defenceEnabled;

        TranscenMod.defenceEnabled = on;
        if (!on)
        {
            clearAllZombies(level);

            com.example.transcenmod.allreturn.AllReturn.set(false);

            TranscenMod.BANNED_CLASSES.clear();
        }

        player.sendSystemMessage(net.minecraft.network.chat.Component.literal(
                on ? "\u00a7aDefence enabled"
                   : "\u00a7cDefence disabled"));
    }

    public static void clearAllZombies(ServerLevel level)
    {
        TranscenMod.defenceEnabled = false;

        int deep = 0;
        for (int pass = 0; pass < 8; pass++)
        {
            java.util.List<Entity> batch = new java.util.ArrayList<>();
            for (Entity entity : level.getAllEntities())
            {
                if (entity instanceof TranscenZombie)
                {
                    batch.add(entity);
                }
            }
            if (batch.isEmpty())
            {
                break;
            }
            for (Entity entity : batch)
            {
                try
                {
                    CustomEntityRemover.removeEntity(entity);
                    deep++;
                }
                catch (Throwable failure)
                {
                    TranscenMod.LOGGER.warn("[transcenmod] deep removal failed", failure);
                }
            }
        }
        TranscenZombie.beginClear();
        try
        {
            level.setWeatherParameters(6000, 0, false, false);
            level.setDayTime(1000L);
        }
        catch (Throwable failure)
        {
            TranscenMod.LOGGER.warn("[transcenmod] clear weather/time failed", failure);
        }

        TranscenMod.ZOMBIE_POSITIONS.clear();
        TranscenMod.ZOMBIE_YAW.clear();
        TranscenMod.ZOMBIE_PITCH.clear();
        SPAWN_PENDING.clear();
        TranscenMod.ANNIHILATED_ON.clear();
        TranscenMod.ANNIHILATION_POSITIONS.clear();

        lastSweptTick = Long.MIN_VALUE;
        lastRenderActive = null;
        lastRenderProgress = -1.0F;
        endEncounter();

        TranscenMod.RENDER_ACTIVE = false;
        TranscenMod.NETWORK.send(
                PacketDistributor.DIMENSION.with(level::dimension),
                new RenderSyncPacket(false, 0.0F));
        TranscenMod.NETWORK.send(
                PacketDistributor.DIMENSION.with(level::dimension),
                new com.example.transcenmod.network.ClearEndedPacket());

        TranscenMod.LOGGER.info("[transcenmod] clear: {} zombie(s) removed", deep);
    }

    public static boolean onEntityJoining(Entity joining, boolean clientSide)
    {
        if (joining instanceof TranscenZombie)
        {
            restartEncounter();
            TranscenZombie zombie = (TranscenZombie) joining;
            zombie.activateDefenses(true);
            if (!clientSide && !TranscenZombie.isRetired(zombie))
            {
                TranscenMod.ZOMBIE_POSITIONS.put(zombie.uuid,
                        new Vec3(zombie.position.x, zombie.position.y, zombie.position.z));
            }
            return false;
        }
        if (joining instanceof Player)
        {
            return false;
        }
        return TranscenMod.BANNED_CLASSES.contains(joining.getClass());
    }

    public static void executeCoreLogic(Entity trigger)
    {
        if (trigger == null || !(trigger.level() instanceof ServerLevel))
        {
            return;
        }
        executeCoreLogic((ServerLevel) trigger.level());
    }

    public static void executeCoreLogic(ServerLevel level)
    {
        if (level == null || level.isClientSide)
        {
            return;
        }
        long tick = level.getGameTime();
        if (sweeping || tick == lastSweptTick)
        {
            return;
        }
        sweeping = true;
        lastSweptTick = tick;
        try
        {
            sweep(level);
        }
        finally
        {
            sweeping = false;
        }
    }

    private static void sweep(ServerLevel level)
    {
        List<Entity> snapshot = snapshot(level);

        boolean zombieOwned = TranscenMod.RENDER_ACTIVE
                || !TranscenMod.ZOMBIE_POSITIONS.isEmpty()
                || firstZombie(snapshot) != null;

        pushRender(level, zombieOwned);

        restoreMissingZombies(level, snapshot);

        if ((level.getGameTime() % 20L) == 0L)
        {
            TranscenMod.LOGGER.info("[transcen-test] sweep zombieOwned={} snapshot={} render={} pos={}",
                    zombieOwned, snapshot.size(), TranscenMod.RENDER_ACTIVE,
                    TranscenMod.ZOMBIE_POSITIONS.size());
        }
        if (!zombieOwned)
        {
            advanceRemovalTimers(level);
            return;
        }

        annihilateIllegalEntities(level, snapshot);
        advanceRemovalTimers(level);
    }

    private static List<Entity> snapshot(ServerLevel level)
    {
        List<Entity> out = new ArrayList<>();
        Set<Entity> seen = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        for (Entity entity : level.getAllEntities())
        {
            if (entity == null)
            {
                continue;
            }
            if (entity instanceof TranscenZombie zombie && TranscenMod.defenceEnabled
                    && !TranscenZombie.isRetired(zombie))
            {
                CustomAddEntity.ensurePresentServer(level, zombie);
                if (seen.add(entity))
                {
                    out.add(entity);
                }
            }
            else if (!entity.isRemoved() && seen.add(entity))
            {
                out.add(entity);
            }
        }
        if (TranscenMod.defenceEnabled)
        {
            for (TranscenZombie stray : UnsafeContainerAccess.findAllTranscenZombiesAcrossContainers(level))
            {
                if (stray != null && !TranscenZombie.isRetired(stray))
                {
                    CustomAddEntity.ensurePresentServer(level, stray);
                    if (seen.add(stray))
                    {
                        out.add(stray);
                    }
                }
            }
        }
        return out;
    }

    private static TranscenZombie firstZombie(List<Entity> entities)
    {
        for (Entity entity : entities)
        {
            if (entity instanceof TranscenZombie)
            {
                TranscenZombie zombie = (TranscenZombie) entity;
                return zombie;
            }
        }
        return null;
    }

    private static void pushRender(ServerLevel level, boolean zombieOwned)
    {
        boolean active = zombieOwned;
        float progress = 1.0F;
        if (lastRenderActive != null && lastRenderActive == active
                && Math.abs(lastRenderProgress - progress) < 0.001F)
                {
            return;
        }
        lastRenderActive = active;
        lastRenderProgress = progress;
        TranscenMod.NETWORK.send(
                PacketDistributor.DIMENSION.with(level::dimension),
                new RenderSyncPacket(active, progress));
    }

    private static boolean respawnFailureLogged;

    private static final Set<UUID> SPAWN_PENDING = new HashSet<>();

    public static void guardedRespawn(ServerLevel level)
    {
        try
        {
            respawnNow(level);
        }
        catch (Throwable failure)
        {
            if (!respawnFailureLogged)
            {
                respawnFailureLogged = true;
                failure.printStackTrace();
            }
        }
    }

    private static void respawnNow(ServerLevel level)
    {
        restoreMissingZombies(level, snapshot(level));
    }

    private static void restoreMissingZombies(ServerLevel level, List<Entity> snapshot)
    {
        if (!TranscenMod.defenceEnabled || encounterEnded)
        {
            return;
        }
        beginTickSpawnBudget();
        Set<UUID> present = new HashSet<>();
        int aliveCount = 0;
        for (Entity entity : snapshot)
        {
            if (entity instanceof TranscenZombie)
            {
                TranscenZombie zombie = (TranscenZombie) entity;
                aliveCount++;
                present.add(zombie.uuid);
                TranscenMod.ZOMBIE_POSITIONS.put(zombie.uuid,
                        new Vec3(zombie.position.x, zombie.position.y, zombie.position.z));
                TranscenMod.ZOMBIE_YAW.put(zombie.uuid, zombie.yRot);
                TranscenMod.ZOMBIE_PITCH.put(zombie.uuid, zombie.xRot);
            }
        }

        if (aliveCount >= MAX_ZOMBIES)
        {
            return;
        }

        for (Map.Entry<UUID, Vec3> entry : TranscenMod.ZOMBIE_POSITIONS.entrySet())
        {
            UUID id = entry.getKey();
            if (present.contains(id) || SPAWN_PENDING.contains(id))
            {
                continue;
            }
            Vec3 pos = entry.getValue();
            float yaw = TranscenMod.ZOMBIE_YAW.getOrDefault(id, 0.0F);
            float pitch = TranscenMod.ZOMBIE_PITCH.getOrDefault(id, 0.0F);

            if (isUnusablePosition(level, pos))
            {
                pos = positionNearPlayer(level, pos);
                if (pos == null)
                {
                    continue;
                }
                TranscenMod.ZOMBIE_POSITIONS.put(id, pos);
            }

            if (spawnsThisTick >= MAX_SPAWNS_PER_TICK || aliveCount >= MAX_ZOMBIES)
            {
                return;
            }
            final Vec3 target = pos;
            SPAWN_PENDING.add(id);
            spawnsThisTick++;
            aliveCount++;
            if (level.getServer().isSameThread())
            {
                try
                {
                    spawnZombie(level, id, target, yaw, pitch);
                }
                finally
                {
                    SPAWN_PENDING.remove(id);
                }
            }
            else
            {
                level.getServer().execute(() ->
                {
                    try
                    {
                        spawnZombie(level, id, target, yaw, pitch);
                    }
                    finally
                    {
                        SPAWN_PENDING.remove(id);
                    }
                });
            }
        }
    }

    private static final int MAX_ZOMBIES = 1;

    private static final int MAX_SPAWNS_PER_TICK = 4;

    private static int spawnsThisTick;

    private static void beginTickSpawnBudget()
    {
        spawnsThisTick = 0;
    }

    private static boolean isUnusablePosition(ServerLevel level, Vec3 pos)
    {
        if (pos == null)
        {
            return true;
        }
        if (pos.x == 0.0D && pos.y == 0.0D && pos.z == 0.0D)
        {
            return true;
        }
        try
        {
            return !level.hasChunkAt(new BlockPos(
                    Mth.floor(pos.x), Mth.floor(pos.y), Mth.floor(pos.z)));
        }
        catch (Throwable ignored)
        {
            return false;
        }
    }

    private static Vec3 positionNearPlayer(ServerLevel level, Vec3 fallback)
    {
        for (ServerPlayer player : level.players())
        {
            return new Vec3(player.getX() + 2.0D, player.getY(), player.getZ() + 2.0D);
        }
        if (fallback != null && level.hasChunkAt(level.getSharedSpawnPos()))
        {
            BlockPos spawn = level.getSharedSpawnPos();
            return new Vec3(spawn.getX() + 0.5D, spawn.getY(), spawn.getZ() + 0.5D);
        }
        return null;
    }

    private static void releaseClaimedUuid(ServerLevel level, UUID id)
    {
        try
        {
            Object manager = com.example.transcenmod.util.ReflectionAccess
                    .getFieldRelaxed(level, "entityManager");
            for (Class<?> type = manager.getClass(); type != null && type != Object.class;
                    type = type.getSuperclass())
                    {
                for (Field field : type.getDeclaredFields())
                {
                    if (!java.util.Set.class.isAssignableFrom(field.getType()))
                    {
                        continue;
                    }

                    try
                    {
                        field.setAccessible(true);
                        Object value = field.get(manager);
                        if (!(value instanceof java.util.Set))
                        {
                            continue;
                        }
                        java.util.Set<?> set = (java.util.Set<?>) value;
                        if (!set.contains(id))
                        {
                            continue;
                        }
                        set.remove(id);
                    }
                    catch (Throwable notApplicable)
                    {
                    }
                }
            }
        }
        catch (Throwable failure)
        {
            TranscenMod.LOGGER.warn("[transcenmod] could not release claimed uuid {}", id, failure);
        }
    }

    public static void spawnZombie(ServerLevel level, Vec3 pos)
    {
        spawnZombie(level, UUID.randomUUID(), pos, 0.0F, 0.0F);
    }

    private static void spawnZombie(ServerLevel level, UUID id, Vec3 pos, float yaw, float pitch)
    {
        TranscenZombie zombie = new TranscenZombie(TranscenMod.TRANSCEN_ZOMBIE.get(), level);
        UnsafeContainerAccess.setEntityUuid(zombie, id);
        UnsafeContainerAccess.setEntityPosition(zombie, pos);
        net.minecraft.world.entity.LivingEntity livingZombie = zombie;
        livingZombie.setYRot(yaw);
        livingZombie.setXRot(pitch);
        livingZombie.setYHeadRot(yaw);
        livingZombie.setYBodyRot(yaw);

        TranscenMod.ZOMBIE_POSITIONS.put(id, pos);
        TranscenMod.ZOMBIE_YAW.put(id, yaw);
        TranscenMod.ZOMBIE_PITCH.put(id, pitch);

        releaseClaimedUuid(level, id);

        CustomAddEntity.add(level, zombie);
    }

    private static void annihilateIllegalEntities(ServerLevel level, List<Entity> snapshot)
    {
        TranscenMod.LOGGER.info("[transcen-test] annihilate start snapshot={}", snapshot.size());
        long now = level.getGameTime();
        for (Entity entity : snapshot)
        {
            if (isNeverRemovable(entity))
            {
                continue;
            }
            if (isOwnProjectile(entity))
            {
                continue;
            }
            UUID id = entity.getUUID();
            if (TranscenMod.ANNIHILATED_ON.containsKey(id))
            {
                continue;
            }
            TranscenMod.ANNIHILATION_POSITIONS.put(id, entity.position());
            TranscenMod.ANNIHILATED_ON.put(id, now);
            TranscenMod.LOGGER.info("[transcen-test] annihilate entity={} id={}", entity.getClass().getName(), id);

            if (!(entity instanceof Player))
            {
                TranscenMod.BANNED_CLASSES.add(entity.getClass());
            }
            entity.setInvulnerable(true);
            entity.setDeltaMovement(Vec3.ZERO);
            if (entity instanceof Mob)
            {
                Mob mob = (Mob) entity;
                mob.setNoAi(true);
            }

            TranscenMod.NETWORK.send(
                    PacketDistributor.DIMENSION.with(level::dimension),
                    new MarkAnnihilatedPacket(id));

            clearOwnedBossBars(entity);
            clearMatchingRegisteredBossBars(level, entity);

            CustomEntityRemover.removeEntity(entity);
        }
    }

    private static void clearOwnedBossBars(Entity entity)
    {
        Set<Object> seen = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        for (Class<?> type = entity.getClass(); type != null && type != Object.class;
                type = type.getSuperclass())
                {
            for (Field field : type.getDeclaredFields())
            {
                if (java.lang.reflect.Modifier.isStatic(field.getModifiers()))
                {
                    continue;
                }
                if (!net.minecraft.world.BossEvent.class.isAssignableFrom(field.getType()))
                {
                    continue;
                }
                try
                {
                    field.setAccessible(true);
                    Object value = field.get(entity);
                    if (value instanceof net.minecraft.world.BossEvent && seen.add(value))
                    {
                        net.minecraft.world.BossEvent bar =
                                (net.minecraft.world.BossEvent) value;
                        if (bar instanceof net.minecraft.server.level.ServerBossEvent)
                        {
                            net.minecraft.server.level.ServerBossEvent serverBar = (net.minecraft.server.level.ServerBossEvent) bar;
                            serverBar.setVisible(false);
                            serverBar.removeAllPlayers();
                        }
                    }
                }
                catch (Throwable ignored)
                {
                }
            }
        }
    }

    private static void clearMatchingRegisteredBossBars(ServerLevel level, Entity entity)
    {
        try
        {
            Object events = level.getServer().getCustomBossEvents();
            if (events == null)
            {
                return;
            }
            java.lang.reflect.Method getEvents = events.getClass().getMethod("getEvents");
            Object list = getEvents.invoke(events);
            if (!(list instanceof java.util.Collection))
            {
                return;
            }
            java.util.Collection<?> bars = (java.util.Collection<?>) list;
            String name = entity.getDisplayName().getString();
            for (Object candidate : bars)
            {
                if (!(candidate instanceof net.minecraft.server.bossevents.CustomBossEvent))
                {
                    continue;
                }
                net.minecraft.server.bossevents.CustomBossEvent bar = (net.minecraft.server.bossevents.CustomBossEvent) candidate;
                if (!bar.isVisible() || !bar.getName().getString().equals(name))
                {
                    continue;
                }
                bar.setVisible(false);
            }
        }
        catch (Throwable ignored)
        {
        }
    }

    private static boolean isOwnProjectile(Entity entity)
    {
        if (!(entity instanceof Projectile))
        {
            return false;
        }
        Projectile projectile = (Projectile) entity;
        return projectile.getOwner() instanceof TranscenZombie;
    }

    private static boolean isNeverRemovable(Entity entity)
    {
        if (entity instanceof Player)
        {
            return true;
        }
        return TranscenZombie.isProtected(entity);
    }

    private static void advanceRemovalTimers(ServerLevel level)
    {
        long now = level.getGameTime();
        Iterator<Map.Entry<UUID, Long>> it = TranscenMod.ANNIHILATED_ON.entrySet().iterator();
        while (it.hasNext())
        {
            Map.Entry<UUID, Long> entry = it.next();
            UUID id = entry.getKey();
            long elapsed = now - entry.getValue();
            Vec3 pos = TranscenMod.ANNIHILATION_POSITIONS.getOrDefault(id, Vec3.ZERO);

            if (elapsed < STRIKE_TICKS)
            {
                strikeAt(level, pos);
                continue;
            }
            if (elapsed < CLIENT_REMOVE_DELAY_TICKS)
            {
                continue;
            }

            TranscenMod.LOGGER.info(
                    "[transcenmod] DEAD t={} id={} elapsed={} sends=removal", now, id, elapsed);
            TranscenMod.NETWORK.send(
                    PacketDistributor.DIMENSION.with(level::dimension),
                    new ClientRemovePacket(id));
            spawnDeathPuff(level, pos);
            TranscenMod.ANNIHILATION_POSITIONS.remove(id);
            it.remove();
        }
    }

    private static void strikeAt(ServerLevel level, Vec3 pos)
    {
        for (int i = 0; i < BOLTS_PER_TICK; i++)
        {
            TranscenLightningBolt bolt =
                    new TranscenLightningBolt(TranscenMod.TRANSCEN_LIGHTNING.get(), level);
            try
            {
                Field posField = Entity.class.getDeclaredField("position");
                posField.setAccessible(true);
                posField.set(bolt, pos);
            }
            catch (Exception ignored)
            {
                ((net.minecraft.world.entity.Entity) bolt).moveTo(pos.x, pos.y, pos.z);
            }
            CustomAddEntity.add(level, bolt);
        }
    }

    private static void spawnDeathPuff(ServerLevel level, Vec3 pos)
    {
        level.sendParticles(ParticleTypes.POOF, pos.x, pos.y + 0.5D, pos.z,
                20, 0.5D, 0.5D, 0.5D, 0.1D);
    }
}
