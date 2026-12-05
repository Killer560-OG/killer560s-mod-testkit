package dev.testkit.gametest.menu;

import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.gametest.ui.Frames;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.Screen;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;

/**
 * killer560 (acctban-1201): "in the swap accounts, make a second section for banned accounts, and if you log into one,
 * it should automatically update how long until it is unbanned." Fake accounts; Hypixel's own ban texts go through the
 * mod's parser and store with an injected clock: a temporary ban (29d 23h 59m 58s), a permanent one and a short one
 * (1h 2m 3s). The Banned section lists them under the normal rows with the time left, the short one moves back when the
 * clock passes its end, a repeat message updates the time, and a right-click on the permanent one clears it.
 */
final class AcctBan1201Cases {

    private AcctBan1201Cases() {
    }

    static void register(Session s) {
        MenuSuite.test(s, "1201-menu-acctban-section", AcctBan1201Cases::section);
    }

    private static List<String> order(Session c, Screen s) {
        List<String> known = Arrays.asList(SwapAccountsCases.NAMES);
        List<int[]> ys = new ArrayList<>();
        List<String> names = new ArrayList<>();
        c.onClient(mc -> {
            for (AbstractWidget w : Frames.widgets(s)) {
                String n = SocialCases.plain(w);
                if (known.contains(n)) {
                    ys.add(new int[]{w.getY(), names.size()});
                    names.add(n);
                }
            }
            return null;
        });
        ys.sort(java.util.Comparator.comparingInt(a -> a[0]));
        List<String> out = new ArrayList<>();
        for (int[] y : ys) {
            out.add(names.get(y[1]));
        }
        return out;
    }

    private static void ban(Session c, int account, String message) {
        c.ctx().runOnClient(mc -> Mod.staticCall("accounts.core.SharedBanStatusStore", "recordStatus",
                SwapAccountsCases.uuidOf(account),
                Mod.staticCall("accounts.core.HypixelBanStatus", "fromKickMessage", message)));
    }

    private static List<String> expectOrder(Session c, List<String> fails, String what, int... banned) {
        List<String> want = new ArrayList<>();
        List<String> tail = new ArrayList<>();
        outer:
        for (int i = 0; i < SwapAccountsCases.NAMES.length; i++) {
            for (int b : banned) {
                if (b == i) {
                    continue outer;
                }
            }
            want.add(SwapAccountsCases.NAMES[i]);
        }
        for (int b : banned) {
            tail.add(SwapAccountsCases.NAMES[b]);
        }
        want.addAll(tail);
        return want;
    }

    static void section(Session c) throws Exception {
        List<String> fails = new ArrayList<>();
        Path store = ((Path) Mod.staticCall("accounts.core.LauncherAccounts", "sharedDir")).resolve("ban-status.json");
        String before = Files.exists(store) ? Files.readString(store) : null;
        AtomicLong now = new AtomicLong(System.currentTimeMillis());
        Object realClock = Mod.field("accounts.core.HypixelBanStatus", "clock");
        try (ScreenSweepCases.SweepEnv env = new ScreenSweepCases.SweepEnv(c);
             SwapAccountsCases.Accounts acc = new SwapAccountsCases.Accounts(c)) {
            Files.deleteIfExists(store);
            ScreenSweepCases.menuTheme(c, "AMBER");
            BazaarV3Cases.setWindow(c, 1920, 1080, 2);
            LongSupplier clock = now::get;
            Mod.setField("accounts.core.HypixelBanStatus", "clock", clock);
            ban(c, 6, "You are temporarily banned for 29d 23h 59m 58s from this server!\n\nBan ID: #4A8F12\n");
            ban(c, 7, "You are permanently banned from this server!\n\nBan ID: #BEEF99");
            ban(c, 8, "You are temporarily banned for 1h 2m 3s from this server!");
            Screen s = SwapAccountsCases.open(c);
            c.ctx().waitTicks(10);
            List<String> got = order(c, s);
            List<String> want = expectOrder(c, fails, "start", 6, 7, 8);
            if (!want.equals(got)) {
                fails.add("start: wanted " + want + " but the list reads " + got);
            }
            String shown = String.join(" | ", SwapAccountsCases.allTexts(c, s));
            for (String t : new String[]{"Banned (3)", "29d 23h left", "Banned permanently", "1h 2m left"}) {
                if (!shown.contains(t)) {
                    fails.add("start: the screen never shows '" + t + "': " + shown);
                }
            }
            if (!shown.contains(" AM ") && !shown.contains(" PM ")) {
                fails.add("start: no 12-hour end time (AM/PM) is shown: " + shown);
            }

            // 2 hours later: the short ban has ended and its row is back among the normal ones
            now.addAndGet(2 * 3600_000L);
            c.ctx().waitTicks(45);
            got = order(c, s);
            want = expectOrder(c, fails, "later", 6, 7);
            if (!want.equals(got)) {
                fails.add("after the short ban ended: wanted " + want + " but the list reads " + got);
            }

            // logging into the banned account again and getting the message updates the time (here: shorter)
            ban(c, 6, "You are temporarily banned for 2d 1h 0m 0s from this server!");
            c.ctx().waitTicks(2);
            Screen again = SwapAccountsCases.open(c);
            c.ctx().waitTicks(10);
            String later = String.join(" | ", SwapAccountsCases.allTexts(c, again));
            if (!later.contains("2d 1h left") || later.contains("29d 23h left")) {
                fails.add("a second message did not update the time (wanted 2d 1h left): " + later);
            }

            // a right click on the permanent ban says it is not banned: the row goes back to the normal list
            AbstractWidget perm = SwapAccountsCases.row(c, again, SwapAccountsCases.NAMES[7]);
            c.check(perm != null, "no row for the permanent ban");
            c.onClient(mc -> {
                perm.mouseClicked(new net.minecraft.client.input.MouseButtonEvent(perm.getX() + 60, perm.getY() + perm.getHeight() / 2.0,
                        new net.minecraft.client.input.MouseButtonInfo(dev.testkit.compat.McKeys.mouse(1), 0)), false);
                return null;
            });
            c.ctx().waitTicks(6);
            got = order(c, again);
            want = expectOrder(c, fails, "right-click", 6);
            if (!want.equals(got)) {
                fails.add("after a right click on the permanent ban: wanted " + want + " but the list reads " + got);
            }
            c.note("order after: " + got);
        } finally {
            Mod.setField("accounts.core.HypixelBanStatus", "clock", realClock);
            if (before == null) {
                Files.deleteIfExists(store);
            } else {
                Files.writeString(store, before);
            }
        }
        c.check(fails.isEmpty(), "Swap Accounts Banned section: " + fails);
    }
}
