package dev.testkit.gametest.menu;

import com.google.gson.JsonObject;

import dev.testkit.compat.McCompat;
import dev.testkit.compat.McKeys;
import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.PacketTrace;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.multiplayer.chat.GuiMessage;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.phys.EntityHitResult;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Auto Melody's Harp's Perfect All Songs and Repeat Song (cheat build only; harp-repeat-1222) against {@code HxPersonalHarp}:
 * he uses the harp and picks a song with a real key and a real click, every use and pick after that is the mod's. A song is
 * five notes, about 2.5 s. Each case checks the songs played to the end, the uses of the harp and that nothing is said in chat.
 * <ul>
 *   <li>1222-harprepeat-perfect: a song at 100% is left out, the one at 94%, the never tried one (missed once, so played again)
 *       and the one it unlocks are played, then the list shows them all at 100% and it stops; his look never moves, one
 *       container click a tick. -perfect-nolore: a list without best scores: each is played until it was 100% once.</li>
 *   <li>1222-harprepeat-runs: Stop At 3 is three runs (the pause menu of a game out of focus is no hindrance); with Count Only
 *       100% Runs a missed run is played again uncounted.</li>
 *   <li>1222-harprepeat-total: Total Completions counts on from the lore's number (also "1,234", also the perfect ones), and
 *       from this session's runs when the lore shows none.</li>
 *   <li>1222-harprepeat-public: a harp that opens the song at once: repeated as well; Perfect All Songs repeats the missed one.</li>
 *   <li>1222-harprepeat-stops: Escape, his click in the harp, the switch, another menu: no use after it. His crosshair off the
 *       harp for 10 s and a harp that never opens (three uses): one line in chat.</li>
 *   <li>1222-harprestart-miss (Restart on Miss alone, harp-restart-on-miss-1222): the song is left at the mark of its missed
 *       note, within a step, and played again, six times in a row, until it is at 100%; also at a public harp and when the
 *       last note is the missed one. -late: a mark Hypixel takes back (the late click counted) restarts nothing.
 *       -repeat: a song that was left is no run of Repeat Song, and Perfect All Songs goes on with the same song. -stops:
 *       Escape, his click in the harp, the switch, a harp that does not open again.</li>
 *   <li>1222-harprepeat-tab: the rows, and the typed number: commas, nonsense, out of range, saved and reloaded.</li>
 *   <li>1222-same-harprepeat: his use key, attack, hotbar swap, inventory click and a teleport accept around the mod's use of the
 *       harp, his container click, real click and close in the tick of its song click; run on default and experimental GrimAC.
 *       1222-same-harprestart: his container click, inventory click and use key in the tick it leaves a missed song, and his
 *       container click, real click and close in that of the song click.</li>
 * </ul>
 */
final class HarpRepeatCases {

    private static final String F = "islands.HarpRepeat";
    private static final String AUTO = "islands.AutoHarpFeature";
    private static final String LIST = "Melody ♫";
    private static final String HYMN = "Hymn to the Joy";
    private static final String FRERE = "Frère Jacques";
    private static final String GRACE = "Amazing Grace";
    private static final String LULLABY = "Brahms' Lullaby";
    private static final String SONGS = "[[\"" + HYMN + "\",100,1234,3],[\"" + FRERE + "\",94,5,0],[\"" + GRACE + "\",-1,0,0],[\"" + LULLABY + "\",-2,0,0]]";

    private HarpRepeatCases() {
    }

    static void register(Session s) {
        MenuSuite.test(s, "1222-harprepeat-perfect", c -> perfect(c, true));
        MenuSuite.test(s, "1222-harprepeat-perfect-nolore", c -> perfect(c, false));
        MenuSuite.test(s, "1222-harprepeat-runs", HarpRepeatCases::runs);
        MenuSuite.test(s, "1222-harprepeat-total", HarpRepeatCases::total);
        MenuSuite.test(s, "1222-harprepeat-public", HarpRepeatCases::publicHarp);
        MenuSuite.test(s, "1222-harprepeat-stops", HarpRepeatCases::stops);
        MenuSuite.test(s, "1222-harprestart-miss", HarpRepeatCases::restart);
        MenuSuite.test(s, "1222-harprestart-late", HarpRepeatCases::restartLate);
        MenuSuite.test(s, "1222-harprestart-repeat", HarpRepeatCases::restartRepeat);
        MenuSuite.test(s, "1222-harprestart-stops", HarpRepeatCases::restartStops);
        MenuSuite.test(s, "1222-harprepeat-tab", HarpRepeatCases::tab);
        MenuSuite.test(s, "1222-same-harprepeat", HarpRepeatCases::sameTick);
        MenuSuite.test(s, "1222-same-harprestart", HarpRepeatCases::sameTickRestart);
    }

    private static boolean legit(Session c) {
        if (!MenuKit.cheat()) {
            c.skipLegit("legit jar: Auto Melody's Harp does not exist");
        }
        return !MenuKit.cheat();
    }

    /** The mod's own step; "none" on a jar without the feature. */
    private static String step(Minecraft mc) {
        return Mod.has(F) ? String.valueOf(Mod.field(F, "step")) : "none";
    }

    private static boolean running(Minecraft mc) {
        return !List.of("OFF", "READY", "none").contains(step(mc));
    }

    /** The mod acts at the start of the next tick, in step {@code step}. */
    private static boolean due(String step) {
        return step.equals(step(Minecraft.getInstance())) && (Integer) Mod.field(F, "wait") <= 1;
    }

    /** Him on a block in the sky with the harp two blocks ahead of him; harp and switches are put back on close. */
    private static final class Scene implements AutoCloseable {
        final Session c;
        final Object cfg;
        private final AutoCloseable sky;
        private final double[] at;
        private int uses0;
        private int scores0;
        private int cancels0;
        private int picks0;

        Scene(Session c) throws Exception {
            this.c = c;
            MenuKit.reset(c);
            cfg = c.onClient(mc -> Mod.field(AUTO, "CFG"));
            sky = MenuKit.stillSky(c);
            at = c.onClient(mc -> new double[]{mc.player.getX(), mc.player.getZ()});
        }

        void set(String key, Object v) {
            c.ctx().runOnClient(mc -> Mod.call(cfg, "set", key, v));
        }

        private void defaults() {
            for (String k : List.of("enabled", "perfectAll", "repeat", "perfectOnly", "restartOnMiss")) {
                set(k, false);
            }
            set("count", 0);
            set("stopAt", 0);
        }

        /** A new harp ({@code more}: further fields of menu.pharp) with these settings on, his crosshair on it. */
        void harp(String more, Object... settings) {
            defaults();
            c.ctx().waitTicks(2); // the last scene's repeat ends
            MenuKit.reset(c);
            if (Mod.has(F)) { // and what it remembers of the songs played before
                c.ctx().runOnClient(mc -> {
                    Mod.setField(F, "song", "");
                    ((java.util.Set<?>) Mod.field(F, "PERFECTED")).clear();
                });
            }
            for (int i = 0; i < settings.length; i += 2) {
                set((String) settings[i], settings[i + 1]);
            }
            set("enabled", true);
            c.hx().call("dungeon.tp", "x", at[0], "y", 300.0, "z", at[1], "yaw", 0f, "pitch", 5f);
            c.hx().call("menu.pharp.clear");
            c.waitUntil("the last harp gone", mc -> !onHarp(mc), 100);
            c.hx().call("menu.pharp", MenuKit.obj("{\"songs\":" + SONGS + ",\"steps\":[[0],[3],[1],[5],[2]]" + more + "}"));
            c.waitUntil("his crosshair on the harp", Scene::onHarp, 100);
            c.ctx().runOnClient(mc -> McCompat.chat(mc).clearMessages(false));
            uses0 = c.events("pharp.use").size();
            scores0 = c.events("pharp.score").size();
            cancels0 = c.events("pharp.cancel").size();
            picks0 = c.events("pharp.pick").size();
        }

        private static boolean onHarp(Minecraft mc) {
            return mc.hitResult instanceof EntityHitResult h && h.getEntity() instanceof ArmorStand;
        }

        void use() {
            c.ctx().runOnClient(mc -> KeyMapping.click(mc.options.keyUse.getDefaultKey()));
        }

        /** His use of the harp, his click on the song in {@code slot}, and the song's window. */
        void play(int slot) {
            use();
            MenuKit.awaitScreen(c, LIST, 100);
            c.waitUntil("the songs in the list", mc -> McCompat.screen(mc) instanceof AbstractContainerScreen<?> s
                    && !s.getMenu().slots.get(slot).getItem().isEmpty(), 100);
            HarpHelperCases.cursorTo(c, slot);
            c.ctx().getInput().pressMouse(McKeys.mouse(0));
            c.waitUntil("the song's window", mc -> String.valueOf(MenuKit.screenTitle(mc)).startsWith("Harp - "), 100);
        }

        int uses() {
            return c.events("pharp.use").size() - uses0;
        }

        int cancels() {
            return c.events("pharp.cancel").size() - cancels0;
        }

        /** The songs left before their end. */
        List<JsonObject> left() {
            List<JsonObject> e = c.events("pharp.cancel");
            return e.subList(cancels0, e.size());
        }

        List<JsonObject> scores() {
            List<JsonObject> e = c.events("pharp.score");
            return e.subList(scores0, e.size());
        }

        List<JsonObject> picks() {
            List<JsonObject> e = c.events("pharp.pick");
            return e.subList(picks0, e.size());
        }

        /** The songs played to the end, in order. */
        List<String> played() {
            List<String> out = new ArrayList<>();
            scores().forEach(e -> out.add(e.get("song").getAsString()));
            return out;
        }

        /** The mod's lines in the chat window since {@link #harp}. */
        @SuppressWarnings("unchecked")
        List<String> said() {
            return c.onClient(mc -> {
                List<String> out = new ArrayList<>();
                for (GuiMessage g : (List<GuiMessage>) Mod.field(McCompat.chat(mc), "allMessages")) {
                    if (g.content().getString().contains("Auto Harp")) {
                        out.add(g.content().getString());
                    }
                }
                return out;
            });
        }

        /** At least one song is over and the mod does nothing more by itself. */
        void awaitEnd(int ticks) {
            c.waitUntil("the end of the repeat", mc -> !scores().isEmpty() && !running(mc), ticks);
        }

        /** What was played, that the harp was used that often and not once more, and nothing said. */
        void expect(String what, List<String> songs, int uses) {
            c.ctx().waitTicks(60);
            c.note(what + ": " + scores() + ", uses " + uses() + ", step " + c.onClient(HarpRepeatCases::step) + ", said " + said());
            c.check(played().equals(songs), what + ": played " + played() + ", not " + songs);
            c.check(uses() == uses, what + ": the harp was used " + uses() + " times, not " + uses);
            c.check(said().isEmpty(), what + ": it wrote in chat: " + said());
        }

        /** The song ends (or was left) and the harp is not used again. */
        void stopped(String what, int scores, int cancels) {
            c.waitUntil(what + ": the song's end", mc -> scores().size() + cancels() > 0, 300);
            c.ctx().waitTicks(60);
            c.note(what + ": scores " + scores().size() + ", cancels " + cancels() + ", uses " + uses() + ", said " + said());
            c.check(scores().size() == scores && cancels() == cancels, what + ": scores " + scores().size() + ", cancels " + cancels());
            c.check(uses() == 1, what + ": the harp was used " + (uses() - 1) + " more time(s) after it");
            c.check(!c.onClient(HarpRepeatCases::running), what + ": still in step " + c.onClient(HarpRepeatCases::step));
            c.check(said().isEmpty(), what + ": it wrote in chat: " + said());
        }

        @Override
        public void close() throws Exception {
            defaults();
            c.ctx().runOnClient(mc -> PacketTrace.stop());
            c.hx().call("menu.pharp.clear");
            MenuKit.reset(c);
            sky.close();
        }
    }

    private static void perfect(Session c, boolean lore) throws Exception {
        if (legit(c)) {
            return;
        }
        try (Scene s = new Scene(c)) {
            s.harp(",\"miss\":[2],\"lore\":" + lore, "perfectAll", true);
            float[] look = c.onClient(mc -> new float[]{mc.player.getYRot(), mc.player.getXRot()});
            c.ctx().runOnClient(mc -> PacketTrace.start());
            s.use();
            s.awaitEnd(2000);
            int perTick = c.onClient(mc -> PacketTrace.maxPerTick("container_click"));
            float[] after = c.onClient(mc -> new float[]{mc.player.getYRot(), mc.player.getXRot()});
            List<String> want = lore ? List.of(FRERE, GRACE, GRACE, LULLABY) : List.of(HYMN, FRERE, FRERE, GRACE, LULLABY);
            c.note("picks " + s.picks() + ", most container clicks in a tick " + perTick);
            s.expect("Perfect All Songs", want, want.size() + 1); // the last use shows the list with every song at 100%
            c.check(LIST.equals(c.onClient(MenuKit::screenTitle)), "the list is not open at the end");
            JsonObject state = c.hx().call("menu.pharp.state").getAsJsonObject();
            for (var e : state.entrySet()) {
                c.check(e.getValue().getAsJsonArray().get(0).getAsInt() == 100, "not every song is at 100%: " + state);
            }
            for (JsonObject p : s.picks()) {
                c.check(p.get("button").getAsInt() == 0 && "PICKUP".equals(p.get("input").getAsString()), "not a left click: " + p);
            }
            c.check(perTick == 1, perTick + " container clicks in one client tick");
            c.check(look[0] == after[0] && look[1] == after[1], "his look moved");
        }
    }

    private static void runs(Session c) throws Exception {
        if (legit(c)) {
            return;
        }
        Object options = c.onClient(mc -> mc.options);
        Object was = c.onClient(mc -> Mod.field(options, "pauseOnLostFocus"));
        try (Scene s = new Scene(c)) {
            c.ctx().runOnClient(mc -> Mod.setField(options, "pauseOnLostFocus", true));
            s.harp("", "repeat", true, "stopAt", 3);
            s.play(11);
            focus(c, false);
            int paused = 0;
            for (int t = 0; t < 2000 && (s.scores().isEmpty() || c.onClient(HarpRepeatCases::running)); t++) {
                paused += c.onClient(mc -> McCompat.screen(mc) instanceof PauseScreen) ? 1 : 0;
                c.ctx().waitTicks(1);
            }
            focus(c, true);
            c.note("ticks in the pause menu of the game out of focus: " + paused);
            c.check(paused > 0, "the pause menu never opened over the harp");
            s.expect("Stop At 3, the game out of focus", List.of(FRERE, FRERE, FRERE), 3);
            s.harp(",\"miss\":[1]", "repeat", true, "stopAt", 2, "perfectOnly", true);
            s.play(11);
            s.awaitEnd(2000);
            s.expect("Count Only 100% Runs, Stop At 2, the first run missed", List.of(FRERE, FRERE, FRERE), 3);
        } finally {
            focus(c, true);
            c.ctx().runOnClient(mc -> Mod.setField(options, "pauseOnLostFocus", was));
        }
    }

    /** He is in another program, where the game opens its pause menu once no window is open, or back. */
    private static void focus(Session c, boolean on) {
        c.ctx().runOnClient(mc -> Mod.setField(mc.getWindow(), "focused", on));
    }

    private static void total(Session c) throws Exception {
        if (legit(c)) {
            return;
        }
        try (Scene s = new Scene(c)) {
            s.harp("", "repeat", true, "count", 1, "stopAt", 7);
            s.play(11);
            s.awaitEnd(1000);
            s.expect("5 completions by the list, Stop At 7", List.of(FRERE, FRERE), 2);
            s.harp("", "repeat", true, "count", 1, "stopAt", 1236);
            s.play(10);
            s.awaitEnd(1000);
            s.expect("1,234 completions by the list, Stop At 1236", List.of(HYMN, HYMN), 2);
            s.harp(",\"miss\":[1]", "repeat", true, "count", 1, "stopAt", 4, "perfectOnly", true);
            s.play(10);
            s.awaitEnd(1000);
            s.expect("3 perfect completions by the list, Stop At 4, the first run missed", List.of(HYMN, HYMN), 2);
            s.harp(",\"lore\":false", "repeat", true, "count", 1, "stopAt", 2);
            s.play(11);
            s.awaitEnd(1000);
            s.expect("no completions in the list, Stop At 2", List.of(FRERE, FRERE), 2);
        }
    }

    private static void publicHarp(Session c) throws Exception {
        if (legit(c)) {
            return;
        }
        try (Scene s = new Scene(c)) {
            s.harp(",\"open\":true", "repeat", true, "stopAt", 2);
            s.use();
            s.awaitEnd(1000);
            s.expect("a public harp, Stop At 2", List.of(HYMN, HYMN), 2);
            s.harp(",\"open\":true,\"miss\":[1]", "perfectAll", true);
            s.use();
            s.awaitEnd(1000);
            s.expect("a public harp, Perfect All Songs, the first run missed", List.of(HYMN, HYMN), 2);
        }
    }

    private static void restart(Session c) throws Exception {
        if (legit(c)) {
            return;
        }
        try (Scene s = new Scene(c)) {
            s.harp(",\"miss\":[1,2,3,4,5,6]", "restartOnMiss", true);
            float[] look = c.onClient(mc -> new float[]{mc.player.getYRot(), mc.player.getXRot()});
            c.ctx().runOnClient(mc -> PacketTrace.start());
            s.play(11);
            s.awaitEnd(2000);
            int perTick = c.onClient(mc -> PacketTrace.maxPerTick("container_click"));
            float[] after = c.onClient(mc -> new float[]{mc.player.getYRot(), mc.player.getXRot()});
            c.note("left " + s.left() + ", picks " + s.picks() + ", most container clicks in a tick " + perTick);
            s.expect("six runs with a miss", List.of(FRERE), 7);
            c.check(s.cancels() == 6 && s.scores().get(0).get("score").getAsInt() == 100, "left " + s.cancels() + " songs, not 6, or not at 100% at last");
            for (JsonObject e : s.left()) { // note 1 is gone, and marked, at step 6
                int at = e.get("step").getAsInt();
                c.check(FRERE.equals(e.get("song").getAsString()) && (at == 6 || at == 7), "not left at the miss: " + e);
            }
            c.check(perTick == 1, perTick + " container clicks in one client tick");
            c.check(look[0] == after[0] && look[1] == after[1], "his look moved");

            s.harp(",\"open\":true,\"miss\":[1]", "restartOnMiss", true);
            s.use();
            s.awaitEnd(1000);
            s.expect("a public harp", List.of(HYMN), 2);
            c.check(s.cancels() == 1, "left " + s.cancels() + " songs, not 1");

            s.harp(",\"miss\":[1],\"missNote\":4", "restartOnMiss", true);
            s.play(11);
            c.waitUntil("100% in the end", mc -> s.scores().stream().anyMatch(e -> e.get("score").getAsInt() == 100), 600);
            c.ctx().waitTicks(60);
            c.note("the last note missed: left " + s.left() + ", scores " + s.scores() + ", uses " + s.uses());
            c.check(s.uses() == 2 && s.cancels() + s.scores().size() == 2 && !c.onClient(HarpRepeatCases::running), "not two runs: uses " + s.uses());
        }
    }

    private static void restartLate(Session c) throws Exception {
        if (legit(c)) {
            return;
        }
        try (Scene s = new Scene(c)) {
            for (String late : List.of("[[1,1],[3,1]]", "[[1,2],[3,2]]")) {
                s.harp(",\"late\":" + late, "restartOnMiss", true);
                int before = c.events("harp.late").size();
                s.play(11);
                s.awaitEnd(600);
                s.expect("clicks that count late, " + late, List.of(FRERE), 1);
                c.check(c.events("harp.late").size() == before + 2, "the clicks did not come late");
                c.check(s.cancels() == 0 && s.scores().get(0).get("score").getAsInt() == 100, "left for a note that counted");
            }
        }
    }

    private static void restartRepeat(Session c) throws Exception {
        if (legit(c)) {
            return;
        }
        try (Scene s = new Scene(c)) {
            s.harp(",\"miss\":[1,3]", "restartOnMiss", true, "repeat", true, "stopAt", 2);
            s.play(11);
            s.awaitEnd(2000);
            c.waitUntil("the end", mc -> !running(mc), 1000);
            s.expect("Repeat Song, Stop At 2, runs 1 and 3 with a miss", List.of(FRERE, FRERE), 4);
            c.check(s.cancels() == 2, "left " + s.cancels() + " songs, not 2");

            s.harp(",\"miss\":[1,3]", "restartOnMiss", true, "perfectAll", true);
            s.use();
            s.awaitEnd(2000);
            c.note("picks " + s.picks());
            s.expect("Perfect All Songs, runs 1 and 3 with a miss", List.of(FRERE, GRACE, LULLABY), 6);
            c.check(s.cancels() == 2, "left " + s.cancels() + " songs, not 2");
        }
    }

    private static void restartStops(Session c) throws Exception {
        if (legit(c)) {
            return;
        }
        try (Scene s = new Scene(c)) {
            s.harp(",\"miss\":[1]", "repeat", false);
            s.play(11);
            s.stopped("all switches off, a miss", 1, 0);

            s.harp("", "restartOnMiss", true);
            s.play(11);
            c.ctx().waitTicks(20);
            c.ctx().getInput().pressKey(McKeys.nat(256)); // GLFW_KEY_ESCAPE
            s.stopped("Escape in the song", 0, 1);

            s.harp(",\"miss\":[1]", "restartOnMiss", true);
            s.play(11);
            HarpHelperCases.cursorTo(c, 4);
            c.ctx().getInput().pressMouse(McKeys.mouse(0));
            s.stopped("his click in the harp, then a miss", 1, 0);

            s.harp(",\"miss\":[1]", "restartOnMiss", true);
            s.play(11);
            c.waitUntil("the song left", mc -> s.cancels() == 1, 300);
            s.set("restartOnMiss", false);
            s.stopped("switched off as the song was left", 0, 1);

            s.harp(",\"miss\":[1]", "restartOnMiss", true);
            s.play(11);
            c.hx().call("menu.pharp.busy", "on", true);
            c.waitUntil("it gives up", mc -> s.cancels() == 1 && !running(mc), 900);
            c.check(s.uses() == 4 && s.said().size() == 1 && s.said().get(0).contains("does not open"),
                    "a harp that never opens: uses " + s.uses() + ", said " + s.said());
        }
    }

    private static void stops(Session c) throws Exception {
        if (legit(c)) {
            return;
        }
        try (Scene s = new Scene(c)) {
            s.harp("", "repeat", true);
            s.play(11);
            c.ctx().waitTicks(20);
            c.ctx().getInput().pressKey(McKeys.nat(256)); // GLFW_KEY_ESCAPE
            s.stopped("Escape in the song", 0, 1);

            s.harp("", "repeat", true);
            s.play(11);
            HarpHelperCases.cursorTo(c, 4);
            c.ctx().getInput().pressMouse(McKeys.mouse(0));
            s.stopped("his click in the harp", 1, 0);

            s.harp("", "repeat", true);
            s.play(11);
            s.set("repeat", false);
            s.stopped("Repeat Song switched off", 1, 0);

            s.harp("", "repeat", true);
            s.play(11);
            away(c); // so that the other menu opens before the harp is used
            c.waitUntil("the score", mc -> !s.scores().isEmpty(), 300);
            MenuKit.show(c, MenuKit.obj("{\"title\":\"Other\",\"rows\":3,\"fill\":true}"));
            s.stopped("another menu", 1, 0);

            s.harp("", "repeat", true);
            s.play(11);
            away(c);
            s.awaitEnd(600);
            c.check(s.uses() == 1 && s.said().size() == 1 && s.said().get(0).contains("crosshair"),
                    "his crosshair off the harp: uses " + s.uses() + ", said " + s.said());

            s.harp("", "repeat", true);
            s.play(11);
            c.hx().call("menu.pharp.busy", "on", true);
            s.awaitEnd(900);
            c.note("a harp that never opens: uses " + s.uses() + ", said " + s.said());
            c.check(s.uses() == 4 && s.said().size() == 1 && s.said().get(0).contains("does not open"),
                    "a harp that never opens: uses " + s.uses() + ", said " + s.said());
        }
    }

    /** He turns away from the harp. */
    private static void away(Session c) {
        c.ctx().runOnClient(mc -> mc.player.setYRot(180f));
    }

    private static void tab(Session c) throws Exception {
        if (legit(c)) {
            return;
        }
        Object cfg = c.onClient(mc -> Mod.field(AUTO, "CFG"));
        List<String> under = List.of("Count", "Stop At (0 = Never)", "Count Only 100% Runs");
        try {
            c.ctx().runOnClient(mc -> Mod.call(cfg, "set", "enabled", true));
            List<String> off = BazaarFlipCustomCases.labels(c.onClient(mc -> BazaarFlipCustomCases.build("gui.tab.AutoHarpTab")));
            c.check(has(off, "Perfect All Songs") && has(off, "Repeat Song") && has(off, "Restart on Miss"), "the switches are missing: " + off);
            c.check(under.stream().noneMatch(l -> has(off, l)), "a row of Repeat Song shows while it is off: " + off);
            c.ctx().runOnClient(mc -> Mod.call(cfg, "set", "repeat", true));
            List<AbstractWidget> rows = c.onClient(mc -> BazaarFlipCustomCases.build("gui.tab.AutoHarpTab"));
            List<String> on = BazaarFlipCustomCases.labels(rows);
            c.check(under.stream().allMatch(l -> has(on, l)), "a row of Repeat Song is missing: " + on);
            EditBox box = (EditBox) rows.stream().filter(w -> w instanceof EditBox).findFirst().orElse(null);
            c.check(box != null, "no box for the number: " + on);
            StringBuilder seen = new StringBuilder();
            for (String[] t : new String[][]{{"25", "25"}, {"1,500", "1500"}, {"abc", "1500"}, {"", "1500"}, {"-3", "0"},
                    {"99999999", "1000000"}, {"12345", "12345"}}) {
                String[] got = c.onClient(mc -> {
                    box.setValue(t[0]);
                    Mod.call(box, "commit");
                    return new String[]{String.valueOf(Mod.call(cfg, "num", "stopAt")), box.getValue()};
                });
                seen.append('"').append(t[0]).append("\" -> ").append(got[0]).append("; ");
                c.check(got[0].equals(t[1]) && got[1].equals(t[1]), "typed \"" + t[0] + "\": saved " + got[0] + ", the box shows " + got[1]);
            }
            Path file = (Path) c.onClient(mc -> Mod.call(cfg, "path"));
            String saved = Files.readString(file);
            c.ctx().runOnClient(mc -> {
                Mod.call(cfg, "set", "stopAt", 1);
                Mod.staticCall("islands.IslandConfig", "loadAll");
            });
            int reloaded = c.onClient(mc -> (Integer) Mod.call(cfg, "num", "stopAt"));
            c.note("rows " + on + "; typed " + seen + "after a reload " + reloaded);
            c.check(saved.contains("12345") && reloaded == 12345, "not saved: " + reloaded + " from " + saved);
        } finally {
            c.ctx().runOnClient(mc -> {
                Mod.call(cfg, "set", "stopAt", 0);
                Mod.call(cfg, "set", "repeat", false);
                Mod.call(cfg, "set", "enabled", false);
                Mod.call(cfg, "save");
            });
        }
    }

    private static boolean has(List<String> labels, String label) {
        return labels.stream().anyMatch(l -> l.equals(label) || l.startsWith(label + ":"));
    }

    private static void sameTick(Session c) throws Exception {
        if (legit(c)) {
            return;
        }
        SameTick.Act[] around = {SameTick.Act.USE_KEY, SameTick.Act.ATTACK, SameTick.Act.SWAP, SameTick.Act.OPEN_CLICK, SameTick.Act.TP};
        SameTick.Act[] inList = {SameTick.Act.CLICK, SameTick.Act.SCREEN_CLICK, SameTick.Act.CLOSE};
        SameTick[] st = new SameTick[1];
        try (Scene s = new Scene(c)) {
            s.harp("", "repeat", true);
            c.ctx().runOnClient(mc -> mc.player.getInventory().setSelectedSlot(0));
            s.play(11);
            for (int i = 0; i < around.length; i++) {
                SameTick.Act act = around[i];
                String what = "the harp used around his " + act;
                int before = s.uses();
                st[0] = c.onClient(mc -> SameTick.start(act, 1, p -> "interact".equals(p.type().id().getPath()), 4, 5)
                        .armedBy(() -> due("OVER")));
                st[0].allow(1);
                if (act == SameTick.Act.TP) {
                    c.waitUntil("the wait before the use", mc -> "OVER".equals(step(mc)), 200);
                    for (int t = 0; t < 3; t++) {
                        c.server().command("execute as @a at @s run tp @s ~ ~ ~");
                        c.ctx().waitTicks(1);
                    }
                }
                c.waitUntil("the song list after his " + act, mc -> "LIST".equals(step(mc)), 300);
                if (act == SameTick.Act.USE_KEY) {
                    SameTick one = st[0];
                    c.note(what + ": " + one.report() + ", uses " + (s.uses() - before));
                    c.check(one.done() == 1 && s.uses() == before + 1, "his queued press and the mod's own: " + (s.uses() - before) + " uses for " + one.done() + " press");
                    c.ctx().runOnClient(mc -> one.close());
                } else {
                    SameTick.judge(c, st[0], what, act == SameTick.Act.SWAP ? SameTick.Expect.SHARE
                            : act == SameTick.Act.ATTACK ? SameTick.Expect.APART : SameTick.Expect.ACTED);
                }
                st[0] = null;
                if (i < inList.length) {
                    SameTick.Act click = inList[i];
                    if (click == SameTick.Act.SCREEN_CLICK) {
                        HarpHelperCases.cursorTo(c, 80); // his click lands on his own last slot, under his cursor
                    }
                    st[0] = c.onClient(mc -> {
                        SameTick x = SameTick.start(click, 1, p -> p instanceof ServerboundContainerClickPacket k && k.slotNum() < 36 && k.buttonNum() == 0, 4, 5);
                        return click == SameTick.Act.CLICK ? x.armedBy(() -> due("LIST")) : x.behindFeature();
                    });
                    st[0].allow(1);
                    c.waitUntil("the song after his " + click, mc -> "PLAYING".equals(step(mc)), 300);
                    SameTick.judge(c, st[0], "the song picked with his " + click, SameTick.Expect.SHARE);
                    st[0] = null;
                }
                c.waitUntil("the song", mc -> "PLAYING".equals(step(mc)), 300);
            }
            c.waitUntil("the last score", mc -> s.scores().size() == around.length + 1, 300);
            c.note("scores " + s.scores() + ", uses " + s.uses() + ", said " + s.said());
            for (JsonObject e : s.scores()) {
                c.check(e.get("score").getAsInt() == 100, "a run was not at 100%: " + s.scores());
            }
            c.check(s.said().isEmpty(), "it wrote in chat: " + s.said());
        } finally {
            if (st[0] != null) {
                SameTick last = st[0];
                c.ctx().runOnClient(mc -> last.close());
            }
        }
    }

    /** His own actions in the tick the mod leaves the missed song, and in the one it picks the song again. */
    private static void sameTickRestart(Session c) throws Exception {
        if (legit(c)) {
            return;
        }
        SameTick.Act[] atExit = {SameTick.Act.CLICK, SameTick.Act.OPEN_CLICK, SameTick.Act.USE_KEY};
        SameTick.Act[] atPick = {SameTick.Act.CLICK, SameTick.Act.SCREEN_CLICK, SameTick.Act.CLOSE};
        SameTick[] st = new SameTick[1];
        try (Scene s = new Scene(c)) {
            s.harp(",\"miss\":[1,2,3]", "restartOnMiss", true);
            c.ctx().runOnClient(mc -> mc.player.getInventory().setSelectedSlot(0));
            s.play(11);
            for (int i = 0; i < atExit.length; i++) {
                SameTick.Act act = atExit[i];
                SameTick.Act click = atPick[i];
                int n = i + 1;
                st[0] = c.onClient(mc -> SameTick.start(act, 1, p -> "container_close".equals(p.type().id().getPath()), 0, 1));
                if (act != SameTick.Act.CLICK) { // his clicks go in every tick of the song, the others right behind the close
                    st[0].behindFeature().allow(1);
                }
                c.waitUntil("the song left", mc -> s.cancels() == n, 300);
                c.ctx().waitTicks(2);
                SameTick.judge(c, st[0], "the song left with his " + act, SameTick.Expect.SHARE);
                if (click == SameTick.Act.SCREEN_CLICK) {
                    MenuKit.awaitScreen(c, LIST, 200);
                    HarpHelperCases.cursorTo(c, 80); // his click lands on his own last slot, under his cursor
                }
                st[0] = c.onClient(mc -> {
                    SameTick x = SameTick.start(click, 1, p -> p instanceof ServerboundContainerClickPacket k && k.slotNum() < 36 && k.buttonNum() == 0, 0, 1);
                    return click == SameTick.Act.CLICK ? x.armedBy(() -> due("LIST")) : x.behindFeature();
                });
                st[0].allow(1);
                c.waitUntil("the song again after his " + click, mc -> "PLAYING".equals(step(mc)), 300);
                SameTick.judge(c, st[0], "the song picked again with his " + click, SameTick.Expect.SHARE);
                st[0] = null;
            }
            s.awaitEnd(600);
            s.expect("three misses, his actions in the tick of each exit", List.of(FRERE), 4);
        } finally {
            if (st[0] != null) {
                SameTick last = st[0];
                c.ctx().runOnClient(mc -> last.close());
            }
        }
    }
}
