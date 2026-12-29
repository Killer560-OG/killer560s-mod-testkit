package dev.testkit.gametest.logic;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.testkit.gametest.mod.Mod;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

/**
 * 1208-logic-patchfix-6179435: what SkyBlock 0.28 (2026-12-08) changed in data the mod carries. The Garden currency line
 * reads Brass (the old Copper still matches), the renamed Bazaar products are found under both names, the bundled
 * collection table is 0.28's, the Garden visitor Odger is known, and the rebuilt Gold Mine and Deep Caverns carry none of the old egg spots.
 */
public final class PatchFix6179435Cases {

    private PatchFix6179435Cases() {
    }

    private static JsonObject resource(String path) throws Exception {
        try (InputStream in = Mod.cls("auction.BazaarCatalog").getResourceAsStream(path)) {
            return JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    static void run(LogicCase c) throws Exception {
        for (String field : new String[] {"COPPER", "TAB_COPPER"}) {
            Pattern p = Mod.pattern("scoreboard.ScoreboardPattern", field);
            for (String label : new String[] {"Brass", "Copper"}) {
                var m = p.matcher(" §7❖ §f" + label + ": §c1.2k");
                c.check(field + " reads the '" + label + "' line", m.matches() && "1.2k".equals(m.group("copper")), m.matches() ? m.group("copper") : "no match");
            }
        }

        String[][] names = {{"Golden Hopper", "BUDGET_HOPPER"}, {"Budget Hopper", "BUDGET_HOPPER"}, {"Enchanted Golden Hopper", "ENCHANTED_HOPPER"},
                {"Enchanted Hopper", "ENCHANTED_HOPPER"}, {"Bottle of Sand", "DIRT_BOTTLE"}, {"Dirt Bottle", "DIRT_BOTTLE"},
                {"Epic Bait", "DARK_BAIT"}, {"Dark Bait", "DARK_BAIT"}, {"Legendary Bait", "LIGHT_BAIT"}, {"Light Bait", "LIGHT_BAIT"},
                {"Enchanted Clay", "ENCHANTED_CLAY_BLOCK"}, {"Enchanted Clay Block", "ENCHANTED_CLAY_BLOCK"}, {"Basic Bait", "MINNOW_BAIT"}};
        for (String[] n : names) {
            Object id = Mod.staticCall("auction.BazaarCatalog", "idForName", n[0]);
            c.check("Bazaar name '" + n[0] + "' finds " + n[1], n[1].equals(id), String.valueOf(id));
        }

        JsonObject coll = resource("/assets/killer560smod/collectiontracker/collections.json");
        c.check("the bundled collection table is 0.28's", coll.get("version").getAsString().startsWith("0.28"), coll.get("version").getAsString());
        boolean copper = false;
        for (var cat : coll.getAsJsonObject("collections").entrySet()) {
            copper |= cat.getValue().getAsJsonObject().getAsJsonObject("items").has("COPPER_INGOT");
        }
        c.check("it holds the new Copper Ingot collection", copper, "no COPPER_INGOT");

        JsonObject extras = resource("/assets/killer560smod/profileviewer/extras.json");
        var neu = extras.getAsJsonObject("garden").getAsJsonObject("neu_visitors");
        c.check("Odger is a known RARE Garden visitor (NEU page)", neu.has("odger") && "R".equals(neu.get("odger").getAsString()), "");
        JsonObject sbpv = extras.getAsJsonObject("sbpv_garden");
        c.check("Odger is a known RARE Garden visitor (Farming page)", sbpv.getAsJsonObject("visitors").has("odger")
                && sbpv.getAsJsonObject("visitors").get("odger").getAsString().startsWith("R") && sbpv.getAsJsonArray("visitor_order").toString().contains("\"odger\""), "");

        JsonObject eggs = resource("/assets/killer560smod/egg_locations.json");
        // (15, 75, -290) and (4, 148, 88) were spots of the islands before their rebuild.
        c.check("none of the old egg spots for the rebuilt Gold Mine and Deep Caverns, the other islands keep theirs",
                !String.valueOf(eggs.get("GOLD_MINES")).contains("[15.0,75.0,-290.0]") && !String.valueOf(eggs.get("DEEP_CAVERNS")).contains("[4.0,148.0,88.0]")
                        && eggs.has("THE_PARK") && eggs.has("HUB"), eggs.keySet().toString());
    }
}
