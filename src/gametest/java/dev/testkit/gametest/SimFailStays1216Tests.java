package dev.testkit.gametest;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.SuiteVerdict;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import net.minecraft.client.Minecraft;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Sim puzzle fails stand until a draft, and a draft works only in its room (mod sim2fix-1216, audit-sim2-1216 A, B, E).
 * <ul>
 *   <li>1216-sim-failstays-ttt: a lost bound Tic Tac Toe keeps its board and red room, takes no click; a draft used
 *       outside the room is kept and resets nothing; inside it is used up and starts a new game.</li>
 *   <li>1216-sim-failstays-quiz: a wrong Three Weirdos chest stays failed (the right chest after it does not solve it)
 *       until a draft in the room; a wrong Oruo answer leaves the Quiz FAILED (walking about does not restart it) until a
 *       draft.</li>
 *   <li>1216-sim-twinarm: a floor with Quiz and Three Weirdos pinned arms one; the twin is armed once the first is
 *       solved and he walks in, and the first still reads solved.</li>
 * </ul>
 * Sim only, so no GrimAC.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimFailStays1216Tests implements FabricClientGameTest {

    private static final String TTT = "1216-sim-failstays-ttt";
    private static final String QUIZ = "1216-sim-failstays-quiz";
    private static final String TWIN = "1216-sim-twinarm";
    private static final String BUILDER = "com.killer560.hub.roomsim.SimBuilder";
    private static final String ROOM_STATE = "com.killer560.hub.roomsim.SimRoomState";
    private static final String PUZZLES = "com.killer560.hub.roomsim.puzzles.SimPuzzles";
    private static final String ITEMS = "com.killer560.hub.roomsim.SimItems";
    private static final String C_TTT = "roomsim.puzzles.SimTicTacToePuzzle";
    private static final String C_QUIZ = "roomsim.puzzles.SimQuizPuzzle";
    private static final String QUIZ_CLASS = "com.killer560.hub.roomsim.puzzles.SimQuizPuzzle";
    private static final String TTT_CLASS = "com.killer560.hub.roomsim.puzzles.SimTicTacToePuzzle";

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (System.getProperty("testkit.scenario", "").isBlank()) {
            return;
        }
        for (String name : List.of(TTT, QUIZ, TWIN)) {
            if (Scenario.skip(name)) {
                continue;
            }
            ModUnderTest.require("killer560smod");
            LogTap.install();
            ctx.waitTicks(20);
            ctx.runOnClient(mc -> ModUnderTest.turnOff("com.killer560.hub.auction.AuctionConfig", "setAhEnabled"));
            List<String> failures = new ArrayList<>();
            List<String> notes = new ArrayList<>();
            try {
                if (!SimPuzzleSolveTests.seedRooms(ctx)) {
                    throw new AssertionError("room captures / room database are not on this machine");
                }
                switch (name) {
                    case TTT -> ttt(ctx, failures, notes);
                    case QUIZ -> quiz(ctx, failures, notes);
                    default -> twin(ctx, failures, notes);
                }
            } catch (Throwable t) {
                failures.add("threw: " + t);
                t.printStackTrace();
            } finally {
                SimPuzzleSolveTests.teardown(ctx);
            }
            notes.forEach(n -> System.out.println("[" + name + "] " + n));
            if (failures.isEmpty()) {
                System.out.println("[" + name + "] PASS - a failed puzzle stands until a draft in its room");
            } else {
                String why = String.join("; ", failures);
                System.out.println("[" + name + "] FAIL: " + why);
                SuiteVerdict.failCase(name, new AssertionError(why));
            }
        }
    }

    // ---- Tic Tac Toe ---------------------------------------------------------------------------------------------

    private void ttt(ClientGameTestContext ctx, List<String> failures, List<String> notes) {
        buildRoom(ctx, "Tic Tac Toe");
        ctx.waitFor(mc -> Mod.field(C_TTT, "boundAnchor") != null, 600);
        double[] inside = ctx.computeOnClient(mc -> new double[]{mc.player.getX(), mc.player.getY(), mc.player.getZ()});
        // The computer gets three in a row.
        ctx.runOnClient(mc -> {
            char[] board = (char[]) Mod.field(C_TTT, "board");
            java.util.Arrays.fill(board, '\0');
            board[0] = 'X';
            board[1] = 'X';
            board[2] = 'X';
            ModUnderTest.staticCall(TTT_CLASS, "finishIfOver", new Class<?>[0], new Object[0]);
        });
        ctx.waitTicks(80);
        int marks = ctx.computeOnClient(mc -> countX((char[]) Mod.field(C_TTT, "board")));
        notes.add("after the loss: computer marks on the board " + marks + ", room failed " + failed(ctx, "Tic Tac Toe"));
        if (marks != 3) {
            failures.add("the lost board was replaced by a new game (" + marks + " computer marks, not 3): a free retry");
        }
        if (!failed(ctx, "Tic Tac Toe")) {
            failures.add("the room does not read failed after the loss");
        }
        // B: a draft far outside the room is kept and resets nothing.
        tp(ctx, inside[0] + 90, inside[1] + 10, inside[2]);
        int kept = useDraft(ctx);
        notes.add("draft outside the room: count 1 -> " + kept);
        if (kept != 1 || !failed(ctx, "Tic Tac Toe")) {
            failures.add("a draft used outside the room was " + (kept == 1 ? "kept but reset the room" : "used up"));
        }
        tp(ctx, inside[0], inside[1], inside[2]);
        int used = useDraft(ctx);
        int after = ctx.computeOnClient(mc -> countX((char[]) Mod.field(C_TTT, "board")));
        notes.add("draft inside: count 1 -> " + used + ", computer marks " + after + ", failed " + failed(ctx, "Tic Tac Toe"));
        if (used != 0 || failed(ctx, "Tic Tac Toe") || after > 1) {
            failures.add("a draft in the room did not restart it (count " + used + ", marks " + after + ")");
        }
    }

    private static int countX(char[] board) {
        int n = 0;
        for (char c : board) {
            n += c == 'X' ? 1 : 0;
        }
        return n;
    }

    // ---- Three Weirdos and Quiz -----------------------------------------------------------------------------------

    @SuppressWarnings("unchecked")
    private void quiz(ClientGameTestContext ctx, List<String> failures, List<String> notes) {
        buildRoom(ctx, "Three Weirdos");
        ctx.waitFor(mc -> Boolean.TRUE.equals(Mod.field(C_QUIZ, "built"))
                && Boolean.TRUE.equals(Mod.field(C_QUIZ, "weirdosRoom"))
                && (Integer) Mod.field(C_QUIZ, "correctIndex") >= 0, 600);
        ctx.runOnClient(mc -> {
            int right = (Integer) Mod.field(C_QUIZ, "correctIndex");
            ((Set<Integer>) Mod.field(C_QUIZ, "WEIRDOS_SPOKEN")).addAll(List.of(0, 1, 2));
            chest(mc, (right + 1) % 3);
        });
        ctx.waitTicks(20);
        ctx.runOnClient(mc -> {
            ((Set<Integer>) Mod.field(C_QUIZ, "WEIRDOS_SPOKEN")).addAll(List.of(0, 1, 2));
            chest(mc, (Integer) Mod.field(C_QUIZ, "correctIndex"));
        });
        ctx.waitTicks(20);
        boolean solved = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(PUZZLES, "isRoomComplete",
                new Class<?>[]{String.class}, new Object[]{"Three Weirdos"}));
        notes.add("Three Weirdos: after a wrong chest, the right chest solved it " + solved + ", failed "
                + failed(ctx, "Three Weirdos"));
        if (solved || !failed(ctx, "Three Weirdos")) {
            failures.add("Three Weirdos took a free retry after a wrong chest (solved " + solved + ")");
        }
        int used = useDraft(ctx);
        ctx.waitTicks(10);
        ctx.runOnClient(mc -> {
            ((Set<Integer>) Mod.field(C_QUIZ, "WEIRDOS_SPOKEN")).addAll(List.of(0, 1, 2));
            chest(mc, (Integer) Mod.field(C_QUIZ, "correctIndex"));
        });
        ctx.waitTicks(20);
        boolean solvedAfter = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(PUZZLES, "isRoomComplete",
                new Class<?>[]{String.class}, new Object[]{"Three Weirdos"}));
        notes.add("Three Weirdos: draft count 1 -> " + used + ", then solved " + solvedAfter);
        if (used != 0 || failed(ctx, "Three Weirdos") || !solvedAfter) {
            failures.add("Three Weirdos after a draft: count " + used + ", solved " + solvedAfter);
        }
        SimPuzzleSolveTests.teardown(ctx);

        buildRoom(ctx, "Quiz");
        flyTo(ctx, "Quiz");
        // Oruo begins once he is in the room; wait for question 1 to open.
        ctx.waitFor(mc -> "RUNNING".equals(ModUnderTest.staticCall(QUIZ_CLASS, "oruoFlow"))
                && (Long) ModUnderTest.staticCall(QUIZ_CLASS, "oruoOpenAt") >= 0
                && (Long) ModUnderTest.staticCall(QUIZ_CLASS, "oruoServerTick")
                >= (Long) ModUnderTest.staticCall(QUIZ_CLASS, "oruoOpenAt"), 1200);
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            server.execute(() -> {
                var sp = server.getPlayerList().getPlayers().get(0);
                int wrong = ((Integer) Mod.field(C_QUIZ, "correctIndex") + 1) % 3;
                ModUnderTest.staticCall(QUIZ_CLASS, "onOruoPress",
                        new Class<?>[]{net.minecraft.server.level.ServerPlayer.class, int.class}, new Object[]{sp, wrong});
            });
        });
        ctx.waitTicks(60);
        String flow = ctx.computeOnClient(mc -> (String) ModUnderTest.staticCall(QUIZ_CLASS, "oruoFlow"));
        notes.add("Quiz: 60 ticks after a wrong answer, standing in the room, Oruo is " + flow + ", failed "
                + failed(ctx, "Quiz"));
        if (!"FAILED".equals(flow) || !failed(ctx, "Quiz")) {
            failures.add("Quiz after a wrong answer: Oruo " + flow + " (must stay FAILED until a draft)");
        }
        int quizUsed = useDraft(ctx);
        String flowAfter = ctx.computeOnClient(mc -> (String) ModUnderTest.staticCall(QUIZ_CLASS, "oruoFlow"));
        notes.add("Quiz: draft count 1 -> " + quizUsed + ", Oruo " + flowAfter);
        if (quizUsed != 0 || "FAILED".equals(flowAfter) || failed(ctx, "Quiz")) {
            failures.add("Quiz after a draft: count " + quizUsed + ", Oruo " + flowAfter);
        }
    }

    private static void chest(Minecraft mc, int index) {
        ModUnderTest.staticCall(QUIZ_CLASS, "onChestClick", new Class<?>[]{Minecraft.class, int.class, String.class},
                new Object[]{mc, index, mc.player.getGameProfile().name()});
    }

    // ---- twin rooms ---------------------------------------------------------------------------------------------

    private void twin(ClientGameTestContext ctx, List<String> failures, List<String> notes) {
        String code = null;
        for (int i = 0; i < 12 && code == null; i++) {
            final int n = i;
            code = ctx.computeOnClient(mc -> planPair(n));
        }
        if (code == null) {
            failures.add("premise: no planned floor kept both Quiz and Three Weirdos");
            return;
        }
        long mark = LogTap.mark();
        long before = Scenario.simBuildCount(ctx);
        String c = code;
        ctx.runOnClient(mc -> mc.execute(() -> ModUnderTest.staticCall(BUILDER, "build",
                new Class<?>[]{Minecraft.class, String.class}, new Object[]{mc, c})));
        ctx.waitFor(mc -> mc.level != null && mc.player != null, 2400);
        Scenario.awaitSimBuild(ctx, before);
        ctx.waitFor(mc -> McCompat.screen(mc) == null, 1200);
        ctx.waitTicks(60);
        String first = ctx.computeOnClient(mc -> (Boolean) Mod.field(C_QUIZ, "weirdosRoom") ? "Three Weirdos" : "Quiz");
        String second = first.equals("Quiz") ? "Three Weirdos" : "Quiz";
        notes.add("armed first: " + first);
        boolean waitingLine = LogTap.since(mark).stream().anyMatch(l -> l.contains(second + " is the second quiz room"));
        // Walking into the twin before the first is solved arms nothing.
        flyTo(ctx, second);
        ctx.waitTicks(30);
        String stillFirst = ctx.computeOnClient(mc -> (Boolean) Mod.field(C_QUIZ, "weirdosRoom") ? "Three Weirdos" : "Quiz");
        if (!stillFirst.equals(first)) {
            failures.add("the twin was armed before " + first + " was solved");
        }
        // Solve the first, walk out and back into the twin.
        ctx.runOnClient(mc -> Mod.setField(C_QUIZ, "complete", true));
        flyTo(ctx, first);
        ctx.waitTicks(20);
        flyTo(ctx, second);
        ctx.waitTicks(40);
        String now = ctx.computeOnClient(mc -> (Boolean) Mod.field(C_QUIZ, "weirdosRoom") ? "Three Weirdos" : "Quiz");
        boolean firstSolved = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(PUZZLES, "isRoomComplete",
                new Class<?>[]{String.class}, new Object[]{first}));
        boolean secondSolved = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(PUZZLES, "isRoomComplete",
                new Class<?>[]{String.class}, new Object[]{second}));
        boolean built = ctx.computeOnClient(mc -> (Boolean) Mod.field(C_QUIZ, "built"));
        notes.add("log said the twin waits: " + waitingLine + "; after solving " + first + " and walking in: armed "
                + now + " (built " + built + "), " + first + " solved " + firstSolved + ", " + second + " solved " + secondSolved);
        if (!now.equals(second) || !built) {
            failures.add(second + " was never armed after " + first + " was solved (the class stayed on " + now + ")");
        }
        if (!firstSolved || secondSolved) {
            failures.add("solved state after the move: " + first + " " + firstSolved + ", " + second + " " + secondSolved);
        }
    }

    /** A planned F7 code with Quiz and Three Weirdos pinned, or null when the layout dropped either. */
    private static String planPair(int i) {
        try {
            java.lang.reflect.Field rng = Class.forName("com.killer560.hub.roomsim.SimFloorGen").getDeclaredField("RNG");
            rng.setAccessible(true);
            ((java.util.Random) rng.get(null)).setSeed(12160L + i);
        } catch (ReflectiveOperationException e) {
            throw new RuntimeException(e);
        }
        Object floor = ModUnderTest.enumValue("com.killer560.hub.roomsim.SimFloorGen$Floor", "F7");
        Map<Integer, String> pinned = new HashMap<>();
        pinned.put(1 * 6 + 1, "Quiz");
        pinned.put(4 * 6 + 3, "Three Weirdos");
        Object p = ModUnderTest.staticCall("com.killer560.hub.roomsim.SimFloorGen", "plan",
                new Class<?>[]{floor.getClass(), int.class, int.class, Map.class}, new Object[]{floor, 3, 5, pinned});
        if (p == null) return null;
        Object decoded = ModUnderTest.call(p, "decoded", new Class<?>[]{}, new Object[]{});
        List<String> names = List.of((String[]) ModUnderTest.call(decoded, "nameTable", new Class<?>[]{}, new Object[]{}));
        return names.contains("Quiz") && names.contains("Three Weirdos")
                ? (String) ModUnderTest.call(p, "code", new Class<?>[]{}, new Object[]{}) : null;
    }

    /** Flies him above the middle of a placed room (only x and z decide which room he is in). */
    private static void flyTo(ClientGameTestContext ctx, String room) {
        double[] at = ctx.computeOnClient(mc -> {
            for (Object placed : (List<?>) ModUnderTest.staticCall("com.killer560.hub.roomsim.SimRoomIndex", "placed")) {
                if (!room.equals(ModUnderTest.call(placed, "name", new Class<?>[]{}, new Object[]{}))) continue;
                int gx = (Integer) ModUnderTest.call(placed, "gridX", new Class<?>[]{}, new Object[]{});
                int gz = (Integer) ModUnderTest.call(placed, "gridZ", new Class<?>[]{}, new Object[]{});
                var c = (net.minecraft.core.BlockPos) ModUnderTest.staticCall("com.killer560.hub.livemap.DungeonLayout",
                        "cellCenter", new Class<?>[]{int.class, int.class}, new Object[]{gx, gz});
                return new double[]{c.getX() + 0.5, mc.player.getY(), c.getZ() + 0.5};
            }
            return null;
        });
        if (at == null) {
            throw new AssertionError(room + " is not placed on this floor");
        }
        tp(ctx, at[0], at[1], at[2]);
    }

    // ---- helpers ------------------------------------------------------------------------------------------------

    private static void buildRoom(ClientGameTestContext ctx, String room) {
        long before = Scenario.simBuildCount(ctx);
        ctx.runOnClient(mc -> mc.execute(() -> ModUnderTest.staticCall(BUILDER, "buildSingleRoom",
                new Class<?>[]{Minecraft.class, String.class}, new Object[]{mc, room})));
        ctx.waitFor(mc -> mc.level != null && mc.player != null, 2400);
        Scenario.awaitSimBuild(ctx, before);
        ctx.waitFor(mc -> McCompat.screen(mc) == null, 1200);
        ctx.waitTicks(40);
    }

    private static boolean failed(ClientGameTestContext ctx, String room) {
        return ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(ROOM_STATE, "isFailed",
                new Class<?>[]{String.class}, new Object[]{room}));
    }

    /** Server teleport with flight on, so he hangs where he is put. */
    private static void tp(ClientGameTestContext ctx, double x, double y, double z) {
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            var uuid = mc.player.getUUID();
            server.execute(() -> {
                var sp = server.getPlayerList().getPlayer(uuid);
                if (sp != null) {
                    sp.getAbilities().mayfly = true;
                    sp.getAbilities().flying = true;
                    sp.onUpdateAbilities();
                    sp.teleportTo(x, y, z);
                }
            });
        });
        ctx.waitTicks(20);
    }

    /** One draft from slot 0 through the sim's own use path; the stack's count afterwards (1 kept, 0 used). */
    private static int useDraft(ClientGameTestContext ctx) {
        AtomicReference<ItemStack> ref = new AtomicReference<>();
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            server.execute(() -> {
                var sp = server.getPlayerList().getPlayers().get(0);
                ItemStack stack = (ItemStack) ModUnderTest.staticCall(ITEMS, "build",
                        new Class<?>[]{String.class}, new Object[]{"ARCHITECT_FIRST_DRAFT"});
                sp.getInventory().setItem(0, stack);
                sp.getInventory().setSelectedSlot(0);
                ref.set(stack);
                ModUnderTest.staticCall(ITEMS, "useOnServer",
                        new Class<?>[]{net.minecraft.server.level.ServerPlayer.class, String.class,
                                net.minecraft.world.phys.BlockHitResult.class},
                        new Object[]{sp, "ARCHITECT_FIRST_DRAFT", null});
            });
        });
        ctx.waitFor(mc -> ref.get() != null);
        ctx.waitTicks(40);
        return ref.get().getCount();
    }
}
