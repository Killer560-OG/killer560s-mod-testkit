package dev.testkit.gametest.menu;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.testkit.compat.McCompat;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static dev.testkit.gametest.menu.PvStyle1104Cases.*;

/**
 * 1215-menu-pvsbpv-museum (pvstyles8-museum): the SkyBlockPV styles' Museum page in Light, Dark and Clear. A category tab
 * per museum category plus Misc on the left edge, the search box and Filter button, the item grid (donated item, lime dye
 * with the donated parent, gray dye when missing), armor sets (the first piece, the whole set under the mouse; a missing
 * set lists its pieces helmet first), the four filters, the search, the special items, and the loading and error cells.
 * The item list, the item catalog and the museum answer are put in for the case (the offline client downloads none).
 */
final class PvSbpvMuseum1215Cases {

    private PvSbpvMuseum1215Cases() {
    }

    static void register(Session s) {
        MenuSuite.test(s, "1215-menu-pvsbpv-museum", PvSbpvMuseum1215Cases::run);
    }

    private static final String PRICE = "pricetooltip.PriceData", REPO = "itembrowser.SkyblockItemRepository";

    private static String item(String id, String name, String tier, String category, String museum) {
        return "{\"id\":\"" + id + "\",\"name\":\"" + name + "\",\"material\":\"STICK\",\"tier\":\"" + tier + "\",\"category\":\"" + category
                + "\",\"museum_data\":{\"donation_xp\":1,\"category\":" + museum + "}}";
    }

    /** Hypixel's item list: Combat first (three swords, a donated set listed boots first, a missing set), then Farming. */
    private static final String ITEMS = "["
            + item("ASPECT_OF_THE_END", "Aspect of the End", "RARE", "SWORD", "\"COMBAT\",\"parent\":{\"ASPECT_OF_THE_END\":\"ASPECT_OF_THE_VOID\"}") + ","
            + item("ASPECT_OF_THE_VOID", "Aspect of the Void", "EPIC", "SWORD", "\"COMBAT\"") + ","
            + item("SUPERIOR_DRAGON_BOOTS", "Superior Dragon Boots", "LEGENDARY", "BOOTS", "\"COMBAT\",\"armor_set_donation_xp\":{\"SUPERIOR_DRAGON\":1}") + ","
            + item("UNDEAD_SWORD", "Undead Sword", "COMMON", "SWORD", "\"COMBAT\"") + ","
            + item("SUPERIOR_DRAGON_HELMET", "Superior Dragon Helmet", "LEGENDARY", "HELMET", "\"COMBAT\",\"armor_set_donation_xp\":{\"SUPERIOR_DRAGON\":1}") + ","
            + item("YOUNG_DRAGON_BOOTS", "Young Dragon Boots", "LEGENDARY", "BOOTS", "\"COMBAT\",\"armor_set_donation_xp\":{\"YOUNG_DRAGON\":1}") + ","
            + item("YOUNG_DRAGON_HELMET", "Young Dragon Helmet", "LEGENDARY", "HELMET", "\"COMBAT\",\"armor_set_donation_xp\":{\"YOUNG_DRAGON\":1}") + ","
            + item("ROOKIE_HOE", "Rookie Hoe", "COMMON", "HOE", "\"FARMING\"")
            + "]";

    /** Hypixel's legacy inventory blob of these 1.8 item ids. */
    private static JsonObject blob(int... ids) {
        try {
            net.minecraft.nbt.ListTag list = new net.minecraft.nbt.ListTag();
            for (int id : ids) {
                net.minecraft.nbt.CompoundTag t = new net.minecraft.nbt.CompoundTag();
                t.putShort("id", (short) id);
                t.putByte("Count", (byte) 1);
                t.putShort("Damage", (short) 0);
                list.add(t);
            }
            net.minecraft.nbt.CompoundTag root = new net.minecraft.nbt.CompoundTag();
            root.put("i", list);
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            net.minecraft.nbt.NbtIo.writeCompressed(root, out);
            JsonObject items = new JsonObject();
            items.addProperty("type", 0);
            items.addProperty("data", java.util.Base64.getEncoder().encodeToString(out.toByteArray()));
            JsonObject entry = new JsonObject();
            entry.add("items", items);
            return entry;
        } catch (java.io.IOException e) {
            throw new AssertionError(e);
        }
    }

    /** The museum answer's members: a diamond sword as the Aspect of the Void, a diamond set (boots first) as Superior, a cake as a special item. */
    private static JsonObject museum(String member) {
        JsonObject items = new JsonObject();
        items.add("ASPECT_OF_THE_VOID", blob(276));
        items.add("SUPERIOR_DRAGON", blob(313, 312, 311, 310));
        JsonArray special = new JsonArray();
        special.add(blob(354));
        JsonObject m = new JsonObject();
        m.add("items", items);
        m.add("special", special);
        JsonObject members = new JsonObject();
        members.add(member, m);
        return members;
    }

    private static void run(Session c) throws Exception {
        Object oldStyle = c.onClient(mc -> Mod.call(Mod.cfg(PVCFG), "getStyle"));
        boolean oldRemember = c.onClient(mc -> (Boolean) Mod.call(Mod.cfg(PVCFG), "isRememberLastPage"));
        Object[] old = c.onClient(mc -> {
            JsonArray list = JsonParser.parseString(ITEMS).getAsJsonArray();
            Object[] was = {Mod.field(PRICE, "items"), Mod.field(REPO, "items")};
            Mod.staticCall(PRICE, "markStartedForTest");
            Mod.setField(PRICE, "items", Mod.staticCall(PRICE, "parseItems", list));
            Mod.setField(REPO, "triedCache", true);
            Mod.setField(REPO, "lastFetchAtMs", System.currentTimeMillis());
            Mod.staticCall(REPO, "setItems", Mod.staticCall(REPO, "parseHypixelItems", list));
            return was;
        });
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
                seedWith(c, PvExact1124Cases.EXACT_PROFILE);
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
                c.ctx().waitTicks(5);
                c.check(style.equals(c.onClient(mc -> String.valueOf(Mod.field(s, "pvStyle")))), "the screen is not in style " + style);
                museum(c, s, style, bad);
                c.ctx().runOnClient(mc -> McCompat.setScreen(mc, null));
                c.ctx().waitTicks(2);
            }
            c.note(bad.size() + " differences");
            c.check(bad.isEmpty(), bad.size() + " differences: " + String.join("; ", bad));
        } finally {
            c.ctx().runOnClient(mc -> {
                McCompat.setScreen(mc, null);
                Mod.setField(PRICE, "items", old[0]);
                Mod.staticCall(REPO, "setItems", old[1]);
                Object cfg = Mod.cfg(PVCFG);
                Mod.call(cfg, "setStyle", oldStyle);
                Mod.call(cfg, "setRememberLastPage", oldRemember);
                Mod.call(cfg, "save");
                ((Map<?, ?>) Mod.field(API, "CACHE")).remove(ID);
            });
        }
    }

    /** Puts the museum answer in: {@code how} 0 a real one, 1 still loading, 2 failed. */
    @SuppressWarnings("unchecked")
    private static void answer(Session c, Screen s, int how) {
        c.ctx().runOnClient(mc -> {
            try {
                Object profile = Mod.call(s, "profile");
                String member = String.valueOf(Mod.field(profile, "member")).replace("-", "");
                CompletableFuture<Object> f = new CompletableFuture<>();
                if (how == 0) {
                    f.complete(Mod.cls(API + "$AuxResult").getDeclaredConstructor(JsonObject.class, String.class, long.class)
                            .newInstance(museum(member), "test", System.currentTimeMillis()));
                } else if (how == 2) {
                    f.completeExceptionally(new java.io.IOException("offline"));
                }
                ((Map<String, Object>) Mod.field(Mod.field(s, "extraPages"), "aux")).put("MUSEUM:" + Mod.field(profile, "profileId"), f);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError("cannot put the museum answer in: " + e, e);
            }
        });
        c.ctx().waitTicks(4);
    }

    /** The text hover at a GUI point ("" for none), then the hovered item's id after a slash ("" for none). */
    private static String at(Session c, Screen s, int x, int y) {
        BazaarReskinCases.cursorTo(c, new int[]{x, y, 0, 0});
        c.ctx().waitTicks(2);
        return c.onClient(mc -> {
            StringBuilder sb = new StringBuilder();
            if (Mod.field(s, "pendingTooltip") instanceof List<?> l) {
                for (Object o : l) sb.append(sb.length() > 0 ? "|" : "").append(((Component) o).getString());
            }
            ItemStack st = (ItemStack) Mod.field(s, "pendingItemTooltip");
            return sb + "/" + (st.isEmpty() ? "" : BuiltInRegistries.ITEM.getKey(st.getItem()).getPath());
        });
    }

    private static boolean click(Session c, Screen s, String list, int x, int y) {
        boolean hit = c.onClient(mc -> {
            for (Object h : (List<?>) Mod.field(s, list)) {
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

    /** The grid's top left slot for {@code n} cells: {x, y, cells per row}. */
    private static int[] grid(int[] geo, int n) {
        int px = geo[0], py = geo[1], pw = geo[2], ph = geo[3], cy = geo[4];
        int per = Math.max(1, Math.min((pw - 20) / 20, Math.min(20, Math.max(n / 3, 3))));
        int cols = Math.min(per, n), rows = (n + per - 1) / per, gw = cols * 20 + 4, gh = rows * 20 + 4;
        int fy = cy + 45, fh = py + ph - cy - 50;
        return new int[]{px + (pw - gw) / 2 + 2, fy + (fh - gh) / 2 + 2, cols};
    }

    /** The hover of cell {@code i} of {@code n}. */
    private static String cell(Session c, Screen s, int[] geo, int n, int i) {
        int[] g = grid(geo, n);
        return at(c, s, g[0] + i % g[2] * 20 + 10, g[1] + i / g[2] * 20 + 10);
    }

    private static void museum(Session c, Screen s, String style, List<String> bad) throws Exception {
        int[] geo = c.onClient(mc -> new int[]{i(s, "panelX"), i(s, "panelY"), i(s, "panelW"), i(s, "panelH"), i(s, "contentY")});
        int px = geo[0], py = geo[1], pw = geo[2];
        String tag = style.toLowerCase().replace("sbpv_", "");
        int tabX = px - 22 + 10, filterX = px + (pw - 205) / 2 + 105 + 50, filterY = geo[4] + 20 + 10;

        // Still loading: every item of the category is an orange dye that says so.
        answer(c, s, 1);
        c.ctx().runOnClient(mc -> {
            Mod.call(s, "setPage", 8);
            Mod.setField(s, "subView", 0);
            Mod.call(s, "setFind", "");
        });
        c.ctx().waitTicks(4);
        String loading = cell(c, s, geo, 5, 4);
        look(bad, loading.equals("§6Loading.../"), style + " museum: while loading the fifth cell's hover is '" + loading + "' (want Loading...)");
        answer(c, s, 2);
        String error = cell(c, s, geo, 5, 0);
        look(bad, error.equals("§cError!/"), style + " museum: after a failed load the first cell's hover is '" + error + "' (want Error!)");

        // Combat: three items in Hypixel's order, then the two armor sets.
        answer(c, s, 0);
        String aote = cell(c, s, geo, 5, 0), aotv = cell(c, s, geo, 5, 1), undead = cell(c, s, geo, 5, 2), young = cell(c, s, geo, 5, 4);
        look(bad, aote.equals("§9Aspect of the End|§7Parent donated: §5Aspect of the Void/"), style + " museum: the item with a donated parent hovers '" + aote + "'");
        look(bad, aotv.equals("/diamond_sword"), style + " museum: the donated item hovers '" + aotv + "' (want the item itself)");
        look(bad, undead.equals("§fUndead Sword|§7This item has not been donated!/"), style + " museum: the missing item hovers '" + undead + "'");
        look(bad, young.equals("§cMissing Armor|§6Young Dragon Helmet|§6Young Dragon Boots/"), style + " museum: the missing set hovers '" + young + "' (want its pieces helmet first)");
        BazaarReskinCases.shot(c, tag + "-museum-combat");

        // The donated set shows its first piece without a hover and opens the whole set downward under the mouse.
        int[] g = grid(geo, 5);
        int sx = g[0] + 10, sy = g[1] + 20 + 10;
        String first = at(c, s, sx, sy), second = at(c, s, sx, sy + 20), last = at(c, s, sx, sy + 60);
        look(bad, first.equals("/diamond_boots") && second.equals("/diamond_leggings") && last.equals("/diamond_helmet"),
                style + " museum: the opened set hovers '" + first + "', '" + second + "', '" + last + "' (want boots, leggings, helmet)");
        // Taken with the mouse still on the set: BazaarReskinCases.shot moves it away, which closes the set.
        String shot = c.name() + "-" + tag + "-museum-set-open";
        dev.testkit.harness.Report.screenshot(shot, c.ctx().takeScreenshot(dev.testkit.harness.Report.fileName(shot)));
        String closed = at(c, s, sx + 20, sy + 60);
        look(bad, closed.equals("/"), style + " museum: beside the opened set the hover is '" + closed + "' (want none)");

        // Filter: left click steps forward through Donated, Donated (Through Parent), Missing; right click steps back.
        String tip = at(c, s, filterX, filterY);
        look(bad, tip.equals("§7Click to cycle through the filters!|§8Left Click / Right Click||§7> §aAll| §cDonated| §cDonated (Through Parent)| §cMissing/"),
                style + " museum: the Filter button hovers '" + tip + "'");
        look(bad, click(c, s, "hotspots", filterX, filterY), style + " museum: no Filter button");
        String donated = cell(c, s, geo, 2, 0) + " " + cell(c, s, geo, 2, 1);
        look(bad, donated.equals("/diamond_sword /diamond_boots"), style + " museum: Donated shows '" + donated + "'");
        click(c, s, "hotspots", filterX, filterY);
        String through = cell(c, s, geo, 1, 0);
        look(bad, through.startsWith("§9Aspect of the End|§7Parent donated"), style + " museum: Donated (Through Parent) shows '" + through + "'");
        click(c, s, "hotspots", filterX, filterY);
        String missing = cell(c, s, geo, 2, 0) + " " + cell(c, s, geo, 2, 1);
        look(bad, missing.startsWith("§fUndead Sword|") && missing.contains(" §cMissing Armor|"), style + " museum: Missing shows '" + missing + "'");
        look(bad, click(c, s, "rightHotspots", filterX, filterY), style + " museum: the Filter button has no right click");
        String back = cell(c, s, geo, 1, 0);
        look(bad, back.startsWith("§9Aspect of the End|§7Parent donated"), style + " museum: a right click on Filter shows '" + back + "' (want the step back)");
        click(c, s, "hotspots", filterX, filterY);
        click(c, s, "hotspots", filterX, filterY);

        // Search: by name, and the line for nothing found.
        c.ctx().runOnClient(mc -> Mod.call(s, "setFind", "young"));
        c.ctx().waitTicks(4);
        String found = cell(c, s, geo, 1, 0);
        look(bad, found.startsWith("§cMissing Armor|§6Young Dragon Helmet"), style + " museum: searching 'young' shows '" + found + "'");
        c.ctx().runOnClient(mc -> Mod.call(s, "setFind", "zzz"));
        c.ctx().waitTicks(4);
        String none = cell(c, s, geo, 1, 0);
        look(bad, none.equals("/"), style + " museum: searching 'zzz' still hovers '" + none + "'");
        BazaarReskinCases.shot(c, tag + "-museum-none");
        c.ctx().runOnClient(mc -> Mod.call(s, "setFind", ""));
        c.ctx().waitTicks(4);

        // Tabs: Combat, Farming, Misc down the left edge, 22 apart, and no fourth.
        look(bad, click(c, s, "hotspots", tabX, py + 20 + 22 + 10) && c.onClient(mc -> i(s, "subView")) == 1, style + " museum: no second category tab");
        String hoe = cell(c, s, geo, 1, 0);
        look(bad, hoe.equals("§fRookie Hoe|§7This item has not been donated!/"), style + " museum: Farming shows '" + hoe + "'");
        look(bad, click(c, s, "hotspots", tabX, py + 20 + 44 + 10) && c.onClient(mc -> i(s, "subView")) == 2, style + " museum: no Misc tab");
        String cake = cell(c, s, geo, 1, 0);
        look(bad, cake.equals("/cake"), style + " museum: Misc shows '" + cake + "' (want the special item)");
        BazaarReskinCases.shot(c, tag + "-museum-misc");
        look(bad, !click(c, s, "hotspots", tabX, py + 20 + 66 + 10), style + " museum: a fourth category tab");
    }
}
