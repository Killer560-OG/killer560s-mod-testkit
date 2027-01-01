package dev.testkit.gametest.hx;

import dev.testkit.gametest.ModUnderTest;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * run18-0101 (alpha, 01-01 2:42 AM): with the quiver empty Auto Blaze shot at Higher Blaze for two minutes without one
 * arrow flying, twice, and the Autopilot kept sending him there. The mod's own {@code AutoBlaze.tick} runs with one name
 * stand to shoot and a Terminator that never makes an arrow. After Hypixel's empty-quiver line no use leaves; after a line
 * showing arrows it shoots again; and with no line at all (empty from the start) it gives up after a dozen silent volleys.
 */
final class HxNoArrows0101Cases {

    private static final String BLAZE = "autopuzzles.AutoBlaze";
    private static final String SOLVER = "puzzlesolvers.BlazeSolverFeature";
    private static final String PUZZLES = "autopuzzles.AutoPuzzlesConfig";
    private static final int BOW_SLOT = 6;

    private HxNoArrows0101Cases() {
    }

    static void register(Session s) {
        s.test("0101-hx-noarrows", HxNoArrows0101Cases::noArrows);
    }

    /** Ticks the auto in its room for {@code ticks} ticks. @return the volleys that left the bow */
    private static int drive(Session c, Entity due, int ticks) {
        int shots = 0;
        for (int i = 0; i < ticks; i++) {
            shots += c.onClient(mc -> {
                Mod.setField(SOLVER, "orderedBlazes", new ArrayList<>(List.of(due)));
                Mod.setField(SOLVER, "settled", true);
                Object before = Mod.field(BLAZE, "lastShotTick");
                Mod.setField(BLAZE, "wasInRoom", true);
                ModUnderTest.staticCall("com.killer560.hub." + BLAZE, "tick",
                        new Class<?>[]{Minecraft.class, String.class}, new Object[]{mc, "Higher Blaze"});
                // The mod's own dispatcher ticks the auto with no room at END; seen as "was in the room" it would reset it.
                Mod.setField(BLAZE, "wasInRoom", false);
                return ((Number) Mod.field(BLAZE, "lastShotTick")).longValue() > ((Number) before).longValue() ? 1 : 0;
            });
            c.ctx().waitTicks(1);
        }
        return shots;
    }

    private static boolean planned(Session c, String room) {
        return c.onClient(mc -> (Boolean) Mod.staticCall("autosecret.Autopilot", "autoFor", room));
    }

    private static void noArrows(Session c) throws Exception {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: Auto Blaze is cheat-only");
            return;
        }
        c.server().command("tp @p -419.5 151 -419.5 0 0");
        c.waitUntil("standing on the session platform", mc -> Math.abs(mc.player.getX() + 419.5) < 0.01
                && Math.abs(mc.player.getZ() + 419.5) < 0.01 && mc.player.onGround()
                && (Integer) Mod.staticCall("dungeon.DungeonModel", "currentRoomIndex") < 0, 200);
        double[] at = c.onClient(mc -> new double[]{mc.player.getX(), mc.player.getY(), mc.player.getZ()});
        boolean gate = c.onClient(mc -> {
            boolean g = (Boolean) Mod.staticCall("util.SkyblockGate", "isEnabled");
            Mod.staticCall("util.SkyblockGate", "setEnabled", false);
            return g;
        });
        try (AutoCloseable g = () -> c.onClient(mc -> Mod.staticCall("util.SkyblockGate", "setEnabled", gate));
             AutoCloseable m = Mod.with(PUZZLES, "AutoPuzzlesMasterEnabled", true);
             AutoCloseable a = Mod.with(PUZZLES, "AutoBlazeEnabled", true);
             AutoCloseable beams = Mod.with(PUZZLES, "AutoBeamsEnabled", true);
             AutoCloseable melee = Mod.with(PUZZLES, "AutoBeamsMode", Mod.enumValue(PUZZLES + "$BeamsMode", "SHOOT"));
             AutoCloseable ice = Mod.with(PUZZLES, "AutoIcePathEnabled", true);
             AutoCloseable b = Mod.with(PUZZLES, "AutoBlazeSecretEnabled", false);
             AutoCloseable warps = Mod.with(PUZZLES, "EtherwarpReposition", false);
             AutoCloseable d = Mod.with("puzzlesolvers.BlazeSolverConfig", "Enabled", true)) {
            c.hx().give(BOW_SLOT, "minecraft:paper[custom_data={id:\"TERMINATOR\"},lore=[{text:\"Shortbow: Instantly shoots!\"}]]");
            c.server().command(String.format(Locale.ROOT, "summon armor_stand %.2f %.2f %.2f {Marker:1b,NoGravity:1b,"
                            + "Invisible:1b,Tags:[\"hydra\"],CustomName:\"noarrows\"}", at[0], at[1] + 2.8, at[2] + 14));
            c.waitUntil("the bow", mc -> !mc.player.getInventory().getItem(BOW_SLOT).isEmpty(), 100);
            Entity due = null;
            for (int i = 0; i < 100 && due == null; i++) {
                due = c.onClient(mc -> {
                    for (Entity e : mc.level.entitiesForRendering()) {
                        if (e.getCustomName() != null && e.getCustomName().getString().equals("noarrows")) {
                            return e;
                        }
                    }
                    return null;
                });
                c.ctx().waitTicks(1);
            }
            c.check(due != null, "the name stand never reached the client");
            int first = drive(c, due, 40);
            c.check(first >= 1, "Auto Blaze never shot with arrows: nothing to judge");
            c.check(planned(c, "higher blaze") && planned(c, "creeper beams") && planned(c, "ice path"),
                    "the planner did not offer the puzzle rooms with arrows");

            c.hx().chat("QUIVER! You have run out of Flint Arrows!");
            c.hx().chat("Your quiver is now completely empty!");
            c.ctx().waitTicks(5);
            long since = c.hx().head();
            int empty = drive(c, due, 60);
            int served = c.hx().events(since, "use_item").size();
            c.check(empty == 0 && served == 0, "with the quiver empty " + empty + " volley(s), server use_item " + served);
            c.check(!planned(c, "higher blaze") && !planned(c, "lower blaze") && !planned(c, "creeper beams"),
                    "the planner still offers a room that needs arrows");
            // Auto Ice Path hits its silverfish, and melee Beams hits its lanterns: neither waits for arrows.
            c.check(planned(c, "ice path"), "the planner left Ice Path out, which needs no arrows");
            try (AutoCloseable hits = Mod.with(PUZZLES, "AutoBeamsMode", Mod.enumValue(PUZZLES + "$BeamsMode", "MELEE"))) {
                c.check(planned(c, "creeper beams"), "the planner left melee Beams out");
            }

            c.hx().chat("QUIVER! You only have 50 Flint Arrows left!");
            c.ctx().waitTicks(5);
            c.check(planned(c, "higher blaze"), "a line showing arrows did not bring the room back");
            int back = drive(c, due, 40);
            c.check(back >= 1, "it did not shoot again once there were arrows");

            // No line at all: shot after shot with no arrow is an empty quiver.
            int silent = drive(c, due, 400);
            int after = drive(c, due, 60);
            c.note(first + " volley(s) with arrows, " + back + " after the refill, " + silent + " before giving up silently");
            c.check(after == 0 && silent <= 14, "still shooting without an arrow: " + silent + " volley(s), then " + after);
            c.check(!planned(c, "higher blaze"), "the planner still offers the blaze room after silent volleys");
        } finally {
            c.hx().chat("QUIVER! You only have 50 Flint Arrows left!");
            c.onClient(mc -> {
                Mod.setField(BLAZE, "wasInRoom", true); // the dispatcher's next tick resets the auto
                return null;
            });
            c.server().command("kill @e[tag=hydra]");
        }
    }
}
