package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.BossHealthOverlay;
import net.minecraft.client.gui.components.LerpingBossEvent;
import net.minecraft.world.entity.boss.wither.WitherBoss;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * {@code 1223-boss-onebar} (deadoverride-1222): a boss in the sim is a vanilla wither, and vanilla gives every wither its own
 * "Wither" bar, which also darkens the sky. In P1, with Maxor's wither in the world, the only bar up is the sim's own.
 */
final class SimBossOneBar1223 {

    static final String NAME = "1223-boss-onebar";

    private SimBossOneBar1223() {
    }

    static void run(ClientGameTestContext ctx, List<String> f) {
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.bosssim.BossStartScreen", "setSpawnWithers",
                new Class<?>[]{boolean.class}, new Object[]{true}));
        SimBossTests.start(ctx, "P1", true);
        boolean up = SimBossTests.until(ctx, "Maxor's wither and his bar on the client",
                mc -> withers(mc) > 0 && bars(mc).stream().anyMatch(b -> b.contains("Maxor")), 300);
        ctx.waitTicks(20);
        int withers = ctx.computeOnClient(SimBossOneBar1223::withers);
        List<String> bars = ctx.computeOnClient(SimBossOneBar1223::bars);
        boolean dark = ctx.computeOnClient(mc -> overlay(mc).shouldDarkenScreen());
        SimBossTests.println(NAME, "withers " + withers + ", bars " + bars + ", sky darkened " + dark);
        if (!up || withers == 0) {
            f.add("nothing to judge: withers " + withers + ", bars " + bars);
            return;
        }
        if (bars.size() != 1) {
            f.add("the boss bars up are " + bars + ", not Maxor's alone");
        }
        if (dark) {
            f.add("a bar darkens the sky");
        }
    }

    private static int withers(Minecraft mc) {
        int n = 0;
        for (var e : mc.level.entitiesForRendering()) {
            if (e instanceof WitherBoss) {
                n++;
            }
        }
        return n;
    }

    private static BossHealthOverlay overlay(Minecraft mc) {
        return (BossHealthOverlay) ModUnderTest.staticCall("com.killer560.hub.compat.McCompat", "bossOverlay",
                new Class<?>[]{Minecraft.class}, new Object[]{mc});
    }

    private static List<String> bars(Minecraft mc) {
        List<String> out = new ArrayList<>();
        Map<?, ?> events = (Map<?, ?>) ModUnderTest.call(overlay(mc), "killer560smod$getEvents", new Class<?>[]{}, new Object[]{});
        for (Object e : events.values()) {
            out.add(((LerpingBossEvent) e).getName().getString());
        }
        return out;
    }
}
