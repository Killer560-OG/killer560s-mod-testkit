package dev.testkit.gametest.ui;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.Report;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.Hud;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.renderer.state.gui.BlitRenderState;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import net.minecraft.data.AtlasIds;
import net.minecraft.resources.Identifier;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.GameType;

import java.lang.reflect.Field;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * 1223-ui-always-hides (mod always-hide-switch-1223): Health and Mana Bars' six "Always:" switches work by themselves; they
 * did nothing while Object Hider was off.
 * <p>The game's own HUD pass runs into a throwaway render state for a survival player with armor, absorption and
 * regeneration, on foot and on a pig, with Object Hider off and on. All six off draws every part; each switch takes its own
 * part away and nothing else; all six leave none, and the predefined bars' floor ({@code StatLayout.vanillaTop}) drops with
 * them, the same with Object Hider off as on.
 * <p>In the real drawer with every switch of the card off, turning one on removes the "OFF: these settings do nothing" banner
 * and the dimming at once, and turning it off brings them back.
 */
final class AlwaysHides1223Cases {

    private AlwaysHides1223Cases() {
    }

    private static final String OH = "objecthider.ObjectHiderConfig";

    /** A switch: its key in the config's getters and setters, its row in the drawer, and the parts it takes away. */
    private record Hide(String key, String row, List<String> parts) {
    }

    private static final List<Hide> HIDES = List.of(
            new Hide("HealthBar", "Health", List.of("hearts", "absorption", "bounce")),
            new Hide("AbsorptionHearts", "Absorption", List.of("absorption")),
            new Hide("MountHealthBar", "Mount Health", List.of("mount")),
            new Hide("RegenBounce", "Regeneration Bounce", List.of("bounce")),
            new Hide("ArmorBar", "Armor", List.of("armor")),
            new Hide("HungerBar", "Hunger", List.of("hunger")));

    /** What one HUD pass drew, and the top of the vanilla rows as the predefined layout reads it. */
    private record Pass(Set<String> parts, int top) {
    }

    static void run(UiCase c) throws Exception {
        Path root = c.onClient(mc -> (Path) Mod.staticCall("util.ModPaths", "root"));
        Map<Path, byte[]> files = MasterSweepCases.snapshotTree(root);
        try {
            c.onClient(mc -> {
                McCompat.setScreen(mc, null);
                Mod.call(Mod.cfg("playerstats.PlayerStatsConfig"), "setEnabled", false);
                return null;
            });
            c.ticks(2);
            for (String line : c.onClient(AlwaysHides1223Cases::draws)) {
                if (line.startsWith("BAD ")) {
                    c.problem(line.substring(4));
                } else {
                    c.note(line);
                }
            }
            drawer(c);
        } finally {
            MasterSweepCases.restoreTree(root, files);
            c.onClient(mc -> {
                Mod.staticCall("profiles.ProfileManager", "reloadAllConfigs");
                McCompat.setScreen(mc, null);
                return null;
            });
        }
    }

    // ---- what the game draws ----------------------------------------------------------------------------------------

    /** Every switch alone, none and all six, on foot and riding, Object Hider off then on; "BAD " in front of a miss. */
    private static List<String> draws(Minecraft mc) {
        List<String> out = new ArrayList<>();
        Map<String, Integer> tops = new LinkedHashMap<>();
        for (boolean objectHider : new boolean[]{false, true}) {
            Mod.call(Mod.cfg(OH), "setObjectHiderEnabled", objectHider);
            for (int only = -1; only <= HIDES.size(); only++) { // -1 none, size() all six
                Set<String> gone = new TreeSet<>();
                for (int i = 0; i < HIDES.size(); i++) {
                    boolean on = i == only || only == HIDES.size();
                    Mod.call(Mod.cfg(OH), "setHide" + HIDES.get(i).key(), on);
                    if (on) {
                        gone.addAll(HIDES.get(i).parts());
                    }
                }
                String which = only < 0 ? "none" : only == HIDES.size() ? "all six" : HIDES.get(only).row();
                for (boolean riding : new boolean[]{false, true}) {
                    Set<String> want = new TreeSet<>(List.of("hearts", "absorption", "bounce", "armor",
                            riding ? "mount" : "hunger"));
                    want.removeAll(gone);
                    Pass got = pass(mc, riding);
                    String where = "Object Hider " + (objectHider ? "on" : "off") + ", " + (riding ? "riding, " : "on foot, ")
                            + which + " on: ";
                    out.add((got.parts().equals(want) ? "" : "BAD ") + where + "drew " + got.parts() + ", wanted " + want);
                    Integer other = tops.putIfAbsent(which + riding, got.top());
                    if (other != null && other != got.top()) {
                        out.add("BAD " + where + "the vanilla rows end at " + got.top() + ", but at " + other
                                + " with Object Hider off");
                    }
                }
            }
        }
        int none = tops.get("nonefalse");
        int all = tops.get("all sixfalse");
        out.add((all > none ? "" : "BAD ") + "the predefined bars start under y " + none + " with every row drawn and " + all
                + " with all six hidden");
        return out;
    }

    /** One pass of the game's HUD for a survival player with armor, absorption and regeneration; the player is put back
     *  before the client thread goes on, so nothing ticks or reaches the server. */
    private static Pass pass(Minecraft mc, boolean riding) {
        var player = mc.player;
        var mode = mc.gameMode.getPlayerMode();
        var previous = mc.gameMode.getPreviousPlayerMode();
        boolean flying = player.getAbilities().flying;
        var armor = player.getAttribute(Attributes.ARMOR);
        var maxAbsorption = player.getAttribute(Attributes.MAX_ABSORPTION);
        double armorWas = armor.getBaseValue();
        double maxAbsorptionWas = maxAbsorption.getBaseValue();
        float absorptionWas = player.getAbsorptionAmount();
        GuiRenderState state = new GuiRenderState();
        try {
            Field ticks = Hud.class.getDeclaredField("tickCount");
            ticks.setAccessible(true);
            int ticksWas = ticks.getInt(mc.gui.hud);
            try {
                mc.gameMode.setLocalMode(GameType.SURVIVAL);
                armor.setBaseValue(10);
                maxAbsorption.setBaseValue(4);
                player.setAbsorptionAmount(4f);
                player.forceAddEffect(new MobEffectInstance(MobEffects.REGENERATION, 200), null);
                ticks.setInt(mc.gui.hud, 3); // regeneration lifts the heart this counter points at
                if (riding) {
                    player.startRiding(EntityTypes.PIG.create(mc.level, EntitySpawnReason.COMMAND), true, false);
                }
                mc.gui.hud.extractRenderState(new GuiGraphicsExtractor(mc, state, -1, -1), mc.getDeltaTracker());
                int top = (Integer) Mod.staticCall("playerstats.StatLayout", "vanillaTop", mc,
                        mc.getWindow().getGuiScaledWidth(), mc.getWindow().getGuiScaledHeight());
                return new Pass(parts(mc, state), top);
            } finally {
                if (riding) {
                    player.stopRiding();
                }
                ticks.setInt(mc.gui.hud, ticksWas);
                player.removeEffectNoUpdate(MobEffects.REGENERATION);
                player.setAbsorptionAmount(absorptionWas);
                maxAbsorption.setBaseValue(maxAbsorptionWas);
                armor.setBaseValue(armorWas);
                mc.gameMode.setLocalMode(mode, previous);
                player.getAbilities().flying = flying;
            }
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    /** The parts whose sprites are in {@code state}, found by their place in the GUI atlas. */
    private static Set<String> parts(Minecraft mc, GuiRenderState state) {
        Map<String, String> sprites = new LinkedHashMap<>();
        for (String s : new String[]{"heart/container=hearts", "heart/container_blinking=hearts",
                "heart/absorbing_full=absorption", "heart/absorbing_full_blinking=absorption",
                "heart/vehicle_container=mount", "armor_full=armor", "food_empty=hunger", "food_empty_hunger=hunger"}) {
            var sprite = mc.getAtlasManager().getAtlasOrThrow(AtlasIds.GUI)
                    .getSprite(Identifier.withDefaultNamespace("hud/" + s.substring(0, s.indexOf('='))));
            sprites.put(sprite.getU0() + " " + sprite.getV0(), s.substring(s.indexOf('=') + 1));
        }
        Set<String> out = new TreeSet<>();
        Set<Integer> heartRows = new TreeSet<>();
        state.forEachElement(el -> {
            if (el instanceof BlitRenderState blit) {
                String part = sprites.get(blit.u0() + " " + blit.v0());
                if (part != null) {
                    out.add(part);
                    if (part.equals("hearts")) {
                        heartRows.add(blit.y0());
                    }
                }
            }
        }, GuiRenderState.TraverseRange.ALL);
        for (int y : heartRows) {
            if (heartRows.contains(y + 2)) {
                out.add("bounce");
            }
        }
        return out;
    }

    // ---- the drawer -------------------------------------------------------------------------------------------------

    private static void drawer(UiCase c) throws Exception {
        c.onClient(mc -> {
            Mod.call(Mod.cfg(OH), "setObjectHiderEnabled", false);
            for (Hide h : HIDES) {
                Mod.call(Mod.cfg(OH), "setHide" + h.key(), false);
            }
            Mod.call(Mod.cfg("playerstats.PlayerStatsConfig"), "setMenuAdvancedOpen", true);
            return null;
        });
        String[] off = OffBannerCases.openOff(c, "HealthAndManaBarsTab");
        expect(c, "false".equals(off[0]) && "1".equals(off[1]) && !"0".equals(off[3]),
                "every switch of the card off: the drawer shows no banner or dims nothing: " + String.join(", ", off));
        for (Hide h : HIDES) {
            String[] on = press(c, h);
            c.note(h.row() + " on in the drawer: " + String.join(", ", on));
            expect(c, "0".equals(on[1]) && "0".equals(on[2]) && "0".equals(on[3]), h.row()
                    + " on and the rest of the card off: banner/Turn on/dimmed rows " + on[1] + "/" + on[2] + "/" + on[3]);
            boolean works = c.onClient(mc -> (Boolean) Mod.call(Mod.cfg(OH), "isHide" + h.key()));
            expect(c, works, h.row() + " is switched on in the drawer but does not act with Object Hider off");
            if (h.key().equals("HungerBar")) {
                Report.screenshot(c.name(), c.ctx().takeScreenshot(Report.fileName(c.name() + "-hunger-on")));
            }
            String[] back = press(c, h);
            expect(c, "1".equals(back[1]) && !"0".equals(back[3]), h.row() + " off again: banner/dimmed rows " + back[1] + "/"
                    + back[3]);
        }
    }

    /** A miss is recorded and the case goes on, so one run names them all. */
    private static void expect(UiCase c, boolean ok, String miss) {
        if (!ok) {
            c.problem(miss);
        }
    }

    /** Presses a hide's row in the open drawer; the drawer's state after it ({@link OffBannerCases#state}). */
    private static String[] press(UiCase c, Hide h) {
        c.onClient(mc -> {
            for (AbstractWidget w : MenuACases.paneRows(McCompat.screen(mc))) {
                String label = ModScreenDriver.label(w);
                int colon = label.indexOf(':');
                if (colon > 0 && label.substring(0, colon).trim().equals(h.row())) {
                    Mod.call(w, "press");
                    return null;
                }
            }
            throw new AssertionError("no \"" + h.row() + "\" row in the Health and Mana Bars drawer");
        });
        c.ticks(2);
        return c.onClient(mc -> OffBannerCases.state(McCompat.screen(mc), null));
    }
}
