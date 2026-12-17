package dev.testkit.gametest.hx;

import dev.testkit.gametest.mod.Mod;

import net.minecraft.client.CameraType;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import static dev.testkit.gametest.hx.HxKit.*;

/** Hide Armor (hidearmor-1205): the worn-armor layer skips the chosen slots of the chosen players. */
final class HxHideArmor1205Cases {

    private static final String HA = "hidearmor.HideArmorConfig";
    private static final String TARGET = "hidearmor.HideArmorConfig$Target";

    private HxHideArmor1205Cases() {
    }

    static void register(Session s) {
        s.test("1205-hx-hidearmor-self", HxHideArmor1205Cases::self);
        s.test("1205-hx-hidearmor-others", HxHideArmor1205Cases::others);
        s.test("1205-hx-hidearmor-slots", HxHideArmor1205Cases::slots);
        s.test("1206-hx-hidearmor-skull", HxHideArmor1205Cases::skull);
    }

    private static int skipped(Session c) {
        return c.onClient(mc -> (Integer) Mod.field(HA, "rendersSkipped"));
    }

    private static void wearAndLookAtSelf(Session c) {
        c.onClient(mc -> {
            mc.player.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.DIAMOND_HELMET));
            mc.player.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.DIAMOND_CHESTPLATE));
            mc.player.setItemSlot(EquipmentSlot.LEGS, new ItemStack(Items.DIAMOND_LEGGINGS));
            mc.player.setItemSlot(EquipmentSlot.FEET, new ItemStack(Items.DIAMOND_BOOTS));
            mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
            return null;
        });
    }

    private static void restoreView(Session c) {
        c.onClient(mc -> {
            mc.options.setCameraType(CameraType.FIRST_PERSON);
            for (EquipmentSlot slot : new EquipmentSlot[] {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET}) {
                mc.player.setItemSlot(slot, ItemStack.EMPTY);
            }
            return null;
        });
    }

    /** Self mode: the own four pieces are skipped while drawn; with the feature off nothing is skipped. */
    private static void self(Session c) throws Exception {
        try (Settings s = new Settings(c).with(HA, "Enabled", false).with(HA, "Target", Mod.enumValue(TARGET, "SELF"))) {
            wearAndLookAtSelf(c);
            c.ctx().waitTicks(10);
            int off0 = skipped(c);
            c.ctx().waitTicks(10);
            c.check(skipped(c) == off0, "armor was skipped while Hide Armor is off");
            c.onClient(mc -> {
                Mod.set(HA, "setEnabled", true);
                return null;
            });
            int on0 = skipped(c);
            c.ctx().waitTicks(10);
            int gained = skipped(c) - on0;
            c.note("pieces skipped in 10 ticks: " + gained);
            c.check(gained >= 4, "the own armor layer was not skipped (skipped " + gained + ")");
        } finally {
            restoreView(c);
        }
    }

    /** Other Players mode leaves the own armor alone. */
    private static void others(Session c) throws Exception {
        try (Settings s = new Settings(c).with(HA, "Enabled", true).with(HA, "Target", Mod.enumValue(TARGET, "OTHERS"))) {
            wearAndLookAtSelf(c);
            c.ctx().waitTicks(10);
            int b = skipped(c);
            c.ctx().waitTicks(10);
            c.check(skipped(c) == b, "own armor skipped in Other Players mode");
        } finally {
            restoreView(c);
        }
    }

    /** The decision itself, for own and a foreign state, every slot and every mode. */
    private static void slots(Session c) throws Exception {
        try (Settings s = new Settings(c).with(HA, "Enabled", true).with(HA, "Helmet", true).with(HA, "Chestplate", false)
                .with(HA, "Leggings", true).with(HA, "Boots", false)) {
            int selfId = c.onClient(mc -> mc.player.getId());
            for (String mode : new String[] {"SELF", "OTHERS", "EVERYONE"}) {
                Mod.set(HA, "setTarget", Mod.enumValue(TARGET, mode));
                for (int pass = 0; pass < 2; pass++) {
                    boolean own = pass == 0;
                    boolean expected = mode.equals("EVERYONE") || own == mode.equals("SELF");
                    boolean[] got = c.onClient(mc -> {
                        AvatarRenderState st = new AvatarRenderState();
                        st.id = own ? selfId : selfId + 9999;
                        boolean[] r = new boolean[4];
                        EquipmentSlot[] order = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
                        for (int i = 0; i < 4; i++) {
                            r[i] = (Boolean) Mod.staticCall(HA, "hides", st, order[i]);
                        }
                        return r;
                    });
                    c.check(got[0] == expected && !got[1] && got[2] == expected && !got[3],
                            mode + (own ? " own" : " foreign") + " slots head/chest/legs/feet read " + java.util.Arrays.toString(got));
                }
            }
        }
    }

    /** A player skull worn as the helmet: its own layer is skipped under Self + Helmet, and only then. */
    /** Only the worn-skull hook counts here: the armor layer is called for every slot, empty or not, and counts its own. */
    private static int skulls(Session c) {
        return c.onClient(mc -> (Integer) Mod.field(HA, "skullsSkipped"));
    }

    private static void skull(Session c) throws Exception {
        try (Settings s = new Settings(c).with(HA, "Enabled", false).with(HA, "Helmet", true).with(HA, "Target", Mod.enumValue(TARGET, "SELF"))) {
            c.onClient(mc -> {
                for (EquipmentSlot slot : new EquipmentSlot[] {EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET}) {
                    mc.player.setItemSlot(slot, ItemStack.EMPTY);
                }
                mc.player.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.PLAYER_HEAD));
                mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
                return null;
            });
            c.ctx().waitTicks(10);
            int off0 = skulls(c);
            c.ctx().waitTicks(10);
            c.check(skulls(c) == off0, "the skull was skipped while Hide Armor is off");
            int on = skullGain(c, "setEnabled", true);
            c.note("skull draws skipped in 10 ticks: " + on);
            c.check(on >= 1, "the worn player skull was still drawn under Self + Helmet (skipped " + on + ")");
            c.check(skullGain(c, "setHelmet", false) == 0, "the skull was skipped with the Helmet switch off");
            Mod.set(HA, "setHelmet", true);
            c.check(skullGain(c, "setTarget", Mod.enumValue(TARGET, "OTHERS")) == 0, "the own skull was skipped in Other Players mode");
        } finally {
            restoreView(c);
        }
    }

    /** Applies one setting, lets its frames pass, and returns the pieces skipped in the next 10 ticks. */
    private static int skullGain(Session c, String setter, Object value) {
        c.onClient(mc -> {
            Mod.set(HA, setter, value);
            return null;
        });
        c.ctx().waitTicks(3);
        int a = skulls(c);
        c.ctx().waitTicks(10);
        return skulls(c) - a;
    }
}
