package dev.testkit.gametest.menu;

import com.google.gson.JsonObject;
import dev.testkit.compat.McCompat;
import dev.testkit.gametest.LogTap;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.inventory.Slot;

import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * rngbest-1118: RNG Meter "Highlight Best" (default ON, acts only while the overlay is on). A fake RNG Meter menu holds
 * rewards of known price and pity; the highlight must sit on the slot with the most coins per meter point (the number the
 * ranking shows), never on an unpriced one, move when a price moves, and send no click. Measured as pixels changed in each
 * slot rectangle against a screenshot taken with the switch off.
 */
final class RngBestCases {

    private static final String CFG = "rngmeter.RngMeterConfig";
    private static final String TITLE = "Highlight Best RNG Meter";
    // name, slot, price, pity, id
    private static final Object[][] ITEMS = {
            {"Cleave VI", 10, 1_000_000L, 2_000L, "ENCHANTMENT_CLEAVE_6"},
            {"Critical VII", 11, 3_000_000L, 10_000L, "ENCHANTMENT_CRITICAL_7"},
            {"Soul Eater V", 12, 0L, 100L, "ENCHANTMENT_SOUL_EATER_5"},
            {"Lethality VI", 13, 1_000_000L, 2_000L, "ENCHANTMENT_LETHALITY_6"},
    };

    private RngBestCases() {
    }

    static void register(Session s) {
        MenuSuite.test(s, "1118-menu-rng-highlight-best", RngBestCases::best);
        MenuSuite.test(s, "1130-menu-rng-best-allpages", RngBestCases::allPages);
        MenuSuite.test(s, "1213-menu-rng-best-pointer", RngBestCases::pointer);
        MenuSuite.test(s, "1213-menu-rng-overview-nohighlight", RngBestCases::overview);
        MenuSuite.test(s, "1216-menu-rng-overview-nowarn", RngBestCases::noWarn);
    }

    private static JsonObject menu(String title) {
        return menu(title, "");
    }

    /** The menu with only the items whose name is in {@code only} (all when empty). */
    private static JsonObject menu(String title, String only) {
        Map<Integer, JsonObject> slots = new LinkedHashMap<>();
        for (Object[] it : ITEMS) {
            if (!only.isEmpty() && !only.contains((String) it[0])) continue;
            slots.put((Integer) it[1], FlipCroesusCases.item("minecraft:enchanted_book", "§9" + it[0],
                    "§7Dungeon Score: §a0§7/§a" + String.format("%,d", it[3])));
        }
        return FlipCroesusCases.menu(title, 3, slots, Map.of());
    }

    /** Puts the prices in the cache (Critical VII at {@code critical}); {@code all} false removes every product. */
    private static void prices(Session c, long critical, boolean all) {
        c.ctx().runOnClient(mc -> {
            Object prices = Mod.field("rngmeter.RngMeterEngine", "PRICES");
            for (Object[] it : ITEMS) {
                long p = !all ? 0 : it[0].equals("Critical VII") ? critical : (Long) it[2];
                if (p > 0) {
                    Mod.call(prices, "putBazaarPriceForTest", it[4], p, p);
                } else {
                    Mod.call(prices, "removeBazaarPriceForTest", it[4]);
                }
            }
        });
    }

    /** Per top slot: is the highlight's 1 px border (the theme accent, opaque) along the top edge of its 16x16 box? */
    private static boolean[] marked(Session c, BufferedImage now) {
        int accent = (Integer) c.onClient(mc -> Mod.staticCall("gui.ThemeAccent", "light", 0xFFFFAA00)) & 0xFFFFFF;
        double[] g = c.onClient(mc -> new double[]{mc.getWindow().getGuiScaledWidth(), mc.getWindow().getGuiScaledHeight()});
        List<int[]> slots = c.onClient(mc -> {
            AbstractContainerScreen<?> s = (AbstractContainerScreen<?>) McCompat.screen(mc);
            int left = ((Number) Mod.field(s, "leftPos")).intValue();
            int top = ((Number) Mod.field(s, "topPos")).intValue();
            List<int[]> out = new ArrayList<>();
            for (int i = 0; i < s.getMenu().slots.size() - 36; i++) {
                Slot sl = s.getMenu().slots.get(i);
                out.add(new int[]{left + sl.x, top + sl.y});
            }
            return out;
        });
        double rx = now.getWidth() / g[0];
        double ry = now.getHeight() / g[1];
        boolean[] out = new boolean[slots.size()];
        for (int i = 0; i < out.length; i++) {
            int n = 0;
            int x0 = (int) (slots.get(i)[0] * rx);
            int y = (int) (slots.get(i)[1] * ry);
            for (int x = x0; x < x0 + (int) (16 * rx); x++) {
                if ((now.getRGB(x, y) & 0xFFFFFF) == accent) {
                    n++;
                }
            }
            out[i] = n >= (int) (12 * rx);
        }
        return out;
    }

    private static String which(boolean[] ch) {
        StringBuilder sb = new StringBuilder();
        int n = 0;
        for (int i = 0; i < ch.length; i++) {
            if (ch[i]) {
                sb.append(i).append(' ');
                n++;
            }
        }
        return n + " changed [" + sb.toString().trim() + "]";
    }

    private static int count(boolean[] a) {
        int n = 0;
        for (boolean b : a) {
            n += b ? 1 : 0;
        }
        return n;
    }

    private static final String OVERLAY = "rngmeter.RngMeterOverlay";

    private static void clock(Session c, long ms) {
        c.ctx().runOnClient(mc -> Mod.setField(OVERLAY, "pulseClockForTest", ms));
    }

    /** RGB of the top edge pixel of slot {@code idx} (the highlight's border row), inside the box. */
    private static int edge(Session c, int idx, String label) {
        BufferedImage now = BazaarReskinCases.shot(c, label);
        double[] g = c.onClient(mc -> new double[]{mc.getWindow().getGuiScaledWidth(), mc.getWindow().getGuiScaledHeight()});
        int[] xy = c.onClient(mc -> {
            AbstractContainerScreen<?> s = (AbstractContainerScreen<?>) McCompat.screen(mc);
            Slot sl = s.getMenu().slots.get(idx);
            return new int[]{((Number) Mod.field(s, "leftPos")).intValue() + sl.x, ((Number) Mod.field(s, "topPos")).intValue() + sl.y};
        });
        return now.getRGB((int) ((xy[0] + 6) * now.getWidth() / g[0]), (int) (xy[1] * now.getHeight() / g[1])) & 0xFFFFFF;
    }

    private static int sum(int rgb) {
        return 255 - (rgb & 255); // the accent has no blue, so less blue = stronger highlight over the grey slot
    }

    private static void set(Session c, String setter, boolean v) {
        c.ctx().runOnClient(mc -> Mod.set(CFG, setter, v));
    }

    private static void open(Session c, String title) {
        MenuKit.reset(c);
        MenuKit.show(c, menu(title));
        MenuKit.awaitScreen(c, title, 100);
        c.ctx().waitTicks(30);
    }

    private static void best(Session c) throws Exception {
        Path file = c.onClient(mc -> (Path) Mod.staticCall("util.ModPaths", "config", "killer560smod-rngmeter.json"));
        byte[] was = Files.exists(file) ? Files.readAllBytes(file) : null;
        MenuKit.reset(c);
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set(CFG, "Enabled", true).set(CFG, "HighlightBest", false);
            c.hx().sidebar("§e§lSKYBLOCK", "§710/31/26 §8m12AB", "", " §7⏣ §bHub", "", "§ewww.hypixel.net");

            // A config with no file reads Highlight Best ON and the overlay OFF.
            Files.deleteIfExists(file);
            List<Object> d = c.onClient(mc -> {
                Mod.staticCall(CFG, "load");
                return List.of(Mod.call(Mod.cfg(CFG), "isHighlightBest"), Mod.call(Mod.cfg(CFG), "isEnabled"));
            });
            c.check(Boolean.TRUE.equals(d.get(0)) && Boolean.FALSE.equals(d.get(1)),
                    "no-file defaults (highlightBest, enabled) were " + d + ", want [true, false]");
            set(c, "setEnabled", true);
            set(c, "setHighlightBest", false);

            prices(c, 3_000_000L, true);
            int clicks0 = c.events("container.click").size();
            open(c, TITLE);
            boolean[] off = marked(c, BazaarReskinCases.shot(c, "switch-off"));
            c.check(count(off) == 0, "Highlight Best off, " + which(off));

            // 10 is 500/pt, 11 is 300/pt, 12 has no price, 13 ties 10 (500/pt) and loses to the first slot.
            set(c, "setHighlightBest", true);
            clock(c, 750L); // pulse trough: the border is exactly the accent, so the border check below holds
            c.ctx().waitTicks(30);
            boolean[] on = marked(c, BazaarReskinCases.shot(c, "best-10"));
            c.check(on[10] && count(on) == 1, "default prices: only slot 10 should change, " + which(on));

            // Pulse: the border alpha eases 45%..100% over 1200 ms and never reaches 0 (slot 10 is still best here).
            int[] t = {300, 0, 600, 900, 1500};
            int[] px = new int[t.length];
            for (int i = 0; i < t.length; i++) {
                clock(c, t[i]);
                c.ctx().waitTicks(3);
                px[i] = sum(edge(c, 10, "pulse-" + t[i]));
            }
            // The border eases between the accent (strong, ~750 ms) and white (weak, ~250 ms): less blue = more accent.
            c.check(px[0] < px[1] && px[1] < px[3] && px[1] < px[2] && px[4] == px[1],
                    "pulse samples at 300/0/600/900/1500 ms should go white < mid < accent and wrap: " + java.util.Arrays.toString(px));
            c.check(px[3] > 150 && px[0] < px[3] * 0.5, "the border is the accent at its strongest and near white at its weakest: " + java.util.Arrays.toString(px));
            clock(c, 750L);
            c.ctx().waitTicks(3);
            prices(c, 9_000_000L, true); // Critical VII is now 900/pt
            c.ctx().waitTicks(30);
            boolean[] moved = marked(c, BazaarReskinCases.shot(c, "best-11"));
            c.check(moved[11] && count(moved) == 1, "after a price rise only slot 11 should change, " + which(moved));

            prices(c, 0L, false); // nothing priced
            c.ctx().waitTicks(30);
            boolean[] none = marked(c, BazaarReskinCases.shot(c, "unpriced"));
            c.check(count(none) == 0, "no price known, " + which(none));

            prices(c, 9_000_000L, true);
            c.ctx().waitTicks(30);
            set(c, "setEnabled", false); // the overlay's own switch off: nothing, with Highlight Best on
            c.ctx().waitTicks(30);
            boolean[] ovOff = marked(c, BazaarReskinCases.shot(c, "overlay-off"));
            c.check(count(ovOff) == 0, "overlay off, " + which(ovOff));
            c.check(c.events("container.click").size() == clicks0, "the highlight sent a click");

            // A title that is no RNG Meter gets nothing.
            set(c, "setEnabled", true);
            set(c, "setHighlightBest", false);
            open(c, "Plain Chest");
            set(c, "setHighlightBest", true);
            c.ctx().waitTicks(30);
            boolean[] plain = marked(c, BazaarReskinCases.shot(c, "plain-on"));
            c.check(count(plain) == 0, "a non-RNG title: " + which(plain));
        } finally {
            clock(c, -1L);
            prices(c, 0L, false);
            MenuKit.reset(c);
            if (was == null) {
                Files.deleteIfExists(file);
            } else {
                Files.write(file, was);
            }
            c.ctx().runOnClient(mc -> Mod.staticCall(CFG, "load"));
        }
    }

    /** rngbest-allpages-1130: ONE best over every page read; page 1 (Cleave 500/pt) shows none, page 2 (Critical 900/pt) shows one. */
    private static void allPages(Session c) throws Exception {
        String p1 = "(1/2) Allpages RNG Meter";
        String p2 = "(2/2) Allpages RNG Meter";
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set(CFG, "Enabled", true).set(CFG, "HighlightBest", true);
            c.hx().sidebar("§e§lSKYBLOCK", "§710/31/26 §8m12AB", "", " §7⏣ §bHub", "", "§ewww.hypixel.net");
            prices(c, 9_000_000L, true);
            clock(c, 750L);
            MenuKit.reset(c);
            MenuKit.show(c, menu(p2, "Critical VII"));
            MenuKit.awaitScreen(c, p2, 100);
            c.ctx().waitTicks(40);
            boolean[] two = marked(c, BazaarReskinCases.shot(c, "page2-first"));
            c.check(two[11] && count(two) == 1, "page 2 alone: its best is marked, " + which(two));
            MenuKit.reset(c);
            MenuKit.show(c, menu(p1, "Cleave VI"));
            MenuKit.awaitScreen(c, p1, 100);
            c.ctx().waitTicks(40);
            boolean[] one = marked(c, BazaarReskinCases.shot(c, "page1"));
            c.check(count(one) == 0, "page 1 holds a worse item than page 2: nothing marked, " + which(one));
            MenuKit.reset(c);
            MenuKit.show(c, menu(p2, "Critical VII"));
            MenuKit.awaitScreen(c, p2, 100);
            c.ctx().waitTicks(40);
            boolean[] back = marked(c, BazaarReskinCases.shot(c, "page2-again"));
            c.check(back[11] && count(back) == 1, "page 2 again: exactly one marked, " + which(back));
            // A tie across pages (Cleave VI and Lethality VI, both 500/pt) still marks ONE item in total: the first name, on its own page.
            String t1 = "(1/2) Tie RNG Meter";
            String t2 = "(2/2) Tie RNG Meter";
            MenuKit.reset(c);
            MenuKit.show(c, menu(t1, "Cleave VI"));
            MenuKit.awaitScreen(c, t1, 100);
            c.ctx().waitTicks(40);
            boolean[] ta = marked(c, BazaarReskinCases.shot(c, "tie-page1"));
            MenuKit.reset(c);
            MenuKit.show(c, menu(t2, "Lethality VI"));
            MenuKit.awaitScreen(c, t2, 100);
            c.ctx().waitTicks(40);
            boolean[] tb = marked(c, BazaarReskinCases.shot(c, "tie-page2"));
            c.check(ta[10] && count(ta) == 1 && count(tb) == 0, "tie across pages: only the first name is marked, page 1 " + which(ta) + ", page 2 " + which(tb));
        } finally {
            clock(c, -1L);
            prices(c, 0L, false);
            MenuKit.reset(c);
        }
    }

    /** The real menus' shape: 6 rows, a header icon in slot 4, Previous Page in 45, Next Page in 53. */
    private static JsonObject page(String title, Map<Integer, JsonObject> slots) {
        return FlipCroesusCases.menu(title, 6, slots, Map.of());
    }

    private static JsonObject icon(String item, String name) {
        return FlipCroesusCases.item(item, name, "§7Click to view!");
    }

    private static boolean[] shown(Session c, JsonObject menu, String title, String label) {
        MenuKit.reset(c);
        MenuKit.show(c, menu);
        MenuKit.awaitScreen(c, title, 100);
        c.ctx().waitTicks(40);
        return marked(c, BazaarReskinCases.shot(c, label));
    }

    /**
     * rngmeter-best-pulse: the best is on another page, or a reward Hypixel no longer lists is still logged; the arrow that
     * leads on pulses, and the best's own slot and ranking row are marked on its page.
     */
    private static void pointer(Session c) throws Exception {
        String group = "Catacombs (Pointer) RNG Meter";
        String p1 = "(1/2) " + group;
        String p2 = "(2/2) " + group;
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set(CFG, "Enabled", true).set(CFG, "HighlightBest", true);
            c.hx().sidebar("§e§lSKYBLOCK", "§710/31/26 §8m12AB", "", " §7⏣ §bHub", "", "§ewww.hypixel.net");
            prices(c, 9_000_000L, true);
            clock(c, 750L);
            c.ctx().runOnClient(mc -> {
                // Stale: on neither page, and far above both real rewards.
                Mod.staticCall("rngmeter.RngItemLog", "merge", group, Map.of("Lethality VI", 10L));
                Mod.staticCall("rngmeter.RngItemLog", "merge", "Catacombs (Other) RNG Meter", Map.of("Cleave VI", 9_000L));
            });
            Map<Integer, JsonObject> one = new LinkedHashMap<>();
            one.put(4, icon("minecraft:wither_skeleton_skull", group));
            one.put(10, FlipCroesusCases.item("minecraft:enchanted_book", "§9Cleave VI", "§7Dungeon Score: §d11,725§5/§d2,000"));
            one.put(53, FlipCroesusCases.item("minecraft:arrow", "§aNext Page", "§ePage 2"));
            Map<Integer, JsonObject> two = new LinkedHashMap<>();
            two.put(4, icon("minecraft:wither_skeleton_skull", group));
            // The selected reward has no Score line, only Progress and a bare fraction.
            two.put(11, FlipCroesusCases.item("minecraft:stick", "§6Critical VII", "§7Progress: §d4.2§5%", "§f     §d11,725§5/§d10k", "", "§a§lSELECTED"));
            two.put(45, FlipCroesusCases.item("minecraft:arrow", "§aPrevious Page", "§ePage 1"));

            boolean[] first = shown(c, page(p1, one), p1, "p1-first");
            c.check(first[53] && count(first) == 1, "page 2 not seen yet: only Next Page pulses, " + which(first));
            boolean[] second = shown(c, page(p2, two), p2, "p2");
            c.check(second[11] && count(second) == 1, "both pages seen: the stale reward is forgotten and the best is marked, " + which(second));
            List<String> rows = c.onClient(mc -> {
                List<String> out = new ArrayList<>();
                for (Object line : (List<?>) Mod.field(OVERLAY, "memoLines")) {
                    out.add((String) Mod.call(line, "text"));
                }
                return out;
            });
            c.check(rows.stream().anyMatch(r -> r.contains("»") && r.contains("Critical VII")), "the ranking marks the best's row: " + rows);
            boolean[] again = shown(c, page(p1, one), p1, "p1-again");
            c.check(again[53] && count(again) == 1, "best on page 2: Next Page pulses, " + which(again));
        } finally {
            clock(c, -1L);
            prices(c, 0L, false);
            MenuKit.reset(c);
        }
    }

    /**
     * rngmeter-wrong-highlight: the menus that list meters ("RNG Meter", "Catacombs RNG Meters") never highlight, even
     * with a logged, priced best for a meter they list.
     */
    private static void overview(Session c) throws Exception {
        String floor = "Catacombs (F7) RNG Meter";
        String nucleus = "Crystal Nucleus RNG Meter";
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set(CFG, "Enabled", true).set(CFG, "HighlightBest", true);
            c.hx().sidebar("\u00a7e\u00a7lSKYBLOCK", "\u00a7710/31/26 \u00a78m12AB", "", " \u00a77\u23e3 \u00a7bHub", "", "\u00a7ewww.hypixel.net");
            prices(c, 9_000_000L, true);
            clock(c, 750L);
            c.ctx().runOnClient(mc -> {
                Mod.staticCall("rngmeter.RngItemLog", "merge", floor, Map.of("Cleave VI", 2_000L));
                Mod.staticCall("rngmeter.RngItemLog", "merge", nucleus, Map.of("Critical VII", 10_000L));
            });
            Map<Integer, JsonObject> top = new LinkedHashMap<>();
            top.put(11, icon("minecraft:player_head", "Experimentation Table RNG Meter"));
            top.put(12, icon("minecraft:player_head", "Slayer RNG Meters"));
            top.put(13, icon("minecraft:player_head", "Catacombs RNG Meters"));
            top.put(14, icon("minecraft:paper", nucleus));
            top.put(15, icon("minecraft:player_head", "Frozen Corpses RNG Meter"));
            top.put(31, icon("minecraft:barrier", "Close"));
            top.put(32, icon("minecraft:emerald", "Pity Tracker"));
            MenuKit.reset(c);
            MenuKit.show(c, FlipCroesusCases.menu("RNG Meter", 4, top, Map.of()));
            MenuKit.awaitScreen(c, "RNG Meter", 100);
            c.ctx().waitTicks(40);
            boolean[] a = marked(c, BazaarReskinCases.shot(c, "overview-top"));
            c.check(count(a) == 0, "the RNG Meter menu highlights nothing, " + which(a));

            Map<Integer, JsonObject> floors = new LinkedHashMap<>();
            floors.put(4, icon("minecraft:player_head", "Catacombs RNG Meters"));
            floors.put(19, icon("minecraft:player_head", "Catacombs (F1) RNG Meter"));
            floors.put(25, icon("minecraft:wither_skeleton_skull", floor));
            boolean[] b = shown(c, page("Catacombs RNG Meters", floors), "Catacombs RNG Meters", "overview-floors");
            c.check(count(b) == 0, "the Catacombs RNG Meters menu highlights nothing, " + which(b));

            // The same best inside its own drop list is still marked.
            Map<Integer, JsonObject> drops = new LinkedHashMap<>();
            drops.put(4, icon("minecraft:player_head", floor));
            drops.put(10, FlipCroesusCases.item("minecraft:enchanted_book", "\u00a79Cleave VI", "\u00a77Dungeon Score: \u00a7d0\u00a75/\u00a7d2,000"));
            boolean[] d = shown(c, page(floor, drops), floor, "overview-drops");
            c.check(d[10] && count(d) == 1, "the drop list still marks its best, " + which(d));
        } finally {
            clock(c, -1L);
            prices(c, 0L, false);
            MenuKit.reset(c);
        }
    }

    /**
     * audit-parse-1216: the RNG Meter page (meters, Close, Pity Tracker) and a meter with no rewards are normal pages. His
     * logs held 190 "none matched a known score format" WARNs from them, one per rescan; buttons are no samples, and a
     * page warns at most once.
     */
    private static void noWarn(Session c) throws Exception {
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set(CFG, "Enabled", true);
            c.hx().sidebar("\u00a7e\u00a7lSKYBLOCK", "\u00a7710/31/26 \u00a78m12AB", "", " \u00a77\u23e3 \u00a7bHub", "", "\u00a7ewww.hypixel.net");
            long mark = LogTap.mark();
            Map<Integer, JsonObject> top = new LinkedHashMap<>();
            top.put(13, icon("minecraft:player_head", "Catacombs RNG Meters"));
            top.put(31, icon("minecraft:barrier", "Close"));
            top.put(32, icon("minecraft:emerald", "Pity Tracker"));
            Map<Integer, JsonObject> empty = new LinkedHashMap<>();
            empty.put(4, icon("minecraft:player_head", "Wolf Slayer RNG Meter"));
            empty.put(48, icon("minecraft:arrow", "Go Back"));
            empty.put(49, icon("minecraft:barrier", "Close"));
            for (int i = 0; i < 3; i++) {
                shown(c, FlipCroesusCases.menu("RNG Meter", 4, top, Map.of()), "RNG Meter", "nowarn-top-" + i);
                shown(c, page("Wolf Slayer RNG Meter", empty), "Wolf Slayer RNG Meter", "nowarn-wolf-" + i);
            }
            List<String> warns = new ArrayList<>();
            for (String l : LogTap.since(mark)) {
                if (l.contains("none matched a known score format")) {
                    warns.add(l);
                }
            }
            c.check(warns.isEmpty(), warns.size() + " score-format WARNs over 3 visits of each page: " + warns);
            c.note("6 page visits, score-format WARNs: " + warns.size());
        } finally {
            MenuKit.reset(c);
        }
    }
}
