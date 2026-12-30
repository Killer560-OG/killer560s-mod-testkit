package dev.testkit.gametest.hx;

import dev.testkit.gametest.mod.Mod;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.List;

import static dev.testkit.gametest.hx.HxKit.*;
import static dev.testkit.gametest.hx.HxPuzzleDone1226Cases.*;

/**
 * blaze-green-1230: a puzzle room known done reads green on the map as soon as its secrets are known taken, white until then.
 * <ul>
 *   <li>1230-hx-puzzlegreen-chest: blazes dead is white; a real chest click the server opens is green; Hypixel's failed wins.</li>
 *   <li>1230-hx-puzzlegreen-refused: a click the server never shows stays white, "That chest is locked!" takes it back; the
 *       action bar's 1/1 is green.</li>
 *   <li>1230-hx-puzzlegreen-line: Tic Tac Toe's solved line is white (it has a secret), Three Weirdos' and the Quiz's last
 *       answer are green (no secret); none of them is counted by the score twice.</li>
 * </ul>
 */
final class HxBlazeGreen1230Cases {

    private static final String SCANNER = "livemap.DungeonMapScanner";
    private static final String MAP = "livemap.LiveMapFeature";
    private static final BlockPos CHEST = new BlockPos(-184, 100, -186);

    private HxBlazeGreen1230Cases() {
    }

    static void register(Session s) {
        s.test("1230-hx-puzzlegreen-chest", c -> once(c, "Lower Blaze", () -> chest(c)));
        s.test("1230-hx-puzzlegreen-refused", c -> once(c, "Higher Blaze", () -> refused(c)));
        s.test("1230-hx-puzzlegreen-line-ttt", c -> once(c, "Tic Tac Toe", () -> line(c,
                "PUZZLE SOLVED! HxMateA tied Tic Tac Toe! Good job!", "STATE_CLEARED")));
        s.test("1230-hx-puzzlegreen-line-weirdos", c -> once(c, "Three Weirdos", () -> line(c,
                "PUZZLE SOLVED! HxMateA wasn't fooled by Hope! Good job!", "STATE_GREEN")));
        s.test("1230-hx-puzzlegreen-line-quiz", c -> once(c, "Quiz", () -> line(c,
                "[STATUE] Oruo the Omniscient: HxMateA answered the final question correctly!", "STATE_GREEN")));
    }

    private static void chest(Session c) {
        placeChest(c);
        try {
            blazesDead(c);
            is(c, "STATE_CLEARED", "with the chest not taken");
            // look at the chest's top first: a click on a block he does not look at is an anticheat flag
            c.server().command("tp @a -185.5 100 -185.5 facing -183.5 100.875 -185.5");
            c.ctx().waitTicks(10);
            c.onClient(mc -> mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND,
                    new BlockHitResult(new Vec3(-183.5, 100.875, -185.5), Direction.UP, CHEST, false)));
            c.waitUntil("green once the server opened the chest", mc -> (Integer) Mod.staticCall(SCANNER, "stateAt", 0)
                    == (Integer) Mod.field(SCANNER, "STATE_GREEN"), 20);
            c.check(found(c) == 1, "the chest is not the room's secret: " + found(c));
            int failed = c.onClient(mc -> onMapItem("STATE_FAILED"));
            c.check(failed == state(c, "STATE_FAILED"), "Hypixel's failed mark did not win: " + failed);
            c.note("white with the chest shut, green once it opened");
        } finally {
            closeAndRemove(c);
        }
    }

    private static void refused(Session c) {
        placeChest(c);
        try {
            blazesDead(c);
            // A click the server never answers: counted by the map at once, not yet known taken.
            c.onClient(mc -> {
                Mod.staticCall("autoroutes.AwaitEvents", "onLocalBlockClick", CHEST);
                return null;
            });
            c.check(found(c) == 1, "the click was not counted: " + found(c));
            c.ctx().waitTicks(5);
            is(c, "STATE_CLEARED", "after an unanswered chest click");
            c.hx().chat("That chest is locked!");
            c.waitUntil("the refused click taken back", mc -> (Integer) Mod.staticCall(MAP, "foundSecretsForRoom",
                    "Higher Blaze") == 0, 40);
            is(c, "STATE_CLEARED", "after the locked line");
            // Hypixel's own count, whoever took it.
            bar(c);
            c.ctx().waitTicks(40);
            bar(c);
            c.ctx().waitTicks(2);
            is(c, "STATE_GREEN", "with the action bar at 1/1");
            c.note("refused click stays white; action bar 1/1 green");
        } finally {
            closeAndRemove(c);
        }
    }

    private static void line(Session c, String chat, String want) {
        c.check(!cleared(c), "the room reads cleared before it is solved");
        c.hx().chat(chat);
        c.ctx().waitTicks(3);
        is(c, want, "after the solved line");
        c.check(c.onClient(mc -> ((List<?>) Mod.staticCall("dungeon.PuzzleDone", "doneRooms")).isEmpty()),
                "a chat-line puzzle is in doneRooms");
        c.note(want + " at once");
    }

    // ---- helpers -----------------------------------------------------------------------------------------------------

    private static void blazesDead(Session c) {
        summon(c, 2);
        kill(c, 2);
        c.waitUntil("the room cleared", mc -> (Boolean) Mod.staticCall(MAP, "isRoomCleared", 0), 8);
    }

    private static void placeChest(Session c) {
        c.onClient(mc -> {
            Mod.staticCall("autoroutes.RouteRunMemory", "reset");
            return null;
        });
        c.server().command("setblock -184 100 -186 minecraft:chest");
        c.ctx().waitTicks(5);
    }

    private static void closeAndRemove(Session c) {
        c.onClient(mc -> {
            if (mc.player.containerMenu != mc.player.inventoryMenu) mc.player.closeContainer();
            return null;
        });
        c.server().command("setblock -184 100 -186 minecraft:air");
        c.ctx().waitTicks(2);
    }

    private static void bar(Session c) {
        c.onClient(mc -> {
            Mod.staticCall(MAP, "onActionBar", "§71/1 Secrets");
            return null;
        });
    }

    private static int found(Session c) {
        return c.onClient(mc -> {
            try {
                Object e = java.lang.reflect.Array.get(Mod.field(MAP, "roomEntryGrid"), 0);
                return (Integer) Mod.staticCall(MAP, "foundSecretsForRoom", (String) e.getClass().getField("name").get(e));
            } catch (ReflectiveOperationException x) {
                throw new AssertionError(x);
            }
        });
    }

    private static boolean cleared(Session c) {
        return c.onClient(mc -> (Boolean) Mod.staticCall(MAP, "isRoomCleared", 0));
    }

    private static void is(Session c, String want, String when) {
        int got = mapState(c);
        c.check(got == state(c, want), "map state " + got + " " + when + ", want " + want);
    }

    /** What the map shows while Hypixel's map item says {@code name} for the cell. Client thread. */
    private static int onMapItem(String name) {
        try {
            int[] states = (int[]) Mod.field(SCANNER, "states");
            java.lang.reflect.Field calibrated = Mod.cls(SCANNER).getDeclaredField("calibrated");
            calibrated.setAccessible(true);
            boolean was = calibrated.getBoolean(null);
            int before = states[0];
            calibrated.setBoolean(null, true);
            states[0] = (Integer) Mod.field(SCANNER, name);
            int out = (Integer) Mod.staticCall(SCANNER, "stateAt", 0);
            states[0] = before;
            calibrated.setBoolean(null, was);
            return out;
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }
}
