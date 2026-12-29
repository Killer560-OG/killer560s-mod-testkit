package dev.testkit.gametest.menu;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Auction House and Bazaar polish (mod ahpolish-1214).
 * <ul>
 *   <li>1214-menu-ah-polish-pages: every mapped AH page: folder tabs spread evenly across the header, no page-name label in
 *       the toolbar, the main menu as large tiles (icon and name, no lore), Clear as a real button; a screenshot each.</li>
 *   <li>1214-menu-ah-grid-fill: a 24-listing browser page fills the content area (width and height).</li>
 *   <li>1214-menu-ah-scroll-pages: no click on open; a scroll at the end sends exactly one Next Page click however often
 *       he scrolls before the answer; the answer is appended; scrolling back up clicks nothing; a press on an earlier
 *       page's listing turns one page and marks it, a further press opens it; a listing gone from its page is never
 *       clicked.</li>
 *   <li>1214-menu-bazaar-polish: Bazaar tabs and bottom buttons spread evenly, no product count or age in the header,
 *       and a 1.6-billion-percent margin sorted first overlaps nothing at three sizes.</li>
 * </ul>
 */
final class AhPolish1214Cases {

    private static final String RESKIN = "auction.ah.AhReskin";
    private static final int[] LISTING_SLOTS = {11, 12, 13, 14, 15, 16, 20, 21, 22, 23, 24, 25, 29, 30, 31, 32, 33, 34,
            38, 39, 40, 41, 42, 43};
    private static final String[][] PAGES = {{"menus.ah-main", "MAIN"}, {"menus.ah-browser", "BROWSER"},
            {"menus.ah-search", "BROWSER"}, {"menus.ah-view-bin", "VIEW"}, {"menus.ah-view-auction", "VIEW"},
            {"menus.ah-confirm-purchase", "CONFIRM"}, {"menus.ah-manage", "MANAGE"}, {"menus.ah-bids", "BIDS"},
            {"menus.ah-create-bin", "CREATE"}, {"menus.ah-duration", "DURATION"}};

    private AhPolish1214Cases() {
    }

    static void register(Session s) {
        MenuSuite.test(s, "1214-menu-ah-polish-pages", AhPolish1214Cases::pages);
        MenuSuite.test(s, "1214-menu-ah-grid-fill", AhPolish1214Cases::gridFill);
        MenuSuite.test(s, "1214-menu-ah-scroll-pages", AhPolish1214Cases::scrollPages);
        MenuSuite.test(s, "1214-menu-bazaar-polish", AhPolish1214Cases::bazaar);
    }

    // ---- helpers --------------------------------------------------------------------------------------------------

    static List<int[]> regions(List<String> layout, String name) {
        List<int[]> out = new ArrayList<>();
        for (String line : layout) {
            String[] p = line.split(" ", 7);
            if (p[0].equals("region") && p[1].equals(name)) {
                out.add(new int[]{Integer.parseInt(p[2]), Integer.parseInt(p[3]), Integer.parseInt(p[4]), Integer.parseInt(p[5])});
            }
        }
        return out;
    }

    static int[] region(List<String> layout, String name) {
        List<int[]> r = regions(layout, name);
        return r.isEmpty() ? null : r.get(0);
    }

    static List<String> texts(List<String> layout, String region) {
        List<String> out = new ArrayList<>();
        for (String line : layout) {
            String[] p = line.split(" ", 7);
            if (p[0].equals("text") && p[1].equals(region)) {
                out.add(p.length > 6 ? p[6] : "");
            }
        }
        return out;
    }

    static String feed(Session c) {
        return c.onClient(mc -> (String) Mod.staticCall(RESKIN, "feedForTest"));
    }

    static JsonObject listing(String name, long price, String seller) {
        JsonObject o = new JsonObject();
        o.addProperty("item", "minecraft:diamond_sword");
        o.addProperty("name", "§6" + name);
        JsonArray lore = new JsonArray();
        for (String l : new String[]{"§7Damage: §c+100", "", "§6§lLEGENDARY SWORD", "§8§m-----------------",
                "§7Seller: §b" + seller, "§7Buy it now: §6" + String.format(java.util.Locale.US, "%,d", price) + " coins", "",
                "§7Ends in: §e5h", "", "§eClick to inspect!"}) {
            lore.add(l);
        }
        o.add("lore", lore);
        return o;
    }

    /** The browser fixture with 24 listings named "{tag} 1".."{tag} 24". */
    static JsonObject browserPage(String tag, long base) {
        JsonObject spec = MenuKit.menu("menus.ah-browser");
        JsonObject slots = spec.getAsJsonObject("slots");
        for (int i = 0; i < LISTING_SLOTS.length; i++) {
            slots.add(String.valueOf(LISTING_SLOTS[i]), listing(tag + " " + (i + 1), base - i * 1000L, "Seller" + tag + i));
        }
        return spec;
    }

    static void wheel(Session c, int notches) {
        for (int i = 0; i < Math.abs(notches); i++) {
            c.ctx().getInput().scroll(notches < 0 ? -1 : 1);
            c.ctx().waitTicks(1);
        }
        c.ctx().waitTicks(3);
    }

    static void addRecents(Session c) {
        c.ctx().runOnClient(mc -> {
            Object cfg = Mod.cfg("auction.AuctionHouseConfig");
            Mod.call(cfg, "addRecentSearch", "hyperion");
            Mod.call(cfg, "addRecentSearch", "terminator");
        });
    }

    // ---- 1214-menu-ah-polish-pages -----------------------------------------------------------------------------------

    static void pages(Session c) throws Exception {
        try (AuctionHouseCases.Env env = new AuctionHouseCases.Env(c, false)) {
            AuctionHouseCases.feedApi(c);
            AuctionHouseCases.setWindow(c, 1920, 1080, 2);
            addRecents(c);
            for (String[] m : PAGES) {
                MenuKit.reset(c);
                int before = AuctionHouseCases.clicks(c);
                JsonObject spec = AuctionHouseCases.show(c, m[0], m[1]);
                c.ctx().getInput().setCursorPos(2, 2);
                c.ctx().waitTicks(3);
                List<String> layout = AuctionHouseCases.reskinLayout(c);
                String tag = m[0] + " (" + m[1] + ")";
                List<String> probs = AuctionHouseCases.problems(layout);
                c.check(probs.isEmpty(), tag + ": " + probs.size() + " layout problem(s): "
                        + String.join(" | ", probs.subList(0, Math.min(5, probs.size()))));
                // Tabs: folder tabs of one width, spread over most of the header.
                List<int[]> tabs = regions(layout, "tab");
                int[] panel = region(layout, "panel");
                c.check(tabs.size() >= 6, tag + ": " + tabs.size() + " tabs");
                int minW = Integer.MAX_VALUE, maxW = 0;
                for (int[] t : tabs) {
                    minW = Math.min(minW, t[2]);
                    maxW = Math.max(maxW, t[2]);
                }
                int span = tabs.isEmpty() ? 0 : tabs.get(tabs.size() - 1)[0] + tabs.get(tabs.size() - 1)[2] - tabs.get(0)[0];
                c.check(maxW - minW <= 1, tag + ": tab widths " + minW + ".." + maxW);
                c.check(span * 100 >= panel[2] * 55, tag + ": tabs span " + span + " of a " + panel[2] + " wide panel");
                // No page-name label at the toolbar's right.
                for (String s : texts(layout, "toolbar")) {
                    c.check(!s.equals("Browse") && !s.equals("Auction House") && !s.startsWith("Search: ")
                            && !s.equals(AuctionHouseCases.plainTitle(spec)), tag + ": page-name label '" + s + "' in the toolbar");
                }
                // Clear is a real button the width of the rail.
                int[] clear = AuctionHouseCases.hotspot(layout, "recent-clear");
                int[] rail = region(layout, "rail");
                c.check(clear != null && rail != null && clear[2] >= rail[2] - 10 && clear[3] >= 12,
                        tag + ": Clear " + (clear == null ? "missing" : clear[2] + "x" + clear[3]) + " in a rail "
                                + (rail == null ? "missing" : rail[2] + " wide"));
                if (m[1].equals("MAIN")) {
                    List<int[]> tiles = regions(layout, "tile");
                    int[] content = region(layout, "content");
                    c.check(tiles.size() >= 3, "main menu: " + tiles.size() + " tiles");
                    int covered = 0;
                    for (int[] t : tiles) {
                        c.check(t[2] >= 90 && t[3] >= 64, "main menu: a tile is only " + t[2] + "x" + t[3]);
                        covered += t[2];
                    }
                    c.check(covered * 100 >= content[2] * 80, "main menu: tiles cover " + covered + " of " + content[2] + " across");
                    List<String> tileTexts = texts(layout, "tile");
                    c.check(tileTexts.size() == tiles.size(), "main menu: " + tileTexts.size() + " texts on " + tiles.size()
                            + " tiles (only names): " + tileTexts);
                    c.check(texts(layout, "card").isEmpty(), "main menu: description text on the home page");
                    c.note("main menu tiles " + tiles.size() + ": " + tileTexts);
                }
                BazaarReskinCases.shot(c, "after-" + m[0].replace("menus.", ""));
                c.check(AuctionHouseCases.clicks(c) == before, tag + ": drawing sent a click");
                c.note(tag + ": " + tabs.size() + " tabs " + minW + "-" + maxW + " wide over " + span + "/" + panel[2]
                        + ", Clear " + (clear == null ? "-" : clear[2] + "x" + clear[3]));
            }
        }
    }

    // ---- 1214-menu-ah-grid-fill --------------------------------------------------------------------------------------

    static void gridFill(Session c) throws Exception {
        try (AuctionHouseCases.Env env = new AuctionHouseCases.Env(c, false)) {
            int[][] sizes = {{1920, 1080, 2}, {1280, 720, 2}, {1920, 1080, 3}};
            for (int[] sz : sizes) {
                AuctionHouseCases.setWindow(c, sz[0], sz[1], sz[2]);
                c.ctx().runOnClient(mc -> Mod.staticCall(RESKIN, "resetFeedForTest"));
                MenuKit.reset(c);
                AuctionHouseCases.show(c, browserPage("Fill", 5_000_000L), "BROWSER");
                c.ctx().getInput().setCursorPos(2, 2);
                c.ctx().waitTicks(3);
                List<String> layout = AuctionHouseCases.reskinLayout(c);
                int[] content = region(layout, "content");
                List<int[]> cards = regions(layout, "card");
                String tag = sz[0] + "x" + sz[1] + " gui" + sz[2];
                c.check(!cards.isEmpty(), tag + ": no cards");
                int left = Integer.MAX_VALUE, right = 0, top = Integer.MAX_VALUE, bottom = 0;
                for (int[] k : cards) {
                    left = Math.min(left, k[0]);
                    right = Math.max(right, k[0] + k[2]);
                    top = Math.min(top, k[1]);
                    bottom = Math.max(bottom, k[1] + k[3]);
                }
                c.check(right >= content[0] + content[2] - 10 && left <= content[0] + 10,
                        tag + ": cards span x " + left + ".." + right + " of content " + content[0] + ".." + (content[0] + content[2]));
                c.check((bottom - top) * 100 >= content[3] * 80, tag + ": cards fill " + (bottom - top) + " of " + content[3]
                        + " high (" + cards.size() + " whole cards)");
                List<String> probs = AuctionHouseCases.problems(layout);
                c.check(probs.isEmpty(), tag + ": " + probs.size() + " layout problem(s): "
                        + String.join(" | ", probs.subList(0, Math.min(5, probs.size()))));
                c.note(tag + ": " + cards.size() + " whole cards, " + cards.get(0)[2] + "x" + cards.get(0)[3] + ", fill "
                        + (bottom - top) + "/" + content[3]);
                if (sz[2] == 2 && sz[0] == 1920) {
                    BazaarReskinCases.shot(c, "after-browser-24");
                }
            }
        }
    }

    // ---- 1214-menu-ah-scroll-pages -----------------------------------------------------------------------------------

    static void scrollPages(Session c) throws Exception {
        try (AuctionHouseCases.Env env = new AuctionHouseCases.Env(c, false)) {
            AuctionHouseCases.setWindow(c, 1920, 1080, 2);
            c.ctx().runOnClient(mc -> Mod.staticCall(RESKIN, "resetFeedForTest"));
            JsonObject p1 = browserPage("Alpha", 9_000_000L);
            JsonObject p2 = browserPage("Beta", 7_000_000L);
            AuctionHouseCases.show(c, p1, "BROWSER");
            List<String> layout = AuctionHouseCases.reskinLayout(c);
            int[] content = region(layout, "content");
            float f = AuctionHouseCases.factor(c);
            AuctionHouseCases.cursor(c, new int[]{content[0] + content[2] / 2, content[1] + content[3] / 2, 1, 1}, f);
            int base = AuctionHouseCases.clicks(c);
            c.ctx().waitTicks(40);
            c.check(AuctionHouseCases.clicks(c) == base, "opening the browser sent " + (AuctionHouseCases.clicks(c) - base) + " click(s)");
            c.check(feed(c).startsWith("pages=1 live=0 listings=24"), "first page: " + feed(c));

            // Scroll to the end and keep scrolling: exactly one Next Page click until Hypixel answers.
            wheel(c, -40);
            c.ctx().waitTicks(10);
            int afterScroll = AuctionHouseCases.clicks(c);
            com.google.gson.JsonObject k = AuctionHouseCases.lastClick(c);
            c.check(afterScroll == base + 1, "40 notches at the end sent " + (afterScroll - base) + " click(s), want 1");
            c.check(k != null && k.get("slot").getAsInt() == 53, "the scroll click was " + AuctionHouseCases.describe(k));
            c.check(feed(c).contains("turning=1"), "after the Next click: " + feed(c));
            wheel(c, -10);
            c.check(AuctionHouseCases.clicks(c) == base + 1, "scrolling while the page loads sent another click");
            c.note("end of page 1: 50 notches -> 1 click " + AuctionHouseCases.describe(k));

            // Hypixel answers with page 2: appended under page 1, no click.
            AuctionHouseCases.show(c, p2, "BROWSER");
            c.ctx().waitTicks(10);
            String f2 = feed(c);
            c.check(f2.startsWith("pages=2 live=1 listings=48"), "page 2 was not appended: " + f2);
            c.check(AuctionHouseCases.clicks(c) == base + 1, "page 2 arriving sent a click");
            BazaarReskinCases.shot(c, "after-browser-page2");

            // Back up through both pages: nothing is clicked.
            wheel(c, 60);
            c.check(AuctionHouseCases.clicks(c) == base + 1, "scrolling back up sent " + (AuctionHouseCases.clicks(c) - base - 1)
                    + " click(s)");
            c.check(feed(c).contains("scroll=0 "), "not back at the top: " + feed(c));
            layout = AuctionHouseCases.reskinLayout(c);
            for (String line : layout) {
                c.check(!(line.startsWith("hotspot ") && line.split(" ", 3)[1].matches("\\d+") && line.contains("Alpha")),
                        "a page 1 listing is still a live slot after page 2 opened: " + line);
            }
            int[] earlier = AuctionHouseCases.hotspot(layout, "feed:0:11");
            int[] earlier2 = AuctionHouseCases.hotspot(layout, "feed:0:12");
            c.check(earlier != null && earlier2 != null, "page 1's listings are not drawn at the top");

            // A press on page 1's listing: one Previous Page click, never the listing.
            AuctionHouseCases.press(c, earlier, 0, f);
            c.waitUntil("the Previous Page click", mc -> AuctionHouseCases.clicks(c) >= base + 2, 40);
            c.ctx().waitTicks(4);
            k = AuctionHouseCases.lastClick(c);
            c.check(AuctionHouseCases.clicks(c) == base + 2 && k.get("slot").getAsInt() == 46,
                    "the press on an earlier listing sent " + AuctionHouseCases.describe(k));
            AuctionHouseCases.press(c, earlier2, 0, f);
            c.ctx().waitTicks(10);
            c.check(AuctionHouseCases.clicks(c) == base + 2, "a second press before the answer sent a click");

            // Hypixel answers with page 1: the listing is marked, nothing clicked until he presses it.
            AuctionHouseCases.show(c, p1, "BROWSER");
            c.ctx().waitTicks(20);
            String f3 = feed(c);
            c.check(f3.contains("live=0") && f3.contains("mark=11"), "page 1 did not come back marked: " + f3);
            c.check(AuctionHouseCases.clicks(c) == base + 2, "page 1 arriving sent a click");
            layout = AuctionHouseCases.reskinLayout(c);
            c.check(layout.contains("marked 11"), "the listing is not marked on screen");
            BazaarReskinCases.shot(c, "after-browser-marked");
            AuctionHouseCases.press(c, AuctionHouseCases.hotspot(layout, "11"), 0, f);
            c.waitUntil("the listing click", mc -> AuctionHouseCases.clicks(c) >= base + 3, 40);
            c.ctx().waitTicks(4);
            k = AuctionHouseCases.lastClick(c);
            c.check(AuctionHouseCases.clicks(c) == base + 3 && k.get("slot").getAsInt() == 11,
                    "the press on the marked listing sent " + AuctionHouseCases.describe(k));
            c.note("earlier listing: press -> Previous Page, page 1 back marked, press -> slot 11");

            // A listing that is gone from its page is never clicked: page 2's slot 13 holds another item on return.
            int[] later = null;
            for (int i = 0; i < 40 && later == null; i++) {
                wheel(c, -1);
                later = AuctionHouseCases.hotspot(AuctionHouseCases.reskinLayout(c), "feed:1:13");
            }
            c.check(AuctionHouseCases.clicks(c) == base + 3, "scrolling down to page 2 sent a click");
            c.check(later != null, "page 2's slot 13 is not drawn after scrolling down");
            AuctionHouseCases.press(c, later, 0, f);
            c.waitUntil("the Next Page click", mc -> AuctionHouseCases.clicks(c) >= base + 4, 40);
            c.ctx().waitTicks(4);
            k = AuctionHouseCases.lastClick(c);
            c.check(AuctionHouseCases.clicks(c) == base + 4 && k.get("slot").getAsInt() == 53,
                    "the press on a later listing sent " + AuctionHouseCases.describe(k));
            JsonObject p2b = browserPage("Beta", 7_000_000L);
            p2b.getAsJsonObject("slots").add("13", listing("Gamma Replacement", 123_000L, "SomeoneElse"));
            AuctionHouseCases.show(c, p2b, "BROWSER");
            c.ctx().waitTicks(40);
            String f4 = feed(c);
            c.check(f4.contains("live=1") && f4.contains("mark=-1") && f4.contains("no longer"),
                    "a gone listing was not reported: " + f4);
            c.check(AuctionHouseCases.clicks(c) == base + 4, "a gone listing drew " + (AuctionHouseCases.clicks(c) - base - 4)
                    + " click(s)");
            c.note("gone listing: " + f4.replaceAll(".*note=", "note="));
        }
    }

    // ---- 1214-menu-bazaar-polish -------------------------------------------------------------------------------------

    static void bazaar(Session c) throws Exception {
        try (BazaarV3Cases.Env env = new BazaarV3Cases.Env(c)) {
            // In the tab's first group, so the huge numbers are on screen at every size.
            String huge = "ENCHANTED_COBBLESTONE";
            String cat = BazaarV3Cases.categoryOf(c, huge);
            BazaarV3Cases.feedAll(c, Map.of(huge, new double[]{1.0, 16_000_000.0}, "COBBLESTONE",
                    new double[]{0.1, 160_000_000_000.0}));
            c.ctx().runOnClient(mc -> Mod.set("auction.AuctionConfig", "setLastBazaarSort",
                    Mod.enumValue("auction.AuctionConfig$BazaarSortMode", "SPREAD_HIGH")));
            int[][] sizes = {{1920, 1080, 2}, {854, 480, 2}, {1920, 1080, 4}, {2560, 1440, 3}};
            for (int[] sz : sizes) {
                BazaarV3Cases.setWindow(c, sz[0], sz[1], sz[2]);
                BazaarV3Cases.openScreen(c);
                c.ctx().runOnClient(mc -> Mod.staticCall(BazaarV3Cases.VIEW, "selectTabForTest", cat));
                c.ctx().getInput().setCursorPos(2, 2);
                c.ctx().waitTicks(4);
                int[] gui = BazaarV3Cases.guiSize(c);
                String tag = sz[0] + "x" + sz[1] + "-gui" + sz[2];
                List<String> layout = BazaarV3Cases.layout(c);
                List<String> probs = BazaarV3Cases.problems(layout, gui[0], gui[1]);
                c.check(probs.isEmpty(), tag + ": " + probs.size() + " layout problem(s): "
                        + String.join(" | ", probs.subList(0, Math.min(5, probs.size()))));
                c.check(gui[1] < 300 || BazaarV3Cases.hot(layout, "product:" + huge) != null, tag + ": the huge-margin product is not listed");
                for (String line : layout) {
                    if (line.startsWith("text ")) {
                        c.check(!line.contains(" products") || line.startsWith("text list-head"), tag + ": count text " + line);
                        c.check(!line.endsWith(" ago") && !line.contains("Hold "), tag + ": header/bottom note " + line);
                    }
                }
                int[] panel = region(layout, "panel");
                List<int[]> tabs = new ArrayList<>();
                for (String[] t : BazaarV3Cases.hots(layout, "tab:")) {
                    tabs.add(BazaarV3Cases.hot(layout, t[0]));
                }
                List<int[]> bottom = new ArrayList<>();
                for (String[] t : BazaarV3Cases.hots(layout, "bottom:")) {
                    bottom.add(BazaarV3Cases.hot(layout, t[0]));
                }
                for (List<int[]> row : List.of(tabs, bottom)) {
                    String what = row == tabs ? "tabs" : "bottom buttons";
                    int min = Integer.MAX_VALUE, max = 0;
                    for (int[] b : row) {
                        min = Math.min(min, b[2]);
                        max = Math.max(max, b[2]);
                    }
                    int span = row.isEmpty() ? 0 : row.get(row.size() - 1)[0] + row.get(row.size() - 1)[2] - row.get(0)[0];
                    c.check(max - min <= 1, tag + ": " + what + " widths " + min + ".." + max);
                    c.check(span * 100 >= (panel[2] - 12) * 90, tag + ": " + what + " span " + span + " of " + panel[2]);
                }
                c.note(tag + ": " + layout.stream().filter(l -> l.startsWith("text list ") && l.endsWith("%")).limit(3).toList());
                if (sz[2] == 2) {
                    BazaarReskinCases.shot(c, "after-bazaar-margin-" + tag);
                }
            }
            BazaarV3Cases.setWindow(c, 1920, 1080, 2);
            BazaarV3Cases.openScreen(c);
            String[][] views = {{"farming", "Farming"}, {"search", "cobble"}, {"product", huge}};
            for (String[] v : views) {
                c.ctx().runOnClient(mc -> {
                    switch (v[0]) {
                        case "farming" -> Mod.staticCall(BazaarV3Cases.VIEW, "selectTabForTest", v[1]);
                        case "search" -> Mod.staticCall(BazaarV3Cases.VIEW, "setQueryForTest", v[1]);
                        default -> Mod.staticCall(BazaarV3Cases.VIEW, "previewForTest", v[1]);
                    }
                });
                c.ctx().waitTicks(4);
                List<String> layout = BazaarV3Cases.layout(c);
                int[] gui = BazaarV3Cases.guiSize(c);
                List<String> probs = BazaarV3Cases.problems(layout, gui[0], gui[1]);
                c.check(probs.isEmpty(), v[0] + ": " + probs.size() + " layout problem(s): "
                        + String.join(" | ", probs.subList(0, Math.min(5, probs.size()))));
                BazaarReskinCases.shot(c, "after-bazaar-" + v[0]);
            }
        }
    }
}
