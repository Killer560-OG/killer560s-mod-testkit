package dev.testkit.gametest.boss;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import dev.testkit.gametest.hx.HxKit;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.PacketTrace;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundAcceptTeleportationPacket;
import net.minecraft.network.protocol.game.ServerboundClientTickEndPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;

/**
 * {@code 1223-autoi4stun-usetoggle} and {@code 1223-autoi4release-usetoggle}: Auto Stun Goldor and Auto i4 with Minecraft's
 * Use Item control on Toggle, where the use key's setDown(false) does nothing. The bow's release must still reach the server
 * (asked of the wire, the mod counts its shot either way), Auto i4's right after each shot, and the key must be up afterwards.
 * GrimAC must say nothing. Run with experimental checks too.
 */
final class I4UseToggle1223Cases {

    private static final String CFG = GrimTickCases.I4_CFG;
    private static final String STUN = "i4sensors.GoldorStun";
    /** Ticks after a shot its release may take; without one the next shot, 6 ticks later, flips the key instead. */
    private static final int RELEASE_MAX = 3;

    private I4UseToggle1223Cases() {
    }

    static void register(Session s) {
        s.test("1223-autoi4stun-usetoggle", c -> run(c, true));
        s.test("1223-autoi4release-usetoggle", c -> run(c, false));
    }

    private static HxKit.Settings settings(Session c, boolean stun) throws Exception {
        HxKit.Settings s = new HxKit.Settings(c).with(CFG, "AutoSwapToBow", false).with(CFG, "AutoMask", false)
                .with(CFG, "StunGoldor", stun).with(CFG, "AutoI4Enabled", false);
        return stun ? s : s.with(CFG, "AutoI4Rotate", true);
    }

    private static void run(Session c, boolean stun) throws Exception {
        Consumer<Packet<?>> before = PacketTrace.tap;
        boolean toggleWas = c.onClient(mc -> mc.options.toggleUse().get());
        List<Integer> uses = new ArrayList<>();
        List<Integer> releases = new ArrayList<>();
        List<Integer> keyDown = new ArrayList<>(); // client ticks that ended with the use key down
        int[] tick = new int[1];
        Map<String, Integer> states = new LinkedHashMap<>(); // what Auto i4 saw at each client tick's end, with the tick count
        try (HxKit.Settings off = GrimTickCases.gateOff(c);
             HxKit.Settings ip = GrimTickCases.hypixelIp(c);
             HxKit.Settings on = settings(c, stun)) {
            GrimTickCases.i4Platform(c, "TERMINATOR");
            if (stun) {
                c.server().command("item replace entity @a hotbar.1 with bow[custom_data={id:\"LAST_BREATH\"}]");
                c.server().command("give @a arrow 64"); // the platform's own lay in the Last Breath's slot
            } else {
                c.hx().call("dungeon.shortbow", "enabled", true, "cooldownTicks", 6);
            }
            c.onClient(mc -> {
                mc.player.getInventory().setSelectedSlot(0);
                mc.options.toggleUse().set(true);
                Mod.set(CFG, "setAutoI4Enabled", true);
                return null;
            });
            c.ctx().waitTicks(10);
            int flags0 = c.scenario().flags().size();
            int shots0 = c.onClient(mc -> (Integer) Mod.staticCall(STUN, "shots"));
            long since = c.hx().head();
            c.onClient(mc -> {
                PacketTrace.tap = p -> {
                    if (before != null) {
                        before.accept(p);
                    }
                    if (p instanceof ServerboundClientTickEndPacket) {
                        if (net.minecraft.client.Minecraft.getInstance().options.keyUse.isDown()) {
                            keyDown.add(tick[0]);
                        }
                        tick[0]++;
                        if (!stun) {
                            states.merge(i4State(), 1, Integer::sum);
                        }
                    } else if (p instanceof ServerboundAcceptTeleportationPacket) {
                        states.merge("teleport accepted at tick " + tick[0], 1, Integer::sum);
                    } else if (p instanceof ServerboundUseItemPacket) {
                        uses.add(tick[0]);
                    } else if (p instanceof ServerboundPlayerActionPacket a
                            && a.getAction() == ServerboundPlayerActionPacket.Action.RELEASE_USE_ITEM) {
                        releases.add(tick[0]);
                    }
                };
                return null;
            });
            if (stun) {
                c.hx().chat("[BOSS] Storm: I should have known that I stood no chance.");
                c.ctx().waitTicks(80);
            } else {
                String before4 = c.onClient(mc -> i4State());
                c.check((Boolean) c.onClient(mc -> Mod.field("i4sensors.AutoI4Feature", "wasRunning")),
                        "Auto i4 is not running before the light: " + before4);
                light(c, "emerald_block");
                c.ctx().waitTicks(60);
                light(c, "blue_terracotta"); // no new shot, so the last one's release is in the count too
                c.ctx().waitTicks(12);
            }
            // It may draw again in the window's last tick, and that release is due the tick after. A stuck key never comes up.
            boolean down = true;
            for (int i = 0; down && i <= RELEASE_MAX; i++) {
                down = c.onClient(mc -> mc.options.keyUse.isDown());
                if (down) {
                    c.ctx().waitTicks(1);
                }
            }
            c.onClient(mc -> {
                PacketTrace.tap = before;
                return null;
            });
            c.note("client ticks " + tick[0] + ", item uses " + uses + ", releases " + releases + ", use key "
                    + (down ? "DOWN" : "up") + " at the end");
            c.check(tick[0] > 0, "no client tick seen on the wire - nothing tested");
            if (!stun) {
                c.note("Auto i4's state by tick: " + states);
            }
            if (stun) {
                int shots = c.onClient(mc -> (Integer) Mod.staticCall(STUN, "shots")) - shots0;
                c.check(shots == 1, "Auto Stun Goldor shot " + shots + " times, want 1");
                c.check(!uses.isEmpty(), "the Last Breath was never drawn - nothing tested");
                // Auto i4's own shots start two ticks behind the stun: only what comes before the next item use is the stun's.
                int drawn = uses.getFirst();
                int next = uses.size() > 1 ? uses.get(1) : tick[0];
                List<Integer> let = releases.stream().filter(r -> r > drawn && r < next).toList();
                c.check(let.size() == 1, "Auto Stun Goldor's draw of tick " + drawn + " was let go at " + let
                        + " before the next item use at " + next + ", want once");
                c.check(keyDown.stream().noneMatch(k -> k >= let.getFirst() && k < next),
                        "the use key was still down after the stun's release at " + let + ": " + keyDown);
            } else {
                int shots = c.hx().events(since, "shortbow.shot").size();
                c.check(shots > 0 && !uses.isEmpty(), "Auto i4 never shot (server " + shots + ", uses " + uses.size() + ") - nothing tested");
                // The server's word that he let go of the shot before can reach him behind the next one: the client then stops
                // drawing by itself and no release goes out, so there the key must be up.
                List<Integer> held = uses.stream()
                        .filter(u -> releases.stream().noneMatch(r -> r > u && r <= u + RELEASE_MAX) && keyDown.contains(u + 1)).toList();
                long let = uses.stream().filter(u -> releases.contains(u + 1)).count();
                c.note(let + " of " + uses.size() + " shots released on the next tick, the use key down at the end of ticks " + keyDown);
                c.check(let * 2 > uses.size(), "only " + let + " of Auto i4's " + uses.size() + " shots were let go on the next tick");
                c.check(held.isEmpty(), "Auto i4 did not let go of the bow within " + RELEASE_MAX + " ticks of its shots at " + held);
                c.check(!down, "the use key is still down after the last shot");
            }
            List<String> flags = c.scenario().flags();
            List<String> mine = List.copyOf(flags.subList(flags0, flags.size()));
            c.check(mine.isEmpty(), "GrimAC flagged the " + (stun ? "stun" : "shots") + " with Use Item on Toggle: " + mine);
        } finally {
            c.onClient(mc -> {
                PacketTrace.tap = before;
                Mod.set(CFG, "setAutoI4Enabled", false);
                mc.options.toggleUse().set(toggleWas);
                mc.options.keyUse.setDown(false);
                return null;
            });
            GrimTickCases.i4Cleanup(c);
        }
    }

    /** Why Auto i4 is or is not running, on the client thread. */
    private static String i4State() {
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        String feature = "i4sensors.AutoI4Feature";
        String gate;
        try {
            var m = Mod.cls(feature).getDeclaredMethod("gateReason", net.minecraft.client.Minecraft.class, Mod.cls(CFG),
                    net.minecraft.client.player.LocalPlayer.class);
            m.setAccessible(true);
            gate = (String) m.invoke(null, mc, Mod.cfg(CFG), mc.player);
        } catch (ReflectiveOperationException e) {
            gate = e.toString();
        }
        var p = mc.player;
        BlockPos t = GrimTickCases.I4_TARGETS[0];
        return "gate '" + gate + "' running " + Mod.field(feature, "wasRunning") + " started " + Mod.field(feature, "deviceStarted")
                + " done " + Mod.field(feature, "completed") + " at " + String.format(java.util.Locale.ROOT, "%.2f %.2f %.2f",
                p.getX(), p.getY(), p.getZ()) + " target " + mc.level.getBlockState(t).getBlock().getDescriptionId()
                + " held " + p.getMainHandItem().getItem().getDescriptionId() + " macro hold "
                + Mod.staticCall("macrostop.MacroStop", "automationHeld");
    }

    private static void light(Session c, String block) {
        BlockPos t = GrimTickCases.I4_TARGETS[0];
        c.server().command("setblock " + t.getX() + " " + t.getY() + " " + t.getZ() + " " + block);
    }
}
