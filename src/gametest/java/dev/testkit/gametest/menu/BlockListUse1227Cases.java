package dev.testkit.gametest.menu;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.client.multiplayer.chat.GuiMessage;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The block list in use (mod {@code killswitch/}), with a key made here and lists taken in process, never the live one.
 * <pre>
 * 1227-menu-blocklist-setting   one setting off, its feature on; the player's file and value unchanged; a hand-edited file, a
 *                               profile and a click cannot turn it on; back after the entry goes and a world is joined
 * 1227-menu-blocklist-feature   a whole feature off in the middle of its run: keys and camera let go, one chat message, and
 *                               neither its key nor its command turns it on
 * 1227-menu-blocklist-signed    wrong key, changed text, a signature without the list's prefix, an older number, unknown
 *                               names and fields; a release entry leaves this build alone; a start with no network uses the
 *                               saved list, and a changed saved list is refused
 * </pre>
 */
final class BlockListUse1227Cases {

    private static final String KS = "killswitch.KillSwitch";
    private static final String SW = "killswitch.Switch";
    private static final String KEY_PROPERTY = "killer560.blocklist.testPubKey";
    private static final String PREFIX = "killer560smod-blocklist-v1\n";
    private static final String PUZZLES = "autopuzzles.AutoPuzzlesConfig";
    private static final String BAZAAR = "bazaaradvisor.BazaarAdvisorConfig";
    private static final String WALK = "invwalk.InventoryWalkFeature";
    private static final KeyPair KEY = newKey();

    private BlockListUse1227Cases() {
    }

    static void register(Session s) {
        MenuSuite.test(s, "1227-menu-blocklist-setting", c -> with(c, () -> setting(c)));
        MenuSuite.test(s, "1227-menu-blocklist-feature", c -> with(c, () -> feature(c)));
        MenuSuite.test(s, "1227-menu-blocklist-signed", c -> with(c, () -> signed(c)));
    }

    private interface Steps {
        void run() throws Exception;
    }

    private static KeyPair newKey() {
        try {
            return KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static void with(Session c, Steps steps) throws Exception {
        String was = System.getProperty(KEY_PROPERTY);
        System.setProperty(KEY_PROPERTY, Base64.getEncoder().encodeToString(KEY.getPublic().getEncoded()));
        reset(c);
        try {
            steps.run();
        } finally {
            reset(c);
            if (was == null) {
                System.clearProperty(KEY_PROPERTY);
            } else {
                System.setProperty(KEY_PROPERTY, was);
            }
        }
    }

    private static Path savedList() {
        return (Path) Mod.field(KS, "FILE");
    }

    /** As after a restart: nothing blocked, no list held. The saved file goes too. */
    private static void reset(Session c) throws Exception {
        forget(c);
        Files.deleteIfExists(savedList());
    }

    private static void forget(Session c) {
        c.onClient(mc -> {
            Map<?, ?> blocked = (Map<?, ?>) Mod.field(KS, "BLOCKED");
            blocked.keySet().forEach(s -> Mod.setField(s, "state", 0));
            blocked.clear();
            for (String set : new String[]{"RELEASED", "TOLD", "WAITING"}) {
                ((Set<?>) Mod.field(KS, set)).clear();
            }
            Mod.setField(SW, "watching", false);
            try {
                var ctor = Mod.cls("killswitch.BlockList").getDeclaredConstructors()[0];
                ctor.setAccessible(true);
                Mod.setField(KS, "list", ctor.newInstance(-1L, List.of()));
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
            return null;
        });
    }

    private static byte[] file(KeyPair key, String prefix, String json) throws Exception {
        Signature s = Signature.getInstance("Ed25519");
        s.initSign(key.getPrivate());
        s.update((prefix + json).getBytes(StandardCharsets.UTF_8));
        return (Base64.getEncoder().encodeToString(s.sign()) + "\n" + json).getBytes(StandardCharsets.UTF_8);
    }

    private static String json(long number, String... entries) {
        return "{\"number\":" + number + ",\"entries\":[" + String.join(",", entries) + "]}";
    }

    private static String entry(String id, String feature, String setting, String more) {
        return "{\"id\":\"" + id + "\",\"feature\":\"" + feature + "\"" + (setting == null ? "" : ",\"setting\":\"" + setting + "\"")
                + ",\"reason\":\"It gets players banned.\"" + more + "}";
    }

    private static final String DEV = ",\"builds\":[\"dev\",\"release\"]";

    /** Takes a list as the network check does (off the game's thread) and waits for it to be applied. */
    private static String take(Session c, byte[] file, boolean save) {
        String said = java.util.concurrent.CompletableFuture
                .supplyAsync(() -> (String) Mod.staticCall(KS, "take", file, save)).join();
        c.ctx().waitTicks(3);
        return said;
    }

    private static boolean is(Session c, String cfg, String getter) {
        return c.onClient(mc -> (Boolean) Mod.call(Mod.cfg(cfg), getter));
    }

    private static boolean raw(Session c, String cfg, String field) {
        return c.onClient(mc -> (Boolean) Mod.field(Mod.cfg(cfg), field));
    }

    @SuppressWarnings("unchecked")
    private static int messages(Session c, String text) {
        return c.onClient(mc -> (int) ((List<GuiMessage>) Mod.field(dev.testkit.compat.McCompat.chat(mc), "allMessages")).stream()
                .filter(m -> m.content().getString().contains(text)).count());
    }

    private static Object tab(Session c, String id) {
        return c.onClient(mc -> ((List<?>) Mod.staticCall("gui.ModScreen", "allLeaves")).stream()
                .filter(t -> t.getClass().getSimpleName().equals(id)).findFirst().orElseThrow());
    }

    private static Object widget(Session c, String tabId, String label) {
        Object tab = tab(c, tabId);
        return c.onClient(mc -> ((List<?>) Mod.call(tab, "searchScanWidgets")).stream()
                .filter(w -> w.getClass().getSimpleName().equals("SettingsButtonWidget") && (Boolean) Mod.call(w, "isSwitch")
                        && label.equals(Mod.call(Mod.call(w, "parts"), "label"))).findFirst().orElseThrow());
    }

    private static void setting(Session c) throws Exception {
        if (!MenuKit.cheat()) {
            return;
        }
        Path file = (Path) Mod.field(PUZZLES, "CONFIG_PATH");
        String[] props = {"AutoPuzzlesMasterEnabled", "AutoBlazeEnabled", "AutoBlazeSecretEnabled"};
        c.onClient(mc -> {
            for (String p : props) {
                Mod.set(PUZZLES, "set" + p, true);
            }
            Mod.call(Mod.cfg(PUZZLES), "save");
            return null;
        });
        String profile = "ks1227";
        try {
            c.check(is(c, PUZZLES, "getAutoBlazeSecretEnabledRaw") && is(c, PUZZLES, "isAutoBlazeEnabled"), "premise: both are on");
            c.onClient(mc -> Mod.staticCall("profiles.ProfileManager", "saveCurrentAsProfile", profile));
            String before = Files.readString(file);
            int said = messages(c, "It gets players banned.");
            String took = take(c, file(KEY, PREFIX, json(1_000_001, entry("t1", "AutoPuzzlesTab", "Auto Secret", DEV))), false);
            c.check(took.equals("taken"), "the list was not taken: " + took);
            c.check(!is(c, PUZZLES, "getAutoBlazeSecretEnabledRaw"), "the blocked setting still reads on");
            c.check(is(c, PUZZLES, "isAutoBlazeEnabled"), "Auto Blaze went off with it");
            c.check(raw(c, PUZZLES, "autoBlazeSecretEnabled"), "the player's own value was changed");
            c.check(messages(c, "It gets players banned.") == said + 1, "want one chat message, got "
                    + (messages(c, "It gets players banned.") - said));

            Object row = widget(c, "AutoPuzzlesTab", "Auto Secret");
            c.check(!(Boolean) c.onClient(mc -> Mod.call(row, "isOn")), "the row shows on");
            c.check(c.onClient(mc -> String.valueOf((Object) Mod.call(row, "blockedReason"))).contains("It gets players banned."), "no reason on the row");
            c.onClient(mc -> Mod.call(row, "press"));
            c.check(!is(c, PUZZLES, "getAutoBlazeSecretEnabledRaw"), "a click turned it on");

            c.onClient(mc -> Mod.call(Mod.cfg(PUZZLES), "save"));
            c.check(Files.readString(file).equals(before), "a save while blocked changed the player's file");
            JsonObject edited = JsonParser.parseString(before).getAsJsonObject();
            edited.addProperty("autoBlazeSecretEnabled", true);
            Files.writeString(file, edited.toString());
            c.onClient(mc -> Mod.staticCall(PUZZLES, "load"));
            c.check(raw(c, PUZZLES, "autoBlazeSecretEnabled") && !is(c, PUZZLES, "getAutoBlazeSecretEnabledRaw"),
                    "a hand-edited file turned it on");
            c.onClient(mc -> Mod.staticCall("profiles.ProfileManager", "applyProfile", profile));
            c.ctx().waitTicks(2);
            c.check(raw(c, PUZZLES, "autoBlazeSecretEnabled") && !is(c, PUZZLES, "getAutoBlazeSecretEnabledRaw"),
                    "a profile turned it on");

            take(c, file(KEY, PREFIX, json(1_000_002)), false);
            c.check(!is(c, PUZZLES, "getAutoBlazeSecretEnabledRaw"), "it started again by itself in the middle of a world");
            c.onClient(mc -> Mod.staticCall(KS, "joined"));
            c.check(is(c, PUZZLES, "getAutoBlazeSecretEnabledRaw"), "it stayed off after its entry went");
            c.check(!(Boolean) Mod.field(SW, "watching"), "reads are still watched with nothing blocked");
            c.note("off alone, file unchanged, not turned on by click, file or profile, back after the next join");
        } finally {
            c.onClient(mc -> {
                Mod.staticCall(KS, "joined");
                for (String p : props) {
                    Mod.set(PUZZLES, "set" + p, false);
                }
                Mod.call(Mod.cfg(PUZZLES), "save");
                Mod.staticCall("profiles.ProfileManager", "deleteProfile", profile);
                return null;
            });
        }
    }

    private static void feature(Session c) throws Exception {
        if (!MenuKit.cheat()) {
            return;
        }
        String walkCfg = "invwalk.InventoryWalkConfig";
        String camCfg = "freecam.FreecamConfig";
        try {
            // Keys: walking with his inventory open, forward held.
            c.onClient(mc -> {
                Mod.set(walkCfg, "setEnabled", true);
                Mod.setField(WALK, "heldForTest", Set.of("key.forward"));
                dev.testkit.compat.McCompat.setScreen(mc, new InventoryScreen(mc.player));
                return null;
            });
            c.ctx().waitTicks(4);
            c.check(c.onClient(mc -> mc.options.keyUp.isDown() && (Boolean) Mod.staticCall(WALK, "isActive")), "premise: not walking in the inventory");
            int said = messages(c, "It gets players banned.");
            take(c, file(KEY, PREFIX, json(1_000_001, entry("w", "InventoryWalkTab", null, DEV))), false);
            c.check(!is(c, walkCfg, "isEnabled"), "Inventory Walk still reads on");
            c.check(!c.onClient(mc -> mc.options.keyUp.isDown() || (Boolean) Mod.staticCall(WALK, "isActive")), "forward stayed down");
            c.check(c.onClient(mc -> dev.testkit.compat.McCompat.screen(mc) instanceof InventoryScreen), "his inventory was closed");
            c.onClient(mc -> {
                Mod.setField(WALK, "heldForTest", null);
                mc.player.closeContainer();
                return null;
            });
            c.check(messages(c, "It gets players banned.") == said + 1, "Inventory Walk: not one chat message");

            // Camera: Freecam flying. The list names both now; the first is not said again.
            c.onClient(mc -> {
                Mod.set(camCfg, "setEnabled", true);
                return null;
            });
            c.ctx().waitTicks(4);
            c.check(c.onClient(mc -> (Boolean) Mod.staticCall("freecam.FreecamFeature", "isActive")), "premise: Freecam is not flying");
            take(c, file(KEY, PREFIX, json(1_000_002, entry("w", "InventoryWalkTab", null, DEV), entry("f", "FreecamTab", null, DEV),
                    entry("b", "FlipperTab", "Bazaar Advisor", DEV))), false);
            c.ctx().waitTicks(2);
            double off = c.onClient(mc -> mc.gameRenderer.mainCamera().position().distanceTo(mc.player.getEyePosition()));
            c.check(!c.onClient(mc -> (Boolean) Mod.staticCall("freecam.FreecamFeature", "isActive")), "Freecam still flies");
            c.check(off < 0.5, "the camera is " + off + " blocks from his eyes");
            c.check(messages(c, "It gets players banned.") == said + 2, "want one message per entry that was on, got "
                    + (messages(c, "It gets players banned.") - said));

            // Its key and its command.
            c.onClient(mc -> Mod.staticCall("gui.ModuleKeybinds", "press", "FreecamTab"));
            c.check(!is(c, camCfg, "isEnabled"), "its key turned it on");
            c.ctx().runOnClient(mc -> mc.player.connection.sendCommand("bzflip on"));
            c.ctx().waitTicks(3);
            c.check(!is(c, BAZAAR, "isEnabledRaw") && !raw(c, BAZAAR, "enabled"), "its command turned it on");
            c.note("keys and camera let go, one message each, key and command refused");
        } finally {
            forget(c);
            c.onClient(mc -> {
                Mod.setField(WALK, "heldForTest", null);
                Mod.set(walkCfg, "setEnabled", false);
                Mod.set(camCfg, "setEnabled", false);
                Mod.set(BAZAAR, "setEnabled", false);
                mc.options.keyUp.setDown(false);
                for (String cfg : new String[]{walkCfg, camCfg, BAZAAR}) {
                    Mod.call(Mod.cfg(cfg), "save");
                }
                return null;
            });
            MenuKit.reset(c);
        }
        c.ctx().runOnClient(mc -> Mod.set(BAZAAR, "setEnabled", false));
    }

    private static void signed(Session c) throws Exception {
        c.ctx().runOnClient(mc -> Mod.set(BAZAAR, "setEnabled", true));
        try {
            String blocks = entry("b", "FlipperTab", "Bazaar Advisor", DEV);
            byte[] good = file(KEY, PREFIX, json(1_000_005, blocks));
            List<String> bad = new ArrayList<>();
            for (Object[] t : new Object[][]{{"another key", file(newKey(), PREFIX, json(1_000_005, blocks))},
                    {"no list prefix", file(KEY, "", json(1_000_005, blocks))},
                    {"changed text", new String(good, StandardCharsets.UTF_8).replace("1000005", "1000009").getBytes(StandardCharsets.UTF_8)},
                    {"no signature", json(1_000_005, blocks).getBytes(StandardCharsets.UTF_8)}, {"empty", new byte[0]},
                    {"not JSON", file(KEY, PREFIX, "[")}}) {
                if (!"bad signature".equals(take(c, (byte[]) t[1], true)) || !is(c, BAZAAR, "isEnabledRaw") || Files.exists(savedList())) {
                    bad.add((String) t[0]);
                }
            }
            c.check(bad.isEmpty(), "taken although not a signed list: " + bad);

            take(c, file(KEY, PREFIX, json(1_000_006, entry("r", "FlipperTab", "Bazaar Advisor", ""),
                    entry("mc", "FlipperTab", "Bazaar Advisor", DEV + ",\"minecraft\":[\"1.8.9\"]"),
                    entry("old", "FlipperTab", "Bazaar Advisor", DEV + ",\"to\":1000"),
                    entry("no", "NoSuchTab", null, DEV), entry("no2", "FlipperTab", "No Such Row", DEV),
                    "{\"id\":\"x\"}", "7")), false);
            c.check(is(c, BAZAAR, "isEnabledRaw"), "an entry for a release, another Minecraft or an older version blocked this build");

            c.check("taken".equals(take(c, file(KEY, PREFIX, json(1_000_007, entry("b", "FlipperTab", "Bazaar Advisor", DEV + ",\"value\":true"))), true)),
                    "a list with an unknown field was not taken");
            c.check(!is(c, BAZAAR, "isEnabledRaw") && raw(c, BAZAAR, "enabled"), "not blocked, or the player's value changed");
            c.check("old".equals(take(c, file(KEY, PREFIX, json(1_000_006)), true)) && !is(c, BAZAAR, "isEnabledRaw"), "an older list replaced a newer one");

            forget(c);
            c.check(is(c, BAZAAR, "isEnabledRaw"), "premise: a fresh start");
            java.util.concurrent.CompletableFuture.runAsync(() -> Mod.staticCall(KS, "loadSaved")).join();
            c.ctx().waitTicks(3);
            c.check(!is(c, BAZAAR, "isEnabledRaw"), "a start with no network did not use the saved list");
            forget(c);
            Files.writeString(savedList(), Files.readString(savedList()).replace("FlipperTab", "FreecamTab"));
            java.util.concurrent.CompletableFuture.runAsync(() -> Mod.staticCall(KS, "loadSaved")).join();
            c.ctx().waitTicks(3);
            c.check(is(c, BAZAAR, "isEnabledRaw") && ((Map<?, ?>) Mod.field(KS, "BLOCKED")).isEmpty(), "a changed saved list was used");
            c.note("6 files that are not signed lists refused, older number refused, the saved list used without network");
        } finally {
            forget(c);
            c.ctx().runOnClient(mc -> Mod.set(BAZAAR, "setEnabled", false));
        }
    }
}
