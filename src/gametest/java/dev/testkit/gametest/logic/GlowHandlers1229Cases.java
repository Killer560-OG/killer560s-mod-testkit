package dev.testkit.gametest.logic;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;

import java.util.Arrays;
import java.util.List;

/**
 * 1229-logic-glow-handlers (mod oldfix-a-1229-perf): the glow highlights share one handler on the two vanilla methods
 * asked per entity per frame, next to Model Highlight's own, instead of one pair of handlers per feature.
 */
final class GlowHandlers1229Cases {
    private GlowHandlers1229Cases() {
    }

    static void run(LogicCase c) {
        for (Class<?> owner : List.of(Entity.class, Minecraft.class)) {
            List<String> ours = Arrays.stream(owner.getDeclaredMethods()).map(java.lang.reflect.Method::getName)
                    .filter(n -> n.contains("killer560smod$"))
                    .map(n -> n.substring(n.indexOf("killer560smod$") + 14))
                    .filter(n -> n.toLowerCase(java.util.Locale.ROOT).contains("glow") || n.endsWith("WitherColor"))
                    .sorted().toList();
            c.check("the glow hooks are in " + owner.getSimpleName(), !ours.isEmpty(), ours.toString());
            c.check("at most two glow handlers run in " + owner.getSimpleName(), ours.size() <= 2, ours.toString());
        }
    }
}
