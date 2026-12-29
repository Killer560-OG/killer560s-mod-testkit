package dev.testkit.harness;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;

import java.util.List;
import java.util.Set;
import java.util.function.BiConsumer;

/**
 * What the mod says about his own action, for {@code SameTick}: a feature that sat a tick out because of his click tested
 * something, one that had nothing to do in that tick did not, and the wire looks the same for both. Fed by
 * {@code ProbeActionGate} and {@code ProbeHisUseClicks}; inert while {@link #sink} is null.
 */
public final class HeldProbe {

    /** Takes (what it saw, who asked): "deny " + the gate's reason with the actor, or "attack" / "use" / "key" (drop, offhand) / "hotbar" with the asking feature. */
    public static volatile BiConsumer<String, String> sink;

    /** Askers that hold no act of their own for his click: camera drift, his own dig's look, the item he will hold, the breaker's aim, AP3's walk bend, Lever Aura's choice of look. */
    private static final Set<String> NO_ACT = Set.of("CameraDrift.lookTaken", "HandDigAim.beforeDig", "ThornTriggerbot.heldThisTick",
            "BreakerAim.handsBusy", "Ap3Executor.beforeInputInstall", "Ap3Executor.steerOutDigBend", "LeverAuraFeature.click");

    private HeldProbe() {
    }

    public static void denied(Object actor, String reason) {
        BiConsumer<String, String> s = sink;
        if (s != null) s.accept("deny " + reason, String.valueOf(actor));
    }

    /** The mod asked whether a press of {@code key} is waiting, and one was. */
    public static void queued(KeyMapping key) {
        BiConsumer<String, String> s = sink;
        if (s == null) return;
        // The first two frames of the mod past the question itself: the asker, and who turned through TurnFirst.
        List<String> who = StackWalker.getInstance().walk(f -> f
                .filter(e -> e.getClassName().startsWith("com.killer560.") && !e.getClassName().endsWith(".ActionGate")
                        && !e.getMethodName().equals("hisUseClicksQueued"))
                .limit(2).map(e -> e.getClassName().substring(e.getClassName().lastIndexOf('.') + 1) + "." + e.getMethodName()).toList());
        if (who.isEmpty() || NO_ACT.contains(who.get(0))) return;
        var o = Minecraft.getInstance().options;
        s.accept(key == o.keyAttack ? "attack" : key == o.keyUse ? "use"
                        : key == o.keyDrop || key == o.keySwapOffhand ? "key" : "hotbar",
                who.get(0).startsWith("TurnFirst.") ? String.join(" < ", who) : who.get(0));
    }
}
