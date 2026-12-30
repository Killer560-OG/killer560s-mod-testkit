package dev.testkit.gametest.ui;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.mod.Mod;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import net.minecraft.client.renderer.state.gui.GuiTextRenderState;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Entity;

import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * killer560's 2026-10-15 small dungeon list (mod branch small-dungeon-1015), the parts a singleplayer world proves.
 *
 * <p>1051 Thorn: the cheat-only "All Mobs Through Walls" (every living mob but bats) and "Bats Through Walls" switches.
 * A cow and a bat stand behind a wall; with the Spirit Mob Highlight on (line of sight) neither is picked, with the
 * cheat switch on its target is, flagged as drawn through walls. The legit jar has neither row and picks nothing even
 * with the saved flags on.
 *
 * <p>1052 Dungeon ESP: the ESP has no color of its own (no "Wither Boss Color" row, no saved witherColor) and draws in the
 * Wither Boss Highlight's color; the Tracer row is on both builds and, without the cheat ESP, a tracer goes only to a
 * wither that can be seen.
 *
 * <p>1053 Secrets HUD: a "Secrets Text Color" setting; the HUD line is drawn in it and it survives a config reload.
 */
final class SmallDungeonCases {

    private static final String TH_CFG = "thorn.ThornConfig";
    private static final String TH_ESP = "thorn.ThornEspFeature";
    private static final String ESP_CFG = "mobesp.MobEspConfig";
    private static final String ESP = "mobesp.MobEspFeature";
    private static final String DI_CFG = "dungeoninfo.DungeonInfoConfig";
    private static final String STATE = "com.killer560.hub.secrets.DungeonState";

    private SmallDungeonCases() {
    }

    // =================================================================================================================
    // 1051 Thorn through-walls switches
    // =================================================================================================================

    static void thornThroughWalls(UiCase c) throws Exception {
        Map<Path, byte[]> saved = DungeonB2Cases.snapshotConfig(c, TH_CFG);
        Difficulty[] old = new Difficulty[1];
        boolean cheat = Mod.isCheat();
        try {
            old[0] = c.onClient(mc -> mc.getSingleplayerServer().getWorldData().getDifficulty());
            DungeonB2Cases.server(c, s -> s.setDifficulty(Difficulty.EASY, true));
            DungeonB2Cases.command(c, "kill @e[tag=sd15]");
            DungeonB2Cases.command(c, "tp @a 40.5 -60 30.5 -90 0");
            wall(c, true);
            DungeonB2Cases.command(c, "summon cow 46.5 -60 30.5 {NoAI:1b,Silent:1b,PersistenceRequired:1b,Tags:[\"sd15\"]}");
            DungeonB2Cases.command(c, "summon bat 46.5 -58 32.5 {NoAI:1b,Silent:1b,PersistenceRequired:1b,Tags:[\"sd15\"]}");
            c.ticks(20);

            // ---- the tab ----
            Screen s = DungeonB2Cases.openTab(c, "Thorn (F4)");
            List<String> rows = DungeonB2Cases.labels(c, s);
            c.note("Thorn rows: " + rows);
            boolean allRow = rows.stream().anyMatch(l -> l.startsWith("All Mobs Through Walls:"));
            boolean batRow = rows.stream().anyMatch(l -> l.startsWith("Bats Through Walls:"));
            c.onClient(mc -> {
                McCompat.setScreen(mc, null);
                return null;
            });
            if (cheat) {
                c.check(allRow && batRow, "the cheat Thorn tab has no All Mobs / Bats Through Walls switches (" + allRow + "/" + batRow + ")");
            } else {
                c.check(!allRow && !batRow, "the legit Thorn tab shows a cheat through-walls switch");
            }

            Object cfg = c.onClient(mc -> Mod.cfg(TH_CFG));
            boolean hasSetters = c.onClient(mc -> {
                for (Method m : cfg.getClass().getMethods()) {
                    if (m.getName().equals("setAllMobsThroughWalls")) {
                        return true;
                    }
                }
                return false;
            });
            c.check(hasSetters, "ThornConfig has no setAllMobsThroughWalls");
            if (!hasSetters) {
                return;
            }
            int[] ids = c.onClient(mc -> {
                int cow = -1;
                int bat = -1;
                for (Entity e : mc.level.entitiesForRendering()) {
                    if (e instanceof net.minecraft.world.entity.animal.cow.AbstractCow) {
                        cow = e.getId();
                    } else if (e instanceof net.minecraft.world.entity.ambient.Bat) {
                        bat = e.getId();
                    }
                }
                return new int[]{cow, bat};
            });
            c.check(ids[0] >= 0 && ids[1] >= 0, "the cow / bat never reached the client (" + ids[0] + "/" + ids[1] + ") - nothing measured");
            if (ids[0] < 0 || ids[1] < 0) {
                return;
            }

            // ---- control: the line-of-sight highlight does not see through the wall ----
            setFlags(c, cfg, false, false, true);
            Set<Integer> ctl = picked(c);
            c.note("Spirit Mob Highlight on, wall between: picked " + ctl);
            c.check(!ctl.contains(ids[0]) && !ctl.contains(ids[1]), "premise: the wall did not hide the cow / bat from the line-of-sight highlight");

            // ---- All Mobs ----
            setFlags(c, cfg, true, false, false);
            Set<Integer> mobs = picked(c);
            Set<Integer> mobsForced = forced(c);
            c.note("All Mobs Through Walls: picked " + mobs + ", through walls " + mobsForced);
            // ---- Bats ----
            setFlags(c, cfg, false, true, false);
            Set<Integer> bats = picked(c);
            Set<Integer> batsForced = forced(c);
            c.note("Bats Through Walls: picked " + bats + ", through walls " + batsForced);
            // ---- both ----
            setFlags(c, cfg, true, true, false);
            Set<Integer> both = picked(c);
            c.note("both: picked " + both);
            // ---- neither ----
            setFlags(c, cfg, false, false, false);
            Set<Integer> none = picked(c);
            if (cheat) {
                c.check(mobs.contains(ids[0]) && mobsForced.contains(ids[0]), "All Mobs Through Walls did not pick the cow behind the wall");
                c.check(!mobs.contains(ids[1]), "All Mobs Through Walls picked the bat");
                c.check(bats.contains(ids[1]) && batsForced.contains(ids[1]), "Bats Through Walls did not pick the bat behind the wall");
                c.check(!bats.contains(ids[0]), "Bats Through Walls picked the cow");
                c.check(both.contains(ids[0]) && both.contains(ids[1]), "both switches did not pick both");
                c.check(none.isEmpty(), "with every switch off something is still picked: " + none);
            } else {
                c.check(mobs.isEmpty() && bats.isEmpty() && both.isEmpty(), "legit jar: the saved flags picked targets (" + mobs + bats + both + ")");
            }
            setFlags(c, cfg, true, true, false);
            Mod.call(cfg, "save");
            Path file = saved.keySet().iterator().next();
            String json = Files.readString(file);
            c.check(json.contains("allMobsThroughWalls") && json.contains("batsThroughWalls"), "the switches are not saved");
            c.onClient(mc -> Mod.staticCall(TH_CFG, "load"));
            Object cfg2 = c.onClient(mc -> Mod.cfg(TH_CFG));
            boolean back = c.onClient(mc -> (Boolean) Mod.call(cfg2, "getAllMobsThroughWallsRaw")
                    && (Boolean) Mod.call(cfg2, "getBatsThroughWallsRaw"));
            c.check(back, "the switches did not survive a reload");
        } finally {
            DungeonB2Cases.command(c, "kill @e[tag=sd15]");
            wall(c, false);
            if (old[0] != null) {
                DungeonB2Cases.server(c, s -> s.setDifficulty(old[0], true));
            }
            c.onClient(mc -> {
                McCompat.setScreen(mc, null);
                return null;
            });
            DungeonB2Cases.restoreConfig(c, saved, TH_CFG);
            c.onClient(mc -> {
                Mod.staticCall(TH_ESP, "reset");
                return null;
            });
        }
    }

    // =================================================================================================================
    // 1213 Thorn stun spot 3 position and Class Adaptive Spots
    // =================================================================================================================

    @SuppressWarnings("unchecked")
    static void thornAdaptiveSpots(UiCase c) throws Exception {
        Map<Path, byte[]> saved = DungeonB2Cases.snapshotConfig(c, TH_CFG);
        Path file = saved.keySet().iterator().next();
        Map<String, Object> classes = (Map<String, Object>) Mod.field("leapmenu.PartyTracker", "CLASSES");
        String me = c.onClient(mc -> mc.player.getGameProfile().name().toLowerCase(java.util.Locale.US));
        Object oldClass = c.onClient(mc -> classes.get(me));
        try {
            Files.deleteIfExists(file);
            c.onClient(mc -> Mod.staticCall(TH_CFG, "load"));
            String fresh = stunSpots(c, false);
            c.check(fresh.equals("Stun 1@-5,83,27 Stun 2@27,81,18 Stun 3@5,68,4"), "built-in spots: " + fresh);

            // A list saved by an older jar holds the old third spot.
            Files.createDirectories(file.getParent());
            Files.writeString(file, "{\"stunSpotList\":[{\"x\":-5,\"y\":83,\"z\":27,\"label\":\"Stun 1\",\"floor\":\"ANY\"},"
                    + "{\"x\":27,\"y\":81,\"z\":18,\"label\":\"Stun 2\",\"floor\":\"ANY\"},"
                    + "{\"x\":6,\"y\":68,\"z\":4,\"label\":\"Stun 3\",\"floor\":\"ANY\"}]}");
            c.onClient(mc -> Mod.staticCall(TH_CFG, "load"));
            String loaded = stunSpots(c, false);
            c.check(loaded.equals(fresh), "an old saved list was not moved: " + loaded);

            // The stun spot rows show only while Stun Spot Waypoints is on.
            c.onClient(mc -> Mod.call(Mod.cfg(TH_CFG), "setStunSpots", true));
            Screen s =DungeonB2Cases.openTab(c, "Thorn (F4)");
            List<String> rows = DungeonB2Cases.labels(c, s);
            c.onClient(mc -> {
                McCompat.setScreen(mc, null);
                return null;
            });
            c.check(rows.stream().anyMatch(l -> l.startsWith("Class Adaptive Spots:") && l.contains("OFF")),
                    "no Class Adaptive Spots row that starts OFF: " + rows);

            String[][] want = {
                    {"TANK", "Stun 1@5,68,4 Stun 2@27,81,18"},
                    {"HEALER", "Stun 1@-5,83,27 Stun 2@27,81,18"},
                    {"BERSERKER", "Stun 1@27,81,18"},
                    {"MAGE", ""},
                    {"ARCHER", ""},
                    {null, ""}};
            for (String[] w : want) {
                c.onClient(mc -> w[0] == null ? classes.remove(me)
                        : classes.put(me, Mod.enumValue("dungeonclass.DungeonClass", w[0])));
                String off = stunSpots(c, false);
                String on = stunSpots(c, true);
                c.note("class " + w[0] + ": off [" + off + "] adaptive [" + on + "]");
                c.check(off.equals(fresh), "adaptive off, class " + w[0] + ": " + off);
                c.check(on.equals(w[1]), "adaptive on, class " + w[0] + ": " + on + ", wanted " + w[1]);
            }
            Object cfg = c.onClient(mc -> Mod.cfg(TH_CFG));
            c.onClient(mc -> Mod.call(cfg, "setStunSpotsAdaptive", true));
            c.onClient(mc -> Mod.call(cfg, "save"));
            c.onClient(mc -> Mod.staticCall(TH_CFG, "load"));
            c.check(c.onClient(mc -> (Boolean) Mod.get(TH_CFG, "isStunSpotsAdaptive")), "the switch did not survive a reload");
        } finally {
            c.onClient(mc -> oldClass == null ? classes.remove(me) : classes.put(me, oldClass));
            DungeonB2Cases.restoreConfig(c, saved, TH_CFG);
        }
    }

    // =================================================================================================================
    // 1214 Remove Stun Spots menu
    // =================================================================================================================

    static void thornRemoveMenu(UiCase c) throws Exception {
        Map<Path, byte[]> saved = DungeonB2Cases.snapshotConfig(c, TH_CFG);
        Path file = saved.keySet().iterator().next();
        try {
            Files.deleteIfExists(file);
            c.onClient(mc -> Mod.staticCall(TH_CFG, "load"));
            Screen hidden = DungeonB2Cases.openTab(c, "Thorn (F4)");
            c.check(DungeonB2Cases.labels(c, hidden).stream().noneMatch(l -> l.startsWith("Remove Stun Spots")),
                    "Remove Stun Spots shows while Stun Spot Waypoints is off");
            c.onClient(mc -> Mod.call(Mod.cfg(TH_CFG), "setStunSpots", true));
            Screen tab = DungeonB2Cases.openTab(c, "Thorn (F4)");
            List<String> rows = DungeonB2Cases.labels(c, tab);
            c.check(rows.stream().noneMatch(l -> l.startsWith("Remove Last Stun Spot")), "the old button is still there: " + rows);
            double[] open = DungeonB2Cases.widget(c, tab, "Remove Stun Spots: 3 saved", false);
            DungeonB2Cases.realClick(c, tab, open[0] + open[2] / 2, open[1] + open[3] / 2, 0);
            Screen menu = c.onClient(mc -> McCompat.screen(mc));
            c.check(menu.getClass().getSimpleName().equals("StunSpotListScreen"), "opened " + menu.getClass().getName());
            // The middle spot's Remove.
            c.clickWidget(menu, button(c, menu, "Remove", 1));
            String want = "Stun 1@-5,83,27 Stun 3@5,68,4";
            String now = stunSpots(c, false);
            c.check(now.equals(want), "after removing the middle spot: " + now);
            c.onClient(mc -> Mod.staticCall(TH_CFG, "load"));
            String reloaded = stunSpots(c, false);
            c.check(reloaded.equals(want), "the removal did not survive a reload: " + reloaded);
            c.clickWidget(menu, button(c, menu, "Back", 0));
            Screen back = c.onClient(mc -> McCompat.screen(mc));
            c.check(back == tab, "Back did not return to the Thorn tab: " + back);
            c.check(DungeonB2Cases.labels(c, back).contains("Remove Stun Spots: 2 saved"),
                    "count not refreshed: " + DungeonB2Cases.labels(c, back));
            int next = c.onClient(mc -> (Integer) Mod.call(Mod.cfg(TH_CFG), "nextStunSpotNumber"));
            c.check(next == 2, "next added spot would be numbered " + next);
        } finally {
            c.onClient(mc -> {
                McCompat.setScreen(mc, null);
                return null;
            });
            DungeonB2Cases.restoreConfig(c, saved, TH_CFG);
        }
    }

    private static AbstractWidget button(UiCase c, Screen s, String label, int nth) {
        AbstractWidget found = c.onClient(mc -> s.children().stream()
                .filter(w -> w instanceof AbstractWidget a && ModScreenDriver.label(a).equals(label))
                .map(AbstractWidget.class::cast).skip(nth).findFirst().orElse(null));
        c.check(found != null, "no button '" + label + "' #" + nth);
        return found;
    }

    /** The spots the renderer draws with the switch set as given, as "label@x,y,z". */
    private static String stunSpots(UiCase c, boolean adaptive) {
        return c.onClient(mc -> {
            Object cfg = Mod.cfg(TH_CFG);
            if (adaptive) {
                Mod.call(cfg, "setStunSpotsAdaptive", true);
            }
            Object list = adaptive ? Mod.staticCall("thorn.StunSpotWaypoints", "shown", cfg) : Mod.call(cfg, "getStunSpots");
            StringBuilder out = new StringBuilder();
            for (Object o : (List<?>) list) {
                out.append(out.isEmpty() ? "" : " ").append(Mod.call(o, "label")).append('@')
                        .append(((Double) Mod.call(o, "x")).intValue()).append(',')
                        .append(((Double) Mod.call(o, "y")).intValue()).append(',')
                        .append(((Double) Mod.call(o, "z")).intValue());
            }
            if (adaptive) {
                Mod.call(cfg, "setStunSpotsAdaptive", false);
            }
            return out.toString();
        });
    }

    /** The test wall (x 42, y -60..-52, z 24..37), set on the server block by block: a /fill typed after case 687 did nothing
     *  (the server kept air, 1051 failed its premise on merged main 2026-10-15) while setBlock worked. Waits for the client to
     *  show the change before returning. */
    static void wall(UiCase c, boolean up) {
        DungeonB2Cases.server(c, sv -> {
            var state = up ? net.minecraft.world.level.block.Blocks.STONE.defaultBlockState()
                    : net.minecraft.world.level.block.Blocks.AIR.defaultBlockState();
            for (int z = 24; z <= 37; z++) {
                for (int y = -60; y <= -52; y++) {
                    sv.overworld().setBlock(new net.minecraft.core.BlockPos(42, y, z), state, 3);
                }
            }
        });
        boolean shown = false;
        for (int i = 0; i < 40 && !shown; i++) {
            c.ticks(1);
            shown = c.onClient(mc -> mc.level.getBlockState(new net.minecraft.core.BlockPos(42, -58, 30)).isAir() != up);
        }
        c.check(shown, "the client never showed the wall " + (up ? "up" : "removed"));
    }

    private static void setFlags(UiCase c, Object cfg, boolean allMobs, boolean bats, boolean spiritMobs) {
        c.onClient(mc -> {
            Mod.call(cfg, "setAllMobsThroughWalls", allMobs);
            Mod.call(cfg, "setBatsThroughWalls", bats);
            Mod.call(cfg, "setMobEsp", spiritMobs);
            Mod.call(cfg, "setBearEsp", false);
            Mod.call(cfg, "setBowEsp", false);
            Mod.call(cfg, "setThornEsp", false);
            Mod.call(cfg, "setThroughWalls", false);
            return null;
        });
    }

    @SuppressWarnings("unchecked")
    private static Set<Integer> picked(UiCase c) {
        return c.onClient(mc -> {
            Mod.staticCall(TH_ESP, "tick", mc);
            return Set.copyOf(((Map<Integer, Integer>) Mod.field(Mod.ROOT + TH_ESP, "targets")).keySet());
        });
    }

    @SuppressWarnings("unchecked")
    private static Set<Integer> forced(UiCase c) {
        return c.onClient(mc -> Set.copyOf((Set<Integer>) Mod.field(Mod.ROOT + TH_ESP, "forcedIds")));
    }

    // =================================================================================================================
    // 1052 Dungeon ESP color + tracer
    // =================================================================================================================

    static void espColourTracer(UiCase c) throws Exception {
        Map<Path, byte[]> saved = DungeonB2Cases.snapshotConfig(c, ESP_CFG);
        Difficulty[] old = new Difficulty[1];
        boolean cheat = Mod.isCheat();
        int mine = 0xFF123456;
        try {
            old[0] = c.onClient(mc -> mc.getSingleplayerServer().getWorldData().getDifficulty());
            DungeonB2Cases.server(c, s -> s.setDifficulty(Difficulty.EASY, true));
            DungeonB2Cases.command(c, "kill @e[tag=sd15]");
            DungeonB2Cases.command(c, "tp @a 40.5 -60 30.5 -90 0");
            wall(c, false);
            DungeonB2Cases.command(c, "summon wither 47.5 -60 30.5 {NoAI:1b,Invul:0,Silent:1b,PersistenceRequired:1b,Tags:[\"sd15\"]}");
            c.onClient(mc -> {
                Mod.setField(STATE, "simOverrideActive", true);
                Object e = Mod.cfg(ESP_CFG);
                Mod.call(e, "setStarredMobs", false);
                Mod.call(e, "setBats", false);
                Mod.call(e, "setMobEsp", false);
                Mod.call(e, "setWithers", false);
                Mod.call(e, "setWitherHighlight", true);
                Mod.call(e, "setWitherHighlightColor", mine);
                Mod.call(e, "setWitherTracer", true);
                return null;
            });
            c.ticks(20);
            int id = c.onClient(mc -> {
                for (Entity e : mc.level.entitiesForRendering()) {
                    if (e instanceof net.minecraft.world.entity.boss.wither.WitherBoss) {
                        return e.getId();
                    }
                }
                return -1;
            });
            c.check(id >= 0, "the wither never reached the client - nothing measured");
            if (id < 0) {
                return;
            }

            // ---- rows ----
            Screen s = DungeonB2Cases.openTab(c, cheat ? "Dungeon Mob Highlight" : "Starred Mob Hitboxes");
            List<String> rows = DungeonB2Cases.labels(c, s);
            c.note("ESP tab rows: " + rows);
            c.check(rows.stream().noneMatch(l -> l.startsWith("Wither Boss Color") || l.startsWith("Wither Boss Color")),
                    "the 'Wither Boss Color' row is still there");
            c.check(rows.stream().anyMatch(l -> l.startsWith("Tracer:")), "no Tracer row in the Wither Boss Highlight section");
            for (String boss : new String[]{"Maxor:", "Storm:", "Goldor:", "Necron:"}) {
                c.check(rows.stream().anyMatch(l -> l.startsWith(boss)), "no " + boss + " boss row while the highlight is on");
            }
            c.onClient(mc -> {
                McCompat.setScreen(mc, null);
                return null;
            });
            Object e0 = c.onClient(mc -> Mod.cfg(ESP_CFG));
            boolean hasOldColour = c.onClient(mc -> {
                for (Method m : e0.getClass().getMethods()) {
                    if (m.getName().equals("getWitherColor")) {
                        return true;
                    }
                }
                return false;
            });
            c.check(!hasOldColour, "MobEspConfig still has a separate wither (ESP) color");
            c.onClient(mc -> Mod.call(e0, "save"));
            String json = Files.readString(saved.keySet().iterator().next());
            c.check(!json.contains("witherColor\""), "the config still saves a separate witherColor");

            // ---- legit highlight: a visible wither gets a tracer, a hidden one does not ----
            Map<String, Object> seen = looked(c, id);
            c.note("highlight only, in sight: glow " + seen.get("glow") + ", tracer " + seen.get("tracer"));
            c.check(Integer.valueOf(mine).equals(seen.get("glow")), "the highlight does not draw the wither in the highlight color: " + seen.get("glow"));
            c.check(Integer.valueOf(mine).equals(seen.get("tracer")), "no tracer to a visible wither with only the highlight on: " + seen.get("tracer"));
            wall(c, true);
            c.ticks(12);
            Map<String, Object> hidden = looked(c, id);
            c.note("highlight only, behind a wall: glow " + hidden.get("glow") + ", tracer " + hidden.get("tracer"));
            c.check(hidden.get("tracer") == null, "a tracer went to a wither behind a wall without the cheat ESP");
            c.check(hidden.get("glow") == null && hidden.get("box") == null, "the legit highlight drew a wither behind a wall");
            c.onClient(mc -> Mod.call(e0, "setWitherTracer", false));
            wall(c, false);
            c.ticks(12);
            Map<String, Object> off = looked(c, id);
            c.check(off.get("tracer") == null, "a tracer is drawn with Tracer off");

            // ---- per-boss switches (espname-1118): boss phase P1 = Maxor; his switch off = no highlight, no tracer ----
            c.onClient(mc -> {
                Mod.call(e0, "setWitherTracer", true);
                Mod.setField(Mod.ROOT + "fastleap.Floor7Tracker", "phase",
                        Mod.enumValue(Mod.ROOT + "fastleap.Floor7Tracker$Phase", "P1"));
                Mod.call(e0, "setWitherBoss", 0, false);
                return null;
            });
            c.ticks(12);
            Map<String, Object> maxorOff = looked(c, id);
            c.check(maxorOff.get("glow") == null && maxorOff.get("box") == null && maxorOff.get("tracer") == null,
                    "Maxor switched off, in P1, the wither is still highlighted: " + maxorOff);
            c.onClient(mc -> {
                Mod.call(e0, "setWitherBoss", 0, true);
                Mod.call(e0, "setWitherBoss", 1, false);
                return null;
            });
            c.ticks(12);
            Map<String, Object> stormOff = looked(c, id);
            c.check(Integer.valueOf(mine).equals(stormOff.get("glow")) && Integer.valueOf(mine).equals(stormOff.get("tracer")),
                    "Storm switched off hid the P1 (Maxor) wither: " + stormOff);
            c.onClient(mc -> Mod.call(e0, "setWitherBoss", 1, true));

            // ---- the cheat ESP: same color, through walls, tracer to every wither ----
            if (cheat) {
                // Mob ESP alone never draws a wither; Wither ESP alone does, through the wall.
                c.onClient(mc -> {
                    Mod.call(e0, "setWitherHighlight", false);
                    Mod.call(e0, "setMobEsp", true);
                    Mod.call(e0, "setWithers", false);
                    Mod.call(e0, "setWitherTracer", true);
                    return null;
                });
                wall(c, true);
                c.ticks(12);
                Map<String, Object> mobOnly = looked(c, id);
                c.check(mobOnly.get("glow") == null && mobOnly.get("box") == null && mobOnly.get("tracer") == null,
                        "Mob ESP alone drew a wither: " + mobOnly);
                c.onClient(mc -> {
                    Mod.call(e0, "setMobEsp", false);
                    Mod.call(e0, "setWithers", true);
                    return null;
                });
                wall(c, true);
                c.ticks(12);
                Map<String, Object> esp = looked(c, id);
                c.note("ESP on, behind a wall: box " + esp.get("box") + ", tracer " + esp.get("tracer"));
                c.check(Integer.valueOf(mine).equals(esp.get("box")), "the ESP did not draw the wither in the highlight color: " + esp.get("box"));
                c.check(Integer.valueOf(mine).equals(esp.get("tracer")), "the ESP tracer is missing or not in the highlight color: " + esp.get("tracer"));
                c.onClient(mc -> Mod.call(e0, "setWitherBoss", 0, false));
                c.ticks(12);
                Map<String, Object> espOff = looked(c, id);
                c.check(espOff.get("box") == null && espOff.get("tracer") == null,
                        "Maxor off in P1: the Wither ESP still draws him: " + espOff);
            }
        } finally {
            c.onClient(mc -> {
                Mod.setField(STATE, "simOverrideActive", false);
                McCompat.setScreen(mc, null);
                return null;
            });
            DungeonB2Cases.command(c, "kill @e[tag=sd15]");
            wall(c, false);
            if (old[0] != null) {
                DungeonB2Cases.server(c, s -> s.setDifficulty(old[0], true));
            }
            DungeonB2Cases.restoreConfig(c, saved, ESP_CFG);
        }
    }

    /** What the Dungeon ESP holds for the wither right now: glow color, box color, tracer color (null = none). */
    @SuppressWarnings("unchecked")
    private static Map<String, Object> looked(UiCase c, int id) {
        return c.onClient(mc -> {
            Map<String, Object> out = new java.util.HashMap<>();
            Map<Integer, Integer> glow = (Map<Integer, Integer>) Mod.field(Mod.ROOT + ESP, "glowTargets");
            Map<Integer, Object> box = (Map<Integer, Object>) Mod.field(Mod.ROOT + ESP, "boxTargets");
            Map<Integer, Integer> tracer = (Map<Integer, Integer>) Mod.field(Mod.ROOT + ESP, "tracerTargets");
            out.put("glow", glow.get(id));
            Object b = box.get(id);
            out.put("box", b == null ? null : Mod.call(b, "argb"));
            out.put("tracer", tracer.get(id));
            return out;
        });
    }

    // =================================================================================================================
    // 1053 Secrets HUD color
    // =================================================================================================================

    static void secretsHudColour(UiCase c) throws Exception {
        Map<Path, byte[]> saved = DungeonB2Cases.snapshotConfig(c, DI_CFG);
        int mine = 0xFF22CC44;
        try {
            Object cfg = c.onClient(mc -> Mod.cfg(DI_CFG));
            boolean has = c.onClient(mc -> {
                for (Method m : cfg.getClass().getMethods()) {
                    if (m.getName().equals("setTextColor")) {
                        return true;
                    }
                }
                return false;
            });
            c.check(has, "DungeonInfoConfig has no setTextColor");
            // Since mod doc-auto-1101 (killer560 2026-11-01: merge Secret Clicked, Secret Sound and Secret HUD) the Secrets
            // HUD is a section of the one "Secret" tab (Dungeons > Secrets > Secret), with its own header and switch.
            // The colour row shows only while the HUD is on.
            c.onClient(mc -> {
                Mod.call(cfg, "setSecretsHudEnabled", true);
                return null;
            });
            Screen s = DungeonB2Cases.openTab(c, "Secret");
            List<String> rows = DungeonB2Cases.labels(c, s);
            c.note("Secret tab rows: " + rows);
            c.check(rows.stream().anyMatch(l -> l.startsWith("Secrets HUD: ")), "the Secret tab has no 'Secrets HUD:' switch");
            c.check(rows.stream().anyMatch(l -> l.startsWith("Secrets Text Color")), "no 'Secrets Text Color' row in the Secret tab");
            c.onClient(mc -> {
                McCompat.setScreen(mc, null);
                return null;
            });
            if (!has) {
                return;
            }
            c.onClient(mc -> {
                Mod.staticCall("secrets.DungeonState", "setRoomSim", true);
                Mod.call(cfg, "setTextColor", 0xFFFFFFFF);
                return null;
            });
            c.ticks(5);
            List<int[]> before = hudColours(c);
            c.note("default: " + describe(before));
            c.check(!before.isEmpty(), "the Secrets HUD drew no text - nothing below can mean anything");
            c.check(before.stream().allMatch(r -> r[0] == 0xFFFFFFFF), "the default Secrets HUD text is not white: " + describe(before));

            c.onClient(mc -> {
                Mod.call(cfg, "setTextColor", mine);
                Mod.call(cfg, "save");
                return null;
            });
            List<int[]> after = hudColours(c);
            c.note("set to 22CC44: " + describe(after));
            c.check(!after.isEmpty() && after.stream().allMatch(r -> r[0] == mine), "the Secrets HUD text did not take the chosen color: " + describe(after));

            // reload from disk: the color is read back and drawn
            c.onClient(mc -> {
                Mod.call(cfg, "setTextColor", 0xFFFFFFFF);
                Mod.staticCall(DI_CFG, "load");
                return null;
            });
            int read = c.onClient(mc -> (Integer) Mod.call(Mod.cfg(DI_CFG), "getTextColor"));
            List<int[]> reloaded = hudColours(c);
            c.note("after a reload: setting " + Integer.toHexString(read) + ", drawn " + describe(reloaded));
            c.check(read == mine, "the color did not survive a reload: " + Integer.toHexString(read));
            c.check(!reloaded.isEmpty() && reloaded.stream().allMatch(r -> r[0] == mine), "the reloaded color is not drawn: " + describe(reloaded));
        } finally {
            c.onClient(mc -> {
                Mod.staticCall("secrets.DungeonState", "setRoomSim", false);
                McCompat.setScreen(mc, null);
                return null;
            });
            DungeonB2Cases.restoreConfig(c, saved, DI_CFG);
        }
    }

    private static String describe(List<int[]> runs) {
        List<String> out = new ArrayList<>();
        for (int[] r : runs) {
            out.add(Integer.toHexString(r[0]));
        }
        return out.toString();
    }

    /** The color of every text run the Secrets HUD element draws, rendered the way SimMapHudTests renders an element. */
    private static List<int[]> hudColours(UiCase c) {
        return c.onClient(mc -> {
            Object element = Mod.staticCall("hud.HudElementRegistry", "byId", "dungeon_info");
            GuiRenderState state = new GuiRenderState();
            GuiGraphicsExtractor g = new GuiGraphicsExtractor(mc, state, -1, -1);
            g.pose().pushMatrix();
            try {
                Method render = Mod.cls("hud.HudElement").getMethod("render", GuiGraphicsExtractor.class, int.class, int.class);
                render.invoke(element, g, 0, 0);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError("render threw: " + e.getCause(), e);
            } finally {
                g.pose().popMatrix();
            }
            List<int[]> out = new ArrayList<>();
            state.forEachText(t -> out.add(new int[]{textColour(t)}));
            return out;
        });
    }

    private static int textColour(GuiTextRenderState t) {
        try {
            java.lang.reflect.Field f = GuiTextRenderState.class.getDeclaredField("color");
            f.setAccessible(true);
            return f.getInt(t);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("GuiTextRenderState has no int field 'color'", e);
        }
    }
}
