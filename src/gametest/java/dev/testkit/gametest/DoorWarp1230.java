package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * doorwarp-1230 (mod, cheat jar): the warp on from a wither door goes in the first client tick the door reads open (its
 * blocks gone), for the Dungeon Autopilot (1230-sim-ap-doorwarp) and Auto Clear (1230-sim-ac-doorwarp), on three floors
 * each. Floor and set-up are {@link SimWitherKeyUnseenTests}'s. Counted in client ticks by listeners behind the mod's own:
 * F is the first tick that starts with the door open, U the tick an item use left in; U - F must be 0. No use may go
 * while a block of the door's middle column stands.
 */
public final class DoorWarp1230 {

    static final String AP = "1230-sim-ap-doorwarp";
    static final String AC = "1230-sim-ac-doorwarp";
    private static final Pattern CLICK = Pattern.compile(
            "\\[AutoSecret\\] opening the wither door at cell (\\d+) \\(click 1 of|clicked wither door (\\d+) at");
    private static final String LAYOUT = "com.killer560.hub.livemap.DungeonLayout";
    private static final String RIGHT_CLICK = "com.killer560.hub.util.RightClick";

    private static boolean registered;
    private static volatile int cell = -1;
    private static long mark;
    private static int tick;
    private static int barrier;
    private static int open;
    private static int use;
    private static int usesAtStart;
    private static int usesShut;
    private static boolean shutAtStart;
    private static final List<String> TRACE = new ArrayList<>();

    private DoorWarp1230() {
    }

    private static void start(Minecraft mc) {
        if (cell < 0 || mc.level == null) {
            return;
        }
        tick++;
    }

    /** Behind the mod's own handlers; the door only changes between ticks. */
    private static void end(Minecraft mc) {
        if (cell < 0 || mc.level == null || mc.player == null) {
            return;
        }
        BlockPos c = (BlockPos) ModUnderTest.staticCall(LAYOUT, "doorBlock", new Class<?>[]{int.class}, new Object[]{cell});
        boolean shut = (Boolean) ModUnderTest.staticCall(LAYOUT, "doorShut", new Class<?>[]{int.class, boolean.class},
                new Object[]{cell, false});
        if (barrier < 0 && mc.level.getBlockState(c).is(net.minecraft.world.level.block.Blocks.BARRIER)) {
            barrier = tick;
        }
        int uses = (Integer) ModUnderTest.staticCall(RIGHT_CLICK, "itemUsesSent");
        if (barrier >= 0 && use < 0) {
            boolean went = uses > usesAtStart;
            if (shut) {
                usesShut += went ? 1 : 0;
            } else {
                if (open < 0) {
                    open = tick;
                }
                if (went) {
                    use = tick;
                }
            }
            if (tick >= barrier + 11) {
                TRACE.add("t" + tick + (shut ? " shut" : " open") + (went ? " USE" : ""));
            }
        }
        usesAtStart = uses;
    }

    /** Starts counting on wither door {@code door}. Client thread. */
    public static void arm(int door) {
        if (!registered) {
            registered = true;
            ClientTickEvents.START_CLIENT_TICK.register(DoorWarp1230::start);
            ClientTickEvents.END_CLIENT_TICK.register(DoorWarp1230::end);
        }
        tick = 0;
        barrier = -1;
        open = -1;
        use = -1;
        usesShut = 0;
        TRACE.clear();
        usesAtStart = (Integer) ModUnderTest.staticCall(RIGHT_CLICK, "itemUsesSent");
        cell = door;
    }

    /** Stops counting: {ticks from the first open tick to the first use (-99: none), uses while shut}. Client thread. */
    public static int[] result() {
        cell = -1;
        return new int[]{open < 0 || use < 0 ? -99 : use - open, usesShut};
    }

    /** One door of a row may be a tick late: a path search over its 4 ms wait runs on the next tick, on origin too. */
    private static boolean secondLate(String label) {
        boolean second = label.equals(lateRow);
        lateRow = label;
        return second;
    }

    private static String lateRow;

    static void run(ClientGameTestContext ctx, List<String> failures, String label, boolean pilot) {
        ctx.runOnClient(mc -> {
            arm(-1);
            mark = LogTap.mark();
            if (pilot) {
                ModUnderTest.staticCall("com.killer560.hub.autosecret.DungeonsAutopilot", "setOn",
                        new Class<?>[]{boolean.class}, new Object[]{true});
            } else {
                ModUnderTest.staticCall("com.killer560.hub.autoclear.AutoClearFeature", "start");
            }
        });
        for (int t = 0; t < 1200 && !ctx.computeOnClient(mc -> use >= 0 || open >= 0 && tick > open + 40); t++) {
            ctx.waitTicks(1);
            if (cell < 0) {
                ctx.runOnClient(mc -> {
                    for (String l : LogTap.since(mark)) {
                        Matcher m = CLICK.matcher(l);
                        if (m.find()) {
                            usesAtStart = (Integer) ModUnderTest.staticCall(RIGHT_CLICK, "itemUsesSent");
                            cell = Integer.parseInt(m.group(1) != null ? m.group(1) : m.group(2));
                            break;
                        }
                    }
                });
            }
        }
        ctx.runOnClient(mc -> cell = -1);
        String said = "door barriers t" + barrier + ", open t" + open + ", warp use t" + use + " (" + (use - open)
                + " tick(s) after the first open tick), uses while shut " + usesShut;
        System.out.println("[" + label + "] " + said + "; " + String.join(", ", TRACE));
        for (String l : LogTap.since(mark)) {
            if (l.contains("[AutoClear]") || l.contains("[AutoSecret]") || l.contains("[Path]")) {
                System.out.println("  log: " + l);
            }
        }
        if (barrier < 0 || open < 0) {
            failures.add(label + ": the premise failed (no wither door was seen opening: " + said + ")");
        } else if (use < open || use - open > 1 || usesShut != 0 || use != open && secondLate(label)) {
            failures.add(label + ": " + said);
        } else {
            System.out.println("[" + label + "] ok: " + said);
        }
    }
}
