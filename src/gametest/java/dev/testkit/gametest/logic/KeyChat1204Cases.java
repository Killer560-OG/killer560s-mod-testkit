package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

import java.util.regex.Pattern;

/**
 * acperfect2-1204: Hypixel writes a ranked player's key pickup with the rank first, "[MVP+] Killer560 has obtained Wither
 * Key!" (all 39 wither and 10 blood pickups in his 12-03 logs). DungeonKeys' patterns wanted the name first, so no pickup
 * was ever counted from chat: the key count waited up to a second for the sidebar, Auto Clear logged "chat: null" at every
 * pickup, and the Autopilot's "a key picked up during the clear" (acplay-1201) never saw one, so it still held "nothing
 * left" up to 500 ms after each key room. On the client thread (onChat reads the level); the counters are put back.
 * <ul>
 *   <li>1204-logic-key-chat-rank: the ranked lines match and are counted (pickups, last pickup line, the team's chat
 *       count); the unranked line still matches; every forged prefix (a player's chat, party, guild, DM) still does not.</li>
 * </ul>
 */
final class KeyChat1204Cases {
    private static final String K = "doorkeys.DungeonKeys";

    private KeyChat1204Cases() {
    }

    static void rank(LogicCase c) {
        Pattern wither = Mod.pattern(K, "WITHER_OBTAINED");
        Pattern blood = Mod.pattern(K, "BLOOD_OBTAINED");
        for (String l : new String[]{"[MVP+] Killer560 has obtained Wither Key!", "[VIP] Bob_1 has obtained Wither Key!",
                "[MVP++] Eve has obtained Wither Key!", "Killer560 has obtained Wither Key!"}) {
            c.check("wither pickup line \"" + l + "\" matches", wither.matcher(l).matches(), "");
        }
        for (String l : new String[]{"[MVP+] Killer560 has obtained Blood Key!", "Killer560 has obtained Blood Key!"}) {
            c.check("blood pickup line \"" + l + "\" matches", blood.matcher(l).matches(), "");
        }
        for (String prefix : HostileCases.PREFIXES) {
            for (String body : new String[]{"Killer560 has obtained Wither Key!", "[MVP+] Killer560 has obtained Wither Key!"}) {
                String forged = prefix + body;
                c.check("forged \"" + forged + "\" does not match", !wither.matcher(forged).matches(), "");
            }
        }
        // Counted through the real chat entry point.
        Object pickups = Mod.field(K, "pickups");
        Object last = Mod.field(K, "lastPickupLine");
        Object chatWither = Mod.field(K, "chatWither");
        Object chatBlood = Mod.field(K, "chatBlood");
        Object bloodNow = Mod.field(K, "bloodNow");
        try {
            int before = (Integer) Mod.staticCall(K, "pickups");
            Mod.setField(K, "chatWither", 0);
            Mod.staticCall(K, "onChat", "[MVP+] Killer560 has obtained Wither Key!");
            c.check("a ranked wither pickup is counted", (Integer) Mod.staticCall(K, "pickups") == before + 1,
                    "pickups " + before + " -> " + Mod.staticCall(K, "pickups"));
            c.check("and is the last pickup line", "[MVP+] Killer560 has obtained Wither Key!".equals(
                    Mod.staticCall(K, "lastPickupLine")), "last " + Mod.staticCall(K, "lastPickupLine"));
            c.check("and adds one to the team's chat count", (Integer) Mod.field(K, "chatWither") == 1,
                    "chatWither " + Mod.field(K, "chatWither"));
            Mod.staticCall(K, "onChat", "[MVP+] Killer560 has obtained Blood Key!");
            c.check("a ranked blood pickup is counted", (Boolean) Mod.field(K, "chatBlood"), "");
        } finally {
            Mod.setField(K, "pickups", pickups);
            Mod.setField(K, "lastPickupLine", last);
            Mod.setField(K, "chatWither", chatWither);
            Mod.setField(K, "chatBlood", chatBlood);
            Mod.setField(K, "bloodNow", bloodNow);
        }
    }
}
