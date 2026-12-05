package com.example.transcenmod;

import com.example.transcenmod.client.TranscenLightningRenderer;
import com.example.transcenmod.client.TranscenZombieRenderer;
import com.example.transcenmod.entity.TranscenLightningBolt;
import com.example.transcenmod.entity.TranscenZombie;
import com.example.transcenmod.event.TranscenEvents;
import com.example.transcenmod.item.SpawnTranscenZombieItem;
import com.example.transcenmod.network.ActivateRenderPacket;
import com.example.transcenmod.network.ClientRemovePacket;
import com.example.transcenmod.network.DeathScreenPacket;
import com.example.transcenmod.network.ClearRequestPacket;
import com.example.transcenmod.network.ClearEndedPacket;
import com.example.transcenmod.network.RenderSyncPacket;
import com.example.transcenmod.network.MarkAnnihilatedPacket;
import com.example.transcenmod.util.ReflectionAccess;
import com.example.transcenmod.allreturn.AllReturnCommand;
import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.entity.EntityAttributeCreationEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.eventbus.api.IEventListener;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraftforge.fml.event.lifecycle.FMLLoadCompleteEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.simple.SimpleChannel;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

import java.lang.reflect.Field;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Mod(TranscenMod.MODID)
public class TranscenMod
{

    public static final String MODID = "transcenmod";

    public static final org.slf4j.Logger LOGGER =
            com.mojang.logging.LogUtils.getLogger();

    public static final DeferredRegister<EntityType<?>> ENTITIES =
            DeferredRegister.create(ForgeRegistries.ENTITY_TYPES, MODID);
    public static final DeferredRegister<Item> ITEMS =
            DeferredRegister.create(ForgeRegistries.ITEMS, MODID);
    public static final DeferredRegister<CreativeModeTab> TABS =
            DeferredRegister.create(Registries.CREATIVE_MODE_TAB, MODID);

    public static final RegistryObject<EntityType<TranscenZombie>> TRANSCEN_ZOMBIE = ENTITIES.register(
            "transcenzombie",
            () -> EntityType.Builder.of(TranscenZombie::new, MobCategory.MONSTER)
                    .sized(0.6F, 1.95F)
                    .clientTrackingRange(32)
                    .build("transcenzombie"));

    public static final RegistryObject<EntityType<TranscenLightningBolt>> TRANSCEN_LIGHTNING = ENTITIES.register(
            "transcen_lightning_bolt",
            () -> EntityType.Builder.of(TranscenLightningBolt::new, MobCategory.MISC)
                    .sized(0.0F, 0.0F)
                    .clientTrackingRange(32)
                    .build("transcen_lightning_bolt"));

    public static final RegistryObject<Item> TRANSCEN_SPAWN_EGG = ITEMS.register(
            "transcen_zombie_spawn_egg",
            () -> new SpawnTranscenZombieItem(new Item.Properties(), 0x8B2BE2, 0xE22B7A));

    public static final RegistryObject<CreativeModeTab> TAB = TABS.register("main",
            () -> CreativeModeTab.builder()
                    .title(Component.translatable("itemGroup.transcenmod"))
                    .icon(() -> new ItemStack(TRANSCEN_SPAWN_EGG.get()))
                    .displayItems((params, output) -> output.accept(TRANSCEN_SPAWN_EGG.get()))
                    .build());

    public static volatile boolean defenceEnabled = true;

    public static final Set<Class<?>> BANNED_CLASSES = ConcurrentHashMap.newKeySet();

    public static final Map<UUID, Vec3> ZOMBIE_POSITIONS = new ConcurrentHashMap<>();

    public static final Map<UUID, Float> ZOMBIE_YAW = new ConcurrentHashMap<>();
    public static final Map<UUID, Float> ZOMBIE_PITCH = new ConcurrentHashMap<>();
    public static final Map<UUID, Long> ANNIHILATED_ON = new ConcurrentHashMap<>();

    public static final Map<UUID, Vec3> ANNIHILATION_POSITIONS = new ConcurrentHashMap<>();

    public static final int CLIENT_REMOVE_DELAY_TICKS = 10;

    public static final SoundEvent TRANSCEN_MUSIC =
            SoundEvent.createVariableRangeEvent(new ResourceLocation(MODID + ":music.transcendence"));

    public static boolean RENDER_ACTIVE = false;

    public static TranscenZombieRenderer zombieRenderer;
    public static TranscenZombieRenderer zombieRendererBackup;
    public static boolean SHOW_DEATH_SCREEN = false;

    private static final String PROTOCOL_VERSION = "1";
    public static final SimpleChannel NETWORK = NetworkRegistry.newSimpleChannel(
            new ResourceLocation(MODID + ":main"),
            () -> PROTOCOL_VERSION, PROTOCOL_VERSION::equals, PROTOCOL_VERSION::equals);

    public TranscenMod()
    {

        com.example.transcenmod.nativebridge.NativeAccess.retransformLoaded();
        IEventBus bus = FMLJavaModLoadingContext.get().getModEventBus();
        ENTITIES.register(bus);
        ITEMS.register(bus);
        TABS.register(bus);

        boolean nativeLive = false;
        try
        {
            nativeLive = com.example.transcenmod.nativebridge.NativeAccess.init();
        }
        catch (Throwable failure)
        {
            LOGGER.warn("[transcen-native] init failed", failure);
        }
        if (!nativeLive)
        {
            com.example.transcenmod.allreturn.SelfAttach.ensureAttachedEarlyAsync();
        }
        bus.addListener(this::setup);
        bus.addListener(this::clientSetup);
        bus.addListener(this::loadComplete);
        bus.addListener(this::registerRenderers);
        bus.addListener(this::registerAttributes);
        MinecraftForge.EVENT_BUS.register(TranscenEvents.class);

        MinecraftForge.EVENT_BUS.addListener(
                (RegisterCommandsEvent event) -> registerCommands(event.getDispatcher()));
    }

    public static void registerCommands(CommandDispatcher<CommandSourceStack> dispatcher)
    {
        AllReturnCommand.register(dispatcher);
    }

    private void setup(final FMLCommonSetupEvent event)
    {
        NETWORK.registerMessage(0, DeathScreenPacket.class, DeathScreenPacket::encode,
                DeathScreenPacket::new, DeathScreenPacket::handle);
        NETWORK.registerMessage(1, ClientRemovePacket.class, ClientRemovePacket::encode,
                ClientRemovePacket::new, ClientRemovePacket::handle);
        NETWORK.registerMessage(2, ActivateRenderPacket.class, ActivateRenderPacket::encode,
                ActivateRenderPacket::new, ActivateRenderPacket::handle);
        NETWORK.registerMessage(3, MarkAnnihilatedPacket.class, MarkAnnihilatedPacket::encode,
                MarkAnnihilatedPacket::new, MarkAnnihilatedPacket::handle);
        NETWORK.registerMessage(4, RenderSyncPacket.class, RenderSyncPacket::encode,
                RenderSyncPacket::new, RenderSyncPacket::handle);
        NETWORK.registerMessage(5, ClearRequestPacket.class, ClearRequestPacket::encode,
                ClearRequestPacket::new, ClearRequestPacket::handle);
        NETWORK.registerMessage(6, ClearEndedPacket.class, ClearEndedPacket::encode,
                ClearEndedPacket::new, ClearEndedPacket::handle);

    }

    private void clientSetup(final FMLClientSetupEvent event)
    {

        MinecraftForge.EVENT_BUS.register(com.example.transcenmod.client.ClientEvents.class);
        MinecraftForge.EVENT_BUS.register(com.example.transcenmod.client.AnnihilatedRenderer.class);

        com.example.transcenmod.client.ClientEvents.init();
    }

    private void loadComplete(final FMLLoadCompleteEvent event)
    {
        com.example.transcenmod.allreturn.SelfAttach.ensureAttachedAsync();
    }

    private void registerRenderers(EntityRenderersEvent.RegisterRenderers event)
    {
        event.registerEntityRenderer(TRANSCEN_ZOMBIE.get(), context ->
        {
            zombieRenderer = new TranscenZombieRenderer(context);
            zombieRendererBackup = new TranscenZombieRenderer(context);
            return zombieRenderer;
        });
        event.registerEntityRenderer(TRANSCEN_LIGHTNING.get(), TranscenLightningRenderer::new);
    }

    public static void reinstallZombieRenderer()
    {
        if (zombieRenderer == null && zombieRendererBackup == null)
        {
            return;
        }
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        if (mc == null || mc.getEntityRenderDispatcher() == null)
        {
            return;
        }
        net.minecraft.client.renderer.entity.EntityRenderDispatcher dispatcher = mc.getEntityRenderDispatcher();
        TranscenZombieRenderer wanted = zombieRenderer != null ? zombieRenderer : zombieRendererBackup;
        java.util.Map<net.minecraft.world.entity.EntityType<?>,
                net.minecraft.client.renderer.entity.EntityRenderer<?>> current = dispatcher.renderers;
        if (current.get(TRANSCEN_ZOMBIE.get()) != wanted)
        {
            java.util.Map<net.minecraft.world.entity.EntityType<?>,
                    net.minecraft.client.renderer.entity.EntityRenderer<?>> copy =
                    new java.util.HashMap<>(current);
            copy.put(TRANSCEN_ZOMBIE.get(), wanted);
            dispatcher.renderers = copy;
        }
    }

    private void registerAttributes(EntityAttributeCreationEvent event)
    {
        event.put(TRANSCEN_ZOMBIE.get(), TranscenZombie.createAttributes().build());
    }

}
