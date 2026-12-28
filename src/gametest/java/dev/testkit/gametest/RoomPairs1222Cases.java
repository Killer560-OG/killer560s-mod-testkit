package dev.testkit.gametest;

import com.google.gson.JsonObject;

import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/**
 * The pairs a clear can have at once (see {@link Pairs1222}), in the room the 62-argrim cases use.
 * <ul>
 *   <li>1222-pairs-autoclear-blink: the three starred mobs of 62-argrim-autoclear with Blink Charge banking all through it.</li>
 *   <li>1222-pairs-autoclear-draft: the same mobs while a puzzle is restarted again and again.</li>
 *   <li>1222-pairs-autoroutes-draft: the etherwarp chain of 62-argrim-chain beside the restarts.</li>
 *   <li>1222-pairs-blink-draft: restarts while Charge banks, then the shot.</li>
 *   <li>1222-pairs-autoclear-autoroutes-x, 1222-pairs-autoroutes-blink-x: the rows 62-argrim-autopilot and
 *       62-argrim-1111-archarge-route under the experimental checks.</li>
 * </ul>
 */
final class RoomPairs1222Cases {

    private static final String AUTO = "autoclear.AutoClearFeature";
    private static final String ROUTES = "autoroutes.RouteExecutor";
    /** Auto Clear's or Auto Routes' own right clicks: any but the draft's. */
    private static final Predicate<WireTicks.Sent> CAST = p -> p.is("use_item ") && !Pairs1222.isDraft(p);

    private RoomPairs1222Cases() {
    }

    static void register(Session s) {
        if (!Mod.isCheat()) {
            return;
        }
        Pairs1222.both(s, "1222-pairs-autoclear-blink", RoomPairs1222Cases::autoClearBlink);
        Pairs1222.both(s, "1222-pairs-autoclear-draft", RoomPairs1222Cases::autoClearDraft);
        Pairs1222.both(s, "1222-pairs-autoroutes-draft", RoomPairs1222Cases::autoRoutesDraft);
        Pairs1222.both(s, "1222-pairs-blink-draft", RoomPairs1222Cases::blinkDraft);
        s.test("1222-pairs-autoclear-autoroutes-x", Pairs1222.grim(true, c -> GrimAutoRoutesTests.caseAutoSecret(c, true)));
        s.test("1222-pairs-autoroutes-blink-x", Pairs1222.grim(true, c -> GrimAutoRoutesTests.caseRouteChainNoHold(c, false)));
    }

    private static void autoClearBlink(Session c) {
        try {
            Pairs1222.charging(c, mc -> Boolean.TRUE.equals(Mod.staticCall(AUTO, "isBusy")));
            WireTicks.start();
            GrimAutoRoutesTests.caseAutoClear(c);
            WireTicks.stop();
            Pairs1222.sharedWithBank(c, WireTicks.packets(), "Auto Clear's right clicks", CAST);
        } finally {
            WireTicks.stop();
            Pairs1222.charging(c, null);
        }
    }

    private static void autoClearDraft(Session c) {
        try {
            Pairs1222.draft(c, mc -> Boolean.TRUE.equals(Mod.staticCall(AUTO, "isBusy")));
            WireTicks.start();
            GrimAutoRoutesTests.caseAutoClear(c);
            WireTicks.stop();
            besideDraft(c, WireTicks.packets(), "Auto Clear");
        } finally {
            WireTicks.stop();
            Pairs1222.draft(c, null);
        }
    }

    private static void autoRoutesDraft(Session c) {
        ClientGameTestContext ctx = c.ctx();
        GrimAutoRoutesTests.resetRoutes(ctx);
        GrimAutoRoutesTests.arena(ctx, false);
        int[][] pts = ArChainMeasure.CHAIN;
        int[] end = ArChainMeasure.END;
        List<JsonObject> n = new ArrayList<>();
        for (int i = 0; i < pts.length; i++) {
            int[] to = i + 1 < pts.length ? pts[i + 1] : end;
            n.add(GrimAutoRoutesTests.ew(pts[i][0], pts[i][1], to[0], to[1], i == 0));
        }
        GrimAutoRoutesTests.writeRoute(ctx, n);
        try {
            Pairs1222.draft(c, mc -> Boolean.TRUE.equals(Mod.staticCall(ROUTES, "isRunning")));
            JsonObject before = GrimAutoRoutesTests.stats();
            WireTicks.start();
            GrimAutoRoutesTests.warpOnto(ctx, 6.5, 10.5, 6, 6);
            Vec3 landed = GrimAutoRoutesTests.waitLanded(ctx, end[0], end[1], 600);
            ctx.waitTicks(10);
            WireTicks.stop();
            int warps = GrimAutoRoutesTests.delta(before, "etherwarps");
            c.note("the chain ended at " + landed + " after " + warps + " etherwarp(s) of " + (pts.length + 1));
            besideDraft(c, WireTicks.packets(), "Auto Routes");
            c.check(landed != null && warps == pts.length + 1, "the chain did not finish beside the restarts (at "
                    + GrimAutoRoutesTests.relPos(ctx) + ", " + warps + " warps)");
        } finally {
            WireTicks.stop();
            Pairs1222.draft(c, null);
            ctx.runOnClient(mc -> Mod.staticCall(ROUTES, "stop", "test"));
        }
    }

    private static void blinkDraft(Session c) {
        ClientGameTestContext ctx = c.ctx();
        GrimAutoRoutesTests.resetRoutes(ctx);
        GrimAutoRoutesTests.arena(ctx, false);
        GrimAutoRoutesTests.tpRel(ctx, 15.5, 20.5, 0f, 0f);
        ctx.waitTicks(10);
        try {
            WireTicks.start();
            Pairs1222.draft(c, mc -> true);
            Pairs1222.charging(c, mc -> true);
            ctx.waitTicks(120);
            Pairs1222.draft(c, null);
            ctx.waitTicks(10);
            Pairs1222.shoot(c);
            WireTicks.stop();
            Pairs1222.sharedWithBank(c, WireTicks.packets(), "Auto Draft's right clicks", Pairs1222::isDraft);
        } finally {
            WireTicks.stop();
            Pairs1222.draft(c, null);
            Pairs1222.charging(c, null);
        }
    }

    /** Both acted, the restart several times while {@code who} still had right clicks to send, and never two items' clicks in one tick. */
    private static void besideDraft(Session c, List<WireTicks.Sent> wire, String who) {
        Set<Integer> his = WireTicks.ticks(wire, CAST);
        Set<Integer> drafts = WireTicks.ticks(wire, Pairs1222::isDraft);
        Set<Integer> both = WireTicks.shared(wire, CAST, Pairs1222::isDraft);
        int last = his.isEmpty() ? -1 : ((java.util.TreeSet<Integer>) his).last();
        long among = drafts.stream().filter(t -> t < last).count();
        c.note(who + " right clicked in " + his.size() + " tick(s), the restart in " + drafts.size() + " (" + among + " before " + who
                + "'s last), both in " + both.size() + " " + both.stream().map(t -> WireTicks.show(wire, t)).toList());
        c.check(among >= 2, "the restart clicked " + among + " time(s) while " + who + " was at work (nothing tested)");
        c.check(both.isEmpty(), who + " and the restart right clicked with two items in one tick: "
                + both.stream().map(t -> WireTicks.show(wire, t)).toList());
    }
}
