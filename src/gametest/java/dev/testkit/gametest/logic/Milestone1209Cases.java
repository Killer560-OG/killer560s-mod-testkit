package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

import java.util.regex.Pattern;

/**
 * milestone-1209: the Milestone Display read 0 in a Healer run because its chat pattern wanted "dealt|healed" and a one-word
 * class prefix of at most 6 characters ("Healer Milestone ❻: You have done a total of 37,500,000 healing and damage so far!
 * 01m 10s" fits neither) and it never read the tab list ("Your Milestone: ❻" / "(22.7% to ❼)").
 * <ul>
 *   <li>1209-logic-milestone-read: the chat line of every class matches (and a player's chat does not); the chat line and
 *       the tab entries set level 6, 22.7% and the total and time; a plain-digit level, formatting spaces, a re-sent
 *       entry, a lower chat level after the tab, and a new world (reset) all behave.</li>
 * </ul>
 */
final class Milestone1209Cases {
    private static final String M = "milestone.MilestoneFeature";

    private Milestone1209Cases() {
    }

    static void read(LogicCase c) {
        Pattern chat = Mod.pattern(M, "MILESTONE");
        String healer = "Healer Milestone ❻: You have done a total of 37,500,000 healing and damage so far! 01m 10s";
        c.check("his Healer chat line matches", chat.matcher(healer).matches(), "");
        for (String l : new String[]{"Berserk Milestone ❶: You have dealt 1.2M damage so far! 3s",
                "Mage Milestone ❸: You have dealt 12,500,000 damage so far! 01m 05s",
                "Archer Milestone ❷: You have dealt 5M damage so far! (3s)",
                "Tank Milestone ❹: You have tanked and healed 9M damage so far! 40s",
                "Milestone ❶: You have dealt 1.2M damage so far! (3s)"}) {
            c.check("\"" + l + "\" matches", chat.matcher(l).matches(), "");
        }
        for (String l : new String[]{"Eve: Milestone ❻: You have dealt 1M damage so far! 3s",
                "[MVP+] Eve: Healer Milestone ❻: You have done a total of 1 healing so far! 1s"}) {
            c.check("forged \"" + l + "\" does not match", !chat.matcher(l).matches(), "");
        }
        Mod.staticCall(M, "resetForTest");
        Mod.staticCall(M, "acceptTab", "Your Milestone: ❤❻");
        c.check("the tab entry gives level 6", (Integer) Mod.staticCall(M, "count") == 6, "level " + Mod.staticCall(M, "count"));
        Mod.staticCall(M, "acceptTab", " (22.7% to ❼) ");
        c.check("the next entry gives 22.7%", "22.7".equals(Mod.staticCall(M, "percent")), "percent " + Mod.staticCall(M, "percent"));
        Mod.staticCall(M, "acceptTab", "Your Milestone: ❻ (23.1% to ❼)");
        c.check("one entry with both reads level and percent", (Integer) Mod.staticCall(M, "count") == 6
                && "23.1".equals(Mod.staticCall(M, "percent")), "level " + Mod.staticCall(M, "count"));
        Mod.staticCall(M, "acceptChat", healer);
        c.check("the chat line keeps level 6 and gives the total", (Integer) Mod.staticCall(M, "count") == 6
                && "37,500,000".equals(Mod.staticCall(M, "total")), "total " + Mod.staticCall(M, "total"));
        c.check("and the time", "01m 10s".equals(Mod.staticCall(M, "time")), "time " + Mod.staticCall(M, "time"));
        Mod.staticCall(M, "acceptChat", "Healer Milestone ❸: You have done a total of 9 healing and damage so far! 5s");
        c.check("a lower chat level never lowers the level", (Integer) Mod.staticCall(M, "count") == 6, "level " + Mod.staticCall(M, "count"));
        Mod.staticCall(M, "acceptTab", "Your Milestone: 10");
        c.check("a plain number past nine is read", (Integer) Mod.staticCall(M, "count") == 10, "level " + Mod.staticCall(M, "count"));
        Mod.staticCall(M, "resetForTest");
        Mod.staticCall(M, "acceptChat", healer);
        c.check("chat alone sets the level when the tab has not been read", (Integer) Mod.staticCall(M, "count") == 6,
                "level " + Mod.staticCall(M, "count"));
        Mod.staticCall(M, "resetForTest");
        c.check("a new run starts at 0 with no percent", (Integer) Mod.staticCall(M, "count") == 0 && Mod.staticCall(M, "percent") == null, "");
    }
}
