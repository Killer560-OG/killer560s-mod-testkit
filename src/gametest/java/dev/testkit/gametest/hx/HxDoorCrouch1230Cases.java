package dev.testkit.gametest.hx;

import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.WireCapture;

import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerInputPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;

import java.util.List;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * A DOOR CLICK KEEPS THE HELD SNEAK (door-crouch-1230, cheat jar only). The mod holds its warp sneak, then a door is opened
 * by Auto Secret's left click (blood door) or Auto Clear's right click (wither door, Door Only). On the wire no input packet
 * may let go of the sneak from the door's start until the click has gone, and the server must see the click. The same-tick
 * rows put his right click, a zombie hit, a hotbar scroll, the server's teleport accept, his inventory click or a second
 * run of the feature beside it, on the GrimAC default and experimental checkouts.
 */
final class HxDoorCrouch1230Cases {

    private static final String AS = "autosecret.AutoSecretFeature";
    private static final String CE = "livemap.autoclear.ClearExecutor";
    private static final int CYCLES = 6;

    private HxDoorCrouch1230Cases() {
    }

    static void register(Session s) {
        for (String how : List.of("left", "ac")) {
            for (String a : List.of("idle", "use", "attack", "swap", "tp", "click", "rerun")) {
                s.test("1230-hx-doorcrouch-" + how + "-same-" + a, c -> same(c, how.equals("ac"), a));
            }
        }
    }

    private static void same(Session c, boolean ac, String a) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: Auto Secret and Auto Clear are cheat-only");
            return;
        }
        SameTick.Act act = switch (a) {
            case "use" -> SameTick.Act.USE;
            case "attack" -> SameTick.Act.ATTACK;
            case "swap" -> SameTick.Act.SWAP;
            case "tp" -> SameTick.Act.TP;
            case "click" -> SameTick.Act.CLICK;
            default -> null;
        };
        boolean rerun = a.equals("rerun");
        BlockPos door = null;
        SameTick st = null;
        try (Settings set = new Settings(c).with(HxAcDoorOnly1115Cases.CFG, "Enabled", true)
                .with(HxAcDoorOnly1115Cases.CFG, "DoorOnly", true)) {
            door = HxAcDoorOnly1115Cases.stage(c, act == SameTick.Act.ATTACK);
            BlockPos at = door;
            if (!ac) {
                c.hx().give(0, "minecraft:stick");   // the blood door needs no key item
                HxBloodDoor1223Cases.door(c, at, "red_terracotta");
                c.onClient(mc -> {
                    Mod.staticCall("secrets.DungeonState", "testSidebarBloodKey", 1);
                    return null;
                });
            }
            c.ctx().waitTicks(10);
            if (act != null) {
                st = c.onClient(mc -> SameTick.start(act, act == SameTick.Act.USE ? 2 : 3, ac
                        ? p -> p instanceof ServerboundUseItemOnPacket
                        : p -> p instanceof ServerboundPlayerActionPacket, 4, 5));
            }
            long since = c.hx().head();
            int clicked = 0;
            int stood = 0;
            int heard = 0;
            StringBuilder per = new StringBuilder();
            for (int n = 0; n < CYCLES; n++) {
                c.onClient(mc -> {
                    stop(ac);
                    mc.player.setYRot(90f);   // away from the door: the click needs its turn first
                    mc.player.getInventory().setSelectedSlot(4);
                    return null;
                });
                // The sneak a warp to the door left down: asked for every tick until the door's click starts.
                for (int t = 0; t < 6 + n % 3; t++) {
                    c.onClient(mc -> {
                        Mod.staticCall(CE, "primeNextWarp");
                        return null;
                    });
                    c.ctx().waitTick();
                }
                boolean down = c.onClient(mc -> mc.player.getLastSentInput().shift());
                heard += down ? 1 : 0;
                c.onClient(mc -> {
                    WireCapture.describe = p -> p instanceof ServerboundPlayerInputPacket in ? (in.input().shift() ? "sneak" : "stand")
                            : p instanceof ServerboundUseItemOnPacket ? "useon"
                            : p instanceof ServerboundPlayerActionPacket d
                            && d.getAction() == ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK ? "dig" : "-";
                    WireCapture.start();
                    Mod.staticCall(CE, "primeNextWarp");
                    start(ac, at);
                    if (rerun) {
                        if (ac) {
                            Mod.staticCall(HxAcDoorOnly1115Cases.AC, "toggle");
                        }
                        start(ac, at);
                    }
                    return null;
                });
                String clickName = ac ? "useon" : "dig";
                String wire = "";
                // Door Only first waits KeyRooms.UNMADE_WAIT_TICKS (40) for mobs behind the door: the sneak is asked for until
                // just before that ends, and the mod's own 8 linger ticks carry it over the turn and the click.
                int hold = ac ? 37 : 0;
                for (int t = 0, after = -1; t < hold + 40 && after != 0; t++) {
                    if (t < hold) {
                        c.onClient(mc -> {
                            Mod.staticCall(CE, "primeNextWarp");
                            return null;
                        });
                    }
                    if (act == SameTick.Act.TP && t % 2 == 0) {
                        c.server().command("execute as @a at @s run tp @s ~ ~ ~");
                    }
                    if (act == SameTick.Act.CLICK && t == hold + 1) {
                        screen(c, true);
                    }
                    if (act == SameTick.Act.CLICK && t == hold + 6) {
                        screen(c, false);   // the click waited under it
                    }
                    c.ctx().waitTick();
                    wire = wire();
                    if (after > 0) {
                        after--;
                    } else if (wire.contains(clickName) && (act != SameTick.Act.CLICK || t > hold + 2)) {
                        after = 2;
                    }
                }
                c.onClient(mc -> {
                    WireCapture.stop();
                    WireCapture.describe = null;
                    return null;
                });
                int click = wire.indexOf(clickName);
                clicked += click >= 0 ? 1 : 0;
                stood += wire.contains("stand") ? 1 : 0;
                per.append(" [").append(wire).append(']');
            }
            int seen = c.hx().events(since, ac ? "use_block" : "attack_block").size();
            c.note("crouched door " + a + ": sneak heard before " + heard + ", clicked " + clicked + ", stood up " + stood
                    + " of " + CYCLES + " cycles, server saw " + seen + ":" + per);
            // His open inventory and his right click beside it let the sneak go themselves: only Grim and the click there.
            boolean kept = act != SameTick.Act.CLICK;
            c.check(!kept || heard >= CYCLES - 1, "the premise failed: the sneak was down before only " + heard + " door(s):" + per);
            c.check(clicked >= CYCLES - 1, "only " + clicked + " of " + CYCLES + " doors were clicked:" + per);
            c.check(seen >= CYCLES - 1, "the server saw only " + seen + " door click(s):" + per);
            c.check(!kept || stood == 0, "the sneak was let go round the door click in " + stood + " cycle(s):" + per);
            if (st != null) {
                // His click under a screen that closes on the dig's own tick may share it; Grim judges that.
                SameTick.judge(c, st, "crouched door click", ac && (act == SameTick.Act.ATTACK || act == SameTick.Act.CLICK) ? SameTick.Expect.APART
                        : SameTick.Expect.MET);
                st = null;
            }
        } finally {
            SameTick open = st;
            c.onClient(mc -> {
                if (open != null) {
                    open.close();
                }
                WireCapture.stop();
                WireCapture.describe = null;
                stop(ac);
                Mod.setField(AS, "pilot", false);
                Mod.staticCall("secrets.DungeonState", "testSidebarBloodKey", -2);
                return null;
            });
            HxAcDoorOnly1115Cases.clean(c, door);
        }
    }

    /** Client thread. */
    private static void start(boolean ac, BlockPos door) {
        if (ac) {
            Mod.staticCall(HxAcDoorOnly1115Cases.AC, "forceDoorForTest", 1);
            Mod.staticCall(HxAcDoorOnly1115Cases.AC, "start");
        } else {
            HxBloodDoor1223Cases.begin(door, true);
        }
    }

    /** Client thread. */
    private static void stop(boolean ac) {
        Mod.staticCall(AS, "stop", "next cycle", true);
        if (ac && (Boolean) Mod.staticCall(HxAcDoorOnly1115Cases.AC, "isBusy")) {
            Mod.staticCall(HxAcDoorOnly1115Cases.AC, "toggle");
        }
        Mod.staticCall(CE, "cancel");
    }

    private static void screen(Session c, boolean open) {
        c.onClient(mc -> {
            dev.testkit.compat.McCompat.setScreen(mc, open
                    ? new net.minecraft.client.gui.screens.inventory.InventoryScreen(mc.player) : null);
            return null;
        });
    }

    /** The sneak changes, door clicks and nothing else sent since the door started, in order. */
    private static String wire() {
        StringBuilder b = new StringBuilder();
        for (WireCapture.Sent p : WireCapture.snapshot()) {
            if (!"-".equals(p.text()) && p.text() != null) {
                b.append(b.isEmpty() ? "" : " ").append(p.text());
            }
        }
        return b.toString();
    }
}
