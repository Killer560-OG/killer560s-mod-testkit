package dev.testkit.gametest.boss;

import com.google.gson.JsonObject;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.Pairs1222;
import dev.testkit.gametest.WireTicks;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;

import net.minecraft.core.BlockPos;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Predicate;

/**
 * The pairs a boss fight can have at once (see {@link Pairs1222}).
 * <ul>
 *   <li>1222-pairs-autoterm-breaker: Terminal Aura opens three terminals and Auto Terminals solves them, a wall Breaker Aura
 *       has picked stands in reach and comes back every ten ticks. The digs stop while a terminal is open and go on after.</li>
 *   <li>1222-pairs-autoterm-blink: one terminal solved while Blink Charge banks, then the shot.</li>
 *   <li>1222-pairs-ap3-autoterm-x, -ap3-breaker-x, -ap3-blink-x: the rows 1203-ap3-openclick-autoterm, 1206-boss-ap3r2-grim and
 *       1027-boss-ap3-blink-combo under the experimental checks.</li>
 * </ul>
 */
final class BossPairs1222Cases {

    private static final String DX = "dungeonextras.DungeonExtrasConfig";
    private static final String STORE = "dungeonextras.BreakerAuraStore";
    private static final Predicate<WireTicks.Sent> CLICK = p -> p.is("click ") && !p.is("click 0 ");
    private static final Predicate<WireTicks.Sent> DIG = p -> p.is("dig START_DESTROY_BLOCK");

    private BossPairs1222Cases() {
    }

    static void register(Session s) {
        if (!Mod.isCheat()) {
            return;
        }
        Pairs1222.both(s, "1222-pairs-autoterm-breaker", c -> terminals(c, true));
        Pairs1222.both(s, "1222-pairs-autoterm-blink", c -> terminals(c, false));
        s.testExpectingFlags("1222-pairs-ap3-autoterm-x", Pairs1222.grim(true, c -> Ap3AuraLook1116Cases.termBeside(c, true)));
        s.test("1222-pairs-ap3-breaker-x", Pairs1222.grim(true, Ap3R3GrimCases::route2));
        s.test("1222-pairs-ap3-blink-x", Pairs1222.grim(true, Ap3BlinkComboBossCases::run));
    }

    private static void terminals(Session c, boolean breaker) throws Exception {
        int x = Ap3TermAuraCases.X, z = Ap3TermAuraCases.Z, g = Ap3TermAuraCases.G;
        String wall = String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:stone_bricks", x + 3, g + 3, z - 3, x + 3, g + 4, z - 2);
        List<BlockPos> picks = new ArrayList<>(BlockPos.betweenClosedStream(x + 3, g + 3, z - 3, x + 3, g + 4, z - 2).map(BlockPos::immutable).toList());
        List<AutoCloseable> undo = new ArrayList<>();
        try {
            c.server().command(String.format(Locale.ROOT, "forceload add %d %d %d %d", x - 8, z - 10, x + 8, z + 8));
            c.server().sync(20);
            c.hx().call("boss.term.build", "x", x, "z", z, "groundY", g);
            c.server().command(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:stone", x - 6, g + 2, z - 9, x + 6, g + 2, z - 2));
            c.server().sync(20);
            TerminalAuraCases.tp(c, x + 0.5, g + 3, z - 1.5, 0f);
            c.hx().sidebar("SKYBLOCK", "The Catac\u00a7combs \u00a77(F7)");
            c.waitUntil("DungeonState F7", mc -> Boolean.TRUE.equals(Mod.staticCall("secrets.DungeonState", "isF7OrM7")), 100);
            c.hx().chat(TerminalAuraCases.GOLDOR);
            c.waitUntil("Floor7Tracker phase P3",
                    mc -> "P3".equals(String.valueOf(Mod.staticCall(TerminalAuraCases.TRACKER, "getPhase"))), 100);
            String ta = TerminalAuraCases.CONFIG, sv = TermCloseCases.SOLVER_CFG;
            for (Object[] k : new Object[][]{{ta, "Enabled", false}, {ta, "Range", 3.0}, {ta, "DelayMs", 50}, {ta, "FovDegrees", 360},
                    {ta, "LeapDelayEnabled", false}, {ta, "TurnToTerminal", true}, {sv, "AutoTerminalsEnabled", true},
                    {sv, "AutoNumbersEnabled", true}, {sv, "BlockInputWhileAutoClicking", false}, {sv, "FirstClickDelayMs", 0}}) {
                undo.add(c.onClient(mc -> Mod.with((String) k[0], (String) k[1], k[2])));
            }
            if (!breaker) { // clicks apart, so the bank has withheld ticks before each
                for (String k : new String[]{"AutoClickMinDelayMs", "AutoClickMaxDelayMs"}) {
                    undo.add(c.onClient(mc -> Mod.with(sv, k, 250)));
                }
            }
            if (breaker) {
                c.server().command("item replace entity @p hotbar.2 with " + Ap3R3GrimCases.BREAKER);
                c.server().command(wall);
                c.server().sync(20);
                for (Object[] k : new Object[][]{{"MultiBreak", false}, {"BurstMultiBreak", false}, {"SwapDelayTicks", 1}, {"ZeroPing", true},
                        {"AutoSwap", true}, {"Reach", 4.5}, {"Enabled", true}}) {
                    undo.add(c.onClient(mc -> Mod.with(DX, "BreakerAura" + k[0], k[1])));
                }
                undo.add(() -> c.onClient(mc -> Mod.call(Mod.staticCall(STORE, "getInstance"), "clear")));
                c.onClient(mc -> {
                    Object store = Mod.staticCall(STORE, "getInstance");
                    Mod.call(store, "clear");
                    picks.forEach(p -> Mod.call(store, "addPick", WireTicks.at(p)));
                    return null;
                });
            } else {
                Pairs1222.charging(c, mc -> McCompat.screen(mc) != null);
            }
            WireTicks.start();
            undo.add(c.onClient(mc -> Mod.with(ta, "Enabled", true)));
            int standing = 0; // ticks a terminal was open with a picked block still standing in reach
            for (int round = 0; round < (breaker ? 3 : 1); round++) {
                JsonObject st = c.hx().call("boss.term.spawn").getAsJsonObject();
                int standId = st.get("standId").getAsInt();
                c.waitUntil("the client to have the terminal stand", mc -> mc.level.getEntity(standId) != null, 200);
                boolean opened = false;
                int shut = 0;
                for (int t = 0; t < 400 && shut < 10; t++) {
                    if (breaker && t % 10 == 0) {
                        c.server().command(wall);
                    }
                    c.ctx().waitTick();
                    boolean[] now = c.onClient(mc -> new boolean[]{McCompat.screen(mc) != null,
                            picks.stream().anyMatch(p -> !mc.level.getBlockState(p).isAir())});
                    opened |= now[0];
                    standing += now[0] && now[1] ? 1 : 0;
                    shut = opened && !now[0] ? shut + 1 : 0;
                    if (shut == 1) {
                        c.hx().call("boss.term.clear"); // solved: gone, or Terminal Aura opens the same one again
                    }
                }
                c.check(shut >= 10, "round " + round + ": the terminal " + (opened ? "never closed" : "never opened") + " (nothing tested)");
            }
            if (breaker) {
                c.ctx().waitTicks(20);
            } else {
                Pairs1222.shoot(c);
            }
            WireTicks.stop();
            List<WireTicks.Sent> wire = WireTicks.packets();
            Set<Integer> clicks = WireTicks.ticks(wire, CLICK);
            c.check(clicks.size() >= 5, "Auto Terminals clicked on only " + clicks.size() + " tick(s) (nothing tested)");
            if (!breaker) {
                Pairs1222.sharedWithBank(c, wire, "Auto Terminals' clicks", CLICK);
                return;
            }
            Set<Integer> digs = WireTicks.ticks(wire, DIG);
            Set<Integer> both = WireTicks.shared(wire, DIG, CLICK);
            int first = clicks.iterator().next(), last = clicks.stream().mapToInt(Integer::intValue).max().orElse(-1);
            long between = digs.stream().filter(t -> t > first && t < last).count(), after = digs.stream().filter(t -> t > last).count();
            c.note("clicks on " + clicks.size() + " tick(s), digs on " + digs.size() + ": " + between + " between the first click and the last,"
                    + " " + after + " after it, both in " + both.size() + "; " + standing + " tick(s) with a terminal open and a picked block standing");
            c.check(between > 0 && after > 0, "Breaker Aura did not dig between the terminals and after them (nothing tested)");
            c.check(standing > 0, "no picked block stood while a terminal was open (nothing tested)");
            c.check(both.isEmpty(), "Breaker Aura dug in the tick of a terminal click: " + both.stream().map(t -> WireTicks.show(wire, t)).toList());
        } finally {
            WireTicks.stop();
            TerminalAuraCases.closeScreen(c);
            if (!breaker) {
                Pairs1222.charging(c, null);
            }
            for (int i = undo.size() - 1; i >= 0; i--) {
                undo.get(i).close();
            }
            c.hx().removeStands();
            c.hx().call("boss.term.clear");
            c.server().command(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:air", x + 3, g + 3, z - 3, x + 3, g + 4, z - 2));
            c.server().command(String.format(Locale.ROOT, "forceload remove %d %d %d %d", x - 8, z - 10, x + 8, z + 8));
            c.hx().sidebarClear();
            c.hx().call("dungeon.tp", "x", -619.5, "y", 151.0, "z", -619.5, "yaw", 0f, "pitch", 0f);
        }
    }
}
