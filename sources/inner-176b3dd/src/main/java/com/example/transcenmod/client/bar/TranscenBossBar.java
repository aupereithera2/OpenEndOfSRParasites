package com.example.transcenmod.client.bar;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;

public class TranscenBossBar
{

    private static final ResourceLocation BARS =
            new ResourceLocation("transcenmod:textures/gui/boss_bars.png");

    private static final int BAR_WIDTH = 182;
    private static final int BAR_HEIGHT = 5;
    private static final int V_BACKGROUND = 0;
    private static final int V_BAR = 5;

    private static final int COLORS[] =
    {
            0xFF0000,
            0xFFFF00,
            0x0000FF,
            0xFFFFFF,
            0x800080,
            0x00FF00,
            0x00FFFF,
    };
    private static final int COLOR_INTERVAL = 15;

    private static final int TITLE_WHITE_TICKS = 4;
    private static final int TITLE_COLOR_TICKS = 2;

    private static final int TITLE_POP_COLORS[] =
    {
            0xFF0000,
            0x0000FF,
            0xFFFF00,
            0x00FFFF,
            0x800080,
            0x00FF00,
    };

    private static final RandomSource random = RandomSource.create();

    private static int titleColor = 0xFFFFFF;
    private static int titleTicksLeft = TITLE_WHITE_TICKS;
    private static boolean titleShowingWhite = true;

    private static float displayed = 1.0F;
    private static float target = 1.0F;
    private static boolean visible;
    private static int colorTicks;

    public static void setProgress(float progress)
    {
        target = Mth.clamp(progress, 0.0F, 1.0F);
    }

    public static void setVisible(boolean visible)
    {
        visible = visible;
        if (!visible)
        {
            displayed = target;
            colorTicks = 0;
        }
    }

    public static boolean isVisible()
    {
        return visible;
    }

    public static void tick()
    {
        float delta = target - displayed;
        if (Math.abs(delta) < 0.005F)
        {
            displayed = target;
        }
        else
        {
            displayed += delta * 0.1F;
        }
        colorTicks++;
        advanceTitleColor();
    }

    private static void advanceTitleColor()
    {
        if (--titleTicksLeft > 0)
        {
            return;
        }
        if (titleShowingWhite)
        {
            titleColor = TITLE_POP_COLORS[random.nextInt(TITLE_POP_COLORS.length)];
            titleTicksLeft = TITLE_COLOR_TICKS;
            titleShowingWhite = false;
        }
        else
        {
            titleColor = 0xFFFFFF;
            titleTicksLeft = TITLE_WHITE_TICKS;
            titleShowingWhite = true;
        }
    }

    public static void render(GuiGraphics gui, Component title, int screenWidth, int y)
    {
        if (!visible && !com.example.transcenmod.allreturn.AllReturn.isActive())
        {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        int x = screenWidth / 2 - BAR_WIDTH / 2;

        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
        blit(gui, x, y, V_BACKGROUND);

        applyCycleColor();
        int filled = (int) (displayed * BAR_WIDTH);
        if (filled > 0)
        {
            gui.blit(BARS, x, y, 0, V_BAR, filled, BAR_HEIGHT);
            gui.blit(BARS, x + filled, y, BAR_WIDTH - filled, V_BAR,
                    BAR_WIDTH - filled, BAR_HEIGHT);
        }

        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
        gui.drawCenteredString(mc.font, flashingTitle(title), screenWidth / 2, y - 9,
                currentTitleColor());
    }

    private static void blit(GuiGraphics gui, int x, int y, int v)
    {
        gui.blit(BARS, x, y, 0, v, BAR_WIDTH, BAR_HEIGHT);
    }

    private static void applyCycleColor()
    {
        int rgb = COLORS[(colorTicks / COLOR_INTERVAL) % COLORS.length];
        RenderSystem.setShaderColor(
                ((rgb >> 16) & 0xFF) / 255.0F,
                ((rgb >> 8) & 0xFF) / 255.0F,
                (rgb & 0xFF) / 255.0F,
                1.0F);
    }

    private static int currentTitleColor()
    {
        return titleColor;
    }

    private static MutableComponent flashingTitle(Component title)
    {
        return title.copy().withStyle(Style.EMPTY.withColor(currentTitleColor()));
    }
}
