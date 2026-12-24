package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

import java.time.Duration;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;

/**
 * HUD, timer and alert settings no case named before: each case sets the setting both ways and reads the text the HUD
 * would draw.
 *
 * <ul>
 *   <li>1206-logic-realtime-clock: Real Time's 12/24 hour, seconds, label, custom zone and zone abbreviation, and the
 *       zone picker's filter.</li>
 *   <li>1206-logic-p5-splits: the M7 Phase 5 dragon and relic split lines, on the HUD and in chat.</li>
 *   <li>1206-logic-leaphud-zero: Leap Counter's HUD line and its Show At Zero switch.</li>
 *   <li>1206-logic-blessings-roman: the Blessings HUD's Roman Numerals switch.</li>
 *   <li>1206-logic-mask-rows: Mask Invincibility's row text, Hide Mask Names and the per-mask switches.</li>
 *   <li>1206-logic-abilitycd-lines: Ability Cooldown's Color By Remaining and Show When Ready.</li>
 * </ul>
 */
final class HudGaps1206Cases {

    private static final String GATE = "util.SkyblockGate";

    private HudGaps1206Cases() {
    }

    // ---- Real Time ------------------------------------------------------------------------------------------------

    private static final String RC = "realtime.RealTimeConfig";

    private static String clock() {
        return (String) Mod.staticCall("realtime.RealTimeFeature", "buildText", Mod.cfg(RC));
    }

    /** Seconds between a drawn HH:mm[:ss] and that zone's clock now, around midnight too. */
    private static long drift(String hhmmss, String zone, boolean seconds) {
        LocalTime shown = LocalTime.parse(hhmmss);
        LocalTime now = ZonedDateTime.now(ZoneId.of(zone)).toLocalTime();
        long d = Math.abs(Duration.between(shown, now).getSeconds());
        d = Math.min(d, 86400 - d);
        return seconds ? d : Math.max(0, d - 60);
    }

    static void realTime(LogicCase c) throws Exception {
        Object custom = Mod.enumValue(RC + "$ZoneMode", "CUSTOM");
        try (AutoCloseable mode = Mod.with(RC, "ZoneMode", custom);
             AutoCloseable zone = Mod.with(RC, "CustomZone", "UTC");
             AutoCloseable h24 = Mod.with(RC, "Use24Hour", true);
             AutoCloseable sec = Mod.with(RC, "ShowSeconds", true);
             AutoCloseable label = Mod.with(RC, "ShowLabel", false);
             AutoCloseable abbr = Mod.with(RC, "ShowZoneAbbreviation", false)) {
            String t = clock();
            if (c.check("24 hour with seconds reads HH:mm:ss", t.matches("\\d\\d:\\d\\d:\\d\\d"), t)) {
                c.check("the custom zone's time is shown (UTC)", drift(t, "UTC", true) <= 3, t);
            }
            Mod.set(RC, "setShowSeconds", false);
            t = clock();
            c.check("seconds off reads HH:mm", t.matches("\\d\\d:\\d\\d"), t);
            Mod.set(RC, "setCustomZone", "Asia/Tokyo");
            t = clock();
            if (c.check("another zone still reads HH:mm", t.matches("\\d\\d:\\d\\d"), t)) {
                c.check("the clock follows the picked zone (Tokyo)", drift(t, "Asia/Tokyo", false) <= 3, t);
            }
            Mod.set(RC, "setShowZoneAbbreviation", true);
            t = clock();
            c.check("the zone abbreviation is appended", t.matches("\\d\\d:\\d\\d JST"), t);
            Mod.set(RC, "setShowZoneAbbreviation", false);
            Mod.set(RC, "setUse24Hour", false);
            t = clock();
            c.check("12 hour reads hh:mm AM/PM", t.matches("(0[1-9]|1[0-2]):\\d\\d (AM|PM)"), t);
            Mod.set(RC, "setShowLabel", true);
            t = clock();
            c.check("the label goes in front", t.matches("Real Time: (0[1-9]|1[0-2]):\\d\\d (AM|PM)"), t);
            Mod.set(RC, "setCustomZone", "Nope/Nowhere");
            c.eq("an unknown zone falls back to the computer's", ZoneId.systemDefault(),
                    Mod.staticCall("realtime.RealTimeFeature", "currentZone", Mod.cfg(RC)));
        }
        String z = "realtime.RealTimeZones";
        List<?> found = (List<?>) Mod.staticCall(z, "filter", "All", "new york");
        c.check("the picker finds \"new york\" first", !found.isEmpty() && "America/New_York".equals(found.get(0)),
                found.size() > 5 ? found.subList(0, 5).toString() : found.toString());
        List<?> europe = (List<?>) Mod.staticCall(z, "filter", "Europe", "");
        c.check("a region lists only its own zones",
                europe.size() > 20 && europe.stream().allMatch(o -> ((String) o).startsWith("Europe/")),
                europe.size() + " zones");
        c.eq("a zone with no region is Other", "Other", Mod.staticCall(z, "regionOf", "UTC"));
    }

    // ---- P5 splits ------------------------------------------------------------------------------------------------

    private static final String P5 = "splittimers.P5Splits";

    @SuppressWarnings("unchecked")
    private static List<String> p5(boolean dragons, boolean relics, boolean chat) {
        return (List<String>) Mod.staticCall(P5, "lines", dragons, relics, chat);
    }

    static void p5Splits(LogicCase c) {
        long now = System.currentTimeMillis();
        Mod.staticCall(P5, "reset");
        try {
            // No Necron-down time yet (0): this spawn is ignored.
            Mod.staticCall(P5, "relicSpawned", now - 9000, 0L);
            Mod.staticCall(P5, "p5Started", now - 10000);
            c.eq("nothing to show before a dragon or relic", List.of(), p5(true, true, false));
            Mod.staticCall(P5, "dragonSpawned", "RED", "§cRed", 1, now - 8000);
            Mod.staticCall(P5, "dragonKilled", "RED", now - 5500);
            Mod.staticCall(P5, "dragonSpawned", "BLUE", "§bBlue", 2, now - 1000);
            Mod.staticCall(P5, "relicSpawned", now - 7000, now - 10000);
            Mod.staticCall(P5, "relicSpawned", now - 1000, now - 10000);
            Mod.staticCall(P5, "relicPlaced", "RED", "§cRed", now - 4000, "Bob");
            Mod.staticCall(P5, "relicPlaced", "RED", "§cRed", now - 1000, "Ann");

            List<String> hud = p5(true, true, false);
            c.eq("HUD rows: two dragons, relic spawn, one relic", 4, hud.size());
            if (hud.size() == 4) {
                c.eq("a killed dragon shows spawn to kill", "§cRed §8#1§f: 2.50s", hud.get(0));
                c.check("a living dragon shows a gray running time", hud.get(1).startsWith("§bBlue §8#2§f: §71."), hud.get(1));
                c.eq("relic spawn is timed from Necron going down (the first spawn wins, one with no start is ignored)",
                        "§3Relic Spawn§f: 3.00s", hud.get(2));
                c.eq("the first placement of a relic wins, timed from the P5 start", "§cRed Relic§f: 6.00s", hud.get(3));
            }
            List<String> chat = p5(true, true, true);
            c.eq("chat leaves out the living dragon and names who placed",
                    List.of("§cRed §8#1§f: 2.50s", "§3Relic Spawn§f: 3.00s", "§cRed Relic§f: 6.00s §7(Bob)"), chat);
            c.eq("Dragon Lines off leaves the relic rows", 2, p5(false, true, false).size());
            c.eq("Relic Lines off leaves the dragon rows", 2, p5(true, false, false).size());
            Mod.staticCall(P5, "relicsStarted", now - 8000);
            List<String> picked = p5(false, true, false);
            c.check("once a relic was picked up, placements are timed from that pickup",
                    picked.size() == 2 && "§cRed Relic§f: 4.00s".equals(picked.get(1)), picked.toString());
            Mod.staticCall(P5, "reset");
            c.eq("a new run clears every row", List.of(), p5(true, true, false));
        } finally {
            Mod.staticCall(P5, "reset");
        }
    }

    // ---- Leap Counter HUD -------------------------------------------------------------------------------------------

    private static final String LT = "leapcounter.LeapTracker";
    private static final String LC = "leapcounter.LeapCounterConfig";

    private static String leapHud() {
        return (String) Mod.staticCall("leapcounter.LeapCounterFeature", "hudText");
    }

    static void leapHudZero(LogicCase c) throws Exception {
        boolean gateWas = (Boolean) Mod.staticCall(GATE, "isEnabled");
        Mod.staticCall(GATE, "setEnabled", false);
        try (AutoCloseable on = Mod.with(LC, "Enabled", true);
             AutoCloseable hud = Mod.with(LC, "Hud", true);
             AutoCloseable zero = Mod.with(LC, "HudShowAtZero", false)) {
            String label = (String) Mod.call(Mod.enumValue(LT + "$Section", "S3"), "label");
            Mod.staticCall(LT, "testBegin", "S3");
            c.eq("no leaps and Show At Zero off: no line", null, leapHud());
            Mod.set(LC, "setHudShowAtZero", true);
            c.eq("Show At Zero on: 0 of 4 in red", "§c0§7/§b4 §fLeaped §8(" + label + ")", leapHud());
            int n = 0;
            for (int t = 1; t <= 12; t++) {
                n = (Integer) Mod.staticCall(LT, "testStep", 55.0, 120.0, 100.0, false, false,
                        new double[] {5, 55, 120, t >= 5 ? 97 : 10});
            }
            c.eq("the tracker counted the leap", 1, n);
            Mod.set(LC, "setHudShowAtZero", false);
            c.eq("one leap shows with Show At Zero off", "§c1§7/§b4 §fLeaped §8(" + label + ")", leapHud());
            for (int t = 13; t <= 24; t++) {
                n = (Integer) Mod.staticCall(LT, "testStep", 55.0, 120.0, 100.0, false, false,
                        new double[] {5, 55, 120, 97, 6, 55, 120, t >= 17 ? 98 : 10, 7, 56, 120, t >= 17 ? 97 : 10});
            }
            c.eq("three leaps counted", 3, n);
            c.eq("one short of the target is yellow", "§e3§7/§b4 §fLeaped §8(" + label + ")", leapHud());
            Mod.set(LC, "setHud", false);
            c.eq("HUD switch off: no line", null, leapHud());
        } finally {
            Mod.staticCall(LT, "deactivate");
            Mod.staticCall(GATE, "setEnabled", gateWas);
        }
    }

    // ---- Blessings ------------------------------------------------------------------------------------------------

    static void blessingsRoman(LogicCase c) throws Exception {
        String bc = "blessings.BlessingsConfig";
        Object power = Mod.enumValue("blessings.Blessing", "POWER");
        try (AutoCloseable roman = Mod.with(bc, "RomanNumerals", true)) {
            c.eq("Roman Numerals on", "Power XII", Mod.staticCall("blessings.BlessingsFeature", "lineFor", power, 12, Mod.cfg(bc)));
            Mod.set(bc, "setRomanNumerals", false);
            c.eq("Roman Numerals off", "Power: 12", Mod.staticCall("blessings.BlessingsFeature", "lineFor", power, 12, Mod.cfg(bc)));
        }
        c.eq("29 in numerals", "XXIX", Mod.staticCall("blessings.Blessing", "toRoman", 29));
        c.eq("level 0 stays a number", "0", Mod.staticCall("blessings.Blessing", "toRoman", 0));
    }

    // ---- Mask Invincibility -----------------------------------------------------------------------------------------

    @SuppressWarnings("unchecked")
    static void maskRows(LogicCase c) throws Exception {
        String mf = "maskinvincibility.MaskInvincibilityFeature";
        String mc = "maskinvincibility.MaskInvincibilityConfig";
        String hud = mf + "$MaskInvincibilityHudElement";
        Object bonzo = Mod.enumValue(mf + "$Type", "BONZO");
        Map<Object, Integer> active = (Map<Object, Integer>) Mod.field(mf, "activeRemaining");
        Map<Object, Integer> cooldown = (Map<Object, Integer>) Mod.field(mf, "cooldownRemaining");
        Integer activeWas = active.get(bonzo);
        Integer cooldownWas = cooldown.get(bonzo);
        try (AutoCloseable icons = Mod.with(mc, "ShowItemIcons", false);
             AutoCloseable names = Mod.with(mc, "HideMaskNames", true);
             AutoCloseable show = Mod.with(mc, "ShowBonzo", true)) {
            active.put(bonzo, 60);
            cooldown.put(bonzo, 3600);
            c.eq("an active mask shows its invincibility time; Hide Mask Names needs icons", "Bonzo's Mask: 3.0s",
                    Mod.staticCall(hud, "rowText", bonzo));
            Mod.set(mc, "setShowItemIcons", true);
            c.eq("with icons, Hide Mask Names leaves the time alone", "3.0s", Mod.staticCall(hud, "rowText", bonzo));
            Mod.set(mc, "setHideMaskNames", false);
            active.put(bonzo, 0);
            c.eq("after the proc the row counts the cooldown", "Bonzo's Mask: 180.0s", Mod.staticCall(hud, "rowText", bonzo));
            cooldown.put(bonzo, 0);
            c.eq("no cooldown reads Ready", "Bonzo's Mask: Ready", Mod.staticCall(hud, "rowText", bonzo));
            c.eq("the Bonzo row is shown while its switch is on", true, Mod.staticCall(mf, "shown", bonzo));
            Mod.set(mc, "setShowBonzo", false);
            c.eq("the Bonzo row is left out while its switch is off", false, Mod.staticCall(mf, "shown", bonzo));
        } finally {
            active.put(bonzo, activeWas == null ? 0 : activeWas);
            cooldown.put(bonzo, cooldownWas == null ? 0 : cooldownWas);
        }
    }

    // ---- Ability Cooldown -------------------------------------------------------------------------------------------

    private static List<?> cdRows() {
        return (List<?>) Mod.staticCall("abilitycooldown.AbilityCooldownFeature$CooldownHudElement", "lines");
    }

    static void abilityLines(LogicCase c) throws Exception {
        String ac = "abilitycooldown.AbilityCooldownConfig";
        String st = "abilitycooldown.AbilityCooldownState";
        Object impact = Mod.enumValue("abilitycooldown.ItemAbility", "WITHER_IMPACT");
        Object cfg = Mod.cfg(ac);
        boolean abilityWas = (Boolean) Mod.call(cfg, "isAbilityEnabled", impact);
        boolean gateWas = (Boolean) Mod.staticCall(GATE, "isEnabled");
        Mod.staticCall(GATE, "setEnabled", false);
        try (AutoCloseable on = Mod.with(ac, "Enabled", true);
             AutoCloseable dungeon = Mod.with(ac, "DungeonOnly", false);
             AutoCloseable color = Mod.with(ac, "ColorByRemaining", true);
             AutoCloseable ready = Mod.with(ac, "ShowWhenReady", true)) {
            Mod.call(cfg, "setAbilityEnabled", impact, true);
            Mod.staticCall(st, "reset");
            c.eq("nothing used: no rows", 0, cdRows().size());
            Mod.staticCall(st, "activate", impact, 800L);
            List<?> rows = cdRows();
            if (c.eq("a running cooldown has one row", 1, rows.size())) {
                String text = (String) Mod.call(rows.get(0), "text");
                c.check("the row names the ability and its time", text.matches("Wither Impact: 0\\.[78]s"), text);
                c.eq("under a second is red with Color By Remaining", 0xFFFF5555, Mod.call(rows.get(0), "color"));
            }
            Mod.set(ac, "setColorByRemaining", false);
            rows = cdRows();
            if (c.eq("still one row", 1, rows.size())) {
                c.eq("Color By Remaining off is white", 0xFFFFFFFF, Mod.call(rows.get(0), "color"));
            }
            Mod.staticCall(st, "activate", impact, 30L);
            Thread.sleep(80);
            rows = cdRows();
            if (c.eq("a finished cooldown has a READY row", 1, rows.size())) {
                c.eq("READY text", "Wither Impact: READY", Mod.call(rows.get(0), "text"));
                c.eq("READY is green", 0xFF55FF55, Mod.call(rows.get(0), "color"));
            }
            Mod.set(ac, "setShowWhenReady", false);
            c.eq("Show When Ready off: no row", 0, cdRows().size());
        } finally {
            Mod.staticCall(st, "reset");
            Mod.call(cfg, "setAbilityEnabled", impact, abilityWas);
            Mod.staticCall(GATE, "setEnabled", gateWas);
        }
    }
}
