package dev.testkit.gametest.ui;

import dev.testkit.gametest.mod.Mod;

import com.google.gson.JsonObject;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 1213-ui-pack-disabler-028 (mod packdisabler-tex-1213): items that came onto Hypixel's pack models with no older
 * look (SkyBlock 0.28 bait, bait boxes, hooks, charms, wolf slayer drops, Golemforge parts, new talismans) get a look.
 * Every table row on a pack model has one; every row drawn with our own texture draws that texture's sprite (not
 * missingno) with its id, and as a menu shows it; the plain-vanilla picks and a fragged (STARRED_) item draw their
 * item or their base item's head; OFF leaves a new item alone.
 */
final class PackDisabler028Cases {

    private static final String OWN = "killer560smod:item/packdisabler/";
    private static final String HP = "hypixel_skyblock:item/";

    private PackDisabler028Cases() {
    }

    static JsonObject table() {
        try (InputStream in = PackDisabler028Cases.class.getResourceAsStream(
                "/assets/killer560smod/skyblock/item_looks.json")) {
            return com.google.gson.JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8))
                    .getAsJsonObject().getAsJsonObject("items");
        } catch (Exception e) {
            throw new AssertionError("could not read the mod's item table: " + e, e);
        }
    }

    static boolean hasLook(JsonObject row) {
        return row.has("s") || row.has("i") || row.has("k") || row.has("o")
                || row.has("l") && !row.get("l").getAsString().startsWith("minecraft:paper")
                && !row.get("l").getAsString().startsWith("minecraft:skull");
    }

    static void run(UiCase c) {
        boolean old = c.onClient(mc -> PackDisablerCases.savedEnabled());
        try {
            PackDisablerCases.setEnabled(c, true);
            JsonObject items = c.onClient(mc -> table());
            List<String> noLook = new ArrayList<>();
            for (Map.Entry<String, com.google.gson.JsonElement> e : items.entrySet()) {
                JsonObject row = e.getValue().getAsJsonObject();
                if (row.has("m") && !hasLook(row)) {
                    noLook.add(e.getKey());
                }
            }
            c.note("pack-model rows with no look: " + noLook.size() + " " + noLook);
            c.check(noLook.isEmpty(), noLook.size() + " items on Hypixel's models have no look: " + noLook);

            // Every row that draws our texture: with its id, and (model named by one row) as a menu shows it.
            List<String> bad = c.onClient(mc -> {
                List<String> out = new ArrayList<>();
                for (Map.Entry<String, com.google.gson.JsonElement> e : items.entrySet()) {
                    JsonObject row = e.getValue().getAsJsonObject();
                    if (!row.has("o") || !row.has("m") || row.has("s") || row.has("i") || row.has("k")
                            || row.has("l")) {
                        continue;
                    }
                    String want = OWN + row.get("o").getAsString();
                    String model = row.get("m").getAsString();
                    String got = PackDisablerCases.drawn(mc, PackDisablerCases.skyblockStack(Items.PAPER, e.getKey(),
                            model));
                    if (!got.equals(want)) {
                        out.add(e.getKey() + " drew " + got);
                    }
                    Object one = Mod.staticCall("packdisabler.ItemLooks", "idForModel",
                            net.minecraft.resources.Identifier.parse(model));
                    if (one != null) {
                        String menu = PackDisablerCases.drawn(mc, PackDisablerCases.menuStack(Items.PAPER, model,
                                e.getKey()));
                        if (!menu.equals(want)) {
                            out.add(e.getKey() + " in a menu drew " + menu);
                        }
                    }
                }
                return out;
            });
            int ownRows = 0;
            for (Map.Entry<String, com.google.gson.JsonElement> e : items.entrySet()) {
                JsonObject row = e.getValue().getAsJsonObject();
                if (row.has("o") && row.has("m") && !row.has("s") && !row.has("i") && !row.has("k") && !row.has("l")) {
                    ownRows++;
                }
            }
            c.note(ownRows + " rows draw our own texture; wrong: " + bad);
            c.check(ownRows >= 120, "only " + ownRows + " rows draw our own texture (expected the 0.28 set, 120+)");
            c.check(bad.isEmpty(), bad.size() + " own-texture rows drew something else: " + bad);

            // Spot checks across the families, by key, so a renamed texture shows up by name.
            String[][] own = {
                    {"COMMON_BAIT", HP + "fishing/bait/common_bait", "common_bait"},
                    {"BOX_OF_FISHING_BAIT_WHALE", HP + "fishing/bait/whale_bait_box", "box_of_fishing_bait_whale"},
                    {"EPIC_HOOK", HP + "fishing/rod_part/hook/epic_hook", "epic_hook"},
                    {"MASSIVE_DOLPHIN_CHARM", HP + "fishing/misc/gigantic_dolphin_charm", "massive_dolphin_charm"},
                    {"SVEN_FRAGMENT", HP + "slayer/wolf/sven_fragment", "sven_fragment"},
                    {"GIANT_COPPER_ENGINE", HP + "uncategorized/giant_copper_engine", "giant_copper_engine"},
                    {"TIMED_BLUEPRINT_SCRAP", HP + "uncategorized/golemforge_blueprint_5", "timed_blueprint_scrap"},
                    {"WATERMENS_ENCYCLOPEDIA", HP + "reforge_stones/watermens_encyclopedia", "watermens_encyclopedia"}};
            for (String[] f : own) {
                String got = c.onClient(mc -> PackDisablerCases.drawn(mc,
                        PackDisablerCases.skyblockStack(Items.PAPER, f[0], f[1])));
                c.note(f[0] + " -> " + got);
                c.check(got.equals(OWN + f[2]), f[0] + " drew " + got + ", expected our " + f[2]);
            }
            Object[][] vanilla = {
                    {"POCKET_LIGHTNING_ROD", HP + "uncategorized/pocket_lightning_rod",
                            PackDisablerCases.vanilla("lightning_rod")},
                    {"OXIDIZED_POCKET_LIGHTNING_ROD", HP + "uncategorized/oxidized_pocket_lightning_rod",
                            PackDisablerCases.vanilla("oxidized_lightning_rod")},
                    {"ENCHANTED_INK_PUDDLE", HP + "fishing/misc/enchanted_ink_puddle", Items.INK_SAC}};
            for (Object[] f : vanilla) {
                String want = c.onClient(mc -> PackDisablerCases.drawn(mc, new ItemStack((Item) f[2])));
                String got = c.onClient(mc -> PackDisablerCases.drawn(mc,
                        PackDisablerCases.skyblockStack(Items.PAPER, (String) f[0], (String) f[1])));
                c.note(f[0] + " -> " + got + " (want " + want + ")");
                c.check(got.equals(want), f[0] + " drew " + got + ", expected " + want);
            }
            String starred = c.onClient(mc -> PackDisablerCases.drawn(mc, PackDisablerCases.skyblockStack(Items.PAPER,
                    "STARRED_THE_PRIMORDIAL", HP + "slayer/spider/accessories/the_primordial")));
            String base = c.onClient(mc -> PackDisablerCases.drawn(mc, PackDisablerCases.skyblockStack(Items.PAPER,
                    "THE_PRIMORDIAL", HP + "slayer/spider/accessories/the_primordial")));
            c.note("STARRED_THE_PRIMORDIAL -> " + starred + ", THE_PRIMORDIAL -> " + base);
            c.check(starred.startsWith("head:") && starred.equals(base),
                    "fragged Primordial drew " + starred + ", its base item " + base);

            PackDisablerCases.setEnabled(c, false);
            ItemStack bait = PackDisablerCases.skyblockStack(Items.PAPER, "COMMON_BAIT", HP + "fishing/bait/common_bait");
            String off = c.onClient(mc -> PackDisablerCases.drawn(mc, bait));
            // Off, the stack is left alone: its pack model is not loaded here, so it draws as the item itself.
            String plain = c.onClient(mc -> PackDisablerCases.unloaded(mc, bait));
            c.note("OFF: COMMON_BAIT -> " + off + " (unloaded " + plain + ")");
            c.check(off.equals(plain) && !off.startsWith(OWN), "with the setting OFF Common Bait drew " + off);
        } finally {
            c.onClient(mc -> {
                Mod.call(Mod.cfg("packdisabler.PackDisablerConfig"), "setEnabled", old);
                return null;
            });
        }
    }
}
