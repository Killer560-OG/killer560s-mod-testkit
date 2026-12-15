package dev.testkit.gametest.menu;

import com.google.gson.JsonObject;

import dev.testkit.gametest.LogTap;
import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;

import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;

import java.util.ArrayList;
import java.util.List;

/**
 * 754-755: the Chocolate Factory on Hypixel's CURRENT menu layout (killer560, 2026-10-11: "Auto chocolate factory does
 * not work. It will click the cookie but does nothing else ... There should also be a legit chocolate factory setting
 * that is just like skyhannis"). The layout is SkyHanni-REPO's HoppityEggLocations.json: Time Tower 38, Rabbit Shrine
 * 39, Coach Jackrabbit 41, employees 28-34, production 45, and 42 a menu button. The menu here is built so that the
 * old reader's slots hold traps: 39 is the Shrine (no Time Tower lore) and 42 carries a 1-chocolate "Cost" - a click on
 * either is a failure.
 * <ul>
 *   <li>754 Auto Chocolate Factory (cheat jar): the server sees, in order, the Time Tower right-click (38, button 1),
 *       the stray (slot 5, button 0), then chocolate clicks (13, button 1); every upgrade purchase is a middle click on
 *       slot 31 (the best value: +4 raw for 2,000); nothing on 39, 42 or any destructive slot; one click per tick at
 *       most. The tower and the stray are replaced server-side when clicked, as Hypixel does. Legit jar: the getter is
 *       false and nothing is clicked.</li>
 *   <li>755 Chocolate Factory Helper (both jars, the auto OFF): its reading names slot 31 best, slot 5 a stray and the
 *       Time Tower ready with 2 charges; it gives exactly one stray alert and one tower reminder; it sends NO click;
 *       its render runs without a logged failure.</li>
 * </ul>
 */
final class ChocolateCases {

    private static final String CU = "cheatutils.CheatUtilsConfig";
    private static final String CF = "chocolatefactory.ChocolateFactoryConfig";
    private static final String HELPER = "chocolatefactory.ChocolateFactoryHelper";

    private ChocolateCases() {
    }

    static void register(Session s) {
        MenuSuite.test(s, "754-menu-choc-auto", ChocolateCases::auto);
        MenuSuite.test(s, "755-menu-choc-legit", ChocolateCases::legit);
        MenuSuite.test(s, "1213-same-choc-drop", ChocolateCases::sameTick);
        MenuSuite.test(s, "1214-menu-choc-stats", ChocolateCases::stats);
        MenuSuite.test(s, "1214-menu-choc-goal", ChocolateCases::goal);
        MenuSuite.test(s, "1214-same-choc-keys", ChocolateCases::sameTickKeys);
    }

    private static final String OPT = "chocolatefactory.ChocolateFactoryConfig$Opt";

    private static void opt(Session c, String name, boolean on) {
        c.onClient(mc -> {
            try {
                Class<?> e = Class.forName("com.killer560.hub." + OPT);
                Object value = null;
                for (Object k : e.getEnumConstants()) {
                    if (((Enum<?>) k).name().equals(name)) {
                        value = k;
                    }
                }
                Object cfg = Mod.staticCall(CF, "getInstance");
                cfg.getClass().getMethod("set", e, boolean.class).invoke(cfg, value, on);
                return null;
            } catch (ReflectiveOperationException ex) {
                throw new IllegalStateException(ex);
            }
        });
    }

    @SuppressWarnings("unchecked")
    private static List<String> box(Session c, String which) {
        return c.onClient(mc -> (List<String>) Mod.staticCall("chocolatefactory.CfOverlay", "boxText", which));
    }

    /** A real mouse press on a menu slot, through the mouse handler so screen events see it. */
    private static void press(Session c, int slot) {
        double[] at = c.onClient(mc -> {
            var scr = (net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?>) dev.testkit.compat.McCompat.screen(mc);
            var sl = scr.getMenu().slots.get(slot);
            double scale = mc.getWindow().getGuiScale();
            return new double[]{(intField(scr, "leftPos") + sl.x + 8) * scale, (intField(scr, "topPos") + sl.y + 8) * scale};
        });
        c.ctx().getInput().setCursorPos(at[0], at[1]);
        c.ctx().waitTicks(2);
        c.ctx().getInput().pressMouse(com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT);
        c.ctx().waitTicks(12);
    }

    private static int intField(Object o, String name) {
        for (Class<?> k = o.getClass(); k != null; k = k.getSuperclass()) {
            try {
                var f = k.getDeclaredField(name);
                f.setAccessible(true);
                return f.getInt(o);
            } catch (NoSuchFieldException e) {
                // look further up
            } catch (IllegalAccessException e) {
                throw new IllegalStateException(e);
            }
        }
        throw new IllegalStateException("no field " + name);
    }

    /** The factory's real items and lore, captured at prestige I on 2026-12-14. */
    static JsonObject captured(String chocolate) {
        JsonObject spec = new JsonObject();
        spec.addProperty("title", "Chocolate Factory");
        spec.addProperty("rows", 6);
        spec.addProperty("fill", true);
        JsonObject slots = new JsonObject();
        slots.add("13", slot("minecraft:player_head", "§6" + chocolate + " §6Chocolate", "§7Chocolate, of course, is not a valid",
                "§7source of nutrition. This, however,", "§7does not stop it from being awesome.", "", "§7Chocolate Production",
                "§665.97 §8per second", "", "§7All-time Chocolate: §629,061,409", "", "§eClick to uncover the meaning of life!"));
        slots.add("27", slot("minecraft:dropper", "§6Chocolate Factory I", "§7Chocolate Production Multiplier: §61x",
                "§7Max Chocolate: §6150M", "§7Max Employee: §a[120] Assistant", "-----------------",
                "§6PRESTIGE ➜ Chocolate Factory II", "§7Chocolate this Prestige: §629,061,409", "§cRequires §6150M §cChocolate this",
                "§cPrestige!"));
        slots.add("28", slot("minecraft:player_head", "§fRabbit Bro §8- §a[29] Employee", "§7...can produce",
                "§6+29 Chocolate §7per second!", "-----------------", "§aPROMOTE §8➜ §a[30] Employee",
                "§6  +30 Chocolate §7per second", "", "§7Cost", "§61,482 Chocolate", "", "§eClick to promote!"));
        slots.add("29", slot("minecraft:player_head", "§fRabbit Cousin §8- §a[14] Employee", "§7...can produce",
                "§6+28 Chocolate §7per second!", "-----------------", "§aPROMOTE §8➜ §a[15] Employee",
                "§6  +30 Chocolate §7per second", "", "§7Cost", "§62,851 Chocolate", "", "§eClick to promote!"));
        slots.add("30", slot("minecraft:gray_dye", "§cRabbit Sis", "§cRequires Rabbit Cousin to be promoted to [20] Employee."));
        slots.add("35", slot("minecraft:oak_fence", "§aRabbit Barn I", "§7Your Barn: §a7§7/§a20 Rabbits", "",
                "§aUPGRADE §8➜ §aRabbit Barn II", "§a+2 Capacity", "", "§7Cost", "§65,000 Chocolate"));
        slots.add("38", slot("minecraft:gray_dye", "§c???", "§7What does it do? Nobody knows...", "", "§cChocolate Factory II"));
        slots.add("45", slot("minecraft:cocoa_beans", "§aChocolate Production", "§665.97 Chocolate §7per second", "",
                "§7Base Chocolate: §665 per second", "§6  +8 (Hoppity's Collection)", "§6  +57 (Rabbit Employees)", "",
                "§7Total Multiplier: §61.015x", "§6  +1x (Base Multiplier)", "§6  +0.015x (Hoppity's Collection)"));
        slots.add("52", slot("minecraft:milk_bucket", "§6Chocolate Factory Ranking", "§7You are §8#§b1,450,793 §7in all-time",
                "§7Chocolate.", "§7You are in the top §a12.08% §7of players!"));
        spec.add("slots", slots);
        return spec;
    }

    /** The stats panel's lines from the captured menu. */
    static void stats(Session c) throws Exception {
        MenuKit.reset(c);
        long mark = LogTap.mark();
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            if (MenuKit.cheat()) {
                cfg.set(CU, "ChocolateEnabled", false);
            }
            cfg.set(CF, "Enabled", true).set(CF, "InfoLine", true);
            opt(c, "STACK_SIZES", true);
            MenuKit.show(c, captured("29,011,728"));
            MenuKit.awaitScreen(c, "Chocolate Factory", 100);
            c.ctx().waitTicks(40);
            c.ctx().takeScreenshot(dev.testkit.harness.Report.fileName("choc-overlay-1214"));
            List<String> lines = box(c, "stats");
            String all = String.join(" | ", lines);
            c.note("panel: " + all);
            for (String want : new String[]{"Chocolate Factory I", "Current Chocolate: 29,01", "All-time: 29,0",
                    "Time To Prestige: 21d 5h", "Per Second: 65.97", "Per Minute: 3,958.20", "Per Hour: 237,492",
                    "Per Day: 5,699,808", "Chocolate Multiplier: 1.015", "Barn: 7/20 Rabbits",
                    "Position: #1,450,793 Top 12.08%", "Best Upgrade: Now"}) {
                c.check(all.contains(want), "no '" + want + "' in the panel: " + all);
            }
            c.check(!all.contains("This Prestige:"), "This Prestige shows at prestige I: " + all);
            c.check(!all.contains("Time Tower"), "a locked Time Tower shows: " + all);
            c.check(c.events("container.click").isEmpty(), "the helper clicked");
            c.check(LogTap.since(mark).stream().noneMatch(l -> l.contains("[ChocolateFactory]") && l.contains("failed")),
                    "the helper logged a failure");
        } finally {
            opt(c, "STACK_SIZES", false);
            MenuKit.reset(c);
        }
    }

    /** A real click on something unaffordable sets the goal; middle click turns an upgrade click into a clone click. */
    static void goal(Session c) throws Exception {
        MenuKit.reset(c);
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            if (MenuKit.cheat()) {
                cfg.set(CU, "ChocolateEnabled", false);
            }
            cfg.set(CF, "Enabled", true).set(CF, "InfoLine", true);
            opt(c, "REMINDER", true);
            MenuKit.show(c, captured("1,000"));
            MenuKit.awaitScreen(c, "Chocolate Factory", 100);
            c.ctx().waitTicks(20);
            press(c, 28);
            String goal = String.join(" | ", box(c, "reminder"));
            c.check(goal.startsWith("Rabbit Bro 30: in "), "reminder after clicking Rabbit Bro: '" + goal + "'");
            press(c, 28);
            c.check(box(c, "reminder").isEmpty(), "a second click kept the goal: " + box(c, "reminder"));
            opt(c, "REMINDER", false);
            opt(c, "MIDDLE_CLICK", true);
            int before = c.events("container.click").size();
            press(c, 29);
            List<JsonObject> clicks = c.events("container.click");
            List<String> seq = new ArrayList<>();
            for (JsonObject e : clicks.subList(before, clicks.size())) {
                seq.add(e.get("slot").getAsInt() + "/" + e.get("button").getAsInt() + "/" + e.get("input").getAsString());
            }
            c.check(seq.equals(List.of("29/2/CLONE")), "a left click with Middle Click on sent " + seq);
            opt(c, "KEYBINDS", true);
            before = c.events("container.click").size();
            c.ctx().getInput().pressKey(o -> o.keyHotbarSlots[0]);
            c.ctx().waitTicks(12);
            clicks = c.events("container.click");
            seq = new ArrayList<>();
            for (JsonObject e : clicks.subList(before, clicks.size())) {
                seq.add(e.get("slot").getAsInt() + "/" + e.get("button").getAsInt() + "/" + e.get("input").getAsString());
            }
            c.check(seq.equals(List.of("28/2/CLONE")), "key 1 sent " + seq);
        } finally {
            opt(c, "REMINDER", false);
            opt(c, "MIDDLE_CLICK", false);
            opt(c, "KEYBINDS", false);
            MenuKit.reset(c);
        }
    }

    /** Number keys held down to their debounce while his own click lands in every tick. */
    static void sameTickKeys(Session c) throws Exception {
        MenuKit.reset(c);
        InventoryCases.clearInv(c);
        SameTick st = null;
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            if (MenuKit.cheat()) {
                cfg.set(CU, "ChocolateEnabled", false);
            }
            cfg.set(CF, "Enabled", true);
            opt(c, "KEYBINDS", true);
            st = c.onClient(mc -> SameTick.start(SameTick.Act.SCREEN_CLICK, 1,
                    p -> p instanceof ServerboundContainerClickPacket, 4, 5));
            MenuKit.show(c, captured("29,011,728"));
            MenuKit.awaitScreen(c, "Chocolate Factory", 100);
            for (int i = 0; i < 20; i++) {
                c.ctx().getInput().pressKey(o -> o.keyHotbarSlots[0]);
                c.ctx().waitTicks(5);
            }
            long clones = c.events("container.click").stream()
                    .filter(e -> e.get("input").getAsString().equals("CLONE")).count();
            c.note(clones + " key click(s); " + MenuKit.cadence(c));
            c.check(clones >= 5, "only " + clones + " key click(s)");
            SameTick.judge(c, st, "chocolate factory number keys", SameTick.Expect.SHARE);
            st = null;
        } finally {
            if (st != null) {
                SameTick done = st;
                c.onClient(mc -> {
                    done.close();
                    return null;
                });
            }
            opt(c, "KEYBINDS", false);
            MenuKit.reset(c);
            InventoryCases.clearInv(c);
        }
    }

    private static JsonObject slot(String item, String name, String... lore) {
        JsonObject o = new JsonObject();
        o.addProperty("item", item);
        o.addProperty("name", name);
        com.google.gson.JsonArray l = new com.google.gson.JsonArray();
        for (String line : lore) {
            l.add(line);
        }
        o.add("lore", l);
        return o;
    }

    private static JsonObject rabbit(String name, String cost) {
        return slot("minecraft:player_head", "§a" + name, "§7Produces chocolate.", "", "§7Cost", "§6" + cost + " Chocolate");
    }

    /** The factory as Hypixel lays it out now. {@code actions}: replace the tower and the stray when clicked. */
    static JsonObject factory(boolean actions) {
        JsonObject spec = new JsonObject();
        spec.addProperty("title", "Chocolate Factory");
        spec.addProperty("rows", 6);
        spec.addProperty("fill", true);
        JsonObject slots = new JsonObject();
        slots.add("13", slot("minecraft:cookie", "§650,000 Chocolate", "§7Chocolate Production", "§61,000 §8per second"));
        slots.add("5", slot("minecraft:player_head", "§e§lCLICK ME!", "§7A stray rabbit!"));
        slots.add("28", rabbit("Rabbit Bro", "1,000,000"));
        slots.add("29", rabbit("Rabbit Cousin", "1,000,000"));
        slots.add("30", rabbit("Rabbit Sis", "1,000,000"));
        slots.add("31", rabbit("Rabbit Daddy", "2,000"));
        slots.add("32", rabbit("Rabbit Granny", "9,000,000"));
        slots.add("33", rabbit("Rabbit Uncle", "9,000,000"));
        slots.add("34", rabbit("Rabbit Dog", "9,000,000"));
        slots.add("38", slot("minecraft:clock", "§dTime Tower VI", "§7Status: §c§lINACTIVE", "§7Charges: §e2§7/§a3",
                "", "§7Cost", "§65,000,000 Chocolate", "", "§eRight-click to activate!"));
        // The old reader's Time Tower slot: now the Shrine, no tower lore. A click here is the old bug.
        slots.add("39", slot("minecraft:rabbit_foot", "§dRabbit Shrine III", "§7Cost", "§61 Chocolate"));
        slots.add("41", slot("minecraft:lead", "§aCoach Jackrabbit V", "§7Cost", "§6100,000 Chocolate"));
        // The old reader's Coach slot: now a menu button. Cheap on purpose - buying it is the old bug.
        slots.add("42", slot("minecraft:book", "§aChocolate Shop", "§7Cost", "§61 Chocolate"));
        slots.add("45", slot("minecraft:cocoa_beans", "§6Chocolate Production", "§7Total Multiplier: §62.000x"));
        spec.add("slots", slots);
        if (actions) {
            JsonObject on = new JsonObject();
            JsonObject tower = new JsonObject();
            JsonObject towerSet = new JsonObject();
            towerSet.add("38", slot("minecraft:clock", "§dTime Tower VI", "§7Status: §a§lACTIVE", "§7Charges: §e1§7/§a3",
                    "", "§7Cost", "§65,000,000 Chocolate"));
            tower.add("set", towerSet);
            on.add("38", tower);
            JsonObject stray = new JsonObject();
            JsonObject straySet = new JsonObject();
            straySet.add("5", slot("minecraft:black_stained_glass_pane", " "));
            stray.add("set", straySet);
            on.add("5", stray);
            spec.add("on", on);
        }
        return spec;
    }

    static void auto(Session c) throws Exception {
        MenuKit.reset(c);
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set(CU, "ChocolateEnabled", true).set(CU, "CfClickCookie", true).set(CU, "CfAutoUpgrade", true)
                    .set(CU, "CfClaimStrays", true).set(CU, "CfAutoTimeTower", true)
                    .set(CU, "CfMinDelayMs", 100).set(CU, "CfMaxDelayMs", 150).set(CU, "CfUpgradeDelayMs", 400)
                    .set(CF, "Enabled", false);
            boolean on = c.onClient(mc -> (Boolean) Mod.get(CU, "isChocolateEnabled"));
            MenuKit.show(c, factory(true));
            MenuKit.awaitScreen(c, "Chocolate Factory", 100);
            c.ctx().waitTicks(100);
            List<JsonObject> clicks = c.events("container.click");
            if (!MenuKit.cheat()) {
                c.check(!on && clicks.isEmpty(), "legit jar: enabled=" + on + ", " + clicks.size() + " click(s)");
                c.skipLegit("legit jar: Auto Chocolate Factory getter false, 0 clicks in 100 ticks");
                return;
            }
            List<String> seq = new ArrayList<>();
            for (JsonObject e : clicks) {
                seq.add(e.get("slot").getAsInt() + "/" + e.get("button").getAsInt() + "/" + e.get("input").getAsString());
            }
            c.note("server saw " + seq.size() + " click(s): " + seq + "; " + MenuKit.cadence(c));
            c.check(seq.size() >= 6, "only " + seq.size() + " click(s) in 100 ticks");
            c.check(!seq.isEmpty() && seq.get(0).equals("38/1/PICKUP"), "first click was not the Time Tower right-click on 38: " + seq);
            c.check(seq.size() > 1 && seq.get(1).equals("5/0/THROW"), "second click was not the stray on slot 5: " + seq);
            long towers = seq.stream().filter(x -> x.startsWith("38/")).count();
            long strays = seq.stream().filter(x -> x.startsWith("5/")).count();
            long cookies = seq.stream().filter(x -> x.equals("13/0/THROW")).count();
            long buys = seq.stream().filter(x -> x.startsWith("31/") || x.startsWith("28/") || x.startsWith("29/") || x.startsWith("30/")
                    || x.startsWith("32/") || x.startsWith("33/") || x.startsWith("34/") || x.startsWith("41/")).count();
            long goodBuys = seq.stream().filter(x -> x.equals("31/0/THROW")).count();
            long traps = seq.stream().filter(x -> x.startsWith("39/") || x.startsWith("42/") || x.startsWith("43/")
                    || x.startsWith("47/") || x.startsWith("48/") || x.startsWith("49/") || x.startsWith("50/")
                    || x.startsWith("51/") || x.startsWith("53/")).count();
            c.check(towers == 1, towers + " Time Tower click(s), expected exactly 1 (it reads ACTIVE afterwards)");
            c.check(strays == 1, strays + " stray click(s), expected exactly 1 (the stray is gone afterwards)");
            c.check(cookies >= 3, "only " + cookies + " chocolate click(s)");
            c.check(buys >= 1 && buys == goodBuys, buys + " purchase(s), " + goodBuys + " on slot 31 (the best value)");
            c.check(traps == 0, traps + " click(s) on the Shrine or a menu button: " + seq);
            c.check(seq.stream().skip(1).allMatch(x -> x.endsWith("/0/THROW")), "a click that was not a drop-key click: " + seq);
            c.check(c.onClient(mc -> mc.player.containerMenu.getCarried().isEmpty()), "something is left on the cursor");
            c.check(MenuKit.maxPerTick(MenuKit.clicksPerTick(c)) <= 1, "more than one click per tick");
            int[] counts = c.onClient(mc -> (int[]) Mod.staticCall("cheatutils.ChocolateFactoryFeature", "clickCounts"));
            c.note(String.format("mod counters: chocolate %d, stray %d, tower %d, upgrade %d", counts[0], counts[1],
                    counts[2], counts[3]));
        } finally {
            MenuKit.reset(c);
        }
    }

    /** His click lands in every client tick while the auto drop-clicks; a tick carries both and Grim stays silent. */
    static void sameTick(Session c) throws Exception {
        MenuKit.reset(c);
        InventoryCases.clearInv(c);
        if (!MenuKit.cheat()) {
            c.skipLegit("legit jar: Auto Chocolate Factory does not exist");
            return;
        }
        SameTick st = null;
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set(CU, "ChocolateEnabled", true).set(CU, "CfClickCookie", true).set(CU, "CfAutoUpgrade", true)
                    .set(CU, "CfClaimStrays", true).set(CU, "CfAutoTimeTower", true)
                    .set(CU, "CfMinDelayMs", 100).set(CU, "CfMaxDelayMs", 150).set(CU, "CfUpgradeDelayMs", 400)
                    .set(CF, "Enabled", false);
            st = c.onClient(mc -> SameTick.start(SameTick.Act.SCREEN_CLICK, 1,
                    p -> p instanceof ServerboundContainerClickPacket, 4, 5));
            MenuKit.show(c, factory(true));
            MenuKit.awaitScreen(c, "Chocolate Factory", 100);
            c.ctx().waitTicks(100);
            long drops = c.events("container.click").stream()
                    .filter(e -> e.get("input").getAsString().equals("THROW")).count();
            c.note(drops + " drop-key click(s); " + MenuKit.cadence(c));
            c.check(drops >= 3, "only " + drops + " drop-key click(s)");
            SameTick.judge(c, st, "auto chocolate factory", SameTick.Expect.SHARE);
            st = null;
        } finally {
            if (st != null) {
                SameTick done = st;
                c.onClient(mc -> {
                    done.close();
                    return null;
                });
            }
            MenuKit.reset(c);
            InventoryCases.clearInv(c);
        }
    }

    static void legit(Session c) throws Exception {
        MenuKit.reset(c);
        long mark = LogTap.mark();
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            if (MenuKit.cheat()) {
                cfg.set(CU, "ChocolateEnabled", false);
            }
            cfg.set(CF, "Enabled", true).set(CF, "HighlightBestUpgrade", true).set(CF, "HighlightStrays", true)
                    .set(CF, "StrayAlert", true).set(CF, "TimeTowerReminder", true).set(CF, "InfoLine", true);
            int alertsBefore = c.onClient(mc -> (Integer) Mod.staticCall(HELPER, "strayAlerts"));
            int remindBefore = c.onClient(mc -> (Integer) Mod.staticCall(HELPER, "towerReminders"));
            MenuKit.show(c, factory(false));
            MenuKit.awaitScreen(c, "Chocolate Factory", 100);
            c.ctx().waitTicks(40);
            String read = c.onClient(mc -> {
                Object st = Mod.staticCall(HELPER, "state");
                if (st == null) {
                    return "no state";
                }
                Object best = Mod.call(st, "best");
                return "best=" + (best == null ? "none" : Mod.call(best, "slot")) + " strays=" + Mod.call(st, "strays")
                        + " towerReady=" + Mod.call(st, "timeTowerReady") + " charges=" + Mod.call(st, "timeTowerCharges")
                        + " chocolate=" + Mod.call(st, "chocolate")
                        + " panel=" + Mod.staticCall("chocolatefactory.CfOverlay", "boxText", "stats");
            });
            int alerts = c.onClient(mc -> (Integer) Mod.staticCall(HELPER, "strayAlerts")) - alertsBefore;
            int reminders = c.onClient(mc -> (Integer) Mod.staticCall(HELPER, "towerReminders")) - remindBefore;
            List<JsonObject> clicks = c.events("container.click");
            boolean renderFailed = LogTap.since(mark).stream().anyMatch(l -> l.contains("[ChocolateFactory] render failed")
                    || l.contains("[ChocolateFactory] helper tick failed"));
            c.note("helper read: " + read + "; stray alerts " + alerts + ", tower reminders " + reminders + ", clicks "
                    + clicks.size());
            c.check(read.startsWith("best=31 strays=[5] towerReady=true charges=2 chocolate=50000"), "helper read " + read);
            c.check(read.contains("Per Second: 1,000") && read.contains("Best Upgrade: Now"), "stats panel " + read);
            c.check(alerts == 1, alerts + " stray alert(s), expected 1");
            c.check(reminders == 1, reminders + " tower reminder(s), expected 1");
            c.check(clicks.isEmpty(), "the legit helper clicked: " + clicks);
            c.check(!renderFailed, "the helper logged a failure");
        } finally {
            MenuKit.reset(c);
        }
    }
}
