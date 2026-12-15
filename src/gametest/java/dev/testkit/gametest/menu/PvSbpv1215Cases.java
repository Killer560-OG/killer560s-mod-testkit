package dev.testkit.gametest.menu;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.testkit.compat.McCompat;
import dev.testkit.compat.McKeys;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static dev.testkit.gametest.menu.PvStyle1104Cases.*;

/**
 * 1215-menu-pvsbpv-pages (pvstyles7-1215): the SkyBlockPV styles' Pets held item, Collections (order, numbers, scroll,
 * Minion tab), Bestiary (level row, categories, subcategories, mob carousel) and number keys, in Light, Dark and Clear,
 * with the collection and bestiary tables the offline client cannot download put in for the case.
 */
final class PvSbpv1215Cases {

    private PvSbpv1215Cases() {
    }

    static void register(Session s) {
        MenuSuite.test(s, "1215-menu-pvsbpv-pages", PvSbpv1215Cases::run);
    }

    private static final String BESTIARY = "{\"brackets\":{\"1\":[10,100,1000,5000]},"
            + "\"island\":{\"name\":\"Private Island\",\"icon\":{\"item\":\"GRASS\"},\"mobs\":["
            + "{\"name\":\"Zombie\",\"cap\":1000,\"bracket\":1,\"mobs\":[\"zombie_1\"],\"item\":\"ROTTEN_FLESH\"},"
            + "{\"name\":\"Skeleton\",\"cap\":1000,\"bracket\":1,\"mobs\":[\"skeleton_1\"],\"item\":\"BONE\"}]},"
            + "\"fishing\":{\"name\":\"Fishing\",\"icon\":{\"item\":\"FISHING_ROD\"},"
            + "\"water\":{\"name\":\"Water\",\"icon\":{\"item\":\"WATER_BUCKET\"},\"mobs\":[{\"name\":\"Squid\",\"cap\":100,\"bracket\":1,\"mobs\":[\"pond_squid_1\"],\"item\":\"INK_SACK\"}]},"
            + "\"lava\":{\"name\":\"Lava\",\"icon\":{\"item\":\"LAVA_BUCKET\"},\"mobs\":[{\"name\":\"Magma Slug\",\"cap\":100,\"bracket\":1,\"mobs\":[\"magma_slug_1\"],\"item\":\"MAGMA_CREAM\"}]}}}";

    private static String collections() {
        StringBuilder many = new StringBuilder();
        for (int k = 0; k < 30; k++) {
            many.append(k == 0 ? "" : ",").append("\"ORE_").append(k).append("\":{\"name\":\"Ore ").append(k)
                    .append("\",\"maxTiers\":1,\"tiers\":[{\"tier\":1,\"amountRequired\":50}]}");
        }
        String tiers = "\"maxTiers\":3,\"tiers\":[{\"tier\":1,\"amountRequired\":50},{\"tier\":2,\"amountRequired\":1000},{\"tier\":3,\"amountRequired\":5000}]}";
        return "{\"collections\":{\"FARMING\":{\"name\":\"Farming\",\"items\":{\"CARROT_ITEM\":{\"name\":\"Carrot\"," + tiers
                + ",\"POTATO_ITEM\":{\"name\":\"Potato\"," + tiers + ",\"WHEAT\":{\"name\":\"Wheat\"," + tiers + "}},"
                + "\"MINING\":{\"name\":\"Mining\",\"items\":{" + many + "}}}}";
    }

    /** The pvexact profile with a held pet item, crafted minions and bestiary kills on every member. */
    private static String profile() {
        JsonObject root = JsonParser.parseString(PvExact1124Cases.EXACT_PROFILE).getAsJsonObject();
        int pets = 0;
        for (JsonElement p : root.getAsJsonArray("profiles")) {
            boolean wheat = false;
            for (Map.Entry<String, JsonElement> m : p.getAsJsonObject().getAsJsonObject("members").entrySet()) {
                JsonObject member = m.getValue().getAsJsonObject();
                if (!member.has("player_data")) member.add("player_data", new JsonObject());
                JsonArray made = new JsonArray();
                for (String id : new String[]{"WHEAT_12", "WHEAT_3", "ZOMBIE_11", "COBBLESTONE_3"}) made.add(id);
                member.getAsJsonObject("player_data").add("crafted_generators", made);
                JsonObject kills = new JsonObject();
                kills.addProperty("zombie_1", 100);
                JsonObject bestiary = new JsonObject();
                bestiary.add("kills", kills);
                member.add("bestiary", bestiary);
                member.remove("collection"); // collections add up over the members: only the first keeps one
                if (!wheat) {
                    JsonObject col = new JsonObject();
                    col.addProperty("WHEAT", 1000);
                    member.add("collection", col);
                    wheat = true;
                }
                if (member.has("pets_data") && member.getAsJsonObject("pets_data").has("pets")) {
                    for (JsonElement pet : member.getAsJsonObject("pets_data").getAsJsonArray("pets")) {
                        pet.getAsJsonObject().addProperty("heldItem", "PET_ITEM_TIER_BOOST");
                        pets++;
                    }
                }
            }
        }
        if (pets == 0) throw new AssertionError("the seed profile has no pet to hold an item");
        return root.toString();
    }

    private static Object inject(Session c, String field, String parser, String json) throws Exception {
        Object remote = c.onClient(mc -> Mod.field("profileviewer.data.ExtraTables", field));
        java.lang.reflect.Field future = remote.getClass().getDeclaredField("future");
        future.setAccessible(true);
        Object old = future.get(remote);
        Object parsed = c.onClient(mc -> Mod.staticCall("profileviewer.data.ExtraTables", parser, JsonParser.parseString(json).getAsJsonObject()));
        synchronized (remote) {
            future.set(remote, CompletableFuture.completedFuture(parsed));
        }
        return old;
    }

    private static void restore(Session c, String field, Object old) throws Exception {
        Object remote = c.onClient(mc -> Mod.field("profileviewer.data.ExtraTables", field));
        java.lang.reflect.Field future = remote.getClass().getDeclaredField("future");
        future.setAccessible(true);
        synchronized (remote) {
            future.set(remote, old);
        }
    }

    private static void run(Session c) throws Exception {
        Object oldStyle = c.onClient(mc -> Mod.call(Mod.cfg(PVCFG), "getStyle"));
        boolean oldRemember = c.onClient(mc -> (Boolean) Mod.call(Mod.cfg(PVCFG), "isRememberLastPage"));
        Object oldCols = inject(c, "COLLECTIONS", "parseCollections", collections());
        Object oldBest = inject(c, "BESTIARY", "parseBestiary", BESTIARY);
        List<String> bad = new ArrayList<>();
        try (SocialCases.Env env = new SocialCases.Env(c)) {
            BazaarV3Cases.setWindow(c, 1600, 900, 2);
            for (String style : new String[]{"SBPV_LIGHT", "SBPV_DARK", "SBPV_CLEAR"}) {
                c.ctx().runOnClient(mc -> {
                    Object cfg = Mod.cfg(PVCFG);
                    Mod.call(cfg, "setRememberLastPage", false);
                    Mod.call(cfg, "setStyle", Mod.enumValue(PVCFG + "$Style", style));
                    Mod.call(cfg, "save");
                });
                seedWith(c, profile());
                Screen s = c.onClient(mc -> {
                    try {
                        Object target = Mod.cls("profileviewer.ProfileViewerFeature$Target")
                                .getDeclaredConstructor(String.class, UUID.class).newInstance("PvStyleTest", ID);
                        Screen pv = (Screen) Mod.cls("profileviewer.screen.ProfileViewerScreen")
                                .getDeclaredConstructor(Screen.class, target.getClass()).newInstance(null, target);
                        McCompat.setScreen(mc, pv);
                        return pv;
                    } catch (ReflectiveOperationException e) {
                        throw new AssertionError("cannot open the PV: " + e, e);
                    }
                });
                c.waitUntil("the PV shows the offline profile", mc -> "READY".equals(String.valueOf(Mod.field(s, "state"))), 100);
                c.waitUntil("the profile's extras are parsed", mc -> ((java.util.concurrent.Future<?>) Mod.call(Mod.call(s, "profile"), "extras")).isDone(), 400);
                c.ctx().waitTicks(5);
                c.check(style.equals(c.onClient(mc -> String.valueOf(Mod.field(s, "pvStyle")))), "the screen is not in style " + style);
                pages(c, s, style, bad);
                c.ctx().runOnClient(mc -> McCompat.setScreen(mc, null));
                c.ctx().waitTicks(2);
            }
            c.note(bad.size() + " differences");
            c.check(bad.isEmpty(), bad.size() + " differences: " + String.join("; ", bad));
        } finally {
            restore(c, "COLLECTIONS", oldCols);
            restore(c, "BESTIARY", oldBest);
            c.ctx().runOnClient(mc -> {
                McCompat.setScreen(mc, null);
                Object cfg = Mod.cfg(PVCFG);
                Mod.call(cfg, "setStyle", oldStyle);
                Mod.call(cfg, "setRememberLastPage", oldRemember);
                Mod.call(cfg, "save");
                ((Map<?, ?>) Mod.field(API, "CACHE")).remove(ID);
            });
        }
    }

    private static void page(Session c, Screen s, int page, int subView, int subPage) {
        c.ctx().runOnClient(mc -> {
            Mod.call(s, "setPage", page);
            Mod.setField(s, "subView", subView);
            Mod.setField(s, "subPage", subPage);
            Mod.setField(s, "pageScroll", 0);
        });
        c.ctx().waitTicks(4);
    }

    /** The hover the screen shows with the cursor at a GUI point ("" for none). */
    private static String tipAt(Session c, Screen s, int x, int y) {
        BazaarReskinCases.cursorTo(c, new int[]{x, y, 0, 0});
        c.ctx().waitTicks(2);
        return c.onClient(mc -> {
            Object t = Mod.field(s, "pendingTooltip");
            if (!(t instanceof List<?> l)) return "";
            StringBuilder sb = new StringBuilder();
            for (Object o : l) sb.append(sb.length() > 0 ? "|" : "").append(((Component) o).getString());
            return sb.toString();
        });
    }

    /** Runs the click target under a GUI point; false when there is none. */
    private static boolean click(Session c, Screen s, int x, int y) {
        boolean hit = c.onClient(mc -> {
            for (Object h : (List<?>) Mod.field(s, "hotspots")) {
                int hx = (Integer) Mod.call(h, "x"), hy = (Integer) Mod.call(h, "y"), hw = (Integer) Mod.call(h, "w"), hh = (Integer) Mod.call(h, "h");
                if (x >= hx && x < hx + hw && y >= hy && y < hy + hh) {
                    ((Runnable) Mod.call(h, "action")).run();
                    return true;
                }
            }
            return false;
        });
        c.ctx().waitTicks(4);
        return hit;
    }

    private static void pages(Session c, Screen s, String style, List<String> bad) throws Exception {
        int[] geo = c.onClient(mc -> new int[]{i(s, "panelX"), i(s, "panelY"), i(s, "panelW"), i(s, "panelH"), i(s, "contentY")});
        int px = geo[0], py = geo[1], pw = geo[2], ph = geo[3];
        String tag = style.toLowerCase().replace("sbpv_", "");

        // Pets: the Info label's last row is "Held Item: " and then the item itself, with its name as the hover.
        page(c, s, 3, 0, 0);
        int left = (pw - 10) * 65 / 100, ix = px + 5 + left + 5;
        int labelW = c.onClient(mc -> mc.font.width("Held Item: "));
        String held = "";
        for (int y = geo[4] + 27; y < geo[4] + 140 && held.isEmpty(); y += 5) {
            held = tipAt(c, s, ix + 10 + labelW + 8, y);
        }
        look(bad, held.contains("Tier Boost"), style + " pets: no held item icon with its name after \"Held Item: \" (hover '" + held + "')");
        BazaarReskinCases.shot(c, tag + "-pets");

        // Collections: the original's order (Wheat before Carrot), white shadowed text, its percent and hover lines.
        page(c, s, 4, 0, 0);
        String wheat = "";
        int y0 = py + (ph - 43) / 2;
        for (int x = px + 20; x < px + pw / 2 && !wheat.startsWith("§lWheat"); x += 10) {
            wheat = tipAt(c, s, x, y0 + 8);
        }
        look(bad, wheat.equals("§lWheat|§7Collected: 1,000|§7Progress to 3: 19.19%|§7Progress to Max: 20%"), style + " collections: the first entry's hover is '" + wheat + "'");
        BazaarReskinCases.shot(c, tag + "-collections");
        // 30 entries do not fit: the page scrolls and stops at its end.
        page(c, s, 4, 1, 0);
        c.ctx().runOnClient(mc -> Mod.setField(s, "pageScroll", 99));
        c.ctx().waitTicks(4);
        int scroll = c.onClient(mc -> i(s, "pageScroll"));
        look(bad, scroll > 0 && scroll < 99, style + " collections: 30 entries scroll to " + scroll + " (want between 1 and 98)");
        BazaarReskinCases.shot(c, tag + "-collections-scrolled");
        // The Minion tab (third, after the two categories) with the profile's crafted minions.
        page(c, s, 4, 2, 0);
        int view = c.onClient(mc -> i(s, "subView"));
        look(bad, view == 2, style + " collections: no Minion tab (sub view fell back to " + view + ")");
        int cy = py + (ph - 124) / 2 + 30, cl = px + (pw - 246) / 2 + 71;
        String cocoa = tipAt(c, s, cl + 12, cy + 12), wheatMinion = tipAt(c, s, cl + 2 + 20 + 10, cy + 2 + 20 + 10);
        look(bad, cocoa.equals("§9Cocoa Minion|§7Max Tier: §e12|§7Highest Unlocked: §cNone"), style + " minions: the first cell's hover is '" + cocoa + "'");
        look(bad, wheatMinion.equals("§9Wheat Minion|§7Max Tier: §e12|§7Highest Unlocked: §a12"), style + " minions: the Wheat cell's hover is '" + wheatMinion + "'");
        String farming = tipAt(c, s, px + (pw - 104) / 2 + 10, cy - 30 + 10);
        look(bad, farming.equals("Farming Minions"), style + " minions: the first category button's hover is '" + farming + "'");
        BazaarReskinCases.shot(c, tag + "-minions");
        look(bad, click(c, s, px + (pw - 246) / 2 + 246 - 20, cy + 30), style + " minions: no click target on the next page's edge");
        look(bad, click(c, s, px + (pw - 246) / 2 + 246 - 20, cy + 30), style + " minions: no second click target on the next page's edge");
        String zombie = tipAt(c, s, cl + 12, cy + 12);
        look(bad, zombie.equals("§9Zombie Minion|§7Max Tier: §e11|§7Highest Unlocked: §a11"), style + " minions: two steps on, the first cell's hover is '" + zombie + "'");

        // Bestiary: the level row, a button per category, subcategory buttons, the mobs 8 to a row.
        page(c, s, 6, 0, 0);
        Object extra = c.onClient(mc -> Mod.field(s, "extraPages"));
        int top = py + (ph - 129) / 2, bl = px + (pw - 246) / 2 + 41;
        String level = tipAt(c, s, px + pw / 2, top + 10);
        look(bad, level.equals("§7Bestiary Level: §e0.2|§7Tiers: §e2§6/§e10|§7Progress: §a20%|§7Mobs Maxed: §e0§6/§e4|§7Next Milestone: §e2§6/§e10"), style + " bestiary: the level row's hover is '" + level + "'");
        String cat = tipAt(c, s, px + (pw - 41) / 2 + 10, top + 25 + 10);
        look(bad, cat.equals("Private Island|§7Tiers: §e2§6/§e6|§7Progress: §a33.33%|§7Mobs Maxed: §e0§6/§e2"), style + " bestiary: the first category button's hover is '" + cat + "'");
        String mob = tipAt(c, s, bl + 12, top + 75 + 12), none = tipAt(c, s, bl + 32, top + 75 + 12);
        look(bad, mob.equals("Zombie|§7Level: §e2§6/§e3|§7Kills: §e100§6/§e1,000§7 (§a10%§7)|§7Next Level: §e100§6/§e1,000§7 (§a10%§7)"), style + " bestiary: the first mob's hover is '" + mob + "'");
        look(bad, none.equals("Skeleton|§7Level: §e0§6/§e3|§7Kills: §e0§6/§e1,000§7 (§a0%§7)|§7Next Level: §e0§6/§e10§7 (§a0%§7)"), style + " bestiary: the second mob's hover is '" + none + "'");
        BazaarReskinCases.shot(c, tag + "-bestiary");
        // A step forward opens Fishing's first subcategory, the next its second, the third wraps to the first category.
        int edgeX = px + (pw - 246) / 2 + 246 - 20, edgeY = top + 75 + 30;
        look(bad, click(c, s, edgeX, edgeY), style + " bestiary: no click target on the next page's edge");
        String squid = tipAt(c, s, bl + 12, top + 75 + 12);
        String water = tipAt(c, s, px + (pw - 41) / 2 + 10, top + 50 + 10);
        look(bad, squid.startsWith("Squid|§7Level: §e0§6/§e2|"), style + " bestiary: one step on, the first mob's hover is '" + squid + "'");
        look(bad, water.equals("Water|§7Tiers: §e0§6/§e2|§7Progress: §a0%|§7Mobs Maxed: §e0§6/§e1"), style + " bestiary: the first subcategory button's hover is '" + water + "'");
        BazaarReskinCases.shot(c, tag + "-bestiary-sub");
        look(bad, click(c, s, edgeX, edgeY), style + " bestiary: no second click target on the next page's edge");
        String slug = tipAt(c, s, bl + 12, top + 75 + 12);
        int subPage = c.onClient(mc -> i(s, "subPage"));
        look(bad, slug.startsWith("Magma Slug|") && subPage == 1, style + " bestiary: two steps on shows '" + slug + "' in category " + subPage + " (want Magma Slug in 1)");
        look(bad, click(c, s, edgeX, edgeY) && c.onClient(mc -> i(s, "subPage")) == 0, style + " bestiary: the third step did not wrap to the first category");
        c.check(extra != null, "the screen has no extra pages");

        // Number keys follow this style's own tab row: 4 is Loadout (page 14), not the fourth default page.
        c.ctx().runOnClient(mc -> s.keyPressed(McKeys.keyEvent(com.mojang.blaze3d.platform.InputConstants.KEY_4, 0)));
        c.ctx().waitTicks(3);
        int onKey = c.onClient(mc -> i(s, "page"));
        look(bad, onKey == 14, style + ": key 4 opened page " + onKey + " (want Loadout, 14)");
    }
}
