package dev.testkit.gametest;

import dev.testkit.compat.McKeys;
import dev.testkit.harness.ClickEater;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionResult;

import java.util.List;

import static dev.testkit.gametest.SimBossTests.expect;
import static dev.testkit.gametest.SimBossTests.println;
import static dev.testkit.gametest.SimBossTests.start;
import static dev.testkit.gametest.SimBossTests.until;

/**
 * {@code 1231-boss-simterm-eaten} (player report): his sim terminals opened only by their lower stand. Something in the
 * client cancels every click on the upper stand, once in the connection and once in a Fabric listener that answers first;
 * the terminal must open anyway, and the bug report must name the class that did it.
 */
final class SimBossTermEaten1231 {
    static final String NAME = "1231-boss-simterm-eaten";
    /** The report's own spot and look at S2 T5. */
    private static final double[] T5 = {40.95, 124.0, 125.09, 163.3, 35};

    private static volatile boolean refuse;
    private static volatile int refused;

    private SimBossTermEaten1231() {
    }

    static void run(ClientGameTestContext ctx, List<String> f) {
        Identifier early = Identifier.fromNamespaceAndPath("testkit", "early");
        ctx.runOnClient(mc -> {
            UseEntityCallback.EVENT.addPhaseOrdering(early, Event.DEFAULT_PHASE);
            UseEntityCallback.EVENT.register(early, (player, level, hand, entity, hit) -> {
                if (!refuse || !level.isClientSide()) {
                    return InteractionResult.PASS;
                }
                refused++;
                return InteractionResult.FAIL;
            });
        });
        String was = ctx.computeOnClient(mc -> String.valueOf(pref()));
        try {
            SimLeapSpots1117.pick(ctx, "BERSERKER");
            SimBossTermAll1231.set(ctx, true, 4);
            start(ctx, "S2", true);
            ctx.waitTicks(20);

            click(ctx, f, "nothing in the way", 1);
            expect(f, "an ordinary click is reported lost", events(ctx).contains("NOT SENT") || events(ctx).contains("made NO"), false);

            ClickEater.on = true;
            click(ctx, f, "canceled in the connection, right", 1);
            click(ctx, f, "canceled in the connection, left", 0);
            ClickEater.on = false;
            expect(f, "the connection really canceled both", ClickEater.eaten >= 2, true);
            String log = line(ctx, "NOT SENT");
            println(NAME, "log: " + log);
            expect(f, "report names the stand", log.contains("Inactive Terminal"), true);
            expect(f, "report names who read the packet last", log.contains("last read by dev.testkit.harness.ClickEater"), true);
            expect(f, "report names the mixin that can cancel there", log.contains("dev.testkit.mixin.MixinClickEater"), true);

            refuse = true;
            click(ctx, f, "refused by a listener", 1);
            refuse = false;
            expect(f, "the listener really refused", refused >= 1, true);
            String none = line(ctx, "made NO attack/interact");
            println(NAME, "log: " + none);
            expect(f, "report says no packet was made and names the listener", none.contains(SimBossTermEaten1231.class.getName()), true);
        } finally {
            ClickEater.on = false;
            refuse = false;
            SimBossTermAll1231.set(ctx, false, 0);
            SimLeapSpots1117.pick(ctx, was);
        }
    }

    private static void click(ClientGameTestContext ctx, List<String> f, String what, int button) {
        SimBossTests.tp(ctx, T5[0], T5[1], T5[2], (float) T5[3], (float) T5[4]);
        ctx.waitTicks(8);
        ctx.getInput().pressMouse(McKeys.mouse(button));
        expect(f, what + ": terminal opened", until(ctx, what, mc -> mc.player.containerMenu != mc.player.inventoryMenu, 20), true);
        ctx.waitTicks(3);
        ctx.runOnClient(mc -> {
            if (mc.player.containerMenu != mc.player.inventoryMenu) {
                mc.player.closeContainer();
            }
        });
        ctx.waitTicks(8);
    }

    private static String line(ClientGameTestContext ctx, String text) {
        return events(ctx).lines().filter(l -> l.contains(text)).reduce((a, b) -> b).orElse("");
    }

    private static String events(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> (String) ModUnderTest.staticCall("com.killer560.hub.util.EventRing", "render",
                new Class<?>[]{int.class, java.util.function.UnaryOperator.class},
                new Object[]{4_000_000, java.util.function.UnaryOperator.identity()}));
    }

    private static Object pref() {
        try {
            Object p = SimBossTests.call("com.killer560.hub.roomsim.SimMenuPrefs", "cached");
            return p.getClass().getField("simClass").get(p);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }
}
