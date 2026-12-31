package dev.testkit.gametest;

import dev.testkit.compat.McCompat;
import dev.testkit.compat.McKeys;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.EntityHitResult;

import java.util.List;
import java.util.Locale;

import static dev.testkit.gametest.SimBossTests.call;
import static dev.testkit.gametest.SimBossTests.expect;
import static dev.testkit.gametest.SimBossTests.println;
import static dev.testkit.gametest.SimBossTests.start;
import static dev.testkit.gametest.SimBossTests.until;

/**
 * {@code 1230-boss-simterm-dead} (player report): a fight that began before the client's first tick of its new world was
 * forgotten as "world changed", leaving every terminal dead. Then real right and left clicks on S2 T5 and T3 from the
 * spots and looks in that report, each of which the server must answer.
 */
final class SimBossTermDead1230 {
    static final String NAME = "1230-boss-simterm-dead";
    private static final String PREFS = "com.killer560.hub.roomsim.SimMenuPrefs";
    private static final String SIM = "com.killer560.hub.bosssim.BossSim";
    private static final String FIGHT = "com.killer560.hub.bosssim.BossFight";

    /** label, x, y, z, yaw, pitch. */
    private static final Object[][] SPOTS = {
            {"T5", 40.95, 124.0, 125.09, 163.3f, 35f},
            {"T5", 40.95, 124.0, 125.09, 164.0f, 60f},
            {"T3", 46.90, 108.5, 123.94, 200.0f, 18f},
            {"T3", 46.90, 108.5, 123.94, 204.0f, 40f},
            {"T3", 48.83, 109.0, 123.21, 117.9f, 36f},
            {"T3", 47.93, 109.0, 123.57, 158.5f, 40f}};

    private SimBossTermDead1230() {
    }

    static void run(ClientGameTestContext ctx, List<String> f) {
        String was = ctx.computeOnClient(mc -> String.valueOf(pref("simClass")));
        try {
            SimLeapSpots1117.pick(ctx, "BERSERKER");
            set(ctx, true, 4);
            expect(f, "starts with no world open", ctx.computeOnClient(mc -> mc.level == null), true);
            start(ctx, "S2", true);
            // The report's order: the server began the fight before this client's first tick of the new world.
            ctx.runOnClient(mc -> forgetLevel());
            ctx.waitTicks(5);
            expect(f, "fight still running after the client first sees the world", ctx.computeOnClient(mc -> call(FIGHT, "running")), true);
            expect(f, "boss phase still on", ctx.computeOnClient(mc -> call("com.killer560.hub.secrets.DungeonState", "isSimBoss")), true);
            click(ctx, f, "first fight", SPOTS[4], 1);
            // The report kept clicking the dead terminals for 26 s before starting S2 again in the same world.
            ctx.waitTicks(500);
            ModUnderTest.staticCall("com.killer560.hub.roomsim.SimItems", "give",
                    new Class<?>[]{Minecraft.class, String.class}, new Object[]{mcNow(ctx), "DUNGEONBREAKER"});

            start(ctx, "S2", true);
            ctx.waitTicks(20);
            for (Object[] spot : SPOTS) {
                click(ctx, f, "second fight", spot, 1);
                click(ctx, f, "second fight", spot, 0);
            }
            for (Object[] spot : SPOTS) {
                held(ctx, f, spot);
            }
            eventLog(ctx, f);
        } finally {
            set(ctx, false, 0);
            SimLeapSpots1117.pick(ctx, was);
        }
    }

    /** A report's event log names what each click was aimed at, and says when one never left the client. */
    private static void eventLog(ClientGameTestContext ctx, List<String> f) {
        String before = events(ctx);
        expect(f, "event log names the terminal stand a click was aimed at",
                before.contains(" on entity ") && before.contains("armor_stand \"Inactive Terminal\""), true);
        expect(f, "an ordinary click is logged as not sent", before.contains("NOT SENT"), false);
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.bugreport.EventLog", "onSend",
                new Class<?>[]{net.minecraft.network.protocol.Packet.class},
                new Object[]{new net.minecraft.network.protocol.game.ServerboundAttackPacket(999_999)}));
        ctx.waitTicks(5);
        expect(f, "a click that never reaches the connection is logged as not sent",
                events(ctx).contains("NOT SENT (held or canceled inside the client) by player/other on entity 999999"), true);
    }

    private static String events(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> (String) ModUnderTest.staticCall("com.killer560.hub.util.EventRing", "render",
                new Class<?>[]{int.class, java.util.function.UnaryOperator.class},
                new Object[]{4_000_000, java.util.function.UnaryOperator.identity()}));
    }

    private static void click(ClientGameTestContext ctx, List<String> f, String when, Object[] s, int button) {
        String label = (String) s[0];
        SimBossTests.tp(ctx, (double) s[1], (double) s[2], (double) s[3], (float) s[4], (float) s[5]);
        holdBreaker(ctx);
        ctx.waitTicks(8);
        String what = when + " " + label + (button == 1 ? " right" : " left") + " pitch " + s[5] + " from " + s[1] + "," + s[3];
        String seen = ctx.computeOnClient(SimBossTermDead1230::target);
        long mark = LogTap.mark();
        ctx.getInput().pressMouse(McKeys.mouse(button));
        boolean answered = until(ctx, what, mc -> logged(mark, "S2 " + label + " clicked"), 20);
        println(NAME, what + ": " + (answered ? "answered" : "IGNORED") + " | " + seen);
        if (!answered) {
            f.add(what + " ignored, " + seen);
        }
        ctx.waitTicks(3);
        ctx.runOnClient(mc -> {
            if (mc.player.containerMenu != mc.player.inventoryMenu) {
                mc.player.closeContainer();
            }
        });
        ctx.waitTicks(5);
    }

    private static Minecraft mcNow(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> mc);
    }

    /** Right button held down for two seconds: the server must get at least one click. */
    private static void held(ClientGameTestContext ctx, List<String> f, Object[] s) {
        String label = (String) s[0];
        SimBossTests.tp(ctx, (double) s[1], (double) s[2], (double) s[3], (float) s[4], (float) s[5]);
        holdBreaker(ctx);
        ctx.waitTicks(8);
        long mark = LogTap.mark();
        String seen = ctx.computeOnClient(SimBossTermDead1230::target);
        ctx.getInput().holdMouse(McKeys.mouse(1));
        ctx.waitTicks(40);
        ctx.getInput().releaseMouse(McKeys.mouse(1));
        boolean answered = logged(mark, "S2 " + label + " clicked");
        println(NAME, "held " + label + " pitch " + s[5] + " from " + s[1] + "," + s[3] + ": " + (answered ? "answered" : "IGNORED") + " | " + seen);
        if (!answered) {
            f.add("held " + label + " ignored, " + seen);
        }
        ctx.runOnClient(mc -> {
            if (mc.player.containerMenu != mc.player.inventoryMenu) {
                mc.player.closeContainer();
            }
        });
        ctx.waitTicks(5);
    }

    private static void holdBreaker(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> {
            for (int i = 0; i < 9; i++) {
                if (mc.player.getInventory().getItem(i).getHoverName().getString().contains("Dungeon Breaker")) {
                    mc.player.getInventory().setSelectedSlot(i);
                    return;
                }
            }
        });
    }

    private static boolean logged(long mark, String text) {
        for (String l : LogTap.since(mark)) {
            if (l.contains(text)) {
                return true;
            }
        }
        return false;
    }

    /** What the crosshair holds, and whether the server has that id. */
    private static String target(Minecraft mc) {
        String at = String.format(Locale.ROOT, "at %.2f %.2f %.2f held %s", mc.player.getX(), mc.player.getY(), mc.player.getZ(),
                mc.player.getMainHandItem().getHoverName().getString());
        if (!(mc.hitResult instanceof EntityHitResult hit)) {
            return at + " target " + (mc.hitResult == null ? "none" : mc.hitResult.getType());
        }
        Entity e = hit.getEntity();
        Entity server = mc.getSingleplayerServer().overworld().getEntity(e.getId());
        return at + " target " + e.getType() + " #" + e.getId() + " " + e.position() + " name "
                + (e.getCustomName() == null ? "-" : e.getCustomName().getString()) + " server has "
                + (server == null ? "NOTHING" : server.getType() + " at " + server.position());
    }

    private static void forgetLevel() {
        try {
            var field = Class.forName(SIM).getDeclaredField("lastLevel");
            field.setAccessible(true);
            field.set(null, null);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static Object pref(String field) {
        try {
            Object p = call(PREFS, "cached");
            return p.getClass().getField(field).get(p);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("no SimMenuPrefs." + field + " in this jar", e);
        }
    }

    private static void set(ClientGameTestContext ctx, boolean only, int mates) {
        ctx.runOnClient(mc -> {
            try {
                Object p = ModUnderTest.staticCall(PREFS, "load");
                p.getClass().getField("myClassTerms").setBoolean(p, only);
                p.getClass().getField("teammates").setInt(p, mates);
                ModUnderTest.call(p, "save", new Class<?>[]{}, new Object[]{});
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
    }
}
