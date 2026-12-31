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
 * the whole room, and a later node's chest on this side. Each alone, and with one of his own actions in the ticks the way
 * takes. GrimAC (default and experimental): nothing.
 */
final class GrimGateWayCases {

    private static final String AR = "com.killer560.hub.autoroutes.AutoRoutesConfig";
    private static final String EXECUTOR = "com.killer560.hub.autoroutes.RouteExecutor";
    private static final String CHEAT = "com.killer560.hub.cheatutils.CheatUtilsConfig";
    private static final List<String> KINDS = List.of("round", "dig", "secret");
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
        ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AR), "setStartFromStartNodeOnly", false));
        Map<String, Boolean> aura = new LinkedHashMap<>();
        for (String s : List.of("SecretAuraEnabled", "AuraChests", "AuraNoRotate")) {
            aura.put(s, ctx.computeOnClient(mc -> ModUnderTest.getBoolean(ModUnderTest.config(CHEAT), "is" + s)));
            boolean on = kind.equals("secret");
            ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(CHEAT), "set" + s, on));
        }
        SameTick st = null;
        try {
            var before = GrimAutoRoutesTests.stats();
            GrimAutoRoutesTests.startSampling(ctx);
            boolean met = act == null;
            String line = "";
            for (int attempt = 1; attempt <= 6 && (attempt == 1 || !met); attempt++) {
                GrimAutoRoutesTests.resetRoutes(ctx);
                GrimAutoRoutesTests.setBlocks(ctx, wall(kind, "minecraft:stone"));
                GrimAutoRoutesTests.writeRoute(ctx, route(ctx, kind));
                int base = taken(ctx, which);
                long m = LogTap.mark();
                if (act != null) {
                    int[] turn = {0};
                    st = ctx.computeOnClient(mc -> SameTick.start(act, Integer.MAX_VALUE, p -> p instanceof ServerboundUseItemPacket
                                    || p instanceof ServerboundPlayerActionPacket a && a.getAction() == ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK, 0, 4)
                            .forceWhen(() -> takenNow(which) > base && running() && turn[0]++ % (act == SameTick.Act.OPEN_CLICK ? 8 : 2) == 0));
                    st.allow(act == SameTick.Act.USE ? 4 : -1);
                    if (act == SameTick.Act.ATTACK) {
                        st.digAnywhereWhen(() -> true);
                    }
                }
                // Facing the first node, two blocks short of it; the gate starts to fall as he walks on.
                float yaw = 0f;
                GrimAutoRoutesTests.tpRel(ctx, 12.5, 17.5, yaw, 0f);
                ctx.waitTicks(10);
                GrimAutoRoutesTests.setBlocks(ctx, wall(kind, "minecraft:barrier"));
                int age = 4;
                ctx.getInput().holdKey(o -> o.keyUp);
                boolean ran = false;
                int startAge = -1;
                int endAge = -1;
                int tookAge = -1;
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
                            if (act == SameTick.Act.TP) {
                                ctx.waitTicks((attempt - 1) % 3);
                                age += (attempt - 1) % 3;
                                c.server().command("execute as @a at @s run tp @s ~ ~ ~");
                            }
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
                boolean landed = GrimAutoRoutesTests.waitLanded(ctx, 24, 10, 10) != null;
                String report = "";
                if (st != null) {
                    SameTick s = st;
                    st = null;
                    ctx.runOnClient(mc -> s.close());
                    report = s.report();
                    met = s.done() > 0 && s.featureWindows() > 0 && (s.both() > 0 || s.inputMet() > 0 || SameTickActs.gap(s) >= 0);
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
                check(landed || act == SameTick.Act.USE, "the route did not end on its last landing: " + line);
                check(kind.equals("secret") || act != null || endAge > 0 && endAge < FALL, "it was no quicker than the gate: " + line);
            }
            var samples = GrimAutoRoutesTests.stopSampling(ctx);
            check(met, "his action and the route's never went out together: " + line);
            c.note(line);
            GrimAutoRoutesTests.noteFlags(c, samples);
            check(c.scenario().flags().isEmpty(), "GrimAC flagged: " + c.scenario().flags());
        } finally {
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
        JsonObject first = GrimAutoRoutesTests.ew(12, 20, 24, 10, true);
        if (!kind.equals("secret")) {
            return List.of(first);
        }
        // The chest of the last node stands on this side of the gate; the route itself comes back for it.
        GrimAutoRoutesTests.setBlocks(ctx, Map.of(new int[]{8, F, 6}, "minecraft:chest"));
        JsonObject back = GrimAutoRoutesTests.ew(24, 10, 8, 8, false);
        JsonObject last = GrimAutoRoutesTests.ew(8, 8, 24, 10, false);
        last.addProperty("awaitEnabled", true);
        last.addProperty("await", "SECRET");
        last.addProperty("amount", 1);
        return List.of(first, back, last);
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
