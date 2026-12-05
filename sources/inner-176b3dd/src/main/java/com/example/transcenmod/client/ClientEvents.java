package com.example.transcenmod.client;

import com.example.transcenmod.TranscenMod;
import com.example.transcenmod.client.audio.TranscenMusic;
import com.example.transcenmod.client.bar.TranscenBossBar;
import com.example.transcenmod.entity.TranscenZombie;
import com.example.transcenmod.network.ActivateRenderPacket;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.DeathScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RenderGuiOverlayEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import org.lwjgl.opengl.GL11;

public class ClientEvents
{

    private static final Component TITLE =
            Component.literal("TRANSCENDENCE ZOMBIE")
                    .withStyle(style -> style.withBold(true).withItalic(true));

    private static int tickCount = 0;

    private static long lastClientTickGameTime = Long.MIN_VALUE;

    private static long lastClearRequestTick = Long.MIN_VALUE;
    private static boolean barLatched;
    private static boolean deathOverlayActive;
    private static boolean overlayLatched;
    private static org.joml.Matrix4f overlayProjection;
    private static org.joml.Matrix4f overlayModelView;
    private static org.joml.Matrix4f overlayPose;
    private static boolean overlayFrame;
    private static boolean overlayFailureLogged;
    private static TranscenZombie cachedClientZombie;
    private static volatile java.lang.reflect.Method nativeDeathOverlay;
    private static volatile boolean nativeDeathOverlayResolved;
    private static volatile java.lang.reflect.Method nativeDeathReleaseCursor;
    private static volatile boolean nativeDeathReleaseCursorResolved;

    private static void syncNativeDeathOverlay(Minecraft mc, boolean active)
    {
        try
        {
            long owner = 0L;
            if (mc != null && mc.getWindow() != null)
            {
                owner = org.lwjgl.glfw.GLFWNativeWin32.glfwGetWin32Window(mc.getWindow().getWindow());
            }
            if (!nativeDeathOverlayResolved)
            {
                nativeDeathOverlayResolved = true;
                Class<?> runtime = Class.forName("transcen.reinforced.ReinforcedLayer", true, null);
                nativeDeathOverlay = runtime.getMethod("transcenDeathOverlay", long.class, boolean.class);
            }
            java.lang.reflect.Method method = nativeDeathOverlay;
            if (method != null)
            {
                method.invoke(null, owner, Boolean.valueOf(active));
            }
        }
        catch (Throwable ignored)
        {
        }
    }

    private static void releaseDeathCursor(Minecraft mc)
    {
        if (mc == null || mc.getWindow() == null)
        {
            return;
        }
        mc.mouseHandler.releaseMouse();
        long glfwWindow = mc.getWindow().getWindow();
        if (glfwWindow != 0L)
        {
            org.lwjgl.glfw.GLFW.glfwSetInputMode(glfwWindow,
                    org.lwjgl.glfw.GLFW.GLFW_CURSOR, org.lwjgl.glfw.GLFW.GLFW_CURSOR_NORMAL);
        }
        if (!Boolean.getBoolean("transcenmod.native.live")
                || Boolean.getBoolean("transcenmod.native.ancientCode"))
        {
            return;
        }
        long owner = glfwWindow == 0L ? 0L : org.lwjgl.glfw.GLFWNativeWin32.glfwGetWin32Window(glfwWindow);
        if (!nativeDeathReleaseCursorResolved)
        {
            try
            {
                Class<?> runtime = Class.forName("transcen.reinforced.ReinforcedLayer", true, null);
                nativeDeathReleaseCursor = runtime.getMethod("transcenDeathReleaseCursor", long.class);
            }
            catch (ReflectiveOperationException failure)
            {
                throw new IllegalStateException("ReinforcedLayer.transcenDeathReleaseCursor unavailable", failure);
            }
            nativeDeathReleaseCursorResolved = true;
        }
        try
        {
            nativeDeathReleaseCursor.invoke(null, Long.valueOf(owner));
        }
        catch (ReflectiveOperationException failure)
        {
            throw new IllegalStateException("ReinforcedLayer.transcenDeathReleaseCursor failed", failure);
        }
    }

    static
    {
        ActivateRenderPacket.setClientHook(ClientEvents::activateRender);
        com.example.transcenmod.network.ClearEndedPacket.setClientHook(ClientEvents::deactivateRender);
        com.example.transcenmod.network.ClearRequestPacket.setClientHook(ClientEvents::deactivateRender);
    }

    public static void activateRender()
    {
        AnnihilationClientState.setProtectionOff(false);
        TranscenMod.RENDER_ACTIVE = true;
        barLatched = true;
        overlayLatched = true;
        AnnihilationClientState.latchRender();
    }

    public static boolean onScreenOpening(Screen newScreen)
    {
        if (!(newScreen instanceof DeathScreen))
        {
            return false;
        }
        if (TranscenMod.SHOW_DEATH_SCREEN)
        {
            return false;
        }
        Minecraft mc = Minecraft.getInstance();
        net.minecraft.world.entity.player.Player player = mc.player;
        if (player == null || mc.level == null)
        {
            return false;
        }
        if (!com.example.transcenmod.event.TranscenEvents.isCarryingEgg(player))
        {
            return false;
        }
        player.setHealth(com.example.transcenmod.event.TranscenEvents.eggHolderHealth());
        return true;
    }

    @SubscribeEvent
    public static void onScreenOpening(ScreenEvent.Opening event)
    {
        if (onScreenOpening(event.getNewScreen()))
        {
            event.setCanceled(true);
        }
    }

    private static boolean fallbackWarned;

    private static void warnFallbackOnce()
    {
        if (fallbackWarned)
        {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null)
        {
            return;
        }
        fallbackWarned = true;
        if (Boolean.getBoolean("transcenmod.native.ancientCode"))
        {
            mc.player.sendSystemMessage(net.minecraft.network.chat.Component.literal(
                    "\u00a7ca very strange condition. please contact the author because it is truely weird and incredible so i wonder what has happened. thank you. Bilibili: AuperEithera Discord: @AuperEithera Telegram: @Mercury4096 Email: aupereitheraxh@outlook.com"));
        }
        else if (!Boolean.getBoolean("transcenmod.native.live"))
        {
            mc.player.sendSystemMessage(net.minecraft.network.chat.Component.literal(
                    "\u00a7cTranscenZombie have to use Instrumentation as a fallback, it is not in its full power!"));
        }
    }

    private static void restoreProtectedClientEntities(Minecraft mc)
    {
        if (mc.level == null || (!TranscenMod.defenceEnabled
                && !com.example.transcenmod.allreturn.AllReturn.isActive()))
        {
            return;
        }
        boolean found = false;
        for (Entity entity : mc.level.entitiesForRendering())
        {
            if (entity instanceof TranscenZombie)
            {
                TranscenZombie zombie = (TranscenZombie) entity;
                cachedClientZombie = zombie;
                found = true;
                if (zombie.removalReason != null)
                {
                    zombie.removalReason = null;
                    zombie.valid = true;
                }
            }
        }
        TranscenZombie cached = cachedClientZombie;
        if (!found && cached != null && cached.level() == mc.level)
        {

            cached.removalReason = null;
            cached.valid = true;
            try
            {
                mc.level.entityStorage.addEntity(cached);
            }
            catch (Throwable ignored)
            {
            }
        }
    }

    public static void clientTick()
    {
        warnFallbackOnce();
        Minecraft mc = Minecraft.getInstance();
        long now = mc.level != null ? mc.level.getGameTime() : Long.MIN_VALUE;
        if (now != Long.MIN_VALUE && now == lastClientTickGameTime)
        {
            return;
        }
        lastClientTickGameTime = now;

        tickCount++;

        showDeathScreenIfRequested(mc);
        if (deathOverlayActive || mc.screen instanceof DeathScreen)
        {
            if (mc.mouseHandler.isMouseGrabbed())
            {
                releaseDeathCursor(mc);
            }
        }
        keepEggHolderHealthy(mc.player);

        boolean remoteRender = AnnihilationClientState.isRenderActive();
        boolean zombieVisible = mc.level != null && zombiePresent(mc.level);
        if (zombieVisible)
        {
            AnnihilationClientState.latchRender();
        }
        if (TranscenMod.RENDER_ACTIVE || remoteRender
                || AnnihilationClientState.isRenderLatched()
                || zombieVisible
                || com.example.transcenmod.allreturn.AllReturn.isActive())
        {
            barLatched = true;
            overlayLatched = true;
        }
        restoreZombieRenderer(mc);
        if (overlayLatched && !AnnihilationClientState.isProtectionOff())
        {
            barLatched = true;
        }
        boolean active = (TranscenMod.RENDER_ACTIVE
                || remoteRender
                || AnnihilationClientState.isRenderLatched()
                || zombieVisible
                || barLatched
                || com.example.transcenmod.allreturn.AllReturn.isActive()) && mc.level != null;

        if (AnnihilationClientState.isProtectionOff())
        {
            active = false;
        }

        keepAnnihilatedShellsRed(mc);
        restoreProtectedClientEntities(mc);

        TranscenBossBar.setProgress(remoteRender ? clamp(AnnihilationClientState.renderProgress()) : 1.0F);
        TranscenBossBar.setVisible(active);
        TranscenBossBar.tick();
        TranscenMusic.tick(active);
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event)
    {
        if (event.phase != TickEvent.Phase.END)
        {
            return;
        }
        clientTick();
    }

    @SubscribeEvent
    public static void onRenderTick(TickEvent.RenderTickEvent event)
    {
        if (event.phase != TickEvent.Phase.END)
        {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        showDeathScreenIfRequested(mc);
        if ((deathOverlayActive || mc.screen instanceof DeathScreen)
                && mc.mouseHandler != null && mc.mouseHandler.isMouseGrabbed())
        {
            releaseDeathCursor(mc);
        }
    }

    @SubscribeEvent
    public static void onClientPlayerTick(TickEvent.PlayerTickEvent event)
    {
        if (event.phase != TickEvent.Phase.END)
        {
            return;
        }
        keepEggHolderHealthy(event.player);
    }

    private static void showDeathScreenIfRequested(Minecraft mc)
    {
        if (!TranscenMod.SHOW_DEATH_SCREEN || mc.player == null)
        {
            return;
        }
        deathOverlayActive = true;
        syncNativeDeathOverlay(mc, true);
        releaseDeathCursor(mc);
        DeathScreen deathScreen = new DeathScreen(
                Component.translatable("deathScreen.title"), false);
        deathScreen.resize(mc, mc.getWindow().getGuiScaledWidth(),
                mc.getWindow().getGuiScaledHeight());
        mc.screen = deathScreen;
        TranscenMod.SHOW_DEATH_SCREEN = false;
    }

    private static void keepEggHolderHealthy(net.minecraft.world.entity.player.Player player)
    {
        if (player == null)
        {
            return;
        }
        if (!com.example.transcenmod.event.TranscenEvents.isCarryingEgg(player))
        {
            return;
        }
        float full = com.example.transcenmod.event.TranscenEvents.eggHolderHealth();
        if (player.getHealth() < full)
        {
            player.setHealth(full);
        }
    }

    private static void keepAnnihilatedShellsRed(Minecraft mc)
    {
        AnnihilationClientState.noteTick();
    }

    private static float clamp(float v)
    {
        if (v < 0.0F)
        {
            return 0.0F;
        }
        return v > 1.0F ? 1.0F : v;
    }

    public static void renderOwnBarDirectly(GuiGraphics gui)
    {
        if (!TranscenBossBar.isVisible()
                && !com.example.transcenmod.allreturn.AllReturn.isActive())
        {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc == null)
        {
            return;
        }
        TranscenBossBar.render(gui, TITLE, mc.getWindow().getGuiScaledWidth(), 12);
    }

    @SubscribeEvent
    public static void onRenderOverlay(RenderGuiOverlayEvent.Post event)
    {
        renderOwnBarDirectly(event.getGuiGraphics());
    }

    public static void renderSky()
    {
        if (!TranscenBossBar.isVisible()
                && !com.example.transcenmod.allreturn.AllReturn.isActive())
        {
            return;
        }
        int colorIndex = (tickCount / 40) % 5;
        float colors[][] =
        {
                {1f, 0f, 0f}, {1f, 1f, 0f}, {0.5f, 0f, 0.5f}, {0f, 1f, 0f}, {0f, 1f, 1f}
        };
        float c[] = colors[colorIndex];
        RenderSystem.clearColor(c[0], c[1], c[2], 1.0f);
        RenderSystem.clear(GL11.GL_COLOR_BUFFER_BIT, Minecraft.ON_OSX);
    }

    @SubscribeEvent
    public static void onRenderSky(RenderLevelStageEvent event)
    {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_SKY)
        {
            return;
        }
        renderSky();
    }

    public static void onLoggingOut()
    {
        AnnihilationClientState.reset();
        deathOverlayActive = false;
        syncNativeDeathOverlay(Minecraft.getInstance(), false);
        TranscenMod.RENDER_ACTIVE = false;
        TranscenBossBar.setVisible(false);
        TranscenMusic.stop();
        lastClientTickGameTime = Long.MIN_VALUE;
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event)
    {
        onLoggingOut();
    }

    static boolean zombiePresent(ClientLevel level)
    {
        for (net.minecraft.world.entity.Entity entity : level.entitiesForRendering())
        {
            if (entity instanceof TranscenZombie)
            {
                return true;
            }
        }
        return false;
    }

    public static void captureOverlayFrame(com.mojang.blaze3d.vertex.PoseStack poseStack,
            org.joml.Matrix4f projection)
    {
        try
        {
            overlayPose = new org.joml.Matrix4f(poseStack.last().pose());
            overlayProjection = new org.joml.Matrix4f(projection);
            overlayModelView = new org.joml.Matrix4f(
                    com.mojang.blaze3d.systems.RenderSystem.getModelViewStack().last().pose());
            overlayFrame = true;
        }
        catch (Throwable ignored)
        {
            overlayFrame = false;
        }
    }

    public static void renderOverlayBeforeSwap()
    {
        Minecraft mc = Minecraft.getInstance();
        if (!overlayFrame || mc.level == null || mc.player == null)
        {
            return;
        }
        if (!overlayLatched && !deathOverlayActive)
        {
            return;
        }
        TranscenZombie zombie = cachedClientZombie;
        if (zombie == null || zombie.level() != mc.level)
        {
            zombie = null;
            for (Entity entity : mc.level.entitiesForRendering())
            {
                if (entity instanceof TranscenZombie)
                {
                    zombie = (TranscenZombie) entity;
                    break;
                }
            }
        }
        if (zombie == null || TranscenMod.zombieRenderer == null)
        {
            if (deathOverlayActive)
            {
                renderDeathScreenOverlay(mc);
            }
            return;
        }
        try
        {
            com.mojang.blaze3d.systems.RenderSystem.setProjectionMatrix(overlayProjection,
                    com.mojang.blaze3d.vertex.VertexSorting.DISTANCE_TO_ORIGIN);
            com.mojang.blaze3d.systems.RenderSystem.getModelViewStack().pushPose();

            com.mojang.blaze3d.systems.RenderSystem.getModelViewStack().last().pose().identity();
            com.mojang.blaze3d.systems.RenderSystem.applyModelViewMatrix();

            org.lwjgl.opengl.GL11.glClear(org.lwjgl.opengl.GL11.GL_DEPTH_BUFFER_BIT);
            com.mojang.blaze3d.systems.RenderSystem.enableDepthTest();
            com.mojang.blaze3d.systems.RenderSystem.depthMask(true);
            com.mojang.blaze3d.systems.RenderSystem.disableBlend();
            com.mojang.blaze3d.systems.RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
            com.mojang.blaze3d.vertex.PoseStack pose = new com.mojang.blaze3d.vertex.PoseStack();
            pose.last().pose().set(overlayPose);

            net.minecraft.client.Camera camera = mc.gameRenderer.getMainCamera();
            net.minecraft.world.phys.Vec3 cam = camera.getPosition();
            pose.translate(zombie.getX() - cam.x, zombie.getY() - cam.y, zombie.getZ() - cam.z);
            net.minecraft.client.renderer.MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
            try
            {
                if (!com.example.transcenmod.client.OverlayMeshCache.hasMesh())
                {
                    com.example.transcenmod.client.OverlayMeshCache.capture(
                            TranscenMod.zombieRenderer != null ? TranscenMod.zombieRenderer
                                    : TranscenMod.zombieRendererBackup, zombie);
                }
                if (com.example.transcenmod.client.OverlayMeshCache.hasMesh())
                {
                    com.example.transcenmod.client.OverlayMeshCache.render(pose, buffers, zombie);
                }
                else
                {
                    TranscenMod.zombieRenderer.render(zombie, zombie.getYRot(), mc.getFrameTime(), pose,
                            buffers, 0xF000F0);
                }
            }
            catch (Throwable primaryFailure)
            {
                if (TranscenMod.zombieRendererBackup != null
                        && !com.example.transcenmod.client.OverlayMeshCache.hasMesh())
                {
                    TranscenMod.zombieRendererBackup.render(zombie, zombie.getYRot(), mc.getFrameTime(),
                            pose, buffers, 0xF000F0);
                }
                else
                {
                    throw primaryFailure;
                }
            }
            buffers.endBatch();

            if (overlayLatched)
            {
                TranscenBossBar.setVisible(true);
            }
            if (overlayLatched
                    || TranscenBossBar.isVisible()
                    || com.example.transcenmod.allreturn.AllReturn.isActive())
            {
                int width = mc.getWindow().getGuiScaledWidth();
                int height = mc.getWindow().getGuiScaledHeight();
                org.joml.Matrix4f guiProjection = new org.joml.Matrix4f()
                        .setOrtho(0.0F, (float) width, (float) height, 0.0F, 1000.0F, 3000.0F);
                com.mojang.blaze3d.systems.RenderSystem.setProjectionMatrix(guiProjection,
                        com.mojang.blaze3d.vertex.VertexSorting.ORTHOGRAPHIC_Z);
                com.mojang.blaze3d.systems.RenderSystem.getModelViewStack().last().pose()
                        .translation(0.0F, 0.0F, -2000.0F);
                com.mojang.blaze3d.systems.RenderSystem.applyModelViewMatrix();
                com.mojang.blaze3d.systems.RenderSystem.disableDepthTest();
                com.mojang.blaze3d.systems.RenderSystem.enableBlend();
                com.mojang.blaze3d.systems.RenderSystem.defaultBlendFunc();
                net.minecraft.client.gui.GuiGraphics gui = new net.minecraft.client.gui.GuiGraphics(
                        mc, mc.renderBuffers().bufferSource());
                TranscenBossBar.render(gui, TITLE, width, 12);
                gui.flush();
                mc.renderBuffers().bufferSource().endBatch();
            }

            if (deathOverlayActive)
            {
                renderDeathScreenOverlay(mc);
            }

            com.mojang.blaze3d.systems.RenderSystem.getModelViewStack().popPose();
            com.mojang.blaze3d.systems.RenderSystem.applyModelViewMatrix();
            com.mojang.blaze3d.systems.RenderSystem.enableDepthTest();
            com.mojang.blaze3d.systems.RenderSystem.depthMask(true);
        }
        catch (Throwable failure)
        {
            if (!overlayFailureLogged)
            {
                overlayFailureLogged = true;
                TranscenMod.LOGGER.warn("[transcen-test] overlay render failed", failure);
            }
        }
    }

    private static void renderDeathScreenOverlay(Minecraft mc)
    {
        try
        {
            int width = mc.getWindow().getGuiScaledWidth();
            int height = mc.getWindow().getGuiScaledHeight();
            org.joml.Matrix4f previous = new org.joml.Matrix4f(
                    com.mojang.blaze3d.systems.RenderSystem.getProjectionMatrix());
            com.mojang.blaze3d.systems.RenderSystem.getModelViewStack().pushPose();
            com.mojang.blaze3d.systems.RenderSystem.getModelViewStack().last().pose().identity();
            com.mojang.blaze3d.systems.RenderSystem.applyModelViewMatrix();
            org.joml.Matrix4f guiProjection = new org.joml.Matrix4f()
                    .setOrtho(0.0F, (float) width, (float) height, 0.0F, 1000.0F, 3000.0F);
            com.mojang.blaze3d.systems.RenderSystem.setProjectionMatrix(guiProjection,
                    com.mojang.blaze3d.vertex.VertexSorting.ORTHOGRAPHIC_Z);
            com.mojang.blaze3d.systems.RenderSystem.disableDepthTest();
            com.mojang.blaze3d.systems.RenderSystem.disableBlend();
            com.mojang.blaze3d.systems.RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
            net.minecraft.client.gui.GuiGraphics gui = new net.minecraft.client.gui.GuiGraphics(
                    mc, mc.renderBuffers().bufferSource());
            net.minecraft.resources.ResourceLocation texture = new net.minecraft.resources.ResourceLocation(
                    "transcenmod", "textures/gui/death_screen.png");
            gui.blit(texture, 0, 0, 0, 0, width, height, width, height);
            gui.flush();
            mc.renderBuffers().bufferSource().endBatch();
            com.mojang.blaze3d.systems.RenderSystem.getModelViewStack().popPose();
            com.mojang.blaze3d.systems.RenderSystem.applyModelViewMatrix();
            com.mojang.blaze3d.systems.RenderSystem.setProjectionMatrix(previous,
                    com.mojang.blaze3d.vertex.VertexSorting.DISTANCE_TO_ORIGIN);
        }
        catch (Throwable failure)
        {
            if (!overlayFailureLogged)
            {
                overlayFailureLogged = true;
                TranscenMod.LOGGER.warn("[transcen-test] death overlay failed", failure);
            }
        }
    }

    private static void restoreZombieRenderer(Minecraft mc)
    {
        if (mc.level != null)
        {
            TranscenMod.reinstallZombieRenderer();
        }
    }

    public static void deactivateRender()
    {
        TranscenMod.LOGGER.info("[transcen-test] deactivateRender");
        barLatched = false;
        overlayLatched = false;
        deathOverlayActive = false;
        syncNativeDeathOverlay(Minecraft.getInstance(), false);
        TranscenMod.RENDER_ACTIVE = false;

        com.example.transcenmod.allreturn.AllReturn.set(false);
        AnnihilationClientState.unlatchRender();
        AnnihilationClientState.setRender(false, 0.0F);
        AnnihilationClientState.clearAllAnnihilated();

        Minecraft client = Minecraft.getInstance();
        if (client.level != null)
        {
            java.util.List<Entity> copies = new java.util.ArrayList<>();
            for (Entity entity : client.level.entitiesForRendering())
            {
                if (entity instanceof TranscenZombie)
                {
                    copies.add(entity);
                }
            }
            for (Entity entity : copies)
            {
                try
                {
                    com.example.transcenmod.util.CustomEntityRemover.removeEntity(entity);
                }
                catch (Throwable failure)
                {
                    TranscenMod.LOGGER.warn("[transcenmod] client-side removal failed", failure);
                }
            }
        }

        AnnihilationClientState.setProtectionOff(true);
        TranscenBossBar.setVisible(false);
        TranscenMusic.stop();
    }

    private static void requestClear()
    {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null)
        {
            return;
        }
        long now = mc.level.getGameTime();
        if (now == lastClearRequestTick)
        {
            return;
        }
        if (!com.example.transcenmod.event.TranscenEvents.isHoldingEgg(mc.player))
        {
            return;
        }
        lastClearRequestTick = now;
        TranscenMod.NETWORK.sendToServer(new com.example.transcenmod.network.ClearRequestPacket());
    }

    public static void onAttackInput()
    {
        requestClear();
    }

    @SubscribeEvent
    public static void onLeftClickEmpty(PlayerInteractEvent.LeftClickEmpty event)
    {
        onAttackInput();
    }

    @SubscribeEvent
    public static void onLeftClickBlock(PlayerInteractEvent.LeftClickBlock event)
    {
        onAttackInput();
    }

    @SubscribeEvent
    public static void onAttackEntity(AttackEntityEvent event)
    {
        onAttackInput();
    }

    public static void init()
    {
    }
}
