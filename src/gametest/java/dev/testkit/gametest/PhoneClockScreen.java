package dev.testkit.gametest;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Draws the clock (ms, 24 bits) as black and white squares along the top, for measuring how old a picture is when it is shown. */
public final class PhoneClockScreen extends Screen {

    public PhoneClockScreen() {
        super(Component.literal("clock"));
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partial) {
        long now = System.currentTimeMillis() & 0xFFFFFF;
        for (int b = 0; b < 24; b++) {
            g.fill(b * width / 40, 0, (b + 1) * width / 40, width / 30, (now >> b & 1) != 0 ? 0xFFFFFFFF : 0xFF000000);
        }
    }

    @Override
    public boolean isPauseScreen() { return false; }
}
