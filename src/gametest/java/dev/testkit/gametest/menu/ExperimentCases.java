package dev.testkit.gametest.menu;

import com.google.gson.JsonObject;

import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;

import net.minecraft.world.inventory.ContainerInput;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Experimentation Table against {@code menu.experiment} (HxExperiments): the solver's learned sequence vs the
 * server's, Auto E-Table playing each game alone (cheat) or not at all (legit), the whole navigate-play-claim loop
 * from the table's main menu, and the profit tracker reading the reward screen.
 */
final class ExperimentCases {

    static final String FEATURE = "experiments.ExperimentsFeature";
    static final String CONFIG = "experiments.ExperimentsConfig";
    static final String PROFIT = "experiments.ExperimentsProfitTracker";

    private ExperimentCases() {
    }

    static void register(Session s) {
        MenuSuite.test(s, "220-menu-exp-solver-chronomatron", c -> solver(c, "CHRONOMATRON"));
        MenuSuite.test(s, "221-menu-exp-solver-ultrasequencer", c -> solver(c, "ULTRASEQUENCER"));
        MenuSuite.test(s, "222-menu-exp-solver-superpairs", ExperimentCases::superpairsSolver);
        MenuSuite.test(s, "2778-menu-exp-superpairs-highlight-switch", ExperimentCases::superpairsHighlightSwitch);
        MenuSuite.test(s, "2783-menu-exp-chronomatron-stop-at-target", c -> stopAtTarget(c, "CHRONOMATRON"));
        MenuSuite.test(s, "2784-menu-exp-ultrasequencer-stop-at-target", c -> stopAtTarget(c, "ULTRASEQUENCER"));
        MenuSuite.test(s, "223-menu-exp-auto-chronomatron", c -> auto(c, "CHRONOMATRON"));
        MenuSuite.test(s, "224-menu-exp-auto-ultrasequencer", c -> auto(c, "ULTRASEQUENCER"));
        MenuSuite.test(s, "225-menu-exp-auto-superpairs", c -> auto(c, "SUPERPAIRS"));
        MenuSuite.test(s, "226-menu-exp-auto-etable-loop", ExperimentCases::etableLoop);
        MenuSuite.test(s, "1124-menu-exp-superpairs-stakes", ExperimentCases::superpairsStakes);
        MenuSuite.test(s, "227-menu-exp-profit-tracker", ExperimentCases::profit);
        MenuSuite.test(s, "228-menu-exp-guardian-swap", ExperimentCases::guardianSwap);
        MenuSuite.test(s, "229-menu-exp-superpairs-skips", ExperimentCases::superpairsSkips);
        MenuSuite.test(s, "1018-serum-skip", ExperimentCases::serumSkip);
        MenuSuite.test(s, "280-menu-exp-superpairs-deduce-partner", ExperimentCases::deducePartner);
        MenuSuite.test(s, "281-menu-exp-superpairs-deduce-powerup", ExperimentCases::deducePowerup);
        MenuSuite.test(s, "282-menu-exp-superpairs-priority", ExperimentCases::priority);
        MenuSuite.test(s, "283-menu-exp-superpairs-end-order", ExperimentCases::endOrder);
        MenuSuite.test(s, "284-menu-exp-superpairs-powerup-second-click", ExperimentCases::powerupSecondClick);
        MenuSuite.test(s, "285-menu-exp-superpairs-clicks-free-space", ExperimentCases::clicksFreeSpace);
        MenuSuite.test(s, "286-menu-exp-superpairs-powerup-into-powerup", ExperimentCases::powerupIntoPowerup);
        MenuSuite.test(s, "287-menu-exp-superpairs-instant-find-stack", ExperimentCases::instantFindStack);
        MenuSuite.test(s, "1104-menu-exp-superpairs-t7-search", ExperimentCases::t7Search);
        MenuSuite.test(s, "1222-menu-exp-superpairs-explore-turn", ExperimentCases::exploreTurn);
        MenuSuite.test(s, "1222-same-exp-superpairs-click-shared", c -> exploreTurnHisClick(c, false));
        MenuSuite.test(s, "1222-same-exp-superpairs-click-held", c -> exploreTurnHisClick(c, true));
        MenuSuite.test(s, "1223-menu-exp-superpairs-skip-value", ExperimentCases::skipValue);
        MenuSuite.test(s, "1222-menu-exp-superpairs-heldmoney", c -> instantFindHeldMoney(c, null));
        MenuSuite.test(s, "1222-same-exp-superpairs-heldmoney-shared", c -> instantFindHeldMoney(c, false));
        MenuSuite.test(s, "1222-same-exp-superpairs-heldmoney-held", c -> instantFindHeldMoney(c, true));
        EtableDefaultsCases.register(s);
    }

    // ---- 280-283: Superpairs deductions and priority (mod branch etable-deduce) -------------------------------------

    private static final String P6 = "Power VI";
    private static final String S5 = "Sharpness V";
    private static final String X100 = "100k Enchanting Exp";
    private static final String X50 = "50k Enchanting Exp";

    private static JsonObject book(String name) {
        return tile("minecraft:enchanted_book", name);
    }

    private static JsonObject xp(String name) {
        return tile("minecraft:lime_dye", name);
    }

    private static JsonObject grand() {
        return tile("minecraft:experience_bottle", GRAND);
    }

    private static JsonObject powerup() {
        JsonObject up = new JsonObject();
        up.addProperty("powerup", true);
        return up;
    }

    private static com.google.gson.JsonArray board(JsonObject... tiles) {
        com.google.gson.JsonArray a = new com.google.gson.JsonArray();
        for (JsonObject t : tiles) {
            a.add(t);
        }
        return a;
    }

    // ---- 284-287: powerups as on Hypixel (killer560, 2026-10-05): a powerup never takes a turn's click; Instant
    // Finds arm the next click and stack. HxExperiments models exactly that.

    private static JsonObject clicksPowerup(int amount) {
        JsonObject up = new JsonObject();
        up.addProperty("powerup", "clicks");
        up.addProperty("amount", amount);
        return up;
    }

    /** The server's open tile when the click on {@code slot} arrived (its first effective experiment.click), or -2. */
    private static int firstOpenAt(Played p, int slot) {
        for (JsonObject e : p.clickEvents()) {
            if (e.get("slot").getAsInt() == slot && e.get("correct").getAsBoolean()) {
                return e.has("firstOpen") ? e.get("firstOpen").getAsInt() : -2;
            }
        }
        return -2;
    }

    /** Powerup slots clicked again after they were turned over. Turning one over already applies it (killer560,
     *  2026-10-05), so a second click on the face-up tile is the old activation click: nothing, plus a 1s wait. */
    private static List<Integer> powerupReclicks(Played p, int... powerupSlots) {
        List<Integer> out = new ArrayList<>();
        for (int slot : powerupSlots) {
            if (p.clicked().stream().filter(x -> x == slot).count() > 1) {
                out.add(slot);
            }
        }
        return out;
    }

    /** A claim made by a plain turn (not an Instant Find). */
    private static boolean plainClaim(Played p, String name, int a, int b) {
        return p.claims().contains(name + "@" + a + "+" + b);
    }

    /**
     * 284: Power VI, Instant Find, Sharpness V, Power VI, Sharpness V, XP, XP. Power VI at 9 is the turn's first
     * click; the Instant Find at 10 is its second and leaves 9 up. The armed click goes to an unknown tile (11,
     * Sharpness: its partner 13 comes with it), 9 is still the open tile, so 12 completes Power VI as a plain turn.
     */
    static void powerupSecondClick(Session c) throws Exception {
        if (!MenuKit.cheat()) {
            c.skipLegit("legit jar: Auto E-Table clicks nothing (223-225 cover the no-click check)");
            return;
        }
        Played p = play(c, board(book(P6), powerup(), book(S5), book(P6), book(S5), xp(XP), xp(XP)), 20, false, false, false);
        c.note(p.line() + "; open tile when 10 was clicked: " + firstOpenAt(p, 10) + ", 11: " + firstOpenAt(p, 11)
                + ", 12: " + firstOpenAt(p, 12));
        c.check(firstOpenAt(p, 10) == 9 && firstOpenAt(p, 11) == 9 && firstOpenAt(p, 12) == 9,
                "Power VI at 9 should stay the open tile through the powerup and the armed click - " + p.line());
        c.check(p.claims().contains(S5 + "*@11+13"), "the Instant Find should claim Sharpness V at 11+13 - " + p.line());
        c.check(plainClaim(p, P6, 9, 12), "Power VI should be completed as a plain turn, 9 then 12 - " + p.line());
        c.check(p.claims().size() == 3 && p.used() == 5, "expected all three pairs for 5 clicks, the powerup's being free - "
                + p.line());
        c.check(powerupReclicks(p, 10).isEmpty(), "the face-up powerup was clicked again - " + p.line());
    }

    /**
     * 285: Power VI, +3 Clicks, Power VI, Sharpness V, Sharpness V. The +3 Clicks at 10 is the turn's second click and
     * a free space: 9 stays up and 11 completes Power VI. 20 clicks, 5 spent, 3 given back.
     */
    static void clicksFreeSpace(Session c) throws Exception {
        if (!MenuKit.cheat()) {
            c.skipLegit("legit jar: Auto E-Table clicks nothing (223-225 cover the no-click check)");
            return;
        }
        Played p = play(c, board(book(P6), clicksPowerup(3), book(P6), book(S5), book(S5)), 20, false, false, false);
        c.note(p.line() + "; open tile when 11 was clicked: " + firstOpenAt(p, 11));
        c.check(firstOpenAt(p, 11) == 9 && plainClaim(p, P6, 9, 11), "Power VI should be 9 then 11 across the +3 Clicks - " + p.line());
        c.check(p.claims().size() == 2 && p.end().get("remainingClicks").getAsInt() == 18,
                "expected both pairs and 18 clicks left (20 - 5 + 3) - " + p.line());
        c.check(powerupReclicks(p, 10).isEmpty(), "the face-up powerup was clicked again - " + p.line());
    }

    /**
     * 286: Power VI, +3 Clicks, Instant Find, Sharpness V, Power VI, Sharpness V, Growth V, Growth V. Two powerups in a
     * row as the turn's second click: 9 stays up through both, the armed click claims an unknown pair, and Power VI is
     * still completed as a plain turn from 9.
     */
    static void powerupIntoPowerup(Session c) throws Exception {
        if (!MenuKit.cheat()) {
            c.skipLegit("legit jar: Auto E-Table clicks nothing (223-225 cover the no-click check)");
            return;
        }
        Played p = play(c, board(book(P6), clicksPowerup(3), powerup(), book(S5), book(P6), book(S5), book("Growth V"),
                book("Growth V")), 20, false, false, false);
        c.note(p.line() + "; open tile when 10 was clicked: " + firstOpenAt(p, 10) + ", 11: " + firstOpenAt(p, 11));
        long viaPowerup = p.claims().stream().filter(x -> x.contains("*@")).count();
        c.check(firstOpenAt(p, 10) == 9 && firstOpenAt(p, 11) == 9, "9 should stay open through both powerups - " + p.line());
        c.check(viaPowerup == 1 && p.claims().size() == 3, "expected one Instant Find claim and all three pairs - " + p.line());
        c.check(p.claims().stream().anyMatch(x -> x.startsWith(P6 + "@9+")), "Power VI should be a plain turn from 9 - " + p.line());
        c.check(powerupReclicks(p, 10, 11).isEmpty(), "a face-up powerup was clicked again - " + p.line());
    }

    /**
     * 287: Instant Find into Instant Find stacks - the next two clicks both match. Board 1: Instant Find, Instant Find,
     * Power VI, Sharpness V, Power VI, Sharpness V, XP, XP (the armed click at 10 turns over the second Instant Find, a
     * free space, so two are armed: Power VI and Sharpness V are both claimed by Instant Find). Board 2: Power VI,
     * Instant Find, Instant Find, Sharpness V, Growth V, Power VI, Sharpness V, Growth V - the same with Power VI up as
     * the turn's first click the whole time, completed afterwards.
     */
    static void instantFindStack(Session c) throws Exception {
        if (!MenuKit.cheat()) {
            c.skipLegit("legit jar: Auto E-Table clicks nothing (223-225 cover the no-click check)");
            return;
        }
        Played one = play(c, board(powerup(), powerup(), book(P6), book(S5), book(P6), book(S5), xp(XP), xp(XP)), 20, false, false, false);
        c.note("board 1: " + one.line());
        List<String> stars = one.claims().stream().filter(x -> x.contains("*@")).toList();
        c.check(stars.size() == 2 && one.claims().size() == 3, "board 1: expected two Instant Find claims and the XP - " + one.line());
        c.check(one.clicked().size() >= 4 && one.clicked().subList(0, 4).equals(List.of(9, 10, 11, 12)),
                "board 1: expected clicks 9, 10 then the two armed clicks 11, 12 - " + one.line());
        Played two = play(c, board(book(P6), powerup(), powerup(), book(S5), book("Growth V"), book(P6), book(S5),
                book("Growth V")), 20, false, false, false);
        c.note("board 2: " + two.line());
        long stars2 = two.claims().stream().filter(x -> x.contains("*@")).count();
        c.check(stars2 == 2 && two.claims().size() == 3 && two.claims().stream().anyMatch(x -> x.startsWith(P6 + "@9+")),
                "board 2: expected two Instant Find claims and Power VI as a plain turn from 9 - " + two.line());
        c.check(powerupReclicks(two, 10, 11).isEmpty(), "board 2: a face-up powerup was clicked again - " + two.line());
    }

    /** One Superpairs board played by Auto E-Table to the server's end (or 1800 ticks). */
    record Played(JsonObject end, List<String> claims, List<Integer> clicked, int used, String reason, List<JsonObject> clickEvents) {
        /** Claimed reward names in claim order, color codes stripped, "*" marking the Instant Find claim. */
        List<String> names() {
            List<String> out = new ArrayList<>();
            for (String c : claims) {
                out.add(c.substring(0, c.indexOf('@')));
            }
            return out;
        }

        String line() {
            return claims + " with " + used + " click(s) used, game " + reason + ", clicked " + clicked;
        }
    }

    static Played play(Session c, com.google.gson.JsonArray layout, int clicks, boolean valuableOnly, boolean skipGrand,
            boolean skipGuardian) throws Exception {
        return play(c, layout, clicks, valuableOnly, skipGrand, skipGuardian, null);
    }

    /** {@code t7First} null leaves T7 Drops First at whatever the reset config holds. */
    static Played play(Session c, com.google.gson.JsonArray layout, int clicks, boolean valuableOnly, boolean skipGrand,
            boolean skipGuardian, Boolean t7First) throws Exception {
        return play(c, layout, clicks, valuableOnly, skipGrand, skipGuardian, t7First, null, null);
    }

    /**
     * {@code exploreFirst} null leaves Explore Before Claiming at the reset config's value. {@code hisClickHeld} non-null
     * puts his own screen click into every client tick of the board ({@link SameTick}) with Block Input set to it: held
     * back when on, sharing the auto clicks' server ticks when off.
     */
    static Played play(Session c, com.google.gson.JsonArray layout, int clicks, boolean valuableOnly, boolean skipGrand,
            boolean skipGuardian, Boolean t7First, Boolean exploreFirst, Boolean hisClickHeld) throws Exception {
        MenuKit.reset(c);
        SameTick his = null;
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c); AutoCloseable armed = autoConfig(c, cfg)) {
            cfg.set(CONFIG, "SuperpairsValuableOnly", valuableOnly).set(CONFIG, "SkipGrandExpBottles", skipGrand)
                    .set(CONFIG, "SkipGuardianPets", skipGuardian);
            if (t7First != null) {
                cfg.set(CONFIG, "SuperpairsT7First", t7First);
            }
            if (exploreFirst != null) {
                cfg.set(CONFIG, "SuperpairsExploreFirst", exploreFirst);
                boolean gotEf = c.onClient(mc -> (Boolean) Mod.get(CONFIG, "isSuperpairsExploreFirst"));
                c.check(gotEf == exploreFirst, "SuperpairsExploreFirst read back " + gotEf);
            }
            if (hisClickHeld != null) {
                cfg.set(CONFIG, "BlockInputEnabled", hisClickHeld);
            }
            boolean gotVo = c.onClient(mc -> (Boolean) Mod.get(CONFIG, "isSuperpairsValuableOnly"));
            c.check(gotVo == valuableOnly, "SuperpairsValuableOnly read back " + gotVo);
            int clicksBefore = c.events("container.click").size();
            int expClicksBefore = c.events("experiment.click").size();
            JsonObject args = new JsonObject();
            args.addProperty("game", "SUPERPAIRS");
            args.addProperty("clicks", clicks);
            args.add("layout", layout);
            JsonObject st = c.hx().call("menu.experiment", args).getAsJsonObject();
            MenuKit.awaitScreen(c, st.get("title").getAsString(), 100);
            if (hisClickHeld != null) {
                c.ctx().waitTicks(1);   // a real click reaches a screen only once it is drawn
                his = SameTickMenu1105Cases.start(c);
            }
            int waited = 0;
            while (waited < 1800 && !state(c).get("phase").getAsString().equals("OVER")) {
                c.ctx().waitTicks(10);
                waited += 10;
            }
            if (his != null) {
                SameTick.judge(c, his, "auto e-table superpairs (block input " + hisClickHeld + ")",
                        hisClickHeld ? SameTick.Expect.HELD : SameTick.Expect.SHARE);
                his = null;
            }
            JsonObject end = state(c);
            List<String> claims = new ArrayList<>();
            for (var el : end.getAsJsonArray("claimed")) {
                JsonObject cl = el.getAsJsonObject();
                claims.add(plain(cl.get("name").getAsString()) + (cl.get("viaPowerup").getAsBoolean() ? "*" : "")
                        + "@" + cl.get("a") + "+" + cl.get("b"));
            }
            List<JsonObject> evs = c.events("container.click");
            List<Integer> clicked = new ArrayList<>();
            evs.subList(clicksBefore, evs.size()).forEach(e -> clicked.add(e.get("slot").getAsInt()));
            int used = clicks - end.get("remainingClicks").getAsInt();
            String reason = end.get("phase").getAsString().equals("OVER") ? "over" : "still open after " + waited + " ticks";
            for (JsonObject over : c.events("experiment.over")) {
                reason = over.get("reason").getAsString();
            }
            List<JsonObject> expClicks = c.events("experiment.click");
            return new Played(end, claims, clicked, used, reason, new ArrayList<>(expClicks.subList(expClicksBefore, expClicks.size())));
        } finally {
            SameTickMenu1105Cases.stop(c, his);
            MenuKit.reset(c);
        }
    }

    /**
     * (a) The deduction "one unknown tile, one single: it is the single's partner", with Skip Plain XP on. Board XP,
     * Power VI, XP, Power VI: after three reveals the XP partner is turned over, the Power VI partner is the one tile
     * left and Power VI the only single, so no reveal can teach anything - the turn's forced second click takes the
     * XP pair, and the last tile plus Power VI is a sure claim. Six clicks for both pairs; main's solver (2026-10-05,
     * edcc9549) spent that second click revealing the last tile, and needed 8 (6 clicks: Power VI only).
     */
    static void deducePartner(Session c) throws Exception {
        if (!MenuKit.cheat()) {
            c.skipLegit("legit jar: Auto E-Table clicks nothing (223-225 cover the no-click check)");
            return;
        }
        com.google.gson.JsonArray layout = board(xp(XP), book(P6), xp(XP), book(P6));
        Played tight = play(c, layout, 6, true, false, false);
        Played loose = play(c, layout, 20, true, false, false);
        c.note("6 clicks: " + tight.line());
        c.note("20 clicks: " + loose.line());
        c.check(tight.names().containsAll(List.of(XP, P6)) && tight.claims().size() == 2,
                "6 clicks: expected both pairs (Power VI and the XP) - got " + tight.line());
        c.check(loose.used() == 6 && loose.claims().size() == 2, "20 clicks: expected both pairs in 6 clicks - got " + loose.line());
    }

    /**
     * (b) "If everything is matched you know it is a powerup". Board 1 (Skip Plain XP): Power VI, Sharpness V, XP,
     * Power VI, Sharpness V, XP, Instant Find. When the second XP turns over, every known tile is paired and one tile
     * is left, so it can only be a powerup: no money can be under it, the XP pair is taken with that turn's second
     * click instead of revealing it. 10 clicks are exactly enough (main: 12, and with 10 no XP).
     * Board 2 (Skip Plain XP): XP25, XP50, XP25, XP50, Power VI, Power VI, Instant Find, 20 clicks. The two XP pairs are
     * known, Power VI is matched by chance, and the last tile is deduced a powerup: it is turned over FIRST (it cannot
     * cost an XP pair with 20 clicks), and its Instant Find claims the bigger XP (50k).
     */
    static void deducePowerup(Session c) throws Exception {
        if (!MenuKit.cheat()) {
            c.skipLegit("legit jar: Auto E-Table clicks nothing (223-225 cover the no-click check)");
            return;
        }
        Played one = play(c, board(book(P6), book(S5), xp(XP), book(P6), book(S5), xp(XP), powerup()), 10, true, false, false);
        c.note("board 1, 10 clicks: " + one.line());
        c.check(one.claims().size() == 3 && one.reason().equals("all pairs"),
                "board 1: expected all three pairs within 10 clicks - got " + one.line());
        c.check(!one.clicked().contains(15), "board 1: the deduced powerup at slot 15 was clicked - " + one.line());
        Played two = play(c, board(xp(XP), xp(X50), xp(XP), xp(X50), book(P6), book(P6), powerup()), 20, true, false, false);
        c.note("board 2, 20 clicks: " + two.line());
        c.check(two.claims().size() == 3, "board 2: expected all three pairs - got " + two.line());
        c.check(two.claims().contains(X50 + "*@10+12"), "board 2: the Instant Find should claim the 50k XP at 10+12 - got "
                + two.line());
    }

    /**
     * 1104 (killer560, 2026-11-04, Focus T7 on: "instead of continuing to use both clicks to search for it it would use
     * the first on power 7 and the next on a blank and repeat that cycle"). Board 1: Power VII first, its partner the
     * seventh tile, five other kinds between. Both clicks of a turn must turn over new tiles until the partner shows,
     * so Power VII is claimed within 8 clicks and its first tile is clicked only twice (turned over, then claimed); the
     * old solver reopened it every turn (12 clicks, clicked 6 times). Board 2 ("click it if it finds the instafind"):
     * an Instant Find on the fourth tile; its free match must go to the covered Power VII.
     */
    static void t7Search(Session c) throws Exception {
        if (!MenuKit.cheat()) {
            c.skipLegit("legit jar: Auto E-Table clicks nothing (223-225 cover the no-click check)");
            return;
        }
        String p7 = "Power VII";
        Played one = play(c, board(book(p7), xp(XP), book(S5), xp(X50), xp(X100), book(P6), book(p7),
                xp(XP), book(S5), xp(X50), xp(X100), book(P6)), 20, false, false, false, true);
        c.note("board 1: " + one.line());
        c.check(!one.claims().isEmpty() && one.claims().get(0).startsWith(p7 + "@"),
                "board 1: Power VII must be the first claim - got " + one.line());
        if (!one.claims().isEmpty() && one.claims().get(0).startsWith(p7 + "@")) {
            String at = one.claims().get(0).substring(one.claims().get(0).indexOf('@') + 1);
            int a = Integer.parseInt(at.substring(0, at.indexOf('+')));
            int b = Integer.parseInt(at.substring(at.indexOf('+') + 1));
            List<Integer> first8 = one.clicked().subList(0, Math.min(8, one.clicked().size()));
            c.check(first8.contains(a) && first8.contains(b), "board 1: Power VII not claimed within 8 clicks - " + one.line());
            int lastClaimClick = Math.max(one.clicked().indexOf(a), one.clicked().lastIndexOf(b));
            long aBefore = one.clicked().subList(0, Math.max(0, lastClaimClick + 1)).stream().filter(s -> s == a).count();
            long bBefore = one.clicked().subList(0, Math.max(0, lastClaimClick + 1)).stream().filter(s -> s == b).count();
            c.check(aBefore + bBefore <= 3, "board 1: the Power VII tiles were clicked " + (aBefore + bBefore)
                    + " times before the claim (expected 2-3; the bug reopened the known one every turn) - " + one.line());
        }
        Played two = play(c, board(book(p7), xp(XP), book(S5), powerup(), xp(X50), xp(X100), book(P6), book(p7),
                xp(XP), book(S5), xp(X50), xp(X100), book(P6)), 20, false, false, false, true);
        c.note("board 2: " + two.line());
        c.check(!two.claims().isEmpty() && two.claims().get(0).startsWith(p7 + "*@"),
                "board 2: the Instant Find must claim Power VII first - got " + two.line());
    }

    // ---- 1222: Explore Before Claiming with the clicks running short ---------------------------------------------

    private static String exp(int thousands) {
        return thousands + "k Enchanting Exp";
    }

    /** A board listed in the order the solver turns it over (snake order: rows of nine, every second one from the
     *  right), as Hx tiles from slot 9. */
    private static com.google.gson.JsonArray snake(JsonObject... inOrder) {
        JsonObject[] tiles = new JsonObject[inOrder.length];
        for (int e = 0; e < inOrder.length; e++) {
            int row = e / 9;
            int inRow = Math.min(9, inOrder.length - row * 9);
            tiles[row * 9 + (row % 2 == 0 ? e % 9 : inRow - 1 - e % 9)] = inOrder[e];
        }
        return board(tiles);
    }

    /**
     * His Grand board of 2026-12-22 4:20 PM in the order it was turned over: thirteen tiles as his log shows them
     * (items too), then the seven he never saw - the partners of the 46k, 78k, 41k, 38k, Grand bottle and 45k and a
     * second powerup - in one possible order, the 78k's partner first. {@code xp}: the eight XP amounts in thousands in
     * the order met (his: 18, 87, 46, 27, 78, 41, 38, 45).
     */
    private static com.google.gson.JsonArray grand1222(int... xp) {
        JsonObject a = tile("minecraft:pink_dye", exp(xp[0]));
        JsonObject b = tile("minecraft:lapis_lazuli", exp(xp[1]));
        JsonObject d = tile("minecraft:magenta_dye", exp(xp[2]));
        JsonObject e = tile("minecraft:yellow_dye", exp(xp[3]));
        JsonObject f = tile("minecraft:purple_dye", exp(xp[4]));
        JsonObject g = tile("minecraft:lime_dye", exp(xp[5]));
        JsonObject h = tile("minecraft:red_dye", exp(xp[6]));
        JsonObject i = tile("minecraft:cocoa_beans", exp(xp[7]));
        return snake(a, b, powerup(), d, e, b, f, e, g, a, h, grand(), i, f, d, g, h, grand(), i, powerup());
    }

    /** {@code clicked} without a slot's immediate repeats (a click sent again because its answer was late). */
    private static List<Integer> noRepeats(List<Integer> clicked) {
        List<Integer> out = new ArrayList<>();
        for (int slot : clicked) {
            if (out.isEmpty() || out.get(out.size() - 1) != slot) {
                out.add(slot);
            }
        }
        return out;
    }

    /**
     * 1222 (killer560, 2026-12-22: "why is superpairs claiming things in the most recent one even though it hasent
     * discovered all the new things yet?"). His Grand board and settings ("Every Pair", the skips, T7 Drops First,
     * Explore Before Claiming on) and his 16 clicks (17 sent: the Instant Find is free). With 5 clicks left it knew the
     * 27k and 18k pairs, four bigger singles (78k, 46k, 41k, 38k) and eight tiles it had never seen; it took the two
     * small pairs and spent the last click on a new tile nothing could be done with. Explore Before Claiming now
     * explores one more turn first, the singles being worth more per unknown tile (203k over 8) than the 18k pair that
     * turn costs: on this layout it finds the 78k's partner and ends with 87k + 78k where his run had 87k + 27k + 18k.
     * With the switch off the play is his log's, click for click. With the amounts turned round (70k and 60k pairs,
     * singles of 8k-12k) the turn is not worth a pair and both are taken.
     */
    static void exploreTurn(Session c) throws Exception {
        if (!MenuKit.cheat()) {
            c.skipLegit("legit jar: Auto E-Table clicks nothing (223-225 cover the no-click check)");
            return;
        }
        com.google.gson.JsonArray his = grand1222(18, 87, 46, 27, 78, 41, 38, 45);
        Played on = play(c, his, 16, false, true, true, true, true, null);
        Played off = play(c, his, 16, false, true, true, true, false, null);
        Played poor = play(c, grand1222(60, 87, 10, 70, 12, 9, 8, 11), 16, false, true, true, true, true, null);
        c.note("Explore Before Claiming on: " + on.line());
        c.note("off: " + off.line());
        c.note("on, small singles: " + poor.line());
        c.check(on.used() == 16 && off.used() == 16 && poor.used() == 16, "a board left clicks unused - on " + on.used()
                + ", off " + off.used() + ", small singles " + poor.used());
        c.check(on.names().equals(List.of(exp(87) + "*", exp(78))),
                "on: expected the Instant Find's 87k, then the 78k found by one more exploring turn - got " + on.line());
        c.check(noRepeats(on.clicked()).equals(List.of(9, 10, 11, 10, 12, 13, 15, 16, 17, 26, 25, 24, 23, 22, 15, 22, 21)),
                "on: expected tiles 23 and 22 turned over with 5 clicks left, then 15 + 22 - got " + on.line());
        c.check(off.names().equals(List.of(exp(87) + "*", exp(27), exp(18))),
                "off: expected his log's claims (87k, 27k, 18k) - got " + off.line());
        c.check(noRepeats(off.clicked()).equals(List.of(9, 10, 11, 10, 12, 13, 15, 16, 17, 26, 25, 24, 13, 16, 9, 26, 23)),
                "off: the clicks differ from his log - got " + off.line());
        c.check(poor.names().equals(List.of(exp(87) + "*", exp(70), exp(60))) && !poor.clicked().contains(22),
                "on, small singles: expected both known pairs taken and no extra turn - got " + poor.line());
    }

    /** 1222 same-tick: his own screen click goes into every client tick of that board while Auto E-Table plays it
     *  (default and experimental GrimAC); the play must come out the same. */
    static void exploreTurnHisClick(Session c, boolean held) throws Exception {
        if (!MenuKit.cheat()) {
            c.skipLegit("legit jar: Auto E-Table clicks nothing (223-225 cover the no-click check)");
            return;
        }
        InventoryCases.clearInv(c);
        Played p = play(c, grand1222(18, 87, 46, 27, 78, 41, 38, 45), 16, false, true, true, true, true, held);
        c.note(p.line());
        c.check(p.names().equals(List.of(exp(87) + "*", exp(78))), "expected 87k then 78k with his clicks going in - got " + p.line());
    }

    /**
     * Explore Before Claiming's coin limit, on Sharpness V, Power VI, Sharpness V, Growth V, Power VI, Growth V priced at
     * 300k, 900k and 2M: only a pair worth more than the limit is taken as soon as it is known. So the first claim is
     * Sharpness V at a limit of 0, Power VI at 500k and Growth V at 1M, and the held pairs still come at the end.
     */
    static void skipValue(Session c) throws Exception {
        if (!MenuKit.cheat()) {
            c.skipLegit("legit jar: Auto E-Table clicks nothing (223-225 cover the no-click check)");
            return;
        }
        String g5 = "Growth V";
        java.util.Map<String, Long> worth = java.util.Map.of("ENCHANTMENT_SHARPNESS_5", 300_000L, "ENCHANTMENT_POWER_6", 900_000L,
                "ENCHANTMENT_GROWTH_5", 2_000_000L);
        Object prices = c.onClient(mc -> Mod.field("rngmeter.RngMeterEngine", "PRICES"));
        c.ctx().runOnClient(mc -> worth.forEach((id, v) -> Mod.call(prices, "putBazaarPriceForTest", id, v, v)));
        try {
            String read = c.onClient(mc -> List.of(S5, P6, g5).stream()
                    .map(n -> String.valueOf(Mod.staticCall("experiments.ExperimentsProfitTracker", "unitPriceOf", n))).toList().toString());
            c.check(read.equals("[300000.0, 900000.0, 2000000.0]"), "premise: the three books are priced " + read);
            double[] limits = {0, 500_000, 1_000_000};
            List<String> first = List.of(S5, P6, g5);
            for (int i = 0; i < limits.length; i++) {
                try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
                    cfg.set(CONFIG, "SuperpairsSkipValueCoins", limits[i]);
                    // Power VI's pair is known before Growth V shows, with no turned card left to spend on it.
                    Played p = play(c, board(book(S5), book(P6), book(S5), book(P6), book(g5), book(g5)), 30, false, false, false,
                            null, true, null);
                    c.note("limit " + (long) limits[i] + ": " + p.line());
                    c.check(p.claims().size() == 3 && p.names().get(0).equals(first.get(i)), "limit " + (long) limits[i]
                            + ": want " + first.get(i) + " first and all three pairs - got " + p.line());
                }
            }
        } finally {
            c.ctx().runOnClient(mc -> worth.keySet().forEach(id -> Mod.call(prices, "removeBazaarPriceForTest", id)));
        }
    }

    /**
     * (c) Priority with too few clicks ("prioritize money over xp", skipped kinds last but before XP): board XP100,
     * Grand, Power VI, XP100, Sharpness V, Grand, Power VI, Sharpness V, Skip Grand on, "Every Pair" mode. With 10
     * clicks both books and nothing else (main: the XP and one book); with 12, both books and the Grand, not the XP
     * (main: XP and both books).
     */
    static void priority(Session c) throws Exception {
        if (!MenuKit.cheat()) {
            c.skipLegit("legit jar: Auto E-Table clicks nothing (223-225 cover the no-click check)");
            return;
        }
        com.google.gson.JsonArray layout = board(xp(X100), grand(), book(P6), xp(X100), book(S5), grand(), book(P6), book(S5));
        Played ten = play(c, layout, 10, false, true, false);
        Played twelve = play(c, layout, 12, false, true, false);
        c.note("10 clicks: " + ten.line());
        c.note("12 clicks: " + twelve.line());
        c.check(new java.util.HashSet<>(ten.names()).equals(java.util.Set.of(P6, S5)),
                "10 clicks: expected exactly the two books - got " + ten.line());
        c.check(new java.util.HashSet<>(twelve.names()).equals(java.util.Set.of(P6, S5, GRAND)),
                "12 clicks: expected the two books and the Grand, no XP - got " + twelve.line());
    }

    /**
     * Explore Before Claiming on: held-back money is still money, so an Instant Find goes to the most valuable held-back
     * reward whose partner is unseen, before any XP. In the order turned over: a 900k reward, a 10k one, a 400k one, the
     * 900k's partner (a known pair from here on, which two clicks claim later), 100k XP, 25k XP, the Instant Find, then the
     * partners left. The match must be the 400k reward; the solver used to give it to the 100k XP. The prices belong to
     * made-up products, so a live price refresh cannot move them. {@code hisClickHeld}: see {@link #play}.
     */
    static void instantFindHeldMoney(Session c, Boolean hisClickHeld) throws Exception {
        if (!MenuKit.cheat()) {
            c.skipLegit("legit jar: Auto E-Table clicks nothing (223-225 cover the no-click check)");
            return;
        }
        Map<String, Long> prices = Map.of("TK_PAIR_REWARD", 900_000L, "TK_CHEAP_REWARD", 10_000L, "TK_DEAR_REWARD", 400_000L);
        JsonObject pair = book("TK Pair Reward");
        JsonObject cheap = book("TK Cheap Reward");
        JsonObject dear = book("TK Dear Reward");
        Object feed = Mod.field("rngmeter.HypixelMarketPrices", "SHARED");
        if (hisClickHeld != null) {
            InventoryCases.clearInv(c);
        }
        c.ctx().runOnClient(mc -> prices.forEach((id, coins) -> Mod.call(feed, "putBazaarPriceForTest", id, coins, coins)));
        try {
            Played p = play(c, snake(pair, cheap, dear, pair, xp(X100), xp(XP), powerup(), xp(X100), cheap, dear, xp(XP)), 20,
                    false, false, false, true, true, hisClickHeld);
            c.note(p.line());
            c.check(!p.claims().isEmpty() && p.claims().get(0).equals("TK Dear Reward*@11+19"),
                    "the Instant Find should claim the 400k reward at 11+19 - got " + p.line());
            c.check(p.claims().size() == 5 && p.reason().equals("all pairs"), "expected all five pairs - got " + p.line());
        } finally {
            c.ctx().runOnClient(mc -> prices.keySet().forEach(id -> Mod.call(feed, "removeBazaarPriceForTest", id)));
        }
    }

    /**
     * (d) Clicks left at the end: the same board with 30 clicks claims everything, books first, then the skipped
     * Grand, then the XP. And Grand, XP, Grand, Power VI, Power VI, XP with Skip Plain XP and Skip Grand on: Power VI,
     * then the Grand, then the XP (main's solver started the Grand pair while a tile was turned over and never ended).
     */
    static void endOrder(Session c) throws Exception {
        if (!MenuKit.cheat()) {
            c.skipLegit("legit jar: Auto E-Table clicks nothing (223-225 cover the no-click check)");
            return;
        }
        Played all = play(c, board(xp(X100), grand(), book(P6), xp(X100), book(S5), grand(), book(P6), book(S5)), 30, false, true, false);
        c.note("board 1, 30 clicks: " + all.line());
        List<String> n = all.names();
        c.check(n.size() == 4 && n.indexOf(GRAND) > Math.max(n.indexOf(P6), n.indexOf(S5)) && n.indexOf(X100) > n.indexOf(GRAND),
                "board 1: expected books, then Grand, then XP - got " + all.line());
        Played two = play(c, board(grand(), xp(XP), grand(), book(P6), book(P6), xp(XP)), 20, true, true, false);
        c.note("board 2, 20 clicks: " + two.line());
        c.check(two.names().equals(List.of(P6, GRAND, XP)), "board 2: expected Power VI, Grand, XP in that order - got "
                + two.line());
    }

    // ---- 229: Superpairs "Skip Grand XP Bottles" / "Skip Guardian Pets" -------------------------------------------

    private static final String GRAND = "Grand Experience Bottle";
    private static final String TITANIC = "Titanic Experience Bottle";
    private static final String GUARDIAN = "Guardian";
    private static final String GUARDIAN_LVL = "[Lvl 1] Guardian";
    private static final String BOOK = "Power VI";
    private static final String XP = "25k Enchanting Exp";

    private static JsonObject tile(String item, String name) {
        JsonObject t = new JsonObject();
        t.addProperty("item", item);
        t.addProperty("name", name);
        return t;
    }

    /**
     * The board, from slot 9 in the order the solver explores it (snake order, rows of nine; slots 22-26 stay filler).
     * Tiles 9-12 are four different kinds, so when the powerup at 13 is armed the solver knows exactly those four and
     * its matched click goes to the first one in snake order it is allowed to claim: Grand (9), unless Grand is
     * skipped, then Guardian (10), unless both are skipped, then Titanic (11). Every kind has its partner further on
     * and no two consecutive reveals are partners, so nothing is claimed by chance.
     * Names carry color codes like Hypixel's; the mod reads them stripped.
     */
    private static com.google.gson.JsonArray skipsLayout() {
        com.google.gson.JsonArray a = new com.google.gson.JsonArray();
        String bottle = "minecraft:experience_bottle";
        String head = "minecraft:player_head";
        a.add(tile(bottle, "§9" + GRAND));                      // 9
        a.add(tile(head, "§6" + GUARDIAN));                     // 10
        a.add(tile(bottle, "§5" + TITANIC));                    // 11
        a.add(tile("minecraft:enchanted_book", "§a" + BOOK));   // 12
        JsonObject up = new JsonObject();
        up.addProperty("powerup", true);
        a.add(up);                                                   // 13 Instant Find
        a.add(tile("minecraft:lime_dye", "§a" + XP));           // 14
        a.add(tile(bottle, "§9" + GRAND));                      // 15
        a.add(tile(head, "§6" + GUARDIAN));                     // 16
        a.add(tile(bottle, "§5" + TITANIC));                    // 17
        a.add(tile(head, "§7[Lvl 1] §6Guardian"));         // 18
        a.add(tile("minecraft:lime_dye", "§a" + XP));           // 19
        a.add(tile("minecraft:enchanted_book", "§a" + BOOK));   // 20
        a.add(tile(head, "§7[Lvl 1] §6Guardian"));         // 21
        return a;
    }

    private static String plain(String name) {
        return name.replaceAll("§.", "");
    }

    /** Auto E-Table on one Superpairs board with the two skip switches in every combination; asserts what the server counted. */
    static void superpairsSkips(Session c) throws Exception {
        MenuKit.reset(c);
        if (!MenuKit.cheat()) {
            c.skipLegit("legit jar: Auto E-Table clicks nothing, so there is nothing to skip (223-225 cover the no-click check)");
            return;
        }
        List<String> problems = new ArrayList<>();
        List<String> notes = new ArrayList<>();
        // grand, guardian, name the powerup's matched click must land on, clicks. Skipped kinds are last priority, not
        // forbidden (mod edcc9549, killer560: "if it reaches the end with clicks left then it can collect those"): with
        // 80 clicks every pair is claimed and a skipped pair only after every money pair; with 11 the clicks run out
        // first (the Instant Find's Titanic and Power VI), and no skipped pair is claimed. With 13 the counting already
        // says no money is left after Power VI, and the Grand is rightly taken with the last two.
        Object[][] runs = {
                {false, false, GRAND, 80}, {true, false, GUARDIAN, 80}, {false, true, GRAND, 80}, {true, true, TITANIC, 80},
                {true, true, TITANIC, 11}};
        for (Object[] run : runs) {
            boolean skipGrand = (Boolean) run[0];
            boolean skipGuardian = (Boolean) run[1];
            String expectPowerup = (String) run[2];
            int clicksAllowed = (Integer) run[3];
            String label = "grand=" + (skipGrand ? "skip" : "pair") + " guardian=" + (skipGuardian ? "skip" : "pair")
                    + " clicks=" + clicksAllowed;
            java.util.Set<String> expected = new java.util.TreeSet<>(clicksAllowed >= 80
                    ? List.of(GRAND, TITANIC, GUARDIAN, GUARDIAN_LVL, BOOK, XP) : List.of(TITANIC, BOOK));
            MenuKit.reset(c);
            try (MenuKit.Cfg cfg = new MenuKit.Cfg(c); AutoCloseable armed = autoConfig(c, cfg)) {
                cfg.set(CONFIG, "SkipGrandExpBottles", skipGrand).set(CONFIG, "SkipGuardianPets", skipGuardian);
                boolean gotGrand = c.onClient(mc -> (Boolean) Mod.get(CONFIG, "isSkipGrandExpBottles"));
                boolean gotGuardian = c.onClient(mc -> (Boolean) Mod.get(CONFIG, "isSkipGuardianPets"));
                c.check(gotGrand == skipGrand && gotGuardian == skipGuardian, label + ": the switches read back "
                        + gotGrand + "/" + gotGuardian);
                int clicksBefore = c.events("container.click").size();
                JsonObject args = new JsonObject();
                args.addProperty("game", "SUPERPAIRS");
                args.addProperty("clicks", clicksAllowed);
                args.add("layout", skipsLayout());
                JsonObject st = c.hx().call("menu.experiment", args).getAsJsonObject();
                MenuKit.awaitScreen(c, st.get("title").getAsString(), 100);
                // Wait for every pair that should be claimed, then give the solver time to do anything else it
                // would do (a skipped tile claimed by a leftover path shows up in this window).
                int waited = 0;
                while (waited < 1800 && state(c).getAsJsonArray("claimed").size() < expected.size()
                        && !state(c).get("phase").getAsString().equals("OVER")) {
                    c.ctx().waitTicks(10);
                    waited += 10;
                }
                int toSettle = waited;
                c.ctx().waitTicks(240);
                JsonObject end = state(c);
                List<String> claimedNames = new ArrayList<>();
                java.util.Set<Integer> claimedSlots = new java.util.HashSet<>();
                String powerupName = null;
                int powerupClaims = 0;
                for (var el : end.getAsJsonArray("claimed")) {
                    JsonObject cl = el.getAsJsonObject();
                    claimedNames.add(plain(cl.get("name").getAsString()) + (cl.get("viaPowerup").getAsBoolean() ? "*" : "")
                            + "@" + cl.get("a") + "+" + cl.get("b"));
                    claimedSlots.add(cl.get("a").getAsInt());
                    claimedSlots.add(cl.get("b").getAsInt());
                    if (cl.get("viaPowerup").getAsBoolean()) {
                        powerupName = plain(cl.get("name").getAsString());
                        powerupClaims++;
                    }
                }
                java.util.Set<String> got = new java.util.TreeSet<>();
                end.getAsJsonArray("claimed").forEach(el -> got.add(plain(el.getAsJsonObject().get("name").getAsString())));
                // The server's own record is the verdict: what was claimed, not what the mod meant to do.
                JsonObject board = end.getAsJsonObject("board");
                List<JsonObject> clicks = c.events("container.click").subList(clicksBefore, c.events("container.click").size());
                java.util.Set<Integer> touched = new java.util.HashSet<>(claimedSlots);
                clicks.forEach(e -> touched.add(e.get("slot").getAsInt()));
                List<Integer> untouched = new ArrayList<>();
                for (String slot : board.keySet()) {
                    if (!touched.contains(Integer.parseInt(slot))) {
                        untouched.add(Integer.parseInt(slot));
                    }
                }
                long skippedClicks = clicks.stream().filter(e -> {
                    String n = plain(board.has(e.get("slot").getAsString()) ? board.get(e.get("slot").getAsString()).getAsString() : "");
                    return (skipGrand && n.equals(GRAND)) || (skipGuardian && n.contains("Guardian"));
                }).count();
                notes.add(label + ": claimed " + claimedNames + " in " + toSettle + "+240 ticks, " + clicks.size()
                        + " clicks (" + skippedClicks + " on skipped tiles), powerup state " + end.get("powerupState")
                        + ", game " + (end.get("phase").getAsString().equals("OVER") ? "over" : "still open"));
                if (!got.equals(expected)) {
                    problems.add(label + ": claimed kinds " + got + " but expected " + expected + " (claims " + claimedNames + ")");
                }
                if (claimedNames.size() != expected.size()) {
                    problems.add(label + ": " + claimedNames.size() + " pairs claimed, expected " + expected.size() + " " + claimedNames);
                }
                if (powerupClaims != 1) {
                    problems.add(label + ": the powerup claimed " + powerupClaims + " pair(s), expected exactly 1 (it never acted, "
                            + "or acted twice) " + claimedNames);
                } else if (!expectPowerup.equals(powerupName)) {
                    problems.add(label + ": the powerup's matched click landed on " + powerupName + ", expected " + expectPowerup);
                }
                // A skipped kind is claimed only after every money pair (claim order is the server's).
                int lastMoney = -1;
                int firstSkipped = Integer.MAX_VALUE;
                List<String> order = new ArrayList<>();
                end.getAsJsonArray("claimed").forEach(el -> order.add(plain(el.getAsJsonObject().get("name").getAsString())));
                for (int i = 0; i < order.size(); i++) {
                    String n = order.get(i);
                    boolean skipped = (skipGrand && n.equals(GRAND)) || (skipGuardian && n.contains("Guardian"));
                    if (skipped) {
                        firstSkipped = Math.min(firstSkipped, i);
                    } else if (!n.equals(XP)) {
                        lastMoney = i;
                    }
                }
                if (firstSkipped < lastMoney) {
                    problems.add(label + ": a skipped kind was claimed before a money pair " + claimedNames);
                }
                if (clicksAllowed >= 80 && !untouched.isEmpty()) {
                    problems.add(label + ": the solver never touched slots " + untouched + " (" + board
                            + "), so a skip could not have been exercised there");
                }
            } finally {
                MenuKit.reset(c);
            }
        }
        notes.forEach(c::note);
        c.check(problems.isEmpty(), String.join(" | ", problems));
    }

    private static final String SERUM = "Metaphysical Serum";

    /**
     * Skip Metaphysical Serums (killer560, 2026-10-18). One Superpairs board, the switch OFF then ON. Tiles 9-12 are
     * four different kinds, so the Instant Find at 13 knows exactly those: its matched click goes to the first one in
     * snake order it may claim - the Serum (9) when it is paired, the Titanic (10) when the Serum is skipped. The
     * server's own claim list is the verdict. (A skipped pair can still be taken later when a turn's first flip
     * already shows its partner - the solver says the click is spent either way - so only the powerup's pick is asserted.)
     */
    static void serumSkip(Session c) throws Exception {
        MenuKit.reset(c);
        if (!MenuKit.cheat()) {
            c.skipLegit("legit jar: Auto E-Table clicks nothing, so there is nothing to skip");
            return;
        }
        List<String> problems = new ArrayList<>();
        Object[][] runs = {{false, SERUM}, {true, TITANIC}};
        for (Object[] run : runs) {
            boolean skipSerum = (Boolean) run[0];
            String expectPowerup = (String) run[1];
            String label = "serum=" + (skipSerum ? "skip" : "pair");
            MenuKit.reset(c);
            try (MenuKit.Cfg cfg = new MenuKit.Cfg(c); AutoCloseable armed = autoConfig(c, cfg)) {
                cfg.set(CONFIG, "SkipMetaphysicalSerums", skipSerum);
                boolean got = c.onClient(mc -> (Boolean) Mod.get(CONFIG, "isSkipMetaphysicalSerums"));
                c.check(got == skipSerum, label + ": the switch reads back " + got);
                com.google.gson.JsonArray a = new com.google.gson.JsonArray();
                a.add(tile("minecraft:potion", "\u00a76" + SERUM));                 // 9
                a.add(tile("minecraft:experience_bottle", "\u00a75" + TITANIC));   // 10
                a.add(tile("minecraft:enchanted_book", "\u00a7a" + BOOK));         // 11
                a.add(tile("minecraft:lime_dye", "\u00a7a" + XP));                 // 12
                JsonObject up = new JsonObject();
                up.addProperty("powerup", true);
                a.add(up);                                                          // 13 Instant Find
                a.add(tile("minecraft:potion", "\u00a76" + SERUM));                 // 14
                a.add(tile("minecraft:experience_bottle", "\u00a75" + TITANIC));   // 15
                a.add(tile("minecraft:enchanted_book", "\u00a7a" + BOOK));         // 16
                a.add(tile("minecraft:lime_dye", "\u00a7a" + XP));                 // 17
                JsonObject args = new JsonObject();
                args.addProperty("game", "SUPERPAIRS");
                args.addProperty("clicks", 80);
                args.add("layout", a);
                JsonObject st = c.hx().call("menu.experiment", args).getAsJsonObject();
                MenuKit.awaitScreen(c, st.get("title").getAsString(), 100);
                int waited = 0;
                while (waited < 1800 && state(c).getAsJsonArray("claimed").size() < 4
                        && !state(c).get("phase").getAsString().equals("OVER")) {
                    c.ctx().waitTicks(10);
                    waited += 10;
                }
                c.ctx().waitTicks(240);
                JsonObject end = state(c);
                List<String> order = new ArrayList<>();
                String powerupName = null;
                int powerupClaims = 0;
                for (var el : end.getAsJsonArray("claimed")) {
                    JsonObject cl = el.getAsJsonObject();
                    String n = plain(cl.get("name").getAsString());
                    order.add(n);
                    if (cl.get("viaPowerup").getAsBoolean()) {
                        powerupName = n;
                        powerupClaims++;
                    }
                }
                c.note(label + ": claimed " + order + ", powerup took " + powerupName + ", game "
                        + (end.get("phase").getAsString().equals("OVER") ? "over" : "still open"));
                java.util.Set<String> kinds = new java.util.TreeSet<>(order);
                if (order.size() != 4 || !kinds.equals(new java.util.TreeSet<>(List.of(SERUM, TITANIC, BOOK, XP)))) {
                    problems.add(label + ": expected the four pairs claimed once each, got " + order);
                }
                if (powerupClaims != 1) {
                    problems.add(label + ": the powerup claimed " + powerupClaims + " pair(s), expected exactly 1 " + order);
                } else if (!expectPowerup.equals(powerupName)) {
                    problems.add(label + ": the powerup's matched click landed on " + powerupName + ", expected " + expectPowerup);
                }
            } finally {
                MenuKit.reset(c);
            }
        }
        c.check(problems.isEmpty(), String.join(" | ", problems));
    }

    static Object solverObj() {
        return Mod.field(FEATURE, "SOLVER");
    }

    static JsonObject state(Session c) {
        return c.hx().call("menu.experiment.state").getAsJsonObject();
    }

    static List<Integer> seq(JsonObject st) {
        List<Integer> out = new ArrayList<>();
        st.getAsJsonArray("sequence").forEach(e -> out.add(e.getAsInt()));
        return out;
    }

    /** Solver only (both jars): the human plays from the server's own sequence; the solver must have learned it. */
    static void solver(Session c, String game) throws Exception {
        MenuKit.reset(c);
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set(CONFIG, "Enabled", true).set(CONFIG, "AutonomousMode", false);
            JsonObject st = c.hx().call("menu.experiment", "game", game, "seed", 21, "rounds", 3, "watch", 8, "hold", 6)
                    .getAsJsonObject();
            MenuKit.awaitScreen(c, st.get("title").getAsString(), 100);
            List<String> notes = new ArrayList<>();
            for (int round = 1; round <= 3; round++) {
                int r = round;
                c.waitUntil("round " + r + " to reach the player's turn", mc -> {
                    JsonObject now = state(c);
                    return now.get("round").getAsInt() == r && now.get("phase").getAsString().equals("TURN");
                }, 200);
                c.ctx().waitTicks(3);
                List<Integer> server = seq(state(c));
                Object learned = c.onClient(mc -> game.equals("CHRONOMATRON")
                        ? new ArrayList<>((List<?>) Mod.field(solverObj(), "chronomatron"))
                        : new java.util.TreeMap<>((Map<?, ?>) Mod.field(solverObj(), "ultrasequencer")));
                List<Integer> learnedList = new ArrayList<>();
                if (learned instanceof List<?> l) {
                    l.forEach(x -> learnedList.add((Integer) x));
                } else {
                    ((Map<?, ?>) learned).values().forEach(x -> learnedList.add((Integer) x));
                }
                c.check(learnedList.equals(server), "round " + r + ": solver learned " + learnedList
                        + " but the server's sequence is " + server);
                notes.add("r" + r + " " + server);
                for (int slot : server) {
                    MenuKit.click(c, slot, 0, ContainerInput.PICKUP);
                    c.ctx().waitTicks(3);
                }
            }
            JsonObject over = MenuKit.awaitEvent(c, "experiment.over", 60);
            c.check(over.get("reason").getAsString().equals("max rounds"), "game ended early: " + over);
            // The human's PICKUP predicts the note into the cursor; Click Protection (on by default, solver-only mode)
            // clears it with PICKUP at slot -999 (ExperimentsFeature.java:779-783). Anything else is an auto click.
            long clears = c.events("container.click").stream().filter(e -> e.get("slot").getAsInt() == -999).count();
            long auto = c.events("container.click").stream().filter(e -> e.get("slot").getAsInt() != -999).count()
                    - over.get("clicks").getAsInt();
            c.check(auto == 0, auto + " click(s) besides the human's with Auto E-Table off");
            c.note(game + " solver learned every round's sequence: " + String.join("; ", notes) + "; " + clears
                    + " cursor clear(s) at slot -999 by Click Protection, 0 auto clicks");
        } finally {
            MenuKit.reset(c);
        }
    }

    static void superpairsSolver(Session c) throws Exception {
        MenuKit.reset(c);
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set(CONFIG, "Enabled", true).set(CONFIG, "AutonomousMode", false).set(CONFIG, "SuperpairsEnabled", true);
            JsonObject st = c.hx().call("menu.experiment", "game", "SUPERPAIRS", "seed", 23, "pairs", 3, "clicks", 20)
                    .getAsJsonObject();
            MenuKit.awaitScreen(c, st.get("title").getAsString(), 100);
            c.ctx().waitTicks(5);
            // Reveal every tile once, two at a time, like a player exploring; the solver should remember them all.
            for (int slot = 9; slot <= 14; slot++) {
                MenuKit.click(c, slot, 0, ContainerInput.PICKUP);
                c.ctx().waitTicks(4);
                if ((slot - 9) % 2 == 1) {
                    c.ctx().waitTicks(14);    // the server re-covers a non-matching pair after 10 ticks
                }
            }
            int known = c.onClient(mc -> ((Map<?, ?>) Mod.field(solverObj(), "knownSuperpairsCells")).size());
            String names = c.onClient(mc -> String.valueOf(Mod.field(solverObj(), "knownSuperpairsCells")));
            JsonObject now = state(c);
            int pairsFound = now.get("pairsFound").getAsInt();
            c.check(known >= 6 - 2 * pairsFound, "the solver remembers " + known + " revealed tile(s) of 6 ("
                    + pairsFound + " pair(s) matched by chance): " + names);
            c.note("Superpairs: revealed 6 tiles by hand, solver remembers " + known + "; " + pairsFound
                    + " pair(s) matched by the human's order");
        } finally {
            MenuKit.reset(c);
        }
    }

    /**
     * 2778-menu-exp-superpairs-highlight-switch (mod sweep-fix-1021, item 5; killer560, 2026-10-21): the Superpairs
     * highlights follow Auto E-Table's Auto-Solve Superpairs switch. On a live board, with the solver and Auto E-Table on
     * (not armed): switch on, the highlight path draws frames; switch off, it draws none and the skip path counts them
     * instead. With Auto E-Table off that switch is not shown, so the highlights draw again (tooltip-truth-1223). A legit
     * jar has neither, so there they draw either way.
     */
    static void superpairsHighlightSwitch(Session c) throws Exception {
        MenuKit.reset(c);
        boolean cheat = c.onClient(mc -> (Boolean) Mod.field("BuildVariant", "CHEAT_FEATURES_ENABLED"));
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set(CONFIG, "Enabled", true).set(CONFIG, "AutonomousMode", true).set(CONFIG, "SuperpairsEnabled", true);
            c.ctx().runOnClient(mc -> Mod.setField(FEATURE, "armed", false));
            JsonObject st = c.hx().call("menu.experiment", "game", "SUPERPAIRS", "seed", 29, "pairs", 3, "clicks", 20)
                    .getAsJsonObject();
            MenuKit.awaitScreen(c, st.get("title").getAsString(), 100);
            c.ctx().waitTicks(5);
            MenuKit.click(c, 9, 0, ContainerInput.PICKUP);
            c.ctx().waitTicks(10);

            long drawn0 = frames(c, "superpairsHighlightFrames");
            long hidden0 = frames(c, "superpairsHighlightsHiddenFrames");
            c.ctx().waitTicks(20);
            long drawnOn = frames(c, "superpairsHighlightFrames") - drawn0;
            long hiddenOn = frames(c, "superpairsHighlightsHiddenFrames") - hidden0;
            c.check(drawnOn > 0, "control: switch on, the Superpairs highlights drew no frame in 20 ticks");
            c.check(hiddenOn == 0, "switch on, yet " + hiddenOn + " frame(s) skipped the highlights");

            c.onClient(mc -> Mod.call(Mod.cfg(CONFIG), "setSuperpairsEnabled", false));
            c.ctx().waitTicks(2);
            long drawn1 = frames(c, "superpairsHighlightFrames");
            long hidden1 = frames(c, "superpairsHighlightsHiddenFrames");
            c.ctx().waitTicks(20);
            long drawnOff = frames(c, "superpairsHighlightFrames") - drawn1;
            long hiddenOff = frames(c, "superpairsHighlightsHiddenFrames") - hidden1;
            if (cheat) {
                c.check(drawnOff == 0, "switch off, yet the Superpairs highlights drew " + drawnOff + " frame(s)");
                c.check(hiddenOff > 0, "switch off, the skip path never ran (the board was not being drawn?)");
                c.onClient(mc -> Mod.call(Mod.cfg(CONFIG), "setAutonomousMode", false));
                c.ctx().waitTicks(2);
                long drawn2 = frames(c, "superpairsHighlightFrames");
                c.ctx().waitTicks(20);
                long parentOff = frames(c, "superpairsHighlightFrames") - drawn2;
                c.check(parentOff > 0, "Auto E-Table off, yet its hidden Auto-Solve Superpairs switch still hides the highlights");
                c.note("Auto E-Table off with the switch off: drew " + parentOff + " highlight frame(s)");
            } else {
                c.check(drawnOff > 0, "legit jar (no switch): the highlights must still draw, drew " + drawnOff);
            }
            c.note((cheat ? "cheat" : "legit") + " jar: switch on drew " + drawnOn + " highlight frame(s); switch off drew "
                    + drawnOff + ", skipped " + hiddenOff);
        } finally {
            MenuKit.reset(c);
        }
    }

    private static long frames(Session c, String field) {
        return c.onClient(mc -> ((Number) Mod.field(FEATURE, field)).longValue());
    }

    static AutoCloseable autoConfig(Session c, MenuKit.Cfg cfg) {
        cfg.set(CONFIG, "Enabled", true).set(CONFIG, "AutonomousMode", true).set(CONFIG, "SuperpairsEnabled", true)
                .set(CONFIG, "DelayMs", 150).set(CONFIG, "FirstClickDelayMs", 300).set(CONFIG, "RandomDelayMaxMs", 0)
                .set(CONFIG, "StopStrategy", Mod.enumValue("experiments.ExperimentStopStrategy", "MAX_XP"))
                .set(CONFIG, "BlockInputEnabled", false);
        c.ctx().runOnClient(mc -> Mod.setField(FEATURE, "armed", true));
        return () -> c.ctx().runOnClient(mc -> Mod.setField(FEATURE, "armed", false));
    }

    /** Auto E-Table on one game: plays to the server's end with no wrong click on cheat; clicks nothing on legit. */
    static void auto(Session c, String game) throws Exception {
        MenuKit.reset(c);
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c); AutoCloseable armed = autoConfig(c, cfg)) {
            boolean on = c.onClient(mc -> (Boolean) Mod.get(CONFIG, "isAutonomousMode"));
            JsonObject st = c.hx().call("menu.experiment", "game", game, "seed", 31, "rounds", 3, "watch", 8,
                    "hold", 6, "pairs", 3, "clicks", 30).getAsJsonObject();
            MenuKit.awaitScreen(c, st.get("title").getAsString(), 100);
            if (!MenuKit.cheat()) {
                c.check(!on, "legit jar: isAutonomousMode() is true");
                c.ctx().waitTicks(160);
                int clicks = c.events("container.click").size();
                c.check(clicks == 0, "legit jar sent " + clicks + " experiment click(s) with Auto E-Table on and armed");
                c.skipLegit("legit jar: Auto E-Table set ON + armed, getter " + on + ", 0 clicks in 160 ticks of " + game);
                return;
            }
            c.check(on, "cheat jar: isAutonomousMode() is false after setAutonomousMode(true)");
            JsonObject over = MenuKit.awaitEvent(c, "experiment.over", 1200);
            String reason = over.get("reason").getAsString();
            String expect = game.equals("SUPERPAIRS") ? "all pairs" : "max rounds";
            c.note("Auto " + game + ": " + reason + " after round " + over.get("round") + ", " + over.get("clicks")
                    + " clicks, " + over.get("wrong") + " wrong, " + over.get("clicksDuringWatch")
                    + " during the watch phase; " + MenuKit.cadence(c));
            c.check(reason.equals(expect), "the game ended with '" + reason + "', expected '" + expect + "': " + over);
            c.check(over.get("clicksDuringWatch").getAsInt() == 0, "clicked while the server was still showing the pattern");
            c.check(MenuKit.maxPerTick(MenuKit.clicksPerTick(c)) <= 1, "more than one click in a tick");
        } finally {
            MenuKit.reset(c);
        }
    }

    /**
     * Stop At Max Clicks leaves the moment the target round is accepted (killer560, 2026-10-27: "every time after
     * getting its 9th click it'll wait for the full 10th to go off for chronomatron then it'll exit, every time it
     * says 10/9"). The server plays up to 6 rounds; the target is 3 (what the "Chain of N" lore would have set). The
     * screen must close within a few ticks of the click that completes the target round, before the next sequence has
     * finished playing (4+ notes x 8 ticks), with no click in the next round, and the rounds counter must read the
     * target. Ultrasequencer keeps its one-fewer rule (its sequence is shown whole when the next round starts).
     */
    static void stopAtTarget(Session c, String game) throws Exception {
        MenuKit.reset(c);
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c); AutoCloseable armed = autoConfig(c, cfg)) {
            if (!MenuKit.cheat()) {
                c.skipLegit("legit jar: Auto E-Table is cheat-only (223/224 cover the no-click check)");
                return;
            }
            final int target = 3;
            cfg.set(CONFIG, "StopStrategy", Mod.enumValue("experiments.ExperimentStopStrategy", "MAX_CLICKS"))
                    .set(CONFIG, "ProfitTrackerEnabled", true).set(CONFIG, "NotifyMaxClicksReached", true);
            JsonObject st = c.hx().call("menu.experiment", "game", game, "seed", 41, "rounds", 6, "watch", 8, "hold", 6)
                    .getAsJsonObject();
            MenuKit.awaitScreen(c, st.get("title").getAsString(), 100);
            c.ctx().waitTicks(2);
            // What the navigator would have read off "Chain of 3:" / "Series of 3:" on the stakes screen.
            c.ctx().runOnClient(mc -> Mod.setField(FEATURE, "activeRoundsNeeded", target));
            JsonObject close = MenuKit.awaitEvent(c, "container.close", 1200);
            c.ctx().waitTicks(4);
            List<JsonObject> rounds = c.events("experiment.round");
            List<JsonObject> clicks = c.events("container.click");
            long closeTick = close.get("tick").getAsLong();
            int completed = rounds.size();
            // Ultrasequencer: the sim's round r shows r+1 numbers and the mod stops once a series of `target` is shown,
            // so round target-2 is the last one played (its rule, unchanged here).
            int expectCompleted = game.equals("CHRONOMATRON") ? target : target - 2;
            long lastRoundTick = rounds.isEmpty() ? -1 : rounds.get(rounds.size() - 1).get("tick").getAsLong();
            long lastClickTick = clicks.isEmpty() ? -1 : clicks.get(clicks.size() - 1).get("tick").getAsLong();
            long clicksAfterRound = clicks.stream().filter(e -> e.get("tick").getAsLong() > lastRoundTick).count();
            JsonObject now = state(c);
            Object pending = c.onClient(mc -> Mod.field(PROFIT, "pending"));
            int reached = pending == null ? -1 : c.onClient(mc -> ((Number) Mod.field(pending, "roundsReached")).intValue());
            int chain = c.onClient(mc -> ((Number) Mod.call(solverObj(), "currentChainLength")).intValue());
            c.note(game + ": " + completed + " round(s) completed, last accepted click tick " + lastRoundTick
                    + ", close tick " + closeTick + " (" + (closeTick - lastRoundTick) + " ticks later), server then at round "
                    + now.get("round") + " phase " + now.get("phase") + ", " + now.get("wrong") + " wrong, "
                    + now.get("clicksDuringWatch") + " during watch, " + clicksAfterRound + " click(s) after the last round; "
                    + "counter " + reached + "/" + target + ", solver chain " + chain + "; " + MenuKit.cadence(c));
            c.check(completed == expectCompleted, completed + " round(s) completed, expected " + expectCompleted);
            c.check(lastRoundTick >= 0 && closeTick - lastRoundTick <= 4, "closed " + (closeTick - lastRoundTick)
                    + " ticks after the last accepted click (want <= 4)");
            c.check(clicksAfterRound == 0, clicksAfterRound + " click(s) sent in the next round");
            c.check(lastClickTick == lastRoundTick, "a click after the last completed round (tick " + lastClickTick + ")");
            c.check(now.get("wrong").getAsInt() == 0 && now.get("clicksDuringWatch").getAsInt() == 0, "wrong/watch clicks: " + now);
            if (game.equals("CHRONOMATRON")) {
                c.check(reached == target, "rounds counter reads " + reached + "/" + target);
            }
            c.check(MenuKit.maxPerTick(MenuKit.clicksPerTick(c)) <= 1, "more than one click in a tick");
        } finally {
            MenuKit.reset(c);
        }
    }

    private static final String[] TIERS = {"Metaphysical", "Transcendent", "Supreme", "Grand", "High", "Beginner"};
    private static final int[] TIER_SLOTS = {10, 11, 12, 19, 20, 21};

    private static JsonObject stakesItem(int rank, String lock) {
        String lore = lock == null ? "[\"\u00a77Costs 5 XP Levels\"]" : "[\"" + lock + "\"]";
        return MenuKit.obj("{\"item\":\"minecraft:lime_terracotta\",\"name\":\"§a" + TIERS[rank] + "\",\"lore\":" + lore + "}");
    }

    /** One Superpairs stakes screen, played by the autonomous run: the slot it clicks (-1: none) and its pick log line. */
    private static String stakesRun(Session c, String late, String... locks) throws Exception {
        MenuKit.reset(c);
        int before = c.events("container.click").size();
        long mark = dev.testkit.gametest.LogTap.mark();
        JsonObject slots = new JsonObject();
        JsonObject on = new JsonObject();
        for (int i = 0; i < TIERS.length; i++) {
            if (late.contains(TIERS[i])) continue;
            slots.add(String.valueOf(TIER_SLOTS[i]), stakesItem(i, locks[i]));
        }
        for (int slot : TIER_SLOTS) on.add(String.valueOf(slot), MenuKit.obj("{\"close\":true}"));
        JsonObject spec = MenuKit.obj("{\"title\":\"Superpairs ➜ Stakes\",\"rows\":6,\"fill\":true}");
        spec.add("slots", slots);
        spec.add("on", on);
        MenuKit.show(c, spec);
        c.ctx().waitTicks(5);
        // The tiers that "arrive late" come in one by one during the first second, like a server still sending the menu.
        for (int i = 0; i < TIERS.length; i++) {
            if (!late.contains(TIERS[i])) continue;
            JsonObject a = new JsonObject();
            a.addProperty("slot", TIER_SLOTS[i]);
            a.add("item", stakesItem(i, locks[i]));
            c.hx().call("menu.set", a);
            c.ctx().waitTicks(3);
        }
        c.waitUntil("a click on a stakes tier", mc -> c.events("container.click").size() > before, 400);
        int slot = c.events("container.click").get(before).get("slot").getAsInt();
        String line = dev.testkit.gametest.LogTap.since(mark).stream().filter(l -> l.contains("options [")).findFirst().orElse("(no pick line)");
        return slot + "|" + line;
    }

    /** The stakes pick (killer560 11-24: Superpairs started on Grand): the top open tier, a late-loading menu waited for,
     *  every tier's state written in one log line. */
    static void superpairsStakes(Session c) throws Exception {
        if (!MenuKit.cheat()) {
            c.skipLegit("legit jar: Auto E-Table's stakes pick is cheat-only");
            return;
        }
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c); AutoCloseable armed = autoConfig(c, cfg)) {
            // The Guardian swap (on by default) holds all navigation until it has run (as in 226): off, or no tier is ever clicked.
            cfg.set(CONFIG, "AutoSwapGuardianPet", false);
            String[] open = new String[6];
            String r = stakesRun(c, "", open);
            c.check(r.startsWith("10|") && r.contains("picked Metaphysical"), "all open: " + r);
            String late = stakesRun(c, "Metaphysical,Transcendent,Supreme", open);
            c.check(late.startsWith("10|") && late.contains("picked Metaphysical"), "top three tiers arriving late: " + late);
            String[] locked = {"§cEnchanting level too low!", "§cNot enough experience!", null, null, null, null};
            // Max Titanic Price 0 (never buy): a stake locked by XP stops the run with a chat line and plays no lower one
            // (killer560 11-24: Auto E-Table ran the wrong experiment). The default is 1,000,000 since then.
            cfg.set(CONFIG, "TitanicMaxPriceCoins", 0.0);
            String b = stakesNoClick(c, locked);
            c.check(b.startsWith("0|") && b.contains("Max Titanic Price is 0"), "two locked, price 0: " + b);
            cfg.set(CONFIG, "TitanicMaxPriceCoins", 1_000_000.0);
            String b2 = stakesNoClick(c, locked);
            c.check(b2.startsWith("0|") && !b2.contains("Max Titanic Price is 0"), "two locked, price 1,000,000: " + b2);
            // The Bottles screen: a Titanic under the limit is clicked (slot 11), one over it is not.
            String buy = bottlesRun(c, "500,000.0");
            c.check(buy.equals("11"), "Titanic at 500,000 with a limit of 1,000,000: clicked slot " + buy);
            String dear = bottlesRun(c, "2,500,000.0");
            c.check(dear.equals("none"), "Titanic at 2,500,000 over the limit: clicked slot " + dear);
            c.note("stakes picks: " + r + " / " + late + " / " + b + " / " + b2 + " / bottles " + buy + " " + dear);
        }
    }

    /** A stakes screen with some tiers locked, played by the run: the tier clicks in 80 ticks and the chat lines. */
    private static String stakesNoClick(Session c, String... locks) throws Exception {
        MenuKit.reset(c);
        c.ctx().runOnClient(mc -> Mod.setField(FEATURE, "armed", true)); // a stop disarms the run
        int before = c.events("container.click").size();
        long mark = dev.testkit.gametest.LogTap.mark();
        JsonObject slots = new JsonObject();
        for (int i = 0; i < TIERS.length; i++) slots.add(String.valueOf(TIER_SLOTS[i]), stakesItem(i, locks[i]));
        JsonObject spec = MenuKit.obj("{\"title\":\"Superpairs ➜ Stakes\",\"rows\":6,\"fill\":true}");
        spec.add("slots", slots);
        MenuKit.show(c, spec);
        c.ctx().waitTicks(80);
        long tierClicks = c.events("container.click").stream().skip(before)
                .filter(e -> java.util.Arrays.stream(TIER_SLOTS).anyMatch(s -> s == e.get("slot").getAsInt())).count();
        String chat = dev.testkit.gametest.LogTap.since(mark).stream().filter(l -> l.contains("[CHAT]") && l.contains("Experiment Table automation"))
                .findFirst().orElse("(no stop line)");
        return tierClicks + "|" + chat;
    }

    /** The Bottles of Enchanting screen with one Titanic at the given Bazaar price: the slot the run clicks, or "none". */
    private static String bottlesRun(Session c, String price) throws Exception {
        MenuKit.reset(c);
        c.ctx().runOnClient(mc -> Mod.setField(FEATURE, "armed", true));
        int before = c.events("container.click").size();
        JsonObject slots = new JsonObject();
        slots.add("11", MenuKit.obj("{\"item\":\"minecraft:experience_bottle\",\"name\":\"§dTitanic Experience Bottle\","
                + "\"lore\":[\"§7Bazaar Price: §6" + price + " Coins\",\"§eClick to buy now!\"]}"));
        JsonObject on = new JsonObject();
        on.add("11", MenuKit.obj("{\"close\":true}"));
        JsonObject spec = MenuKit.obj("{\"title\":\"Bottles of Enchanting\",\"rows\":6,\"fill\":true}");
        spec.add("slots", slots);
        spec.add("on", on);
        MenuKit.show(c, spec);
        c.ctx().waitTicks(80);
        return c.events("container.click").stream().skip(before).map(e -> e.get("slot").getAsString()).findFirst().orElse("none");
    }

    /** Auto E-Table end to end: main menu -> stakes -> game -> reward screen -> claim, all by the mod. */
    static void etableLoop(Session c) throws Exception {
        MenuKit.reset(c);
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c); AutoCloseable armed = autoConfig(c, cfg)) {
            // The Guardian swap (on by default since 2026-10-04) closes the table and sends /pets before the first
            // game; it has its own case (228). Off here, or this loop waits on a Pets menu that never opens.
            cfg.set(CONFIG, "ProfitTrackerEnabled", true).set(CONFIG, "AutoSwapGuardianPet", false);
            if (!MenuKit.cheat()) {
                c.skipLegit("legit jar: the navigate/claim loop is cheat-only (covered by 223-225's no-click check)");
                return;
            }
            c.ctx().runOnClient(mc -> Mod.staticCall(PROFIT, "reset"));
            JsonObject main = MenuKit.menu("menus.experimentation-table");
            MenuKit.show(c, main);
            JsonObject done = MenuKit.awaitEvent(c, "experiment.over", 1600);
            c.waitUntil("the claim click on the reward screen", mc -> c.events("menu.action").stream()
                    .anyMatch(e -> e.getAsJsonObject("action").has("chat")), 400);
            List<String> path = new ArrayList<>();
            c.events("menu.opened").forEach(e -> path.add(e.get("title").getAsString()));
            c.check(path.size() >= 4 && path.get(0).equals("Experimentation Table") && path.contains("Chronomatron ➜ Stakes")
                    && path.contains("Chronomatron (High)") && path.contains("Experiment Over"), "menus opened: " + path);
            c.waitUntil("the profit tracker to commit the claim", mc ->
                    ((Number) Mod.staticCall(PROFIT, "getTotalSessions")).intValue() >= 1, 200);
            long xp = c.onClient(mc -> ((Number) Mod.staticCall(PROFIT, "getTotalXp")).longValue());
            c.check(xp == 30_000, "profit tracker XP " + xp + ", the reward lore says +30k Enchanting Exp");
            c.note("Auto E-Table loop: " + String.join(" -> ", path) + "; game " + done.get("reason") + " in "
                    + done.get("clicks") + " clicks; claimed; profit tracker XP " + xp);
        } finally {
            MenuKit.reset(c);
        }
    }

    /**
     * Auto E-Table's Guardian swap (cheat): on the armed table it closes the table, sends /pets, and clicks the first
     * Guardian in the Pets menu - never the other pet. The reopen afterwards right-clicks the remembered table
     * entity, which a pushed menu does not have, so this stops at the click.
     */
    static void guardianSwap(Session c) throws Exception {
        MenuKit.reset(c);
        if (!MenuKit.cheat()) {
            c.skipLegit("legit jar: the Guardian swap is part of Auto E-Table, cheat-only");
            return;
        }
        JsonObject pets = MenuKit.obj("{\"title\":\"Pets\",\"rows\":6,\"fill\":true,\"slots\":{"
                + "\"10\":\"minecraft:player_head[custom_name=[{text:\\\"[Lvl 100] \\\",color:\\\"gray\\\",italic:false},"
                + "{text:\\\"Golden Dragon\\\",color:\\\"gold\\\",italic:false}],lore=[{text:\\\"Left-click to summon!\\\",italic:false}]]\","
                + "\"11\":\"minecraft:player_head[custom_name=[{text:\\\"[Lvl 100] \\\",color:\\\"gray\\\",italic:false},"
                + "{text:\\\"Guardian\\\",color:\\\"gold\\\",italic:false}],lore=[{text:\\\"Left-click to summon!\\\",italic:false}]]\"},"
                + "\"on\":{\"11\":{\"close\":true}}}");
        c.hx().call("menu.onCommand", "name", "pets", "menu", pets);
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c); AutoCloseable armed = autoConfig(c, cfg)) {
            cfg.set(CONFIG, "AutoSwapGuardianPet", true);
            c.ctx().runOnClient(mc -> Mod.call(Mod.field(FEATURE, "GUARDIAN_SWAPPER"), "reset"));
            MenuKit.show(c, MenuKit.menu("menus.experimentation-table"));
            MenuKit.awaitScreen(c, "Experimentation Table", 100);
            c.waitUntil("a click on the Guardian (slot 11)", mc -> c.events("container.click").stream()
                    .anyMatch(e -> e.get("slot").getAsInt() == 11), 400);
            c.check(c.commands().contains("pets"), "no /pets command: " + c.commands());
            long wrong = c.events("container.click").stream().filter(e -> e.get("slot").getAsInt() == 10).count();
            c.check(wrong == 0, wrong + " click(s) on the Golden Dragon (slot 10), which is not a Guardian");
            List<String> opened = new ArrayList<>();
            c.events("menu.opened").forEach(e -> opened.add(e.get("title").getAsString()));
            c.check(opened.contains("Pets"), "the Pets menu never opened: " + opened);
            boolean pending = c.onClient(mc -> (Boolean) Mod.call(Mod.field(FEATURE, "GUARDIAN_SWAPPER"), "isPending"));
            c.note("Guardian swap: /pets sent, menus " + opened + ", clicked slot 11 (Guardian), 0 clicks on slot 10; "
                    + "swap still pending afterwards: " + pending);
            // A /pets that opens nothing (Hypixel dropping or rate-limiting it): the table is already closed, so the
            // swap must give up on its own rather than hold the run forever.
            MenuKit.reset(c);
            c.hx().call("menu.onCommand", "name", "pets", "menu", null);
            c.ctx().runOnClient(mc -> Mod.call(Mod.field(FEATURE, "GUARDIAN_SWAPPER"), "reset"));
            long petsBefore = c.commands().stream().filter("pets"::equals).count();
            MenuKit.show(c, MenuKit.menu("menus.experimentation-table"));
            MenuKit.awaitScreen(c, "Experimentation Table", 100);
            c.waitUntil("a second /pets", mc -> c.commands().stream().filter("pets"::equals).count() > petsBefore, 200);
            long sentAt = System.currentTimeMillis();
            c.waitUntil("the swap to give up on a Pets menu that never opens", mc ->
                    !(Boolean) Mod.call(Mod.field(FEATURE, "GUARDIAN_SWAPPER"), "isPending"), 400);
            c.note("no Pets menu: the swap gave up " + (System.currentTimeMillis() - sentAt) + " ms after /pets");
        } finally {
            c.hx().call("menu.onCommand", "name", "pets", "menu", null);
            MenuKit.reset(c);
        }
    }

    /** Profit tracker (both jars): a puzzle screen, the reward screen, the claim chat -> one session, +30k XP. */
    static void profit(Session c) throws Exception {
        MenuKit.reset(c);
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set(CONFIG, "ProfitTrackerEnabled", true).set(CONFIG, "AutonomousMode", false);
            c.ctx().runOnClient(mc -> Mod.staticCall(PROFIT, "reset"));
            JsonObject puzzle = MenuKit.obj("{\"title\":\"Chronomatron (High)\",\"rows\":6,\"fill\":true}");
            MenuKit.show(c, puzzle);
            MenuKit.awaitScreen(c, "Chronomatron (High)", 100);
            c.ctx().waitTicks(10);
            JsonObject over = MenuKit.menu("menus.experiment-over-chronomatron");
            MenuKit.show(c, over);
            MenuKit.awaitScreen(c, "Experiment Over", 100);
            c.ctx().waitTicks(10);
            MenuKit.click(c, 22, 0, ContainerInput.PICKUP);
            c.waitUntil("one profit session", mc -> ((Number) Mod.staticCall(PROFIT, "getTotalSessions")).intValue() == 1, 100);
            long xp = c.onClient(mc -> ((Number) Mod.staticCall(PROFIT, "getTotalXp")).longValue());
            Object summary = c.onClient(mc -> Mod.staticCall(PROFIT, "getLastSummary"));
            c.check(xp == 30_000, "getTotalXp " + xp + " after a +30k Enchanting Exp claim");
            c.note("profit tracker: 1 session, XP " + xp + ", summary " + summary);
        } finally {
            MenuKit.reset(c);
            c.ctx().runOnClient(mc -> Mod.staticCall(PROFIT, "reset"));
        }
    }
}
