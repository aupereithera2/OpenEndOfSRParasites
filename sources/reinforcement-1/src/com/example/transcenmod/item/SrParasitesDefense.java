package com.example.transcenmod.item;

import com.mojang.blaze3d.platform.Window;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.DeathScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Abilities;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.food.FoodData;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.entity.EntityLookup;
import net.minecraft.world.level.entity.EntityTickList;
import net.minecraft.world.level.entity.PersistentEntitySectionManager;
import net.minecraft.world.level.entity.TransientEntitySectionManager;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.entity.living.LivingKnockBackEvent;
import net.minecraftforge.event.entity.living.MobEffectEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.server.ServerLifecycleHooks;
import org.lwjgl.glfw.GLFWNativeWin32;

public final class SrParasitesDefense {
    private static final boolean WINDOWS =
            System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows");

    private static volatile boolean installed;
    private static volatile Method guardSetPlayerMethod;
    private static volatile Method guardClearSideMethod;
    private static volatile Method guardIsProtectedMethod;
    private static volatile Method setWindowGuardMethod;
    private static volatile Method observePlayerMethod;
    private static volatile boolean bridgeResolved;
    private static volatile boolean lastWindowGuardActive;
    private static volatile long lastWindowGuardHwnd;

    private SrParasitesDefense() {
    }

    public static synchronized void install(boolean isClient) {
        if (installed) {
            return;
        }
        installed = true;
        resolveBridge();
        MinecraftForge.EVENT_BUS.register(ServerHandlers.class);
        if (isClient) {
            MinecraftForge.EVENT_BUS.register(ClientBridge.class);
        }
    }

    private static void resolveBridge() {
        if (bridgeResolved) {
            return;
        }
        bridgeResolved = true;
        try {
            Class<?> guardCls = Class.forName("transcen.reinforced.SrParasitesGuard", true, null);
            guardSetPlayerMethod = guardCls.getMethod("setPlayerProtected", Object.class, boolean.class, boolean.class);
            guardClearSideMethod = guardCls.getMethod("clearSide", boolean.class);
            guardIsProtectedMethod = guardCls.getMethod("isProtectedPlayer", Object.class);
        } catch (Throwable ignored) {
        }
        try {
            Class<?> layerCls = Class.forName("transcen.reinforced.ReinforcedLayer", true, null);
            setWindowGuardMethod = layerCls.getMethod("transcenSetWindowGuard", long.class, boolean.class);
        } catch (Throwable ignored) {
        }
        try {
            Class<?> armorCls = Class.forName("transcen.reinforced.TranscenArmor", true, null);
            observePlayerMethod = armorCls.getMethod("transcenObservePlayer", Object.class);
        } catch (Throwable ignored) {
        }
    }

    public static boolean hasSrParasites(Player player) {
        if (player == null) {
            return false;
        }
        try {
            if (TranscenItemEffects.isSrParasitesItem(player.m_21205_())
                    || TranscenItemEffects.isSrParasitesItem(player.m_21206_())) {
                return true;
            }
            Inventory inv = player.m_150109_();
            if (inv != null) {
                for (ItemStack s : inv.f_35974_) {
                    if (TranscenItemEffects.isSrParasitesItem(s)) return true;
                }
                for (ItemStack s : inv.f_35975_) {
                    if (TranscenItemEffects.isSrParasitesItem(s)) return true;
                }
                for (ItemStack s : inv.f_35976_) {
                    if (TranscenItemEffects.isSrParasitesItem(s)) return true;
                }
            }
            AbstractContainerMenu menu = player.f_36096_;
            if (menu != null && TranscenItemEffects.isSrParasitesItem(menu.m_142621_())) {
                return true;
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    public static boolean isProtected(Entity entity) {
        if (!(entity instanceof Player player)) {
            return false;
        }
        if (hasSrParasites(player)) {
            return true;
        }
        resolveBridge();
        Method m = guardIsProtectedMethod;
        if (m != null) {
            try {
                return Boolean.TRUE.equals(m.invoke(null, player));
            } catch (Throwable ignored) {
            }
        }
        return false;
    }

    private static void publishProtected(Player player, boolean clientSide, boolean active) {
        resolveBridge();
        Method m = guardSetPlayerMethod;
        if (m != null) {
            try {
                m.invoke(null, player, clientSide, active);
            } catch (Throwable ignored) {
            }
        }
        if (active && player != null) {
            Method obs = observePlayerMethod;
            if (obs != null) {
                try {
                    obs.invoke(null, player);
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private static void clearSide(boolean clientSide) {
        resolveBridge();
        Method m = guardClearSideMethod;
        if (m != null) {
            try {
                m.invoke(null, clientSide);
            } catch (Throwable ignored) {
            }
        }
    }

    private static void updateNativeWindowGuard(long hwnd, boolean active) {
        if (!WINDOWS) {
            return;
        }
        if (active == lastWindowGuardActive && (!active || hwnd == lastWindowGuardHwnd)) {
            return;
        }
        resolveBridge();
        Method m = setWindowGuardMethod;
        if (m != null) {
            try {
                m.invoke(null, hwnd, active);
                lastWindowGuardActive = active;
                lastWindowGuardHwnd = active ? hwnd : 0L;
            } catch (Throwable ignored) {
            }
        }
    }

    public static void pulseServer() {
        try {
            MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
            if (server == null) {
                return;
            }
            PlayerList list = server.m_6846_();
            if (list == null) {
                return;
            }
            List<ServerPlayer> players = list.m_11314_();
            if (players == null) {
                return;
            }
            for (int i = 0; i < players.size(); i++) {
                ServerPlayer sp = players.get(i);
                if (sp == null) {
                    continue;
                }
                boolean carries = hasSrParasites(sp);
                publishProtected(sp, false, carries);
                if (carries) {
                    healPlayer(sp, false);
                    anchorServerPlayer(sp);
                }
            }
        } catch (Throwable ignored) {
        }
    }

    public static void pulseClient() {
        ClientBridge.tickLocalClient();
    }

    public static void healPlayer(Player player, boolean clientSide) {
        if (player == null) {
            return;
        }
        try {

            setFieldQuiet(Entity.class, player, "f_146795_", "removalReason", null);
            setFieldQuiet(Entity.class, player, "f_19831_", "remainingFireTicks", 0);
            setFieldQuiet(net.minecraft.world.entity.LivingEntity.class, player, "f_20890_", "dead", Boolean.FALSE);
            player.f_20919_ = 0;
            player.f_20916_ = 0;
            player.f_20917_ = 0;
            player.f_19789_ = 0.0F;
            player.m_20095_();

            if (player.m_20089_() == Pose.DYING) {
                player.m_20124_(Pose.STANDING);
            }

            AttributeInstance maxHpAttr = player.m_21051_(Attributes.f_22276_);
            if (maxHpAttr != null) {
                if (Double.isNaN(maxHpAttr.m_22115_()) || maxHpAttr.m_22115_() < 20.0D) {
                    maxHpAttr.m_22100_(20.0D);
                }
                stripNegativeModifiers(maxHpAttr);
            }
            AttributeInstance speedAttr = player.m_21051_(Attributes.f_22279_);
            if (speedAttr != null) {
                if (Double.isNaN(speedAttr.m_22115_()) || speedAttr.m_22115_() < 0.1D) {
                    speedAttr.m_22100_(0.10000000149011612D);
                }
                stripNegativeModifiers(speedAttr);
            }

            float maxHp = player.m_21233_();
            if (Float.isNaN(maxHp) || Float.isInfinite(maxHp) || maxHp < 20.0F) {
                maxHp = 20.0F;
            }
            float curHp = player.m_21223_();
            if (Float.isNaN(curHp) || Float.isInfinite(curHp) || curHp < maxHp) {
                player.m_21153_(maxHp);
            }

            int maxAir = player.m_6062_();
            if (maxAir > 0) {
                player.m_20301_(maxAir);
            }
            FoodData food = player.m_36324_();
            if (food != null) {
                if (food.m_38702_() < 20) {
                    food.m_38705_(20);
                }
                if (food.m_38722_() < 5.0F) {
                    food.m_38717_(5.0F);
                }
            }

            Collection<MobEffectInstance> activeEffects = player.m_21220_();
            if (activeEffects != null && !activeEffects.isEmpty()) {
                List<MobEffect> harmful = null;
                for (MobEffectInstance inst : activeEffects) {
                    if (inst != null && inst.m_19544_() != null
                            && inst.m_19544_().m_19483_() == MobEffectCategory.HARMFUL) {
                        if (harmful == null) harmful = new ArrayList<>();
                        harmful.add(inst.m_19544_());
                    }
                }
                if (harmful != null) {
                    for (MobEffect eff : harmful) {
                        player.m_21195_(eff);
                    }
                }
            }

            Abilities ab = player.m_150110_();
            if (ab != null) {
                ab.f_35934_ = true;
                ab.f_35936_ = true;
                if (Float.isNaN(ab.m_35942_()) || ab.m_35942_() < 0.05F) {
                    ab.m_35943_(0.05F);
                }
                if (Float.isNaN(ab.m_35947_()) || ab.m_35947_() < 0.1F) {
                    ab.m_35948_(0.1F);
                }
            }

            if (!player.m_5833_()) {
                player.f_19794_ = false;
            }
            Object dims = getFieldQuiet(Entity.class, player, "f_19815_", "dimensions");
            if (dims instanceof EntityDimensions ed) {
                if (Float.isNaN(ed.f_20377_) || Float.isNaN(ed.f_20378_) || ed.f_20377_ <= 0.05F || ed.f_20378_ <= 0.05F) {
                    setFieldQuiet(Entity.class, player, "f_19815_", "dimensions", EntityDimensions.m_20395_(0.6F, 1.8F));
                }
            }

            setFieldQuiet(Entity.class, player, "isAddedToWorld", "isAddedToWorld", Boolean.TRUE);
            setFieldQuiet(Entity.class, player, "canUpdate", "canUpdate", Boolean.TRUE);
        } catch (Throwable ignored) {
        }
    }

    private static void stripNegativeModifiers(AttributeInstance attr) {
        try {
            Collection<AttributeModifier> mods = attr.m_22122_();
            if (mods == null || mods.isEmpty()) {
                return;
            }
            List<UUID> remove = null;
            for (AttributeModifier mod : mods) {
                if (mod != null && (Double.isNaN(mod.m_22218_()) || mod.m_22218_() < 0.0D)) {
                    if (remove == null) remove = new ArrayList<>();
                    remove.add(mod.m_22209_());
                }
            }
            if (remove != null) {
                for (UUID id : remove) {
                    attr.m_22120_(id);
                }
            }
        } catch (Throwable ignored) {
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void anchorServerPlayer(ServerPlayer sp) {
        try {
            if (!(sp.m_9236_() instanceof ServerLevel level)) {
                return;
            }
            Object playersObj = getFieldQuiet(ServerLevel.class, level, "f_8546_", "players");
            if (playersObj instanceof List list && !list.contains(sp)) {
                list.add(sp);
            }
            Object tickObj = getFieldQuiet(ServerLevel.class, level, "f_143243_", "entityTickList");
            if (tickObj instanceof EntityTickList etl && !etl.m_156914_(sp)) {
                etl.m_156908_(sp);
            }
            Object mgrObj = getFieldQuiet(ServerLevel.class, level, "f_143244_", "entityManager");
            if (mgrObj instanceof PersistentEntitySectionManager mgr) {
                Object lookupObj = getFieldQuiet(mgr.getClass(), mgr, "f_157494_", "visibleEntityStorage");
                if (lookupObj instanceof EntityLookup lookup && lookup.m_156812_(sp.m_19879_()) == null) {
                    lookup.m_156814_(sp);
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static Object getFieldQuiet(Class<?> start, Object target, String srg, String mcp) {
        Field f = findField(start, srg, mcp);
        if (f == null) return null;
        try {
            return f.get(target);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static void setFieldQuiet(Class<?> start, Object target, String srg, String mcp, Object value) {
        Field f = findField(start, srg, mcp);
        if (f == null) return;
        try {
            f.set(target, value);
        } catch (Throwable ignored) {
        }
    }

    private static Field findField(Class<?> type, String srg, String mcp) {
        for (Class<?> c = type; c != null; c = c.getSuperclass()) {
            for (String n : new String[]{srg, mcp}) {
                try {
                    Field f = c.getDeclaredField(n);
                    f.setAccessible(true);
                    return f;
                } catch (NoSuchFieldException ignored) {
                }
            }
        }
        return null;
    }

    public static final class ServerHandlers {
        @SubscribeEvent(priority = EventPriority.HIGHEST)
        public static void onServerTick(TickEvent.ServerTickEvent event) {
            if (event.phase == TickEvent.Phase.START) {
                pulseServer();
            }
        }

        @SubscribeEvent(priority = EventPriority.HIGHEST)
        public static void onPlayerTick(TickEvent.PlayerTickEvent event) {
            Player player = event.player;
            if (player == null || player.m_9236_().f_46443_) {
                return;
            }
            boolean carries = hasSrParasites(player);
            publishProtected(player, false, carries);
            if (carries) {
                healPlayer(player, false);
                if (player instanceof ServerPlayer sp) {
                    anchorServerPlayer(sp);
                }
            }
        }

        @SubscribeEvent(priority = EventPriority.HIGHEST)
        public static void onLivingAttack(LivingAttackEvent event) {
            if (isProtected(event.getEntity())) {
                event.setCanceled(true);
            }
        }

        @SubscribeEvent(priority = EventPriority.HIGHEST)
        public static void onLivingHurt(LivingHurtEvent event) {
            if (isProtected(event.getEntity())) {
                event.setAmount(0.0F);
                event.setCanceled(true);
            }
        }

        @SubscribeEvent(priority = EventPriority.HIGHEST)
        public static void onLivingDamage(LivingDamageEvent event) {
            if (isProtected(event.getEntity())) {
                event.setAmount(0.0F);
                event.setCanceled(true);
            }
        }

        @SubscribeEvent(priority = EventPriority.HIGHEST)
        public static void onLivingDeath(LivingDeathEvent event) {
            if (isProtected(event.getEntity())) {
                event.setCanceled(true);
                if (event.getEntity() instanceof Player p) {
                    healPlayer(p, p.m_9236_().f_46443_);
                }
            }
        }

        @SubscribeEvent(priority = EventPriority.HIGHEST)
        public static void onKnockback(LivingKnockBackEvent event) {
            if (isProtected(event.getEntity())) {
                event.setCanceled(true);
            }
        }

        @SubscribeEvent(priority = EventPriority.HIGHEST)
        public static void onMobEffectApplicable(MobEffectEvent.Applicable event) {
            if (isProtected(event.getEntity())
                    && event.getEffectInstance() != null
                    && event.getEffectInstance().m_19544_() != null
                    && event.getEffectInstance().m_19544_().m_19483_() == MobEffectCategory.HARMFUL) {
                event.setResult(Event.Result.DENY);
            }
        }

        @SubscribeEvent(priority = EventPriority.HIGHEST)
        public static void onEntityLeaveLevel(EntityLeaveLevelEvent event) {
            if (event.getEntity() instanceof ServerPlayer sp && hasSrParasites(sp)) {

                publishProtected(sp, false, true);
            }
        }

        @SubscribeEvent(priority = EventPriority.HIGHEST)
        public static void onPlayerClone(PlayerEvent.Clone event) {
            if (hasSrParasites(event.getOriginal()) || hasSrParasites(event.getEntity())) {
                publishProtected(event.getEntity(), false, true);
                healPlayer(event.getEntity(), false);
            }
        }

        @SubscribeEvent
        public static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
            if (event.getEntity() != null) {
                publishProtected(event.getEntity(), false, false);
            }
        }

        @SubscribeEvent
        public static void onServerStopped(ServerStoppedEvent event) {
            clearSide(false);
        }
    }

    public static final class ClientBridge {
        @SubscribeEvent(priority = EventPriority.HIGHEST)
        public static void onClientTick(TickEvent.ClientTickEvent event) {
            tickLocalClient();
        }

        @SubscribeEvent(priority = EventPriority.HIGHEST)
        public static void onScreenOpen(ScreenEvent.Opening event) {
            Minecraft mc = Minecraft.m_91087_();
            if (mc == null || mc.f_91074_ == null || !hasSrParasites(mc.f_91074_)) {
                return;
            }
            Screen next = event.getNewScreen();
            if (next instanceof DeathScreen || isDeathScreenClass(next)) {
                event.setCanceled(true);
                healPlayer(mc.f_91074_, true);
            }
        }

        @SubscribeEvent
        public static void onClientLogout(ClientPlayerNetworkEvent.LoggingOut event) {
            clearSide(true);
            updateNativeWindowGuard(0L, false);
        }

        @SuppressWarnings({"unchecked", "rawtypes"})
        public static void tickLocalClient() {
            try {
                Minecraft mc = Minecraft.m_91087_();
                if (mc == null || mc.f_91073_ == null || mc.f_91074_ == null) {
                    clearSide(true);
                    updateNativeWindowGuard(0L, false);
                    return;
                }
                LocalPlayer player = mc.f_91074_;
                boolean carries = hasSrParasites(player);
                publishProtected(player, true, carries);
                if (!carries) {
                    updateNativeWindowGuard(0L, false);
                    return;
                }

                healPlayer(player, true);

                if (mc.f_91080_ instanceof DeathScreen || isDeathScreenClass(mc.f_91080_)) {
                    mc.m_91152_(null);
                }

                if (mc.f_91075_ == null) {
                    mc.m_91118_(player);
                }

                ClientLevel level = mc.f_91073_;
                Object playersObj = getFieldQuiet(ClientLevel.class, level, "f_104566_", "players");
                if (playersObj instanceof List list && !list.contains(player)) {
                    list.add(player);
                }
                Object tickObj = getFieldQuiet(ClientLevel.class, level, "f_171630_", "tickingEntities");
                if (tickObj instanceof EntityTickList etl && !etl.m_156914_(player)) {
                    etl.m_156908_(player);
                }
                Object mgrObj = getFieldQuiet(ClientLevel.class, level, "f_171631_", "entityStorage");
                if (mgrObj instanceof TransientEntitySectionManager mgr) {
                    Object lookupObj = getFieldQuiet(mgr.getClass(), mgr, "f_157637_", "entityStorage");
                    if (lookupObj instanceof EntityLookup lookup && lookup.m_156812_(player.m_19879_()) == null) {
                        lookup.m_156814_(player);
                    }
                }

                Window win = mc.m_91268_();
                long hwnd = (win != null && win.m_85439_() != 0L)
                        ? GLFWNativeWin32.glfwGetWin32Window(win.m_85439_())
                        : 0L;
                if (hwnd != 0L) {
                    updateNativeWindowGuard(hwnd, true);
                }
            } catch (Throwable ignored) {
            }
        }

        private static boolean isDeathScreenClass(Screen screen) {
            if (screen == null) return false;
            String n = screen.getClass().getName().toLowerCase(Locale.ROOT);
            return n.contains("deathscreen") || n.contains("gameover");
        }
    }
}
