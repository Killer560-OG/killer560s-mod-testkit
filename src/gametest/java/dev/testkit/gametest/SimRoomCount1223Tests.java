package dev.testkit.gametest;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.Report;
import dev.testkit.harness.SuiteVerdict;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 1223-sim-roomcount (Logs, 4 secrets): the map's count of a room against the action bar's, which is right but late. The sim
 * sends "x/4 Secrets" every ten ticks, so a line can be one that has not heard of the secret he just took.
 * <ul>
 * <li>A secret the server counts eight ticks later never drops out of the count in between.
 * <li>One the server never counts is taken back by the bar, but not by the first late line.
 * <li>The count goes up when Hypixel's does: not for a Redstone Key's pickup, for a bat as it dies and not as it spawns, for a
 * trapped chest on its click and not again at the mimic's death.
 * </ul>
 * <ul>
 * <li>1225-sim-seccount-batbar: the bar can hold a bat just before its death is heard (15 to 49 ms, his Mossy and Wizard of
 * 12-25, left at a false 4/4): counted once. In the other order it still counts as it dies, and a click right behind a bar
 * line that rose for a teammate still counts.
 * <li>1225-sim-seccount-takeback: a refused click is taken back, never below the bar's own number (his Painting read 0/2), and
 * one the tab list holds stays, though its block was too far away for its change to be heard (his Atlas, 6/6 back to 5/6).
 * <li>1225-sim-seccount-label: the map's label waits for Hypixel's own line; what the automation counts does not.
 * </ul>
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimRoomCount1223Tests implements FabricClientGameTest {

    private static final String NAME = "1223-sim-roomcount";
    private static final String BATBAR = "1225-sim-seccount-batbar";
    private static final String TAKEBACK = "1225-sim-seccount-takeback";
    private static final String LABEL = "1225-sim-seccount-label";
    private static final String ROOM = "Logs";
    private static final int TOTAL = 4;
    private static final String MEMORY = "com.killer560.hub.autoroutes.RouteRunMemory";
    private static final String AWAIT = "com.killer560.hub.autoroutes.AwaitEvents";
    private static final String ROUTES_CONFIG = "com.killer560.hub.autoroutes.AutoRoutesConfig";
    private static final String SIM_SCORE = "com.killer560.hub.roomsim.SimScore";
    private static final String ROOM_LIBRARY = "com.killer560.hub.roomsim.RoomLibrary";

    private interface Body {
        void run(ClientGameTestContext ctx, List<String> failures, StringBuilder did);
    }

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (System.getProperty("testkit.scenario", "").isBlank()) {
            return;
        }
        Map<String, Body> cases = new java.util.LinkedHashMap<>();
        cases.put(NAME, SimRoomCount1223Tests::counts);
        cases.put(BATBAR, SimRoomCount1223Tests::batBar);
        cases.put(TAKEBACK, SimRoomCount1223Tests::takeBack);
        cases.put(LABEL, SimRoomCount1223Tests::label);
        cases.keySet().removeIf(Scenario::skip);
        if (cases.isEmpty()) {
            return;
        }
        ModUnderTest.require("killer560smod");
        if (!Mod.isCheat()) {
            cases.keySet().forEach(name -> Scenario.skipped(name, "Auto Routes is cheat build only"));
            return;
        }
        LogTap.install();
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> ModUnderTest.turnOff("com.killer560.hub.auction.AuctionConfig", "setAhEnabled"));
        if (SimMapTests.copyRoomsForOthers() < 20) {
            cases.keySet().forEach(name -> Scenario.skipped(name, "needs real room captures and room database"));
            return;
        }
        Scenario.ensureRoomDatabase(ctx);
        ctx.runOnClient(mc -> ModUnderTest.staticCall(ROOM_LIBRARY, "forceReload"));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall(ROOM_LIBRARY, "isReady"), 2400);
        List<String> failed = new ArrayList<>();
        cases.forEach((name, body) -> {
            String why = run(ctx, name, body);
            if (why != null) {
                failed.add(why);
            }
        });
        if (!failed.isEmpty()) {
            throw new AssertionError(String.join(" | ", failed));
        }
    }

    /** One case in a room of its own; its failure, or null. */
    private static String run(ClientGameTestContext ctx, String name, Body body) {
        ctx.runOnClient(mc -> {
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.livemap.LiveMapConfig"), "setEnabled", true);
            ModUnderTest.staticCall("com.killer560.hub.roomsim.SimState", "enter", new Class<?>[]{String.class},
                    new Object[]{"gametest"});
        });
        List<String> failures = new ArrayList<>();
        StringBuilder did = new StringBuilder();
        try {
            enter(ctx);
            body.run(ctx, failures, did);
        } catch (Throwable t) {
            t.printStackTrace(System.out);
            failures.add("threw: " + t);
        } finally {
            SimMobFloorTests.leave(ctx);
        }
        boolean pass = failures.isEmpty();
        String detail = (pass ? "" : String.join("; ", failures) + " | ") + did;
        System.out.println("[" + name + "] " + (pass ? "PASS" : "FAIL") + " - " + detail);
        Report.caseStarted(name);
        Report.caseFinished(name, pass ? "PASS" : "FAIL", "n/a (singleplayer)", detail, List.of(), List.of());
        SuiteVerdict.finished(name);
        return pass ? null : name + ": " + detail;
    }

    /** Waits for the room's first bar line and forgets the run; false (a failure noted) when it never came. */
    private static boolean fresh(ClientGameTestContext ctx, List<String> failures) {
        for (int t = 0; t < 400 && count(ctx) != 0; t++) {
            ctx.waitTicks(1);
        }
        if (count(ctx) != 0) {
            failures.add("premise: the client never read \"0/" + TOTAL + " Secrets\" (count " + count(ctx) + ")");
            return false;
        }
        ctx.runOnClient(mc -> ModUnderTest.staticCall(MEMORY, "reset"));
        return true;
    }

    /** The lowest and highest count over the next {@code ticks}. */
    private static int[] range(ClientGameTestContext ctx, int ticks) {
        int[] r = {count(ctx), count(ctx)};
        for (int t = 0; t < ticks; t++) {
            ctx.waitTicks(1);
            int n = count(ctx);
            r[0] = Math.min(r[0], n);
            r[1] = Math.max(r[1], n);
        }
        return r;
    }

    /** Hypixel's own line, as the client reads one. */
    private static void bar(int found) {
        Mod.staticCall("livemap.LiveMapFeature", "onActionBar", "\u00a77" + found + "/" + TOTAL + " Secrets");
    }

    private static void batBar(ClientGameTestContext ctx, List<String> failures, StringBuilder did) {
        if (!fresh(ctx, failures)) {
            return;
        }
        took(ctx, "bat 990010", "bat spawned at the test's spot");
        beforeLine(ctx);
        serverFound(ctx);
        int[] first = ctx.computeOnClient(mc -> {
            bar(1);
            int told = count(mc);
            batDied(mc, 990010);
            return new int[]{told, count(mc)};
        });
        int[] later = range(ctx, 30);
        if (first[0] != 1 || first[1] != 1 || later[0] != 1 || later[1] != 1) {
            failures.add("the bar's line held the bat (count " + first[0] + "), its death then read " + first[1] + " and " + later[0]
                    + " to " + later[1] + " over 30 ticks (want 1 all along)");
        }
        took(ctx, "bat 990011", "bat spawned at the test's spot");
        beforeLine(ctx);
        int died = ctx.computeOnClient(mc -> {
            batDied(mc, 990011);
            return count(mc);
        });
        serverFound(ctx);
        int[] after = range(ctx, 30);
        if (died != 2 || after[0] != 2 || after[1] != 2) {
            failures.add("a bat's death before the bar's line read " + died + " at once and " + after[0] + " to " + after[1]
                    + " over 30 ticks (want 2 all along)");
        }
        BlockPos chest = chest(ctx, 3);
        beforeLine(ctx);
        serverFound(ctx);
        int clicked = ctx.computeOnClient(mc -> {
            bar(3);   // a teammate's
            click(chest);
            return count(mc);
        });
        serverFound(ctx);
        int[] end = range(ctx, 30);
        if (clicked != 4 || end[0] != 4 || end[1] != 4) {
            failures.add("a chest clicked right behind a line that rose for a teammate read " + clicked + " at once and " + end[0]
                    + " to " + end[1] + " over 30 ticks (want 4 all along)");
        }
        did.append("bar then bat: ").append(first[0]).append(" -> ").append(first[1]).append(", bat then bar: ").append(died)
                .append(", a teammate's line then a click: ").append(clicked);
    }

    private static void takeBack(ClientGameTestContext ctx, List<String> failures, StringBuilder did) {
        // Only Auto Routes' tick takes a click back.
        ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(ROUTES_CONFIG), "setEnabled", true));
        try {
            takeBacks(ctx, failures, did);
        } finally {
            ctx.runOnClient(mc -> ModUnderTest.turnOff(ROUTES_CONFIG, "setEnabled"));
        }
    }

    private static void takeBacks(ClientGameTestContext ctx, List<String> failures, StringBuilder did) {
        if (!fresh(ctx, failures)) {
            return;
        }
        beforeLine(ctx);
        took(ctx, "item 990020", "item picked up by you");
        serverFound(ctx);
        ctx.waitTicks(30);

        // ---- refused, by him: the bar takes it back first, the take-back takes no second one ----
        int[] near = clicked(ctx, 3, false, failures);
        if (near[0] != 2 || near[1] != 1 || near[3] != 1 || near[4] != 1) {
            failures.add("a refused chest click by him read " + near[0] + " at once, " + near[1] + " at the lowest and " + near[3]
                    + " at the end, " + near[4] + " taken back (want 2, 1, 1 and 1)");
        }

        // ---- far off, with no bar line to go by (he has left the room): the tab list tells the two apart ----
        ctx.waitFor(mc -> tab() == 1, 100);
        ctx.runOnClient(mc -> Mod.setField("livemap.LiveMapFeature", "barRoomSinceMs", Long.MAX_VALUE / 2));
        try {
            int[] kept = clicked(ctx, 20, true, failures);
            if (kept[0] != 2 || kept[1] != 2 || kept[3] != 2 || kept[4] != 0) {
                failures.add("a chest the server gave him, its change not heard, read " + kept[0] + " at once, " + kept[1]
                        + " at the lowest and " + kept[3] + " at the end, " + kept[4] + " taken back (want 2, 2, 2 and 0; the tab"
                        + " list says " + ctx.computeOnClient(mc -> tab()) + ")");
            }
            // The next one is refused: the same distance, but the tab list never gets to it.
            ctx.runOnClient(mc -> foundByRoom().put(ROOM, 2));
            int[] refused = clicked(ctx, 21, false, failures);
            if (refused[0] != 3 || refused[3] != 2 || refused[4] != 1) {
                failures.add("a refused chest click 21 blocks away read " + refused[0] + " at once and " + refused[3]
                        + " at the end, " + refused[4] + " taken back (want 3, 2 and 1)");
            }
            did.append("refused by him: ").append(near[0]).append(" -> ").append(near[1]).append("..").append(near[3])
                    .append("; taken, unheard: ").append(kept[0]).append(" -> ").append(kept[3]).append("; refused far off: ")
                    .append(refused[0]).append(" -> ").append(refused[3]);
        } finally {
            ctx.runOnClient(mc -> Mod.setField("livemap.LiveMapFeature", "barRoomSinceMs", 0L));
        }
    }

    /** Clicks a chest only the client has, {@code up} blocks over him: {count at once, lowest, highest and last until a bar line
     *  after the click was settled, taken back}. */
    private static int[] clicked(ClientGameTestContext ctx, int up, boolean taken, List<String> failures) {
        BlockPos at = chest(ctx, up);
        beforeLine(ctx);
        int back = ctx.computeOnClient(mc -> (Integer) Mod.staticCall("autoroutes.AwaitEvents", "unconfirmedBack"));
        int now = ctx.computeOnClient(mc -> {
            click(at);
            return count(mc);
        });
        if (taken) {
            serverFound(ctx);
        }
        int[] r = {now, now};
        int settled = 0;
        for (int t = 0; t < 400 && settled < 15; t++) {
            int[] tick = range(ctx, 1);
            r[0] = Math.min(r[0], tick[0]);
            r[1] = Math.max(r[1], tick[1]);
            settled += ctx.computeOnClient(mc -> ((Map<?, ?>) Mod.field(AWAIT, "unconfirmed")).isEmpty()) ? 1 : 0;
        }
        if (settled < 15) {
            failures.add("premise: the click " + up + " blocks away was neither kept nor taken back in 400 ticks");
        }
        int backAfter = ctx.computeOnClient(mc -> (Integer) Mod.staticCall("autoroutes.AwaitEvents", "unconfirmedBack"));
        ctx.runOnClient(mc -> mc.level.setBlock(at, Blocks.AIR.defaultBlockState(), 3));
        return new int[]{now, r[0], r[1], count(ctx), backAfter - back};
    }

    private static void label(ClientGameTestContext ctx, List<String> failures, StringBuilder did) {
        if (!fresh(ctx, failures)) {
            return;
        }
        String before = text(ctx);
        BlockPos first = chest(ctx, 3);
        beforeLine(ctx);
        Object[] sent = ctx.computeOnClient(mc -> {
            click(first);
            return new Object[]{count(mc), text(mc)};
        });
        serverFound(ctx);
        String[] line = ctx.computeOnClient(mc -> {
            bar(1);
            return new String[]{text(mc)};
        });
        if (!before.equals("0/" + TOTAL) || (Integer) sent[0] != 1 || !sent[1].equals("0/" + TOTAL) || !line[0].equals("1/" + TOTAL)) {
            failures.add("the label read " + before + ", " + sent[1] + " with a click just sent (counted " + sent[0]
                    + ") and " + line[0] + " with Hypixel's line (want 0/4, 0/4 with 1 counted, 1/4)");
        }
        // Out of the room no line comes: the label shows the click a moment later.
        ctx.waitTicks(30);
        BlockPos second = chest(ctx, 4);
        ctx.runOnClient(mc -> Mod.setField("livemap.LiveMapFeature", "barRoomSinceMs", Long.MAX_VALUE / 2));
        long at = System.currentTimeMillis();
        long shown = -1;
        try {
            ctx.runOnClient(mc -> click(second));
            serverFound(ctx);
            for (int t = 0; t < 1000 && shown < 0 && System.currentTimeMillis() - at < 5000; t++) {
                if (text(ctx).equals("2/" + TOTAL)) {
                    shown = System.currentTimeMillis() - at;
                } else {
                    ctx.waitTicks(1);
                }
            }
        } finally {
            ctx.runOnClient(mc -> Mod.setField("livemap.LiveMapFeature", "barRoomSinceMs", 0L));
        }
        if (shown < 400 || shown > 1500) {
            failures.add("with no line to go by the label showed the click after " + shown + " ms (want 600 or a little more)");
        }
        did.append("label ").append(before).append(" -> ").append(sent[1]).append(" -> ").append(line[0])
                .append(", without a line after ").append(shown).append(" ms");
    }

    /** The map label's "found/total" for the room. */
    private static String text(Minecraft mc) {
        Object group = Mod.staticCall("livemap.LiveMapFeature", "groupAt", Mod.staticCall("livemap.LiveMapFeature", "currentRoomIndex"));
        return (String) Mod.staticCall("livemap.MapPainter", "secretsText", group);
    }

    private static String text(ClientGameTestContext ctx) {
        return ctx.computeOnClient(SimRoomCount1223Tests::text);
    }

    private static int tab() {
        return (Integer) Mod.staticCall("dungeoninfo.DungeonInfoFeature", "teamSecretsFound");
    }

    /** A chest only the client has, {@code up} blocks over him. */
    private static BlockPos chest(ClientGameTestContext ctx, int up) {
        return ctx.computeOnClient(mc -> {
            BlockPos p = mc.player.blockPosition().above(up);
            mc.level.setBlock(p, Blocks.CHEST.defaultBlockState(), 3);
            return p;
        });
    }

    private static void click(BlockPos at) {
        ModUnderTest.staticCall(AWAIT, "onLocalBlockClick", new Class<?>[]{BlockHitResult.class},
                new Object[]{new BlockHitResult(Vec3.atCenterOf(at), Direction.DOWN, at, false)});
    }

    private static void batDied(Minecraft mc, int id) {
        ModUnderTest.staticCall(MEMORY, "batDied", new Class<?>[]{int.class, Vec3.class}, new Object[]{id, mc.player.position()});
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Integer> foundByRoom() {
        return (Map<String, Integer>) Mod.field("livemap.LiveMapFeature", "foundSecretsByRoom");
    }

    private static void counts(ClientGameTestContext ctx, List<String> failures, StringBuilder did) {
        if (!fresh(ctx, failures)) {
            return;
        }

        // ---- the server counts it eight ticks later, with a line in between that has not heard of it ----
        beforeLine(ctx);
        int late = took(ctx, "item 990001", "item picked up by you");
        int low = late;
        for (int t = 0; t < 40; t++) {
            if (t == 8) {
                serverFound(ctx);
            }
            ctx.waitTicks(1);
            low = Math.min(low, count(ctx));
        }
        if (late != 1 || low != 1 || count(ctx) != 1) {
            failures.add("a secret the bar shows 8 ticks late read " + late + " at once, " + low + " at the lowest, " + count(ctx)
                    + " at the end (want 1 all along)");
        }
        did.append("late bar: ").append(late).append(", lowest ").append(low);

        // ---- the server never counts it: a late line does not take it back, a later one does ----
        beforeLine(ctx);
        long at = System.currentTimeMillis();
        int extra = took(ctx, "item 990002", "item picked up by you");
        long back = -1;
        for (int t = 0; t < 400 && back < 0 && System.currentTimeMillis() - at < 4000; t++) {
            ctx.waitTicks(1);
            if (count(ctx) == 1) {
                back = System.currentTimeMillis() - at;
            }
        }
        if (extra != 2 || back < 550) {
            failures.add("a secret the server never counted read " + extra + " (want 2) and was " + (back < 0 ? "never taken back"
                    : "taken back after " + back + " ms (a line within 600 ms can be a late one)"));
        }
        did.append("; never counted: taken back after ").append(back).append(" ms");

        // ---- what Hypixel counts, and when ----
        String keyWhat = ctx.computeOnClient(mc -> (String) Mod.field(AWAIT, "KEY_PICKUP_WHAT"));
        int key = took(ctx, "keypickup 990003", keyWhat + " at the test's spot");
        int spawned = took(ctx, "bat 990004", "bat spawned at the test's spot");
        int died = ctx.computeOnClient(mc -> {
            ModUnderTest.staticCall(MEMORY, "batDied", new Class<?>[]{int.class, Vec3.class}, new Object[]{990004, mc.player.position()});
            return count(mc);
        });
        serverFound(ctx);
        if (key != 1 || spawned != 1 || died != 2) {
            failures.add("a Redstone Key's pickup read " + key + " (want 1), a bat's spawn " + spawned + " (want 1), its death " + died
                    + " (want 2)");
        }
        ctx.waitTicks(30);
        BlockPos chest = ctx.computeOnClient(mc -> {
            BlockPos p = mc.player.blockPosition().above(3);
            mc.level.setBlock(p, Blocks.TRAPPED_CHEST.defaultBlockState(), 3);
            return p;
        });
        int before = count(ctx);
        int clicked = ctx.computeOnClient(mc -> {
            ModUnderTest.staticCall(AWAIT, "onLocalBlockClick", new Class<?>[]{BlockHitResult.class},
                    new Object[]{new BlockHitResult(Vec3.atCenterOf(chest), Direction.DOWN, chest, false)});
            return count(mc);
        });
        serverFound(ctx);
        int killed = took(ctx, "mimic " + chest.asLong(), "mimic killed at the test's spot");
        ctx.waitTicks(30);
        int end = count(ctx);
        int[] told = ctx.computeOnClient(mc -> (int[]) Mod.staticCall("autosecret.AutoSecretFeature", "hudRoomCount", ROOM));
        ctx.runOnClient(mc -> mc.level.setBlock(chest, Blocks.AIR.defaultBlockState(), 3));
        if (before != 2 || clicked != 3 || killed != 3 || end != 3) {
            failures.add("a trapped chest: " + before + " before (want 2), " + clicked + " on its click (want 3), " + killed
                    + " at the mimic's death (want 3), " + end + " at the end (want 3)");
        }
        if (told == null || told[0] != end || told[1] != TOTAL) {
            failures.add("Auto Secret counts " + (told == null ? "nothing" : told[0] + "/" + told[1]) + ", the map " + end + "/" + TOTAL);
        }
        did.append("; key pickup ").append(key).append(", bat ").append(spawned).append(" -> ").append(died)
                .append(", trapped chest ").append(before).append(" -> ").append(clicked).append(" -> ").append(killed);
    }

    /** Waits until the sim's next action bar line is about five ticks away. */
    private static void beforeLine(ClientGameTestContext ctx) {
        for (int t = 0; t < 40; t++) {
            if (ctx.computeOnClient(mc -> (Integer) Mod.field("roomsim.SimActionBar", "tick")) % 10 == 5) {
                return;
            }
            ctx.waitTicks(1);
        }
        throw new AssertionError("the sim's action bar clock never came round");
    }

    /** Files one secret of his where he stands; the room's count right after it. */
    private static int took(ClientGameTestContext ctx, String key, String what) {
        return ctx.computeOnClient(mc -> {
            ModUnderTest.staticCall(MEMORY, "gotSecret", new Class<?>[]{String.class, Vec3.class, String.class},
                    new Object[]{key, mc.player.position(), what});
            return count(mc);
        });
    }

    private static void serverFound(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_SCORE, "secretFound", new Class<?>[]{BlockPos.class},
                new Object[]{mc.player.blockPosition()}));
    }

    private static int count(ClientGameTestContext ctx) {
        return ctx.computeOnClient(SimRoomCount1223Tests::count);
    }

    /** The map's count of the room, -1 before the first action bar line. */
    private static int count(Minecraft mc) {
        Object n = ((Map<?, ?>) Mod.field("livemap.LiveMapFeature", "foundSecretsByRoom")).get(ROOM);
        return n == null ? -1 : (Integer) n;
    }

    private static void enter(ClientGameTestContext ctx) {
        long before = Scenario.simBuildCount(ctx);
        ctx.runOnClient(mc -> mc.execute(() -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimBuilder", "buildSingleRoom",
                new Class<?>[]{Minecraft.class, String.class}, new Object[]{mc, ROOM})));
        ctx.waitFor(mc -> mc.level != null && mc.player != null, 2400);
        Scenario.awaitSimBuild(ctx, before);
        ctx.waitFor(mc -> McCompat.screen(mc) == null, 1200);
        ctx.waitFor(mc -> mc.player != null && mc.player.onGround()
                && !mc.level.getBlockState(mc.player.blockPosition().below()).isAir(), 1800);
        ctx.waitTicks(60);
    }
}
