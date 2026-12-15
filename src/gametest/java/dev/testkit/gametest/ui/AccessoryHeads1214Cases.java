package dev.testkit.gametest.ui;

import com.google.gson.JsonObject;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Items;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 1214-ui-pack-disabler-accessory-heads (autostep-head-style-1214): accessories that only had the mod's flat drawing
 * (Autostep Talisman and 13 more) draw as a player head wearing their own bundled 64x64 skin with Pack Disabler ON, by
 * id and as a menu shows them (model only); every skin is a distinct file; OFF leaves them to Hypixel's model.
 */
final class AccessoryHeads1214Cases {

    static final String[] IDS = {"AUTOSTEP_TALISMAN", "BAIT_TALISMAN", "BAIT_ARTIFACT", "EMERALD_TALISMAN",
            "ETHOLOGIST_ARTIFACT", "EXPERIENCE_RING", "FOUR_LEAF_CLOVER", "HASTE_TALISMAN", "INFINIPOT", "SLAYENT_RING",
            "SMELTING_TALISMAN", "SPIKED_RING", "SPIKED_TALISMAN", "WOLF_ARTIFACT"};

    private AccessoryHeads1214Cases() {
    }

    static void run(UiCase c) {
        boolean old = c.onClient(mc -> PackDisablerCases.savedEnabled());
        try {
            JsonObject items = c.onClient(mc -> PackDisabler028Cases.table());
            PackDisablerCases.setEnabled(c, true);
            List<String> bad = new ArrayList<>();
            Set<Integer> skins = new HashSet<>();
            for (String id : IDS) {
                JsonObject row = items.getAsJsonObject(id);
                if (row == null || !row.has("m")) {
                    bad.add(id + ": no table row with a pack model");
                    continue;
                }
                String key = id.toLowerCase();
                String model = row.get("m").getAsString();
                String got = c.onClient(mc -> PackDisablerCases.drawn(mc,
                        PackDisablerCases.skyblockStack(Items.PAPER, id, model)));
                c.note(id + " -> " + got);
                if (!got.equals("head:bundled:" + key)) {
                    bad.add(id + " drew " + got);
                }
                Object one = c.onClient(mc -> Mod.staticCall("packdisabler.ItemLooks", "idForModel",
                        Identifier.parse(model)));
                if (one != null) {
                    String menu = c.onClient(mc -> PackDisablerCases.drawn(mc,
                            PackDisablerCases.menuStack(Items.PAPER, model, id)));
                    if (!menu.equals("head:bundled:" + key)) {
                        bad.add(id + " in a menu drew " + menu);
                    }
                }
                int[] info = c.onClient(mc -> {
                    var res = mc.getResourceManager().getResource(
                            Identifier.fromNamespaceAndPath("killer560smod", "textures/entity/packdisabler/" + key + ".png"));
                    if (res.isEmpty()) {
                        return new int[]{0, 0, 0};
                    }
                    try (InputStream in = res.get().open()) {
                        byte[] png = in.readAllBytes();
                        int w = (png[16] & 0xff) << 24 | (png[17] & 0xff) << 16 | (png[18] & 0xff) << 8 | png[19] & 0xff;
                        int h = (png[20] & 0xff) << 24 | (png[21] & 0xff) << 16 | (png[22] & 0xff) << 8 | png[23] & 0xff;
                        return new int[]{w, h, java.util.Arrays.hashCode(png)};
                    } catch (Exception e) {
                        return new int[]{-1, -1, 0};
                    }
                });
                if (info[0] != 64 || info[1] != 64) {
                    bad.add(id + " skin " + info[0] + "x" + info[1]);
                } else if (!skins.add(info[2])) {
                    bad.add(id + " skin is a copy of another one");
                }
                boolean flat = c.onClient(mc -> mc.getResourceManager().getResource(Identifier.fromNamespaceAndPath(
                        "killer560smod", "textures/item/packdisabler/" + key + ".png")).isPresent());
                if (flat) {
                    bad.add(id + " still ships its flat texture");
                }
            }
            c.check(bad.isEmpty(), bad.size() + " accessories not drawn as their own head: " + bad);

            PackDisablerCases.setEnabled(c, false);
            JsonObject auto = items.getAsJsonObject("AUTOSTEP_TALISMAN");
            String model = auto == null ? "hypixel_skyblock:item/uncategorized/autostep_talisman" : auto.get("m").getAsString();
            var stack = c.onClient(mc -> PackDisablerCases.skyblockStack(Items.PAPER, "AUTOSTEP_TALISMAN", model));
            String off = c.onClient(mc -> PackDisablerCases.drawn(mc, stack));
            String unloaded = c.onClient(mc -> PackDisablerCases.unloaded(mc, stack));
            c.note("OFF: AUTOSTEP_TALISMAN -> " + off);
            c.check(off.equals(unloaded), "with the setting OFF Autostep Talisman drew " + off);
        } finally {
            c.onClient(mc -> {
                Mod.call(Mod.cfg("packdisabler.PackDisablerConfig"), "setEnabled", old);
                return null;
            });
        }
    }
}
