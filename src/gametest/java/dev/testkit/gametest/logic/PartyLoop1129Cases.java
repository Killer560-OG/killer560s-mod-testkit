package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * party-inner-loop-1129 (killer560 11-29: "It should assign roles more based off of something fixed than something that
 * each player has to decide ... It should never change their settings ... if someone in my party is already in Waterboard,
 * I don't want to come in and have my auto Waterboard start going"). Pure, off the client thread:
 * <ul>
 *   <li>1129-logic-partyloop-plan: the same member states, in any order and from every member's own view, give the same
 *       owner for every task; doing-now beats planned, then map cells, then the name; a claim a member's own settings
 *       cannot carry out is not counted; a stopped member claims nothing; every rusher keeps rushing (settings are law)
 *       and only a non-rusher leaves the rush path to them.</li>
 *   <li>1129-logic-partyloop-wire: dg.v1.loop round trip, and bad fields are refused.</li>
 *   <li>1129-logic-partyloop-smallroom: a one-secret room goes to the nearest member; the farther one skips it only
 *       while it has a bigger room, never for a two-secret room.</li>
 *   <li>1129-logic-puzzle-occupied: a teammate first in Water Board holds it, him first holds nothing, Blaze is taken
 *       over, the hold ends when the teammate leaves; Ice Fill stays theirs until it is the last thing for 300, then is
 *       taken over unless their last section is more than 75% walked.</li>
 * </ul>
 */
final class PartyLoop1129Cases {
    private static final String P = "autosecret.PartyLoopPlan";
    private static final String OCC = "autopuzzles.PartyOccupancy";

    private PartyLoop1129Cases() {
    }

    private static Object member(String name, String phase, boolean puzzles, Set<String> autos, String target,
                                 List<String> next, int cell) throws Exception {
        return Mod.cls(P + "$Member").getDeclaredConstructors()[0].newInstance(name, phase, false, false, "SOLO_300",
                puzzles, autos, true, true, target, next, cell);
    }

    /** Cells: the task's room sits at the given grid cell (row 0), distance = column difference. */
    private static Object distance(Map<String, Integer> at) {
        return java.lang.reflect.Proxy.newProxyInstance(PartyLoop1129Cases.class.getClassLoader(),
                new Class<?>[]{Mod.cls(P + "$Distance")}, (proxy, m, args) -> {
                    if (!"cells".equals(m.getName())) {
                        return null;
                    }
                    Integer to = at.get((String) args[1]);
                    return to == null || (Integer) args[0] < 0 ? -1 : Math.abs(to - (Integer) args[0]);
                });
    }

    @SuppressWarnings("unchecked")
    private static Map<String, String> owners(List<Object> members, Object distance) {
        return (Map<String, String>) Mod.staticCall(P, "owners", members, distance);
    }

    static void plan(LogicCase c) throws Exception {
        Map<String, Integer> at = Map.of("SECRET:Museum", 2, "CLEAR:Rails", 5, "PUZZLE:Water Board", 8, "DOOR:37", 4,
                "CLEAR:Sloth", 6);
        Object d = distance(at);
        List<Object> ms = new ArrayList<>();
        // Alpha: doing Museum's secrets now, plans Rails' clear. Bravo: plans Museum first (loses it), is clearing Rails now
        // (wins it). Charlie: no puzzle autos but claims Water Board (not counted); also wants the door, nearer than Bravo.
        ms.add(member("Alpha", "main", true, Set.of("water board"), "SECRET:Museum", List.of("CLEAR:Rails"), 0));
        ms.add(member("Bravo", "main", true, Set.of(), "CLEAR:Rails", List.of("DOOR:37", "SECRET:Museum"), 9));
        ms.add(member("charlie", "main", false, Set.of(), "PUZZLE:Water Board", List.of("DOOR:37"), 4));
        ms.add(member("Delta", "done", true, Set.of(), "CLEAR:Sloth", List.of(), 6));
        Map<String, String> base = owners(ms, d);
        c.check("doing it now beats planning it (Museum to Alpha)", "Alpha".equals(base.get("SECRET:Museum")), base.toString());
        c.check("doing it now beats planning it (Rails to Bravo)", "Bravo".equals(base.get("CLEAR:Rails")), base.toString());
        c.check("a claim his settings cannot do is not counted", !base.containsKey("PUZZLE:Water Board"), base.toString());
        c.check("equal claims go to the fewer map cells (door to charlie)", "charlie".equals(base.get("DOOR:37")),
                base.toString());
        c.check("a stopped member claims nothing", !base.containsKey("CLEAR:Sloth"), base.toString());
        // Same input in every order: the same map.
        for (int i = 0; i < 6; i++) {
            List<Object> shuffled = new ArrayList<>(ms);
            Collections.shuffle(shuffled, new java.util.Random(i));
            Map<String, String> o = owners(shuffled, d);
            c.check("order " + i + " gives the same owners", base.equals(o), o + " vs " + base);
        }
        // Every member's own view agrees: what one leaves as "another's", the owner keeps as its own.
        for (String task : base.keySet()) {
            int keepers = 0;
            for (String self : List.of("Alpha", "Bravo", "charlie", "Delta")) {
                if (!(Boolean) Mod.staticCall(P, "ownedByOther", base, self, task)) {
                    keepers++;
                }
            }
            c.check(task + ": exactly one member keeps it", keepers == 1, "keepers " + keepers);
        }
        // Name tie break: same weight, same cells.
        List<Object> tie = List.of(member("zed", "main", true, Set.of(), "CLEAR:Rails", List.of(), 5),
                member("Amy", "main", true, Set.of(), "CLEAR:Rails", List.of(), 5));
        c.check("a full tie goes to the smaller name", "Amy".equals(owners(tie, d).get("CLEAR:Rails")),
                owners(tie, d).toString());
        // Settings are law: all four rush, nobody is told to stop; only a non-rusher leaves the rush path.
        List<Object> rush = new ArrayList<>();
        for (String n : List.of("A", "B", "C", "D")) {
            rush.add(member(n, "blood", true, Set.of(), "", List.of(), 0));
        }
        for (String n : List.of("A", "B", "C", "D")) {
            c.check("all rushing: " + n + " keeps its own rush", !(Boolean) Mod.staticCall(P, "leaveRushToOthers", rush, n), n);
        }
        List<Object> one = List.of(member("A", "blood", true, Set.of(), "", List.of(), 0),
                member("B", "main", true, Set.of(), "", List.of(), 0));
        c.check("the non-rusher leaves the rush path to the rusher", (Boolean) Mod.staticCall(P, "leaveRushToOthers", one, "B"),
                "B");
        c.check("the rusher keeps rushing", !(Boolean) Mod.staticCall(P, "leaveRushToOthers", one, "A"), "A");
        List<Object> after = List.of(member("A", "done", true, Set.of(), "", List.of(), 0),
                member("B", "main", true, Set.of(), "", List.of(), 0));
        c.check("after the rusher stopped (Disable After Blood Rush) the rest is planned again",
                !(Boolean) Mod.staticCall(P, "leaveRushToOthers", after, "B"), "B");
    }

    static void wire(LogicCase c) throws Exception {
        String proto = "partydata.PartyDataProtocol";
        Object m = member("Bob", "blood", true, new java.util.TreeSet<>(Set.of("ice fill", "quiz")), "CLEAR:Rails",
                List.of("SECRET:Museum", "DOOR:37"), 17);
        Object payload = Mod.staticCall(proto, "loopPayload", m);
        Object back = Mod.staticCall(proto, "readLoop", "Bob", payload);
        c.check("round trip keeps every field", m.equals(back), payload + " -> " + back);
        com.google.gson.JsonObject o = (com.google.gson.JsonObject) payload;
        for (String[] bad : new String[][]{{"phase", "boss"}, {"target", "STEAL:Rails"}, {"next", "SECRET:A,SECRET:B,SECRET:C,SECRET:D"},
                {"mode", "solo 300"}}) {
            com.google.gson.JsonObject b = o.deepCopy();
            b.addProperty(bad[0], bad[1]);
            c.check(bad[0] + "=" + bad[1] + " is refused", Mod.staticCall(proto, "readLoop", "Bob", b) == null, b.toString());
        }
        com.google.gson.JsonObject far = o.deepCopy();
        far.addProperty("cell", 999);
        c.check("an off-map cell is refused", Mod.staticCall(proto, "readLoop", "Bob", far) == null, far.toString());
        com.google.gson.JsonObject missing = o.deepCopy();
        missing.remove("clears");
        c.check("a missing field is refused", Mod.staticCall(proto, "readLoop", "Bob", missing) == null, missing.toString());
        com.google.gson.JsonObject str = o.deepCopy();
        str.addProperty("routes", "true");
        c.check("a string for a switch is refused", Mod.staticCall(proto, "readLoop", "Bob", str) == null, str.toString());
    }

    static void smallRoom(LogicCase c) throws Exception {
        Object d = distance(Map.of("SECRET:Closet", 9));
        List<Object> ms = List.of(member("Far", "main", true, Set.of(), "", List.of(), 0),
                member("Near", "main", true, Set.of(), "", List.of(), 10));
        c.check("the farther member skips a 1-secret room the nearer one can take",
                (Boolean) Mod.staticCall(P, "leaveSmallRoom", ms, "Far", "SECRET:Closet", 1, true, d), "Far");
        c.check("the nearer member keeps it", !(Boolean) Mod.staticCall(P, "leaveSmallRoom", ms, "Near", "SECRET:Closet", 1,
                true, d), "Near");
        c.check("a 2-secret room is not skipped", !(Boolean) Mod.staticCall(P, "leaveSmallRoom", ms, "Far", "SECRET:Closet", 2,
                true, d), "Far");
        c.check("not skipped without a bigger room to go to", !(Boolean) Mod.staticCall(P, "leaveSmallRoom", ms, "Far",
                "SECRET:Closet", 1, false, d), "Far");
        List<Object> rushing = List.of(member("Far", "main", true, Set.of(), "", List.of(), 0),
                member("Near", "blood", true, Set.of(), "", List.of(), 10));
        c.check("not left to a member still rushing", !(Boolean) Mod.staticCall(P, "leaveSmallRoom", rushing, "Far",
                "SECRET:Closet", 1, true, d), "Far");
    }

    private static void seen(String room, String who, int tick) {
        Mod.staticCall(OCC, "observe", room, who, tick);
    }

    private static Object held(String room) {
        return Mod.staticCall(OCC, "heldByOther", room);
    }

    static void puzzleOccupied(LogicCase c) throws Exception {
        Object keepWalked = Mod.field(OCC, "iceFillWalked");
        Mod.staticCall(OCC, "reset");
        try {
            // Teammate first in Water Board, he walks in later: held.
            seen("Water Board", "Tm", 1);
            seen("Water Board", "Tm", 5);
            seen("Water Board", "", 5);
            c.check("teammate first in Water Board holds it", "tm".equals(held("Water Board")), String.valueOf(held("Water Board")));
            // He first in Boulder, the teammate comes after: nothing held.
            Mod.staticCall(OCC, "reset");
            seen("Boulder", "", 1);
            seen("Boulder", "", 3);
            seen("Boulder", "Tm", 3);
            c.check("him first in Boulder: not held", held("Boulder") == null, String.valueOf(held("Boulder")));
            // Not in it himself, teammate inside: held (the Autopilot leaves it out before going).
            Mod.staticCall(OCC, "reset");
            seen("Water Board", "Tm", 1);
            c.check("teammate in it while he is elsewhere: held", "tm".equals(held("Water Board")), "");
            // The teammate leaves: the hold ends.
            Mod.staticCall(OCC, "clock", 10);
            c.check("teammate left: not held", held("Water Board") == null, String.valueOf(held("Water Board")));
            // Blaze: taken over.
            Mod.staticCall(OCC, "reset");
            seen("Higher Blaze", "Tm", 1);
            seen("Higher Blaze", "", 2);
            c.check("Higher Blaze is taken over", held("Higher Blaze") == null, String.valueOf(held("Higher Blaze")));
            // Ice Fill: theirs until it is the last thing for 300, then taken over unless the last section is > 75% walked.
            Mod.staticCall(OCC, "reset");
            seen("Ice Fill", "Tm", 1);
            seen("Ice Fill", "Tm", 4);
            seen("Ice Fill", "", 4);
            Mod.setField(OCC, "iceFillWalked", (java.util.function.DoubleSupplier) () -> 0.5);
            c.check("Ice Fill: theirs while other work is left", "tm".equals(held("Ice Fill")), "");
            Mod.staticCall(OCC, "setIceFillLast", true);
            c.check("Ice Fill last for 300, last section 50% walked: taken over", held("Ice Fill") == null, "");
            Mod.setField(OCC, "iceFillWalked", (java.util.function.DoubleSupplier) () -> 0.9);
            c.check("Ice Fill last for 300, last section 90% walked: still theirs", "tm".equals(held("Ice Fill")), "");
            Mod.setField(OCC, "iceFillWalked", (java.util.function.DoubleSupplier) () -> -1);
            c.check("Ice Fill last for 300, path not known yet: taken over (decided again at the room)",
                    held("Ice Fill") == null, "");
            // A step out and back in within the re-entry window keeps his first entry.
            Mod.staticCall(OCC, "reset");
            seen("Boulder", "", 1);
            seen("Boulder", "Tm", 20);
            seen("Boulder", "", 40);   // he was out 39 ticks (under the 100-tick window)
            seen("Boulder", "Tm", 40);
            c.check("a short step out keeps his first entry", held("Boulder") == null, String.valueOf(held("Boulder")));
        } finally {
            Mod.staticCall(OCC, "reset");
            Mod.setField(OCC, "iceFillWalked", keepWalked);
        }
    }

    /** 1129-logic-partyloop-switch (cheat): the row is on the Autopilot card, a fresh config has it OFF, it survives a save
     *  and load, and PartyLoop.on() follows it. */
    static void sw(LogicCase c) throws Exception {
        String cfgCls = "autosecret.AutoSecretConfig";
        var k = Mod.cls(cfgCls).getDeclaredConstructor();
        k.setAccessible(true);
        c.check("a fresh config has Party Inner Loop OFF", !(Boolean) Mod.call(k.newInstance(), "isPartyInnerLoop"), "");
        var tk = Mod.cls("gui.tab.AutoClearTab").getDeclaredConstructor();
        tk.setAccessible(true);
        List<String> rows = new ArrayList<>();
        for (Object w : (List<?>) Mod.call(tk.newInstance(), "buildWidgets", 0, 0, 320, (Runnable) () -> { })) {
            rows.add(((net.minecraft.client.gui.components.AbstractWidget) w).getMessage().getString().replaceAll("§.", ""));
        }
        c.check("the Autopilot card has the Party Inner Loop row", rows.stream().anyMatch(r -> r.contains("Party Inner Loop")),
                String.join(" | ", rows));
        Object cfg = Mod.cfg(cfgCls);
        boolean was = (Boolean) Mod.call(cfg, "isPartyInnerLoop");
        try {
            Mod.call(cfg, "setPartyInnerLoop", true);
            Mod.call(cfg, "save");
            Mod.staticCall(cfgCls, "load");
            c.check("ON survives a save and load", (Boolean) Mod.call(Mod.cfg(cfgCls), "isPartyInnerLoop"), "");
            c.check("PartyLoop.on() follows the switch", (Boolean) Mod.staticCall("autosecret.PartyLoop", "on"), "");
            Mod.call(Mod.cfg(cfgCls), "setPartyInnerLoop", false);
            Mod.call(Mod.cfg(cfgCls), "save");
            Mod.staticCall(cfgCls, "load");
            c.check("OFF survives a save and load", !(Boolean) Mod.call(Mod.cfg(cfgCls), "isPartyInnerLoop"), "");
            c.check("PartyLoop.on() is false when off", !(Boolean) Mod.staticCall("autosecret.PartyLoop", "on"), "");
        } finally {
            Mod.call(Mod.cfg(cfgCls), "setPartyInnerLoop", was);
            Mod.call(Mod.cfg(cfgCls), "save");
        }
    }
}
