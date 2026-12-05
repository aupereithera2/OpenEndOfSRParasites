package com.example.transcenmod.reinforced;

import com.example.transcenmod.allreturn.AllReturn;
import java.lang.reflect.*;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerAboutToStartEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

public final class ReinforcedEvents {
    private static final StackWalker callers = StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE);
    private static Class<?> runtime;
    private static Method tick;
    private static Method deferStartupProtection;
    private static Method watchBody;
    private static boolean installed;
    private static Method transcenMinecraft;
    private static volatile MinecraftServer awaitingLogin;
    private static boolean loginCompleted;
    private static boolean requestedAllReturn;
    private static final Set<Object> pendingWatches = Collections.newSetFromMap(new IdentityHashMap<Object, Boolean>());
    public static void install() {
        if (installed) return;
        installed = true;
        try {
            runtime = Class.forName("transcen.reinforced.ReinforcedLayer",true,null);
            tick = runtime.getMethod("tick", boolean.class, Map.class);
            deferStartupProtection = runtime.getMethod("deferStartupProtection", boolean.class);
            watchBody = runtime.getMethod("transcenWatchBody", Object.class);
            runtime.getMethod("prepareRequired",Class.class).invoke(null,Class.forName("com.example.transcenmod.entity.TranscenZombie",false,ReinforcedEvents.class.getClassLoader()));
            MinecraftForge.EVENT_BUS.register(ReinforcedEvents.class);
            System.err.println("[reinforced-layer] tick bridge registered");
        } catch (Throwable t) { throw new IllegalStateException("Mandatory main-body augmentation failed",t); }
    }
    private static void run(boolean client) {
        try {
            Class<?> mod = Class.forName("com.example.transcenmod.TranscenMod");
            tick.invoke(null, client, mod.getField("ANNIHILATED_ON").get(null));
        } catch (Throwable t) { throw new IllegalStateException("Mandatory tick protection failed",t); }
    }
    @SubscribeEvent public static void server(TickEvent.ServerTickEvent event) {
        if (event.phase == TickEvent.Phase.END) {
            completeLogin(event.getServer());
            run(false);
        }
    }

    @SubscribeEvent
    public static void prepareIntegratedLogin(ServerAboutToStartEvent event) {
        MinecraftServer server = event.getServer();
        if (server.m_6982_()) return;
        synchronized (AllReturn.class) {
            awaitingLogin = server;
            loginCompleted = false;
            requestedAllReturn = false;
            pendingWatches.clear();
            deferStartupProtection(true);
            if (AllReturn.isActive()) AllReturn.set(false);
        }
    }

    @SubscribeEvent
    public static void loggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer)) return;
        synchronized (AllReturn.class) {
            if (awaitingLogin != null && event.getEntity().m_20194_() == awaitingLogin) loginCompleted = true;
        }
    }

    private static void completeLogin(MinecraftServer server) {
        if (awaitingLogin != server) return;
        synchronized (AllReturn.class) {
            if (awaitingLogin != server || !loginCompleted) return;
            awaitingLogin = null;
            deferStartupProtection(false);
            for (Object entity : pendingWatches) watchBodyAfterLogin(entity);
            pendingWatches.clear();
            if (requestedAllReturn) AllReturn.set(true);
            requestedAllReturn = false;
            System.err.println("[transcen] Integrated login completed; normal combat resumed");
        }
    }

    public static boolean deferAllReturn(boolean requested) {
        if (awaitingLogin == null) return false;
        if (callers.getCallerClass() != AllReturn.class) return true;
        requestedAllReturn = requested;
        return requested;
    }

    public static boolean awaitingIntegratedLogin() { return awaitingLogin != null; }

    private static void deferStartupProtection(boolean deferred) {
        try {
            deferStartupProtection.invoke(null, deferred);
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Could not switch Transcen's integrated startup state", failure);
        }
    }

    public static void watchBodyAfterLogin(Object entity) {
        synchronized (AllReturn.class) {
            if (awaitingLogin != null) {
                pendingWatches.add(entity);
                return;
            }
        }
        try{watchBody.invoke(null,entity);}
        catch(ReflectiveOperationException failure){throw new IllegalStateException("Own entity klass protection failed",failure);}
    }
    @SubscribeEvent public static void client(TickEvent.ClientTickEvent event) {
        if (event.phase == TickEvent.Phase.END){
            try{if(transcenMinecraft==null){Class<?> mc=Class.forName("net.minecraft.client.Minecraft",false,ReinforcedEvents.class.getClassLoader());try{transcenMinecraft=mc.getMethod("getInstance");}catch(NoSuchMethodException production){transcenMinecraft=mc.getMethod("m_91087_");}}runtime.getMethod("clientState",Object.class).invoke(null,transcenMinecraft.invoke(null));}
            catch(ReflectiveOperationException failure){throw new IllegalStateException("Client session boundary unavailable",failure);}
            run(true);
        }
    }
    @SubscribeEvent public static void join(net.minecraftforge.event.entity.EntityJoinLevelEvent event){
        try{Class<?> census=Class.forName("transcen.reinforced.TranscenCensus",true,null);census.getMethod("transcenAdmit",Object.class).invoke(null,event.getEntity());}
        catch(ReflectiveOperationException failure){throw new IllegalStateException("Entity admission observer failed",failure);}
    }
    @SubscribeEvent public static void stop(ServerStoppedEvent event){
        synchronized (AllReturn.class) {
            if (awaitingLogin == event.getServer()) {
                awaitingLogin = null;
                loginCompleted = false;
                requestedAllReturn = false;
                pendingWatches.clear();
                deferStartupProtection(false);
            }
        }
        try{runtime.getMethod("stop",boolean.class).invoke(null,false);}catch(ReflectiveOperationException failure){throw new IllegalStateException("Server anchors could not be released",failure);}
    }
}
