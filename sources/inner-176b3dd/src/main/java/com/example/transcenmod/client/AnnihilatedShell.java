package com.example.transcenmod.client;

import java.util.UUID;

public final class AnnihilatedShell
{

    private AnnihilatedShell() {}

    public static boolean isAnnihilated(UUID id)
    {
        return AnnihilationClientState.isAnnihilated(id);
    }
}
