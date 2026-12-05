package com.example.transcenmod.early;

import java.util.Collections;
import java.util.List;
import java.util.Set;

import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

public final class EarlyPlugin implements IMixinConfigPlugin
{

    private static volatile boolean ran;

    @Override
    public void onLoad(String mixinPackage)
    {
        if (ran)
        {
            return;
        }
        ran = true;
        try
        {
            Class<?> bridge = Class.forName("com.example.transcenmod.nativebridge.NativeAccess");
            System.err.println("[transcen-early] bridge loader=" + bridge.getClassLoader());
            bridge.getMethod("init").invoke(null);
        }
        catch (Throwable failure)
        {

            try
            {
                System.err.println("[transcen-early] native init failed: " + failure);
            }
            catch (Throwable ignored)
            {
            }
        }
    }

    @Override
    public String getRefMapperConfig()
    {
        return null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName)
    {
        return true;
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets)
    {
    }

    @Override
    public List<String> getMixins()
    {
        return Collections.emptyList();
    }

    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName,
            IMixinInfo mixinInfo)
    {
    }

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName,
            IMixinInfo mixinInfo)
    {
    }
}
