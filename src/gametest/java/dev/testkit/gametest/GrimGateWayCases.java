package dev.testkit.gametest;

import com.google.gson.JsonObject;
import dev.testkit.gametest.hx.Session;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;

import static dev.testkit.gametest.GrimAutoRoutesTests.F;

/**
 * 62-argrim-1231-gate-*: a route whose next warp a falling gate (barriers, air 25 ticks later) shuts. {@code round}: a gap
 * leaves a two-warp way round. {@code dig}: a stone wall leaves only a dig beside the gate. {@code secret}: barriers across
 * the whole room, and a later node's chest on this side. {@code rest}: the same, and all that follows the chest behind the
 * gate is on this side. Closed in on this side, so nothing else goes past. Each alone, and with one of his own actions in the ticks the way
 * takes. GrimAC (default and experimental): nothing.
 */
final class GrimGateWayCases {

    private static final String AR = "com.killer560.hub.autoroutes.AutoRoutesConfig";
    private static final String EXECUTOR = "com.killer560.hub.autoroutes.RouteExecutor";
    private static final String CHEAT = "com.killer560.hub.cheatutils.CheatUtilsConfig";
    private static final List<String> KINDS = List.of("round", "dig", "secret", "rest");
    private static final int FALL = 25;

    private GrimGateWayCases() {
    }

    static void add(dev.testkit.gametest.hx.Session s) {
        for (String kind : KINDS) {
            s.test("62-argrim-1231-gate-" + kind, c -> run(c, kind, null));
            for (SameTick.Act a : List.of(SameTick.Act.USE, SameTick.Act.ATTACK, SameTick.Act.SWAP, SameTick.Act.OPEN_CLICK, SameTick.Act.TP)) {
                s.test("62-argrim-1231-gate-" + kind + "-same-" + a.name().toLowerCase(Locale.ROOT).replace("_", ""), c -> run(c, kind, a));
            }
        }
    }

    private static void run(Session c, String kind, SameTick.Act act) {
        ClientGameTestContext ctx = c.ctx();
        GrimAutoRoutesTests.resetRoutes(ctx);
        GrimAutoRoutesTests.arena(ctx, false);
        int which = KINDS.indexOf(kind);
        ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AR), "setStartFromStartNodeOnly", true));
        Map<String, Boolean> aura = new LinkedHashMap<>();
        for (String s : List.of("SecretAuraEnabled", "AuraChests", "AuraNoRotate")) {
            aura.put(s, ctx.computeOnClient(mc -> ModUnderTest.getBoolean(ModUnderTest.config(CHEAT), "is" + s)));
            boolean on = which > 1 && !s.equals("AuraNoRotate"); // a click without the turn flags by itself
            ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(CHEAT), "set" + s, on));
        }
        SameTick st = null;
        try {
            GrimAutoRoutesTests.setBlocks(ctx, box("minecraft:stone"));
            var before = GrimAutoRoutesTests.stats();
            GrimAutoRoutesTests.startSampling(ctx);
            boolean met = act == null;
            String line = "";
            for (int attempt = 1; attempt <= 6 && (attempt == 1 || !met); attempt++) {
                GrimAutoRoutesTests.resetRoutes(ctx);
                GrimAutoRoutesTests.setBlocks(ctx, wall(kind, "minecraft:stone"));
                // Just short of the start node; the gate starts to fall as he walks on, and stands when that node's warp lands.
                GrimAutoRoutesTests.tpRel(ctx, 8.5, 15.1, 0f, 0f);
                GrimAutoRoutesTests.writeRoute(ctx, route(ctx, kind));
                int base = taken(ctx, which);
                long m = LogTap.mark();
                if (act != null) {
                    int[] turn = {0};
                    st = ctx.computeOnClient(mc -> SameTick.start(act, Integer.MAX_VALUE, p -> p instanceof ServerboundUseItemPacket
                                    || p instanceof ServerboundPlayerActionPacket a && a.getAction() == ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK, 0, 4)
                            .forceWhen(() -> takenNow(which) > base && running() && turn[0]++ % (act == SameTick.Act.OPEN_CLICK ? 8 : 2) == 0));
                    st.allow(act == SameTick.Act.USE ? 4 : act == SameTick.Act.OPEN_CLICK ? 3 : -1);
                    if (act == SameTick.Act.ATTACK) {
                        st.digAnywhereWhen(() -> true);
                    }
                }
                ctx.waitTicks(10);
                GrimAutoRoutesTests.setBlocks(ctx, wall(kind, "minecraft:barrier"));
                int age = 4;
                ctx.getInput().holdKey(o -> o.keyUp);
                boolean ran = false;
                int startAge = -1;
                int endAge = -1;
                int tookAge = -1;
                boolean tped = false;
                try {
                    for (; age < 140 && endAge < 0; age++) {
                        ctx.waitTicks(1);
                        boolean now = ctx.computeOnClient(mc -> running());
                        if (now && !ran) {
                            ran = true;
                            startAge = age;
                            ctx.getInput().releaseKey(o -> o.keyUp);
                        }
                        if (tookAge < 0 && taken(ctx, which) > base) {
                            tookAge = age;
                        }
                        // The way round and the dig are over 2 or 3 ticks after they are taken: his teleport has to be on its way by then.
                        int tpFrom = kind.equals("round") || kind.equals("dig") ? startAge + 1 : tookAge;
                        if (act == SameTick.Act.TP && !tped && startAge > 0 && tpFrom > 0 && age >= tpFrom + (attempt - 1) % 3) {
                            tped = true;
                            c.server().command("execute as @a at @s run tp @s ~ ~ ~");
                        }
                        if (age == FALL) {
                            GrimAutoRoutesTests.setBlocks(ctx, wall(kind, "minecraft:air"));
                            age += 4;
                        }
                        endAge = ran && !now ? age : -1;
                    }
                } finally {
                    ctx.getInput().releaseKey(o -> o.keyUp);
                }
                boolean landed = GrimAutoRoutesTests.waitLanded(ctx, kind.equals("secret") ? 20 : 24, kind.equals("secret") ? 14 : 10, 10) != null;
                String report = "";
                if (st != null) {
                    SameTick s = st;
                    st = null;
                    ctx.runOnClient(mc -> s.close());
                    report = s.report();
                    met = s.done() > 0 && s.featureWindows() > 0 && (s.both() > 0 || s.inputMet() > 0 || SameTickActs.gap(s) >= 0
                            // The dig that was due in the tick of his attack and waited for it met him too.
                            || act == SameTick.Act.ATTACK && s.held() > 0);
                }
                line = c.name() + " try " + attempt + ": route from " + startAge + " to " + endAge + ", way taken at " + tookAge + " (air at "
                        + FALL + "), landed " + landed + ", warps " + GrimAutoRoutesTests.delta(before, "etherwarps") + ", " + report;
                System.out.println(line);
                for (String l : LogTap.since(m)) {
                    if (l.contains("falling gate") || l.contains("a gate falls")) {
                        System.out.println("  " + l);
                    }
                }
                check(tookAge > 0, "the way past the gate was not taken: " + line);
                // His own warps may leave him elsewhere: only the route alone has to end where it was made to.
                // So may a left click on a warp still waiting for its look: it sends the warp as it is.
                boolean sent = act == SameTick.Act.ATTACK && LogTap.since(m).stream().anyMatch(l -> l.contains("released its wait"));
                check(landed || sent || act == SameTick.Act.USE, "the route did not end on its last landing: " + line);
                check(which < 2 || sent || act == SameTick.Act.USE || endAge > 0, "the route never finished, its chest was not opened: " + line);
                check(which > 1 || act != null || endAge > 0 && endAge < FALL, "it was no quicker than the gate: " + line);
            }
            var samples = GrimAutoRoutesTests.stopSampling(ctx);
            check(met, "his action and the route's never went out together: " + line);
            c.note(line);
            GrimAutoRoutesTests.noteFlags(c, samples);
            check(c.scenario().flags().isEmpty(), "GrimAC flagged: " + c.scenario().flags());
        } finally {
            GrimAutoRoutesTests.setBlocks(ctx, box("minecraft:air"));
            SameTick left = st;
            ctx.runOnClient(mc -> {
                if (left != null) {
                    left.close();
                }
                ModUnderTest.staticCall(EXECUTOR, "stop", new Class<?>[]{String.class}, new Object[]{"test"});
                ModUnderTest.set(ModUnderTest.config(AR), "setStartFromStartNodeOnly", true);
                aura.forEach((s, on) -> ModUnderTest.set(ModUnderTest.config(CHEAT), "set" + s, on));
            });
        }
    }

    /** Walls above the arena's own and a roof, from its side to the gate's wall. */
    private static Map<int[], String> box(String of) {
        Map<int[], String> out = new LinkedHashMap<>();
        for (int x = 3; x <= 15; x++) {
            for (int z = 3; z <= 27; z++) {
                for (int y = F + 4; y <= F + 9; y++) {
                    if (y == F + 9 || x == 3 || z == 3 || z == 27) {
                        out.put(new int[]{x, y, z}, of);
                    }
                }
            }
        }
        return out;
    }

    /** The wall across the room at x 15: the gate in it as {@code gate}, the rest as the kind wants it. */
    private static Map<int[], String> wall(String kind, String gate) {
        Map<int[], String> out = new LinkedHashMap<>();
        for (int z = 4; z <= 26; z++) {
            for (int y = F; y <= F + 8; y++) {
                boolean gap = kind.equals("round") && z >= 24;
                boolean falls = !kind.equals("dig") || z >= 15 && z <= 21 && y <= F + 3;
                out.put(new int[]{15, y, z}, gap ? "minecraft:air" : falls ? gate : "minecraft:stone");
            }
        }
        return out;
    }

    private static List<JsonObject> route(ClientGameTestContext ctx, String kind) {
        JsonObject start = GrimAutoRoutesTests.ew(8, 16, 12, 20, true);
        JsonObject through = GrimAutoRoutesTests.ew(12, 20, 24, 10, false);
        boolean rest = kind.equals("rest");
        if (!rest && !kind.equals("secret")) {
            return List.of(start, through);
        }
        // The chest: on this side for the last node, or behind the gate, where the run then ends.
        // A new one each time, and an aura that has not clicked it yet: it never clicks the same chest twice.
        int[] chest = rest ? new int[]{24, F, 7} : new int[]{8, F, 6};
        GrimAutoRoutesTests.setBlocks(ctx, Map.of(chest, "minecraft:air"));
        GrimAutoRoutesTests.setBlocks(ctx, Map.of(chest, "minecraft:chest"));
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.cheatutils.SecretAuraFeature", "reset",
                new Class<?>[]{String.class}, new Object[]{"test"}));
        JsonObject back = GrimAutoRoutesTests.ew(24, 10, 8, 8, false);
        JsonObject last = rest ? GrimAutoRoutesTests.ew(8, 8, 5, 12, false) : GrimAutoRoutesTests.ew(8, 8, 20, 14, false);
        JsonObject waits = rest ? back : last;
        waits.addProperty("awaitEnabled", true);
        waits.addProperty("await", "SECRET");
        waits.addProperty("amount", 1);
        return List.of(start, through, back, last);
    }

    private static boolean running() {
        return (Boolean) ModUnderTest.staticCall(EXECUTOR, "isRunning");
    }

    private static int takenNow(int which) {
        return ((int[]) ModUnderTest.staticCall(EXECUTOR, "gateWaysTaken"))[which];
    }

    private static int taken(ClientGameTestContext ctx, int which) {
        return ctx.computeOnClient(mc -> takenNow(which));
    }

    private static void check(boolean ok, String what) {
        if (!ok) {
            throw new AssertionError(what);
        }
    }
}
