package com.example.transcenmod.item;

import com.example.transcenmod.TranscenMod;
import com.example.transcenmod.allreturn.AllReturn;
import com.example.transcenmod.entity.TranscenZombie;
import com.example.transcenmod.event.TranscenEvents;
import com.example.transcenmod.network.ActivateRenderPacket;
import com.example.transcenmod.util.CustomAddEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraftforge.common.ForgeSpawnEggItem;
import net.minecraftforge.network.PacketDistributor;

public class SpawnTranscenZombieItem extends ForgeSpawnEggItem
{

    public SpawnTranscenZombieItem(Properties properties, int primaryColor, int secondaryColor)
    {
        super(TranscenMod.TRANSCEN_ZOMBIE, primaryColor, secondaryColor, properties);
    }

    private static boolean spawnDirect(ServerLevel level, ServerPlayer player, ItemStack stack, double x, double y, double z)
    {
        TranscenMod.defenceEnabled = true;
        AllReturn.set(true);

        TranscenZombie zombie = new TranscenZombie(TranscenMod.TRANSCEN_ZOMBIE.get(), level);
        ((net.minecraft.world.entity.Entity) zombie).moveTo(x, y, z, 0.0F, 0.0F);
        zombie.activateDefenses(true);

        if (!CustomAddEntity.add(level, zombie))
        {
            return false;
        }

        zombie.activateDefenses(true);
        TranscenEvents.onEntityJoining(zombie, false);

        if (player != null)
        {
            if (!player.getAbilities().instabuild)
            {
                stack.shrink(1);
            }
            player.sendSystemMessage(Component.literal("\u00a7aDefence enabled"));
            TranscenMod.NETWORK.send(
                    PacketDistributor.PLAYER.with(() -> player),
                    new ActivateRenderPacket());
        }
        return true;
    }

    @Override
    public InteractionResult useOn(UseOnContext context)
    {
        if (!(context.getPlayer() instanceof ServerPlayer))
        {

            return InteractionResult.SUCCESS;
        }
        ServerPlayer player = (ServerPlayer) context.getPlayer();
        ServerLevel level = (ServerLevel) context.getLevel();
        BlockPos place = context.getClickedPos().relative(context.getClickedFace());
        return spawnDirect(level, player, context.getItemInHand(),
                place.getX() + 0.5D, place.getY(), place.getZ() + 0.5D)
                ? InteractionResult.SUCCESS
                : InteractionResult.FAIL;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand)
    {
        ItemStack stack = player.getItemInHand(hand);
        BlockHitResult hit = getPlayerPOVHitResult(level, player, ClipContext.Fluid.SOURCE_ONLY);
        if (hit.getType() != HitResult.Type.BLOCK)
        {
            return InteractionResultHolder.pass(stack);
        }
        if (!(level instanceof ServerLevel) || !(player instanceof ServerPlayer))
        {
            return InteractionResultHolder.success(stack);
        }
        BlockPos pos = hit.getBlockPos();
        if (spawnDirect((ServerLevel) level, (ServerPlayer) player, stack,
                pos.getX() + 0.5D, pos.getY() + 1.0D, pos.getZ() + 0.5D))
        {
            return InteractionResultHolder.consume(stack);
        }
        return InteractionResultHolder.fail(stack);
    }
}
