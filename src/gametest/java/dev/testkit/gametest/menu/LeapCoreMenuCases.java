package dev.testkit.gametest.menu;

import com.mojang.authlib.GameProfile;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.world.entity.Entity;

import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 1202-menu-leap-core (leapcore-1202): Show Who Is In Core. With the switch on in section 4, over every Leap Order mode:
 * the faint quadrant outline sits on the quarter of the real leap button (compared with the boxes the menu draws with
 * the filter off), Only Show Players In Core keeps every button in its own quarter and hides the rest, nobody in Core
 * (or section 3, or the switch off) lists everyone, a dead or out-of-range teammate is never in Core, the outline is
 * really drawn (pixel diff, picture kept) and the three settings survive a reload.
 */
final class LeapCoreMenuCases {

    private static final String CFG = "spiritleap.SpiritLeapOverlayConfig";
    private static final String CORE = "spiritleap.CoreWho";
    private static final String TRACKER = "leveraura.P3SectionTracker";
    private static final String PT = "leapmenu.PartyTracker";
    private static final List<String> PARTY = LeapBatchMenuCases.PARTY;
    private static final int BASE = 1_202_100;

    private LeapCoreMenuCases() {
    }

    static void register(Session s) {
        MenuSuite.test(s, "1202-menu-leap-core", LeapCoreMenuCases::core);
    }

    /** Mates standing in the core box ({@code in}) or far from it; a name missing from both is not in the world. */
    private static void place(Session c, Set<String> in, Set<String> out) {
        c.onClient(mc -> {
            for (int i = 0; i < PARTY.size(); i++) {
                String n = PARTY.get(i);
                int id = BASE + i;
                Entity e = mc.level.getEntity(id);
                boolean want = in.contains(n) || out.contains(n);
                if (!want) {
                    if (e != null) {
                        mc.level.removeEntity(id, Entity.RemovalReason.DISCARDED);
                    }
                    continue;
                }
                double x = in.contains(n) ? 50 + i : -20 - i;
                double y = in.contains(n) ? 120 : 70;
                double z = in.contains(n) ? 80 : 0;
                if (e == null) {
                    RemotePlayer p = new RemotePlayer(mc.level, new GameProfile(UUID.randomUUID(), n));
                    p.setId(id);
                    p.setPos(x, y, z);
                    mc.level.addEntity(p);
                } else {
                    e.setPos(x, y, z);
                }
            }
            return null;
        });
    }

    private static boolean[] lit(Session c) {
        return c.onClient(mc -> (boolean[]) Mod.staticCall(CORE, "litForTest"));
    }

    private static int count(boolean[] b) {
        int n = 0;
        for (boolean x : b) {
            n += x ? 1 : 0;
        }
        return n;
    }

    private static boolean[] want(List<String> full, Set<String> in) {
        boolean[] w = new boolean[4];
        for (int i = 0; i < 4; i++) {
            w[i] = !full.get(i).isEmpty() && in.contains(full.get(i));
        }
        return w;
    }

    private static void awaitLit(Session c, boolean[] w, String why) {
        c.waitUntil(why + " lit " + Arrays.toString(w), mc -> Arrays.equals((boolean[]) Mod.staticCall(CORE, "litForTest"), w), 80);
    }

    private static void section(Session c, int section) {
        c.onClient(mc -> {
            Mod.setField(TRACKER, "section", section);
            Mod.setField(TRACKER, "sawGoldorStart", true);
            return null;
        });
    }

    @SuppressWarnings("unchecked")
    static void core(Session c) throws Exception {
        MenuKit.reset(c);
        LeapBatchMenuCases.Saved sv = LeapBatchMenuCases.setUp(c);
        int gui = LeapBatchMenuCases.gui2(c);
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set(CFG, "Enabled", true).set(CFG, "ShowHeads", false).set(CFG, "ShowCore", true)
                    .set(CFG, "CoreHighlight", true).set(CFG, "CoreOnly", false);
            c.onClient(mc -> {
                Mod.staticCall(PT, "noteTeammates", PARTY);
                Map<String, Object> classes = (Map<String, Object>) Mod.field(PT, "CLASSES");
                classes.put("loanna", Mod.enumValue("dungeonclass.DungeonClass", "MAGE"));
                classes.put("loben", Mod.enumValue("dungeonclass.DungeonClass", "TANK"));
                classes.put("locara", Mod.enumValue("dungeonclass.DungeonClass", "HEALER"));
                classes.put("lodev", Mod.enumValue("dungeonclass.DungeonClass", "BERSERKER"));
                Mod.staticCall("secrets.DungeonState", "setRoomSim", true);
                return null;
            });
            c.ctx().waitTicks(3); // the tick has polled the tracker once (a new world resets it), now set the section
            for (String mode : List.of("ODIN", "CLASS_AZ", "CLASS_ZA", "HYPIXEL")) {
                c.onClient(mc -> Mod.call(Mod.cfg("leapmenu.LeapMenuConfig"), "setDefaultOrder",
                        Mod.enumValue("leapmenu.LeapOrderMode", mode)));
                Set<String> none = Set.of();
                // the real button of everyone: the boxes with Only Show off, nobody in Core
                section(c, 4);
                place(c, none, Set.copyOf(PARTY));
                c.onClient(mc -> Mod.with(CFG, "CoreOnly", false));
                LeapBatchMenuCases.open(c, LeapBatchMenuCases.spec("keep"));
                List<String> full = LeapBatchMenuCases.drawnSpots(c);
                MenuKit.reset(c);
                c.check(new java.util.HashSet<>(full).containsAll(PARTY), mode + ": the full menu shows " + full);

                // 0 in Core: nothing lit, Only Show on still lists everyone
                c.onClient(mc -> Mod.with(CFG, "CoreOnly", true));
                awaitLit(c, new boolean[4], mode + " 0 in core");
                LeapBatchMenuCases.open(c, LeapBatchMenuCases.spec("keep"));
                c.check(LeapBatchMenuCases.drawnSpots(c).equals(full), mode + ": nobody in Core must show everyone, got "
                        + LeapBatchMenuCases.drawnSpots(c));
                MenuKit.reset(c);

                // 1 in Core
                Set<String> one = Set.of("LoCara");
                place(c, one, Set.of("LoAnna", "LoBen", "LoDev"));
                awaitLit(c, want(full, one), mode + " 1 in core");
                c.check(count(lit(c)) == 1, mode + ": one quadrant lit");
                LeapBatchMenuCases.open(c, LeapBatchMenuCases.spec("keep"));
                List<String> f1 = LeapBatchMenuCases.drawnSpots(c);
                MenuKit.reset(c);
                for (int i = 0; i < 4; i++) {
                    String exp = one.contains(full.get(i)) ? full.get(i) : "";
                    c.check(f1.get(i).equals(exp), mode + ": spot " + i + " is '" + f1.get(i) + "', want '" + exp + "' (full " + full + ")");
                }

                // 2 in Core, one dead teammate stays out; one out of range stays out
                Set<String> two = Set.of("LoAnna", "LoDev");
                c.onClient(mc -> {
                    ((Collection<String>) Mod.field(PT, "DEAD")).add("lodev");
                    return null;
                });
                place(c, two, Set.of("LoBen")); // LoCara is no longer in the world at all
                Set<String> alive = Set.of("LoAnna");
                awaitLit(c, want(full, alive), mode + " 2 in core, one dead");
                c.onClient(mc -> {
                    ((Collection<String>) Mod.field(PT, "DEAD")).remove("lodev");
                    return null;
                });
                awaitLit(c, want(full, two), mode + " 2 in core");
                c.check(count(lit(c)) == 2, mode + ": two quadrants lit");

                // section 3: nothing lit, full menu
                section(c, 3);
                awaitLit(c, new boolean[4], mode + " not S4");
                LeapBatchMenuCases.open(c, LeapBatchMenuCases.spec("keep"));
                c.check(LeapBatchMenuCases.drawnSpots(c).equals(full), mode + ": outside S4 the menu lists " + LeapBatchMenuCases.drawnSpots(c));
                MenuKit.reset(c);
            }

            // the outline is really drawn: a frame with a quadrant lit differs from one without
            section(c, 4);
            c.onClient(mc -> Mod.call(Mod.cfg("leapmenu.LeapMenuConfig"), "setDefaultOrder", Mod.enumValue("leapmenu.LeapOrderMode", "HYPIXEL")));
            place(c, Set.of("LoAnna"), Set.of("LoBen", "LoCara", "LoDev"));
            awaitLit(c, new boolean[]{true, false, false, false}, "LoAnna top-left");
            BufferedImage on = LeapBatchMenuCases.shot(c, "core-outline-on");
            c.onClient(mc -> Mod.with(CFG, "CoreHighlight", false));
            c.waitUntil("no outline", mc -> Arrays.equals((boolean[]) Mod.staticCall(CORE, "litForTest"), new boolean[4]), 80);
            BufferedImage off = LeapBatchMenuCases.shot(c, "core-outline-off");
            int w = on.getWidth() / 2;
            int h = on.getHeight() / 2;
            int tl = LeapBatchMenuCases.diff(off, on, new int[]{0, 0, w, h});
            int rest = LeapBatchMenuCases.diff(off, on, new int[]{w + 2, 0, on.getWidth(), on.getHeight()})
                    + LeapBatchMenuCases.diff(off, on, new int[]{0, h + 2, w, on.getHeight()});
            c.check(tl > 100, "the top-left outline changed only " + tl + " pixel(s)");
            c.check(rest < tl / 4, "the other quarters changed " + rest + " pixel(s) against " + tl + " in the lit one");
            c.note("Highlight Core Quadrant: " + tl + " pixel(s) differ in the lit quarter, " + rest + " elsewhere");

            // S4 over: gone
            c.onClient(mc -> Mod.with(CFG, "CoreHighlight", true));
            awaitLit(c, new boolean[]{true, false, false, false}, "back on");
            section(c, 5);
            awaitLit(c, new boolean[4], "section 5 (core opening)");

            // settings survive a reload
            c.onClient(mc -> {
                Mod.call(Mod.cfg(CFG), "save");
                Mod.staticCall(CFG, "load");
                return null;
            });
            for (String p : List.of("ShowCore", "CoreOnly", "CoreHighlight")) {
                Object v = c.onClient(mc -> Mod.call(Mod.cfg(CFG), "is" + p));
                c.check(Boolean.TRUE.equals(v), p + " did not survive a reload: " + v);
            }
        } finally {
            LeapBatchMenuCases.guiBack(c, gui);
            MenuKit.reset(c);
            c.onClient(mc -> {
                Mod.setField(TRACKER, "section", 1);
                Mod.setField(TRACKER, "sawGoldorStart", false);
                ((Map<String, Object>) Mod.field(PT, "CLASSES")).clear();
                ((Collection<String>) Mod.field(PT, "DEAD")).clear();
                Mod.staticCall("secrets.DungeonState", "setRoomSim", false);
                for (int i = 0; i < PARTY.size(); i++) {
                    if (mc.level != null && mc.level.getEntity(BASE + i) != null) {
                        mc.level.removeEntity(BASE + i, Entity.RemovalReason.DISCARDED);
                    }
                }
                return null;
            });
            LeapBatchMenuCases.restore(c, sv);
        }
    }
}
