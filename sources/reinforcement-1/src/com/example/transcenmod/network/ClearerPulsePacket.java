package com.example.transcenmod.network;

import com.example.transcenmod.item.TranscenItemEffects;
import java.util.function.Supplier;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

public class ClearerPulsePacket {
    public ClearerPulsePacket() {
    }

    public ClearerPulsePacket(FriendlyByteBuf buf) {
    }

    public void encode(FriendlyByteBuf buf) {
    }

    public void handle(Supplier<NetworkEvent.Context> ctxSupplier) {
        NetworkEvent.Context ctx = ctxSupplier.get();
        ctx.enqueueWork(() -> {
            ServerPlayer sender = ctx.getSender();
            if (sender != null) {
                if (TranscenItemEffects.isHoldingClearer(sender)) {
                    TranscenItemEffects.executeClearerPulse(sender);
                }
            } else {
                TranscenItemEffects.executeClientClearerPulse();
            }
        });
        ctx.setPacketHandled(true);
    }
}
