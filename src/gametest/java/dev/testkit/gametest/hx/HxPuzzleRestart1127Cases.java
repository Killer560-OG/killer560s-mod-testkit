package dev.testkit.gametest.hx;

import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.WireCapture;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * SAME-TICK GRIM CASES for Auto Restart Failed Puzzles (mod blazefail-restart-1127pm): the swap to the Architect's First
 * Draft and its right click. The mod's own step ({@code PuzzleRestart.useStepForTest}: hold the hotbar's draft, or right
 * click it once held) is ticked at START with no dungeon room around it, on a paper carrying the draft's id in slot 7
 * (a paper's use passes, so the draft is never used up and the uses keep coming). His held slot goes back to a stick
 * every 8th tick (the step is skipped that tick, so vanilla sends his slot), which makes the step swap again. Cheat jar.
 * <ul>
 *   <li>1127-same-puzzlerestart-use / -dig / -tp: his right click every tick / left click on a stone every other tick
 *       (survival) / a server teleport every 5 ticks. At least 8 draft uses and 3 swaps must go out, his action and the
 *       step's packets must reach the wire (his use in one server tick with the step's), GrimAC silent (default and
 *       experimental checks).</li>
 *   <li>1127-same-puzzlerestart-attack: his left click on a zombie two blocks ahead every other tick. Same counts, both
 *       on the wire, GrimAC silent.</li>
 *   <li>1127-same-puzzlerestart-click (survival: a creative inventory is another menu, and leaving it by setScreen(null)
 *       left that menu as his open container, which held every later use - run10): right behind every other draft use,
 *       in that same tick, his inventory opens, he clicks an empty slot and closes it as Escape does. The encoder-level
 *       capture must show the use_item and his container_click between the same two tick packets. Then his inventory
 *       stays open 12 ticks with one click of his in the middle: no draft use may be counted or reach the wire while it
 *       is open, his click must, and the use must come back within 10 ticks of his close. GrimAC silent.</li>
 *   <li>1127-same-puzzlerestart-swap: his scroll between two sticks every third tick, so the step swaps back and uses
 *       between his scrolls; on the wire the swap to the draft and a draft use never leave in one client tick.</li>
 *   <li>1127-same-puzzlerestart-twice: as -swap with the step run TWICE in every client tick (a second run of the feature
 *       in its own tick): still never two of its packets in one client tick.</li>
 * </ul>
 */
final class HxPuzzleRestart1127Cases {

    private static final String RESTART = "autopuzzles.PuzzleRestart";
    private static final int DRAFT_SLOT = 6;
    private static volatile boolean driving;
    private static volatile boolean twice;
    /** His slot goes back to the stick every this many ticks (0: never; -swap and -twice scroll themselves). */
    private static volatile int backEvery;
    private static volatile int tickNo;
    private static volatile int swaps;
    private static volatile int uses;
    private static volatile int secondActed;
    /** Client tick of every step packet on the wire (-swap, -twice: every use_item and every slot-7 change is the step's). */
    private static final List<Integer> STEP_TICKS = Collections.synchronizedList(new ArrayList<>());
    private static boolean hooked;
    /** -click: his open, click and close go right behind every other draft use, in its tick. */
    private static volatile boolean clickAfterUse;
    private static volatile int clicksWithUse;
    /** -click: his inventory was not his own menu when he clicked (the case is then judging nothing real). */
    private static volatile boolean foreignMenu;
    /** -click: the client tick of the newest draft use. */
    private static volatile int lastUseTick;
    /** -usefirst: his use goes ahead of the step in the tick (null: not this case). */
    private static volatile SameTick useFirst;
    /** -usefirst: draft swaps on the wire, and those inside a GrimAC tick that already carried a use_item (PacketOrderE). */
    private static volatile int wireSwaps;
    private static volatile int swapsAfterUse;

    private HxPuzzleRestart1127Cases() {
    }

    static void register(Session s) {
        s.test("1127-same-puzzlerestart-use", c -> same(c, SameTick.Act.USE, false));
        s.test("1127-same-puzzlerestart-dig", c -> same(c, SameTick.Act.DIG, false));
        s.test("1127-same-puzzlerestart-tp", c -> same(c, SameTick.Act.TP, false));
        s.test("1127-same-puzzlerestart-attack", c -> same(c, SameTick.Act.ATTACK, false));
        s.test("1127-same-puzzlerestart-click", c -> same(c, SameTick.Act.OPEN_CLICK, false));
        s.test("1127-same-puzzlerestart-swap", c -> same(c, SameTick.Act.SWAP, false));
        s.test("1127-same-puzzlerestart-twice", c -> same(c, SameTick.Act.SWAP, true));
        // audit-puz3-swaporder (puzsim-1216c): his right click at END behind a movement packet (he jumps), then the
        // step's swap at the next START: never a swap after a use inside one GrimAC tick.
        s.test("1216-same-puzzlerestart-usefirst", c -> same(c, SameTick.Act.USE_FIRST, false));
        s.test("1209-same-puzzlerestart-pull", HxPuzzleRestart1127Cases::pull);
    }

    private static volatile String pullRoom;
    private static boolean pullHooked;

    /**
     * 1209-same-puzzlerestart-pull (autodraft-1208): the sack's draft lands in the main inventory; the restart swaps it into
     * his held hotbar slot with one inventory click and uses it. Ten rounds with his right click every tick: the click must
     * reach the wire, the draft must end up in his hand each time, and GrimAC (default and experimental) stays silent.
     */
    private static void pull(Session c) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: Auto Restart Failed Puzzles is cheat-only");
            return;
        }
        if (!pullHooked) {
            pullHooked = true;
            ClientTickEvents.START_CLIENT_TICK.register(mc -> {
                String room = pullRoom;
                if (room != null && mc.player != null) {
                    // The room dispatcher ends a restart in no room at the end of every tick, so each tick starts one afresh:
                    // the fetch tick swaps the draft in, the next tick (two calls) goes on to the use.
                    Mod.staticCall(RESTART, "begin", mc, room);
                    Mod.staticCall(RESTART, "tick", mc, room);
                    if (mc.player.getInventory().getItem(4).is(net.minecraft.world.item.Items.PAPER)) {
                        Mod.staticCall(RESTART, "tick", mc, room);
                    }
                }
            });
        }
        String room = "Tic Tac Toe";
        SameTick st = null;
        try (HxKit.Settings set = new HxKit.Settings(c).with("architect.ArchitectDraftConfig", "AutoRestart", true)) {
            c.server().command("gamemode survival @p");
            c.waitUntil("survival on the client", mc -> mc.gameMode.getPlayerMode()
                    == net.minecraft.world.level.GameType.SURVIVAL, 100);
            String left = c.onClient(HxPuzzleRestart1127Cases::closeAnyMenu);
            if (left != null) {
                c.ctx().waitTicks(5);
            }
            c.hx().give(5, "minecraft:stick");
            st = c.onClient(mc -> SameTick.start(SameTick.Act.USE, 1,
                    p -> p instanceof net.minecraft.network.protocol.game.ServerboundContainerClickPacket, 4, 5));
            int pulled = 0;
            for (int i = 0; i < 10; i++) {
                c.hx().give(4, "minecraft:stick");
                c.hx().give(20, "minecraft:paper[custom_data={id:\"ARCHITECT_FIRST_DRAFT\"}]");
                c.waitUntil("the draft in the main inventory", mc -> !mc.player.getInventory().getItem(20).isEmpty()
                        && !mc.player.getInventory().getItem(4).isEmpty(), 100);
                c.onClient(mc -> {
                    mc.player.getInventory().setSelectedSlot(4);
                    pullRoom = room;
                    return null;
                });
                try {
                    c.waitUntil("the draft swapped into his hand", mc -> mc.player.getInventory().getItem(4).is(
                            net.minecraft.world.item.Items.PAPER), 40);
                    pulled++;
                } catch (AssertionError e) {
                    break;
                }
                c.ctx().waitTicks(4);
                c.onClient(mc -> {
                    pullRoom = null;
                    Mod.staticCall(RESTART, "cancel");
                    return null;
                });
                c.ctx().waitTicks(2);
            }
            c.note("draft pull: " + pulled + " of 10 rounds swapped the draft into his hand");
            c.check(pulled == 10, "the draft was swapped into the hotbar in " + pulled + " of 10 rounds");
            SameTick.judge(c, st, "draft pull", SameTick.Expect.ACTED);
            st = null;
        } finally {
            pullRoom = null;
            SameTick s2 = st;
            c.onClient(mc -> {
                Mod.staticCall(RESTART, "cancel");
                if (s2 != null) {
                    s2.close();
                }
                return null;
            });
            c.server().command("gamemode creative @p");
            c.onClient(HxPuzzleRestart1127Cases::closeAnyMenu);
            for (int slot : new int[]{4, 5}) {
                c.hx().give(slot, "minecraft:air");
            }
            c.hx().give(20, "minecraft:air");
        }
    }

    private static int step() {
        return (Integer) Mod.staticCall(RESTART, "useStepForTest", net.minecraft.client.Minecraft.getInstance());
    }

    private static void count(int r) {
        if (r == 1) {
            swaps++;
        } else if (r == 2) {
            uses++;
        }
    }

    private static boolean stepPacket(Packet<?> p) {
        return p instanceof ServerboundUseItemPacket
                || p instanceof ServerboundSetCarriedItemPacket h && h.getSlot() == DRAFT_SLOT;
    }

    private static void same(Session c, SameTick.Act act, boolean two) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: Auto Restart Failed Puzzles is cheat-only");
            return;
        }
        if (!hooked) {
            hooked = true;
            ClientTickEvents.START_CLIENT_TICK.register(mc -> {
                int t = ++tickNo;
                if (!driving || mc.player == null) {
                    return;
                }
                if (backEvery > 0 && t % backEvery == 0) {
                    mc.player.getInventory().setSelectedSlot(4); // his scroll back; vanilla sends it this tick
                    return;
                }
                SameTick ahead = useFirst;
                if (ahead != null) {
                    ahead.injectNow(mc);
                }
                int first = step();
                count(first);
                if (first == 2) {
                    lastUseTick = t;
                    if (clickAfterUse && uses % 2 == 1) {
                        dev.testkit.compat.McCompat.setScreen(mc, new net.minecraft.client.gui.screens.inventory.InventoryScreen(mc.player));
                        hisClick(mc);
                        mc.player.closeContainer(); // his Escape: the close packet, his own menu back, no screen
                        clicksWithUse++;
                    }
                }
                if (twice) {
                    int second = step();
                    count(second);
                    if (first != 0 && second != 0) {
                        secondActed++;
                    }
                }
            });
        }
        c.waitUntil("standing still", mc -> mc.player.onGround()
                && mc.player.getDeltaMovement().horizontalDistanceSqr() < 1e-4, 200);
        double[] at = c.onClient(mc -> new double[]{mc.player.getX(), mc.player.getY(), mc.player.getZ()});
        int x = (int) Math.floor(at[0]), y = (int) Math.floor(at[1]), z = (int) Math.floor(at[2]) + 2;
        String tp = String.format(Locale.ROOT, "tp @p %.3f %.3f %.3f ~ ~", at[0], at[1], at[2]);
        boolean wire = act == SameTick.Act.SWAP;
        boolean click = act == SameTick.Act.OPEN_CLICK;
        SameTick st = null;
        try {
            // A row before this one must not decide it: no screen, and his own inventory as the open container.
            String left = c.onClient(HxPuzzleRestart1127Cases::closeAnyMenu);
            if (left != null) {
                c.note("closed before the case: " + left);
                c.ctx().waitTicks(5);
            }
            c.hx().give(4, "minecraft:stick");
            c.hx().give(5, "minecraft:stick");
            c.hx().give(DRAFT_SLOT, "minecraft:paper[custom_data={id:\"ARCHITECT_FIRST_DRAFT\"}]");
            if (act == SameTick.Act.DIG) {
                c.server().command("gamemode survival @p"); // creative breaks the stone on his first left click
                setblock(c, x, y + 1, z, "minecraft:stone");
                c.waitUntil("the stone on the client", mc -> !mc.level.getBlockState(
                        new net.minecraft.core.BlockPos(x, y + 1, z)).isAir(), 100);
            }
            if (act == SameTick.Act.ATTACK) {
                HxSameTick1105Cases.zombie(c);
            }
            if (click) {
                c.server().command("gamemode survival @p"); // his real inventory: creative's is another menu
                c.waitUntil("survival on the client", mc -> mc.gameMode.getPlayerMode()
                        == net.minecraft.world.level.GameType.SURVIVAL, 100);
            }
            c.waitUntil("the draft in the hotbar", mc -> !mc.player.getInventory().getItem(DRAFT_SLOT).isEmpty(), 100);
            c.onClient(mc -> {
                mc.player.getInventory().setSelectedSlot(4);
                if (act == SameTick.Act.DIG) {
                    mc.player.setYRot(mc.player.getYRot() + net.minecraft.util.Mth.wrapDegrees(-mc.player.getYRot()));
                    mc.player.setXRot(0f); // eye level, south: the stone two blocks ahead
                }
                return null;
            });
            c.ctx().waitTicks(3);
            long since = c.hx().head();
            STEP_TICKS.clear();
            swaps = 0;
            uses = 0;
            secondActed = 0;
            clicksWithUse = 0;
            foreignMenu = false;
            if (click) {
                WireCapture.start();
            }
            st = c.onClient(mc -> {
                twice = two;
                backEvery = wire ? 0 : 8;
                clickAfterUse = click;
                SameTick s = click ? null : SameTick.start(act, act == SameTick.Act.USE ? 1 : act == SameTick.Act.SWAP ? 3 : 2,
                        HxPuzzleRestart1127Cases::stepPacket, 4, 5);
                if (act == SameTick.Act.USE_FIRST) {
                    useFirst = s;
                    wireSwaps = 0;
                    swapsAfterUse = 0;
                    boolean[] g = {false, false}; // a use_item in this GrimAC tick; a movement packet before its tick end
                    java.util.function.Consumer<Packet<?>> prev = dev.testkit.harness.PacketTrace.tap;
                    dev.testkit.harness.PacketTrace.tap = p -> {
                        if (prev != null) prev.accept(p);
                        if (p instanceof net.minecraft.network.protocol.game.ServerboundMovePlayerPacket) {
                            g[0] = false;
                            g[1] = true;
                        } else if (p instanceof net.minecraft.network.protocol.game.ServerboundClientTickEndPacket) {
                            if (!g[1]) g[0] = false;
                            g[1] = false;
                        } else if (p instanceof ServerboundUseItemPacket) {
                            g[0] = true;
                        } else if (p instanceof ServerboundSetCarriedItemPacket h && h.getSlot() == DRAFT_SLOT) {
                            wireSwaps++;
                            if (g[0]) swapsAfterUse++;
                        }
                    };
                    mc.options.keyJump.setDown(true); // a movement packet every airborne tick, as when he moves
                }
                if (wire) {
                    java.util.function.Consumer<Packet<?>> prev = dev.testkit.harness.PacketTrace.tap;
                    dev.testkit.harness.PacketTrace.tap = p -> {
                        if (prev != null) prev.accept(p);
                        if (stepPacket(p)) STEP_TICKS.add(tickNo);
                    };
                }
                driving = true;
                return s;
            });
            for (int t = 0; t < 80; t += 5) {
                if (act == SameTick.Act.TP) {
                    c.server().command(tp);
                }
                c.ctx().waitTicks(5);
            }
            long openNanos = 0, closeNanos = 0;
            int usesOpen = 0, closeTick = 0;
            if (click) {
                // His inventory stays open: the draft is held (no scroll back now), so every tick asks for the use.
                clickAfterUse = false;
                backEvery = 0;
                c.waitUntil("the draft held again", mc -> mc.player.getInventory().getSelectedSlot() == DRAFT_SLOT, 40);
                c.onClient(mc -> {
                    dev.testkit.compat.McCompat.setScreen(mc, new net.minecraft.client.gui.screens.inventory.InventoryScreen(mc.player));
                    return null;
                });
                c.ctx().waitTicks(2); // a use of the tick before the open has long left the encoder
                openNanos = System.nanoTime();
                int usesAtOpen = uses;
                c.ctx().waitTicks(5);
                c.onClient(mc -> {
                    hisClick(mc);
                    return null;
                });
                c.ctx().waitTicks(5);
                usesOpen = uses - usesAtOpen;
                closeTick = c.onClient(mc -> {
                    mc.player.closeContainer();
                    return tickNo;
                });
                closeNanos = System.nanoTime();
                c.ctx().waitTicks(12);
            }
            driving = false;
            c.ctx().waitTicks(3);
            int served = c.hx().events(since, "use_item").size();
            c.note("draft step: " + swaps + " swap(s), " + uses + " use(s); server use_item " + served
                    + (two ? "; second run acted " + secondActed + " time(s)" : ""));
            c.check(uses >= 8 && swaps >= 3, "the draft step swapped " + swaps + " time(s) and used " + uses
                    + " time(s) in 80 ticks (want 3+ and 8+): nothing to judge");
            // A teleport pending on the server discards a use; every other case's uses must all arrive.
            c.check(served >= (act == SameTick.Act.TP ? 1 : uses), "the server took " + served + " use_item of "
                    + uses + " draft uses");
            if (click) {
                WireCapture.stop();
                // Grim's tick: a move packet, or client_tick_end with no move before it. Both end his use's tick here.
                int shared = 0, clicksOnWire = 0, usesWhileOpen = 0, clicksWhileOpen = 0, usesAfterClose = 0;
                boolean useInTick = false;
                for (WireCapture.Sent w : WireCapture.snapshot()) {
                    String k = w.className();
                    boolean open = w.nanos() >= openNanos && w.nanos() <= closeNanos;
                    if (k.contains("ServerboundMovePlayerPacket") || k.endsWith("ServerboundClientTickEndPacket")) {
                        useInTick = false;
                    } else if (k.endsWith("ServerboundUseItemPacket")) {
                        useInTick = true;
                        usesWhileOpen += open ? 1 : 0;
                        usesAfterClose += w.nanos() > closeNanos ? 1 : 0;
                    } else if (k.endsWith("ServerboundContainerClickPacket")) {
                        clicksOnWire++;
                        shared += useInTick ? 1 : 0;
                        clicksWhileOpen += open ? 1 : 0;
                    }
                }
                int back = lastUseTick - closeTick;
                c.note("his click right behind a draft use " + clicksWithUse + " time(s); on the wire " + clicksOnWire
                        + " container_click, " + shared + " in a draft use's own tick; inventory open: " + usesOpen
                        + " use(s) counted, " + usesWhileOpen + " use_item and " + clicksWhileOpen
                        + " container_click on the wire; after his close " + usesAfterClose + " use_item, the newest use "
                        + back + " tick(s) after it");
                c.check(!foreignMenu, "his inventory was not his own menu when he clicked: nothing real judged");
                c.check(clicksWithUse >= 8 && shared == clicksWithUse, "his container click shared a tick with the draft"
                        + " use " + shared + " time(s) on the wire of " + clicksWithUse + " sent that way (want all, 8+)");
                c.check(clicksWhileOpen == 1, "his click with the inventory open reached the wire " + clicksWhileOpen
                        + " time(s) (want 1)");
                c.check(usesOpen == 0 && usesWhileOpen == 0, "the draft was used with his inventory open: " + usesOpen
                        + " counted, " + usesWhileOpen + " on the wire");
                c.check(usesAfterClose >= 1 && back >= 1, "no draft use came after he closed his inventory ("
                        + usesAfterClose + " on the wire, newest use " + back + " tick(s) after the close)");
            } else if (wire) {
                List<Integer> ticks;
                synchronized (STEP_TICKS) {
                    ticks = new ArrayList<>(STEP_TICKS);
                }
                long distinct = ticks.stream().distinct().count();
                c.note(ticks.size() + " step packet(s) on the wire in " + distinct + " distinct client tick(s)");
                c.check(ticks.size() >= 11 && distinct == ticks.size(), "two packets of the draft step (swap and use,"
                        + " or two uses) left in one client tick, or too few to judge: " + ticks);
                c.check(secondActed == 0, "the second run of the step in one tick acted " + secondActed + " time(s)");
                // His scroll rarely reaches the wire here: the step swaps back to the draft at the next tick's start,
                // before vanilla has sent his slot. Both acted; GrimAC judges what did go out.
                SameTick s3 = st;
                c.onClient(mc -> {
                    s3.close();
                    return null;
                });
                c.note("draft step " + st.report());
                c.check(st.done() > 0 && st.featureWindows() > 0, "nothing tested: " + st.report());
            } else {
                // His use_item follows the step's packet in the same server tick; his dig is queued where the action gate
                // sees it and his teleport accept lands on either side: both on the wire, GrimAC judges the tick.
                SameTick.judge(c, st, "draft step", act == SameTick.Act.USE ? SameTick.Expect.SHARE : SameTick.Expect.ACTED);
                if (act == SameTick.Act.USE_FIRST) {
                    c.note("draft swaps on the wire " + wireSwaps + ", " + swapsAfterUse + " in a GrimAC tick that already carried a use_item");
                    c.check(wireSwaps >= 3, "only " + wireSwaps + " draft swap(s) on the wire: nothing to judge");
                    c.check(swapsAfterUse == 0, swapsAfterUse + " draft swap(s) went out after a use_item in the same GrimAC tick (PacketOrderE)");
                }
            }
            st = null;
        } finally {
            driving = false;
            twice = false;
            clickAfterUse = false;
            c.onClient(mc -> {
                mc.options.keyJump.setDown(false);
                useFirst = null;
                return null;
            });
            if (click) {
                WireCapture.stop();
                c.server().command("gamemode creative @p");
            }
            c.onClient(HxPuzzleRestart1127Cases::closeAnyMenu);
            SameTick s2 = st;
            c.onClient(mc -> {
                if (s2 != null) {
                    s2.close();
                }
                return null;
            });
            if (act == SameTick.Act.ATTACK) {
                c.server().command("kill @e[tag=sametick]");
            }
            if (act == SameTick.Act.DIG) {
                setblock(c, x, y + 1, z, "minecraft:air");
                c.server().command("gamemode creative @p");
            }
            for (int s : new int[]{4, 5, DRAFT_SLOT}) {
                c.hx().give(s, "minecraft:air");
            }
        }
    }

    /** His left click on hotbar slot 9 (left empty) of his open inventory. */
    private static void hisClick(net.minecraft.client.Minecraft mc) {
        var menu = mc.player.containerMenu;
        if (menu != mc.player.inventoryMenu) {
            foreignMenu = true;
            return;
        }
        mc.gameMode.handleContainerInput(menu.containerId, 44, 0, net.minecraft.world.inventory.ContainerInput.PICKUP,
                mc.player);
    }

    /** Closes whatever is open as his Escape does. @return what was open, or null */
    private static String closeAnyMenu(net.minecraft.client.Minecraft mc) {
        Object screen = dev.testkit.compat.McCompat.screen(mc);
        boolean foreign = mc.player.containerMenu != mc.player.inventoryMenu;
        if (screen == null && !foreign) {
            return null;
        }
        mc.player.closeContainer();
        return (screen == null ? "no screen" : screen.getClass().getSimpleName())
                + (foreign ? ", a container that was not his inventory" : "");
    }

    private static void setblock(Session c, int x, int y, int z, String block) {
        c.server().command(String.format(Locale.ROOT, "setblock %d %d %d %s", x, y, z, block));
    }
}
