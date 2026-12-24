package dev.testkit.gametest.hx;

import dev.testkit.gametest.ModUnderTest;
import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.mod.Mod;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ServerboundContainerClosePacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.world.phys.Vec3;

import java.util.Locale;

/**
 * mazechest-1202 / puzzleclose-1202: Auto Teleport Maze's and Auto Boulder's reward chest click with Auto Close Chest OFF
 * leaves the chest window on screen; the mod closes the window its own click opened (ChestWindows.OwnClick). The cases run
 * the puzzle's own click and close ({@code ownClickForTest}, ticked at START where the autos run) on a real chest on the Grim
 * server (default and experimental), with his action in the close's tick: 1202-same-{maze,boulder}close-use / -swap /
 * -attack / -tp (a server tick carries the close AND his packet; attack: his attacks start the tick after the click, as the
 * puzzle yields to them; tp: one teleport once the click is out, its answer held and let in at the head of the close's tick) / -twice (a second click is held past the close's tick
 * and goes out once the screen settles; a click container action is not tested: the close is sent in the tick the window
 * arrives, so no screen is open for his click to land on), and the window he opens himself is never closed:
 * 1202-{maze,boulder}close-his-window / -his-same / -his-after1 / -after3 / -after5 / -his-locked. Cheat jar only.
 *
 * <p>tttwindow-1224, Auto Tic Tac Toe: its warp back starts as the secret's window arrives, a tick before it is on screen, and
 * an open window refuses every use, so the window must be closed ahead of the running warp (1224-tttclose-warpback: closed, then
 * the warp goes out and lands). 1224-same-tttclose-use / -swap / -attack / -tp / -openclick: his action in the close's tick;
 * -twice: the auto's own tick runs twice in it.
 */
final class HxPuzzleClose1202Cases {

    /** The puzzle class under test (set by each case): AutoTeleportMaze or AutoBoulder, both with ownClickForTest / closeTickForTest. */
    private static final String MAZE = "autopuzzles.AutoTeleportMaze";
    private static final String BOULDER = "autopuzzles.AutoBoulder";
    /** Has no test hook: {@link #ownClick} makes the click and {@link #tttTick} runs its real tick. */
    private static final String TTT = "autopuzzles.AutoTicTacToe";
    private static final String PUZZLES_CONFIG = "com.killer560.hub.autopuzzles.AutoPuzzlesConfig";
    private static volatile String puzzle = "autopuzzles.AutoTeleportMaze";
    /** Tic Tac Toe: the chest windows counted at its click (-1: no click yet), its warp back started, its tick called, past its switches, and twice. */
    private static volatile int tttMark = -1;
    private static volatile boolean tttWarping;
    private static volatile boolean tttTicking;
    private static volatile boolean tttRan;
    private static volatile boolean tttTwice;
    private static final String CLOSE_CONFIG = "com.killer560.hub.autoclosechest.AutoCloseChestConfig";
    private static volatile boolean driving;
    private static volatile boolean again;
    private static volatile boolean tpAct;
    /** tp: a teleport answer is being held for the close's tick; ticks waited for it. */
    private static volatile boolean tpGate;
    private static volatile int tpWait;
    private static volatile boolean sawOpen;
    private static volatile dev.testkit.gametest.TestServer tpServer;
    private static volatile int hisDelay = -1;
    /** The mod's secret click is retried every tick until it goes out (the first try may only turn the body, as in the real flow). */
    private static volatile boolean pendingClick;
    private static volatile int hisAfter = -1;
    /** His-same staging: 0 aim at his chest, 1 his right click queued (END of the tick before the puzzle's turn), 2 queued. */
    private static volatile int sameStep;
    private static volatile BlockPos hisPos;
    private static java.util.function.Consumer<net.minecraft.network.protocol.Packet<?>> prevTap;
    private static volatile int tickNo;
    /** The mod's own click went out (the arming for his action) and how many closes the puzzle's own OwnClick sent. */
    private static volatile boolean clickSent;
    private static volatile int modCloses;
    private static volatile int clickTick;
    /** The second click of -twice, retried each tick until the puzzle sends it. */
    private static volatile boolean secondPending;
    private static boolean hooked;
    private static volatile BlockPos chestPos;
    /** Client tick and packet of the close, block clicks and his attack, for the case note (why a tick did not share). */
    private static final java.util.List<String> TRACE = java.util.Collections.synchronizedList(new java.util.ArrayList<>());
    private static final java.util.List<int[]> WIRE = java.util.Collections.synchronizedList(new java.util.ArrayList<>());

    private HxPuzzleClose1202Cases() {
    }

    static void register(Session s) {
        s.test("1202-same-mazeclose-use", c -> same(c, MAZE, SameTick.Act.USE, false));
        s.test("1202-same-mazeclose-swap", c -> same(c, MAZE, SameTick.Act.SWAP, false));
        s.test("1202-same-mazeclose-attack", c -> same(c, MAZE, SameTick.Act.ATTACK, false));
        s.test("1202-same-mazeclose-tp", c -> same(c, MAZE, SameTick.Act.TP, false));
        s.test("1202-same-mazeclose-openclick", c -> same(c, MAZE, SameTick.Act.OPEN_CLICK, false));
        s.test("1202-same-mazeclose-twice", c -> same(c, MAZE, null, true));
        s.test("1202-mazeclose-his-window", c -> hisWindow(c, MAZE));
        s.test("1202-mazeclose-his-same", c -> hisChest(c, MAZE, 0, false));
        s.test("1202-mazeclose-his-after1", c -> hisChest(c, MAZE, 1, false));
        s.test("1202-mazeclose-his-after3", c -> hisChest(c, MAZE, 3, false));
        s.test("1202-mazeclose-his-after5", c -> hisChest(c, MAZE, 5, false));
        s.test("1202-mazeclose-his-locked", c -> hisChest(c, MAZE, 2, true));
        s.test("1202-same-boulderclose-use", c -> same(c, BOULDER, SameTick.Act.USE, false));
        s.test("1202-same-boulderclose-swap", c -> same(c, BOULDER, SameTick.Act.SWAP, false));
        s.test("1202-same-boulderclose-attack", c -> same(c, BOULDER, SameTick.Act.ATTACK, false));
        s.test("1202-same-boulderclose-tp", c -> same(c, BOULDER, SameTick.Act.TP, false));
        s.test("1202-same-boulderclose-openclick", c -> same(c, BOULDER, SameTick.Act.OPEN_CLICK, false));
        s.test("1202-same-boulderclose-twice", c -> same(c, BOULDER, null, true));
        s.test("1202-boulderclose-his-window", c -> hisWindow(c, BOULDER));
        s.test("1202-boulderclose-his-same", c -> hisChest(c, BOULDER, 0, false));
        s.test("1202-boulderclose-his-after1", c -> hisChest(c, BOULDER, 1, false));
        s.test("1202-boulderclose-his-after3", c -> hisChest(c, BOULDER, 3, false));
        s.test("1202-boulderclose-his-after5", c -> hisChest(c, BOULDER, 5, false));
        s.test("1202-boulderclose-his-locked", c -> hisChest(c, BOULDER, 2, true));
        s.test("1224-tttclose-warpback", c -> ttt(c, null, false));
        s.test("1224-same-tttclose-use", c -> ttt(c, SameTick.Act.USE, false));
        s.test("1224-same-tttclose-swap", c -> ttt(c, SameTick.Act.SWAP, false));
        s.test("1224-same-tttclose-attack", c -> ttt(c, SameTick.Act.ATTACK, false));
        s.test("1224-same-tttclose-tp", c -> ttt(c, SameTick.Act.TP, false));
        s.test("1224-same-tttclose-openclick", c -> ttt(c, SameTick.Act.OPEN_CLICK, false));
        s.test("1224-same-tttclose-twice", c -> ttt(c, null, true));
    }

    private static void hook() {
        if (hooked) {
            return;
        }
        hooked = true;
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            if (driving && hisAfter == 0 && mc.player != null && mc.gameMode != null) {
                // His right click as a player makes it: look on his chest (sent in this tick's flying), then the press queued
                // before the next START, where the puzzle's own click must see it and wait a tick (two block clicks in one tick
                // are GrimAC MultiPlace).
                if (sameStep == 0) {
                    hisAim(mc);
                    sameStep = 1;
                } else if (sameStep == 1) {
                    net.minecraft.client.KeyMapping.click(mc.options.keyUse.getDefaultKey());
                    sameStep = 2;
                }
            }
        });
        ClientTickEvents.START_CLIENT_TICK.register(mc -> {
            tickNo++;
            if (driving && mc.player != null) {
                if (pendingClick && (hisAfter != 0 || sameStep == 2) && ownClick(mc)) {
                    pendingClick = false;
                    clickSent = true;
                    clickTick = tickNo;
                    if (tpAct && tpServer != null) {
                        // Not before the click: the mod rightly holds a block click a tick after any server position
                        // (RotationPlace), and GrimAC drops a block click that comes while a teleport is unanswered. One
                        // teleport once the window is here, its answer held for the close's tick.
                        tpWait = 0;
                        tpGate = true;
                    }
                    if (hisAfter > 0) {
                        hisDelay = hisAfter;
                    }
                }
                boolean open = windowOpen(mc);
                // tp: the teleport answer is held and let in at the head of the close's tick, so his accept and the close
                // share it (the close is not held for a position packet). Up to 12 ticks for the answer to be held.
                boolean closeNow = true;
                dev.testkit.gametest.TestServer srv = tpServer;
                if (tpGate && srv != null) {
                    if (tpWait == 0) {
                        // Only once the window is here: a teleport the server sends before it handles the click makes it
                        // ignore the click (vanilla drops a block use while awaiting the teleport's answer).
                        if (open) {
                            tpWait = 1;
                            dev.testkit.harness.AnswerGate.install();
                            srv.command("execute as @a at @s run tp @s ~ ~ ~");
                        }
                        closeNow = false;
                    } else if (dev.testkit.harness.AnswerGate.held() > 0 || ++tpWait > 12) {
                        tpGate = false;
                        dev.testkit.harness.AnswerGate.releaseNow(mc);
                        open = windowOpen(mc);
                        sawOpen |= open; // let in with the answer, it may open and close inside this tick
                    } else {
                        closeNow = false;
                    }
                }
                if (closeNow && (puzzle == TTT ? tttTick(mc) : Boolean.TRUE.equals(Mod.staticCall(puzzle, "closeTickForTest")))) {
                    modCloses++;
                }
                if (hisDelay == 1) {
                    hisAim(mc); // the look goes out in this tick's flying; his click follows a tick later, as a player's flick and click do
                }
                if (hisDelay == 0) {
                    hisClick(mc);
                }
                if (hisDelay > 0) {
                    hisDelay--;
                }
                if (again && open) {
                    again = false; // the second chest click is tried from the tick the close just went out
                    secondPending = true;
                }
                if (secondPending && ownClick(mc)) {
                    secondPending = false; // ActionGate holds it past the close's tick; it goes out once the screen settles
                }
            }
        });
    }

    /** The puzzle's own click on its secret chest; true once it went out. */
    private static boolean ownClick(net.minecraft.client.Minecraft mc) {
        if (puzzle != TTT) {
            return Boolean.TRUE.equals(Mod.staticCall(puzzle, "ownClickForTest", chestPos));
        }
        int mark = (int) Mod.staticCall("util.ChestWindows", "count");
        if (!Boolean.TRUE.equals(Mod.staticCall("autopuzzles.AutoPuzzleUtil", "gateWorldClick", mc, chestPos))
                || !Boolean.TRUE.equals(Mod.staticCall("autopuzzles.AutoPuzzleUtil", "interactBlock", mc, chestPos))) {
            return false;
        }
        tttMark = mark;
        return true;
    }

    /** The block Tic Tac Toe's warp back goes to. */
    private static BlockPos tttSpot() {
        return HxStray1125Cases.floor(HxStray1125Cases.XA + 8, HxStray1125Cases.ZA);
    }

    /**
     * One START of Auto Tic Tac Toe behind its secret click: the warp back starts as the window arrives, as in the room, and the
     * auto's own tick runs from the tick the window is on screen (sooner, the warp could go out ahead of it: nothing tested).
     * True when that tick closed the window.
     */
    private static boolean tttTick(net.minecraft.client.Minecraft mc) {
        if (tttMark < 0 || !Boolean.TRUE.equals(Mod.staticCall("util.ChestWindows", "since", tttMark))) {
            return false;
        }
        if (!tttWarping) {
            Mod.setField(TTT, "chestStage", Mod.enumValue(TTT + "$ChestStage", "WALK_BACK"));
            Mod.setField(TTT, "chestLegStartMs", System.currentTimeMillis());
            tttWarping = Boolean.TRUE.equals(Mod.call(Mod.field(TTT, "WARP"), "start", mc, tttSpot(), false, false, false));
        }
        boolean open = windowOpen(mc);
        if (!tttTicking && !open) {
            return false;
        }
        tttTicking = true;
        for (int i = 0; i < (tttTwice ? 2 : 1); i++) {
            Mod.staticCall(TTT, "tick", mc, "Tic Tac Toe");
        }
        tttRan |= Boolean.TRUE.equals(Mod.field(TTT, "wasInRoom"));
        Mod.setField(TTT, "wasInRoom", false); // he is in no room here: the puzzles' own tick would reset the auto
        return open && !windowOpen(mc);
    }

    private static void tttStop() {
        tttMark = -1;
        tttWarping = false;
        tttTicking = false;
        tttRan = false;
        Mod.staticCall(TTT, "reset");
    }

    /** His own right click on his own chest, as the player makes it. */
    private static void hisClick(net.minecraft.client.Minecraft mc) {
        hisDelay = -1;
        Vec3 aim = new Vec3(hisPos.getX() + 0.5, hisPos.getY() + 0.875, hisPos.getZ() + 0.5);
        mc.gameMode.useItemOn(mc.player, net.minecraft.world.InteractionHand.MAIN_HAND,
                new net.minecraft.world.phys.BlockHitResult(aim, net.minecraft.core.Direction.UP, hisPos, false));
    }

    /** His look turned onto his chest. */
    private static void hisAim(net.minecraft.client.Minecraft mc) {
        Vec3 eye = mc.player.getEyePosition();
        Vec3 aim = new Vec3(hisPos.getX() + 0.5, hisPos.getY() + 0.875, hisPos.getZ() + 0.5);
        double dx = aim.x - eye.x;
        double dz = aim.z - eye.z;
        mc.player.setYRot((float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0));
        mc.player.setXRot((float) -Math.toDegrees(Math.atan2(aim.y - eye.y, Math.sqrt(dx * dx + dz * dz))));
    }

    private static boolean windowOpen(net.minecraft.client.Minecraft mc) {
        return mc.player != null && mc.player.containerMenu != mc.player.inventoryMenu;
    }

    private static void tap(Session c) {
        WIRE.clear();
        TRACE.clear();
        c.onClient(mc -> {
            java.util.function.Consumer<net.minecraft.network.protocol.Packet<?>> prev = dev.testkit.harness.PacketTrace.tap;
            prevTap = prev;
            dev.testkit.harness.PacketTrace.tap = p -> {
                if (prev != null) {
                    prev.accept(p);
                }
                int kind = p instanceof ServerboundContainerClosePacket ? 1 : p instanceof ServerboundUseItemOnPacket ? 2 : 0;
                if (kind != 0) {
                    WIRE.add(new int[]{kind, tickNo});
                }
                String n = p.getClass().getSimpleName();
                if (kind != 0 || n.contains("AcceptTeleport") || n.contains("Attack") || n.contains("Punch") || n.contains("Swing") || n.contains("Interact")) {
                    TRACE.add(tickNo + ":" + (kind == 1 ? "close" : kind == 2 ? "useOn" : n.replace("Serverbound", "").replace("Packet", "")));
                }
            };
            return null;
        });
    }

    private static boolean sameWireTick() {
        synchronized (WIRE) {
            for (int[] a : WIRE) {
                if (a[0] == 1) {
                    for (int[] b : WIRE) {
                        if (b[0] == 2 && b[1] == a[1]) {
                            return true;
                        }
                    }
                }
            }
        }
        return false;
    }

    private static void setup(Session c, boolean sticks) {
        HxStray1125Cases.area(c);
        // A teleport onto a floor the client has not loaded yet drops him through it (he fell 70 blocks and the
        // chest was out of reach in 1 of 3 runs): stand again until he is on the ground there.
        for (int i = 0; i < 4; i++) {
            HxStray1125Cases.standAt(c, HxStray1125Cases.XA, HxStray1125Cases.Y, HxStray1125Cases.ZA);
            if (c.onClient(mc -> mc.player.onGround() && mc.player.position().distanceTo(new net.minecraft.world.phys.Vec3(
                    HxStray1125Cases.XA, HxStray1125Cases.Y, HxStray1125Cases.ZA)) < 0.6)) {
                break;
            }
            c.note("not on the ground at the test spot after the teleport; standing again");
        }
        if (sticks) {
            c.hx().give(4, "minecraft:stick");
            c.hx().give(5, "minecraft:stick");
        }
        c.onClient(mc -> {
            ModUnderTest.set(ModUnderTest.config(CLOSE_CONFIG), "setEnabled", false); // the window must open
            return null;
        });
        c.ctx().getInput().releaseKey(o -> o.keyShift); // a sneaking click with an item in hand never opens a chest
        chestPos = HxStray1125Cases.floor(HxStray1125Cases.XA + 2, HxStray1125Cases.ZA - 1).above();
        c.server().command(String.format(Locale.ROOT, "setblock %d %d %d minecraft:chest[facing=south]",
                chestPos.getX(), chestPos.getY(), chestPos.getZ()));
        c.waitUntil("the chest on the client", mc -> mc.level.getBlockState(chestPos)
                .getBlock() instanceof net.minecraft.world.level.block.ChestBlock, 100);
    }

    /** The mod's secret click on the chest, then up to 80 ticks of its close; true when the window opened and shut again. */
    private static boolean clickAndClose(Session c, boolean[] opened) {
        pendingClick = true;
        driving = true;
        tpServer = tpAct ? c.server() : null;
        sawOpen = false;
        for (int t = 0; t < 80; t++) {
            c.ctx().waitTick();
            boolean open = c.onClient(HxPuzzleClose1202Cases::windowOpen);
            opened[0] |= open || sawOpen;
            if (t == 40 && clickSent && !opened[0] && !pendingClick) {
                // The session's first chest click is now and then answered with no window (1 in 4 runs, no teleport or
                // Grim line near it): click once more; the close under test needs a window.
                c.note("the server opened no window for the click in 40 ticks; clicked again");
                pendingClick = true;
            }
            if (opened[0] && !open && !again) {
                break;
            }
        }
        if (tpServer != null) {
            tpServer = null;
            c.onClient(mc -> {
                tpGate = false;
                dev.testkit.harness.AnswerGate.remove();
                return null;
            });
        }
        c.ctx().waitTicks(3);
        return opened[0] && !c.onClient(HxPuzzleClose1202Cases::windowOpen);
    }

    /** The etherwarp the window used to block: sent through the map's executor from the spot, it must land on its block. */
    private static void warpLands(Session c) {
        driving = false;
        int warps0 = HxStray1125Cases.warps(c);
        BlockPos block = HxStray1125Cases.floor(HxStray1125Cases.XA + 8, HxStray1125Cases.ZA);
        c.hx().give(2, "minecraft:diamond_shovel[custom_data={id:\"ASPECT_OF_THE_VOID\",ethermerge:1,tuned_transmission:4},unbreakable={}]");
        c.onClient(mc -> {
            mc.player.getInventory().setSelectedSlot(2);
            return null;
        });
        c.ctx().getInput().holdKey(o -> o.keyShift);
        c.ctx().waitTicks(3);
        c.onClient(mc -> {
            HxStray1125Cases.run(mc, HxStray1125Cases.nodes(mc.player.position(), block));
            return null;
        });
        for (int i = 0; i < 80 && HxStray1125Cases.warps(c) == warps0; i++) {
            c.ctx().waitTick();
        }
        c.ctx().waitTicks(10);
        Vec3 end = c.onClient(mc -> mc.player.position());
        int sent = HxStray1125Cases.warps(c) - warps0;
        c.note(String.format(Locale.ROOT, "etherwarp after the chest: %d server warp(s), ended %.2f,%.2f", sent, end.x, end.z));
        c.check(sent >= 1, "no etherwarp reached the server after the secret chest (the sneak was never heard)");
        c.check(Math.abs(end.x - (block.getX() + 0.5)) < 0.1 && Math.abs(end.z - (block.getZ() + 0.5)) < 0.1,
                "the etherwarp after the secret chest did not land on its block");
    }

    private static void same(Session c, String cls, SameTick.Act act, boolean twice) {
        puzzle = cls;
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: the auto puzzles are cheat-only");
            return;
        }
        hook();
        SameTick st = null;
        tpAct = act == SameTick.Act.TP;
        try {
            setup(c, true);
            if (act == SameTick.Act.ATTACK) {
                // a big interaction entity around him, so his left click has a target whatever look he has
                c.server().command(String.format(Locale.ROOT, "summon minecraft:interaction %.2f %.2f %.2f "
                        + "{width:6f,height:6f,response:true,Tags:[\"sametick\"]}", HxStray1125Cases.XA, HxStray1125Cases.Y - 2,
                        HxStray1125Cases.ZA));
            }
            c.onClient(mc -> {
                mc.player.getInventory().setSelectedSlot(4);
                return null;
            });
            c.ctx().waitTicks(3);
            tap(c);
            if (act != null) {
                st = c.onClient(mc -> {
                    SameTick t = SameTick.start(act, 1, p -> p instanceof ServerboundContainerClosePacket cc && cc.getContainerId() != 0, 4, 5);
                    return act == SameTick.Act.ATTACK ? t.armedBy(() -> clickSent) : t; // the puzzle yields to his attack: it starts after the click
                });
            }
            for (int trial = 0; trial < (act == SameTick.Act.ATTACK || twice ? 1 : 3); trial++) {
                clickSent = false;
                boolean[] opened = {false};
                again = twice;
                boolean closed = clickAndClose(c, opened);
                again = false;
                c.check(opened[0], "trial " + trial + ": the chest window never opened (nothing tested)");
                c.check(closed, "trial " + trial + ": the secret chest's window is still open");
                c.ctx().waitTicks(20); // the lid shuts before the next click
            }
            if (twice) {
                for (int t = 0; t < 80 && (secondPending || c.onClient(HxPuzzleClose1202Cases::windowOpen)); t++) {
                    c.ctx().waitTick();
                }
                int uses;
                synchronized (WIRE) {
                    uses = (int) WIRE.stream().filter(a -> a[0] == 2).count();
                }
                c.check(!secondPending && uses >= 2, "the second chest click never went out (nothing tested): uses " + uses);
                c.check(!sameWireTick(), "the second chest click went out in the close's own tick (the puzzle must hold it past the screen change)");
            }
            if (st != null) {
                synchronized (TRACE) {
                    c.note("wire by client tick: " + String.join(" ", TRACE.subList(0, Math.min(60, TRACE.size()))) + ", click sent at tick "
                            + clickTick + ", puzzle closes " + modCloses);
                }
                // His attack cannot share the close's tick: the chest screen opening drops a click queued before it, so his
                // attacks start the tick after the close. Both must reach the wire, the close first.
                SameTick.judge(c, st, "puzzle chest close",
                        act == SameTick.Act.ATTACK ? SameTick.Expect.ACTED : SameTick.Expect.SHARE);
                st.close();
                st = null;
            }
            if (act == SameTick.Act.TP) {
                c.server().command("execute as @a at @s run tp @s ~ ~ ~");
            }
            warpLands(c);
        } finally {
            driving = false;
            pendingClick = false;
            again = false;
            tpAct = false;
            if (tpGate) {
                tpGate = false;
                c.onClient(mc -> {
                    dev.testkit.harness.AnswerGate.remove();
                    return null;
                });
            }
            secondPending = false;
            clickSent = false;
            SameTick s2 = st;
            c.onClient(mc -> {
                dev.testkit.harness.PacketTrace.tap = prevTap;
                if (s2 != null) {
                    s2.close();
                }
                if (mc.player != null && windowOpen(mc)) {
                    mc.player.closeContainer();
                }
                return null;
            });
            c.server().command(String.format(Locale.ROOT, "setblock %d %d %d minecraft:air",
                    chestPos.getX(), chestPos.getY(), chestPos.getZ()));
            HxStray1125Cases.cleanup(c);
        }
    }

    /** See the class note. His action goes in right behind the close, in its tick (attack: from the click on, as in {@link #same}). */
    private static void ttt(Session c, SameTick.Act act, boolean twice) {
        puzzle = TTT;
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: the auto puzzles are cheat-only");
            return;
        }
        hook();
        SameTick st = null;
        tpAct = act == SameTick.Act.TP;
        tttTwice = twice;
        // His use or attack in that tick may move or hold him, and his swap takes the warp's item away: the close alone is judged.
        boolean lands = act == null || act == SameTick.Act.TP || act == SameTick.Act.OPEN_CLICK;
        Vec3 spot = Vec3.atBottomCenterOf(tttSpot().above());
        try {
            c.onClient(mc -> {
                ModUnderTest.set(ModUnderTest.config(PUZZLES_CONFIG), "setAutoPuzzlesMasterEnabled", true);
                ModUnderTest.set(ModUnderTest.config(PUZZLES_CONFIG), "setAutoTicTacToeEnabled", true);
                return null;
            });
            for (int trial = 0; trial < (act == SameTick.Act.ATTACK ? 1 : 3); trial++) {
                setup(c, true);
                if (act == SameTick.Act.ATTACK) {
                    c.server().command(String.format(Locale.ROOT, "summon minecraft:interaction %.2f %.2f %.2f "
                            + "{width:6f,height:6f,response:true,Tags:[\"sametick\"]}", HxStray1125Cases.XA, HxStray1125Cases.Y - 2,
                            HxStray1125Cases.ZA));
                }
                clickSent = false;
                c.onClient(mc -> {
                    tttStop();
                    mc.player.getInventory().setSelectedSlot(4);
                    return null;
                });
                c.ctx().waitTicks(3);
                if (trial == 0) {
                    tap(c);
                    if (act != null) {
                        st = c.onClient(mc -> {
                            SameTick t = SameTick.start(act, 1, p -> p instanceof ServerboundContainerClosePacket cc && cc.getContainerId() != 0, 4, 5);
                            return act == SameTick.Act.ATTACK ? t.armedBy(() -> clickSent) : act == SameTick.Act.TP ? t : t.behindFeature();
                        });
                    }
                }
                int warps0 = HxStray1125Cases.warps(c);
                boolean[] opened = {false};
                boolean closed = clickAndClose(c, opened);
                c.check(opened[0] && tttWarping, "trial " + trial + ": the window opened " + opened[0] + ", the warp back started " + tttWarping + " (nothing tested)");
                c.check(tttRan, "trial " + trial + ": the auto's own tick stopped at its switches (nothing tested)");
                c.check(closed, "trial " + trial + ": the secret chest's window is still open, and the warp back waits behind it");
                int t = 0;
                for (; lands && t < 60 && c.onClient(mc -> mc.player.position().distanceTo(spot)) > 0.3; t++) {
                    c.ctx().waitTick();
                }
                if (lands) {
                    c.check(t < 60, "trial " + trial + ": the warp back did not land on its spot in 60 ticks after the close");
                    c.check(HxStray1125Cases.warps(c) > warps0, "trial " + trial + ": the server made no etherwarp (nothing tested)");
                    c.note("trial " + trial + ": back on its spot within " + (t + 3) + " tick(s) of the close");
                }
                c.ctx().waitTicks(5);
                driving = false;
            }
            if (st != null) {
                synchronized (TRACE) {
                    c.note("wire by client tick: " + String.join(" ", TRACE.subList(0, Math.min(60, TRACE.size()))));
                }
                SameTick.judge(c, st, "Tic Tac Toe secret close", act == SameTick.Act.ATTACK ? SameTick.Expect.ACTED : SameTick.Expect.SHARE);
            }
        } finally {
            driving = false;
            pendingClick = false;
            tpAct = false;
            tpGate = false;
            tttTwice = false;
            clickSent = false;
            SameTick s2 = st;
            c.onClient(mc -> {
                dev.testkit.harness.AnswerGate.remove();
                dev.testkit.harness.PacketTrace.tap = prevTap;
                if (s2 != null) {
                    s2.close();
                }
                tttStop();
                ModUnderTest.set(ModUnderTest.config(PUZZLES_CONFIG), "setAutoTicTacToeEnabled", false);
                ModUnderTest.set(ModUnderTest.config(PUZZLES_CONFIG), "setAutoPuzzlesMasterEnabled", false);
                if (mc.player != null && windowOpen(mc)) {
                    mc.player.closeContainer();
                }
                return null;
            });
            c.server().command(String.format(Locale.ROOT, "setblock %d %d %d minecraft:air",
                    chestPos.getX(), chestPos.getY(), chestPos.getZ()));
            HxStray1125Cases.cleanup(c);
        }
    }

    /** A chest window he opens himself a second after the click (the chest's window already closed by the mod) stays open. */
    private static void hisWindow(Session c, String cls) {
        puzzle = cls;
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: the auto puzzles are cheat-only");
            return;
        }
        hook();
        try {
            setup(c, false);
            c.onClient(mc -> {
                mc.player.setYRot(0f);
                return null;
            });
            boolean[] opened = {false};
            boolean closed = clickAndClose(c, opened);
            c.check(opened[0] && closed, "the secret chest's window did not open and close (nothing tested)");
            // his own chest, opened by his own use (as a player does) after the mark was spent
            c.onClient(mc -> {
                mc.gameMode.useItemOn(mc.player, net.minecraft.world.InteractionHand.MAIN_HAND,
                        new net.minecraft.world.phys.BlockHitResult(Vec3.atCenterOf(chestPos), net.minecraft.core.Direction.UP,
                                chestPos, false));
                return null;
            });
            c.ctx().waitTicks(20);
            c.check(c.onClient(HxPuzzleClose1202Cases::windowOpen),
                    "the mod closed a chest window he opened himself");
        } finally {
            driving = false;
            pendingClick = false;
            c.onClient(mc -> {
                if (mc.player != null && windowOpen(mc)) {
                    mc.player.closeContainer();
                }
                return null;
            });
            c.server().command(String.format(Locale.ROOT, "setblock %d %d %d minecraft:air",
                    chestPos.getX(), chestPos.getY(), chestPos.getZ()));
            HxStray1125Cases.cleanup(c);
        }
    }

    /**
     * His own chest, opened {@code after} ticks after the mod's secret click (0: in the same tick), with 150 ms of latency so
     * both answers come after both clicks, or, {@code locked}, with the puzzle chest blocked (its window never comes). The
     * mod must send no close at all: a window is on screen 20 ticks later and the wire holds no close packet.
     */
    private static void hisChest(Session c, String cls, int after, boolean locked) {
        puzzle = cls;
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: the auto puzzles are cheat-only");
            return;
        }
        hook();
        try {
            setup(c, false);
            hisPos = HxStray1125Cases.floor(HxStray1125Cases.XA + 2, HxStray1125Cases.ZA + 2).above();
            c.server().command(String.format(Locale.ROOT, "setblock %d %d %d minecraft:chest[facing=north]",
                    hisPos.getX(), hisPos.getY(), hisPos.getZ()));
            if (locked) {
                c.server().command(String.format(Locale.ROOT, "setblock %d %d %d minecraft:stone",
                        chestPos.getX(), chestPos.getY() + 1, chestPos.getZ()));
            }
            c.waitUntil("his chest on the client", mc -> mc.level.getBlockState(hisPos)
                    .getBlock() instanceof net.minecraft.world.level.block.ChestBlock, 100);
            tap(c);
            c.onClient(mc -> {
                dev.testkit.harness.Latency.install(150);
                hisAfter = after;
                sameStep = 0;
                clickSent = false;
                modCloses = 0;
                pendingClick = true;
                driving = true;
                return null;
            });
            c.ctx().waitTicks(40);
            boolean open = c.onClient(HxPuzzleClose1202Cases::windowOpen);
            int uses;
            synchronized (WIRE) {
                uses = (int) WIRE.stream().filter(a -> a[0] == 2).count();
            }
            c.note("after " + after + " tick(s), locked " + locked + ": window open " + open + ", puzzle closes " + modCloses
                    + ", block clicks on the wire " + uses);
            c.check(clickSent && uses >= 2, "the puzzle's click and his both must go out (nothing tested): sent " + clickSent + ", uses " + uses);
            if (after == 0) {
                // His press was queued before the puzzle's turn: the puzzle waits a tick, so no tick carries two block clicks
                // (MultiPlace); his chest was clicked first, so a window is on screen and no close of the puzzle's went before it.
                synchronized (WIRE) {
                    for (int[] x : WIRE) {
                        for (int[] y : WIRE) {
                            c.check(x == y || x[0] != 2 || y[0] != 2 || x[1] != y[1], "two block clicks in client tick " + x[1]);
                        }
                    }
                }
                c.check(open, "no chest window is on screen: the mod closed the one he opened (or none ever opened)");
                return;
            }
            c.check(open, "no chest window is on screen: the mod closed the one he opened (or none ever opened)");
            // a close is the puzzle's own window shut before his click left (wire order); one after his click would be his window
            int closeAt = -1;
            int hisUseAt = -1;
            int usesSeen = 0;
            synchronized (WIRE) {
                for (int i = 0; i < WIRE.size(); i++) {
                    int kind = WIRE.get(i)[0];
                    if (kind == 1 && closeAt < 0) {
                        closeAt = i;
                    }
                    if (kind == 2 && ++usesSeen == 2) {
                        hisUseAt = i;
                    }
                }
            }
            c.note("wire order: close at " + closeAt + ", his click at " + hisUseAt);
            c.check(modCloses <= 1 && (closeAt < 0 || closeAt < hisUseAt),
                    "the puzzle closed " + modCloses + " window(s) after his click left (a chest of his in play)");
        } finally {
            driving = false;
            pendingClick = false;
            pendingClick = false;
            hisAfter = -1;
            sameStep = 0;
            hisDelay = -1;
            c.onClient(mc -> {
                dev.testkit.harness.PacketTrace.tap = prevTap;
                dev.testkit.harness.Latency.remove();
                if (mc.player != null && windowOpen(mc)) {
                    mc.player.closeContainer();
                }
                return null;
            });
            for (BlockPos b : new BlockPos[]{chestPos, chestPos.above(), hisPos}) {
                c.server().command(String.format(Locale.ROOT, "setblock %d %d %d minecraft:air", b.getX(), b.getY(), b.getZ()));
            }
            HxStray1125Cases.cleanup(c);
        }
    }
}
