package dev.testkit.gametest.boss;

import com.google.gson.JsonObject;
import com.mojang.authlib.GameProfile;

import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;

import net.minecraft.client.player.RemotePlayer;
import net.minecraft.world.entity.Entity;

import java.util.List;
import java.util.UUID;

/**
 * Mod branch relicleap-1213: in P5 the Leap Counter runs the relic counter, then a mage counter expecting 1; every
 * counter has its own switch; a built-in "Mage Leap" Posmsg ring (radius 3, off) sits on the mage leap spot.
 * 1225-boss-leapcounter-dead: a teammate who leapt and then died leaves the count.
 */
final class RelicMageLeap1213Cases {

    private static final String LT = "leapcounter.LeapTracker";
    private static final String CFG = "leapcounter.LeapCounterConfig";
    private static final String PT = "leapmenu.PartyTracker";
    private static final double MX = 80.127, MZ = 99.343;
    private static final int ID = 912130;

    private RelicMageLeap1213Cases() {
    }

    static void register(Session s) {
        s.test("1213-boss-relicmage-sequence", RelicMageLeap1213Cases::sequence);
        s.test("1213-boss-relicmage-switches", RelicMageLeap1213Cases::switches);
        s.test("1213-boss-relicmage-posmsg", RelicMageLeap1213Cases::posmsg);
        s.test("1225-boss-leapcounter-dead", RelicMageLeap1213Cases::deadMate);
    }

    private static void arena(Session c) {
        c.hx().sidebar("SKYBLOCK", "The Catac§combs §7(F7)");
        c.waitUntil("DungeonState F7", mc -> Boolean.TRUE.equals(Mod.staticCall("secrets.DungeonState", "isF7OrM7")), 100);
        DungeonFixBossCases.floor(c, 55, 6, 76);
        DungeonFixBossCases.floor(c, 61, 6, 76);
        DungeonFixBossCases.floor(c, 80, 6, 99);
    }

    private static Object section(String name) {
        return Mod.enumValue(LT + "$Section", name);
    }

    private static void on(Session c, String name, boolean value) {
        c.onClient(mc -> Mod.call(Mod.cfg(CFG), "setOn", section(name), value));
    }

    private static String state(Session c) {
        return c.onClient(mc -> Mod.staticCall(LT, "section") + " " + Mod.staticCall(LT, "count") + "/" + Mod.staticCall(LT, "target"));
    }

    private static void expect(Session c, String want) {
        try {
            c.waitUntil("counter " + want, mc -> want.equals(Mod.staticCall(LT, "section") + " " + Mod.staticCall(LT, "count")
                    + "/" + Mod.staticCall(LT, "target")), 60);
        } catch (AssertionError e) {
            throw new AssertionError("wanted " + want + ", got " + state(c));
        }
        c.note(want);
    }

    /** Teammate i stands at x,z (made on first use; a random UUID is version 4, what the counter takes). */
    private static void mate(Session c, int i, double x, double z) {
        c.onClient(mc -> {
            Entity e = mc.level.getEntity(ID + i);
            if (e == null) {
                RemotePlayer p = new RemotePlayer(mc.level, new GameProfile(UUID.randomUUID(), "TkRelic" + i));
                p.setId(ID + i);
                p.setPos(x, 6, z);
                mc.level.addEntity(p);
            } else {
                e.setPos(x, 6, z);
            }
            return null;
        });
    }

    private static void removeMates(Session c) {
        c.onClient(mc -> {
            for (int i = 0; i < 3; i++) {
                if (mc.level.getEntity(ID + i) != null) {
                    mc.level.removeEntity(ID + i, Entity.RemovalReason.DISCARDED);
                }
            }
            return null;
        });
    }

    /** Far away for a few ticks, then beside (x, z): what a leap looks like. */
    private static void leapTo(Session c, int i, double x, double z) {
        mate(c, i, x, z - 20);
        c.ctx().waitTicks(8);
        mate(c, i, x + 1, z);
        c.ctx().waitTicks(4);
    }

    private static void sequence(Session c) throws Exception {
        arena(c);
        TerminalAuraCases.tp(c, 55.5, 6, 76.5, 0f);
        int relic = c.onClient(mc -> (Integer) Mod.call(Mod.cfg(CFG), "getCountRelic"));
        try (AutoCloseable enabled = c.onClient(mc -> Mod.with(CFG, "Enabled", true))) {
            c.onClient(mc -> Mod.call(Mod.cfg(CFG), "setCountRelic", 2));
            on(c, "MAGE", true);
            expect(c, "RELIC 0/2");
            leapTo(c, 0, 55.5, 76.5);
            leapTo(c, 1, 55.5, 76.5);
            expect(c, "RELIC 2/2");
            TerminalAuraCases.tp(c, 61.5, 6, 76.5, 0f);
            expect(c, "MAGE 0/1");
            leapTo(c, 2, 61.5, 76.5);
            expect(c, "MAGE 1/1");
            String hud = c.onClient(mc -> (String) Mod.staticCall("leapcounter.LeapCounterFeature", "hudText"));
            c.check(hud != null && hud.contains("Mage"), "HUD line: " + hud);
            // A new run (feature off and on) starts at the relic count again; on the mage spot it is the mage's at once.
            c.onClient(mc -> Mod.call(Mod.cfg(CFG), "setEnabled", false));
            c.ctx().waitTicks(3);
            c.onClient(mc -> Mod.call(Mod.cfg(CFG), "setEnabled", true));
            expect(c, "RELIC 0/2");
            TerminalAuraCases.tp(c, MX, 6, MZ, 0f);
            expect(c, "MAGE 0/1");
        } finally {
            removeMates(c);
            on(c, "MAGE", false);
            c.onClient(mc -> Mod.call(Mod.cfg(CFG), "setCountRelic", relic));
            c.hx().sidebarClear();
        }
    }

    /** The party of four in the tab list; the first teammate's class text, or DEAD. */
    private static void party(Session c, String first) {
        String self = c.onClient(mc -> mc.player.getGameProfile().name());
        c.hx().tab(List.of("[120] " + self + " (Archer L)", "[110] TkRelic0 (" + first + ")", "[100] TkRelic1 (Tank XX)",
                "[90] TkRelic2 (Berserk X)"), null, null);
        c.waitUntil("three teammates, the first " + first, mc -> ((List<?>) Mod.staticCall(PT, "teammates")).size() == 3
                && (Boolean) Mod.staticCall(PT, "isDead", "TkRelic0") == first.equals("DEAD"), 100);
    }

    /** Two of three leapt and one of them dies: one is still to come, so nothing is complete until he leaps. */
    private static void deadMate(Session c) throws Exception {
        arena(c);
        TerminalAuraCases.tp(c, 55.5, 6, 76.5, 0f);
        int relic = c.onClient(mc -> (Integer) Mod.call(Mod.cfg(CFG), "getCountRelic"));
        try (AutoCloseable enabled = c.onClient(mc -> Mod.with(CFG, "Enabled", true));
             AutoCloseable hud = c.onClient(mc -> Mod.with(CFG, "Hud", true))) {
            c.onClient(mc -> Mod.call(Mod.cfg(CFG), "setCountRelic", 4));
            party(c, "Mage XL");
            expect(c, "RELIC 0/3");
            leapTo(c, 0, 55.5, 76.5);
            leapTo(c, 1, 55.5, 76.5);
            expect(c, "RELIC 2/3");
            party(c, "DEAD");
            expect(c, "RELIC 1/2");
            c.check(!c.onClient(mc -> (Boolean) Mod.staticCall(LT, "isComplete")), "complete with one living teammate still to leap");
            String line = c.onClient(mc -> (String) Mod.staticCall("leapcounter.LeapCounterFeature", "hudText"));
            c.check(line != null && line.startsWith("§e1§7/§b2"), "HUD line: " + line);
            leapTo(c, 2, 55.5, 76.5);
            expect(c, "RELIC 2/2");
            c.check(c.onClient(mc -> (Boolean) Mod.staticCall(LT, "isComplete")), "not complete with every living teammate here");
        } finally {
            removeMates(c);
            c.onClient(mc -> Mod.call(Mod.cfg(CFG), "setCountRelic", relic));
            c.hx().tabClear();
            c.hx().sidebarClear();
            c.ctx().waitTicks(20);
            c.onClient(mc -> Mod.staticCall(PT, "clearParty"));
        }
    }

    private static void switches(Session c) throws Exception {
        String[] all = {"S1", "S2", "S3", "S4", "CORE", "RELIC", "MAGE"};
        arena(c);
        TerminalAuraCases.tp(c, 55.5, 6, 76.5, 0f);
        try (AutoCloseable enabled = c.onClient(mc -> Mod.with(CFG, "Enabled", true))) {
            c.check(!c.onClient(mc -> (Boolean) Mod.call(Mod.cfg(CFG), "isOn", section("MAGE"))), "the mage counter must ship off");
            on(c, "MAGE", true);
            for (String off : all) {
                on(c, off, false);
                c.onClient(mc -> {
                    Mod.call(Mod.cfg(CFG), "save");
                    Mod.staticCall(CFG, "load");
                    return null;
                });
                for (String s : all) {
                    int n = c.onClient(mc -> (Integer) Mod.call(Mod.cfg(CFG), "countFor", section(s)));
                    c.check(s.equals(off) ? n == 0 : n > 0, off + " off (saved and reloaded): " + s + " expects " + n);
                }
                on(c, off, true);
            }
            expect(c, "RELIC 0/4");
            on(c, "RELIC", false);
            expect(c, "MAGE 0/1");
            on(c, "MAGE", false);
            expect(c, "RELIC 0/0");
        } finally {
            on(c, "RELIC", true);
            on(c, "MAGE", false);
            c.onClient(mc -> Mod.call(Mod.cfg(CFG), "save"));
            c.hx().sidebarClear();
        }
    }

    private static void posmsg(Session c) throws Exception {
        arena(c);
        TerminalAuraCases.tp(c, 55.5, 6, 76.5, 0f);
        Object cfg = c.onClient(mc -> Mod.cfg("posmsg.PosmsgConfig"));
        Object e = c.onClient(mc -> Mod.call(cfg, "byName", "Mage Leap"));
        c.check(e != null, "no built-in Mage Leap ring");
        c.check(!(Boolean) Mod.field(e, "enabled") && (Boolean) Mod.field(e, "builtin") && (Double) Mod.field(e, "radius") == 3.0,
                "want built-in, off, radius 3");
        try (AutoCloseable enabled = c.onClient(mc -> Mod.with("posmsg.PosmsgConfig", "Enabled", true))) {
            set(e, true);
            c.ctx().waitTicks(40);
            long head = c.hx().head();
            TerminalAuraCases.tp(c, MX, 6, MZ, 0f);
            c.ctx().waitTicks(40);
            TerminalAuraCases.tp(c, MX + 0.6, 6, MZ, 0f);
            c.ctx().waitTicks(40);
            long sent = 0;
            for (JsonObject ev : c.hx().events(head, "cmd")) {
                if (ev.get("command").getAsString().equals("pc at mage leap")) {
                    sent++;
                }
            }
            c.check(sent == 1, "want \"at mage leap\" once, got " + sent);
        } finally {
            set(e, false);
            c.hx().sidebarClear();
        }
    }

    private static void set(Object entry, boolean enabled) throws ReflectiveOperationException {
        entry.getClass().getField("enabled").set(entry, enabled);
    }
}
