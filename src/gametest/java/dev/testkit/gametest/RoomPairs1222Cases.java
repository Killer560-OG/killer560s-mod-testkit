package dev.testkit.gametest;

import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.util.function.Predicate;

/**
 * The pairs a clear can have at once (see {@link Pairs1222}), in the room the 62-argrim cases use.
 * <ul>
 *   <li>1222-pairs-autoclear-blink: the three starred mobs of 62-argrim-autoclear with Blink Charge banking all through it.</li>
 *   <li>1222-pairs-blink-draft: restarts while Charge banks, then the shot.</li>
 *   <li>1222-pairs-autoclear-autoroutes-x, 1222-pairs-autoroutes-blink-x: the rows 62-argrim-autopilot and
 *       62-argrim-1111-archarge-route under the experimental checks.</li>
 * </ul>
 */
final class RoomPairs1222Cases {

    private static final String AUTO = "autoclear.AutoClearFeature";
    /** Auto Clear's own right clicks: any but the draft's. */
    private static final Predicate<WireTicks.Sent> CAST = p -> p.is("use_item ") && !Pairs1222.isDraft(p);

    private RoomPairs1222Cases() {
    }

    static void register(Session s) {
        if (!Mod.isCheat()) {
            return;
        }
        Pairs1222.both(s, "1222-pairs-autoclear-blink", RoomPairs1222Cases::autoClearBlink);
        Pairs1222.both(s, "1222-pairs-blink-draft", RoomPairs1222Cases::blinkDraft);
        s.test("1222-pairs-autoclear-autoroutes-x", Pairs1222.grim(true, c -> GrimAutoRoutesTests.caseAutoSecret(c, true)));
        s.test("1222-pairs-autoroutes-blink-x", Pairs1222.grim(true, c -> GrimAutoRoutesTests.caseRouteChainNoHold(c, false)));
    }

    /**
     * A running route banks no tick and holds no answer (BlinkCharge.noteRoute), so none of Auto Clear's clicks can follow
     * withheld ticks: the pair meets in the bank, filled before the clear, which must survive it and still go out as a shot.
     */
    private static void autoClearBlink(Session c) {
        try {
            Pairs1222.charging(c, mc -> true);
            long answers = Pairs1222.charge(c, "routeAnswers");
            long banked = Pairs1222.charge(c, "bankedTotal");
            WireTicks.start();
            GrimAutoRoutesTests.caseAutoClear(c);
            WireTicks.stop();
            long casts = WireTicks.ticks(WireTicks.packets(), CAST).size();
            c.check(casts >= 3, "Auto Clear right clicked in only " + casts + " tick(s) (nothing tested)");
            c.check(Pairs1222.charge(c, "bankedTotal") - banked >= 10, "Blink Charge banked no ticks before the clear (nothing tested)");
            c.check(Pairs1222.charge(c, "routeAnswers") > answers, "no ping answer went while Auto Clear ran (nothing tested)");
            long kept = Pairs1222.charge(c, "banked");
            c.check(kept >= 10, "Blink Charge held only " + kept + " tick(s) after Auto Clear's route");
            Pairs1222.shoot(c);
        } finally {
            WireTicks.stop();
            Pairs1222.charging(c, null);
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
}
