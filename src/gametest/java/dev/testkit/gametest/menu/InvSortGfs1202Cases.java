package dev.testkit.gametest.menu;

import com.google.gson.JsonObject;
import dev.testkit.gametest.LogTap;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;

import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Inventory Sorter Fetch Missing From Sacks in stages (invsort-gfs-1202, killer560 12-02: "1 second of spacing for get from
 * sacks ... it gets 5 pearls because you only have 11 in storage. Then it gets everything from storage, then after storage it
 * would get 5 super boom"). Every case reads the order of the commands on the server wire, the wall-clock gap of the /gfs
 * (polled every tick, so a real 1000 ms reads 950+) and the exact final inventory:
 * <ul>
 *   <li>stage: 16 pearls wanted, 11 remembered in Ender Chest 1, 5 superboom wanted: /gfs ender_pearl 5, /enderchest 1, /gfs superboom_tnt 5.</li>
 *   <li>stale: the page remembers 11 pearls but holds 4: the early 5, then the real recount asks 7 (never 16 in all).</li>
 *   <li>stale-empty: the page remembers all 16 pearls and holds none: no /gfs before storage, one /gfs ender_pearl 16 after.</li>
 *   <li>unknown: the dump page's contents are unknown, so nothing is taken from it: the /gfs goes before /enderchest 2.</li>
 *   <li>full: a full inventory is told "Your inventory is full!" and ends the run with the item named missing.</li>
 *   <li>refuse: the first /gfs is refused (cooldown): it is sent again, the total is exact.</li>
 *   <li>player: his own /gfs a moment before the run: the sorter's first is refused by the server and goes again, exact.</li>
 * </ul>
 */
final class InvSortGfs1202Cases {

    private static final String ISC = "invsort.InventorySorterConfig";
    private static final String EXEC = "invsort.InventorySorterExecutor";
    private static final String PEARL = "minecraft:ender_pearl[custom_data={id:\"ENDER_PEARL\"}]";
    private static final String TNT = "minecraft:tnt[custom_data={id:\"SUPERBOOM_TNT\"}]";
    private static final String COOLDOWN = "Command Failed: This command is on cooldown! Try again in about a second!";

    private InvSortGfs1202Cases() {
    }

    static void register(Session s) {
        for (String mode : new String[]{"stage", "stale", "stale-empty", "unknown", "full", "refuse", "player"}) {
            MenuSuite.test(s, "1202-invsort-gfs-" + mode, c -> body(c, mode));
        }
    }

    private static ItemStack stack(Item item, String id, int n) {
        ItemStack st = new ItemStack(item, n);
        CompoundTag t = new CompoundTag();
        t.putString("id", id);
        st.set(DataComponents.CUSTOM_DATA, CustomData.of(t));
        return st;
    }

    private static int count(Session c, Item item) throws Exception {
        return c.onClient(mc -> {
            int n = 0;
            for (int i = 0; i < 36; i++) {
                ItemStack st = mc.player.getInventory().getItem(i);
                if (st.is(item)) {
                    n += st.getCount();
                }
            }
            return n;
        });
    }

    private static boolean running(Session c) throws Exception {
        return c.onClient(mc -> (Boolean) Mod.staticCall(EXEC, "isRunning"));
    }

    private static void body(Session c, String mode) throws Exception {
        MenuKit.reset(c);
        InventoryCases.clearInv(c);
        if (!MenuKit.cheat()) {
            c.skipLegit("legit jar: the sorter is cheat-only");
            return;
        }
        // What the page remembers (cache) and what it really holds (live), as ender pearl count; TNT never in storage.
        int remembered = switch (mode) {
            case "stage", "stale" -> 11;
            case "stale-empty" -> 16;
            default -> 0;
        };
        int live = mode.equals("stale") ? 4 : mode.equals("stale-empty") ? 0 : remembered;
        boolean dump = mode.equals("unknown");
        boolean wantTnt = mode.equals("stage") || mode.equals("refuse") || mode.equals("player");
        int pearlsWanted = mode.equals("stage") || mode.equals("stale") || mode.equals("stale-empty") ? 16 : 5;
        boolean storage = true; // fetches from storage: sacks only run for such a layout
        Path p = c.onClient(mc -> (Path) Mod.field(ISC, "CONFIG_PATH"));
        byte[] old = c.onClient(mc -> {
            try {
                return java.nio.file.Files.exists(p) ? java.nio.file.Files.readAllBytes(p) : null;
            } catch (java.io.IOException e) {
                throw new AssertionError(e);
            }
        });
        try {
            c.ctx().runOnClient(mc -> {
                Mod.call(Mod.cfg(ISC), "setTicksBetweenMoves", 2);
                Mod.call(Mod.cfg(ISC), "setRandomExtraTicks", 0);
                Mod.call(Mod.cfg(ISC), "setInstant", false);
                Mod.call(Mod.cfg(ISC), "setFetchSacks", true);
                Mod.setField("util.SackCommands", "dead", false);
            });
            c.hx().sidebar("SKYBLOCK", "Hx gfs line");
            c.waitUntil("a Skyblock sidebar", mc -> (Boolean) Mod.staticCall("util.SkyblockGate", "isOnSkyblock"), 120);
            c.hx().stub(null, "enderchest", "backpack", "gfs");
            c.hx().give(8, "minecraft:nether_star[custom_data={id:\"SKYBLOCK_MENU\"}]");
            if (mode.equals("full")) {
                for (int i = 0; i < 36; i++) {
                    if (i != 8) {
                        c.hx().give(i, "minecraft:dirt");
                    }
                }
            } else {
                c.hx().give(0, "minecraft:emerald");
            }
            if (dump) {
                c.hx().give(1, "minecraft:dirt");
            }
            c.waitUntil("the items", mc -> mc.player.getInventory().getItem(8).is(Items.NETHER_STAR)
                    && (mode.equals("full") ? mc.player.getInventory().getItem(35).is(Items.DIRT)
                    : mc.player.getInventory().getItem(0).is(Items.EMERALD)), 80);
            String key = c.onClient(mc -> (String) Mod.staticCall("storageoverlay.StorageOverlayFeature", "storageKeyForTitle",
                    "Ender Chest (1/9)"));
            int rem = remembered;
            c.ctx().runOnClient(mc -> {
                List<ItemStack> page = new ArrayList<>();
                for (int i = 0; i < 45; i++) {
                    page.add(ItemStack.EMPTY);
                }
                if (rem > 0) {
                    page.set(10, stack(Items.ENDER_PEARL, "ENDER_PEARL", rem));
                }
                Mod.call(Mod.staticCall("storageoverlay.StorageOverlayCache", "getInstance"), "put", key, page);
            });
            Map<Integer, String> wants = new LinkedHashMap<>();
            Map<Integer, Integer> counts = new LinkedHashMap<>();
            if (!mode.equals("full")) {
                wants.put(0, "EMERALD");
                counts.put(0, 1);
            }
            wants.put(3, "ENDER_PEARL");
            counts.put(3, pearlsWanted);
            if (wantTnt) {
                wants.put(4, "SUPERBOOM_TNT");
                counts.put(4, 5);
            }
            String dumpPage = dump ? "enderchest_2" : null;
            Object layout = c.onClient(mc -> {
                try {
                    return Mod.cls("invsort.InventoryLayout").getConstructor(String.class, Map.class, Map.class, Map.class,
                            Set.class, boolean.class, String.class, int.class, Map.class)
                            .newInstance("hx-1202-gfs", wants, Map.of(), Map.of(), Set.of(), storage, dumpPage, 0, counts);
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError(e);
                }
            });
            long mark = LogTap.mark();
            long since = c.hx().head();
            long playerGfsAt = 0;
            if (mode.equals("player")) {
                // His own /gfs and a stray sack line a moment before the run: the sorter never counts either as its own.
                c.ctx().runOnClient(mc -> mc.player.connection.sendCommand("gfs ender_pearl 1"));
                playerGfsAt = System.currentTimeMillis();
                c.hx().chat("Moved 9 Ender Pearl from your Sacks to your inventory.");
            }
            c.check(c.onClient(mc -> (Boolean) Mod.staticCall(EXEC, "start", layout)), "start returned false");
            boolean opened = false;
            int handled = mode.equals("player") ? 1 : 0; // the first /gfs of the list is his own
            final long playerGfsAtF = playerGfsAt;
            long lastGfsAt = playerGfsAt;
            List<Long> times = new ArrayList<>();
            String pageNo = dump ? "2" : "1";
            for (int i = 0; i < 1500 && running(c); i++) {
                c.ctx().waitTicks(1);
                List<String> cmds = c.hx().commands(since);
                if (!opened && cmds.stream().anyMatch(x -> x.startsWith("enderchest " + pageNo))) {
                    JsonObject a = new JsonObject();
                    a.addProperty("title", "Ender Chest (" + pageNo + "/9)");
                    a.addProperty("rows", 6);
                    a.addProperty("script", "storage");
                    JsonObject slots = new JsonObject();
                    slots.addProperty("0", "minecraft:black_stained_glass_pane");
                    if (live > 0) {
                        slots.addProperty("10", PEARL + "*" + live);
                    }
                    a.add("slots", slots);
                    c.hx().call("menu.open", a);
                    opened = true;
                }
                List<String> gfs = cmds.stream().filter(x -> x.startsWith("gfs ")).toList();
                while (handled < gfs.size()) {
                    String g = gfs.get(handled++);
                    long now = System.currentTimeMillis();
                    times.add(now);
                    boolean refuse = now - lastGfsAt < 950 || mode.equals("refuse") && times.size() == 1;
                    lastGfsAt = now;
                    if (refuse) {
                        c.hx().chat(COOLDOWN);
                        continue;
                    }
                    String[] parts = g.split(" ");
                    int n = Integer.parseInt(parts[2]);
                    boolean pearl = parts[1].equals("ender_pearl");
                    if (mode.equals("full")) {
                        c.hx().chat("Your inventory is full!");
                        continue;
                    }
                    c.hx().call("give", "slot", 20 + handled, "stack", pearl ? PEARL : TNT, "count", n);
                    c.ctx().waitTicks(2);
                    c.hx().chat("Moved " + n + (pearl ? " Ender Pearl" : " Superboom TNT") + " from your Sacks to your inventory.");
                }
            }
            c.check(!running(c), "the sorter never finished");
            List<String> cmds = c.hx().commands(since);
            List<String> sent = cmds.stream().filter(x -> x.startsWith("gfs ") || x.startsWith("enderchest ")).toList();
            c.note(mode + ": commands " + sent + " gfs times " + times);
            c.check(!mode.equals("full") || count(c, Items.ENDER_PEARL) == 0, "pearls in a full inventory");
            for (int k = 1; k < times.size(); k++) {
                c.check(times.get(k) - times.get(k - 1) >= 950, "two /gfs only " + (times.get(k) - times.get(k - 1))
                        + " ms apart: " + times);
            }
            List<String> g = sent.stream().filter(x -> x.startsWith("gfs ")).skip(mode.equals("player") ? 1 : 0).toList();
            switch (mode) {
                case "stage" -> {
                    c.check(sent.equals(List.of("gfs ender_pearl 5", "enderchest 1", "gfs superboom_tnt 5")),
                            "want pearl 5, storage, superboom 5 in that order: " + sent);
                    c.check(count(c, Items.ENDER_PEARL) == 16 && count(c, Items.TNT) == 5,
                            "inventory " + count(c, Items.ENDER_PEARL) + " pearls " + count(c, Items.TNT) + " tnt, want exactly 16 and 5");
                }
                case "stale" -> {
                    c.check(sent.equals(List.of("gfs ender_pearl 5", "enderchest 1", "gfs ender_pearl 7")),
                            "want the early 5, storage, then the recount 7: " + sent);
                    c.check(count(c, Items.ENDER_PEARL) == 16, "pearls " + count(c, Items.ENDER_PEARL) + ", want exactly 16");
                }
                case "stale-empty" -> {
                    c.check(sent.equals(List.of("enderchest 1", "gfs ender_pearl 16")),
                            "memory said all 16 are in storage: nothing before it, 16 after: " + sent);
                    c.check(count(c, Items.ENDER_PEARL) == 16, "pearls " + count(c, Items.ENDER_PEARL) + ", want exactly 16");
                }
                case "unknown" -> {
                    c.check(sent.equals(List.of("gfs ender_pearl 5", "enderchest 2")), "want the /gfs before the dump visit: " + sent);
                    c.check(count(c, Items.ENDER_PEARL) == 5, "pearls " + count(c, Items.ENDER_PEARL) + ", want 5");
                    c.check(count(c, Items.DIRT) == 0, "the dirt was not put away: " + count(c, Items.DIRT));
                }
                case "full" -> {
                    c.check(g.equals(List.of("gfs ender_pearl 5")), "one /gfs, then the run ends on 'inventory is full': " + g);
                    c.check(LogTap.since(mark).stream().anyMatch(l -> l.contains("/gfs ENDER_PEARL 5") && l.contains("full true")),
                            "the full-inventory reply was not seen");
                }
                case "refuse" -> {
                    c.check(sent.equals(List.of("gfs ender_pearl 5", "gfs ender_pearl 5", "gfs superboom_tnt 5")),
                            "want the refused /gfs sent again: " + sent);
                    c.check(count(c, Items.ENDER_PEARL) == 5 && count(c, Items.TNT) == 5,
                            "pearls " + count(c, Items.ENDER_PEARL) + " tnt " + count(c, Items.TNT) + ", want 5 and 5");
                }
                default -> {
                    c.check(g.size() >= 1 && g.get(0).equals("gfs ender_pearl 5") && times.get(0) - playerGfsAtF >= 950,
                            "his /gfs right before: the sorter's first waits a second behind it: " + sent + " " + times + " his " + playerGfsAtF);
                    c.check(count(c, Items.ENDER_PEARL) == 5, "pearls " + count(c, Items.ENDER_PEARL) + ", want 5");
                }
            }
        } finally {
            if (running(c)) {
                c.ctx().runOnClient(mc -> Mod.staticCall(EXEC, "requestStop"));
            }
            c.hx().sidebarClear();
            MenuKit.reset(c);
            c.ctx().runOnClient(mc -> {
                try {
                    if (old == null) {
                        java.nio.file.Files.deleteIfExists(p);
                    } else {
                        java.nio.file.Files.write(p, old);
                    }
                } catch (java.io.IOException e) {
                    throw new AssertionError(e);
                }
                Mod.staticCall(ISC, "load");
                Mod.setField("util.SackCommands", "dead", false);
            });
            InventoryCases.clearInv(c);
        }
    }
}
