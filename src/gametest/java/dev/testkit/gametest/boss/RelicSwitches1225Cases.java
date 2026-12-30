package dev.testkit.gametest.boss;

import com.google.gson.JsonObject;

import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;

import net.minecraft.util.Mth;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

import static dev.testkit.gametest.boss.RelicCases.*;

/**
 * Relic Triggerbot and Relic Look with their sub-switches off and on (tkcover3, fullusage-cover-1225), on
 * {@link RelicCases}' arena. Every "off" half first proves that the crosshair is on the target, or the target in range.
 * <ul>
 *   <li>1225-boss-relic-switches: Pick Up Relics, Place Relics and Swap To Relic.</li>
 *   <li>1225-boss-relic-look-switches: Look At Relic, Look At Cauldron and Look Range.</li>
 * </ul>
 */
final class RelicSwitches1225Cases {

    private static final Vec3 CAULDRON = new Vec3(51.5, 7.5, 42.5);
    private static final Vec3 RELIC = new Vec3(RX, RY + 1.0, RZ);
    private static final int OFF_TICKS = 30;

    private RelicSwitches1225Cases() {
    }

    static void register(Session s) {
        if (Mod.isCheat()) {
            s.test("1225-boss-relic-switches", c -> inArena(c, RelicSwitches1225Cases::clicks));
            s.test("1225-boss-relic-look-switches", c -> inArena(c, RelicSwitches1225Cases::looks));
        }
    }

    private interface Body {
        void run(Session c, List<AutoCloseable> undo) throws Exception;
    }

    private static void inArena(Session c, Body body) throws Exception {
        List<AutoCloseable> undo = new ArrayList<>();
        try {
            arena(c, undo);
            for (String s : List.of("TriggerPickup", "TriggerPlace", "LookAtRelic", "LookAtCauldron")) {
                undo.add(c.onClient(mc -> Mod.with(CONFIG, s, true)));
            }
            undo.add(c.onClient(mc -> Mod.with(CONFIG, "LookRange", 10)));
            body.run(c, undo);
        } finally {
            c.onClient(mc -> {
                for (int i = undo.size() - 1; i >= 0; i--) {
                    try {
                        undo.get(i).close();
                    } catch (Exception e) {
                        System.out.println("[relic] restore failed: " + e);
                    }
                }
                Mod.set(CONFIG, "setTriggerEnabled", false);
                Mod.set(CONFIG, "setLookEnabled", false);
                return null;
            });
            c.ctx().waitTicks(5);
            c.hx().call("boss.relic.clear");
            c.hx().give(8, "minecraft:air");
            c.hx().sidebarClear();
            c.hx().call("dungeon.tp", "x", -619.5, "y", 151.0, "z", -619.5, "yaw", 0f, "pitch", 0f);
        }
    }

    private static void set(Session c, String property, Object value) {
        c.onClient(mc -> {
            Mod.set(CONFIG, "set" + property, value);
            return null;
        });
    }

    private static int count(Session c, String counter) {
        return c.onClient(mc -> (Integer) Mod.staticCall(FEATURE, counter));
    }

    private static void inPhase(Session c) {
        c.waitUntil("the mod's P5 test", mc -> Boolean.TRUE.equals(Mod.staticCall(FEATURE, "inRelicPhase", mc)), 100);
    }

    private static void face(Session c, Vec3 at) {
        float[] look = lookAt(c, at);
        tp(c, PX, PY, PZ, look[0], look[1]);
    }

    private static void pickedUp(Session c, int before) {
        c.waitUntil("the relic picked up by the server", mc -> c.events("relic.pickup").size() > before, 120);
        c.check(last(c, "relic.pickup").get("taken").getAsBoolean(), "the server did not give the relic: " + last(c, "relic.pickup"));
        c.waitUntil("the relic in the client's inventory", mc -> Mod.staticCall(FEATURE, "heldRelic", mc.player) != null, 40);
    }

    private static void clicks(Session c, List<AutoCloseable> undo) {
        set(c, "TriggerPickup", false);
        face(c, RELIC);
        int stand = spawnRelic(c);
        inPhase(c);
        c.waitUntil("the crosshair on the relic", mc -> mc.hitResult instanceof EntityHitResult e && e.getEntity().getId() == stand, 40);
        int picks = c.events("relic.pickup").size();
        int places = c.events("relic.place").size();
        int clicks = count(c, "clicksSent");
        set(c, "TriggerEnabled", true);
        c.ctx().waitTicks(OFF_TICKS);
        c.check(c.events("relic.pickup").size() == picks && count(c, "clicksSent") == clicks,
                "clicked a relic with Pick Up Relics off: " + c.events("relic.pickup"));
        set(c, "TriggerPlace", false);
        set(c, "TriggerPickup", true);
        pickedUp(c, picks);

        face(c, CAULDRON);
        c.waitUntil("the crosshair on the Red cauldron", RelicSwitches1225Cases::onCauldron, 40);
        int held = count(c, "clicksSent");
        c.check(held == clicks + 1, "picking the relic up took " + (held - clicks) + " clicks");
        c.ctx().waitTicks(OFF_TICKS);
        c.check(c.events("relic.place").size() == places && count(c, "clicksSent") == held,
                "clicked the cauldron with Place Relics off: " + c.events("relic.place"));

        // The relic is in slot 9; he holds slot 3.
        set(c, "SwapToRelic", false);
        select(c, 2);
        set(c, "TriggerPlace", true);
        c.waitUntil("the relic placed with Swap To Relic off", mc -> c.events("relic.place").size() > places, 100);
        JsonObject off = last(c, "relic.place");
        c.check(off.get("placed").getAsBoolean() && off.get("relicSlot").getAsInt() == 8 && off.get("selectedSlot").getAsInt() == 2,
                "Swap To Relic off, but the slot moved: " + off);
        c.check(c.onClient(mc -> mc.player.getInventory().getSelectedSlot()) == 2, "Swap To Relic off, but he no longer holds slot 3");

        // The same with the switch on: the click comes with the relic in hand.
        set(c, "SwapToRelic", true);
        // The first relic now stands on its cauldron, in the crosshair's way; no run places the same one twice.
        c.hx().call("boss.relic.clear");
        face(c, RELIC);
        int again = c.events("relic.pickup").size();
        spawnRelic(c);
        pickedUp(c, again);
        select(c, 2);
        int before = c.events("relic.place").size();
        face(c, CAULDRON);
        c.waitUntil("the relic placed with Swap To Relic on", mc -> c.events("relic.place").size() > before, 100);
        JsonObject on = last(c, "relic.place");
        c.check(on.get("placed").getAsBoolean() && on.get("selectedSlot").getAsInt() == 8, "Swap To Relic on, but the relic was not in hand: " + on);
        c.note("off: no pickup, no place, place from slot 3; on: " + on);
    }

    private static boolean onCauldron(net.minecraft.client.Minecraft mc) {
        return mc.hitResult instanceof BlockHitResult b && b.getBlockPos().equals(net.minecraft.core.BlockPos.containing(CAULDRON));
    }

    private static void select(Session c, int slot) {
        c.onClient(mc -> {
            mc.player.getInventory().setSelectedSlot(slot);
            return null;
        });
        c.ctx().waitTicks(5);
    }

    /** No look begins and the camera stays where it is for {@link #OFF_TICKS}. */
    private static void still(Session c, String why) {
        int looks = count(c, "looksStarted");
        float yaw = c.onClient(mc -> mc.player.getYRot());
        float pitch = c.onClient(mc -> mc.player.getXRot());
        c.ctx().waitTicks(OFF_TICKS);
        c.check(count(c, "looksStarted") == looks, "a look began " + why);
        c.check(c.onClient(mc -> mc.player.getYRot()) == yaw && c.onClient(mc -> mc.player.getXRot()) == pitch, "the camera turned " + why);
    }

    private static void turned(Session c, int looks, String to, Vec3 at) {
        float[] want = lookAt(c, at);
        c.waitUntil("Relic Look turned to " + to, mc -> (Integer) Mod.staticCall(FEATURE, "looksStarted") > looks
                && Math.abs(Mth.wrapDegrees(mc.player.getYRot() - want[0])) < 5f && Math.abs(mc.player.getXRot() - want[1]) < 5f, 120);
    }

    private static void looks(Session c, List<AutoCloseable> undo) {
        tp(c, PX, PY, PZ, 90f, 0f);
        Vec3 far = new Vec3(60.5, RY, 56.5); // 12 blocks away
        JsonObject st = c.hx().call("boss.relic.spawn", "color", "red", "x", far.x, "y", far.y, "z", far.z).getAsJsonObject();
        c.waitUntil("the client to have the far relic", mc -> mc.level.getEntity(st.get("standId").getAsInt()) != null, 200);
        inPhase(c);
        set(c, "LookEnabled", true);
        still(c, "for a relic beyond Look Range");
        set(c, "LookAtRelic", false);
        set(c, "LookRange", 20);
        still(c, "with Look At Relic off");
        int looks = count(c, "looksStarted");
        set(c, "LookAtRelic", true);
        turned(c, looks, "the far relic", far.add(0, 1, 0));

        // Picked up with Look At Cauldron off: the camera stays, and the switch turns it to the cauldron.
        c.hx().call("boss.relic.clear");
        set(c, "LookAtCauldron", false);
        set(c, "TriggerPlace", false);
        c.ctx().waitTicks(10);
        int picks = c.events("relic.pickup").size();
        int places = c.events("relic.place").size();
        spawnRelic(c);
        set(c, "TriggerEnabled", true);
        pickedUp(c, picks);
        c.ctx().waitTicks(3);
        still(c, "with Look At Cauldron off");
        int before = count(c, "looksStarted");
        set(c, "LookAtCauldron", true);
        turned(c, before, "the Red cauldron", CAULDRON);
        c.ctx().waitTicks(10);
        c.check(c.events("relic.place").size() == places, "the relic was placed with Place Relics off");
        c.note("still beyond the range and with each switch off, turned with it on");
    }
}
