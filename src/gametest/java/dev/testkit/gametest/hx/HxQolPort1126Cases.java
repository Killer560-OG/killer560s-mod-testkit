package dev.testkit.gametest.hx;

import dev.testkit.compat.McCompat;
import dev.testkit.compat.McKeys;
import dev.testkit.gametest.LogTap;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.WireCapture;

import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.AbstractSignEditScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.SignBlockEntity;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * 1126-hx-qol-* (mod branch qol-port-1126, killer560 2026-11-26: "do the recommended."): Calculator, Wiki Lookup, Chat
 * Mention Alert, Reminders and Item Pickup Log, ported from staging-qol-3. Each case asserts the feature ACTED (the
 * answer line, the URL handed to the open hook, the title, the fired reminder, the HUD row) and that a fresh config has
 * every switch OFF.
 */
final class HxQolPort1126Cases {

    private static final String CALC = "qol.CalculatorConfig";
    private static final String CALC_F = "qol.CalculatorFeature";
    private static final String WIKI = "qol.WikiLookupConfig";
    private static final String WIKI_F = "qol.WikiLookupFeature";
    private static final String MENT = "qol.MentionAlertConfig";
    private static final String MENT_F = "qol.MentionAlertFeature";
    private static final String REM = "qol.RemindersConfig";
    private static final String REM_F = "qol.RemindersFeature";
    private static final String PICK = "qol.PickupLogConfig";
    private static final String PICK_F = "qol.PickupLogFeature";

    private HxQolPort1126Cases() {
    }

    static void register(Session s) {
        s.test("1126-hx-qol-calc", HxQolPort1126Cases::calc);
        s.test("1222-hx-calc-factorial", HxQolPort1126Cases::calcForms);
        s.test("1126-hx-qol-wiki", HxQolPort1126Cases::wiki);
        s.test("1126-hx-qol-mention", HxQolPort1126Cases::mention);
        s.test("1126-hx-qol-remind", HxQolPort1126Cases::remind);
        s.test("1126-hx-qol-pickup", HxQolPort1126Cases::pickup);
        s.test("1213-hx-pickup-icon", HxQolPort1126Cases::pickupIcon);
        s.test("1213-hx-pickup-hidename", HxQolPort1126Cases::pickupHideName);
    }

    private static boolean flag(Session c, String cfg, String getter) {
        return c.onClient(mc -> (Boolean) Mod.call(Mod.staticCall(cfg, "getInstance"), getter));
    }

    private static void onSkyblock(Session c) {
        sidebar(c, "template", "hub");
        c.hx().tab(List.of("Area: Hub", "Profile: Test", ""), null, null);
        c.waitUntil("on SkyBlock", mc -> (Boolean) Mod.staticCall("util.SkyblockGate", "isOnSkyblock"), 200);
    }

    private static ItemStack sb(net.minecraft.world.item.Item base, String id, String name, String modifier) {
        ItemStack s = new ItemStack(base);
        CompoundTag tag = new CompoundTag();
        tag.putString("id", id);
        if (modifier != null) {
            tag.putString("modifier", modifier);
        }
        s.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        s.set(DataComponents.CUSTOM_NAME, Component.literal(name));
        return s;
    }

    // ---- Calculator -------------------------------------------------------------------------------------------------

    private static void setSign(Session c, int line, String text) {
        c.ctx().runOnClient(mc -> {
            try {
                java.lang.reflect.Field f = AbstractSignEditScreen.class.getDeclaredField("messages");
                f.setAccessible(true);
                ((String[]) f.get(McCompat.screen(mc)))[line] = text;
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
    }

    private static void calc(Session c) {
        c.check(!flag(c, CALC, "isEnabled") && !flag(c, CALC, "isCommand") && !flag(c, CALC, "isSignPreview"),
                "a fresh Calculator config has a switch ON");
        // Off: /calc goes to the server as typed and nothing is worked out.
        long mark = LogTap.mark();
        type(c, "/calc 2.5m*3");
        awaitCommand(c, "calc 2.5m*3", 60);
        c.check(logLines(mark, "7,500,000").isEmpty(), "Calculator OFF answered in chat");

        try (Settings set = new Settings(c).with(CALC, "Enabled", true).with(CALC, "Command", true)
                .with(CALC, "SignPreview", true)) {
            int a0 = c.onClient(mc -> (Integer) Mod.staticCall(CALC_F, "answered"));
            long m2 = LogTap.mark();
            int cmds0 = commandsStarting(c, "calc").size();
            type(c, "/calc 2.5m*3");
            c.waitUntil("an answer", mc -> (Integer) Mod.staticCall(CALC_F, "answered") == a0 + 1, 60);
            c.check(!logLines(m2, "[CHAT]", "7,500,000").isEmpty(), "no '= 7,500,000' chat line: " + logSince(m2));
            c.check(commandsStarting(c, "calc").size() == cmds0, "an answered /calc also went to the server");
            type(c, "/calc (1b-250m)/4");
            c.waitUntil("a second answer", mc -> (Integer) Mod.staticCall(CALC_F, "answered") == a0 + 2, 60);
            c.check(!logLines(m2, "187,500,000").isEmpty(), "no 187,500,000 line");
            type(c, "/calc 2+*");
            c.waitUntil("a refusal line", mc -> !logLines(m2, "Cannot work out").isEmpty(), 60);
            c.check((Integer) c.onClient(mc -> (Integer) Mod.staticCall(CALC_F, "answered")) == a0 + 2, "a bad expression counted");

            // The sign: an expression shows its value above the sign, a plain number shows nothing.
            openSign(c);
            setSign(c, 0, "2.5m*3");
            c.waitUntil("the preview '7,500,000'", mc -> "7,500,000".equals(Mod.staticCall(CALC_F, "lastPreview")), 60);
            setSign(c, 0, "12345");
            c.waitUntil("no preview for a plain number", mc -> Mod.staticCall(CALC_F, "lastPreview") == null, 60);
            setSign(c, 0, "2.5m*3");
            c.waitUntil("the preview again", mc -> "7,500,000".equals(Mod.staticCall(CALC_F, "lastPreview")), 60);
            c.ctx().runOnClient(mc -> Mod.set(CALC, "setSignPreview", false));
            c.waitUntil("no preview with Sign Preview off", mc -> Mod.staticCall(CALC_F, "lastPreview") == null, 60);
            c.ctx().runOnClient(mc -> McCompat.setScreen(mc, null));
        }
    }

    private static void openSign(Session c) {
        c.ctx().runOnClient(mc -> {
            var player = mc.player;
            SignBlockEntity sign = new SignBlockEntity(player.blockPosition(), Blocks.OAK_SIGN.defaultBlockState());
            sign.setLevel(mc.level);
            sign.setAllowedPlayerEditor(player.getUUID());
            McCompat.setScreen(mc, McCompat.signEditScreen(sign, true, false));
        });
        c.waitUntil("the sign screen", mc -> McCompat.screen(mc) instanceof AbstractSignEditScreen, 60);
    }

    /** What /calc answered before the search bar's parser and its own became one (read off that jar). */
    private static final String[][] CALC_OLD = {
            {"2.5m*3", "7,500,000"}, {"(1b-250m)/4", "187,500,000"}, {"64*1,250", "80,000"}, {"1 000 + 1", "1,001"}, {"1,5*2", "30"},
            {"2^3^2", "512"}, {"-2^2", "4"}, {"2 X 3", "6"}, {"10/3", "3.33"}, {"5.*.5", "2.5"}, {"2^-1", "0.5"}, {"2^0.5", "1.41"},
            {"(2+3)k", "5,000"}, {"1b/1m", "1,000"}, {"1t-1", "999,999,999,999"}, {"+5--3", "8"}, {"-1/8", "-0.13"}, {"1/1000", "0"},
            {"12345", "12,345"}, {"100/8/2", "6.25"}, {"1+".repeat(31) + "11", "42"}};

    private static final String[][] CALC_NEW = {
            {"0!", "1"}, {"3!!", "720"}, {"-3!", "-6"}, {"2^3!", "64"}, {"(2+3)!", "120"}, {"10!/8!", "90"},
            {"20!", "2,432,902,008,176,640,000"}, {"25!", "1.551121 x 10^25"}, {"100!", "9.332622 x 10^157"}, {"1000!", "4.023873 x 10^2567"},
            {"10b*10b", "100,000,000,000,000,000,000"},
            {"50%", "0.5"}, {"200 * 5%", "10"}, {"200/5%", "4,000"}, {"5% of 2m", "100,000"}, {"5% of 2m + 100k", "200,000"},
            {"2m + 5%", "2,100,000"}, {"2m - 5%", "1,900,000"}, {"100 + 50 + 10%", "165"}, {"100 + 5% * 3", "100.15"},
            {"2m - (1% + 2.5%)", "1,930,000"}, {"sqrt 16", "4"}, {"sqrt(9+16)", "5"}, {"sqrt(9)!", "6"}, {"2sqrt(9)", "6"},
            {"2(3+4)", "14"}, {"(1+1)(2+3)", "10"}, {"(1+1)2", "4"}, {"2**10", "1,024"}, {"3s+1", "193"}, {"1e", "160"}};

    private static final String[][] CALC_WHY = {
            {"10/0", "cannot divide by zero"}, {"2.5!", "factorials need a whole number"}, {"(-3)!", "a negative number has no factorial"},
            {"1001!", "too large, factorials stop at 1000!"}, {"9^9^9", "too large"}, {"sqrt(-4)", "a negative number has no square root"},
            {"5% + 2m", "put the percent last, as in 2m + 5%"}, {"10%3", "% is a percentage here, as in 10% of 3"},
            {"1 of 3", "of goes after a percent, as in 5% of 2m"}, {"(1+2", "a ) is missing"}, {"1+2)", "a ( is missing"},
            {"2+", "a number is missing at the end"}, {"10 diamonds", "cannot read \"diamonds\""},
            {"1+".repeat(32) + "1", "longer than 64 characters"}};

    /** /calc's chat line for {@code expression} without the "[Calculator] " in front, or null. */
    private static String calcLine(Session c, String expression) {
        long mark = LogTap.mark();
        type(c, "/calc " + expression);
        List<String> lines = logLines(mark, "[CHAT]", "[Calculator] ");
        return lines.isEmpty() ? null : lines.get(0).substring(lines.get(0).indexOf("[Calculator] ") + "[Calculator] ".length());
    }

    /** killer560 2026-12-22, "[Calculator] Cannot work out 10!": his line, then every old answer unchanged, the new forms, the
     *  reasons, and a sign that previews 10! and sends it as typed. */
    private static void calcForms(Session c) {
        try (Settings set = new Settings(c).with(CALC, "Enabled", true).with(CALC, "Command", true).with(CALC, "SignPreview", true)) {
            List<String> old = new java.util.ArrayList<>();
            for (String[] row : CALC_OLD) {
                String got = calcLine(c, row[0]);
                if (!(row[0] + " = " + row[1]).equals(got)) {
                    old.add(got + " (was " + row[1] + ")");
                }
            }
            c.note(CALC_OLD.length + " expressions from before, changed: " + old);
            c.check(old.isEmpty(), "answers that changed: " + old);

            String his = calcLine(c, "10!");
            c.note("/calc 10! -> " + his);
            c.check("10! = 3,628,800".equals(his), "/calc 10! says: " + his);

            List<String> wrong = new java.util.ArrayList<>();
            for (String[] row : CALC_NEW) {
                String got = calcLine(c, row[0]);
                if (!(row[0] + " = " + row[1]).equals(got)) {
                    wrong.add(got + " (want " + row[1] + ")");
                }
            }
            for (String[] row : CALC_WHY) {
                String got = calcLine(c, row[0]);
                String shown = row[0].length() > 64 ? row[0].substring(0, 64) + "..." : row[0];
                if (!("Cannot work out " + shown + ": " + row[1]).equals(got)) {
                    wrong.add(got + " (want: " + row[1] + ")");
                }
            }
            c.note(CALC_NEW.length + " new forms and " + CALC_WHY.length + " reasons, wrong: " + wrong);
            c.check(wrong.isEmpty(), "new forms: " + wrong);

            openSign(c);
            c.ctx().getInput().typeChars("10!");
            c.waitUntil("the preview '3,628,800'", mc -> "3,628,800".equals(Mod.staticCall(CALC_F, "lastPreview")), 60);
            for (String plain : List.of("12345", "1,234", "5")) {
                setSign(c, 0, plain);
                c.waitUntil("no preview for " + plain, mc -> Mod.staticCall(CALC_F, "lastPreview") == null, 60);
                setSign(c, 0, "10!");
                c.waitUntil("the preview again", mc -> "3,628,800".equals(Mod.staticCall(CALC_F, "lastPreview")), 60);
            }
            WireCapture.start();
            try {
                c.ctx().runOnClient(mc -> McCompat.setScreen(mc, null));
                c.waitUntil("the sign's packet", mc -> !signPackets().isEmpty(), 60);
                String sent = signPackets().get(0);
                c.check(sent.contains("\u000310!"), "line 1 was not sent as the three characters typed: " + sent);
                c.check(!sent.contains("628"), "the answer went out with the sign: " + sent);
            } finally {
                WireCapture.stop();
            }
        }
    }

    /** The bytes of each sign_update sent, one char per byte: a line is its length, then its text. */
    private static List<String> signPackets() {
        return WireCapture.snapshot().stream().filter(s -> s.type().equals("minecraft:sign_update"))
                .map(s -> new String(s.bytes(), StandardCharsets.ISO_8859_1)).toList();
    }

    // ---- Wiki Lookup ------------------------------------------------------------------------------------------------

    private static void hoverSlot(Session c, int slot) {
        double[] g = c.onClient(mc -> {
            AbstractContainerScreen<?> s = (AbstractContainerScreen<?>) McCompat.screen(mc);
            var sl = s.getMenu().slots.get(slot);
            return new double[]{((Number) Mod.field(s, "leftPos")).doubleValue() + sl.x + 8,
                    ((Number) Mod.field(s, "topPos")).doubleValue() + sl.y + 8, mc.getWindow().getGuiScale()};
        });
        c.ctx().getInput().setCursorPos(g[0] * g[2], g[1] * g[2]);
        c.ctx().waitTicks(6);
        c.check(c.onClient(mc -> Mod.field(McCompat.screen(mc), "hoveredSlot") != null), "no slot hovered at slot " + slot);
    }

    private static int opened(Session c) {
        return c.onClient(mc -> (Integer) Mod.staticCall(WIKI_F, "opened"));
    }

    private static String url(Session c) {
        return c.onClient(mc -> (String) Mod.staticCall(WIKI_F, "lastUrl"));
    }

    private static void wiki(Session c) {
        c.check(!flag(c, WIKI, "isEnabledRaw") && !flag(c, WIKI, "isChatLine"), "a fresh Wiki Lookup config has a switch ON");
        c.check("true".equals(System.getProperty("killer560.test.noExternalOpen")), "the no-OS-opens hook is not on");
        onSkyblock(c);
        c.ctx().runOnClient(mc -> {
            var inv = mc.player.getInventory();
            inv.setItem(9, sb(Items.DIAMOND_SWORD, "ASPECT_OF_THE_END", "§dFabled Aspect of the End §6✪✪", "fabled"));
            inv.setItem(10, new ItemStack(Items.STONE));
            ItemStack book = sb(Items.ENCHANTED_BOOK, "ENCHANTED_BOOK", "§9Ultimate Wise V", null);
            CompoundTag tag = book.get(DataComponents.CUSTOM_DATA).copyTag();
            CompoundTag ench = new CompoundTag();
            ench.putInt("ultimate_wise", 5);
            tag.put("enchantments", ench);
            book.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
            inv.setItem(11, book);
            inv.setItem(12, sb(Items.PLAYER_HEAD, "PET", "§7[Lvl 100] §6Ender Dragon", null));
            McCompat.setScreen(mc, new InventoryScreen(mc.player));
        });
        c.waitUntil("the inventory", mc -> McCompat.screen(mc) instanceof InventoryScreen, 60);
        c.ctx().waitTicks(5);
        hoverSlot(c, 9);
        int n0 = opened(c);
        // Off: the key does nothing.
        c.ctx().getInput().pressKey(McKeys.nat(293));
        c.ctx().waitTicks(8);
        c.check(opened(c) == n0, "Wiki Lookup OFF opened a page");

        try (Settings set = new Settings(c).with(WIKI, "Enabled", true)) {
            long mark = LogTap.mark();
            c.ctx().getInput().pressKey(McKeys.nat(293));
            c.waitUntil("a page for the sword", mc -> opened(c) == n0 + 1, 40);
            c.check("https://hypixelskyblock.minecraft.wiki/w/Special:Search?search=Aspect+of+the+End".equals(url(c)),
                    "url " + url(c));
            c.check(!logLines(mark, "would open").isEmpty() || !logLines(mark, "TestHook").isEmpty(),
                    "the open hook logged nothing: " + logSince(mark));
            hoverSlot(c, 11);
            c.ctx().getInput().pressKey(McKeys.nat(293));
            c.waitUntil("a page for the book", mc -> opened(c) == n0 + 2, 40);
            c.check(url(c).endsWith("search=Ultimate+Wise"), "book url " + url(c));
            hoverSlot(c, 12);
            c.ctx().getInput().pressKey(McKeys.nat(293));
            c.waitUntil("a page for the pet", mc -> opened(c) == n0 + 3, 40);
            c.check(url(c).endsWith("search=Ender+Dragon+Pet"), "pet url " + url(c));
            hoverSlot(c, 10);
            c.ctx().getInput().pressKey(McKeys.nat(293));
            c.ctx().waitTicks(8);
            c.check(opened(c) == n0 + 3, "an item with no Skyblock id opened a page: " + url(c));
            officialIsGone(c, n0);
        } finally {
            c.ctx().runOnClient(mc -> {
                McCompat.setScreen(mc, null);
                for (int i = 9; i <= 12; i++) {
                    mc.player.getInventory().setItem(i, ItemStack.EMPTY);
                }
            });
        }
    }

    /** A config saved with the removed Official choice opens the independent wiki, and the tab has no Wiki row. */
    private static void officialIsGone(Session c, int n0) {
        Path file = c.onClient(mc -> (Path) Mod.staticCall("util.ModPaths", "config", "killer560smod-qol-wikilookup.json"));
        byte[] was = null;
        try {
            was = Files.exists(file) ? Files.readAllBytes(file) : null;
            Files.createDirectories(file.getParent());
            Files.writeString(file, "{\"enabled\":true,\"keyCode\":293,\"wiki\":\"OFFICIAL\"}", StandardCharsets.UTF_8);
            c.onClient(mc -> Mod.staticCall(WIKI, "load"));
            hoverSlot(c, 9);
            c.ctx().getInput().pressKey(McKeys.nat(293));
            c.waitUntil("a page from a saved Official config", mc -> opened(c) == n0 + 4, 40);
            c.check("https://hypixelskyblock.minecraft.wiki/w/Special:Search?search=Aspect+of+the+End".equals(url(c)),
                    "a saved Official opens " + url(c));
            String rows = c.onClient(mc -> {
                try {
                    Object tab = Mod.cls("gui.tab.WikiLookupTab").getConstructor().newInstance();
                    return ((List<?>) Mod.call(tab, "buildWidgets", 0, 0, 300, (Runnable) () -> { })).stream()
                            .map(w -> ((net.minecraft.client.gui.components.AbstractWidget) w).getMessage().getString())
                            .toList().toString();
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError(e);
                }
            });
            c.check(rows.contains("Chat Line") && !rows.contains("Wiki: "), "Wiki Lookup rows " + rows);
        } catch (java.io.IOException e) {
            throw new AssertionError(e);
        } finally {
            try {
                if (was == null) {
                    Files.deleteIfExists(file);
                } else {
                    Files.write(file, was);
                }
            } catch (java.io.IOException e) {
                throw new AssertionError(e);
            }
            c.onClient(mc -> Mod.staticCall(WIKI, "load"));
        }
    }

    // ---- Chat Mention Alert -----------------------------------------------------------------------------------------

    private static int mentions(Session c) {
        return c.onClient(mc -> (Integer) Mod.staticCall(MENT_F, "mentions"));
    }

    private static void mention(Session c) {
        c.check(!flag(c, MENT, "isEnabledRaw") && !flag(c, MENT, "isParty") && !flag(c, MENT, "isGuild")
                        && !flag(c, MENT, "isCoop") && !flag(c, MENT, "isPrivateMessages") && !flag(c, MENT, "isAllChat")
                        && !flag(c, MENT, "isTitle") && !flag(c, MENT, "isSound"),
                "a fresh Chat Mention Alert config has a switch ON");
        onSkyblock(c);
        String me = self(c);
        String partyLine = "§9Party §8> §b[MVP§c+§b] HxMateA§f: hello " + me + "!";
        int m0 = mentions(c);
        c.hx().chat(partyLine);
        c.ctx().waitTicks(10);
        c.check(mentions(c) == m0, "Chat Mention Alert OFF alerted");

        try (Settings set = new Settings(c).with(MENT, "Enabled", true).with(MENT, "Party", true)
                .with(MENT, "AllChat", true).with(MENT, "Title", true).with(MENT, "Sound", false)
                .with(MENT, "ExtraWords", "nick")) {
            c.hx().chat(partyLine);
            c.waitUntil("a mention", mc -> mentions(c) == m0 + 1, 40);
            c.check("HxMateA".equals(c.onClient(mc -> (String) Mod.staticCall(MENT_F, "lastSender"))), "sender");
            String t = c.onClient(mc -> (String) Mod.staticCall(MENT_F, "lastTitle"));
            c.check(t != null && t.contains("HxMateA"), "title " + t);
            // An extra word, whole word only, ignoring capitals.
            c.hx().chat("§7[VIP] HxEvil§f: hey NICK come here");
            c.waitUntil("an all-chat extra word", mc -> mentions(c) == m0 + 2, 40);
            c.hx().chat("§7[VIP] HxEvil§f: " + me + "ie and nickel are not names");
            // Your own line, a channel that is off, a server line and a forged rank prefix never count.
            c.hx().chat("§9Party §8> §b[MVP§c+§b] " + me + "§f: I said " + me);
            c.hx().chat("§2Guild > §b[MVP§c+§b] HxMateA§f: " + me + " guild line");
            c.hx().chat("§eThe server says " + me + " won");
            c.ctx().waitTicks(25);
            c.check(mentions(c) == m0 + 2, "a line that must not count alerted, or one that must did not: " + (mentions(c) - m0));
        }
    }

    // ---- Reminders --------------------------------------------------------------------------------------------------

    private static int fired(Session c) {
        return c.onClient(mc -> (Integer) Mod.staticCall(REM_F, "fired"));
    }

    @SuppressWarnings("unchecked")
    private static int pending(Session c) {
        return c.onClient(mc -> ((List<Object>) Mod.call(Mod.cfg(REM), "reminders")).size());
    }

    private static void remind(Session c) throws Exception {
        c.check(!flag(c, REM, "isEnabled") && !flag(c, REM, "isTitle") && !flag(c, REM, "isSound"),
                "a fresh Reminders config has a switch ON");
        type(c, "/remind");
        awaitCommand(c, "remind", 60);
        c.check(pending(c) == 0, "Reminders OFF kept a reminder");

        Path list = c.onClient(mc -> (Path) Mod.field(REM, "LIST_PATH"));
        try (Settings set = new Settings(c).with(REM, "Enabled", true).with(REM, "Title", true).with(REM, "Sound", false)) {
            long mark = LogTap.mark();
            int f0 = fired(c);
            String bad = c.onClient(mc -> (String) Mod.staticCall(REM_F, "put", null, "abc", false, "nope"));
            c.check(bad != null && bad.contains("is not a time") && pending(c) == 0, "a bad time made a reminder: " + bad);
            c.ctx().runOnClient(mc -> Mod.staticCall(REM_F, "put", null, "3s", false, "check the forge"));
            c.waitUntil("a reminder kept", mc -> pending(c) == 1, 60);
            c.check(Files.exists(list) && Files.readString(list, StandardCharsets.UTF_8).contains("check the forge"),
                    "the list file does not hold the reminder");
            // A reload (a profile apply, a restart) keeps it.
            // load() re-reads the config file, so the switches set above must be on disk, as a profile apply leaves them.
            c.ctx().runOnClient(mc -> Mod.call(Mod.cfg(REM), "save"));
            c.ctx().runOnClient(mc -> Mod.staticCall(REM, "load"));
            c.check(pending(c) == 1, "a config reload lost the reminder: " + pending(c));
            c.waitUntil("the reminder going off", mc -> fired(c) == f0 + 1, 200);
            c.check("check the forge".equals(c.onClient(mc -> (String) Mod.staticCall(REM_F, "lastFired"))), "text");
            c.check("§eReminder".equals(c.onClient(mc -> (String) Mod.staticCall(REM_F, "lastTitle"))), "no title");
            c.check(!logLines(mark, "[CHAT]", "Reminder: check the forge").isEmpty(), "no chat line: " + logSince(mark));
            c.check(pending(c) == 0, "a fired reminder stayed");

            // One that came due while the game was closed goes off once a world is loaded again.
            long due = System.currentTimeMillis() - 60_000;
            Files.createDirectories(list.getParent());
            Files.writeString(list, "{\"reminders\":[{\"dueMs\":" + due + ",\"text\":\"while closed\"}]}", StandardCharsets.UTF_8);
            c.ctx().runOnClient(mc -> Mod.staticCall(REM, "load"));
            c.waitUntil("the overdue reminder", mc -> fired(c) == f0 + 2, 100);
            c.check("while closed".equals(c.onClient(mc -> (String) Mod.staticCall(REM_F, "lastFired"))), "overdue text");

            c.ctx().runOnClient(mc -> Mod.staticCall(REM_F, "put", null, "1h", false, "later"));
            c.waitUntil("a long reminder kept", mc -> pending(c) == 1, 60);
            c.ctx().runOnClient(mc -> Mod.staticCall(REM_F, "clear"));
            c.waitUntil("cleared", mc -> pending(c) == 0, 60);
        }
    }

    // ---- Item Pickup Log --------------------------------------------------------------------------------------------

    @SuppressWarnings("unchecked")
    private static List<String> lines(Session c) {
        return c.onClient(mc -> (List<String>) Mod.staticCall(PICK_F, "lines"));
    }

    private static void pickup(Session c) {
        c.check(!flag(c, PICK, "isEnabledRaw") && !flag(c, PICK, "isShowRemoved") && !flag(c, PICK, "isCountMenuMoves"),
                "a fresh Item Pickup Log config has a switch ON");
        onSkyblock(c);
        c.ctx().runOnClient(mc -> mc.player.getInventory().setItem(20, ItemStack.EMPTY));
        c.ctx().runOnClient(mc -> mc.player.getInventory().setItem(20, new ItemStack(Items.COAL, 5)));
        c.ctx().waitTicks(10);
        c.check(lines(c).isEmpty(), "Item Pickup Log OFF logged: " + lines(c));
        c.ctx().runOnClient(mc -> mc.player.getInventory().setItem(20, ItemStack.EMPTY));

        try (Settings set = new Settings(c).with(PICK, "Enabled", true).with(PICK, "ShowRemoved", true)) {
            c.ctx().runOnClient(mc -> Mod.staticCall(PICK_F, "reset"));
            c.ctx().waitTicks(6);
            c.ctx().runOnClient(mc -> mc.player.getInventory().setItem(20, new ItemStack(Items.COAL, 5)));
            c.waitUntil("a +5 row", mc -> lines(c).stream().anyMatch(l -> l.contains("+5")), 40);
            c.ctx().runOnClient(mc -> mc.player.getInventory().setItem(20, new ItemStack(Items.COAL, 8)));
            c.waitUntil("the same item adds to its row (+8)", mc -> lines(c).stream().anyMatch(l -> l.contains("+8")), 40);
            c.waitUntil("the HUD drew the rows", mc -> !((List<?>) Mod.staticCall(PICK_F, "drawn")).isEmpty(), 80);
            c.ctx().runOnClient(mc -> mc.player.getInventory().setItem(20, ItemStack.EMPTY));
            c.waitUntil("a -8 row", mc -> lines(c).stream().anyMatch(l -> l.contains("-8")), 40);
            try (Settings s2 = new Settings(c).with(PICK, "ShowRemoved", false)) {
                c.ctx().waitTicks(4);
                c.check(lines(c).stream().noneMatch(l -> l.contains("-8")), "Show Removed Items OFF still lists a removal: " + lines(c));
            }
            c.ctx().runOnClient(mc -> Mod.staticCall(PICK_F, "reset"));
            c.waitUntil("Clear Pickup Log", mc -> lines(c).isEmpty(), 20);
        }
    }

    // ---- Item Pickup Log: Show Item Icon / Hide Item Name (pickuplog-icon-1213) -------------------------------------

    private static int[] pickupBox(Session c) {
        return c.onClient(mc -> {
            Object hud = Mod.staticField(PICK_F, "HUD");
            return new int[] {(Integer) Mod.call(hud, "width"), (Integer) Mod.call(hud, "height")};
        });
    }

    @SuppressWarnings("unchecked")
    private static List<ItemStack> pickupIcons(Session c) {
        return c.onClient(mc -> (List<ItemStack>) Mod.staticCall(PICK_F, "drawnIcons"));
    }

    private static List<String> pickupRows(Session c) {
        return c.onClient(mc -> {
            try {
                Object tab = Mod.cls("gui.tab.PickupLogTab").getConstructor().newInstance();
                List<?> widgets = (List<?>) Mod.call(tab, "buildWidgets", 0, 0, 300, (Runnable) () -> { });
                return widgets.stream().map(w -> ((net.minecraft.client.gui.components.AbstractWidget) w).getMessage().getString())
                        .toList();
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
    }

    private static void gainSword(Session c) {
        c.ctx().runOnClient(mc -> mc.player.getInventory().setItem(20, ItemStack.EMPTY));
        c.ctx().runOnClient(mc -> Mod.staticCall(PICK_F, "reset"));
        c.ctx().waitTicks(6);
        c.ctx().runOnClient(mc -> mc.player.getInventory().setItem(20,
                sb(Items.DIAMOND_SWORD, "ASPECT_OF_THE_END", "Aspect of the End", null)));
        c.waitUntil("a +1 row", mc -> lines(c).stream().anyMatch(l -> l.contains("+1")), 40);
        c.waitUntil("the HUD drew it", mc -> !((List<?>) Mod.staticCall(PICK_F, "drawn")).isEmpty(), 80);
        c.ctx().waitTicks(4);
    }

    private static boolean savedFlag(Session c, String setter, String getter) {
        return c.onClient(mc -> {
            Object cfg = Mod.staticCall(PICK, "getInstance");
            Mod.call(cfg, setter, true);
            Mod.call(cfg, "save");
            Mod.staticCall(PICK, "load");
            Object fresh = Mod.staticCall(PICK, "getInstance");
            boolean kept = (Boolean) Mod.call(fresh, getter);
            Mod.call(fresh, setter, false);
            Mod.call(fresh, "save");
            return kept;
        });
    }

    private static void pickupIcon(Session c) {
        c.check(!flag(c, PICK, "isShowIcon"), "a fresh config has Show Item Icon ON");
        onSkyblock(c);
        try (Settings set = new Settings(c).with(PICK, "Enabled", true)) {
            gainSword(c);
            c.check(pickupIcons(c).isEmpty(), "Show Item Icon OFF drew a picture");
            int[] plain = pickupBox(c);
            c.check(pickupRows(c).stream().noneMatch(l -> l.startsWith("Hide Item Name")), "Hide Item Name shows while Show Item Icon is OFF");
            try (Settings s2 = new Settings(c).with(PICK, "ShowIcon", true)) {
                gainSword(c);
                List<ItemStack> icons = pickupIcons(c);
                c.check(icons.size() == 1 && icons.get(0).is(Items.DIAMOND_SWORD)
                        && icons.get(0).has(DataComponents.CUSTOM_DATA), "the picture drawn is not the gained stack: " + icons);
                c.check(lines(c).get(0).contains("Aspect of the End"), "the name is gone: " + lines(c));
                int[] box = pickupBox(c);
                c.check(box[0] == plain[0] + 18 && box[1] == 17, "box " + box[0] + "x" + box[1] + ", without pictures " + plain[0] + "x" + plain[1]);
                c.ctx().takeScreenshot(dev.testkit.harness.Report.fileName(c.name() + "-hud"));
                c.ctx().waitTicks(10);
                c.check(pickupIcons(c).get(0) == icons.get(0), "the stack is copied again every tick");
                c.check(pickupRows(c).stream().anyMatch(l -> l.startsWith("Hide Item Name")), "no Hide Item Name row: " + pickupRows(c));
            }
        }
        c.check(savedFlag(c, "setShowIcon", "isShowIcon"), "Show Item Icon is not saved");
    }

    private static void pickupHideName(Session c) {
        c.check(!flag(c, PICK, "isHideName"), "a fresh config has Hide Item Name ON");
        onSkyblock(c);
        try (Settings set = new Settings(c).with(PICK, "Enabled", true).with(PICK, "HideName", true)) {
            gainSword(c);
            c.check(lines(c).get(0).contains("Aspect of the End"), "Hide Item Name acted with Show Item Icon OFF: " + lines(c));
            try (Settings s2 = new Settings(c).with(PICK, "ShowIcon", true)) {
                gainSword(c);
                c.check(lines(c).get(0).endsWith("+1") && !lines(c).get(0).contains("Aspect"), "the line still names the item: " + lines(c));
                c.check(pickupIcons(c).size() == 1 && pickupIcons(c).get(0).is(Items.DIAMOND_SWORD), "no picture: " + pickupIcons(c));
                int[] box = pickupBox(c);
                int want = c.onClient(mc -> Math.max(20, mc.font.width(lines(c).get(0)) + 18));
                c.check(box[0] == want && box[1] == 17, "box " + box[0] + "x" + box[1] + ", wanted " + want + "x17");
                c.ctx().takeScreenshot(dev.testkit.harness.Report.fileName(c.name() + "-hud"));
            }
        }
        c.check(savedFlag(c, "setHideName", "isHideName"), "Hide Item Name is not saved");
    }
}
