package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 1216-logic-audit-parse: real Hypixel lines from killer560's logs that three parsers missed (audit-parse-1216). A
 * Chocolate Factory "+N Chocolate" lore line reads its amount, a party invite that "has expired." names its player, and
 * a score card with "(NEW RECORD!)" is a score card.
 */
public final class AuditParse1216Cases {

    private AuditParse1216Cases() {
    }

    static void run(LogicCase c) {
        Pattern gained = Mod.pattern("chocolatefactory.CfStrays", "GAINED");
        for (String[] l : new String[][] {{"+1,234 Chocolate", "1234"}, {"You gained +5,000 Chocolate!", "5000"}}) {
            Matcher m = gained.matcher(l[0]);
            long amount = !m.find() ? -2 : m.group(1) == null ? -1 : ((Number) Mod.staticCall("chocolatefactory.CfData", "amount", m.group(1))).longValue();
            c.check("CfStrays.GAINED group 1 reads \"" + l[0] + "\"", String.valueOf(amount).equals(l[1]), "amount " + amount);
        }

        for (String[] l : new String[][] {{"The party invite from [VIP+] DirtToHyperion has expired.", "DirtToHyperion"},
                {"The party invite from [VIP] agrophy has expired.", "agrophy"},
                {"The party invite to Steve has expired", "Steve"}}) {
            Object names = Mod.staticCall("namechanger.ChatNames", "namesIn", l[0]);
            c.check("ChatNames reads \"" + l[0] + "\"", List.of(l[1]).equals(names), String.valueOf(names));
        }

        Pattern score = Mod.pattern("secrets.DungeonRun", "TEAM_SCORE");
        for (String l : new String[] {"Team Score: 305 (S+) (NEW RECORD!)", "                 Team Score: 271 (S)"}) {
            c.check("DungeonRun.TEAM_SCORE matches \"" + l.trim() + "\"", score.matcher(l).matches());
        }
    }
}
