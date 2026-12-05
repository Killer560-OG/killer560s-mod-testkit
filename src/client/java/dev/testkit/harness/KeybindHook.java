package dev.testkit.harness;

import net.minecraft.client.Minecraft;

import java.util.function.Consumer;

/** Runs a case's own click at the head of {@code Minecraft.handleKeybinds}, where vanilla sends his. Inert while null. */
public final class KeybindHook {

    public static volatile Consumer<Minecraft> at;

    private KeybindHook() {
    }

    public static void run(Minecraft mc) {
        Consumer<Minecraft> c = at;
        if (c != null) c.accept(mc);
    }
}
