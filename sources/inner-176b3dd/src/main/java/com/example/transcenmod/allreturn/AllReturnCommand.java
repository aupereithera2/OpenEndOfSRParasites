package com.example.transcenmod.allreturn;

import com.example.transcenmod.TranscenMod;
import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;

public final class AllReturnCommand
{

    private AllReturnCommand() {}

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher)
    {

        if (true)
        {
            return;
        }
        if (dispatcher.getRoot().getChild("allreturn") != null)
        {
            return;
        }
        dispatcher.register(
                Commands.literal("allreturn")
                        .requires(source -> source.hasPermission(2))
                        .executes(context -> report(context.getSource()))
                        .then(Commands.literal("on")
                                .executes(context -> set(context.getSource(), true)))
                        .then(Commands.literal("off")
                                .executes(context -> set(context.getSource(), false))));
    }

    private static int set(CommandSourceStack source, boolean active)
    {
        if (active && !SelfAttach.injectionLive())
        {

            SelfAttach.ensureAttached();
        }

        AllReturn.set(active);
        if (active && !SelfAttach.injectionLive())
        {

            source.sendFailure(Component.literal(
                    "[allreturn] switch on, but injection is not live, so the bytecode guard path is "
                            + "inert. outcome: " + SelfAttach.outcome()));
        }
        TranscenMod.LOGGER.info("[allreturn] switch {} by command, injection={}", active ? "on" : "off",
                SelfAttach.injectionLive() ? "live" : "not live (" + SelfAttach.outcome() + ")");
        return 1;
    }

    private static int report(CommandSourceStack source)
    {
        source.sendSuccess(() -> Component.literal(
                "[allreturn] switch=" + (AllReturn.isActive() ? "on" : "off")
                        + " injection=" + (SelfAttach.injectionLive()
                                ? "live" : "not live (" + SelfAttach.outcome() + ")")
                        + " - use /allreturn on or /allreturn off"), false);
        return 1;
    }
}
