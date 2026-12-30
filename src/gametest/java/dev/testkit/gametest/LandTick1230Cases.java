package dev.testkit.gametest;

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
}
