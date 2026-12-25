package dev.testkit.gametest.menu;

import dev.testkit.gametest.hx.HxBlacklist1225Cases;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;

import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 1225-menu-partyfinder-blacklist (mod sweepfeat-blacklist-1225): Player Blacklist in the Party Finder menu. With Party
 * Finder Overlay OFF a party with a listed player is filled red, the reason stands under their name, Hypixel's own lines
 * and the other parties stay as they are, and nobody's stats are looked up. With the overlay ON a party it would call
 * joinable is red as well and the reason follows the player's stats line. Player Blacklist OFF draws none of it.
 */
final class PartyFinderBlacklist1225Cases {

    private static final String PF = PartyFinderStyleCases.CFG;
    private static final String OVERLAY = "partyfinder.PartyFinderOverlay";
    private static final String MARK = "On your blacklist";

    private PartyFinderBlacklist1225Cases() {
    }

    private static void open(Session c) {
        PartyFinderStyleCases.parkCursor(c);
        MenuKit.show(c, PartyFinderStyleCases.menu());
        MenuKit.awaitScreen(c, "Party Finder", 100);
        c.ctx().waitTicks(10);
    }

    private static void enabled(Session c, boolean on) {
        c.ctx().runOnClient(mc -> Mod.call(HxBlacklist1225Cases.cfg(), "setEnabled", on));
        c.ctx().waitTicks(4);
    }

    private static List<String> tip(Session c, int slot) {
        return new ArrayList<>(PartyFinderStatsCases.tooltipText(c, slot));
    }

    /** {green, red} of slots 10 to 13 against {@code base}. */
    private static int[][] fills(Session c, BufferedImage base, String label) {
        BufferedImage now = PartyFinderStyleCases.shot(c, label, null);
        int[][] out = new int[4][];
        for (int i = 0; i < 4; i++) {
            out[i] = PartyFinderStyleCases.greenRed(base, now, PartyFinderStyleCases.slotBox(c, 10 + i));
        }
        return out;
    }

    private static String text(int[][] fills) {
        List<String> out = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            out.add((10 + i) + " green " + fills[i][0] + " red " + fills[i][1]);
        }
        return String.join(", ", out);
    }

    private static boolean red(int[] f) {
        return f[1] > 20 && f[0] == 0;
    }

    private static boolean plain(int[] f) {
        return f[0] == 0 && f[1] == 0;
    }

    static void marks(Session c) throws Exception {
        MenuKit.reset(c);
        byte[][] was = new byte[1][];
        Object role = c.onClient(mc -> Mod.field(OVERLAY, "currentRole"));
        c.ctx().runOnClient(mc -> {
            Mod.setField(OVERLAY, "currentRole", null);
            was[0] = HxBlacklist1225Cases.take(false, false, "latinomommy pulled the boss early", "Erin");
        });
        PartyFinderRelayCases.dropAllWants(c);
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set(PF, "Enabled", false).set(PF, "Tooltip", true).set(PF, "Highlight", true).set(PF, "JoinableColor", 0xFF00FE00)
                    .set(PF, "MemberCount", false).set(PF, "ShowMissing", false).set(PF, "RankNameColors", false)
                    .set(PF, "CompactMode", Mod.enumValue(PF + "$CompactMode", "NONE"));
            open(c);
            BufferedImage base = PartyFinderStyleCases.shot(c, "both-off", null);
            List<String> own = tip(c, 10);
            c.check(own.size() > 8 && own.stream().noneMatch(l -> l.contains(MARK)), "with both features OFF slot 10 reads " + own);

            // Player Blacklist alone.
            enabled(c, true);
            c.waitUntil("slots 10 and 12 to be marked", mc -> {
                boolean[] listed = (boolean[]) Mod.field(OVERLAY, "listed");
                return listed[10] && listed[12];
            }, 60);
            int[][] alone = fills(c, base, "blacklist-only");
            c.check(red(alone[0]) && plain(alone[1]) && red(alone[2]) && plain(alone[3]), "with the overlay OFF: " + text(alone));
            List<String> marked = tip(c, 10);
            int at = indexOf(marked, "latinomommy");
            c.check(at >= 0 && at + 1 < marked.size() && marked.get(at + 1).strip().equals(MARK + ": pulled the boss early"),
                    "the reason is not under latinomommy: " + marked);
            List<String> rest = new ArrayList<>(marked);
            rest.remove(at + 1);
            c.check(rest.equals(own), "the other lines of slot 10 changed: " + rest + ", Hypixel's are " + own);
            List<String> noReason = tip(c, 12);
            c.check(noReason.get(indexOf(noReason, "Erin") + 1).strip().equals(MARK), "slot 12 reads " + noReason);
            c.check(tip(c, 13).stream().noneMatch(l -> l.contains(MARK)), "slot 13 reads " + tip(c, 13));
            int asked = c.onClient(mc -> ((Map<?, ?>) Mod.field("partyfinder.PartyFinderStatsApi", "WANTS")).size());
            c.check(asked == 0, asked + " players' stats were asked for with the overlay OFF");

            // With the overlay: 10 would be joinable (green) without the list, as 13 is.
            cfg.set(PF, "Enabled", true);
            c.ctx().waitTicks(10);
            int[][] both = fills(c, base, "with-overlay");
            c.check(red(both[0]) && both[3][0] > 20 && both[3][1] == 0, "with the overlay ON: " + text(both));
            List<String> styled = tip(c, 10);
            int line = indexOf(styled, "latinomommy");
            c.check(styled.stream().filter(l -> l.contains(MARK)).count() == 1 && styled.get(line + 1).strip().equals(MARK + ": pulled the boss early")
                    && !styled.get(line).equals(own.get(indexOf(own, "latinomommy"))), "the overlay's tooltip reads " + styled);

            enabled(c, false);
            MenuKit.reset(c);
            open(c);
            int[][] off = fills(c, base, "blacklist-off");
            c.check(off[0][0] > 20 && off[0][1] == 0, "with Player Blacklist OFF slot 10 is not the overlay's joinable color: " + text(off));
            c.check(tip(c, 10).stream().noneMatch(l -> l.contains(MARK)), "with Player Blacklist OFF slot 10 reads " + tip(c, 10));
            c.note("overlay OFF: " + text(alone) + "; ON: " + text(both) + "; blacklist OFF: " + text(off) + "; tooltip " + marked);
        } finally {
            c.ctx().runOnClient(mc -> {
                HxBlacklist1225Cases.giveBack(was[0]);
                Mod.setField(OVERLAY, "currentRole", role);
            });
            PartyFinderRelayCases.dropAllWants(c);
            PartyFinderStyleCases.parkCursor(c);
            MenuKit.reset(c);
        }
    }

    /** The first line naming {@code name} that is not the party's title, or -1. */
    private static int indexOf(List<String> lines, String name) {
        for (int i = 0; i < lines.size(); i++) {
            if (lines.get(i).contains(name) && !lines.get(i).contains("'s Party")) {
                return i;
            }
        }
        return -1;
    }
}
