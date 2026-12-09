package dev.testkit.gametest.ui;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.mod.Mod;

import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 1109-ui-soundfx / 1109-ui-soundfx-layout (mod soundfx-1109, killer560 2026-11-09: "add more options of what sounds you
 * can change in sound effects. also put the sound into the same line as the title of the original sound and the toggle").
 * <p>soundfx: every Sound Effects row (22) is left alone while OFF (no replacement counted, the effect's own count
 * unchanged) and replaced while ON on a real SoundManager.play of a vanilla sound it covers (the played id is the chosen
 * preset's, not the game's; the count rises by one, the last effect is the row's). Config is restored.
 * <p>soundfx-layout (12-08): no per-sound switch; each sound is a selector with its Volume slider right under it and a gap
 * before the next group. 1208-ui-soundfx-setall: Apply To All and the Set All Volume slider change every row and persist.
 */
final class SoundFx1109Cases {

    private SoundFx1109Cases() {
    }

    private static final String CFG = "clicksound.SoundEffectConfig";
    private static final String FX = "clicksound.SoundEffects";
    private static final String CLICKS = "clicksound.ClickSounds";

    /** One vanilla sound id each row covers (the effect's key to the id). */
    private static final Map<String, String> SAMPLE = new LinkedHashMap<>();

    static {
        SAMPLE.put("arrow_hit", "entity.arrow.hit_player");
        SAMPLE.put("attack_hit", "entity.player.attack.strong");
        SAMPLE.put("block_hit", "block.stone.hit");
        SAMPLE.put("mob_death", "entity.zombie.death");
        SAMPLE.put("block_break", "block.stone.break");
        SAMPLE.put("arrow_shoot", "entity.arrow.shoot");
        SAMPLE.put("xp_orb", "entity.experience_orb.pickup");
        SAMPLE.put("item_pickup", "entity.item.pickup");
        SAMPLE.put("level_up", "entity.player.levelup");
        SAMPLE.put("anvil", "block.anvil.use");
        SAMPLE.put("enchant_table", "block.enchantment_table.use");
        SAMPLE.put("chest", "block.chest.open");
        SAMPLE.put("door", "block.wooden_door.open");
        SAMPLE.put("explosion", "entity.generic.explode");
        SAMPLE.put("teleport", "entity.enderman.teleport");
        SAMPLE.put("note_block", "block.note_block.bass");
        SAMPLE.put("villager", "entity.villager.no");
        SAMPLE.put("wither", "entity.wither.shoot");
        SAMPLE.put("eat_drink", "entity.generic.eat");
        SAMPLE.put("splash_potion", "entity.splash_potion.break");
        SAMPLE.put("totem", "item.totem.use");
        SAMPLE.put("fishing", "entity.fishing_bobber.splash");
    }

    private static Object[] effects() {
        return Mod.cls("clicksound.SoundEffect").getEnumConstants();
    }

    private static String key(Object effect) {
        return (String) Mod.field(effect, "key");
    }

    private static void play(UiCase c, String id) {
        c.onClient(mc -> {
            mc.getSoundManager().play(SimpleSoundInstance.forUI(
                    SoundEvent.createVariableRangeEvent(Identifier.withDefaultNamespace(id)), 1.0f));
            return null;
        });
        c.ticks(2);
    }

    @SuppressWarnings("unchecked")
    static void effects(UiCase c) throws Exception {
        Object cfg = c.onClient(mc -> Mod.cfg(CFG));
        Object[] all = effects();
        List<Object> presets = (List<Object>) Mod.staticCall(CLICKS, "presets");
        String pid = (String) Mod.call(presets.get(0), "id");
        boolean was = (Boolean) Mod.call(cfg, "isEnabled");
        String[] choice = new String[all.length];
        for (int i = 0; i < all.length; i++) {
            choice[i] = (String) Mod.call(cfg, "getChoice", all[i]);
        }
        List<String> problems = new ArrayList<>();
        int acted = 0;
        try {
            c.check(all.length >= 20, "only " + all.length + " Sound Effects rows");
            c.check(all.length == SAMPLE.size(), all.length + " effects but " + SAMPLE.size() + " samples: add the new one");
            Mod.call(cfg, "setEnabled", true);
            for (Object e : all) {
                String k = key(e);
                String id = SAMPLE.get(k);
                if (id == null) {
                    problems.add(k + ": no sample sound");
                    continue;
                }
                Mod.call(cfg, "setChoice", e, "default");
                int total0 = (Integer) Mod.staticCall(FX, "replaced");
                int own0 = (Integer) Mod.staticCall(FX, "replaced", k);
                play(c, id); // OFF: untouched
                if ((Integer) Mod.staticCall(FX, "replaced", k) != own0 || (Integer) Mod.staticCall(FX, "replaced") != total0) {
                    problems.add(k + ": replaced while OFF (" + id + ")");
                }
                Mod.call(cfg, "setChoice", e, pid);
                play(c, id); // ON: replaced by the chosen preset
                int own1 = (Integer) Mod.staticCall(FX, "replaced", k);
                String last = (String) Mod.staticCall(FX, "lastPlayedId");
                if (own1 != own0 + 1) {
                    problems.add(k + ": ON did not replace " + id + " (count " + own0 + " -> " + own1 + ")");
                } else if (!k.equals(Mod.staticCall(FX, "lastEffect")) || !last.contains(pid) || last.endsWith(id)) {
                    problems.add(k + ": played " + last + " for " + id + ", not preset " + pid);
                } else {
                    acted++;
                }
                Mod.call(cfg, "setChoice", e, "default");
                c.ticks(2);
            }
        } finally {
            Mod.call(cfg, "setEnabled", was);
            for (int i = 0; i < all.length; i++) {
                Mod.call(cfg, "setChoice", all[i], choice[i]);
            }
        }
        c.note("replaced " + acted + "/" + all.length + " rows with preset " + pid);
        c.check(problems.isEmpty(), String.join("; ", problems));
        c.check(acted == all.length, "only " + acted + " of " + all.length + " rows acted");
    }

    @SuppressWarnings("unchecked")
    static void layout(UiCase c) throws Exception {
        List<String> problems = new ArrayList<>();
        int[] rows = {0};
        Object cfg = c.onClient(mc -> Mod.cfg(CFG));
        boolean was = (Boolean) Mod.call(cfg, "isEnabled");
        Mod.call(cfg, "setEnabled", true);
        try {
            c.onClient(mc -> {
                Screen s;
                try {
                    s = MenuACases.open(mc);
                } catch (Exception e) {
                    throw new AssertionError(e);
                }
                Mod.call(s, "openFeature", MenuACases.leaf("SoundEffectsTab"));
                return null;
            });
            c.ticks(5);
            c.onClient(mc -> {
                List<AbstractWidget> pane = MenuACases.paneRows(McCompat.screen(mc));
                c.note("drawer pane: " + pane.size() + " widgets");
                int longest = 0;
                for (Object p : (List<Object>) Mod.staticCall(CLICKS, "presets")) {
                    longest = Math.max(longest, mc.font.width((String) Mod.call(p, "label")));
                }
                for (AbstractWidget w : pane) {
                    String m = w.getMessage().getString();
                    for (Object e : effects()) {
                        if (m.startsWith((String) Mod.field(e, "label") + ": ") && (Boolean) Mod.call(w, "isSwitch")) {
                            problems.add(m + ": a per-sound switch is still there");
                        }
                    }
                }
                int prevBottom = Integer.MIN_VALUE;
                for (Object e : effects()) {
                    String label = (String) Mod.field(e, "label");
                    AbstractWidget sel = null;
                    AbstractWidget vol = null;
                    for (AbstractWidget w : pane) {
                        String m = w.getMessage().getString();
                        if (m.startsWith(label + ": ") && w.getClass().getSimpleName().equals("SettingsButtonWidget")
                                && (Boolean) Mod.call(w, "isCycling")) {
                            sel = w;
                        } else if (m.startsWith(label + " Volume: ")) {
                            vol = w;
                        }
                    }
                    if (sel == null || vol == null) {
                        problems.add(label + ": missing selector or volume slider");
                        continue;
                    }
                    rows[0]++;
                    int under = vol.getY() - (sel.getY() + sel.getHeight());
                    if (under < 0 || under > 4 || vol.getX() != sel.getX()) {
                        problems.add(label + ": volume slider is not right under its selector (gap " + under + ")");
                    }
                    if (prevBottom != Integer.MIN_VALUE && sel.getY() - prevBottom < 8) {
                        problems.add(label + ": only " + (sel.getY() - prevBottom) + " px below the group above");
                    }
                    prevBottom = vol.getY() + vol.getHeight();
                    if (longest + 28 + font(mc, label) > sel.getWidth()) {
                        problems.add(label + ": selector too narrow for the longest sound name");
                    }
                }
                McCompat.setScreen(mc, null);
                return null;
            });
        } finally {
            Mod.call(cfg, "setEnabled", was);
        }
        c.note(rows[0] + " groups: selector with its volume slider under it, gaps between groups");
        c.check(rows[0] == effects().length, "only " + rows[0] + " groups found: " + String.join("; ", problems));
        c.check(problems.isEmpty(), String.join("; ", problems));
    }

    private static int font(net.minecraft.client.Minecraft mc, String label) {
        return mc.font.width(label + ": ");
    }

    /** Set All: the Apply button and the Set All Volume slider change every row, saved to disk and back after a reload. */
    @SuppressWarnings("unchecked")
    static void setAll(UiCase c) throws Exception {
        Object cfg = c.onClient(mc -> Mod.cfg(CFG));
        Object[] all = effects();
        boolean was = (Boolean) Mod.call(cfg, "isEnabled");
        String[] choice = new String[all.length];
        Object[] vol = new Object[all.length];
        for (int i = 0; i < all.length; i++) {
            choice[i] = (String) Mod.call(cfg, "getChoice", all[i]);
            vol[i] = Mod.call(cfg, "getVolume", all[i]);
        }
        List<String> problems = new ArrayList<>();
        try {
            Mod.call(cfg, "setEnabled", true);
            for (Object e : all) {
                Mod.call(cfg, "setChoice", e, "default");
                Mod.call(cfg, "setVolume", e, 1.0f);
            }
            c.onClient(mc -> {
                Screen s;
                try {
                    s = MenuACases.open(mc);
                } catch (Exception e) {
                    throw new AssertionError(e);
                }
                Mod.call(s, "openFeature", MenuACases.leaf("SoundEffectsTab"));
                return null;
            });
            c.ticks(5);
            c.onClient(mc -> {
                AbstractWidget sel = null;
                for (AbstractWidget w : MenuACases.paneRows(McCompat.screen(mc))) {
                    if (w.getMessage().getString().startsWith("Set All Sounds:")) {
                        sel = w;
                    }
                }
                if (sel == null) {
                    throw new AssertionError("no Set All Sounds selector");
                }
                int[] cb = (int[]) Mod.call(sel, "controlBounds");
                sel.mouseClicked(new net.minecraft.client.input.MouseButtonEvent(cb[0] + cb[2] * 0.75,
                        cb[1] + cb[3] / 2.0, new net.minecraft.client.input.MouseButtonInfo(
                        dev.testkit.compat.McKeys.mouse(0), 0)), false);
                return null;
            });
            c.ticks(2);
            c.onClient(mc -> {
                AbstractWidget apply = null;
                for (AbstractWidget w : MenuACases.paneRows(McCompat.screen(mc))) {
                    if (w.getMessage().getString().equals("Apply To All")) {
                        apply = w;
                    }
                }
                if (apply == null) {
                    throw new AssertionError("no Apply To All button");
                }
                apply.mouseClicked(new net.minecraft.client.input.MouseButtonEvent(apply.getX() + 2,
                        apply.getY() + apply.getHeight() / 2.0, new net.minecraft.client.input.MouseButtonInfo(
                        dev.testkit.compat.McKeys.mouse(0), 0)), false);
                return null;
            });
            c.ticks(5);
            c.onClient(mc -> {
                AbstractWidget slider = null;
                for (AbstractWidget w : MenuACases.paneRows(McCompat.screen(mc))) {
                    if (w.getMessage().getString().startsWith("Set All Volume:")) {
                        slider = w;
                    }
                }
                if (slider == null) {
                    throw new AssertionError("no Set All Volume slider");
                }
                int[] t = (int[]) Mod.call(slider, "trackRange");
                var ev = new net.minecraft.client.input.MouseButtonEvent(t[0] + 0.25 * (t[1] - t[0]),
                        slider.getY() + slider.getHeight() / 2.0, new net.minecraft.client.input.MouseButtonInfo(
                        dev.testkit.compat.McKeys.mouse(0), 0));
                slider.mouseClicked(ev, false);
                slider.mouseReleased(ev);
                return null;
            });
            c.ticks(5);
            Mod.staticCall(CFG, "load");
            Object fresh = c.onClient(mc -> Mod.cfg(CFG));
            String first = (String) Mod.call(fresh, "getChoice", all[0]);
            if ("default".equals(first)) {
                problems.add("Apply To All left the first sound on Default");
            }
            for (Object e : all) {
                if (!first.equals(Mod.call(fresh, "getChoice", e))) {
                    problems.add(key(e) + ": choice " + Mod.call(fresh, "getChoice", e) + " not " + first);
                }
                float v = (Float) Mod.call(fresh, "getVolume", e);
                if (v < 0.4f || v > 0.6f) {
                    problems.add(key(e) + ": volume " + v + " not about 50%");
                }
            }
            c.onClient(mc -> {
                McCompat.setScreen(mc, null);
                return null;
            });
        } finally {
            Mod.staticCall(CFG, "load");
            Object cur = Mod.cfg(CFG);
            Mod.call(cur, "setEnabled", was);
            for (int i = 0; i < all.length; i++) {
                Mod.call(cur, "setChoice", all[i], choice[i]);
                Mod.call(cur, "setVolume", all[i], vol[i]);
            }
            Mod.call(cur, "save");
        }
        c.check(problems.isEmpty(), String.join("; ", problems));
    }
}
