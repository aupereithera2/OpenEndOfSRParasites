package com.example.transcenmod.network;

import com.example.transcenmod.client.AnnihilationClientState;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.UUID;
import java.util.function.Supplier;

public class MarkAnnihilatedPacket
{

    private final UUID entityId;

    public MarkAnnihilatedPacket(UUID entityId)
    {
        this.entityId = entityId;
    }

    public MarkAnnihilatedPacket(FriendlyByteBuf buf)
    {
        this.entityId = buf.readUUID();
    }

    public void encode(FriendlyByteBuf buf)
    {
        buf.writeUUID(this.entityId);
    }

    public void handle(Supplier<NetworkEvent.Context> ctx)
    {
        ctx.get().enqueueWork(() -> AnnihilationClientState.markAnnihilated(this.entityId));
        ctx.get().setPacketHandled(true);
    }
}
