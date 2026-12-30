package dev.testkit.gametest.menu;

import com.google.gson.JsonObject;

import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** The Trades menu writes the stack count on a name ("Zap Rune I x1"): Auto Sell must still know the item. */
final class RuneCount1230Cases {

    private RuneCount1230Cases() {
    }

    static void register(Session s) {
        MenuSuite.test(s, "1230-menu-autosell-rune-count", RuneCount1230Cases::run);
    }

    private static String item(String id, String name) {
        String data = id == null ? "" : "custom_data={id:\"" + id + "\"},";
        return "minecraft:paper[" + data + "custom_name={text:\"" + name + "\"}]";
    }

    @SuppressWarnings("unchecked")
    private static void run(Session c) throws Exception {
        MenuKit.reset(c);
        InventoryCases.clearInv(c);
        if (!MenuKit.cheat()) {
            c.skipLegit("legit jar: Auto Sell does not exist - nothing to check");
            return;
        }
        Path file = c.onClient(mc -> (Path) Mod.staticCall("util.ModPaths", "config", "killer560smod-autosell.json"));
        String saved = Files.exists(file) ? Files.readString(file) : null;
        try {
            Files.createDirectories(file.getParent());
            // Entries as the old mod saved them from the Trades menu, one of them beside its plain spelling.
            Files.writeString(file, "{\"enabled\":true,\"screenTitlePattern\":\"(?i).*sell.*\","
                    + "\"sellIdentities\":[\"SNOW_RUNE_I\",\"SNOW_RUNE_I_X1\",\"HOT_RUNE_I_X1\",\"ZAP_RUNE_I\","
                    + "\"LAVA_RUNE_I\",\"GEM_RUNE_I\",\"COBBLESTONE\",\"TEST_CORE_X2\"],"
                    + "\"neverSellIdentities\":[\"LAVA_RUNE_I_X2\",\"GEM_RUNE_I\"]}");
            c.ctx().runOnClient(mc -> Mod.staticCall("autosell.AutoSellConfig", "load"));
            Object cfg = c.onClient(mc -> Mod.cfg("autosell.AutoSellConfig"));
            List<String> sell = c.onClient(mc -> new ArrayList<>((Set<String>) Mod.call(cfg, "getSellIdentities")));
            List<String> never = c.onClient(mc -> new ArrayList<>((Set<String>) Mod.call(cfg, "getNeverSellIdentities")));

            // Slots 0-4 must sell, 5-8 must stay.
            String[] stacks = {
                    item("RUNE", "◆ Zap Rune I x1"),
                    item("RUNE", "◆ Hot Rune I"),
                    item("RUNE", "◆ Snow Rune I x3"),
                    item(null, "Cobblestone x64"),
                    item("TEST_CORE_X2", "Test Core"),
                    item("RUNE", "◆ Lava Rune I x1"),
                    item("RUNE", "◆ Gem Rune I x1"),
                    item("RUNE", "◆ Blood Rune I x1"),
                    item("TEST_CORE", "Test Core")};
            for (int i = 0; i < stacks.length; i++) {
                c.hx().call("give", "slot", i, "stack", stacks[i]);
            }
            JsonObject shop = MenuKit.menu("menus.sell");
            shop.addProperty("title", "Trades");
            MenuKit.show(c, shop);
            MenuKit.awaitScreen(c, "Trades", 100);
            MenuKit.awaitEvent(c, "sell.sold", 200);
            c.waitUntil("Auto Sell to finish", mc -> !(Boolean) Mod.staticCall("autosell.AutoSellFeature", "isRunning"), 400);
            c.ctx().waitTicks(10);
            List<Integer> left = c.onClient(mc -> {
                List<Integer> held = new ArrayList<>();
                for (int i = 0; i < 9; i++) {
                    if (!mc.player.getInventory().getItem(i).isEmpty()) {
                        held.add(i);
                    }
                }
                return held;
            });
            c.check(left.equals(List.of(5, 6, 7, 8)), "slots still held " + left + ", expected 5-8; sell " + sell + " never " + never);
            c.check(sell.equals(List.of("SNOW_RUNE_I", "HOT_RUNE_I", "ZAP_RUNE_I", "LAVA_RUNE_I", "GEM_RUNE_I", "COBBLESTONE",
                    "TEST_CORE_X2")), "sell list after load " + sell);
            c.check(never.equals(List.of("LAVA_RUNE_I", "GEM_RUNE_I")), "never-sell list after load " + never);
            c.note("Trades: counted names sold, never-sell and unlisted kept; lists " + sell + " / " + never);
        } finally {
            if (saved == null) {
                Files.deleteIfExists(file);
            } else {
                Files.writeString(file, saved);
            }
            c.ctx().runOnClient(mc -> Mod.staticCall("autosell.AutoSellConfig", "load"));
            MenuKit.reset(c);
            InventoryCases.clearInv(c);
        }
    }
}
