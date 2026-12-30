package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;

/**
 * What a warp's landing leads to goes on the landing's own tick where its look rode in the teleport answer: Secret Aura's
 * click for a node that waits on it, and Auto Clear's Wither Impact in place. Each beside his own use, attack, swap, menu
 * click and teleport, and asked for twice.
 */
final class LandTick1230Cases {

    private static final String AUTO = "com.killer560.hub.autoclear.AutoClearFeature";
    private static final String EXECUTOR = "com.killer560.hub.autoroutes.RouteExecutor";
    private static final String AURA = "com.killer560.hub.cheatutils.SecretAuraFeature";

    private LandTick1230Cases() {
    }

    static void register(Session s) {
        if (!Mod.isCheat()) {
            return;
        }
        // The click rows first: what a cast row's mobs drop is picked up on the landing and meets the await in the click's place.
        Pairs1222.both(s, "62-argrim-1230-landtick-click", c -> click(c, null, false, false));
        Pairs1222.both(s, "62-argrim-1230-landtick-click-sneakpause", c -> click(c, null, true, false));
        Pairs1222.both(s, "62-argrim-1230-landtick-click-same-second", c -> click(c, null, false, true));
        Pairs1222.both(s, "62-argrim-1230-landtick-click-same-use", c -> click(c, SameTick.Act.USE, false, false));
        Pairs1222.both(s, "62-argrim-1230-landtick-click-same-attack", c -> click(c, SameTick.Act.ATTACK, false, false));
        Pairs1222.both(s, "62-argrim-1230-landtick-click-same-swap", c -> click(c, SameTick.Act.SWAP, false, false));
        Pairs1222.both(s, "62-argrim-1230-landtick-click-same-openclick", c -> click(c, SameTick.Act.OPEN_CLICK, false, false));
        Pairs1222.both(s, "62-argrim-1230-landtick-click-same-tp", c -> click(c, SameTick.Act.TP, false, false));
        Pairs1222.both(s, "62-argrim-1230-landtick-click-same-resneak", LandTick1230Cases::resneak);
        Pairs1222.both(s, "62-argrim-1230-landtick-cast", c -> cast(c, null, false));
        Pairs1222.both(s, "62-argrim-1230-landtick-cast-same-second", c -> cast(c, null, true));
        Pairs1222.both(s, "62-argrim-1230-landtick-cast-same-useclick", c -> cast(c, SameTick.Act.USE_CLICK, false));
        Pairs1222.both(s, "62-argrim-1230-landtick-cast-same-attack", c -> cast(c, SameTick.Act.ATTACK, false));
        Pairs1222.both(s, "62-argrim-1230-landtick-cast-same-swap", c -> cast(c, SameTick.Act.SWAP, false));
        Pairs1222.both(s, "62-argrim-1230-landtick-cast-same-openclick", c -> cast(c, SameTick.Act.OPEN_CLICK, false));
        Pairs1222.both(s, "62-argrim-1230-landtick-cast-same-tp", c -> cast(c, SameTick.Act.TP, false));
    }

    /** -1 on a jar without the counter. */
    private static int count(Session c, String owner, String counter) {
        return c.ctx().computeOnClient(mc -> {
            try {
                return (Integer) ModUnderTest.staticCall(owner, counter);
            } catch (AssertionError e) {
                return -1;
            }
        });
    }

    private static void click(Session c, SameTick.Act act, boolean pause, boolean again) {
        int looks = count(c, EXECUTOR, "secretAnswerTurns");
        int clicks = count(c, AURA, "landingClicks");
        GrimAutoRoutesTests.teleportRow(c, act, () -> {
            c.server().command("kill @e[type=item]");
            c.ctx().waitTicks(3);
            if (act == SameTick.Act.USE) {   // right behind the aura's click, the breaker in hand
                GrimAutoRoutesTests.caseAwaitSneak(c, act, 1, true);
                return;
            }
            GrimAutoRoutesTests.awaitLanding(pause, again, () -> GrimAutoRoutesTests.caseAwaitClick(c, false, act, 250));
        });
        looks = count(c, EXECUTOR, "secretAnswerTurns") - looks;
        clicks = count(c, AURA, "landingClicks") - clicks;
        c.note("looks inside a teleport answer: " + looks + ", clicks on a landing's own tick: " + clicks);
        c.check(looks > 0, "no answer carried the click's look");
        // Beside his swap, attack or menu the click may give way; the plain and use rows must have made it on the landing.
        c.check(act != null && act != SameTick.Act.USE || clicks > 0, "no click went on the landing's own tick");
    }

    private static void cast(Session c, SameTick.Act act, boolean second) {
        int looks = count(c, AUTO, "answerLooks");
        int casts = count(c, AUTO, "swapCasts");
        GrimAutoRoutesTests.caseAutoClearHype(c, act, second, false, true, "[AutoClear] etherwarp toward");
        looks = count(c, AUTO, "answerLooks") - looks;
        casts = count(c, AUTO, "swapCasts") - casts;
        c.note("landings answered with the cast's look: " + looks + ", casts in the tick of their own swap: " + casts);
        c.check(act != null || looks > 0 && casts > 0, "no cast went on a landing's own tick (" + looks + " look(s) in an answer, "
                + casts + " cast(s) with their swap)");
    }

    /**
     * The sneak goes down again right behind the first warp's use, and the landing's click falls in that tick. The node waits
     * for the lever and an item: the click stays on the landing's tick, the sneak stays down for the pickup, and the warp
     * behind it lands on a second lever, clicked on that landing's tick too.
     */
    private static void resneak(Session c) {
        for (int attempt = 1; !resneakOnce(c); attempt++) {
            c.check(attempt < 6, "no try had the sneak and the click in one tick (nothing tested)");
            c.note("try " + attempt + ": the landing came a tick behind the sneak, staged again");
            c.server().command("tick sprint " + attempt + "t");   // moves the server's tick against the client's
            c.ctx().waitTicks(5);
        }
    }

    /** False when the server answered the warp a tick later, so the sneak and the click had a tick each. */
    private static boolean resneakOnce(Session c) {
        ClientGameTestContext ctx = c.ctx();
        int f = GrimAutoRoutesTests.F;
        String cheat = "com.killer560.hub.cheatutils.CheatUtilsConfig";
        GrimAutoRoutesTests.resetRoutes(ctx);
        GrimAutoRoutesTests.arena(ctx, false);
        c.server().command("kill @e[type=item]");
        ctx.runOnClient(mc -> {
            ModUnderTest.staticCall("com.killer560.hub.autoroutes.RouteRunMemory", "reset", new Class<?>[]{}, new Object[]{});
            ModUnderTest.staticCall(AURA, "reset", new Class<?>[]{String.class}, new Object[]{"testkit resneak"});
        });
        int[][] levers = {{4, 4}, {16, 4}};
        java.util.Map<int[], String> on = new java.util.LinkedHashMap<>();
        java.util.Map<int[], String> off = new java.util.LinkedHashMap<>();
        for (int[] l : levers) {
            on.put(new int[]{l[0], f, l[1]}, "minecraft:stone");
            on.put(new int[]{l[0], f + 1, l[1]}, "minecraft:lever[face=floor,facing=north,powered=false]");
            off.put(new int[]{l[0], f + 1, l[1]}, "minecraft:air");
            off.put(new int[]{l[0], f, l[1]}, "minecraft:air");
        }
        GrimAutoRoutesTests.setBlocks(ctx, on);
        com.google.gson.JsonObject both = GrimAutoRoutesTests.ew(6, 6, 14, 6, false);
        com.google.gson.JsonObject one = GrimAutoRoutesTests.ew(14, 6, 10, 12, false);
        for (com.google.gson.JsonObject w : java.util.List.of(both, one)) {
            w.addProperty("awaitEnabled", true);
            w.addProperty("await", "SECRET");
            w.addProperty("amount", w == both ? 2 : 1);
        }
        int clicks0 = count(c, AURA, "landingClicks");
        int kept0 = count(c, EXECUTOR, "pickupCrouchTicks");
        try {
            GrimAutoRoutesTests.tpRel(ctx, 10.5, 16.5, 180f, 55f);
            ctx.runOnClient(mc -> {
                Object cfg = ModUnderTest.config(cheat);
                ModUnderTest.set(cfg, "setAuraLevers", true);
                ModUnderTest.set(cfg, "setSecretAuraEnabled", true);
            });
            long m = LogTap.mark();
            GrimAutoRoutesTests.writeRoute(ctx, java.util.List.of(GrimAutoRoutesTests.ew(14, 14, 6, 6, true), both, one));
            c.check(GrimAutoRoutesTests.waitFor(ctx, 100, () -> GrimAutoRoutesTests.logHas(m, "Loaded 1 route")), "the route never loaded");
            ctx.waitTicks(10);
            GrimAutoRoutesTests.startSampling(ctx);
            // 11 blocks, in a plain teleport's reach: that warp goes standing, and the next node's sneak goes out right behind its use.
            GrimAutoRoutesTests.tpRel(ctx, 14.5, 14.5, 180f, 55f);
            c.check(GrimAutoRoutesTests.waitLanded(ctx, 6, 6, 60) != null, "never landed on the first lever's node");
            // An orb he picks up is no secret: it must not end the wait.
            c.server().command("execute at @p run summon minecraft:experience_orb ~ ~0.1 ~ {Value:1}");
            ctx.waitTicks(15);   // past the ticks a secret click alone keeps the sneak for
            c.server().command("execute at @p run summon minecraft:item ~ ~0.1 ~ {Item:{id:\"minecraft:stone\",count:1,"
                    + "components:{\"minecraft:custom_name\":\"Decoy\"}},PickupDelay:0s,NoGravity:1b,Motion:[0d,0d,0d]}");
            boolean done = GrimAutoRoutesTests.waitFor(ctx, 80, () -> GrimAutoRoutesTests.logHas(m, "complete"));
            ctx.waitTicks(10);
            java.util.List<GrimAutoRoutesTests.Sample> s = GrimAutoRoutesTests.stopSampling(ctx);
            GrimAutoRoutesTests.printTrace("resneak", s);
            java.util.List<Integer> uses = new java.util.ArrayList<>();
            java.util.List<Integer> hits = new java.util.ArrayList<>();
            java.util.List<Integer> inputs = new java.util.ArrayList<>();
            java.util.List<Integer> standing = new java.util.ArrayList<>();
            for (GrimAutoRoutesTests.Sample x : s) {
                for (String p : x.out()) {
                    if (p.equals("use_item")) uses.add(x.tick());
                    if (p.equals("use_item_on")) hits.add(x.tick());
                    if (p.equals("player_input")) inputs.add(x.tick());
                }
                if (!x.shift()) standing.add(x.tick());
            }
            int clicks = count(c, AURA, "landingClicks") - clicks0;
            int kept = count(c, EXECUTOR, "pickupCrouchTicks") - kept0;
            String line = "warps " + uses + ", lever clicks " + hits + ", inputs " + inputs + ", standing " + standing
                    + ", clicks on a landing's tick " + clicks + ", wait ticks kept crouched " + kept;
            c.note(line);
            c.check(done && uses.size() == 3 && hits.size() == 2, "the route did not make 3 warps and 2 clicks - " + line);
            c.check(clicks == 2, "a lever was not clicked on its landing's own tick - " + line);
            c.check(kept > 0, "no tick of the item wait was kept crouched - " + line);
            c.check(uses.get(1) - uses.get(0) >= 14, "the experience orb was taken for the item - " + line);
            int down = inputs.stream().filter(t -> t > uses.get(0)).findFirst().orElse(-1);
            c.check(down >= 0 && down <= hits.get(0), "the sneak did not go down behind the first warp - " + line);
            c.check(inputs.stream().noneMatch(t -> t > down && t <= uses.get(2)) && standing.stream().noneMatch(t -> t > down && t <= uses.get(2)),
                    "the sneak was let go before the last warp - " + line);
            GrimAutoRoutesTests.noteFlags(c, s);
            return down == hits.get(0);
        } finally {
            ctx.runOnClient(mc -> ModUnderTest.turnOff(cheat, "setSecretAuraEnabled"));
            c.server().command("kill @e[type=item]");
            GrimAutoRoutesTests.setBlocks(ctx, off);
            GrimAutoRoutesTests.resetRoutes(ctx);
        }
    }
}
