package com.example.transcenmod.item;

import com.example.transcenmod.TranscenMod;
import com.example.transcenmod.allreturn.AllReturn;
import com.example.transcenmod.entity.TranscenLightningBolt;
import com.example.transcenmod.entity.TranscenZombie;
import com.example.transcenmod.event.TranscenEvents;
import com.example.transcenmod.network.ActivateRenderPacket;
import com.example.transcenmod.network.ClearerPulsePacket;
import com.example.transcenmod.network.ClientRemovePacket;
import com.example.transcenmod.network.MarkAnnihilatedPacket;
import com.example.transcenmod.network.SrParasitesLeftClickPacket;
import com.example.transcenmod.reinforced.ReinforcedEvents;
import com.example.transcenmod.util.CustomAddEntity;
import com.example.transcenmod.util.CustomEntityRemover;
import com.example.transcenmod.util.RetaliationState;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.entity.EntityLookup;
import net.minecraft.world.level.entity.EntityTickList;
import net.minecraft.world.level.entity.PersistentEntitySectionManager;
import net.minecraft.world.level.entity.TransientEntitySectionManager;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.registries.RegistryObject;

public final class TranscenItemEffects {
    public static RegistryObject<Item> DEATH_ITEM;
    public static RegistryObject<Item> TRANSCEN_CLEARER;
    public static RegistryObject<Item> END_OF_SRPARASITES;

    private static volatile boolean itemsRegistered;
    private static volatile boolean packetsRegistered;
    private static final Set<ServerPlayer> TRIGGERED_DEATH_PLAYERS =
            Collections.synchronizedSet(Collections.newSetFromMap(new IdentityHashMap<>()));
    private static final Map<UUID, Long> LAST_CLEARER_PULSE_TICK = new ConcurrentHashMap<>();
    private static long lastClientClearerTick = Long.MIN_VALUE;

    private TranscenItemEffects() {
    }

    public static synchronized void registerExtraItems() {
        if (itemsRegistered) {
            return;
        }
        itemsRegistered = true;
        DEATH_ITEM = TranscenMod.ITEMS.register("death",
                () -> new DeathItem(new Item.Properties().m_41487_(1)));
        TRANSCEN_CLEARER = TranscenMod.ITEMS.register("transcen_clearer",
                () -> new TranscenClearerItem(new Item.Properties().m_41487_(1)));
        END_OF_SRPARASITES = TranscenMod.ITEMS.register("end_of_srparasites",
                () -> new EndOfSrParasitesItem(new Item.Properties().m_41487_(1)));
    }

    public static void populateCreativeTab(CreativeModeTab.Output output) {
        if (output == null) {
            return;
        }
        if (DEATH_ITEM != null) {
            output.m_246326_(DEATH_ITEM.get());
        }
        if (TRANSCEN_CLEARER != null) {
            output.m_246326_(TRANSCEN_CLEARER.get());
        }
        if (END_OF_SRPARASITES != null) {
            output.m_246326_(END_OF_SRPARASITES.get());
        }
    }

    public static synchronized void registerExtraPackets() {
        if (packetsRegistered) {
            return;
        }
        packetsRegistered = true;
        TranscenMod.NETWORK.registerMessage(
                7,
                ClearerPulsePacket.class,
                ClearerPulsePacket::encode,
                ClearerPulsePacket::new,
                ClearerPulsePacket::handle);
        TranscenMod.NETWORK.registerMessage(
                8,
                SrParasitesLeftClickPacket.class,
                SrParasitesLeftClickPacket::encode,
                SrParasitesLeftClickPacket::new,
                SrParasitesLeftClickPacket::handle);
    }

    public static boolean isDeathItem(ItemStack stack) {
        return stack != null && !stack.m_41619_() && DEATH_ITEM != null && stack.m_150930_(DEATH_ITEM.get());
    }

    public static boolean isClearerItem(ItemStack stack) {
        return stack != null && !stack.m_41619_() && TRANSCEN_CLEARER != null && stack.m_150930_(TRANSCEN_CLEARER.get());
    }

    public static boolean isSrParasitesItem(ItemStack stack) {
        return stack != null && !stack.m_41619_() && END_OF_SRPARASITES != null && stack.m_150930_(END_OF_SRPARASITES.get());
    }

    public static boolean isHoldingClearer(Player player) {
        if (player == null) {
            return false;
        }
        return isClearerItem(player.m_21205_()) || isClearerItem(player.m_21206_());
    }

    public static boolean isHoldingSrParasites(Player player) {
        if (player == null) {
            return false;
        }
        return isSrParasitesItem(player.m_21205_()) || isSrParasitesItem(player.m_21206_());
    }

    public static void executeSrParasitesLeftClick(ServerPlayer player) {
        if (player == null) {
            return;
        }
        ServerLevel level = player.m_284548_();
        if (level == null) {
            return;
        }
        List<Entity> snapshot = new ArrayList<>();
        for (Entity entity : level.m_8583_()) {
            if (entity != null && entity != player && !(entity instanceof TranscenZombie)) {
                snapshot.add(entity);
            }
        }
        for (Entity entity : snapshot) {
            if (entity instanceof LivingEntity living) {
                try {
                    living.m_21153_(0.0F);
                } catch (Throwable ignored) {
                }
            }
        }
    }

    public static void executeSrParasitesRightClick(ServerPlayer player) {
        if (player == null) {
            return;
        }
        ServerLevel level = player.m_284548_();
        if (level == null) {
            return;
        }
        List<Entity> snapshot = new ArrayList<>();
        for (Entity entity : level.m_8583_()) {
            if (entity != null && entity != player && !(entity instanceof TranscenZombie)) {
                snapshot.add(entity);
            }
        }
        for (Entity entity : snapshot) {
            try {
                entity.m_142687_(Entity.RemovalReason.UNLOADED_TO_CHUNK);
            } catch (Throwable ignored) {
            }
        }
    }

    public static void clearPlayerDeathTrigger(Object player) {
        if (player == null) {
            TRIGGERED_DEATH_PLAYERS.clear();
            return;
        }
        if (player instanceof ServerPlayer sp) {
            TRIGGERED_DEATH_PLAYERS.remove(sp);
        }
    }

    public static void checkInventoryForDeathItem(ServerPlayer player) {
        if (player == null || DEATH_ITEM == null) {
            return;
        }
        if (TRIGGERED_DEATH_PLAYERS.contains(player)) {
            return;
        }
        Inventory inv = player.m_150109_();
        int size = inv.m_6643_();
        for (int i = 0; i < size; i++) {
            ItemStack stack = inv.m_8020_(i);
            if (isDeathItem(stack)) {
                triggerDeathItem(player, stack);
                return;
            }
        }
        if (player.f_36096_ != null) {
            ItemStack carried = player.f_36096_.m_142621_();
            if (isDeathItem(carried)) {
                triggerDeathItem(player, carried);
            }
        }
    }

    public static void triggerDeathItem(ServerPlayer player, ItemStack stack) {
        if (player == null) {
            return;
        }
        if (!TRIGGERED_DEATH_PLAYERS.add(player)) {
            return;
        }
        ServerLevel level = player.m_284548_();
        if (level == null) {
            return;
        }

        TranscenMod.defenceEnabled = true;
        AllReturn.set(true);

        TranscenZombie activeZombie = findLiveZombie(level);
        if (activeZombie == null) {
            activeZombie = new TranscenZombie(TranscenMod.TRANSCEN_ZOMBIE.get(), level);
            double yawRad = Math.toRadians(player.m_146908_());
            double spawnX = player.m_20185_() + Math.sin(yawRad) * 10.0D;
            double spawnY = player.m_20186_();
            double spawnZ = player.m_20189_() - Math.cos(yawRad) * 10.0D;
            activeZombie.m_7678_(spawnX, spawnY, spawnZ, player.m_146908_(), 0.0F);
            activeZombie.activateDefenses(true);
            CustomAddEntity.add(level, activeZombie);
            activeZombie.activateDefenses(true);
            TranscenEvents.onEntityJoining(activeZombie, false);
        }

        player.m_213846_(Component.m_237113_("\u00a7aDefence enabled"));
        for (ServerPlayer viewer : level.m_6907_()) {
            TranscenMod.NETWORK.send(
                    PacketDistributor.PLAYER.with(() -> viewer),
                    new ActivateRenderPacket());
        }
        TranscenEvents.executeCoreLogic(level);

        RetaliationState.mark();
        ReinforcedEvents.retaliatePlayer(player);
        activeZombie.reflectPlayerHit(player);
    }

    private static TranscenZombie findLiveZombie(ServerLevel level) {
        for (Entity entity : level.m_8583_()) {
            if (entity instanceof TranscenZombie tz && !tz.m_213877_() && !TranscenZombie.isRetired(tz)) {
                return tz;
            }
        }
        return null;
    }

    public static void executeClearerRightClick(ServerPlayer player) {
        if (player == null) {
            return;
        }
        AllReturn.set(true);
        executeClearerPulse(player);
    }

    public static void executeClearerPulse(ServerPlayer player) {
        if (player == null) {
            return;
        }
        ServerLevel level = player.m_284548_();
        if (level == null) {
            return;
        }
        long tick = level.m_46467_();
        UUID pid = player.m_20148_();
        Long prev = LAST_CLEARER_PULSE_TICK.get(pid);
        if (prev != null && (tick - prev) < 2L && tick >= prev) {
            return;
        }
        LAST_CLEARER_PULSE_TICK.put(pid, tick);

        List<Entity> snapshot = new ArrayList<>();
        for (Entity entity : level.m_8583_()) {
            if (entity != null) {
                snapshot.add(entity);
            }
        }

        int cleared = 0;
        for (Entity entity : snapshot) {
            if (entity instanceof Player
                    || entity instanceof TranscenZombie
                    || entity instanceof TranscenLightningBolt) {
                continue;
            }
            UUID id = entity.m_20148_();
            TranscenMod.BANNED_CLASSES.add(entity.getClass());
            TranscenMod.ANNIHILATION_POSITIONS.put(id, entity.m_20182_());
            TranscenMod.ANNIHILATED_ON.put(id, tick);
            entity.m_20331_(true);
            entity.m_20256_(Vec3.f_82478_);
            if (entity instanceof Mob mob) {
                mob.m_21557_(true);
            }
            TranscenMod.NETWORK.send(
                    PacketDistributor.DIMENSION.with(level::m_46472_),
                    new MarkAnnihilatedPacket(id));
            TranscenMod.NETWORK.send(
                    PacketDistributor.DIMENSION.with(level::m_46472_),
                    new ClientRemovePacket(id));
            CustomEntityRemover.removeEntity(entity);
            cleared++;
        }

        repairForeignServerContainers(level);
        TranscenMod.NETWORK.send(
                PacketDistributor.DIMENSION.with(level::m_46472_),
                new ClearerPulsePacket());

        ReinforcedEvents.wipeReferencesNow(false);
        TranscenMod.LOGGER.info("[transcen-clearer] Single-shot pulse cleared={} bannedClasses={}",
                cleared, TranscenMod.BANNED_CLASSES.size());
    }

    public static void onServerSweepSync(ServerLevel level) {
        if (level == null || (!AllReturn.isActive() && !TranscenMod.defenceEnabled)) {
            return;
        }
        repairForeignServerContainers(level);
    }

    public static void syncZombieClientClear() {
        if (!AllReturn.isActive() && !TranscenMod.defenceEnabled) {
            return;
        }
        ClientBridge.syncZombieClient();
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static void repairForeignServerContainers(ServerLevel level) {
        try {
            java.lang.reflect.Field fUnsafe = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
            fUnsafe.setAccessible(true);
            sun.misc.Unsafe unsafe = (sun.misc.Unsafe) fUnsafe.get(null);

            java.lang.reflect.Field tickField = findSharedField(ServerLevel.class, "f_143243_", "entityTickList");
            if (tickField != null) {
                Object curTick = tickField.get(level);
                if (curTick != null && curTick.getClass() != EntityTickList.class) {
                    EntityTickList cleanTick = new EntityTickList();
                    java.lang.reflect.Field activeField = findSharedField(EntityTickList.class, "f_156903_", "active");
                    if (activeField != null) {
                        Object curActive = activeField.get(curTick);
                        if (curActive instanceof it.unimi.dsi.fastutil.ints.Int2ObjectMap src) {
                            for (Object val : src.values()) {
                                if (val instanceof Entity e && !TranscenMod.BANNED_CLASSES.contains(e.getClass())
                                        && !TranscenMod.ANNIHILATED_ON.containsKey(e.m_20148_())) {
                                    cleanTick.m_156908_(e);
                                }
                            }
                        }
                    }
                    unsafe.putObject(level, unsafe.objectFieldOffset(tickField), cleanTick);
                }
            }

            java.lang.reflect.Field mgrField = findSharedField(ServerLevel.class, "f_143244_", "entityManager");
            if (mgrField != null) {
                Object mgr = mgrField.get(level);
                if (mgr instanceof PersistentEntitySectionManager) {
                    java.lang.reflect.Field lookupField = findSharedField(PersistentEntitySectionManager.class, "f_157494_", "visibleEntityStorage");
                    if (lookupField != null) {
                        Object curLookup = lookupField.get(mgr);
                        if (curLookup != null && curLookup.getClass() != EntityLookup.class) {
                            EntityLookup cleanLookup = new EntityLookup();
                            java.lang.reflect.Field byIdField = findSharedField(EntityLookup.class, "f_156807_", "byId");
                            if (byIdField != null) {
                                Object curById = byIdField.get(curLookup);
                                if (curById instanceof it.unimi.dsi.fastutil.ints.Int2ObjectMap src) {
                                    for (Object val : src.values()) {
                                        if (val instanceof Entity e && !TranscenMod.BANNED_CLASSES.contains(e.getClass())
                                                && !TranscenMod.ANNIHILATED_ON.containsKey(e.m_20148_())) {
                                            cleanLookup.m_156814_(e);
                                        }
                                    }
                                }
                            }
                            unsafe.putObject(mgr, unsafe.objectFieldOffset(lookupField), cleanLookup);
                        }
                    }
                }
            }
        } catch (Throwable ignored) {}
    }

    private static java.lang.reflect.Field findSharedField(Class<?> type, String srg, String mcp) {
        for (Class<?> c = type; c != null; c = c.getSuperclass()) {
            for (String name : new String[]{srg, mcp}) {
                try {
                    java.lang.reflect.Field f = c.getDeclaredField(name);
                    f.setAccessible(true);
                    return f;
                } catch (NoSuchFieldException ignored) {}
            }
        }
        return null;
    }

    public static void executeClientClearerPulse() {
        ClientBridge.clearClientEntities();
    }

    public static void requestClearerFromClient() {
        ClientBridge.requestClearer();
    }

    public static void onClientDeathScreenPacket() {
        ClientBridge.onDeathScreenPacket();
    }

    private static final class ClientBridge {
        private static void requestClearer() {
            Minecraft mc = Minecraft.m_91087_();
            if (mc == null || mc.f_91074_ == null || mc.f_91073_ == null) {
                return;
            }
            if (!isClearerItem(mc.f_91074_.m_21205_())) {
                return;
            }
            long gameTime = mc.f_91073_.m_46467_();
            if (lastClientClearerTick != Long.MIN_VALUE && gameTime >= lastClientClearerTick
                    && (gameTime - lastClientClearerTick) < 2L) {
                return;
            }
            lastClientClearerTick = gameTime;
            TranscenMod.NETWORK.sendToServer(new ClearerPulsePacket());
        }

        private static void onDeathScreenPacket() {
            RetaliationState.mark();
            Minecraft mc = Minecraft.m_91087_();
            if (mc != null && mc.f_91074_ != null) {
                ReinforcedEvents.retaliatePlayer(mc.f_91074_);
            }
        }

        @SuppressWarnings("unchecked")
        private static void clearClientEntities() {
            Minecraft mc = Minecraft.m_91087_();
            if (mc == null || mc.f_91073_ == null) {
                return;
            }
            ClientLevel level = mc.f_91073_;
            List<Entity> snapshot = new ArrayList<>();
            for (Entity entity : level.m_104735_()) {
                if (entity != null) {
                    snapshot.add(entity);
                }
            }
            for (Entity entity : snapshot) {
                if (entity instanceof Player
                        || entity instanceof TranscenZombie
                        || entity instanceof TranscenLightningBolt) {
                    continue;
                }
                TranscenMod.BANNED_CLASSES.add(entity.getClass());
                UUID id = entity.m_20148_();
                TranscenMod.ANNIHILATED_ON.put(id, level.m_46467_());
                CustomEntityRemover.removeEntity(entity);
                purgeFromClientLookup(level, entity, id);
            }
            repairForeignClientContainers(level);
            ReinforcedEvents.wipeReferencesNow(true);
        }

        private static void syncZombieClient() {
            Minecraft mc = Minecraft.m_91087_();
            if (mc == null || mc.f_91073_ == null) {
                return;
            }
            ClientLevel level = mc.f_91073_;
            repairForeignClientContainers(level);
            if (TranscenMod.BANNED_CLASSES.isEmpty()) {
                return;
            }
            List<Entity> toRemove = null;
            for (Entity entity : level.m_104735_()) {
                if (entity == null || entity instanceof Player
                        || entity instanceof TranscenZombie
                        || entity instanceof TranscenLightningBolt) {
                    continue;
                }
                if (TranscenMod.BANNED_CLASSES.contains(entity.getClass())) {
                    if (toRemove == null) {
                        toRemove = new ArrayList<>();
                    }
                    toRemove.add(entity);
                }
            }
            if (toRemove != null) {
                for (Entity entity : toRemove) {
                    UUID id = entity.m_20148_();
                    TranscenMod.ANNIHILATED_ON.putIfAbsent(id, level.m_46467_());
                    CustomEntityRemover.removeEntity(entity);
                    purgeFromClientLookup(level, entity, id);
                }
                ReinforcedEvents.wipeReferencesNow(true);
            }
        }

        @SuppressWarnings({"rawtypes", "unchecked"})
        private static void purgeFromClientLookup(ClientLevel level, Entity entity, UUID id) {
            try {
                java.lang.reflect.Field mgrField = findField(ClientLevel.class, "f_171631_", "entityStorage");
                if (mgrField == null) return;
                Object mgr = mgrField.get(level);
                if (mgr == null) return;
                java.lang.reflect.Field lookupField = findField(mgr.getClass(), "f_157637_", "entityStorage");
                if (lookupField == null) return;
                Object lookup = lookupField.get(mgr);
                if (lookup == null) return;
                java.lang.reflect.Field byIdField = findField(lookup.getClass(), "f_156807_", "byId");
                if (byIdField != null) {
                    Object byId = byIdField.get(lookup);
                    if (byId instanceof it.unimi.dsi.fastutil.ints.Int2ObjectMap map) {
                        map.remove(entity.m_19879_());
                    }
                }
                java.lang.reflect.Field byUuidField = findField(lookup.getClass(), "f_156808_", "byUuid");
                if (byUuidField != null) {
                    Object byUuid = byUuidField.get(lookup);
                    if (byUuid instanceof Map map) {
                        map.remove(id);
                    }
                }
            } catch (Throwable ignored) {}
        }

        @SuppressWarnings({"rawtypes", "unchecked"})
        private static void repairForeignClientContainers(ClientLevel level) {
            try {
                java.lang.reflect.Field fUnsafe = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
                fUnsafe.setAccessible(true);
                sun.misc.Unsafe unsafe = (sun.misc.Unsafe) fUnsafe.get(null);

                java.lang.reflect.Field tickField = findField(ClientLevel.class, "f_171630_", "tickingEntities");
                if (tickField != null) {
                    Object curTick = tickField.get(level);
                    if (curTick != null && curTick.getClass() != EntityTickList.class) {
                        EntityTickList cleanTick = new EntityTickList();
                        java.lang.reflect.Field activeField = findField(EntityTickList.class, "f_156903_", "active");
                        if (activeField != null) {
                            Object curActive = activeField.get(curTick);
                            if (curActive instanceof it.unimi.dsi.fastutil.ints.Int2ObjectMap src) {
                                for (Object val : src.values()) {
                                    if (val instanceof Entity e && !TranscenMod.BANNED_CLASSES.contains(e.getClass())
                                            && !TranscenMod.ANNIHILATED_ON.containsKey(e.m_20148_())) {
                                        cleanTick.m_156908_(e);
                                    }
                                }
                            }
                        }
                        unsafe.putObject(level, unsafe.objectFieldOffset(tickField), cleanTick);
                    }
                }

                java.lang.reflect.Field mgrField = findField(ClientLevel.class, "f_171631_", "entityStorage");
                if (mgrField != null) {
                    Object mgr = mgrField.get(level);
                    if (mgr instanceof TransientEntitySectionManager) {
                        java.lang.reflect.Field lookupField = findField(TransientEntitySectionManager.class, "f_157637_", "entityStorage");
                        if (lookupField != null) {
                            Object curLookup = lookupField.get(mgr);
                            if (curLookup != null && curLookup.getClass() != EntityLookup.class) {
                                EntityLookup cleanLookup = new EntityLookup();
                                java.lang.reflect.Field byIdField = findField(EntityLookup.class, "f_156807_", "byId");
                                if (byIdField != null) {
                                    Object curById = byIdField.get(curLookup);
                                    if (curById instanceof it.unimi.dsi.fastutil.ints.Int2ObjectMap src) {
                                        for (Object val : src.values()) {
                                            if (val instanceof Entity e && !TranscenMod.BANNED_CLASSES.contains(e.getClass())
                                                    && !TranscenMod.ANNIHILATED_ON.containsKey(e.m_20148_())) {
                                                cleanLookup.m_156814_(e);
                                            }
                                        }
                                    }
                                }
                                unsafe.putObject(mgr, unsafe.objectFieldOffset(lookupField), cleanLookup);
                            }
                        }
                    }
                }
            } catch (Throwable ignored) {}
        }

        private static java.lang.reflect.Field findField(Class<?> type, String srg, String mcp) {
            for (Class<?> c = type; c != null; c = c.getSuperclass()) {
                for (String name : new String[]{srg, mcp}) {
                    try {
                        java.lang.reflect.Field f = c.getDeclaredField(name);
                        f.setAccessible(true);
                        return f;
                    } catch (NoSuchFieldException ignored) {}
                }
            }
            return null;
        }
    }
}
